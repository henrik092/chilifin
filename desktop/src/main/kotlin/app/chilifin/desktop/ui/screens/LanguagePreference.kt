package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.DismissOnBack
import app.chilifin.desktop.ui.Strings
import app.chilifin.player.PlayerPolicy
import java.text.Collator
import java.util.Locale

/** Keep an account's ISO 639-2 code even if the language has no two-letter equivalent. */
internal fun languageOptions(field: String, current: String): List<String> {
    val special = when (field) {
        "audio" -> listOf("", "any", "original")
        // A second language only stands in for a language, so it has no keywords of its own.
        "audioFallback" -> listOf("")
        else -> listOf("", "any")
    }
    return (special + PlayerPolicy.languageCodes + current).distinct().filter { PlayerPolicy.valid(field, it) }
}

internal data class LanguageRow(val code: String, val label: String) {
    fun matches(query: String): Boolean {
        val term = query.trim()
        return term.isEmpty() || label.contains(term, ignoreCase = true) ||
            code.equals(term, ignoreCase = true) || code == PlayerPolicy.language(term)
    }
}

internal fun languageRows(field: String, current: String, s: Strings): List<LanguageRow> {
    val collator = Collator.getInstance(Locale.forLanguageTag(s.code))
    val rows = languageOptions(field, current).map { LanguageRow(it, s.languageChoice(it, field)) }
    val (pinned, others) = rows.partition { it.code.isEmpty() || it.code == "original" || it.code == "any" || it.code == current }
    return pinned + others.sortedWith { a, b -> collator.compare(a.label, b.label) }
}

@Composable
internal fun LanguagePreference(field: String, label: String, current: String, s: Strings, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Text(s.languageChoice(current, field))
            Icon(ChillIcons.ChevronRight, null)
        }
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val languages = remember(field, current, s) { languageRows(field, current, s) }
    val results = remember(languages, query) { languages.filter { it.matches(query) } }
    val search = remember { FocusRequester() }
    fun select(code: String) {
        open = false
        change(code)
    }
    DismissOnBack { open = false }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(s.search) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(search).onPreviewKeyEvent { e ->
                        if (e.key == Key.Enter && results.size == 1) {
                            if (e.type == KeyEventType.KeyUp) select(results.single().code)
                            true
                        } else false
                    },
                )
                LaunchedEffect(Unit) { search.requestFocus() }
                if (results.isEmpty()) Text(s.nothingFound(query), Modifier.padding(vertical = 12.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(results, key = { it.code }) { row ->
                        DropdownMenuItem(
                            text = { Text(row.label) },
                            trailingIcon = { if (row.code == current) Icon(ChillIcons.Check, null) },
                            onClick = { select(row.code) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(s.cancel) } },
    )
}
