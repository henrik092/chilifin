import { useEffect, useMemo, useSyncExternalStore } from 'react'
import { getDisplayPreferenceApi } from '@jellyfin/sdk/lib/utils/api/display-preference-api'
import type { Session } from './contracts'
// Catalog and merge rules: player-core/.../ThemePalette.kt and ThemeState.kt, shared with
// Android and desktop.
import {
  ThemeEngine,
  themeClient,
  themeColors,
  themeDefault,
  themePreferencesId,
} from './generated/player.mjs'

// Browser picker order and labels. Every name is a catalog name (checked in theme.test.ts).
const labels = {
  TURQUOISE: ['Turquoise', 'Türkis'],
  PURPLE: ['Purple', 'Lila'],
  BLUE: ['Blue', 'Blau'],
  GREEN: ['Green', 'Grün'],
  ORANGE: ['Orange', 'Orange'],
  BOLD_BLUE: ['Bold blue', 'Kräftiges Blau'],
  OLED_BLACK: ['OLED black', 'OLED-Schwarz'],
  RED: ['Red', 'Rot'],
  BROWN: ['Brown', 'Braun'],
} satisfies Record<string, [string, string]>
export type Color = keyof typeof labels
/** Per theme: accent, text on accent and background as hex without `#`, English and German label. */
export const colors = Object.fromEntries(
  Object.entries(labels).map(([name, [en, de]]) => [name, [...themeColors(name), en, de]]),
) as Record<Color, [accent: string, onAccent: string, background: string, en: string, de: string]>
const fallback = themeDefault() as Color
type Choice = { name: Color; pending?: number }
const isObject = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v)
const flat = (o: Record<string, unknown>) =>
  Object.entries(o).flatMap(([k, v]) => [k, typeof v === 'string' ? v : null])
function record(pairs: string[]) {
  const out: Record<string, string> = {}
  for (let i = 0; i + 1 < pairs.length; i += 2) out[pairs[i]] = pairs[i + 1]
  return out
}

/**
 * The account color theme of one session. The local cache keeps its format
 * (`{ name, pending?, changed?, observed? }` per server and user); only explicit choices carry
 * `pending` and are written. `changed` is the time of the confirmed own choice, kept so a later
 * rollback by another device's delayed write can be repaired; `observed` is the time of a remote
 * choice taken over, kept so an older answer cannot replace it. Neither causes a write by itself.
 * Tabs of the same account share all three. Requests are serialized; choices and refresh signals
 * during a request collapse into one more round, which a choice keeps even if the request fails.
 * After `start()`'s cleanup no late response changes state, storage or the server.
 */
