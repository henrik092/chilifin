package com.github.damontecres.wholphin.ui.playback

// ChiliFin: pop-out playback (picture-in-picture), Henrik's wish of 2026-12-06: "Pop-out-Wiedergabe,
// wenn ich die App raustappe". Leaving the app while a video plays moves it into a small window
// (phone and TV). Own file, not from Wholphin.

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import timber.log.Timber
import kotlin.math.roundToInt

object PopOut {
    /** true while the activity is shown as a small window. Read by the player pages to hide their controls. */
    var imFenster by mutableStateOf(false)
        private set

    /** Parameters of the player that may pop out right now; null = nothing plays. */
    @Volatile
    private var params: PictureInPictureParams? = null

    fun unterstuetzt(activity: Activity): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /**
     * Called from [Activity.onUserLeaveHint] (home button, home gesture, switching apps).
     * Android 12 and later enter the window by themselves (auto enter), see [PopOutMoeglich].
     */
    fun beimVerlassen(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val p = params ?: return
        try {
            activity.enterPictureInPictureMode(p)
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "pop-out: could not enter picture-in-picture")
        } catch (e: IllegalStateException) {
            Timber.w(e, "pop-out: could not enter picture-in-picture")
        }
    }

    /** Called from [Activity.onPictureInPictureModeChanged]. */
    fun fensterGeaendert(imFenster: Boolean) {
        this.imFenster = imFenster
    }

    internal fun setzen(
        activity: Activity,
        spielt: Boolean,
        videoSize: VideoSize,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val builder = PictureInPictureParams.Builder()
        seitenverhaeltnis(videoSize)?.let { builder.setAspectRatio(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(spielt)
            builder.setSeamlessResizeEnabled(true)
        }
        val neu = builder.build()
        params = if (spielt) neu else null
        try {
            activity.setPictureInPictureParams(neu)
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "pop-out: rejected parameters")
        } catch (e: IllegalStateException) {
            Timber.w(e, "pop-out: rejected parameters")
        }
    }

    /** Player pages that are open right now (see [PopOutMoeglich]). */
    private var offeneSpieler = 0

    internal fun anmelden() {
        offeneSpieler++
    }

    internal fun loesen(activity: Activity) {
        offeneSpieler--
        params = null
        // Playback ended or was stopped while in the window: the player page is gone and the
        // window would show the pages behind it. Close the window instead, as if the user had.
        // Delayed so a player page that replaces this one (next item) can register first.
        activity.window?.decorView?.postDelayed({
            if (offeneSpieler == 0 && imFenster && !activity.isFinishing) {
                activity.moveTaskToBack(false)
            }
        }, 500)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                activity.setPictureInPictureParams(
                    PictureInPictureParams.Builder().setAutoEnterEnabled(false).build(),
                )
            } catch (e: IllegalStateException) {
                Timber.w(e, "pop-out: could not reset parameters")
            }
        }
    }

    /** Android allows aspect ratios between 1:2.39 and 2.39:1; null = let the system decide. */
    internal fun seitenverhaeltnis(videoSize: VideoSize): Rational? {
        val breite = videoSize.width * videoSize.pixelWidthHeightRatio
        val hoehe = videoSize.height.toFloat()
        if (breite <= 0f || hoehe <= 0f) return null
        // Rounded to 1/10000; values that round outside the allowed range get the exact limits.
        val gerundet = (breite / hoehe * 10_000).roundToInt()
        return when {
            gerundet >= 23_900 -> Rational(239, 100)
            gerundet <= 4_184 -> Rational(100, 239)
            else -> Rational(gerundet, 10_000)
        }
    }
}

/**
 * Lets the activity pop out into a small window while [player] plays. Place it once on a player
 * page; leaving the page turns it off again.
 */
@Composable
fun PopOutMoeglich(player: Player) {
    val activity = LocalActivity.current ?: return
    if (!remember(activity) { PopOut.unterstuetzt(activity) }) return
    var spielt by remember(player) { mutableStateOf(player.isPlaying) }
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    spielt = isPlaying
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    videoSize = size
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    DisposableEffect(activity, spielt, videoSize) {
        PopOut.setzen(activity, spielt, videoSize)
        onDispose { }
    }
    DisposableEffect(activity) {
        PopOut.anmelden()
        onDispose { PopOut.loesen(activity) }
    }
}
