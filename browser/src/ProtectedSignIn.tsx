import { useState } from 'react'
import type { Api } from '@jellyfin/sdk'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import type { Context } from './contracts'
import { problem, signIn, type Account, type AccountProblem } from './session'
import { accountText as text } from './accountText'

/** A confirmed server answer for an account that is saved with a PIN here; kept only in memory. */
export type PendingSignIn = { api: Api; result: AuthenticationResult; attempt: number }

/**
 * Asks for the PIN of an account that is saved with a PIN in this browser, also through another
 * address, and then saves the new sign-in sealed with it. A wrong PIN can be entered again; any
 * other refusal ends the server session and hands the problem to [failed]. [cancel] must discard
 * the answer.
 */
export function ProtectedSignIn({
  pending,
  t,
  enter,
  cancel,
  failed,
}: {
  pending: PendingSignIn
  t: Context['t']
  enter: (a: Account) => void
  cancel: () => void
  failed: (p: AccountProblem | undefined) => void
}) {
  const [busy, setBusy] = useState(false)
  const [wrong, setWrong] = useState(false)
  const name = pending.result.User?.Name ?? ''
  return (
    <form
      onSubmit={async (e) => {
        e.preventDefault()
        const pin = String(new FormData(e.currentTarget).get('pin'))
        setBusy(true)
        setWrong(false)
        try {
          enter(await signIn(pending.api, pending.result, pending.attempt, pin))
        } catch (error) {
          const p = problem(error)
          if (p === 'pin') setWrong(true)
          else failed(p)
        } finally {
          setBusy(false)
        }
      }}
    >
      <p>
        <strong>{t(...text.pinForSignIn(name))}</strong>
        <br />
        <small>{pending.api.basePath}</small>
      </p>
      <p>{t(...text.pinForSignInHint)}</p>
      <label>
        {t('PIN', 'PIN')}
        <input autoFocus type="password" autoComplete="off" name="pin" inputMode="numeric" required />
      </label>
      <button disabled={busy} className="primary">
        {t(...text.saveSignIn)}
      </button>
      <button type="button" disabled={busy} onClick={cancel}>
        {t('Cancel', 'Abbrechen')}
      </button>
      {wrong && <p role="alert">{t('Incorrect PIN', 'Falsche PIN')}</p>}
    </form>
  )
}
