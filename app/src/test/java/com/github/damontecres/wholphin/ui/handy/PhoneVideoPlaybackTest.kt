package com.github.damontecres.wholphin.ui.handy

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.github.damontecres.wholphin.MainActivity
import com.github.damontecres.wholphin.mpv.MpvPlayer
import com.github.damontecres.wholphin.services.PlaybackLifecycleObserver
import com.github.damontecres.wholphin.services.PlayerFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PhoneVideoPlaybackTest {
    private val video = PhoneVideoPlayback()

    private fun player(playing: Boolean = true): ExoPlayer =
        mockk<ExoPlayer>(relaxed = true) {
            every { isPlaying } returns playing
            every { playbackState } returns Player.STATE_READY
            every { isReleased } returns false
        }

    @Test
    fun leavingPictureInPicturePausesOnlyTheAttachedVideo() {
        val player = player()
        video.attach(RuntimeEnvironment.getApplication(), player, offline = false).use {
            video.onPictureInPictureExit()
        }
        video.onPictureInPictureExit()
        verify(exactly = 1) { player.pause() }
        verify(exactly = 0) { player.play() }
    }

    @Test
    fun fullScreenAndPopOutNeverPauseSeekOrRestartAtLockOrUnlock() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val power = shadowOf(activity.getSystemService(PowerManager::class.java))
        val owner = mockk<MainActivity>()
        every { owner.phoneVideo } returns video
        val player = player()
        val factory = mockk<PlayerFactory>()
        every { factory.currentPlayer } returns player
        val observer = PlaybackLifecycleObserver(mockk(), factory, mockk(relaxed = true))
        video.attach(activity, player, offline = false).use {
            for (pip in listOf(false, true)) {
                every { owner.isInPictureInPictureMode } returns pip
                power.setIsInteractive(true)
                observer.onPause(owner)
                power.setIsInteractive(false)
                observer.onStop(owner)
                assertTrue(video.keepOnStop(activity))
                power.setIsInteractive(true)
                assertTrue(video.keptOnStop)
                video.onStart()
                observer.onStart(owner)
                observer.onResume(owner)
                assertFalse(video.keptOnStop)
            }
        }
        verify { player.setWakeMode(C.WAKE_MODE_NETWORK) }
        verify(exactly = 0) {
            player.pause()
            player.play()
            player.seekTo(any<Long>())
            player.stop()
            player.release()
        }
        assertFalse(video.owns(player))
        // An unrelated player still follows the activity's old pause rule.
        every { owner.isInPictureInPictureMode } returns false
        observer.onPause(owner)
        verify(exactly = 1) { player.pause() }
    }

    @Test
    fun downloadStaysPausedAndAnInteractiveStopOrExplicitExitIsNotALock() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val keyguard = shadowOf(activity.getSystemService(KeyguardManager::class.java))
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        val player = player()
        video.attach(activity, player, offline = true).use {
            every { player.isPlaying } returns false
            every { player.playWhenReady } returns false
            keyguard.setKeyguardLocked(true)
            assertTrue(video.keepOnStop(activity))
            video.onStart()
            keyguard.setKeyguardLocked(false)
            assertFalse(video.keepOnStop(activity))
            keyguard.setKeyguardLocked(true)
            activity.finish()
            assertFalse(video.keepOnStop(activity))
        }
        verify { player.setWakeMode(C.WAKE_MODE_LOCAL) }
        verify(exactly = 0) { player.play() }
    }

    @Test
    fun aPendingStartCannotEscapeButRebufferingAfterPlaybackCanContinue() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val player = player(playing = false)
        val listener = slot<Player.Listener>()
        every { player.addListener(capture(listener)) } returns Unit
        every { player.playbackState } returns Player.STATE_BUFFERING
        val first = video.attach(activity, player, offline = false)
        assertFalse(video.keepOnStop(activity))
        listener.captured.onIsPlayingChanged(true)
        listener.captured.onIsPlayingChanged(false)
        assertTrue(video.keepOnStop(activity))
        every { player.playbackState } returns Player.STATE_ENDED
        assertFalse(video.keepOnStop(activity))
        val replacement = player()
        video.attach(activity, replacement, offline = false).use {
            first.close()
            assertTrue(video.owns(replacement))
            assertTrue(video.keepOnStop(activity))
        }
        assertFalse(video.keptOnStop)
    }

    @Test
    fun mpvPausesOnHeadphoneDisconnectAndReleasesItsLockWithoutAPlayerCallback() {
        val app = RuntimeEnvironment.getApplication()
        val player = mockk<MpvPlayer>(relaxed = true)
        every { player.isPlaying } returns true
        every { player.isReleased } returns false
        val registration = video.attach(app, player, offline = false)
        val wakeLock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(wakeLock.isHeld)
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
        verify(exactly = 1) { player.pause() }
        registration.close()
        assertFalse(wakeLock.isHeld)
    }

    @Test
    fun serviceAttachesExistingSessionAndStopsOnTaskDismissal() {
        val app = RuntimeEnvironment.getApplication()
        val controller = Robolectric.buildService(PhonePlaybackService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent(app, PhonePlaybackService::class.java).setAction("app.chilifin.BIND_PHONE_PLAYER"))
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PhonePlaybackService::class.java), binder)
        val player = ExoPlayer.Builder(app).build()
        // Advertise a prepared item to Media3 without opening a file or producing audio.
        player.setMediaItem(MediaItem.fromUri("file:///synthetic.mp4"))
        player.playWhenReady = true
        val ready =
            object : ForwardingSimpleBasePlayer(player) {
                override fun getState(): State = super.getState().buildUpon().setPlaybackState(Player.STATE_READY).build()
            }
        val session = MediaSession.Builder(app, ready).build()
        try {
            var removed = false
            PhonePlaybackService.bind(app, session) { removed = true }.use {
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(listOf(session), service.sessions)
                assertTrue(player.playWhenReady)
                assertTrue(shadowOf(service).isLastForegroundNotificationAttached)
                service.onTaskRemoved(null)
                assertTrue(removed)
                assertFalse(player.playWhenReady)
            }
            assertTrue(service.sessions.isEmpty())
            assertTrue(shadowOf(service).isForegroundStopped)
            assertFalse(player.isReleased)
        } finally {
            session.release()
            player.release()
            controller.destroy()
        }
    }
}
