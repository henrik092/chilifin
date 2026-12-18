package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Subtitles & audio: preferred languages and subtitle mode of the user (Wholphin's
// UserPreferencesViewModel, stored per user on the device, "use server profile" by default) and
// the subtitle style (Wholphin's SubtitleSettings, the same values the phone player applies).

import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.SubtitlePreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.preferences.resetSubtitles
import com.github.damontecres.wholphin.preferences.updateInterfacePreferences
import com.github.damontecres.wholphin.ui.chili.AudioFallbackLanguage
import com.github.damontecres.wholphin.ui.chili.LocalPlaybackProfile
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileMapping
import com.github.damontecres.wholphin.ui.chili.statusText
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.applyTo
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.calculateEdgeSize
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguage
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguageType
import com.github.damontecres.wholphin.ui.preferences.user.UserPreferencesViewModel
import com.github.damontecres.wholphin.util.Media3SubtitleOverride
import kotlinx.serialization.Serializable

private val schriftOptionen =
    listOf(
        SubtitleSettings.FontSize,
        SubtitleSettings.FontColor,
        SubtitleSettings.FontBold,
        SubtitleSettings.FontItalic,
        SubtitleSettings.FontOpacity,
    )

private val randOptionen =
    listOf(SubtitleSettings.EdgeStylePref, SubtitleSettings.EdgeColor, SubtitleSettings.EdgeThickness)

private val hintergrundOptionen =
    listOf(SubtitleSettings.BackgroundStylePref, SubtitleSettings.BackgroundColor, SubtitleSettings.BackgroundOpacity)

private val mehrOptionen = listOf(SubtitleSettings.Margin, SubtitleSettings.ImageOpacity)

/** Language options that match [filter] (by name); the special entries stay while it is empty. */
fun sprachenFiltern(
    optionen: List<PreferredLanguageType>,
    filter: String,
): List<PreferredLanguageType> {
    val f = filter.trim()
    if (f.isEmpty()) return optionen
    return optionen.filter { it is PreferredLanguageType.Language && (it.name.contains(f, true) || it.iso.contains(f, true)) }
}

/** Value stored for a chosen language option (Wholphin's UserProfilePreferencesPage does the same). */
fun sprachWert(option: PreferredLanguageType): String? =
    when (option) {
        PreferredLanguageType.AnyLanguage -> UserProfileSettings.PREFER_ANY_LANGUAGE
        PreferredLanguageType.OriginalLanguage -> UserProfileSettings.PREFER_ORIGINAL_LANGUAGE
        is PreferredLanguageType.Language -> option.iso
        is PreferredLanguageType.ServerProfile -> UserProfileSettings.USE_USER_PROFILE
        PreferredLanguageType.Divider -> null
    }

@Serializable
data object HandyUntertitelEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyUntertitelSeite()
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HandyUntertitelSeite(
    viewModel: HandyAppEinstellungenViewModel = hiltViewModel(),
    profil: UserPreferencesViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val profilPrefs by profil.userAppPreferences.collectAsState()
    val audio by profil.audioLanguage.collectAsState()
    val untertitel by profil.subtitleLanguage.collectAsState()
    // true = audio, false = subtitles, null = closed
    var sprachDialog by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var zweitDialog by rememberSaveable { mutableStateOf(false) }
    val stilAendern: ((SubtitlePreferences) -> SubtitlePreferences) -> Unit = { f ->
        viewModel.aendern { app -> app.updateInterfacePreferences { subtitlesPreferences = f(subtitlesPreferences) } }
    }

    val konto = LocalPlaybackProfile.current
    val keine = stringResource(R.string.chili_audio_fallback_none)
    val zweitAudio = remember(audio, konto.values, keine) { AudioFallbackLanguage.choice(audio, konto.values, keine) }
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_subtitles_audio)) {
        item(key = "t-profil") { HandyAbschnitt(stringResource(R.string.handy_settings_languages)) }
        if (konto.active) {
            // Languages and subtitle mode are account-wide; show whether they are synced.
            item(key = "konto") {
                HandyWertZeile(
                    titel = stringResource(R.string.chili_profile_title),
                    wert = konto.statusText(),
                    onClick = { konto.retry() },
                )
            }
        }
        item(key = "audio") {
            HandyWertZeile(
                titel = stringResource(R.string.preferred_audio_language),
                wert = audio.selected.displayString.getString(),
                onClick = { sprachDialog = true },
                aktiv = audio.options.isNotEmpty(),
            )
        }
        if (AudioFallbackLanguage.applies(konto, audio)) {
            item(key = "audio2") {
                HandyWertZeile(
                    titel = stringResource(R.string.chili_audio_fallback_language),
                    wert = zweitAudio.selected.displayString.getString(),
                    onClick = { zweitDialog = true },
                )
            }
        }
        item(key = "untertitel") {
            HandyWertZeile(
                titel = stringResource(R.string.preferred_subtitle_language),
                wert = untertitel.selected.displayString.getString(),
                onClick = { sprachDialog = false },
                aktiv = untertitel.options.isNotEmpty(),
            )
        }
        item(key = "modus") {
            HandyEinstellung(
                UserProfileSettings.SubtitleModePref,
                profilPrefs,
                { f -> profil.updatePreferences(PlaybackProfileMapping.SUBTITLES, f) },
            )
            HandyHinweis(stringResource(R.string.handy_settings_languages_hint))
        }

        val p = prefs
        if (p != null) {
            val stil = p.interfacePreferences.subtitlesPreferences
            stickyHeader(key = "vorschau") { UntertitelVorschau(stil) }
            item(key = "t-schrift") { HandyAbschnitt(stringResource(R.string.font)) }
            schriftOptionen.forEach { pref -> item(key = "s-${pref.title}") { HandyEinstellung(pref, stil, stilAendern) } }
            item(key = "t-rand") { HandyAbschnitt(stringResource(R.string.edge_style)) }
            randOptionen.forEach { pref -> item(key = "r-${pref.title}") { HandyEinstellung(pref, stil, stilAendern) } }
            item(key = "t-hg") { HandyAbschnitt(stringResource(R.string.background)) }
            hintergrundOptionen.forEach { pref -> item(key = "h-${pref.title}") { HandyEinstellung(pref, stil, stilAendern) } }
            item(key = "t-mehr") { HandyAbschnitt(stringResource(R.string.more)) }
            mehrOptionen.forEach { pref -> item(key = "m-${pref.title}") { HandyEinstellung(pref, stil, stilAendern) } }
            item(key = "reset") {
                HandyWertZeile(
                    titel = stringResource(R.string.handy_settings_subtitles_reset),
                    wert = null,
                    onClick = { stilAendern { it.toBuilder().apply { resetSubtitles() }.build() } },
                )
            }
        }
    }

    sprachDialog?.let { istAudio ->
        SprachDialog(
            titel = stringResource(if (istAudio) R.string.preferred_audio_language else R.string.preferred_subtitle_language),
            sprache = if (istAudio) audio else untertitel,
            onWahl = { option ->
                sprachDialog = null
                val wert = sprachWert(option) ?: return@SprachDialog
                profil.updatePreferences(if (istAudio) PlaybackProfileMapping.AUDIO else PlaybackProfileMapping.SUBTITLE) {
                    if (istAudio) it.copy(preferredAudioLanguage = wert) else it.copy(preferredSubtitleLanguage = wert)
                }
            },
            onSchliessen = { sprachDialog = null },
        )
    }
    if (zweitDialog) {
        SprachDialog(
            titel = stringResource(R.string.chili_audio_fallback_language),
            sprache = zweitAudio,
            onWahl = { option ->
                zweitDialog = false
                AudioFallbackLanguage.change(option)?.let(konto::select)
            },
            onSchliessen = { zweitDialog = false },
        )
    }
}

