import { beforeEach, expect, it, vi } from 'vitest'
import { Api } from '@jellyfin/sdk'
import axios from 'axios'
import type { Session } from './contracts'
import { themeNames } from './generated/player.mjs'
import { colors, themeStore } from './theme'

type Request = { method: string; url: string; client: string | null; body: Record<string, unknown> }
const requests: Request[] = []
let data: Record<string, unknown>
let store: Record<string, string>
let onRequest: (r: Request) => Promise<void>
const posts = () => requests.filter((r) => r.method === 'post')
const sent = (r: Request) => r.body.CustomPrefs as Record<string, string>
const flush = () => new Promise((resolve) => setTimeout(resolve, 0))

function session(key: string, userId: string): Session {
  const api = new Api(
    'https://example.org',
    { name: 'test', version: '1' },
    { name: 'browser', id: 'local' },
    '',
    axios.create(),
  )
  api.axiosInstance.interceptors.request.use((config) => {
    config.adapter = async (c) => {
      const url = new URL(c.url!, 'https://example.org')
      const request = {
        method: c.method ?? '',
        url: url.pathname,
        client: url.searchParams.get('client') ?? c.params?.client ?? null,
        body: JSON.parse(c.data ?? '{}'),
      }
      requests.push(request)
      await onRequest(request)
      return { data, status: 200, statusText: 'OK', headers: {}, config: c }
    }
    return config
  })
  return { key, api, name: key, userId, server: api.basePath, canDownload: true }
}

beforeEach(() => {
  store = {}
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => store[key] ?? null,
    setItem: (key: string, value: string) => void (store[key] = value),
  })
  vi.stubGlobal('window', new EventTarget())
  data = { CustomPrefs: {} }
  onRequest = async () => {}
  requests.length = 0
})

it('takes every picker color from the shared catalog without changing it', () => {
  expect(Object.keys(colors).sort()).toEqual([...themeNames()].sort())
  expect(Object.fromEntries(Object.entries(colors).map(([name, [a, o, b]]) => [name, [a, o, b]]))).toEqual({
    TURQUOISE: ['2dd4bf', '04201c', '0d0f12'],
    PURPLE: ['d2bcff', '280c4e', '15121c'],
    BLUE: ['aac7ff', '071e40', '111318'],
    GREEN: ['98d5a4', '072813', '101510'],
    ORANGE: ['ffb657', '301800', '1c1715'],
    BOLD_BLUE: ['659fff', '001532', '0a1017'],
    OLED_BLACK: ['f9f4ff', '121212', '000000'],
    RED: ['ff9289', '340904', '1a1110'],
    BROWN: ['daa47b', '271507', '19120d'],
  })
  expect(Object.keys(colors)[0]).toBe('TURQUOISE')
})

it('never uploads defaults, cached values or unknown themes', async () => {
  const theme = themeStore(session('a', '1'))
  await theme.sync()
  expect(theme.cached()).toEqual({ name: 'TURQUOISE' })
  expect(store['chili.theme.a']).toBeUndefined()
  data = { CustomPrefs: { theme: 'FUTURE', changedAt: '5' } }
  await theme.sync()
  data = { CustomPrefs: { theme: 'RED' } }
  await theme.sync()
  expect(theme.cached()).toEqual({ name: 'RED' })
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'RED' })
  expect(posts()).toHaveLength(0)
  expect(requests.every((r) => r.client === 'ChiliFin.Theme')).toBe(true)
})

it('keeps foreign entries and confirms a lost acknowledgement with a read only', async () => {
  store['chili.theme.a'] = JSON.stringify({ name: 'RED', pending: 123 })
  data = { CustomPrefs: { theme: 'GREEN', changedAt: '100', other: 'kept' } }
  const theme = themeStore(session('a', '1'))
  expect(theme.cached()).toEqual({ name: 'RED', pending: 123 })
  await theme.sync()
  expect(sent(posts()[0])).toEqual({ theme: 'RED', changedAt: '123', other: 'kept' })
  expect(theme.cached()).toEqual({ name: 'RED' })

  store['chili.theme.a'] = JSON.stringify({ name: 'BLUE', pending: 300 })
  data = { CustomPrefs: { theme: 'BLUE', changedAt: '300' } }
  requests.length = 0
  const restored = themeStore(session('a', '1'))
  await restored.sync()
  expect(requests).toHaveLength(1)
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'BLUE', changed: 300 })
})

