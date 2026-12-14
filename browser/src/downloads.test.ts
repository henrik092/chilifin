import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Session } from './contracts'
import type { Download } from './storage'

const storage = vi.hoisted(() => ({
  rows: [] as Download[],
  list: vi.fn(),
  download: vi.fn(),
}))
vi.mock('./storage', () => ({
  list: storage.list,
  hasDownload: async (s: Session, item: { Id: string }) =>
    storage.rows.some((row) => row.owner === s.key && row.item.Id === item.Id),
  download: storage.download,
  remove: vi.fn(),
  offlineMedia: vi.fn(),
}))
import { abortDownloads, bytesChanged, runningSeason, saveOffline, saveSeason, watchFiles } from './downloads'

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

describe('season downloads', () => {
  const anna = { key: 'anna', userId: 'u-anna', canDownload: true } as Session
  const ben = { key: 'ben', userId: 'u-ben', canDownload: true } as Session
  const episodes = ['e1', 'e2', 'e3'].map((Id) => ({ Id, Name: Id, MediaSources: [{ Id: 's-' + Id }] }))
  const pick = () => ({})
  // A download that waits until the test lets it finish, and stores the row for its account.
  function controlled() {
    const waiting = new Map<string, () => void>()
    storage.download.mockImplementation(async (...args: unknown[]) => {
      const [s, item, , , signal] = args as [Session, { Id: string }, boolean, object, AbortSignal]
      await new Promise<void>((resolve, reject) => {
        waiting.set(item.Id, resolve)
        signal.addEventListener('abort', () => reject(new Error('aborted')))
      }).finally(() => waiting.delete(item.Id))
      storage.rows.push({ owner: s.key, item: { Id: item.Id }, size: 1 })
    })
    storage.list.mockImplementation(async (s: Session) => storage.rows.filter((r) => r.owner === s.key))
    return async (id: string) => {
      await vi.waitFor(() => expect([...waiting.keys()], id).toContain(id))
      waiting.get(id)!()
      waiting.delete(id)
    }
  }

  it('cancels only its own account, keeps saved episodes and loads only the rest after signing in again', async () => {
    const finish = controlled()
    const run = saveSeason(anna, { seasonId: 's1', title: 'Show · Season 1' }, episodes, false, pick)
    expect(runningSeason()?.owner).toBe('anna')
    // Only one season at a time, and never for an account without download permission.
    expect(await saveSeason(ben, { seasonId: 's2', title: 'x' }, episodes, false, pick)).toBeUndefined()
    await finish('e1')
    // Another account signing out does not touch Anna's run.
    abortDownloads('ben')
    await vi.waitFor(() => expect(storage.download).toHaveBeenCalledTimes(2))
    // Anna signs out while episode 2 is loading.
    abortDownloads('anna')
    expect(await run).toEqual({ saved: 1, skipped: 0, failed: 0, outcome: 'cancelled' })
    expect(runningSeason()).toBeUndefined()
    expect(storage.rows.map((r) => r.item.Id)).toEqual(['e1'])
    // An existence check must not load the full library and subtitle payloads for every episode.
    expect(storage.list).not.toHaveBeenCalled()
    // Signed in again: a new session object for the same account resumes with the missing ones.
    storage.download.mockClear()
    const again = { ...anna }
    const second = saveSeason(again, { seasonId: 's1', title: 'Show · Season 1' }, episodes, true, pick)
    await finish('e2')
    await finish('e3')
    expect(await second).toEqual({ saved: 2, skipped: 1, failed: 0, outcome: 'done' })
    expect(storage.download.mock.calls.map((c) => (c[1] as { Id: string }).Id)).toEqual(['e2', 'e3'])
    expect(storage.download.mock.calls.every((c) => c[2] === true)).toBe(true)
    // Saved for Anna only; Ben's list stays empty.
    expect(await storage.list(ben)).toEqual([])
  })

  it('stops a quickly cancelled run before any data is requested', async () => {
    controlled()
    const run = saveSeason(anna, { seasonId: 's1', title: 't' }, episodes, false, pick)
    runningSeason()!.controller.abort()
    expect((await run)?.outcome).toBe('cancelled')
    expect(storage.download).not.toHaveBeenCalled()
  })

  it('refuses accounts without download permission', async () => {
    const run = await saveSeason(
      { ...anna, canDownload: false },
      { seasonId: 's1', title: 't' },
      episodes,
      false,
      pick,
    )
    expect(run).toBeUndefined()
    expect(runningSeason()).toBeUndefined()
  })

  it('reports failed episodes and stops after two in a row', async () => {
    storage.download.mockRejectedValue(new Error('403'))
    const result = await saveSeason(anna, { seasonId: 's1', title: 't' }, episodes, false, pick)
    expect(result).toEqual({ saved: 0, skipped: 0, failed: 2, outcome: 'stopped' })
    expect(storage.download).toHaveBeenCalledTimes(2)
  })
})
