package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.shared.browse.PlaylistFailure
import app.chilifin.shared.browse.PlaylistOrder

/** Texts of playlists and collection playback; kept apart from Strings.kt. Wording follows the web client. */
sealed class PlaylistStrings(lang: UiLanguage) {
    val playlists = lang.text("Playlists", "Playlists")
    val playlist = lang.text("Playlist", "Playlist")
    val addToPlaylist = lang.text("Add to playlist", "Zur Playlist hinzufügen")
    val newPlaylist = lang.text("New playlist", "Neue Playlist")
    val playlistName = lang.text("Playlist name", "Name der Playlist")
    val create = lang.text("Create", "Erstellen")
    val createAndAdd = lang.text("Create and add", "Erstellen und hinzufügen")
    val cancel = lang.text("Cancel", "Abbrechen")
    val close = lang.text("Close", "Schließen")
    val loading = lang.text("Loading…", "Laden…")
    val loadFailed = lang.text("Playlists could not be loaded.", "Playlists konnten nicht geladen werden.")
    val noPlaylists = lang.text("No video playlists yet.", "Noch keine Video-Playlists.")
    val noPlaylistsHint = lang.text(
        "Create one here or add a title from its page.",
        "Hier eine anlegen oder einen Titel auf seiner Seite hinzufügen.",
    )
    val emptyPlaylist = lang.text("This playlist is empty.", "Diese Playlist ist leer.")
    val noMatches = lang.text("No entry matches the filter.", "Kein Eintrag passt zum Filter.")
    val filter = lang.text("Filter playlist", "Playlist filtern")
    val sortedBy = lang.text("Order", "Reihenfolge")
    abstract fun order(order: PlaylistOrder): String
    val play = lang.text("Play", "Abspielen")
    val shuffle = lang.text("Shuffle", "Zufällig")
    val shuffleCollection = lang.text("Shuffle", "Zufällig")
    val nothingToPlay = lang.text("Nothing here can be played.", "Hier ist nichts abspielbar.")
    abstract fun videos(count: Int): String
    abstract fun playFrom(title: String): String
    abstract fun removeEntry(title: String): String
    val readOnly = lang.text(
        "Read only: you can play this playlist but not change it.",
        "Nur lesen: Du kannst diese Playlist abspielen, aber nicht ändern.",
    )
    val nameInvalid = lang.text("Enter a name (up to 200 characters).", "Gib einen Namen ein (bis 200 Zeichen).")
    val working = lang.text("Saving…", "Wird gespeichert…")

    // Removal
    val removeQuestion = lang.text("Remove this entry?", "Diesen Eintrag entfernen?")
    abstract fun removeDetail(title: String, position: Int, total: Int, playlist: String): String
    abstract fun duplicateNote(count: Int): String
    val removeKeeps = lang.text(
        "The video itself stays in your library.",
        "Das Video selbst bleibt in deiner Mediathek.",
    )
    val removeConfirm = lang.text("Remove entry", "Eintrag entfernen")

    // Results
    abstract fun added(title: String, playlist: String): String
    abstract fun created(playlist: String): String
    abstract fun removed(title: String): String
    val readOnlyRefused = lang.text(
        "You cannot change this playlist. Nothing was changed.",
        "Du kannst diese Playlist nicht ändern. Es wurde nichts geändert.",
    )
    abstract fun failed(failure: PlaylistFailure): String
    val chooseExisting = lang.text("Add to an existing playlist", "Zu vorhandener Playlist hinzufügen")
}

object EnglishPlaylistStrings : PlaylistStrings(UiLanguage.ENGLISH) {
    override fun order(order: PlaylistOrder) = when (order) {
        PlaylistOrder.ORIGINAL -> "Original"
        PlaylistOrder.TITLE -> "Title"
        PlaylistOrder.REVERSE -> "Reverse"
    }
    override fun videos(count: Int) = if (count == 1) "1 video" else "$count videos"
    override fun playFrom(title: String) = "Play from “$title”"
    override fun removeEntry(title: String) = "Remove “$title” from the playlist"
    override fun removeDetail(title: String, position: Int, total: Int, playlist: String) =
        "Entry $position of $total, “$title”, is removed from “$playlist”."
    override fun duplicateNote(count: Int) = "This title is in the playlist $count times. Only this entry is removed."
    override fun added(title: String, playlist: String) = "“$title” added to “$playlist”."
    override fun created(playlist: String) = "Playlist “$playlist” created."
    override fun removed(title: String) = "“$title” removed from the playlist."
    override fun failed(failure: PlaylistFailure) = when (failure) {
        PlaylistFailure.FORBIDDEN -> "Jellyfin does not allow this change. Nothing was changed."
        PlaylistFailure.NOT_FOUND -> "The playlist or entry no longer exists. The list was reloaded."
        PlaylistFailure.OTHER -> "The change failed. Check the connection and try again."
    }
}

object GermanPlaylistStrings : PlaylistStrings(UiLanguage.GERMAN) {
    override fun order(order: PlaylistOrder) = when (order) {
        PlaylistOrder.ORIGINAL -> "Original"
        PlaylistOrder.TITLE -> "Titel"
        PlaylistOrder.REVERSE -> "Umgekehrt"
    }
    override fun videos(count: Int) = if (count == 1) "1 Video" else "$count Videos"
    override fun playFrom(title: String) = "Ab „$title“ abspielen"
    override fun removeEntry(title: String) = "„$title“ aus der Playlist entfernen"
    override fun removeDetail(title: String, position: Int, total: Int, playlist: String) =
        "Eintrag $position von $total, „$title“, wird aus „$playlist“ entfernt."
    override fun duplicateNote(count: Int) = "Dieser Titel steht $count-mal in der Playlist. Nur dieser Eintrag wird entfernt."
    override fun added(title: String, playlist: String) = "„$title“ zu „$playlist“ hinzugefügt."
    override fun created(playlist: String) = "Playlist „$playlist“ erstellt."
    override fun removed(title: String) = "„$title“ aus der Playlist entfernt."
    override fun failed(failure: PlaylistFailure) = when (failure) {
        PlaylistFailure.FORBIDDEN -> "Jellyfin erlaubt diese Änderung nicht. Es wurde nichts geändert."
        PlaylistFailure.NOT_FOUND -> "Die Playlist oder der Eintrag existiert nicht mehr. Die Liste wurde neu geladen."
        PlaylistFailure.OTHER -> "Die Änderung ist fehlgeschlagen. Verbindung prüfen und erneut versuchen."
    }
}

fun playlistStrings(strings: Strings): PlaylistStrings = if (strings.code == "de") GermanPlaylistStrings else EnglishPlaylistStrings
