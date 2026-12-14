package app.chilifin.shared.desktop

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.StoredAccounts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * An account as kept account data names it. Ids are compared the way Jellyfin writes them (with or
 * without dashes, any case); a null [serverId] stands for any server.
 */
internal class AccountIdentity private constructor(val serverId: String?, val userId: String) {
    override fun equals(other: Any?) = other is AccountIdentity && other.serverId == serverId && other.userId == userId
    override fun hashCode() = 31 * (serverId?.hashCode() ?: 0) + userId.hashCode()

    /** Whether an entry with these ids may be this account; a missing id on either side may be anything. */
    fun mayBe(serverId: String?, userId: String?): Boolean =
        (userId == null || norm(userId) == this.userId) &&
            (serverId == null || this.serverId == null || norm(serverId) == this.serverId)

    /** Whether an entry that names both ids is this account. */
    fun isExactly(serverId: String, userId: String): Boolean =
        this.serverId != null && norm(serverId) == this.serverId && norm(userId) == this.userId

    /** How the user id can appear in text: with and without dashes. */
    val userIdForms: List<String>
        get() = if (userId.length == 32) {
            listOf(userId, "${userId.substring(0, 8)}-${userId.substring(8, 12)}-${userId.substring(12, 16)}-" +
                "${userId.substring(16, 20)}-${userId.substring(20)}")
        } else {
            listOf(userId)
        }

    companion object {
        fun of(serverId: String?, userId: String) = AccountIdentity(serverId?.let(::norm), norm(userId))

        /** The accounts of [accounts] that are saved with a PIN. */
        fun lockedIn(accounts: StoredAccounts): Set<AccountIdentity> =
            accounts.accounts.filter { it.lock != null }.mapTo(HashSet()) { of(it.server.id, it.user.id) }

        private fun norm(id: String) = id.trim().filterNot { it == '-' }.lowercase()
    }
}

/**
 * Keeps plain tokens of PIN-protected accounts out of copies of damaged account data
 * (`accounts.damaged-<hash>.json`). Such a copy is never used to sign in, but whoever can read
 * it could use a plain token directly, around the PIN. Only token values are blanked (`""`);
 * servers, users, device ids, PIN locks and the entries of other accounts stay as they were.
 *
 * A token is blanked when its entry carries a PIN lock (in the same copy), when the entry may be a
 * locked account (a missing server or user id counts as a possible match), or when it is a known
 * plain token of a locked account. In a truncated copy, complete entries for
 * unrelated accounts still keep their tokens. Values that cannot be attributed are blanked
 * when the copy contains evidence of a protected account.
 */
