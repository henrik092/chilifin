import { readFileSync } from 'node:fs'
import { expect, test } from 'vitest'
import * as policy from '../generated/player.mjs'
import { playbackChanges, playbackPreferences } from '../preferences'

// Android's unit tests and the desktop JVM tests consume exactly this file too.
const cases = JSON.parse(
  readFileSync(
    new URL('../../../player-core/src/jvmTest/resources/player-scenarios.json', import.meta.url),
    'utf8',
  ),
)

test('a subtitle refresh preserves duplicate descriptions even when Jellyfin hides paths', () => {
  const convert = (rows: { index: number; type: string; language: string; forced?: boolean }[]) =>
    rows.map(
      ({ index, type, language, forced }) =>
        new policy.SubtitleStream(
          index,
          type === 'Subtitle',
          type === 'Subtitle',
          null,
          language,
          null,
          null,
          !!forced,
          false,
        ),
    )
  const { language, added, mapped } = cases.subtitleUpdate
  const update = new policy.SubtitleRefresh(convert(cases.sourceBefore), convert(cases.sourceAfter), language)
  expect(update.addedIndex).toBe(added)
  for (const [old, current] of Object.entries(mapped)) expect(update.newIndex(Number(old))).toBe(current)
})

test('overlapping segments use the common priority, replay and prompt windows', () => {
  const windows: { type: string; start: number; end: number }[] = cases.windows
  const timeline = new policy.SegmentSchedule(
    windows.map((w) => w.type),
    windows.map((w) => w.start),
    windows.map((w) => w.end),
  )
  const { skip, outro, recap, preview } = cases.defaults
  for (const step of cases.segmentTimeline) {
    const index = timeline.active(step.position, skip, outro, recap, preview, 'auto')
    expect(index).toBe(step.index)
    if (step.auto) {
      expect(timeline.claim(index)).toBe(true)
      expect(timeline.claim(index)).toBe(false)
    }
  }
})

test('the exported schema, choices and device-only fields match native playback', () => {
  const defaults = Object.fromEntries(policy.playerFields().map((key) => [key, policy.playerDefault(key)]))
  expect(defaults).toEqual(cases.defaults)
  expect(playbackChanges(playbackPreferences({}, {}))).toEqual(cases.defaults)
  for (const [key, value] of Object.entries(defaults)) {
    expect(policy.validPlayerValue(key, value)).toBe(true)
    for (const option of policy.playerChoices(key))
      expect(policy.validPlayerValue(key, String(option))).toBe(true)
  }
  for (const key of Object.keys(cases.invalid)) {
    for (const value of cases.invalid[key]) expect(policy.validPlayerValue(key, value)).toBe(false)
  }
  expect(playbackChanges({ volume: 0.3, speed: 1.5, captionSize: 120, hidden: ['movie'] })).toEqual({})
})

test('subtitle searches accept both code lengths and send Jellyfin the bibliographic variant', () => {
  for (const code of policy.languageCodes()) {
    const wire = policy.subtitleSearchCode(code)!
    expect(wire).toHaveLength(3)
    expect(policy.languageKey(wire)).toBe(code)
  }
  expect(policy.subtitleSearchCode('DEU')).toBe('ger')
  expect(policy.subtitleSearchCode('fr')).toBe('fre')
  expect(policy.subtitleSearchCode('mri')).toBe('mao')
  expect(policy.subtitleSearchCode('fil')).toBe('fil')
  for (const mode of ['any', 'off', '', 'und', 'unknown', 'en,fr'])
    expect(policy.subtitleSearchCode(mode)).toBeNull()
})

test('keyboard, rebindings, gestures and Escape have the same behavior on every target', () => {
  const defaults = policy.playerDefault('shortcuts')
  for (const c of cases.keys)
    expect(
      policy.keyAction(c.key, c.bindings ?? defaults, !!c.repeat, !!c.modified, !!c.editing),
      c.key,
    ).toBe(c.action ?? null)
  for (const action of Object.keys(cases.rebind)) {
    const c = cases.rebind[action]
    expect(policy.rebind(defaults, action, c.letter)).toBe(c.bindings)
  }
  for (const c of cases.gestures) expect(policy.mouseAction(c.clicks, c.pending)).toBe(c.action ?? null)
  for (const c of cases.exit) expect(policy.exitTarget(c.panel, c.fullscreen)).toBe(c.target)
})

test('next episode, segment types and track languages match native playback', () => {
  for (const c of cases.episodes) expect(policy.nextMode(c.autoplay, c.still, c.played)).toBe(c.mode)
  for (const type of Object.keys(cases.segments)) expect(policy.segmentKey(type)).toBe(cases.segments[type])
  expect(policy.segmentKey('Unknown')).toBeNull()
  for (const code of Object.keys(cases.languages))
    expect(policy.languageKey(code)).toBe(cases.languages[code])
})

test('account overrides are sparse and preserve older local choices', () => {
  const old = { skip: 'auto', subtitle: 'ger', volume: 0.2 } as const
  expect(playbackPreferences(old, { skip: 'off', commercial: 'ask', audio: 'eng' })).toMatchObject({
    skip: 'off',
    outro: 'auto',
    commercial: 'ask',
    recap: 'auto',
    preview: 'auto',
    audio: 'en',
    subtitle: 'de',
  })
  expect(playbackChanges({ back: 20, volume: 0.2 })).toEqual({ back: '20' })
})

test('elapsed time survives a change in countdown length and cancellation is final', () => {
  const timer = new policy.EpisodeCountdown()
  for (const { mode, delay, at, left } of cases.timer) {
    expect(timer.remaining(mode, delay, at) ?? undefined).toBe(left)
  }
})

test('page keys skip duplicate chapters and restart the current one in the same order', () => {
  for (const c of cases.chapters) {
    expect(policy.chapterTarget([70, 0, 20, 20.1, -3], c.at, c.next)).toBe(c.target ?? null)
  }
  expect(policy.chapterTarget([0], 30, false)).toBeNull()
})

test('an overdue click, a held second press, and a cancelled gesture use the native player clock', () => {
  const gesture = new policy.VideoGesture()
  expect(gesture.click(100, 50, false)).toBe('wait')
  const first = gesture.token
  expect(gesture.click(800, 700, true)).toBe('wait')
  expect(gesture.previousDue).toBe(true)
  expect(gesture.due(first)).toBe(false)
  const next = gesture.token
  expect(gesture.click(1800, 1000, true)).toBe('fullscreen')
  expect(gesture.previousDue).toBe(false)
  expect(gesture.due(next)).toBe(false)
  expect(gesture.click(1830, 1810, true)).toBeNull()
  gesture.reset()
  expect(gesture.click(1850, 1840, true)).toBe('wait')
  gesture.cancel()
  expect(gesture.due(gesture.token)).toBe(false)
})

test('a saved movie uses the exact cut and its display name', () => {
  for (const c of cases.versions) {
    expect(policy.originalDownloadId('main', c.source, c.multiple)).toBe(c.file ?? null)
    expect(policy.versionLabel(c.name, c.multiple)).toBe(c.label ?? null)
  }
  expect(policy.sameMediaSource(cases.versions[0].source.toUpperCase(), cases.versions[1].source)).toBe(true)
  expect(policy.sameMediaSource('provider-A', 'provider-B')).toBe(false)
})
