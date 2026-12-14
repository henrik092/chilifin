import { useEffect, useMemo, useSyncExternalStore } from 'react'
import { getDisplayPreferenceApi } from '@jellyfin/sdk/lib/utils/api/display-preference-api'
import type { Session } from './contracts'
// Merge rules and cache format: player-core/.../ProfileState.kt, shared with Android and desktop.
import { ProfileEngine } from './generated/player.mjs'

export type PlaybackState = { values: Record<string, string>; failed: boolean; pending: boolean }
const MAX_WRITES = 3
const flat = (o: Record<string, unknown>) =>
  Object.entries(o).flatMap(([k, v]) => [k, typeof v === 'string' ? v : null])
// Keys come from the engine, which only returns known setting names.
function record(pairs: string[]) {
  const out: Record<string, string> = {}
  for (let i = 0; i + 1 < pairs.length; i += 2) out[pairs[i]] = pairs[i + 1]
  return out
}
const isObject = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v)

/**
 * Account-wide playback settings for one session. Local edits apply at once, are stored per
 * server and user, and only edited fields are written. Several tabs of the same account share the
 * stored edits. Requests are serialized; a change during a request triggers one fresh round.
 */
export function playbackStore(session: Session) {
  const key = 'chili.playback.' + session.key
  const api = getDisplayPreferenceApi(session.api)
  const load = () => {
    try {
      return localStorage.getItem(key)
    } catch {
      return null
    }
  }
  let written = load()
  const engine = new ProfileEngine(written)
  const params = { displayPreferencesId: engine.id, client: engine.client, userId: session.userId }
  const listeners = new Set<() => void>()
  let state: PlaybackState
  let failed = false
  let active = true
  let running: Promise<void> | undefined
  let editedDuringRequest = false
  let otherTabRevision = 0

  function snapshot() {
    const pending = engine.pending
    const values = record(engine.values())
    const keys = Object.keys(values)
    const unchanged =
      state &&
      keys.length === Object.keys(state.values).length &&
      keys.every((k) => values[k] === state.values[k])
    if (unchanged && state.failed === failed && state.pending === pending) return
    state = { values: unchanged ? state.values : values, failed, pending }
    listeners.forEach((l) => l())
  }
  /** Takes over edits and confirmations another tab stored since our last write. */
  function absorb() {
    const stored = load()
    if (stored === written) return
    written = stored
    if (engine.absorb(stored)) {
      otherTabRevision++
      snapshot()
    }
  }
  function save() {
    const encoded = engine.encode()
    if (encoded !== written) {
      try {
        localStorage.setItem(key, encoded)
        written = encoded
      } catch {
        // Storage full or blocked: keep the edit in memory and try again with the next change.
      }
    }
    snapshot()
  }
  async function round() {
    let repeatedRead = false
    for (let writes = 0; ;) {
      absorb()
      const revision = otherTabRevision
      const { data } = await api.getDisplayPreferences(params)
      if (!active) return
      const dto: unknown = data
      if (!isObject(dto)) throw Error('display preferences')
      const custom = dto.CustomPrefs
      if (custom != null && !isObject(custom)) throw Error('custom preferences')
      // Other keys are written back unchanged.
      const prefs = (isObject(custom) ? custom : {}) as Record<string, string | null>
      absorb()
      // Another tab confirmed a choice after this read started. An answer older than
      // that confirmation is not evidence that the remote settings need repair.
      if (revision !== otherTabRevision) {
        if (repeatedRead) return
        repeatedRead = true
        continue
      }
      const hadEdit = engine.pending
      const updates = engine.merge(flat(prefs))
      // Repairing a confirmed value leaves no new version for storage events to report.
      // Check the whole document once more before replacing it with a possibly stale response.
      if (updates && !hadEdit && !repeatedRead && writes < MAX_WRITES) {
        repeatedRead = true
        continue
      }
      // The final read may confirm our last write, or reveal a newer edit still to send.
      if (!updates || writes < MAX_WRITES) editedDuringRequest = false
      save()
      // Still unconfirmed after several writes: leave it for the next refresh.
      if (!updates || writes === MAX_WRITES) return
      writes++
      await api.updateDisplayPreferences({
        ...params,
        displayPreferencesDto: { ...data, CustomPrefs: { ...prefs, ...record(updates) } },
      })
      if (!active) return
    }
  }
  function refresh(): Promise<void> {
    if (running) return running
    running = (async () => {
      try {
        do {
          editedDuringRequest = false
          try {
            await round()
            failed = false
          } catch {
            // Local values and pending edits stay; the next refresh signal retries.
            failed = true
          }
          if (active) snapshot()
        } while (editedDuringRequest && active)
      } finally {
        running = undefined
      }
    })()
    return running
  }
  snapshot()
  return {
    snapshot: () => state,
    subscribe(listener: () => void) {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
    refresh,
    /** Explicit user choices only. Invalid values are ignored. */
    select(changes: Record<string, string>) {
      absorb()
      if (!engine.select(flat(changes), Date.now())) return
      if (running) editedDuringRequest = true
      save()
      if (active) void refresh()
    },
    /** Runs while mounted; returns the cleanup. */
    start() {
      active = true
      const visible = () => typeof document === 'undefined' || !document.hidden
      const wake = () => {
        if (visible()) void refresh()
      }
      const storage = (e: StorageEvent) => {
        if (e.key === key) absorb()
      }
      wake()
      const timer = setInterval(wake, 60000)
      if (typeof document !== 'undefined') document.addEventListener('visibilitychange', wake)
      window.addEventListener('online', wake)
      window.addEventListener('storage', storage)
      return () => {
        active = false
        clearInterval(timer)
        if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', wake)
        window.removeEventListener('online', wake)
        window.removeEventListener('storage', storage)
      }
    },
  }
}

export function usePlaybackSync(session: Session) {
  const store = useMemo(() => playbackStore(session), [session])
  useEffect(() => store.start(), [store])
  const state = useSyncExternalStore(store.subscribe, store.snapshot)
  return { ...state, select: store.select }
}
