package app.chilifin.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Strings.direction: LayoutDirection
    get() = if (code == "ar" || code == "he") LayoutDirection.Rtl else LayoutDirection.Ltr

/** A tentative selection changes the prompt immediately, without writing until Continue. */
@Composable
internal fun LanguageSetup(preference: DesktopUiLanguage) {
    val choices = UiLanguage.languages
    var index by remember(preference) { mutableIntStateOf(choices.indexOf(preference.strings.lang)) }
    val choice = choices[index]
    val strings = choice.resolveStrings()
    val labels = uiLanguageStrings(strings)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (index - 2).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    var failed by remember { mutableStateOf(false) }
    fun select(next: Int) {
        index = next.coerceIn(choices.indices)
        failed = false
        focus.requestFocus()
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(index) {
        val layout = list.layoutInfo
        if (layout.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }) {
            list.scrollToItem((index - 2).coerceAtLeast(0))
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides strings.direction) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(32.dp).onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> select(index - 1)
                        Key.DirectionDown -> select(index + 1)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("ChiliFin", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = ChillColors.accent)
                Text(labels.choose, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Box(Modifier.weight(1f, fill = false).heightIn(max = 352.dp).background(ChillColors.surface, MaterialTheme.shapes.large)) {
                    LazyColumn(Modifier.fillMaxWidth().selectableGroup(), state = list) {
                        itemsIndexed(choices, key = { _, lang -> requireNotNull(lang.storedCode) }) { i, lang ->
                            val checked = index == i
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                                    .background(if (checked) ChillColors.surface2 else Color.Transparent, MaterialTheme.shapes.medium)
                                    .selectable(checked, role = Role.RadioButton, onClick = { select(i) })
                                    .heightIn(min = 44.dp).padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                RadioButton(checked, onClick = null)
                                Text(lang.nativeName, color = if (checked) ChillColors.accent else ChillColors.text)
                            }
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 10.dp))
                }
                if (failed) Text(strings.cannotSave, color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = { failed = !preference.select(choice) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(focus),
                ) {
                    Text(labels.continueLabel)
                }
            }
        }
    }
}
