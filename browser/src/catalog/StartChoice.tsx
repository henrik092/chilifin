import type { MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Context, Item } from '../contracts'
import { episodeAudio, tracksOf, trackName } from '../player/model'
import { automaticTracks, versionOf, withTracks, withVersion, type StartSelection } from './startChoice'
import './startChoice.css'

const AUTO = 'auto'
const OFF = 'off'

/**
 * Version, audio and subtitle menus on the detail page, used by the play buttons. Shown only
 * where there is a choice: several versions, several audio tracks, any subtitle track. Uses the
 * item the page already loaded, so it costs no request and never delays playback.
 */
export function StartChoice({
  ctx,
  item,
  selection,
  change,
}: {
  ctx: Context
  item: Item
  selection: StartSelection
  change: (selection: StartSelection) => void
}) {
  const { t, settings } = ctx
  const sources = (item.MediaSources ?? []).filter((source) => source.Id)
  const version = versionOf(item, selection)
  if (!version) return null
  const pickTrack = (next: StartSelection) => change(withTracks(version, next))
  const streams = version.MediaStreams ?? []
  const audio = tracksOf(streams, 'Audio')
  const subtitles = tracksOf(streams, 'Subtitle')
  if (sources.length < 2 && audio.length < 2 && !subtitles.length) return null
  const automatic = automaticTracks(version, settings, selection.audio, episodeAudio({ item }, settings))
  // The same names as the player's track menus.
  const name = (track: MediaStream & { Index: number }) =>
    track.DisplayTitle || track.Title || trackName(track, settings.language, String(track.Index))
  const auto = (track?: MediaStream & { Index: number }, none?: string) => {
    const pick = track ? name(track) : none
    return t('Automatic', 'Automatisch') + (pick ? ` (${pick})` : '')
  }
  return (
    <div className="start-choice">
      {sources.length > 1 && (
        <label>
          <span>{t('Version', 'Version')}</span>
          <select value={version.Id ?? ''} onChange={(e) => change(withVersion(selection, e.target.value))}>
            {sources.map((source, i) => (
              <option key={source.Id} value={source.Id!}>
                {source.Name || `${t('Version', 'Version')} ${i + 1}`}
              </option>
            ))}
          </select>
        </label>
      )}
      {audio.length > 1 && (
        <label>
          <span>{t('Audio', 'Audio')}</span>
          <select
            value={selection.audio === undefined ? AUTO : String(selection.audio)}
            onChange={(e) =>
              pickTrack({ ...selection, audio: e.target.value === AUTO ? undefined : Number(e.target.value) })
            }
          >
            <option value={AUTO}>{auto(automatic.audio)}</option>
            {audio.map((track) => (
              <option key={track.Index} value={track.Index}>
                {name(track)}
              </option>
            ))}
          </select>
        </label>
      )}
      {subtitles.length > 0 && (
        <label>
          <span>{t('Subtitles', 'Untertitel')}</span>
          <select
            value={
              selection.subtitle === undefined
                ? AUTO
                : selection.subtitle === -1
                  ? OFF
                  : String(selection.subtitle)
            }
            onChange={(e) => {
              const value = e.target.value
              pickTrack({
                ...selection,
                subtitle: value === AUTO ? undefined : value === OFF ? -1 : Number(value),
              })
            }}
          >
            <option value={AUTO}>{auto(automatic.subtitle, t('Off', 'Aus'))}</option>
            <option value={OFF}>{t('Off', 'Aus')}</option>
            {subtitles.map((track) => (
              <option key={track.Index} value={track.Index}>
                {name(track)}
              </option>
            ))}
          </select>
        </label>
      )}
    </div>
  )
}
