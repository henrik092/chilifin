package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.player.StartChoice
import app.chilifin.desktop.player.trackLabel
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.serializer.toUUID

/**
 * Version, audio and subtitle choice of one detail page, for one account. Loaded beside the page
 * and never before the play button works: until it is there (or if it fails), playback is simply
 * automatic.
 */
internal class StartChoiceState(val session: Session, val itemId: String) {
    var options by mutableStateOf<List<VersionOption>>(emptyList())
        private set
    var selection by mutableStateOf(StartSelection())

    /** What the play buttons hand to the player; null = everything automatic. */
    val choice: StartChoice? get() = selection.toChoice()

    private var loadedFor: Int? = null

    fun leavePage() {
        loadedFor = null
    }

    suspend fun refresh(playbackTick: Int, current: () -> Session?) {
        if (loadedFor != playbackTick && load(current)) loadedFor = playbackTick
    }

    /**
     * Media sources of the item, one small request without images or user data. Choices that no
     * longer exist after a reload fall back to automatic. Returns whether the answer is shown.
     */
    suspend fun load(current: () -> Session?): Boolean {
        val loaded = runCatchingCancellable {
            val dto = session.api.itemsApi.getItems(
                userId = session.userId,
                ids = listOf(itemId.toUUID()),
                fields = listOf(ItemFields.MEDIA_SOURCES),
                enableImages = false,
                enableUserData = false,
            ).content.items.firstOrNull()
            versionOptions(dto?.mediaSources.orEmpty(), session.api.baseUrl.orEmpty())
        }.onFailure { println("versions and tracks unavailable: ${it.message}") }.getOrNull() ?: return false
        // An answer for an account that is no longer signed in stays private to it.
        currentCoroutineContext().ensureActive()
        if (current() !== session) return false
        selection = selection.validIn(loaded, selection.version(options))
        options = loaded
        return true
    }
}

/**
 * The choice state of [page] for the signed-in account. The page keeps it while it is in the back
 * stack, so the choice survives a person page or the player. Recheck it on each visit in
 * case the selected file disappeared while the page was hidden.
 */
@Composable
internal fun rememberStartChoice(app: AppState, page: Page.Movie): StartChoiceState? {
    val session = app.session ?: return null
    val state = remember(page, session) { page.startChoice.of(session) { StartChoiceState(it, page.itemId) } }
    DisposableEffect(state) { onDispose { state.leavePage() } }
    LaunchedEffect(state, app.refreshTick) { state.refresh(app.playbackTick) { app.session } }
    return state
}

/**
 * Version, audio and subtitle menus under the play buttons. Only shown where there is a choice:
 * several versions, several audio tracks, any subtitle track.
 */
