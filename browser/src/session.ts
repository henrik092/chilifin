import axios from 'axios'
import { Api } from '@jellyfin/sdk'
import { getAuthenticationApi } from '@jellyfin/sdk/lib/utils/api/authentication-api'
import { getSessionApi } from '@jellyfin/sdk/lib/utils/api/session-api'
import { version } from '../package.json'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import type { Session } from './contracts'
import { redactTokens, sameId, type LockedAccount } from './tokenRedaction'

export function address(input: string) {
  const url = new URL(input.trim())
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash)
    throw Error()
  return url.href.replace(/\/+$/, '')
}
export function client(server: string, device = crypto.randomUUID() as string, token = '') {
  return new Api(
    address(server),
    { name: 'ChiliFin Browser', version },
    { name: 'Web browser', id: device, languages: [...navigator.languages] },
    token,
    // Let the browser supply its own user agent. Axios fetch otherwise adds a CORS header in Firefox.
    axios.create({ timeout: 20000, headers: { 'User-Agent': false } }),
  )
}
export function read<T>(key: string, fallback: T): T {
  try {
    return JSON.parse(localStorage.getItem(key) ?? 'null') ?? fallback
  } catch {
    return fallback
  }
}

/**
 * A saved sign-in. Every sign-in has its own device id, so the server keeps one session per sign-in
 * and a new sign-in never ends another account's session. With a PIN only the encrypted token is
 * saved; [token] is then empty on disk and filled in memory after the PIN was entered.
 */
export type Account = Omit<Session, 'api'> & {
  device: string
  token: string
  lock?: { salt: number[]; iv: number[]; cipher: number[] }
}

/**
 * Why an account action was refused. The same cases as the desktop app's `SignInError`:
 * - `locked`: the account is saved with a PIN in this browser (also through another address). A new
 *   sign-in without that PIN would add a plain token next to it, so it is refused and nothing is
 *   saved; sign in with the PIN (see [pinRequired]), open it with its PIN or remove it first.
 * - `changed`: the account was removed, signed out, signed in again or changed (e.g. in another
 *   tab) while this action was running. Nothing was changed.
 * - `storage`: saving in this browser failed. Nothing was changed, also not on the server.
 * - `incomplete`: the server's answer lacks the user, token or server id, or they do not belong
 *   together.
 * - `pin`: wrong PIN (also the current PIN when changing it). Nothing was changed.
 * - `pin-format`: a PIN has 4 to 12 digits.
 * - `quick-connect-disabled`, `quick-connect-code`: Quick Connect is off or the code is unknown.
 * - `unreachable`: no answer from the server.
 */
export type AccountProblem =
  | 'locked'
  | 'changed'
  | 'storage'
  | 'incomplete'
  | 'pin'
  | 'pin-format'
  | 'quick-connect-disabled'
  | 'quick-connect-code'
  | 'unreachable'
export class AccountError extends Error {
  constructor(readonly problem: AccountProblem) {
    super(problem)
  }
}
export const problem = (error: unknown): AccountProblem | undefined =>
  error instanceof AccountError ? error.problem : undefined

const accountsKey = 'chili.accounts'
const activeKey = 'chili.active'
/**
 * Where saved-account data that could not be used is kept (never used to sign in). It never keeps
 * a plain token of a PIN-protected account; see [redactTokens].
 */
export const damagedKey = 'chili.accounts.damaged'

