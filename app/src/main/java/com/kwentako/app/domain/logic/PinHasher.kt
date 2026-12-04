package com.kwentako.app.domain.logic

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Stores the app-lock PIN as a salted PBKDF2 hash, never the PIN itself.
 * A 4-digit PIN is guessable offline by anyone with the phone's files, so the lock protects
 * against casual looking, not a determined attacker; the attempt limit is in [AppLockPolicy].
 */
object PinHasher {
    private const val ITERATIONS = 100_000
    private const val KEY_BITS = 256

    fun newSalt(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.let { Base64.getEncoder().encodeToString(it) }

    fun hash(pin: String, salt: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), Base64.getDecoder().decode(salt), ITERATIONS, KEY_BITS)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.getEncoder().encodeToString(key)
    }

    /** Constant-time comparison so timing does not leak how many characters matched. */
    fun verify(pin: String, salt: String, expectedHash: String): Boolean =
        MessageDigest.isEqual(hash(pin, salt).toByteArray(), expectedHash.toByteArray())

    fun isValidPin(pin: String) = pin.length == PIN_LENGTH && pin.all(Char::isDigit)

    const val PIN_LENGTH = 4
}

/** When to lock again and how to slow down guessing. Pure, for testing. */
object AppLockPolicy {
    /** Lock again when the app was in the background at least this long. */
    const val RELOCK_AFTER_MS = 30_000L
    const val MAX_ATTEMPTS = 5
    const val LOCKOUT_MS = 30_000L

    fun shouldRelock(backgroundedAtMs: Long?, nowMs: Long): Boolean =
        backgroundedAtMs != null && nowMs - backgroundedAtMs >= RELOCK_AFTER_MS

    /** Milliseconds still to wait after [failedAttempts] wrong PINs, or 0. */
    fun waitMs(failedAttempts: Int, lastFailureMs: Long, nowMs: Long): Long =
        if (failedAttempts < MAX_ATTEMPTS) 0 else (lastFailureMs + LOCKOUT_MS - nowMs).coerceAtLeast(0)
}
