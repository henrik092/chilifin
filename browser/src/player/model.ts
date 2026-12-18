import type { MediaSegmentDto, MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Play, Settings, SegmentMode } from '../contracts'
import {
  languageKey as canonicalLanguage,
  pickAudioTrack,
  pickSubtitleTrack,
  segmentKey,
  SegmentSchedule,
  TrackInput,
} from '../generated/player.mjs'
export { nextMode } from '../generated/player.mjs'

export const TICKS_PER_SECOND = 10_000_000
export const CONTROLS_TIMEOUT = 4_000

export function seconds(ticks?: number | null): number {
  return Math.max(0, (ticks ?? 0) / TICKS_PER_SECOND)
}

export function formatTime(position: number): string {
  const total = Number.isFinite(position) ? Math.max(0, Math.floor(position)) : 0
  const pad = (value: number) => String(value).padStart(2, '0')
  const h = Math.floor(total / 3600)
  const m = Math.floor(total / 60) % 60
  return h ? `${h}:${pad(m)}:${pad(total % 60)}` : `${m}:${pad(total % 60)}`
}

export function clampPosition(position: number, duration: number): number {
  if (!Number.isFinite(position)) return 0
  return Math.max(0, duration > 0 && Number.isFinite(duration) ? Math.min(position, duration) : position)
}

export function isMobileConnection(): boolean {
  const { connection } = navigator as Navigator & { connection?: { type?: string } }
  return connection?.type === 'cellular'
}

export function scheduleSegments(segments: MediaSegmentDto[]) {
  return new SegmentSchedule(
    segments.map((segment) => segment.Type ?? ''),
    segments.map((segment) => (segment.StartTicks ?? 0) / TICKS_PER_SECOND),
    segments.map((segment) => (segment.EndTicks ?? 0) / TICKS_PER_SECOND),
  )
}

export function activeSegment(
  schedule: SegmentSchedule,
  settings: Pick<Settings, 'skip' | 'outro' | 'recap' | 'preview' | 'commercial'>,
  position: number,
): number {
  return schedule.active(
    position,
    settings.skip,
    settings.outro,
    settings.recap,
    settings.preview,
    settings.commercial,
  )
}

export type Track = MediaStream & { Index: number }

export function tracksOf(streams: MediaStream[], type: 'Audio' | 'Subtitle'): Track[] {
  return streams.filter(
    (stream): stream is Track =>
      stream.Type === type && Number.isInteger(stream.Index) && (stream.Index ?? -1) >= 0,
  )
}

function languageKey(value?: string | null): string {
  return canonicalLanguage(value ?? '')
}

export function segmentMode(settings: Settings, type?: string): SegmentMode {
  const key = segmentKey(type ?? '')
  if (key === 'skip' || key === 'outro' || key === 'preview' || key === 'recap' || key === 'commercial')
    return settings[key]
  return 'off'
}

// Track choice is the shared rule set of all ChiliFin players (player-core TrackPolicy).
// Manual choices in the player win over it; the account wishes win over the server's defaults.
export function trackInputs(tracks: Track[]): TrackInput[] {
  return tracks.map(
    (track) =>
      new TrackInput(
        track.Index,
        track.Language ?? null,
        track.Title ?? null,
        track.IsDefault === true,
        track.IsForced === true,
        track.IsExternal === true,
        // Only a reported flag counts; a missing field means the server does not know.
        typeof track.IsOriginal === 'boolean' ? track.IsOriginal : null,
        track.IsHearingImpaired === true,
        typeof track.Channels === 'number' ? track.Channels : null,
      ),
  )
}

export function episodeAudio(
  request: Pick<Play, 'item' | 'offline' | 'queueAudio'>,
  settings: Pick<Settings, 'audio' | 'seriesAudio'>,
): string | undefined {
  const { item } = request
  if (request.offline || item.Type !== 'Episode' || !item.SeriesId) return undefined
  const saved = settings.seriesAudio?.[item.SeriesId]
  if (typeof saved === 'string') return saved
  return settings.audio ? undefined : request.queueAudio
}

export function selectAudio(
  tracks: Track[],
  preference: string,
  defaultIndex?: number | null,
  profileAudio?: string,
  episodeLanguage?: string,
  /** The account's second language, tried when `preference` names a language the file lacks. */
  fallback?: string,
): Track | undefined {
  const { index } = pickAudioTrack(
    trackInputs(tracks),
    preference,
    defaultIndex ?? null,
    profileAudio ?? null,
    episodeLanguage ?? null,
    fallback ?? '',
  )
  return tracks.find((track) => track.Index === index)
}

export function selectSubtitle(
  tracks: Track[],
  settings: Pick<Settings, 'subtitle' | 'subtitles' | 'profileLanguages'> & Partial<Pick<Settings, 'audio'>>,
  audio: Track | undefined,
  defaultIndex?: number | null,
  serverAudio?: Track,
): Track | undefined {
  const index = pickSubtitleTrack(
    trackInputs(tracks),
    settings.subtitle,
    settings.subtitles,
    audio?.Language ?? null,
    defaultIndex ?? null,
    settings.audio ?? '',
    settings.profileLanguages?.audio ?? null,
    settings.profileLanguages?.subtitle ?? null,
    settings.profileLanguages?.smartSubtitles ?? false,
    serverAudio?.Language ?? null,
  )
  return tracks.find((track) => track.Index === index)
}

const displayNames = new Map<string, Intl.DisplayNames | null>()

function languageDisplayName(language: string): Intl.DisplayNames | null {
  if (displayNames.has(language)) return displayNames.get(language) ?? null
  try {
    const formatter = new Intl.DisplayNames(language, { type: 'language', fallback: 'none' })
    displayNames.set(language, formatter)
    return formatter
  } catch {
    displayNames.set(language, null)
    return null
  }
}

export function trackName(track: MediaStream | undefined, language: string, fallback: string): string {
  const code = languageKey(track?.Language)
  if (code && code !== 'und') {
    try {
      const name = languageDisplayName(language)?.of(code)
      if (name) return name[0].toLocaleUpperCase(language) + name.slice(1)
    } catch {
      // Some servers return a free-form language name in place of a language code.
    }
  }
  return track?.Title || track?.DisplayTitle || fallback
}

export function queueFor(request: Play, episodes: Item[]): { items: Item[]; index: number } {
  const items = request.queue ?? episodes
  const requestedIndex = request.index
  const index =
    requestedIndex !== undefined && request.item.Id && items[requestedIndex]?.Id === request.item.Id
      ? requestedIndex
      : items.findIndex((item) => item.Id !== undefined && item.Id === request.item.Id)
  return index < 0 ? { items: [request.item], index: 0 } : { items, index }
}
