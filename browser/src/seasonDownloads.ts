import type { Item, Settings } from './contracts'
import { languageKey } from './generated/player.mjs'
import { episodeAudio, selectAudio, selectSubtitle, tracksOf, type Track } from './player/model'

// Pure helpers for "Download season". The state and the job list live in downloads.tsx.

export type Selection = { mediaSourceId?: string; audioStreamIndex?: number; subtitleStreamIndex?: number }
// '' follows the account settings, exactly as the single download does without a manual choice.
export type SeasonTracks = { audio: string; subtitle: '' | 'off' | string }
export type SeasonResult = {
  saved: number
  skipped: number
  failed: number
  outcome: 'done' | 'cancelled' | 'stopped'
}

const source = (item: Item) => item.MediaSources?.[0]
const streams = (item: Item) => source(item)?.MediaStreams ?? item.MediaStreams ?? []

/** Build a queue only when a saved episode starts, in season and episode order. */
export function downloadedQueue(rows: { item: Item }[], item: Item) {
  if (!item.SeriesId) return undefined
  return rows
    .map((row) => row.item)
    .filter((episode) => episode.SeriesId === item.SeriesId)
    .sort(
      (a, b) =>
        (a.ParentIndexNumber ?? 0) - (b.ParentIndexNumber ?? 0) ||
        (a.IndexNumber ?? 0) - (b.IndexNumber ?? 0),
    )
}

/** Episodes worth asking for: real files with a media source, not saved and not running yet. */
export function missingEpisodes(episodes: Item[], stored: Set<string>, running: (id: string) => boolean) {
  return episodes.filter(
    (e) =>
      !!e.Id &&
      e.LocationType !== 'Virtual' &&
      !!e.MediaSources?.length &&
      !stored.has(e.Id) &&
      !running(e.Id),
  )
}

/** Original sizes as on the server; "smaller" from runtime and the fixed MP4 720p bit rate. */
export function seasonSize(episodes: Item[], compact: boolean) {
  let bytes = 0
  for (const e of episodes)
    bytes += compact ? ((e.RunTimeTicks ?? 0) / 1e7) * ((2_000_000 + 128_000) / 8) : (source(e)?.Size ?? 0)
  return Math.round(bytes)
}

/** One track per language across the season, in the order they first appear. */
export function seasonLanguages(episodes: Item[], type: 'Audio' | 'Subtitle'): Track[] {
  const seen = new Map<string, Track>()
  for (const e of episodes)
    for (const track of tracksOf(streams(e), type)) {
      const key = track.Language ? languageKey(track.Language) : ''
      if (key && key !== 'und' && !seen.has(key)) seen.set(key, track)
    }
  return [...seen.values()]
}

/**
 * The track choice for one episode. Languages map onto each episode's own streams, because
 * track numbers differ between episodes. A missing language falls back to the account rules,
 * with the audio language saved for the series first, as in online playback.
 */
export function episodeSelection(
  episode: Item,
  choice: SeasonTracks,
  settings: Pick<Settings, 'audio' | 'subtitle' | 'subtitles' | 'profileLanguages' | 'seriesAudio'> &
    Partial<Pick<Settings, 'audioFallback'>>,
): Selection {
  const media = source(episode)
  const audio = tracksOf(streams(episode), 'Audio')
  const subtitles = tracksOf(streams(episode), 'Subtitle')
  const wished = choice.audio ? selectAudio(audio, choice.audio, media?.DefaultAudioStreamIndex) : undefined
  const sound =
    wished?.Language && languageKey(wished.Language) === languageKey(choice.audio)
      ? wished
      : selectAudio(
          audio,
          settings.audio,
          media?.DefaultAudioStreamIndex,
          settings.profileLanguages?.audio,
          episodeAudio({ item: episode }, settings),
          settings.audioFallback,
        )
  const subtitle =
    choice.subtitle === 'off'
      ? undefined
      : choice.subtitle
        ? selectSubtitle(subtitles, { subtitle: choice.subtitle, subtitles: 'always' }, sound)
        : selectSubtitle(
            subtitles,
            settings,
            sound,
            media?.DefaultSubtitleStreamIndex,
            audio.find((track) => track.Index === media?.DefaultAudioStreamIndex),
          )
  return {
    mediaSourceId: media?.Id ?? undefined,
    audioStreamIndex: sound?.Index,
    subtitleStreamIndex: subtitle?.Index ?? -1,
  }
}

const quota = (error: unknown) =>
  error instanceof DOMException && (error.name === 'QuotaExceededError' || error.name === 'QuotaExceeded')

/**
 * Saves the episodes one after another, never in parallel. Each episode is checked against the
 * stored list right before it starts, so a second run only loads what is still missing. Finished
 * files stay when the run is cancelled. A full disk or two failures in a row stop the run, so a
 * broken connection or a missing permission does not cost bandwidth for every remaining episode.
 */
export async function runSeason(
  episodes: Item[],
  steps: {
    signal: AbortSignal
    isStored: (episode: Item) => Promise<boolean>
    save: (episode: Item) => Promise<boolean>
    step: (episode: Item, index: number) => void
  },
): Promise<SeasonResult> {
  const result: SeasonResult = { saved: 0, skipped: 0, failed: 0, outcome: 'done' }
  let streak = 0
  for (const [index, episode] of episodes.entries()) {
    if (steps.signal.aborted) break
    steps.step(episode, index)
    try {
      if (await steps.isStored(episode)) {
        result.skipped++
        continue
      }
      if (steps.signal.aborted) break
      if (await steps.save(episode)) result.saved++
      else if (!steps.signal.aborted) result.skipped++
      streak = 0
    } catch (error) {
      if (steps.signal.aborted) break
      result.failed++
      if (quota(error) || ++streak >= 2) {
        result.outcome = 'stopped'
        return result
      }
    }
  }
  if (steps.signal.aborted) result.outcome = 'cancelled'
  return result
}
