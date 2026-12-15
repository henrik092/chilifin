import { getDisplayPreferenceApi } from '@jellyfin/sdk/lib/utils/api/display-preference-api'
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

/** Lowercase 32-hex form for UUIDs so hyphenated and plain Jellyfin IDs match. */
function canonicalUuid(id: string): string {
  const plain = id.trim().replace(/-/g, '').toLowerCase()
  return /^[0-9a-f]{32}$/.test(plain) ? plain : id.trim()
}

/** Standard hyphenated UUID for Android's UUIDSerializer; leaves non-UUID IDs unchanged. */
function formatServerUuid(id: string): string {
  const trimmed = id.trim()
  const plain = trimmed.replace(/-/g, '').toLowerCase()
  if (!/^[0-9a-f]{32}$/.test(plain)) return trimmed
  return `${plain.slice(0, 8)}-${plain.slice(8, 12)}-${plain.slice(12, 16)}-${plain.slice(16, 20)}-${plain.slice(20)}`
}

/** Local ISO-8601 date-time without zone suffix, matching Java's ISO_LOCAL_DATE_TIME. */
function formatLocalDateTime(date: Date): string {
  const pad = (n: number, len = 2) => String(n).padStart(len, '0')
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}` +
    `.${pad(date.getMilliseconds(), 3)}`
  )
}

/**
 * Parses both Jellyfin UTC ISO strings and Android LocalDateTime strings (including 6- or 9-digit
 * fractional seconds, which some browsers reject without truncation to milliseconds).
 */
function parseTimestamp(value: string | null | undefined): number | undefined {
  if (typeof value !== 'string') return undefined
  const trimmed = value.trim()
  if (!trimmed) return undefined
  const normalized = trimmed.replace(/(\.\d{3})\d+/, '$1')
  const parsed = Date.parse(normalized)
  return Number.isFinite(parsed) ? parsed : undefined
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

function parseRemovedNextUp(raw: string | null | undefined): Map<string, number> {
  const entries = readRemovedObject(raw)
  const result = new Map<string, number>()
  for (const [seriesId, stamp] of Object.entries(entries)) {
    const ms = parseTimestamp(stamp)
    if (ms === undefined) continue
    const key = canonicalUuid(seriesId)
    const prev = result.get(key)
    if (prev === undefined || ms > prev) result.set(key, ms)
  }
  return result
}

/** Adds or updates [seriesId] in the Android-compatible removeNextUp JSON payload. */
function mergeRemovedNextUp(raw: string | null | undefined, seriesId: string, removedAt: Date): string {
  const current = readRemovedObject(raw)
  const targetCanonical = canonicalUuid(seriesId)
  const next: Record<string, string> = {}
  for (const [k, v] of Object.entries(current)) {
    if (canonicalUuid(k) !== targetCanonical) next[k] = v
  }
  next[formatServerUuid(seriesId)] = formatLocalDateTime(removedAt)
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
      .catch(() => new Map<string, number>()),
  ])
  const raw = page.data.Items ?? []
  // A brand new next episode has no date. A later play of any episode restores the series.
  if (!removed.size) return { items: raw, count: raw.length }
  const checks = new Map<string, Promise<boolean>>()
  const visible = await Promise.all(
    raw.map(async (item) => {
      const series = item.SeriesId
      if (!series) return true
      const key = canonicalUuid(series)
      const since = removed.get(key)
      if (since === undefined || (parseTimestamp(item.UserData?.LastPlayedDate) ?? 0) > since) return true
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
            .then(({ data }) => (parseTimestamp(data.Items?.[0]?.UserData?.LastPlayedDate) ?? 0) > since)
            .catch(() => false),
        )
      return checks.get(key)!
    }),
  )
  return { items: raw.filter((_, i) => visible[i]), count: raw.length }
}

// Each write includes all display preferences, so read after the previous write has settled.
export function removeFromHome(s: Session, item: Item, next: boolean) {
  if (!item.Id || item.UserData?.Played) throw Error('Invalid item')
  const id = item.Id
  if (!next) return clearProgress(s, id)
  const series = item.SeriesId
  if (!series || item.Type !== 'Episode') throw Error('Invalid episode')
  const job = (nextUpQueues.get(s) ?? Promise.resolve()).then(async () => {
    await clearProgress(s, id)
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
