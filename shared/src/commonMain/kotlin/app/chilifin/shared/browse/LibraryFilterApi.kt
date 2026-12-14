package app.chilifin.shared.browse

import app.chilifin.player.browse.LibraryFilterOptions
import app.chilifin.player.browse.LibraryOption
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.model.LibraryType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The rule set of a PC grid. Home videos keep the PC's folder view (their own children, searched
 * below only with a filter); the web client lists all their videos at once.
 */
val LibraryType.scope: LibraryScope
    get() = when (this) {
        LibraryType.MOVIES -> LibraryScope.MOVIES
        LibraryType.SHOWS -> LibraryScope.SHOWS
        LibraryType.COLLECTIONS -> LibraryScope.COLLECTIONS
        LibraryType.MUSIC_VIDEOS -> LibraryScope.MUSIC_VIDEOS
        LibraryType.HOME_VIDEOS, LibraryType.MIXED, LibraryType.OTHER -> LibraryScope.FOLDER
    }

/**
 * `/Items/Filters2` as Jellyfin 10.11 and later answer it. The SDK model `QueryFilters` (SDK
 * 1.7.1) has only genres and tags; older servers leave the language lists out.
 */
@Serializable
internal data class FilterListsDto(
    @SerialName("Genres") val genres: List<NamedId>? = null,
    @SerialName("Tags") val tags: List<String>? = null,
    @SerialName("AudioLanguages") val audioLanguages: List<NamedValue>? = null,
    @SerialName("SubtitleLanguages") val subtitleLanguages: List<NamedValue>? = null,
) {
    @Serializable
    data class NamedId(@SerialName("Name") val name: String? = null, @SerialName("Id") val id: String? = null)

    @Serializable
    data class NamedValue(@SerialName("Name") val name: String? = null, @SerialName("Value") val value: String? = null)

    fun toOptions() = LibraryFilterOptions(
        genres = genres.orEmpty().mapNotNull { g -> g.id?.takeIf { it.isNotBlank() }?.let { LibraryOption(it, g.name ?: it) } },
        tags = tags.orEmpty().filter { it.isNotBlank() }.distinct().map { LibraryOption(it, it) },
        audio = audioLanguages.orEmpty().languages(),
        subtitle = subtitleLanguages.orEmpty().languages(),
    )

    private fun List<NamedValue>.languages() =
        mapNotNull { l -> l.value?.takeIf { it.isNotBlank() }?.let { LibraryOption(it, l.name?.takeIf(String::isNotBlank) ?: it) } }
            .distinctBy { it.value }
}
