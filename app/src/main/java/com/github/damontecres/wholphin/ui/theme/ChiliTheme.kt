package com.github.damontecres.wholphin.ui.theme

import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val current by repository.current.collectAsState()
    val prefs = remember { context.getSharedPreferences("chilifin-themes", Context.MODE_PRIVATE) }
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
                // Downloads can be played before a network session has been restored.
                remember {
                    val recent = MostRecentServerSharedPreferences(context).get() as? MostRecentServer.ServerAndUser
                    val cached = recent?.let { CachedTheme.decode(prefs.getString("${it.serverId}:${it.userId}", null)) }
                    ChiliTheme(cached?.theme, false) {}
                }
            } else {
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                val scope = rememberCoroutineScope()
                val theme by sync.theme.collectAsState()
                val failed by sync.failed.collectAsState()
                LaunchedEffect(lifecycle) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        while (true) {
                            sync.refresh()
                            delay(60_000)
                        }
                    }
                }
                remember(theme, failed) {
                    ChiliTheme(theme, failed) {
                        sync.select(it)
                        scope.launch { sync.refresh() }
                    }
                }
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

internal val PlayerTheme.labelRes: Int
    get() =
        when (this) {
            PlayerTheme.PURPLE -> R.string.purple
            PlayerTheme.BLUE -> R.string.blue
            PlayerTheme.GREEN -> R.string.green
            PlayerTheme.ORANGE -> R.string.orange
            PlayerTheme.BOLD_BLUE -> R.string.bold_blue
            PlayerTheme.OLED_BLACK -> R.string.handy_theme_oled
            PlayerTheme.RED -> R.string.red
            PlayerTheme.BROWN -> R.string.brown
            PlayerTheme.TURQUOISE -> R.string.handy_theme_turquoise
        }

@Composable
fun ChiliThemePreference(
    modifier: Modifier,
    interactionSource: MutableInteractionSource,
) {
    val state = LocalChiliTheme.current
    val names = PlayerTheme.entries.map { stringResource(it.labelRes) }
    val index = (state.theme ?: PlayerTheme.parse(LocalTheme.current.name) ?: PlayerTheme.PURPLE).ordinal
    val hint = if (state.failed) R.string.handy_theme_sync_failed else R.string.chili_theme_account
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
            // PlaybackButtons draw light onSurface icons on the focused border color.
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
        )
}
