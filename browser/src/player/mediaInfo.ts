import type { MediaSourceInfo, MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Context } from '../contracts'
import { resolutionName, transcodeReasons } from '../generated/player.mjs'
import { trackName, tracksOf, type Track } from './model'
import { bitrateText, exceededLimits, qualitySummary, videoStream } from './quality'

// The compact media info of the browser player: the same overview as the PC's options menu
// (how the server delivers the item, the source, its video stream, what the browser decodes, the
// chosen tracks and quality) plus why the server transcodes. Never shows a URL, a path, a token
// or other server text that is not meant for viewers: free text that looks like a location is
// left out, and transcoding reasons pass player-core's list of known names.

type T = Context['t']
export type InfoLine = { key: string; label: string; value: string }

export type MediaInfoInput = {
  offline: boolean
  method?: 'DirectPlay' | 'DirectStream' | 'Transcode'
  source?: MediaSourceInfo
  /** Number of versions of the item; the version name is only shown when there is a choice. */
  versions: number
  audio?: Track
  subtitle?: Track
  externalSubtitle?: boolean
  /** Bitrate limit in effect (0 = automatic) and maximum picture height (0 = none). */
  bitrate: number
  maxHeight: number
  mobile: boolean
  /** The browser could not play the original and the player switched to transcoding. */
  fallback: boolean
  /** Name of the subtitle burned into a converted download when it was saved; missing = unknown. */
  burnedSubtitle?: string
  /** What the browser actually decodes; 0 while unknown. */
  decoded: { width: number; height: number; dropped?: number; frames?: number }
}

/** Free text from the server, unless it looks like a location (path, URL, file share). */
export function safeText(value?: string | null): string | undefined {
  const text = value?.trim()
  if (!text || /[/\\]|:\/\/|^[a-z]:/i.test(text) || /api[_-]?key|token/i.test(text)) return undefined
  return text
}

function number(value: number, digits: number, language: string): string {
  return new Intl.NumberFormat(language, { maximumFractionDigits: digits }).format(value)
}

/** Product names of codecs, as on the PC. */
export function codecName(codec?: string | null): string | undefined {
  const c = codec?.trim().toLowerCase()
  if (!c) return undefined
  const names: Record<string, string> = {
    h264: 'H.264',
    avc: 'H.264',
    avc1: 'H.264',
    hevc: 'HEVC',
    h265: 'HEVC',
    hvc1: 'HEVC',
    hev1: 'HEVC',
    av1: 'AV1',
    vp9: 'VP9',
    vp8: 'VP8',
    mpeg2video: 'MPEG-2',
    mpeg4: 'MPEG-4',
    vc1: 'VC-1',
    aac: 'AAC',
    ac3: 'Dolby Digital',
    eac3: 'Dolby Digital Plus',
    truehd: 'Dolby TrueHD',
    dts: 'DTS',
    flac: 'FLAC',
    opus: 'Opus',
    vorbis: 'Vorbis',
    mp3: 'MP3',
    subrip: 'SRT',
    srt: 'SRT',
    webvtt: 'WebVTT',
    vtt: 'WebVTT',
    ass: 'ASS',
    ssa: 'SSA',
    pgssub: 'PGS',
    pgs: 'PGS',
    dvdsub: 'VobSub',
    dvd_subtitle: 'VobSub',
    dvbsub: 'DVB',
    dvb_subtitle: 'DVB',
  }
  return names[c] ?? safeText(c.toUpperCase())
}

/** Jellyfin's VideoRangeType names in the usual product spelling, as on the PC. */
export function rangeName(range?: string | null): string | undefined {
  if (!range || range === 'Unknown') return undefined
  if (/^dovi/i.test(range)) return 'Dolby Vision'
  if (/^hdr10plus$/i.test(range)) return 'HDR10+'
  return safeText(range)
}

function channels(t: T, count?: number | null): string | undefined {
  if (!count || count < 1) return undefined
  return (
    { 1: t('Mono', 'Mono'), 2: t('Stereo', 'Stereo'), 6: '5.1', 8: '7.1' }[count] ??
    t('{0} ch', '{0} Kanäle', count)
  )
}

/** Non-empty texts joined with " · "; falsy parts (missing data, false conditions, 0) are skipped. */
function joined(...parts: (string | number | undefined | null | false)[]): string {
  return parts.filter((part): part is string => typeof part === 'string' && part !== '').join(' · ')
}

function videoLine(video: MediaStream, language: string): string {
  const rate = video.RealFrameRate ?? video.AverageFrameRate
  return joined(
    [codecName(video.Codec), safeText(video.Profile)].filter(Boolean).join(' ') || undefined,
    video.Width && video.Height ? `${video.Width} × ${video.Height}` : undefined,
    video.BitDepth && video.BitDepth > 8 ? `${video.BitDepth} bit` : undefined,
    rangeName(video.VideoRangeType),
    rate && rate > 0 && Number.isFinite(rate) ? `${number(rate, 3, language)} fps` : undefined,
  )
}

/**
 * What the server sends while transcoding or remuxing, read from known parameters of its
 * transcoding request. The request itself is never shown.
 */
