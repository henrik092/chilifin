import { useEffect, useMemo, useState } from 'react'
import { getDisplayPreferenceApi } from '@jellyfin/sdk/lib/utils/api/display-preference-api'
import type { Session } from './contracts'
import { read } from './session'
// Wire names and colors from shared/.../theme/PlayerTheme.kt
export const colors = {
  TURQUOISE: ['2dd4bf', '04201c', '0d0f12', 'Turquoise', 'Türkis'],
  PURPLE: ['d2bcff', '280c4e', '15121c', 'Purple', 'Lila'],
  BLUE: ['aac7ff', '071e40', '111318', 'Blue', 'Blau'],
  GREEN: ['98d5a4', '072813', '101510', 'Green', 'Grün'],
  ORANGE: ['ffb657', '301800', '1c1715', 'Orange', 'Orange'],
  BOLD_BLUE: ['659fff', '001532', '0a1017', 'Bold blue', 'Kräftiges Blau'],
  OLED_BLACK: ['f9f4ff', '121212', '000000', 'OLED black', 'OLED-Schwarz'],
  RED: ['ff9289', '340904', '1a1110', 'Red', 'Rot'],
  BROWN: ['daa47b', '271507', '19120d', 'Brown', 'Braun'],
}
export type Color = keyof typeof colors
type Choice = { name: Color; pending?: number }
export function themeStore(session: Session, set: (c: Choice) => void) {
  const key = 'chili.theme.' + session.key
  const api = getDisplayPreferenceApi(session.api)
  const params = { displayPreferencesId: 'default', client: 'ChiliFin.Theme', userId: session.userId }
  const cached = () => read<Choice>(key, { name: 'TURQUOISE' })
  let last = 0
  let tail = Promise.resolve()
  // What this tab shows. Storage alone cannot tell: another tab may have written it first.
  let shown: string | undefined
  function save(choice: Choice) {
    const raw = JSON.stringify(choice)
    if (localStorage.getItem(key) !== raw) localStorage.setItem(key, raw)
    if (shown === raw) return
    shown = raw
    set(choice)
  }
  function sync() {
    tail = tail
      .then(async () => {
        const { data } = await api.getDisplayPreferences(params)
        const prefs = data.CustomPrefs ?? {}
        const remote = prefs.theme
        last = Number(prefs.changedAt) || 0
        const local = cached()
        if (local.pending && (!remote || local.pending >= last)) {
          await api.updateDisplayPreferences({
            ...params,
            displayPreferencesDto: {
              ...data,
              CustomPrefs: { ...prefs, theme: local.name, changedAt: String(local.pending) },
            },
          })
          const current = cached()
          if (current.pending === local.pending && current.name === local.name) save({ name: local.name })
        } else save({ name: remote && Object.hasOwn(colors, remote) ? (remote as Color) : local.name })
      })
      .catch(() => {})
    return tail
  }
  return {
    cached,
    sync,
    select: (name: Color) => {
      save({ name, pending: Math.max(last, Date.now()) })
      return sync()
    },
  }
}
export function useTheme(session: Session) {
  const [choice, set] = useState<Choice>()
  const store = useMemo(() => themeStore(session, set), [session])
  useEffect(() => {
    const refresh = () => {
      if (!document.hidden) void store.sync()
    }
    refresh()
    const timer = setInterval(refresh, 60000)
    document.addEventListener('visibilitychange', refresh)
    window.addEventListener('online', refresh)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', refresh)
      window.removeEventListener('online', refresh)
    }
  }, [store])
  const current = choice ?? store.cached()
  const [accent, on, bg] = colors[current.name] ?? colors.TURQUOISE
  return {
    ...current,
    select: store.select,
    style: { '--accent': '#' + accent, '--on-accent': '#' + on, '--bg': '#' + bg },
  }
}
