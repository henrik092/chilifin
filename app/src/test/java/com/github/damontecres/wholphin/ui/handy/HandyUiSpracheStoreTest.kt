package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.damontecres.wholphin.data.AppDatabase
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.JellyfinUserConfig
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.services.HomePageSettingsSource
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@Config(application = Application::class, sdk = [34])
@RunWith(RobolectricTestRunner::class)
class HandyUiSpracheStoreTest {
    private fun testUser(uiLanguage: String? = null) =
        JellyfinUser(
            rowId = 7,
            id = UUID.fromString("11111111-1111-1111-1111-111111111111"),
            name = "Test account",
            serverId = UUID.fromString("22222222-2222-2222-2222-222222222222"),
            accessToken = "token",
            pin = "1234",
            requireLogin = false,
            uiLanguage = uiLanguage,
            appPreferences =
                JellyfinUserPreferences(
                    preferredAudioLanguage = "jpn",
                    preferredSubtitleLanguage = "deu",
                    subtitleMode = SubtitleModePreference.SMART,
                ),
            config = JellyfinUserConfig(homeSettingsSource = HomePageSettingsSource.LOCAL),
        )

    @Test
    fun `the locale changes offline without rewriting any other user field or a replaced login`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val user = testUser()
            val dao = db.serverDao()
            dao.addServer(JellyfinServer(user.serverId, "Test", "https://jellyfin.example", null))
            dao.addUser(user)
            val another = user.copy(rowId = user.rowId + 1, id = UUID.randomUUID(), uiLanguage = "en")
            dao.addUser(another)
            assertEquals(1, dao.updateUiLanguage(user.rowId, user.serverId, user.id, "de"))
            assertEquals(user.copy(uiLanguage = "de"), dao.getUser(user.serverId, user.id))
            // The profile response started before the language change.
            val late = dao.addOrUpdateUser(user.copy(name = "Updated"))
            assertEquals("de", late.uiLanguage)
            assertEquals(user.copy(name = "Updated", uiLanguage = "de"), dao.getUser(user.serverId, user.id))
            assertEquals(1, dao.updateUser(user))
            assertEquals(user.copy(uiLanguage = "de"), dao.getUser(user.serverId, user.id))
            assertEquals(1, dao.updateUiLanguage(user.rowId, user.serverId, user.id, null))
            assertEquals(user, dao.getUser(user.serverId, user.id))
            assertEquals(another, dao.getUser(another.serverId, another.id))
            dao.deleteUser(user.serverId, user.id)
            val newLogin = user.copy(rowId = user.rowId + 2, uiLanguage = "fr")
            dao.addUser(newLogin)
            assertEquals(0, dao.updateUiLanguage(user.rowId, user.serverId, user.id, "de"))
            assertEquals(0, dao.updateUser(user))
            assertEquals(newLogin, dao.getUser(user.serverId, user.id))
        } finally {
            db.close()
        }
    }
}
