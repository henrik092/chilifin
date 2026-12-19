package com.github.damontecres.wholphin.ui.chili

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Text as TvText
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.handy.HandyThema
import com.github.damontecres.wholphin.ui.tryRequestFocus
import java.util.Locale

@Composable
internal fun FirstLanguageScreen(
    phone: Boolean,
    confirm: (String) -> Unit,
) {
    val context = LocalContext.current
    val device = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val languages =
        remember(device) {
            val tags = appLanguageTags(context)
            val suggested = suggestedLanguage(tags, device)
            tags.map { tag ->
                val locale = Locale.forLanguageTag(tag)
                tag to locale.nativeLanguageName()
            }.sortedWith(compareBy({ it.first != suggested }, { it.second.lowercase(Locale.ROOT) }))
        }
    if (phone) {
        HandyThema {
            Surface(modifier = Modifier.fillMaxSize()) {
                PhoneLanguages(languages, confirm)
            }
        }
    } else {
        TvLanguages(languages, confirm)
    }
}

@Composable
private fun PhoneLanguages(
    languages: List<Pair<String, String>>,
    confirm: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(languages.first().first) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    // Preview the heading and action in the chosen language, even if the device language is unfamiliar.
    val preview =
        remember(configuration, selected) {
            context.createConfigurationContext(Configuration(configuration).apply { setLocale(Locale.forLanguageTag(selected)) })
        }
    Column(
        modifier = Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(preview.getString(R.string.chili_choose_language), style = MaterialTheme.typography.headlineSmall)
        LazyColumn(Modifier.weight(1f).widthIn(max = 480.dp).selectableGroup()) {
            items(languages, key = { it.first }) { (tag, name) ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected == tag, role = Role.RadioButton) { selected = tag }
                            .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    RadioButton(selected = selected == tag, onClick = null)
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Button(onClick = { confirm(selected) }, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 48.dp)) {
            Text(preview.getString(R.string.chili_continue))
        }
    }
}

@Composable
private fun TvLanguages(
    languages: List<Pair<String, String>>,
    confirm: (String) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequestFocus() }
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        TvText(
            text = stringResource(R.string.chili_choose_language),
            style = TvTheme.typography.displaySmall,
            modifier = Modifier.weight(1f),
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(languages, key = { it.first }) { (tag, name) ->
                val suggested = tag == languages.first().first
                ListItem(
                    selected = suggested,
                    headlineContent = { TvText(name) },
                    onClick = { confirm(tag) },
                    modifier = if (suggested) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
}
