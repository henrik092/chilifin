package app.chilifin.shared.auth

import app.chilifin.shared.store.PinLock

/**
 * Encrypts an access token with a local PIN. The platform supplies it (the PC app:
 * DesktopPinCipher); without one, the session manager offers no PIN.
 *
 * A PIN guards against someone opening the app or copying the account file; it is not a
 * replacement for the operating system's user account. With only 4 to 12 digits an attacker
 * with the file and a lot of computing time can still find it.
 */
interface PinCipher {
    fun lock(token: String, pin: String, accountKey: String): PinLock

    /** The token, or null if [pin] is wrong. */
    fun unlock(lock: PinLock, pin: String, accountKey: String): String?
}

/** 4 to 12 digits, the same rule as the web client. */
fun isValidPin(pin: String): Boolean = pin.length in 4..12 && pin.all { it in '0'..'9' }
