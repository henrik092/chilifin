@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.MediaVersions

@JsExport fun originalDownloadId(item: String, source: String?, multiple: Boolean): String? =
    MediaVersions.originalId(item, source, multiple)

@JsExport fun versionLabel(name: String?, multiple: Boolean): String? = MediaVersions.label(name, multiple)
@JsExport fun sameMediaSource(left: String?, right: String?): Boolean = MediaVersions.same(left, right)
