package app.chilifin.desktop.discover

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import app.chilifin.desktop.remote.SwingUi
import app.chilifin.desktop.ui.AppState
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.discover.DiscoverService
import app.chilifin.shared.discover.JdkSeerrTransport
import app.chilifin.shared.discover.SeerrConnection
import app.chilifin.shared.discover.SeerrDetails
import app.chilifin.shared.discover.SeerrDeviceLogins
import app.chilifin.shared.discover.SeerrHttpException
import app.chilifin.shared.discover.SeerrLogin
import app.chilifin.shared.discover.SeerrMediaType
import app.chilifin.shared.discover.SeerrProblem
import app.chilifin.shared.discover.SeerrRequestOffer
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRequestRules
import app.chilifin.shared.discover.SeerrRow
import app.chilifin.shared.discover.SeerrSetup
import app.chilifin.shared.discover.SeerrSource
import app.chilifin.shared.discover.SeerrTitle
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The Seerr connection as the pages see it. */
sealed interface DiscoverConnection {
    /** Not looked for yet: nothing is sent before the user opens Discover or asks Seerr. */
    data object Idle : DiscoverConnection
    data object Connecting : DiscoverConnection
    data object NotConfigured : DiscoverConnection
    data class Failed(val problem: SeerrProblem, val source: SeerrSource?) : DiscoverConnection
    data class Ready(val connection: SeerrConnection) : DiscoverConnection
}

/** Something loaded from Seerr. */
sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data class Ready<T>(val value: T) : Loaded<T>
    data class Failed(val problem: SeerrProblem) : Loaded<Nothing>
}

/** A Seerr search for [query]. */
data class SeerrSearch(val query: String, val result: Loaded<List<SeerrTitle>>)

enum class LibraryLookup { NONE, LOOKING, NOT_FOUND }

/**
 * The open detail dialog. [token] tells answers for an earlier dialog apart; [connection] is the
 * sign-in the dialog was loaded with: only while it is still the ready one can it request.
 */
data class DiscoverDetail(
    val title: SeerrTitle,
    val details: Loaded<SeerrDetails> = Loaded.Loading,
    val is4k: Boolean = false,
    val picked: Set<Int> = emptySet(),
    val confirming: Boolean = false,
    val sending: Boolean = false,
    val result: SeerrRequestResult? = null,
    val requestProblem: SeerrProblem? = null,
    val library: LibraryLookup = LibraryLookup.NONE,
    internal val token: Any = Any(),
    internal val connection: SeerrConnection? = null,
)

/**
 * Discover (Seerr) of one signed-in account: connection, lists, searches, the detail dialog and
 * requests. Created per session and closed on an account change ([rememberDesktopDiscover]); its
 * answers never reach another account. State changes run on [ui]; network on [io].
 *
 * Nothing goes to Seerr until the user opens Discover or clicks "Search Seerr"; details load on
 * a click, a request only after the confirmation in the dialog. Every load gets its own token: a
 * newer load, [retry], a new sign-in or [close] cancels the older one, and an answer that still
 * arrives late (an older search or list load, another title, an old sign-in) changes nothing,
 * not even a 401 of it (it cannot drop a sign-in that works again).
 */
