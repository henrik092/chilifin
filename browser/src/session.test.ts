import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import axios, { type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import { getUserViewApi } from '@jellyfin/sdk/lib/utils/api/user-view-api'
import * as tabA from './session'
import type { Account } from './session'

// Synthetic values only: no real server, user or token, and no network (every request is answered here).
const origin = 'https://media.test'
const other = 'https://other-address.test'
const serverId = 'f00dfeed0000000000000000000000aa'
type Sent = { method: string; path: string; token: string; params: Record<string, unknown> }
let sent: Sent[]
let answer: (r: Sent) => { status: number; data?: unknown }
let store: Map<string, string>
let failWrites: (key: string) => boolean
const adapter = axios.defaults.adapter
let fake: AxiosAdapter
const problemOf = (action: () => unknown) => {
  try {
    action()
  } catch (error) {
    return tabA.problem(error)
  }
}

beforeEach(() => {
  sent = []
  answer = () => ({ status: 204 })
  store = new Map()
  failWrites = () => false
  vi.stubGlobal('navigator', { languages: ['en'] })
  vi.stubGlobal('localStorage', {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => {
      if (failWrites(k)) throw new DOMException('quota', 'QuotaExceededError')
      store.set(k, String(v))
    },
    removeItem: (k: string) => {
      if (failWrites(k)) throw new DOMException('quota', 'QuotaExceededError')
      store.delete(k)
    },
  })
  fake = (async (config: InternalAxiosRequestConfig) => {
    const url = new URL(config.url!, config.baseURL)
    const auth = String(config.headers?.Authorization ?? '')
    const r: Sent = {
      method: String(config.method).toUpperCase(),
      path: url.pathname,
      token: /Token="([^"]*)"/.exec(auth)?.[1] ?? '',
      params: { ...Object.fromEntries(url.searchParams), ...(config.params ?? {}) },
    }
    sent.push(r)
    const { status, data } = answer(r)
    const response = { data, status, statusText: String(status), headers: {}, config }
    if (status >= 400)
      throw new axios.AxiosError('status ' + status, 'ERR_BAD_RESPONSE', config, undefined, response)
    return response
  }) as AxiosAdapter
  axios.defaults.adapter = fake
})
afterEach(() => {
  axios.defaults.adapter = adapter
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

const flush = () => new Promise((resolve) => setTimeout(resolve, 0))
const saved = (): Account[] => JSON.parse(store.get('chili.accounts') ?? '[]')
const logouts = () => sent.filter((r) => r.path === '/Sessions/Logout').map((r) => r.token)
function result(
  user: string,
  token: string,
  extra: Partial<AuthenticationResult> = {},
): AuthenticationResult {
  return {
    AccessToken: token,
    ServerId: serverId,
    User: { Id: 'user-' + user, Name: user, Policy: { EnableContentDownloading: true } as never },
    ...extra,
  }
}
/** Signs in through [tab] as the login screen does. */
async function signIn(
  user: string,
  token: string,
  tab = tabA,
  server = origin,
  extra?: Partial<AuthenticationResult>,
) {
  const attempt = tab.beginSignIn()
  const api = tab.client(server)
  return tab.signIn(api, result(user, token, extra), attempt)
}
async function protectedAccount(user: string, token: string, pin: string, tab = tabA) {
  const a = await signIn(user, token, tab)
  const session = tab.connect(a, () => {})
  await tab.protect(session, pin)
  return { a, session }
}
/** A second browser tab: its own module state, the same localStorage. */
async function otherTab(): Promise<typeof tabA> {
  vi.resetModules()
  // The fresh modules bring their own axios; it answers through the same fake, never the network.
  ;(await import('axios')).default.defaults.adapter = fake
  return import('./session')
}

describe('signing in again', () => {
  it('refuses to replace a PIN-protected account with a plain token and ends the new server session', async () => {
    const { a } = await protectedAccount('Ada', 'synthetic-old', '2468')
    const before = store.get('chili.accounts')
    await expect(signIn('Ada', 'synthetic-new')).rejects.toMatchObject({ problem: 'locked' })
    expect(store.get('chili.accounts')).toBe(before)
    expect(saved()[0].lock).toBeDefined()
    expect([...store.values()].join()).not.toContain('synthetic')
    await flush()
    expect(logouts()).toEqual(['synthetic-new'])
    // Still opens only with the PIN.
    expect(tabA.activeAccount()).toBeUndefined()
    expect((await tabA.unlock(a, '2468')).token).toBe('synthetic-old')
  })
  it('also refuses it through another address of the same server', async () => {
    await protectedAccount('Ada', 'synthetic-old', '2468')
    await expect(signIn('Ada', 'synthetic-new', tabA, other)).rejects.toMatchObject({ problem: 'locked' })
    expect(saved()).toHaveLength(1)
  })
  it('replaces a plain sign-in in place and ends the replaced server session', async () => {
    await signIn('Ada', 'synthetic-1')
    await signIn('Bo', 'synthetic-2')
    const again = await signIn('Ada', 'synthetic-3')
    expect(saved().map((a) => [a.name, a.token])).toEqual([
      ['Ada', 'synthetic-3'],
      ['Bo', 'synthetic-2'],
    ])
    expect(store.get('chili.active')).toBe(again.key)
    await flush()
    expect(logouts()).toEqual(['synthetic-1'])
  })
  it('refuses an answer without server id or with a user of another server', async () => {
    await expect(signIn('Ada', 'synthetic-1', tabA, origin, { ServerId: null })).rejects.toMatchObject({
      problem: 'incomplete',
    })
    await expect(
      signIn('Ada', 'synthetic-2', tabA, origin, {
        User: { Id: 'user-Ada', Name: 'Ada', ServerId: 'another-server' } as never,
      }),
    ).rejects.toMatchObject({ problem: 'incomplete' })
    expect(store.has('chili.accounts')).toBe(false)
    await flush()
    expect(logouts()).toEqual(['synthetic-1', 'synthetic-2'])
  })
  it('drops a sign-in that started before the account was switched', async () => {
    const bo = await signIn('Bo', 'synthetic-1')
    const attempt = tabA.beginSignIn()
    tabA.open(bo)
    await expect(
      tabA.signIn(tabA.client(origin), result('Ada', 'synthetic-2'), attempt),
    ).rejects.toMatchObject({
      problem: 'changed',
    })
    expect(saved().map((a) => a.name)).toEqual(['Bo'])
  })
})

describe('damaged storage', () => {
  it('sets unreadable data aside instead of overwriting it', async () => {
    store.set('chili.accounts', '{not json')
    expect(tabA.accounts()).toEqual([])
    expect(tabA.activeAccount()).toBeUndefined()
    expect(tabA.accountsProblem()).toBe(true)
    await signIn('Ada', 'synthetic-1')
    expect(store.get(tabA.damagedKey)).toBe('{not json')
    expect(saved().map((a) => a.name)).toEqual(['Ada'])
  })
  it('does not crash on valid JSON of the wrong shape', () => {
    store.set('chili.accounts', '{"key":"x"}')
    store.set('chili.active', 'x')
    expect(tabA.activeAccount()).toBeUndefined()
    expect(tabA.accounts()).toEqual([])
  })
  it('never uses entries whose parts do not belong together', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const forged = { ...ada, server: other, device: 'd2' } // key still names the first address
    const noToken = {
      ...ada,
      key: JSON.stringify([origin, serverId, 'user-Cy']),
      userId: 'user-Cy',
      token: '',
    }
    const brokenLock = {
      ...ada,
      key: JSON.stringify([origin, serverId, 'user-Di']),
      userId: 'user-Di',
      lock: { salt: [1] },
    }
    store.set('chili.accounts', JSON.stringify([ada, forged, noToken, brokenLock, ada]))
    expect(tabA.accounts().map((a) => a.name)).toEqual(['Ada'])
    expect(tabA.accountsProblem()).toBe(true)
  })
  it('keeps no plain token next to a PIN lock', async () => {
    const { a } = await protectedAccount('Ada', 'synthetic-1', '2468')
    store.set('chili.accounts', JSON.stringify([{ ...saved()[0], token: 'synthetic-1' }]))
    expect(tabA.accounts()[0].token).toBe('')
    await signIn('Bo', 'synthetic-2')
    expect(store.get('chili.accounts')).not.toContain('synthetic-1')
    expect((await tabA.unlock(a, '2468')).token).toBe('synthetic-1')
  })
})

describe('recovery copies and PINs', () => {
  const everything = () => [...store.values()].join('\n')
  const copy = () => store.get(tabA.damagedKey) ?? ''
  it('setting a PIN removes the account tokens from an existing copy and keeps other accounts', async () => {
    const ada = await signIn('Ada', 'synthetic-ada')
    const bo = await signIn('Bo', 'synthetic-bo')
    // A copy from before this rule: an older sign-in of Ada, Bo and an unusable entry.
    const older = { ...ada, device: 'old-device', token: 'synthetic-ada-older' }
    store.set(tabA.damagedKey, JSON.stringify([older, bo, { broken: true }]))
    const session = tabA.connect(ada, () => {})
    await tabA.protect(session, '2468')
    expect(everything()).not.toContain('synthetic-ada')
    expect(JSON.parse(copy())).toEqual([{ ...older, token: '' }, bo, { broken: true }])
    // Changing the PIN again keeps it so.
    await tabA.protect(session, '1357')
    expect(everything()).not.toContain('synthetic-ada')
    expect((await tabA.unlock(ada, '1357')).token).toBe('synthetic-ada')
  })
  it('protects existing sign-ins to the same account through another address', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const alias = await signIn('Ada', 'synthetic-2', tabA, other)
    const bo = await signIn('Bo', 'synthetic-10')
    store.set(tabA.damagedKey, JSON.stringify([ada, alias, bo]))
    await tabA.protect(
      tabA.connect(ada, () => {}),
      '2468',
    )
    expect(saved().map((a) => a.token)).toEqual(['', '', bo.token])
    expect(JSON.parse(copy())[2]).toEqual(bo)
    expect((await tabA.unlock(alias, '2468')).token).toBe('synthetic-2')
    expect((await tabA.unlock(ada, '2468')).token).toBe('synthetic-1')
  })
  it.each(['', '1357'])('retires old alias locks when setting the PIN to "%s"', async (pin) => {
    const ada = await signIn('Ada', 'synthetic-1')
    const alias = await signIn('Ada', 'synthetic-2', tabA, other)
    const bo = await signIn('Bo', 'synthetic-10')
    const session = tabA.connect(ada, () => {})
    await tabA.protect(session, '2468')
    await tabA.protect(session, pin)
    await expect(tabA.unlock(alias, '2468')).rejects.toMatchObject({ problem: 'changed' })
    expect(saved().map((a) => a.token)).toEqual([pin ? '' : ada.token, bo.token])
    expect((await tabA.unlock(ada, pin)).token).toBe(ada.token)
  })
  it('also cleans a copy that is not readable JSON', async () => {
    const ada = await signIn('Ada', 'synthetic-ada')
    const cut = `[${JSON.stringify({ ...ada, token: 'synthetic-bo' }).replace(/user-Ada/g, 'user-Bo')},{"userId":"user-Ada","token":"synthetic-ada-older","name":"Ad`
    store.set(tabA.damagedKey, cut + ' synthetic-ada')
    await tabA.protect(
      tabA.connect(ada, () => {}),
      '2468',
    )
    expect(everything()).not.toContain('synthetic-ada')
    expect(copy()).toContain('"token":"synthetic-bo"')
    expect(copy()).toContain('"name":"Ad')
  })
  it('a copy made after the PIN was set keeps no plain token of the account', async () => {
    const { a } = await protectedAccount('Ada', 'synthetic-ada', '2468')
    const bo = await signIn('Bo', 'synthetic-bo')
    // Damaged data written later (e.g. by another version): a plain duplicate of Ada.
    const [locked] = saved()
    store.set('chili.accounts', JSON.stringify([locked, bo, { ...a, token: 'synthetic-ada', device: 'd2' }]))
    expect(tabA.accounts().map((x) => x.name)).toEqual(['Ada', 'Bo'])
    expect(tabA.accountsProblem()).toBe(true)
    expect(everything()).not.toContain('synthetic-ada')
    expect(copy()).toContain('synthetic-bo')
    expect((await tabA.unlock(a, '2468')).token).toBe('synthetic-ada')
  })
  it('cleans an existing copy for an account that is already protected', async () => {
    const { a } = await protectedAccount('Ada', 'synthetic-ada', '2468')
    store.set(tabA.damagedKey, JSON.stringify([{ ...a, token: 'synthetic-ada-older' }]))
    tabA.accounts()
    expect(everything()).not.toContain('synthetic-ada')
  })
  it('does not set the PIN when the copy cannot be cleaned', async () => {
    const ada = await signIn('Ada', 'synthetic-ada')
    store.set(tabA.damagedKey, JSON.stringify([{ ...ada, token: 'synthetic-ada-older' }]))
    const before = new Map(store)
    failWrites = (k) => k === tabA.damagedKey
    const session = tabA.connect(ada, () => {})
    await expect(tabA.protect(session, '2468')).rejects.toMatchObject({ problem: 'storage' })
    expect(store).toEqual(before)
    expect(tabA.isProtected(session)).toBe(false)
  })
})

