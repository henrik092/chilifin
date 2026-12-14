package app.chilifin.shared.store

import kotlinx.serialization.Serializable

/** Library ids come from the server and can overlap between two Jellyfin accounts. */
@Serializable
data class BrowseSettings(
    val filters: Map<String, Map<String, String>> = emptyMap(),
    val homeOrder: List<String> = emptyList(),
    val hiddenRows: List<String> = emptyList(),
)
