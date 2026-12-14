package app.chilifin.desktop.ui

import app.chilifin.shared.browse.Credit
import app.chilifin.shared.browse.PersonRole
import app.chilifin.shared.browse.ageInYears
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Texts of the cast row, the person page and the people part of the search. Kept apart from
 * [Strings] like [BrowseLabels]; the language follows [Strings].
 */
sealed class PeopleLabels(lang: UiLanguage) {
    val castAndCrew = lang.text("Cast and crew", "Besetzung und Team")
    val errorCast = lang.text("Couldn't load the cast", "Besetzung konnte nicht geladen werden")
    val people = lang.text("People", "Personen")
    val errorPeopleSearch = lang.text("Couldn't search for people", "Personensuche fehlgeschlagen")
    val errorPerson = lang.text("Couldn't load this person", "Person konnte nicht geladen werden")
    val noTitles = lang.text(
        "No titles with this person in your libraries.",
        "Keine Titel mit dieser Person in deinen Mediatheken.",
    )
    val errorCredits = lang.text("Some titles couldn't be loaded", "Einige Titel konnten nicht geladen werden")
    val otherEpisodes = lang.text("Episodes", "Folgen")
    val showMore = lang.text("Show more", "Mehr anzeigen")
    val showLess = lang.text("Show less", "Weniger anzeigen")
    abstract val locale: Locale
    abstract fun role(role: PersonRole): String
    abstract fun born(date: String, age: Int?): String
    abstract fun died(date: String, age: Int?): String
    abstract fun bornIn(place: String): String
}

object EnglishPeopleLabels : PeopleLabels(UiLanguage.ENGLISH) {
    override val locale: Locale = Locale.ENGLISH
    override fun role(role: PersonRole) = when (role) {
        PersonRole.ACTOR -> "Actor"
        PersonRole.GUEST_STAR -> "Guest star"
        PersonRole.DIRECTOR -> "Director"
        PersonRole.WRITER -> "Writer"
        PersonRole.PRODUCER -> "Producer"
        PersonRole.COMPOSER -> "Composer"
        PersonRole.CREATOR -> "Creator"
        PersonRole.OTHER -> "Crew"
    }
    override fun born(date: String, age: Int?) = "Born $date" + (age?.let { " (age $it)" } ?: "")
    override fun died(date: String, age: Int?) = "Died $date" + (age?.let { " (age $it)" } ?: "")
    override fun bornIn(place: String) = "Born in $place"
}

object GermanPeopleLabels : PeopleLabels(UiLanguage.GERMAN) {
    override val locale: Locale = Locale.GERMAN
    override fun role(role: PersonRole) = when (role) {
        PersonRole.ACTOR -> "Schauspiel"
        PersonRole.GUEST_STAR -> "Gaststar"
        PersonRole.DIRECTOR -> "Regie"
        PersonRole.WRITER -> "Drehbuch"
        PersonRole.PRODUCER -> "Produktion"
        PersonRole.COMPOSER -> "Musik"
        PersonRole.CREATOR -> "Idee"
        PersonRole.OTHER -> "Team"
    }
    override fun born(date: String, age: Int?) = "Geboren am $date" + (age?.let { " ($it Jahre)" } ?: "")
    override fun died(date: String, age: Int?) = "Gestorben am $date" + (age?.let { " ($it Jahre)" } ?: "")
    override fun bornIn(place: String) = "Geboren in $place"
}

/** The people texts in the language of these [Strings]. */
val Strings.people: PeopleLabels
    get() = if (this === GermanStrings) GermanPeopleLabels else EnglishPeopleLabels

/**
 * Second line of a cast card: the character for actors, else the job; several credits of one
 * person joined ("Director · Writer"). Each text appears once.
 */
fun PeopleLabels.creditLine(credits: List<Credit>): String? =
    credits.map { c ->
        when (c.role) {
            PersonRole.ACTOR, PersonRole.GUEST_STAR -> c.character ?: role(c.role)
            else -> role(c.role)
        }
    }.distinct().joinToString(" · ").ifEmpty { null }

/** An ISO date ("1964-09-02") as a long date of the language ("2. September 1964"); else as given. */
fun PeopleLabels.longDate(iso: String): String =
    try {
        LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
    } catch (e: DateTimeException) {
        iso
    }

/**
 * The life lines under a person's name: born (with the age when alive), died (with the age at
 * death), birthplace. Lines without data are left out. [today] is an ISO date.
 */
fun PeopleLabels.lifeLines(birthDate: String?, deathDate: String?, birthPlace: String?, today: String): List<String> = listOfNotNull(
    birthDate?.let { born(longDate(it), if (deathDate == null) ageInYears(it, today) else null) },
    deathDate?.let { died(longDate(it), birthDate?.let { b -> ageInYears(b, it) }) },
    birthPlace?.let { bornIn(it) },
)
