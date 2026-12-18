import type { Api } from '@jellyfin/sdk'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { getMediaInfoApi } from '@jellyfin/sdk/lib/utils/api/media-info-api'
import { getMediaSegmentApi } from '@jellyfin/sdk/lib/utils/api/media-segment-api'
import { getShowApi } from '@jellyfin/sdk/lib/utils/api/show-api'
import { getSubtitleApi } from '@jellyfin/sdk/lib/utils/api/subtitle-api'
import type {
  DeviceProfile,
  MediaSourceInfo,
  PlaybackInfoDto,
} from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Play, Session, Settings } from '../contracts'
import { episodeAudio, selectAudio, selectSubtitle, tracksOf, type Track } from './model'
import { resolutionConditions, withinResolution } from './quality'
import { chainOf, followAudio, followSubtitle } from './carriedTracks'

const textFormats = ['srt', 'subrip', 'vtt', 'webvtt']
const encodeFormats = [
  'ass',
  'ssa',
  'pgs',
  'pgssub',
  'dvdsub',
  'dvd_subtitle',
  'vobsub',
  'dvbsub',
  'dvb_subtitle',
]
const timeout = 20_000

export type StreamConfig = {
  bitrate: number
  sourceId?: string
  audio?: number
  subtitle?: number
  forceTranscode?: boolean
  /** Maximum picture height on this device, 0 or missing = none (player-core QualityLimits). */
  maxHeight?: number
}

export type Stream = {
  url: string
  hls: boolean
  method: 'DirectPlay' | 'DirectStream' | 'Transcode'
  playSessionId?: string
  source?: MediaSourceInfo
  audio?: Track
  subtitle?: Track
  externalSubtitle?: boolean
  conversion?: import('../offlineSubtitles').Conversion
}

export function deviceProfile(bitrate: number, maxHeight = 0): DeviceProfile {
  const heightLimit = resolutionConditions(maxHeight)
  return {
    Name: 'ChiliFin Browser',
    ...(bitrate > 0 && { MaxStreamingBitrate: bitrate, MaxStaticBitrate: bitrate }),
    DirectPlayProfiles: [
      { Type: 'Video', Container: 'mp4,m4v,mov', VideoCodec: 'h264', AudioCodec: 'aac' },
      { Type: 'Audio', Container: 'mp3', AudioCodec: 'mp3' },
      { Type: 'Audio', Container: 'aac,m4a,mp4', AudioCodec: 'aac' },
    ],
    TranscodingProfiles: [
      {
        Type: 'Video',
        Context: 'Streaming',
        Protocol: 'hls',
        Container: 'ts',
        VideoCodec: 'h264',
        AudioCodec: 'aac',
        MaxAudioChannels: '2',
        EnableSubtitlesInManifest: false,
        // Scales a transcode down to the device's maximum resolution, as on Android.
        ...(heightLimit.length > 0 && { Conditions: heightLimit }),
      },
      {
        Type: 'Audio',
        Context: 'Streaming',
        Protocol: 'http',
        Container: 'aac',
        AudioCodec: 'aac',
        MaxAudioChannels: '2',
      },
    ],
    CodecProfiles: [
      {
        Type: 'Video',
        Codec: 'h264',
        Conditions: [
          { Condition: 'LessThanEqual', Property: 'VideoBitDepth', Value: '8', IsRequired: false },
          { Condition: 'Equals', Property: 'IsInterlaced', Value: 'false', IsRequired: false },
          ...heightLimit,
        ],
      },
    ],
    SubtitleProfiles: [
      ...textFormats.map((Format) => ({ Format, Method: 'External' as const })),
      ...encodeFormats.map((Format) => ({ Format, Method: 'Encode' as const })),
    ],
  }
}