describe('failed storage', () => {
  it('changes nothing and ends the new server session when a sign-in cannot be saved', async () => {
    await signIn('Ada', 'synthetic-1')
    const before = new Map(store)
    failWrites = () => true
    await expect(signIn('Bo', 'synthetic-2')).rejects.toMatchObject({ problem: 'storage' })
    expect(store).toEqual(before)
    await flush()
    expect(logouts()).toEqual(['synthetic-2'])
  })
  it('restores the accounts when the active account cannot be saved', async () => {
    await signIn('Ada', 'synthetic-1')
    const before = new Map(store)
    failWrites = (k) => k === 'chili.active'
    await expect(signIn('Bo', 'synthetic-2')).rejects.toMatchObject({ problem: 'storage' })
    expect(store).toEqual(before)
  })
  it('keeps the account signed in and asks no server when a sign-out cannot be saved', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    failWrites = () => true
    expect(problemOf(() => tabA.signOut(ada))).toBe('storage')
    await flush()
    expect(logouts()).toEqual([])
    expect(tabA.activeAccount()?.token).toBe('synthetic-1')
  })
  it('keeps damaged data that cannot be set aside', async () => {
    store.set('chili.accounts', '[{"broken":true}]')
    failWrites = (k) => k === tabA.damagedKey
    await expect(signIn('Ada', 'synthetic-1')).rejects.toMatchObject({ problem: 'storage' })
    expect(store.get('chili.accounts')).toBe('[{"broken":true}]')
  })
  it('does not lose the PIN when protecting cannot be saved', async () => {
    const { session } = await protectedAccount('Ada', 'synthetic-1', '2468')
    const before = store.get('chili.accounts')
    failWrites = () => true
    await expect(tabA.protect(session, '')).rejects.toMatchObject({ problem: 'storage' })
    expect(store.get('chili.accounts')).toBe(before)
  })
})

