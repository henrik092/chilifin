import axios from 'axios'
import { Api } from '@jellyfin/sdk'
import type {
  MediaSourceInfo,
  PlaybackInfoDto,
  PlaybackInfoResponse,
} from '@jellyfin/sdk/lib/generated-client/models'
import { describe, expect, it } from 'vitest'
import type { Play, Session, Settings } from '../contracts'
import { playbackPreferences } from '../preferences'
import {
  activeSegment,
  scheduleSegments,
  clampPosition,
  episodeAudio,
  formatTime,
  nextMode,
  queueFor,
  selectAudio,
  selectSubtitle,
  type Track,
} from './model'
import { deviceProfile, hlsRequest, nativeMediaUrl, resolveStream, serverMediaUrl } from './stream'

const settings: Settings = {
  ...playbackPreferences({}, {}),
  language: 'en',
  audio: '',
  subtitle: '',
  subtitles: 'auto',
  quality: 0,
  mobileQuality: 4_000_000,
  volume: 1,
  speed: 1,
  autoplay: true,
  still: 3,
  intro: 5,
  skip: 'ask',
  captionSize: 100,
  captionColor: '#ffffff',
  hidden: [],
}
const firstAudio: Track = { Index: 1, Type: 'Audio', Language: 'jpn', Codec: 'aac', IsOriginal: true }
const secondAudio: Track = { Index: 2, Type: 'Audio', Language: 'deu', Codec: 'aac' }
const plainSubtitle: Track = {
  Index: 3,
  Type: 'Subtitle',
  Language: 'eng',
  Codec: 'srt',
  IsTextSubtitleStream: true,
}
const bitmapSubtitle: Track = { Index: 4, Type: 'Subtitle', Language: 'deu', Codec: 'pgssub', IsForced: true }

const request: Play = { item: { Id: 'item', MediaType: 'Video' } }
const source: MediaSourceInfo = {
  Id: 'source',
  SupportsDirectPlay: true,
  Bitrate: 5_000_000,
  MediaStreams: [firstAudio, secondAudio, plainSubtitle, bitmapSubtitle],
  DefaultAudioStreamIndex: firstAudio.Index,
}
const transcode: MediaSourceInfo = {
  ...source,
  SupportsDirectPlay: false,
  TranscodingSubProtocol: 'hls',
  TranscodingUrl: '/Videos/item/master.m3u8?PlaySessionId=hls-session&api_key=old-token',
}

function fixture(responses: PlaybackInfoResponse[] = []) {
  const calls: { path?: string; body: PlaybackInfoDto; auth?: string }[] = []
  const api = new Api(
    'https://jellyfin.example/base',
    { name: 'ChiliFin', version: 'test' },
    { name: 'Unit test', id: 'test-device' },
    'test-token',
    axios.create({
      adapter: async (config) => {
        calls.push({
          path: config.url,
          body: JSON.parse(config.data),
          auth: config.headers.get('Authorization') as string,
        })
        const data = responses[calls.length - 1]
        if (!data) throw new Error('Unexpected request')
        return { data, status: 200, statusText: 'OK', headers: {}, config }
      },
    }),
  )
  const session: Session = {
    api,
    userId: 'user',
    name: 'Test',
    key: 'test',
    server: api.basePath,
    canDownload: true,
  }
  return { api, session, calls }
}

function resolve(fixtureSession: Session, config = { bitrate: 0 }, preferences = settings, play = request) {
  return resolveStream(fixtureSession, play, config, preferences, new AbortController().signal)
}

