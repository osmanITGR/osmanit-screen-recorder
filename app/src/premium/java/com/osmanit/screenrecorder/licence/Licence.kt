package com.osmanit.screenrecorder.licence

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.core.content.edit
import com.osmanit.screenrecorder.R
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Unlocking the premium edition, offline.
 *
 * Each phone shows a short **device ID** derived from its own Android ID. The unlock **code** is that device
 * ID signed with a secret only the developer holds, so a code works on the phone it was issued for and on no
 * other. Nothing is checked over the network, and nothing about the user leaves the phone: the device ID is a
 * one-way hash, so it cannot be turned back into an identifier for the device.
 *
 * Two kinds of code:
 *  - **Lifetime**, 10 characters (`HJVG-MKVP-DG`). The original format; every code sold before plans existed
 *    is one of these and keeps working.
 *  - **Timed**, 12 characters (`EEES-SSSS-SSSS`). The first three carry the last day it is valid (days since
 *    1970-01-01, UTC, base 32), and the signature covers that day, so it can't be edited to last longer.
 *
 * The same steps are implemented in the generators under `tools/licence/` and in the website's `buy/lib.php`.
 * Change one and you must change them all, or issued codes stop matching what the app expects.
 */
object Licence {

    /** Crockford's base-32 set: no I, L, O or U, so a code read aloud or copied by hand can't go wrong. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val PREFIX = "SRP1:"
    private const val TIMED_PREFIX = "SRP2:"
    private const val DEVICE_ID_LENGTH = 8
    private const val CODE_LENGTH = 10
    private const val DAY_LENGTH = 3
    private const val TIMED_SIGNATURE_LENGTH = 9
    private const val TIMED_CODE_LENGTH = DAY_LENGTH + TIMED_SIGNATURE_LENGTH
    private const val MAX_DAY = 32L * 32 * 32 - 1 // what three base-32 characters hold: until the year 2059
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** How far a hand-set clock may move the "latest day seen" mark in one go; see [today]. */
    private const val MANUAL_CLOCK_STEP_DAYS = 3L

    private const val PREFS = "licence"
    private const val KEY_CODE = "code"
    private const val KEY_LATEST_DAY = "latest_day"

    /** Where this phone stands. Days are counted from 1970-01-01 UTC, and [Active.lastDay] is still valid. */
    sealed interface Status {
        data object Locked : Status
        data object Lifetime : Status
        data class Active(val lastDay: Long) : Status
        data class Expired(val lastDay: Long) : Status
    }

    enum class UnlockResult { UNLOCKED, WRONG, EXPIRED }

    /** True when this build was given a secret at all; without one the edition stays unlimited. */
    fun isEnforced(context: Context): Boolean = secret(context).isNotEmpty()

