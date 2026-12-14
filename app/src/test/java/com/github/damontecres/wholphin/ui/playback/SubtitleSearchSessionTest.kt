package com.github.damontecres.wholphin.ui.playback

import kotlinx.coroutines.Job
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class SubtitleSearchSessionTest {
    private val user = UUID.fromString("00000000-0000-0000-0000-00000000000a")
    private val otherUser = UUID.fromString("00000000-0000-0000-0000-00000000000b")
    private val episode1 = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val episode2 = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val version2 = UUID.fromString("00000000-0000-0000-0000-000000000003")

    private fun target(
        item: UUID = episode1,
        version: UUID = item,
        userId: UUID? = user,
    ) = SubtitleSearchTarget(userId, item, version.toString().replace("-", ""), version)

    @Test
    fun `Answer of the current run for the same playback is applied`() {
        val session = SubtitleSearchSession()
        val ticket = session.begin(target())!!
        Assert.assertEquals("shown", session.ifCurrent(ticket, { target() }) { "shown" })
    }

    @Test
    fun `Late answer after a new search is dropped and its job cancelled`() {
        val session = SubtitleSearchSession()
        val first = session.begin(target())!!
        val job = Job()
        Assert.assertTrue(session.attach(first, job))
        val second = session.begin(target())!!
        Assert.assertTrue(job.isCancelled)
        Assert.assertNull(session.ifCurrent(first, { target() }) { "stale" })
        Assert.assertEquals("fresh", session.ifCurrent(second, { target() }) { "fresh" })
    }

    @Test
    fun `Cancelled search does not come back`() {
        val session = SubtitleSearchSession()
        val ticket = session.begin(target())!!
        val job = Job()
        session.attach(ticket, job)
        session.invalidate()
        Assert.assertTrue(job.isCancelled)
        Assert.assertFalse(session.isLatest(ticket))
        Assert.assertNull(session.ifCurrent(ticket, { target() }) { "stale" })
    }

    @Test
    fun `Job attached after invalidation is cancelled at once`() {
        val session = SubtitleSearchSession()
        val ticket = session.begin(target())!!
        session.invalidate()
        val job = Job()
        Assert.assertFalse(session.attach(ticket, job))
        Assert.assertTrue(job.isCancelled)
    }

    @Test
    fun `Next episode, other version or other account never get the answer`() {
        val session = SubtitleSearchSession()
        val ticket = session.begin(target())!!
        Assert.assertNull(session.ifCurrent(ticket, { target(item = episode2) }) { "wrong episode" })
        Assert.assertNull(session.ifCurrent(ticket, { target(version = version2) }) { "wrong version" })
        Assert.assertNull(session.ifCurrent(ticket, { target(userId = otherUser) }) { "wrong account" })
        Assert.assertNull(session.ifCurrent(ticket, { null }) { "nothing plays" })
        // The run itself stays the latest one; only the media check fails
        Assert.assertTrue(session.isLatest(ticket))
    }

    @Test
    fun `Nothing playing gives no ticket but still invalidates the previous run`() {
        val session = SubtitleSearchSession()
        val ticket = session.begin(target())!!
        Assert.assertNull(session.begin(null))
        Assert.assertFalse(session.isLatest(ticket))
    }

    @Test
    fun `Search language is a provider code or nothing`() {
        Assert.assertEquals("ger", subtitleSearchLanguage("de", null, "en"))
        Assert.assertEquals("ger", subtitleSearchLanguage(" deu ", null, "en"))
        Assert.assertEquals("fre", subtitleSearchLanguage("fra", null, "en"))
        Assert.assertNull(subtitleSearchLanguage("german!", "en", "en"))
        Assert.assertNull(subtitleSearchLanguage("und", "en", "en"))
        Assert.assertNull(subtitleSearchLanguage("", "en", "en"))
    }

    @Test
    fun `Default search language follows the account, then the UI, then English`() {
        Assert.assertEquals("ger", subtitleSearchLanguage(null, "ger", "en"))
        Assert.assertEquals("eng", subtitleSearchLanguage(null, null, "en"))
        Assert.assertEquals("fre", subtitleSearchLanguage(null, "", "fr"))
        Assert.assertEquals("eng", subtitleSearchLanguage(null, "any", "zz-weird"))
    }

    @Test
    fun `Audio index follows the server's renumbering`() {
        // Subtitle added at 2: audio 3 became 4
        Assert.assertEquals(4, movedAudioIndex(3, mapOf(0 to 0, 1 to 1, 3 to 4), 2))
        // Map knows the stream: it wins over the guess
        Assert.assertEquals(1, movedAudioIndex(1, mapOf(1 to 1), 0))
        // Unknown stream: shift like Wholphin when it lies behind the new subtitle
        Assert.assertEquals(6, movedAudioIndex(5, emptyMap(), 4))
        Assert.assertEquals(1, movedAudioIndex(1, emptyMap(), 4))
        // Unspecified and disabled stay
        Assert.assertEquals(-1, movedAudioIndex(-1, mapOf(0 to 1), 0))
        Assert.assertEquals(-2, movedAudioIndex(-2, emptyMap(), 0))
    }
}
