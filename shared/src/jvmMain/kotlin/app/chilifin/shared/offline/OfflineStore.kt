package app.chilifin.shared.offline

import app.chilifin.shared.runCatchingCancellable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The downloads of one account: `<root>/<account hash>/index.json` plus one folder per entry
 * (`items/<entry id>/`). The index names its account and is ignored if it names another one, so a
 * hash collision or a copied folder never shows another account's downloads.
 *
 * A damaged index is moved aside as `index.json.bad` and the account starts with an empty list;
 * folders without an entry are only cleaned up after a good read and while no `.bad` file exists,
 * so the videos of a lost list are never deleted automatically. One instance may be used from
 * several threads; every change runs under its lock.
 */
class OfflineAccountStore(root: Path, val account: String) {
    val dir: Path = root.resolve(OfflinePaths.accountFolder(account))
    private val itemsDir: Path = dir.resolve("items")
    private val indexFile: Path = dir.resolve("index.json")
    private val badFile: Path = dir.resolve("index.json.bad")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val lock = Any()
    private var cache: OfflineIndex? = null

    /** The entries as saved (loaded once). */
    fun entries(): List<OfflineEntry> = synchronized(lock) { load().entries }

    fun find(entryId: String): OfflineEntry? = entries().firstOrNull { it.id == entryId }

    fun forItem(itemId: String): OfflineEntry? = entries().firstOrNull { it.itemId.equals(itemId, ignoreCase = true) }

    /**
     * Applies [transform] to the list and saves it. Returns the new list. If saving fails, the old
     * list stays in memory and the exception is passed on.
     */
    fun update(transform: (List<OfflineEntry>) -> List<OfflineEntry>): List<OfflineEntry> = synchronized(lock) {
        val old = load()
        val next = old.copy(entries = transform(old.entries))
        if (next != old) {
            OfflineIo.writeAtomically(indexFile, json.encodeToString(OfflineIndex.serializer(), next).toByteArray())
            cache = next
        }
        next.entries
    }

    /**
     * Changes the entry [entryId] if it is still the same download; null if it was removed.
     * [persist] false keeps the change only in memory (frequent byte counts).
     */
    fun change(entryId: String, persist: Boolean = true, transform: (OfflineEntry) -> OfflineEntry): OfflineEntry? = synchronized(lock) {
        val old = load()
        val current = old.entries.firstOrNull { it.id == entryId } ?: return null
        val changed = transform(current)
        val next = old.copy(entries = old.entries.map { if (it.id == entryId) changed else it })
        if (persist) {
            OfflineIo.writeAtomically(indexFile, json.encodeToString(OfflineIndex.serializer(), next).toByteArray())
        }
        cache = next
        changed
    }

    /** Folder of an entry; the id is a UUID made by this app (checked). */
    fun entryDir(entryId: String): Path {
        require(OfflinePaths.isUuid(entryId)) { "unexpected entry id" }
        return OfflinePaths.inside(itemsDir, entryId)
    }

    fun file(entry: OfflineEntry, name: String): Path = OfflinePaths.inside(entryDir(entry.id), name)

    /**
     * The finished video of [entry], or null if the entry is not done or its file is missing or
     * no longer has the size it was finished with (cut short or emptied on disk).
     */
    fun videoFile(entry: OfflineEntry): Path? {
        val name = entry.file?.takeIf { entry.state == OfflineState.DONE } ?: return null
        val path = runCatchingCancellable { file(entry, name) }.getOrNull() ?: return null
        return path.takeIf { intact(entry, it) }
    }

    /** The rename may have completed before an interruption prevented the final index write. */
    internal fun committedVideo(entry: OfflineEntry): OfflineEntry? {
        val name = entry.file?.takeIf { it.startsWith("video.") && !it.endsWith(".part") } ?: return null
        val expected = entry.totalBytes?.takeIf { it > 0 && it == entry.loadedBytes } ?: return null
        val path = runCatchingCancellable { file(entry, name) }.getOrNull() ?: return null
        if (!intact(entry, path)) return null
        return entry.copy(state = OfflineState.DONE, loadedBytes = expected, attempts = 0, retryAt = 0, error = null)
    }

    private fun intact(entry: OfflineEntry, path: Path): Boolean {
        if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false
        val size = runCatchingCancellable { Files.size(path) }.getOrDefault(-1L)
        val expected = entry.totalBytes ?: entry.loadedBytes
        return size > 0 && (expected <= 0 || size == expected)
    }

    /** Deletes the folder of [entryId]. */
    fun deleteFiles(entryId: String) {
        OfflineIo.deleteTree(entryDir(entryId))
    }

    /** Bytes used by all of this account's downloads on disk. */
    fun usedBytes(): Long = OfflineIo.treeSize(itemsDir)

    /** Free space for new downloads (of the volume that holds the folder). */
    fun freeBytes(): Long {
        var p: Path? = dir
        while (p != null && !Files.exists(p)) p = p.parent
        return runCatchingCancellable { Files.getFileStore(p ?: dir).usableSpace }.getOrDefault(Long.MAX_VALUE)
    }

    /**
     * Start of a session: interrupted RUNNING entries go back to the queue, finished entries whose
     * file is missing or damaged become failed, and folders without
     * an entry (a crash between deleting the entry and its files) are removed, but only after a
     * good read.
     */
    fun recover() = synchronized(lock) {
        update { list ->
            list.map {
                when {
                    it.state != OfflineState.DONE && it.file != null ->
                        committedVideo(it) ?: it.copy(
                            state = if (it.state == OfflineState.RUNNING) OfflineState.QUEUED else it.state,
                            file = null,
                        )
                    it.state == OfflineState.RUNNING -> it.copy(state = OfflineState.QUEUED)
                    // A finished file that is gone or has the wrong size can be loaded again ("Try again").
                    it.state == OfflineState.DONE && videoFile(it) == null -> it.copy(state = OfflineState.FAILED, error = OfflineError.STORAGE, file = null)
                    else -> it
                }
            }
        }
        if (Files.exists(badFile) || !Files.isRegularFile(indexFile)) return@synchronized
        val known = load().entries.map { it.id.lowercase() }.toSet()
        if (!Files.isDirectory(itemsDir)) return@synchronized
        Files.newDirectoryStream(itemsDir).use { dirs ->
            dirs.filter { it.fileName.toString().lowercase() !in known && OfflinePaths.isUuid(it.fileName.toString()) }
                .forEach { runCatchingCancellable { OfflineIo.deleteTree(it) } }
        }
    }

    private fun load(): OfflineIndex {
        cache?.let { return it }
        val loaded = read()
        cache = loaded
        return loaded
    }

    private fun read(): OfflineIndex {
        if (!Files.isRegularFile(indexFile)) return OfflineIndex(account = account)
        val parsed = runCatchingCancellable {
            json.decodeFromString(OfflineIndex.serializer(), Files.readString(indexFile))
        }.getOrNull()
        if (parsed == null) {
            // Keep the damaged list for a later look; never delete videos because of it.
            runCatchingCancellable { Files.move(indexFile, badFile, StandardCopyOption.REPLACE_EXISTING) }
            return OfflineIndex(account = account)
        }
        if (parsed.account != account) return OfflineIndex(account = account)
        // Only entries this app could have written: own UUID folder names, UUID item ids.
        val sane = parsed.entries.filter { OfflinePaths.isUuid(it.id) && OfflinePaths.isUuid(it.itemId) }
            .distinctBy { it.id.lowercase() }
        return parsed.copy(entries = sane)
    }
}
