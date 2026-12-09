package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Seerr setup page: add, change or remove the Seerr server of the signed-in user with the login
// methods Wholphin offers (API key, Jellyfin user, local user). The connection logic follows
// Wholphin's SwitchSeerrViewModel (tries the URL variants of createUrls, then stores the server
// through SeerrServerRepository); own ViewModel for translated, clear error messages.

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrUser
import com.github.damontecres.wholphin.services.SeerrApi
import com.github.damontecres.wholphin.services.SeerrConnectionStatus
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrState
import com.github.damontecres.wholphin.services.ServerPluginApi
import com.github.damontecres.wholphin.services.seerrLogin
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.setup.seerr.createUrls
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** State of "Connect". */
sealed interface SeerrEinrichtenStatus {
    data object Ruhe : SeerrEinrichtenStatus

    data object Prueft : SeerrEinrichtenStatus

    data object Fertig : SeerrEinrichtenStatus

    data class Fehler(
        val art: SeerrVerbindungsFehler,
        /** Raw messages per tried address, shown small below the message. */
        val detail: String?,
    ) : SeerrEinrichtenStatus
}

@HiltViewModel
class HandySeerrEinrichtenViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val seerrServerRepository: SeerrServerRepository,
        private val serverRepository: ServerRepository,
        private val serverPluginApi: ServerPluginApi,
        private val seerrServerDao: SeerrServerDao,
        private val seerrApi: SeerrApi,
    ) : ViewModel() {
        val verbindung: StateFlow<SeerrState> = seerrServerRepository.connection

        private val _status = MutableStateFlow<SeerrEinrichtenStatus>(SeerrEinrichtenStatus.Ruhe)
        val status: StateFlow<SeerrEinrichtenStatus> = _status

        /** Address proposed by the server plugin (as in Wholphin), else empty. */
        private val _vorschlag = MutableStateFlow("")
        val vorschlag: StateFlow<String> = _vorschlag

        val jellyfinName: String? get() = serverRepository.currentUser?.name

        init {
            if (serverRepository.serverPluginInstalled.value) {
                viewModelScope.launchIO {
                    try {
                        serverPluginApi.fetchSeerrSettings()?.serverUrl?.let { _vorschlag.value = it }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: Seerr settings of the server plugin failed")
                    }
                }
            }
        }

        fun zuruecksetzen() {
            _status.value = SeerrEinrichtenStatus.Ruhe
        }

        /**
         * Tries the address variants until one logs in, then replaces the user's Seerr server with it
         * (Wholphin's SwitchSeerrViewModel.submitServer).
         */
        fun verbinden(
            url: String,
            methode: SeerrAuthMethod,
            nutzer: String,
            passwortOderSchluessel: String,
        ) {
            if (_status.value == SeerrEinrichtenStatus.Prueft) return
            _status.value = SeerrEinrichtenStatus.Prueft
            viewModelScope.launchIO {
                val adressen =
                    try {
                        createUrls(url.trim())
                    } catch (ex: IllegalArgumentException) {
                        _status.value = SeerrEinrichtenStatus.Fehler(SeerrVerbindungsFehler.UNGUELTIGE_ADRESSE, ex.localizedMessage)
                        return@launchIO
                    }
                val fehler = linkedMapOf<String, Throwable>()
                var erfolg: String? = null
                for (adresse in adressen) {
                    try {
                        seerrServerRepository.testConnection(
                            authMethod = methode,
                            url = adresse.toString(),
                            username = nutzer.takeIf { methode != SeerrAuthMethod.API_KEY },
                            passwordOrApiKey = passwortOderSchluessel,
                        )
                        erfolg = adresse.toString()
                        break
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: Seerr login at %s failed", adresse)
                        fehler[adresse.toString()] = ex
                    }
                }
                if (erfolg == null) {
                    _status.value =
                        SeerrEinrichtenStatus.Fehler(
                            verbindungsFehler(fehler.values),
                            fehler.entries.joinToString("\n") { (a, ex) -> "$a – ${ex.localizedMessage}" },
                        )
                    return@launchIO
                }
                // The new server is added first; the earlier one is removed only once that worked, so a
                // failed change keeps the working setup (Wholphin removes first).
                val alt = verbindung.value
                val alterNutzerVorher =
                    when (val c = alt.connection) {
                        is SeerrConnectionStatus.Success -> c.current.user
                        is SeerrConnectionStatus.Error -> c.user
                        SeerrConnectionStatus.NotConfigured -> null
                    }
                // The Jellyfin account this change belongs to, taken before anything is written: the
                // rollback must not touch another account's login if the user switches meanwhile.
                val jellyfinRowId = serverRepository.currentUser?.rowId
                // Once writing has begun, the change runs to its end (save, then removing the earlier
                // login, or the rollback) even if the page is left meanwhile; a cancelled half-written
                // change would leave a mixed state for the next start.
                val speicherFehler =
                    withContext(NonCancellable) {
                        val fehler: Exception? =
                            try {
                                when (methode) {
                                    SeerrAuthMethod.API_KEY -> {
                                        seerrServerRepository.addAndChangeServer(erfolg, passwortOderSchluessel)
                                    }

                                    SeerrAuthMethod.LOCAL, SeerrAuthMethod.JELLYFIN -> {
                                        seerrServerRepository.addAndChangeServer(erfolg, methode, nutzer, passwortOderSchluessel)
                                    }
                                }
                                null
                            } catch (ex: CancellationException) {
                                throw ex
                            } catch (ex: Exception) {
                                Timber.e(ex, "chillfin: saving the Seerr server failed")
                                datenbankZuruecksetzen(erfolg, alterNutzerVorher, jellyfinRowId)
                                // Only while the same Jellyfin account is active: after a switch the
                                // account switch has already set the new account's connection.
                                if (serverRepository.currentUser?.rowId == jellyfinRowId) {
                                    wiederherstellen(alt.connection)
                                }
                                ex
                            }
                        if (fehler == null) {
                            // Remove the earlier server's login, unless the server plugin manages it or the
                            // new one is the same server (then its entry was just replaced).
                            val neuerNutzer = (verbindung.value.connection as? SeerrConnectionStatus.Success)?.current?.user
                            if (!alt.pluginProvided && alterNutzerVorher != null && neuerNutzer != null &&
                                alterNutzerVorher.serverId != neuerNutzer.serverId
                            ) {
                                try {
                                    seerrServerDao.deleteUser(alterNutzerVorher)
                                } catch (ex: CancellationException) {
                                    throw ex
                                } catch (ex: Exception) {
                                    Timber.w(ex, "chillfin: removing the earlier Seerr login failed")
                                }
                            }
                        }
                        // The Jellyfin account changed while this ran (page left, other account picked):
                        // if the connection in memory is still the earlier account's, drop it, so the new
                        // account can neither see nor remove it. The new account's own connection (already
                        // set by the account switch) stays. The database rows stay with the account they
                        // were made for.
                        if (serverRepository.currentUser?.rowId != jellyfinRowId) {
                            val angezeigt =
                                when (val c = verbindung.value.connection) {
                                    is SeerrConnectionStatus.Success -> c.current.user
                                    is SeerrConnectionStatus.Error -> c.user
                                    SeerrConnectionStatus.NotConfigured -> null
                                }
                            if (angezeigt?.jellyfinUserRowId == jellyfinRowId) seerrServerRepository.clear()
                        }
                        fehler
                    }
                if (speicherFehler != null) {
                    _status.value = SeerrEinrichtenStatus.Fehler(verbindungsFehler(listOf(speicherFehler)), speicherFehler.localizedMessage)
                    return@launchIO
                }
                _status.value = SeerrEinrichtenStatus.Fertig
            }
        }

        /** Puts the earlier connection back after a failed change (as UserSwitchListener logs in at start). */
        /**
         * Undoes what Wholphin's `addAndChangeServer` already wrote before it failed: the new login row
         * (it is written before the login is checked) goes, the earlier one comes back (a same-server
         * change has already replaced its credentials). Otherwise the next app start could pick the
         * failed server.
         */
        private suspend fun datenbankZuruecksetzen(
            url: String,
            alterNutzer: SeerrUser?,
            jellyfinRowId: Int?,
        ) {
            try {
                val neuerServer = seerrServerDao.getServer(url)?.server
                if (jellyfinRowId != null && neuerServer != null && neuerServer.id != alterNutzer?.serverId) {
                    seerrServerDao.deleteUser(neuerServer.id, jellyfinRowId)
                }
                if (alterNutzer != null) seerrServerDao.addUser(alterNutzer)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: restoring the earlier Seerr login in the database failed")
            }
        }

        private suspend fun wiederherstellen(alt: SeerrConnectionStatus) {
            when (alt) {
                SeerrConnectionStatus.NotConfigured -> {
                    seerrServerRepository.clear()
                }

                is SeerrConnectionStatus.Error -> {
                    seerrServerRepository.error(alt.server, alt.user, alt.ex)
                }

                is SeerrConnectionStatus.Success -> {
                    val server = alt.current.server
                    val nutzer = alt.current.user
                    try {
                        seerrApi.update(server.url, nutzer.credential)
                        val konfig =
                            if (nutzer.authMethod != SeerrAuthMethod.API_KEY) {
                                seerrLogin(seerrApi.api, nutzer.authMethod, nutzer.username, nutzer.password)
                            } else {
                                seerrApi.api.usersApi.authMeGet()
                            }
                        seerrServerRepository.set(server, nutzer, konfig)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: restoring the earlier Seerr server failed")
                        seerrServerRepository.error(server, nutzer, ex)
                    }
                }
            }
        }

        fun entfernen() {
            viewModelScope.launchIO {
                try {
                    seerrServerRepository.removeServerForCurrentUser()
                    _status.value = SeerrEinrichtenStatus.Ruhe
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: removing the Seerr server failed")
                }
            }
        }

        /** Connects again with the server plugin's settings (Wholphin's retryServerFromPlugin). */
        fun pluginNochmal() {
            _status.value = SeerrEinrichtenStatus.Prueft
            viewModelScope.launchIO {
                try {
                    val einstellungen = serverPluginApi.fetchSeerrSettings()
                    if (einstellungen != null) {
                        seerrServerRepository.usePluginProvidedServer(einstellungen)
                    } else {
                        seerrServerRepository.clear()
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: Seerr plugin retry failed")
                }
                _status.value = SeerrEinrichtenStatus.Ruhe
            }
        }
    }

@Composable
fun HandySeerrEinrichtenSeite(viewModel: HandySeerrEinrichtenViewModel = hiltViewModel()) {
    val navigator = handyNavigator()
    val verbindung by viewModel.verbindung.collectAsState()
    val status by viewModel.status.collectAsState()
    val vorschlag by viewModel.vorschlag.collectAsState()
    // The form is shown when nothing is set up, or when the user taps "Change".
    var formular by rememberSaveable { mutableStateOf(false) }
    var entfernenFrage by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(status) {
        if (status == SeerrEinrichtenStatus.Fertig) {
            formular = false
            viewModel.zuruecksetzen()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.handy_discover_setup_title), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innen)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.handy_discover_setup_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val c = verbindung.connection) {
                is SeerrConnectionStatus.Success -> {
                    ServerKarte(
                        url = c.current.server.url,
                        methode = c.current.user.authMethod,
                        nutzer = c.current.config.username ?: c.current.config.email ?: c.current.user.username,
                        fehler = null,
                        verwaltet = verbindung.pluginProvided,
                    )
                }

                is SeerrConnectionStatus.Error -> {
                    ServerKarte(
                        url = c.server.url,
                        methode = c.user.authMethod,
                        nutzer = c.user.username,
                        fehler = c.ex.localizedMessage ?: c.ex.toString(),
                        verwaltet = verbindung.pluginProvided,
                    )
                }

                SeerrConnectionStatus.NotConfigured -> {}
            }
            val eingerichtet = verbindung.connection !is SeerrConnectionStatus.NotConfigured
            if (eingerichtet && !formular) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (verbindung.pluginProvided) {
                        if (verbindung.connection is SeerrConnectionStatus.Error) {
                            Button(onClick = { viewModel.pluginNochmal() }, enabled = status != SeerrEinrichtenStatus.Prueft) {
                                Text(stringResource(R.string.handy_try_again))
                            }
                        }
                    } else {
                        Button(onClick = {
                            viewModel.zuruecksetzen()
                            formular = true
                        }) { Text(stringResource(R.string.handy_discover_setup_change)) }
                        OutlinedButton(onClick = { entfernenFrage = true }) { Text(stringResource(R.string.handy_remove)) }
                    }
                }
            }
            if (!eingerichtet || formular) {
                Formular(
                    vorschlag = vorschlag,
                    jellyfinName = viewModel.jellyfinName,
                    status = status,
                    onVerbinden = viewModel::verbinden,
                    onAenderung = { if (status is SeerrEinrichtenStatus.Fehler) viewModel.zuruecksetzen() },
                    onAbbrechen = if (eingerichtet) ({ formular = false }) else null,
                )
            }
        }
    }
    if (entfernenFrage) {
        AlertDialog(
            onDismissRequest = { entfernenFrage = false },
            title = { Text(stringResource(R.string.handy_discover_remove_title)) },
            text = { Text(stringResource(R.string.handy_discover_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.entfernen()
                    entfernenFrage = false
                }) { Text(stringResource(R.string.handy_remove)) }
            },
            dismissButton = { TextButton(onClick = { entfernenFrage = false }) { Text(stringResource(R.string.handy_cancel)) } },
        )
    }
}

