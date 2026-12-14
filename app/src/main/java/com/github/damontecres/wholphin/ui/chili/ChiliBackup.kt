package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
//
// Android backups (cloud backup and device transfer) must not carry saved sign-ins: they can
// leave the home network (docs/decisions.md, 2026-12-14 "Security for home networks").
// Sign-in secrets live in these places:
// - Room database "wholphin": users.accessToken, users.pin, seerr_users.password and
//   seerr_users.credential (Seerr password or API key)
// - SharedPreferences "<package>_server": the access token of the most recent user
//   (MostRecentServerSharedPreferences)
// - ACRA's stored crash reports (app_ACRA-*): shared preferences and logcat before redaction
// The backup rules (res/xml/chilifin_*rules.xml) exclude all of them. Because the database also
// holds servers, accounts and their per-account choices, the agent adds a copy of it without the
// secrets. A restore moves that copy into place, so every account has to sign in again. Backups
// made by ChiliFin 1.1.0 and earlier still contain the whole database and the token preferences;
// a restore of those files is cleaned the same way.

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.ParcelFileDescriptor
import timber.log.Timber
import java.io.File
import java.io.IOException

/**
 * Auto Backup agent (android:fullBackupOnly). Runs in Android's restricted backup mode: no Hilt,
 * no Room, only the files below. Nothing here touches the live database or preferences during a
 * backup, and a restore only cleans files that the restore itself wrote.
 */
class ChiliBackupAgent : BackupAgent() {
    private val restored = mutableSetOf<File>()

    override fun onFullBackup(data: FullBackupDataOutput) {
        val files = ChiliBackupFiles(this)
        // A copy left by an aborted run must not enter the backup through the regular file walk.
        if (!files.snapshotDir.deleteRecursively()) throw IOException("Could not clear previous backup snapshot")
        super.onFullBackup(data)
        try {
            files.writeSnapshot()?.let { fullBackupFile(it, data) }
        } finally {
            files.snapshotDir.deleteRecursively()
        }
    }

    // Nullable: the platform declares no nullability here, and a Kotlin null check must not
    // abort a restore.
    override fun onRestoreFile(
        data: ParcelFileDescriptor?,
        size: Long,
        destination: File?,
        type: Int,
        mode: Long,
        mtime: Long,
    ) {
        super.onRestoreFile(data, size, destination, type, mode, mtime)
        if (destination != null) synchronized(restored) { restored += destination }
    }

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        ChiliBackupFiles(this).finishRestore(synchronized(restored) { restored.toSet() })
    }

    // Key/value backup is unused: android:fullBackupOnly="true" selects Auto Backup.
    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?,
    ) = Unit

    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?,
    ) = Unit
}

