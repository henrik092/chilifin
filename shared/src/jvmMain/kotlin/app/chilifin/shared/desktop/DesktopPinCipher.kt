package app.chilifin.shared.desktop

import app.chilifin.shared.auth.PinCipher
import app.chilifin.shared.store.PinLock
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The local PIN of the PC app, with the same parameters as the web client: PBKDF2-HMAC-SHA256
 * with a random 16-byte salt, AES-256-GCM with a random 12-byte IV and the account key as
 * associated data. [iterations] is stored with each lock; tests pass a small value.
 */
class DesktopPinCipher(private val iterations: Int = DEFAULT_ITERATIONS) : PinCipher {
    private val random = SecureRandom()

    override fun lock(token: String, pin: String, accountKey: String): PinLock {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, pin, salt, iv, iterations, accountKey)
        val encrypted = cipher.doFinal(token.encodeToByteArray())
        return PinLock(encode(salt), encode(iv), encode(encrypted), iterations)
    }

    override fun unlock(lock: PinLock, pin: String, accountKey: String): String? {
        require(lock.iterations in 1..MAX_ITERATIONS) { "damaged PIN lock" }
        val cipher = cipher(Cipher.DECRYPT_MODE, pin, decode(lock.salt), decode(lock.iv), lock.iterations, accountKey)
        return try {
            cipher.doFinal(decode(lock.cipher)).decodeToString()
        } catch (e: AEADBadTagException) {
            // Wrong PIN (or a lock that belongs to another account).
            null
        }
    }

    private fun cipher(mode: Int, pin: String, salt: ByteArray, iv: ByteArray, rounds: Int, accountKey: String): Cipher {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, rounds, 256)
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                updateAAD(accountKey.encodeToByteArray())
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String) = Base64.getDecoder().decode(text)

    companion object {
        /** OWASP's 2023 recommendation for PBKDF2-HMAC-SHA256; the web client uses the same. */
        const val DEFAULT_ITERATIONS = 600_000
        private const val MAX_ITERATIONS = 10_000_000
    }
}
