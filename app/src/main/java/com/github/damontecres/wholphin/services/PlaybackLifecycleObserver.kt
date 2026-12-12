package com.github.damontecres.wholphin.services

import android.app.Activity
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.github.damontecres.wholphin.MainActivity
import dagger.hilt.android.scopes.ActivityRetainedScoped
import javax.inject.Inject

/**
 * Observes the activity lifecycle in order to pause/resume/stop playback
 */
@ActivityRetainedScoped
class PlaybackLifecycleObserver
    @Inject
    constructor(
        private val navigationManager: NavigationManager,
        private val playerFactory: PlayerFactory,
        private val themeSongPlayer: ThemeSongPlayer,
    ) : DefaultLifecycleObserver {
        private var wasPlaying: Boolean? = null

        override fun onStart(owner: LifecycleOwner) {
            wasPlaying = null
        }

        override fun onResume(owner: LifecycleOwner) {
            if (wasPlaying == true) {
                playerFactory.currentPlayer?.let {
                    if (!it.isReleased) it.play()
                }
            }
        }

        override fun onPause(owner: LifecycleOwner) {
            // The phone page decides on STOP, once the lock state is known. A pause here
            // would interrupt sound before the screen goes dark and again on unlocking.
            if ((owner as? MainActivity)?.phoneVideo?.owns(playerFactory.currentPlayer) == true ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (owner as? Activity)?.isInPictureInPictureMode == true)
            ) {
                themeSongPlayer.stop()
                wasPlaying = null
                return
            }
            playerFactory.currentPlayer?.let {
                wasPlaying = it.isPlaying
                it.pause()
            }
            themeSongPlayer.stop()
        }

        override fun onStop(owner: LifecycleOwner) {
            themeSongPlayer.stop()
        }
    }
