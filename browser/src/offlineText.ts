import type { MediaSourceInfo, MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Settings } from './contracts'
import { selectSubtitle, tracksOf, type Track } from './player/model'

// External text subtitles of an original download, saved as WebVTT in the download's own
// IndexedDB row. Only rule inputs and cue text are kept: no URL, token or file path.

/** One subtitle track of the saved version. `vtt` is present only for tracks saved with it. */
export type SavedSubtitle = {
  index: number
  language?: string
  title?: string
  label?: string
  default?: true
  forced?: true
  hearingImpaired?: true
  external?: true
  original?: boolean
  vtt?: string
}

/** What the player needs to pick a subtitle offline like the online player would. */
export type OfflineText = {
  /** Language of the audio the original plays by default (the browser plays the file's default). */
  audio?: string
  /** Server default subtitle index of the saved version; 0 is a real track. */
  defaultIndex?: number
  tracks: SavedSubtitle[]
}

export const subtitleLimits = {
  tracks: 12,
  trackBytes: 2 * 1024 * 1024,
  totalBytes: 8 * 1024 * 1024,
  trackMs: 20_000,
  totalMs: 60_000,
}

const clean = (value?: string | null) => value?.trim() || undefined

/** External text tracks worth saving, most useful first, at most `subtitleLimits.tracks`. */
export function savableSubtitles(streams: MediaStream[]): Track[] {
  const text = tracksOf(streams, 'Subtitle').filter(
    (track) =>
      track.IsExternal === true &&
      (track.IsTextSubtitleStream === true ||
        ['srt', 'subrip', 'vtt', 'webvtt'].includes(track.Codec?.toLowerCase() ?? '')),
  )
  const rank = (track: Track) => (track.IsDefault ? 0 : track.IsForced ? 1 : 2)
  return text
    .map((track, order) => ({ track, order }))
    .sort((a, b) => rank(a.track) - rank(b.track) || a.order - b.order)
    .slice(0, subtitleLimits.tracks)
    .map(({ track }) => track)
}

/** Rule inputs of the saved version; cue text is added per track by the downloader. */
export function offlineTextPlan(source: MediaSourceInfo | undefined, item: Item): OfflineText {
  const streams = source?.MediaStreams ?? (item.MediaSources?.length ? [] : (item.MediaStreams ?? []))
  const audioTracks = tracksOf(streams, 'Audio')
  const audio = audioTracks.find((track) => track.Index === source?.DefaultAudioStreamIndex) ?? audioTracks[0]
  const defaultIndex = source?.DefaultSubtitleStreamIndex
  return {
    audio: clean(audio?.Language),
    defaultIndex: Number.isInteger(defaultIndex) && defaultIndex! >= 0 ? defaultIndex! : undefined,
    tracks: tracksOf(streams, 'Subtitle').map((track) => ({
      index: track.Index,
      language: clean(track.Language),
      title: clean(track.Title),
      label: clean(track.DisplayTitle) ?? clean(track.Title),
      default: track.IsDefault === true || undefined,
      forced: track.IsForced === true || undefined,
      hearingImpaired: track.IsHearingImpaired === true || undefined,
      external: track.IsExternal === true || undefined,
      original: typeof track.IsOriginal === 'boolean' ? track.IsOriginal : undefined,
    })),
  }
}

/** A WebVTT body within limits, or undefined. */
export function validVtt(text: string): string | undefined {
  const body = text.replace(/^﻿/, '')
  if (!/^WEBVTT(?:[ \t]|\r?\n|$)/.test(body)) return
  if (new Blob([body]).size > subtitleLimits.trackBytes) return
  return body
}

