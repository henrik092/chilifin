package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.discover.DiscoverSearchBlock
import app.chilifin.desktop.discover.discoverSearchSection
import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.player.RendererChoice
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.DefaultPlayerTheme
import app.chilifin.shared.desktop.DesktopThemeSettings
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.desktop.ui.uiLanguageStrings
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.browse.groupSearchResults
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.landscapeImage
import app.chilifin.shared.theme.PlayerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private fun Strings.group(kind: ItemKind) = when (kind) {
    ItemKind.MOVIE -> groupMovies
    ItemKind.SERIES -> groupShows
    ItemKind.EPISODE -> groupEpisodes
    ItemKind.COLLECTION -> groupCollections
    ItemKind.MUSIC_VIDEO -> groupMusicVideos
    ItemKind.PLAYLIST -> playlistStrings(this).playlists
    else -> groupVideos
}

/** Search field at the top; results grouped by kind, updated while typing. */
@Composable
fun SearchScreen(app: AppState, page: Page.Search) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(page.query) {
        val q = page.query.trim()
        if (q.isEmpty()) {
            page.results = null
            return@LaunchedEffect
        }
        delay(300)
        page.results = Load.Loading
        page.results = try {
            Load.Ready(page.browse.search(q))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e)
        }
    }
    PersonSearchEffect(app, page.query, page.people)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(s.search, onBack = null, horizontalPadding = m.margin)
            OutlinedTextField(
                value = page.query,
                onValueChange = { page.query = it },
                placeholder = { Text(s.searchPlaceholder) },
                leadingIcon = { Icon(ChillIcons.Search, null) },
                trailingIcon = {
                    if (page.query.isNotEmpty()) IconButton(onClick = { page.query = "" }) { Icon(ChillIcons.Close, null) }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(horizontal = m.margin).widthIn(max = 720.dp).fillMaxWidth().focusRequester(focus),
            )
            when (val r = page.results) {
                null -> Hint(s.searchPrompt)
                Load.Loading -> Loading()
                is Load.Failed -> ErrorBox(s.errorSearch, r.error, onRetry = { page.query = page.query.trim() + " " })
                is Load.Ready -> {
                    val groups = groupSearchResults(r.value)
                    if (groups.isEmpty() && page.people.isLoading) {
                        Loading()
                    } else if (groups.isEmpty() && page.people.foundNothing) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Text(s.nothingFound(page.query.trim()), color = ChillColors.text2, fontSize = 16.sp)
                            }
                            DiscoverSearchBlock(page.query, m.margin, m.poster) { app.openDiscover() }
                        }
                    } else {
                        LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
                            groups.forEach { (kind, items) ->
                                item(key = kind.name) {
                                    Column(Modifier.padding(horizontal = m.margin, vertical = 12.dp)) {
                                        Text("${s.group(kind)} (${items.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                            val urls = app.images
                                            items.forEach { item ->
                                                if (kind == ItemKind.EPISODE || usesVideoThumbnail(item.kind.name)) {
                                                    val fitImage = landscapeImage(item)?.wide == false
                                                    WideCard(
                                                        item, urls?.landscape(item, 480), m.wide,
                                                        title = if (kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name,
                                                        subtitle = if (kind == ItemKind.EPISODE) s.metaLine(item) + " · " + item.name else s.metaLine(item),
                                                        onOpen = { app.open(item) }, onPlay = { app.play(item) }, fitImage = fitImage,
                                                    )
                                                } else {
                                                    PosterCard(
                                                        item, urls?.card(item, 400), m.poster,
                                                        onOpen = { app.open(item) },
                                                        onPlay = if (item.isPlayable) ({ app.play(item) }) else null,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            personSearchResults(app, page.people, m.margin, m.poster)
                            discoverSearchSection(page.query, m.margin, m.poster) { app.openDiscover() }
                            item { Spacer(Modifier.height(32.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, color = ChillColors.text2, fontSize = 16.sp) }
}

/** Server, user, version, color theme, account switch, sign-out, PIN, Quick Connect approval, playback preferences. */
@Composable
fun AccountScreen(app: AppState) {
    val s = LocalStrings.current
    val session = app.session ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            PageHeader(s.account, onBack = null, horizontalPadding = m.margin)
            Surface(
                color = ChillColors.surface, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.padding(horizontal = m.margin, vertical = 12.dp).widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = ChillColors.accent, shape = RoundedCornerShape(28.dp), modifier = Modifier.size(56.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(session.user.name.take(1).uppercase(), color = ChillColors.onAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(s.signedInAs, color = ChillColors.text2, fontSize = 13.sp)
                            Text(session.user.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Fact(s.server, "${session.server.name} · ${session.server.address}")
                    Fact(s.version, "ChiliFin ${app.version}")
                    Fact(s.player, "mpv · " + when (app.playerOptions.renderer) {
                        RendererChoice.AUTO -> s.autoRenderer
                        RendererChoice.GL -> "OpenGL"
                        RendererChoice.EGL -> "OpenGL (EGL)"
                        RendererChoice.SW -> s.lang.text("Software", "Software")
                    } + if (!app.playerOptions.audio) " · ${s.audioOff} (--mute)" else "")
                    Spacer(Modifier.height(20.dp))
                    UiLanguagePicker(app)
                    app.themeSettings?.let { settings ->
                        Spacer(Modifier.height(20.dp))
                        key(settings) { ThemePicker(settings) }
                    }
                    Spacer(Modifier.height(20.dp))
                    key(session) { AccountActions(app, session) }
                }
            }
            // Saved sign-in protection and approving other devices, per account.
            Surface(
                color = ChillColors.surface, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.padding(horizontal = m.margin).padding(bottom = 12.dp).widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(24.dp)) {
                    // Damaged saved-account data is never used; say where it was kept.
                    app.sessions.accountsProblem?.let { path ->
                        Notice(accountStrings(s).accountsDamaged(path))
                        Spacer(Modifier.height(16.dp))
                    }
                    key(session) {
                        LocalPinSection(app, session)
                        if (app.sessions.pinSupported) Spacer(Modifier.height(24.dp))
                        QuickConnectApprovalSection(app, session)
                    }
                }
            }
            // The key overview sits inside the account part, next to the shortcuts it shows.
            PlaybackPreferences(
                app,
                Modifier.padding(horizontal = m.margin).padding(bottom = 16.dp).widthIn(max = 640.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun UiLanguagePicker(app: AppState) {
    val s = LocalStrings.current
    val l = uiLanguageStrings(s)
    val current = app.uiLanguage.active
    var expanded by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }

    Text(l.heading, color = ChillColors.text2)
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(l.optionName(current))
            Spacer(Modifier.width(8.dp))
            Icon(ChillIcons.ChevronRight, null, Modifier.size(18.dp).rotate(90f))
        }
        if (expanded) DismissOnBack { expanded = false }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            UiLanguage.entries.forEach { option ->
                val isSelected = option == current
                DropdownMenuItem(
                    text = { Text(l.optionName(option)) },
                    onClick = {
                        expanded = false
                        saveFailed = !app.uiLanguage.select(option)
                    },
                    modifier = Modifier.semantics { selected = isSelected },
                    trailingIcon = if (isSelected) {
                        { Icon(ChillIcons.Check, null, tint = ChillColors.accent) }
                    } else null,
                )
            }
        }
    }
    if (saveFailed) {
        Text(
            s.cannotSave,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    } else {
        Text(
            if (app.uiLanguage.isOverridden) l.cliOverrideHint else l.localHint,
            color = ChillColors.text2,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ThemePicker(settings: DesktopThemeSettings) {
    val s = LocalStrings.current
    val theme = settings.theme.collectAsState().value ?: DefaultPlayerTheme
    val failed by settings.failed.collectAsState()
    val cacheFailed by settings.cacheFailed.collectAsState()
    var expanded by remember { mutableStateOf(false) }

    Text(s.colorTheme, color = ChillColors.text2)
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            ThemeSwatch(theme)
            Spacer(Modifier.width(8.dp))
            Text(s.colorThemeName(theme))
            Spacer(Modifier.width(8.dp))
            Icon(ChillIcons.ChevronRight, null, Modifier.size(18.dp).rotate(90f))
        }
        if (expanded) DismissOnBack { expanded = false }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PlayerTheme.entries.forEach { option ->
                val isSelected = option == theme
                DropdownMenuItem(
                    text = { Text(s.colorThemeName(option)) },
                    onClick = {
                        expanded = false
                        settings.select(option)
                    },
                    modifier = Modifier.semantics { selected = isSelected },
                    leadingIcon = { ThemeSwatch(option) },
                    trailingIcon = if (isSelected) {
                        { Icon(ChillIcons.Check, null, tint = ChillColors.accent) }
                    } else null,
                )
            }
        }
    }
    if (!failed && !cacheFailed) {
        Text(s.colorThemeSync, color = ChillColors.text2, style = MaterialTheme.typography.bodySmall)
    } else {
        Text(
            if (cacheFailed) s.colorThemeUnsaved else s.colorThemeLocal,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun ThemeSwatch(theme: PlayerTheme) {
    Box(
        Modifier.size(20.dp).background(Color(theme.background), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(12.dp).background(Color(theme.accent), CircleShape))
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = ChillColors.text2, modifier = Modifier.width(110.dp))
        Text(value)
    }
}