internal object AccountCopies {
    private val json = Json { prettyPrint = true }
    private val tokenKey = Regex(""""token"\s*:\s*"""")
    private val lockKey = Regex(""""lock"\s*:\s*\{""")

    /** Plain tokens that [bytes] holds for [locked] accounts, from entries that name the account completely. */
    fun tokensOf(bytes: ByteArray, locked: Set<AccountIdentity>): Set<String> {
        if (locked.isEmpty()) return emptySet()
        val root = parse(bytes) ?: return emptySet()
        val found = HashSet<String>()
        objects(root) { entry ->
            val token = entry.token() ?: return@objects
            val server = entry.id("server") ?: return@objects
            val user = entry.id("user") ?: return@objects
            if (locked.any { it.isExactly(server, user) }) found += token
        }
        return found
    }

    /** [bytes] without plain tokens of [locked] accounts and without the [known] tokens; unchanged bytes if nothing had to go. */
    fun scrub(bytes: ByteArray, locked: Set<AccountIdentity>, known: Set<String>): ByteArray {
        val root = parse(bytes) ?: return scrubText(bytes, locked, known)
        val all = locked + lockedIn(root)
        val doomed = doomedTokens(root, all) + known.filter { it.isNotEmpty() }
        if (doomed.isEmpty()) return bytes
        // Replace the values in place, so the rest of the copy keeps its exact bytes.
        var text = latin1(bytes)
        for (token in doomed) text = text.replace(quoted(token), "\"\"")
        val result = text.toByteArray(Charsets.ISO_8859_1)
        val check = parse(result)
        if (check != null && doomedTokens(check, all).isEmpty() && !containsAny(check, doomed)) return result
        // A token written differently (e.g. with escapes): write the cleaned tree instead.
        return json.encodeToString(JsonElement.serializer(), clean(root, all, doomed)).encodeToByteArray()
    }

    private fun scrubText(bytes: ByteArray, locked: Set<AccountIdentity>, known: Set<String>): ByteArray {
        val text = latin1(bytes)
        val concerned = lockKey.containsMatchIn(text) ||
            known.any { it.isNotEmpty() && text.contains(quoted(it)) } ||
            locked.any { id -> id.userIdForms.any { text.contains(it, ignoreCase = true) } }
        if (!concerned) return bytes
        var out = blankTokenValues(text, locked, known)
        for (token in known) if (token.isNotEmpty()) out = out.replace(quoted(token), "\"\"")
        return if (out == text) bytes else out.toByteArray(Charsets.ISO_8859_1)
    }

    /** Locate complete account objects even when the surrounding list was cut off. */
    private fun otherTokens(text: String, locked: Set<AccountIdentity>, known: Set<String>): Set<Int> {
        val starts = ArrayDeque<Int>()
        val keep = mutableSetOf<Int>()
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"' -> {
                    i++
                    while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
                }
                '{' -> starts.addLast(i)
                '}' -> {
                    val start = starts.removeLastOrNull()
                    if (start != null) {
                        val raw = text.substring(start, i + 1)
                        val match = tokenKey.findAll(raw).singleOrNull()
                        if (match != null) {
                            val entry = parse(raw.toByteArray(Charsets.ISO_8859_1)) as? JsonObject
                            if (entry != null && entry.id("user") != null && entry.token() != null &&
                                entry.token() !in known && !isDoomed(entry, locked)
                            ) keep += start + match.range.first
                        }
                    }
                }
            }
            i++
        }
        return keep
    }

    private fun blankTokenValues(text: String, locked: Set<AccountIdentity>, known: Set<String>): String {
        val keep = otherTokens(text, locked, known)
        val out = StringBuilder(text.length)
        var copied = 0
        for (match in tokenKey.findAll(text)) {
            if (match.range.first < copied || match.range.first in keep) continue
            val start = match.range.last + 1
            var end = start
            while (end < text.length && text[end] != '"') end += if (text[end] == '\\') 2 else 1
            end = minOf(end, text.length)
            out.append(text, copied, start)
            copied = end
        }
        out.append(text, copied, text.length)
        return out.toString()
    }

    /** Non-empty token values of entries that carry a lock or may be one of [locked]. */
    private fun doomedTokens(root: JsonElement, locked: Set<AccountIdentity>): Set<String> {
        val doomed = HashSet<String>()
        objects(root) { entry ->
            val token = entry.token() ?: return@objects
            if (isDoomed(entry, locked)) doomed += token
        }
        return doomed
    }

    private fun isDoomed(entry: JsonObject, locked: Set<AccountIdentity>): Boolean {
        if (entry.hasLock()) return true
        val server = entry.id("server")
        val user = entry.id("user")
        return locked.any { it.mayBe(server, user) }
    }

    /** Accounts that carry a PIN lock in this copy (only entries with a readable user id). */
    private fun lockedIn(root: JsonElement): Set<AccountIdentity> {
        val locked = HashSet<AccountIdentity>()
        objects(root) { entry ->
            if (!entry.hasLock()) return@objects
            val user = entry.id("user") ?: return@objects
            locked += AccountIdentity.of(entry.id("server"), user)
        }
        return locked
    }

    private fun clean(element: JsonElement, locked: Set<AccountIdentity>, doomed: Set<String>): JsonElement = when (element) {
        is JsonObject -> {
            val blank = element.token() != null && isDoomed(element, locked)
            JsonObject(element.mapValues { (key, value) -> if (blank && key == "token") JsonPrimitive("") else clean(value, locked, doomed) })
        }
        is JsonArray -> JsonArray(element.map { clean(it, locked, doomed) })
        is JsonPrimitive -> if (element.isString && element.content in doomed) JsonPrimitive("") else element
    }

    private fun containsAny(element: JsonElement, values: Set<String>): Boolean = when (element) {
        is JsonObject -> element.values.any { containsAny(it, values) }
        is JsonArray -> element.any { containsAny(it, values) }
        is JsonPrimitive -> element.isString && element.content in values
    }

    private fun objects(element: JsonElement, visit: (JsonObject) -> Unit) {
        when (element) {
            is JsonObject -> {
                visit(element)
                element.values.forEach { objects(it, visit) }
            }
            is JsonArray -> element.forEach { objects(it, visit) }
            is JsonPrimitive -> Unit
        }
    }

    private fun JsonObject.hasLock() = this["lock"].let { it != null && it != JsonNull }

    private fun JsonObject.token(): String? = (this["token"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

    private fun JsonObject.id(field: String): String? =
        ((this[field] as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun parse(bytes: ByteArray): JsonElement? =
        runCatchingCancellable { Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) }.getOrNull()

    /** Byte for byte as text, so a replacement keeps every other byte, also invalid UTF-8. */
    private fun latin1(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    /** How [token] appears as a JSON string in the bytes of a copy, read as [latin1]. */
    private fun quoted(token: String) = latin1(JsonPrimitive(token).toString().encodeToByteArray())
}
