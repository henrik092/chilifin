package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.auth.SavedAccount
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.auth.isValidPin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The message for a failed account action. */
internal fun describeAccountError(e: Throwable, s: Strings, a: AccountStrings): String = when (e) {
    is SignInError.WrongCredentials -> s.wrongCredentials
    is SignInError.WrongPin -> a.wrongPin
    is SignInError.AccountChanged -> a.accountChanged
    is SignInError.Unreachable -> s.serverUnreachable
    is SignInError.QuickConnectDisabled -> s.quickConnectDisabled
    is SignInError.QuickConnectCodeInvalid -> a.codeInvalid
    is SignInError.AccountLocked -> a.accountLocked
    is SignInError.ServerChanged -> a.serverChanged
    is SignInError.StorageFailed -> a.storageFailed
    else -> s.signInFailed + (e.message?.let { ": $it" } ?: "")
}

/**
 * Saved accounts on the sign-in page. A click opens an account; a PIN-protected one asks for its
 * PIN first. Only one action runs at a time; leaving the page cancels it before it changes the
 * account.
 */
@Composable
internal fun SavedAccountsPicker(sessions: SessionManager, enabled: Boolean, onSignedIn: (Session) -> Unit) {
    val s = LocalStrings.current
    val a = accountStrings(s)
    val accounts by sessions.accounts.collectAsState()
    if (accounts.isEmpty()) return
    val scope = rememberCoroutineScope()
    var pinFor by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var removeFor by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val active = enabled && !busy

    fun openAccount(account: SavedAccount) {
        if (!active) return
        error = null
        removeFor = null
        if (account.locked) {
            pinFor = account.key
            pin = ""
            return
        }
        try {
            onSignedIn(sessions.switchTo(account.key))
        } catch (e: Exception) { // not a coroutine: runs directly in the click handler
            error = describeAccountError(e, s, a)
        }
    }

    fun unlock(key: String) {
        if (!active || pin.isEmpty()) return
        val entered = pin
        busy = true
        error = null
        scope.launch {
            try {
                onSignedIn(sessions.unlock(key, entered))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describeAccountError(e, s, a)
                pin = ""
            } finally {
                busy = false
            }
        }
    }

    fun removeAccount(key: String) {
        removeFor = null
        if (pinFor == key) pinFor = null
        error = null
        // The account leaves the list once the removal is saved (otherwise it stays, with the
        // error); ending its server session continues in the background.
        scope.launch {
            try {
                sessions.forget(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describeAccountError(e, s, a)
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { account ->
            Surface(color = ChillColors.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = active) { openAccount(account) }
                            .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Initial(account.user.name)
                        Spacer(Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account.user.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                account.server.name, color = ChillColors.text2, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (account.locked) {
                            Text(a.pinProtected, color = ChillColors.text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.size(8.dp))
                        }
                        TextButton(onClick = { removeFor = account.key; pinFor = null }, enabled = active) { Text(a.remove) }
                    }
                    if (removeFor == account.key) {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                            Text(a.removeQuestion(account.user.name))
                            if (account.locked) Text(a.removeLockedHint, color = ChillColors.text2, fontSize = 13.sp)
                            Row {
                                TextButton(onClick = { removeAccount(account.key) }) { Text(a.remove, color = MaterialTheme.colorScheme.error) }
                                TextButton(onClick = { removeFor = null }) { Text(s.cancel) }
                            }
                        }
                    }
                    if (pinFor == account.key) {
                        val focus = remember { FocusRequester() }
                        Row(
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(12) },
                                label = { Text(a.pin) },
                                singleLine = true,
                                enabled = !busy,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                modifier = Modifier.weight(1f).focusRequester(focus).onEnter { unlock(account.key) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { unlock(account.key) }, enabled = active && pin.isNotEmpty()) {
                                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(a.open)
                            }
                            TextButton(onClick = { pinFor = null; pin = "" }, enabled = !busy) { Text(s.cancel) }
                        }
                        LaunchedEffect(account.key) { focus.requestFocus() }
                    }
                }
            }
        }
        error?.let { ErrorLine(it) }
    }
}