const encoder = new TextEncoder()
async function derive(pin: string, salt: number[]) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(pin), 'PBKDF2', false, ['deriveKey'])
  return crypto.subtle.deriveKey(
    { name: 'PBKDF2', salt: new Uint8Array(salt), iterations: 600000, hash: 'SHA-256' },
    base,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt'],
  )
}
export const isValidPin = (pin: string) => /^[0-9]{4,12}$/.test(pin)
type Lock = NonNullable<Account['lock']>
/** Encrypts [secret] with [pin], bound to the saved [key] so a lock cannot be moved to another entry. */
async function seal(key: string, secret: string, pin: string): Promise<Lock> {
  const salt = Array.from(crypto.getRandomValues(new Uint8Array(16)))
  const iv = crypto.getRandomValues(new Uint8Array(12))
  const sealed = await crypto.subtle.encrypt(
    { name: 'AES-GCM', iv, additionalData: encoder.encode(key) },
    await derive(pin, salt),
    encoder.encode(secret),
  )
  return { salt, iv: Array.from(iv), cipher: Array.from(new Uint8Array(sealed)) }
}
/** The token in [lock]. Throws `pin` if [pin] does not open it. */
async function openLock(key: string, lock: Lock, pin: string): Promise<string> {
  try {
    const plain = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: new Uint8Array(lock.iv), additionalData: encoder.encode(key) },
      await derive(pin, lock.salt),
      new Uint8Array(lock.cipher),
    )
    return new TextDecoder().decode(plain)
  } catch {
    throw new AccountError('pin')
  }
}

const bytes = (v: unknown, length?: number) =>
  Array.isArray(v) &&
  (length === undefined ? v.length > 0 : v.length === length) &&
  v.every((n) => Number.isInteger(n) && n >= 0 && n < 256)
/** The parts of a saved key: [address, server id, user id]. */
function keyParts(key: string): [string, string | null, string] | undefined {
  try {
    const parts = JSON.parse(key)
    if (
      Array.isArray(parts) &&
      parts.length === 3 &&
      typeof parts[0] === 'string' &&
      (parts[1] === null || typeof parts[1] === 'string') &&
      typeof parts[2] === 'string'
    )
      return parts as [string, string | null, string]
  } catch {
    // An unreadable key is an unusable account.
  }
  return undefined
}
function validAddress(server: string) {
  try {
    return address(server) === server
  } catch {
    return false
  }
}
/**
 * A saved entry only counts if its parts belong together: the key names the same address and user
 * as the entry, a PIN lock is complete, and an entry without a PIN has a token. Anything else could
 * send a token to another server or open data under another account's key.
 */
function usable(v: unknown): v is Account {
  if (!v || typeof v !== 'object') return false
  const a = v as Record<string, unknown>
  if (
    typeof a.key !== 'string' ||
    typeof a.server !== 'string' ||
    typeof a.userId !== 'string' ||
    typeof a.device !== 'string' ||
    typeof a.name !== 'string' ||
    typeof a.token !== 'string' ||
    !a.userId ||
    !a.device ||
    !validAddress(a.server)
  )
    return false
  const parts = keyParts(a.key)
  if (!parts || parts[0] !== a.server || parts[2] !== a.userId) return false
  if (a.lock === undefined) return a.token !== ''
  const lock = a.lock as Record<string, unknown> | null
  return !!lock && bytes(lock.salt, 16) && bytes(lock.iv, 12) && bytes(lock.cipher)
}
function clean(a: Account): Account {
  const { key, server, userId, device, name, token, lock } = a
  const base = { key, server, userId, device, name, canDownload: a.canDownload === true }
  // A protected account never keeps a plain copy of its token on disk.
  return lock ? { ...base, token: '', lock } : { ...base, token }
}

const lockedIn = (list: Account[]): LockedAccount[] =>
  list
    .filter((a) => a.lock)
    .map((a) => ({ userId: a.userId, serverId: keyParts(a.key)?.[1] ?? null, tokens: [] }))

type Saved = { list: Account[]; active: string | null }
/**
 * Reads the saved accounts. Damaged entries are never used; the original data is kept under
 * [damagedKey] before anything is saved over it, without plain tokens of PIN-protected accounts.
 * An existing copy (also one from before this rule) and the saved data itself lose such tokens
 * here too; that only empties token values and is retried on the next read if the browser refuses
 * it. Throws `storage` if the browser refuses access or the damaged data cannot be kept.
 */
