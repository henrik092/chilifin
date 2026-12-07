package com.github.damontecres.wholphin.data.model

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID
import kotlin.time.Duration

/**
 * Represents a chapter within a video
 */
data class Chapter(
    val itemId: UUID,
    val name: String?,
    val position: Duration,
    val tag: String?,
    val index: Int,
    /** ChiliFin: trickplay tile to show when the server has no chapter image */
    val trickplay: ChapterTrickplay? = null,
) {
    companion object {
        fun fromDto(dto: BaseItemDto): List<Chapter> =
            dto.chapters
                ?.mapIndexed { index, chapter ->
                    Chapter(
                        itemId = dto.id,
                        name = chapter.name,
                        position = chapter.startPositionTicks.ticks,
                        tag = chapter.imageTag,
                        index = index,
                        trickplay =
                            if (chapter.imageTag == null) {
                                ChapterTrickplay.forPosition(dto, chapter.startPositionTicks.ticks)
                            } else {
                                null
                            },
                    )
                }?.sortedBy { it.position }
                .orEmpty()
    }
}
