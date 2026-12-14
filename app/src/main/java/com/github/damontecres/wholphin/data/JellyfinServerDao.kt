package com.github.damontecres.wholphin.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinServerUsers
import com.github.damontecres.wholphin.data.model.JellyfinUser
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface JellyfinServerDao {
    @Insert(onConflict = OnConflictStrategy.Companion.IGNORE)
    fun addServer(server: JellyfinServer): Long

    @Update
    fun updateServer(server: JellyfinServer): Int

    @Transaction
    fun addOrUpdateServer(server: JellyfinServer) {
        val result = addServer(server)
        if (result == -1L) {
            updateServer(server)
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun addUser(user: JellyfinUser): Long

    @Update
    fun updateRow(user: JellyfinUser): Int

    /** A local language change can finish while older account or home settings are in flight. */
    @Transaction
    fun updateUser(user: JellyfinUser): Int {
        val stored = getUser(user.serverId, user.id) ?: return 0
        if (user.rowId != stored.rowId) return 0
        return updateRow(user.copy(uiLanguage = stored.uiLanguage))
    }

    /** A local display setting must not replace a more recent playback profile or login. */
    @Query("UPDATE users SET uiLanguage = :tag WHERE rowId = :row AND serverId = :serverId AND id = :userId")
    fun updateUiLanguage(
        row: Int,
        serverId: UUID,
        userId: UUID,
        tag: String?,
    ): Int

    @Transaction
    fun addOrUpdateUser(user: JellyfinUser): JellyfinUser {
        val result = addUser(user)
        if (result == -1L) {
            val stored = requireNotNull(getUser(user.serverId, user.id))
            val toSave = user.copy(rowId = stored.rowId, uiLanguage = stored.uiLanguage)
            updateRow(toSave)
            return toSave
        }
        return user.copy(rowId = result.toInt())
    }

    @Query("SELECT * FROM users WHERE serverId = :serverId AND id = :userId")
    fun getUser(
        serverId: UUID,
        userId: UUID,
    ): JellyfinUser?

    @Query("SELECT * FROM users WHERE serverId = :serverId AND id = :userId")
    fun getUserFlow(
        serverId: UUID,
        userId: UUID,
    ): Flow<JellyfinUser?>

    @Query("DELETE FROM servers WHERE id = :serverId")
    fun deleteServer(serverId: UUID)

    @Query("DELETE FROM users WHERE serverId = :serverId AND id = :userId")
    fun deleteUser(
        serverId: UUID,
        userId: UUID,
    )

    @Transaction
    @Query("SELECT * FROM servers")
    fun getServers(): List<JellyfinServerUsers>

    @Transaction
    @Query("SELECT * FROM servers WHERE id = :serverId")
    fun getServer(serverId: UUID): JellyfinServerUsers?
}
