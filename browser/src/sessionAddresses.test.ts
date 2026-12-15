import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import axios, { type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import * as tabA from './session'
import type { Account } from './session'

// One Jellyfin account saved through two addresses of the same server, with a PIN.
// Synthetic values only: no real server, user or token, and no network.
const home = 'https://media.test'
const away = 'https://other-address.test'
const serverId = 'f00dfeed0000000000000000000000aa'
const otherServerId = 'f00dfeed0000000000000000000000bb'
type Sent = { path: string; token: string }
let sent: Sent[]
let store: Map<string, string>
const adapter = axios.defaults.adapter
let fake: AxiosAdapter

beforeEach(() => {
  sent = []
  store = new Map()
  vi.stubGlobal('navigator', { languages: ['en'] })
  vi.stubGlobal('localStorage', {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => store.set(k, String(v)),
    removeItem: (k: string) => store.delete(k),
  })
  fake = (async (config: InternalAxiosRequestConfig) => {
    const auth = String(config.headers?.Authorization ?? '')
    sent.push({
      path: new URL(config.url!, config.baseURL).pathname,
      token: /Token="([^"]*)"/.exec(auth)?.[1] ?? '',
    })
    return { data: undefined, status: 204, statusText: '204', headers: {}, config }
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
const everything = () => [...store.values()].join('\n')
const logouts = () => sent.filter((r) => r.path === '/Sessions/Logout').map((r) => r.token)
function result(user: string, token: string, server = serverId): AuthenticationResult {
  return { AccessToken: token, ServerId: server, User: { Id: 'user-' + user, Name: user } }
}
/** A server answer that is not saved yet, as the login screen holds it while it asks for the PIN. */
function answer(user: string, token: string, address = home, server = serverId, tab = tabA) {
  return { attempt: tab.beginSignIn(), api: tab.client(address), result: result(user, token, server) }
}
async function signIn(user: string, token: string, address = home, pin?: string, server = serverId) {
  const { attempt, api, result } = answer(user, token, address, server)
  return tabA.signIn(api, result, attempt, pin)
}
/** Ada through both addresses, sealed with 2468 as a PIN set while both were saved. */
async function adaOnBothAddresses() {
  const ada = await signIn('Ada', 'synthetic-home')
  const alias = await signIn('Ada', 'synthetic-away', away)
  const bo = await signIn('Bo', 'synthetic-bo')
  const session = tabA.connect(ada, () => {})
  await tabA.protect(session, '2468')
  return { ada, alias, bo, session }
}

describe('changing the PIN of an account saved through two addresses', () => {
  it('names the other protected address, and only that of the same account', async () => {
    const { session } = await adaOnBothAddresses()
    // The same user id on another server is another account.
    await signIn('Ada', 'synthetic-elsewhere', away, undefined, otherServerId)
    expect(tabA.otherProtectedAddresses(session)).toEqual([away])
  })
  it('with the current PIN reseals every sign-in: the new PIN opens both, the old one neither', async () => {
    const { ada, alias, bo, session } = await adaOnBothAddresses()
    await tabA.protect(session, '1357', '2468')
    expect(saved().map((a) => [a.server, a.token, !!a.lock])).toEqual([
      [home, '', true],
      [away, '', true],
      [home, bo.token, false],
    ])
    expect(everything()).not.toContain('synthetic-home')
    expect(everything()).not.toContain('synthetic-away')
    for (const a of [ada, alias])
      await expect(tabA.unlock(a, '2468')).rejects.toMatchObject({ problem: 'pin' })
    expect((await tabA.unlock(alias, '1357')).token).toBe('synthetic-away')
    expect((await tabA.unlock(ada, '1357')).token).toBe('synthetic-home')
  })
  it('with the current PIN removes the PIN from both sign-ins', async () => {
    const { session } = await adaOnBothAddresses()
    await tabA.protect(session, '', '2468')
    expect(saved().map((a) => [a.server, a.token, a.lock])).toEqual([
      [home, 'synthetic-home', undefined],
      [away, 'synthetic-away', undefined],
      [home, 'synthetic-bo', undefined],
    ])
  })
  it('with a wrong current PIN changes nothing', async () => {
    const { alias, session } = await adaOnBothAddresses()
    const before = new Map(store)
    for (const pin of ['1357', ''])
      await expect(tabA.protect(session, pin, '0000')).rejects.toMatchObject({ problem: 'pin' })
    expect(store).toEqual(before)
    expect((await tabA.unlock(alias, '2468')).token).toBe('synthetic-away')
  })
  it('without the current PIN removes the other sign-in, which comes back with a sign-in and the PIN', async () => {
    const { alias, session } = await adaOnBothAddresses()
    await tabA.protect(session, '1357')
    expect(saved().map((a) => a.server)).toEqual([home, home])
    expect(tabA.otherProtectedAddresses(session)).toEqual([])
    // Signing in through that address again: the same key, so its downloads and progress show again.
    const again = answer('Ada', 'synthetic-away-2', away)
    expect(tabA.pinRequired(again.api, again.result)).toBe(true)
    const back = await tabA.signIn(again.api, again.result, again.attempt, '1357')
    expect(back.key).toBe(alias.key)
    expect(back.token).toBe('synthetic-away-2')
    expect(saved().find((a) => a.server === away)).toMatchObject({ key: alias.key, token: '' })
    expect(everything()).not.toContain('synthetic-away-2')
    expect((await tabA.unlock(back, '1357')).token).toBe('synthetic-away-2')
  })
})

describe('signing in through another address of a protected account', () => {
  it('needs the PIN and refuses a plain sign-in', async () => {
    const ada = await signIn('Ada', 'synthetic-home')
    await tabA.protect(
      tabA.connect(ada, () => {}),
      '2468',
    )
    const plain = answer('Ada', 'synthetic-away', away)
    expect(tabA.pinRequired(plain.api, plain.result)).toBe(true)
    await expect(tabA.signIn(plain.api, plain.result, plain.attempt)).rejects.toMatchObject({
      problem: 'locked',
    })
    expect(saved()).toHaveLength(1)
    await flush()
    expect(logouts()).toEqual(['synthetic-away'])
  })
  it('keeps the new server session after a wrong PIN, so the PIN can be entered again', async () => {
    const { session } = await adaOnBothAddresses()
    await tabA.protect(session, '2468') // removes the second address again
    const again = answer('Ada', 'synthetic-away-2', away)
    const before = new Map(store)
    await expect(tabA.signIn(again.api, again.result, again.attempt, '1111')).rejects.toMatchObject({
      problem: 'pin',
    })
    expect(store).toEqual(before)
    await flush()
    expect(logouts()).toEqual([])
    await tabA.signIn(again.api, again.result, again.attempt, '2468')
    expect(saved().map((a) => a.server)).toEqual([home, home, away])
  })
  it('signing in again through the same address with the PIN ends the replaced session', async () => {
    const { ada } = await adaOnBothAddresses()
    const again = await signIn('Ada', 'synthetic-home-2', home, '2468')
    expect(again.key).toBe(ada.key)
    expect(saved().filter((a) => a.key === ada.key)).toHaveLength(1)
    await flush()
    expect(logouts()).toEqual(['synthetic-home'])
    expect((await tabA.unlock(again, '2468')).token).toBe('synthetic-home-2')
  })
  it('does not mix accounts: other users and other servers need no PIN', async () => {
    await adaOnBothAddresses()
    const bo = answer('Bo', 'synthetic-bo-2', away)
    const elsewhere = answer('Ada', 'synthetic-elsewhere', away, otherServerId)
    expect(tabA.pinRequired(bo.api, bo.result)).toBe(false)
    expect(tabA.pinRequired(elsewhere.api, elsewhere.result)).toBe(false)
    const saved = await tabA.signIn(elsewhere.api, elsewhere.result, elsewhere.attempt)
    expect(saved.lock).toBeUndefined()
  })
  it('a PIN for an account that is no longer protected is refused and the session ended', async () => {
    await signIn('Ada', 'synthetic-home')
    await expect(signIn('Ada', 'synthetic-away', away, '2468')).rejects.toMatchObject({ problem: 'changed' })
    expect(saved()).toHaveLength(1)
    await flush()
    expect(logouts()).toEqual(['synthetic-away'])
  })
  it('does not replace a login saved while the other tab waited for a PIN', async () => {
    const ada = await signIn('Ada', 'synthetic-home')
    await tabA.protect(
      tabA.connect(ada, () => {}),
      '2468',
    )
    const first = answer('Ada', 'older', away)
    expect(tabA.pinRequired(first.api, first.result)).toBe(true)
    const previous = saved()
    const newer = {
      ...previous[0],
      key: JSON.stringify([away, serverId, 'user-Ada']),
      device: 'newer',
      server: away,
    }
    store.set('chili.accounts', JSON.stringify([...previous, newer]))
    await expect(tabA.signIn(first.api, first.result, first.attempt, '2468')).rejects.toMatchObject({
      problem: 'changed',
    })
    await flush()
    expect(logouts()).toEqual(['older'])
    expect(saved()).toEqual([...previous, newer])
  })
  it('does not save when the lock changed while the PIN was checked', async () => {
    await adaOnBothAddresses()
    const again = answer('Ada', 'synthetic-away-2', away)
    const pending = tabA.signIn(again.api, again.result, again.attempt, '2468')
    // Another tab changes the PIN meanwhile.
    const entries = saved()
    store.set(
      'chili.accounts',
      JSON.stringify(entries.map((a) => (a.lock ? { ...a, lock: { ...a.lock, iv: Array(12).fill(7) } } : a))),
    )
    await expect(pending).rejects.toMatchObject({ problem: 'changed' })
    expect(everything()).not.toContain('synthetic-away-2')
  })
})

describe('mixed saved data from before', () => {
  it('sets an unprotected second address aside, names it, and takes it back with the PIN', async () => {
    const { session } = await adaOnBothAddresses()
    const [locked, , bo] = saved()
    // Older data: the second address still has a plain token next to the protected sign-in.
    const plain = {
      ...locked,
      server: away,
      key: JSON.stringify([away, serverId, 'user-Ada']),
      device: 'd2',
      token: 'synthetic-away',
      lock: undefined,
    }
    store.set('chili.accounts', JSON.stringify([locked, plain, bo]))
    expect(tabA.accounts().map((a) => a.server)).toEqual([home, home])
    expect(everything()).not.toContain('synthetic-away')
    expect(tabA.setAsideAddresses()).toEqual([{ name: 'Ada', server: away }])
    expect(tabA.otherProtectedAddresses(session)).toEqual([])
    const back = await signIn('Ada', 'synthetic-away-2', away, '2468')
    expect(back.key).toBe(plain.key)
    expect(tabA.setAsideAddresses()).toEqual([])
  })
  it('names nothing for set-aside data of other accounts', async () => {
    await adaOnBothAddresses()
    store.set(
      'chili.accounts.damaged',
      JSON.stringify([
        { key: JSON.stringify([away, serverId, 'user-Cy']), server: away, name: 'Cy' },
        { key: JSON.stringify([away, otherServerId, 'user-Ada']), server: away, name: 'Ada' },
        { key: JSON.stringify([home, serverId, 'user-Ada']), server: away, name: 'forged' },
        'not an entry',
      ]),
    )
    expect(tabA.setAsideAddresses()).toEqual([])
  })
})
