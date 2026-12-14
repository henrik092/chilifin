package app.chilifin.shared.offline

import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.runCatchingCancellable
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID

/**
 * Where downloads live and how names are made. Nothing from the server becomes a path: account
 * folders are a hash of the account key, entry folders a random UUID made here, file names come
 * from fixed patterns with whitelisted extensions. Every resolved path is checked to stay inside
 * its parent.
 */
object OfflinePaths {
    /**
     * The downloads folder: `$CHILIFIN_DOWNLOADS_DIR`, else `<CHILIFIN_CONFIG_DIR>/downloads` (tests),
     * on Windows `%LOCALAPPDATA%\chilifin\downloads`, on macOS
     * `~/Library/Application Support/chilifin/downloads`, elsewhere
     * `$XDG_DATA_HOME/chilifin/downloads` or `~/.local/share/chilifin/downloads`.
     */
    fun defaultRoot(env: Map<String, String> = System.getenv(), os: String = System.getProperty("os.name")): Path {
        env["CHILIFIN_DOWNLOADS_DIR"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it).toAbsolutePath().normalize() }
        env["CHILIFIN_CONFIG_DIR"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it, "downloads").toAbsolutePath().normalize() }
        val home = Path.of(System.getProperty("user.home"))
        val o = os.lowercase()
        val base = when {
            o.contains("windows") -> Path.of(env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() } ?: home.resolve("AppData/Local").toString(), "chilifin")
            o.contains("mac") -> home.resolve("Library/Application Support/chilifin")
            else -> Path.of(env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() } ?: home.resolve(".local/share").toString(), "chilifin")
        }
        return base.resolve("downloads").toAbsolutePath().normalize()
    }

    /** Folder name of an account: the first 32 hex digits of SHA-256 over "serverId:userId". */
    fun accountFolder(accountKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(accountKey.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private val uuid = Regex("^[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}$")

    /** Jellyfin item and media source ids are UUIDs, with or without dashes. */
    fun isUuid(value: String?): Boolean = value != null && uuid.matches(value)

    fun newEntryId(): String = UUID.randomUUID().toString()

    private val videoExtensions = setOf("mkv", "mp4", "m4v", "webm", "avi", "ts", "m2ts", "mov", "wmv", "mpg", "mpeg", "flv", "ogv", "3gp")

    /** File extension for a server container ("mkv", "mov,mp4,m4a" …); unknown ones become "bin". */
    fun videoExtension(container: String?, variant: OfflineVariant): String {
        if (variant == OfflineVariant.SMALLER) return OfflineRules.SMALLER_CONTAINER
        val parts = container.orEmpty().lowercase().split(',').map { it.trim() }
        if ("mp4" in parts) return "mp4"
        return parts.firstOrNull { it in videoExtensions } ?: "bin"
    }

    /** Subtitle formats the server can deliver as a file and mpv reads. */
    private val subtitleFormats = setOf("srt", "ass", "ssa", "vtt")

    fun subtitleFile(index: Int, format: String): String {
        require(index >= 0 && format in subtitleFormats) { "unexpected subtitle" }
        return "sub-$index.$format"
    }

    /** [name] inside [dir]; refuses anything that would leave it (separators, "..", absolute). */
    fun inside(dir: Path, name: String): Path {
        require(name.isNotEmpty() && name.none { it == '/' || it == '\\' || it == ':' || it.code < 32 } && name != "." && name != "..") {
            "unsafe file name"
        }
        val resolved = dir.resolve(name).normalize()
        require(resolved.parent == dir.normalize()) { "unsafe file name" }
        return resolved
    }
}

/** Small file helpers shared by the index and the progress journal. */
internal object OfflineIo {
    /**
     * Writes [content] to [file] through a temporary file in the same folder, forced to disk and
     * moved over the old file, so a crash leaves either the old or the new content.
     */
    fun writeAtomically(file: Path, content: ByteArray) {
        val dir = file.parent
        ensurePrivateDir(dir)
        val tmp = Files.createTempFile(dir, file.fileName.toString(), ".tmp")
        try {
            JsonFileSettingsStore.restrictToOwner(tmp)
            FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { ch ->
                val buffer = java.nio.ByteBuffer.wrap(content)
                while (buffer.hasRemaining()) ch.write(buffer)
                ch.force(true)
            }
            move(tmp, file)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    /** Atomic rename where the file system can, a plain replacing move otherwise. */
    fun move(from: Path, to: Path) {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Creates [dir] and its parents; folders created here are readable only by the user. */
    fun ensurePrivateDir(dir: Path) {
        if (Files.isDirectory(dir)) return
        val missing = generateSequence(dir) { it.parent }.takeWhile { !Files.exists(it) }.toList()
        Files.createDirectories(dir)
        missing.forEach { runCatchingCancellable { JsonFileSettingsStore.restrictToOwner(it) } }
    }

    /** Deletes [dir] with everything in it; symbolic links are removed, never followed. */
    fun deleteTree(dir: Path) {
        if (!Files.exists(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(dir)
            return
        }
        Files.walkFileTree(dir, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(d: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(d)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Size of all regular files below [dir] (0 if missing). */
    fun treeSize(dir: Path): Long {
        if (!Files.isDirectory(dir)) return 0
        var total = 0L
        Files.walkFileTree(dir, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isRegularFile) total += attrs.size()
                return FileVisitResult.CONTINUE
            }
        })
        return total
    }
}
