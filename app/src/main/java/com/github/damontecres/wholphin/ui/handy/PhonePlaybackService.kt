package com.github.damontecres.wholphin.ui.handy

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.github.damontecres.wholphin.MainActivity
import timber.log.Timber

/**
 * Media3 promotes playback to a foreground service while the phone player is still visible.
 * The player page owns the session. Locking never starts another stream or transfers its position.
 */
@OptIn(UnstableApi::class)
class PhonePlaybackService : MediaSessionService() {
    private inner class LocalBinder : Binder() {
        val service get() = this@PhonePlaybackService
    }

    override fun onBind(intent: Intent?): IBinder? {
        val binder = super.onBind(intent)
        return if (intent?.action == BIND_PLAYER) LocalBinder() else binder
    }

    // Only the app attaches a session, through its private binder.
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = null

    private val taskRemoved = mutableMapOf<MediaSession, () -> Unit>()

    override fun onTaskRemoved(rootIntent: Intent?) {
        taskRemoved.values.toList().forEach { it() }
        pauseAllPlayersAndStopSelf()
    }

    private fun detach(session: MediaSession) {
        taskRemoved.remove(session)
        // Media3 may already have removed the released session. Never detach its successor.
        if (sessions.any { it === session }) removeSession(session)
        if (sessions.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java).cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            stopSelf()
        }
    }

    companion object {
        private const val BIND_PLAYER = "app.chilifin.BIND_PHONE_PLAYER"

        internal fun bind(
            context: Context,
            session: MediaSession,
            onRemoved: () -> Unit = {},
        ): AutoCloseable {
            val app = context.applicationContext
            val openPlayer =
                Intent(app, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
            session.setSessionActivity(
                PendingIntent.getActivity(app, 0, openPlayer, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            var closed = false
            var service: PhonePlaybackService? = null
            val connection =
                object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                        if (closed) return
                        val target = (binder as LocalBinder).service
                        try {
                            target.addSession(session)
                            target.taskRemoved[session] = onRemoved
                            service = target
                        } catch (e: IllegalArgumentException) {
                            // A backend change can release the session before Compose detaches it.
                            Timber.w(e, "Phone playback session no longer available")
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName) {
                        service = null
                    }
                }
            val intent = Intent(app, PhonePlaybackService::class.java).setAction(BIND_PLAYER)
            if (!app.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                Timber.w("Could not bind the phone playback service")
            }
            return AutoCloseable {
                if (!closed) {
                    closed = true
                    service?.detach(session)
                    app.unbindService(connection)
                }
            }
        }
    }
}