describe('stream negotiation with the installed Jellyfin SDK', () => {
  it('uses the selected source and a static SDK URI when direct play is possible', async () => {
    const { api, session, calls } = fixture([
      { MediaSources: [source, { ...source, Id: 'alternate' }], PlaySessionId: 'direct' },
    ])
    const plan = await resolve(session, { bitrate: 0 }, settings, { ...request, sourceId: 'alternate' })
    expect(calls).toHaveLength(1)
    expect(calls[0].path).toBe('https://jellyfin.example/base/Items/item/PlaybackInfo')
    expect(calls[0].auth).toBe(api.authorizationHeader)
    expect(calls[0].body).toMatchObject({
      MaxStreamingBitrate: 120_000_000,
      UserId: 'user',
      MediaSourceId: 'alternate',
      EnableDirectPlay: true,
    })
    expect(plan).toMatchObject({
      method: 'DirectPlay',
      hls: false,
      playSessionId: 'direct',
      audio: { Index: 1 },
    })
    const url = new URL(plan.url)
    expect(url.pathname).toBe('/base/Videos/item/stream')
    expect(url.searchParams.get('Static')).toBe('true')
    expect(url.searchParams.get('MediaSourceId')).toBe('alternate')
    expect(url.searchParams.has('ApiKey')).toBe(false)
    expect(new URL(nativeMediaUrl(api, plan.url)).searchParams.get('ApiKey')).toBe('test-token')
  })

  it('requests HLS for a different audio stream and preserves the selected bitrate and source', async () => {
    const { session, calls } = fixture([
      { MediaSources: [source], PlaySessionId: 'probe' },
      { MediaSources: [transcode], PlaySessionId: 'hls-session' },
    ])
    const plan = await resolve(
      session,
      { bitrate: 4_000_000 },
      { ...settings, audio: 'de', subtitles: 'off' },
    )
    expect(calls[1].body).toMatchObject({
      MediaSourceId: 'source',
      AudioStreamIndex: 2,
      SubtitleStreamIndex: -1,
      MaxStreamingBitrate: 4_000_000,
      EnableDirectPlay: false,
      EnableDirectStream: false,
      AllowVideoStreamCopy: true,
    })
    expect(plan).toMatchObject({
      method: 'Transcode',
      hls: true,
      playSessionId: 'hls-session',
      audio: { Index: 2 },
    })
    expect(new URL(plan.url).searchParams.has('api_key')).toBe(false)
  })

  it('keeps SRT external and burns in an explicitly selected bitmap track', async () => {
    const text = fixture([{ MediaSources: [source] }, { MediaSources: [source], PlaySessionId: 'text' }])
    expect(
      await resolve(text.session, { bitrate: 0 }, { ...settings, subtitles: 'always', subtitle: 'en' }),
    ).toMatchObject({ method: 'DirectPlay', externalSubtitle: true, subtitle: { Index: 3 } })

    const bitmap = fixture([{ MediaSources: [source] }, { MediaSources: [transcode] }])
    expect(
      await resolveStream(
        bitmap.session,
        request,
        { bitrate: 0, subtitle: 4 },
        settings,
        new AbortController().signal,
      ),
    ).toMatchObject({ method: 'Transcode', externalSubtitle: false, subtitle: { Index: 4 } })
    expect(bitmap.calls[1].body).toMatchObject({ SubtitleStreamIndex: 4, EnableDirectPlay: false })
  })

  it('disables stream copy and preserves the track selection on codec fallback', async () => {
    const { session, calls } = fixture([{ MediaSources: [transcode], PlaySessionId: 'fallback' }])
    const plan = await resolveStream(
      session,
      request,
      { bitrate: 8_000_000, audio: 2, subtitle: -1, forceTranscode: true },
      settings,
      new AbortController().signal,
    )
    expect(calls).toHaveLength(1)
    expect(calls[0].body).toMatchObject({
      MaxStreamingBitrate: 8_000_000,
      AllowVideoStreamCopy: false,
      AllowAudioStreamCopy: false,
      EnableDirectPlay: false,
      EnableDirectStream: false,
      AudioStreamIndex: 2,
      SubtitleStreamIndex: -1,
    })
    expect(plan).toMatchObject({ method: 'Transcode', audio: { Index: 2 }, playSessionId: 'fallback' })
  })

  it('keeps the automatic limit out of the static device profile and advertises a Chromium target', () => {
    expect(deviceProfile(0).MaxStreamingBitrate).toBeUndefined()
    expect(deviceProfile(8_000_000)).toMatchObject({
      MaxStaticBitrate: 8_000_000,
      TranscodingProfiles: expect.arrayContaining([
        expect.objectContaining({ Protocol: 'hls', VideoCodec: 'h264', AudioCodec: 'aac' }),
      ]),
    })
  })

  it('rejects a response that omits an explicitly requested media source', async () => {
    const { session } = fixture([{ MediaSources: [source] }])
    await expect(
      resolve(session, { bitrate: 0 }, settings, { ...request, sourceId: 'missing' }),
    ).rejects.toThrow('Playback source unavailable')
  })
})

