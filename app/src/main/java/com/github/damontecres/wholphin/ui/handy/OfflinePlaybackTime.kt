package com.github.damontecres.wholphin.ui.handy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.UtcTimeResponse
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

// SDK 1.7.1 caches the default zone separately for each model's date field. After a flight,
// interpreting both LocalDateTimes in the phone's new zone can reverse the order of writes.
// Use the owning model's serializer in each direction so we keep the offset it actually uses.
private const val LAST_PLAYED = "LastPlayedDate"

private inline fun <reified T> T.sdkOffset(field: String): ZoneOffset {
    val value = Json.encodeToJsonElement(this).jsonObject.getValue(field).jsonPrimitive.content
    return OffsetDateTime.parse(value).offset
}

internal fun UserItemDataDto.lastPlayedMs(): Long? =
    lastPlayedDate?.let { sdkZeitInMs(it, sdkOffset(LAST_PLAYED)) }

internal fun UtcTimeResponse.serverTimeMs(): Long =
    sdkZeitInMs(responseTransmissionTime, sdkOffset("ResponseTransmissionTime"))

internal fun offlineProgressUpdate(
    positionTicks: Long,
    playedAtMs: Long,
): UpdateUserItemDataDto {
    val date = buildJsonObject { put(LAST_PLAYED, Instant.ofEpochMilli(playedAtMs).toString()) }
    return Json.decodeFromJsonElement<UpdateUserItemDataDto>(date).copy(playbackPositionTicks = positionTicks)
}
