package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage

/** Texts of saved accounts, local PIN and Quick Connect approval; kept apart from Strings.kt. */
internal sealed class AccountStrings(lang: UiLanguage) {
    val savedAccounts = lang.text("Saved accounts", "Gespeicherte Konten")
    val addAccount = lang.text("Add account", "Konto hinzufügen")
    val switchAccount = lang.text("Switch account", "Konto wechseln")
    val pinProtected = lang.text("PIN", "PIN")
    val pin = lang.text("PIN", "PIN")
    val open = lang.text("Open", "Öffnen")
    val wrongPin = lang.text("Incorrect PIN", "Falsche PIN")
    val accountChanged = lang.text(
        "This account changed in the meantime. Please try again.",
        "Dieses Konto wurde inzwischen geändert. Bitte erneut versuchen.",
    )
    val remove = lang.text("Remove", "Entfernen")
    abstract fun removeQuestion(name: String): String
    val removeLockedHint = lang.text(
        "The PC stays listed under Devices on the server until it is removed there.",
        "Der PC bleibt auf dem Server unter Geräte gelistet, bis er dort entfernt wird.",
    )
    val signOutFailed = lang.text(
        "Could not sign out: saving on this PC failed. You are still signed in.",
        "Abmelden fehlgeschlagen: Speichern auf diesem PC ging nicht. Du bist weiter angemeldet.",
    )
    val localPin = lang.text("Local PIN", "Lokale PIN")
    abstract val pinHint: String
    val pinIsOn = lang.text("PIN is on", "PIN ist eingeschaltet")
    val pinIsOff = lang.text("No PIN", "Keine PIN")
    val newPin = lang.text("New PIN", "Neue PIN")
    val repeatPin = lang.text("Repeat PIN", "PIN wiederholen")
    val savePin = lang.text("Save PIN", "PIN speichern")
    val removePin = lang.text("Remove PIN", "PIN entfernen")
    val pinInvalid = lang.text("A PIN has 4 to 12 digits", "Eine PIN hat 4 bis 12 Ziffern")
    val pinMismatch = lang.text("PINs do not match", "PINs stimmen nicht überein")
    val pinSaved = lang.text("PIN saved", "PIN gespeichert")
    val pinRemoved = lang.text("PIN removed", "PIN entfernt")
    val pinFailed = lang.text("Could not save PIN", "PIN konnte nicht gespeichert werden")
    val approveQuickConnect = lang.text("Approve Quick Connect", "Quick Connect freigeben")
    abstract fun approveHint(user: String): String
    val code = lang.text("Code", "Code")
    val approveDevice = lang.text("Approve device", "Gerät freigeben")
    val deviceApproved = lang.text("Device approved", "Gerät freigegeben")
    val codeInvalid = lang.text("Unknown or expired code", "Unbekannter oder abgelaufener Code")
    val approvalFailed = lang.text("Approval failed", "Freigabe fehlgeschlagen")
    val accountLocked = lang.text(
        "This account is saved with a PIN on this PC. Open it with its PIN, or remove it first to sign in again.",
        "Dieses Konto ist auf diesem PC mit PIN gespeichert. Öffne es mit der PIN oder entferne es zuerst, um dich neu anzumelden.",
    )
    val serverChanged = lang.text(
        "Another server answers at this address now. Please connect again.",
        "Unter dieser Adresse antwortet jetzt ein anderer Server. Bitte neu verbinden.",
    )
    val storageFailed = lang.text(
        "Could not save on this PC. Nothing was changed.",
        "Konnte auf diesem PC nicht speichern. Es wurde nichts geändert.",
    )
    abstract fun accountsDamaged(path: String): String
    val quickConnectRetrying = lang.text(
        "Server not reachable, trying again …",
        "Server nicht erreichbar, neuer Versuch …",
    )
}

private class CatalogAccountStrings(private val lang: UiLanguage) : AccountStrings(lang) {
    override fun removeQuestion(name: String) = lang.format("Remove {0} from this PC?", name)
    override val pinHint = lang.text("Protects the saved sign-in on this PC with 4–12 digits. It is then stored only encrypted. Without the PIN the account can only be removed and signed in again.")
    override fun approveHint(user: String) =
        lang.format("Only enter a code shown on a device you control. That device will be signed in as {0}.", user)
    override fun accountsDamaged(path: String) =
        lang.format("Some saved accounts could not be read and are not used. Their data is kept in {0}", path)
}

private val localizedAccountStrings = Localized<AccountStrings> { lang ->
    if (lang === UiLanguage.GERMAN) GermanAccountStrings else CatalogAccountStrings(lang)
}
internal val EnglishAccountStrings: AccountStrings get() = localizedAccountStrings(UiLanguage.ENGLISH)

internal object GermanAccountStrings : AccountStrings(UiLanguage.GERMAN) {
    override fun removeQuestion(name: String) = "$name von diesem PC entfernen?"
    override val pinHint = "Schützt die gespeicherte Anmeldung auf diesem PC mit 4–12 Ziffern. Sie wird dann nur verschlüsselt gespeichert. " +
        "Ohne PIN lässt sich das Konto nur entfernen und neu anmelden."
    override fun approveHint(user: String) =
        "Gib nur einen Code von einem Gerät ein, das du selbst bedienst. Es wird dann als $user angemeldet."
    override fun accountsDamaged(path: String) =
        "Einige gespeicherte Konten waren nicht lesbar und werden nicht verwendet. Ihre Daten liegen in $path"
}

/** The account texts in the language of [strings]. */
internal fun accountStrings(strings: Strings): AccountStrings =
    localizedAccountStrings(strings.lang)
