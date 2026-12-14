package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.desktop.ui.Strings

/** Texts of saved accounts, local PIN and Quick Connect approval; kept apart from Strings.kt. */
internal interface AccountStrings {
    val savedAccounts: String
    val addAccount: String
    val switchAccount: String
    val pinProtected: String
    val pin: String
    val open: String
    val wrongPin: String
    val accountChanged: String
    val remove: String
    fun removeQuestion(name: String): String
    val removeLockedHint: String
    val signOutFailed: String
    val localPin: String
    val pinHint: String
    val pinIsOn: String
    val pinIsOff: String
    val newPin: String
    val repeatPin: String
    val savePin: String
    val removePin: String
    val pinInvalid: String
    val pinMismatch: String
    val pinSaved: String
    val pinRemoved: String
    val pinFailed: String
    val approveQuickConnect: String
    fun approveHint(user: String): String
    val code: String
    val approveDevice: String
    val deviceApproved: String
    val codeInvalid: String
    val approvalFailed: String
    val accountLocked: String
    val serverChanged: String
    val storageFailed: String
    fun accountsDamaged(path: String): String
    val quickConnectRetrying: String
}

internal object EnglishAccountStrings : AccountStrings {
    override val savedAccounts = "Saved accounts"
    override val addAccount = "Add account"
    override val switchAccount = "Switch account"
    override val pinProtected = "PIN"
    override val pin = "PIN"
    override val open = "Open"
    override val wrongPin = "Incorrect PIN"
    override val accountChanged = "This account changed in the meantime. Please try again."
    override val remove = "Remove"
    override fun removeQuestion(name: String) = "Remove $name from this PC?"
    override val removeLockedHint = "The PC stays listed under Devices on the server until it is removed there."
    override val signOutFailed = "Could not sign out: saving on this PC failed. You are still signed in."
    override val localPin = "Local PIN"
    override val pinHint = "Protects the saved sign-in on this PC with 4–12 digits. It is then stored only encrypted. " +
        "Without the PIN the account can only be removed and signed in again."
    override val pinIsOn = "PIN is on"
    override val pinIsOff = "No PIN"
    override val newPin = "New PIN"
    override val repeatPin = "Repeat PIN"
    override val savePin = "Save PIN"
    override val removePin = "Remove PIN"
    override val pinInvalid = "A PIN has 4 to 12 digits"
    override val pinMismatch = "PINs do not match"
    override val pinSaved = "PIN saved"
    override val pinRemoved = "PIN removed"
    override val pinFailed = "Could not save PIN"
    override val approveQuickConnect = "Approve Quick Connect"
    override fun approveHint(user: String) =
        "Only enter a code shown on a device you control. That device will be signed in as $user."
    override val code = "Code"
    override val approveDevice = "Approve device"
    override val deviceApproved = "Device approved"
    override val codeInvalid = "Unknown or expired code"
    override val approvalFailed = "Approval failed"
    override val accountLocked = "This account is saved with a PIN on this PC. Open it with its PIN, or remove it first to sign in again."
    override val serverChanged = "Another server answers at this address now. Please connect again."
    override val storageFailed = "Could not save on this PC. Nothing was changed."
    override fun accountsDamaged(path: String) =
        "Some saved accounts could not be read and are not used. Their data is kept in $path"
    override val quickConnectRetrying = "Server not reachable, trying again …"
}

internal object GermanAccountStrings : AccountStrings {
    override val savedAccounts = "Gespeicherte Konten"
    override val addAccount = "Konto hinzufügen"
    override val switchAccount = "Konto wechseln"
    override val pinProtected = "PIN"
    override val pin = "PIN"
    override val open = "Öffnen"
    override val wrongPin = "Falsche PIN"
    override val accountChanged = "Dieses Konto wurde inzwischen geändert. Bitte erneut versuchen."
    override val remove = "Entfernen"
    override fun removeQuestion(name: String) = "$name von diesem PC entfernen?"
    override val removeLockedHint = "Der PC bleibt auf dem Server unter Geräte gelistet, bis er dort entfernt wird."
    override val signOutFailed = "Abmelden fehlgeschlagen: Speichern auf diesem PC ging nicht. Du bist weiter angemeldet."
    override val localPin = "Lokale PIN"
    override val pinHint = "Schützt die gespeicherte Anmeldung auf diesem PC mit 4–12 Ziffern. Sie wird dann nur verschlüsselt gespeichert. " +
        "Ohne PIN lässt sich das Konto nur entfernen und neu anmelden."
    override val pinIsOn = "PIN ist eingeschaltet"
    override val pinIsOff = "Keine PIN"
    override val newPin = "Neue PIN"
    override val repeatPin = "PIN wiederholen"
    override val savePin = "PIN speichern"
    override val removePin = "PIN entfernen"
    override val pinInvalid = "Eine PIN hat 4 bis 12 Ziffern"
    override val pinMismatch = "PINs stimmen nicht überein"
    override val pinSaved = "PIN gespeichert"
    override val pinRemoved = "PIN entfernt"
    override val pinFailed = "PIN konnte nicht gespeichert werden"
    override val approveQuickConnect = "Quick Connect freigeben"
    override fun approveHint(user: String) =
        "Gib nur einen Code von einem Gerät ein, das du selbst bedienst. Es wird dann als $user angemeldet."
    override val code = "Code"
    override val approveDevice = "Gerät freigeben"
    override val deviceApproved = "Gerät freigegeben"
    override val codeInvalid = "Unbekannter oder abgelaufener Code"
    override val approvalFailed = "Freigabe fehlgeschlagen"
    override val accountLocked = "Dieses Konto ist auf diesem PC mit PIN gespeichert. Öffne es mit der PIN oder entferne es zuerst, um dich neu anzumelden."
    override val serverChanged = "Unter dieser Adresse antwortet jetzt ein anderer Server. Bitte neu verbinden."
    override val storageFailed = "Konnte auf diesem PC nicht speichern. Es wurde nichts geändert."
    override fun accountsDamaged(path: String) =
        "Einige gespeicherte Konten waren nicht lesbar und werden nicht verwendet. Ihre Daten liegen in $path"
    override val quickConnectRetrying = "Server nicht erreichbar, neuer Versuch …"
}

/** The account texts in the language of [strings]. */
internal fun accountStrings(strings: Strings): AccountStrings =
    if (strings === GermanStrings) GermanAccountStrings else EnglishAccountStrings