describe('several tabs', () => {
  it('does not bring back an account that another tab signed out', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const b = await otherTab()
    void b.signOut(ada)
    expect(problemOf(() => tabA.open(ada))).toBe('changed')
    expect(saved()).toEqual([])
  })
  it('signing out keeps a newer sign-in of the same account from another tab', async () => {
    const old = await signIn('Ada', 'synthetic-1')
    const b = await otherTab()
    const newer = await signIn('Ada', 'synthetic-2', b)
    await tabA.signOut(old)
    expect(saved().map((a) => a.token)).toEqual(['synthetic-2'])
    expect(store.get('chili.active')).toBe(newer.key)
    expect(tabA.expire(old)).toBe(false)
    expect(saved()).toHaveLength(1)
  })
  it('switching accounts keeps the account another tab opened', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const b = await otherTab()
    const bo = await signIn('Bo', 'synthetic-2', b)
    tabA.leave(ada)
    expect(store.get('chili.active')).toBe(bo.key)
    b.leave(bo)
    expect(store.has('chili.active')).toBe(false)
  })
  it('does not save a PIN over a sign-in made in another tab meanwhile', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const session = tabA.connect(ada, () => {})
    const b = await otherTab()
    const pending = tabA.protect(session, '1357') // key derivation takes far longer than the sign-in
    await signIn('Ada', 'synthetic-2', b)
    await expect(pending).rejects.toMatchObject({ problem: 'changed' })
    expect(saved()).toMatchObject([{ token: 'synthetic-2' }])
    expect(saved()[0].lock).toBeUndefined()
  })
  it('does not save a PIN over a PIN changed in another tab meanwhile', async () => {
    const { a, session } = await protectedAccount('Ada', 'synthetic-1', '2468')
    const pending = tabA.protect(session, '1357')
    // Another tab saves a different lock for the same sign-in.
    const [entry] = saved()
    store.set(
      'chili.accounts',
      JSON.stringify([{ ...entry, lock: { ...entry.lock, iv: Array(12).fill(7) } }]),
    )
    await expect(pending).rejects.toMatchObject({ problem: 'changed' })
    expect(saved()[0].lock!.iv).toEqual(Array(12).fill(7))
    await expect(tabA.unlock(a, '1357')).rejects.toMatchObject({ problem: 'pin' })
  })
  it('saves only the PIN change started last', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const session = tabA.connect(ada, () => {})
    // The later change finishes last here, so an earlier one cannot win by finishing first.
    const importKey = crypto.subtle.importKey.bind(crypto.subtle) as (
      ...args: unknown[]
    ) => Promise<CryptoKey>
    let release!: () => void
    const gate = new Promise<void>((resolve) => (release = resolve))
    vi.spyOn(crypto.subtle, 'importKey').mockImplementation((async (...args: unknown[]) => {
      if (new TextDecoder().decode(args[1] as Uint8Array) === '2468') await gate
      return importKey(...args)
    }) as never)
    const first = tabA.protect(session, '1357')
    const second = tabA.protect(session, '2468')
    await expect(first).rejects.toMatchObject({ problem: 'changed' })
    release()
    await second
    await expect(tabA.unlock(ada, '1357')).rejects.toMatchObject({ problem: 'pin' })
    expect((await tabA.unlock(ada, '2468')).token).toBe('synthetic-1')
  })
  it('does not open an account that was removed or re-locked while its PIN was checked', async () => {
    const { a } = await protectedAccount('Ada', 'synthetic-1', '2468')
    const [entry] = saved()
    let pending = tabA.unlock(a, '2468')
    store.set(
      'chili.accounts',
      JSON.stringify([{ ...entry, lock: { ...entry.lock, salt: Array(16).fill(3) } }]),
    )
    await expect(pending).rejects.toMatchObject({ problem: 'changed' })
    store.set('chili.accounts', JSON.stringify([entry]))
    const b = await otherTab()
    pending = tabA.unlock(a, '2468')
    void b.signOut(a)
    await expect(pending).rejects.toMatchObject({ problem: 'changed' })
    expect(saved()).toEqual([])
  })
})