function load(): Saved {
  let raw: string | null, active: string | null
  try {
    raw = localStorage.getItem(accountsKey)
    active = localStorage.getItem(activeKey)
  } catch {
    throw new AccountError('storage')
  }
  if (raw == null) return { list: [], active }
  let parsed: unknown
  try {
    parsed = JSON.parse(raw)
  } catch {
    parsed = undefined
  }
  const entries = Array.isArray(parsed) ? parsed : []
  const valid = entries.filter(usable)
  // Prefer a protected sign-in over a plain duplicate, in either order.
  const protectedEntries = valid.filter((a) => a.lock)
  const list: Account[] = []
  for (const entry of valid) {
    if (!entry.lock && protectedEntries.some((a) => a.key === entry.key || sameUser(a, entry))) continue
    if (!list.some((a) => a.key === entry.key)) list.push(clean(entry))
  }
  const damaged = !Array.isArray(parsed) || list.length !== entries.length
  const locked = lockedIn(list)
  const safe = damaged || protectedEntries.some((a) => a.token) ? redactTokens(raw, locked) : raw
  let copy: string | null
  try {
    copy = localStorage.getItem(damagedKey)
    if (damaged && copy == null) {
      localStorage.setItem(damagedKey, safe)
      copy = null
    }
  } catch {
    throw new AccountError('storage')
  }
  // Best effort: a refused write leaves the data as it was and is tried again on the next read.
  try {
    if (copy != null) {
      const safe = redactTokens(copy, locked)
      if (safe !== copy) localStorage.setItem(damagedKey, safe)
    }
    if (safe !== raw) localStorage.setItem(accountsKey, safe)
  } catch {
    // See above.
  }
  return { list, active }
}
/**
 * Removes every plain token of [locked] (and of the accounts already protected in [list]) from
 * the recovery copy. Throws `storage` if the copy cannot be read or the change cannot be saved.
 */
function redactCopy(list: Account[], locked: LockedAccount) {
  try {
    const copy = localStorage.getItem(damagedKey)
    if (copy == null) return
    const safe = redactTokens(copy, [locked, ...lockedIn(list)])
    if (safe !== copy) localStorage.setItem(damagedKey, safe)
  } catch {
    throw new AccountError('storage')
  }
}
/**
 * Saves [list] and, unless undefined, the active key. Either both are saved or, as far as the
 * browser allows, neither: a failed second write restores the first.
 */
function save(list: Account[], active?: string | null) {
  let before: string | null
  try {
    before = localStorage.getItem(accountsKey)
    localStorage.setItem(accountsKey, JSON.stringify(list.map(clean)))
  } catch {
    throw new AccountError('storage')
  }
  if (active === undefined) return
  try {
    if (active === null) localStorage.removeItem(activeKey)
    else localStorage.setItem(activeKey, active)
  } catch {
    try {
      if (before == null) localStorage.removeItem(accountsKey)
      else localStorage.setItem(accountsKey, before)
    } catch {
      // Nothing more can be done; the caller reports that saving failed.
    }
    throw new AccountError('storage')
  }
}

/** Saved accounts in the order they were added, for display. Never throws. */
export function accounts(): Account[] {
  try {
    return load().list
  } catch {
    return []
  }
}
/** Whether saved-account data could not be used and was set aside. */
export function accountsProblem() {
  try {
    return localStorage.getItem(damagedKey) != null
  } catch {
    return false
  }
}
/**
 * Sign-ins in the recovery copy that were set aside because their account is saved with a PIN
 * through another address here: an unprotected second sign-in would open it without the PIN.
 * Their tokens are gone; their downloads and progress stay on this device under their address and
 * show again after signing in through that address with the PIN. Best effort: only a readable copy
 * is checked, and an address that is saved again is left out. Never throws.
 */