export function transcodeOutput(transcodingUrl?: string | null): {
  video?: string
  audio?: string
  maxHeight?: number
  bitrate?: number
  burnIn: boolean
  reasons: string[]
} {
  if (!transcodingUrl) return { burnIn: false, reasons: [] }
  let params: URLSearchParams
  try {
    params = new URL(transcodingUrl, 'http://server.invalid').searchParams
  } catch {
    return { burnIn: false, reasons: [] }
  }
  const get = (name: string) => {
    for (const [key, value] of params) if (key.toLowerCase() === name.toLowerCase()) return value
    return undefined
  }
  const count = (name: string) => {
    const value = Number(get(name))
    return Number.isFinite(value) && value > 0 ? value : undefined
  }
  const codec = (name: string) => get(name)?.split(',')[0]
  return {
    video: codec('VideoCodec'),
    audio: codec('AudioCodec'),
    maxHeight: count('MaxHeight') ?? count('Height'),
    bitrate: count('VideoBitrate'),
    burnIn: get('SubtitleMethod')?.toLowerCase() === 'encode',
    reasons: transcodeReasons(get('TranscodeReasons') ?? null),
  }
}

const reasonLabels: Record<string, [string, string]> = {
  ContainerNotSupported: ['Container not supported', 'Container nicht unterstützt'],
  VideoCodecNotSupported: ['Video codec not supported', 'Videocodec nicht unterstützt'],
  AudioCodecNotSupported: ['Audio codec not supported', 'Audiocodec nicht unterstützt'],
  SubtitleCodecNotSupported: ['Subtitle format not supported', 'Untertitelformat nicht unterstützt'],
  AudioIsExternal: ['Audio is a separate file', 'Ton liegt als eigene Datei vor'],
  SecondaryAudioNotSupported: ['Second audio track not supported', 'Weitere Tonspur nicht unterstützt'],
  VideoProfileNotSupported: ['Video profile not supported', 'Videoprofil nicht unterstützt'],
  VideoLevelNotSupported: ['Video level not supported', 'Videolevel nicht unterstützt'],
  VideoResolutionNotSupported: ['Resolution above the limit', 'Auflösung über der Grenze'],
  VideoBitDepthNotSupported: ['Bit depth not supported', 'Farbtiefe nicht unterstützt'],
  VideoFramerateNotSupported: ['Frame rate not supported', 'Bildrate nicht unterstützt'],
  RefFramesNotSupported: ['Reference frames not supported', 'Referenzbilder nicht unterstützt'],
  AnamorphicVideoNotSupported: ['Anamorphic video not supported', 'Anamorphes Video nicht unterstützt'],
  InterlacedVideoNotSupported: ['Interlaced video not supported', 'Zeilensprungverfahren nicht unterstützt'],
  AudioChannelsNotSupported: ['Audio channels not supported', 'Tonkanäle nicht unterstützt'],
  AudioProfileNotSupported: ['Audio profile not supported', 'Audioprofil nicht unterstützt'],
  AudioSampleRateNotSupported: ['Sample rate not supported', 'Abtastrate nicht unterstützt'],
  AudioBitDepthNotSupported: ['Audio bit depth not supported', 'Audio-Bittiefe nicht unterstützt'],
  ContainerBitrateExceedsLimit: ['Bitrate above the limit', 'Bitrate über der Grenze'],
  VideoBitrateNotSupported: ['Video bitrate above the limit', 'Videobitrate über der Grenze'],
  AudioBitrateNotSupported: ['Audio bitrate above the limit', 'Audiobitrate über der Grenze'],
  UnknownVideoStreamInfo: ['Video stream unknown', 'Videospur unbekannt'],
  UnknownAudioStreamInfo: ['Audio stream unknown', 'Tonspur unbekannt'],
  DirectPlayError: ['Direct play failed', 'Direktwiedergabe fehlgeschlagen'],
  VideoRangeTypeNotSupported: ['HDR type not supported', 'HDR-Art nicht unterstützt'],
  VideoCodecTagNotSupported: ['Codec tag not supported', 'Codec-Kennung nicht unterstützt'],
  StreamCountExceedsLimit: ['Too many streams', 'Zu viele Spuren'],
  VideoRotationNotSupported: ['Rotated video not supported', 'Gedrehtes Video nicht unterstützt'],
}

/**
 * Why the item is not played as it is: the server's known reasons first, then what this player
 * decided itself (limits, track choice, fallback). Empty for direct play.
 */