export function themeStore(session: Session, set?: (c: Choice) => void) {
  const key = 'chili.theme.' + session.key
  const api = getDisplayPreferenceApi(session.api)
  const params = { displayPreferencesId: themePreferencesId(), client: themeClient(), userId: session.userId }
  const load = () => {
    try {
      return localStorage.getItem(key)
    } catch {
      return null
    }
  }
  type Stored = [string | null, number | null, number | null, number | null]
  /** Name, pending, confirmed and observed time of a stored choice; the engine drops anything invalid. */
  function parse(raw: string | null): Stored {
    const time = (t: unknown) => (typeof t === 'number' ? t : null)
    try {
      const v: unknown = JSON.parse(raw ?? 'null')
      if (!isObject(v)) return [null, null, null, null]
      return [typeof v.name === 'string' ? v.name : null, time(v.pending), time(v.changed), time(v.observed)]
    } catch {
      return [null, null, null, null]
    }
  }
  let written = load()
  const engine = new ThemeEngine(...parse(written))
  const listeners = new Set<() => void>()
  const choice = (): Choice => {
    const name = (engine.theme ?? fallback) as Color
    const pending = engine.pendingAt ?? undefined
    return pending === undefined ? { name } : { name, pending }
  }
  let state = choice()
  let active = true
  let running: Promise<void> | undefined
  let again = false
  // A choice made during the current round; it earns one more round even if this one fails.
  let edited = false

  /** Publishes a changed choice; after the session ended nobody is told any more. */
  function snapshot() {
    const next = choice()
    if (next.name === state.name && next.pending === state.pending) return
    state = next
    if (!active) return
    listeners.forEach((l) => l())
    set?.(state)
  }
  /** Takes over newer choices another tab stored since our last write or read. */
  function absorb() {
    const stored = load()
    if (stored === written) return
    // The next save compares with what is stored now, so an older entry of another tab is replaced.
    written = stored
    if (engine.absorb(...parse(stored))) snapshot()
  }
  function save() {
    if (engine.theme) {
      const pending = engine.pendingAt
      const changed = engine.confirmedAt
      const observed = engine.observedAt
      const encoded = JSON.stringify(
        pending
          ? { name: engine.theme, pending }
          : changed
            ? { name: engine.theme, changed }
            : observed
              ? { name: engine.theme, observed }
              : { name: engine.theme },
      )
      if (encoded !== written) {
        try {
          localStorage.setItem(key, encoded)
          written = encoded
        } catch {
          // Storage full or blocked: keep the choice in memory and try again with the next save.
        }
      }
    }
    snapshot()
  }
  async function round() {
    absorb()
    const confirmedAt = engine.confirmedAt
    const { data } = await api.getDisplayPreferences(params)
    if (!active) return
    const dto: unknown = data
    if (!isObject(dto)) throw Error('display preferences')
    // Other keys are written back unchanged.
    const prefs = (isObject(dto.CustomPrefs) ? dto.CustomPrefs : {}) as Record<string, string | null>
    absorb()
    // A second tab can acknowledge a write while this GET is in flight. Its answer may be
    // older than the write. Read once from the confirmed state before considering a repair.
    if (engine.confirmedAt != null && engine.confirmedAt !== confirmedAt) {
      again = true
      return
    }
    // Choices made before this merge are covered by it; only later ones need another round.
    again = false
    edited = false
    const hadEdit = engine.pendingAt != null
    const updates = engine.merge(flat(prefs))
    // A second tab may have repaired exactly the same confirmed version in the meantime.
    // Re-read before sending a repair. The merge has marked it pending, so it only waits once.
    if (updates && !hadEdit) {
      again = true
      return
    }
    save()
    if (!updates) return
    await api.updateDisplayPreferences({
      ...params,
      displayPreferencesDto: { ...data, CustomPrefs: { ...prefs, ...record(updates) } },
    })
    if (!active) return
    absorb()
    // A choice made during the write keeps its pending mark and is sent in the next round.
    if (engine.confirm(updates)) save()
  }
  function refresh(): Promise<void> {
    if (running) {
      again = true
      return running
    }
    running = (async () => {
      try {
        do {
          edited = false
          try {
            await round()
          } catch {
            // Keep the last local color; the next refresh signal retries. Only a choice made
            // during this round gets one more, so a lasting failure does not repeat requests.
            again = edited
          }
        } while (again && active)
      } finally {
        running = undefined
      }
    })()
    return running
  }
  return {
    cached: () => state,
    snapshot: () => state,
    subscribe(listener: () => void) {
      listeners.add(listener)
      return () => void listeners.delete(listener)
    },
    sync: refresh,
    /** Explicit choices only, also of the current or default color. Unknown names are ignored. */
    select(name: Color) {
      absorb()
      if (engine.select(name, Date.now())) {
        if (running) edited = true
        save()
      }
      return active ? refresh() : Promise.resolve()
    },
    /** Runs while mounted; returns the cleanup. */
    start() {
      active = true
      const wake = () => {
        if (typeof document === 'undefined' || !document.hidden) void refresh()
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

export function useTheme(session: Session) {
  const store = useMemo(() => themeStore(session), [session])
  useEffect(() => store.start(), [store])
  // Per session: a late answer of a previous account cannot reach this one.
  const current = useSyncExternalStore(store.subscribe, store.snapshot)
  const [accent, on, bg] = colors[current.name] ?? colors[fallback]
  return {
    ...current,
    select: store.select,
    style: { '--accent': '#' + accent, '--on-accent': '#' + on, '--bg': '#' + bg },
  }
}
