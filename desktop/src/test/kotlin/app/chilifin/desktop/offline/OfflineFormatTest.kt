package app.chilifin.desktop.offline

import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.shared.offline.EnqueueResult
import app.chilifin.shared.offline.OfflineEntry
import app.chilifin.shared.offline.OfflineError
import app.chilifin.shared.offline.OfflineKind
import app.chilifin.shared.offline.OfflineState
import app.chilifin.shared.offline.OfflineVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OfflineFormatTest {
    @Test
    fun `the download button identifies the stored cut even when another version is selected`() {
        val saved = entry("Film · Extended").copy(mediaSourceId = "a".repeat(32), file = "video.mp4")
        val versions = mapOf("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa" to "Extended", "b" to "Theatrical")
        val t = offlineStrings(EnglishStrings)
        assertEquals("Downloaded · Extended", OfflineFormat.detailStatus(saved, null, t, "en", "b", versions))
        assertEquals(t.otherVersion, OfflineFormat.detailStatus(saved, null, t, "en", "b", mapOf("b" to "Theatrical")))
    }

    private fun entry(
        name: String,
        state: OfflineState = OfflineState.DONE,
        kind: OfflineKind = OfflineKind.MOVIE,
        series: String? = null,
        season: Int? = null,
        episode: Int? = null,
        seasonId: String? = null,
        loaded: Long = 0,
        total: Long? = null,
        expected: Long = 0,
        attempts: Int = 0,
        error: OfflineError? = null,
    ) = OfflineEntry(
        id = "00000000-0000-0000-0000-" + name.hashCode().toUInt().toString(16).padStart(12, '0').take(12),
        itemId = name,
        kind = kind,
        name = name,
        variant = OfflineVariant.ORIGINAL,
        seriesId = series?.let { "series-$it" },
        seriesName = series,
        seasonId = seasonId,
        indexNumber = episode,
        parentIndexNumber = season,
        state = state,
        error = error,
        attempts = attempts,
        loadedBytes = loaded,
        totalBytes = total,
        expectedBytes = expected,
    )

    @Test
    fun `sizes are rounded and localized`() {
        assertEquals("0 MB", OfflineFormat.bytes(0, "en"))
        assertEquals("1 MB", OfflineFormat.bytes(10_000, "en"))
        assertEquals("850 MB", OfflineFormat.bytes(850L * 1024 * 1024, "en"))
        assertEquals("1.5 GB", OfflineFormat.bytes(1536L * 1024 * 1024, "en"))
        assertEquals("1,5 GB", OfflineFormat.bytes(1536L * 1024 * 1024, "de"))
        assertEquals("1,5 GB", OfflineFormat.bytes(1536L * 1024 * 1024, "pt-BR"))
    }

    @Test
    fun `percent uses the live count and never shows 100 before the end`() {
        val e = entry("a", OfflineState.RUNNING, loaded = 10, total = 100)
        assertEquals(10, OfflineFormat.percent(e, null))
        assertEquals(50, OfflineFormat.percent(e, 50))
        assertEquals(99, OfflineFormat.percent(e, 100))
        assertEquals(25, OfflineFormat.percent(entry("b", OfflineState.RUNNING, loaded = 25, expected = 100), null))
        assertNull(OfflineFormat.percent(entry("c", OfflineState.RUNNING, loaded = 25), null))
    }

    @Test
    fun `status names state, error and the wait after network errors`() {
        val t = EnglishOfflineStrings
        assertTrue(OfflineFormat.status(entry("a", OfflineState.RUNNING, loaded = 50, total = 100), null, t, "en").startsWith("Downloading · 50 %"))
        assertEquals(t.waitingForNetwork, OfflineFormat.status(entry("b", OfflineState.QUEUED, attempts = 2), null, t, "en"))
        assertEquals(t.queued, OfflineFormat.status(entry("c", OfflineState.QUEUED), null, t, "en"))
        assertEquals("Not enough storage space", OfflineFormat.status(entry("d", OfflineState.FAILED, error = OfflineError.NO_SPACE), null, t, "en"))
        assertEquals("Heruntergeladen", OfflineFormat.status(entry("e"), null, GermanOfflineStrings, "de"))
    }

    @Test
    fun `episodes get season and episode numbers`() {
        assertEquals("S1:E3 · Pilot", OfflineFormat.title(entry("Pilot", kind = OfflineKind.EPISODE, season = 1, episode = 3)))
        assertEquals("Pilot", OfflineFormat.title(entry("Pilot", kind = OfflineKind.EPISODE)))
        assertEquals("Movie", OfflineFormat.title(entry("Movie")))
    }

    @Test
    fun `overview separates unfinished, movies and shows in order`() {
        val list = listOf(
            entry("Zeta"),
            entry("alpha"),
            entry("Running", OfflineState.RUNNING),
            entry("E2", kind = OfflineKind.EPISODE, series = "Show B", season = 1, episode = 2),
            entry("E1", kind = OfflineKind.EPISODE, series = "Show B", season = 1, episode = 1),
            entry("S2E1", kind = OfflineKind.EPISODE, series = "Show B", season = 2, episode = 1),
            entry("X", kind = OfflineKind.EPISODE, series = "Show A", season = 1, episode = 1),
        )
        val o = OfflineFormat.overview(list)
        assertEquals(listOf("Running"), o.active.map { it.name })
        assertEquals(listOf("alpha", "Zeta"), o.movies.map { it.name })
        assertEquals(listOf("Show A", "Show B"), o.shows.map { it.first })
        assertEquals(listOf("E1", "E2", "S2E1"), o.shows[1].second.map { it.name })
        assertTrue(OfflineFormat.overview(emptyList()).isEmpty)
    }

    @Test
    fun `a season run counts only while episodes are still open`() {
        val done = entry("a", seasonId = "S1", kind = OfflineKind.EPISODE)
        val open = entry("b", OfflineState.QUEUED, seasonId = "s1", kind = OfflineKind.EPISODE)
        assertEquals(1 to 2, OfflineFormat.seasonRun(listOf(done, open), "S1"))
        assertNull(OfflineFormat.seasonRun(listOf(done), "S1"))
        assertNull(OfflineFormat.seasonRun(listOf(entry("c", OfflineState.FAILED, seasonId = "S1")), "S1"))
    }

    @Test
    fun `texts follow the app language and cover every error`() {
        assertSame(GermanOfflineStrings, offlineStrings(GermanStrings))
        assertSame(EnglishOfflineStrings, offlineStrings(EnglishStrings))
        for (t in listOf(EnglishOfflineStrings, GermanOfflineStrings)) {
            val errors = OfflineError.entries.map { t.error(it) }
            assertEquals(errors.size, errors.toSet().size, "each error has its own text")
            assertTrue(errors.none { it.isBlank() })
            assertEquals(t.queuedCount(3), t.result(EnqueueResult.Queued(3)))
            assertEquals(t.notAllowed, t.result(EnqueueResult.NotAllowed))
        }
        assertTrue(GermanOfflineStrings.removeQuestion("Film").contains("„Film“"))
    }
}
