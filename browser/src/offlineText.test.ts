import { describe, expect, it } from 'vitest'
import type { MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item } from './contracts'
import {
  collectSubtitles,
  offlineSubtitleChoice,
  offlineTextPlan,
  readOfflineText,
  savableSubtitles,
  subtitleLimits,
  validVtt,
  type OfflineText,
} from './offlineText'

const vtt = 'WEBVTT\n\n00:00.000 --> 00:01.000\nHallo\n'
const audio: MediaStream = { Type: 'Audio', Index: 1, Language: 'jpn', IsDefault: true }
const embedded: MediaStream = {
  Type: 'Subtitle',
  Index: 0,
  Language: 'ger',
  Codec: 'subrip',
  IsTextSubtitleStream: true,
}
const external = (Index: number, extra: MediaStream = {}): MediaStream => ({
  Type: 'Subtitle',
  Index,
  Codec: 'srt',
  IsExternal: true,
  IsTextSubtitleStream: true,
  DeliveryUrl: `/Videos/x/Subtitles/${Index}/Stream.vtt?api_key=secret`,
  Path: `/media/film.${Index}.srt`,
  ...extra,
})
const item: Item = {
  Id: 'e1',
  MediaSources: [
    { Id: 'v1', MediaStreams: [audio, external(2, { Language: 'eng' })] },
    {
      Id: 'v2',
      DefaultSubtitleStreamIndex: 0,
      MediaStreams: [
        audio,
        embedded,
        external(3, { Language: 'ger', DisplayTitle: 'Deutsch - SRT - Extern' }),
        external(4, { Language: 'eng', IsForced: true }),
        external(5, { Codec: 'pgssub', IsTextSubtitleStream: false }),
      ],
    },
  ],
}
const v2 = item.MediaSources![1]
const settings = { audio: '', subtitle: '', subtitles: 'auto' as const }

describe('saving external subtitles of an original download', () => {
  it('keeps only the facts of the saved version, never URLs or paths, and server default 0', () => {
    const plan = offlineTextPlan(v2, item)
    expect(plan.audio).toBe('jpn')
    expect(plan.defaultIndex).toBe(0)
    expect(plan.tracks.map((t) => t.index)).toEqual([0, 3, 4, 5])
    expect(JSON.stringify(plan)).not.toMatch(/secret|Stream\.vtt|media\/film|v1/)
    expect(plan.tracks[1]).toMatchObject({
      index: 3,
      language: 'ger',
      label: 'Deutsch - SRT - Extern',
      external: true,
    })
    // Another version with the same stream numbers contributes nothing.
    expect(offlineTextPlan(item.MediaSources![0], item).tracks.map((t) => t.index)).toEqual([2])
  })

  it('fetches only external text tracks, default and forced first, within the track limit', () => {
    expect(savableSubtitles(v2.MediaStreams!).map((t) => t.Index)).toEqual([4, 3])
    const many = Array.from({ length: 20 }, (_, i) => external(i + 1))
    expect(savableSubtitles(many)).toHaveLength(subtitleLimits.tracks)
  })

  it('accepts WebVTT only and strips a byte order mark', () => {
    expect(validVtt('﻿' + vtt)).toBe(vtt)
    expect(validVtt('1\n00:00:00,000 --> 00:00:01,000\nHi')).toBeUndefined()
    expect(validVtt('WEBVTTX')).toBeUndefined()
    expect(validVtt('WEBVTT\n' + 'x'.repeat(subtitleLimits.trackBytes))).toBeUndefined()
  })

  it('skips broken, empty, oversized or slow tracks and keeps the rest', async () => {
    const plan = offlineTextPlan(v2, item)
    const wanted = savableSubtitles(v2.MediaStreams!)
    const timeouts: number[] = []
    const saved = await collectSubtitles(
      plan,
      wanted,
      async (index, _signal, timeout) => {
        timeouts.push(timeout)
        if (index === 4) throw new Error('404')
        return new Blob([vtt])
      },
      new AbortController().signal,
    )
    expect(saved?.tracks.filter((t) => t.vtt).map((t) => t.index)).toEqual([3])
    expect(timeouts.every((t) => t <= subtitleLimits.trackMs)).toBe(true)
    // The plan itself stays without cue text.
    expect(plan.tracks.some((t) => t.vtt)).toBe(false)

    const none = await collectSubtitles(
      plan,
      wanted,
      async () => new Blob(['<html>']),
      new AbortController().signal,
    )
    expect(none).toBeUndefined()
    const huge = await collectSubtitles(
      plan,
      wanted,
      async () => new Blob([vtt + 'x'.repeat(subtitleLimits.trackBytes)]),
      new AbortController().signal,
    )
    expect(huge).toBeUndefined()
  })

  it('stops at the total size and time budget', async () => {
    const streams = Array.from({ length: 8 }, (_, i) => external(i + 1))
    const plan = offlineTextPlan({ Id: 'x', MediaStreams: streams }, item)
    const chunk = 'WEBVTT\n\n' + 'x'.repeat(subtitleLimits.trackBytes - 100)
    const bySize = await collectSubtitles(
      plan,
      savableSubtitles(streams),
      async () => new Blob([chunk]),
      new AbortController().signal,
    )
    const total = bySize!.tracks.reduce((sum, t) => sum + (t.vtt?.length ?? 0), 0)
    expect(total).toBeLessThanOrEqual(subtitleLimits.totalBytes)
    expect(bySize!.tracks.filter((t) => t.vtt).length).toBe(
      Math.floor(subtitleLimits.totalBytes / chunk.length),
    )

    let clock = 0
    const byTime = await collectSubtitles(
      plan,
      savableSubtitles(streams),
      async () => {
        clock += subtitleLimits.totalMs / 2
        return new Blob([vtt])
      },
      new AbortController().signal,
      () => clock,
    )
    expect(byTime!.tracks.filter((t) => t.vtt)).toHaveLength(2)
  })

  it('rejects when the download is cancelled, so nothing half-saved remains', async () => {
    const controller = new AbortController()
    const plan = offlineTextPlan(v2, item)
    const result = collectSubtitles(
      plan,
      savableSubtitles(v2.MediaStreams!),
      async (_index, signal) => {
        controller.abort()
        signal.throwIfAborted()
        return new Blob([vtt])
      },
      controller.signal,
    )
    await expect(result).rejects.toThrow()
  })
})

