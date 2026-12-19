package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Small data access for the browse pages that Wholphin's ViewModels only offer together with
// TV navigation: filter values (Wholphin's FilterOptionCache), favorite types, playlist edits
// (the same SDK calls as Wholphin's PlaylistViewModel).

import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.filter.FilterValueOption
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.services.FilterOptionCache
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.GetPersonsHandler
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.checkedPlaylistEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPersonsRequest
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/** Item types the favorites page offers, in this order (as Wholphin's favorites page, without music). */
val favoritenTypen =
    listOf(
        BaseItemKind.MOVIE,
        BaseItemKind.SERIES,
        BaseItemKind.EPISODE,
        BaseItemKind.VIDEO,
        BaseItemKind.BOX_SET,
        BaseItemKind.PLAYLIST,
        BaseItemKind.PERSON,
    )

@HiltViewModel
class HandyBrowseViewModel
    @Inject
    constructor(
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val filterOptionCache: FilterOptionCache,
        private val prefsStore: DataStore<AppPreferences>,
    ) : ViewModel() {
        val benutzerId: UUID? get() = serverRepository.currentUser?.id

        /** Possible values of a filter below [elternId] (null = whole server); empty on errors. */
        suspend fun filterWerte(
            elternId: UUID?,
            option: ItemFilterBy<*>,
        ): List<FilterValueOption> =
            withContext(WholphinDispatchers.IO) {
                festeWerte(option) ?: filterOptionCache.getFilterOptionValues(elternId, option)
            }

        suspend fun nochmalSchauen(): Boolean =
            withContext(WholphinDispatchers.IO) {
                prefsStore.data
                    .first()
                    .homePagePreferences.enableRewatchingNextUp
            }

        /** The types of [favoritenTypen] the user has at least one favorite of. */
        suspend fun favoritenVorhanden(): List<BaseItemKind> =
            withContext(WholphinDispatchers.IO) {
                coroutineScope {
                    favoritenTypen
                        .map { typ -> async { typ to hatFavoriten(typ) } }
                        .awaitAll()
                        .filter { it.second }
                        .map { it.first }
                }
            }

        private suspend fun hatFavoriten(typ: BaseItemKind): Boolean =
            if (typ == BaseItemKind.PERSON) {
                GetPersonsHandler
                    .execute(api, GetPersonsRequest(isFavorite = true, limit = 1, userId = benutzerId))
                    .content.items
                    .isNotEmpty()
            } else {
                GetItemsRequestHandler.countMatching(
                    api,
                    GetItemsRequest(
                        userId = benutzerId,
                        isFavorite = true,
                        recursive = true,
                        includeItemTypes = listOf(typ),
                        limit = 0,
                        enableTotalRecordCount = true,
                        enableUserData = false,
                    ),
                ) > 0
            }

        /** true if the user may change the playlist (owner or shared with edit rights). */
        suspend fun playlistBearbeitbar(playlistId: UUID): Boolean =
            withContext(WholphinDispatchers.IO) {
                val user = serverRepository.currentUser ?: return@withContext false
                try {
                    api.playlistsApi
                        .getPlaylistUser(playlistId, user.id)
                        .content.canEdit
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: InvalidStatusException) {
                    // 404: no permission entry for this user
                    if (ex.status != 404) Timber.w(ex, "ChiliFin: playlist permission %s", playlistId)
                    false
                } catch (ex: Exception) {
                    Timber.w(ex, "ChiliFin: playlist permission %s", playlistId)
                    false
                }
            }

        fun ausPlaylistEntfernen(
            playlistId: UUID,
            item: BaseItem,
            fertig: (Boolean) -> Unit,
        ) {
            schreiben(fertig) {
                val entry = checkedPlaylistEntry(api, playlistId, benutzerId, item.id, item.data.playlistItemId)
                api.playlistsApi.removeItemFromPlaylist(playlistId.toServerString(), listOf(entry))
            }
        }

        fun inPlaylistVerschieben(
            playlistId: UUID,
            item: BaseItem,
            index: Int,
            neuerIndex: Int,
            fertig: (Boolean) -> Unit,
        ) {
            schreiben(fertig) {
                val entry = checkedPlaylistEntry(api, playlistId, benutzerId, item.id, item.data.playlistItemId, index, neuerIndex)
                api.playlistsApi.moveItem(playlistId.toServerString(), entry, neuerIndex)
            }
        }

        private fun schreiben(
            fertig: (Boolean) -> Unit,
            aufruf: suspend () -> Unit,
        ) {
            viewModelScope.launch(WholphinDispatchers.IO) {
                val ok =
                    try {
                        aufruf()
                        true
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "ChiliFin: playlist change failed")
                        false
                    }
                withContext(kotlinx.coroutines.Dispatchers.Main) { fertig(ok) }
            }
        }
    }