/** Sample subtitles in the current style over a picture, as on the TV's style page. */
@OptIn(UnstableApi::class)
@Composable
private fun UntertitelVorschau(stil: SubtitlePreferences) {
    val density = LocalDensity.current
    val beispiel = stringResource(R.string.handy_settings_subtitles_sample)
    Box(
        Modifier
            .fillMaxWidth()
            .height(140.dp)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Image(
            painter = painterResource(R.mipmap.eclipse),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        AndroidView(
            factory = { SubtitleView(it) },
            update = {
                stil.applyTo(it)
                Media3SubtitleOverride(stil.calculateEdgeSize(density)).apply(it)
                it.setCues(listOf(Cue.Builder().setText(beispiel).build()))
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Full-screen language list with a filter field. */
@Composable
private fun SprachDialog(
    titel: String,
    sprache: PreferredLanguage,
    onWahl: (PreferredLanguageType) -> Unit,
    onSchliessen: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val liste = remember(sprache.options, filter) { sprachenFiltern(sprache.options, filter) }
    Dialog(onDismissRequest = onSchliessen, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { HandyKopf(titel, onZurueck = onSchliessen) },
        ) { innen ->
            Column(Modifier.fillMaxSize().padding(innen)) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    label = { Text(stringResource(R.string.handy_settings_filter)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    // Several cultures can share a language code, so the position is part of the key.
                    itemsIndexed(liste, key = { i, o -> "$i-${sprachSchluessel(o)}" }) { _, option ->
                        if (option == PreferredLanguageType.Divider) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { onWahl(option) }
                                        .heightIn(min = 52.dp)
                                        .padding(horizontal = 8.dp),
                            ) {
                                RadioButton(selected = option == sprache.selected, onClick = { onWahl(option) })
                                Text(option.displayString.getString(), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun sprachSchluessel(option: PreferredLanguageType): String =
    when (option) {
        PreferredLanguageType.AnyLanguage -> "any"
        PreferredLanguageType.OriginalLanguage -> "original"
        PreferredLanguageType.Divider -> "divider"
        is PreferredLanguageType.Language -> "l-${option.iso}"
        is PreferredLanguageType.ServerProfile -> "server"
    }
