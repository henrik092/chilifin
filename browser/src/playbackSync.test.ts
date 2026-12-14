import { beforeEach, expect, it, vi } from 'vitest'
import { Api } from '@jellyfin/sdk'
import axios from 'axios'
import type { Session } from './contracts'
import { playbackStore } from './playbackSync'

// Synthetic server: stores what clients POST, like Jellyfin's display preferences.
let prefs: Record<string, unknown>
let dto: () => unknown
let requests: { method: string; prefs?: Record<string, unknown> }[]
let offline: boolean
let storeWrites: boolean
let onRequest: (method: string) => Promise<void> | void
let storage: Record<string, string>
function session(key = 'a') {
  const api = new Api(
    'https://example.org',
    { name: 'test', version: '1' },
    { name: 'browser', id: key },
    '',
    axios.create(),
  )
  api.axiosInstance.interceptors.request.use((config) => {
    config.adapter = async (c) => {
      const method = c.method!.toUpperCase()
      const body = c.data ? JSON.parse(c.data) : undefined
      requests.push({ method, prefs: body?.CustomPrefs })
      await onRequest(method)
      if (offline) throw Error('offline')
      if (method === 'POST' && storeWrites) prefs = body.CustomPrefs
      return {
        data: method === 'GET' ? dto() : '',
        status: method === 'GET' ? 200 : 204,
        statusText: 'OK',
        headers: {},
        config: c,
      }
    }
    return config
  })
  return { key, api, name: key, userId: '1', server: api.basePath, canDownload: true } satisfies Session
}
const methods = () => requests.map((r) => r.method)
const posts = () => requests.filter((r) => r.method === 'POST').map((r) => r.prefs!)
beforeEach(() => {
  storage = {}
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => storage[key] ?? null,
    setItem: (key: string, value: string) => (storage[key] = value),
  })
  vi.stubGlobal('window', new EventTarget())
  prefs = { foreign: 'keep' }
  dto = () => ({ Id: 'default', Client: 'ChiliFin.Playback', CustomPrefs: prefs, SortOrder: 'Ascending' })
  requests = []
  offline = false
  storeWrites = true
  onRequest = () => {}
})

it('only reads for a fresh account and never uploads defaults', async () => {
  const store = playbackStore(session())
  await store.refresh()
  expect(methods()).toEqual(['GET'])
  expect(store.snapshot()).toEqual({ values: {}, failed: false, pending: false })
  expect(storage['chili.playback.a'] ?? '').not.toContain('@')
})

it('keeps unchanged settings stable while notifying on failures and recovery', async () => {
  const store = playbackStore(session())
  const changed = vi.fn()
  store.subscribe(changed)
  prefs = { forward: '45', 'forward.changedAt': '5' }
  await store.refresh()
  const first = store.snapshot()
  expect(first.values.forward).toBe('45')
  await store.refresh()
  expect(store.snapshot()).toBe(first)
  offline = true
  await store.refresh()
  expect(store.snapshot().failed).toBe(true)
  expect(store.snapshot().values).toBe(first.values)
  offline = false
  await store.refresh()
  expect(store.snapshot().failed).toBe(false)
  expect(store.snapshot().values).toBe(first.values)
  expect(changed).toHaveBeenCalledTimes(3)
  expect(methods()).toEqual(['GET', 'GET', 'GET', 'GET'])
})

it('uploads only the edited field, keeps other preferences and confirms by reading', async () => {
  prefs = { foreign: 'keep', forward: '45', 'forward.changedAt': '5' }
  const store = playbackStore(session())
  store.select({ back: '15', bogus: 'x', skip: 'sometimes' })
  expect(store.snapshot()).toMatchObject({ values: { back: '15' }, pending: true })
  await store.refresh()
  expect(methods()).toEqual(['GET', 'POST', 'GET'])
  expect(Object.keys(posts()[0]).sort()).toEqual([
    'back',
    'back.changedAt',
    'foreign',
    'forward',
    'forward.changedAt',
  ])
  expect(prefs.foreign).toBe('keep')
  expect(store.snapshot()).toEqual({ values: { back: '15', forward: '45' }, failed: false, pending: false })
  expect(storage['chili.playback.a']).not.toContain('@')
})