@Composable
private fun Initial(name: String) {
    Surface(color = ChillColors.accent, shape = RoundedCornerShape(18.dp), modifier = Modifier.size(36.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), color = ChillColors.onAccent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ErrorLine(text: String) {
    Text(
        text, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun Notice(text: String) {
    Text(
        text, color = ChillColors.text2, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Switch account (keeps the sign-in) and sign out (removes it from this PC). */
@Composable
internal fun AccountActions(app: AppState, session: Session) {
    val s = LocalStrings.current
    val a = accountStrings(s)
    val scope = rememberCoroutineScope()
    var busy by remember(session) { mutableStateOf(false) }
    var error by remember(session) { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { app.leaveAccount() }, enabled = !busy) {
            Icon(ChillIcons.Person, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(a.switchAccount)
        }
        OutlinedButton(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        // App observes the local sign-out. The server may reply after another sign-in.
                        app.sessions.signOut()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = a.signOutFailed
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
        ) {
            Icon(ChillIcons.Logout, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(s.signOut)
        }
    }
    error?.let { ErrorLine(it) }
}

/** Set, change or remove the local PIN of the signed-in account. */
@Composable
internal fun LocalPinSection(app: AppState, session: Session) {
    if (!app.sessions.pinSupported) return
    val s = LocalStrings.current
    val a = accountStrings(s)
    val scope = rememberCoroutineScope()
    val accounts by app.sessions.accounts.collectAsState()
    val locked = accounts.firstOrNull { it.key == session.key }?.locked == true
    var pin by remember(session) { mutableStateOf("") }
    var repeat by remember(session) { mutableStateOf("") }
    var busy by remember(session) { mutableStateOf(false) }
    var message by remember(session) { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun save(newPin: String?) {
        if (busy) return
        if (newPin != null) {
            if (!isValidPin(newPin)) { message = a.pinInvalid to true; return }
            if (newPin != repeat) { message = a.pinMismatch to true; return }
        }
        busy = true
        message = null
        scope.launch {
            try {
                app.sessions.setPin(newPin)
                pin = ""
                repeat = ""
                message = (if (newPin == null) a.pinRemoved else a.pinSaved) to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (if (e is SignInError) describeAccountError(e, s, a) else a.pinFailed) to true
            } finally {
                busy = false
            }
        }
    }

    Text(a.localPin, color = ChillColors.text2)
    Text(if (locked) a.pinIsOn else a.pinIsOff, fontWeight = FontWeight.SemiBold)
    Text(a.pinHint, color = ChillColors.text2, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PinField(pin, a.newPin, !busy, Modifier.weight(1f)) { pin = it }
        PinField(repeat, a.repeatPin, !busy, Modifier.weight(1f).onEnter { save(pin) }) { repeat = it }
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { save(pin) }, enabled = !busy && pin.isNotEmpty()) { Text(a.savePin) }
        if (locked) TextButton(onClick = { save(null) }, enabled = !busy) { Text(a.removePin) }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
    message?.let { (text, isError) -> if (isError) ErrorLine(text) else Notice(text) }
}

@Composable
private fun PinField(value: String, label: String, enabled: Boolean, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(12)) },
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = modifier,
    )
}

/**
 * Lets another device (e.g. the TV) sign in as the signed-in user with the code it shows. Nothing
 * is sent until the user presses the button.
 */
@Composable
internal fun QuickConnectApprovalSection(app: AppState, session: Session) {
    val s = LocalStrings.current
    val a = accountStrings(s)
    val scope = rememberCoroutineScope()
    var code by remember(session) { mutableStateOf("") }
    var busy by remember(session) { mutableStateOf(false) }
    var message by remember(session) { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun approve() {
        if (busy || code.length != 6) return
        val entered = code
        busy = true
        message = null
        scope.launch {
            try {
                app.sessions.approveQuickConnect(session, entered)
                code = ""
                message = a.deviceApproved to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (if (e is SignInError) describeAccountError(e, s, a) else a.approvalFailed) to true
            } finally {
                busy = false
            }
        }
    }

    Text(a.approveQuickConnect, color = ChillColors.text2)
    Text(a.approveHint(session.user.name), color = ChillColors.text2, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = code,
            onValueChange = { v -> code = v.filter { it.isDigit() }.take(6) },
            label = { Text(a.code) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(160.dp).onEnter { approve() },
        )
        Button(onClick = ::approve, enabled = !busy && code.length == 6) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(a.approveDevice)
        }
    }
    message?.let { (text, isError) -> if (isError) ErrorLine(text) else Notice(text) }
}
