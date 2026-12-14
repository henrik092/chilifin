package app.chilifin.desktop.discover

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.DismissOnBack
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.components.Chip
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.ShelfRow
import app.chilifin.desktop.ui.screens.metricsFor
import app.chilifin.desktop.ui.screens.onEnter
import app.chilifin.shared.discover.SeerrAvailability
import app.chilifin.shared.discover.SeerrConnection
import app.chilifin.shared.discover.SeerrImages
import app.chilifin.shared.discover.SeerrLogin
import app.chilifin.shared.discover.SeerrMediaType
import app.chilifin.shared.discover.SeerrRequestOffer
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRequestRules
import app.chilifin.shared.discover.SeerrDetails
import app.chilifin.shared.discover.SeerrRow
import app.chilifin.shared.discover.SeerrSource
import app.chilifin.shared.discover.SeerrTitle

/** What the Discover page keeps while it is in the back stack. */
class DiscoverPageState {
    val list = LazyListState()
    var query by mutableStateOf("")
}

internal object DiscoverIcons {
    /** Material "Explore" (Apache License 2.0), as in Icons.kt. */
    val Explore: ImageVector = ImageVector.Builder(name = "Explore", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes(
                "M12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1c0.61,0 1.1,-0.49 1.1,-1.1s-0.49,-1.1 -1.1,-1.1zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19z",
            ),
            fill = SolidColor(Color.White),
        ).build()
}

/**
 * Discover page: Seerr's lists (trending, popular, upcoming), a Seerr search, and the detail
 * dialog with the request. Without Seerr it explains why and offers a sign-in for this app run.
 */
@Composable
fun DiscoverScreen(app: AppState, state: DiscoverPageState, onBack: (() -> Unit)? = { app.back() }) {
    val discover = LocalDesktopDiscover.current ?: return
    val t = discoverStrings(LocalStrings.current)
    val connection by discover.connection.collectAsState()
    LaunchedEffect(discover) { discover.open() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(t.discover, onBack = onBack, horizontalPadding = m.margin) {
                (connection as? DiscoverConnection.Ready)?.connection?.let { ConnectionBadge(discover, it, t) }
            }
            when (val c = connection) {
                DiscoverConnection.Idle, DiscoverConnection.Connecting -> Message(t.connecting, busy = true)
                DiscoverConnection.NotConfigured -> SetupPanel(discover, t, null, m.margin)
                is DiscoverConnection.Failed -> SetupPanel(discover, t, c, m.margin)
                is DiscoverConnection.Ready -> ReadyContent(discover, state, c.connection, t, m.margin, m.poster)
            }
        }
    }
}

@Composable
private fun ConnectionBadge(discover: DesktopDiscover, connection: SeerrConnection, t: DiscoverStrings) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            t.signedInAs(connection.user.displayName) + if (connection.source == SeerrSource.SERVER) " · " + t.fromServer else "",
            color = ChillColors.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        TextButton(onClick = { openInBrowser(connection.address) }) { Text(t.openInBrowser) }
        if (connection.source == SeerrSource.MANUAL) TextButton(onClick = { discover.signOut() }) { Text(t.signOut) }
    }
}

/** Opens Seerr in the system browser, only on a click; nothing is sent from the app. */
private fun openInBrowser(address: String) {
    app.chilifin.shared.runCatchingCancellable {
        val desktop = java.awt.Desktop.getDesktop()
        if (desktop.isSupported(java.awt.Desktop.Action.BROWSE)) desktop.browse(java.net.URI(address))
    }
}

