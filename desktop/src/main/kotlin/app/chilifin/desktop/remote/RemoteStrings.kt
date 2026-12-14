package app.chilifin.desktop.remote

import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteError
import app.chilifin.shared.remote.RemoteRejection

/** Texts of the remote control; kept apart from Strings.kt like the account texts. */
interface RemoteStrings {
    val title: String
    val close: String
    val sendSection: String
    val thisPc: String
    val refresh: String
    val searching: String
    val noTargets: String
    fun playOn(target: String): String
    val nothingPlaying: String
    fun unreachable(target: String): String
    val play: String
    val pause: String
    val stop: String
    val next: String
    val previous: String
    fun back(seconds: Int): String
    fun forward(seconds: Int): String
    fun error(error: RemoteError, target: String): String

    val receiveSection: String
    val receiveSwitch: String
    fun receiveHint(user: String): String
    fun receiverState(state: ReceiverState): String
    fun incoming(result: IncomingResult): String
    fun command(command: RemoteCommand): String
}

object EnglishRemoteStrings : RemoteStrings {
    override val title = "Remote control"
    override val close = "Close"
    override val sendSection = "Play on another device"
    override val thisPc = "This PC"
    override val refresh = "Refresh"
    override val searching = "Looking for devices…"
    override val noTargets = "No device of this account can be controlled right now. Open Jellyfin or ChiliFin there."
    override fun playOn(target: String) = "Play on $target"
    override val nothingPlaying = "Nothing is playing"
    override fun unreachable(target: String) = "$target cannot be reached"
    override val play = "Play"
    override val pause = "Pause"
    override val stop = "Stop"
    override val next = "Next episode"
    override val previous = "Previous episode"
    override fun back(seconds: Int) = "Back $seconds s"
    override fun forward(seconds: Int) = "Forward $seconds s"
    override fun error(error: RemoteError, target: String) = when (error) {
        RemoteError.NOT_ALLOWED -> "Not allowed. Sign in again or check the user's permissions on the server."
        RemoteError.UNREACHABLE -> "The server cannot be reached"
        RemoteError.TARGET_GONE -> "$target is no longer connected"
        RemoteError.FAILED -> "The server rejected the command"
    }

    override val receiveSection = "This PC"
    override val receiveSwitch = "Allow control from other devices"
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

object GermanRemoteStrings : RemoteStrings {
    override val title = "Fernsteuerung"
    override val close = "Schließen"
    override val sendSection = "Auf anderem Gerät abspielen"
    override val thisPc = "Dieser PC"
    override val refresh = "Aktualisieren"
    override val searching = "Suche Geräte …"
    override val noTargets = "Gerade lässt sich kein Gerät dieses Kontos steuern. Öffne dort Jellyfin oder ChiliFin."
    override fun playOn(target: String) = "Auf $target abspielen"
    override val nothingPlaying = "Gerade läuft nichts"
    override fun unreachable(target: String) = "$target ist nicht erreichbar"
    override val play = "Abspielen"
    override val pause = "Pause"
    override val stop = "Stopp"
    override val next = "Nächste Folge"
    override val previous = "Vorherige Folge"
    override fun back(seconds: Int) = "$seconds s zurück"
    override fun forward(seconds: Int) = "$seconds s vor"
    override fun error(error: RemoteError, target: String) = when (error) {
        RemoteError.NOT_ALLOWED -> "Nicht erlaubt. Melde dich neu an oder prüfe die Rechte des Benutzers auf dem Server."
        RemoteError.UNREACHABLE -> "Der Server ist nicht erreichbar"
        RemoteError.TARGET_GONE -> "$target ist nicht mehr verbunden"
        RemoteError.FAILED -> "Der Server hat den Befehl abgelehnt"
    }

    override val receiveSection = "Dieser PC"
    override val receiveSwitch = "Steuerung durch andere Geräte erlauben"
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
