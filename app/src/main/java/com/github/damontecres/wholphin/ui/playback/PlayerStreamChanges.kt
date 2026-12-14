package com.github.damontecres.wholphin.ui.playback

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.jellyfin.sdk.model.api.MediaStreamType

/** Recovery belongs to a stream request just like its limits, so menu input cannot undo it mid-flight. */
enum class StreamRetry { ALLOW_REMUX, TRANSCODE }

/** One stream request, including the choices a previous PlaybackInfo call has yet to confirm. */
data class StreamSelection(
    val audio: Int,
    val subtitle: Int,
    val bitrate: Long,
    val height: Int,
    val retry: StreamRetry? = null,
)

/**
 * The two track preferences have independent side effects in Room. Keep those writes in click
 * order. A playback request describes the whole stream, so only the newest one may reach the
 * player. Completing an earlier request cannot clear the new selection in either menu.
 */
internal class PlayerStreamChanges(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<PlaybackState>,
) {
    private var loading: Job? = null
    private var saving: Job? = null

    @Synchronized
    fun select(
        audio: Int?,
        subtitle: Int?,
        bitrate: Long?,
        height: Int?,
        retry: StreamRetry?,
        save: suspend (BaseItem, Int, MediaStreamType) -> Unit,
        applySelection: suspend (CurrentPlayback, StreamSelection) -> Unit,
    ): Job {
        val before = state.value
        val playback = before.currentPlayback ?: return Job().apply { complete() }
        val selection =
            StreamSelection(
                audio = audio ?: before.selectedAudio ?: playback.audioIndex,
                subtitle = subtitle ?: before.selectedSubtitle ?: playback.subtitleIndex,
                bitrate = bitrate ?: before.selectedBitrate,
                height = height ?: before.selectedHeight,
                retry = if (before.pendingSelection?.retry == StreamRetry.TRANSCODE) StreamRetry.TRANSCODE else retry ?: before.pendingSelection?.retry,
            )
        // MutableStateFlow keeps the old reference for equal values. Do not lose both requests
        // when a remote or a second tap immediately repeats the same selection.
        if (selection == before.pendingSelection) loading?.takeIf { it.isActive }?.let { return it }
        state.update { if (it.currentPlayback?.item === playback.item) it.copy(pendingSelection = selection) else it }
        loading?.cancel()
        if (audio != null || subtitle != null) {
            val previous = saving
            saving =
                scope.launchIO {
                    previous?.join()
                    if (state.value.currentPlayback?.item !== playback.item) return@launchIO
                    if (audio != null) save(playback.item, audio, MediaStreamType.AUDIO)
                    if (subtitle != null) save(playback.item, subtitle, MediaStreamType.SUBTITLE)
                }
        }
        val writes = saving
        val job =
            scope.launchIO(start = CoroutineStart.LAZY) {
                writes?.join()
                ensureActive()
                val current = state.value
                if (current.pendingSelection === selection && current.currentPlayback?.item === playback.item) {
                    applySelection(playback, selection)
                }
            }
        job.invokeOnCompletion {
            state.update { if (it.pendingSelection === selection) it.copy(pendingSelection = null) else it }
        }
        loading = job
        job.start()
        return job
    }

    /** Install a new track list and issue a single replacement under the same lock as menu input. */
    @Synchronized
    fun afterRefresh(block: (PlaybackState) -> Job): Job {
        val requested = state.value
        clear()
        return block(requested)
    }

    /** Invalidate an old answer even when a playlist contains the same movie twice. */
    @Synchronized
    fun clear() {
        loading?.cancel()
        loading = null
        state.update { it.copy(pendingSelection = null) }
    }
}
