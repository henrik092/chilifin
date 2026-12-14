import { expect, test } from 'vitest'
import type { MediaSourceInfo } from '@jellyfin/sdk/lib/generated-client/models'
import { mediaInfoLines, safeText, transcodeOutput, type MediaInfoInput } from './mediaInfo'
import type { Track } from './model'

const en = (english: string) => english
const de = (_english: string, german: string) => german

const german = { Type: 'Audio', Index: 1, Codec: 'ac3', Language: 'ger', Channels: 6 } as Track
const english = { Type: 'Audio', Index: 2, Codec: 'aac', Language: 'eng', Channels: 2 } as Track
const pgs = { Type: 'Subtitle', Index: 3, Codec: 'pgssub', Language: 'ger', IsForced: true } as Track
const srt = {
  Type: 'Subtitle',
  Index: 4,
  Codec: 'subrip',
  Language: 'eng',
  Title: '/srv/media/Film.en.srt',
} as Track

const secret = 'abc123secret'
const uhd: MediaSourceInfo = {
  Id: 'source',
  Name: 'Film 2160p',
  Path: '/srv/media/Film (2024)/Film 2160p.mkv',
  Container: 'mkv,webm',
  Bitrate: 58_200_000,
  SupportsDirectPlay: false,
  MediaStreams: [
    {
      Type: 'Video',
      Index: 0,
      Codec: 'hevc',
      Profile: 'Main 10',
      Width: 3840,
      Height: 1600,
      BitDepth: 10,
      VideoRangeType: 'DOVIWithHDR10',
      RealFrameRate: 23.976,
    },
    german,
    english,
    pgs,
    srt,
  ],
  TranscodingUrl:
    `/videos/x/master.m3u8?DeviceId=d&MediaSourceId=source&VideoCodec=h264&AudioCodec=aac&VideoBitrate=19808000` +
    `&MaxHeight=1080&SubtitleMethod=Encode&api_key=${secret}&TranscodeReasons=VideoCodecNotSupported,AudioCodecNotSupported,Bogus`,
}

function input(extra: Partial<MediaInfoInput> = {}): MediaInfoInput {
  return {
    offline: false,
    method: 'Transcode',
    source: uhd,
    versions: 2,
    audio: english,
    subtitle: pgs,
    externalSubtitle: false,
    bitrate: 0,
    maxHeight: 1080,
    mobile: false,
    fallback: false,
    decoded: { width: 1920, height: 800, dropped: 3, frames: 1200 },
    ...extra,
  }
}

const table = (lines: { key: string; value: string }[]) =>
  Object.fromEntries(lines.map((l) => [l.key, l.value]))

test('a transcode shows source, video, what is sent, decoded size, tracks, quality and reasons', () => {
  const info = table(mediaInfoLines(input(), en, 'en'))
  expect(info).toEqual({
    playback: 'Transcoding',
    source: 'Film 2160p · MKV · 4K · 58.2 Mbit/s',
    video: 'HEVC Main 10 · 3840 × 1600 · 10 bit · Dolby Vision · 23.976 fps',
    output: 'H.264 · AAC · ≤ 1080p · 19.8 Mbit/s',
    decoded: '1920 × 800 · 3 dropped frames',
    audio: 'English · AAC · Stereo',
    subtitles: 'German · PGS · forced · burned in',
    quality: 'Automatic · max. 1080p',
    reasons:
      'Video codec not supported, Audio codec not supported, Resolution above the limit, ' +
      'Browser plays only the first audio track, Subtitles burned in',
  })
})

