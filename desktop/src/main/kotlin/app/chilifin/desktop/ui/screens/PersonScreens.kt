package app.chilifin.desktop.ui.screens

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.FavoriteSave
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.Loader
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.PersonPage
import app.chilifin.desktop.ui.PersonSearch
import app.chilifin.desktop.ui.AccountBound
import app.chilifin.desktop.ui.castLoader
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.ShelfRow
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.desktop.ui.creditLine
import app.chilifin.desktop.ui.lifeLines
import app.chilifin.desktop.ui.openPerson
import app.chilifin.desktop.ui.people
import app.chilifin.shared.browse.PeopleService
import app.chilifin.shared.browse.PersonCredits
import app.chilifin.shared.browse.PersonInfo
import app.chilifin.shared.browse.PersonRef
import app.chilifin.shared.browse.personImageUrl
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Image URL of a person for this account, null without a session or image. */
private fun AppState.personImage(person: PersonRef, width: Int): String? =
    session?.api?.personImageUrl(person.id, person.imageTag, width)

/** One or two initials for a person without a photo ("Ada Example" → "AE"). */
internal fun initialsOf(name: String): String =
    name.split(' ', '-').filter { it.isNotBlank() }.let { parts ->
        listOfNotNull(parts.firstOrNull(), parts.drop(1).lastOrNull()).joinToString("") { it.take(1).uppercase() }
    }

/**
 * A person as a portrait card: photo (or initials), name and, on a cast row, the character or
 * job. A click opens the person page.
 */