export function setAsideAddresses(): { name: string; server: string }[] {
  try {
    const entries: unknown = JSON.parse(localStorage.getItem(damagedKey) ?? 'null')
    if (!Array.isArray(entries)) return []
    const list = load().list
    const found: { name: string; server: string }[] = []
    for (const entry of entries) {
      if (!entry || typeof entry !== 'object' || 'lock' in entry) continue
      const { key, server, name } = entry as Record<string, unknown>
      if (typeof key !== 'string' || typeof server !== 'string' || !validAddress(server)) continue
      if (keyParts(key)?.[0] !== server || list.some((a) => a.key === key)) continue
      if (!list.some((a) => a.lock && a.server !== server && sameUser(a, { key }))) continue
      if (!found.some((f) => f.server === server))
        found.push({ name: typeof name === 'string' ? name : '', server })
    }
    return found
  } catch {
    return []
  }
}
/** The account to open at start: the active one, unless it is protected with a PIN. */
export function activeAccount() {
  try {
    const { list, active } = load()
    return list.find((a) => !a.lock && a.key === active)
  } catch {
    return undefined
  }
}
const sameSignIn = (a: Account, b: { key: string; device: string }) =>
  a.key === b.key && a.device === b.device
/** The same user on the same server, also when it was reached through another address. */
function sameUser(a: { key: string }, b: { key: string }) {
  const x = keyParts(a.key)
  const y = keyParts(b.key)
  return !!x && !!y && x[1] !== null && y[1] !== null && sameId(x[1], y[1]) && sameId(x[2], y[2])
}

/** The account a sign-in answer describes. Throws `incomplete` if parts are missing or do not fit. */
export function account(api: Api, result: AuthenticationResult): Account {
  const { User, AccessToken, ServerId } = result
  if (!User?.Id || !AccessToken || !ServerId) throw new AccountError('incomplete')
  // The user must come from the server that answered.
  if (
    User.ServerId &&
    User.ServerId.replace(/-/g, '').toLowerCase() !== ServerId.replace(/-/g, '').toLowerCase()
  )
    throw new AccountError('incomplete')
  return {
    name: User.Name ?? '',
    server: api.basePath,
    userId: User.Id,
    key: JSON.stringify([api.basePath, ServerId, User.Id]),
    device: api.deviceInfo.id,
    token: AccessToken,
    canDownload: User.Policy?.EnableContentDownloading === true,
  }
}

/** Ends a server session (best effort, at most 5 s). Never through an active session's client. */
async function endServerSession(server: string, device: string, token: string) {
  try {
    const api = client(server, device, token)
    api.axiosInstance.defaults.timeout = 5000
    await getSessionApi(api).reportSessionEnded()
  } catch {
    // Best effort: the server drops unused sessions on its own.
  }
}

// A sign-in that started before the last account change no longer changes anything.
let attempts = 0
let staleUpTo = 0
/** Call before a sign-in request; pass the number to [signIn]. */
export const beginSignIn = () => ++attempts
function settle() {
  staleUpTo = attempts
}

/** The PIN-protected saved sign-ins of [a]'s account: the same address or another one of its server. */
const protectedOf = (list: Account[], a: { key: string }) =>
  list.filter((old) => old.lock && (old.key === a.key || sameUser(old, a)))

// Do not let a prompt that stayed open in one tab replace a newer login in another.
const promptedLocks = new WeakMap<AuthenticationResult, string>()

/** Add a missing address with the PIN. For an existing address use its saved unlock form. */
export function pinRequired(api: Api, result: AuthenticationResult): boolean {
  try {
    const next = account(api, result)
    const locks = protectedOf(load().list, next)
    if (!locks.length || locks.some((a) => a.key === next.key)) return false
    promptedLocks.set(result, JSON.stringify(locks))
    return true
  } catch {
    return false
  }
}

