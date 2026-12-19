/**
 * English and German texts of the PIN and saved-address screens, as `[english, german, ...values]` for
 * `t(...)`. Kept apart so the account screens can be checked in one place.
 */
type Text = readonly [string, string, ...string[]]
const list = (addresses: string[]) => addresses.join(', ')

export const accountText = {
  currentPin: ['Current PIN', 'Aktuelle PIN'],
  currentPinWrong: [
    'The current PIN is incorrect. Nothing was changed.',
    'Die aktuelle PIN ist falsch. Es wurde nichts geändert.',
  ],
  otherAddresses: (addresses: string[]): Text => [
    'This account is also saved with the PIN through {0}. Enter the current PIN to keep that sign-in when you change or remove the PIN.',
    'Dieses Konto ist hier auch über {0} mit der PIN gespeichert. Gib die aktuelle PIN ein, damit diese Anmeldung beim Ändern oder Entfernen der PIN erhalten bleibt.',
    list(addresses),
  ],
  /** Shown before a PIN change without the current PIN removes the other addresses. */
  removesOtherAddresses: (addresses: string[], removingPin: boolean): Text =>
    removingPin
      ? [
          'Without the current PIN, the sign-in through {0} is removed from this browser, so the old PIN no longer opens it. Its downloads and progress stay on this device and show again once you sign in through that address.',
          'Ohne die aktuelle PIN wird die Anmeldung über {0} aus diesem Browser entfernt, damit die alte PIN sie nicht mehr öffnet. Ihre Downloads und ihr Fortschritt bleiben auf diesem Gerät und erscheinen wieder, sobald du dich über diese Adresse anmeldest.',
          list(addresses),
        ]
      : [
          'Without the current PIN, the sign-in through {0} is removed from this browser, so the old PIN no longer opens it. Its downloads and progress stay on this device and show again once you sign in through that address and confirm with the new PIN.',
          'Ohne die aktuelle PIN wird die Anmeldung über {0} aus diesem Browser entfernt, damit die alte PIN sie nicht mehr öffnet. Ihre Downloads und ihr Fortschritt bleiben auf diesem Gerät und erscheinen wieder, sobald du dich über diese Adresse anmeldest und mit der neuen PIN bestätigst.',
          list(addresses),
        ],
  removeAndContinue: ['Remove and continue', 'Entfernen und fortfahren'],
  back: ['Back', 'Zurück'],

  /** Signing in to an account that is saved with a PIN here, also through another address. */
  pinForSignIn: (name: string): Text => [
    '{0} is saved with a PIN in this browser',
    '{0} ist in diesem Browser mit PIN gespeichert',
    name,
  ],
  pinForSignInHint: [
    'Enter that PIN to save this sign-in. It is protected with the same PIN, and downloads and progress saved earlier through this address show again.',
    'Gib diese PIN ein, um die Anmeldung zu speichern. Sie wird mit derselben PIN geschützt, und früher über diese Adresse gespeicherte Downloads und Fortschritte erscheinen wieder.',
  ],
  saveSignIn: ['Save sign-in', 'Anmeldung speichern'],

  /** A second address without PIN of an account that is protected here was set aside. */
  setAside: (name: string, server: string): Text => [
    '{0} through {1} was saved without the PIN this account has here, so that sign-in was removed. Sign in through that address and confirm with the PIN; its downloads and progress show again.',
    '{0} über {1} war ohne die PIN gespeichert, die dieses Konto hier hat. Diese Anmeldung wurde deshalb entfernt. Melde dich über diese Adresse an und bestätige mit der PIN; ihre Downloads und ihr Fortschritt erscheinen wieder.',
    name,
    server,
  ],
} as const