@Composable
internal fun PersonCard(person: PersonRef, imageUrl: String?, width: Dp, subtitle: String?, onOpen: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(width).hoverable(hover).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                .then(if (hovered) Modifier.border(2.dp, ChillColors.accent, RoundedCornerShape(10.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            NetImage(imageUrl, Modifier.fillMaxSize())
            if (imageUrl == null) Text(initialsOf(person.name), color = ChillColors.text2, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            person.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
        if (subtitle != null) {
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChillColors.text2, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/** "Try again" for a part of a page, one attempt at a time so quick clicks send nothing twice. */
@Composable
private fun RetryNote(text: String, margin: Dp, onRetry: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val running = remember { mutableStateOf<Job?>(null) }
    Row(Modifier.padding(horizontal = margin, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = ChillColors.text2, fontSize = 13.sp)
        TextButton(onClick = { if (running.value?.isActive != true) running.value = scope.launch { onRetry() } }) {
            Text(LocalStrings.current.tryAgain)
        }
    }
}

/**
 * "Cast and crew" on a movie or series page. Loads once per page (not on every refresh, the cast
 * hardly changes), with one small request for the people field only. Nothing shows while it
 * loads or when the title has no people; a failure shows a short note with "Try again".
 */
@Composable
internal fun CastRow(app: AppState, cast: AccountBound<Loader<List<PersonRef>>>, itemId: String, margin: Dp, cardWidth: Dp) {
    val session = app.session ?: return
    val loader: Loader<List<PersonRef>> = remember(cast, session, itemId) { castLoader(cast, session, itemId) }
    LaunchedEffect(loader) { if (loader.state !is Load.Ready) loader.refresh() }
    val p = LocalStrings.current.people
    when (val st = loader.state) {
        is Load.Ready -> if (st.value.isNotEmpty()) {
            ShelfRow(p.castAndCrew, contentPadding = margin) {
                items(st.value, key = { it.id }) { person ->
                    PersonCard(person, app.personImage(person, 300), cardWidth, p.creditLine(person.credits)) { app.openPerson(person) }
                }
            }
        }
        is Load.Failed -> RetryNote(p.errorCast, margin) { loader.refresh() }
        Load.Loading -> Unit
    }
}

@Composable
private fun BackButton(app: AppState) {
    FilledIconButton(
        onClick = { app.back() },
        modifier = Modifier.padding(12.dp).size(44.dp).pointerHoverIcon(PointerIcon.Hand),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xF21A1D22), contentColor = ChillColors.text),
    ) { Icon(ChillIcons.Back, LocalStrings.current.back) }
}

/** Person page: photo, name, life dates, favorite, biography, then their movies, shows and episodes. */
@Composable
fun PersonScreen(app: AppState, page: PersonPage) {
    val s = LocalStrings.current
    val p = s.people
    val scope = rememberCoroutineScope()
    LaunchedEffect(app.refreshTick) {
        launch { page.credits.refresh() }
        page.person.refresh()
    }
    when (val st = page.person.state) {
        Load.Loading -> Box(Modifier.fillMaxSize()) { Loading(); BackButton(app) }
        is Load.Failed -> Box(Modifier.fillMaxSize()) {
            ErrorBox(p.errorPerson, st.error, onRetry = { scope.launch { launch { page.credits.refresh() }; page.person.reload() } })
            BackButton(app)
        }
        is Load.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = metricsFor(maxWidth)
            val wide = maxWidth >= 900.dp
            val info = st.value
            Column(Modifier.fillMaxSize().verticalScroll(page.scroll)) {
                Box {
                    Row(Modifier.padding(start = m.margin, end = m.margin, top = 72.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        val photo = app.session?.api?.personImageUrl(info.id, info.imageTag, 600)
                        Box(Modifier.width(if (wide) 220.dp else 150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                            NetImage(photo, Modifier.fillMaxSize())
                            if (photo == null) Text(initialsOf(info.name), color = ChillColors.text2, fontSize = 44.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Column(Modifier.weight(1f).padding(top = if (wide) 24.dp else 8.dp)) {
                            Text(info.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            p.lifeLines(info.birthDate, info.deathDate, info.birthPlace, LocalDate.now().toString()).forEach {
                                Text(it, color = ChillColors.text2)
                            }
                            Spacer(Modifier.height(18.dp))
                            PersonFavoriteButton(app, info)
                        }
                    }
                    BackButton(app)
                }
                info.overview?.let { Biography(it, info.id, Modifier.padding(horizontal = m.margin).padding(top = 24.dp).widthIn(max = 900.dp)) }
                CreditRows(app, page.credits, m)
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

/** The biography, cut after a few lines with "Show more" when it is longer. */
@Composable
private fun Biography(text: String, personId: String, modifier: Modifier) {
    val p = LocalStrings.current.people
    var expanded by remember(personId) { mutableStateOf(false) }
    var cut by remember(personId, text) { mutableStateOf(false) }
    Column(modifier) {
        Text(
            text, color = ChillColors.text, lineHeight = 22.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
        )
        if (cut || expanded) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Text(if (expanded) p.showLess else p.showMore)
            }
        }
    }
}

/**
 * Favorite on a person page. Uses the app's favorite write, which is guarded against an account
 * change and confirms the new state on the page; writes only on click.
 */
@Composable
private fun PersonFavoriteButton(app: AppState, info: PersonInfo) {
    val s = LocalStrings.current
    val save = app.favoriteSave(info.id)
    Column {
        OutlinedButton(
            onClick = { app.setFavorite(MediaItem(info.id, info.name, ItemKind.OTHER, isFavorite = info.isFavorite)) },
            enabled = save != FavoriteSave.SAVING,
            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
        ) {
            if (info.isFavorite && save != FavoriteSave.SAVING) {
                Icon(ChillIcons.Check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when {
                    save == FavoriteSave.SAVING -> s.savingFavorite
                    info.isFavorite -> s.removeFavorite
                    else -> s.addFavorite
                },
            )
        }
        if (save == FavoriteSave.FAILED) {
            Text(s.errorFavorite, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CreditRows(app: AppState, credits: Loader<PersonCredits>, m: Metrics) {
    val s = LocalStrings.current
    val p = s.people
    val value = credits.value
    if (value == null) {
        when (val st = credits.state) {
            is Load.Failed -> RetryNote(p.errorCredits, m.margin) { credits.refresh() }
            else -> if (st is Load.Loading) Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() }
        }
        return
    }
    val onPlay = { item: MediaItem -> if (item.isPlayable) ({ app.play(item) }) else null }
    if (value.movies.isNotEmpty()) {
        ShelfRow(s.groupMovies, contentPadding = m.margin) {
            items(value.movies, key = { it.id }) { item -> PosterCard(item, app.images?.card(item, 400), m.poster, onOpen = { app.open(item) }, onPlay = onPlay(item)) }
        }
    }
    if (value.series.isNotEmpty()) {
        ShelfRow(s.groupShows, contentPadding = m.margin) {
            items(value.series, key = { it.id }) { item -> PosterCard(item, app.images?.card(item, 400), m.poster, onOpen = { app.open(item) }, onPlay = null) }
        }
    }
    if (value.episodes.isNotEmpty()) {
        ShelfRow(p.otherEpisodes, contentPadding = m.margin) {
            items(value.episodes, key = { it.id }) { item ->
                WideCard(
                    item, app.images?.landscape(item, 480), m.wide,
                    title = item.seriesName ?: item.name,
                    subtitle = s.metaLine(item) + " · " + item.name,
                    onOpen = { app.open(item) }, onPlay = { app.play(item) },
                )
            }
        }
    }
    if (value.isEmpty && !value.anyFailed) {
        Text(p.noTitles, color = ChillColors.text2, modifier = Modifier.padding(horizontal = m.margin, vertical = 24.dp))
    }
    if (value.anyFailed) RetryNote(p.errorCredits, m.margin) { credits.refresh() }
}

/**
 * Searches people for [query] next to the title search of the search page, with the same short
 * pause after typing. Runs only while the search page is shown; a new text or leaving the page
 * cancels a search still running, so its answer never lands on another page or account.
 */
@Composable
internal fun PersonSearchEffect(app: AppState, query: String, search: PersonSearch) {
    val session = app.session ?: return
    val people = remember(session) { PeopleService(session) }
    LaunchedEffect(query, search.attempt, people) {
        val q = query.trim()
        if (q.isEmpty()) {
            search.results = null
            return@LaunchedEffect
        }
        delay(300)
        search.results = Load.Loading
        search.results = try {
            Load.Ready(people.search(q))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e)
        }
    }
}

/** True while people are searched. */
internal val PersonSearch.isLoading: Boolean get() = results == Load.Loading

/** True when the people part has nothing to show, so the page may say "nothing found". */
internal val PersonSearch.foundNothing: Boolean
    get() = when (val r = results) {
        null -> true
        is Load.Ready -> r.value.isEmpty()
        else -> false
    }

/** The "People" group after the title groups of the search results. */
internal fun LazyListScope.personSearchResults(app: AppState, search: PersonSearch, margin: Dp, cardWidth: Dp) {
    when (val r = search.results) {
        is Load.Ready -> if (r.value.isNotEmpty()) {
            item(key = "people") {
                val p = LocalStrings.current.people
                Column(Modifier.padding(horizontal = margin, vertical = 12.dp)) {
                    Text("${p.people} (${r.value.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        r.value.forEach { person ->
                            PersonCard(person, app.personImage(person, 300), cardWidth, null) { app.openPerson(person) }
                        }
                    }
                }
            }
        }
        is Load.Failed -> item(key = "people") { RetryNote(LocalStrings.current.people.errorPeopleSearch, margin) { search.retry() } }
        Load.Loading -> item(key = "people") { Box(Modifier.fillMaxWidth().height(80.dp)) { Loading() } }
        null -> Unit
    }
}