it('keeps offline edits across reloads and uploads them later', async () => {
  offline = true
  const first = playbackStore(session())
  first.select({ skip: 'auto' })
  await first.refresh()
  expect(first.snapshot()).toMatchObject({ failed: true, pending: true, values: { skip: 'auto' } })
  const reloaded = playbackStore(session())
  expect(reloaded.snapshot()).toMatchObject({ pending: true, values: { skip: 'auto' } })
  offline = false
  await reloaded.refresh()
  expect(prefs.skip).toBe('auto')
  expect(reloaded.snapshot()).toMatchObject({ failed: false, pending: false })
})

it('sends a change made during a slow write in a fresh round, never a stale request', async () => {
  let release = () => {}
  onRequest = (method) => {
    if (method === 'POST' && posts().length === 1) return new Promise<void>((resolve) => (release = resolve))
  }
  const store = playbackStore(session())
  store.select({ back: '15' })
  await vi.waitFor(() => expect(methods()).toEqual(['GET', 'POST']))
  store.select({ back: '20' })
  store.select({ back: '25' })
  release()
  await store.refresh()
  expect(posts().map((p) => p.back)).toEqual(['15', '25'])
  expect(prefs.back).toBe('25')
  expect(store.snapshot()).toMatchObject({ values: { back: '25' }, pending: false })
})

it('coalesces quick edits into one write with the latest values', async () => {
  const store = playbackStore(session())
  for (const back of ['15', '20', '25', '30']) store.select({ back })
  store.select({ intro: '8' })
  await store.refresh()
  expect(methods()).toEqual(['GET', 'POST', 'GET'])
  expect(posts()[0]).toMatchObject({ back: '30', intro: '8' })
})

it('lets a newer edit from another device replace an older offline edit', async () => {
  const store = playbackStore(session())
  offline = true
  store.select({ still: '5' })
  await store.refresh()
  offline = false
  prefs = { still: '2', 'still.changedAt': '4102444800000' }
  await store.refresh()
  expect(methods().slice(1)).toEqual(['GET'])
  expect(store.snapshot()).toMatchObject({ values: { still: '2' }, pending: false })
})

it('shares pending edits between tabs of the same account', async () => {
  offline = true
  const tabA = playbackStore(session())
  const tabB = playbackStore(session())
  tabA.select({ back: '15' })
  tabB.select({ skip: 'auto' })
  await Promise.all([tabA.refresh(), tabB.refresh()])
  offline = false
  await tabA.refresh()
  expect(prefs).toMatchObject({ back: '15', skip: 'auto' })
  expect(tabA.snapshot().pending).toBe(false)
})

it('ignores hostile server data without writing', async () => {
  const store = playbackStore(session())
  for (const custom of [
    ['back', '15'],
    'x',
    { back: 15, shortcuts: 'kkkkkkkk', forward: '15;skip=auto', ['__proto__']: 'x' },
  ]) {
    dto = () => ({ CustomPrefs: custom })
    await store.refresh()
  }
  dto = () => null
  await store.refresh()
  expect(methods()).toEqual(['GET', 'GET', 'GET', 'GET'])
  expect(store.snapshot()).toEqual({ values: {}, failed: true, pending: false })
})

it('drops a response that arrives after the account was switched', async () => {
  prefs = { back: '20', 'back.changedAt': '9' }
  let release = () => {}
  onRequest = () => new Promise<void>((resolve) => (release = resolve))
  const store = playbackStore(session())
  const stop = store.start()
  await vi.waitFor(() => expect(methods()).toEqual(['GET']))
  const running = store.refresh()
  stop()
  release()
  await running
  expect(methods()).toEqual(['GET'])
  expect(store.snapshot().values).toEqual({})
  expect(storage).toEqual({})
  const other = playbackStore(session('b'))
  expect(other.snapshot().values).toEqual({})
})