describe('late answers', () => {
  it('a 401 signs out only the open session, once', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    answer = (r) => ({ status: r.path === '/UserViews' ? 401 : 204 })
    const expired = vi.fn()
    const session = tabA.connect(ada, expired)
    await expect(getUserViewApi(session.api).getUserViews()).rejects.toThrow()
    await expect(getUserViewApi(session.api).getUserViews()).rejects.toThrow()
    expect(expired).toHaveBeenCalledTimes(1)
    expect(tabA.expire(ada)).toBe(true)
    expect(saved()).toEqual([])
  })
  it('a 401 after a switch or sign-out changes nothing', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const expired = vi.fn()
    const session = tabA.connect(ada, expired)
    let release!: () => void
    const late = new Promise<void>((resolve) => (release = resolve))
    answer = () => ({ status: 401 })
    const request = (async () => {
      await late
      return getUserViewApi(session.api).getUserViews()
    })()
    tabA.leave(ada)
    tabA.disconnect(session)
    release()
    await expect(request).rejects.toThrow()
    expect(expired).not.toHaveBeenCalled()
    expect(saved()).toHaveLength(1)
  })
  it('a 403 keeps the session', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    answer = () => ({ status: 403 })
    const expired = vi.fn()
    await expect(getUserViewApi(tabA.connect(ada, expired).api).getUserViews()).rejects.toThrow()
    expect(expired).not.toHaveBeenCalled()
  })
})

