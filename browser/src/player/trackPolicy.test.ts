// Web side of the shared track rules (player-core TrackPolicy). The same scenarios run in
// shared/src/jvmTest (TrackPolicyTest) and on Android (TrackPolicyAdapterTest).
import { describe, expect, it } from 'vitest'
import type { Settings } from '../contracts'
import { playbackChanges, playbackPreferences } from '../preferences'
import { profileLanguages as readLanguages } from '../profileLanguages'
import { selectAudio, selectSubtitle, type Track } from './model'

let next = 0
function audio(language: string | null, extra: Partial<Track> = {}): Track {
  return { Index: ++next, Type: 'Audio', Language: language, ...extra }
}
function sub(language: string | null, extra: Partial<Track> = {}): Track {
  return { Index: ++next, Type: 'Subtitle', Language: language, ...extra }
}
function wish(subtitle: string, subtitles: Settings['subtitles']) {
  return { subtitle, subtitles }
}

// Anime: Japanese original (file default), German dub; German signs, German full, English full.
const jpn = audio('jpn', { IsDefault: true })
const ger = audio('ger')
const signs = sub('ger', { IsForced: true })
const german = sub('ger')
const english = sub('eng')
const animeSubs = [signs, german, english]

describe('shared track rules on the web', () => {
  it('uses the right Jellyfin languages when the account leaves a preference on server profile', () => {
    const user = {
      Id: 'a',
      Configuration: { AudioLanguagePreference: 'jpn', SubtitleLanguagePreference: 'deu' },
    }
    expect(readLanguages(user, 'b')).toBeUndefined()
    const profileLanguages = readLanguages(user, 'a')
    expect(selectAudio([ger, jpn], '', null, profileLanguages?.audio)).toBe(jpn)
    expect(selectAudio([ger, jpn], '', ger.Index, profileLanguages?.audio)).toBe(ger)
    const smart = { ...wish('', 'smart'), profileLanguages }
    expect(selectSubtitle(animeSubs, smart, jpn)).toBe(signs)
    expect(selectSubtitle(animeSubs, { ...smart, audio: 'ja' }, jpn)).toBe(german)
    expect(selectSubtitle(animeSubs, { ...smart, subtitle: 'en', audio: 'ja' }, jpn)).toBe(english)
  })

  it('plays the second audio language when the file lacks the first one', () => {
    const eng = audio('eng')
    const fra = audio('fra')
    expect(selectAudio([jpn, eng, ger], 'de', jpn.Index, undefined, undefined, 'en')).toBe(ger)
    expect(selectAudio([jpn, eng], 'de', jpn.Index, undefined, undefined, 'en')).toBe(eng)
    expect(selectAudio([jpn, fra], 'de', jpn.Index, undefined, undefined, 'en')).toBe(jpn)
    // Both values arrive through the account profile and are validated there.
    const synced = playbackPreferences({}, { audio: 'de', audioFallback: 'en' })
    expect([synced.audio, synced.audioFallback]).toEqual(['de', 'en'])
    expect(playbackPreferences({}, { audioFallback: 'original' }).audioFallback).toBe('')
    expect(playbackChanges({ audioFallback: 'en' })).toEqual({ audioFallback: 'en' })
  })

  it('shows dialogue in Smart even when signs are external or marked default', () => {
    const marked = sub('deu', { Title: 'Signs & Songs', IsDefault: true, IsExternal: true })
    const forced = sub('ger', { IsForced: true, IsExternal: true })
    const list = [marked, forced, german]
    expect(selectSubtitle(list, wish('de', 'smart'), jpn)).toBe(german)
    expect(selectSubtitle(list, wish('de', 'smart'), ger)).toBe(marked)
  })

  it('recomputes Smart dialogue when the chosen audio differs from the server audio', () => {
    const profileLanguages = readLanguages(
      {
        Id: 'a',
        Configuration: {
          SubtitleMode: 'Smart',
          AudioLanguagePreference: 'de',
          SubtitleLanguagePreference: 'ger',
        },
      },
      'a',
    )
    const settings = { ...wish('', 'auto'), profileLanguages }
    expect(selectSubtitle(animeSubs, settings, jpn, signs.Index, ger)).toBe(german)
    expect(selectSubtitle(animeSubs, settings, ger, -1, ger)).toBeUndefined()
    expect(selectSubtitle(animeSubs, settings, ger, german.Index, jpn)).toBe(signs)
    expect(selectSubtitle(animeSubs, settings, jpn, -1)).toBeUndefined()
  })

  it('matches ISO 639-1, 639-2/B and /T as one language', () => {
    expect(selectAudio([jpn, ger], 'de', jpn.Index)).toBe(ger)
    const deu = audio('deu')
    expect(selectAudio([jpn, deu], 'ger', jpn.Index)).toBe(deu)
    expect(selectSubtitle(animeSubs, wish('deu', 'always'), jpn)).toBe(german)
  })

  it('takes the account language, else the server, else the file default', () => {
    expect(selectAudio([jpn, ger], '', ger.Index)).toBe(ger)
    expect(selectAudio([jpn, ger], 'fr', ger.Index)).toBe(ger)
    expect(selectAudio([jpn, ger], 'any', ger.Index)).toBe(jpn)
    expect(selectAudio([jpn, ger], '', undefined)).toBe(jpn)
    expect(selectAudio([], 'de', 1)).toBeUndefined()
  })

  it('uses original only where the server flags it, else the file default', () => {
    expect(selectAudio([jpn, ger], 'original', ger.Index)).toBe(jpn)
    const dubbed = audio('ger', { IsDefault: true, IsOriginal: false })
    const original = audio('eng', { IsOriginal: true })
    expect(selectAudio([dubbed, original], 'original', dubbed.Index)).toBe(original)
  })

  it('prefers the main track over commentary, then the default flag, then more channels', () => {
    const commentary = audio('ger', { IsDefault: true, Title: 'Commentary', Channels: 2 })
    const stereo = audio('ger', { Channels: 2 })
    const surround = audio('ger', { Channels: 6 })
    expect(selectAudio([commentary, stereo, surround], 'de', commentary.Index)).toBe(surround)
  })

  it('smart shows full subtitles unless the audio is in the subtitle language', () => {
    expect(selectSubtitle(animeSubs, wish('de', 'smart'), jpn)).toBe(german)
    expect(selectSubtitle(animeSubs, wish('de', 'smart'), ger)).toBe(signs)
    expect(selectSubtitle(animeSubs, wish('any', 'smart'), jpn)).toBeUndefined()
  })

  it('forced takes the subtitle language, then the audio language, then unknown', () => {
    const englishSigns = sub('eng', { IsForced: true })
    const unknownSigns = sub('und', { IsForced: true })
    const spanish = sub('spa')
    const tracks = [englishSigns, unknownSigns, spanish]
    expect(selectSubtitle(tracks, wish('de', 'forced'), audio('eng'))).toBe(englishSigns)
    expect(selectSubtitle(tracks, wish('de', 'forced'), jpn)).toBe(unknownSigns)
    const wrong = [sub('chi', { IsForced: true }), sub('spa', { IsForced: true })]
    expect(selectSubtitle(wrong, wish('en', 'forced'), audio('eng'))).toBeUndefined()
  })

  it('treats signs titles as forced and full tracks as full', () => {
    const titled = sub('eng', { IsDefault: true, Title: 'Signs & Songs' })
    const full = sub('eng', { Title: 'Full Subtitles + Songs' })
    expect(selectSubtitle([titled, full], wish('en', 'always'), jpn)).toBe(full)
    expect(selectSubtitle([titled, full], wish('en', 'forced'), jpn)).toBe(titled)
  })

  it('always shows the wished or an unknown language, external files and non-SDH first', () => {
    expect(selectSubtitle(animeSubs, wish('en', 'always'), ger)).toBe(english)
    expect(selectSubtitle([english], wish('de', 'always'), jpn)).toBeUndefined()
    const untagged = sub(null)
    expect(selectSubtitle([english, untagged], wish('de', 'always'), jpn)).toBe(untagged)
    const file = sub('ger', { IsExternal: true })
    expect(selectSubtitle([...animeSubs, file], wish('de', 'always'), jpn)).toBe(file)
    const sdh = sub('ger', { IsHearingImpaired: true })
    const plain = sub('ger')
    expect(selectSubtitle([sdh, plain], wish('de', 'always'), jpn)).toBe(plain)
  })

  it('default takes flagged tracks, default before forced', () => {
    const forced = sub('eng', { IsForced: true })
    const marked = sub('eng', { IsDefault: true })
    expect(selectSubtitle([forced, sub('eng'), marked], wish('any', 'default'), audio('eng'))).toBe(marked)
    expect(selectSubtitle([sub('eng'), sub('spa')], wish('en', 'default'), audio('eng'))).toBeUndefined()
  })

  it('auto keeps the server choice, an explicit account language replaces another language', () => {
    expect(selectSubtitle(animeSubs, wish('', 'auto'), jpn, english.Index)).toBe(english)
    expect(selectSubtitle(animeSubs, wish('de', 'auto'), jpn, english.Index)).toBe(german)
    expect(selectSubtitle(animeSubs, wish('de', 'auto'), jpn, -1)).toBeUndefined()
    expect(selectSubtitle(animeSubs, wish('de', 'auto'), jpn)).toBeUndefined()
  })

  it('off never shows subtitles', () => {
    expect(selectSubtitle(animeSubs, wish('de', 'off'), jpn, german.Index)).toBeUndefined()
  })
})
