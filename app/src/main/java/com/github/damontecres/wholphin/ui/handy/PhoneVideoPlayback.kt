package com.github.damontecres.wholphin.ui.handy

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.PowerManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.github.damontecres.wholphin.MainActivity
import com.github.damontecres.wholphin.services.isReleased
import com.github.damontecres.wholphin.ui.playback.PlayerInstance

/** Activity-local ownership. An ON_PAUSE can arrive before Android reports the display as off. */
internal class PhoneVideoPlayback {
    private var current: Video? = null
    var keptOnStop = false
        private set

    val active: Boolean get() = current != null

    fun owns(player: Player?): Boolean = player != null && current?.player === player

    fun attach(context: Context, player: Player, offline: Boolean): AutoCloseable {
        current?.close()
        val video = Video(context, player, offline)
        current = video
        return AutoCloseable {
            if (current === video) {
                current = null
                keptOnStop = false
                video.close()
            }
        }
    }

    fun keepOnStop(activity: Activity): Boolean {
        val video = current ?: return false
        val locked =
            !activity.getSystemService(PowerManager::class.java).isInteractive ||
                activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        keptOnStop = locked && !activity.isFinishing && !activity.isChangingConfigurations && video.canContinue()
        return keptOnStop
    }

    internal var parkBeforeLogin: (() -> Unit)? = null

    fun onPictureInPictureExit() {
        if (!keptOnStop) current?.player?.takeUnless { it.isReleased }?.pause()
    }

    fun onStart() {
        keptOnStop = false
    }

    @OptIn(UnstableApi::class)
    private class Video(
        context: Context,
        val player: Player,
        offline: Boolean,
    ) : Player.Listener {
        private var played = false
        private val mpvWakeLock =
            if (player is ExoPlayer) {
                player.setHandleAudioBecomingNoisy(true)
                player.setWakeMode(if (offline) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
                null
            } else {
                context.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChiliFin:Video")
                    .apply { setReferenceCounted(false) }
            }

        private val app = context.applicationContext
        private val unplugged =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && !player.isReleased) player.pause()
                }
            }

        init {
            if (mpvWakeLock != null) {
                ContextCompat.registerReceiver(
                    app,
                    unplugged,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }
            player.addListener(this)
            onIsPlayingChanged(player.isPlaying)
        }

        // Preserve pauses and temporary rebuffering. Never start a still-loading title in the background.
        fun canContinue(): Boolean =
            played && !player.isReleased &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) played = true
            mpvWakeLock?.let {
                if (isPlaying && !it.isHeld) it.acquire()
                if (!isPlaying && it.isHeld) it.release()
            }
        }

        fun close() {
            player.removeListener(this)
            if (mpvWakeLock != null) app.unregisterReceiver(unplugged)
            if (mpvWakeLock?.isHeld == true) mpvWakeLock.release()
        }
    }
}

@Composable
internal fun PhoneVideoLifecycle(
    instance: PlayerInstance?,
    offline: Boolean,
    onBackground: () -> Unit,
) {
    val activity = LocalActivity.current as? MainActivity
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val background = rememberUpdatedState(onBackground)
    DisposableEffect(activity, lifecycle, instance, offline) {
        var video: AutoCloseable? = null
        var binding: AutoCloseable? = null
        fun detach() {
            binding?.close()
            binding = null
            video?.close()
            video = null
        }
        var parked = false
        val park = {
            if (!parked) {
                parked = true
                detach()
                background.value()
            }
        }
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        if (video == null && activity != null && instance != null && !instance.player.isReleased) {
                            video = activity.phoneVideo.attach(activity, instance.player, offline)
                            activity.phoneVideo.parkBeforeLogin = park
                            binding = instance.mediaSession?.let { PhonePlaybackService.bind(activity, it, park) }
                        }
                    }

                    Lifecycle.Event.ON_STOP -> {
                        if (activity == null || !activity.phoneVideo.keepOnStop(activity)) {
                            // A stopped activity may not dispose its composition until the next start.
                            park()
                        }
                    }

                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (activity?.phoneVideo?.parkBeforeLogin === park) activity.phoneVideo.parkBeforeLogin = null
            detach()
        }
    }
}
