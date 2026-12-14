package app.chilifin.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A cancelled coroutine must stay cancelled. `runCatching` and a bare `catch (e: Exception)`
 * turn the CancellationException into an ordinary failure, so a closed page keeps loading or
 * shows "server unreachable". Review fixes kept adding the rethrow by hand.
 */
class CancellationRuleTest {
    private val wholphin = "../app/src/main/java/com/github/damontecres/wholphin"

    // ChiliFin's own code. Wholphin's files stay as upstream ships them (merged with git merge).
    private val roots = listOf("src/main", "../shared/src/commonMain", "../shared/src/jvmMain", "../player-core/src", "$wholphin/ui/handy", "$wholphin/ui/chili")
        .map(::File) +
        listOf(
            "services/FernsteuerungEmpfaenger.kt", "services/FernsteuerungsVerbindung.kt", "services/VerlaufService.kt",
            "services/hilt/FernsteuerungModul.kt", "data/model/ChapterTrickplay.kt", "ui/VerlaufTexte.kt",
            "ui/cards/ChapterImageModel.kt", "ui/playback/PopOut.kt", "ui/playback/QuickSkip.kt",
            "ui/playback/ResumeSkipBack.kt", "ui/playback/SegmentButtonTimeout.kt",
            "ui/playback/AndroidPlayerInput.kt", "ui/playback/EpisodeNextUp.kt",
            "ui/playback/PlayerStreamChanges.kt",
            "ui/detail/discover/DiscoverRequests.kt", "ui/detail/discover/SeerrRequests.kt", "ui/detail/discover/SeerrSeasons.kt",
            "ui/detail/discover/DiscoverDetails.kt", "ui/detail/discover/RequestOptions.kt",
            "ui/playback/SubtitleSearchUtils.kt", "ui/playback/SubtitleSearchSession.kt",
            "data/filter/ChiliLibraryRules.kt", "services/TrackPolicyAdapter.kt",
        ).map { File(wholphin, it) }
    private val plainRunCatching = Regex("""\brunCatching\s*\{""")
    private val broadCatch = Regex("""catch \(\w+: (Exception|Throwable)\)""")
    private val cancellationCatch = Regex("""catch \(\w+: CancellationException\)""")
    private val tryOpen = Regex("""\btry\s*\{""")
    private val notACoroutine = "// not a coroutine:"

    /** Walks back over the catches of the same try (same indentation) to its `try {`. */
    private fun rethrowsCancellationFirst(lines: List<String>, i: Int): Boolean {
        val indent = lines[i].indentWidth()
        for (j in i - 1 downTo 0) {
            if (lines[j].isBlank() || lines[j].indentWidth() != indent) continue
            if (cancellationCatch.containsMatchIn(lines[j])) return true
            if (tryOpen.containsMatchIn(lines[j])) return false
        }
        return false
    }

    private fun String.indentWidth() = length - trimStart().length

    @Test
    fun `cancellation is never swallowed`() {
        val sources = roots.flatMap { root -> root.walk().filter { it.extension == "kt" }.toList() }
        check(roots.all { it.exists() } && sources.size > 80) { "source roots not found from ${File(".").absolutePath}" }
        val findings = sources.flatMap { file ->
            val lines = file.readLines()
            lines.mapIndexedNotNull { i, line ->
                val where = "${file.path}:${i + 1}"
                when {
                    plainRunCatching.containsMatchIn(line) ->
                        "$where: runCatching swallows cancellation, use app.chilifin.shared.runCatchingCancellable (app/: a try with a CancellationException rethrow)"
                    broadCatch.containsMatchIn(line) && notACoroutine !in line &&
                        !rethrowsCancellationFirst(lines, i) ->
                        "$where: add `catch (e: CancellationException) { throw e }` before it, " +
                            "or end the line with `$notACoroutine <reason>`"
                    else -> null
                }
            }
        }
        assertEquals(emptyList(), findings, findings.joinToString("\n"))
    }
}
