package app.chilifin.shared.desktop

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.PlaybackSettings
import app.chilifin.shared.store.SettingsStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * Settings as `settings.json` and `skips.json`, the access token as `session.json` in [dir]. Files are
 * written to a temporary file first and then moved over the old one, so a crash never leaves
 * half a file. The token file (and the folder, if created here) is readable only by the user:
 * mode 600/700 on Linux and macOS, an ACL with only the owner on Windows.
 */
class JsonFileSettingsStore(val dir: Path) : SettingsStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val settingsFile = dir.resolve("settings.json")
    private val skipsFile = dir.resolve("skips.json")
    private val tokenFile = dir.resolve("session.json")

    @Serializable
    private data class TokenFile(val accessToken: String)

    @Serializable
    private data class Skips(
        val deviceId: String,
        val back: Int = PlaybackSettings.DEFAULT_SKIP_BACK_SECONDS,
        val forward: Int = PlaybackSettings.DEFAULT_SKIP_FORWARD_SECONDS,
    )

    // Both loading and saving unrelated settings must tolerate a damaged or unreadable file.
    private fun skipsFor(deviceId: String): Skips = runCatchingCancellable {
        read(skipsFile)?.let { json.decodeFromString(Skips.serializer(), it) }
    }.getOrNull()?.takeIf { it.deviceId == deviceId } ?: Skips(deviceId)

    override fun loadSettings(): AppSettings? {
        val content = read(settingsFile) ?: return null
        val settings = runCatchingCancellable { json.decodeFromString(AppSettings.serializer(), content) }.getOrNull()
            ?: return null
        val skips = skipsFor(settings.deviceId)
        return settings.copy(
            playback = settings.playback.copy(skipBackSeconds = skips.back, skipForwardSeconds = skips.forward),
        )
    }

    override fun saveSettings(settings: AppSettings) {
        write(settingsFile, json.encodeToString(AppSettings.serializer(), settings), private = false)
        val playback = settings.playback
        val skips = Skips(settings.deviceId, playback.skipBackSeconds, playback.skipForwardSeconds)
        if (skips != skipsFor(settings.deviceId)) {
            write(skipsFile, json.encodeToString(Skips.serializer(), skips), private = false)
        }
    }

    override fun loadToken(): String? = read(tokenFile)?.let {
        runCatchingCancellable { json.decodeFromString(TokenFile.serializer(), it).accessToken }.getOrNull()
    }

    override fun saveToken(token: String?) {
        if (token == null) {
            Files.deleteIfExists(tokenFile)
        } else {
            write(tokenFile, json.encodeToString(TokenFile.serializer(), TokenFile(token)), private = true)
        }
    }

    /** Settings with a device id; creates and saves them on the first start. */
    fun loadOrCreateSettings(): AppSettings =
        loadSettings() ?: AppSettings(deviceId = UUID.randomUUID().toString()).also { saveSettings(it) }

    private fun read(file: Path): String? = if (Files.isRegularFile(file)) Files.readString(file) else null

    private fun write(file: Path, content: String, private: Boolean) {
        ensureDir()
        val tmp = Files.createTempFile(dir, file.fileName.toString(), ".tmp")
        try {
            if (private) restrictToOwner(tmp)
            Files.writeString(tmp, content)
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun ensureDir() {
        if (Files.isDirectory(dir)) return
        Files.createDirectories(dir)
        restrictToOwner(dir)
    }

    companion object {
        /**
         * Where the PC app keeps its files: `$CHILIFIN_CONFIG_DIR` if set (tests), on Windows
         * `%APPDATA%\chilifin`, on macOS `~/Library/Application Support/chilifin`, elsewhere
         * `$XDG_CONFIG_HOME/chilifin` or `~/.config/chilifin`.
         */
        fun defaultDir(env: Map<String, String> = System.getenv(), os: String = System.getProperty("os.name")): Path {
            env["CHILIFIN_CONFIG_DIR"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }
            val home = Path.of(System.getProperty("user.home"))
            val o = os.lowercase()
            return when {
                o.contains("windows") -> Path.of(env["APPDATA"] ?: home.resolve("AppData/Roaming").toString(), "chilifin")
                o.contains("mac") -> home.resolve("Library/Application Support/chilifin")
                else -> Path.of(env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() } ?: home.resolve(".config").toString(), "chilifin")
            }
        }

        /** Owner-only access where the file system supports it; silently skipped elsewhere. */
        fun restrictToOwner(path: Path) {
            val fs = path.fileSystem.supportedFileAttributeViews()
            if ("posix" in fs) {
                val perms = if (Files.isDirectory(path)) "rwx------" else "rw-------"
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(perms))
            } else if ("acl" in fs) {
                runCatchingCancellable {
                    val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return
                    val owner = view.owner
                    val entry = AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(owner)
                        .setPermissions(AclEntryPermission.entries.toSet())
                        .build()
                    view.acl = listOf(entry)
                }
            }
        }
    }
}
