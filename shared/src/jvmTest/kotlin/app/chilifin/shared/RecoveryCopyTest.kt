package app.chilifin.shared

import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.desktop.AccountCopies
import app.chilifin.shared.desktop.AccountIdentity
import app.chilifin.shared.desktop.DesktopPinCipher
import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.accountKey
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Copies of damaged account data (`accounts.damaged-*.json`) never keep the plain token of an
 * account that is saved with a PIN: not in copies from earlier versions, not in new copies and not
 * after a PIN is set. Other accounts and everything else in a copy stay. Synthetic data only.
 */
class RecoveryCopyTest {
    private val routes = mutableMapOf<String, Any>()
    private val jellyfin = createJellyfin {
        clientInfo = ClientInfo("chilifin", "test")
        deviceInfo = DeviceInfo("install-1", "ChiliFin on test")
        apiClientFactory = ApiClientFactory { baseUrl, token, _, _, _, _ -> FakeApiClient(baseUrl, token, routes) }
    }
    private val server = ServerInfo("server-1", "Test", "http://jellyfin.test:8096", "12.4.0")
    private val otherUser = "55555555-5555-5555-5555-555555555555"
    private val keyA = accountKey("server-1", Ids.USER)
    private val keyB = accountKey("server-1", otherUser)
    private val root: Path = Files.createTempDirectory("chilifin-recovery-copy-test")
    private val dir = root.resolve("chilifin").also { Files.createDirectories(it) }
    private val fastPins = DesktopPinCipher(iterations = 1_000)
    private var nextDevice = 0

    @AfterTest
    fun cleanUp() {
        root.toFile().walkTopDown().forEach { it.setReadable(true) }
        check(root.toFile().deleteRecursively()) { "Could not delete test directory: $root" }
    }

    private fun manager(store: SettingsStore) = SessionManager(jellyfin, store, fastPins) { "device-${++nextDevice}" }

