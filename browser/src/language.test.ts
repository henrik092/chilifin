import { execFileSync } from 'node:child_process'
import { expect, it } from 'vitest'
import tags from '../../i18n/languages.json'
import { dictionary, initialLanguage, languages, systemLanguage, translator } from './language'

it('matches region and script variants and falls back to English', () => {
  for (const tag of tags) {
    expect(systemLanguage(tag)).toBe(tag)
    expect(initialLanguage(tag, 'eo', false)).toEqual({ language: tag, firstRun: false })
  }
  expect(systemLanguage('de-AT')).toBe('de')
  expect(systemLanguage('pt-PT')).toBe('pt')
  expect(systemLanguage('pt-Latn-BR')).toBe('pt-BR')
  expect(systemLanguage('zh-Hant-HK')).toBe('zh-TW')
  expect(systemLanguage('zh-SG')).toBe('zh-CN')
  expect(systemLanguage('no')).toBe('nb-NO')
  expect(systemLanguage('eo')).toBe('en')
  expect(systemLanguage('???')).toBe('en')
})

it('asks before server setup only on a fresh install and validates the stored tag', () => {
  expect(initialLanguage(null, 'fr-CA', false)).toEqual({ language: 'fr', firstRun: true })
  expect(initialLanguage('pt-BR', 'de', false)).toEqual({ language: 'pt-BR', firstRun: false })
  expect(initialLanguage(null, 'it', true)).toEqual({ language: 'it', firstRun: false })
  expect(initialLanguage({}, 'de', true)).toEqual({ language: 'de', firstRun: false })
  expect(initialLanguage('unsupported', 'nl', false)).toEqual({ language: 'nl', firstRun: true })
})

it('offers native names and a local dictionary for every additional TV language', async () => {
  expect(languages.map(({ tag }) => tag).sort()).toEqual([...tags].sort())
  expect(languages).toContainEqual({ tag: 'fr', name: 'Français' })
  const keys: string[] = JSON.parse(
    execFileSync(process.execPath, ['tools/language-keys.mjs'], { encoding: 'utf8' }),
  )
  for (const tag of tags) {
    if (tag === 'en' || tag === 'de') continue
    const texts = await dictionary(tag)
    expect(texts, tag).toBeDefined()
    if (tag !== 'en-GB')
      expect(
        keys.filter((key) => !texts?.[key]),
        tag,
      ).toEqual([])
  }
  expect((await dictionary('fr'))?.Username).toBeTruthy()
})

it('uses English for missing strings and inserts values once, in translation order', () => {
  const t = translator('fr', { 'a {0} b {1}': 'b {1} a {0}' })
  expect(t('a {0} b {1}', 'de', 'x', '{0}')).toBe('b {0} a x')
  expect(t('Hello {0}', 'Hallo {0}', 'Ada')).toBe('Hello Ada')
  expect(t('constructor', 'de')).toBe('constructor')
  expect(translator('de')('Hello {0}', 'Hallo {0}', 'Ada')).toBe('Hallo Ada')
})