/**
 * Saves a sign-in the server confirmed and makes it active. Refused without saving: an outdated
 * attempt (`changed`), an incomplete answer, and an account that is saved with a PIN (`locked`).
 * The server session of a refused sign-in is ended again; a replaced sign-in of the same account
 * is ended after the new one was saved (a protected one only if its token was opened with [pin]).
 *
 * With [pin], an account that is saved with a PIN is signed in again: the PIN must open every
 * protected sign-in of the account here, and the new one is saved sealed with it, never as a plain
 * token. This is how an address whose sign-in was removed or set aside is added back. A wrong PIN
 * throws `pin` and keeps the server session, so the caller can ask again or [discard] it. Without
 * any protected sign-in left (e.g. removed in another tab) it throws `changed`.
 */
export async function signIn(
  api: Api,
  result: AuthenticationResult,
  attempt: number,
  pin?: string,
): Promise<Account> {
  let replaced: Account | undefined
  let replacedToken = ''
  let a: Account | undefined
  let saved: Account | undefined
  try {
    if (attempt <= staleUpTo) throw new AccountError('changed')
    a = account(api, result)
    const locks = protectedOf(load().list, a)
    const expected = promptedLocks.get(result)
    if (expected !== undefined && expected !== JSON.stringify(locks)) throw new AccountError('changed')
    const opened = new Map<string, string>()
    saved = a
    if (locks.length) {
      if (pin === undefined) throw new AccountError('locked')
      for (const old of locks) opened.set(old.key, await openLock(old.key, old.lock!, pin))
      saved = { ...a, token: '', lock: await seal(a.key, a.token, pin) }
    } else if (pin !== undefined) throw new AccountError('changed')
    // The PIN was checked against these locks; anything changed in the meantime wins.
    if (attempt <= staleUpTo) throw new AccountError('changed')
    const { list } = load()
    if (JSON.stringify(protectedOf(list, a)) !== JSON.stringify(locks)) throw new AccountError('changed')
    const index = list.findIndex((old) => old.key === a!.key)
    replaced = list[index]
    replacedToken = replaced?.lock ? (opened.get(replaced.key) ?? '') : (replaced?.token ?? '')
    const next = index < 0 ? [...list, saved] : list.map((old, i) => (i === index ? saved! : old))
    save(next, a.key)
    staleUpTo = Math.max(staleUpTo, attempt)
  } catch (error) {
    // After a wrong PIN the caller may ask again; it discards the answer otherwise.
    if (result.AccessToken && problem(error) !== 'pin')
      void endServerSession(api.basePath, api.deviceInfo.id, result.AccessToken)
    throw error
  }
  if (replaced && replaced.device !== a.device && replacedToken)
    void endServerSession(replaced.server, replaced.device, replacedToken)
  // A protected sign-in keeps its token only in memory, as after [unlock].
  return { ...saved, token: a.token }
}

/** Ends the server session of a sign-in that is not used (cancelled while the answer arrived). */
export function discard(api: Api, result: AuthenticationResult) {
  if (result.AccessToken) void endServerSession(api.basePath, api.deviceInfo.id, result.AccessToken)
}

/** Opens a saved account without a PIN. Throws `changed` if it is gone, replaced or protected now. */
export function open(a: Account): Account {
  const { list } = load()
  const saved = list.find((old) => sameSignIn(old, a))
  if (!saved || saved.lock) throw new AccountError('changed')
  save(list, saved.key)
  settle()
  return saved
}

/** Opens a PIN-protected account. The account stays protected on disk. */
export async function unlock(a: Account, pin: string): Promise<Account> {
  const saved = load().list.find((old) => sameSignIn(old, a))
  if (!saved) throw new AccountError('changed')
  if (!saved.lock) return open(saved)
  const token = await openLock(saved.key, saved.lock, pin)
  // The PIN was checked against this lock; a changed or removed account is not opened.
  const { list } = load()
  const now = list.find((old) => sameSignIn(old, a))
  if (!now || JSON.stringify(now.lock) !== JSON.stringify(saved.lock)) throw new AccountError('changed')
  save(list, now.key)
  settle()
  return { ...now, token }
}

