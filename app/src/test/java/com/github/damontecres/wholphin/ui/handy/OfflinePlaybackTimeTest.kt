package com.github.damontecres.wholphin.ui.handy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.UtcTimeResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.util.TimeZone

class OfflinePlaybackTimeTest {
    @Test
    fun `a time zone change does not reorder offline progress or shift its upload`() {
        val stamp = "2026-12-10T12:00:00.123Z"
        val serverMs = Instant.parse(stamp).toEpochMilli()
        val userData =
            """{"Played":false,"PlayCount":0,"PlaybackPositionTicks":0,"IsFavorite":false,
                "Key":"sample","ItemId":"74152d7f-9f62-4129-8a5e-bebba5cde5bc","LastPlayedDate":"$stamp"}"""
        val clock = """{"RequestReceptionTime":"$stamp","ResponseTransmissionTime":"$stamp"}"""

        fun checkSync() {
            val item = Json.decodeFromString<UserItemDataDto>(userData)
            val sample = Json.decodeFromString<UtcTimeResponse>(clock)
            assertEquals(serverMs, item.lastPlayedMs())
            assertEquals(serverMs, sample.serverTimeMs())
            assertNull(item.copy(lastPlayedDate = null).lastPlayedMs())
            val playedAt = serverMs + 60_000
            assertEquals(SyncEntscheidung.SENDEN, syncEntscheidung(playedAt, true, item.lastPlayedMs()))
            val update = Json.encodeToJsonElement(offlineProgressUpdate(3_060_000_000L, playedAt)).jsonObject
            val sent = OffsetDateTime.parse(update.getValue("LastPlayedDate").jsonPrimitive.content)
            assertEquals(playedAt, sent.toInstant().toEpochMilli())
            assertEquals("3060000000", update.getValue("PlaybackPositionTicks").jsonPrimitive.content)
        }

        // Initialize all model serializers in the original zone before changing the default.
        checkSync()
        val original = TimeZone.getDefault()
        try {
            for (id in listOf("Pacific/Honolulu", "Asia/Kathmandu")) {
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                checkSync()
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