it('lets a newer remote choice replace an older offline edit', async () => {
  store['chili.theme.a'] = JSON.stringify({ name: 'RED', pending: 100 })
  data = { CustomPrefs: { theme: 'GREEN', changedAt: '200' } }
  const theme = themeStore(session('a', '1'))
  await theme.sync()
  expect(theme.cached()).toEqual({ name: 'GREEN' })
  expect(posts()).toHaveLength(0)
})

it('lets an explicit choice supersede an observed edit from a faster clock', async () => {
  const future = Date.now() + 1e9
  data = { CustomPrefs: { theme: 'GREEN', changedAt: String(future) } }
  const theme = themeStore(session('a', '1'))
  await theme.sync()
  await theme.select('ORANGE')
  expect(sent(posts()[0])).toEqual({ theme: 'ORANGE', changedAt: String(future + 1) })
})

it('collapses rapid choices into one write of the last one', async () => {
  const theme = themeStore(session('a', '1'))
  const changes: string[] = []
  const unsubscribe = theme.subscribe(() => changes.push(theme.snapshot().name))
  void theme.select('RED')
  void theme.select('BLUE')
  await theme.select('GREEN')
  unsubscribe()
  expect(requests.map((r) => r.method)).toEqual(['get', 'post'])
  expect(sent(posts()[0]).theme).toBe('GREEN')
  expect(changes).toEqual(['RED', 'BLUE', 'GREEN', 'GREEN'])
  expect(theme.cached()).toEqual({ name: 'GREEN' })
})

it('sends a choice made during a write in one more round', async () => {
  const theme = themeStore(session('a', '1'))
  onRequest = async (r) => {
    if (r.method === 'post' && sent(r).theme === 'RED') void theme.select('BLUE')
  }
  await theme.select('RED')
  expect(posts().map((r) => sent(r).theme)).toEqual(['RED', 'BLUE'])
  expect(theme.cached()).toEqual({ name: 'BLUE' })
})

it('keeps offline choices per account and retries them later', async () => {
  onRequest = async () => {
    throw Error('offline')
  }
  const a = themeStore(session('a', '1'))
  await a.select('RED')
  const b = themeStore(session('b', '2'))
  expect(b.cached()).toEqual({ name: 'TURQUOISE' })
  onRequest = async () => {}
  await b.sync()
  expect(posts()).toHaveLength(0)
  expect(JSON.parse(store['chili.theme.a'])).toMatchObject({ name: 'RED', pending: expect.any(Number) })
  await themeStore(session('a', '1')).sync()
  expect(posts().map((r) => sent(r).theme)).toEqual(['RED'])
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'RED', changed: expect.any(Number) })
})

it('takes over a newer pending choice stored by another tab', async () => {
  const first = themeStore(session('a', '1'))
  const second = themeStore(session('a', '1'))
  onRequest = async () => {
    throw Error('offline')
  }
  await first.select('RED')
  onRequest = async () => {}
  await second.sync()
  expect(posts().map((r) => sent(r).theme)).toEqual(['RED'])
  expect(second.cached()).toEqual({ name: 'RED' })
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'RED', changed: expect.any(Number) })
})

it('ignores late answers after the session ended', async () => {
  let release = () => {}
  const gate = new Promise<void>((resolve) => (release = resolve))
  onRequest = (r) => (r.method === 'get' ? gate : Promise.resolve())
  const theme = themeStore(session('a', '1'))
  const updates: string[] = []
  theme.subscribe(() => updates.push(theme.snapshot().name))
  const stop = theme.start()
  void theme.select('RED')
  stop()
  data = { CustomPrefs: { theme: 'GREEN', changedAt: '1' } }
  release()
  await flush()
  await flush()
  expect(requests.map((r) => r.method)).toEqual(['get'])
  expect(updates).toEqual(['RED'])
  expect(JSON.parse(store['chili.theme.a'])).toMatchObject({ name: 'RED', pending: expect.any(Number) })
  await theme.select('BLUE')
  expect(requests).toHaveLength(1)
})

