package app.chilifin.shared.auth

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.PinLock
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredAccount
import app.chilifin.shared.store.StoredAccounts
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import app.chilifin.shared.store.accountKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticateWithQuickConnect
import org.jellyfin.sdk.api.client.extensions.quickConnectApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.AuthenticationResult
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.serializer.toUUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.jvm.Synchronized
import kotlin.random.Random

/** A server that answered, before anyone has signed in. */
data class ServerInfo(
    val id: String,
    val name: String,
    val address: String,
    val version: String?,
)

/**
 * A signed-in user on a server; [api] carries the access token and the account's device id.
 * [deviceId] is the device id of this sign-in; a new sign-in of the same account gets another one.
 */
class Session(
    val server: StoredServer,
    val user: StoredUser,
    val api: ApiClient,
    val deviceId: String = api.deviceInfo.id,
) {
    val userId: UUID = user.id.toUUID()

    // Read-only Jellyfin defaults. They stay with this session and never enter the ChiliFin profile.
    private val languages = MutableStateFlow(ProfileLanguages())
    val profileLanguages: ProfileLanguages get() = languages.value

    internal fun rememberLanguages(dto: UserDto) {
        if (dto.id != userId) return
        val config = dto.configuration ?: return
        languages.value = ProfileLanguages(
            config.audioLanguagePreference, config.subtitleLanguagePreference,
            smartSubtitles = config.subtitleMode == SubtitlePlaybackMode.SMART,
        )
    }

    /** Fetch permissions and track defaults together, including after a saved sign-in. */
    suspend fun currentUser(): UserDto = api.userApi.getCurrentUser().content.also(::rememberLanguages)

    /** The saved account this session belongs to ([accountKey]). */
    val key: String get() = accountKey(server.id, user.id)
}

/** A saved account as the account picker shows it. The token never leaves the session manager. */
data class SavedAccount(
    val key: String,
    val server: StoredServer,
    val user: StoredUser,
    /** Opens only with the local PIN. */
    val locked: Boolean,
)

/**
 * The code to show while waiting for Quick Connect, the secret to poll with and the device id the
 * request was made with (the server creates the session for that device).
 */
data class QuickConnectCode(val code: String, val secret: String, val deviceId: String)

sealed class SignInError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No answer at the address, or not a Jellyfin server. Worth trying again. */
    class Unreachable(cause: Throwable? = null) : SignInError("Server unreachable", cause)
    class WrongCredentials : SignInError("Wrong username or password")
    class QuickConnectDisabled : SignInError("Quick Connect is disabled on this server")
    class QuickConnectCodeInvalid : SignInError("Unknown or expired Quick Connect code")
    class WrongPin : SignInError("Wrong PIN")

    /** The account was removed, signed out or changed while this action was running. */
    class AccountChanged : SignInError("The account changed in the meantime")

    /**
     * The account is saved on this device with a PIN. A new sign-in would replace it with a plain
     * token, so it is refused and not saved: open the account with its PIN or remove it first.
     */
    class AccountLocked : SignInError("This account is saved with a PIN on this device")

    /** Another server than the selected one answered at the address (e.g. replaced behind it). */
    class ServerChanged : SignInError("Another server answered at this address")

    /** Saving on this device failed. Nothing was changed, also not on the server. */
    class StorageFailed(cause: Throwable? = null) : SignInError("Could not save on this device", cause)
    class Other(cause: Throwable) : SignInError(cause.message ?: cause.toString(), cause)
}

/**
 * Connects to servers, signs in (password or Quick Connect), keeps several saved accounts, switches
 * between them, restores the active one at start and signs out. One active account at a time.
 *
 * Every sign-in gets its own device id, so the server keeps one session per account and signing in
 * with one account never ends another one's session. A sign-in from a version before saved
 * accounts is taken over once at [restore] with the installation's device id, so it stays valid;
 * a mark in the saved accounts makes sure it is never taken over a second time.
 *
 * Changes to the accounts are serialized; network calls and PIN key derivation run outside that
 * lock, and their result is only applied if nothing newer happened in the meantime. A change that
 * cannot be saved throws [SignInError.StorageFailed] and changes nothing, not even on screen.
 * [jellyfin] comes from the platform (it needs an Android context on Android). Its device info
 * supplies the device name; the device id is replaced by the account's own.
 */
