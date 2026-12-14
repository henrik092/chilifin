package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.browse.PlaylistFailure
import app.chilifin.shared.browse.PlaylistOrder

/** Texts of playlists and collection playback; kept apart from Strings.kt. Wording follows the web client. */
interface PlaylistStrings {
    val playlists: String
    val playlist: String
    val addToPlaylist: String
    val newPlaylist: String
    val playlistName: String
    val create: String
    val createAndAdd: String
    val cancel: String
    val close: String
    val loading: String
    val loadFailed: String
    val noPlaylists: String
    val noPlaylistsHint: String
    val emptyPlaylist: String
    val noMatches: String
    val filter: String
    val sortedBy: String
    fun order(order: PlaylistOrder): String
    val play: String
    val shuffle: String
    val shuffleCollection: String
    val nothingToPlay: String
    fun videos(count: Int): String
    fun playFrom(title: String): String
    fun removeEntry(title: String): String
    val readOnly: String
    val nameInvalid: String
    val working: String

    // Removal
    val removeQuestion: String
    fun removeDetail(title: String, position: Int, total: Int, playlist: String): String
    fun duplicateNote(count: Int): String
    val removeKeeps: String
    val removeConfirm: String

    // Results
    fun added(title: String, playlist: String): String
    fun created(playlist: String): String
    fun removed(title: String): String
    val readOnlyRefused: String
    fun failed(failure: PlaylistFailure): String
    val chooseExisting: String
}

object EnglishPlaylistStrings : PlaylistStrings {
    override val playlists = "Playlists"
    override val playlist = "Playlist"
    override val addToPlaylist = "Add to playlist"
    override val newPlaylist = "New playlist"
    override val playlistName = "Playlist name"
    override val create = "Create"
    override val createAndAdd = "Create and add"
    override val cancel = "Cancel"
    override val close = "Close"
    override val loading = "Loading…"
    override val loadFailed = "Playlists could not be loaded."
    override val noPlaylists = "No video playlists yet."
    override val noPlaylistsHint = "Create one here or add a title from its page."
    override val emptyPlaylist = "This playlist is empty."
    override val noMatches = "No entry matches the filter."
    override val filter = "Filter playlist"
    override val sortedBy = "Order"
    override fun order(order: PlaylistOrder) = when (order) {
        PlaylistOrder.ORIGINAL -> "Original"
        PlaylistOrder.TITLE -> "Title"
        PlaylistOrder.REVERSE -> "Reverse"
    }
    override val play = "Play"
    override val shuffle = "Shuffle"
    override val shuffleCollection = "Shuffle"
    override val nothingToPlay = "Nothing here can be played."
    override fun videos(count: Int) = if (count == 1) "1 video" else "$count videos"
    override fun playFrom(title: String) = "Play from “$title”"
    override fun removeEntry(title: String) = "Remove “$title” from the playlist"
    override val readOnly = "Read only: you can play this playlist but not change it."
    override val nameInvalid = "Enter a name (up to 200 characters)."
    override val working = "Saving…"
    override val removeQuestion = "Remove this entry?"
    override fun removeDetail(title: String, position: Int, total: Int, playlist: String) =
        "Entry $position of $total, “$title”, is removed from “$playlist”."
    override fun duplicateNote(count: Int) = "This title is in the playlist $count times. Only this entry is removed."
    override val removeKeeps = "The video itself stays in your library."
    override val removeConfirm = "Remove entry"
    override fun added(title: String, playlist: String) = "“$title” added to “$playlist”."
    override fun created(playlist: String) = "Playlist “$playlist” created."
    override fun removed(title: String) = "“$title” removed from the playlist."
    override val readOnlyRefused = "You cannot change this playlist. Nothing was changed."
    override fun failed(failure: PlaylistFailure) = when (failure) {
        PlaylistFailure.FORBIDDEN -> "Jellyfin does not allow this change. Nothing was changed."
        PlaylistFailure.NOT_FOUND -> "The playlist or entry no longer exists. The list was reloaded."
        PlaylistFailure.OTHER -> "The change failed. Check the connection and try again."
    }
    override val chooseExisting = "Add to an existing playlist"
}

object GermanPlaylistStrings : PlaylistStrings {
    override val playlists = "Playlists"
    override val playlist = "Playlist"
    override val addToPlaylist = "Zur Playlist hinzufügen"
    override val newPlaylist = "Neue Playlist"
    override val playlistName = "Name der Playlist"
    override val create = "Erstellen"
    override val createAndAdd = "Erstellen und hinzufügen"
    override val cancel = "Abbrechen"
    override val close = "Schließen"
    override val loading = "Laden…"
    override val loadFailed = "Playlists konnten nicht geladen werden."
    override val noPlaylists = "Noch keine Video-Playlists."
    override val noPlaylistsHint = "Hier eine anlegen oder einen Titel auf seiner Seite hinzufügen."
    override val emptyPlaylist = "Diese Playlist ist leer."
    override val noMatches = "Kein Eintrag passt zum Filter."
    override val filter = "Playlist filtern"
    override val sortedBy = "Reihenfolge"
    override fun order(order: PlaylistOrder) = when (order) {
        PlaylistOrder.ORIGINAL -> "Original"
        PlaylistOrder.TITLE -> "Titel"
        PlaylistOrder.REVERSE -> "Umgekehrt"
    }
    override val play = "Abspielen"
    override val shuffle = "Zufällig"
    override val shuffleCollection = "Zufällig"
    override val nothingToPlay = "Hier ist nichts abspielbar."
    override fun videos(count: Int) = if (count == 1) "1 Video" else "$count Videos"
    override fun playFrom(title: String) = "Ab „$title“ abspielen"
    override fun removeEntry(title: String) = "„$title“ aus der Playlist entfernen"
    override val readOnly = "Nur lesen: Du kannst diese Playlist abspielen, aber nicht ändern."
    override val nameInvalid = "Gib einen Namen ein (bis 200 Zeichen)."
    override val working = "Wird gespeichert…"
    override val removeQuestion = "Diesen Eintrag entfernen?"
    override fun removeDetail(title: String, position: Int, total: Int, playlist: String) =
        "Eintrag $position von $total, „$title“, wird aus „$playlist“ entfernt."
    override fun duplicateNote(count: Int) = "Dieser Titel steht $count-mal in der Playlist. Nur dieser Eintrag wird entfernt."
    override val removeKeeps = "Das Video selbst bleibt in deiner Mediathek."
    override val removeConfirm = "Eintrag entfernen"
    override fun added(title: String, playlist: String) = "„$title“ zu „$playlist“ hinzugefügt."
    override fun created(playlist: String) = "Playlist „$playlist“ erstellt."
    override fun removed(title: String) = "„$title“ aus der Playlist entfernt."
    override val readOnlyRefused = "Du kannst diese Playlist nicht ändern. Es wurde nichts geändert."
    override fun failed(failure: PlaylistFailure) = when (failure) {
        PlaylistFailure.FORBIDDEN -> "Jellyfin erlaubt diese Änderung nicht. Es wurde nichts geändert."
        PlaylistFailure.NOT_FOUND -> "Die Playlist oder der Eintrag existiert nicht mehr. Die Liste wurde neu geladen."
        PlaylistFailure.OTHER -> "Die Änderung ist fehlgeschlagen. Verbindung prüfen und erneut versuchen."
    }
    override val chooseExisting = "Zu vorhandener Playlist hinzufügen"
}

fun playlistStrings(strings: Strings): PlaylistStrings = if (strings.code == "de") GermanPlaylistStrings else EnglishPlaylistStrings
