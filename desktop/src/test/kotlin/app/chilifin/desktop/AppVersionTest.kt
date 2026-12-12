package app.chilifin.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppVersionTest {
    @Test
    fun `desktop shows the shared release version and a numeric build`() {
        val version = File("../gradle/chilifin-version.txt").readText().trim()
        assertTrue(version.matches(Regex("""\d+\.\d+\.\d+""")))
        assertEquals(version, AppVersion.version)
        assertTrue(AppVersion.label.matches(Regex("""${Regex.escape(version)} \(Build [1-9]\d*\)""")))
    }
}