@Composable
internal fun StartChoicePicker(app: AppState, item: MediaItem, state: StartChoiceState) {
    val options = state.options
    val selection = state.selection
    val version = selection.version(options) ?: return
    val s = LocalStrings.current
    val t = startChoiceStrings(s.code)
    val prefs = app.playerPrefs()
    val (autoAudio, autoSubtitle) = remember(version, item.id, prefs, selection.audioIndex) {
        automaticTracks(item, version, prefs, selection.audioIndex)
    }
    fun label(track: StreamTrack?) = track?.let { trackLabel(it, s) }
    val showVersions = options.size > 1
    val showAudio = version.audio.size > 1
    val showSubtitles = version.subtitles.isNotEmpty()
    MediaInfoButton(version, t.audio, t.subtitles, ::label)
    if (!showVersions && !showAudio && !showSubtitles) return
    Spacer(Modifier.height(14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showVersions) {
            ChoiceMenu(
                label = t.version,
                value = versionName(version, options, t),
                entries = options.map { v -> Entry(versionName(v, options, t), v.id == version.id) { state.selection = selection.withVersion(v.id) } },
            )
        }
        if (showAudio) {
            val auto = t.automatic(label(version.audio.firstOrNull { it.index == autoAudio }))
            val chosen = version.audio.firstOrNull { it.index == selection.audioIndex }
            ChoiceMenu(
                label = t.audio,
                value = label(chosen) ?: auto,
                entries = listOf(Entry(auto, chosen == null) { state.selection = selection.copy(audioIndex = null) }) +
                    version.audio.map { a -> Entry(trackLabel(a, s), a == chosen) { state.selection = selection.withTracks(version, audio = a.index) } },
            )
        }
        if (showSubtitles) {
            val off = selection.subtitleIndex == PlaybackService.SUBTITLES_OFF
            val auto = t.automatic(label(version.subtitles.firstOrNull { it.index == autoSubtitle }) ?: t.off)
            val chosen = version.subtitles.firstOrNull { it.index == selection.subtitleIndex }
            ChoiceMenu(
                label = t.subtitles,
                value = when {
                    off -> t.off
                    chosen != null -> trackLabel(chosen, s)
                    else -> auto
                },
                entries = listOf(
                    Entry(auto, !off && chosen == null) { state.selection = selection.copy(subtitleIndex = null) },
                    Entry(t.off, off) { state.selection = selection.withTracks(version, subtitle = PlaybackService.SUBTITLES_OFF) },
                ) + version.subtitles.map { sub ->
                    Entry(trackLabel(sub, s), sub == chosen) { state.selection = selection.withTracks(version, subtitle = sub.index) }
                },
            )
        }
    }
}

private class Entry(val text: String, val selected: Boolean, val pick: () -> Unit)

/** The version's own name; unnamed versions are numbered in server order. */
private fun versionName(v: VersionOption, all: List<VersionOption>, t: StartChoiceStrings): String =
    v.name ?: t.versionNumber(all.indexOf(v) + 1)

@Composable
private fun ChoiceMenu(label: String, value: String, entries: List<Entry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.widthIn(max = 360.dp).pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = "$label: $value" },
        ) {
            Column {
                Text(label, color = ChillColors.text2, fontSize = 11.sp, maxLines = 1)
                Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (open) DismissOnBack { open = false }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { e ->
                DropdownMenuItem(
                    text = { Text(e.text) },
                    trailingIcon = { if (e.selected) Icon(ChillIcons.Check, null, Modifier.size(18.dp)) },
                    onClick = { open = false; e.pick() },
                )
            }
        }
    }
}

/** Texts of the choice before playback. */
internal class StartChoiceStrings(
    val version: String,
    val audio: String,
    val subtitles: String,
    val off: String,
    private val automaticWord: String,
    private val versionWord: String,
) {
    /** "Automatic" with what it will pick, e.g. "Automatic (German)". */
    fun automatic(pick: String?): String = if (pick == null) automaticWord else "$automaticWord ($pick)"
    fun versionNumber(n: Int): String = "$versionWord $n"
}

internal fun startChoiceStrings(language: String): StartChoiceStrings = localizedStartChoiceStrings(language)

private val localizedStartChoiceStrings = Localized { lang ->
    if (lang === UiLanguage.GERMAN) GermanStartChoiceStrings else catalogStartChoiceStrings(lang)
}
internal val EnglishStartChoiceStrings get() = localizedStartChoiceStrings(UiLanguage.ENGLISH)

private fun catalogStartChoiceStrings(lang: UiLanguage) = StartChoiceStrings(
    version = lang.text("Version"),
    audio = lang.text("Audio"),
    subtitles = lang.text("Subtitles"),
    off = lang.text("Off"),
    automaticWord = lang.text("Automatic"),
    versionWord = lang.text("Version"),
)

internal val GermanStartChoiceStrings = StartChoiceStrings(
    version = "Version",
    audio = "Audio",
    subtitles = "Untertitel",
    off = "Aus",
    automaticWord = "Automatisch",
    versionWord = "Version",
)
