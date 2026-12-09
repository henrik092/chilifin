package app.chilifin.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Henrik reads the docs in T3 Code, whose Markdown preview does not render HTML: an `<img>` or
 * `<p>` stays invisible there. Images are `![Description](path relative to the .md file)`.
 */
class DocsMarkdownTest {
    private val repo = File("..")
    private val htmlTag = Regex("""<(img|p|br|div|table|picture)\b""", RegexOption.IGNORE_CASE)
    private val image = Regex("""!\[[^\]]*]\(([^)\s]+)""")
    private val inlineCode = Regex("`[^`]*`")

    @Test
    fun `docs use Markdown images that exist`() {
        val docs = repo.listFiles { f -> f.extension == "md" }!!.toList() +
            File(repo, "docs").walk().filter { it.extension == "md" }
        check(docs.any { it.name == "README.md" }) { "repository root not found from ${repo.absolutePath}" }
        val findings = docs.flatMap { doc ->
            var inFence = false
            doc.readLines().mapIndexedNotNull { i, raw ->
                if (raw.trimStart().startsWith("```")) inFence = !inFence
                val line = if (inFence) "" else raw.replace(inlineCode, "")
                val where = "${doc.relativeTo(repo)}:${i + 1}"
                val missing = image.findAll(line).map { it.groupValues[1] }
                    .firstOrNull { !it.startsWith("http") && !File(doc.parentFile, it).exists() }
                when {
                    htmlTag.containsMatchIn(line) ->
                        "$where: T3 Code does not render HTML, embed images as ![Description](images/file.jpg)"
                    missing != null -> "$where: image $missing not found, the path is relative to the .md file"
                    else -> null
                }
            }
        }
        assertEquals(emptyList(), findings, findings.joinToString("\n"))
    }
}
