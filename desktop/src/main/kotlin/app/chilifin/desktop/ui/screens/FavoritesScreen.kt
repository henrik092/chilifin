package app.chilifin.desktop.ui.screens

import androidx.compose.runtime.Composable
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.browse

/**
 * Favorites page: every favorite movie, series, episode, collection and video of the account as
 * one grid, with the library's sort and watched filter. Removing a favorite on a detail page
 * removes it here with the next refresh.
 */
@Composable
fun FavoritesScreen(app: AppState, page: Page.Favorites) {
    val s = LocalStrings.current
    val browse = app.browse ?: return
    ResultsGrid(
        app = app,
        results = page.results,
        title = s.browse.favorites,
        onBack = null,
        changeQuery = page::changeQuery,
        errorText = s.browse.errorFavorites,
        emptyText = s.browse.favoritesEmpty,
        showFavoritesFilter = false,
    ) { query, start, limit -> browse.favoritesPage(start, limit, query) }
}
