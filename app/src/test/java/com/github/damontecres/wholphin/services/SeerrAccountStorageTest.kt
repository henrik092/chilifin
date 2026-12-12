package com.github.damontecres.wholphin.services

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.damontecres.wholphin.data.AppDatabase
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.data.model.SeerrUser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@Config(application = Application::class, sdk = [34])
@RunWith(RobolectricTestRunner::class)
class SeerrAccountStorageTest {
    @Test
    fun `failed replacement rolls back while successful replacement preserves the other account`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
            try {
                val jellyfinServer = JellyfinServer(UUID.randomUUID(), "test", "https://jellyfin.example", null)
                db.serverDao().addServer(jellyfinServer)
                val firstAccount = db.serverDao().addUser(jellyfinUser(jellyfinServer)).toInt()
                val secondAccount = db.serverDao().addUser(jellyfinUser(jellyfinServer)).toInt()
                val dao = db.seerrServerDao()
                val shared = SeerrServer(url = "https://shared-seerr.example")
                val sharedId = dao.addServer(shared).toInt()
                val firstLogin = SeerrUser(firstAccount, sharedId, SeerrAuthMethod.API_KEY, null, null, "key-a")
                val secondLogin = firstLogin.copy(jellyfinUserRowId = secondAccount, credential = "key-b")
                dao.addUser(firstLogin)
                dao.addUser(secondLogin)
                val candidate = SeerrServer(url = "https://new-seerr.example")
                db.openHelper.writableDatabase.execSQL(
                    """
                    CREATE TRIGGER reject_test_login BEFORE INSERT ON seerr_users
                    WHEN NEW.credential = 'reject'
                    BEGIN SELECT RAISE(ABORT, 'test write failure'); END
                    """.trimIndent(),
                )

                try {
                    dao.replaceUserServer(candidate, firstLogin.copy(credential = "reject"))
                    fail("The trigger should reject saving the login")
                } catch (_: SQLiteConstraintException) {
                    assertNull(dao.getServer(candidate.url))
                    assertEquals(firstLogin, dao.getUser(sharedId, firstAccount))
                    assertEquals(secondLogin, dao.getUser(sharedId, secondAccount))
                }

                val saved = dao.replaceUserServer(candidate, firstLogin.copy(credential = "new-key-a"))
                assertEquals(firstLogin.copy(serverId = saved.id, credential = "new-key-a"), dao.getUser(saved.id, firstAccount))
                assertNull(dao.getUser(sharedId, firstAccount))
                assertEquals(secondLogin, dao.getUser(sharedId, secondAccount))
                assertEquals(shared.copy(id = sharedId), dao.getServer(sharedId)?.server)
            } finally {
                db.close()
            }
        }

    private fun jellyfinUser(server: JellyfinServer) = JellyfinUser(id = UUID.randomUUID(), name = "test", serverId = server.id, accessToken = null)
}
