@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.SourceTrack
import app.chilifin.player.SubtitlePolicy

@JsExport
class SubtitleStream(
    index: Int,
    subtitle: Boolean,
    external: Boolean,
    path: String?,
    language: String?,
    codec: String?,
    title: String?,
    forced: Boolean,
    hearingImpaired: Boolean,
) {
    internal val track = SourceTrack(index, subtitle, external, path, language, codec, title, forced, hearingImpaired)
}

@JsExport
class SubtitleRefresh(before: Array<SubtitleStream>, after: Array<SubtitleStream>, language: String?) {
    private val update = SubtitlePolicy.refresh(before.map { it.track }, after.map { it.track }, language)
    val addedIndex: Int? = update.addedIndex
    fun newIndex(index: Int): Int? = update.indexMap[index]
}

@JsExport
class SubtitleRank(val hashMatch: Boolean, val rating: Double?, val downloads: Double?)

@JsExport
fun subtitleOrder(items: Array<SubtitleRank>): Array<Int> = SubtitlePolicy.rank(
    items.indices.toList(), { items[it].hashMatch }, { items[it].rating }, { items[it].downloads },
).toTypedArray()