describe('Quick Connect approval', () => {
  it('approves with the account token and user', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    answer = () => ({ status: 200, data: true })
    await tabA.approveQuickConnect(
      tabA.connect(ada, () => {}),
      '123 456',
    )
    expect(sent.at(-1)).toMatchObject({
      path: '/QuickConnect/Authorize',
      token: 'synthetic-1',
      params: { code: '123456', userId: 'user-Ada' },
    })
  })
  it('a 401 for disabled Quick Connect does not sign the user out', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    answer = () => ({ status: 401 })
    const expired = vi.fn()
    await expect(tabA.approveQuickConnect(tabA.connect(ada, expired), '123456')).rejects.toMatchObject({
      problem: 'quick-connect-disabled',
    })
    expect(expired).not.toHaveBeenCalled()
    expect(saved()).toHaveLength(1)
  })
  it('rejects malformed, unknown and outdated codes', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const session = tabA.connect(ada, () => {})
    const before = sent.length
    await expect(tabA.approveQuickConnect(session, '12ab56')).rejects.toMatchObject({
      problem: 'quick-connect-code',
    })
    expect(sent.length).toBe(before)
    answer = () => ({ status: 200, data: false })
    await expect(tabA.approveQuickConnect(session, '123456')).rejects.toMatchObject({
      problem: 'quick-connect-code',
    })
    answer = () => ({ status: 404 })
    await expect(tabA.approveQuickConnect(session, '123456')).rejects.toMatchObject({
      problem: 'quick-connect-code',
    })
    tabA.disconnect(session)
    await expect(tabA.approveQuickConnect(session, '123456')).rejects.toMatchObject({ problem: 'changed' })
  })
})

