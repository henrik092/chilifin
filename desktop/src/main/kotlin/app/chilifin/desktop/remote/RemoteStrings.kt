package app.chilifin.desktop.remote

import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteError
import app.chilifin.shared.remote.RemoteRejection

/** Texts of the remote control; kept apart from Strings.kt like the account texts. */
sealed class RemoteStrings(lang: UiLanguage) {
    val title = lang.text("Remote control", "Fernsteuerung")
    val close = lang.text("Close", "Schließen")
    val sendSection = lang.text("Play on another device", "Auf anderem Gerät abspielen")
    val thisPc = lang.text("This PC", "Dieser PC")
    val refresh = lang.text("Refresh", "Aktualisieren")
    val searching = lang.text("Looking for devices…", "Suche Geräte …")
    val noTargets = lang.text(
        "No device of this account can be controlled right now. Open Jellyfin or ChiliFin there.",
        "Gerade lässt sich kein Gerät dieses Kontos steuern. Öffne dort Jellyfin oder ChiliFin.",
    )
    abstract fun playOn(target: String): String
    val nothingPlaying = lang.text("Nothing is playing", "Gerade läuft nichts")
    abstract fun unreachable(target: String): String
    val play = lang.text("Play", "Abspielen")
    val pause = lang.text("Pause", "Pause")
    val stop = lang.text("Stop", "Stopp")
    val next = lang.text("Next episode", "Nächste Folge")
    val previous = lang.text("Previous episode", "Vorherige Folge")
    abstract fun back(seconds: Int): String
    abstract fun forward(seconds: Int): String
    abstract fun error(error: RemoteError, target: String): String

    val receiveSection = lang.text("This PC", "Dieser PC")
    val receiveSwitch = lang.text("Allow control from other devices", "Steuerung durch andere Geräte erlauben")
    abstract fun receiveHint(user: String): String
    abstract fun receiverState(state: ReceiverState): String
    abstract fun incoming(result: IncomingResult): String
    abstract fun command(command: RemoteCommand): String
}

object EnglishRemoteStrings : RemoteStrings(UiLanguage.ENGLISH) {
    override fun playOn(target: String) = "Play on $target"
    override fun unreachable(target: String) = "$target cannot be reached"
    override fun back(seconds: Int) = "Back $seconds s"
    override fun forward(seconds: Int) = "Forward $seconds s"
    override fun error(error: RemoteError, target: String) = when (error) {
        RemoteError.NOT_ALLOWED -> "Not allowed. Sign in again or check the user's permissions on the server."
        RemoteError.UNREACHABLE -> "The server cannot be reached"
        RemoteError.TARGET_GONE -> "$target is no longer connected"
        RemoteError.FAILED -> "The server rejected the command"
    }

    override fun receiveHint(user: String) =
        "Off by default. While on, devices signed in as $user (web, phone, TV) can start and control playback " +
            "on this PC. Turns off when ChiliFin closes or the account changes."
    override fun receiverState(state: ReceiverState) = when (state) {
        ReceiverState.OFF -> "Off"
        ReceiverState.CONNECTING -> "Connecting…"
        ReceiverState.READY -> "Visible to your other devices"
        ReceiverState.RETRYING -> "Connection lost, trying again…"
    }
    override fun incoming(result: IncomingResult) = when (result) {
        is IncomingResult.Done -> "Received: ${command(result.command)}"
        is IncomingResult.Rejected -> when (result.reason) {
            RemoteRejection.FOREIGN_CONTROLLER -> "Rejected a command from another account"
            RemoteRejection.UNKNOWN_CONTROLLER -> "Rejected a start without a known sender"
            RemoteRejection.UNSUPPORTED -> "Received a command ChiliFin does not support"
        }
        is IncomingResult.Ignored -> "${command(result.command)}: " + when (result.reason) {
            IgnoreReason.NOT_SIGNED_IN -> "ignored, the account is not open"
            IgnoreReason.NO_PLAYER -> "ignored, nothing is playing"
            IgnoreReason.NOT_FOUND -> "title not found or not allowed"
            IgnoreReason.NOT_PLAYABLE -> "this title cannot be played directly"
            IgnoreReason.NOT_READY -> "the player did not get ready"
            IgnoreReason.NO_NEXT -> "there is no next episode"
            IgnoreReason.NO_PREVIOUS -> "there is no previous episode"
            IgnoreReason.CANCELLED -> "cancelled by a newer command"
        }
    }
    override fun command(command: RemoteCommand) = when (command) {
        is RemoteCommand.Play -> "Play"
        RemoteCommand.Pause -> "Pause"
        RemoteCommand.Resume -> "Resume"
        RemoteCommand.TogglePause -> "Play/pause"
        RemoteCommand.Stop -> "Stop"
        is RemoteCommand.Seek -> "Seek"
        RemoteCommand.Rewind -> "Back"
        RemoteCommand.FastForward -> "Forward"
        RemoteCommand.Next -> "Next episode"
        RemoteCommand.Previous -> "Previous episode"
    }
}

