import { readFileSync } from 'node:fs'
import { describe, expect, test } from 'vitest'
import { ResumeRewind, resumeRewindMs, resumeTargetMs } from '../generated/player.mjs'
import { createResumeControl, type ResumeSettings } from './useResumeRewind'

// The shared JVM test (shared/src/jvmTest/.../ResumePolicyTest.kt) runs the same examples.
const cases = JSON.parse(
  readFileSync(
    new URL('../../../player-core/src/jvmTest/resources/resume-scenarios.json', import.meta.url),
    'utf8',
  ),
)

type Step = { op: string; at?: number; position?: number; media?: string; expect?: number; target?: number }

describe('shared resume rule through the JS exports', () => {
  test('rewind follows amount, minimum pause and elapsed time', () => {
    for (const c of cases.rewind)
      expect(resumeRewindMs(c.amount, c.minimum, c.pausedMs), c.name).toBe(c.expected)
  })

  test('the resume target never lies before the start', () => {
    for (const c of cases.target) expect(resumeTargetMs(c.position, c.rewind)).toBe(c.expected)
  })

  test('viewer pauses are used once and dropped by seeks and new titles', () => {
    for (const sequence of cases.sequences) {
      const tracker = new ResumeRewind()
      for (const step of sequence.steps as Step[]) {
        if (step.op === 'pause') tracker.paused(step.at!, step.position!, step.media!)
        else if (step.op === 'cancel') tracker.cancel()
        else {
          const rewind = tracker.resumed(
            step.at!,
            step.position!,
            step.media!,
            sequence.amount,
            sequence.minimum,
          )
          expect(rewind, sequence.name).toBe(step.expect)
          if (step.target !== undefined)
            expect(resumeTargetMs(step.position!, rewind), sequence.name).toBe(step.target)
          expect(tracker.pending, sequence.name).toBe(false)
        }
      }
    }
  })

  test('numbers that are not whole or finite never become a valid choice', () => {
    expect(resumeRewindMs(2.5, 0, 1_000)).toBe(0)
    expect(resumeRewindMs(Number.NaN, 0, 1_000)).toBe(0)
    expect(resumeRewindMs(5, Number.NaN, 1_000)).toBe(0)
    expect(resumeRewindMs(5, 0, Number.NaN)).toBe(0)
    expect(resumeRewindMs(5, 0, Number.POSITIVE_INFINITY)).toBe(0)
    expect(resumeRewindMs(5, 0, 0.4)).toBe(5_000)
  })
})

describe('browser resume control', () => {
  function control(settings: ResumeSettings, media = 'a') {
    let now = 0
    let title = media
    const value = createResumeControl(
      () => settings,
      () => title,
      () => now,
    )
    return {
      ...value,
      wait: (ms: number) => (now += ms),
      switchTitle: (next: string) => (title = next),
    }
  }

  test('a long enough viewer pause skips back once, in seconds', () => {
    const c = control({ resumeBack: 5, minPause: 10 })
    c.paused(120.25)
    c.wait(10_000)
    expect(c.resumed(120.25)).toBeCloseTo(115.25)
    c.paused(115.25)
    c.wait(9_999)
    expect(c.resumed(115.25)).toBe(115.25)
  })

  test('resume without a recorded pause keeps the position (start, autoplay, buffering)', () => {
    const c = control({ resumeBack: 10, minPause: 0 })
    expect(c.resumed(42)).toBe(42)
  })

  test('skipping back stops at the start', () => {
    const c = control({ resumeBack: 10, minPause: 0 })
    c.paused(3)
    expect(c.resumed(3)).toBe(0)
  })

  test('a seek while paused, a new title or a cancel keeps the position', () => {
    const seeked = control({ resumeBack: 5, minPause: 0 })
    seeked.paused(100)
    expect(seeked.resumed(130)).toBe(130)

    const switched = control({ resumeBack: 5, minPause: 0 })
    switched.paused(100)
    switched.switchTitle('b')
    expect(switched.resumed(100)).toBe(100)

    const cancelled = control({ resumeBack: 5, minPause: 0 })
    cancelled.paused(100)
    cancelled.cancel()
    expect(cancelled.resumed(100)).toBe(100)
  })

  test('missing or disabled settings never skip and read the current value at resume', () => {
    const settings: ResumeSettings = {}
    const c = control(settings)
    c.paused(100)
    c.wait(60_000)
    expect(c.resumed(100)).toBe(100)
    c.paused(100)
    settings.resumeBack = 3
    expect(c.resumed(100)).toBe(97)
  })
})