it('repairs a delayed older write of another device, also after a restart', async () => {
  data = { CustomPrefs: { theme: 'RED', changedAt: '5' } }
  const phone = themeStore(session('a', '1'))
  await phone.select('GREEN')
  const { changed } = JSON.parse(store['chili.theme.a'])
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', changed: expect.any(Number) })
  // The TV's write, sent before the phone's choice, lands afterwards with the whole document.
  data = { CustomPrefs: { theme: 'RED', changedAt: String(changed - 1), other: 'kept' } }
  requests.length = 0
  const restarted = themeStore(session('a', '1'))
  expect(restarted.cached()).toEqual({ name: 'GREEN' })
  await restarted.sync()
  expect(posts().map(sent)).toEqual([{ theme: 'GREEN', changedAt: String(changed), other: 'kept' }])
  expect(restarted.cached()).toEqual({ name: 'GREEN' })
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', changed })

  // A plain cache from earlier versions takes the same answer over without writing.
  store['chili.theme.a'] = JSON.stringify({ name: 'GREEN' })
  requests.length = 0
  const legacy = themeStore(session('a', '1'))
  await legacy.sync()
  expect(posts()).toHaveLength(0)
  expect(legacy.cached()).toEqual({ name: 'RED' })
})

it('keeps a newer choice of another tab when an older answer arrives late', async () => {
  let release = () => {}
  const gate = new Promise<void>((resolve) => (release = resolve))
  let first = true
  onRequest = (r) => {
    if (r.method !== 'get' || !first) return Promise.resolve()
    first = false
    return gate
  }
  data = { CustomPrefs: { theme: 'RED', changedAt: '10' } }
  const slow = themeStore(session('a', '1'))
  const pending = slow.sync()
  await flush()
  expect(requests).toHaveLength(1)
  const tab = themeStore(session('a', '1'))
  await tab.select('GREEN')
  const { changed } = JSON.parse(store['chili.theme.a'])
  // The slow tab's answer was read before the choice.
  data = { CustomPrefs: { theme: 'RED', changedAt: '10' } }
  release()
  await pending
  expect(slow.cached()).toEqual({ name: 'GREEN' })
  expect(tab.cached()).toEqual({ name: 'GREEN' })
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', changed })
  expect(posts().map((r) => [sent(r).theme, sent(r).changedAt])).toEqual([
    ['GREEN', String(changed)],
    ['GREEN', String(changed)],
  ])
})

it('lets a tab with an older offline choice follow a newer remote choice another tab read', async () => {
  // Both stale answers were read before the phone chose GREEN: an empty document and an older RED.
  for (const stale of [{}, { theme: 'RED', changedAt: '50' }] as Record<string, string>[]) {
    store = { 'chili.theme.a': JSON.stringify({ name: 'RED', pending: 100 }) }
    requests.length = 0
    let release = () => {}
    const gate = new Promise<void>((resolve) => (release = resolve))
    let held = true
    onRequest = (r) => {
      if (r.method !== 'get' || !held) return Promise.resolve()
      held = false
      return gate
    }
    const a = themeStore(session('a', '1'))
    const b = themeStore(session('a', '1'))
    const late = a.sync()
    await flush()
    data = { CustomPrefs: { theme: 'GREEN', changedAt: '200' } }
    await b.sync()
    expect(b.cached()).toEqual({ name: 'GREEN' })
    expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', observed: 200 })
    data = { CustomPrefs: stale }
    release()
    await late
    expect(posts()).toHaveLength(0)
    expect(a.cached()).toEqual({ name: 'GREEN' })
    expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', observed: 200 })
    // After a restart the stored remote time still keeps the stale answer out.
    const restarted = themeStore(session('a', '1'))
    expect(restarted.cached()).toEqual({ name: 'GREEN' })
    await restarted.sync()
    expect(restarted.cached()).toEqual({ name: 'GREEN' })
    expect(posts()).toHaveLength(0)
  }
})

