import { getSessionApi } from '@jellyfin/sdk/lib/utils/api/session-api'
import { getSystemApi } from '@jellyfin/sdk/lib/utils/api/system-api'
import { getUserDataApi } from '@jellyfin/sdk/lib/utils/api/user-data-api'
import type {
  PlaybackProgressInfo,
  PlaybackStartInfo,
  UserItemDataDto,
} from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Play, Session } from './contracts'
import { read } from './session'

type Stream = {
  playSessionId?: string
  mediaSourceId?: string
  method: 'DirectPlay' | 'Transcode' | 'DirectStream'
  audio?: number
  subtitle?: number
}
type Point = { itemId: string; at: number; ticks: number; ended: boolean; pending: boolean }
const prefix = (s: Session) => 'chili.progress.' + s.key + '.'
const keyOf = (s: Session, id: string) => prefix(s) + id
const running = new Set<string>()
// Retain the last server offset across offline starts. UTC milliseconds survive time zone changes.
const clocks = new WeakMap<Session, { utc: number; elapsed: number }>()
export async function sampleClock(s: Session) {
  const start = performance.now()
  try {
    const { data } = await getSystemApi(s.api).getUtcTime({ timeout: 5000 })
    const elapsed = performance.now()
    const utc = Date.parse(data.ResponseTransmissionTime ?? '') + (elapsed - start) / 2
    if (!Number.isFinite(utc) || elapsed - start > 5000) return
    clocks.set(s, { utc, elapsed })
    localStorage.setItem('offset.' + s.key, JSON.stringify(utc - Date.now()))
  } catch {
    /* Older Jellyfin servers may not expose time sync. */
  }
}
function now(s: Session) {
  const sample = clocks.get(s)
  const wall = Date.now() + read('offset.' + s.key, 0)
  if (!sample) return wall
  const elapsed = sample.utc + performance.now() - sample.elapsed
  // Some browsers suspend performance.now while the machine sleeps.
  return Math.round(Math.abs(elapsed - wall) > 60000 ? wall : elapsed)
}
const tails = new WeakMap<Session, Promise<void>>()
function ordered(s: Session, job: () => Promise<void>) {
  const tail = (tails.get(s) ?? Promise.resolve()).then(job).catch(() => {
    window.dispatchEvent(new Event('chili-sync-error'))
  })
  tails.set(s, tail)
  return tail
}
/** An explicit reset must follow pending uploads and must not erase a later playback checkpoint. */
export function clearProgress(s: Session, itemId: string, mode: 'position' | 'unplayed') {
  const before = localPoint(s, itemId)
  const unchanged = () => !running.has(keyOf(s, itemId)) && before?.at === localPoint(s, itemId)?.at
  const job = (tails.get(s) ?? Promise.resolve()).then(async () => {
    if (!unchanged()) throw Error('Playback changed')
    const api = getUserDataApi(s.api)
    const args = { itemId, userId: s.userId }
    // A rewatch can be both resumable and watched. Preserve the mark and the play count.
    const { data } =
      mode === 'position'
        ? await api.updateItemUserData({ ...args, updateUserItemDataDto: { PlaybackPositionTicks: 0 } })
        : await api.markUnplayedItem(args)
    if (unchanged()) adopt(s, itemId, data ?? {})
  })
  tails.set(
    s,
    job.catch(() => {}),
  )
  return job
}
export function localPoint(s: Session, id: string) {
  return read<Point | null>(keyOf(s, id), null)
}
/** A different tab finished syncing a stop or reset. Ignore intermediate player updates. */
export function confirmedProgress(s: Session, event: StorageEvent) {
  return (
    event.storageArea === localStorage &&
    event.key?.startsWith(prefix(s)) &&
    read<Point | null>(event.key, null)?.pending === false
  )
}
function save(s: Session, p: Point) {
  localStorage.setItem(keyOf(s, p.itemId), JSON.stringify(p))
  window.dispatchEvent(new Event('chili-progress'))
}
export function pending(s: Session) {
  return Object.keys(localStorage)
    .filter((k) => k.startsWith(prefix(s)))
    .map((k) => read<Point | null>(k, null))
    .filter((p): p is Point => !!p?.pending)
}
export function newer(remote: UserItemDataDto, p: Point) {
  const date = Date.parse(remote.LastPlayedDate ?? '')
  return Number.isFinite(date) && date >= p.at
}
// Uploads of unsent positions share the queue with start, progress and stop, so they keep that order.
// A sync that has not started and is still last in the queue already covers a new request.
const waitingSync = new WeakMap<Session, { started: boolean; done: Promise<void> }>()
function syncPending(s: Session) {
  const waiting = waitingSync.get(s)
  if (waiting && !waiting.started && tails.get(s) === waiting.done) return waiting.done
  const entry = { started: false, done: Promise.resolve() }
  entry.done = ordered(s, async () => {
    entry.started = true
    const api = getUserDataApi(s.api)
    for (const itemId of new Set(pending(s).map((p) => p.itemId))) {
      try {
        if (running.has(keyOf(s, itemId))) continue
        const args = { itemId, userId: s.userId }
        const point = localPoint(s, itemId)
        const { data } = await api.getItemUserData(args, { timeout: 5000 })
        if (running.has(keyOf(s, itemId)) || point?.at !== localPoint(s, itemId)?.at) continue
        if (!point?.pending || newer(data, point)) {
          adopt(s, itemId, data)
          continue
        }
        const date = new Date(point.at).toISOString()
        if (point.ended) await api.markPlayedItem({ ...args, datePlayed: date })
        else
          await api.updateItemUserData({
            ...args,
            updateUserItemDataDto: { PlaybackPositionTicks: point.ticks, LastPlayedDate: date },
          })
        if (localPoint(s, itemId)?.at === point.at) save(s, { ...point, pending: false })
      } catch (error) {
        skipMissing(error)
      }
    }
  })
  waitingSync.set(s, entry)
  return entry.done
}
function adopt(s: Session, itemId: string, data: UserItemDataDto) {
  save(s, {
    itemId,
    at: Date.parse(data.LastPlayedDate ?? '') || 0,
    ticks: data.PlaybackPositionTicks ?? 0,
    ended: !!data.Played && !data.PlaybackPositionTicks,
    pending: false,
  })
}
function skipMissing(error: unknown) {
  // An item removed from the library must not block other titles.
  if ((error as { response?: { status: number } }).response?.status !== 404) throw error
  window.dispatchEvent(new Event('chili-sync-error'))
}
// Refreshing saved titles only reads the server, so it runs beside the playback queue and never
// delays start or stop. It keeps one waiting batch per session and leaves unsent or playing titles
// to the queue above.
const refreshes = new WeakMap<Session, { ids: Set<string>; started: boolean; done: Promise<void> }>()
function refresh(s: Session, ids: string[]) {
  if (!ids.length) return Promise.resolve()
  const waiting = refreshes.get(s)
  if (waiting && !waiting.started) {
    for (const id of ids) waiting.ids.add(id)
    return waiting.done
  }
  const batch = { ids: new Set(ids), started: false, done: Promise.resolve() }
  batch.done = (waiting?.done ?? Promise.resolve())
    .then(async () => {
      batch.started = true
      const api = getUserDataApi(s.api)
      for (const itemId of batch.ids) {
        try {
          const point = localPoint(s, itemId)
          if (running.has(keyOf(s, itemId)) || point?.pending) continue
          const { data } = await api.getItemUserData({ itemId, userId: s.userId }, { timeout: 5000 })
          const current = localPoint(s, itemId)
          // Playback or a newer checkpoint during the read wins over the late answer.
          if (running.has(keyOf(s, itemId)) || current?.pending || point?.at !== current?.at) continue
          adopt(s, itemId, data)
        } catch (error) {
          skipMissing(error)
        }
      }
    })
    .catch(() => {
      window.dispatchEvent(new Event('chili-sync-error'))
    })
  refreshes.set(s, batch)
  return batch.done
}
export function reconcile(s: Session, ids: string[] = []) {
  return Promise.all([syncPending(s), refresh(s, ids)]).then(() => {})
}
export function reporter(s: Session, request: Play) {
  const api = getSessionApi(s.api)
  const itemId = request.item.Id!
  const key = keyOf(s, itemId)
  const options = { timeout: 8000, adapter: 'fetch', fetchOptions: { keepalive: true } }
  let info: PlaybackStartInfo | undefined
  let stopped = false
  let started = false
  let previous: Point | undefined
  let queuedProgress: PlaybackProgressInfo | undefined
  function checkpoint(seconds: number, ended = false) {
    if (!Number.isFinite(seconds) || seconds < 0) return
    const ticks = ended ? 0 : Math.round(seconds * 1e7)
    const p = { itemId, at: Math.max(now(s), (previous?.at ?? 0) + 1), ticks, ended, pending: true }
    previous = p
    try {
      save(s, p)
    } catch {
      window.dispatchEvent(new Event('chili-sync-error'))
    }
    return p
  }
  function start(stream: Stream, seconds: number) {
    if (info || stopped) return
    running.add(key)
    info = {
      ItemId: itemId,
      MediaSourceId: stream.mediaSourceId,
      PlaySessionId: stream.playSessionId,
      AudioStreamIndex: stream.audio,
      SubtitleStreamIndex: stream.subtitle,
      CanSeek: true,
      PlayMethod: stream.method,
      PositionTicks: Math.round(seconds * 1e7),
    }
    const playbackStartInfo = info
    if (!request.offline)
      void ordered(s, async () => {
        await api.reportPlaybackStart({ playbackStartInfo }, options)
        started = true
      })
  }
  function progress(seconds: number, paused: boolean) {
    if (!info || stopped) return
    const p = checkpoint(seconds)
    if (!p || request.offline) return
    // Keep one waiting snapshot per playback. A request already on the wire owns its copy.
    const waiting = queuedProgress !== undefined
    queuedProgress = { ...info, PositionTicks: p.ticks, IsPaused: paused }
    if (waiting) return
    void ordered(s, async () => {
      const playbackProgressInfo = queuedProgress!
      queuedProgress = undefined
      if (!started) {
        await api.reportPlaybackStart({ playbackStartInfo: playbackProgressInfo }, options)
        started = true
        if (queuedProgress) return
      }
      await api.reportPlaybackProgress({ playbackProgressInfo }, options)
    })
  }
  function stop(seconds: number, ended: boolean) {
    if (!info || stopped) return
    stopped = true
    running.delete(key)
    const p = checkpoint(seconds, ended)
    if (request.offline) {
      if (navigator.onLine) void reconcile(s)
      return
    }
    const playbackStopInfo = {
      ItemId: itemId,
      MediaSourceId: info.MediaSourceId,
      PlaySessionId: info.PlaySessionId,
      PositionTicks: ended ? request.item.RunTimeTicks || Math.round(seconds * 1e7) : p?.ticks,
    }
    void ordered(s, async () => {
      await api.reportPlaybackStopped({ playbackStopInfo }, options)
      if (p && localPoint(s, itemId)?.at === p.at) save(s, { ...p, pending: false })
    })
  }
  return { start, progress, stop }
}
export function resumeSeconds(s: Session, item: Item, offline = false) {
  const point = localPoint(s, item.Id!)
  if (point && (offline || (point.pending && !newer(item.UserData ?? { Key: '' }, point))))
    return point.ticks / 1e7
  return (item.UserData?.PlaybackPositionTicks ?? 0) / 1e7
}
