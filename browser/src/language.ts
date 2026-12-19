import type { Context } from './contracts'
import tags from '../../i18n/languages.json'

/** Match the browser's locale without dropping a supported region or Chinese script. */
export function systemLanguage(tag: string): string {
  try {
    const locale = new Intl.Locale(tag)
    if (tags.includes(locale.baseName)) return locale.baseName
    if (locale.language === 'zh') return locale.maximize().script === 'Hant' ? 'zh-TW' : 'zh-CN'
    if (locale.language === 'nb' || locale.language === 'no') return 'nb-NO'
    const regional = locale.language + '-' + locale.region
    if (tags.includes(regional)) return regional
    if (tags.includes(locale.language)) return locale.language
  } catch {
    // Invalid browser locale.
  }
  return 'en'
}

function nativeName(tag: string) {
  // Not every browser has Kabyle display names.
  if (tag === 'kab') return 'Taqbaylit'
  const name = new Intl.DisplayNames(tag, { type: 'language' }).of(tag) || tag
  return name[0].toLocaleUpperCase(tag) + name.slice(1)
}

export const languages = tags
  .map((tag) => ({ tag, name: nativeName(tag) }))
  .sort((a, b) => a.name.localeCompare(b.name, 'en'))

export function initialLanguage(stored: unknown, system: string, existing: boolean) {
  const saved = typeof stored === 'string' && tags.includes(stored) ? stored : undefined
  return { language: saved ?? systemLanguage(system), firstRun: !saved && !existing }
}

type Dictionary = Record<string, string>
// Each dictionary is a separate build asset included in the offline shell. Keep the
// promise stable across React retries. A stale tab can still open in English.
const files = import.meta.glob<Dictionary>(['../../i18n/*.json', '!../../i18n/languages.json'], {
  import: 'default',
})
const loaded = new Map<string, Promise<Dictionary>>()
export function dictionary(tag: string) {
  const load = files['../../i18n/' + tag + '.json']
  if (!load) return
  let pending = loaded.get(tag)
  if (!pending) {
    pending = load().catch(() => ({}))
    loaded.set(tag, pending)
  }
  return pending
}

export function translator(tag: string, texts?: Dictionary): Context['t'] {
  return (en, de, ...values) => {
    const template = tag === 'de' ? de : texts && Object.hasOwn(texts, en) ? texts[en] : en
    if (!values.length) return template
    return template.replace(/\{(\d+)\}/g, (key, index) => String(values[index] ?? key))
  }
}