/**
 * Back to the account picker without signing out. Another tab may have opened another account or a
 * newer sign-in of this one in the meantime; that one stays active. Not saving only means the next
 * start opens this account again.
 */
export function leave(a: Account) {
  settle()
  try {
    const { list, active } = load()
    const saved = list.find((old) => old.key === a.key)
    if (active === a.key && (!saved || sameSignIn(saved, a))) localStorage.removeItem(activeKey)
  } catch {
    // See above.
  }
}

/** Removes [a]'s own entry (not a newer sign-in of the same account). False if there was none. */
function removeOwn(a: Account): boolean {
  const { list, active } = load()
  if (!list.some((old) => sameSignIn(old, a))) return false
  save(
    list.filter((old) => !sameSignIn(old, a)),
    active === a.key ? null : undefined,
  )
  return true
}

/**
 * Removes the signed-in account from this browser and then ends its server session. Throws
 * `storage` at once (before anything is sent) if the removal cannot be saved; the account then stays signed in and the server is not
 * asked. A newer sign-in of the same account (e.g. from another tab) stays.
 */
export function signOut(a: Account): Promise<void> {
  removeOwn(a)
  settle()
  return a.token ? endServerSession(a.server, a.device, a.token) : Promise.resolve()
}

/**
 * Removes a saved account from the account picker after the user confirmed it. With a plain token
 * its server session is ended too; a PIN-protected token cannot be read without the PIN, so its
 * device stays listed on the server. Throws `changed` if the entry was replaced or removed in the
 * meantime and `storage` if the removal cannot be saved.
 */
export async function removeAccount(a: Account) {
  const saved = load().list.find((old) => sameSignIn(old, a))
  if (!saved || !removeOwn(saved)) throw new AccountError('changed')
  settle()
  if (saved.token) await endServerSession(saved.server, saved.device, saved.token)
}

/**
 * The server rejected [a]'s token: forget this sign-in. True if it was still saved (then the user
 * is told the session expired); a newer sign-in of the same account stays. If the removal cannot be
 * saved the account stays listed.
 */
export function expire(a: Account): boolean {
  settle()
  try {
    return removeOwn(a)
  } catch {
    return true
  }
}

// Only the PIN change started last is saved.
let pinChanges = 0
/**
 * Protects the signed-in account's saved token with [pin] (4 to 12 digits), or removes the PIN with
 * an empty one. With a PIN only the encrypted token is saved, and the recovery copy of damaged
 * account data keeps no plain token of this user either (other accounts keep theirs). A later
 * change, a sign-out or another change of the saved account in the meantime wins (`changed`).
 * Throws `storage`, without setting the PIN, if the recovery copy cannot be cleaned.
 *
 * Plain sign-ins of the same account through other addresses are sealed too. Its protected
 * sign-ins through other addresses (see [otherProtectedAddresses]) can only be opened with the
 * current PIN, and the old PIN must stop working:
 * - With [current], every protected sign-in of the account must open with it (else `pin`, nothing
 *   changed); they are then all sealed with the new PIN, or saved plain when the PIN is removed.
 * - Without it, those other sign-ins are removed from this browser. Their downloads and progress
 *   stay on this device under their address and show again after signing in through that address
 *   (with the PIN, see [signIn]). Callers warn about this first.
 */
