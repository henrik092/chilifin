@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// STUB from the shared contract: items of one genre or studio, lane "browsing".

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

/** What a [HandyGefiltertZiel] page filters by. */
enum class HandyFilterArt { GENRE, STUDIO }

@Serializable
data class HandyGefiltertZiel(
    val art: HandyFilterArt,
    val id: UUID,
    val name: String,
    /** Type of the library the genre/studio was opened from, if known. */
    val sammlungsTyp: CollectionType?,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        Text(toString())
    }
}
