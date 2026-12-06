package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Logik kommt unverändert aus Wholphins SwitchUserViewModel.

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.SetupDestination
import com.github.damontecres.wholphin.ui.setup.JellyfinUserAndImage
import com.github.damontecres.wholphin.ui.setup.SwitchUserResult
import com.github.damontecres.wholphin.ui.setup.SwitchUserViewModel
import com.github.damontecres.wholphin.util.LoadingState
import kotlinx.coroutines.launch

/** Benutzer wählen und anmelden, für Touch. */
@Composable
fun HandyAnmeldeSeite(
    server: JellyfinServer,
    viewModel: SwitchUserViewModel =
        hiltViewModel<SwitchUserViewModel, SwitchUserViewModel.Factory>(
            creationCallback = { it.create(server) },
        ),
) {
    LaunchedEffect(Unit) { viewModel.init() }
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()

    // null = Liste der Benutzer; sonst Anmeldeformular für diesen Benutzer (Name leer = neuer Benutzer)
    var formular by remember { mutableStateOf<Formular?>(null) }
    var meldung by remember { mutableStateOf<String?>(null) }
    var wechselt by remember { mutableStateOf(false) }

    fun benutzerGewaehlt(user: JellyfinUser) {
        if (wechselt) return
        meldung = null
        if (user.accessToken == null || user.requireLogin || user.hasPin) {
            // PIN-Abfrage gibt es auf dem Handy noch nicht; das Jellyfin-Passwort ersetzt sie.
            formular = Formular(user)
        } else {
            wechselt = true
            scope.launch {
                val ergebnis = viewModel.trySwitchUser(user).await()
                wechselt = false
                when (val r = ergebnis) {
                    is SwitchUserResult.Error -> {
                        meldung = r.errorMessage
                        if (r.showLogin) formular = Formular(user)
                    }

                    SwitchUserResult.Success -> {}
                }
            }
        }
    }

    val f = formular
    if (f != null) {
        BackHandler {
            viewModel.cancelQuickConnect()
            viewModel.clearSwitchUserState()
            formular = null
        }
        AnmeldeFormular(
            server = server,
            benutzer = f.benutzer,
            hinweis = meldung,
            viewModel = viewModel,
            onZurueck = {
                viewModel.cancelQuickConnect()
                viewModel.clearSwitchUserState()
                formular = null
            },
        )
        return
    }

    BackHandler {
        // Kam man über „Benutzer wechseln“, ist noch jemand angemeldet: zurück zur Startseite.
        // trySwitchUser speichert dabei den Server wieder als zuletzt benutzt (init() hat das gelöscht).
        val aktuell = viewModel.serverRepository.current.value
        if (aktuell != null && aktuell.server.id == server.id && !aktuell.user.isProtected) {
            benutzerGewaehlt(aktuell.user)
        } else {
            viewModel.setupNavigationManager.navigateTo(SetupDestination.ServerList)
        }
    }

    when (val laden = state.loading) {
        LoadingState.Pending, LoadingState.Loading -> {
            HandyLaden()
        }

        is LoadingState.Error -> {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.handy_server_unreachable_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    laden.localizedMessage,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(0.85f),
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { viewModel.init() }) { Text(stringResource(R.string.handy_try_again)) }
                TextButton(onClick = {
                    viewModel.setupNavigationManager.navigateTo(SetupDestination.ServerList)
                }) { Text(stringResource(R.string.handy_other_server)) }
            }
        }

        LoadingState.Success -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.handy_who_is_watching),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        server.name ?: server.url,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                meldung?.let {
                    item { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                items(state.users, key = { it.user.id.toString() }) { user ->
                    BenutzerZeile(user, onClick = { benutzerGewaehlt(user.user) })
                }
                item {
                    Karte(onClick = {
                        meldung = null
                        formular = Formular(null)
                    }) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                        }
                        Text(stringResource(R.string.handy_other_user), style = MaterialTheme.typography.titleMedium)
                    }
                }
                item {
                    TextButton(onClick = {
                        viewModel.setupNavigationManager.navigateTo(SetupDestination.ServerList)
                    }) { Text(stringResource(R.string.handy_choose_other_server)) }
                }
            }
        }
    }
}

private data class Formular(
    val benutzer: JellyfinUser?,
)

@Composable
private fun BenutzerZeile(
    user: JellyfinUserAndImage,
    onClick: () -> Unit,
) {
    Karte(onClick = onClick) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (user.user.name ?: "?").take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
            )
            AsyncImage(
                model = user.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                user.user.name ?: "",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (user.known) {
                Text(
                    stringResource(R.string.handy_signed_in),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AnmeldeFormular(
    server: JellyfinServer,
    benutzer: JellyfinUser?,
    hinweis: String?,
    viewModel: SwitchUserViewModel,
    onZurueck: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var name by rememberSaveable { mutableStateOf(benutzer?.name ?: "") }
    var passwort by rememberSaveable { mutableStateOf("") }
    // login() meldet keinen Ladezustand; gesendet gilt, bis ein Fehler kommt oder die Seite wechselt.
    var gesendet by remember { mutableStateOf(false) }
    val laeuft = gesendet && state.switchUserState !is LoadingState.Error
    val quickConnect = state.quickConnectStatus

    fun anmelden() {
        if (name.isNotBlank() && !laeuft) {
            viewModel.clearSwitchUserState()
            gesendet = true
            viewModel.login(server, benutzer, name.trim(), passwort)
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.handy_sign_in),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            server.name ?: server.url,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val fehler = state.switchUserState as? LoadingState.Error
        if (fehler != null) {
            Text(
                if (fehler.message == "Invalid username or password") {
                    stringResource(R.string.handy_wrong_credentials)
                } else {
                    fehler.localizedMessage
                },
                color = MaterialTheme.colorScheme.error,
            )
        } else if (hinweis != null) {
            Text(hinweis, color = MaterialTheme.colorScheme.error)
        }

        if (quickConnect != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.handy_quick_connect_hint),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                quickConnect.code,
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            if (fehler == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            }
            OutlinedButton(
                onClick = {
                    viewModel.cancelQuickConnect()
                    viewModel.clearSwitchUserState()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.handy_cancel)) }
        } else {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    gesendet = false
                    if (state.switchUserState is LoadingState.Error) viewModel.clearSwitchUserState()
                },
                label = { Text(stringResource(R.string.handy_username)) },
                singleLine = true,
                enabled = !laeuft,
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = passwort,
                onValueChange = {
                    passwort = it
                    gesendet = false
                    if (state.switchUserState is LoadingState.Error) viewModel.clearSwitchUserState()
                },
                label = { Text(stringResource(R.string.handy_password)) },
                singleLine = true,
                enabled = !laeuft,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Go,
                        autoCorrectEnabled = false,
                    ),
                keyboardActions = KeyboardActions(onGo = { anmelden() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { anmelden() },
                enabled = name.isNotBlank() && !laeuft,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (laeuft) {
                    CircularProgressIndicator(
                        Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(R.string.handy_sign_in), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (state.quickConnectEnabled) {
                OutlinedButton(
                    onClick = {
                        gesendet = false
                        viewModel.clearSwitchUserState()
                        viewModel.initiateQuickConnect(server, benutzer)
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(stringResource(R.string.handy_sign_in_quick_connect)) }
            }
        }
        TextButton(onClick = onZurueck) { Text(stringResource(R.string.handy_back)) }
    }
}
