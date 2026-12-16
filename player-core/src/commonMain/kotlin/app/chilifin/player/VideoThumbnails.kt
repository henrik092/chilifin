package app.chilifin.player

/** Match the item kind, not MediaType (movies and episodes also have MediaType Video). */
fun usesVideoThumbnail(type: String?): Boolean = type.equals("Video", ignoreCase = true)
