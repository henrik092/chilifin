import { describe, expect, it, vi } from 'vitest'
import type { Item } from './contracts'

import {
  downloadedQueue,
  episodeSelection,
  missingEpisodes,
  runSeason,
  seasonLanguages,
  seasonSize,
} from './seasonDownloads'

const episode = (id: string, streams: { Index: number; Type: string; Language?: string }[] = []): Item => ({
  Id: id,
  Name: 'Episode ' + id,
  RunTimeTicks: 10 * 60 * 1e7,
  MediaSources: [{ Id: 'src-' + id, Size: 1000, DefaultAudioStreamIndex: 1, MediaStreams: streams as never }],
})
const settings = { audio: 'en', subtitle: 'en', subtitles: 'always' as const }

describe('season plan', () => {
  it('queues only saved episodes of the selected series in playback order', () => {
    const first = { SeriesId: 'a', ParentIndexNumber: 1, IndexNumber: 1 }
    const second = { ...first, IndexNumber: 2 }
    const nextSeason = { ...first, ParentIndexNumber: 2 }
    const movie = { Id: 'movie' }
    const rows = [nextSeason, movie, second, { ...first, SeriesId: 'b' }, first].map((item) => ({ item }))
    expect(downloadedQueue(rows, second)).toEqual([first, second, nextSeason])
    expect(downloadedQueue(rows, movie)).toBeUndefined()
  })

  it('asks only for real episodes that are neither saved nor running', () => {
    const rows = [
      episode('saved'),
      episode('running'),
      { ...episode('virtual'), LocationType: 'Virtual' as const },
      { Id: 'nosource' },
      episode('new'),
    ]
    const missing = missingEpisodes(rows, new Set(['saved']), (id) => id === 'running')
    expect(missing.map((e) => e.Id)).toEqual(['new'])
  })

  it('estimates original from the server sizes and smaller from runtime', () => {
    const rows = [episode('1'), episode('2')]
    expect(seasonSize(rows, false)).toBe(2000)
    // 10 minutes at 2.128 Mbit/s each.
    expect(seasonSize(rows, true)).toBe(2 * 600 * 266_000)
  })

  it('maps one language onto different stream numbers per episode and falls back to the account', () => {
    const one = episode('1', [
      { Index: 1, Type: 'Audio', Language: 'eng' },
      { Index: 2, Type: 'Audio', Language: 'ger' },
      { Index: 3, Type: 'Subtitle', Language: 'ger' },
    ])
    const two = episode('2', [
      { Index: 4, Type: 'Audio', Language: 'ger' },
      { Index: 5, Type: 'Audio', Language: 'eng' },
      { Index: 6, Type: 'Subtitle', Language: 'eng' },
    ])
    expect(seasonLanguages([one, two], 'Audio').map((t) => t.Language)).toEqual(['eng', 'ger'])
    const german = { audio: 'ger', subtitle: 'ger' }
    expect(episodeSelection(one, german, settings)).toEqual({
      mediaSourceId: 'src-1',
      audioStreamIndex: 2,
      subtitleStreamIndex: 3,
    })
    // No German subtitles in episode 2: nothing is burned in rather than a wrong language.
    expect(episodeSelection(two, german, settings)).toMatchObject({
      audioStreamIndex: 4,
      subtitleStreamIndex: -1,
    })
    // A language an episode lacks follows the account settings (English), not a random track.
    expect(episodeSelection(two, { audio: 'jpn', subtitle: 'off' }, settings)).toMatchObject({
      audioStreamIndex: 5,
      subtitleStreamIndex: -1,
    })
    // Without a manual choice the account rules decide, as with a single download.
    expect(episodeSelection(two, { audio: '', subtitle: '' }, settings)).toMatchObject({
      audioStreamIndex: 5,
      subtitleStreamIndex: 6,
    })
    // A dub saved for the series beats the account's first and second language, as online.
    const dubbed = { ...two, Type: 'Episode' as const, SeriesId: 'show' }
    const account = { ...settings, audio: 'fr', audioFallback: 'en', seriesAudio: { show: 'ger' } }
    expect(episodeSelection(dubbed, { audio: '', subtitle: 'off' }, account).audioStreamIndex).toBe(4)
    expect(
      episodeSelection(dubbed, { audio: '', subtitle: 'off' }, { ...account, seriesAudio: {} })
        .audioStreamIndex,
    ).toBe(5)
  })
})

describe('season run', () => {
  const steps = (save: (e: Item) => Promise<boolean>, stored = new Set<string>()) => {
    const controller = new AbortController()
    return {
      controller,
      steps: {
        signal: controller.signal,
        isStored: async (e: Item) => stored.has(e.Id!),
        save,
        step: () => {},
      },
    }
  }
  const rows = ['1', '2', '3', '4'].map((id) => episode(id))

  it('loads one episode at a time and skips what is saved meanwhile', async () => {
    let running = 0
    let most = 0
    const saved: string[] = []
    const { steps: s } = steps(
      async (e) => {
        most = Math.max(most, ++running)
        await new Promise((r) => setTimeout(r, 1))
        running--
        saved.push(e.Id!)
        return true
      },
      new Set(['2']),
    )
    const result = await runSeason(rows, s)
    expect(most).toBe(1)
    expect(saved).toEqual(['1', '3', '4'])
    expect(result).toEqual({ saved: 3, skipped: 1, failed: 0, outcome: 'done' })
  })

  it('goes on after one failure but stops after two in a row', async () => {
    const tried: string[] = []
    const { steps: s } = steps(async (e) => {
      tried.push(e.Id!)
      if (e.Id !== '1') throw new Error('network')
      return true
    })
    expect(await runSeason(rows, s)).toEqual({ saved: 1, skipped: 0, failed: 2, outcome: 'stopped' })
    expect(tried).toEqual(['1', '2', '3'])
  })

  it('stops at once when the browser storage is full', async () => {
    const save = vi.fn(async () => {
      throw new DOMException('full', 'QuotaExceededError')
    })
    const { steps: s } = steps(save)
    expect((await runSeason(rows, s)).outcome).toBe('stopped')
    expect(save).toHaveBeenCalledTimes(1)
  })

  it('stops after the current episode when cancelled and keeps finished ones', async () => {
    const saved: string[] = []
    const { controller, steps: s } = steps(async (e) => {
      if (e.Id === '2') {
        controller.abort()
        return false
      }
      saved.push(e.Id!)
      return true
    })
    expect(await runSeason(rows, s)).toEqual({ saved: 1, skipped: 0, failed: 0, outcome: 'cancelled' })
    expect(saved).toEqual(['1'])
  })

  it('does nothing when cancelled before the first episode', async () => {
    const save = vi.fn(async () => true)
    const { controller, steps: s } = steps(save)
    controller.abort()
    expect((await runSeason(rows, s)).outcome).toBe('cancelled')
    expect(save).not.toHaveBeenCalled()
  })
})