@Composable
private fun ReadyContent(discover: DesktopDiscover, state: DiscoverPageState, connection: SeerrConnection, t: DiscoverStrings, margin: Dp, poster: Dp) {
    val rows by discover.rows.collectAsState()
    val search by discover.pageSearch.collectAsState()
    SearchField(state.query, { state.query = it }, t.searchSeerrPlaceholder, t.searchSeerr, margin) {
        if (state.query.isBlank()) discover.clearPageSearch() else discover.searchPage(state.query)
    }
    LazyColumn(state = state.list, modifier = Modifier.fillMaxSize()) {
        val s = search
        if (s != null) {
            item(key = "search") {
                Column(Modifier.padding(horizontal = margin, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("„${s.query}“", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { state.query = ""; discover.clearPageSearch() }) { Text(t.backToDiscover) }
                    }
                    Spacer(Modifier.height(10.dp))
                    when (val r = s.result) {
                        Loaded.Loading -> Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() }
                        is Loaded.Failed -> Retry(t.problem(r.problem), t.tryAgain) { discover.searchPage(s.query) }
                        is Loaded.Ready -> if (r.value.isEmpty()) {
                            Text(t.nothingFoundInSeerr, color = ChillColors.text2)
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                r.value.forEach { title -> SeerrCard(title, connection, poster, t) { discover.showDetails(title) } }
                            }
                        }
                    }
                }
            }
        } else {
            SeerrRow.entries.forEach { row ->
                item(key = row.name) {
                    when (val r = rows[row] ?: Loaded.Loading) {
                        Loaded.Loading -> ShelfRow(t.row(row), contentPadding = margin) {
                            item { Box(Modifier.width(poster).aspectRatio(2f / 3f), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) } }
                        }
                        is Loaded.Failed -> ShelfRow(t.row(row), action = t.tryAgain, onAction = { discover.reloadRows() }, contentPadding = margin) {
                            item { Text(t.problem(r.problem), color = ChillColors.text2, modifier = Modifier.padding(vertical = 12.dp)) }
                        }
                        is Loaded.Ready -> if (r.value.isNotEmpty()) {
                            ShelfRow(t.row(row), contentPadding = margin) {
                                items(r.value, key = { it.key }) { title -> SeerrCard(title, connection, poster, t) { discover.showDetails(title) } }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, action: String, margin: Dp, onSearch: () -> Unit) {
    Row(Modifier.padding(horizontal = margin).widthIn(max = 820.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            placeholder = { Text(placeholder) },
            leadingIcon = { Icon(ChillIcons.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).onEnter(onSearch),
        )
        Spacer(Modifier.width(10.dp))
        Button(onClick = onSearch, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) { Text(action) }
    }
}

/** Poster card of a Seerr title; the badge says whether it is in the library or requested. */
@Composable
internal fun SeerrCard(title: SeerrTitle, connection: SeerrConnection, width: Dp, t: DiscoverStrings, onOpen: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(width).hoverable(hover).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen).pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                .then(if (hovered) Modifier.border(2.dp, ChillColors.accent, RoundedCornerShape(10.dp)) else Modifier),
        ) {
            NetImage(connection.imageUrl(title.posterPath, SeerrImages.Size.POSTER), Modifier.fillMaxSize())
            t.availability(title.availability)?.let { AvailabilityBadge(it, title.availability, Modifier.align(Alignment.TopEnd).padding(6.dp)) }
        }
        Text(title.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
        Text(
            listOfNotNull(if (title.type == SeerrMediaType.MOVIE) t.movie else t.series, title.year?.toString()).joinToString(" · "),
            maxLines = 1, color = ChillColors.text2, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun AvailabilityBadge(text: String, availability: SeerrAvailability, modifier: Modifier) {
    val strong = availability == SeerrAvailability.AVAILABLE || availability == SeerrAvailability.PARTIALLY_AVAILABLE
    Surface(
        color = if (strong) ChillColors.accent else Color(0xE6171A1F),
        contentColor = if (strong) ChillColors.onAccent else ChillColors.text,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) { Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) }
}

@Composable
private fun Message(text: String, busy: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (busy) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
        }
        Text(text, color = ChillColors.text2, fontSize = 16.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
internal fun Retry(text: String, action: String, onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(12.dp))
        OutlinedButton(onClick = onRetry) { Text(action) }
    }
}

private enum class Method { JELLYFIN, LOCAL, API_KEY }

/** Not set up or failed: the reason, "Try again", and a sign-in for this app run. */
@Composable
private fun SetupPanel(discover: DesktopDiscover, t: DiscoverStrings, failed: DiscoverConnection.Failed?, margin: Dp) {
    var address by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(Method.JELLYFIN) }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = margin, vertical = 16.dp)) {
        Surface(color = ChillColors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (failed == null) {
                    Text(t.notConfigured, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(t.notConfiguredHint, color = ChillColors.text2)
                } else {
                    Retry(t.problem(failed.problem), t.tryAgain) { discover.retry() }
                }
                Spacer(Modifier.height(4.dp))
                Text(t.signInTitle, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = address, onValueChange = { address = it }, label = { Text(t.address) }, placeholder = { Text(t.addressHint) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(t.methodJellyfin, method == Method.JELLYFIN) { method = Method.JELLYFIN }
                    Chip(t.methodLocal, method == Method.LOCAL) { method = Method.LOCAL }
                    Chip(t.methodApiKey, method == Method.API_KEY) { method = Method.API_KEY }
                }
                if (method != Method.API_KEY) {
                    OutlinedTextField(
                        value = user, onValueChange = { user = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (method == Method.LOCAL) t.email else t.username) },
                    )
                }
                OutlinedTextField(
                    value = secret, onValueChange = { secret = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (method == Method.API_KEY) t.apiKey else t.password) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Text(t.signInOnlyThisSession, color = ChillColors.text2, fontSize = 12.sp)
                val complete = address.isNotBlank() && secret.isNotEmpty() && (method == Method.API_KEY || user.isNotBlank())
                Button(
                    enabled = complete,
                    onClick = {
                        val login = when (method) {
                            Method.JELLYFIN -> SeerrLogin.Jellyfin(address, user.trim(), secret)
                            Method.LOCAL -> SeerrLogin.Local(address, user.trim(), secret)
                            Method.API_KEY -> SeerrLogin.ApiKey(address, secret.trim())
                        }
                        // The form does not keep the secret after sending it.
                        secret = ""
                        discover.signIn(login)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
                ) { Text(t.signIn) }
            }
        }
    }
}

/**
 * The detail dialog of the title the user clicked, wherever it was clicked (Discover page or
 * Search). Placed once in the window (App.kt), not on the pages.
 */
@Composable
fun DiscoverDetailHost(app: AppState) {
    val discover = LocalDesktopDiscover.current ?: return
    val detail by discover.detail.collectAsState()
    val connection by discover.connection.collectAsState()
    val d = detail ?: return
    val t = discoverStrings(LocalStrings.current)
    val ready = (connection as? DiscoverConnection.Ready)?.connection
    DismissOnBack { if (d.confirming) discover.cancelConfirm() else discover.closeDetails() }
    Dialog(onDismissRequest = { if (!d.sending) discover.closeDetails() }) {
        Surface(color = ChillColors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(min = 420.dp, max = 760.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    if (ready != null) {
                        NetImage(ready.imageUrl(d.title.posterPath, SeerrImages.Size.POSTER), Modifier.width(140.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(16.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(d.title.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        val details = (d.details as? Loaded.Ready)?.value
                        val meta = listOfNotNull(
                            if (d.title.type == SeerrMediaType.MOVIE) t.movie else t.series,
                            d.title.year?.toString(),
                            details?.runtimeMinutes?.let { t.minutes(it) },
                            details?.rating?.let { "★ " + ((it * 10).toInt() / 10.0) },
                        ).joinToString(" · ")
                        Text(meta, color = ChillColors.text2)
                        if (details != null && details.genres.isNotEmpty()) Text(details.genres.joinToString(", "), color = ChillColors.text2, fontSize = 13.sp)
                        details?.tagline?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                        t.availability(details?.availability(d.is4k) ?: d.title.availability)?.let {
                            AvailabilityBadge(it, details?.availability(d.is4k) ?: d.title.availability, Modifier)
                        }
                    }
                    IconButton(onClick = { discover.closeDetails() }, enabled = !d.sending) { Icon(ChillIcons.Close, t.close, tint = ChillColors.text2) }
                }
                (d.title.overview ?: (d.details as? Loaded.Ready)?.value?.title?.overview)?.let { Text(it, color = ChillColors.text) }
                when (val r = d.details) {
                    Loaded.Loading -> Box(Modifier.fillMaxWidth().height(80.dp)) { Loading() }
                    is Loaded.Failed -> Retry(t.problem(r.problem), t.tryAgain) { discover.showDetails(d.title) }
                    is Loaded.Ready -> RequestPart(app, discover, d, r.value, ready, t)
                }
            }
        }
    }
}

@Composable
private fun RequestPart(
    app: AppState,
    discover: DesktopDiscover,
    d: DiscoverDetail,
    details: SeerrDetails,
    connection: SeerrConnection?,
    t: DiscoverStrings,
) {
    val offer = discover.offer(d)
    if (connection != null && SeerrRequestRules.fourKEnabled(connection.settings, details.title.type)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.fourK, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Switch(checked = d.is4k, onCheckedChange = { discover.set4k(it) }, enabled = !d.sending && !d.confirming)
        }
    }
    if (details.title.type == SeerrMediaType.TV && details.seasons.isNotEmpty()) {
        val states = details.seasonStates(d.is4k)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.seasons, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (states.any { it.selectable } && offer == SeerrRequestOffer.REQUEST) TextButton(onClick = { discover.toggleAllSeasons() }) { Text(t.selectAll) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            states.forEach { season ->
                val label = buildString {
                    append(t.season(season.number))
                    season.episodes?.let { append(" · ").append(t.episodes(it)) }
                    if (!season.selectable) (if (season.requested) t.availability(SeerrAvailability.PENDING) else t.availability(season.availability))?.let { append(" · ").append(it) }
                }
                // Only a picked season looks selected; the label says when one is already there.
                Chip(label, season.number in d.picked) {
                    if (offer == SeerrRequestOffer.REQUEST) discover.toggleSeason(season.number)
                }
            }
        }
    }
    d.result?.let { Text(t.result(it), color = if (it == SeerrRequestResult.SENT) ChillColors.accent else ChillColors.text2, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    d.requestProblem?.let { Text(t.requestFailed + " " + t.problem(it), color = MaterialTheme.colorScheme.error) }
    if (d.library == LibraryLookup.NOT_FOUND) Text(t.notInYourLibrary, color = ChillColors.text2)
    if (d.confirming && connection != null) {
        val seasons = if (details.title.type == SeerrMediaType.TV) SeerrRequestRules.requestableSeasons(details, d.is4k, d.picked) else emptyList()
        Surface(color = ChillColors.surface2, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t.confirmTitle, fontWeight = FontWeight.Bold)
                Text(t.confirmText(details.title.title, connection.user.displayName, seasons, d.is4k))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { discover.sendRequest() }, enabled = !d.sending,
                        colors = ButtonDefaults.buttonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
                    ) { Text(if (d.sending) t.sending else t.send) }
                    OutlinedButton(onClick = { discover.cancelConfirm() }, enabled = !d.sending) { Text(LocalStrings.current.cancel) }
                }
            }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (offer == SeerrRequestOffer.REQUEST) {
                Button(
                    onClick = { discover.askToConfirm() }, enabled = discover.canRequest(d),
                    colors = ButtonDefaults.buttonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
                ) { Text(if (details.title.type == SeerrMediaType.TV) t.requestSeasons else t.request) }
            } else if (offer != null) {
                Text(t.offer(offer), color = ChillColors.text2)
            }
            if (details.libraryItemId != null) {
                OutlinedButton(onClick = { discover.openInLibrary { app.open(it) } }, enabled = d.library != LibraryLookup.LOOKING) {
                    if (d.library == LibraryLookup.LOOKING) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(t.openInLibrary)
                }
            }
        }
    }
}