class DesktopDiscover(
    private val service: DiscoverService,
    /** Seerr's language for titles and overviews ("de", "en"). */
    private val language: String,
    /** Looks a Jellyfin id up in the signed-in account; null if it is not there. */
    private val findInLibrary: suspend (String) -> MediaItem?,
    ui: CoroutineContext = SwingUi,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ui)
    private var closed = false

    private val _connection = MutableStateFlow<DiscoverConnection>(DiscoverConnection.Idle)
    val connection: StateFlow<DiscoverConnection> = _connection.asStateFlow()

    private val _rows = MutableStateFlow<Map<SeerrRow, Loaded<List<SeerrTitle>>>>(emptyMap())
    val rows: StateFlow<Map<SeerrRow, Loaded<List<SeerrTitle>>>> = _rows.asStateFlow()

    /** One search field: its result, the running search and that search's token. */
    private class SearchSlot {
        val state = MutableStateFlow<SeerrSearch?>(null)
        var job: Job? = null
        var token: Any? = null

        fun clear() {
            job?.cancel()
            job = null
            token = null
            state.value = null
        }
    }

    private val page = SearchSlot()
    private val tab = SearchSlot()

    /** The search on the Discover page. */
    val pageSearch: StateFlow<SeerrSearch?> = page.state.asStateFlow()

    /** The Seerr part of the Search tab. */
    val tabSearch: StateFlow<SeerrSearch?> = tab.state.asStateFlow()

    private val _detail = MutableStateFlow<DiscoverDetail?>(null)
    val detail: StateFlow<DiscoverDetail?> = _detail.asStateFlow()

    private var connecting: Deferred<SeerrConnection?>? = null
    private var attemptToken: Any? = null
    private var rowsFor: SeerrConnection? = null
    private var rowsToken: Any? = null
    private var rowsJob: Job? = null
    private var detailJob: Job? = null
    private var requestJob: Job? = null

    private val ready: SeerrConnection? get() = (_connection.value as? DiscoverConnection.Ready)?.connection

    // ------------------------------------------------------------ connection

    /** The Discover page was opened: connect if not done yet, then load the lists once. */
    fun open() {
        if (closed) return
        scope.launch { connected()?.let { loadRows(it, force = false) } }
    }

    /** "Try again": a new connection attempt, then fresh lists. */
    fun retry() {
        if (closed) return
        reset(DiscoverConnection.Idle)
        open()
    }

    /** Only from the sign-in form. The password is not kept beyond this call. */
    fun signIn(login: SeerrLogin) {
        if (closed || _connection.value == DiscoverConnection.Connecting) return
        reset(DiscoverConnection.Connecting)
        val attempt = attempt(SeerrSource.MANUAL) { service.signIn(login) }
        scope.launch { attempt.await()?.let { loadRows(it, force = true) } }
    }

    /** Forgets a sign-in made on this device (a server-provided one comes back with [retry]). */
    fun signOut() {
        val current = ready ?: return
        reset(DiscoverConnection.NotConfigured)
        scope.launch { withContext(io) { service.forget(current) } }
    }

    /** Stops everything of the current connection; answers still on their way are dropped. */
    private fun reset(state: DiscoverConnection) {
        connecting?.cancel()
        connecting = null
        attemptToken = null
        rowsJob?.cancel()
        rowsJob = null
        rowsToken = null
        rowsFor = null
        page.clear()
        tab.clear()
        closeDetails()
        _rows.value = emptyMap()
        _connection.value = state
    }

    /** The ready connection; connects first if needed. One attempt at a time; null if none. */
    private suspend fun connected(): SeerrConnection? {
        ready?.let { return it }
        connecting?.let { if (it.isActive) return it.await() }
        if (_connection.value !is DiscoverConnection.Idle) return null
        _connection.value = DiscoverConnection.Connecting
        return attempt(null) { service.connect() }.await()
    }

    /** A connection attempt; its outcome only counts while no [reset] came in between. */
    private fun attempt(source: SeerrSource?, call: suspend () -> SeerrSetup): Deferred<SeerrConnection?> {
        val token = Any()
        attemptToken = token
        val attempt = scope.async {
            val setup = try {
                withContext(io) { call() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SeerrSetup.Failed(DiscoverService.problemOf(e), source)
            }
            if (closed || attemptToken !== token) null else apply(setup)
        }
        connecting = attempt
        return attempt
    }

    private fun apply(setup: SeerrSetup): SeerrConnection? {
        _connection.value = when (setup) {
            SeerrSetup.NotConfigured -> DiscoverConnection.NotConfigured
            is SeerrSetup.Failed -> DiscoverConnection.Failed(setup.problem, setup.source)
            is SeerrSetup.Ready -> DiscoverConnection.Ready(setup.connection)
        }
        return (setup as? SeerrSetup.Ready)?.connection
    }

    /** Seerr rejected the session (cookie expired, key withdrawn): sign in again, nothing else. */
    private fun lost(connection: SeerrConnection, e: Throwable) {
        if (e !is SeerrHttpException || (e.status != 401 && e.status != 403) || ready !== connection) return
        reset(DiscoverConnection.Failed(SeerrProblem.SIGN_IN, connection.source))
        if (connection.source == SeerrSource.MANUAL) scope.launch { withContext(io) { service.forget(connection) } }
    }

    /**
     * Runs [block] on [io]. Null when the answer is no longer wanted ([current] turned false while
     * it ran): then it changes nothing, and a rejected session of it does not count either.
     */
    private suspend fun <T> load(connection: SeerrConnection, current: () -> Boolean, block: suspend () -> T): Loaded<T>? {
        val result: Loaded<T> = try {
            Loaded.Ready(withContext(io) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (closed || !current()) return null
            lost(connection, e)
            Loaded.Failed(DiscoverService.problemOf(e))
        }
        return result.takeIf { !closed && current() }
    }

    // ------------------------------------------------------------ lists

    private fun loadRows(connection: SeerrConnection, force: Boolean) {
        if (closed || ready !== connection || (!force && rowsFor === connection)) return
        rowsJob?.cancel()
        val token = Any()
        rowsToken = token
        rowsFor = connection
        val current = { rowsToken === token && ready === connection }
        _rows.value = SeerrRow.entries.associateWith { Loaded.Loading }
        rowsJob = scope.launch {
            SeerrRow.entries.forEach { row ->
                // A rejected session of an earlier row ends this load: send no more with it.
                if (!current()) return@launch
                launch {
                    val result = load(connection, current) { service.row(connection, row, language) } ?: return@launch
                    _rows.value = _rows.value + (row to result)
                }
            }
        }
    }

    /** Loads the lists again (after an error); answers of the earlier load are dropped. */
    fun reloadRows() {
        val connection = ready ?: return
        loadRows(connection, force = true)
    }

    // ------------------------------------------------------------ search

    /** Search on the Discover page, from Enter or the button. */
    fun searchPage(query: String) = search(query, page)

    fun clearPageSearch() = page.clear()

    /** "Search Seerr for …" in the Search tab: an explicit click for the text typed there. */
    fun searchFromTab(query: String) = search(query, tab)

    private fun search(query: String, slot: SearchSlot) {
        slot.clear()
        val text = query.trim()
        if (closed || text.isEmpty()) return
        val token = Any()
        slot.token = token
        slot.state.value = SeerrSearch(text, Loaded.Loading)
        slot.job = scope.launch {
            val connection = connected()
            if (slot.token !== token) return@launch
            if (connection == null) {
                // Not set up or failed: the section shows the connection state instead.
                slot.token = null
                slot.state.value = null
                return@launch
            }
            // Only the latest search of this slot, on the same connection, may show up.
            val result = load(connection, { slot.token === token && ready === connection }) {
                service.search(connection, text, language)
            } ?: return@launch
            slot.state.value = SeerrSearch(text, result)
        }
    }

    // ------------------------------------------------------------ details and request

    /** Opens the detail dialog; the details load now (a click of the user). */
    fun showDetails(title: SeerrTitle) {
        val connection = ready ?: return
        closeDetails()
        val shown = DiscoverDetail(title, connection = connection)
        _detail.value = shown
        detailJob = scope.launch { loadDetails(connection, shown.token, title) }
    }

    private suspend fun loadDetails(connection: SeerrConnection, token: Any, title: SeerrTitle) {
        val result = load(connection, { _detail.value?.token === token && ready === connection }) {
            service.details(connection, title.type, title.id, language)
        } ?: return
        update(token, connection) { current ->
            val details = (result as? Loaded.Ready)?.value
            // As Wholphin: on the first load 4K is preselected only when normal requests are not allowed.
            val is4k = if (details != null && current.details !is Loaded.Ready) startWith4k(connection, details) else current.is4k
            val open = details?.seasonStates(is4k)?.filter { it.selectable }?.map { it.number }?.toSet().orEmpty()
            current.copy(details = result, is4k = is4k, picked = current.picked.intersect(open))
        }
    }

    private fun startWith4k(connection: SeerrConnection, details: SeerrDetails): Boolean {
        val type = details.title.type
        return !connection.user.mayRequest(type, false) && connection.user.mayRequest(type, true) &&
            SeerrRequestRules.fourKEnabled(connection.settings, type)
    }

    fun closeDetails() {
        requestJob?.cancel()
        requestJob = null
        detailJob?.cancel()
        detailJob = null
        _detail.value = null
    }

    fun set4k(on: Boolean) = edit { if (it.sending) it else it.copy(is4k = on, picked = emptySet(), confirming = false, result = null, requestProblem = null) }

    fun toggleSeason(number: Int) = edit { d ->
        val details = (d.details as? Loaded.Ready)?.value ?: return@edit d
        if (d.sending || details.seasonStates(d.is4k).none { it.number == number && it.selectable }) return@edit d
        d.copy(picked = if (number in d.picked) d.picked - number else d.picked + number, confirming = false, result = null)
    }

    /** All selectable seasons on, or off again if they all are on. */
    fun toggleAllSeasons() = edit { d ->
        val details = (d.details as? Loaded.Ready)?.value ?: return@edit d
        if (d.sending) return@edit d
        val open = details.seasonStates(d.is4k).filter { it.selectable }.map { it.number }.toSet()
        d.copy(picked = if (d.picked.containsAll(open)) d.picked - open else d.picked + open, confirming = false, result = null)
    }

    /** What the request button offers right now for the dialog. */
    fun offer(d: DiscoverDetail): SeerrRequestOffer? {
        // A dialog of an earlier sign-in (another Seerr user or address) cannot request.
        val connection = ready?.takeIf { it === d.connection } ?: return null
        val details = (d.details as? Loaded.Ready)?.value ?: return null
        return SeerrRequestRules.offer(details, connection.user, connection.settings, d.is4k)
    }

    /** Whether "Request" can be pressed: allowed, and for a series at least one open season picked. */
    fun canRequest(d: DiscoverDetail): Boolean {
        if (d.sending || offer(d) != SeerrRequestOffer.REQUEST) return false
        val details = (d.details as? Loaded.Ready)?.value ?: return false
        return details.title.type == SeerrMediaType.MOVIE || SeerrRequestRules.requestableSeasons(details, d.is4k, d.picked).isNotEmpty()
    }

    /** First click on "Request": shows the confirmation. */
    fun askToConfirm() = edit { if (canRequest(it)) it.copy(confirming = true, result = null, requestProblem = null) else it }

    fun cancelConfirm() = edit { if (it.sending) it else it.copy(confirming = false) }

    /** Second click, in the confirmation: sends once. */
    fun sendRequest() {
        val connection = ready ?: return
        val d = _detail.value ?: return
        if (d.connection !== connection || !d.confirming || !canRequest(d)) return
        val details = (d.details as? Loaded.Ready)?.value ?: return
        _detail.value = d.copy(sending = true)
        requestJob = scope.launch {
            val outcome = load(connection, { _detail.value?.token === d.token && ready === connection }) {
                service.request(connection, details, d.is4k, d.picked, language)
            } ?: return@launch
            update(d.token, connection) {
                when (outcome) {
                    is Loaded.Ready -> it.copy(sending = false, confirming = false, picked = emptySet(), result = outcome.value)
                    is Loaded.Failed -> it.copy(sending = false, confirming = false, requestProblem = outcome.problem)
                    Loaded.Loading -> it
                }
            }
            when ((outcome as? Loaded.Ready)?.value) {
                SeerrRequestResult.OWNER_CHANGED -> {
                    // This sign-in no longer belongs to the page's Seerr user or address: drop it
                    // before connecting again, so the next attempt cannot hand it back.
                    if (connection.source == SeerrSource.MANUAL) withContext(io) { service.forget(connection) }
                    if (closed || ready !== connection) return@launch
                    // Keep the message visible; the dialog is detached and cannot send any more.
                    val message = _detail.value?.takeIf { it.token === d.token }?.copy(token = Any(), connection = null)
                    reset(DiscoverConnection.Idle)
                    _detail.value = message
                    open()
                }
                null -> Unit
                // The title's state changed (or was already different): show Seerr's current one.
                else -> if (_detail.value?.token == d.token) loadDetails(connection, d.token, details.title)
            }
        }
    }

    /** "Open in library": looks the Jellyfin id up in this account, then [open]s it. */
    fun openInLibrary(open: (MediaItem) -> Unit) {
        val d = _detail.value ?: return
        val details = (d.details as? Loaded.Ready)?.value ?: return
        val id = details.libraryItemId ?: return
        if (d.library == LibraryLookup.LOOKING) return
        _detail.value = d.copy(library = LibraryLookup.LOOKING)
        scope.launch {
            val item = runCatchingCancellable { withContext(io) { findInLibrary(id) } }.getOrNull()
            if (_detail.value?.token != d.token) return@launch
            if (item == null) {
                _detail.value = _detail.value?.copy(library = LibraryLookup.NOT_FOUND)
            } else {
                _detail.value = null
                open(item)
            }
        }
    }

    private fun edit(transform: (DiscoverDetail) -> DiscoverDetail) {
        val d = _detail.value ?: return
        _detail.value = transform(d)
    }

    private fun update(token: Any, connection: SeerrConnection, transform: (DiscoverDetail) -> DiscoverDetail) {
        val d = _detail.value ?: return
        if (d.token !== token || ready !== connection) return
        _detail.value = transform(d)
    }

    /** Ends all work; nothing of this account reaches the screen afterwards. */
    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
    }

    companion object {
        /** Sign-ins made on this PC, per Jellyfin account, while the app runs. */
        val deviceLogins = SeerrDeviceLogins()

        /** Discover for [session]: the SDK for Jellyfin and the plugin, the JDK client for Seerr. */
        fun forSession(session: Session, language: String): DesktopDiscover {
            val browse = BrowseService(session)
            return DesktopDiscover(
                service = DiscoverService(session, { JdkSeerrTransport() }, deviceLogins),
                language = language,
                findInLibrary = { id ->
                    try {
                        browse.item(id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                },
            )
        }
    }
}

/** Discover of the signed-in account, for the pages that offer it. */
val LocalDesktopDiscover = staticCompositionLocalOf<DesktopDiscover?> { null }

/**
 * One [DesktopDiscover] per signed-in session of [app]; the previous one is closed on an account
 * change and when the window content goes away. Call it once, at the top of the window content.
 */
@Composable
fun rememberDesktopDiscover(app: AppState, language: String): DesktopDiscover? {
    val session = app.session
    val discover = remember(session, language) { session?.let { DesktopDiscover.forSession(it, language) } }
    DisposableEffect(discover) { onDispose { discover?.close() } }
    return discover
}
