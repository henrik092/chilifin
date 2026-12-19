import { useState } from 'react'
import type { Context } from './contracts'
import { isProtected, otherProtectedAddresses, problem, protect } from './session'
import { accountText as text } from './accountText'

/**
 * The local PIN of the signed-in account. When the account is also saved with the PIN through
 * another address of the same server, changing or removing the PIN asks for the current PIN to
 * keep that sign-in; without it the user is warned first that the sign-in is removed (see
 * `protect` in session.ts).
 */
export function PinSettings({ ctx }: { ctx: Context }) {
  const { t, session, notify } = ctx
  const [pinOn, setPinOn] = useState(() => isProtected(session))
  const [others, setOthers] = useState(() => otherProtectedAddresses(session))
  const [pinRemoval, confirmPinRemoval] = useState(false)
  const [current, setCurrent] = useState('')
  // A change that would remove the other addresses, waiting for the user to confirm the warning.
  const [pending, confirmPending] = useState<{ pin: string; done?: () => void }>()
  function refresh() {
    setPinOn(isProtected(session))
    setOthers(otherProtectedAddresses(session))
  }
  async function savePin(pin: string, done?: () => void) {
    // The current PIN is only needed (and only checked) when other addresses are protected too.
    // A second tab may have added another address since the warning was shown.
    const addresses = otherProtectedAddresses(session)
    if (JSON.stringify(addresses) !== JSON.stringify(others)) {
      confirmPending(undefined)
      refresh()
      notify(
        t(
          'The saved addresses changed. Check them and try again.',
          'Die gespeicherten Adressen haben sich geändert. Prüfe sie und versuche es erneut.',
        ),
      )
      return
    }
    const known = others.length && current ? current : undefined
    if (others.length && !known && !pending) {
      notify('')
      confirmPending({ pin, done })
      return
    }
    confirmPending(undefined)
    confirmPinRemoval(false)
    try {
      await protect(session, pin, known)
      setCurrent('')
      refresh()
      notify(pin ? t('Saved', 'Gespeichert') : t('PIN removed', 'PIN entfernt'))
      done?.()
    } catch (e) {
      refresh()
      const p = problem(e)
      notify(
        p === 'changed'
          ? t(
              'The account was changed in another tab. Nothing was saved.',
              'Das Konto wurde in einem anderen Tab geändert. Es wurde nichts gespeichert.',
            )
          : p === 'pin-format'
            ? t('A PIN has 4–12 digits', 'Eine PIN hat 4–12 Ziffern')
            : p === 'pin'
              ? t(...text.currentPinWrong)
              : t('Could not save PIN', 'PIN konnte nicht gespeichert werden'),
      )
    }
  }
  return (
    <details>
      <summary>{t('Local PIN', 'Lokale PIN')}</summary>
      <p>
        {pinOn
          ? t(
              'This sign-in is protected with a PIN. Enter a new PIN to change it. Downloads stay readable on this device.',
              'Diese Anmeldung ist mit einer PIN geschützt. Gib eine neue PIN ein, um sie zu ändern. Downloads bleiben auf diesem Gerät lesbar.',
            )
          : t(
              'Protect the saved sign-in with 4–12 digits. Downloads stay readable on this device.',
              'Gespeicherte Anmeldung mit 4–12 Ziffern schützen. Downloads bleiben auf diesem Gerät lesbar.',
            )}
      </p>
      {others.length > 0 && (
        <>
          <p role="note">{t(...text.otherAddresses(others))}</p>
          <div className="actions">
            <input
              autoComplete="current-password"
              type="password"
              name="current-pin"
              aria-label={t(...text.currentPin)}
              inputMode="numeric"
              placeholder={t(...text.currentPin)}
              value={current}
              onChange={(e) => {
                setCurrent(e.target.value)
                confirmPending(undefined)
              }}
            />
          </div>
        </>
      )}
      {pending ? (
        <div className="actions" role="alert">
          <span>{t(...text.removesOtherAddresses(others, !pending.pin))}</span>
          <button onClick={() => void savePin(pending.pin, pending.done)}>
            {t(...text.removeAndContinue)}
          </button>
          <button onClick={() => confirmPending(undefined)}>{t(...text.back)}</button>
        </div>
      ) : (
        <>
          <form
            className="actions"
            onSubmit={async (e) => {
              e.preventDefault()
              const form = e.currentTarget
              const values = new FormData(form)
              if (values.get('pin') !== values.get('repeat')) {
                notify(t('PINs do not match', 'PINs stimmen nicht überein'))
                return
              }
              confirmPinRemoval(false)
              await savePin(String(values.get('pin')), () => form.reset())
            }}
          >
            <input
              autoComplete="new-password"
              type="password"
              name="pin"
              aria-label={t('PIN', 'PIN')}
              inputMode="numeric"
              pattern="[0-9]{4,12}"
              placeholder={t('PIN', 'PIN')}
              required
            />
            <input
              autoComplete="new-password"
              type="password"
              name="repeat"
              aria-label={t('Repeat PIN', 'PIN wiederholen')}
              inputMode="numeric"
              placeholder={t('Repeat PIN', 'PIN wiederholen')}
              required
            />
            <button>{t('Save PIN', 'PIN speichern')}</button>
          </form>
          {pinOn && (
            <div className="actions">
              {pinRemoval ? (
                <>
                  <span>
                    {t(
                      'Remove the PIN? The sign-in is then saved without protection.',
                      'PIN entfernen? Die Anmeldung ist dann ungeschützt gespeichert.',
                    )}
                  </span>
                  <button onClick={() => void savePin('')}>{t('Remove PIN', 'PIN entfernen')}</button>
                  <button onClick={() => confirmPinRemoval(false)}>{t('Keep PIN', 'PIN behalten')}</button>
                </>
              ) : (
                <button onClick={() => confirmPinRemoval(true)}>{t('Remove PIN…', 'PIN entfernen…')}</button>
              )}
            </div>
          )}
        </>
      )}
    </details>
  )
}
