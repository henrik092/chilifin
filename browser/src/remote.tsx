import { useEffect, useRef, useState } from 'react'
import { getSessionApi } from '@jellyfin/sdk/lib/utils/api/session-api'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import type {
  GeneralCommandType,
  PlaystateCommand,
  SessionInfoDto,
} from '@jellyfin/sdk/lib/generated-client/models'
import {
  Cast,
  Pause,
  Play,
  Square,
  SkipBack,
  SkipForward,
  ArrowLeft,
  ArrowRight,
  ArrowDown,
  ArrowUp,
  Undo2,
} from 'lucide-react'
import type { Context, Item } from './contracts'

const same = (a?: string | null, b?: string) =>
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
      if (!data || !same(data.ControllingUserId, userId)) return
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
            if (!abort.signal.aborted)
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

function Devices({ ctx, item }: { ctx: Context; item?: Item }) {
  const {
    t,
    session: { api, userId },
  } = ctx
  const [targets, set] = useState<SessionInfoDto[]>([])
  const [error, fail] = useState(false)
  const [selected, select] = useState('')
  const [draft, seek] = useState<number>()
  const [sending, busy] = useState(false)
  const [ready, loaded] = useState(false)
  const [tick, refresh] = useState(0)
  const client = getSessionApi(api)
  useEffect(() => {
    const controller = new AbortController()
    let timer: number
    async function poll() {
      try {
        const response = await getSessionApi(api).getSessions(
          { controllableByUserId: userId, activeWithinSeconds: 300 },
          { signal: controller.signal },
        )
        if (controller.signal.aborted) return
        set(
          response.data.filter(
            (d) =>
              d.Id && d.SupportsRemoteControl && d.DeviceId !== api.deviceInfo.id && same(d.UserId, userId),
          ),
        )
        fail(false)
      } catch {
        fail(true)
        set([])
      } finally {
        if (!controller.signal.aborted) {
          loaded(true)
          timer = window.setTimeout(poll, 5000)
        }
      }
    }
    void poll()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [api, userId, tick])
  const target = targets.find((d) => d.Id === selected)
  const state = target?.PlayState
  const sessionId = target?.Id ?? ''
  async function send(action: () => Promise<unknown>) {
    if (!sessionId || sending) return
    busy(true)
    try {
      await action()
      ctx.notify(t('Command sent', 'Befehl gesendet'))
      refresh((n) => n + 1)
    } catch {
      ctx.notify(t('Device unavailable', 'Gerät nicht erreichbar'))
    } finally {
      busy(false)
    }
  }
  const transport = (command: PlaystateCommand, seekPositionTicks?: number) =>
    send(() =>
      client.sendPlaystateCommand({ sessionId, command, seekPositionTicks, controllingUserId: userId }),
    )
  const navigate = (command: GeneralCommandType) =>
    send(() => client.sendGeneralCommand({ sessionId, command }))
  return (
    <div className="remote-devices">
      <p className="muted">
        {t(
          'Open Jellyfin or ChiliFin on the other device with this account.',
          'Öffne Jellyfin oder ChiliFin mit diesem Konto auf dem anderen Gerät.',
        )}
      </p>
      {!targets.length ? (
        <p role="status">
          {error
            ? t('Connection failed', 'Verbindung fehlgeschlagen')
            : ready
              ? t('No controllable device found', 'Kein steuerbares Gerät gefunden')
              : t('Searching…', 'Suche…')}
        </p>
      ) : (
        <select
          aria-label={t('Device', 'Gerät')}
          value={sessionId}
          onChange={(e) => {
            select(e.target.value)
            seek(undefined)
          }}
        >
          <option value="">{t('Choose device', 'Gerät auswählen')}</option>
          {targets.map((d) => (
            <option key={d.Id!} value={d.Id!}>
              {d.DeviceName} · {d.Client}
            </option>
          ))}
        </select>
      )}
      {target && (
        <fieldset disabled={sending}>
          {item && (
            <button
              className="primary"
              onClick={() =>
                void send(() =>
                  client.play({
                    sessionId,
                    itemIds: [item.Id!],
                    playCommand: 'PlayNow',
                    startPositionTicks: item.UserData?.PlaybackPositionTicks ?? 0,
                  }),
                )
              }
            >
              <Play />
              {t('Play on ', 'Abspielen auf ')}
              {target.DeviceName}
            </button>
          )}
          <h3>{target.NowPlayingItem?.Name}</h3>
          {state?.CanSeek && !!target.NowPlayingItem?.RunTimeTicks && (
            <input
              aria-label={t('Seek', 'Spulen')}
              type="range"
              min="0"
              max={target.NowPlayingItem.RunTimeTicks}
              step={1e7}
              value={draft ?? state.PositionTicks ?? 0}
              onChange={(e) => seek(Number(e.target.value))}
              onPointerUp={(e) => {
                void transport('Seek', Number(e.currentTarget.value))
                seek(undefined)
              }}
              onPointerCancel={() => seek(undefined)}
              onKeyUp={(e) => {
                if (draft !== undefined) {
                  void transport('Seek', Number(e.currentTarget.value))
                  seek(undefined)
                }
              }}
            />
          )}
          <div className="actions">
            {(
              [
                ['PreviousTrack', SkipBack, t('Previous', 'Zurück')],
                [
                  state?.IsPaused ? 'Unpause' : 'Pause',
                  state?.IsPaused ? Play : Pause,
                  state?.IsPaused ? t('Play', 'Abspielen') : 'Pause',
                ],
                ['Stop', Square, t('Stop', 'Stopp')],
                ['NextTrack', SkipForward, t('Next', 'Weiter')],
              ] as const
            ).map(([cmd, Icon, label]) => (
              <button key={cmd} aria-label={label} onClick={() => void transport(cmd)}>
                <Icon />
              </button>
            ))}
          </div>
          <div className="actions">
            {(
              [
                ['MoveLeft', ArrowLeft, t('Left', 'Links')],
                ['MoveUp', ArrowUp, t('Up', 'Hoch')],
                ['MoveDown', ArrowDown, t('Down', 'Runter')],
                ['MoveRight', ArrowRight, t('Right', 'Rechts')],
                ['Back', Undo2, t('Back', 'Zurück')],
              ] as const
            ).map(
              ([cmd, Icon, label]) =>
                target.SupportedCommands?.includes(cmd) && (
                  <button key={cmd} aria-label={label} onClick={() => void navigate(cmd)}>
                    <Icon />
                  </button>
                ),
            )}
            {target.SupportedCommands?.includes('Select') && (
              <button onClick={() => void navigate('Select')}>OK</button>
            )}
          </div>
        </fieldset>
      )}
    </div>
  )
}
export function Remote({ ctx }: { ctx: Context }) {
  return (
    <section>
      <h1>{ctx.t('Remote control', 'Fernsteuerung')}</h1>
      <Devices ctx={ctx} />
    </section>
  )
}
export function CastButton({ ctx, item }: { ctx: Context; item: Item }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [active, set] = useState(false)
  return (
    <>
      <button
        onClick={() => {
          set(true)
          dialog.current?.showModal()
        }}
      >
        <Cast />
        {ctx.t('Play on…', 'Abspielen auf…')}
      </button>
      <dialog ref={dialog} onClose={() => set(false)}>
        <h2>{item.Name}</h2>
        {active && <Devices ctx={ctx} item={item} />}
        <button onClick={() => dialog.current?.close()}>{ctx.t('Close', 'Schließen')}</button>
      </dialog>
    </>
  )
}