export function transcodeReasonTexts(input: MediaInfoInput, t: T): string[] {
  if (input.offline || !input.method || input.method === 'DirectPlay') return []
  const output = transcodeOutput(input.source?.TranscodingUrl)
  // Every known name has a label; a name added to player-core first is shown as it is.
  const texts = output.reasons.map((reason) => (reasonLabels[reason] ? t(...reasonLabels[reason]) : reason))
  const add = (text: string) => {
    if (!texts.includes(text)) texts.push(text)
  }
  if (input.fallback)
    add(t('Direct play failed in this browser', 'Direktwiedergabe in diesem Browser fehlgeschlagen'))
  const limits = exceededLimits(input.source, input.bitrate, input.maxHeight)
  if (limits.includes('bitrate')) add(t('Bitrate above the limit', 'Bitrate über der Grenze'))
  if (limits.includes('resolution')) add(t('Resolution above the limit', 'Auflösung über der Grenze'))
  const firstAudio = tracksOf(input.source?.MediaStreams ?? [], 'Audio')[0]
  if (input.audio && firstAudio && input.audio.Index !== firstAudio.Index)
    add(t('Browser plays only the first audio track', 'Browser spielt nur die erste Tonspur'))
  if (input.subtitle && !input.externalSubtitle) add(t('Subtitles burned in', 'Untertitel eingebrannt'))
  if (!texts.length && input.source?.SupportsDirectPlay === false)
    add(t('File format not playable in this browser', 'Dateiformat im Browser nicht abspielbar'))
  return texts
}

function trackLine(track: Track, language: string, t: T): string {
  return joined(
    trackName(
      { ...track, Title: safeText(track.Title), DisplayTitle: safeText(track.DisplayTitle) },
      language,
      t('Track', 'Spur') + ` ${track.Index}`,
    ),
    codecName(track.Codec),
    channels(t, track.Channels),
    track.IsForced && t('forced', 'erzwungen'),
  )
}

function methodText(input: MediaInfoInput, t: T): string {
  if (input.offline) return t('Download on this device', 'Download auf diesem Gerät')
  switch (input.method) {
    case 'DirectPlay':
      return t('Direct play', 'Direktwiedergabe')
    case 'DirectStream':
      return t('Direct stream', 'Direktstream')
    case 'Transcode':
      return t('Transcoding', 'Transcodierung')
    default:
      return t('Loading…', 'Wird geladen …')
  }
}

/** The media info, line by line. Lines without data are left out. */
export function mediaInfoLines(input: MediaInfoInput, t: T, language: string): InfoLine[] {
  const lines: InfoLine[] = []
  const line = (key: string, label: string, value?: string) => {
    if (value) lines.push({ key, label, value })
  }
  const { source } = input
  const video = videoStream(source)
  line('playback', t('Playback', 'Wiedergabe'), methodText(input, t))
  line(
    'source',
    t('Source', 'Quelle'),
    joined(
      input.versions > 1 && safeText(source?.Name),
      safeText(source?.Container?.split(',')[0]?.toUpperCase()),
      resolutionName(video?.Width ?? null, video?.Height ?? null) ?? undefined,
      source?.Bitrate && source.Bitrate > 0 && bitrateText(source.Bitrate, language),
    ),
  )
  if (video) line('video', t('Video', 'Video'), videoLine(video, language))
  if (!input.offline && input.method && input.method !== 'DirectPlay') {
    const output = transcodeOutput(source?.TranscodingUrl)
    const original = t('original', 'Original')
    line(
      'output',
      t('Sent as', 'Gesendet als'),
      joined(
        output.video &&
          (output.video.toLowerCase() === 'copy'
            ? `${t('Video', 'Video')} ${original}`
            : codecName(output.video)),
        output.audio &&
          (output.audio.toLowerCase() === 'copy'
            ? `${t('Audio', 'Ton')} ${original}`
            : codecName(output.audio)),
        output.maxHeight && `≤ ${output.maxHeight}p`,
        output.bitrate && bitrateText(output.bitrate, language),
      ),
    )
  }
  const { decoded } = input
  if (decoded.width > 0 && decoded.height > 0) {
    const dropped =
      decoded.frames && decoded.frames > 0 && decoded.dropped !== undefined
        ? `${number(decoded.dropped, 0, language)} ${t('dropped frames', 'verworfene Bilder')}`
        : undefined
    line('decoded', t('Decoded', 'Dekodiert'), joined(`${decoded.width} × ${decoded.height}`, dropped))
  }
  if (input.audio) line('audio', t('Audio', 'Ton'), trackLine(input.audio, language, t))
  // A download picks its tracks in the browser itself; the player's track panels show them.
  if (!input.offline && tracksOf(source?.MediaStreams ?? [], 'Subtitle').length)
    line(
      'subtitles',
      t('Subtitles', 'Untertitel'),
      input.subtitle
        ? joined(
            trackLine(input.subtitle, language, t),
            input.externalSubtitle ? t('separate', 'separat') : t('burned in', 'eingebrannt'),
          )
        : t('Off', 'Aus'),
    )
  // Only a download with a note about its conversion says anything about its subtitle.
  if (input.offline && input.burnedSubtitle)
    line(
      'subtitles',
      t('Subtitles', 'Untertitel'),
      joined(input.burnedSubtitle, t('burned in when saved', 'beim Speichern eingebrannt')),
    )
  if (!input.offline) {
    line(
      'quality',
      t('Quality', 'Qualität'),
      joined(
        qualitySummary(input.bitrate, input.maxHeight, t, language),
        input.mobile && t('cellular', 'Mobilfunk'),
      ),
    )
  }
  const reasons = transcodeReasonTexts(input, t)
  if (reasons.length) line('reasons', t('Why', 'Grund'), reasons.join(', '))
  return lines
}
