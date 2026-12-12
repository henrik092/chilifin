package com.github.damontecres.wholphin.ui.theme

import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chilifin.shared.theme.CachedTheme
import app.chilifin.shared.theme.PlayerTheme
import app.chilifin.shared.theme.ThemeSync
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.MostRecentServer
import com.github.damontecres.wholphin.data.MostRecentServerSharedPreferences
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.preferences.AppThemeColors
import com.github.damontecres.wholphin.ui.preferences.ChoicePreference
import com.github.damontecres.wholphin.ui.theme.colors.GreenThemeColors
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ChiliTheme(
    val theme: PlayerTheme?,
    val failed: Boolean,
    val select: (PlayerTheme) -> Unit,
)

val LocalChiliTheme = compositionLocalOf { ChiliTheme(null, false) {} }

@Composable
fun ChiliThemeHost(
    repository: ServerRepository,
    appThemeColors: AppThemeColors,
    syncWhileVisible: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val current by repository.current.collectAsState()
    val prefs = remember { context.getSharedPreferences("chilifin-themes", Context.MODE_PRIVATE) }
    // Only cold starts can use the last account. A sign-out can clear the persisted user
    // slightly after the repository emits null, so never re-read it during a switch.
    var startupTheme by remember {
        val recent = if (current == null) MostRecentServerSharedPreferences(context).get() as? MostRecentServer.ServerAndUser else null
        mutableStateOf(recent?.let { CachedTheme.decode(prefs.getString("${it.serverId}:${it.userId}", null))?.theme })
    }
    val sync =
        remember(current?.server?.id, current?.server?.url, current?.user?.id, current?.user?.accessToken) {
            current?.let { (server, user) ->
                val key = "${server.id}:${user.id}"
                // Never use the mutable global client for an upload across a user switch.
                val api = repository.jellyfin.createApi(server.url, accessToken = user.accessToken)
                ThemeSync(api, user.id, CachedTheme.decode(prefs.getString(key, null))) {
                    prefs.edit().putString(key, it.encode()).apply()
                }
            }
        }
    val state =
        key(sync) {
            if (sync == null) {
                remember(startupTheme) { ChiliTheme(startupTheme, false) {} }
            } else {
                SideEffect { startupTheme = null }
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                val scope = rememberCoroutineScope()
                val theme by sync.theme.collectAsState()
                val failed by sync.failed.collectAsState()
                LaunchedEffect(lifecycle, syncWhileVisible) {
                    if (syncWhileVisible) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            while (true) {
                                sync.refresh()
                                // Multi-window and picture-in-picture may stay visible while paused.
                                // Resume immediately without cancelling an upload on focus loss.
                                withTimeoutOrNull(60_000) {
                                    lifecycle.currentStateFlow.drop(1).first { it == Lifecycle.State.RESUMED }
                                }
                            }
                        }
                    }
                }
                val select = remember {
                    { value: PlayerTheme ->
                        sync.select(value)
                        scope.launch { sync.refresh() }
                        Unit
                    }
                }
                remember(theme, failed) { ChiliTheme(theme, failed, select) }
            }
        }
    // Preserve the existing device theme until the first explicit account choice.
    val tvTheme =
        when (state.theme) {
            null -> appThemeColors
            PlayerTheme.TURQUOISE -> AppThemeColors.GREEN
            else -> AppThemeColors.entries.firstOrNull { it.name == state.theme.name } ?: appThemeColors
        }
    CompositionLocalProvider(LocalChiliTheme provides state) {
        WholphinTheme(
            appThemeColors = tvTheme,
            themeColors = if (state.theme == PlayerTheme.TURQUOISE) TurquoiseColors else getThemeColors(tvTheme),
            content = content,
        )
    }
}

@Composable
internal fun PlayerTheme.label(): String {
    val resource =
        when (this) {
            PlayerTheme.PURPLE -> R.string.purple
            PlayerTheme.BLUE -> R.string.blue
            PlayerTheme.GREEN -> R.string.green
            PlayerTheme.ORANGE -> R.string.orange
            PlayerTheme.BOLD_BLUE -> R.string.bold_blue
            PlayerTheme.RED -> R.string.red
            PlayerTheme.BROWN -> R.string.brown
            PlayerTheme.TURQUOISE -> R.string.handy_theme_turquoise
            PlayerTheme.OLED_BLACK -> R.string.handy_theme_oled
        }
    return if (this == PlayerTheme.OLED_BLACK) stringResource(resource, stringResource(R.string.black)) else stringResource(resource)
}

@Composable
fun ChiliThemePreference(
    modifier: Modifier,
    interactionSource: MutableInteractionSource,
) {
    val state = LocalChiliTheme.current
    val names = PlayerTheme.entries.map { it.label() }
    val index = (state.theme ?: PlayerTheme.parse(LocalTheme.current.name) ?: PlayerTheme.PURPLE).ordinal
    val hint = if (state.failed) R.string.handy_theme_sync_failed else R.string.chili_theme_account
    // Close an open dialog if the signed-in session changes.
    key(state.select) {
        ChoicePreference(
            title = stringResource(R.string.app_theme),
            summary = names[index] + " · " + stringResource(hint),
            possibleValues = names,
            selectedIndex = index,
            onValueChange = { state.select(PlayerTheme.entries[it]) },
            modifier = modifier,
            interactionSource = interactionSource,
        )
    }
}

// Use Wholphin's green control behavior and neutral surfaces with ChiliFin's turquoise accents.
private object TurquoiseColors : ThemeColors by GreenThemeColors {
    private val accent = Color(PlayerTheme.TURQUOISE.accent)
    private val onAccent = Color(PlayerTheme.TURQUOISE.onAccent)
    private val background = Color(PlayerTheme.TURQUOISE.background)
    private val container = Color(0xFF00534C)
    override val darkScheme =
        GreenThemeColors.darkScheme.copy(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = container,
            onPrimaryContainer = Color(0xFFA8F5EA),
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = Color(0xFF203839),
            onSecondaryContainer = Color(0xFFD4ECEA),
            tertiary = Color(0xFF7EDFCC),
            inversePrimary = Color(0xFF007065),
            surfaceVariant = Color(0xFF384544),
            onSurfaceVariant = Color(0xFFC1CBCB),
            background = background,
            surface = background,
            surfaceTint = accent,
            onBackground = Color(0xFFEEF1F4),
            onSurface = Color(0xFFEEF1F4),
            inverseSurface = Color(0xFFEEF1F4),
            inverseOnSurface = Color(0xFF20242B),
            border = Color(0xFF007065),
        )
    override val darkSchemeMaterial =
        GreenThemeColors.darkSchemeMaterial.copy(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = container,
            onPrimaryContainer = Color(0xFFA8F5EA),
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = Color(0xFF203839),
            onSecondaryContainer = Color(0xFFD4ECEA),
            tertiary = Color(0xFF7EDFCC),
            inversePrimary = Color(0xFF007065),
            surfaceVariant = Color(0xFF384544),
            onSurfaceVariant = Color(0xFFC1CBCB),
            background = background,
            surface = background,
            surfaceTint = accent,
            onBackground = Color(0xFFEEF1F4),
            onSurface = Color(0xFFEEF1F4),
            inverseSurface = Color(0xFFEEF1F4),
            inverseOnSurface = Color(0xFF20242B),
        )
}
