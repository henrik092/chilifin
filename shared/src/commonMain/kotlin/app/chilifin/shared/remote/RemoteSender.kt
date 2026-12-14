package app.chilifin.shared.remote

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.TICKS_PER_SECOND
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import kotlin.coroutines.CoroutineContext

private const val TICKS_PER_MS = TICKS_PER_SECOND / 1000

/** Why a remote action failed. The UI shows a fixed text per value, never the server's message. */
enum class RemoteError {
    /** The server refused it (401/403): no permission for this device or the sign-in expired. */
    NOT_ALLOWED,

    /** No answer from the server. */
    UNREACHABLE,

    /** The target is no longer connected or no longer controllable. */
    TARGET_GONE,

    /** Any other answer of the server. */
    FAILED,
}

/** The devices that can be controlled, as the dialog shows them. */
data class RemoteTargetList(
    val loading: Boolean = false,
    val targets: List<RemoteTarget> = emptyList(),
    val error: RemoteError? = null,
)

/** What plays on the chosen target. [title] is null when nothing plays there. */
data class RemoteStatus(
    val reachable: Boolean,
    val itemId: String? = null,
    val title: String? = null,
    /** Episode name, for episodes only. */
    val episode: String? = null,
    val season: Int? = null,
    val episodeNumber: Int? = null,
    val durationSeconds: Double? = null,
    val paused: Boolean = true,
)

/**
 * Remote control of another device of the same account (web, phone, TV) from this one, through
 * Jellyfin's session API. One instance per signed-in [session]; a new account gets a new instance
 * and [close] ends this one, so nothing is ever sent with the wrong account.
 *
 * Threading: call everything from one thread (the UI thread) and give a [scope] whose dispatcher
 * runs on that thread. Network calls and JSON run on [io].
 *
 * - A target is one concrete session ([RemoteTarget.sessionId]); the selection never moves to
 *   another session on its own. Before sending, the server must confirm that this session still
 *   belongs to the account and is controllable: before every "play", and for other commands when
 *   the last confirmation is older than [confirmMillis] (one check per burst of quick commands).
 *   If the session is gone, signed out, taken over by another account or answers 404, nothing is
 *   sent and [error] says so; no other session of the device gets the command.
 * - Commands keep their order and none is dropped while the instance lives: they go through one
 *   queue, each with the selection it was made for.
 * - The shown state changes at once on an own pause or seek ([RemoteClock]); a status answer
 *   that was requested before a command was queued, or for an earlier selection, is dropped.
 * - The status is only read while someone calls [follow] (while the dialog is visible), every
 *   [pollMillis] and right after a burst of commands.
 */
