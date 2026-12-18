import type { PlaybackPreferences, Settings } from './contracts'
import { languageKey, playerDefault, playerFields, validPlayerValue } from './generated/player.mjs'

const fields = playerFields() as (keyof PlaybackPreferences)[]

function fromWire(key: keyof PlaybackPreferences, text: string) {
  switch (key) {
    case 'back':
    case 'forward':
    case 'resumeBack':
    case 'minPause':
    case 'delay':
    case 'still':
    case 'intro':
      return Number(text)
    case 'autoplay':
      return text === 'true'
    case 'audio':
    case 'audioFallback':
    case 'subtitle':
      return languageKey(text)
    default:
      return text
  }
}

/** Before account sync, one local segment preference covered every type. Keep that legacy choice
 * as a fallback without treating it (or the defaults) as a user edit on this device. */
export function playbackPreferences(
  local: Partial<Settings>,
  overrides: Record<string, string>,
): PlaybackPreferences {
  const values = fields.map((key) => {
    const old =
      local[key] ?? (['outro', 'preview', 'commercial', 'recap'].includes(key) ? local.skip : undefined)
    const value = overrides[key] ?? old
    const text =
      value !== undefined && validPlayerValue(key, String(value)) ? String(value) : playerDefault(key)
    return [key, fromWire(key, text)]
  })
  return Object.fromEntries(values) as PlaybackPreferences
}

/** A volume change must never upload a cached setting from another device. */
export function playbackChanges(patch: Partial<Settings>): Record<string, string> {
  const changes: Record<string, string> = {}
  for (const key of fields) {
    const value = patch[key]
    if (value !== undefined && validPlayerValue(key, String(value))) changes[key] = String(value)
  }
  return changes
}