export function serverMediaUrl(basePath: string, path: string): URL {
  const base = new URL(basePath)
  const prefix = base.pathname.replace(/\/+$/, '')
  base.pathname = `${prefix}/`
  const absolute = /^[a-z][a-z\d+.-]*:|^[/\\]{2}/i.test(path)
  let url = new URL(path, base)
  if (!absolute && path.startsWith('/') && prefix && !url.pathname.startsWith(`${prefix}/`)) {
    url = new URL(path.slice(1), base)
  }
  if (
    !['http:', 'https:'].includes(url.protocol) ||
    url.origin !== base.origin ||
    url.username ||
    url.password ||
    !url.pathname.startsWith(`${prefix}/`)
  ) {
    throw new Error('Invalid media location')
  }
  for (const name of [...url.searchParams.keys()]) {
    if (/^(api[_-]?key|access[_-]?token|x-emby-token|x-mediabrowser-token)$/i.test(name))
      url.searchParams.delete(name)
  }
  url.hash = ''
  return url
}

export function nativeMediaUrl(api: Api, path: string): string {
  const url = serverMediaUrl(api.basePath, path)
  // Browser-managed media requests cannot attach Jellyfin's authorization header.
  if (api.accessToken) url.searchParams.set('ApiKey', api.accessToken)
  return url.href
}

export function hlsRequest(api: Api, path: string, init: RequestInit): Request {
  const url = serverMediaUrl(api.basePath, path)
  const headers = new Headers(init.headers)
  headers.set('Authorization', api.authorizationHeader)
  return new Request(url, {
    ...init,
    headers,
    credentials: 'omit',
    redirect: 'error',
    referrerPolicy: 'no-referrer',
  })
}

export function externalSubtitle(track?: Track): boolean {
  return (
    track !== undefined &&
    (textFormats.includes(track.Codec?.toLowerCase() ?? '') ||
      (track.IsTextSubtitleStream === true &&
        track.DeliveryMethod === 'External' &&
        !encodeFormats.includes(track.Codec?.toLowerCase() ?? '')))
  )
}

function canUseOriginal(
  source: MediaSourceInfo,
  config: StreamConfig,
  audio?: Track,
  subtitle?: Track,
): boolean {
  if (config.forceTranscode) return false
  if (config.bitrate > 0 && (source.Bitrate ?? 0) > config.bitrate) return false
  if (!withinResolution(source, config.maxHeight)) return false
  if (subtitle && !externalSubtitle(subtitle)) return false
  const firstAudio = tracksOf(source.MediaStreams ?? [], 'Audio')[0]
  return !audio || audio.Index === firstAudio?.Index
}

export function directAllowed(
  source: MediaSourceInfo,
  config: StreamConfig,
  audio?: Track,
  subtitle?: Track,
): boolean {
  return source.SupportsDirectPlay === true && canUseOriginal(source, config, audio, subtitle)
}

