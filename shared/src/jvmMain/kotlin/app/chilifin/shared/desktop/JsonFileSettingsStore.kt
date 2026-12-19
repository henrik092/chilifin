package app.chilifin.shared.desktop

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.PlaybackSettings
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredAccount
import app.chilifin.shared.store.StoredAccounts
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.UUID

/**
 * Settings as `settings.json` and `skips.json`, saved accounts with their tokens as
 * `accounts.json` in [dir]. `session.json` is the single token of versions before saved accounts
 * and is deleted once taken over. Files are written to a temporary file first and then moved over
 * the old one, so a crash never leaves half a file. Token files (and the folder, if created here)
 * are readable only by the user: mode 600/700 on Linux and macOS, an ACL with only the owner on
 * Windows. One instance may be used from several threads.
 *
 * `accounts.json` is read entry by entry: a damaged or unusable entry never takes the others with
 * it and is never used to sign in. Before such data would be written over, it is kept as
 * `accounts.damaged-<hash>.json` (owner-only); a file that cannot be read at all is not written
 * over ([accountsProblem]). Such copies never keep the plain token of an account that is saved
 * with a PIN ([AccountCopies]): a new copy is written without it, and copies kept earlier (also by
 * older versions) are cleaned once per start and whenever an account gets a PIN.
 */
