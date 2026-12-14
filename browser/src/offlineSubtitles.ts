import type { MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item } from './contracts'
import { trackName } from './player/model'

// Conversion metadata lives in the same IndexedDB row as the media file. Older rows
// have no conversion field, so the player makes no claim about their subtitles.
export type BurnedSubtitle = {
  language?: string
  title?: string
  codec?: string
  forced?: boolean
}

export type Conversion = { compact: false } | { compact: true; burned?: BurnedSubtitle }

/**
 * What a download with these choices saves. `subtitleStreamIndex` >= 0 in a converted MP4 is
 * burned in by the server (Encode); the track is described from the version that was saved.
 */
export function conversionFor(
  item: Item,
  compact: boolean,
  selection: { mediaSourceId?: string; subtitleStreamIndex?: number },
): Conversion {
  if (!compact) return { compact: false }
  const index = selection.subtitleStreamIndex
  if (index === undefined || index < 0) return { compact: true }
  const source = selection.mediaSourceId
    ? item.MediaSources?.find((s) => s.Id === selection.mediaSourceId)
    : item.MediaSources?.[0]
  if (selection.mediaSourceId && !source) return { compact: true }
  const streams: MediaStream[] =
    source?.MediaStreams ?? (selection.mediaSourceId ? [] : (item.MediaStreams ?? []))
  const track = streams.find((s) => s.Type === 'Subtitle' && s.Index === index)
  // Without the track nothing is claimed about the subtitle of the file.
  if (!track) return { compact: true }
  const clean = (value?: string | null) => value?.trim() || undefined
  return {
    compact: true,
    burned: {
      language: clean(track.Language),
      title: clean(track.DisplayTitle) ?? clean(track.Title),
      codec: clean(track.Codec),
      forced: track.IsForced === true || undefined,
    },
  }
}

/** Treat incomplete or invalid records like old downloads, without a subtitle claim. */
export function readConversion(entry: unknown): Conversion | undefined {
  if (!entry || typeof entry !== 'object' || !('compact' in entry) || typeof entry.compact !== 'boolean')
    return
  if (!entry.compact) return { compact: false }
  const track = 'burned' in entry && entry.burned
  if (!track || typeof track !== 'object') return { compact: true }
  const value = track as Record<string, unknown>
  const text = (field: unknown) => (typeof field === 'string' ? field.trim() || undefined : undefined)
  const burned = {
    language: text(value.language),
    title: text(value.title),
    codec: text(value.codec),
    forced: value.forced === true || undefined,
  }
  return { compact: true, burned }
}

type T = (english: string, german: string) => string

/** Name of a burned-in subtitle in the UI language, e.g. "German · forced". */
export function burnedName(burned: BurnedSubtitle, language: string, t: T): string {
  const name = trackName(
    { Language: burned.language, Title: burned.title, DisplayTitle: burned.title },
    language,
    t('Subtitle', 'Untertitel'),
  )
  return burned.forced ? `${name} · ${t('forced', 'erzwungen')}` : name
}

/** Short line for the downloads list; undefined for downloads without a note. */
export function conversionLine(conversion: Conversion | undefined, language: string, t: T) {
  if (!conversion) return undefined
  if (!conversion.compact) return t('Original file', 'Originaldatei')
  if (!conversion.burned) return 'MP4 720p'
  return `MP4 720p · ${t('Subtitle burned in', 'Untertitel eingebrannt')}: ${burnedName(conversion.burned, language, t)}`
}

/** The note in the player's subtitle menu for a burned-in subtitle. */
export function burnedNote(burned: BurnedSubtitle, language: string, t: T): string {
  const name = burnedName(burned, language, t)
  return t(
    `${name} is burned into this download. It cannot be turned off or changed.`,
    `Der Untertitel „${name}“ ist fest im Video. Du kannst ihn weder ausschalten noch wechseln.`,
  )
}