describe('media URL boundaries', () => {
  const { api } = fixture()
  it('uses a same-server header for HLS and preserves the range without forwarding tokens or redirects', () => {
    const req = hlsRequest(api, '/base/videos/item/hls/part.ts?ApiKey=previous&api_key=other&Source=42', {
      headers: { Range: 'bytes=0-2047' },
    })
    expect(req.url).toBe('https://jellyfin.example/base/videos/item/hls/part.ts?Source=42')
    expect(req.headers.get('Authorization')).toBe(api.authorizationHeader)
    expect(req.headers.get('Range')).toBe('bytes=0-2047')
    expect(req.redirect).toBe('error')
    expect(req.credentials).toBe('omit')
    expect(req.referrerPolicy).toBe('no-referrer')
  })

  it.each([
    'https://other.example/base/videos/item',
    '//other.example/base/videos/item',
    'https://jellyfin.example/not-base/videos/item',
    'https://user@jellyfin.example/base/videos/item',
    'http://jellyfin.example/base/videos/item',
    'blob:https://jellyfin.example/example',
    '../other/videos/item',
  ])('rejects an untrusted media URL %s', (url) => {
    expect(() => serverMediaUrl(api.basePath, url)).toThrow('Invalid media location')
  })

  it('retains the configured server prefix for server-relative stream paths', () => {
    expect(serverMediaUrl(api.basePath, '/Videos/item/master.m3u8').pathname).toBe(
      '/base/Videos/item/master.m3u8',
    )
  })
})

describe('playback controls', () => {
  it('formats time, clips seeks, and detects the exact skip window', () => {
    const intro = { Type: 'Intro' as const, StartTicks: 10_000_000, EndTicks: 20_000_000 }
    const list = [intro]
    const schedule = scheduleSegments(list)
    const prompts = { skip: 'ask', outro: 'ask', recap: 'ask', preview: 'off', commercial: 'ask' } as const
    expect(list[activeSegment(schedule, prompts, 1)]).toBe(intro)
    expect(list[activeSegment(schedule, prompts, 2)]).toBeUndefined()
    expect(clampPosition(-8, 24)).toBe(0)
    expect(clampPosition(28, 24)).toBe(24)
    expect(formatTime(3610.9)).toBe('1:00:10')
  })

  it('limits a manual choice to its series and falls back to the configured language before the server', () => {
    const prefs = { ...settings, audio: 'de', seriesAudio: { show: 'en' } }
    const play: Play = { item: { Type: 'Episode', SeriesId: 'show' }, queueAudio: 'ja' }
    const tracks = [firstAudio, secondAudio]
    const dub = { ...secondAudio, Index: 5, Language: 'eng' }
    const choice = episodeAudio(play, prefs)
    expect(selectAudio([...tracks, dub], prefs.audio, 1, undefined, choice)).toBe(dub)
    expect(selectAudio(tracks, prefs.audio, 1, undefined, choice)).toBe(secondAudio)
    expect(episodeAudio({ item: { Type: 'Episode', SeriesId: 'other' } }, prefs)).toBeUndefined()
    expect(episodeAudio(play, { ...settings, audio: 'original' })).toBeUndefined()
  })

  it('honors language aliases, original audio and forced-only subtitles', () => {
    expect(selectAudio([firstAudio, secondAudio], 'de')).toBe(secondAudio)
    expect(selectAudio([firstAudio, secondAudio], 'original', 2)).toBe(firstAudio)
    expect(
      selectSubtitle([plainSubtitle, bitmapSubtitle], { subtitle: 'de', subtitles: 'forced' }, firstAudio),
    ).toBe(bitmapSubtitle)
    expect(
      selectSubtitle([plainSubtitle, bitmapSubtitle], { subtitle: 'en', subtitles: 'off' }, firstAudio, 3),
    ).toBeUndefined()
  })

  it('asks only after the configured run of unattended episodes', () => {
    expect(nextMode(true, 2, 1)).toBe('auto')
    expect(nextMode(true, 2, 2)).toBe('ask')
    expect(nextMode(true, 0, 20)).toBe('auto')
    expect(nextMode(false, 2, 20)).toBe('manual')
  })

  it('finds the active episode by ID and retains an explicit position for repeated items', () => {
    const episodes = [{ Id: 'a' }, { Id: 'b' }, { Id: 'a' }, { Id: 'c' }]
    expect(queueFor({ item: { Id: 'b' } }, episodes).index).toBe(1)
    expect(queueFor({ item: { Id: 'a' }, queue: episodes, index: 2 }, []).index).toBe(2)
    expect(queueFor({ item: { Id: 'missing' } }, episodes)).toEqual({ items: [{ Id: 'missing' }], index: 0 })
    expect(queueFor({ item: { Id: 'b' }, queue: [] }, episodes)).toEqual({ items: [{ Id: 'b' }], index: 0 })
  })
})