export async function resolveStream(
  session: Session,
  request: Play,
  config: StreamConfig,
  settings: Settings,
  signal: AbortSignal,
): Promise<Stream> {
  const { api, userId } = session
  const itemId = request.item.Id
  if (!itemId) throw new Error('Missing media item')
  const mediaInfo = getMediaInfoApi(api)
  const profile = deviceProfile(config.bitrate, config.maxHeight)
  const sourceId = config.sourceId ?? request.sourceId
  const preferredRequest = async (id?: string, audio?: number, subtitle?: number, direct = true) => {
    const body: PlaybackInfoDto = {
      UserId: userId,
      DeviceProfile: profile,
      MediaSourceId: id,
      AudioStreamIndex: audio,
      SubtitleStreamIndex: subtitle,
      // Jellyfin 12.4 reports ContainerBitrateExceedsLimit for high-bitrate LAN files when omitted.
      MaxStreamingBitrate: profile.MaxStreamingBitrate ?? 120_000_000,
      EnableDirectPlay: direct,
      EnableDirectStream: direct,
      EnableTranscoding: true,
      AllowVideoStreamCopy: !config.forceTranscode,
      AllowAudioStreamCopy: !config.forceTranscode,
      AutoOpenLiveStream: false,
    }
    const { data } = await mediaInfo.getPostedPlaybackInfo(
      { itemId, playbackInfoDto: body },
      { signal, timeout },
    )
    const offered = data.MediaSources ?? []
    const source = id
      ? offered.find((candidate) => candidate.Id === id)
      : (offered.find((candidate) => candidate.SupportsDirectPlay || candidate.TranscodingUrl) ?? offered[0])
    if (data.ErrorCode || !source?.Id) throw new Error('Playback source unavailable')
    return { source, playSessionId: data.PlaySessionId ?? undefined }
  }

  // Choices the viewer made in the player for the previous episode of this series.
  const chain = chainOf(request, session.key)
  const initialSubtitle =
    config.subtitle ?? (chain.subtitle === null || settings.subtitles === 'off' ? -1 : undefined)
  let negotiation = await preferredRequest(sourceId, config.audio, initialSubtitle, !config.forceTranscode)
  let { source } = negotiation
  const streams = source.MediaStreams ?? []
  const audioTracks = tracksOf(streams, 'Audio')
  const subtitles = tracksOf(streams, 'Subtitle')
  // A manual choice this source does not have (another version, a changed file) falls back to
  // the automatic choice instead of playing without the track.
  const audio =
    (config.audio === undefined ? undefined : audioTracks.find((track) => track.Index === config.audio)) ??
    followAudio(audioTracks, chain) ??
    selectAudio(
      audioTracks,
      settings.audio,
      source.DefaultAudioStreamIndex,
      settings.profileLanguages?.audio,
      episodeAudio(request, settings),
      settings.audioFallback,
    )
  const sourceHint = request.item.MediaSources?.find((candidate) => candidate.Id === source.Id)
  const manualSubtitle =
    config.subtitle === undefined || config.subtitle === -1
      ? undefined
      : subtitles.find((track) => track.Index === config.subtitle)
  const carriedSubtitle = config.subtitle === undefined ? followSubtitle(subtitles, chain) : undefined
  const subtitle =
    config.subtitle === -1 || carriedSubtitle === null
      ? undefined
      : (manualSubtitle ??
        carriedSubtitle ??
        selectSubtitle(
          subtitles,
          settings,
          audio,
          source.DefaultSubtitleStreamIndex ?? sourceHint?.DefaultSubtitleStreamIndex,
          audioTracks.find(
            (track) =>
              track.Index === (source.DefaultAudioStreamIndex ?? sourceHint?.DefaultAudioStreamIndex),
          ),
        ))
  const allowDirect = canUseOriginal(source, config, audio, subtitle)
  const subtitleIndex = subtitle?.Index ?? -1
  const audioChanged =
    (config.audio ?? source.DefaultAudioStreamIndex ?? audioTracks[0]?.Index) !== audio?.Index
  const subtitleChanged = (initialSubtitle ?? source.DefaultSubtitleStreamIndex ?? -1) !== subtitleIndex
  if (audioChanged || subtitleChanged || (!allowDirect && !config.forceTranscode)) {
    negotiation = await preferredRequest(source.Id ?? undefined, audio?.Index, subtitleIndex, allowDirect)
    source = negotiation.source
  }
  if (!directAllowed(source, config, audio, subtitle) && !source.TranscodingUrl && allowDirect) {
    negotiation = await preferredRequest(source.Id ?? undefined, audio?.Index, subtitleIndex, false)
    source = negotiation.source
  }

  const { playSessionId } = negotiation
  const metadata = { source, playSessionId, audio, subtitle, externalSubtitle: externalSubtitle(subtitle) }
  if (allowDirect && directAllowed(source, config, audio, subtitle)) {
    const endpoint = request.item.MediaType === 'Audio' ? 'Audio' : 'Videos'
    const path = api.getUri(`/${endpoint}/${encodeURIComponent(itemId)}/stream`, {
      Static: true,
      MediaSourceId: source.Id,
      PlaySessionId: playSessionId,
      DeviceId: api.deviceInfo.id,
      Tag: source.ETag ?? undefined,
    })
    return { ...metadata, url: serverMediaUrl(api.basePath, path).href, hls: false, method: 'DirectPlay' }
  }
  if (!source.TranscodingUrl) throw new Error('Transcoding unavailable')

  const url = serverMediaUrl(api.basePath, source.TranscodingUrl)
  const hls = source.TranscodingSubProtocol === 'hls' || url.pathname.toLowerCase().endsWith('.m3u8')
  const params = new Map([...url.searchParams].map(([key, value]) => [key.toLowerCase(), value]))
  if (playSessionId && !params.has('playsessionid')) url.searchParams.set('PlaySessionId', playSessionId)
  if (!params.has('deviceid')) url.searchParams.set('DeviceId', api.deviceInfo.id)
  const remux =
    params.get('videocodec')?.toLowerCase() === 'copy' && params.get('audiocodec')?.toLowerCase() === 'copy'
  return { ...metadata, url: url.href, hls, method: remux ? 'DirectStream' : 'Transcode' }
}