it('preserves confirmed edits after a late full-document write by another device', async () => {
  prefs = { back: '10', 'back.changedAt': '5' }
  const phone = playbackStore(session('phone'))
  const tv = playbackStore(session('tv'))
  let release = () => {}
  onRequest = (method) => {
    if (method === 'POST' && posts().length === 1) return new Promise<void>((resolve) => (release = resolve))
  }
  tv.select({ skip: 'auto' })
  await vi.waitFor(() => expect(posts()).toHaveLength(1))
  phone.select({ back: '25' })
  await phone.refresh()
  expect(phone.snapshot().pending).toBe(false)
  expect(prefs.back).toBe('25')
  release()
  await tv.refresh()
  expect(prefs.back).toBe('10')
  await playbackStore(session('phone')).refresh()
  await tv.refresh()
  expect(prefs).toMatchObject({ back: '25', skip: 'auto' })
  expect(tv.snapshot()).toMatchObject({ pending: false, values: { back: '25', skip: 'auto' } })
})

it('merges prior confirmations when another tab edits offline before handling its storage event', async () => {
  prefs = { back: '10', 'back.changedAt': '5' }
  const tabA = playbackStore(session())
  const tabB = playbackStore(session())
  await tabB.refresh()
  tabA.select({ back: '25' })
  await tabA.refresh()
  offline = true
  tabB.select({ skip: 'auto' })
  await tabB.refresh()
  expect(playbackStore(session()).snapshot().values).toEqual({ back: '25', skip: 'auto' })
})

it('retains the final input through the write limit without looping on a server that ignores writes', async () => {
  const store = playbackStore(session())
  const edits = ['20', '25', '30']
  onRequest = (method) => {
    if (method === 'POST' && edits.length) store.select({ back: edits.shift()! })
  }
  store.select({ back: '15' })
  await store.refresh()
  expect(posts().map((p) => p.back)).toEqual(['15', '20', '25', '30'])
  expect(store.snapshot().pending).toBe(false)
  storeWrites = false
  store.select({ skip: 'auto' })
  await store.refresh()
  expect(posts()).toHaveLength(7)
  expect(store.snapshot().pending).toBe(true)
})

it('retries after a failed read when the user has made another choice during it', async () => {
  const store = playbackStore(session())
  onRequest = () => {
    if (requests.length === 1) {
      store.select({ back: '25' })
      throw new Error('disconnected')
    }
  }
  store.select({ back: '15' })
  await store.refresh()
  expect(prefs.back).toBe('25')
  expect(store.snapshot()).toMatchObject({ pending: false, failed: false })
})

it.each(['@', '#'])(
  'does not upload stale fields if another tab writes version %s100 and a phone edits next',
  async (stamp) => {
    const key = 'chili.playback.a'
    // With #100 both tabs have a confirmed value and the other tab only repairs the old server value.
    storage[key] = 'p1;~seen=100;back=15' + stamp + '100'
    prefs = { back: '10', 'back.changedAt': '5' }
    const old = { ...prefs }
    let release = () => {}
    let first = true
    const gate = new Promise<void>((resolve) => (release = resolve))
    onRequest = async (method) => {
      if (method === 'GET' && first) {
        first = false
        await gate
        const fresh = dto
        dto = () => {
          dto = fresh
          return { CustomPrefs: old }
        }
      }
    }
    const slow = playbackStore(session())
    const close = slow.start()
    try {
      await vi.waitFor(() => expect(methods()).toEqual(['GET']))
      const other = playbackStore(session())
      await other.refresh()
      expect(prefs.back).toBe('15')
      window.dispatchEvent(Object.assign(new Event('storage'), { key }))
      expect(slow.snapshot().pending).toBe(false)
      prefs = { back: '25', 'back.changedAt': '400', extra: 'newer' }
      const finish = slow.refresh()
      release()
      await finish
      expect(prefs).toEqual({ back: '25', 'back.changedAt': '400', extra: 'newer' })
      expect(posts()).toHaveLength(1)
      expect(slow.snapshot().values).toMatchObject({ back: '25' })
      expect(playbackStore(session()).snapshot().values).toMatchObject({ back: '25' })
    } finally {
      release()
      close()
    }
  },
)
