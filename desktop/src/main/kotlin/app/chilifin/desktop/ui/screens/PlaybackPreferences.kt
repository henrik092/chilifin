package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.player.letterOf
import app.chilifin.desktop.player.playerOptionStrings
import app.chilifin.desktop.player.resolutionLabel
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import app.chilifin.player.QualityLimits
import app.chilifin.shared.desktop.DesktopPlaybackSettings
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.PlaybackSettings

internal val SUBTITLE_MODES = listOf("auto", "default", "smart", "always", "forced", "off")
internal val SEGMENT_MODES = listOf(PlayerPrefs.ASK, PlayerPrefs.AUTO, PlayerPrefs.OFF)

/**
 * Result of a key press while a shortcut waits for its new letter: null = keep waiting,
 * "" = cancelled, otherwise the new shortcut string (letters swap when already bound).
 */
internal fun shortcutCapture(shortcuts: String, action: String, key: Key, modified: Boolean): String? {
    if (key == Key.Escape) return ""
    if (modified) return null
    val letter = letterOf(key) ?: return null
    val updated = PlayerPolicy.rebind(shortcuts, action, letter)
    return updated.takeIf { PlayerPolicy.valid("shortcuts", it) }
}

/**
 * The player settings: the signed-in account's synced choices (only edited fields are sent) and
 * this device's own choices (bitrate, maximum resolution, ASS space), which never leave the device.
 */
@Composable
internal fun PlaybackPreferences(app: AppState, modifier: Modifier) {
    val s = LocalStrings.current
    Surface(modifier = modifier, color = ChillColors.surface, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            app.playbackSettings?.let { account ->
                androidx.compose.runtime.key(account) { AccountPlayback(app, account, s) }
                Spacer(Modifier.height(16.dp))
            }
            DevicePlayback(app, s)
        }
    }
}

