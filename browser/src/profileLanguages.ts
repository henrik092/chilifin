import { getUserApi } from '@jellyfin/sdk/lib/utils/api/user-api'
import type { UserDto } from '@jellyfin/sdk/lib/generated-client/models'
import { useEffect, useState } from 'react'
import type { Session } from './contracts'

export type ProfileLanguages = Readonly<{ audio?: string; subtitle?: string; smartSubtitles?: boolean }>

export function profileLanguages(user: UserDto, userId: string): ProfileLanguages | undefined {
  if (!userId || user?.Id !== userId) return undefined
  const config = user.Configuration
  const valid = (value: unknown) =>
    typeof value === 'string' && value.trim() && value.length <= 64 ? value.trim() : undefined
  return {
    audio: valid(config?.AudioLanguagePreference),
    subtitle: valid(config?.SubtitleLanguagePreference),
    smartSubtitles: config?.SubtitleMode === 'Smart',
  }
}

/** Read the user's Jellyfin defaults without copying them into the editable ChiliFin preferences. */
export function useProfileLanguages(session: Session) {
  const [profile, update] = useState<{ session: Session; languages: ProfileLanguages }>()
  useEffect(() => {
    const controller = new AbortController()
    let last = 0
    let reading = false
    async function read() {
      if (reading || !navigator.onLine || document.hidden || Date.now() - last < 60_000) return
      reading = true
      try {
        const { data } = await getUserApi(session.api).getCurrentUser({ signal: controller.signal })
        const languages = profileLanguages(data, session.userId)
        if (!controller.signal.aborted && languages) {
          last = Date.now()
          update({ session, languages })
        }
      } catch {
        // PlaybackInfo still provides the server's own track choices.
      } finally {
        reading = false
      }
    }
    void read()
    window.addEventListener('online', read)
    document.addEventListener('visibilitychange', read)
    return () => {
      controller.abort()
      window.removeEventListener('online', read)
      document.removeEventListener('visibilitychange', read)
    }
  }, [session])
  return profile?.session === session ? profile.languages : undefined
}
