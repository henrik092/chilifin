package com.github.damontecres.wholphin.ui.chili

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.tryRequestFocus
import kotlinx.coroutines.CancellationException
import timber.log.Timber

private enum class Step {
    Checking, Current, CheckFailed, Offer, Permission, ManualPermission, Downloading,
    Invalid, DownloadFailed, Installer, InstallFailed, Cancelled,
}

/** The dialog owns the work. Leaving Settings cancels it without affecting phone checks. */
@Composable
internal fun ChiliTvUpdateDialog(
    onClose: () -> Unit,
    viewModel: ChiliUpdateViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var step by remember { mutableStateOf(Step.Checking) }
    var release by remember { mutableStateOf<ChiliRelease?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    val focus = remember { FocusRequester() }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        when (it.resultCode) {
            Activity.RESULT_OK -> onClose()
            Activity.RESULT_CANCELED -> step = Step.Cancelled
            else -> step = Step.InstallFailed
        }
    }

    fun permitted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        step = if (permitted()) Step.Offer else Step.ManualPermission
    }

    fun cancel() {
        if (step == Step.Downloading || step == Step.Checking) step = Step.Cancelled else onClose()
    }

    LaunchedEffect(step) {
        try {
            when (step) {
                Step.Checking -> {
                    val found = viewModel.update.pruefen(tv = true)
                    if (step == Step.Checking) {
                        release = found
                        step = if (found == null) Step.Current else Step.Offer
                    }
                }
                Step.Downloading -> {
                    val intent = viewModel.update.prepareInstall(requireNotNull(release), tv = true) { progress = it }
                    lifecycle.withResumed {
                        if (step == Step.Downloading) {
                            step = Step.Installer
                            installer.launch(intent)
                        }
                    }
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "TV update failed")
            step = when (step) {
                Step.Checking -> Step.CheckFailed
                Step.Installer -> Step.InstallFailed
                Step.Downloading -> if (e is SecurityException) Step.Invalid else Step.DownloadFailed
                else -> step
            }
        }
    }

    fun proceed() {
        when (step) {
            Step.CheckFailed, Step.Invalid -> step = Step.Checking
            Step.Permission -> {
                if (permitted()) {
                    step = Step.Offer
                    return
                }
                try {
                    settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                } catch (_: RuntimeException) { // Some Fire OS versions have no per-app settings activity.
                    step = Step.ManualPermission
                }
            }
            Step.ManualPermission -> {
                if (permitted()) step = Step.Offer
            }
            Step.Offer, Step.DownloadFailed, Step.InstallFailed -> {
                progress = 0f
                step = if (permitted()) Step.Downloading else Step.Permission
            }
            else -> cancel()
        }
    }

    val busy = step == Step.Checking || step == Step.Downloading
    val single = busy || step == Step.Current || step == Step.Cancelled || step == Step.Installer
    BasicDialog(onDismissRequest = ::cancel) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("ChiliFin $chiliVersionLabel", style = MaterialTheme.typography.titleLarge)
            Text(
                when (step) {
                    Step.Checking -> stringResource(R.string.chili_tv_checking)
                    Step.Current -> stringResource(R.string.chili_update_none, chiliVersionLabel)
                    Step.CheckFailed -> stringResource(R.string.chili_tv_check_error)
                    Step.Offer, Step.Installer -> stringResource(R.string.chili_update_text, requireNotNull(release).versionLabel, chiliVersionLabel)
                    Step.Permission -> stringResource(R.string.chili_tv_permission)
                    Step.ManualPermission -> stringResource(R.string.chili_tv_manual_permission)
                    Step.Downloading -> stringResource(R.string.chili_tv_download, requireNotNull(release).versionLabel)
                    Step.Invalid -> stringResource(R.string.chili_tv_invalid)
                    Step.DownloadFailed -> stringResource(R.string.chili_tv_failed)
                    Step.InstallFailed -> stringResource(R.string.chili_tv_installer)
                    Step.Cancelled -> stringResource(R.string.chili_tv_cancelled)
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            if (busy) {
                if (progress > 0f && step == Step.Downloading) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(progress * 100).toInt()} %")
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Button(onClick = ::proceed, modifier = Modifier.focusRequester(focus)) {
                    Text(
                        stringResource(
                            when (step) {
                                Step.Checking, Step.Downloading -> R.string.cancel
                                Step.Offer -> R.string.chili_tv_install
                                Step.ManualPermission -> R.string.chili_tv_recheck
                                Step.Permission -> R.string.chili_tv_permission_button
                                Step.Cancelled, Step.Current, Step.Installer -> android.R.string.ok
                                else -> R.string.retry
                            },
                        ),
                    )
                }
                if (!single) {
                    Button(onClick = onClose) { Text(stringResource(R.string.chili_update_later)) }
                }
            }
            LaunchedEffect(step) { focus.tryRequestFocus() }
        }
    }
}
