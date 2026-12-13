import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Session } from './contracts'
import type { Download } from './storage'

const storage = vi.hoisted(() => ({
  rows: [] as Download[],
  list: vi.fn(),
  download: vi.fn(),
}))
vi.mock('./storage', () => ({
  list: storage.list,
  download: storage.download,
  remove: vi.fn(),
  offlineUrl: vi.fn(),
}))
import { bytesChanged, saveOffline, watchFiles } from './downloads'

const session = { key: 'a', userId: '1' } as Session
const item = { Id: 'm1', Name: 'Movie' }
const row = (id: string): Download => ({ owner: 'a', item: { Id: id }, size: 1 })
const later = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => (resolve = r))
  return { promise, resolve }
}
beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('window', new EventTarget())
  vi.stubGlobal('navigator', { storage: {} })
  storage.list.mockReset()
  storage.download.mockReset()
  storage.list.mockImplementation(async () => storage.rows)
  storage.rows = []
})
afterEach(async () => {
  // Let the pending redraw fire so module state does not leak into the next test.
  await vi.runAllTimersAsync()
  vi.useRealTimers()
})

it('keeps byte progress local and reads the stored list only when a job starts or ends', async () => {
  const shown: Download[][] = []
  const stop = watchFiles(
    session,
    (rows) => shown.push(rows),
    () => {},
  )
  let redraws = 0
  window.addEventListener('chili-download-bytes', () => redraws++)
  const half = later<void>()
  const done = later<void>()
  storage.download.mockImplementation(async (...args: unknown[]) => {
    const progress = args[5] as (n: number) => void
    for (let n = 1; n <= 500; n++) progress(n * 1000)
    await half.promise
    for (let n = 501; n <= 1000; n++) progress(n * 1000)
    await done.promise
    storage.rows = [row('m1')]
  })
  const saved = saveOffline(session, item, false, {})
  await vi.advanceTimersByTimeAsync(300)
  half.resolve()
  await vi.advanceTimersByTimeAsync(300)
  // One read on mount and one when the job started; 1000 byte updates redraw twice.
  expect(storage.list).toHaveBeenCalledTimes(2)
  expect(redraws).toBe(2)
  done.resolve()
  expect(await saved).toBe(true)
  await vi.advanceTimersByTimeAsync(0)
  // Finishing the job reads the list again, so the saved title shows up.
  expect(storage.list).toHaveBeenCalledTimes(3)
  expect(shown.at(-1)).toEqual([row('m1')])
  stop()
})

it('shows the newest list when stored list answers arrive out of order', async () => {
  const answers = [later<Download[]>(), later<Download[]>(), later<Download[]>()]
  let call = 0
  storage.list.mockImplementation(() => answers[call++].promise)
  const shown: Download[][] = []
  let failed = 0
  const stop = watchFiles(
    session,
    (rows) => shown.push(rows),
    () => failed++,
  )
  window.dispatchEvent(new Event('chili-files'))
  window.dispatchEvent(new Event('chili-files'))
  answers[2].resolve([row('new')])
  await vi.advanceTimersByTimeAsync(0)
  answers[0].resolve([])
  answers[1].resolve([row('old')])
  await vi.advanceTimersByTimeAsync(0)
  expect(shown).toEqual([[row('new')]])
  expect(failed).toBe(0)
  stop()
})

it('reports failures, ignores cancelled jobs and does not start a job twice', async () => {
  storage.download.mockRejectedValueOnce(new Error('quota'))
  await expect(saveOffline(session, item, false, {})).rejects.toThrow('quota')
  const running = later<void>()
  storage.download.mockImplementation(async (...args: unknown[]) => {
    const signal = args[4] as AbortSignal
    await running.promise
    if (signal.aborted) throw new Error('aborted')
  })
  const first = saveOffline(session, item, false, {})
  expect(await saveOffline(session, item, false, {})).toBe(false)
  const { abortDownloads } = await import('./downloads')
  abortDownloads('a')
  running.resolve()
  expect(await first).toBe(false)
  expect(storage.download).toHaveBeenCalledTimes(2)
})

it('redraws at most once per waiting interval', async () => {
  let redraws = 0
  window.addEventListener('chili-download-bytes', () => redraws++)
  for (let i = 0; i < 100; i++) bytesChanged()
  await vi.advanceTimersByTimeAsync(249)
  expect(redraws).toBe(0)
  await vi.advanceTimersByTimeAsync(1)
  expect(redraws).toBe(1)
  bytesChanged()
  await vi.advanceTimersByTimeAsync(250)
  expect(redraws).toBe(2)
})
