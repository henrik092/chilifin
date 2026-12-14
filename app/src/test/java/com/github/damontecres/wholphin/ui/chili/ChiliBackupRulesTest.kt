package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Android 11 and earlier read chilifin_backup_rules.xml; Android 12 and later read the cloud
 * backup and device transfer sections of chilifin_data_extraction_rules.xml. All three must keep
 * the sign-ins out and must not exclude the agent's cleaned database copy.
 */
class ChiliBackupRulesTest {
    // Gradle runs unit tests in the module directory (app/).
    private val main = File("src/main")
    private val androidNs = "http://schemas.android.com/apk/res/android"

    @Test
    fun `manifest uses the agent and both rule files`() {
        val application = parse(File(main, "AndroidManifest.xml")).getElementsByTagName("application").item(0) as Element
        assertEquals("true", application.getAttributeNS(androidNs, "allowBackup"))
        assertEquals(ChiliBackupAgent::class.java.name, application.getAttributeNS(androidNs, "backupAgent"))
        assertEquals("true", application.getAttributeNS(androidNs, "fullBackupOnly"))
        assertEquals("@xml/chilifin_backup_rules", application.getAttributeNS(androidNs, "fullBackupContent"))
        assertEquals("@xml/chilifin_data_extraction_rules", application.getAttributeNS(androidNs, "dataExtractionRules"))
    }

    @Test
    fun `every backup path excludes the sign-ins and keeps the cleaned copy`() {
        val sections = sections()
        assertEquals(3, sections.size)
        val ids = applicationIds()
        val secrets =
            listOf("wholphin", "wholphin-wal", "wholphin-shm", "wholphin-journal").map { "database" to it } +
                ids.map { "sharedpref" to "${it}_server.xml" } +
                listOf("root" to "app_ACRA-approved", "root" to "app_ACRA-unapproved")
        val snapshot = "${ChiliBackupFiles.SNAPSHOT_DIR}/${ChiliBackupFiles.DATABASE_NAME}"
        for ((name, section) in sections) {
            // An include would turn the list into an allow list and drop everything else.
            assertEquals("$name has includes", 0, section.getElementsByTagName("include").length)
            val excludes = excludes(section)
            assertTrue("$name misses ${secrets - excludes}", excludes.containsAll(secrets))
            // Some Android versions compare restore paths by text prefix.
            assertFalse(
                "$name excludes the cleaned copy",
                excludes.any { (domain, path) -> (domain == "file" && snapshot.startsWith(path)) || (domain == "root" && "files/$snapshot".startsWith(path)) },
            )
        }
        assertEquals("the three lists differ", 1, sections.values.map(::excludes).toSet().size)
    }

    private fun sections(): Map<String, Element> {
        val legacy = parse(File(main, "res/xml/chilifin_backup_rules.xml")).documentElement
        val modern = parse(File(main, "res/xml/chilifin_data_extraction_rules.xml")).documentElement
        return mapOf(
            "full-backup-content" to legacy.also { assertEquals("full-backup-content", it.tagName) },
            "cloud-backup" to modern.getElementsByTagName("cloud-backup").item(0) as Element,
            "device-transfer" to modern.getElementsByTagName("device-transfer").item(0) as Element,
        )
    }

    private fun excludes(section: Element): Set<Pair<String, String>> {
        val nodes = section.getElementsByTagName("exclude")
        return (0 until nodes.length).map { nodes.item(it) as Element }.map { it.getAttribute("domain") to it.getAttribute("path") }.toSet()
    }

    /** Release and debug package names; the server preferences file carries the package name. */
    private fun applicationIds(): List<String> {
        val gradle = File("build.gradle.kts").readText()
        val base = Regex("""applicationId = "([^"]+)"""").findAll(gradle).map { it.groupValues[1] }.toList()
        val suffixes = Regex("""applicationIdSuffix = "([^"]+)"""").findAll(gradle).map { it.groupValues[1] }.toList()
        assertEquals(listOf("app.chilifin"), base)
        return base + suffixes.map { base.single() + it }
    }

    private fun parse(file: File) =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)
}
