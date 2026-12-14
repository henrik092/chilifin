import { readFileSync } from 'node:fs'
import { expect, test } from 'vitest'
import type { MediaSourceInfo } from '@jellyfin/sdk/lib/generated-client/models'
import * as policy from '../generated/player.mjs'
import { deviceProfile, directAllowed } from './stream'
import { exceededLimits, maxHeightOf, qualitySummary, resolutionOptions, withinResolution } from './quality'

// Android's unit tests and the desktop JVM tests consume exactly this file too.
const cases = JSON.parse(
  readFileSync(
    new URL('../../../player-core/src/jvmTest/resources/quality-scenarios.json', import.meta.url),
    'utf8',
  ),
)
const en = (english: string) => english
const de = (_english: string, german: string) => german

function source(
  height: number | undefined,
  bitrate: number | undefined,
  extra: Partial<MediaSourceInfo> = {},
) {
  return {
    Id: 'source',
    Container: 'mp4',
    Bitrate: bitrate,
    SupportsDirectPlay: true,
    MediaStreams: [
      {
        Type: 'Video',
        Index: 0,
        Codec: 'h264',
        Width: height ? Math.round((height * 16) / 9) : undefined,
        Height: height,
      },
      { Type: 'Audio', Index: 1, Codec: 'aac', Language: 'eng' },
    ],
    ...extra,
  } as MediaSourceInfo
}

test('limits and names match the native players', () => {
  expect(policy.resolutionChoices()).toEqual(cases.resolutions)
  for (const c of cases.normalize) expect(policy.resolutionLimit(c.value), JSON.stringify(c)).toBe(c.limit)
  for (const c of cases.exceeded)
    expect(
      policy.qualityLimitsExceeded(c.bitrate, c.height, c.maxBitrate, c.maxHeight),
      JSON.stringify(c),
    ).toEqual(c.result)
  for (const c of cases.names)
    expect(policy.resolutionName(c.width, c.height) ?? null, JSON.stringify(c)).toBe(c.name)
  for (const [limit, name] of Object.entries(cases.limitNames))
    expect(policy.resolutionLimitName(Number(limit)) ?? null, limit).toBe(name)
  for (const c of cases.reasons) {
    const reasons = policy.transcodeReasons(c.raw)
    expect(reasons, JSON.stringify(c)).toEqual(c.reasons)
    expect(reasons.map((reason) => policy.transcodeReasonGroup(reason))).toEqual(c.groups)
  }
})

test('a stored resolution is used only when it is a valid choice', () => {
  expect(maxHeightOf({ maxResolution: 1080 })).toBe(1080)
  expect(maxHeightOf({ maxResolution: 1000 })).toBe(0)
  expect(maxHeightOf({})).toBe(0)
  expect(Object.keys(resolutionOptions(en))).toEqual(cases.resolutions.map(String))
  expect(resolutionOptions(de)['0']).toBe('Keine Grenze')
  expect(resolutionOptions(en)['2160']).toBe('4K')
})

test('the device profile carries the height limit for direct play and transcoding', () => {
  const free = deviceProfile(0)
  expect(free.MaxStreamingBitrate).toBeUndefined()
  expect(free.TranscodingProfiles?.[0].Conditions).toBeUndefined()
  expect(free.CodecProfiles?.[0].Conditions?.some((c) => c.Property === 'Height')).toBe(false)

  const limited = deviceProfile(8_000_000, 720)
  const height = { Condition: 'LessThanEqual', Property: 'Height', Value: '720', IsRequired: false }
  expect(limited.MaxStreamingBitrate).toBe(8_000_000)
  expect(limited.TranscodingProfiles?.[0].Conditions).toEqual([height])
  expect(limited.TranscodingProfiles?.[1].Conditions).toBeUndefined()
  expect(limited.CodecProfiles?.[0].Conditions).toContainEqual(height)
  // An invalid stored value behaves like no limit instead of an arbitrary cap.
  expect(deviceProfile(0, 1000).TranscodingProfiles?.[0].Conditions).toBeUndefined()
})

test('the original is played only within both limits, the bitrate choice stays as it is', () => {
  const uhd = source(2160, 30_000_000)
  expect(withinResolution(uhd, 0)).toBe(true)
  expect(withinResolution(uhd, 1080)).toBe(false)
  expect(directAllowed(uhd, { bitrate: 0 })).toBe(true)
  expect(directAllowed(uhd, { bitrate: 0, maxHeight: 2160 })).toBe(true)
  expect(directAllowed(uhd, { bitrate: 0, maxHeight: 1080 })).toBe(false)
  expect(directAllowed(uhd, { bitrate: 20_000_000, maxHeight: 0 })).toBe(false)
  expect(exceededLimits(uhd, 20_000_000, 1080)).toEqual(['bitrate', 'resolution'])
  // Wide films count by height, as on Android.
  const scope = source(800, 8_000_000)
  expect(directAllowed(scope, { bitrate: 0, maxHeight: 1080 })).toBe(true)
  expect(directAllowed(scope, { bitrate: 0, maxHeight: 720 })).toBe(false)
  // Unknown size fits; the server still gets the limit in the device profile.
  expect(directAllowed(source(undefined, undefined), { bitrate: 4_000_000, maxHeight: 480 })).toBe(true)
  // A file the browser cannot play stays a transcode no matter the limits.
  expect(directAllowed(source(720, 1_000_000, { SupportsDirectPlay: false }), { bitrate: 0 })).toBe(false)
})

test('the quality summary names both limits briefly', () => {
  expect(qualitySummary(0, 0, en, 'en')).toBe('Automatic')
  expect(qualitySummary(0, 1080, de, 'de')).toBe('Automatisch · max. 1080p')
  expect(qualitySummary(8_000_000, 2160, en, 'en')).toBe('8 Mbit/s · max. 4K')
  expect(qualitySummary(1_500_000, 0, de, 'de')).toBe('1,5 Mbit/s')
})
