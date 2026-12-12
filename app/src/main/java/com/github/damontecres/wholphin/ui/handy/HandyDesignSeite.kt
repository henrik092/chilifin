package com.github.damontecres.wholphin.ui.handy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.shared.theme.PlayerTheme
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.theme.LocalChiliTheme
import kotlinx.serialization.Serializable

@Serializable
data object HandyDesignZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        val auswahl = LocalChiliTheme.current
        val aktuell = auswahl.theme ?: PlayerTheme.TURQUOISE
        val namen = stringArrayResource(R.array.app_theme_colors)

        HandyEinstellungenRahmen(stringResource(R.string.handy_theme_title)) {
            item(key = "sync") {
                HandyHinweis(stringResource(R.string.handy_theme_sync))
                if (auswahl.failed) {
                    Text(
                        text = stringResource(R.string.handy_theme_sync_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier =
                            Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            item(key = "themes") {
                Column(Modifier.selectableGroup()) {
                    PlayerTheme.entries.forEach { thema ->
                        HandyDesignZeile(
                            thema = thema,
                            name = namen[thema.ordinal],
                            ausgewaehlt = thema == aktuell,
                            onClick = { auswahl.select(thema) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HandyDesignZeile(
    thema: PlayerTheme,
    name: String,
    ausgewaehlt: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = ausgewaehlt, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(36.dp)
                    .background(Color(thema.background), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
        ) {
            Box(Modifier.size(20.dp).background(Color(thema.accent), CircleShape))
        }
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (ausgewaehlt) {
            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