/** One subtitle as WebVTT through the SDK (authorization header, no token in a URL). */
export async function subtitleVtt(
  session: Session,
  itemId: string,
  sourceId: string,
  index: number,
  signal: AbortSignal,
  limits: { timeout?: number; maxBytes?: number } = {},
): Promise<Blob> {
  const { maxBytes } = limits
  const local = new AbortController()
  const forward = () => local.abort()
  if (signal.aborted) forward()
  signal.addEventListener('abort', forward)
  const request = getSubtitleApi(session.api).getSubtitle(
    {
      routeItemId: itemId,
      routeMediaSourceId: sourceId,
      routeIndex: index,
      routeFormat: 'vtt',
    },
    {
      signal: local.signal,
      timeout: limits.timeout ?? timeout,
      responseType: 'blob',
      ...(maxBytes && {
        onDownloadProgress: ({ loaded }: { loaded: number }) => {
          if (loaded > maxBytes) local.abort()
        },
      }),
    },
  )
  const { data } = await request.finally(() => signal.removeEventListener('abort', forward))
  const blob = new Blob([data], { type: 'text/vtt' })
  if (maxBytes && blob.size > maxBytes) throw new Error('Subtitle too large')
  return blob
}

export async function subtitleBlob(
  session: Session,
  itemId: string,
  sourceId: string,
  index: number,
  signal: AbortSignal,
): Promise<string> {
  return URL.createObjectURL(await subtitleVtt(session, itemId, sourceId, index, signal))
}

export async function loadPlayerMetadata(
  session: Session,
  itemId: string,
  fields: ('Chapters' | 'Trickplay')[],
  signal: AbortSignal,
) {
  const { data } = await getLibraryApi(session.api).getItems(
    {
      ids: [itemId],
      userId: session.userId,
      fields,
      enableImages: false,
    },
    { signal, timeout },
  )
  const entry = data.Items?.[0]
  return { chapters: entry?.Chapters ?? [], trickplay: entry?.Trickplay }
}

export async function loadSegments(session: Session, itemId: string, signal: AbortSignal) {
  const { data } = await getMediaSegmentApi(session.api).getItemSegments({ itemId }, { signal, timeout })
  return data.Items ?? []
}

export async function loadEpisodes(session: Session, item: Item, signal: AbortSignal) {
  let seriesId = item.SeriesId
  if (!seriesId && item.Id) {
    const { data } = await getLibraryApi(session.api).getItem(
      {
        itemId: item.Id,
        userId: session.userId,
      },
      { signal, timeout },
    )
    seriesId = data.SeriesId
  }
  if (!seriesId) return []
  const { data } = await getShowApi(session.api).getEpisodes(
    {
      seriesId,
      userId: session.userId,
      isMissing: false,
      enableImages: false,
    },
    { signal, timeout },
  )
  return data.Items?.filter((item) => item.Id) ?? []
}
