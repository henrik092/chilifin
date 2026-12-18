import { getDisplayPreferenceApi } from '@jellyfin/sdk/lib/utils/api/display-preference-api'
import { NextUpFilter, nextUpSeriesKey } from './generated/player.mjs'
import { clearProgress } from './progress'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { getShowApi } from '@jellyfin/sdk/lib/utils/api/show-api'
import type { Item, Session } from './contracts'

// Shared with Android (LatestNextUpService.kt and DisplayPreferencesService.kt).
const NEXT_UP_PREFS_ID = 'default'
const NEXT_UP_PREFS_CLIENT = 'ChiliFin'
const NEXT_UP_REMOVED_KEY = 'removeNextUp'

const nextUpQueues = new WeakMap<Session, Promise<void>>()

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value)

/** Local ISO-8601 date-time without zone suffix, matching Java's ISO_LOCAL_DATE_TIME. */
function formatLocalDateTime(date: Date): string {
  const pad = (n: number, len = 2) => String(n).padStart(len, '0')
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}` +
    `.${pad(date.getMilliseconds(), 3)}`
  )
}

// The Kotlin SDK returns local time. Convert the browser SDK's zoned timestamp
// to the same clock, retaining sub-millisecond digits that Date would discard.
function localPlaybackTime(value: string | null | undefined): string | null {
  if (typeof value !== 'string' || !value) return null
  const extra = value.match(/\.\d{3}(\d{1,6})/)?.[1] ?? ''
  const date = new Date(value.replace(/(\.\d{3})\d+/, '$1'))
  return Number.isFinite(date.getTime()) ? formatLocalDateTime(date) + extra : null
}

function readRemovedObject(raw: string | null | undefined): Record<string, string> {
  if (raw == null || raw === '') return {}
  const parsed: unknown = JSON.parse(raw)
  if (
    !isObject(parsed) ||
    !isObject(parsed.value) ||
    Object.values(parsed.value).some((v) => typeof v !== 'string')
  )
    throw Error('Invalid Next Up preferences')
  return parsed.value as Record<string, string>
}

function parseRemovedNextUp(raw: string | null | undefined) {
  const entries = readRemovedObject(raw)
  const ids = Object.keys(entries)
  return ids.length ? new NextUpFilter(ids, Object.values(entries)) : null
}

/** Adds or updates [seriesId] in the Android-compatible removeNextUp JSON payload. */
function mergeRemovedNextUp(raw: string | null | undefined, seriesId: string, removedAt: Date): string {
  const current = readRemovedObject(raw)
  const targetCanonical = nextUpSeriesKey(seriesId)
  const next: Record<string, string> = {}
  for (const [k, v] of Object.entries(current)) {
    if (nextUpSeriesKey(k) !== targetCanonical) next[k] = v
  }
  next[targetCanonical] = formatLocalDateTime(removedAt)
  return JSON.stringify({ value: next })
}

const params = (s: Session) => ({
  displayPreferencesId: NEXT_UP_PREFS_ID,
  client: NEXT_UP_PREFS_CLIENT,
  userId: s.userId,
})

export async function nextUp(
  s: Session,
  query: Parameters<ReturnType<typeof getShowApi>['getNextUp']>[0],
  opts: { signal: AbortSignal },
) {
  const [page, removed] = await Promise.all([
    getShowApi(s.api).getNextUp(query, opts),
    getDisplayPreferenceApi(s.api)
      .getDisplayPreferences(params(s), opts)
      .then(({ data }) => parseRemovedNextUp(data.CustomPrefs?.[NEXT_UP_REMOVED_KEY]))
      .catch(() => null),
  ])
  const raw = page.data.Items ?? []
  // A brand new next episode has no date. A later play of any episode restores the series.
  if (!removed) return { items: raw, count: raw.length }
  const checks = new Map<string, Promise<boolean>>()
  const visible = await Promise.all(
    raw.map(async (item) => {
      const series = item.SeriesId
      if (!series) return true
      const key = nextUpSeriesKey(series)
      if (removed.visible(key, localPlaybackTime(item.UserData?.LastPlayedDate))) return true
      if (!checks.has(key))
        checks.set(
          key,
          getLibraryApi(s.api)
            .getItems(
              {
                userId: s.userId,
                parentId: series,
                recursive: true,
                includeItemTypes: ['Episode'],
                sortBy: ['DatePlayed'],
                sortOrder: ['Descending'],
                limit: 1,
                enableUserData: true,
              },
              opts,
            )
            .then(({ data }) =>
              removed.visible(key, localPlaybackTime(data.Items?.[0]?.UserData?.LastPlayedDate)),
            )
            .catch(() => false),
        )
      return checks.get(key)!
    }),
  )
  return { items: raw.filter((_, i) => visible[i]), count: raw.length }
}

// Each write includes all display preferences, so read after the previous write has settled.
export function removeFromHome(s: Session, item: Item, next: boolean) {
  if (!item.Id || (next && item.UserData?.Played)) throw Error('Invalid item')
  const id = item.Id
  if (!next) return clearProgress(s, id, 'position')
  const series = item.SeriesId
  if (!series || item.Type !== 'Episode') throw Error('Invalid episode')
  const job = (nextUpQueues.get(s) ?? Promise.resolve()).then(async () => {
    await clearProgress(s, id, 'unplayed')
    const api = getDisplayPreferenceApi(s.api)
    const { data } = await api.getDisplayPreferences(params(s))
    if (!isObject(data) || (data.CustomPrefs != null && !isObject(data.CustomPrefs)))
      throw Error('Invalid preferences')
    const prefs = { ...data.CustomPrefs } as Record<string, string | null>
    const raw = prefs[NEXT_UP_REMOVED_KEY]
    prefs[NEXT_UP_REMOVED_KEY] = mergeRemovedNextUp(raw, series, new Date())
    await api.updateDisplayPreferences({
      ...params(s),
      displayPreferencesDto: { ...data, CustomPrefs: prefs },
    })
  })
  nextUpQueues.set(
    s,
    job.catch(() => {}),
  )
  return job
}
