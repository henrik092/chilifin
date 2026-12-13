package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Logic comes unchanged from Wholphin's SwitchServerViewModel.

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.ui.setup.ServerConnectionStatus
import com.github.damontecres.wholphin.ui.setup.ServerState
import com.github.damontecres.wholphin.ui.setup.SwitchServerViewModel
import com.github.damontecres.wholphin.util.LoadingState

/** Choose or add a server, for touch. */
@Composable
fun HandyServerSeite(viewModel: SwitchServerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    val berechtigung =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { erteilt ->
            if (erteilt) viewModel.discoverServers()
        }
    // ChiliFin: removing the active server can replace the model on the same screen.
    LaunchedEffect(viewModel) {
        viewModel.init()
        viewModel.clearAddServerState()
        if (viewModel.hasPermission) {
            viewModel.discoverServers()
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && !viewModel.hasPermission) {
            berechtigung.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }

    var adresse by rememberSaveable { mutableStateOf("") }
    var zuEntfernen by remember { mutableStateOf<JellyfinServer?>(null) }
    zuEntfernen?.let { server ->
        AlertDialog(
            onDismissRequest = { zuEntfernen = null },
            title = { Text(stringResource(R.string.handy_remove_server_title)) },
            text = { Text(stringResource(R.string.handy_remove_server_text, server.name ?: server.url)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeServer(server)
                    zuEntfernen = null
                }) { Text(stringResource(R.string.handy_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { zuEntfernen = null }) { Text(stringResource(R.string.handy_cancel)) }
            },
        )
    }
    val hinzufuegenLaeuft = state.addServerState == LoadingState.Loading
    val gespeicherteUrls =
        state.servers
            .map {
                it.server.url
                    .lowercase()
                    .trimEnd('/')
            }.toSet()
    // Wholphin's ViewModel empties the found servers when it reloads the list (e.g. after "remove
    // server"); the page keeps every server it has seen, so they do not disappear until the page
    // is opened again (leftover of step 2.2).
    val bisherGefunden = remember { mutableStateMapOf<String, JellyfinServer>() }
    LaunchedEffect(state.discoveredServers) {
        state.discoveredServers.forEach { bisherGefunden.putIfAbsent(it.url.lowercase().trimEnd('/'), it) }
    }
    val gefunden =
        bisherGefunden.entries
            .filter { (url, _) -> url !in gespeicherteUrls }
            .map { it.value }

    fun hinzufuegen() {
        if (adresse.isNotBlank() && !hinzufuegenLaeuft) {
            viewModel.addServer(adresse.trim(), showToast = false)
        }
    }

    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "ChiliFin",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.handy_which_server),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.servers.isNotEmpty()) {
            item { Abschnitt(stringResource(R.string.handy_saved)) }
            items(state.servers, key = { "s-" + it.server.id }) { server ->
                ServerZeile(
                    server = server,
                    onClick = { viewModel.switchServer(server.server) },
                    onEntfernen = { zuEntfernen = server.server },
                )
            }
        }

        if (gefunden.isNotEmpty()) {
            item { Abschnitt(stringResource(R.string.handy_found_in_network)) }
            items(gefunden, key = { "g-" + it.url }) { server ->
                GefundenZeile(
                    server = server,
                    onClick = { viewModel.addServer(server.url, showToast = false) },
                )
            }
        }

        item {
            Abschnitt(stringResource(R.string.handy_add_server))
            OutlinedTextField(
                value = adresse,
                onValueChange = {
                    adresse = it
                    if (state.addServerState is LoadingState.Error) viewModel.clearAddServerState()
                },
                label = { Text(stringResource(R.string.handy_address)) },
                placeholder = { Text("https://jellyfin.example.org") },
                singleLine = true,
                enabled = !hinzufuegenLaeuft,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        autoCorrectEnabled = false,
                    ),
                keyboardActions = KeyboardActions(onGo = { hinzufuegen() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { hinzufuegen() },
                enabled = adresse.isNotBlank() && !hinzufuegenLaeuft,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (hinzufuegenLaeuft) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(R.string.handy_connect), style = MaterialTheme.typography.titleMedium)
                }
            }
            (state.addServerState as? LoadingState.Error)?.let { fehler ->
                Spacer(Modifier.height(8.dp))
                Text(
                    fehler.localizedMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
internal fun Abschnitt(titel: String) {
    Text(
        titel,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ServerZeile(
    server: ServerState,
    onClick: () -> Unit,
    onEntfernen: () -> Unit,
) {
    val status =
        when (val s = server.status) {
            is ServerConnectionStatus.Success -> {
                stringResource(R.string.handy_server_reachable)
            }

            ServerConnectionStatus.Pending -> {
                stringResource(R.string.handy_server_checking)
            }

            is ServerConnectionStatus.Error -> {
                s.message?.let { stringResource(R.string.handy_server_unreachable_reason, it) }
                    ?: stringResource(R.string.handy_server_unreachable)
            }
        }
    Karte(onClick = onClick) {
        Column(Modifier.weight(1f)) {
            Text(
                server.server.name ?: server.server.url,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                server.server.url,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (server.status is ServerConnectionStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onEntfernen) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.handy_remove_server))
        }
    }
}

@Composable
private fun GefundenZeile(
    server: JellyfinServer,
    onClick: () -> Unit,
) {
    Karte(onClick = onClick) {
        Column(Modifier.weight(1f)) {
            Text(
                server.name ?: server.url,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                server.url,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun Karte(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .clickable(onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            content = content,
        )
    }
}
