package com.github.damontecres.wholphin.ui.handy

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.github.damontecres.wholphin.R
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun returnPosition(sample: Long?, ready: Boolean, requested: Long): Long =
    sample?.takeIf { it > 0 || (it == 0L && ready) } ?: requested.coerceAtLeast(0)

internal fun HandyDownload.returnIdentity() = "$serverId/$userId/$itemId/$erstelltAm"

private const val lifetimeMs = 12 * 60 * 60 * 1000L

/** Only a paused page can survive process death. Never persist URLs, credentials or a play command. */
@Serializable
internal data class PausedVideo(
    val owner: String,
    val savedAt: Long,
    val title: String?,
    val stream: HandyZiel.Abspielen? = null,
    val download: HandyZiel.OfflineAbspielen? = null,
    val queue: HandyZiel.AbspielenListe? = null,
) : HandyZiel.SpielerZiel {
    fun remaining(now: Long): Long = lifetimeMs - (now - savedAt)

    fun validFor(account: String, now: Long): Boolean =
        owner == account && remaining(now) in 1..lifetimeMs && listOfNotNull(stream, download, queue).size == 1

    fun target(): HandyZiel.SpielerZiel =
        stream?.copy(nr = neueNr()) ?: download?.copy(nr = neueNr()) ?: checkNotNull(queue).copy(nr = neueNr())
}

internal class PhoneVideoReturn(context: Context, val owner: String) {
    private val prefs = context.getSharedPreferences("phone_video_return", Context.MODE_PRIVATE)

    private val key = if (owner == "offline") "offline" else "paused"

    fun save(video: PausedVideo) {
        prefs.edit().putString(key, Json.encodeToString(video)).apply()
    }

    fun clear() {
        prefs.edit().remove(key).apply()
    }

    fun read(): PausedVideo? {
        val raw = prefs.getString(key, null) ?: return null
        val video = try {
            Json.decodeFromString<PausedVideo>(raw)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (video != null && video.validFor(owner, System.currentTimeMillis())) return video
        clear()
        return null
    }
}

@Composable
internal fun PausedPlayer(video: PausedVideo, onClose: () -> Unit, onPlay: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(video, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(video.remaining(System.currentTimeMillis()).takeIf { it in 1..lifetimeMs } ?: 0L)
            onClose()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ZurueckKnopf(onClose, Modifier.align(Alignment.TopStart))
        Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            video.title?.let {
                Text(
                    it, color = Color.White, style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            val position = video.stream?.takeUnless { it.fortsetzen }?.positionMs ?: video.download?.resumeMs
            position?.let { Text(zeitText(it), Modifier.padding(12.dp), color = Color.White) }
            Button(onClick = onPlay) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.handy_play))
            }
        }
    }
}
