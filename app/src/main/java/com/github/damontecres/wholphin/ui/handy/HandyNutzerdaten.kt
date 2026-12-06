package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI, not from Wholphin. Pages learn when the server changed
// watched state or resume positions (review finding K3 and leftovers of steps 2.3/2.4).

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import java.util.UUID
import javax.inject.Inject

/**
 * IDs of the items whose user data (watched, resume position) the server just changed for the
 * signed-in user. The server sends this after a stop report, after "mark as watched" etc., also
 * when the change was made on another device. Progress reports during playback do not trigger it.
 *
 * Subscribing and cancelling is safe because `FernsteuerungsVerbindung` keeps the websocket
 * subscribed for the whole process.
 */
@HiltViewModel
class HandyNutzerdatenViewModel
    @Inject
    constructor(
        private val api: ApiClient,
    ) : ViewModel() {
        val aenderungen: Flow<Set<UUID>> =
            api.webSocket
                .subscribe<UserDataChangedMessage>()
                .map { nachricht -> nachricht.data?.userDataList.orEmpty().map { it.itemId }.toSet() }
                .filter { it.isNotEmpty() }
    }
