package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.data.model.BaseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HandyStaffelGesehenTest {
    private fun folge(gesehen: Boolean): BaseItem {
        val id = UUID.randomUUID()
        return BaseItem(
            BaseItemDto(
                id = id,
                type = BaseItemKind.EPISODE,
                userData =
                    UserItemDataDto(
                        played = gesehen,
                        playbackPositionTicks = 0,
                        playCount = 0,
                        isFavorite = false,
                        key = id.toString(),
                        itemId = id,
                    ),
            ),
        )
    }

    @Test
    fun `season is watched only when every episode is`() {
        assertTrue(staffelGesehenAusFolgen(listOf(folge(true), folge(true))))
        assertFalse(staffelGesehenAusFolgen(listOf(folge(true), folge(false))))
    }

    @Test
    fun `empty or not yet loaded episodes do not count as watched`() {
        assertFalse(staffelGesehenAusFolgen(emptyList()))
        assertFalse(staffelGesehenAusFolgen(listOf(folge(true), null)))
    }
}
