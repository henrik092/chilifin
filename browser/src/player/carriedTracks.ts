// Explicit track choices carried to the next or previous episode, as on the PC
// (shared TrackPreference and TrackDefaults.resolve). Matching is the shared rule
// player-core TrackPolicy.follow: same language and title, else same language.
import type { Item, Play } from '../contracts'
import { followTrack } from '../generated/player.mjs'
import { trackInputs, type Track } from './model'

/** A chosen track, kept as language and title: stream indices differ between files. */
export type ChosenTrack = { language: string | null; title: string | null }
export type ChosenSubtitle = ChosenTrack & { forced: boolean }

/**
 * What the viewer picked in the player during this chain of episodes. A missing part was not
 * chosen and follows the account wishes; `subtitle: null` means the viewer turned subtitles off.
 */
export type TrackChain = { audio?: ChosenTrack; subtitle?: ChosenSubtitle | null }

/** The chain handed to the next episode; only valid for the session that made it. */
export type CarriedTracks = TrackChain & { session: string }

export const emptyChain: TrackChain = {}

/** The chain a request starts with: carried choices of the same session, else nothing. */
export function chainOf(request: Play, sessionKey: string): TrackChain {
  const carried = request.tracks
  if (!carried || request.offline || carried.session !== sessionKey || request.item.Type !== 'Episode')
    return emptyChain
  const chain: TrackChain = {}
  if (carried.audio) chain.audio = carried.audio
  if (carried.subtitle !== undefined) chain.subtitle = carried.subtitle
  return chain
}

/** The chain with `track` as the viewer's explicit audio choice. */
export function withAudio(chain: TrackChain, track: Track): TrackChain {
  return { ...chain, audio: { language: track.Language ?? null, title: track.Title ?? null } }
}

/** The chain with `track` (undefined = off) as the viewer's explicit subtitle choice. */
export function withSubtitle(chain: TrackChain, track: Track | undefined): TrackChain {
  return {
    ...chain,
    subtitle: track
      ? { language: track.Language ?? null, title: track.Title ?? null, forced: track.IsForced === true }
      : null,
  }
}

/**
 * Only consecutive episodes of the same series carry choices (PC: linkedEpisodes). Without
 * series ids, only the series' own episode list counts, never an outside queue.
 */
export function linkedEpisodes(current: Item, next: Item, outsideQueue: boolean): boolean {
  if (current.Type !== 'Episode' || next.Type !== 'Episode') return false
  if (!current.SeriesId || !next.SeriesId) return !outsideQueue
  return current.SeriesId === next.SeriesId
}

/** What `jumpTo` hands to the next title; undefined starts a new chain there. */
export function carry(
  chain: TrackChain,
  request: Play,
  next: Item,
  sessionKey: string,
): CarriedTracks | undefined {
  if (request.offline || !linkedEpisodes(request.item, next, request.queue !== undefined)) return undefined
  if (!chain.audio && chain.subtitle === undefined) return undefined
  return { ...chain, session: sessionKey }
}

/** The carried audio choice in this file, undefined if none was chosen or none matches. */
export function followAudio(tracks: Track[], chain: TrackChain): Track | undefined {
  const chosen = chain.audio
  if (!chosen) return undefined
  const index = followTrack(trackInputs(tracks), chosen.language, chosen.title, null)
  return tracks.find((track) => track.Index === index)
}

/**
 * The carried subtitle choice in this file: null = off, undefined = not chosen or no match
 * (then the account wishes decide, with the audio that will actually play).
 */
export function followSubtitle(tracks: Track[], chain: TrackChain): Track | null | undefined {
  const chosen = chain.subtitle
  if (chosen === null) return null
  if (!chosen) return undefined
  const index = followTrack(trackInputs(tracks), chosen.language, chosen.title, chosen.forced)
  return tracks.find((track) => track.Index === index)
}
