package app.chilifin.shared.auth

/** Languages in the user's Jellyfin profile, independent of the editable ChiliFin overrides. */
data class ProfileLanguages(val audio: String? = null, val subtitle: String? = null, val smartSubtitles: Boolean = false)
