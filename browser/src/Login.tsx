import { useEffect, useRef, useState } from 'react'
import { getAuthenticationApi } from '@jellyfin/sdk/lib/utils/api/authentication-api'
import { account, accounts, client, unlock, type Account } from './session'
import type { Context } from './contracts'
import { ArrowRight, UserRound } from 'lucide-react'
export function Login({
  enter,
  t,
  expired,
  language,
  toggle,
}: {
  enter: (a: ReturnType<typeof account>) => void
  t: Context['t']
  expired: boolean
  language: string
  toggle: () => void
}) {
  const saved = accounts()
  const [server, setServer] = useState(saved.at(-1)?.server ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(
    expired ? t('Session expired. Sign in again.', 'Sitzung abgelaufen. Bitte erneut anmelden.') : '',
  )
  const [code, setCode] = useState('')
  const [locked, select] = useState<Account>()
  const controller = useRef<AbortController | null>(null)
  useEffect(() => () => controller.current?.abort(), [])
  async function login(form?: FormData) {
    const abort = new AbortController()
    controller.current = abort
    setError('')
    setBusy(true)
    try {
      if (!window.isSecureContext) {
        setError(t('Open ChiliFin on localhost or HTTPS.', 'Öffne ChiliFin auf localhost oder über HTTPS.'))
        return
      }
      if (location.protocol === 'https:' && new URL(server).protocol === 'http:') {
        setError(
          t(
            'Use an HTTPS address for Jellyfin on this page.',
            'Verwende auf dieser Seite eine HTTPS-Adresse für Jellyfin.',
          ),
        )
        return
      }
      const api = client(server)
      const auth = getAuthenticationApi(api)
      const options = { signal: abort.signal }
      if (form) {
        const result = await auth.authenticateUserByName(
          {
            authenticateUserByName: {
              Username: String(form.get('name')).trim(),
              Pw: String(form.get('password')),
            },
          },
          options,
        )
        if (!abort.signal.aborted) enter(account(api, result.data))
      } else {
        const { data } = await auth.initiateQuickConnect(options)
        if (!data.Code || !data.Secret) throw Error()
        setCode(data.Code)
        for (let n = 0; n < 60; n++) {
          await new Promise((resolve) => setTimeout(resolve, 3000))
          if (abort.signal.aborted) return
          if ((await auth.getQuickConnectState({ secret: data.Secret }, options)).data.Authenticated) {
            const result = await auth.authenticateWithQuickConnect(
              { quickConnectDto: { Secret: data.Secret } },
              options,
            )
            if (!abort.signal.aborted) enter(account(api, result.data))
            return
          }
        }
        throw Error()
      }
    } catch {
      if (!abort.signal.aborted)
        setError(
          form
            ? t(
                'Could not sign in. Check the address, connection and credentials.',
                'Anmeldung fehlgeschlagen. Prüfe Adresse, Verbindung und Zugangsdaten.',
              )
            : t(
                'Quick Connect is unavailable or expired.',
                'Quick Connect ist nicht verfügbar oder abgelaufen.',
              ),
        )
    } finally {
      if (!abort.signal.aborted) {
        setBusy(false)
        setCode('')
      }
    }
  }
  return (
    <div className="entrance">
      <section className="login">
        <header>
          <img src="/icon.svg" alt="" width="50" />
          ChiliFin<button onClick={toggle}>{language === 'de' ? 'EN' : 'DE'}</button>
        </header>
        {saved.length > 0 && (
          <div className="saved">
            {saved.map((a) => (
              <button
                key={a.key}
                disabled={busy}
                onClick={() => {
                  if (a.lock) {
                    select(a)
                    setError('')
                  } else enter(a)
                }}
              >
                <UserRound />
                {a.name}
                <small>{a.server}</small>
                <ArrowRight />
              </button>
            ))}
          </div>
        )}
        {locked ? (
          <form
            onSubmit={async (e) => {
              e.preventDefault()
              const form = new FormData(e.currentTarget)
              setBusy(true)
              try {
                enter(await unlock(locked, String(form.get('pin'))))
              } catch {
                setError(t('Incorrect PIN', 'Falsche PIN'))
              } finally {
                setBusy(false)
              }
            }}
          >
            <label>
              {locked.name} · PIN
              <input autoFocus type="password" autoComplete="off" name="pin" inputMode="numeric" required />
            </label>
            <button disabled={busy} className="primary">
              {t('Unlock', 'Entsperren')}
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => {
                select(undefined)
                setError('')
              }}
            >
              {t('Cancel', 'Abbrechen')}
            </button>
            {error && <p role="alert">{error}</p>}
          </form>
        ) : (
          <>
            <h1>{saved.length ? t('Add account', 'Konto hinzufügen') : t('Sign in', 'Anmelden')}</h1>
            <form
              onSubmit={(event) => {
                event.preventDefault()
                void login(new FormData(event.currentTarget))
              }}
            >
              <label>
                Jellyfin Server
                <input
                  type="url"
                  required
                  autoComplete="url"
                  placeholder="https://jellyfin.example.org"
                  value={server}
                  disabled={busy}
                  onChange={(e) => setServer(e.target.value)}
                />
              </label>
              {!code ? (
                <>
                  <label>
                    {t('Username', 'Benutzername')}
                    <input name="name" autoComplete="username" required disabled={busy} />
                  </label>
                  <label>
                    {t('Password', 'Passwort')}
                    <input name="password" type="password" autoComplete="current-password" disabled={busy} />
                  </label>
                  <button className="primary" disabled={busy}>
                    {t('Sign in', 'Anmelden')}
                    <ArrowRight />
                  </button>
                  <button type="button" disabled={busy || !server} onClick={() => void login()}>
                    Quick Connect
                  </button>
                </>
              ) : (
                <>
                  <p>
                    {t(
                      'Enter this code on a signed-in device',
                      'Gib diesen Code auf einem angemeldeten Gerät ein',
                    )}
                  </p>
                  <strong className="code">{code}</strong>
                  <button
                    type="button"
                    onClick={() => {
                      controller.current?.abort()
                      setCode('')
                      setBusy(false)
                    }}
                  >
                    {t('Cancel', 'Abbrechen')}
                  </button>
                </>
              )}
              {error && <p role="alert">{error}</p>}
              <small>
                {t(
                  'This browser remembers signed-in accounts. Only sign in on a trusted device.',
                  'Dieser Browser speichert angemeldete Konten. Melde dich nur auf einem vertrauten Gerät an.',
                )}
              </small>
            </form>
          </>
        )}
      </section>
    </div>
  )
}
