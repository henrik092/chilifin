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
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Server address first, then username/password or Quick Connect. Keeps the last server, so after
 * signing out it starts at the sign-in step.
 */
@Composable
fun SignInScreen(sessions: SessionManager, onSignedIn: (Session) -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(sessions.lastServer()) }
    var address by remember { mutableStateOf(sessions.settings.lastAddress ?: server?.address ?: "") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quickConnect by remember { mutableStateOf<QuickConnectCode?>(null) }
    var qcJob by remember { mutableStateOf<Job?>(null) }

    fun describe(e: Throwable): String = when (e) {
        is SignInError.WrongCredentials -> s.wrongCredentials
        is SignInError.Unreachable -> s.serverUnreachable
        is SignInError.QuickConnectDisabled -> s.quickConnectDisabled
        else -> s.signInFailed + (e.message?.let { ": $it" } ?: "")
    }

    // Servers that answered the network search, by address. The search repeats while the page
    // is open, so a server that starts later or missed one answer still shows up.
    val found = remember { mutableStateMapOf<String, ServerInfo>() }
    // "Searching" shows only during the first round, so the page does not jump every 10 s.
    var firstSearch by remember { mutableStateOf(true) }
    LaunchedEffect(server == null) {
        if (server != null) return@LaunchedEffect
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
        busy = true
        error = null
        scope.launch {
            try {
                server = sessions.connect(to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
            } finally {
                busy = false
            }
        }
    }

    fun signIn() {
        val srv = server ?: return
        if (username.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                onSignedIn(sessions.signIn(srv, username.trim(), password))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
                busy = false
            }
        }
    }

    fun startQuickConnect() {
        val srv = server ?: return
        error = null
        qcJob?.cancel()
        qcJob = scope.launch {
            try {
                val code = sessions.startQuickConnect(srv)
                quickConnect = code
                while (true) {
                    delay(3000)
                    val session = runCatchingCancellable { sessions.pollQuickConnect(srv, code) }.getOrNull()
                    if (session != null) {
                        onSignedIn(session)
                        return@launch
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
                quickConnect = null
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("ChiliFin", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = ChillColors.accent)
            Spacer(Modifier.height(8.dp))
            val srv = server
            if (srv == null) {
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
                val qc = quickConnect
                if (qc != null) {
                    Surface(color = ChillColors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(qc.code, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, color = ChillColors.accent)
                            Spacer(Modifier.height(12.dp))
                            Text(s.quickConnectHint, color = ChillColors.text2, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(10.dp))
                                Text(s.waitingForConfirmation, fontSize = 13.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { qcJob?.cancel(); quickConnect = null }) { Text(s.cancel) }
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
                    OutlinedButton(onClick = ::startQuickConnect, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text(s.signInWithQuickConnect)
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { qcJob?.cancel(); quickConnect = null; server = null; error = null }) { Text(s.otherServer) }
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
