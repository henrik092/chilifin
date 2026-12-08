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
    private val roots = listOf(File("src/main"), File("../shared/src/commonMain"), File("../shared/src/jvmMain"))
    private val plainRunCatching = Regex("""\brunCatching\s*\{""")
    private val broadCatch = Regex("""catch \(\w+: (Exception|Throwable)\)""")
    private val cancellationCatch = Regex("""catch \(\w+: CancellationException\)""")
    private val notACoroutine = "// not a coroutine:"

    @Test
    fun `cancellation is never swallowed`() {
        val sources = roots.flatMap { root -> root.walk().filter { it.extension == "kt" }.toList() }
        check(sources.size > 20) { "source roots not found from ${File(".").absolutePath}" }
        val findings = sources.flatMap { file ->
            val lines = file.readLines()
            lines.mapIndexedNotNull { i, line ->
                val where = "${file.path}:${i + 1}"
                when {
                    plainRunCatching.containsMatchIn(line) ->
                        "$where: runCatching swallows cancellation, use app.chilifin.shared.runCatchingCancellable"
                    broadCatch.containsMatchIn(line) && notACoroutine !in line &&
                        lines.subList(maxOf(0, i - 3), i).none { cancellationCatch.containsMatchIn(it) } ->
                        "$where: add `catch (e: CancellationException) { throw e }` before it, " +
                            "or end the line with `$notACoroutine <reason>`"
                    else -> null
                }
            }
        }
        assertEquals(emptyList(), findings, findings.joinToString("\n"))
    }
}
