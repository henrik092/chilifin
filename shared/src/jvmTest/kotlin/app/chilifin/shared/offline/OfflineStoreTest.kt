package app.chilifin.shared.offline

import app.chilifin.shared.Ids
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineStoreTest {
    private val root = createTempDirectory("chilifin-store")
    private val account = "server-1:${Ids.USER}"

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun entry(id: String, state: OfflineState) =
        OfflineEntry(id = id, itemId = Ids.MOVIE, kind = OfflineKind.MOVIE, name = "n", variant = OfflineVariant.ORIGINAL, state = state)

    @Test
    fun `start of a session requeues interrupted downloads and removes only orphan folders`() {
        val store = OfflineAccountStore(root, account)
        val kept = "0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad001"
        val orphan = "0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad002"
        store.update { listOf(entry(kept, OfflineState.RUNNING)) }
        Files.createDirectories(store.entryDir(kept))
        Files.createDirectories(store.entryDir(orphan))
        val foreign = store.dir.resolve("items").resolve("not-ours")
        Files.createDirectories(foreign)

        val fresh = OfflineAccountStore(root, account)
        fresh.recover()
        assertEquals(OfflineState.QUEUED, fresh.entries().single().state)
        assertTrue(Files.isDirectory(fresh.entryDir(kept)))
        assertFalse(Files.exists(fresh.entryDir(orphan)))
        // Only folders this app could have made are touched.
        assertTrue(Files.isDirectory(foreign))
    }

    @Test
    fun `a completed rename survives a shutdown before DONE and a shorter video is retried`() {
        val store = OfflineAccountStore(root, account)
        val saved = entry(Ids.EP1, OfflineState.RUNNING).copy(file = "video.mp4", loadedBytes = 1000, totalBytes = 1000)
        val cut = saved.copy(id = Ids.EP2, itemId = Ids.EP2)
        store.update { listOf(saved, cut) }
        for (e in listOf(saved, cut)) {
            Files.createDirectories(store.entryDir(e.id))
            Files.write(store.file(e, "video.mp4"), ByteArray(if (e == saved) 1000 else 10))
        }

        val restored = OfflineAccountStore(root, account)
        restored.recover()
        val done = restored.find(saved.id)!!
        assertTrue(done.isDone)
        assertEquals(1000L, Files.size(restored.videoFile(done)))
        assertEquals(OfflineState.QUEUED, restored.find(cut.id)?.state)
    }

    @Test
    fun `an index of another account or with foreign entries is not trusted`() {
        val store = OfflineAccountStore(root, account)
        store.update { listOf(entry("0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad001", OfflineState.DONE)) }
        val file = store.dir.resolve("index.json")
        Files.writeString(file, Files.readString(file).replace(account, "server-1:someone-else"))
        assertTrue(OfflineAccountStore(root, account).entries().isEmpty())

        Files.writeString(file, Files.readString(file).replace("someone-else", Ids.USER).replace("0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad001", "../../escape"))
        assertTrue(OfflineAccountStore(root, account).entries().isEmpty())
    }

    @Test
    fun `the index is written atomically and readable only by the user`() {
        val store = OfflineAccountStore(root, account)
        store.update { listOf(entry("0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad001", OfflineState.QUEUED)) }
        val file = store.dir.resolve("index.json")
        assertTrue(Files.isRegularFile(file))
        Files.list(store.dir).use { files -> assertTrue(files.noneMatch { it.fileName.toString().endsWith(".tmp") }) }
        if ("posix" in file.fileSystem.supportedFileAttributeViews()) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
            assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(store.dir)))
        }
    }
}
