package com.osmanit.screenrecorder.licence

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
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
 * The same three steps are implemented in the two generators under `tools/licence/`. Change one and you must
 * change all three, or codes issued by the generators will stop matching what the app expects.
 */
object Licence {

    /** Crockford's base-32 set: no I, L, O or U, so a code read aloud or copied by hand can't go wrong. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val PREFIX = "SRP1:"
    private const val DEVICE_ID_LENGTH = 8
    private const val CODE_LENGTH = 10

    private const val PREFS = "licence"
    private const val KEY_CODE = "code"

    /** True when this build was given a secret at all; without one the edition stays unlimited. */
    fun isEnforced(context: Context): Boolean = secret(context).isNotEmpty()

    /** What the user reads off the screen and sends to the developer, e.g. `7K4M-92XB`. */
    fun deviceId(context: Context): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(androidId(context).toByteArray())
        return group(encode(digest, DEVICE_ID_LENGTH), 4)
    }

    /** True when a valid code for *this* phone has been entered and kept. */
    fun isUnlocked(context: Context): Boolean {
        if (!isEnforced(context)) return true
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CODE, null)
        // Re-checked against the device every time, so a backup restored onto another phone does not carry the unlock
        return stored != null && matches(context, stored)
    }

    /** Stores [code] if it is this phone's code. Returns false and keeps the old state otherwise. */
    fun unlock(context: Context, code: String): Boolean {
        if (!matches(context, code)) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CODE, normalise(code)).apply()
        return true
    }

    private fun matches(context: Context, code: String): Boolean {
        val expected = expectedCode(context)
        val given = normalise(code)
        // Length-independent comparison isn't worth it here: the attacker owns the device either way
        return expected.isNotEmpty() && expected == given
    }

    private fun expectedCode(context: Context): String {
        val key = secret(context)
        if (key.isEmpty()) return ""
        return codeFor(deviceId(context), key)
    }

    /**
     * The code for [deviceId] under [secret], with no Android around it - which is what lets a unit test pin
     * the result and catch the day this drifts away from the two generators in `tools/licence/`.
     */
    fun codeFor(deviceId: String, secret: String): String {
        val digits = deviceId.uppercase().filter { it in ALPHABET }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        return group(encode(mac.doFinal((PREFIX + digits).toByteArray()), CODE_LENGTH), 4)
    }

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
