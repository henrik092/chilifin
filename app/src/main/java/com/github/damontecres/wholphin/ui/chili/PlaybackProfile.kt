package com.github.damontecres.wholphin.ui.chili

// ChiliFin's own file, not from Wholphin.
// The account playback profile for the UI: a CompositionLocal with the explicit choices of the
// signed-in account, a select function for explicit edits and the sync status. The host keeps it
// fresh while the app is visible: on start, when returning to the foreground, when the network
// comes back, every 60 seconds and right after each choice.

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chilifin.shared.profile.PlaybackSync
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppClickablePreference
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * [values]: sparse explicit overrides of the signed-in account (PlayerPolicy wire format), empty
 * without an account. [select] applies explicit user choices; it does nothing without an account.
 */
@Immutable
class PlaybackProfile(
    val values: Map<String, String> = emptyMap(),
    val failed: Boolean = false,
    val pending: Boolean = false,
    /** True when a signed-in session owns this profile, so choices are stored for the account */
    val active: Boolean = false,
    private val onSelect: (Map<String, String>) -> Unit = {},
    private val onRetry: () -> Unit = {},
) {
    fun select(changes: Map<String, String>) = onSelect(changes)

    /** Try to upload or read again now, e.g. from a "not synced" status row */
    fun retry() = onRetry()
}

val LocalPlaybackProfile = compositionLocalOf { PlaybackProfile() }

/** Settings row with the sync status of the account's playback settings; a click retries now. */
val PlaybackProfileStatus = AppClickablePreference<AppPreferences>(title = R.string.chili_profile_title)

private const val REFRESH_MS = 60_000L

@Composable
fun PlaybackProfileHost(
    service: PlaybackProfileService,
    content: @Composable () -> Unit,
) {
    val current by service.serverRepository.current.collectAsState()
    val sync = remember(current) { service.syncFor(current) }
    val profile =
        key(sync) {
            if (sync == null) {
                remember { PlaybackProfile() }
            } else {
                val values by sync.values.collectAsState()
                val failed by sync.failed.collectAsState()
                val pending by sync.pending.collectAsState()
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                val context = LocalContext.current
                LaunchedEffect(lifecycle) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { keepFresh(sync, lifecycle, context) }
                }
                // Bound to this session's sync: a late tap from an old screen cannot reach another account.
                val select = remember { { changes: Map<String, String> -> service.select(changes, sync); Unit } }
                val retry = remember { { service.refreshNow(sync) } }
                remember(values, failed, pending) { PlaybackProfile(values, failed, pending, true, select, retry) }
            }
        }
    CompositionLocalProvider(LocalPlaybackProfile provides profile, content = content)
}

/** Refreshes now, then on each signal (foreground, network back) or after [REFRESH_MS]. */
private suspend fun keepFresh(
    sync: PlaybackSync,
    lifecycle: Lifecycle,
    context: Context,
) = coroutineScope {
    val signals = Channel<Unit>(Channel.CONFLATED)
    launch {
        // Multi-window and picture-in-picture may stay started while paused; resuming is a new look.
        lifecycle.currentStateFlow.drop(1).collect { if (it == Lifecycle.State.RESUMED) signals.trySend(Unit) }
    }
    launch { onNetworkBack(context) { signals.trySend(Unit) } }
    while (true) {
        sync.refresh()
        withTimeoutOrNull(REFRESH_MS) { signals.receive() }
    }
}

/** Calls [signal] whenever a default network becomes available, until cancelled. */
private suspend fun onNetworkBack(
    context: Context,
    signal: () -> Unit,
) {
    val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
    val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = signal()
        }
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            connectivity.registerDefaultNetworkCallback(callback)
        } else {
            connectivity.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
        }
    } catch (e: RuntimeException) { // not a coroutine: platform call, the timer still retries
        Timber.w(e, "ChiliFin: no network callback for the playback profile")
        return
    }
    try {
        awaitCancellation()
    } finally {
        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (e: IllegalArgumentException) { // not a coroutine: platform call, already unregistered
            Timber.v(e, "ChiliFin: network callback already gone")
        }
    }
}

/**
 * The edit function for a settings row of [pref]: account fields go to the account profile (as an
 * explicit choice, read from [shown] with the edit applied), all other rows to [device].
 */
fun PlaybackProfile.editor(
    pref: AppPreference<AppPreferences, *>,
    shown: AppPreferences,
    device: ((AppPreferences) -> AppPreferences) -> Unit,
): ((AppPreferences) -> AppPreferences) -> Unit =
    { block ->
        val changes = if (active) PlaybackProfileMapping.changes(pref, block(shown)) else null
        if (changes != null) select(changes) else device(block)
    }

/** Short status of the account profile for settings pages, null without an account */
@Composable
fun PlaybackProfile.statusText(): String? =
    when {
        !active -> null
        failed && pending -> stringResource(R.string.chili_profile_status_offline_pending)
        failed -> stringResource(R.string.chili_profile_status_failed)
        pending -> stringResource(R.string.chili_profile_status_pending)
        else -> stringResource(R.string.chili_profile_status_synced)
    }