describe('PIN and removal', () => {
  it('protects, opens only with the PIN and removes the PIN again', async () => {
    const { a, session } = await protectedAccount('Ada', 'synthetic-1', '2468')
    expect(tabA.isProtected(session)).toBe(true)
    expect(store.get('chili.accounts')).not.toContain('synthetic-1')
    expect(problemOf(() => tabA.open(a))).toBe('changed')
    await expect(tabA.unlock(a, '1111')).rejects.toMatchObject({ problem: 'pin' })
    await tabA.protect(session, '')
    expect(tabA.isProtected(session)).toBe(false)
    expect(saved()[0].token).toBe('synthetic-1')
  })
  it('accepts only 4 to 12 digits', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const session = tabA.connect(ada, () => {})
    for (const pin of ['123', '12a4', '1234567890123'])
      await expect(tabA.protect(session, pin)).rejects.toMatchObject({ problem: 'pin-format' })
    expect(tabA.isProtected(session)).toBe(false)
  })
  it('removing a saved account ends its server session if the token is readable', async () => {
    const ada = await signIn('Ada', 'synthetic-1')
    const { a: bo } = await protectedAccount('Bo', 'synthetic-2', '2468')
    await tabA.removeAccount(bo)
    await tabA.removeAccount(ada)
    expect(saved()).toEqual([])
    expect(store.has('chili.active')).toBe(false)
    expect(logouts()).toEqual(['synthetic-1'])
  })
  it('does not remove a newer sign-in that replaced the confirmed one', async () => {
    const old = await signIn('Ada', 'synthetic-1')
    await signIn('Ada', 'synthetic-2', await otherTab())
    await expect(tabA.removeAccount(old)).rejects.toMatchObject({ problem: 'changed' })
    expect(saved().map((a) => a.token)).toEqual(['synthetic-2'])
  })
})
