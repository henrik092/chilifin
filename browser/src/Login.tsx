import { useCallback, useEffect, useRef, useState } from 'react'
import axios from 'axios'
import type { Api } from '@jellyfin/sdk'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import { getAuthenticationApi } from '@jellyfin/sdk/lib/utils/api/authentication-api'
import {
  accounts,
  accountsProblem,
  beginSignIn,
  client,
  discard,
  open,
  pinRequired,
  problem,
  removeAccount,
  setAsideAddresses,
  signIn,
  unlock,
  type Account,
  type AccountProblem,
} from './session'
import type { Context } from './contracts'
import { ArrowRight, Trash2, UserRound } from 'lucide-react'
import { ProtectedSignIn, type PendingSignIn } from './ProtectedSignIn'
import { LanguagePicker } from './LanguagePicker'
import { accountText } from './accountText'

/** A 5xx answer or no answer at all: worth asking again while Quick Connect waits. */
const transient = (error: unknown) =>
  axios.isAxiosError(error) && (!error.response || error.response.status >= 500)

export function Login({
  enter,
  t,
  expired,
  language,
  setLanguage,
}: {
  /** Called with an account that is saved and active already. */
  enter: (a: Account) => void
  t: Context['t']
  expired: boolean
  language: string
  setLanguage: (tag: string) => void
}) {
  const [saved, setSaved] = useState(accounts)
  const [server, setServer] = useState(() => saved.at(-1)?.server ?? '')
  const [busy, setBusy] = useState(false)
  type LoginProblem = 'expired' | 'insecure' | 'https' | 'login' | 'quick' | 'remove' | 'open' | 'pin'
  const [failure, setFailure] = useState<{ reason: LoginProblem; account?: AccountProblem } | null>(
    expired ? { reason: 'expired' } : null,
  )
  const [code, setCode] = useState('')
  const [locked, select] = useState<Account>()
  const [managing, manage] = useState(false)
  const [removing, confirmRemoval] = useState<Account>()
  // A sign-in of an account saved with a PIN here waits for that PIN; only kept in memory.
  const [pending, setPending] = useState<PendingSignIn>()
  const waiting = useRef<PendingSignIn>(undefined)
  const ask = useCallback((next: PendingSignIn | undefined) => {
    waiting.current = next
    setPending(next)
  }, [])
  const controller = useRef<AbortController | null>(null)
  useEffect(
    () => () => {
      controller.current?.abort()
      // Leaving the screen without the PIN ends the server session of the waiting sign-in.
      if (waiting.current) discard(waiting.current.api, waiting.current.result)
    },
    [],
  )
  const reload = useCallback(() => setSaved(accounts()), [])
  useEffect(() => {
    // Another tab may add, remove or protect accounts while this one shows the picker.
    function storage(e: StorageEvent) {
      if (e.key === null || e.key === 'chili.accounts') reload()
    }
    window.addEventListener('storage', storage)
    return () => window.removeEventListener('storage', storage)
  }, [reload])
  function explain(p: AccountProblem | undefined, reason: LoginProblem) {
    switch (p) {
      case 'locked':
        return t(
          'This account is saved with a PIN in this browser. Open it with its PIN, or remove it first to sign in again.',
          'Dieses Konto ist in diesem Browser mit PIN gespeichert. Öffne es mit der PIN oder entferne es zuerst, um dich neu anzumelden.',
        )
      case 'changed':
        return t(
          'This account was changed in another tab. Check the list and try again.',
          'Dieses Konto wurde in einem anderen Tab geändert. Prüfe die Liste und versuche es erneut.',
        )
      case 'storage':
        return t(
          'Could not save in this browser. Nothing was changed.',
          'Speichern in diesem Browser fehlgeschlagen. Es wurde nichts geändert.',
        )
      case 'incomplete':
        return t(
          'The server sent an incomplete or inconsistent sign-in. Check the address.',
          'Der Server hat eine unvollständige oder widersprüchliche Anmeldung geschickt. Prüfe die Adresse.',
        )
      case 'pin':
        return t('Incorrect PIN', 'Falsche PIN')
    }
    switch (reason) {
      case 'expired':
        return t('Session expired. Sign in again.', 'Sitzung abgelaufen. Bitte erneut anmelden.')
      case 'insecure':
        return t('Open ChiliFin on localhost or HTTPS.', 'Öffne ChiliFin auf localhost oder über HTTPS.')
      case 'https':
        return t(
          'Use an HTTPS address for Jellyfin on this page.',
          'Verwende auf dieser Seite eine HTTPS-Adresse für Jellyfin.',
        )
      case 'login':
        return t(
          'Could not sign in. Check the address, connection and credentials.',
          'Anmeldung fehlgeschlagen. Prüfe Adresse, Verbindung und Zugangsdaten.',
        )
      case 'quick':
        return t(
          'Quick Connect is unavailable or expired.',
          'Quick Connect ist nicht verfügbar oder abgelaufen.',
        )
      case 'remove':
        return t('Could not remove the account.', 'Konto konnte nicht entfernt werden.')
      case 'open':
        return t('Could not open the account.', 'Konto konnte nicht geöffnet werden.')
      case 'pin':
        return t('Incorrect PIN', 'Falsche PIN')
    }
  }
  const error = failure && explain(failure.account, failure.reason)
  /** Saves a confirmed sign-in, or first asks for the PIN of an account saved with one here. */
  async function finish(api: Api, result: AuthenticationResult, attempt: number) {
    if (pinRequired(api, result)) ask({ api, result, attempt })
    else enter(await signIn(api, result, attempt))
  }
  async function login(form?: FormData) {
    const abort = new AbortController()
    controller.current = abort
    setFailure(null)
    setBusy(true)
    try {
      if (!window.isSecureContext) {
        setFailure({ reason: 'insecure' })
        return
      }
      if (location.protocol === 'https:' && new URL(server).protocol === 'http:') {
        setFailure({ reason: 'https' })
        return
      }
      const attempt = beginSignIn()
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
        if (abort.signal.aborted) discard(api, result.data)
        else await finish(api, result.data, attempt)
      } else {
        const { data } = await auth.initiateQuickConnect(options)
        if (!data.Code || !data.Secret) throw Error()
        setCode(data.Code)
        for (let n = 0; n < 60; n++) {
          await new Promise((resolve) => setTimeout(resolve, 3000))
          if (abort.signal.aborted) return
          let authenticated
          try {
            authenticated = (await auth.getQuickConnectState({ secret: data.Secret }, options)).data
              .Authenticated
          } catch (e) {
            // Only a missing answer is worth asking again; an unknown or expired code is final.
            if (transient(e) && !abort.signal.aborted) continue
            throw e
          }
          if (authenticated) {
            const result = await auth.authenticateWithQuickConnect(
              { quickConnectDto: { Secret: data.Secret } },
              options,
            )
            if (abort.signal.aborted) discard(api, result.data)
            else await finish(api, result.data, attempt)
            return
          }
        }
        throw Error()
      }
    } catch (e) {
      if (!abort.signal.aborted) {
        reload()
        setFailure({ reason: form ? 'login' : 'quick', account: problem(e) })
      }
    } finally {
      if (!abort.signal.aborted) {
        setBusy(false)
        setCode('')
      }
    }
  }
  async function remove(a: Account) {
    setBusy(true)
    setFailure(null)
    try {
      await removeAccount(a)
      if (locked && locked.key === a.key) select(undefined)
    } catch (e) {
      setFailure({ reason: 'remove', account: problem(e) })
    } finally {
      confirmRemoval(undefined)
      if (accounts().length === 0) manage(false)
      reload()
      setBusy(false)
    }
  }
  return (
    <div className="entrance">
      <section className="login">
        <header>
          <img src="/icon.svg" alt="" width="50" />
          ChiliFin
          <LanguagePicker language={language} select={setLanguage} t={t} />
        </header>
        {accountsProblem() && (
          <p role="note">
            {t(
              'Some saved accounts could not be read and were set aside. Sign in again.',
              'Einige gespeicherte Konten waren nicht lesbar und wurden beiseitegelegt. Bitte neu anmelden.',
            )}
            {setAsideAddresses().map((a) => (
              <span key={a.server}>
                <br />
                {t(...accountText.setAside(a.name, a.server))}
              </span>
            ))}
          </p>
        )}
        {saved.length > 0 && (
          <div className="saved">
            {saved.map((a) =>
              removing?.key === a.key ? (
                <div key={a.key} className="actions" role="group" aria-label={a.name}>
                  <span>
                    {t('Remove {0} from this browser?', 'Aus diesem Browser entfernen: {0}?', a.name)}
                  </span>
                  <button className="primary" disabled={busy} onClick={() => void remove(a)}>
                    {t('Remove', 'Entfernen')}
                  </button>
                  <button disabled={busy} onClick={() => confirmRemoval(undefined)}>
                    {t('Keep', 'Behalten')}
                  </button>
                </div>
              ) : (
                <button
                  key={a.key}
                  disabled={busy || !!pending}
                  onClick={() => {
                    setFailure(null)
                    if (managing) {
                      confirmRemoval(a)
                      return
                    }
                    if (a.lock) {
                      select(a)
                      return
                    }
                    try {
                      enter(open(a))
                    } catch (e) {
                      reload()
                      setFailure({ reason: 'open', account: problem(e) })
                    }
                  }}
                >
                  {managing ? <Trash2 /> : <UserRound />}
                  {a.name}
                  <small>{a.server}</small>
                  {!managing && <ArrowRight />}
                </button>
              ),
            )}
          </div>
        )}
        {saved.length > 0 && (
          <button
            type="button"
            disabled={busy || !!pending}
            aria-pressed={managing}
            onClick={() => {
              manage(!managing)
              confirmRemoval(undefined)
              select(undefined)
              setFailure(null)
            }}
          >
            {managing ? t('Done', 'Fertig') : t('Remove saved accounts…', 'Gespeicherte Konten entfernen…')}
          </button>
        )}
        {pending ? (
          <ProtectedSignIn
            key={pending.attempt}
            pending={pending}
            t={t}
            enter={(a) => {
              ask(undefined)
              enter(a)
            }}
            cancel={() => {
              discard(pending.api, pending.result)
              ask(undefined)
            }}
            failed={(p) => {
              // The server session was ended already.
              ask(undefined)
              reload()
              setFailure({ reason: 'login', account: p })
            }}
          />
        ) : locked ? (
          <form
            onSubmit={async (e) => {
              e.preventDefault()
              const form = new FormData(e.currentTarget)
              setBusy(true)
              try {
                enter(await unlock(locked, String(form.get('pin'))))
              } catch (e) {
                const p = problem(e)
                if (p !== 'pin') {
                  select(undefined)
                  reload()
                }
                setFailure({ reason: 'pin', account: p })
              } finally {
                setBusy(false)
              }
            }}
          >
            <label>
              {locked.name} · {t('PIN', 'PIN')}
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
                setFailure(null)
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
                {t('Jellyfin Server', 'Jellyfin Server')}
                <input
                  type="url"
                  dir="ltr"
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
                    {t('Quick Connect', 'Quick Connect')}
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