@Composable
private fun AccountPlayback(app: AppState, account: DesktopPlaybackSettings, s: Strings) {
    val values by account.values.collectAsState()
    val failed by account.failed.collectAsState()
    val pending by account.pending.collectAsState()
    val cacheFailed by account.cacheFailed.collectAsState()
    val p = PlayerPrefs.effective(values, account.fallback)
    fun set(key: String, value: String) = account.select(mapOf(key to value))

    Text(s.accountPlayback, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
    Text(
        when {
            failed || cacheFailed -> s.settingsLocal
            pending -> s.settingsPending
            else -> s.settingsSynced
        },
        color = if (failed || cacheFailed) MaterialTheme.colorScheme.error else ChillColors.text2,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
    ChoiceRow(nextWhenLabel(s), p.nextWhen, NextUpTiming.choices, { nextWhenValue(s, it) }) { set(NextUpTiming.KEY, it) }
    ToggleRow(s.autoPlayNext, p.autoplay) { set("autoplay", it.toString()) }
    if (p.autoplay) {
        ChoiceRow(s.askAfter, p.still, PlayerPolicy.choices("still"), s::episodeLimit) { set("still", it.toString()) }
        ChoiceRow(s.nextDelay, p.delay, PlayerPolicy.choices("delay"), s::delayValue) { set("delay", it.toString()) }
    }
    ChoiceRow(s.skipBack, p.back, PlayerPolicy.choices("back"), { "$it s" }) { set("back", it.toString()) }
    ChoiceRow(s.skipForward, p.forward, PlayerPolicy.choices("forward"), { "$it s" }) { set("forward", it.toString()) }
    ChoiceRow(s.resumeBack, p.resumeBack, PlayerPolicy.choices("resumeBack"),
        { if (it == 0) s.segmentMode("off") else "$it s" }) { set("resumeBack", it.toString()) }
    if (p.resumeBack > 0) {
        ChoiceRow(s.minPause, p.minPause, PlayerPolicy.choices("minPause"), s::delayValue) { set("minPause", it.toString()) }
    }

    SectionTitle(s.segmentsHeading)
    PlayerPrefs.SEGMENT_KEYS.forEach { key ->
        ChoiceRow(s.segmentName(key), p.segmentModes.getValue(key), SEGMENT_MODES, s::segmentMode) { set(key, it) }
    }
    ChoiceRow(s.skipDuration, p.intro, PlayerPolicy.choices("intro"), { "$it s" }) { set("intro", it.toString()) }

    SectionTitle(s.audio + " · " + s.subtitles)
    LanguagePreference("audio", s.audioLanguage, p.audio, s) { set("audio", it) }
    // Only a language can be missing from a file; the other choices are their own fallback.
    if (p.audio !in setOf("", "any", "original")) {
        LanguagePreference("audioFallback", s.audioFallbackLanguage, p.audioFallback, s) { set("audioFallback", it) }
    }
    ChoiceRow(s.subtitleMode, p.subtitles, SUBTITLE_MODES.filter { PlayerPolicy.valid("subtitles", it) }, s::subtitleModeName) { set("subtitles", it) }
    if (p.subtitles != "off") {
        LanguagePreference("subtitle", s.subtitleLanguage, p.subtitle, s) { set("subtitle", it) }
    }

    SectionTitle(s.shortcutsHeading)
    ShortcutEditor(app, p.shortcuts, s) { set("shortcuts", it) }
    Text(
        s.keyboardHelp(p.back, p.forward, p.shortcuts),
        color = ChillColors.text2,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun ShortcutEditor(app: AppState, shortcuts: String, s: Strings, change: (String) -> Unit) {
    var editing by remember { mutableStateOf<String?>(null) }
    val action = editing
    // While waiting, every key goes here first: Esc must not leave the page, letters must not
    // reach anything else.
    DisposableEffect(action, shortcuts) {
        if (action != null) {
            app.keyCapture = handler@{ e: KeyEvent ->
                if (e.type != KeyEventType.KeyDown) return@handler true
                val result = shortcutCapture(shortcuts, action, e.key, e.isCtrlPressed || e.isAltPressed || e.isMetaPressed)
                    ?: return@handler true
                editing = null
                if (result.isNotEmpty() && result != shortcuts) change(result)
                true
            }
        }
        onDispose { if (action != null) app.keyCapture = null }
    }
    PlayerPolicy.shortcutActions.forEachIndexed { i, a ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(s.shortcutAction(a), Modifier.weight(1f))
            TextButton(
                onClick = { editing = if (editing == a) null else a },
                modifier = Modifier.semantics { contentDescription = "${s.shortcutAction(a)}: ${s.changeShortcut}" },
            ) {
                Text(if (editing == a) s.pressLetter else shortcuts.getOrNull(i)?.uppercase().orEmpty())
            }
        }
    }
    OutlinedButton(
        onClick = {
            editing = null
            change(PlayerPrefs.default("shortcuts"))
        },
        modifier = Modifier.padding(top = 4.dp),
    ) { Text(s.resetShortcuts) }
}

@Composable
private fun DevicePlayback(app: AppState, s: Strings) {
    var settings by remember(app) { mutableStateOf(app.sessions.settings.playback.normalized()) }
    var failed by remember { mutableStateOf(false) }
    fun change(updated: PlaybackSettings) {
        val normalized = updated.normalized()
        failed = runCatchingCancellable {
            app.store.updateSettings { it.copy(playback = normalized) }
            settings = normalized
        }.isFailure
    }
    Text(s.devicePlayback, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
    ChoiceRow(s.qualityLimit, settings.bitrateMbps, PlaybackSettings.bitrateLimits, {
        if (it == 0) s.originalQuality else "$it Mbit/s"
    }) { change(settings.copy(bitrateMbps = it)) }
    val o = playerOptionStrings(s.code)
    ChoiceRow(o.maxResolution, settings.maxHeight, QualityLimits.resolutions, { resolutionLabel(it, o) }) {
        change(settings.copy(maxResolution = it))
    }
    ToggleRow(s.reserveAssSpace, settings.reserveAssSpace) { change(settings.copy(reserveAssSpace = it)) }
    CaptionStylePreferences(settings.captions) { change(settings.copy(captions = it)) }
    if (failed) Text(s.cannotSave, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = ChillColors.text2, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ChoiceRow(label: String, current: T, choices: List<T>, text: (T) -> String, change: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
                Text(text(current))
                Icon(ChillIcons.ChevronRight, null)
            }
            if (open) DismissOnBack { open = false }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(text(choice)) },
                        trailingIcon = { if (choice == current) Icon(ChillIcons.Check, null) },
                        // Choosing the shown value is still an explicit choice and is saved.
                        onClick = { open = false; change(choice) },
                    )
                }
            }
        }
    }
}

// Labels of the account field "nextWhen" (same wording as the browser; Android keeps Wholphin's).
internal fun nextWhenLabel(s: Strings): String =
    if (s === GermanStrings) "Nächste Folge anzeigen" else "Show the next episode"

internal fun nextWhenValue(s: Strings, value: String): String {
    val german = s === GermanStrings
    return when (value) {
        NextUpTiming.CREDITS -> if (german) "Während des Abspanns" else "During the credits"
        NextUpTiming.NEVER -> if (german) "Nie" else "Never"
        else -> if (german) "Am Ende der Folge" else "At the end"
    }
}