it('a choice after reading a remote time from a faster clock still wins after a restart', async () => {
  const future = Date.now() + 1e9
  data = { CustomPrefs: { theme: 'GREEN', changedAt: String(future) } }
  await themeStore(session('a', '1')).sync()
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'GREEN', observed: future })
  const restarted = themeStore(session('a', '1'))
  await restarted.select('ORANGE')
  expect(posts().map(sent)).toEqual([{ theme: 'ORANGE', changedAt: String(future + 1) }])
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'ORANGE', changed: future + 1 })
})

it('replaces an older pending choice another tab stored when the server holds a newer one', async () => {
  data = { CustomPrefs: { theme: 'RED', changedAt: '500' } }
  const a = themeStore(session('a', '1'))
  await a.sync()
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'RED', observed: 500 })
  // Another tab, which had not seen RED@500, chose BLUE offline and closed.
  store['chili.theme.a'] = JSON.stringify({ name: 'BLUE', pending: 400 })
  await a.sync()
  expect(posts()).toHaveLength(0)
  expect(a.cached()).toEqual({ name: 'RED' })
  expect(JSON.parse(store['chili.theme.a'])).toEqual({ name: 'RED', observed: 500 })
  // An offline restart shows the newer server choice, not the retired one.
  onRequest = async () => {
    throw Error('offline')
  }
  const offline = themeStore(session('a', '1'))
  await offline.sync()
  expect(offline.cached()).toEqual({ name: 'RED' })
})

it('sends a choice made during a failed request in one more round only', async () => {
  const theme = themeStore(session('a', '1'))
  onRequest = async (r) => {
    if (r.method === 'get' && requests.length === 1) {
      void theme.select('BLUE')
      throw Error('offline')
    }
  }
  await theme.select('RED')
  expect(requests.map((r) => r.method)).toEqual(['get', 'get', 'post'])
  expect(posts().map((r) => sent(r).theme)).toEqual(['BLUE'])
  expect(theme.cached()).toEqual({ name: 'BLUE' })

  // A lasting failure: the choice gets its one extra round, refresh signals none.
  requests.length = 0
  onRequest = async (r) => {
    if (requests.length === 1) {
      void theme.sync()
      void theme.select('GREEN')
    }
    throw Error(r.method)
  }
  await theme.sync()
  expect(requests.map((r) => r.method)).toEqual(['get', 'get'])
  expect(theme.cached()).toMatchObject({ name: 'GREEN', pending: expect.any(Number) })
  requests.length = 0
  onRequest = async (r) => {
    if (requests.length === 1) void theme.sync()
    throw Error(r.method)
  }
  await theme.sync()
  expect(requests).toHaveLength(1)
})

it.each(['pending', 'changed'])(
  'rechecks a stale reply after another tab wrote the %s color and a phone edited next',
  async (stamp) => {
    const key = 'chili.theme.a'
    // A repair writes the same version. The cache and storage event can both look unchanged.
    store[key] = JSON.stringify({ name: 'RED', [stamp]: 100 })
    let release = () => {}
    const held = new Promise<void>((resolve) => (release = resolve))
    let first = true
    let remote = { theme: 'BLUE', changedAt: '50' }
    onRequest = async (req) => {
      if (req.method === 'get') {
        const read = remote
        if (first) {
          first = false
          await held
        }
        data = { CustomPrefs: read }
      } else {
        const { theme, changedAt } = sent(req)
        remote = { theme, changedAt }
      }
    }
    const slow = themeStore(session('a', '1'))
    const close = slow.start()
    try {
      await flush()
      const other = themeStore(session('a', '1'))
      await other.sync()
      expect(remote).toEqual({ theme: 'RED', changedAt: '100' })
      window.dispatchEvent(Object.assign(new Event('storage'), { key }))
      expect(slow.cached()).toEqual({ name: 'RED' })
      remote = { theme: 'GREEN', changedAt: '400' }
      const finish = slow.sync()
      release()
      await finish
      expect(remote).toEqual({ theme: 'GREEN', changedAt: '400' })
      expect(posts()).toHaveLength(1)
      expect(slow.cached()).toEqual({ name: 'GREEN' })
      expect(themeStore(session('a', '1')).cached()).toEqual({ name: 'GREEN' })
    } finally {
      release()
      close()
    }
  },
)
