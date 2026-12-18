import type { MediaSourceInfo } from '@jellyfin/sdk/lib/generated-client/models'
import type { Item, Play, Settings } from '../contracts'
import { selectAudio, selectSubtitle, tracksOf, type Track } from '../player/model'
import { indexMap } from '../subtitleSearch'

/**
 * Version, audio and subtitle picked on the detail page before playback. Missing parts are
 * automatic; `subtitle` -1 is off. Track indices belong to the selected version.
 */
export type StartSelection = { sourceId?: string; audio?: number; subtitle?: number }

/** The version a selection plays: the chosen one, else the server's first. */
export function versionOf(item: Item, selection: StartSelection): MediaSourceInfo | undefined {
  const sources = item.MediaSources ?? []
  return sources.find((source) => !!source.Id && source.Id === selection.sourceId) ?? sources[0]
}

/** A track number belongs to the displayed file, including the initially selected version. */
export function withTracks(source: MediaSourceInfo, next: StartSelection): StartSelection {
  if (next.audio === undefined && next.subtitle === undefined) return next
  return { ...next, sourceId: source.Id || next.sourceId }
}

/** Another version has other streams, so both track choices start automatic again. */
export function withVersion(selection: StartSelection, sourceId: string): StartSelection {
  return sourceId === selection.sourceId ? selection : { sourceId }
}

/**
 * The selection for the item as loaded now (after a reload, the file may have changed): every
 * part that no longer exists becomes automatic.
 */
export function validIn(selection: StartSelection, item: Item, previous?: MediaSourceInfo): StartSelection {
  const sources = item.MediaSources ?? []
  if (selection.sourceId !== undefined && !sources.some((source) => source.Id === selection.sourceId))
    return {}
  const version = versionOf(item, selection)
  const streams = version?.MediaStreams ?? []
  // Adding a file can renumber all streams while the detail page stays open behind the player.
  const moved =
    previous && previous !== version && previous.Id === version?.Id
      ? indexMap(previous.MediaStreams ?? [], streams)
      : undefined
  function valid(type: 'Audio' | 'Subtitle', index?: number) {
    if (index === undefined) return
    const next = moved ? moved.get(index) : index
    return tracksOf(streams, type).find((track) => track.Index === next)?.Index
  }
  return compact({
    sourceId: selection.sourceId,
    audio: valid('Audio', selection.audio),
    subtitle: selection.subtitle === -1 ? -1 : valid('Subtitle', selection.subtitle),
  })
}

/**
 * What the player picks for this version when a part is left automatic: the same rules and the
 * same server defaults as the stream negotiation (player-core TrackPolicy). Automatic subtitles
 * follow the chosen audio. An expectation for the label; the server decides again at the start.
 */
export function automaticTracks(
  source: MediaSourceInfo,
  settings: Pick<Settings, 'audio' | 'subtitle' | 'subtitles' | 'profileLanguages'> &
    Partial<Pick<Settings, 'audioFallback'>>,
  chosenAudio?: number,
  episodeLanguage?: string,
): { audio?: Track; subtitle?: Track } {
  const streams = source.MediaStreams ?? []
  const audioTracks = tracksOf(streams, 'Audio')
  const auto = selectAudio(
    audioTracks,
    settings.audio,
    source.DefaultAudioStreamIndex,
    settings.profileLanguages?.audio,
    episodeLanguage,
    settings.audioFallback,
  )
  const playing = audioTracks.find((track) => track.Index === chosenAudio) ?? auto
  const subtitle = selectSubtitle(
    tracksOf(streams, 'Subtitle'),
    settings,
    playing,
    source.DefaultSubtitleStreamIndex,
    audioTracks.find((track) => track.Index === source.DefaultAudioStreamIndex),
  )
  return { audio: auto, subtitle }
}

/** The fields of the play request; automatic parts are left out. */
export function playChoice(selection: StartSelection): Pick<Play, 'sourceId' | 'audio' | 'subtitle'> {
  return compact({ sourceId: selection.sourceId, audio: selection.audio, subtitle: selection.subtitle })
}

function compact<T extends object>(value: T): T {
  return Object.fromEntries(Object.entries(value).filter(([, v]) => v !== undefined)) as T
}
