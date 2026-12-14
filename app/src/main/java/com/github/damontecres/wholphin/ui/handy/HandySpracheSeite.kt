package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// UI language selection on the phone, using Wholphin's local JellyfinUser.uiLanguage field and
// UserSwitchListener -> AppCompatDelegate.setApplicationLocales (same local interface as on TV,
// plus an explicit system default choice). Never synced to Jellyfin and never touches audio or
// subtitle language preferences.

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.ui.chili.appLanguageTags
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.Locale
import javax.inject.Inject

private const val SYSTEM_OPTION_KEY = "_system_default"

/** One selectable UI language entry. [tag] is null for the system default. */
data class UiSprachOption(
    val tag: String?,
    val eigenname: String?,
    val zusatzname: String,
    val englischName: String,
)

/** Normalizes a BCP-47 language tag, or returns null for blank/undetermined tags (system default). */
fun normalisiereSprachTag(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalized = Locale.forLanguageTag(trimmed.replace('_', '-')).toLanguageTag()
    return normalized.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
}

/** True when [optionTag] represents the currently stored [gespeichert] UI language. */
fun istUiSpracheGewaehlt(
    gespeichert: String?,
    optionTag: String?,
): Boolean {
    val aktuell = normalisiereSprachTag(gespeichert)
    val ziel = normalisiereSprachTag(optionTag)
    return if (ziel == null) aktuell == null else aktuell != null && aktuell.equals(ziel, ignoreCase = true)
}

/**
 * Builds the sorted list of UI language options: System default first, followed by all unique
 * valid locales in [tags] (plus [ausgewaehltTag] if already stored outside [tags]).
 */
fun verfuegbareUiSprachen(
    tags: Iterable<String>,
    ausgewaehltTag: String?,
    anzeigeLocale: Locale = Locale.getDefault(),
): List<UiSprachOption> {
    val gesehen = linkedMapOf<String, Locale>()
    fun hinzufuegen(raw: String?) {
        val norm = normalisiereSprachTag(raw) ?: return
        val key = norm.lowercase(Locale.ROOT)
        if (key !in gesehen) {
            gesehen[key] = Locale.forLanguageTag(norm)
        }
    }
    tags.forEach(::hinzufuegen)
    hinzufuegen(ausgewaehltTag)

    val sprachen =
        gesehen.values
            .map { locale ->
                val tag = locale.toLanguageTag()
                val eigen =
                    locale
                        .getDisplayName(locale)
                        .ifBlank { tag }
                        .replaceFirstChar { it.titlecase(locale) }
                val lokal =
                    locale
                        .getDisplayName(anzeigeLocale)
                        .replaceFirstChar { it.titlecase(anzeigeLocale) }
                val englisch =
                    locale
                        .getDisplayName(Locale.ENGLISH)
                        .replaceFirstChar { it.titlecase(Locale.ENGLISH) }
                val zusatz =
                    when {
                        lokal.isNotBlank() -> if (lokal.equals(eigen, ignoreCase = true)) "" else lokal
                        englisch.isNotBlank() && !englisch.equals(eigen, ignoreCase = true) -> englisch
                        else -> ""
                    }
                UiSprachOption(
                    tag = tag,
                    eigenname = eigen,
                    zusatzname = zusatz,
                    englischName = englisch,
                )
            }.sortedBy { (it.eigenname ?: "").lowercase(Locale.ROOT) }

    val systemStandard =
        UiSprachOption(
            tag = null,
            eigenname = null,
            zusatzname = "",
            englischName = "System default",
        )
    return listOf(systemStandard) + sprachen
}

/** Filters UI language options by native name, localized name, English name, tag, or system default label. */
fun uiSprachenFiltern(
    optionen: List<UiSprachOption>,
    filter: String,
    systemStandardText: String,
): List<UiSprachOption> {
    val f = filter.trim()
    if (f.isEmpty()) return optionen
    return optionen.filter { option ->
        if (option.tag == null) {
            systemStandardText.contains(f, ignoreCase = true) || option.englischName.contains(f, ignoreCase = true)
        } else {
            (option.eigenname?.contains(f, ignoreCase = true) == true) ||
                option.zusatzname.contains(f, ignoreCase = true) ||
                option.englischName.contains(f, ignoreCase = true) ||
                option.tag.contains(f, ignoreCase = true)
        }
    }
}

data class HandySpracheState(
    val geladen: Boolean = false,
    val benutzerVorhanden: Boolean = false,
    val verfuegbareTags: List<String> = emptyList(),
    val gespeicherterTag: String? = null,
)

@HiltViewModel
class HandySpracheViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val serverRepository: ServerRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(HandySpracheState())
        val state: StateFlow<HandySpracheState> = _state

        private var speicherJob: Job? = null

        init {
            viewModelScope.launchIO {
                val tags = appLanguageTags(context)
                _state.update { it.copy(geladen = true, verfuegbareTags = tags) }
            }
            viewModelScope.launchIO {
                serverRepository.currentUserFlow.collectLatest { user ->
                    _state.update {
                        it.copy(
                            benutzerVorhanden = user != null,
                            gespeicherterTag = user?.uiLanguage,
                        )
                    }
                }
            }
        }

        fun spracheSetzen(tag: String?) {
            val owner = serverRepository.current.value ?: return
            speicherJob?.cancel()
            speicherJob =
                viewModelScope.launch {
                    serverRepository.setUiLanguage(owner, normalisiereSprachTag(tag))
                }
        }
    }

@Serializable
data object HandySpracheZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandySpracheSeite()
    }
}

@Composable
private fun HandySpracheSeite(viewModel: HandySpracheViewModel = hiltViewModel()) {
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    var filter by rememberSaveable { mutableStateOf("") }
    val systemStandardText = stringResource(R.string.system_default)
    val anzeigeLocale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val optionen =
        remember(state.verfuegbareTags, state.gespeicherterTag, anzeigeLocale) {
            verfuegbareUiSprachen(state.verfuegbareTags, state.gespeicherterTag, anzeigeLocale)
        }
    val gefiltert =
        remember(optionen, filter, systemStandardText) {
            uiSprachenFiltern(optionen, filter, systemStandardText)
        }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.user_interface_language), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        Column(Modifier.fillMaxSize().padding(innen)) {
            HandyHinweis(stringResource(R.string.handy_settings_ui_language_hint))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                label = { Text(stringResource(R.string.handy_settings_filter)) },
                singleLine = true,
                trailingIcon = {
                    if (filter.isNotEmpty()) {
                        IconButton(onClick = { filter = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.handy_clear))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (!state.geladen) {
                HandyLadenKlein()
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().selectableGroup(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(gefiltert, key = { it.tag ?: SYSTEM_OPTION_KEY }) { option ->
                        val ausgewaehlt = istUiSpracheGewaehlt(state.gespeicherterTag, option.tag)
                        val titel = option.eigenname ?: systemStandardText
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = ausgewaehlt,
                                        enabled = state.benutzerVorhanden,
                                        role = Role.RadioButton,
                                        onClick = { viewModel.spracheSetzen(option.tag) },
                                    ).heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = ausgewaehlt,
                                onClick = null,
                                enabled = state.benutzerVorhanden,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(titel, style = MaterialTheme.typography.bodyLarge)
                                if (option.zusatzname.isNotBlank()) {
                                    Text(
                                        option.zusatzname,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (option.tag == null && filter.isBlank()) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        }
                    }
                }
            }
        }
    }
}