class SessionManager(
    private val jellyfin: Jellyfin,
    private val store: SettingsStore,
    private val pins: PinCipher? = null,
    private val newDeviceId: () -> String = ::randomDeviceId,
) {
    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _accounts = MutableStateFlow<List<SavedAccount>>(emptyList())

    /** Saved accounts in the order they were added. */
    val accounts: StateFlow<List<SavedAccount>> = _accounts.asStateFlow()

    /** Whether a local PIN can be set on this platform. */
    val pinSupported: Boolean get() = pins != null

    /** Where damaged saved-account data was kept (never used to sign in), or null. */
    val accountsProblem: String? get() = runCatchingCancellable { store.accountsProblem() }.getOrNull()

    val settings: AppSettings
        get() = store.loadSettings() ?: error("settings are created by the platform before the session manager")

    /**
     * The takeover of an older version's sign-in while it is not saved yet: applied to every state
     * read until a save succeeds, so the account works from memory and is saved with the next change.
     */
    private var pendingTakeover: ((StoredAccounts) -> StoredAccounts)? = null

    // Sign-in attempts are numbered when they start. An attempt up to [staleUpTo] no longer changes
    // anything: the session changed after it started (another sign-in, account opened or left).
    private var attempts = 0L
    private var staleUpTo = 0L
    private val quickConnectAttempts = HashMap<String, Long>()

    // Only the PIN change started last is saved.
    private var pinChanges = 0L

    /**
     * Restores the active account from the store without asking the server. A PIN-protected
     * account is not restored; the account picker asks for its PIN. Damaged account data is never
     * used; then nothing is taken over either.
     */
    @Synchronized
    fun restore(): Session? {
        val disk = runCatchingCancellable { load() }.getOrDefault(StoredAccounts())
        val state = if (accountsProblem == null) takeOverSingleSignIn(disk) else disk
        publish(state)
        val account = state.find(state.active)
        val token = account?.token
        val session = if (account != null && token != null) authenticatedSession(account, token) else null
        staleUpTo = attempts
        _session.value = session
        return session
    }

    /**
     * Moves the sign-in of a version before saved accounts (user in settings.json, token in its
     * own file) into the saved accounts, once. The account keeps the installation's device id,
     * which its token belongs to. It is only added to an empty list: saved accounts already exist
     * only after a takeover. The old token is deleted only after the takeover is saved; if saving
     * fails, the account is used from memory and saved with the next change.
     */
    private fun takeOverSingleSignIn(disk: StoredAccounts): StoredAccounts {
        if (disk.legacyTakenOver) {
            cleanUpSingleSignIn()
            return disk
        }
        val token = runCatchingCancellable { store.loadToken() }.getOrNull()
        if (token == null) {
            // Nothing to take over; the next save records that.
            pendingTakeover = { it.copy(legacyTakenOver = true) }
            return pendingTakeover!!(disk)
        }
        val settings = runCatchingCancellable { store.loadSettings() }.getOrNull()
        val server = settings?.server
        val user = settings?.user
        val account = if (settings != null && server != null && user != null) {
            StoredAccount(server, user, deviceId = settings.deviceId, token = token).takeIf { it.isUsable }
        } else {
            null
        }
        val takeover: (StoredAccounts) -> StoredAccounts = { state ->
            val marked = state.copy(legacyTakenOver = true, legacyAccount = account?.key ?: state.legacyAccount)
            if (account == null || state.accounts.isNotEmpty()) marked else marked.upsert(account).copy(active = account.key)
        }
        pendingTakeover = takeover
        val migrated = takeover(disk)
        runCatchingCancellable { persist(migrated) }
        return migrated
    }

    /**
     * Deletes the plain token of a version before saved accounts once it was taken over, and the
     * user it belonged to. True when no such token is left.
     */
    private fun cleanUpSingleSignIn(): Boolean {
        val left = runCatchingCancellable {
            if (store.loadToken() != null) store.saveToken(null)
            store.loadToken() != null
        }.getOrDefault(true)
        runCatchingCancellable { if (store.loadSettings()?.user != null) store.updateSettings { it.copy(user = null) } }
        return !left
    }

    /**
     * Before [key] is signed out, removed or protected with a PIN, the plain token of an older
     * version that belongs to it must be gone; otherwise that would only look done.
     */
    private fun settleSingleSignIn(state: StoredAccounts, key: String) {
        if (state.legacyAccount != key) return
        if (pendingTakeover != null) persist(state)
        if (!cleanUpSingleSignIn()) throw SignInError.StorageFailed()
    }

    /**
     * Servers in the local network that answer Jellyfin's UDP broadcast (port 7359), as they
     * come in (the same server can answer more than once). Ends after the SDK's timeout (about 3 s per round).
     */
    fun discoverLocal(): Flow<ServerInfo> =
        jellyfin.discovery.discoverLocalServers()
            .map { ServerInfo(id = it.id, name = it.name.ifBlank { it.address }, address = it.address, version = null) }

    /**
     * Finds the server behind what the user typed ("192.168.1.5", "jellyfin.local:8096",
     * "https://media.example.org"). Uses the SDK's address candidates and picks the best one that
     * answers.
     */
    suspend fun connect(input: String): ServerInfo {
        val candidates = jellyfin.discovery.getAddressCandidates(input.trim())
        if (candidates.isEmpty()) throw SignInError.Unreachable()
        val best = jellyfin.discovery
            .getRecommendedServers(candidates, RecommendedServerInfoScore.OK)
            .filter { it.systemInfo.isSuccess }
            .maxByOrNull { it.score.ordinal * -1_000_000L - it.responseTime }
            ?: throw SignInError.Unreachable()
        val info = best.systemInfo.getOrThrow()
        store.updateSettings { it.copy(lastAddress = input.trim()) }
        return ServerInfo(
            id = info.id ?: best.address,
            name = info.serverName ?: best.address,
            address = best.address,
            version = info.version,
        )
    }

    suspend fun signIn(server: ServerInfo, username: String, password: String): Session {
        val attempt = beginAttempt()
        // Always a new device id: a saved account cannot be recognized by its name (names can
        // change), and reusing a PIN-protected account's device id would end its server session.
        // Signing in again as a saved account ends the old session after the new one is saved.
        val deviceId = newDeviceId()
        val api = createApi(server.address, null, deviceId)
        val result = try {
            api.userApi.authenticateUserByName(username, password).content
        } catch (e: InvalidStatusException) {
            throw if (e.status == 401 || e.status == 403) SignInError.WrongCredentials() else SignInError.Other(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.Unreachable(e)
        }
        return complete(server, result, deviceId, attempt)
    }

    suspend fun startQuickConnect(server: ServerInfo): QuickConnectCode {
        val attempt = beginAttempt()
        val deviceId = newDeviceId()
        val api = createApi(server.address, null, deviceId)
        val enabled = runCatchingCancellable { api.quickConnectApi.getQuickConnectEnabled().content }.getOrDefault(false)
        if (!enabled) throw SignInError.QuickConnectDisabled()
        val r = try {
            api.quickConnectApi.initiateQuickConnect().content
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.Other(e)
        }
        rememberQuickConnect(r.secret, attempt)
        return QuickConnectCode(r.code, r.secret, deviceId)
    }

    /**
     * null while the code has not been confirmed yet. [SignInError.Unreachable] is worth polling
     * again; every other error is final (expired code, Quick Connect off, not saved, outdated).
     */
    suspend fun pollQuickConnect(server: ServerInfo, code: QuickConnectCode): Session? {
        val attempt = quickConnectAttempt(code.secret) ?: throw SignInError.AccountChanged()
        val api = createApi(server.address, null, code.deviceId)
        val state = quickConnectCall(code) { api.quickConnectApi.getQuickConnectState(code.secret).content }
        if (!state.authenticated) return null
        val result = quickConnectCall(code) { api.userApi.authenticateWithQuickConnect(code.secret).content }
        forgetQuickConnect(code.secret)
        return complete(server, result, code.deviceId, attempt)
    }

    private suspend fun <T> quickConnectCall(code: QuickConnectCode, call: suspend () -> T): T = try {
        call()
    } catch (e: InvalidStatusException) {
        if (e.status !in 400..499) throw SignInError.Unreachable(e)
        forgetQuickConnect(code.secret)
        throw if (e.status == 401 || e.status == 403) SignInError.QuickConnectDisabled() else SignInError.QuickConnectCodeInvalid()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw SignInError.Unreachable(e)
    }

    @Synchronized
    private fun beginAttempt(): Long = ++attempts

    @Synchronized
    private fun rememberQuickConnect(secret: String, attempt: Long) {
        quickConnectAttempts[secret] = attempt
    }

    @Synchronized
    private fun quickConnectAttempt(secret: String): Long? = quickConnectAttempts[secret]

    @Synchronized
    private fun forgetQuickConnect(secret: String) {
        quickConnectAttempts.remove(secret)
    }

    /**
     * Saves a sign-in the server confirmed. If it is not saved, the server session it created is
     * ended again; if it replaced a saved sign-in of the same account, that one's session is ended.
     */
    private suspend fun complete(server: ServerInfo, result: AuthenticationResult, deviceId: String, attempt: Long): Session {
        val signedIn = try {
            finishSignIn(server, result, deviceId, attempt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result.accessToken?.let { endServerSession(server.address, it, deviceId) }
            throw e
        }
        signedIn.replaced?.let { old -> old.token?.let { endServerSession(old.server.address, it, old.deviceId) } }
        return signedIn.session
    }

    private class SignedIn(val session: Session, val replaced: StoredAccount?)

    /**
     * Saves the new sign-in (replacing a saved plain one of the same user) and makes it active.
     * Refused without saving: a result of an outdated attempt, a sign-in from another server than
     * the selected one, and a sign-in of an account that is saved with a PIN.
     */
    @Synchronized
    private fun finishSignIn(server: ServerInfo, result: AuthenticationResult, deviceId: String, attempt: Long): SignedIn {
        if (attempt <= staleUpTo) throw SignInError.AccountChanged()
        if (!sameServerId(result.serverId, server.id)) throw SignInError.ServerChanged()
        val token = result.accessToken ?: throw SignInError.Other(IllegalStateException("no access token"))
        val userDto = result.user ?: throw SignInError.Other(IllegalStateException("no user"))
        val account = StoredAccount(
            server = StoredServer(server.id, server.name, server.address),
            user = StoredUser(userDto.id.toString(), userDto.name.orEmpty()),
            deviceId = deviceId,
            token = token,
        )
        if (!account.isUsable) throw SignInError.Other(IllegalStateException("incomplete sign-in"))
        val state = current()
        val previous = state.find(account.key)
        if (previous?.lock != null) throw SignInError.AccountLocked()
        val next = state.upsert(account).copy(active = account.key)
        persist(next)
        staleUpTo = maxOf(staleUpTo, attempt)
        // Only the start of the next sign-in; the sign-in itself is saved above. The user of an
        // older version is cleared with it, so its token can never be taken over for this server.
        runCatchingCancellable { store.updateSettings { it.copy(server = account.server, user = null) } }
        val session = activate(next, account, token)
        session.rememberLanguages(userDto)
        return SignedIn(session, previous?.takeIf { it.deviceId != deviceId })
    }

    /** Makes a saved account with a plain token active. Throws [SignInError.AccountChanged] if it is gone or locked. */
    @Synchronized
    fun switchTo(key: String): Session {
        val state = current()
        val account = state.find(key) ?: throw SignInError.AccountChanged()
        val token = account.token ?: throw SignInError.AccountChanged()
        val next = state.copy(active = key)
        persist(next)
        staleUpTo = attempts
        return activate(next, account, token)
    }

    /**
     * Opens a PIN-protected account (an unprotected one opens without the PIN). Like a sign-in it
     * is an attempt: if the session changed while the PIN was checked (another sign-in, account
     * opened or left), that change stays and this throws [SignInError.AccountChanged].
     */
    suspend fun unlock(key: String, pin: String): Session {
        val attempt = beginAttempt()
        val account = savedAccount(key) ?: throw SignInError.AccountChanged()
        val lock = account.lock ?: return switchTo(key)
        val cipher = pins ?: throw SignInError.AccountChanged()
        // Key derivation takes a moment on purpose; it must not block the UI thread.
        val token = withContext(Dispatchers.Default) { cipher.unlock(lock, pin, key) } ?: throw SignInError.WrongPin()
        return commitUnlock(key, lock, token, attempt)
    }

    @Synchronized
    private fun savedAccount(key: String): StoredAccount? = current().find(key)

    @Synchronized
    private fun commitUnlock(key: String, lock: PinLock, token: String, attempt: Long): Session {
        if (attempt <= staleUpTo) throw SignInError.AccountChanged()
        val state = current()
        // The PIN was checked against this lock; a changed or removed account is not opened.
        val account = state.find(key)?.takeIf { it.lock == lock } ?: throw SignInError.AccountChanged()
        val next = state.copy(active = key)
        persist(next)
        staleUpTo = maxOf(staleUpTo, attempt)
        return activate(next, account, token)
    }

    /**
     * Back to the account picker without signing out: the account stays saved with its token or
     * PIN, and the next start also shows the picker.
     */
    @Synchronized
    fun leave() {
        val left = _session.value
        _session.value = null
        staleUpTo = attempts
        val state = runCatchingCancellable { current() }.getOrNull() ?: return
        // Another window may have opened another account in the meantime; that one stays active.
        val next = if (left == null || state.active == left.key) state.copy(active = null) else state
        // Not saving only means the next start opens this account again.
        if (next != state) runCatchingCancellable { persist(next) }
        publish(next)
    }

    /**
     * Removes the signed-in account from this device and then ends its session on the server
     * (best effort, at most 5 s, also when the caller is cancelled once the removal is saved).
     * Other saved accounts stay. If the removal cannot be saved, it throws
     * [SignInError.StorageFailed] and the account stays signed in; the server is not asked.
     */
    suspend fun signOut() {
        val s = _session.value ?: return
        closeSession(s)
        finishOnServer { s.api.sessionApi.reportSessionEnded() }
    }

    @Synchronized
    private fun closeSession(s: Session) {
        if (_session.value !== s) return
        val state = current()
        val saved = state.find(s.key)
        // Only this sign-in's entry: a newer sign-in of the same account (e.g. in another window) stays.
        val next = if (saved != null && saved.deviceId == s.deviceId) {
            settleSingleSignIn(state, s.key)
            state.remove(s.key).also { persist(it) }
        } else {
            state
        }
        _session.value = null
        staleUpTo = attempts
        publish(next)
    }

    /**
     * Removes a saved account from this device. With a plain token its server session is ended
     * too (best effort); a PIN-protected token cannot be read without the PIN, so its device
     * stays listed on the server until it is removed there. Throws [SignInError.StorageFailed]
     * and keeps the account if the removal cannot be saved.
     */
    suspend fun forget(key: String) {
        val removed = removeSaved(key) ?: return
        val token = removed.token ?: return
        endServerSession(removed.server.address, token, removed.deviceId)
    }

    @Synchronized
    private fun removeSaved(key: String): StoredAccount? {
        val state = current()
        val removed = state.find(key)
        if (removed == null) {
            publish(state)
            return null
        }
        settleSingleSignIn(state, key)
        val next = state.remove(key)
        persist(next)
        if (_session.value?.key == key) {
            _session.value = null
            staleUpTo = attempts
        }
        publish(next)
        return removed
    }

    /**
     * Protects the signed-in account's saved token with [pin] (4 to 12 digits), or removes the PIN
     * with null. With a PIN only the encrypted token is saved. A change started later, a sign-out
     * or another change of the saved account in the meantime wins ([SignInError.AccountChanged]).
     */
    suspend fun setPin(pin: String?) {
        val s = _session.value ?: throw SignInError.AccountChanged()
        val token = s.api.accessToken ?: throw SignInError.AccountChanged()
        val cipher = if (pin == null) {
            null
        } else {
            (pins ?: throw IllegalStateException("no PIN support on this platform")).also {
                require(isValidPin(pin)) { "a PIN has 4 to 12 digits" }
            }
        }
        val change = beginPinChange(s, protect = pin != null)
        val lock = if (pin == null || cipher == null) {
            null
        } else {
            withContext(Dispatchers.Default) { cipher.lock(token, pin, s.key) }
        }
        commitPin(s, token, lock, change)
    }

    private class PinChange(val number: Long, val before: StoredAccount)

    @Synchronized
    private fun beginPinChange(s: Session, protect: Boolean): PinChange {
        if (_session.value !== s) throw SignInError.AccountChanged()
        val number = ++pinChanges
        val state = current()
        if (state.find(s.key)?.deviceId != s.deviceId) throw SignInError.AccountChanged()
        // A PIN is only on once no plain copy of this token is left from an older version.
        if (protect) settleSingleSignIn(state, s.key)
        val before = current().find(s.key)?.takeIf { it.deviceId == s.deviceId } ?: throw SignInError.AccountChanged()
        return PinChange(number, before)
    }

    @Synchronized
    private fun commitPin(s: Session, token: String, lock: PinLock?, change: PinChange) {
        if (_session.value !== s || change.number != pinChanges) throw SignInError.AccountChanged()
        val state = current()
        val account = state.find(s.key)?.takeIf { it == change.before } ?: throw SignInError.AccountChanged()
        val next = state.upsert(account.copy(token = if (lock == null) token else null, lock = lock))
        persist(next)
        publish(next)
    }

    /**
     * Lets the device that shows [code] sign in as [session]'s user. Call it only on an explicit
     * action of that user. Fails if [session] is no longer the signed-in one.
     */
    suspend fun approveQuickConnect(session: Session, code: String) {
        val digits = code.filterNot { it.isWhitespace() }
        if (digits.length != 6 || !digits.all { it in '0'..'9' }) throw SignInError.QuickConnectCodeInvalid()
        if (_session.value !== session) throw SignInError.AccountChanged()
        // Not through the session's own client: the server answers 401 when Quick Connect is
        // disabled, and that must not sign the user out.
        val api = createApi(session.server.address, session.api.accessToken, session.api.deviceInfo.id)
        val approved = try {
            api.quickConnectApi.authorizeQuickConnect(code = digits, userId = session.userId).content
        } catch (e: InvalidStatusException) {
            throw when (e.status) {
                401 -> SignInError.QuickConnectDisabled()
                400, 404 -> SignInError.QuickConnectCodeInvalid()
                else -> SignInError.Other(e)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.Unreachable(e)
        }
        if (!approved) throw SignInError.QuickConnectCodeInvalid()
    }

    /** The stored server, to sign in again after a sign-out. */
    fun lastServer(): ServerInfo? = store.loadSettings()?.server?.let { ServerInfo(it.id, it.name, it.address, null) }

    /**
     * The server rejected [session]'s token (e.g. revoked in the dashboard): forget that sign-in.
     * A newer sign-in of the same account stays; if removing cannot be saved, the account stays
     * listed as it is saved.
     */
    @Synchronized
    private fun expire(session: Session) {
        // A late answer for an account that is no longer signed in changes nothing.
        if (_session.value !== session) return
        _session.value = null
        staleUpTo = attempts
        val state = runCatchingCancellable { current() }.getOrNull() ?: return
        val saved = state.find(session.key)
        if (saved == null || saved.deviceId != session.deviceId) {
            publish(state)
            return
        }
        runCatchingCancellable { settleSingleSignIn(state, session.key) }
        val next = state.remove(session.key)
        val removed = runCatchingCancellable { persist(next) }.isSuccess
        publish(if (removed) next else state)
    }

    /** The saved accounts that may be used, with a takeover that is not saved yet. */
    private fun current(): StoredAccounts {
        val disk = load()
        return pendingTakeover?.invoke(disk) ?: disk
    }

    private fun load(): StoredAccounts = try {
        store.loadAccounts().usable()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw SignInError.StorageFailed(e)
    }

    /** Saves [next]; a takeover in it is complete then, and the old token file goes. */
    private fun persist(next: StoredAccounts) {
        try {
            store.saveAccounts(next)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.StorageFailed(e)
        }
        pendingTakeover = null
        if (next.legacyTakenOver) cleanUpSingleSignIn()
    }

    private suspend fun endServerSession(address: String, token: String, deviceId: String) {
        finishOnServer { createApi(address, token, deviceId).sessionApi.reportSessionEnded() }
    }

    /**
     * The server side of a change that is already saved here (sign-out, removal, replaced
     * sign-in). The page that started it usually closes because of that change and cancels its
     * coroutine, so this part does not follow the caller's cancellation; it is limited to 5 s
     * instead and its errors are ignored.
     */
    private suspend fun finishOnServer(call: suspend () -> Unit) {
        withContext(NonCancellable) { runCatchingCancellable { withTimeoutOrNull(5_000) { call() } } }
    }

    private fun activate(state: StoredAccounts, account: StoredAccount, token: String): Session {
        val session = authenticatedSession(account, token)
        _session.value = session
        publish(state)
        return session
    }

    private fun publish(state: StoredAccounts) {
        _accounts.value = state.accounts.map { SavedAccount(it.key, it.server, it.user, locked = it.lock != null) }
    }

    private fun authenticatedSession(account: StoredAccount, token: String): Session {
        lateinit var session: Session
        val api = SessionApiClient(createApi(account.server.address, token, account.deviceId)) { expire(session) }
        session = Session(account.server, account.user, api, account.deviceId)
        return session
    }

    private fun createApi(address: String, token: String?, deviceId: String): ApiClient =
        jellyfin.createApi(
            baseUrl = address,
            accessToken = token,
            deviceInfo = DeviceInfo(id = deviceId, name = jellyfin.deviceInfo?.name ?: "ChiliFin"),
        )
}

/** Server ids as Jellyfin writes them (with or without dashes, any case); a missing one never matches. */
private fun sameServerId(answered: String?, selected: String): Boolean {
    fun norm(id: String) = id.filterNot { it == '-' }.lowercase()
    return answered != null && answered.isNotBlank() && norm(answered) == norm(selected)
}

/** A random id in UUID form; only has to be unique, not secret. */
private fun randomDeviceId(): String {
    val hex = CharArray(32) { "0123456789abcdef"[Random.nextInt(16)] }.concatToString()
    return listOf(hex.substring(0, 8), hex.substring(8, 12), hex.substring(12, 16), hex.substring(16, 20), hex.substring(20))
        .joinToString("-")
}
