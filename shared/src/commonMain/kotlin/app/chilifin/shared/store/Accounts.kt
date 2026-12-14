package app.chilifin.shared.store

import app.chilifin.shared.runCatchingCancellable
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.serializer.toUUID

/** Identifies an account on this device: the same user on another server is another account. */
fun accountKey(serverId: String, userId: String) = "$serverId:$userId"

/**
 * A token encrypted with a local PIN (PBKDF2-SHA256 and AES-256-GCM, like the web client).
 * All byte values are Base64. The account key is bound to the cipher as associated data, so a
 * lock copied to another account does not open.
 */
@Serializable
data class PinLock(
    val salt: String,
    val iv: String,
    val cipher: String,
    val iterations: Int,
)

/**
 * A saved sign-in. Exactly one of [token] (plain) and [lock] (PIN-protected) is set; with a
 * lock no plain token is stored. [deviceId] is this account's own device id on the server, so
 * signing in with another account never replaces this one's server session. Every new sign-in
 * gets a new device id, so it also tells two sign-ins of the same account apart.
 */
@Serializable
data class StoredAccount(
    val server: StoredServer,
    val user: StoredUser,
    val deviceId: String,
    val token: String? = null,
    val lock: PinLock? = null,
) {
    val key: String get() = accountKey(server.id, user.id)

    /**
     * Whether this entry may be used at all: a user id the session can read, a server address, a
     * device id and exactly one of a plain token and a PIN lock. An entry with both is never
     * opened, neither with nor without the PIN.
     */
    val isUsable: Boolean
        get() = server.id.isNotBlank() && server.address.isNotBlank() && deviceId.isNotBlank() &&
            runCatchingCancellable { user.id.toUUID() }.isSuccess &&
            when {
                token != null -> lock == null && token.isNotBlank()
                lock != null -> lock.salt.isNotBlank() && lock.iv.isNotBlank() && lock.cipher.isNotBlank() && lock.iterations > 0
                else -> false
            }
}

/**
 * All saved accounts and the one that is signed in ([active] is null on the account picker).
 *
 * [legacyTakenOver] is set once the sign-in of a version before saved accounts (settings.json
 * plus session.json) has been taken over, or once there was nothing to take over; it is never
 * taken over a second time. [legacyAccount] is the account the old plain token belongs to; while
 * that token file still exists, that account is not signed out or protected with a PIN.
 */
@Serializable
data class StoredAccounts(
    val accounts: List<StoredAccount> = emptyList(),
    val active: String? = null,
    val legacyTakenOver: Boolean = false,
    val legacyAccount: String? = null,
) {
    fun find(key: String?): StoredAccount? = accounts.firstOrNull { it.key == key }

    /** Adds [account] or replaces the saved one with the same key, keeping the list order. */
    fun upsert(account: StoredAccount): StoredAccounts =
        if (accounts.any { it.key == account.key }) {
            copy(accounts = accounts.map { if (it.key == account.key) account else it })
        } else {
            copy(accounts = accounts + account)
        }

    fun remove(key: String): StoredAccounts =
        copy(accounts = accounts.filterNot { it.key == key }, active = active.takeIf { it != key })

    /**
     * Only the entries that may be used ([StoredAccount.isUsable]), each key once (the first one
     * wins), and [active] only if it names one of them.
     */
    fun usable(): StoredAccounts {
        val kept = accounts.filter { it.isUsable }.distinctBy { it.key }
        return copy(accounts = kept, active = active.takeIf { a -> kept.any { it.key == a } })
    }
}
