import type { MediaSegmentDto, MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Play, Settings } from '../contracts'

export const TICKS_PER_SECOND = 10_000_000
export const SEEK_STEP = 10
export const NEXT_COUNTDOWN = 10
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

export function activeSegment(segments: MediaSegmentDto[], position: number): MediaSegmentDto | undefined {
  return segments.find(
    (segment) =>
      segment.Type &&
      segment.Type !== 'Unknown' &&
      seconds(segment.StartTicks) <= position &&
      position < seconds(segment.EndTicks),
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
  const key = value?.trim().toLowerCase().split(/[-_]/)[0] ?? ''
  const aliases: Record<string, string> = {
    deu: 'de',
    ger: 'de',
    eng: 'en',
    jpn: 'ja',
    fra: 'fr',
    fre: 'fr',
    spa: 'es',
    ita: 'it',
    por: 'pt',
    kor: 'ko',
    zho: 'zh',
    chi: 'zh',
    rus: 'ru',
    nld: 'nl',
    dut: 'nl',
    tur: 'tr',
    pol: 'pl',
    ara: 'ar',
  }
  return Object.hasOwn(aliases, key) ? aliases[key] : key
}

export function trackLanguage(track?: Track): string | undefined {
  const key = languageKey(track?.Language)
  return key && !['auto', 'default', 'original', 'und'].includes(key) ? key : undefined
}

function preferredLanguage(tracks: Track[], preference: string): Track | undefined {
  const key = languageKey(preference)
  if (key === 'original') return tracks.find((track) => track.IsOriginal)
  if (!key || key === 'auto' || key === 'default' || key === 'und') return undefined
  return tracks.find((track) => languageKey(track.Language) === key)
}

export function episodeAudio(request: Play, settings: Settings): string | undefined {
  const { item } = request
  if (item.Type !== 'Episode' || !item.SeriesId) return undefined
  const saved = settings.seriesAudio?.[item.SeriesId]
  if (typeof saved === 'string') return saved
  return settings.audio ? undefined : request.queueAudio
}

export function selectAudio(
  tracks: Track[],
  preference: string,
  defaultIndex?: number | null,
  episodeLanguage?: string,
): Track | undefined {
  return (
    preferredLanguage(tracks, episodeLanguage ?? '') ??
    preferredLanguage(tracks, preference) ??
    tracks.find((track) => track.Index === defaultIndex) ??
    tracks.find((track) => track.IsDefault) ??
    tracks[0]
  )
}

export function selectSubtitle(
  tracks: Track[],
  settings: Pick<Settings, 'subtitle' | 'subtitles'>,
  audio: Track | undefined,
  defaultIndex?: number | null,
): Track | undefined {
  if (settings.subtitles === 'off') return undefined
  const preferred = preferredLanguage(tracks, settings.subtitle)
  const serverDefault = tracks.find((track) => track.Index === defaultIndex)
  const forced = tracks.filter((track) => track.IsForced)
  const forcedTrack =
    preferredLanguage(forced, settings.subtitle) ??
    preferredLanguage(forced, audio?.Language ?? '') ??
    (serverDefault?.IsForced ? serverDefault : undefined) ??
    (!languageKey(audio?.Language) && !languageKey(settings.subtitle) ? forced[0] : undefined)
  if (settings.subtitles === 'forced') return forcedTrack
  if (settings.subtitles === 'always')
    return preferred ?? serverDefault ?? tracks.find((track) => track.IsDefault) ?? tracks[0]
  if (preferred && languageKey(preferred.Language) !== languageKey(audio?.Language)) return preferred
  return forcedTrack ?? serverDefault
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

export function nextMode(autoplay: boolean, still: number, unattended: number): 'manual' | 'ask' | 'auto' {
  if (!autoplay) return 'manual'
  return still > 0 && unattended >= still ? 'ask' : 'auto'
}