test('German labels and number format', () => {
  const lines = mediaInfoLines(input({ mobile: true, bitrate: 8_000_000, fallback: true }), de, 'de')
  const info = table(lines)
  expect(lines.map((l) => l.label)).toContain('Gesendet als')
  expect(info.playback).toBe('Transcodierung')
  expect(info.source).toBe('Film 2160p · MKV · 4K · 58,2 Mbit/s')
  expect(info.video).toContain('23,976 fps')
  expect(info.quality).toBe('8 Mbit/s · max. 1080p · Mobilfunk')
  expect(info.reasons.split(', ')).toEqual([
    'Videocodec nicht unterstützt',
    'Audiocodec nicht unterstützt',
    'Direktwiedergabe in diesem Browser fehlgeschlagen',
    'Bitrate über der Grenze',
    'Auflösung über der Grenze',
    'Browser spielt nur die erste Tonspur',
    'Untertitel eingebrannt',
  ])
})

test('direct play has no reasons and no output line; one version hides the version name', () => {
  const info = table(
    mediaInfoLines(
      input({
        method: 'DirectPlay',
        versions: 1,
        maxHeight: 0,
        audio: german,
        subtitle: srt,
        externalSubtitle: true,
        decoded: { width: 3840, height: 1600 },
      }),
      en,
      'en',
    ),
  )
  expect(info.playback).toBe('Direct play')
  expect(info.source).toBe('MKV · 4K · 58.2 Mbit/s')
  expect(info.output).toBeUndefined()
  expect(info.reasons).toBeUndefined()
  expect(info.decoded).toBe('3840 × 1600')
  expect(info.audio).toBe('German · Dolby Digital · 5.1')
  // The external file's title is a path and is left out; the language names the track.
  expect(info.subtitles).toBe('English · SRT · separate')
  expect(info.quality).toBe('Automatic')
})

test('no URL, path, token or unknown server text reaches the media info', () => {
  const all = (lines: { label: string; value: string }[]) =>
    lines.map((l) => `${l.label} ${l.value}`).join('\n')
  const texts = [
    all(mediaInfoLines(input(), en, 'en')),
    all(mediaInfoLines(input({ source: { ...uhd, Name: '/srv/media/Film 2160p.mkv' } }), en, 'en')),
    all(mediaInfoLines(input({ source: { ...uhd, Name: 'http://server/Film' } }), de, 'de')),
  ]
  for (const text of texts) {
    expect(text).not.toContain(secret)
    expect(text).not.toMatch(/\/srv|https?:|master\.m3u8|api_key|Bogus|MediaSourceId/i)
  }
  expect(safeText("Director's commentary")).toBe("Director's commentary")
  expect(safeText('C:\\Media\\film.mkv')).toBeUndefined()
  expect(safeText('\\\\nas\\share')).toBeUndefined()
  expect(safeText('token=abc')).toBeUndefined()
  expect(safeText('  ')).toBeUndefined()
})

test('a download shows only what is known locally', () => {
  const info = table(
    mediaInfoLines(
      input({ offline: true, method: undefined, audio: undefined, subtitle: undefined }),
      de,
      'de',
    ),
  )
  expect(info.playback).toBe('Download auf diesem Gerät')
  expect(info.quality).toBeUndefined()
  expect(info.subtitles).toBeUndefined()
  expect(info.reasons).toBeUndefined()
  expect(info.output).toBeUndefined()
})

test('a remux says the streams are copied; a broken transcoding address is ignored', () => {
  expect(transcodeOutput('/videos/x/master.m3u8?VideoCodec=copy&AudioCodec=copy')).toMatchObject({
    video: 'copy',
    audio: 'copy',
    reasons: [],
  })
  const info = table(
    mediaInfoLines(
      input({
        method: 'DirectStream',
        source: { ...uhd, TranscodingUrl: '/videos/x/master.m3u8?videocodec=copy&audiocodec=aac' },
        audio: german,
        subtitle: undefined,
        maxHeight: 0,
      }),
      en,
      'en',
    ),
  )
  expect(info.playback).toBe('Direct stream')
  expect(info.output).toBe('Video original · AAC')
  expect(info.subtitles).toBe('Off')
  expect(info.reasons).toBe('File format not playable in this browser')
  expect(transcodeOutput('http://[bad')).toEqual({ burnIn: false, reasons: [] })
  expect(transcodeOutput(undefined)).toEqual({ burnIn: false, reasons: [] })
})
