package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.DismissOnBack
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.browse
import app.chilifin.player.browse.HomeRows
import app.chilifin.shared.browse.HomeRow
import app.chilifin.shared.desktop.DesktopBrowseSettings

internal val HomeRow.rowId: String
    get() = when (kind) {
        HomeRow.Kind.RESUME -> "resume"
        HomeRow.Kind.NEXT_UP -> "next"
        HomeRow.Kind.LATEST -> library?.id.orEmpty()
    }

internal fun HomeRow.title(s: Strings): String = when (kind) {
    HomeRow.Kind.RESUME -> s.continueWatching
    HomeRow.Kind.NEXT_UP -> s.nextUp
    HomeRow.Kind.LATEST -> s.latestIn(library?.name.orEmpty())
}

internal class HomeArrangement(private val settings: DesktopBrowseSettings, private val owner: String) {
    var order by mutableStateOf(settings.current(owner).homeOrder)
        private set
    var hidden by mutableStateOf(settings.current(owner).hiddenRows)
        private set

    fun move(available: List<String>, id: String, delta: Int) {
        order = HomeRows.move(HomeRows.order(available, order), id, delta)
        settings.home(owner, order, hidden)
    }

    fun toggle(id: String) {
        hidden = HomeRows.toggle(hidden, id)
        settings.home(owner, order, hidden)
    }
}

@Composable
internal fun rememberHomeArrangement(app: AppState, page: Page.Home, owner: String) =
    remember(page, owner) { HomeArrangement(app.browseSettings, owner) }

@Composable
internal fun CustomizeHomeButton(arrangement: HomeArrangement, rows: List<HomeRow>) {
    if (rows.isEmpty()) return
    val s = LocalStrings.current
    val b = s.browse
    var editing by remember(arrangement) { mutableStateOf(false) }
    IconButton(onClick = { editing = true }) { Icon(ChillIcons.Tune, b.customize) }
    if (!editing) return
    DismissOnBack { editing = false }
    val ids = rows.map { it.rowId }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(b.customize) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(rows, key = { _, row -> row.rowId }) { index, row ->
                    val id = row.rowId
                    val label = row.title(s)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = id !in arrangement.hidden,
                            onCheckedChange = { arrangement.toggle(id) },
                            modifier = Modifier.semantics { contentDescription = label },
                        )
                        Text(label, Modifier.weight(1f))
                        IconButton({ arrangement.move(ids, id, -1) }, enabled = index > 0) {
                            Icon(ChillIcons.ChevronRight, b.moveUp + " · " + label, Modifier.rotate(-90f))
                        }
                        IconButton({ arrangement.move(ids, id, 1) }, enabled = index < rows.lastIndex) {
                            Icon(ChillIcons.ChevronRight, b.moveDown + " · " + label, Modifier.rotate(90f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ editing = false }) { Text(s.back) } },
    )
}
