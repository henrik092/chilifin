import { useEffect, useState, type RefObject } from 'react'
import type { Context } from '../contracts'
import { mediaInfoLines, type MediaInfoInput } from './mediaInfo'
import { resolutionOptions } from './quality'
import './mediaInfo.css'

type Decoded = MediaInfoInput['decoded']

function readDecoded(video: HTMLVideoElement | null): Decoded {
  if (!video) return { width: 0, height: 0 }
  const quality =
    typeof video.getVideoPlaybackQuality === 'function' ? video.getVideoPlaybackQuality() : undefined
  return {
    width: video.videoWidth,
    height: video.videoHeight,
    dropped: quality?.droppedVideoFrames,
    frames: quality?.totalVideoFrames,
  }
}

const sameDecoded = (a: Decoded, b: Decoded) =>
  a.width === b.width && a.height === b.height && a.dropped === b.dropped && a.frames === b.frames

/**
 * The media info panel. What the browser decodes is read from the video element while the panel
 * is open (on size changes and every two seconds for dropped frames), only locally.
 */
export function MediaInfo({
  ctx,
  video,
  info,
}: {
  ctx: Context
  video: RefObject<HTMLVideoElement | null>
  info: Omit<MediaInfoInput, 'decoded'>
}) {
  const [decoded, setDecoded] = useState(() => readDecoded(video.current))
  useEffect(() => {
    const element = video.current
    if (!element) return
    const update = () =>
      setDecoded((old) => {
        const next = readDecoded(element)
        return sameDecoded(old, next) ? old : next
      })
    update()
    element.addEventListener('resize', update)
    element.addEventListener('loadedmetadata', update)
    const timer = window.setInterval(update, 2_000)
    return () => {
      element.removeEventListener('resize', update)
      element.removeEventListener('loadedmetadata', update)
      window.clearInterval(timer)
    }
  }, [video])
  const lines = mediaInfoLines({ ...info, decoded }, ctx.t, ctx.settings.language)
  return (
    <dl className="player-media-info">
      {lines.map((line) => (
        <div key={line.key} data-info={line.key}>
          <dt>{line.label}</dt>
          <dd>{line.value}</dd>
        </div>
      ))}
    </dl>
  )
}

/** One compact row for the maximum resolution, for the quality panel (little room on touch). */
export function ResolutionChoice({
  ctx,
  value,
  onChange,
}: {
  ctx: Context
  value: number
  onChange: (maxHeight: number) => void
}) {
  const { t } = ctx
  return (
    <label className="player-speed">
      {t('Maximum resolution', 'Maximale Auflösung')}
      <select value={String(value)} onChange={(event) => onChange(Number(event.target.value))}>
        {Object.entries(resolutionOptions(t)).map(([limit, label]) => (
          <option key={limit} value={limit}>
            {label}
          </option>
        ))}
      </select>
    </label>
  )
}