    /** What the user reads off the screen and sends to the developer, e.g. `7K4M-92XB`. */
    fun deviceId(context: Context): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(androidId(context).toByteArray())
        return group(encode(digest, DEVICE_ID_LENGTH), 4)
    }

    /** True when call audio is open on this phone: no secret in the build, a lifetime code, or a plan still running. */
    fun isUnlocked(context: Context): Boolean {
        if (!isEnforced(context)) return true
        val status = status(context)
        return status is Status.Lifetime || status is Status.Active
    }

    fun status(context: Context): Status {
        val stored = prefs(context).getString(KEY_CODE, null) ?: return Status.Locked
        // Re-checked against the device every time, so a backup restored onto another phone does not carry the unlock
        return when (val kind = parse(context, stored)) {
            null -> Status.Locked
            Kind.Lifetime -> Status.Lifetime
            is Kind.Timed -> if (kind.lastDay >= today(context)) Status.Active(kind.lastDay) else Status.Expired(kind.lastDay)
        }
    }

    /**
     * Stores [code] if it is this phone's code and not already past. A shorter plan never replaces a longer one
     * or a lifetime code, so typing an old code by mistake can't take anything away.
     */
    fun unlock(context: Context, code: String): UnlockResult {
        val kind = parse(context, code) ?: return UnlockResult.WRONG
        if (kind is Kind.Timed && kind.lastDay < today(context)) return UnlockResult.EXPIRED
        val keep = when (val current = status(context)) {
            Status.Lifetime -> false
            is Status.Active -> kind is Kind.Lifetime || (kind is Kind.Timed && kind.lastDay > current.lastDay)
            else -> true
        }
        if (keep) prefs(context).edit { putString(KEY_CODE, normalise(code)) }
        return UnlockResult.UNLOCKED
    }

    private sealed interface Kind {
        data object Lifetime : Kind
        data class Timed(val lastDay: Long) : Kind
    }

    private fun parse(context: Context, code: String): Kind? {
        val key = secret(context)
        if (key.isEmpty()) return null
        val cleaned = code.uppercase().filter { it in ALPHABET }
        val deviceId = deviceId(context)
        return when (cleaned.length) {
            CODE_LENGTH -> Kind.Lifetime.takeIf { codeFor(deviceId, key) == group(cleaned, 4) }
            TIMED_CODE_LENGTH -> {
                val lastDay = decodeDay(cleaned.take(DAY_LENGTH))
                Kind.Timed(lastDay).takeIf { timedCodeFor(deviceId, lastDay, key) == group(cleaned, 4) }
            }
            else -> null
        }
    }

    /**
     * Today, as a day number - but never earlier than the latest day this phone has already seen. Winding the
     * clock back would otherwise bring an expired plan back to life.
     *
     * Only a clock the user can't set is trusted to move that mark freely. With automatic (network) time on, the
     * clock is right by definition, so it is taken as it is, and a mark left in the future by a clock that was
     * once wrong is put back; without that, a phone whose clock had jumped ahead even once would show a paid plan
     * as ended for good. A hand-set clock can't wind the mark back, and moves it forward only a few days at a
     * time, so setting the date far ahead by mistake doesn't lock anyone out either.
     */
    private fun today(context: Context): Long {
        val now = Math.floorDiv(System.currentTimeMillis(), DAY_MS)
        val prefs = prefs(context)
        val latest = prefs.getLong(KEY_LATEST_DAY, 0L)
        if (networkTime(context)) {
            if (now != latest) prefs.edit { putLong(KEY_LATEST_DAY, now) }
            return now
        }
        if (now > latest && (latest == 0L || now - latest <= MANUAL_CLOCK_STEP_DAYS)) {
            prefs.edit { putLong(KEY_LATEST_DAY, now) }
        }
        return maxOf(now, latest)
    }

    /** True when the phone sets its own clock from the network. Changing the time by hand turns this off. */
    private fun networkTime(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 0) == 1 }.getOrDefault(false)

    /**
     * The lifetime code for [deviceId] under [secret], with no Android around it - which is what lets a unit test
     * pin the result and catch the day this drifts away from the generators.
     */
    fun codeFor(deviceId: String, secret: String): String {
        val digits = deviceId.uppercase().filter { it in ALPHABET }
        return group(encode(hmac(secret, PREFIX + digits), CODE_LENGTH), 4)
    }

    /** The code that keeps [deviceId] unlocked up to and including [lastDay] (days since 1970-01-01 UTC). */
    fun timedCodeFor(deviceId: String, lastDay: Long, secret: String): String {
        require(lastDay in 0..MAX_DAY) { "lastDay out of range: $lastDay" }
        val digits = deviceId.uppercase().filter { it in ALPHABET }
        val signature = encode(hmac(secret, "$TIMED_PREFIX$digits:$lastDay"), TIMED_SIGNATURE_LENGTH)
        return group(encodeDay(lastDay) + signature, 4)
    }

    private fun hmac(secret: String, message: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
            .doFinal(message.toByteArray())

    /** Exact base 32, most significant first - unlike [encode], which only needs to look random. */
    private fun encodeDay(day: Long): String =
        (DAY_LENGTH - 1 downTo 0).map { ALPHABET[((day shr (5 * it)) and 31).toInt()] }.joinToString("")

    private fun decodeDay(text: String): Long = text.fold(0L) { acc, c -> acc * 32 + ALPHABET.indexOf(c) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun secret(context: Context): String = context.getString(R.string.premium_licence_secret).trim()

    @SuppressLint("HardwareIds") // Scoped to this app's signing key, so it is stable across reinstalls and tells us nothing else
    private fun androidId(context: Context): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()

    private fun encode(bytes: ByteArray, length: Int): String =
        (0 until length).map { ALPHABET[(bytes[it].toInt() and 0xFF) % ALPHABET.length] }.joinToString("")

    private fun group(text: String, size: Int): String = text.chunked(size).joinToString("-")

    /** Accepts what a user actually types: lower case, spaces, missing or extra dashes. */
    private fun normalise(code: String): String {
        val cleaned = code.uppercase().filter { it in ALPHABET }
        return group(cleaned, 4)
    }
}