/** Read a stored row field defensively: old rows have none, malformed rows count as none. */
export function readOfflineText(entry: unknown): OfflineText | undefined {
  if (!entry || typeof entry !== 'object') return
  const value = entry as Record<string, unknown>
  if (!Array.isArray(value.tracks)) return
  const text = (field: unknown) => (typeof field === 'string' ? field.trim() || undefined : undefined)
  const flag = (field: unknown) => (field === true ? (true as const) : undefined)
  const tracks: SavedSubtitle[] = []
  for (const raw of value.tracks) {
    if (!raw || typeof raw !== 'object') continue
    const t = raw as Record<string, unknown>
    if (!Number.isInteger(t.index) || (t.index as number) < 0) continue
    if (tracks.some((other) => other.index === t.index)) continue
    tracks.push({
      index: t.index as number,
      language: text(t.language),
      title: text(t.title),
      label: text(t.label),
      default: flag(t.default),
      forced: flag(t.forced),
      hearingImpaired: flag(t.hearingImpaired),
      external: flag(t.external),
      original: typeof t.original === 'boolean' ? t.original : undefined,
      vtt: typeof t.vtt === 'string' ? validVtt(t.vtt) : undefined,
    })
  }
  if (!tracks.some((track) => track.vtt)) return
  const defaultIndex = value.defaultIndex
  return {
    audio: text(value.audio),
    defaultIndex:
      Number.isInteger(defaultIndex) && (defaultIndex as number) >= 0 ? (defaultIndex as number) : undefined,
    tracks,
  }
}

const asTrack = (track: SavedSubtitle): Track => ({
  Index: track.index,
  Type: 'Subtitle',
  Language: track.language,
  Title: track.title,
  DisplayTitle: track.label,
  IsDefault: track.default === true,
  IsForced: track.forced === true,
  IsHearingImpaired: track.hearingImpaired === true,
  IsExternal: track.external === true,
  IsOriginal: track.original,
})

/**
 * The subtitle an offline original starts with. `show` is a saved track index. `exclusive`
 * means every other text track of the element (e.g. one the browser found in the file) stays
 * off; it is false only when the rule picks a track that was not saved, which the browser may
 * still offer from the file itself.
 */
export function offlineSubtitleChoice(
  text: OfflineText,
  settings: Pick<Settings, 'audio' | 'subtitle' | 'subtitles' | 'profileLanguages'>,
  requested?: number,
): { show?: number; exclusive: boolean } {
  const saved = (index?: number) => text.tracks.find((track) => track.index === index && track.vtt)
  if (requested === -1) return { exclusive: true }
  if (requested !== undefined && saved(requested)) return { show: requested, exclusive: true }
  const audio = text.audio ? ({ Index: -1, Type: 'Audio', Language: text.audio } as Track) : undefined
  const picked = selectSubtitle(text.tracks.map(asTrack), settings, audio, text.defaultIndex, audio)
  if (!picked) return { exclusive: true }
  return saved(picked.Index) ? { show: picked.Index, exclusive: true } : { exclusive: false }
}

/**
 * Fetch the cue text of `wanted` tracks into `plan` within the limits. A track that fails,
 * times out, is too large or is not WebVTT is left out; the video stays intact. Cancelling
 * the download (`signal`) rejects, so the caller discards the whole download.
 * Returns undefined when no track could be saved (the row then looks like an old download).
 */
export async function collectSubtitles(
  plan: OfflineText,
  wanted: Track[],
  fetchOne: (index: number, signal: AbortSignal, timeout: number) => Promise<Blob>,
  signal: AbortSignal,
  now: () => number = Date.now,
): Promise<OfflineText | undefined> {
  const started = now()
  let total = 0
  const tracks = plan.tracks.map((track) => ({ ...track }))
  for (const want of wanted) {
    signal.throwIfAborted()
    const left = subtitleLimits.totalMs - (now() - started)
    if (left <= 0) break
    const target = tracks.find((track) => track.index === want.Index)
    if (!target) continue
    try {
      const blob = await fetchOne(want.Index, signal, Math.min(subtitleLimits.trackMs, left))
      if (blob.size > subtitleLimits.trackBytes || total + blob.size > subtitleLimits.totalBytes) continue
      const vtt = validVtt(await blob.text())
      if (!vtt) continue
      target.vtt = vtt
      total += blob.size
    } catch {
      // One broken subtitle must not cost the download; cancelling it still does.
      signal.throwIfAborted()
    }
  }
  signal.throwIfAborted()
  return tracks.some((track) => track.vtt) ? { ...plan, tracks } : undefined
}
