package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
// Phone: offers a new ChiliFin release at app start and shows the download progress.

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.handy.HandyThema
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ChiliUpdateViewModel
    @Inject
    constructor(
        val update: ChiliUpdate,
    ) : ViewModel()

/** Placed once at the root of the phone UI. */
@Composable
fun ChiliUpdateHost(viewModel: ChiliUpdateViewModel = hiltViewModel()) {
    val update = viewModel.update
    LaunchedEffect(Unit) { update.automatisch() }
    val zustand by update.zustand.collectAsState()
    val release =
        when (val z = zustand) {
            ChiliUpdate.Zustand.Ruhe -> return
            is ChiliUpdate.Zustand.Angebot -> z.release
            is ChiliUpdate.Zustand.Laedt -> z.release
            is ChiliUpdate.Zustand.Fehler -> z.release
        }
    val laedt = zustand as? ChiliUpdate.Zustand.Laedt
    HandyThema {
        AlertDialog(
            onDismissRequest = { update.spaeter() },
            title = { Text(stringResource(R.string.chili_update_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.chili_update_text, release.versionCode, BuildConfig.VERSION_CODE))
                    if (laedt != null) {
                        LinearProgressIndicator(progress = { laedt.anteil }, modifier = Modifier.fillMaxWidth())
                    }
                    if (zustand is ChiliUpdate.Zustand.Fehler) {
                        Text(stringResource(R.string.chili_update_failed), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { update.installieren() }, enabled = laedt == null) {
                    Text(stringResource(R.string.chili_update_install))
                }
            },
            dismissButton = {
                TextButton(onClick = { update.spaeter() }, enabled = laedt == null) {
                    Text(stringResource(R.string.chili_update_later))
                }
            },
        )
    }
}
