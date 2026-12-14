// Choice of version, audio and subtitles before playback (detail page) and how the stream
// negotiation honours it, including the fallback for tracks that are gone.
import axios from 'axios'
import { Api } from '@jellyfin/sdk'
import type {
  MediaSourceInfo,
  PlaybackInfoDto,
  PlaybackInfoResponse,
} from '@jellyfin/sdk/lib/generated-client/models'
import { describe, expect, it } from 'vitest'
import type { Item, Play, Session, Settings } from '../contracts'
import { playbackPreferences } from '../preferences'
import type { Track } from '../player/model'
import { resolveStream } from '../player/stream'
import { automaticTracks, playChoice, validIn, versionOf, withTracks, withVersion } from './startChoice'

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
  captionSize: 100,
  captionColor: '#ffffff',
  hidden: [],
}

const japanese: Track = { Index: 1, Type: 'Audio', Language: 'jpn', Codec: 'aac', IsDefault: true }
const german: Track = { Index: 2, Type: 'Audio', Language: 'ger', Codec: 'aac' }
const signs: Track = { Index: 3, Type: 'Subtitle', Language: 'ger', Codec: 'srt', IsForced: true }
const full: Track = { Index: 4, Type: 'Subtitle', Language: 'ger', Codec: 'srt', IsTextSubtitleStream: true }
const hd: MediaSourceInfo = {
  Id: 'hd',
  Name: '1080p',
  SupportsDirectPlay: true,
  MediaStreams: [japanese, german, signs, full],
  DefaultAudioStreamIndex: 1,
}
const uhd: MediaSourceInfo = {
  Id: 'uhd',
  Name: '4K',
  SupportsDirectPlay: true,
  MediaStreams: [
    { ...japanese, Index: 1 },
    { ...full, Index: 2 },
  ],
  DefaultAudioStreamIndex: 1,
}
const movie: Item = { Id: 'item', MediaType: 'Video', MediaSources: [hd, uhd] }

describe('choice on the detail page', () => {
  it('plays the first version until another one is picked, and resets the tracks on a version change', () => {
    expect(versionOf(movie, {})?.Id).toBe('hd')
    expect(versionOf(movie, { sourceId: 'uhd' })?.Id).toBe('uhd')
    const tracks = { sourceId: 'hd', audio: 2, subtitle: 4 }
    expect(withVersion(tracks, 'hd')).toBe(tracks)
    expect(withVersion(tracks, 'uhd')).toEqual({ sourceId: 'uhd' })
  })

  it('keeps the language when a new external file takes the old subtitle number', () => {
    const external: Track = { ...full, Language: 'fre', IsExternal: true, Index: 0 }
    const before = { ...hd, MediaStreams: [external, japanese, german] }
    const after = {
      ...hd,
      MediaStreams: [
        { ...external, Language: 'ger' },
        { ...external, Index: 1 },
        { ...japanese, Index: 2 },
        { ...german, Index: 3 },
      ],
    }
    const picked = withTracks(before, { subtitle: 0, audio: 2 })
    expect(validIn(picked, { MediaSources: [after] }, before)).toEqual({
      sourceId: 'hd',
      subtitle: 1,
      audio: 3,
    })
    expect(validIn(picked, { MediaSources: [hd] }, before)).toEqual({ sourceId: 'hd', audio: 2 })
    expect(validIn({ ...picked, subtitle: -1 }, { MediaSources: [after] }, before).subtitle).toBe(-1)
  })

  it('drops parts that no longer exist after a reload and keeps "off"', () => {
    expect(validIn({ sourceId: 'gone', audio: 2 }, movie)).toEqual({})
    expect(validIn({ audio: 9, subtitle: 4 }, movie)).toEqual({ subtitle: 4 })
    expect(validIn({ sourceId: 'uhd', audio: 2, subtitle: -1 }, movie)).toEqual({
      sourceId: 'uhd',
      subtitle: -1,
    })
    expect(validIn({ audio: 2 }, { Id: 'item' })).toEqual({})
  })

  it('sends only explicit parts to the player', () => {
    expect(playChoice({})).toEqual({})
    expect(playChoice({ sourceId: 'hd', subtitle: -1 })).toEqual({ sourceId: 'hd', subtitle: -1 })
  })

  it('labels "automatic" with the account rules, following a chosen audio track', () => {
    expect(automaticTracks(hd, settings)).toMatchObject({ audio: { Index: 1 }, subtitle: undefined })
    const smart = { ...settings, subtitle: 'de', subtitles: 'smart' as const }
    // Japanese audio: full German subtitles; with the German dub only the forced signs.
    expect(automaticTracks(hd, smart).subtitle?.Index).toBe(4)
    expect(automaticTracks(hd, smart, 2).subtitle?.Index).toBe(3)
    // Mode "off" stays off unless the viewer picks a track.
    expect(automaticTracks(hd, { ...settings, subtitle: 'de', subtitles: 'off' }).subtitle).toBeUndefined()
  })
})

