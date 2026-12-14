package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.damontecres.wholphin.data.AppDatabase
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.RememberedTab
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.data.model.SeerrUser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Backups and device transfers carry no saved sign-ins; a restore keeps servers, accounts and
 * their choices but asks every account to sign in again. All values are synthetic.
 */
@Config(application = Application::class, sdk = [30, 34])
@RunWith(RobolectricTestRunner::class)
class ChiliBackupTest {
    private val context by lazy { ApplicationProvider.getApplicationContext<Context>() }
    private val files by lazy { ChiliBackupFiles(context) }
    private val server = JellyfinServer(UUID(1, 1), "Synthetic server", "http://jellyfin.invalid:8096", "10.11.0")

    @Before
    fun clean() {
        context.deleteDatabase(ChiliBackupFiles.DATABASE_NAME)
        files.snapshotDir.deleteRecursively()
        files.serverPreferences.delete()
    }

    @Test
    fun `backup copy has no sign-ins and leaves the live database alone`() =
        runBlocking {
            val room = room()
            try {
                val rows = seed(room)
                // Taken while Room is still open: changes still in the write-ahead log count too.
                val snapshot = checkNotNull(files.writeSnapshot())
                assertEquals(files.snapshot, snapshot)
                assertNoSecrets(snapshot)
                assertFalse(File(snapshot.path + "-wal").exists())

                SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    val columns = "name, accessToken, pin, requireLogin, uiLanguage, preferredAudioLanguage"
                    db.rawQuery("SELECT $columns FROM users ORDER BY rowId", null).use {
                        assertEquals(2, it.count)
                        it.moveToFirst()
                        assertEquals("Synthetic A", it.getString(0))
                        assertTrue(it.isNull(1) && it.isNull(2))
                        assertEquals(0, it.getInt(3))
                        assertEquals("de", it.getString(4))
                        assertEquals("ja", it.getString(5))
                        it.moveToNext()
                        assertEquals("Synthetic B", it.getString(0))
                        assertTrue(it.isNull(1) && it.isNull(2))
                        assertEquals(1, it.getInt(3))
                    }
                    assertEquals(0, db.count("seerr_users"))
                    assertEquals(1, db.count("seerr_servers"))
                    assertEquals(1, db.count("servers"))
                    assertEquals(1, db.count("RememberedTab"))
                }

                val live = room.serverDao().getServer(server.id)!!.users.associateBy { it.rowId }
                assertEquals(TOKEN_A, live.getValue(rows.alice).accessToken)
                assertEquals(PIN_A, live.getValue(rows.alice).pin)
                assertEquals(2, room.seerrServerDao().getServers().single().users.size)
            } finally {
                room.close()
            }
        }

    @Test
    fun `restore of a new backup keeps accounts and choices but needs a fresh sign-in`() =
        runBlocking {
            val rows = room().let { room -> try { seed(room) } finally { room.close() } }
            val backup = checkNotNull(files.writeSnapshot()).readBytes()
            // A new device: nothing but the restored copy (rules exclude the database itself).
            context.deleteDatabase(ChiliBackupFiles.DATABASE_NAME)
            files.snapshotDir.mkdirs()
            files.snapshot.writeBytes(backup)

            files.finishRestore(setOf(files.snapshot))

            assertFalse(files.snapshotDir.exists())
            assertNoSecrets(files.database)
            val room = room()
            try {
                val users = room.serverDao().getServer(server.id)!!.users.associateBy { it.rowId }
                assertEquals(setOf(rows.alice, rows.bob), users.keys)
                // accessToken == null sends SwitchUserContent and HandyAnmeldeSeite to the sign-in.
                assertTrue(users.values.all { it.accessToken == null && it.pin == null })
                assertEquals("Synthetic A", users.getValue(rows.alice).name)
                assertEquals("ja", users.getValue(rows.alice).appPreferences.preferredAudioLanguage)
                assertTrue(users.getValue(rows.bob).requireLogin)
                assertEquals(2, room.rememberedTabDao().getRememberedTab(rows.alice, "item-1")?.index)
                val seerr = checkNotNull(room.seerrServerDao().getServer("http://seerr.invalid"))
                assertTrue(seerr.users.isEmpty())
            } finally {
                room.close()
            }
        }

    @Test
    fun `restore of an old backup with the whole database and token preferences is cleaned`() =
        runBlocking {
            val rows = room().let { room -> try { seed(room) } finally { room.close() } }
            writeServerPreferences()

            files.finishRestore(setOf(files.database, files.serverPreferences))

            assertNoSecrets(files.database)
            assertFalse(files.serverPreferences.exists())
            val room = room()
            try {
                val users = room.serverDao().getServer(server.id)!!.users
                assertEquals(setOf(rows.alice, rows.bob), users.map { it.rowId }.toSet())
                assertTrue(users.all { it.accessToken == null && it.pin == null })
                assertEquals(2, room.rememberedTabDao().getRememberedTab(rows.alice, "item-1")?.index)
            } finally {
                room.close()
            }
        }

    @Test
    fun `restore without the database keeps the sign-ins already on the device`() =
        runBlocking {
            val rows = room().let { room -> try { seed(room) } finally { room.close() } }
            writeServerPreferences()

            // An interrupted backup may have left its own snapshot here.
            checkNotNull(files.writeSnapshot())
            files.finishRestore(setOf(File(context.filesDir, "unrelated.txt")))

            assertTrue(files.serverPreferences.readText().contains(TOKEN_A))
            val room = room()
            try {
                val users = room.serverDao().getServer(server.id)!!.users.associateBy { it.rowId }
                assertEquals(TOKEN_A, users.getValue(rows.alice).accessToken)
                assertEquals(PIN_A, users.getValue(rows.alice).pin)
                assertEquals(TOKEN_B, users.getValue(rows.bob).accessToken)
            } finally {
                room.close()
            }
        }

    @Test
    fun `restored database of an early schema without PIN and Seerr tables is cleaned`() {
        files.database.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(files.database, null).use { db ->
            db.execSQL("CREATE TABLE users (id TEXT NOT NULL PRIMARY KEY, name TEXT, serverId TEXT NOT NULL, accessToken TEXT)")
            db.execSQL("INSERT INTO users VALUES ('u1', 'Synthetic A', 's1', '$TOKEN_A')")
            db.version = 2
        }

        files.finishRestore(setOf(files.database))

        assertNoSecrets(files.database)
        SQLiteDatabase.openDatabase(files.database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(2, db.version)
            db.rawQuery("SELECT name, accessToken FROM users", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("Synthetic A", it.getString(0))
                assertTrue(it.isNull(1))
            }
        }
    }

    @Test
    fun `restored database that cannot be cleaned is removed`() {
        files.database.parentFile!!.mkdirs()
        files.database.writeText("not a database $TOKEN_A")

        files.finishRestore(setOf(files.database))

        assertFalse(files.database.exists())
    }

    private class Rows(
        val alice: Int,
        val bob: Int,
    )

    private fun room(): AppDatabase =
        Room
            .databaseBuilder(context, AppDatabase::class.java, ChiliBackupFiles.DATABASE_NAME)
            .allowMainThreadQueries()
            .build()

    private suspend fun seed(room: AppDatabase): Rows {
        val dao = room.serverDao()
        dao.addServer(server)
        val alice =
            dao
                .addUser(
                    JellyfinUser(
                        id = UUID(2, 1),
                        name = "Synthetic A",
                        serverId = server.id,
                        accessToken = TOKEN_A,
                        pin = PIN_A,
                        uiLanguage = "de",
                        appPreferences = JellyfinUserPreferences(preferredAudioLanguage = "ja"),
                    ),
                ).toInt()
        val bob =
            dao
                .addUser(
                    JellyfinUser(id = UUID(2, 2), name = "Synthetic B", serverId = server.id, accessToken = TOKEN_B, requireLogin = true),
                ).toInt()
        val seerr = room.seerrServerDao()
        val seerrId = seerr.addServer(SeerrServer(url = "http://seerr.invalid")).toInt()
        seerr.addUser(SeerrUser(alice, seerrId, SeerrAuthMethod.LOCAL, "synthetic-user", SEERR_PASSWORD, null))
        seerr.addUser(SeerrUser(bob, seerrId, SeerrAuthMethod.API_KEY, null, null, SEERR_KEY))
        room.rememberedTabDao().save(RememberedTab(alice, "item-1", 2))
        return Rows(alice, bob)
    }

    /** What a restore of ChiliFin 1.1.0 or earlier writes (MostRecentServerSharedPreferences) */
    private fun writeServerPreferences() {
        files.serverPreferences.parentFile!!.mkdirs()
        files.serverPreferences.writeText(
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="current.server.id">${server.id}</string>
                <string name="current.server.url">${server.url}</string>
                <string name="current.user.id">${UUID(2, 1)}</string>
                <string name="current.user.accessToken">$TOKEN_A</string>
            </map>
            """.trimIndent(),
        )
    }

    /** Also no leftovers in free pages or a log next to the file */
    private fun assertNoSecrets(database: File) {
        val text =
            (listOf(database) + listOf("-wal", "-journal").map { File(database.path + it) })
                .filter { it.isFile }
                .joinToString("") { it.readBytes().toString(Charsets.ISO_8859_1) }
        for (secret in listOf(TOKEN_A, TOKEN_B, PIN_A, SEERR_PASSWORD, SEERR_KEY)) {
            assertFalse("$secret in ${database.name}", text.contains(secret))
        }
    }

    private fun SQLiteDatabase.count(table: String): Int = rawQuery("SELECT COUNT(*) FROM `$table`", null).use { it.moveToFirst(); it.getInt(0) }

    private companion object {
        const val TOKEN_A = "synthetic-token-a-5f0c1d2e"
        const val TOKEN_B = "synthetic-token-b-9a8b7c6d"
        const val PIN_A = "pin-synthetic-73915"
        const val SEERR_PASSWORD = "synthetic-seerr-password-41"
        const val SEERR_KEY = "test-seerr-key"
    }
}
