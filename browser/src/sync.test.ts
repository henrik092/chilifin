import { beforeEach, expect, it, vi } from 'vitest'
import { Api } from '@jellyfin/sdk'
import axios from 'axios'
import type { Session } from './contracts'
import { address } from './session'
import { themeStore } from './theme'
import { getImageApi } from '@jellyfin/sdk/lib/utils/api/image-api'
import { backdropImageUrl, itemImageUrl } from './ui'
import { localPoint, pending, reconcile, reporter, resumeSeconds } from './progress'
const requests: { url: string; body: Record<string, unknown> }[] = []
let data: Record<string, unknown>
let session: Session
let onRequest: (url: string) => Promise<void>
beforeEach(() => {
  const store: Record<string, string> = {}
  vi.stubGlobal(
    'localStorage',
    Object.assign(store, {
      getItem: (key: string) => store[key],
      setItem: (key: string, value: string) => (store[key] = value),
    }),
  )
  vi.stubGlobal('window', new EventTarget())
  vi.stubGlobal('navigator', { onLine: false })
  data = {}
  onRequest = async () => {}
  requests.length = 0
  const api = new Api(
    'https://example.org',
    { name: 'test', version: '1' },
    { name: 'browser', id: 'local' },
    '',
    axios.create(),
  )
  api.axiosInstance.interceptors.request.use((config) => {
    config.adapter = async (c) => {
      const url = new URL(c.url!).pathname
      requests.push({ url, body: JSON.parse(c.data ?? '{}') })
      await onRequest(url)
      return { data, status: 200, statusText: 'OK', headers: {}, config: c }
    }
    return config
  })
  session = { key: 'a', api, name: 'A', userId: '1', server: api.basePath, canDownload: true }
})
it('limits server addresses to http(s) without credentials or queries', () => {
  expect(address('https://example.org/jellyfin/')).toBe('https://example.org/jellyfin')
  for (const url of ['javascript:alert(1)', 'https://user@example.org', 'https://example.org/?token=test'])
    expect(() => address(url)).toThrow()
})
it('orders start, progress and stop and ignores late reports', async () => {
  const p = reporter(session, { item: { Id: 'id' } })
  p.start({ method: 'DirectPlay', audio: 2 }, 32)
  p.progress(60, false)
  p.stop(90, false)
  p.progress(61, false)
  p.stop(0, false)
  await reconcile(session)
  expect(requests.map((r) => r.url)).toEqual([
    '/Sessions/Playing',
    '/Sessions/Playing/Progress',
    '/Sessions/Playing/Stopped',
  ])
  expect(requests.map((r) => r.body.PositionTicks)).toEqual([32e7, 60e7, 90e7])
  expect(pending(session)).toHaveLength(0)
})
it('keeps only the latest waiting position and pause state behind a slow report', async () => {
  vi.useFakeTimers()
  try {
    onRequest = async (url) => {
      if (url.endsWith('/Progress')) await new Promise((resolve) => setTimeout(resolve, 1000))
    }
    const p = reporter(session, { item: { Id: 'id' } })
    p.start({ method: 'DirectPlay' }, 30)
    for (const seconds of [40, 50, 60, 70, 80]) {
      p.progress(seconds, seconds === 80)
      expect(resumeSeconds(session, { Id: 'id' })).toBe(seconds)
      await vi.advanceTimersByTimeAsync(seconds === 80 ? 100 : 200)
    }
    p.stop(80, false)
    expect(localPoint(session, 'id')).toMatchObject({ ticks: 80e7, pending: true })
    await vi.advanceTimersByTimeAsync(1100)
    expect(requests.map((r) => [r.url, r.body.PositionTicks, r.body.IsPaused])).toEqual([
      ['/Sessions/Playing', 30e7, undefined],
      ['/Sessions/Playing/Progress', 40e7, false],
      ['/Sessions/Playing/Progress', 80e7, true],
      ['/Sessions/Playing/Stopped', 80e7, undefined],
    ])
    expect(pending(session)).toHaveLength(0)
  } finally {
    vi.useRealTimers()
  }
})
it('uses a fresh position when playback advances during a start retry', async () => {
  const p = reporter(session, { item: { Id: 'id' } })
  onRequest = async (url) => {
    if (url !== '/Sessions/Playing') return
    if (requests.length === 1) throw new Error('Temporary outage')
    p.progress(60, true)
  }
  p.start({ method: 'DirectPlay' }, 10)
  p.progress(20, false)
  await reconcile(session)
  p.stop(60, false)
  await reconcile(session)
  expect(requests.map((r) => [r.url, r.body.PositionTicks])).toEqual([
    ['/Sessions/Playing', 10e7],
    ['/Sessions/Playing', 20e7],
    ['/Sessions/Playing/Progress', 60e7],
    ['/Sessions/Playing/Stopped', 60e7],
  ])
})
it('keeps playback boundaries when the same title starts again before stop is sent', async () => {
  const first = reporter(session, { item: { Id: 'id', RunTimeTicks: 90e7 } })
  first.start({ method: 'DirectPlay', playSessionId: 'first' }, 30)
  first.progress(70, false)
  first.progress(89, false)
  first.stop(90, true)
  const next = reporter(session, { item: { Id: 'id' } })
  next.start({ method: 'DirectPlay', playSessionId: 'next' }, 10)
  next.progress(10, false)
  next.progress(11, false)
  next.progress(12, false)
  next.progress(0, true)
  await reconcile(session)
  expect(requests.map((r) => [r.body.PlaySessionId, r.body.PositionTicks])).toEqual([
    ['first', 30e7],
    ['first', 89e7],
    ['first', 90e7],
    ['next', 10e7],
    ['next', 0],
  ])
  expect(localPoint(session, 'id')).toMatchObject({ ticks: 0, pending: true, ended: false })
  next.stop(0, false)
  await reconcile(session)
})
it('keeps unsent progress by owner and preserves Played for rewatches', async () => {
  const p = reporter(session, { item: { Id: 'id' }, offline: true })
  p.start({ method: 'DirectPlay' }, 0)
  p.stop(123, false)
  expect(resumeSeconds(session, { Id: 'id' })).toBe(123)
  expect(localPoint({ ...session, key: 'b' }, 'id')).toBeNull()
  data = { Played: true, LastPlayedDate: '2020-01-01T00:00:00Z' }
  await reconcile(session)
  expect(requests[1].body).toEqual({ LastPlayedDate: expect.any(String), PlaybackPositionTicks: 123e7 })
  expect(pending(session)).toHaveLength(0)
})
it('adopts newer playback on another device without uploading', async () => {
  const p = reporter(session, { item: { Id: 'id' }, offline: true })
  p.start({ method: 'DirectPlay' }, 0)
  p.stop(123, false)
  data = { PlaybackPositionTicks: 345e7, LastPlayedDate: '2099-01-01T00:00:00Z' }
  await reconcile(session)
  expect(requests).toHaveLength(1)
  expect(resumeSeconds(session, { Id: 'id' }, true)).toBe(345)
})
// GET requests carry no body; uploads of unsent positions do.
const reads = () =>
  requests
    .filter((r) => r.url.endsWith('/UserData') && !Object.keys(r.body).length)
    .map((r) => r.url.split('/')[2])