describe('reading saved subtitles back', () => {
  it('treats old and malformed rows like downloads without subtitles', () => {
    expect(readOfflineText(undefined)).toBeUndefined()
    expect(readOfflineText({ tracks: 'x' })).toBeUndefined()
    expect(readOfflineText({ tracks: [{ index: 3 }] })).toBeUndefined()
    const row = structuredClone({
      audio: 'jpn',
      defaultIndex: 0,
      tracks: [{ index: 3, language: ['de'], vtt }, { index: -1, vtt }, { index: 4, vtt: 'nope' }, 7],
    })
    expect(readOfflineText(row)).toEqual({
      audio: 'jpn',
      defaultIndex: 0,
      tracks: [{ index: 3, vtt }, { index: 4 }].map((t) => expect.objectContaining(t)),
    })
  })
})

describe('the subtitle an offline original starts with', () => {
  const text = (plan: OfflineText, saved: number[]): OfflineText => ({
    ...plan,
    tracks: plan.tracks.map((t) => (saved.includes(t.index) ? { ...t, vtt } : t)),
  })
  const withDefault = (index: number) => text({ ...offlineTextPlan(v2, item), defaultIndex: index }, [3, 4])

  it('follows the server default, including index 0, and turns other tracks off when it is saved', () => {
    expect(offlineSubtitleChoice(withDefault(3), settings)).toEqual({ show: 3, exclusive: true })
    // Index 0 is a real (embedded, unsaved) track: the browser may still offer it from the file.
    expect(offlineSubtitleChoice(withDefault(0), settings)).toEqual({ exclusive: false })
    const first = offlineTextPlan(
      { Id: 'x', DefaultSubtitleStreamIndex: 0, MediaStreams: [external(0)] },
      item,
    )
    expect(offlineSubtitleChoice(text(first, [0]), settings)).toEqual({ show: 0, exclusive: true })
  })

  it('respects off, an explicit off and a choice made before playback', () => {
    expect(offlineSubtitleChoice(withDefault(3), { ...settings, subtitles: 'off' })).toEqual({
      exclusive: true,
    })
    expect(offlineSubtitleChoice(withDefault(3), settings, -1)).toEqual({ exclusive: true })
    expect(offlineSubtitleChoice(withDefault(3), settings, 4)).toEqual({ show: 4, exclusive: true })
    // A choice of a track that was not saved falls back to the automatic choice.
    expect(offlineSubtitleChoice(withDefault(3), settings, 5)).toEqual({ show: 3, exclusive: true })
  })

  it('uses the account wishes with the same rules as online', () => {
    const plan = text({ ...offlineTextPlan(v2, item), defaultIndex: undefined }, [3, 4])
    expect(offlineSubtitleChoice(plan, { ...settings, subtitles: 'always', subtitle: 'de' }).show).toBe(3)
    // "What the file marks": the forced English track.
    expect(offlineSubtitleChoice(plan, { ...settings, subtitles: 'default' }).show).toBe(4)
    // Auto without a server default: nothing.
    expect(offlineSubtitleChoice(plan, settings)).toEqual({ exclusive: true })
  })
})
