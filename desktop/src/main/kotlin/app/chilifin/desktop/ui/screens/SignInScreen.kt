package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import app.chilifin.desktop.ui.ChillIcons
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.shared.auth.QuickConnectCode
import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** What the sign-in step needs from the [SessionManager]; tests answer it without a server. */
internal interface SignInCalls {
    suspend fun connect(address: String): ServerInfo
    suspend fun signIn(server: ServerInfo, username: String, password: String): Session
    suspend fun startQuickConnect(server: ServerInfo): QuickConnectCode
    suspend fun pollQuickConnect(server: ServerInfo, code: QuickConnectCode): Session?
}

private class ManagerSignInCalls(private val sessions: SessionManager) : SignInCalls {
    override suspend fun connect(address: String) = sessions.connect(address)
    override suspend fun signIn(server: ServerInfo, username: String, password: String) = sessions.signIn(server, username, password)
    override suspend fun startQuickConnect(server: ServerInfo) = sessions.startQuickConnect(server)
    override suspend fun pollQuickConnect(server: ServerInfo, code: QuickConnectCode) = sessions.pollQuickConnect(server, code)
}

/**
 * The steps of the sign-in page: connect, password sign-in and Quick Connect. Only one of them runs
 * at a time ([busy]). Cancelling Quick Connect, choosing another server or starting another
 * action stops the running one; whatever it was still waiting for changes nothing on the page
 * then, and it signs nobody in.
 */