/** The files the backup agent works on, separated from the agent so tests can drive them. */
internal class ChiliBackupFiles(
    context: Context,
) {
    val database: File = context.getDatabasePath(DATABASE_NAME)
    val snapshotDir = File(context.filesDir, SNAPSHOT_DIR)
    val snapshot = File(snapshotDir, DATABASE_NAME)
    val serverPreferences = File(context.filesDir.parentFile, "shared_prefs/${context.packageName}_server.xml")

    private val databaseFiles get() = listOf(database) + SIDECARS.map { File(database.path + it) }

    /**
     * Copies the database into [snapshotDir] and removes the sign-in secrets from the copy.
     * Returns null (the backup then has no database) when there is none or it cannot be cleaned.
     */
    fun writeSnapshot(): File? {
        snapshotDir.deleteRecursively()
        if (!database.isFile) return null
        return try {
            snapshotDir.mkdirs()
            database.copyTo(snapshot)
            // Without its write-ahead log the copy would miss the latest changes. The -shm index
            // is rebuilt from the log.
            File(database.path + "-wal").takeIf { it.isFile }?.copyTo(File(snapshot.path + "-wal"))
            if (removeSecrets(snapshot)) {
                snapshot
            } else {
                snapshotDir.deleteRecursively()
                null
            }
        } catch (e: IOException) {
            Timber.w(e, "Could not copy the database for the backup")
            snapshotDir.deleteRecursively()
            null
        }
    }

    /**
     * Called after a restore with the files it wrote. Puts the cleaned database copy in place, or
     * cleans a database restored from an older backup. Files the restore did not write stay as
     * they are, so a restore never signs out accounts that were already on this device.
     */
    fun finishRestore(restored: Set<File>) {
        val restoredPaths = restored.mapTo(mutableSetOf()) { it.pathKey() }
        val restoredDatabase = database.pathKey() in restoredPaths
        if (snapshot.pathKey() in restoredPaths && snapshot.isFile && removeSecrets(snapshot)) {
            databaseFiles.forEach { it.delete() }
            database.parentFile?.mkdirs()
            if (!snapshot.renameTo(database)) {
                try {
                    snapshot.copyTo(database, overwrite = true)
                } catch (e: IOException) {
                    Timber.w(e, "Could not move the restored database into place")
                    databaseFiles.forEach { it.delete() }
                }
            }
        } else if (restoredDatabase && (!database.isFile || !removeSecrets(database))) {
            // A restored database whose secrets cannot be removed must not stay.
            databaseFiles.forEach { it.delete() }
        }
        // Only server and user IDs besides the token; the server list comes from the database.
        if (serverPreferences.pathKey() in restoredPaths) serverPreferences.delete()
        snapshotDir.deleteRecursively()
    }

    companion object {
        /** Room database name, see DatabaseModule */
        const val DATABASE_NAME = "wholphin"

        /**
         * Under filesDir; must not be excluded by the backup rules or a restore would skip it.
         * Some Android versions compare restore paths by text prefix, so the name must not start
         * like an excluded path (files/chilifin).
         */
        const val SNAPSHOT_DIR = "backup-snapshot"

        private val SIDECARS = listOf("-wal", "-shm", "-journal")

        /**
         * Removes saved sign-ins from the database [file] and rewrites the file so the old values
         * are not left in free pages. Accounts, servers and every other table stay; users without
         * a token are asked to sign in again (SwitchUserContent, HandyAnmeldeSeite). Seerr logins
         * are removed because none of them works without its password or API key. Columns and
         * tables are checked first, so databases from older schema versions work too.
         * Returns false if the file could not be cleaned completely.
         */
        fun removeSecrets(file: File): Boolean {
            val cleaned =
                try {
                    SQLiteDatabase
                        // No-op error handler: Android's default would replace a damaged file with an
                        // empty database instead of reporting it.
                        .openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { }
                        .use { db ->
                            if (db.pragma("quick_check") != "ok") return false
                            // One file without a log: the backup copies only the database file.
                            db.disableWriteAheadLogging()
                            db.pragma("journal_mode = DELETE")
                            db.pragma("secure_delete = 1")
                            db.beginTransaction()
                            try {
                                val userColumns = db.columns("users")
                                if ("accessToken" in userColumns) db.execSQL("UPDATE users SET accessToken = NULL")
                                if ("pin" in userColumns) db.execSQL("UPDATE users SET pin = NULL")
                                if (db.columns("seerr_users").isNotEmpty()) db.execSQL("DELETE FROM seerr_users")
                                db.setTransactionSuccessful()
                            } finally {
                                db.endTransaction()
                            }
                            db.execSQL("VACUUM")
                            true
                        }
                } catch (e: SQLiteException) {
                    Timber.w(e, "Could not remove sign-ins from the database")
                    false
                }
            // A remaining write-ahead log would hold data that the file itself does not show.
            val wal = File(file.path + "-wal")
            if (!cleaned || (wal.exists() && wal.length() > 0)) return false
            SIDECARS.forEach { File(file.path + it).delete() }
            return true
        }

        private fun File.pathKey(): String =
            try {
                canonicalPath
            } catch (_: IOException) {
                absolutePath
            }

        private fun SQLiteDatabase.pragma(statement: String): String? =
            rawQuery("PRAGMA $statement", null).use { if (it.moveToFirst()) it.getString(0) else null }

        private fun SQLiteDatabase.columns(table: String): Set<String> =
            rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                val name = cursor.getColumnIndexOrThrow("name")
                buildSet { while (cursor.moveToNext()) add(cursor.getString(name)) }
            }
    }
}