@Composable
private fun methodeText(methode: SeerrAuthMethod): String =
    stringResource(
        when (methode) {
            SeerrAuthMethod.API_KEY -> R.string.handy_discover_auth_api_key
            SeerrAuthMethod.JELLYFIN -> R.string.handy_discover_auth_jellyfin
            SeerrAuthMethod.LOCAL -> R.string.handy_discover_auth_local
        },
    )

@Composable
private fun ServerKarte(
    url: String,
    methode: SeerrAuthMethod,
    nutzer: String?,
    fehler: String?,
    verwaltet: Boolean,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(if (fehler == null) R.string.handy_discover_setup_connected else R.string.handy_discover_setup_failed),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (fehler == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(url, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(nutzer, methodeText(methode)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (verwaltet) {
                Text(
                    stringResource(R.string.handy_discover_setup_managed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            fehler?.let { HandyFehlerDetail(it) }
        }
    }
}

@Composable
private fun Formular(
    vorschlag: String,
    jellyfinName: String?,
    status: SeerrEinrichtenStatus,
    onVerbinden: (String, SeerrAuthMethod, String, String) -> Unit,
    onAenderung: () -> Unit,
    onAbbrechen: (() -> Unit)?,
) {
    var url by rememberSaveable { mutableStateOf("") }
    var methode by rememberSaveable { mutableStateOf(SeerrAuthMethod.JELLYFIN) }
    var nutzer by rememberSaveable { mutableStateOf(jellyfinName ?: "") }
    // Passwords and keys are not kept across process death.
    var geheim by remember { mutableStateOf("") }
    LaunchedEffect(vorschlag) { if (url.isBlank() && vorschlag.isNotBlank()) url = vorschlag }
    val prueft = status == SeerrEinrichtenStatus.Prueft
    val brauchtNutzer = methode != SeerrAuthMethod.API_KEY
    val bereit = url.isNotBlank() && geheim.isNotBlank() && (!brauchtNutzer || nutzer.isNotBlank()) && !prueft
    val senden = { if (bereit) onVerbinden(url, methode, nutzer.trim(), geheim) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = url,
            onValueChange = {
                url = it
                onAenderung()
            },
            label = { Text(stringResource(R.string.handy_discover_setup_url)) },
            placeholder = { Text("http://192.168.1.10:5055") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.handy_discover_setup_method), style = MaterialTheme.typography.labelLarge)
        val methoden = listOf(SeerrAuthMethod.JELLYFIN, SeerrAuthMethod.LOCAL, SeerrAuthMethod.API_KEY)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            methoden.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = methode == m,
                    onClick = {
                        methode = m
                        geheim = ""
                        if (m == SeerrAuthMethod.JELLYFIN && nutzer.isBlank()) nutzer = jellyfinName ?: ""
                        onAenderung()
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, methoden.size),
                    label = { Text(methodeText(m), maxLines = 1) },
                )
            }
        }
        if (brauchtNutzer) {
            OutlinedTextField(
                value = nutzer,
                onValueChange = {
                    nutzer = it
                    onAenderung()
                },
                label = {
                    Text(
                        stringResource(
                            if (methode == SeerrAuthMethod.LOCAL) R.string.handy_discover_setup_email else R.string.handy_username,
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = if (methode == SeerrAuthMethod.LOCAL) KeyboardType.Email else KeyboardType.Text,
                        imeAction = ImeAction.Next,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = geheim,
            onValueChange = {
                geheim = it
                onAenderung()
            },
            label = {
                Text(stringResource(if (brauchtNutzer) R.string.handy_password else R.string.handy_discover_auth_api_key))
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Go,
                ),
            keyboardActions = KeyboardActions(onGo = { senden() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (methode == SeerrAuthMethod.API_KEY) {
            Text(
                stringResource(R.string.handy_discover_setup_api_key_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        (status as? SeerrEinrichtenStatus.Fehler)?.let { f ->
            Text(
                stringResource(
                    when (f.art) {
                        SeerrVerbindungsFehler.UNGUELTIGE_ADRESSE -> R.string.handy_discover_setup_error_url
                        SeerrVerbindungsFehler.ANMELDUNG -> R.string.handy_discover_setup_error_login
                        SeerrVerbindungsFehler.NICHT_ERREICHBAR -> R.string.handy_discover_setup_error_unreachable
                    },
                ),
                color = MaterialTheme.colorScheme.error,
            )
            HandyFehlerDetail(f.detail)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = senden, enabled = bereit) {
                if (prueft) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.handy_connect))
            }
            onAbbrechen?.let { TextButton(onClick = it) { Text(stringResource(R.string.handy_cancel)) } }
        }
    }
}