function fixture(responses: PlaybackInfoResponse[]) {
  const calls: PlaybackInfoDto[] = []
  const api = new Api(
    'https://jellyfin.example',
    { name: 'ChiliFin', version: 'test' },
    { name: 'Unit test', id: 'test-device' },
    'test-token',
    axios.create({
      adapter: async (config) => {
        calls.push(JSON.parse(config.data))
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
  return { session, calls }
}

function play(
  session: Session,
  request: Play,
  config: { bitrate: number; sourceId?: string; audio?: number; subtitle?: number },
  prefs = settings,
) {
  return resolveStream(session, request, config, prefs, new AbortController().signal)
}

describe('stream negotiation with a choice made before playback', () => {
  it('asks once for the chosen version and tracks', async () => {
    const { session, calls } = fixture([{ MediaSources: [hd], PlaySessionId: 'chosen' }])
    const request: Play = { item: movie, sourceId: 'hd', audio: 1, subtitle: 4 }
    const stream = await play(session, request, { bitrate: 0, sourceId: 'hd', audio: 1, subtitle: 4 })
    expect(calls).toHaveLength(1)
    expect(calls[0]).toMatchObject({ MediaSourceId: 'hd', AudioStreamIndex: 1, SubtitleStreamIndex: 4 })
    expect(stream).toMatchObject({ method: 'DirectPlay', audio: { Index: 1 }, subtitle: { Index: 4 } })
  })

  it('keeps the displayed version when the server reorders indistinguishable stream indices', async () => {
    const other = { ...hd, Id: 'other', MediaStreams: [{ ...japanese, Language: 'eng' }] }
    const { session, calls } = fixture([{ MediaSources: [other, hd] }])
    const selected = withTracks(versionOf(movie, {})!, { audio: 1 })
    const config = playChoice(selected)
    const stream = await play(session, { item: movie, ...config }, { bitrate: 0, ...config })
    expect(calls[0]).toMatchObject({ MediaSourceId: 'hd', AudioStreamIndex: 1 })
    expect(stream.audio?.Language).toBe('jpn')
    expect(withTracks(hd, { subtitle: -1 })).toEqual({ sourceId: 'hd', subtitle: -1 })
  })

  it('turns subtitles off on request even when the account wants them', async () => {
    const { session, calls } = fixture([{ MediaSources: [{ ...hd, DefaultSubtitleStreamIndex: 4 }] }])
    const stream = await play(
      session,
      { item: movie },
      { bitrate: 0, subtitle: -1 },
      { ...settings, subtitle: 'de', subtitles: 'always' },
    )
    expect(calls[0]).toMatchObject({ SubtitleStreamIndex: -1 })
    expect(stream.subtitle).toBeUndefined()
  })

  it('shows a chosen subtitle although the account mode is off', async () => {
    const { session, calls } = fixture([{ MediaSources: [hd], PlaySessionId: 'on' }])
    const stream = await play(
      session,
      { item: movie },
      { bitrate: 0, subtitle: 4 },
      { ...settings, subtitles: 'off' },
    )
    expect(calls).toHaveLength(1)
    expect(stream.subtitle?.Index).toBe(4)
  })

  it('falls back to the automatic choice for tracks the file no longer has', async () => {
    // A second audio track needs the server: browsers play only the first one directly.
    const hls: MediaSourceInfo = {
      ...hd,
      SupportsDirectPlay: false,
      TranscodingSubProtocol: 'hls',
      TranscodingUrl: '/Videos/item/master.m3u8',
    }
    const { session, calls } = fixture([
      { MediaSources: [hd] },
      { MediaSources: [hls], PlaySessionId: 'auto' },
    ])
    const stream = await play(
      session,
      { item: movie },
      { bitrate: 0, audio: 7, subtitle: 9 },
      { ...settings, audio: 'de' },
    )
    expect(stream.audio?.Index).toBe(2)
    expect(stream.subtitle).toBeUndefined()
    expect(calls[1]).toMatchObject({ AudioStreamIndex: 2, SubtitleStreamIndex: -1 })
  })

  it('never plays another version than the chosen one', async () => {
    const { session } = fixture([{ MediaSources: [], ErrorCode: 'NoCompatibleStream' }])
    await expect(
      play(session, { item: movie, sourceId: 'old' }, { bitrate: 0, sourceId: 'old', audio: 2 }),
    ).rejects.toThrow('Playback source unavailable')
  })
})
