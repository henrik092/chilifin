import { useEffect, useRef } from 'react'
import { getSessionApi } from '@jellyfin/sdk/lib/utils/api/session-api'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import type { Context } from './contracts'

export const sameUserId = (a?: string | null, b?: string) =>
  !!a && a.replaceAll('-', '').toLowerCase() === b?.replaceAll('-', '').toLowerCase()

export function Receiver({ ctx }: { ctx: Context }) {
  const {
    session: { api, userId },
    play,
  } = ctx
  const ref = useRef(ctx)
  ref.current = ctx
  useEffect(() => {
    let generation = 0
    const abort = new AbortController()
    const register = () =>
      void getSessionApi(api)
        .postFullCapabilities(
          {
            clientCapabilitiesDto: {
              SupportsMediaControl: true,
              PlayableMediaTypes: ['Audio', 'Video'],
              SupportedCommands: [],
            },
          },
          { signal: abort.signal },
        )
        .catch(() => {})
    register()
    window.addEventListener('online', register)
    const unsubscribe = api.subscribe(['Play', 'Playstate'], (message) => {
      const data = message.Data
      if (!data || !sameUserId(data.ControllingUserId, userId)) return
      if (message.MessageType === 'Playstate') {
        if (message.Data?.Command === 'Stop') generation++
        window.dispatchEvent(
          new CustomEvent('chili-command', {
            detail: { command: message.Data?.Command, seconds: (message.Data?.SeekPositionTicks ?? 0) / 1e7 },
          }),
        )
      } else if (message.MessageType === 'Play') {
        const request = message.Data
        const itemId = request?.ItemIds?.[request.StartIndex ?? 0]
        if (!itemId || request?.PlayCommand !== 'PlayNow') return
        const id = ++generation
        void getLibraryApi(api)
          .getItem({ itemId, userId }, { signal: abort.signal })
          .then(({ data: item }) => {
            if (id === generation && !abort.signal.aborted)
              play({
                item,
                seconds: (request.StartPositionTicks ?? 0) / 1e7,
                sourceId: request.MediaSourceId ?? undefined,
              })
          })
          .catch(() => {
            if (id === generation && !abort.signal.aborted)
              ref.current.notify(ref.current.t('Remote start failed', 'Fernstart fehlgeschlagen'))
          })
      }
    })
    return () => {
      abort.abort()
      unsubscribe()
      window.removeEventListener('online', register)
    }
  }, [api, userId, play])
  return null
}
