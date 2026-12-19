import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import axios, { type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { renderToStaticMarkup } from 'react-dom/server'
import * as session from './session'
import type { Context } from './contracts'
import { translator } from './language'
import { Login } from './Login'
import { PinSettings } from './PinSettings'
import { ProtectedSignIn } from './ProtectedSignIn'

// Renders the account screens once (no DOM, no network) to check what they tell the user.
const home = 'https://media.test'
const away = 'https://other-address.test'
const serverId = 'f00dfeed0000000000000000000000aa'
let store: Map<string, string>
const adapter = axios.defaults.adapter

beforeEach(() => {
  store = new Map()
  vi.stubGlobal('navigator', { languages: ['en'] })
  vi.stubGlobal('localStorage', {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => store.set(k, String(v)),
    removeItem: (k: string) => store.delete(k),
  })
  axios.defaults.adapter = (async (config: InternalAxiosRequestConfig) => ({
    data: undefined,
    status: 204,
    statusText: '204',
    headers: {},
    config,
  })) as AxiosAdapter
})
afterEach(() => {
  axios.defaults.adapter = adapter
  vi.unstubAllGlobals()
})

const german = translator('de')
const answer = (token: string, address = home) => ({
  attempt: session.beginSignIn(),
  api: session.client(address),
  result: { AccessToken: token, ServerId: serverId, User: { Id: 'user-Ada', Name: 'Ada' } },
})
async function adaOnBothAddresses() {
  const first = answer('synthetic-home')
  const ada = await session.signIn(first.api, first.result, first.attempt)
  const second = answer('synthetic-away', away)
  await session.signIn(second.api, second.result, second.attempt)
  const open = session.connect(ada, () => {})
  await session.protect(open, '2468')
  return open
}

describe('account screens', () => {
  it('the PIN settings ask for the current PIN when another address is protected too', async () => {
    const open = await adaOnBothAddresses()
    const html = renderToStaticMarkup(
      <PinSettings ctx={{ t: german, session: open, notify: () => {} } as unknown as Context} />,
    )
    expect(html).toContain('Aktuelle PIN')
    expect(html).toContain(`auch über ${away} mit der PIN gespeichert`)
  })
  it('the PIN settings stay as before for a single address', async () => {
    const first = answer('synthetic-home')
    const ada = await session.signIn(first.api, first.result, first.attempt)
    const html = renderToStaticMarkup(
      <PinSettings
        ctx={{ t: german, session: session.connect(ada, () => {}), notify: () => {} } as unknown as Context}
      />,
    )
    expect(html).not.toContain('Aktuelle PIN')
    expect(html).toContain('Gespeicherte Anmeldung mit 4–12 Ziffern schützen')
  })
  it('the PIN prompt for a new address names the account and the address', async () => {
    await adaOnBothAddresses()
    const pending = answer('synthetic-away-2', away)
    const html = renderToStaticMarkup(
      <ProtectedSignIn pending={pending} t={german} enter={() => {}} cancel={() => {}} failed={() => {}} />,
    )
    expect(html).toContain('Ada ist in diesem Browser mit PIN gespeichert')
    expect(html).toContain(away)
  })
  it('the sign-in screen explains a second address that was set aside', async () => {
    await adaOnBothAddresses()
    const [locked] = JSON.parse(store.get('chili.accounts')!)
    // Older data: a plain second address next to the protected sign-in.
    store.set(
      'chili.accounts',
      JSON.stringify([
        locked,
        {
          ...locked,
          server: away,
          key: JSON.stringify([away, serverId, 'user-Ada']),
          device: 'd2',
          token: 'synthetic-away',
          lock: undefined,
        },
      ]),
    )
    const html = renderToStaticMarkup(
      <Login enter={() => {}} t={german} expired={false} language="de" setLanguage={() => {}} />,
    )
    expect(html).toContain(`Ada über ${away} war ohne die PIN gespeichert`)
    expect([...store.values()].join()).not.toContain('synthetic-away')
  })
})
