import { expect, it } from 'vitest'
import type { Item } from './contracts'
import { burnedNote, conversionFor, conversionLine, readConversion } from './offlineSubtitles'
import { mediaInfoLines } from './player/mediaInfo'

import { translator } from './language'

const t = translator('en')
const item: Item = {
  Id: 'e1',
  MediaSources: [
    { Id: 'v1', MediaStreams: [{ Type: 'Subtitle', Index: 3, Language: 'eng' }] },
    {
      Id: 'v2',
      MediaStreams: [
        { Type: 'Subtitle', Index: 3, Language: 'ger', DisplayTitle: 'Deutsch', IsForced: true },
      ],
    },
  ],
}

it('describes what a download with these choices saves', () => {
  expect(conversionFor(item, false, { subtitleStreamIndex: 3 })).toEqual({ compact: false })
  expect(conversionFor(item, true, { subtitleStreamIndex: -1 })).toEqual({ compact: true })
  expect(conversionFor(item, true, { mediaSourceId: 'v2', subtitleStreamIndex: 3 })).toEqual({
    compact: true,
    burned: { language: 'ger', title: 'Deutsch', codec: undefined, forced: true },
  })
  // A track the version does not have is never claimed as burned in.
  expect(conversionFor(item, true, { mediaSourceId: 'v2', subtitleStreamIndex: 9 })).toEqual({
    compact: true,
  })
})

it('never takes a subtitle from another version, even when it uses the same stream number', () => {
  const sources = [...item.MediaSources!, { Id: 'empty' }]
  const withFallback = { ...item, MediaSources: sources, MediaStreams: sources[0].MediaStreams }
  for (const mediaSourceId of ['empty', 'gone']) {
    expect(conversionFor(withFallback, true, { mediaSourceId, subtitleStreamIndex: 3 })).toEqual({
      compact: true,
    })
  }
})

it('keeps the conversion with its download across storage and ignores rows without metadata', () => {
  const conversion = conversionFor(item, true, { mediaSourceId: 'v1', subtitleStreamIndex: 3 })
  const one = structuredClone({ owner: 'one', item, conversion })
  const other = structuredClone({ owner: 'two', item, conversion: { compact: false } })
  expect(readConversion(one.conversion)).toEqual(conversion)
  expect(readConversion(other.conversion)).toEqual({ compact: false })
  expect(readConversion(undefined)).toBeUndefined()
  expect(conversionLine(undefined, 'en', t)).toBeUndefined()
})

it('ignores malformed fields in a download without passing objects as language codes to the player', () => {
  expect(readConversion({ compact: 'yes' })).toBeUndefined()
  expect(readConversion({ compact: true, burned: 7 })).toEqual({ compact: true })
  const row = { compact: true, burned: { language: ['en'], title: 'Deutsch', forced: 'false' } }
  expect(readConversion(row)).toEqual({ compact: true, burned: { title: 'Deutsch' } })
})

it('names the burned-in subtitle before and during playback', () => {
  const burned = { language: 'ger', forced: true }
  expect(conversionLine({ compact: true, burned }, 'en', t)).toBe(
    'MP4 720p · Subtitle burned in: German · forced',
  )
  expect(conversionLine({ compact: true }, 'en', t)).toBe('MP4 720p')
  expect(conversionLine({ compact: false }, 'en', t)).toBe('Original file')
  expect(burnedNote(burned, 'en', t)).toBe(
    'German · forced is burned into this download. It cannot be turned off or changed.',
  )
  const info = {
    offline: true,
    versions: 1,
    bitrate: 0,
    maxHeight: 0,
    mobile: false,
    fallback: false,
    decoded: { width: 0, height: 0 },
  }
  const subtitles = (extra: object) =>
    mediaInfoLines({ ...info, ...extra }, t, 'en').find((line) => line.key === 'subtitles')?.value
  expect(subtitles({ burnedSubtitle: 'German' })).toBe('German · burned in when saved')
  expect(subtitles({})).toBeUndefined()
})
