package app.chillfin.shared

import app.chillfin.shared.desktop.JsonFileSettingsStore
import app.chillfin.shared.store.StoredServer
import app.chillfin.shared.store.StoredUser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonFileSettingsStoreTest {
    private val root: Path = Files.createTempDirectory("chillfin-store-test")
    private val dir = root.resolve("config/chillfin")

    @Test
    fun `settings and token survive a restart, token file is owner-only`() {
        val store = JsonFileSettingsStore(dir)
        val first = store.loadOrCreateSettings()
        assertEquals(first.deviceId, JsonFileSettingsStore(dir).loadOrCreateSettings().deviceId, "device id stays")
        store.saveSettings(first.copy(server = StoredServer("s", "Server", "http://x:8096"), user = StoredUser("u", "Name")))
        store.saveToken("abc")

        val again = JsonFileSettingsStore(dir)
        assertEquals("Name", again.loadSettings()?.user?.name)
        assertEquals("abc", again.loadToken())
        assertFalse(Files.readString(dir.resolve("settings.json")).contains("abc"), "token not in settings.json")

        if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("session.json"))))
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)))
        }
        again.saveToken(null)
        assertNull(JsonFileSettingsStore(dir).loadToken())
        assertTrue(Files.list(dir).use { s -> s.noneMatch { it.fileName.toString().endsWith(".tmp") } }, "no temp files left")
    }

    @Test
    fun `broken files count as missing`() {
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("settings.json"), "{ not json")
        Files.writeString(dir.resolve("session.json"), "[]")
        val store = JsonFileSettingsStore(dir)
        assertNull(store.loadSettings())
        assertNull(store.loadToken())
        assertNotEquals("", store.loadOrCreateSettings().deviceId)
    }

    @Test
    fun `config folder per operating system`() {
        val home = System.getProperty("user.home")
        assertEquals(Path.of("/tmp/x"), JsonFileSettingsStore.defaultDir(mapOf("CHILLFIN_CONFIG_DIR" to "/tmp/x"), "Linux"))
        assertEquals(Path.of(home, ".config", "chillfin"), JsonFileSettingsStore.defaultDir(emptyMap(), "Linux"))
        assertEquals(Path.of("/xdg/chillfin"), JsonFileSettingsStore.defaultDir(mapOf("XDG_CONFIG_HOME" to "/xdg"), "Linux"))
        assertEquals(Path.of("C:/Users/u/AppData/Roaming", "chillfin"), JsonFileSettingsStore.defaultDir(mapOf("APPDATA" to "C:/Users/u/AppData/Roaming"), "Windows 11"))
    }
}