internal class SignInFlow(
    private val scope: CoroutineScope,
    private val calls: SignInCalls,
    initialServer: ServerInfo?,
    private val pollMillis: Long = 3_000,
) {
    /** Updated by the page on every composition: texts in the current language and the target. */
    var describe: (Throwable) -> String = { it.message ?: it.toString() }
    var retryingText: String = ""
    var onSignedIn: (Session) -> Unit = {}

    var server by mutableStateOf(initialServer)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Quick Connect replaces the password form; [quickConnect] is null while the code is requested. */
    var quickConnectOpen by mutableStateOf(false)
        private set
    var quickConnect by mutableStateOf<QuickConnectCode?>(null)
        private set

    private var job by mutableStateOf<Job?>(null)
    val busy: Boolean get() = job != null

    // Runs [block] as the only action. The finally of a stopped action finds another job (or none)
    // and leaves the page alone.
    private fun launchAction(block: suspend () -> Unit) {
        job?.cancel()
        val self = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                if (job === coroutineContext[Job]) job = null
            }
        }
        job = self
        self.start()
    }

    private fun stop() {
        job?.cancel()
        job = null
        quickConnectOpen = false
        quickConnect = null
    }

    // Shows a failed step. A PIN-protected account is opened from the saved accounts and another
    // server needs a new connection, so both go back to the first step.
    private fun failed(e: Throwable) {
        error = describe(e)
        if (e is SignInError.AccountLocked || e is SignInError.ServerChanged) server = null
    }

    fun connect(address: String) {
        if (address.isBlank() || busy) return
        error = null
        launchAction {
            try {
                server = calls.connect(address)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = describe(e)
            }
        }
    }

    fun signIn(username: String, password: String) {
        val srv = server ?: return
        if (username.isBlank() || busy) return
        error = null
        launchAction {
            try {
                val session = calls.signIn(srv, username.trim(), password)
                currentCoroutineContext().ensureActive()
                onSignedIn(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                failed(e)
            }
        }
    }

    fun startQuickConnect() {
        val srv = server ?: return
        if (busy) return
        error = null
        quickConnectOpen = true
        quickConnect = null
        launchAction {
            try {
                val code = calls.startQuickConnect(srv)
                currentCoroutineContext().ensureActive()
                quickConnect = code
                while (true) {
                    delay(pollMillis)
                    // Only an unreachable server is worth asking again; it is shown while it
                    // lasts. An expired code, a failed save or a refused sign-in end the wait.
                    val session = try {
                        calls.pollQuickConnect(srv, code)
                    } catch (e: SignInError.Unreachable) {
                        currentCoroutineContext().ensureActive()
                        error = retryingText
                        continue
                    }
                    currentCoroutineContext().ensureActive()
                    if (error == retryingText) error = null
                    if (session != null) {
                        onSignedIn(session)
                        return@launchAction
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                quickConnectOpen = false
                quickConnect = null
                failed(e)
            }
        }
    }

    /** Back to the password form; a "trying again" message of the wait goes with it. */
    fun cancelQuickConnect() {
        stop()
        error = null
    }

    /** Back to the server choice; a running sign-in or Quick Connect wait is stopped. */
    fun otherServer() {
        stop()
        server = null
        error = null
    }
}

/**
 * Saved accounts (if any), then server address, then username/password or Quick Connect. Without
 * saved accounts it starts at the sign-in step of the last server, as after signing out.
 */
@Composable
fun SignInScreen(sessions: SessionManager, onSignedIn: (Session) -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val flow = remember {
        SignInFlow(scope, ManagerSignInCalls(sessions), if (sessions.accounts.value.isEmpty()) sessions.lastServer() else null)
    }
    val hasAccounts = sessions.accounts.collectAsState().value.isNotEmpty()
    var address by remember { mutableStateOf(sessions.settings.lastAddress ?: flow.server?.address ?: "") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val a = accountStrings(s)
    flow.describe = { e -> if (e is SignInError.WrongCredentials) s.wrongCredentials else describeAccountError(e, s, a) }
    flow.retryingText = a.quickConnectRetrying
    flow.onSignedIn = onSignedIn
    val busy = flow.busy
    val error = flow.error

    // Servers that answered the network search, by address. The search repeats while the page
    // is open, so a server that starts later or missed one answer still shows up.
    val found = remember { mutableStateMapOf<String, ServerInfo>() }
    // "Searching" shows only during the first round, so the page does not jump every 10 s.
    var firstSearch by remember { mutableStateOf(true) }
    LaunchedEffect(flow.server == null) {
        if (flow.server != null) return@LaunchedEffect
        while (true) {
            try {
                sessions.discoverLocal().collect { found.putIfAbsent(it.address.lowercase().trimEnd('/'), it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                System.err.println("server discovery failed: $e")
            }
            firstSearch = false
            delay(10_000)
        }
    }

    fun connect(to: String = address) {
        if (to.isBlank() || busy) return
        address = to
        flow.connect(to)
    }

    fun signIn() = flow.signIn(username, password)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("ChiliFin", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = ChillColors.accent)
            Spacer(Modifier.height(8.dp))
            val srv = flow.server
            if (srv == null) {
                // Damaged account data is never used; say where it was kept so it is not lost unnoticed.
                sessions.accountsProblem?.let { path ->
                    Spacer(Modifier.height(8.dp))
                    Notice(a.accountsDamaged(path))
                }
                if (hasAccounts) {
                    Spacer(Modifier.height(16.dp))
                    SectionLabel(a.savedAccounts)
                    SavedAccountsPicker(sessions, enabled = !busy, onSignedIn = onSignedIn)
                    Spacer(Modifier.height(28.dp))
                    SectionLabel(a.addAccount)
                }
                Text(s.whichServer, color = ChillColors.text2, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                if (found.isNotEmpty()) {
                    SectionLabel(s.foundInNetwork)
                    found.values.sortedBy { it.name.lowercase() }.forEach { info ->
                        FoundServer(info, enabled = !busy) { connect(info.address) }
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    SectionLabel(s.enterAddress)
                } else if (firstSearch) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = ChillColors.text2)
                        Spacer(Modifier.size(8.dp))
                        Text(s.searchingNetwork, color = ChillColors.text2, fontSize = 13.sp)
                    }
                }
                val focus = remember { FocusRequester() }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(s.serverAddress) },
                    placeholder = { Text(s.serverAddressHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { connect() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onEnter { connect() },
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
                Spacer(Modifier.height(16.dp))
                Button(onClick = { connect() }, enabled = !busy && address.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(10.dp))
                        Text(s.connecting)
                    } else {
                        Text(s.connect)
                    }
                }
            } else {
                Text(s.signInTo(srv.name), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(srv.address, color = ChillColors.text2, fontSize = 13.sp)
                Spacer(Modifier.height(24.dp))
                if (flow.quickConnectOpen) {
                    val qc = flow.quickConnect
                    Surface(color = ChillColors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (qc != null) {
                                Text(qc.code, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, color = ChillColors.accent)
                                Spacer(Modifier.height(12.dp))
                                Text(s.quickConnectHint, color = ChillColors.text2, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(10.dp))
                                // The code is requested first; until then nothing else can be started.
                                Text(if (qc != null) s.waitingForConfirmation else s.connecting, fontSize = 13.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = flow::cancelQuickConnect) { Text(s.cancel) }
                } else {
                    val userFocus = remember { FocusRequester() }
                    OutlinedTextField(
                        value = username, onValueChange = { username = it }, label = { Text(s.username) }, singleLine = true,
                        enabled = !busy, modifier = Modifier.fillMaxWidth().focusRequester(userFocus),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    LaunchedEffect(Unit) { userFocus.requestFocus() }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, label = { Text(s.password) }, singleLine = true,
                        enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { signIn() }),
                        modifier = Modifier.fillMaxWidth().onEnter { signIn() },
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = ::signIn, enabled = !busy && username.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(s.signIn)
                    }
                    Spacer(Modifier.height(20.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(20.dp))
                    OutlinedButton(onClick = flow::startQuickConnect, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text(s.signInWithQuickConnect)
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = flow::otherServer) { Text(s.otherServer) }
            }
            error?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, color = ChillColors.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
    )
}

/** A server found in the network: name and address; a click connects to it. */
@Composable
private fun FoundServer(info: ServerInfo, enabled: Boolean, onClick: () -> Unit) {
    Surface(color = ChillColors.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ChillIcons.Dns, null, tint = ChillColors.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(info.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(info.address, color = ChillColors.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2)
        }
    }
}

/** Enter in a single-line field runs [action] (desktop text fields have no IME action key). */
fun Modifier.onEnter(action: () -> Unit): Modifier = this.then(
    Modifier.onPreviewKeyEvent { e ->
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
            (e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter)
        ) {
            action(); true
        } else {
            false
        }
    },
)