    private fun store() = JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() }

    private suspend fun signInAs(m: SessionManager, name: String, id: String, token: String) {
        routes["POST /Users/AuthenticateByName"] =
            """{"User":{"Name":"$name","Id":"$id","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false},""" +
            """"AccessToken":"$token","ServerId":"server-1"}"""
        m.signIn(server, name, "pw")
    }

    private fun entry(user: String, device: String, token: String? = null, lock: String? = null, serverId: String = "server-1") =
        """{"server":{"id":"$serverId","name":"Test","address":"http://jellyfin.test:8096"},"user":{"id":"$user","name":"n"},""" +
            """"deviceId":"$device"""" + (token?.let { ""","token":"$it"""" } ?: "") + (lock?.let { ""","lock":$it""" } ?: "") + "}"

    private fun lockJson(token: String, key: String) = fastPins.lock(token, "1234", key).let {
        """{"salt":"${it.salt}","iv":"${it.iv}","cipher":"${it.cipher}","iterations":${it.iterations}}"""
    }

    private fun copy(name: String, content: String): Path = dir.resolve("accounts.damaged-$name.json").also { Files.writeString(it, content) }

    private fun copy(name: String, content: ByteArray): Path = dir.resolve("accounts.damaged-$name.json").also { Files.write(it, content) }

    private fun copies(): List<Path> = Files.list(dir).use { s -> s.filter { it.fileName.toString().startsWith("accounts.damaged-") }.sorted().toList() }

    /** Every file in the config folder that contains [text]. */
    private fun filesWith(text: String): List<String> = Files.list(dir).use { s ->
        s.filter { Files.isRegularFile(it) && String(Files.readAllBytes(it), Charsets.ISO_8859_1).contains(text) }
            .map { it.fileName.toString() }.toList()
    }

    @Test
    fun `setting a PIN removes the account's plain tokens from earlier copies and keeps the other accounts`() = runTest {
        // Kept by an earlier version: account A with an older and a newer sign-in, account B.
        val parsed = copy(
            "0000000000000001",
            """{"accounts":[{"server":5},${entry(Ids.USER, "device-old", "token-a-old")},${entry(otherUser, "device-b", "token-b")}],"legacyTakenOver":true}""",
        )
        // Truncated list: the two account entries themselves are complete.
        val brokenA = copy("0000000000000002", """{"accounts":[${entry(Ids.USER, "device-a", "token-a-cut")},${entry(otherUser, "device-b", "token-b2")}""")
        // Not JSON and only about B: stays untouched, byte for byte.
        val brokenBBytes = (entry(otherUser, "device-b", "token-b3") + ",").encodeToByteArray() + byteArrayOf(0xc3.toByte(), 0x28)
        val brokenB = copy("0000000000000003", brokenBBytes)

        val m = manager(store())
        m.restore()
        signInAs(m, "tester", Ids.USER, "token-a")
        signInAs(m, "other", otherUser, "token-b-now")
        m.switchTo(keyA)
        assertTrue(filesWith("\"token-a-old\"").isNotEmpty(), "nothing is cleaned while A has no PIN")

        m.setPin("4711")

        for (token in listOf("token-a", "token-a-old", "token-a-cut")) {
            assertEquals(emptyList(), filesWith("\"$token\""), "no plain copy of $token is left")
        }
        assertEquals(3, copies().size, "no copy was deleted or added")
        val kept = Files.readString(parsed)
        assertTrue(kept.contains("\"token-b\"") && kept.contains("device-old") && kept.contains("{\"server\":5}"), kept)
        assertTrue(Files.readString(brokenA).contains("token-b2"), "B remains recoverable even in a truncated list")
        assertTrue(Files.readString(brokenA).contains("device-b"))
        assertContentEquals(brokenBBytes, Files.readAllBytes(brokenB))
        if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
            for (copy in listOf(parsed, brokenA)) {
                assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(copy)))
            }
        }

        // Saving again changes no copy and brings no token back.
        val before = copies().map { Files.readAllBytes(it) }
        m.leave()
        manager(store()).restore()
        assertEquals(before.map { it.toList() }, copies().map { Files.readAllBytes(it).toList() })
        assertEquals("token-b-now", store().loadAccounts().find(keyB)?.token)
        assertNotNull(store().loadAccounts().find(keyA)?.lock)
    }

    @Test
    fun `copies from earlier versions are cleaned at the next start without touching the account file`() {
        val accounts = """{"accounts":[${entry(Ids.USER, "device-a", lock = lockJson("token-a", keyA))},""" +
            """${entry(otherUser, "device-b", "token-b")}],"active":null,"legacyTakenOver":true}"""
        Files.writeString(dir.resolve("accounts.json"), accounts)
        // Ids as Jellyfin may also write them: without dashes, other case.
        val old = copy("00000000000000aa", """{"accounts":[${entry(Ids.USER.replace("-", "").uppercase(), "device-x", "token-a-older")}]}""")
        // An entry whose user id is unreadable may be A: its token goes too.
        val unclear = copy("00000000000000bb", """{"accounts":[{"server":{"id":"server-1"},"user":{"id":7},"deviceId":"d","token":"token-unclear"}]}""")

        val m = manager(store())
        assertNull(m.restore())
        assertEquals(listOf(keyA, keyB), m.accounts.value.map { it.key })
        assertEquals(emptyList(), filesWith("token-a-older"))
        assertEquals(emptyList(), filesWith("token-unclear"))
        assertTrue(Files.readString(old).contains("device-x"))
        assertTrue(Files.readString(unclear).contains("\"token\":\"\""))
        assertEquals(accounts, Files.readString(dir.resolve("accounts.json")), "loading does not rewrite the account file")
    }

    @Test
    fun `a new copy of damaged data keeps PIN locks but never a plain token of a locked account`() = runTest {
        val lockA = lockJson("token-a", keyA)
        val content = """{"accounts":[${entry(Ids.USER, "device-a", lock = lockA)},${entry(Ids.USER, "device-dup", "token-a-dup")},""" +
            """${entry(otherUser, "device-b", "token-b", lock = lockJson("token-b", keyB))},""" +
            """${entry("66666666-6666-6666-6666-666666666666", "device-c", "token-c")},{"server":5}],"legacyTakenOver":true}"""
        Files.writeString(dir.resolve("accounts.json"), content)

        val m = manager(store())
        m.restore()
        val copy = Path.of(assertNotNull(m.accountsProblem))
        val kept = Files.readString(copy)
        assertFalse(kept.contains("token-a-dup"), "a duplicate of a locked account")
        assertFalse(kept.contains("\"token-b\""), "an entry with both a plain token and a PIN lock")
        assertTrue(kept.contains(lockA) && kept.contains("token-c") && kept.contains("device-dup"), kept)

        // Saving over the damaged file keeps that copy as it is and writes no other.
        signInAs(m, "third", "77777777-7777-7777-7777-777777777777", "token-d")
        assertEquals(listOf(copy), copies())
        assertEquals(kept, Files.readString(copy))
        assertEquals(emptyList(), filesWith("token-a-dup"))
    }

    @Test
    fun `a PIN is not set while a copy cannot be cleaned, other changes still work`() = runTest {
        val m = manager(store())
        m.restore()
        signInAs(m, "tester", Ids.USER, "token-a")
        val stuck = copy("00000000000000cc", """{"accounts":[${entry(Ids.USER, "device-old", "token-a-old")}]}""")
        if ("posix" !in dir.fileSystem.supportedFileAttributeViews()) return@runTest
        Files.setPosixFilePermissions(stuck, PosixFilePermissions.fromString("---------"))
        if (Files.isReadable(stuck)) return@runTest // running as root; the permission cannot block reading

        assertFailsWith<SignInError.StorageFailed> { m.setPin("4711") }
        assertEquals("token-a", store().loadAccounts().find(keyA)?.token, "the account stays as it was")
        assertFalse(m.accounts.value.single().locked)

        // A change that sets no PIN does not depend on the copy.
        signInAs(m, "other", otherUser, "token-b")
        assertEquals(listOf(keyA, keyB), store().loadAccounts().accounts.map { it.key })

        Files.setPosixFilePermissions(stuck, PosixFilePermissions.fromString("rw-------"))
        m.switchTo(keyA)
        m.setPin("4711")
        assertTrue(m.accounts.value.first { it.key == keyA }.locked)
        assertEquals(emptyList(), filesWith("token-a-old"))
        assertEquals(emptyList(), filesWith("\"token-a\""))
    }

    @Test
    fun `cleaning keeps every other byte, also of tokens written with escapes or cut off`() {
        val locked = setOf(AccountIdentity.of("server-1", Ids.USER))
        // Not JSON: invalid UTF-8 stays as it is, a token value cut off at the end goes.
        val head = (entry(Ids.USER, "device-a") + ",").encodeToByteArray() + byteArrayOf(0xff.toByte(), 0x00, 0x41)
        val cut = head + """,{"token" : "abc\"def""".encodeToByteArray()
        val cleaned = AccountCopies.scrub(cut, locked, emptySet())
        assertContentEquals(head + """,{"token" : """".encodeToByteArray(), cleaned)

        // A token written with escapes cannot be replaced in place; the cleaned JSON is written instead.
        val escaped = """{"accounts":[${entry(Ids.USER, "d", "to\\/ken")},${entry(otherUser, "e", "keep")}]}""".encodeToByteArray()
        val result = AccountCopies.scrub(escaped, locked, emptySet()).decodeToString()
        assertFalse(result.contains("to/ken") || result.contains("to\\/ken"), result)
        assertTrue(result.contains("\"keep\""), result)

        // Without a locked account and without locks in the copy, nothing changes.
        val plain = """{"accounts":[${entry(Ids.USER, "d", "token-x")}]}""".encodeToByteArray()
        assertSame(plain, AccountCopies.scrub(plain, emptySet(), emptySet()))
        // Another server's account with the same user id is another account.
        val elsewhere = """{"accounts":[${entry(Ids.USER, "d", "token-y", serverId = "server-2")}]}""".encodeToByteArray()
        assertSame(elsewhere, AccountCopies.scrub(elsewhere, locked, emptySet()))
    }
}
