import { useRef } from 'react'
import { ResumeRewind, resumeTargetMs } from '../generated/player.mjs'

/** Account fields; optional so an older settings object simply disables the skip. */
export type ResumeSettings = { resumeBack?: number; minPause?: number }

export type ResumeControl = {
  /** The viewer paused running playback at `position` seconds. */
  paused: (position: number) => void
  /** The viewer resumes at `position` seconds. Returns the position to resume at and consumes the pause. */
  resumed: (position: number) => number
  /** Drop the pause, e.g. on a restart after the end or an error. */
  cancel: () => void
}

/**
 * Viewer pauses for the shared "skip back on resume" rule (player-core ResumeTracker). Only
 * explicit viewer commands call this. Start, buffering, stream reloads and automatic play never
 * do, so they cannot skip. Settings are read at resume time.
 */
export function createResumeControl(
  settings: () => ResumeSettings,
  media: () => string,
  now: () => number = () => performance.now(),
): ResumeControl {
  const tracker = new ResumeRewind()
  return {
    paused: (position) => tracker.paused(now(), position * 1_000, media()),
    resumed: (position) => {
      const { resumeBack = 0, minPause = 0 } = settings()
      const rewind = tracker.resumed(now(), position * 1_000, media(), resumeBack, minPause)
      return rewind > 0 ? resumeTargetMs(position * 1_000, rewind) / 1_000 : position
    },
    cancel: () => tracker.cancel(),
  }
}

/** One control per player. A new `identity` (the play request) is a new title and drops a pending pause. */
export function useResumeRewind(settings: ResumeSettings, identity: unknown): ResumeControl {
  const settingsRef = useRef(settings)
  settingsRef.current = settings
  const title = useRef({ identity, serial: 0 })
  if (title.current.identity !== identity) title.current = { identity, serial: title.current.serial + 1 }
  const control = useRef<ResumeControl | undefined>(undefined)
  control.current ??= createResumeControl(
    () => settingsRef.current,
    () => String(title.current.serial),
  )
  return control.current
}
