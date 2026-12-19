import type { ReactElement, ReactNode } from 'react'
import { ChevronRight, PictureInPicture } from 'lucide-react'
import type { ChapterInfo } from '@jellyfin/sdk/lib/generated-client/models'
import type { Context, Item } from '../contracts'
import { bitrateChoicesMbps } from '../generated/player.mjs'
import { burnedNote, type BurnedSubtitle } from '../offlineSubtitles'
import { formatTime, seconds, trackName, type Track } from './model'
import { resolutionOptions } from './quality'
import type { NativeAudioTrack } from './usePlayback'

type T = Context['t']
type Option = (
  label: ReactNode,
  onSelect: () => void,
  selected?: boolean,
  key?: string | number,
) => ReactElement

type TrackOptions = {
  t: T
  language: string
  option: Option
  tracks: Track[]
  localTracks?: NativeAudioTrack[] | TextTrack[]
  selected?: number
  onSelect: (track: Track | number) => void
}

function TrackButtons({ t, language, tracks, localTracks, selected, option, onSelect }: TrackOptions) {
  if (localTracks) {
    return localTracks.map((track, i) =>
      option(
        track.label || track.language || t('Track {0}', 'Spur {0}', i + 1),
        () => onSelect(i),
        'enabled' in track ? track.enabled : track.mode === 'showing',
        i,
      ),
    )
  }
  return tracks.map((track) =>
    option(
      track.DisplayTitle || track.Title || trackName(track, language, String(track.Index)),
      () => onSelect(track),
      selected === track.Index,
      track.Index,
    ),
  )
}

export function AudioPanel(props: TrackOptions) {
  const { localTracks, tracks, t } = props
  if ((localTracks ?? tracks).length) return <TrackButtons {...props} />
  return (
    <p>
      {localTracks
        ? t('The browser plays the default audio track.', 'Der Browser spielt die Standardtonspur.')
        : t('No audio tracks available', 'Keine Tonspuren verfügbar')}
    </p>
  )
}

type SubtitleOptions = Omit<TrackOptions, 'onSelect'> & {
  off: boolean
  burned?: BurnedSubtitle
  failed: boolean
  searchLabel?: string
  onSelect: (track?: Track | number) => void
  onSearch: () => void
}

export function SubtitlesPanel(props: SubtitleOptions) {
  const { t, language, burned, option, localTracks, onSelect, off, failed, searchLabel, onSearch } = props
  return (
    <>
      {burned && (
        <p className="player-burned-note" role="note">
          {burnedNote(burned, language, t)}
        </p>
      )}
      {!(burned && !localTracks?.length) && option(t('Off', 'Aus'), () => onSelect(), off)}
      <TrackButtons {...props} />
      {failed && (
        <p role="status">
          {t('Subtitle track could not be loaded.', 'Die Untertitelspur konnte nicht geladen werden.')}
        </p>
      )}
      {searchLabel !== undefined && <PanelLink label={searchLabel} onOpen={onSearch} />}
    </>
  )
}

export function PanelLink({ label, detail, onOpen }: { label: string; detail?: string; onOpen: () => void }) {
  const arrow = <ChevronRight aria-hidden="true" size={16} />
  return (
    <button className="player-option" type="button" onClick={onOpen}>
      {label}
      {detail === undefined ? (
        arrow
      ) : (
        <span className="player-option-meta">
          {detail}
          {arrow}
        </span>
      )}
    </button>
  )
}

