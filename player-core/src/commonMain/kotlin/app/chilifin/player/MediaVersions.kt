package app.chilifin.player

/** A title owns progress. The download API takes the id of the actual file when there are cuts. */
object MediaVersions {
    private val itemId = Regex("^[a-fA-F0-9]{32}$|^[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}$")

    fun same(left: String?, right: String?): Boolean {
        if (left.isNullOrBlank() || right.isNullOrBlank()) return false
        if (left == right) return true
        return itemId.matches(left) && itemId.matches(right) &&
            left.replace("-", "").equals(right.replace("-", ""), ignoreCase = true)
    }

    /** Never substitute the main file when a chosen cut cannot be addressed as a library item. */
    fun originalId(parent: String, source: String?, multiple: Boolean): String? =
        if (multiple) source?.trim()?.takeIf(itemId::matches) else parent

    /** Do not persist a provider URL or a file path in place of a human-readable version name. */
    fun label(name: String?, multiple: Boolean): String? =
        name?.trim()?.takeIf { value ->
            multiple && value.isNotEmpty() && value.length <= 160 &&
                value.none { it.isISOControl() || it in "/\\?&=" }
        }

    fun title(title: String, label: String?): String =
        if (label == null || title == label) title else "$title · $label"
}
