// Explicit player choices carried to the next episode of the same series, as on the PC
// (shared TrackDefaults.resolve, desktop PlayerController.moveTo).
import axios from 'axios'
import { Api } from '@jellyfin/sdk'
import type { MediaSourceInfo, PlaybackInfoDto } from '@jellyfin/sdk/lib/generated-client/models'
import { describe, expect, it } from 'vitest'
import type { Item, Play, Session, Settings } from '../contracts'
import { playbackPreferences } from '../preferences'
import { carry, chainOf, emptyChain, withAudio, withSubtitle, type TrackChain } from './carriedTracks'
import type { Track } from './model'
import { resolveStream } from './stream'

const settings: Settings = {
  ...playbackPreferences({}, {}),
  language: 'en',
  audio: '',
  subtitle: '',
  subtitles: 'auto',
  quality: 0,
  mobileQuality: 0,
  volume: 1,
  speed: 1,
  captionSize: 100,
  captionColor: '#ffffff',
  hidden: [],
}

const episode1: Item = { Id: 'e1', Type: 'Episode', SeriesId: 'show', MediaType: 'Video' }
const episode2: Item = { Id: 'e2', Type: 'Episode', SeriesId: 'show', MediaType: 'Video' }
const episode3: Item = { Id: 'e3', Type: 'Episode', SeriesId: 'show', MediaType: 'Video' }
const otherShow: Item = { Id: 'x1', Type: 'Episode', SeriesId: 'other', MediaType: 'Video' }
const movie: Item = { Id: 'm1', Type: 'Movie', MediaType: 'Video' }

// Episode 1: Japanese original first, German dub; German signs and full, English full.
const jpn1: Track = { Index: 1, Type: 'Audio', Language: 'jpn', Codec: 'aac', IsDefault: true }
const ger1: Track = { Index: 2, Type: 'Audio', Language: 'ger', Codec: 'aac', Title: 'Dub' }
const gerFull1: Track = { Index: 3, Type: 'Subtitle', Language: 'ger', Codec: 'srt', Title: 'Full' }
const eng1: Track = { Index: 4, Type: 'Subtitle', Language: 'eng', Codec: 'srt' }

function source(id: string, streams: Track[], defaults: Partial<MediaSourceInfo> = {}): MediaSourceInfo {
  return {
    Id: id,
    SupportsDirectPlay: false,
    TranscodingUrl: `/Videos/${id}/master.m3u8`,
    TranscodingSubProtocol: 'hls',
    MediaStreams: streams,
    ...defaults,
  }
}