export function PlaybackAdjustments({
  t,
  zoom,
  delay,
  speed,
  volume,
  pictureInPicture,
  onToggleZoom,
  onChangeDelay,
  onChangeSpeed,
  onChangeVolume,
  onTogglePictureInPicture,
}: {
  t: T
  zoom?: boolean
  delay?: number
  speed: number
  volume: number
  pictureInPicture?: boolean
  onToggleZoom: () => void
  onChangeDelay: (delay: number) => void
  onChangeSpeed: (speed: number) => void
  onChangeVolume: (volume: number) => void
  onTogglePictureInPicture: () => void
}) {
  return (
    <>
      {zoom !== undefined && (
        <button type="button" className="player-option" aria-pressed={zoom} onClick={onToggleZoom}>
          {t('Fill screen', 'Bildschirm ausfüllen')}
        </button>
      )}
      {delay !== undefined && (
        <label className="player-speed">
          {t('Subtitle delay (s)', 'Untertitelversatz (s)')}
          <input
            type="number"
            step={0.1}
            min={-60}
            max={60}
            value={delay}
            onChange={(event) => onChangeDelay(Number(event.target.value))}
          />
        </label>
      )}
      <label className="player-speed">
        {t('Playback speed', 'Wiedergabetempo')}
        <select value={speed} onChange={(event) => onChangeSpeed(Number(event.target.value))}>
          {Array.from(new Set([0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, speed]))
            .sort((a, b) => a - b)
            .map((rate) => (
              <option value={rate} key={rate}>
                {rate}×
              </option>
            ))}
        </select>
      </label>
      <label className="player-speed player-compact-volume">
        {t('Volume', 'Lautstärke')}
        <input
          type="range"
          min={0}
          max={1}
          step={0.01}
          value={volume}
          onChange={(event) => onChangeVolume(Number(event.target.value))}
        />
      </label>
      {pictureInPicture !== undefined && (
        <button className="player-option player-compact-pip" type="button" onClick={onTogglePictureInPicture}>
          {pictureInPicture
            ? t('Exit picture in picture', 'Bild-im-Bild beenden')
            : t('Picture in picture', 'Bild-im-Bild')}
          <PictureInPicture aria-hidden="true" size={18} />
        </button>
      )}
    </>
  )
}

export function QualityPanel({
  t,
  language,
  bitrate,
  maxHeight,
  option,
  onBitrate,
  onResolution,
}: {
  t: T
  language: string
  bitrate: number
  maxHeight: number
  option: Option
  onBitrate: (bitrate: number) => void
  onResolution: (maxHeight: number) => void
}) {
  const rates = Array.from(
    new Set([0, ...bitrateChoicesMbps().map((mbps) => mbps * 1_000_000), ...(bitrate > 0 ? [bitrate] : [])]),
  ).sort((a, b) => a - b)
  return (
    <>
      <label className="player-speed">
        {t('Maximum resolution', 'Maximale Auflösung')}
        <select value={String(maxHeight)} onChange={(event) => onResolution(Number(event.target.value))}>
          {Object.entries(resolutionOptions(t)).map(([limit, label]) => (
            <option key={limit} value={limit}>
              {label}
            </option>
          ))}
        </select>
      </label>
      {rates.map((rate) =>
        option(
          rate
            ? `${new Intl.NumberFormat(language, { maximumFractionDigits: 2 }).format(rate / 1_000_000)} Mbit/s`
            : t('Automatic', 'Automatisch'),
          () => onBitrate(rate),
          rate === bitrate,
          rate,
        ),
      )}
    </>
  )
}

export function ChaptersPanel({
  t,
  chapters,
  option,
  onSeek,
}: {
  t: T
  chapters: ChapterInfo[]
  option: Option
  onSeek: (position: number) => void
}) {
  return chapters.map((chapter, i) => {
    const position = seconds(chapter.StartPositionTicks)
    return option(
      <>
        <span>{chapter.Name || t('Chapter {0}', 'Kapitel {0}', i + 1)}</span>
        <span className="player-option-meta">{formatTime(position)}</span>
      </>,
      () => onSeek(position),
      undefined,
      i,
    )
  })
}

export function QueuePanel({
  t,
  queue,
  index,
  option,
  onSelect,
}: {
  t: T
  queue: Item[]
  index: number
  option: Option
  onSelect: (index: number) => void
}) {
  return queue.map((entry, i) =>
    option(
      <>
        <span>{entry.Name || t('Untitled', 'Ohne Titel')}</span>
        {i === index && <span className="player-option-meta">{t('Now playing', 'Läuft gerade')}</span>}
      </>,
      () => onSelect(i),
      i === index,
      i,
    ),
  )
}