object GermanRemoteStrings : RemoteStrings(UiLanguage.GERMAN) {
    override fun playOn(target: String) = "Auf $target abspielen"
    override fun unreachable(target: String) = "$target ist nicht erreichbar"
    override fun back(seconds: Int) = "$seconds s zurück"
    override fun forward(seconds: Int) = "$seconds s vor"
    override fun error(error: RemoteError, target: String) = when (error) {
        RemoteError.NOT_ALLOWED -> "Nicht erlaubt. Melde dich neu an oder prüfe die Rechte des Benutzers auf dem Server."
        RemoteError.UNREACHABLE -> "Der Server ist nicht erreichbar"
        RemoteError.TARGET_GONE -> "$target ist nicht mehr verbunden"
        RemoteError.FAILED -> "Der Server hat den Befehl abgelehnt"
    }

    override fun receiveHint(user: String) =
        "Standardmäßig aus. Solange an, können mit $user angemeldete Geräte (Web, Handy, TV) auf diesem PC " +
            "Wiedergaben starten und steuern. Schaltet sich aus, wenn ChiliFin schließt oder das Konto wechselt."
    override fun receiverState(state: ReceiverState) = when (state) {
        ReceiverState.OFF -> "Aus"
        ReceiverState.CONNECTING -> "Verbinde …"
        ReceiverState.READY -> "Für deine anderen Geräte sichtbar"
        ReceiverState.RETRYING -> "Verbindung unterbrochen, neuer Versuch …"
    }
    override fun incoming(result: IncomingResult) = when (result) {
        is IncomingResult.Done -> "Empfangen: ${command(result.command)}"
        is IncomingResult.Rejected -> when (result.reason) {
            RemoteRejection.FOREIGN_CONTROLLER -> "Befehl eines anderen Kontos abgelehnt"
            RemoteRejection.UNKNOWN_CONTROLLER -> "Start ohne bekannten Absender abgelehnt"
            RemoteRejection.UNSUPPORTED -> "Befehl wird von ChiliFin nicht unterstützt"
        }
        is IncomingResult.Ignored -> "${command(result.command)}: " + when (result.reason) {
            IgnoreReason.NOT_SIGNED_IN -> "ignoriert, das Konto ist nicht geöffnet"
            IgnoreReason.NO_PLAYER -> "ignoriert, gerade läuft nichts"
            IgnoreReason.NOT_FOUND -> "Titel nicht gefunden oder nicht erlaubt"
            IgnoreReason.NOT_PLAYABLE -> "dieser Titel lässt sich nicht direkt abspielen"
            IgnoreReason.NOT_READY -> "der Player wurde nicht bereit"
            IgnoreReason.NO_NEXT -> "es gibt keine nächste Folge"
            IgnoreReason.NO_PREVIOUS -> "es gibt keine vorherige Folge"
            IgnoreReason.CANCELLED -> "durch einen neueren Befehl abgebrochen"
        }
    }
    override fun command(command: RemoteCommand) = when (command) {
        is RemoteCommand.Play -> "Abspielen"
        RemoteCommand.Pause -> "Pause"
        RemoteCommand.Resume -> "Fortsetzen"
        RemoteCommand.TogglePause -> "Abspielen/Pause"
        RemoteCommand.Stop -> "Stopp"
        is RemoteCommand.Seek -> "Springen"
        RemoteCommand.Rewind -> "Zurück"
        RemoteCommand.FastForward -> "Vor"
        RemoteCommand.Next -> "Nächste Folge"
        RemoteCommand.Previous -> "Vorherige Folge"
    }
}

/** The remote texts in the language of [strings]. */
fun remoteStrings(strings: Strings): RemoteStrings =
    if (strings === GermanStrings) GermanRemoteStrings else EnglishRemoteStrings