function fixture(media: MediaSourceInfo) {
  const calls: PlaybackInfoDto[] = []
  const api = new Api(
    'https://jellyfin.example',
    { name: 'ChiliFin', version: 'test' },
    { name: 'Unit test', id: 'device' },
    'token',
    axios.create({
      adapter: async (config) => {
        calls.push(JSON.parse(config.data))
        return {
          data: { MediaSources: [media], PlaySessionId: 'p' },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      },
    }),
  )
  const session: Session = {
    api,
    userId: 'u',
    name: 'Test',
    key: 'account-a',
    server: api.basePath,
    canDownload: false,
  }
  return { session, calls }
}

/** What the player hands to the next title after these choices, as jumpTo does. */
function next(chain: TrackChain, from: Play, to: Item, key = 'account-a'): Play {
  const play: Play = { item: to }
  const tracks = carry(chain, from, to, key)
  if (tracks) play.tracks = tracks
  return play
}

async function play(media: MediaSourceInfo, request: Play, preferences: Partial<Settings> = {}) {
  const { session, calls } = fixture(media)
  const stream = await resolveStream(
    session,
    request,
    { bitrate: 0 },
    { ...settings, ...preferences },
    new AbortController().signal,
  )
  return { stream, calls }
}

describe('track choices carried within a series', () => {
  it('finds the chosen audio and subtitle by language and title under other indices', async () => {
    let chain = withAudio(emptyChain, ger1)
    chain = withSubtitle(chain, gerFull1)
    const request = next(chain, { item: episode1 }, episode2)
    // Episode 2 orders its streams differently and has a German commentary track first.
    const commentary: Track = { Index: 7, Type: 'Audio', Language: 'deu', Codec: 'aac', Title: 'Commentary' }
    const dub: Track = { Index: 9, Type: 'Audio', Language: 'deu', Codec: 'aac', Title: 'dub' }
    const signs: Track = { Index: 11, Type: 'Subtitle', Language: 'de', Codec: 'srt', IsForced: true }
    const full: Track = { Index: 12, Type: 'Subtitle', Language: 'deu', Codec: 'srt', Title: 'full' }
    const media = source(
      's2',
      [
        { Index: 5, Type: 'Audio', Language: 'jpn', Codec: 'aac', IsDefault: true },
        commentary,
        dub,
        signs,
        full,
      ],
      { DefaultAudioStreamIndex: 5 },
    )
    const { stream, calls } = await play(media, request)
    expect(stream.audio?.Index).toBe(dub.Index)
    expect(stream.subtitle?.Index).toBe(full.Index)
    expect(calls.at(-1)).toMatchObject({ AudioStreamIndex: dub.Index, SubtitleStreamIndex: full.Index })
  })

  it('keeps subtitles off that the viewer turned off, even when the account wants them', async () => {
    const request = next(withSubtitle(emptyChain, undefined), { item: episode1 }, episode2)
    const media = source('s2', [jpn1, ger1, gerFull1, eng1], { DefaultSubtitleStreamIndex: gerFull1.Index })
    const { stream, calls } = await play(media, request, { subtitle: 'de', subtitles: 'always' })
    expect(stream.subtitle).toBeUndefined()
    expect(calls[0].SubtitleStreamIndex).toBe(-1)
    expect(calls.every((call) => call.SubtitleStreamIndex === -1)).toBe(true)
  })

  it('shows a subtitle the viewer picked although the account turns subtitles off', async () => {
    const request = next(withSubtitle(emptyChain, eng1), { item: episode1 }, episode2)
    const english: Track = { ...eng1, Index: 8 }
    const { stream } = await play(source('s2', [jpn1, ger1, gerFull1, english]), request, {
      subtitles: 'off',
    })
    expect(stream.subtitle?.Index).toBe(english.Index)
  })

  it('matches the forced flag of the chosen subtitle', async () => {
    const signs1: Track = { Index: 5, Type: 'Subtitle', Language: 'ger', Codec: 'srt', IsForced: true }
    const request = next(withSubtitle(emptyChain, signs1), { item: episode1 }, episode2)
    const full: Track = { Index: 6, Type: 'Subtitle', Language: 'ger', Codec: 'srt' }
    const signs: Track = { Index: 7, Type: 'Subtitle', Language: 'ger', Codec: 'srt', IsForced: true }
    const { stream } = await play(source('s2', [jpn1, full, signs]), request)
    expect(stream.subtitle?.Index).toBe(signs.Index)
  })

  it('carries a manual audio choice and lets Smart subtitles follow the audio that plays', async () => {
    const signs: Track = { Index: 5, Type: 'Subtitle', Language: 'ger', Codec: 'srt', IsForced: true }
    const tracks = [jpn1, ger1, signs, gerFull1]
    const account = { audio: 'de', subtitle: 'de', subtitles: 'smart' as const }
    // The viewer switched a German-dub account to the Japanese original.
    const toJapanese = next(withAudio(emptyChain, jpn1), { item: episode1 }, episode2)
    const japanese = await play(
      source('s2', tracks, { DefaultAudioStreamIndex: ger1.Index }),
      toJapanese,
      account,
    )
    expect(japanese.stream.audio?.Index).toBe(jpn1.Index)
    expect(japanese.stream.subtitle?.Index).toBe(gerFull1.Index)
    // And back to the dub on an original-language account: only signs.
    const toGerman = next(withAudio(emptyChain, ger1), { item: episode1 }, episode2)
    const german = await play(source('s2', tracks), toGerman, { ...account, audio: 'ja' })
    expect(german.stream.audio?.Index).toBe(ger1.Index)
    expect(german.stream.subtitle?.Index).toBe(signs.Index)
  })

  it('falls back to the account and server where the chosen language is missing, and tries again later', async () => {
    const chain = withAudio(emptyChain, ger1)
    const request2 = next(chain, { item: episode1 }, episode2)
    const english: Track = { Index: 3, Type: 'Audio', Language: 'eng', Codec: 'aac' }
    const gap = source('s2', [jpn1, english], { DefaultAudioStreamIndex: jpn1.Index })
    expect((await play(gap, request2)).stream.audio?.Index).toBe(jpn1.Index)
    expect((await play(gap, request2, { audio: 'en' })).stream.audio?.Index).toBe(english.Index)
    // Episode 3 has the dub again: the chain still holds the viewer's choice.
    const request3 = next(chainOf(request2, 'account-a'), request2, episode3)
    expect((await play(source('s3', [jpn1, ger1]), request3)).stream.audio?.Index).toBe(ger1.Index)
  })

  it('starts fresh for another series, a film, an outside queue without series, offline or another account', () => {
    const chain = withSubtitle(withAudio(emptyChain, ger1), undefined)
    const start: Play = { item: episode1 }
    expect(carry(chain, start, episode2, 'account-a')).toMatchObject({
      audio: { language: 'ger' },
      subtitle: null,
    })
    expect(carry(chain, start, otherShow, 'account-a')).toBeUndefined()
    expect(carry(chain, start, movie, 'account-a')).toBeUndefined()
    expect(carry(chain, { item: movie }, episode2, 'account-a')).toBeUndefined()
    expect(carry(chain, { ...start, offline: true }, episode2, 'account-a')).toBeUndefined()
    const loose: Item = { Id: 'l', Type: 'Episode' }
    expect(carry(chain, { item: loose }, episode2, 'account-a')).toBeDefined()
    expect(carry(chain, { item: loose, queue: [loose, episode2] }, episode2, 'account-a')).toBeUndefined()
    expect(carry(emptyChain, start, episode2, 'account-a')).toBeUndefined()
    const carried = next(chain, start, episode2)
    expect(chainOf(carried, 'account-a')).toMatchObject({ audio: { language: 'ger' }, subtitle: null })
    expect(chainOf(carried, 'account-b')).toEqual({})
    expect(chainOf({ ...carried, offline: true }, 'account-a')).toEqual({})
    // A new title from outside carries nothing.
    expect(chainOf({ item: episode2 }, 'account-a')).toEqual({})
  })

  it('applies a version and tracks from the detail page to the first title only', async () => {
    const detail: Play = { item: episode1, sourceId: 'director', audio: ger1.Index, subtitle: -1 }
    expect(chainOf(detail, 'account-a')).toEqual({})
    expect(next(emptyChain, detail, episode2)).toEqual({ item: episode2 })
    // A choice in the player during that title still carries, without the version.
    const request = next(withSubtitle(emptyChain, eng1), detail, episode2)
    expect(request).not.toHaveProperty('sourceId')
    const english: Track = { ...eng1, Index: 6 }
    const { stream, calls } = await play(source('main', [jpn1, ger1, english]), request)
    expect(calls[0].MediaSourceId).toBeUndefined()
    expect(stream.subtitle?.Index).toBe(english.Index)
    expect(stream.audio?.Index).toBe(jpn1.Index)
  })
})
