package com.osmanit.screenrecorder.licence

import android.content.Context
import androidx.core.content.edit
import com.osmanit.screenrecorder.R
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Buying from inside the app: the user sends money by bKash or Nagad, types the TrxID, and the website's
 * buy/claim.php checks the payment SMS has arrived and answers with this phone's code.
 *
 * The plans, prices, numbers and every message come from the server, so changing a price or wording never
 * needs a new app version. Everything here blocks; call it off the main thread.
 */
object LicencePurchase {

    data class Plan(val id: String, val label: String, val price: Int)
    data class Method(val id: String, val label: String, val number: String, val action: String)

    /** [boughtRecently]: the server saw a purchase for this phone in the last 24 hours. */
    data class Offer(val plans: List<Plan>, val methods: List<Method>, val boughtRecently: Boolean)

    /** A payment the user has entered but that hasn't turned into a code yet. Kept so it is never paid twice. */
    data class PendingPayment(val method: String, val sender: String, val trx: String)

    sealed interface Result {
        data class Unlocked(val code: String, val message: String) : Result
        data class Pending(val message: String) : Result
        data class Failed(val message: String?) : Result
    }

    /** False in a build without an update URL: there is then no server to buy from. */
    fun isAvailable(context: Context): Boolean = endpoint(context) != null

    fun loadOffer(context: Context): Offer? = runCatching {
        val url = (endpoint(context) ?: return null) + "?device=" + Licence.deviceId(context)
        val json = JSONObject(request(url, null))
        val plans = json.getJSONArray("plans").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { Plan(it.getString("id"), it.getString("label"), it.getInt("price")) }
        }
        val methods = json.getJSONArray("methods").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { Method(it.getString("id"), it.getString("label"), it.getString("number"), it.getString("action")) }
        }
        val recent = json.optJSONObject("owned")?.optBoolean("recent") ?: false
        Offer(plans, methods, recent).takeIf { plans.isNotEmpty() && methods.isNotEmpty() }
    }.getOrNull()

    /**
     * The payment last entered on this phone, if it hasn't produced a code yet. While one is waiting, the buy
     * screen opens on it and checks it again, instead of inviting the user to send the money a second time.
     */
    fun pendingPayment(context: Context): PendingPayment? {
        val prefs = prefs(context)
        val at = prefs.getLong(KEY_AT, 0L)
        if (System.currentTimeMillis() - at > PENDING_KEEP_MS) return null
        val trx = prefs.getString(KEY_TRX, null) ?: return null
        return PendingPayment(prefs.getString(KEY_METHOD, null).orEmpty(), prefs.getString(KEY_SENDER, null).orEmpty(), trx)
    }

    fun rememberPending(context: Context, payment: PendingPayment) {
        prefs(context).edit {
            putString(KEY_METHOD, payment.method)
            putString(KEY_SENDER, payment.sender)
            putString(KEY_TRX, payment.trx)
            putLong(KEY_AT, System.currentTimeMillis())
        }
    }

    fun forgetPending(context: Context) {
        prefs(context).edit { clear() }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "licence_purchase"
    private const val KEY_METHOD = "method"
    private const val KEY_SENDER = "sender"
    private const val KEY_TRX = "trx"
    private const val KEY_AT = "at"
    private const val PENDING_KEEP_MS = 3L * 24 * 60 * 60 * 1000

    fun claim(context: Context, method: String, sender: String, trx: String): Result {
        val url = endpoint(context) ?: return Result.Failed(null)
        val body = JSONObject()
            .put("device_id", Licence.deviceId(context))
            .put("method", method)
            .put("sender", sender)
            .put("trx", trx)
            .toString()
        val json = runCatching { JSONObject(request(url, body)) }.getOrElse { return Result.Failed(null) }
        val message = json.optString("message")
        return when (json.optString("status")) {
            // A reply that says "ok" but carries no code is a server fault, not a crash
            "ok" -> json.optString("code").takeIf { it.isNotBlank() }?.let { Result.Unlocked(it, message) }
                ?: Result.Failed(message.ifBlank { null })
            "pending" -> Result.Pending(message)
            else -> Result.Failed(message.ifBlank { null })
        }
    }

    /** buy/claim.php beside update.json, the same way the usage ping finds ping.php. */
    private fun endpoint(context: Context): String? {
        val updateUrl = context.getString(R.string.premium_update_url).trim()
        if (!updateUrl.startsWith("https://")) return null
        return updateUrl.substringBeforeLast('/') + "/buy/claim.php"
    }

    private fun request(url: String, postBody: String?): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            if (postBody != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(postBody.toByteArray()) }
            }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() } ?: error("HTTP ${connection.responseCode}")
        } finally {
            connection.disconnect()
        }
    }
}