it('refreshes saved titles beside the playback queue without overwriting newer playback', async () => {
  vi.useFakeTimers()
  try {
    onRequest = async (url) => {
      if (url.endsWith('/UserData')) await new Promise((resolve) => setTimeout(resolve, 1000))
    }
    data = { PlaybackPositionTicks: 5e7, LastPlayedDate: '2020-01-01T00:00:00Z' }
    // Opening the downloads page reads every saved title, starting with the one about to play.
    void reconcile(session, ['id', 'a'])
    await vi.advanceTimersByTimeAsync(10)
    const p = reporter(session, { item: { Id: 'id' } })
    p.start({ method: 'DirectPlay' }, 30)
    p.progress(40, false)
    await vi.advanceTimersByTimeAsync(10)
    expect(requests.map((r) => r.url)).toEqual([
      '/UserItems/id/UserData',
      '/Sessions/Playing',
      '/Sessions/Playing/Progress',
    ])
    await vi.advanceTimersByTimeAsync(3000)
    // The late answer for the playing title is dropped; other titles are still refreshed.
    expect(reads()).toEqual(['id', 'a'])
    expect(localPoint(session, 'id')).toMatchObject({ ticks: 40e7, pending: true })
    expect(localPoint(session, 'a')).toMatchObject({ ticks: 5e7, pending: false })
    p.stop(50, false)
    await reconcile(session)
    expect(requests.at(-1)?.url).toBe('/Sessions/Playing/Stopped')
    expect(localPoint(session, 'id')).toMatchObject({ ticks: 50e7, pending: false })
  } finally {
    vi.useRealTimers()
  }
})
it('keeps an offline checkpoint made while a refresh answer is outstanding', async () => {
  vi.useFakeTimers()
  try {
    data = { PlaybackPositionTicks: 5e7, LastPlayedDate: '2020-01-01T00:00:00Z' }
    await reconcile(session, ['id'])
    onRequest = async () => {
      await new Promise((resolve) => setTimeout(resolve, 1000))
    }
    void reconcile(session, ['id'])
    await vi.advanceTimersByTimeAsync(10)
    const p = reporter(session, { item: { Id: 'id' }, offline: true })
    p.start({ method: 'DirectPlay' }, 5)
    p.stop(123, false)
    await vi.advanceTimersByTimeAsync(2000)
    expect(localPoint(session, 'id')).toMatchObject({ ticks: 123e7, pending: true })
    expect(resumeSeconds(session, { Id: 'id' }, true)).toBe(123)
    // The next sync uploads the checkpoint instead of adopting the older server position.
    onRequest = async () => {}
    await reconcile(session)
    expect(requests.at(-1)?.body).toEqual({
      LastPlayedDate: expect.any(String),
      PlaybackPositionTicks: 123e7,
    })
    expect(pending(session)).toHaveLength(0)
  } finally {
    vi.useRealTimers()
  }
})
it('merges repeated refreshes and syncs into the waiting run', async () => {
  vi.useFakeTimers()
  try {
    onRequest = async (url) => {
      if (url.endsWith('/UserData')) await new Promise((resolve) => setTimeout(resolve, 1000))
    }
    const p = reporter(session, { item: { Id: 'id' }, offline: true })
    p.start({ method: 'DirectPlay' }, 0)
    p.stop(60, false)
    data = { LastPlayedDate: '2020-01-01T00:00:00Z' }
    void reconcile(session, ['a', 'b'])
    await vi.advanceTimersByTimeAsync(10)
    // While the first batch runs, later requests share one waiting batch and one waiting sync.
    void reconcile(session, ['a', 'b'])
    void reconcile(session, ['b', 'c'])
    void reconcile(session)
    await vi.advanceTimersByTimeAsync(10_000)
    // The first sync reads and uploads the checkpoint; the merged sync finds nothing left to send.
    expect(reads().filter((id) => id !== 'id')).toEqual(['a', 'b', 'a', 'b', 'c'])
    expect(reads().filter((id) => id === 'id')).toHaveLength(1)
    expect(requests.filter((r) => r.body.PlaybackPositionTicks === 60e7)).toHaveLength(1)
    expect(pending(session)).toHaveLength(0)
  } finally {
    vi.useRealTimers()
  }
})
it('does not merge a sync requested after stop into one waiting before it', async () => {
  vi.useFakeTimers()
  try {
    onRequest = async (url) => {
      if (url.endsWith('/Progress')) await new Promise((resolve) => setTimeout(resolve, 1000))
    }
    const p = reporter(session, { item: { Id: 'id' } })
    p.start({ method: 'DirectPlay' }, 10)
    p.progress(20, false)
    const early = reconcile(session)
    p.stop(30, false)
    const stopped = () => requests.some((r) => r.url === '/Sessions/Playing/Stopped')
    const order: string[] = []
    void early.then(() => order.push('early, stop sent: ' + stopped()))
    void reconcile(session).then(() => order.push('late, stop sent: ' + stopped()))
    await vi.advanceTimersByTimeAsync(2000)
    expect(order).toEqual(['early, stop sent: false', 'late, stop sent: true'])
    expect(pending(session)).toHaveLength(0)
  } finally {
    vi.useRealTimers()
  }
})
it('keeps refreshes of different sessions apart', async () => {
  const other = { ...session, key: 'b', userId: '2' }
  data = { PlaybackPositionTicks: 7e7, LastPlayedDate: '2020-01-01T00:00:00Z' }
  await Promise.all([reconcile(session, ['id']), reconcile(other, ['id'])])
  expect(reads()).toEqual(['id', 'id'])
  expect(localPoint(session, 'id')?.ticks).toBe(7e7)
  expect(localPoint(other, 'id')?.ticks).toBe(7e7)
})
it('merges explicit colors into the native clients’ display document', async () => {
  const theme = themeStore(session, () => {})
  data = { CustomPrefs: { theme: 'PURPLE', other: 'kept' } }
  await theme.sync()
  expect(theme.cached().name).toBe('PURPLE')
  expect(requests).toHaveLength(1)
  await theme.select('RED')
  expect(requests.at(-1)?.body.CustomPrefs).toEqual({
    theme: 'RED',
    other: 'kept',
    changedAt: expect.any(String),
  })
  expect(theme.cached().pending).toBeUndefined()
})
it('retires offline edits superseded by an unknown future theme', async () => {
  const store = themeStore(session, () => {})
  data = { CustomPrefs: { theme: 'FUTURE', changedAt: String(Date.now() + 1e6) } }
  await store.select('BLUE')
  expect(store.cached()).toEqual({ name: 'BLUE' })
  expect(requests).toHaveLength(1)
})
it('skips state updates and storage writes when periodic theme sync is unchanged', async () => {
  const updates = vi.fn()
  const store = themeStore(session, updates)
  data = { CustomPrefs: { theme: 'GREEN' } }
  await store.sync()
  expect(updates).toHaveBeenCalledTimes(1)
  await store.sync()
  await store.sync()
  expect(updates).toHaveBeenCalledTimes(1)
})
it('applies a server theme that another tab stored first', async () => {
  const updates = vi.fn()
  const store = themeStore(session, updates)
  data = { CustomPrefs: { theme: 'GREEN' } }
  await store.sync()
  // A second tab synced the new color before this one did.
  data = { CustomPrefs: { theme: 'RED' } }
  localStorage.setItem('chili.theme.a', JSON.stringify({ name: 'RED' }))
  await store.sync()
  expect(updates).toHaveBeenLastCalledWith({ name: 'RED' })
  expect(updates).toHaveBeenCalledTimes(2)
})
it('builds item and backdrop image URLs identically to the SDK ImageUrlsApi', () => {
  const sdkImages = getImageApi(session.api)
  const item = {
    Id: 'm1',
    ImageTags: { Primary: 'p1', Thumb: 't1' },
    BackdropImageTags: ['b1', 'b2'],
  }
  const child = {
    Id: 'ep1',
    ParentBackdropItemId: 'show1',
    ParentBackdropImageTags: ['pb1'],
  }
  expect(itemImageUrl(session.api, 'm1', 'Primary', { maxWidth: 360, tag: item.ImageTags.Primary })).toBe(
    sdkImages.getItemImageUrl(item, 'Primary', { maxWidth: 360 }),
  )
  expect(itemImageUrl(session.api, 'lib', 'Primary', { maxWidth: 720, tag: undefined })).toBe(
    sdkImages.getItemImageUrl({ Id: 'lib' }, 'Primary', { maxWidth: 720 }),
  )
  expect(itemImageUrl(session.api, 'm1', 'Thumb', { maxWidth: 640, tag: item.ImageTags.Thumb })).toBe(
    sdkImages.getItemImageUrl(item, 'Thumb', { maxWidth: 640 }),
  )
  expect(backdropImageUrl(session.api, item, 1600)).toBe(
    sdkImages.getItemBackdropImageUrls(item, { maxWidth: 1600 })[0],
  )
  expect(backdropImageUrl(session.api, child, 560)).toBe(
    sdkImages.getItemBackdropImageUrls(child, { maxWidth: 560 })[0],
  )
  expect(backdropImageUrl(session.api, { Id: 'none' }, 560)).toBeUndefined()
})
it('gives one image the same URL whatever order the caller names the parameters in', () => {
  const a = itemImageUrl(session.api, 'show1', 'Primary', { tag: 'p1', maxWidth: 360, quality: 96 })
  const b = itemImageUrl(session.api, 'show1', 'Primary', { maxWidth: 360, quality: 96, tag: 'p1' })
  expect(a).toBe(b)
  expect(a).toContain('quality=96')
})
