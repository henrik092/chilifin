package app.chilifin.shared

import app.chilifin.shared.desktop.DesktopThemeSettings
import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.store.PlaybackSettings
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import app.chilifin.shared.theme.PlayerTheme
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonFileSettingsStoreTest {
    private val root: Path = Files.createTempDirectory("chilifin-store-test")
    private val dir = root.resolve("config/chilifin")

    @AfterTest
    fun cleanUp() {
        check(root.toFile().deleteRecursively()) { "Could not delete test directory: $root" }
    }

    @Test
    fun `changing playback preferences preserves a pending theme and vice versa across restarts`() {
        val session = testSession(FakeApiClient())
        val store = JsonFileSettingsStore(dir)
        val playback = PlaybackSettings(bitrateMbps = 8, autoPlayNext = false)
        store.saveSettings(store.loadOrCreateSettings().copy(playback = playback))
        DesktopThemeSettings(session, store).select(PlayerTheme.RED)

        val reopened = JsonFileSettingsStore(dir)
        val settings = reopened.loadOrCreateSettings()
        assertEquals(playback, settings.playback)
        assertEquals(PlayerTheme.RED, DesktopThemeSettings(session, reopened).theme.value)
        reopened.saveSettings(settings.copy(playback = playback.copy(bitrateMbps = 12)))

        val finalStore = JsonFileSettingsStore(dir)
        assertEquals(settings.themes, finalStore.loadOrCreateSettings().themes)
        assertEquals(12, finalStore.loadOrCreateSettings().playback.bitrateMbps)
    }

    @Test
    fun `upgrading preserves the device and volume and remembers playback choices`() {
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("settings.json"), """{"deviceId":"existing","volume":63}""")
        val store = JsonFileSettingsStore(dir)
        val previous = store.loadOrCreateSettings()
        assertEquals("existing", previous.deviceId)
        assertEquals(63, previous.volume)
        assertEquals(PlaybackSettings(), previous.playback)
        val playback = PlaybackSettings(stillWatchingEpisodes = 2, bitrateMbps = 8, skipButtonSeconds = 12, reserveAssSpace = true)
        store.saveSettings(previous.copy(playback = playback))
        assertEquals(playback, JsonFileSettingsStore(dir).loadSettings()?.playback)
        assertEquals(8_000_000, playback.maxBitrate)
        assertNull(playback.copy(bitrateMbps = Int.MAX_VALUE).maxBitrate)
        assertEquals(3, playback.copy(stillWatchingEpisodes = -1).normalized().stillWatchingEpisodes)
    }

    @Test
    fun `manual skip preferences keep Android defaults on upgrade, save independently and clamp stored values`() {
        assertEquals(listOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60), PlaybackSettings.manualSkipSeconds)
        assertEquals(10, PlaybackSettings().skipBackSeconds)
        assertEquals(30, PlaybackSettings().skipForwardSeconds)

        // Older playback object without skipBackSeconds / skipForwardSeconds keeps its values and gets the defaults.
        Files.createDirectories(dir)
        Files.writeString(
            dir.resolve("settings.json"),
            """{"deviceId":"existing","volume":72,"playback":{"autoPlayNext":false,"stillWatchingEpisodes":5,"skipButtonSeconds":9,"bitrateMbps":12,"reserveAssSpace":true}}""",
        )
        val store = JsonFileSettingsStore(dir)
        val upgraded = store.loadOrCreateSettings()
        assertEquals("existing", upgraded.deviceId)
        assertEquals(72, upgraded.volume)
        assertFalse(upgraded.playback.autoPlayNext)
        assertEquals(5, upgraded.playback.stillWatchingEpisodes)
        assertEquals(9, upgraded.playback.skipButtonSeconds)
        assertEquals(12, upgraded.playback.bitrateMbps)
        assertTrue(upgraded.playback.reserveAssSpace)
        assertEquals(10, upgraded.playback.skipBackSeconds)
        assertEquals(30, upgraded.playback.skipForwardSeconds)

        // Saving back and forward independently preserves every other field across restarts.
        val updated = upgraded.playback.copy(skipBackSeconds = 15, skipForwardSeconds = 45)
        store.saveSettings(upgraded.copy(playback = updated))
        val reloaded = JsonFileSettingsStore(dir).loadOrCreateSettings()
        assertEquals(updated, reloaded.playback)
        assertEquals(15, reloaded.playback.skipBackSeconds)
        assertEquals(45, reloaded.playback.skipForwardSeconds)
        assertEquals(72, reloaded.volume)

        // An older player still open during the update writes its original schema on volume changes.
        Files.writeString(dir.resolve("settings.json"), """{"deviceId":"existing","volume":38,"playback":{"bitrateMbps":12}}""")
        val afterOldWrite = JsonFileSettingsStore(dir).loadOrCreateSettings()
        assertEquals(38, afterOldWrite.volume)
        assertEquals(15, afterOldWrite.playback.skipBackSeconds)
        assertEquals(45, afterOldWrite.playback.skipForwardSeconds)

        Files.writeString(dir.resolve("settings.json"), """{"deviceId":"different"}""")
        assertEquals(PlaybackSettings(), store.loadOrCreateSettings().playback)

        // Normalization falls back to each direction's default for <= 0, clamps 5..60 and snaps to 5-second steps.
        assertEquals(10, PlaybackSettings(skipBackSeconds = 0).normalized().skipBackSeconds)
        assertEquals(30, PlaybackSettings(skipForwardSeconds = 0).normalized().skipForwardSeconds)
        assertEquals(10, PlaybackSettings(skipBackSeconds = -5).normalized().skipBackSeconds)
        assertEquals(30, PlaybackSettings(skipForwardSeconds = Int.MIN_VALUE).normalized().skipForwardSeconds)
        assertEquals(5, PlaybackSettings(skipBackSeconds = 1).normalized().skipBackSeconds)
        assertEquals(5, PlaybackSettings(skipForwardSeconds = 4).normalized().skipForwardSeconds)
        assertEquals(60, PlaybackSettings(skipBackSeconds = 65).normalized().skipBackSeconds)
        assertEquals(60, PlaybackSettings(skipForwardSeconds = 300).normalized().skipForwardSeconds)
        assertEquals(60, PlaybackSettings(skipForwardSeconds = Int.MAX_VALUE).normalized().skipForwardSeconds)
        assertEquals(5, PlaybackSettings(skipBackSeconds = 7).normalized().skipBackSeconds)
        assertEquals(10, PlaybackSettings(skipBackSeconds = 8).normalized().skipBackSeconds)
        assertEquals(10, PlaybackSettings(skipForwardSeconds = 12).normalized().skipForwardSeconds)
        assertEquals(15, PlaybackSettings(skipForwardSeconds = 13).normalized().skipForwardSeconds)
        for (seconds in PlaybackSettings.manualSkipSeconds) {
            val normalized = PlaybackSettings(skipBackSeconds = seconds, skipForwardSeconds = seconds).normalized()
            assertEquals(seconds, normalized.skipBackSeconds)
            assertEquals(seconds, normalized.skipForwardSeconds)
        }
    }

    @Test
    fun `unreadable skips do not break volume saves or get overwritten by them`() {
        val store = JsonFileSettingsStore(dir)
        store.loadOrCreateSettings()
        val file = dir.resolve("skips.json")
        val damaged = byteArrayOf(0xc3.toByte(), 0x28)
        Files.write(file, damaged)
        val settings = store.loadOrCreateSettings()
        assertEquals(PlaybackSettings(), settings.playback)
        store.saveSettings(settings.copy(volume = 44))
        assertEquals(44, store.loadSettings()?.volume)
        assertTrue(damaged.contentEquals(Files.readAllBytes(file)))
    }

    @Test
    fun `settings and token survive a restart, token file is owner-only`() {
        val store = JsonFileSettingsStore(dir)
        val first = store.loadOrCreateSettings()
        assertEquals(first.deviceId, JsonFileSettingsStore(dir).loadOrCreateSettings().deviceId, "device id stays")
        store.saveSettings(first.copy(server = StoredServer("s", "Server", "http://x:8096"), user = StoredUser("u", "Name")))
        // A marker that cannot appear by chance in the random device id (UUIDs are hex only).
        val token = "token-marker-not-in-any-uuid"
        store.saveToken(token)

        val again = JsonFileSettingsStore(dir)
        assertEquals("Name", again.loadSettings()?.user?.name)
        assertEquals(token, again.loadToken())
        assertFalse(Files.readString(dir.resolve("settings.json")).contains(token), "token not in settings.json")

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
        assertEquals(Path.of("/tmp/x"), JsonFileSettingsStore.defaultDir(mapOf("CHILIFIN_CONFIG_DIR" to "/tmp/x"), "Linux"))
        assertEquals(Path.of(home, ".config", "chilifin"), JsonFileSettingsStore.defaultDir(emptyMap(), "Linux"))
        assertEquals(Path.of("/xdg/chilifin"), JsonFileSettingsStore.defaultDir(mapOf("XDG_CONFIG_HOME" to "/xdg"), "Linux"))
        assertEquals(Path.of("C:/Users/u/AppData/Roaming", "chilifin"), JsonFileSettingsStore.defaultDir(mapOf("APPDATA" to "C:/Users/u/AppData/Roaming"), "Windows 11"))
    }
}
