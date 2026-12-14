package app.chilifin.desktop.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.shared.browse.PeopleService
import app.chilifin.shared.browse.PersonRef
import java.util.WeakHashMap

/**
 * A person: photo, life dates, biography and their titles in the user's libraries. Like the other
 * pages it keeps its data and scroll position while the user goes deeper; [name] shows while the
 * page loads.
 */
class PersonPage(val personId: String, val name: String, people: PeopleService, tab: Tab) : Page(tab) {
    val person = Loader { people.person(personId) }
    val credits = Loader { people.credits(personId) }
    val scroll = ScrollState(0)
}

/** Opens the page of [person] in the current tab, on top of the page it was picked on. */
fun AppState.openPerson(person: PersonRef) {
    val s = session ?: return
    push(PersonPage(person.id, person.name, PeopleService(s), currentTab))
}

/**
 * The people part of a search page. [attempt] grows with "Try again" so the search runs once more
 * for the same text.
 */
class PersonSearch {
    var results by mutableStateOf<Load<List<PersonRef>>?>(null)
        internal set
    var attempt by mutableIntStateOf(0)
        private set

    fun retry() {
        attempt++
    }
}

/**
 * The cast of a movie or series page, kept per page while it is in the back stack, so coming
 * back from a person page neither asks again nor lets the page jump. The detail pages have no
 * field for it; a weak map lets a page that left the back stack (or the session) go.
 * Only used on the UI thread.
 */
private val castLoaders = WeakHashMap<Page, Loader<List<PersonRef>>>()

internal fun castLoader(page: Page, itemId: String, people: () -> PeopleService): Loader<List<PersonRef>> =
    castLoaders.getOrPut(page) {
        val service = people()
        Loader { service.cast(itemId) }
    }