export async function protect(session: Session, pin: string, current?: string) {
  if (pin && !isValidPin(pin)) throw new AccountError('pin-format')
  const own = { key: session.key, device: session.api.deviceInfo.id }
  const token = session.api.accessToken
  const change = ++pinChanges
  const initial = load().list
  const before = initial.find((a) => sameSignIn(a, own))
  if (!before || !token || closed.has(session)) throw new AccountError('changed')
  // Each address has its own token and key. Seal all existing plain sign-ins of this
  // account, just as a new plain sign-in through a different address would be refused.
  const targets = (list: Account[]) => list.filter((a) => sameSignIn(a, own) || sameUser(a, before))
  const previous = targets(initial)
  const changes = new Map<string, Account>()
  const tokens: string[] = []
  for (const a of previous) {
    const isOwn = sameSignIn(a, own)
    // The current PIN is checked against every lock, also this sign-in's own.
    const opened = a.lock && current !== undefined ? await openLock(a.key, a.lock, current) : undefined
    // Without the current PIN a sealed other address cannot be resealed: it is removed below.
    if (!isOwn && a.lock && opened === undefined) continue
    const { lock: _old, ...plain } = a
    const secret = isOwn ? token : (opened ?? a.token)
    if (!pin) {
      changes.set(a.key, { ...plain, token: secret })
      continue
    }
    tokens.push(secret)
    changes.set(a.key, { ...plain, token: '', lock: await seal(a.key, secret, pin) })
  }
  if (change !== pinChanges || closed.has(session)) throw new AccountError('changed')
  const { list } = load()
  const currentTargets = targets(list)
  if (JSON.stringify(currentTargets) !== JSON.stringify(previous)) throw new AccountError('changed')
  // Clean the copy first. A failed account write still leaves the active sign-in usable.
  if (pin) redactCopy(list, { userId: before.userId, serverId: keyParts(before.key)?.[1] ?? null, tokens })
  save(list.flatMap((a) => changes.get(a.key) ?? (currentTargets.includes(a) ? [] : [a])))
}
/**
 * The addresses through which the signed-in account is also saved with a PIN in this browser.
 * Changing or removing the PIN keeps them only with the current PIN; see [protect].
 */
export function otherProtectedAddresses(session: Session): string[] {
  const own = { key: session.key, device: session.api.deviceInfo.id }
  return accounts()
    .filter((a) => a.lock && !sameSignIn(a, own) && a.key !== own.key && sameUser(a, own))
    .map((a) => a.server)
}
/** Whether the signed-in account is saved with a PIN in this browser. */
export function isProtected(session: Session) {
  return !!accounts().find((a) => sameSignIn(a, { key: session.key, device: session.api.deviceInfo.id }))
    ?.lock
}

/**
 * Lets the device that shows [code] sign in as [session]'s user. Not through the session's own
 * client: the server answers 401 when Quick Connect is disabled, and that must not sign the user out.
 */
export async function approveQuickConnect(session: Session, code: string) {
  const digits = code.replace(/\s/g, '')
  if (!/^[0-9]{6}$/.test(digits)) throw new AccountError('quick-connect-code')
  if (closed.has(session)) throw new AccountError('changed')
  const api = client(session.server, session.api.deviceInfo.id, session.api.accessToken)
  let approved: boolean
  try {
    approved = (
      await getAuthenticationApi(api).authorizeQuickConnect({ code: digits, userId: session.userId })
    ).data
  } catch (error) {
    const status = axios.isAxiosError(error) ? error.response?.status : undefined
    if (status === 401 || status === 403) throw new AccountError('quick-connect-disabled')
    if (status === 400 || status === 404) throw new AccountError('quick-connect-code')
    throw new AccountError('unreachable')
  }
  if (approved !== true) throw new AccountError('quick-connect-code')
}

const closed = new WeakSet<Session>()
/**
 * A session for a saved account. A 401 calls [onExpired] once, and only while the session is open:
 * a late answer after a sign-out or account switch changes nothing.
 */
export function connect(a: Account, onExpired: () => void): Session {
  const api = client(a.server, a.device, a.token)
  const session: Session = {
    api,
    name: a.name,
    server: a.server,
    userId: a.userId,
    key: a.key,
    canDownload: a.canDownload,
  }
  api.axiosInstance.interceptors.response.use(undefined, (error) => {
    if (axios.isAxiosError(error) && error.response?.status === 401 && !closed.has(session)) {
      closed.add(session)
      onExpired()
    }
    return Promise.reject(error)
  })
  return session
}
/** Ends [session] in this tab: later answers to its requests no longer sign anyone out. */
export function disconnect(session: Session) {
  closed.add(session)
}