class JsonFileSettingsStore(val dir: Path) : SettingsStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val settingsFile = dir.resolve("settings.json")
    private val skipsFile = dir.resolve("skips.json")
    private val tokenFile = dir.resolve("session.json")
    private val accountsFile = dir.resolve("accounts.json")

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

    @Synchronized
    override fun loadSettings(): AppSettings? {
        val content = read(settingsFile) ?: return null
        val settings = runCatchingCancellable { json.decodeFromString(AppSettings.serializer(), content) }.getOrNull()
            ?: return null
        val skips = skipsFor(settings.deviceId)
        return settings.copy(
            playback = settings.playback.copy(skipBackSeconds = skips.back, skipForwardSeconds = skips.forward),
        )
    }

    @Synchronized
    override fun saveSettings(settings: AppSettings) {
        write(settingsFile, json.encodeToString(AppSettings.serializer(), settings), private = false)
        val playback = settings.playback
        val skips = Skips(settings.deviceId, playback.skipBackSeconds, playback.skipForwardSeconds)
        if (skips != skipsFor(settings.deviceId)) {
            write(skipsFile, json.encodeToString(Skips.serializer(), skips), private = false)
        }
    }

    @Synchronized
    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        loadSettings()?.let { saveSettings(transform(it)) }
    }

    @Synchronized
    override fun loadToken(): String? = read(tokenFile)?.let {
        runCatchingCancellable { json.decodeFromString(TokenFile.serializer(), it).accessToken }.getOrNull()
    }

    @Synchronized
    override fun saveToken(token: String?) {
        if (token == null) {
            Files.deleteIfExists(tokenFile)
        } else {
            write(tokenFile, json.encodeToString(TokenFile.serializer(), TokenFile(token)), private = true)
        }
    }

    /** Where damaged account data was kept (or the unreadable file itself); see [accountsProblem]. */
    private var accountsProblem: String? = null

    /** The usable accounts of `accounts.json`, whether anything was left out, and the raw bytes. */
    private class AccountsFile(val accounts: StoredAccounts, val damaged: Boolean, val bytes: ByteArray?)

    /** Throws if the file exists but cannot be read. */
    private fun readAccountsFile(): AccountsFile {
        if (!Files.exists(accountsFile)) return AccountsFile(StoredAccounts(), damaged = false, bytes = null)
        val bytes = Files.readAllBytes(accountsFile)
        val root = runCatchingCancellable {
            json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        }.getOrNull() ?: return AccountsFile(StoredAccounts(), damaged = true, bytes = bytes)
        var damaged = false
        val entries: List<JsonElement> = when (val list = root["accounts"]) {
            null, JsonNull -> emptyList()
            is JsonArray -> list
            else -> {
                damaged = true
                emptyList()
            }
        }
        val decoded = entries.mapNotNull { entry ->
            runCatchingCancellable { json.decodeFromJsonElement(StoredAccount.serializer(), entry) }
                .getOrNull().also { if (it == null) damaged = true }
        }
        val rest = runCatchingCancellable {
            json.decodeFromJsonElement(StoredAccounts.serializer(), JsonObject(root - "accounts"))
        }.getOrNull() ?: StoredAccounts().also { damaged = true }
        val usable = rest.copy(accounts = decoded).usable()
        if (usable.accounts.size != decoded.size) damaged = true
        return AccountsFile(usable, damaged, bytes)
    }

    /**
     * Keeps [bytes] next to the accounts, named by their hash, so the same data is kept once. The
     * copy is written without plain tokens of [locked] accounts and without the [known] ones.
     */
    private fun keepDamagedCopy(bytes: ByteArray, locked: Set<AccountIdentity>, known: Set<String>): Path {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
        val copy = dir.resolve("accounts.damaged-$hash.json")
        if (!Files.isRegularFile(copy)) write(copy, AccountCopies.scrub(bytes, locked, known), private = true)
        return copy
    }

    /** The PIN-protected accounts for which all kept copies were last found clean; null before the first check. */
    private var copiesCleanFor: Set<AccountIdentity>? = null
    private var copiesCheckedAtStart = false

    private fun damagedCopies(): List<Path> {
        if (!Files.isDirectory(dir)) return emptyList()
        return Files.newDirectoryStream(dir, "accounts.damaged-*.json").use { copies -> copies.filter { Files.isRegularFile(it) } }
    }

    /**
     * Removes plain tokens of [locked] accounts (and of accounts a copy itself shows with a PIN)
     * from every kept copy; [known] are plain tokens those accounts had. Only copies that change
     * are written. With [strict], a copy that cannot be read or cleaned throws; otherwise it is
     * tried again with the next save.
     */
    private fun cleanCopies(locked: Set<AccountIdentity>, known: Set<String>, strict: Boolean) {
        var complete = true
        fun failed(e: Throwable) {
            if (strict) throw e
            complete = false
        }
        val copies = ArrayList<Pair<Path, ByteArray>>()
        val paths = runCatchingCancellable { damagedCopies() }.getOrElse { failed(it); emptyList() }
        for (path in paths) {
            runCatchingCancellable { Files.readAllBytes(path) }.onSuccess { copies += path to it }.onFailure(::failed)
        }
        // A copy may hold an older token of a locked account; other copies lose that one too.
        val tokens = known + copies.flatMap { (_, bytes) -> AccountCopies.tokensOf(bytes, locked) }
        for ((path, bytes) in copies) {
            val clean = AccountCopies.scrub(bytes, locked, tokens)
            if (!clean.contentEquals(bytes)) runCatchingCancellable { write(path, clean, private = true) }.onFailure(::failed)
        }
        if (complete) copiesCleanFor = locked
    }

    // An unreadable or damaged file counts as no saved accounts (only its usable entries count);
    // its content is kept and reported, never used to sign in.
    @Synchronized
    override fun loadAccounts(): StoredAccounts {
        val file = runCatchingCancellable { readAccountsFile() }.getOrElse {
            accountsProblem = accountsFile.toString()
            null
        }
        val accounts = file?.accounts ?: StoredAccounts()
        val bytes = file?.bytes
        val locked = AccountIdentity.lockedIn(accounts)
        val known by lazy { bytes?.let { AccountCopies.tokensOf(it, locked) }.orEmpty() }
        if (file != null && file.damaged && bytes != null) {
            accountsProblem = (runCatchingCancellable { keepDamagedCopy(bytes, locked, known) }.getOrNull() ?: accountsFile).toString()
        }
        // Copies kept earlier, also by versions that did not clean them, are checked once per start.
        if (!copiesCheckedAtStart) {
            copiesCheckedAtStart = true
            runCatchingCancellable { cleanCopies(locked, known, strict = false) }
        }
        return accounts
    }

    @Synchronized
    override fun saveAccounts(accounts: StoredAccounts) {
        // Throws, and so writes nothing, if the current file cannot be read or its damaged
        // content cannot be kept first.
        val current = readAccountsFile()
        val bytes = current.bytes
        val locked = AccountIdentity.lockedIn(accounts)
        // The plain token an account had before it gets its PIN now, from the file it is saved in.
        val known = bytes?.let { AccountCopies.tokensOf(it, locked) }.orEmpty()
        if (current.damaged && bytes != null) accountsProblem = keepDamagedCopy(bytes, locked, known).toString()
        if (known.isNotEmpty() || copiesCleanFor?.containsAll(locked) != true) {
            // An account that gets its PIN with this save keeps its plain token rather than
            // leaving a plain copy behind: then a copy that cannot be cleaned stops the save.
            val newlyLocked = !AccountIdentity.lockedIn(current.accounts).containsAll(locked)
            cleanCopies(locked, known, strict = newlyLocked)
        }
        write(accountsFile, json.encodeToString(StoredAccounts.serializer(), accounts), private = true)
    }

    @Synchronized
    override fun accountsProblem(): String? = accountsProblem

    /** Settings with a device id; creates and saves them on the first start. */
    @Synchronized
    fun loadOrCreateSettings(): AppSettings =
        loadSettings() ?: AppSettings(
            deviceId = UUID.randomUUID().toString(),
            languageSetupPending = listOf(settingsFile, accountsFile, tokenFile).none { Files.exists(it) },
        ).also { saveSettings(it) }

    private fun read(file: Path): String? = if (Files.isRegularFile(file)) Files.readString(file) else null

    private fun write(file: Path, content: String, private: Boolean) = write(file, content.encodeToByteArray(), private)

    private fun write(file: Path, content: ByteArray, private: Boolean) {
        ensureDir()
        val tmp = Files.createTempFile(dir, file.fileName.toString(), ".tmp")
        try {
            if (private) restrictToOwner(tmp)
            Files.write(tmp, content)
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
