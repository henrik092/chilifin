import { beforeEach, expect, it, vi } from 'vitest'
import { Api } from '@jellyfin/sdk'
import axios from 'axios'
import type { Session } from './contracts'
import { address } from './session'
import { themeStore } from './theme'
import { localPoint, pending, reconcile, reporter, resumeSeconds } from './progress'
const requests: { url: string; body: Record<string, unknown> }[] = []
let data: Record<string, unknown>
let session: Session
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
      requests.push({ url: new URL(c.url!).pathname, body: JSON.parse(c.data ?? '{}') })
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