class RemoteSender(
    private val session: Session,
    private val scope: CoroutineScope,
    private val now: () -> Long = monotonicMillis(),
    private val pollMillis: Long = 2_000,
    private val confirmMillis: Long = 1_000,
    private val io: CoroutineContext = Dispatchers.Default,
) {
    private val api get() = session.api
    private val ownDeviceId: String? get() = api.deviceInfo.id

    /** A chosen target. A new choice is a new object, even for the same session again. */
    private class Selection(val target: RemoteTarget) {
        val clock = RemoteClock()

        /** When the server last confirmed the session for this account (time of the request); null = unconfirmed. */
        var confirmedAt: Long? = null
    }

    private class Command(val selection: Selection, val confirmAlways: Boolean, val send: suspend (String) -> Unit)

    private val _targets = MutableStateFlow(RemoteTargetList())
    val targets: StateFlow<RemoteTargetList> = _targets.asStateFlow()

    private val selection = MutableStateFlow<Selection?>(null)
    private val _selected = MutableStateFlow<RemoteTarget?>(null)

    /** Chosen target, null = play on this PC. */
    val selected: StateFlow<RemoteTarget?> = _selected.asStateFlow()

    private val _status = MutableStateFlow<RemoteStatus?>(null)

    /** State of the chosen target; null until the first read. */
    val status: StateFlow<RemoteStatus?> = _status.asStateFlow()

    private val _error = MutableStateFlow<RemoteError?>(null)

    /** Result of the last command for the chosen target; null after a success. */
    val error: StateFlow<RemoteError?> = _error.asStateFlow()

    private val _pending = MutableStateFlow(0)

    /** Commands queued or being sent. */
    val pending: StateFlow<Int> = _pending.asStateFlow()

    private val queue = Channel<Command>(Channel.UNLIMITED)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null
    private var loading: Job? = null

    /** Increases with every queued command; a status read started before it is stale. */
    private var epoch = 0L
    private var closed = false

    /** Reads the controllable devices again; [quiet] keeps the old list visible meanwhile. */
    fun refreshTargets(quiet: Boolean = false) {
        if (closed || loading?.isActive == true) return
        if (!quiet) _targets.update { it.copy(loading = true, error = null) }
        loading = scope.launch {
            val result = runCatchingCancellable { remoteTargets(sessions(), session.userId, ownDeviceId) }
            if (closed) return@launch
            _targets.value = result.fold(
                onSuccess = { RemoteTargetList(targets = it) },
                onFailure = { RemoteTargetList(targets = _targets.value.targets, error = errorOf(it)) },
            )
        }
    }

    /** Chooses a target; null plays on this PC again. */
    fun select(target: RemoteTarget?) {
        if (closed) return
        val current = selection.value
        if (target?.sessionId != current?.target?.sessionId) {
            selection.value = target?.let(::Selection)
            _status.value = null
            _error.value = null
        }
        _selected.value = target
    }

    /** Follows the chosen target's state until cancelled (while the remote dialog is visible). */
    suspend fun follow() {
        selection.collectLatest { s ->
            if (s == null) return@collectLatest
            while (true) {
                if (_pending.value == 0) readStatus(s)
                withTimeoutOrNull(pollMillis) { wake.receive() }
            }
        }
    }

    /** Estimated position on the target in seconds. */
    fun positionSeconds(): Double = (selection.value?.clock?.position(now()) ?: 0L) / 1000.0

    /**
     * Starts [itemId] on the chosen target at [startSeconds] (0 = from the start). Returns false
     * if no target is chosen or the id is not a Jellyfin id; then nothing is sent.
     */
    fun play(itemId: String, startSeconds: Double): Boolean {
        val s = selection.value ?: return false
        val id = itemId.lowercase().toUUIDOrNull() ?: return false
        val ticks = (startSeconds.coerceAtLeast(0.0) * TICKS_PER_SECOND).toLong()
        // Starting something is checked right before it is sent, never from an earlier check.
        enqueue(s, confirmAlways = true) { sessionId ->
            api.sessionApi.play(
                sessionId = sessionId,
                playCommand = PlayCommand.PLAY_NOW,
                itemIds = listOf(id),
                startPositionTicks = ticks,
            )
        }
        return true
    }

    fun togglePause() {
        val s = selection.value ?: return
        val pausedNow = s.clock.isPaused()
        s.clock.pausedSet(!pausedNow, now())
        _status.update { it?.copy(paused = !pausedNow) }
        playstate(s, if (pausedNow) PlaystateCommand.UNPAUSE else PlaystateCommand.PAUSE)
    }

    fun seekTo(seconds: Double) {
        val s = selection.value ?: return
        val ms = (seconds.coerceAtLeast(0.0) * 1000).toLong()
        s.clock.seeked(ms, now())
        // The clock clamps to the known duration; send what it shows.
        playstate(s, PlaystateCommand.SEEK, s.clock.position(now()) * TICKS_PER_MS)
    }

    fun seekBy(deltaSeconds: Double) = seekTo(positionSeconds() + deltaSeconds)

    fun stop() = selection.value?.let { playstate(it, PlaystateCommand.STOP) }

    fun next() = selection.value?.let { playstate(it, PlaystateCommand.NEXT_TRACK) }

    fun previous() = selection.value?.let { playstate(it, PlaystateCommand.PREVIOUS_TRACK) }

    /** Ends this instance (account change, window closed). Commands not sent yet are dropped. */
    fun close() {
        if (closed) return
        closed = true
        queue.cancel()
        worker?.cancel()
        loading?.cancel()
        selection.value = null
        _selected.value = null
        _pending.value = 0
    }

    private fun playstate(s: Selection, command: PlaystateCommand, ticks: Long? = null) {
        val user = session.userId.toString()
        enqueue(s, confirmAlways = false) { sessionId ->
            api.sessionApi.sendPlaystateCommand(
                sessionId = sessionId,
                command = command,
                seekPositionTicks = ticks,
                controllingUserId = user,
            )
        }
    }

    private fun enqueue(s: Selection, confirmAlways: Boolean, send: suspend (String) -> Unit) {
        if (closed) return
        epoch++
        _pending.update { it + 1 }
        _error.value = null
        queue.trySend(Command(s, confirmAlways, send))
        if (worker == null) worker = scope.launch { for (c in queue) execute(c) }
    }

    private suspend fun execute(c: Command) {
        try {
            val result = deliver(c)
            if (selection.value === c.selection) _error.value = result
        } finally {
            _pending.update { (it - 1).coerceAtLeast(0) }
            // One status read after the last command of a burst.
            wake.trySend(Unit)
        }
    }

    /**
     * Sends [c] to the chosen session only, after the server confirmed that it still belongs to
     * this account; null on success. Never retried and never sent to another session: after a
     * 404 (session unknown) or any other failure the next command checks again.
     */
    private suspend fun deliver(c: Command): RemoteError? {
        val s = c.selection
        return try {
            if (c.confirmAlways || !confirmedRecently(s)) {
                val startedAt = now()
                if (remoteSessionOf(sessions(), s.target, session.userId, ownDeviceId) == null) {
                    s.confirmedAt = null
                    return RemoteError.TARGET_GONE
                }
                s.confirmedAt = startedAt
            }
            if (closed) return null
            withContext(io) { c.send(s.target.sessionId) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            s.confirmedAt = null
            errorOf(e)
        }
    }

    private fun confirmedRecently(s: Selection): Boolean = s.confirmedAt?.let { now() - it < confirmMillis } ?: false

    private suspend fun readStatus(s: Selection) {
        val startedAt = epoch
        val result = runCatchingCancellable { remoteSessionOf(sessions(), s.target, session.userId, ownDeviceId) }
        // A session that is gone or belongs to someone else is never trusted again without a new check.
        if (result.getOrNull() == null) s.confirmedAt = null
        // A newer selection, or a command queued meanwhile, makes this answer stale.
        if (closed || selection.value !== s || epoch != startedAt || _pending.value > 0) return
        result.onSuccess { show(s, it) }
            .onFailure { _status.value = (_status.value ?: RemoteStatus(reachable = false)).copy(reachable = false) }
    }

    private fun show(s: Selection, found: SessionInfoDto?) {
        if (found == null) {
            _status.value = RemoteStatus(reachable = false)
            return
        }
        val item = found.nowPlayingItem
        val durationMs = item?.runTimeTicks?.div(TICKS_PER_MS)
        val state = found.playState
        s.clock.report(
            item?.id?.toString(),
            (state?.positionTicks ?: 0L).coerceAtLeast(0L) / TICKS_PER_MS,
            state?.isPaused ?: true,
            durationMs,
            now(),
        )
        val series = item?.seriesName?.takeIf { it.isNotBlank() }
        _status.value = RemoteStatus(
            reachable = true,
            itemId = item?.id?.toString(),
            title = item?.let { series ?: it.name.orEmpty() },
            episode = item?.name?.takeIf { series != null },
            season = item?.parentIndexNumber?.takeIf { series != null },
            episodeNumber = item?.indexNumber?.takeIf { series != null },
            durationSeconds = durationMs?.div(1000.0),
            paused = s.clock.isPaused(),
        )
    }

    private suspend fun sessions(): List<SessionInfoDto> =
        withContext(io) { api.sessionApi.getSessions(controllableByUserId = session.userId).content }
}

internal fun errorOf(e: Throwable): RemoteError = when {
    e is InvalidStatusException && (e.status == 401 || e.status == 403) -> RemoteError.NOT_ALLOWED
    e is InvalidStatusException && (e.status == 400 || e.status == 404) -> RemoteError.TARGET_GONE
    e is InvalidStatusException -> RemoteError.FAILED
    else -> RemoteError.UNREACHABLE
}
