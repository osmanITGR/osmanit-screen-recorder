package com.osmanit.smsrelay

import android.content.Context
import android.net.Uri
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The whole relay: which SMS count, the queue of ones still to deliver, delivering them, and a short log for
 * the screen.
 *
 * Nothing is ever dropped on the way. An SMS is written to the queue before any attempt to send it, and leaves
 * the queue only once the website has answered 200. If the phone is offline, the queue is tried again by
 * [RelayJob] every 15 minutes. As a second safety net the inbox itself is read for the last three days, so even
 * an SMS that arrived while this app was stopped is sent. The website ignores a TrxID it already has, so
 * sending the same SMS twice does no harm.
 */
object Relay {

    private const val TAG = "SmsRelay"
    private const val FILE = "relay.json"
    private const val PREFS = "relay"
    private const val KEY_URL = "url"
    private const val KEEP_SENT = 400
    private const val KEEP_LOG = 80
    private const val INBOX_DAYS = 3

    private val lock = Any()

    /** Only bKash and Nagad themselves: an SMS typed up and sent from an ordinary number never counts. */
    fun isPaymentSender(address: String?): Boolean {
        val letters = address.orEmpty().filter { it.isLetter() }.lowercase(Locale.ROOT)
        return letters == "bkash" || letters == "nagad"
    }

    // ---- settings ------------------------------------------------------------------------------------------

    fun url(context: Context): String {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URL, null)
        return (saved ?: context.getString(R.string.relay_default_url)).trim()
    }

    fun setUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URL, url.trim()).apply()
    }

    fun isConfigured(context: Context): Boolean = url(context).let { it.startsWith("https://") && "key=" in it }

    // ---- the queue -------------------------------------------------------------------------------------------

    data class Entry(val id: String, val from: String, val text: String, val at: Long)
    data class LogLine(val at: Long, val text: String, val ok: Boolean)
    data class Snapshot(val pending: List<Entry>, val sentCount: Int, val log: List<LogLine>)

    /** Puts one SMS in the queue, unless it was already queued or sent. Returns true if it was new. */
    fun enqueue(context: Context, from: String, text: String, at: Long): Boolean = synchronized(lock) {
        val id = idOf(from, text)
        val state = read(context)
        val pending = state.getJSONArray("pending")
        val sent = state.getJSONArray("sent")
        if ((0 until pending.length()).any { pending.getJSONObject(it).getString("id") == id }) return false
        if ((0 until sent.length()).any { sent.getString(it) == id }) return false
        pending.put(JSONObject().put("id", id).put("from", from).put("text", text).put("at", at))
        addLog(state, "নতুন পেমেন্ট SMS: ${preview(text)}", true)
        write(context, state)
        true
    }

    /**
     * Sends everything in the queue. Safe to call from any thread, and from several at once: the queue file is
     * only touched under the lock, and if two callers happen to send the same SMS the website keeps it once.
     * Returns how many are still waiting.
     */
    fun flush(context: Context): Int {
        val url = url(context)
        if (!isConfigured(context)) {
            log(context, "ঠিকানা (URL) সেট করা নেই — পাঠানো যায়নি", false)
            return snapshot(context).pending.size
        }
        for (entry in snapshot(context).pending) {
            val result = runCatching { post(url, entry) }
            synchronized(lock) {
                val state = read(context)
                val code = result.getOrNull()
                if (code == HttpURLConnection.HTTP_OK) {
                    removePending(state, entry.id)
                    val sent = state.getJSONArray("sent").put(entry.id)
                    state.put("sent", tail(sent, KEEP_SENT))
                    addLog(state, "পাঠানো হয়েছে: ${preview(entry.text)}", true)
                } else {
                    val why = when {
                        code == HttpURLConnection.HTTP_FORBIDDEN -> "key মিলছে না (403) — URL ঠিক আছে কিনা দেখুন"
                        code != null -> "সার্ভার উত্তর দিল $code"
                        else -> "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি"
                    }
                    addLog(state, "পাঠানো যায়নি ($why), পরে আবার চেষ্টা হবে", false)
                }
                write(context, state)
            }
        }
        return snapshot(context).pending.size
    }

    /** Reads the inbox for bKash and Nagad SMS from the last few days and queues any not yet sent. */
    fun scanInbox(context: Context): Int {
        val since = System.currentTimeMillis() - INBOX_DAYS * 24L * 60 * 60 * 1000
        var added = 0
        runCatching {
            context.contentResolver.query(
                Uri.parse("content://sms/inbox"),
                arrayOf("address", "body", "date"),
                "date > ?",
                arrayOf(since.toString()),
                "date ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val from = c.getString(0).orEmpty()
                    if (!isPaymentSender(from)) continue
                    if (enqueue(context, from, c.getString(1).orEmpty(), c.getLong(2))) added++
                }
            }
        }.onFailure { Log.w(TAG, "Inbox not readable", it) }
        return added
    }

    /** Asks the website whether the address and key are right, without sending anything that counts. */
    fun testConnection(context: Context): Pair<Boolean, String> {
        if (!isConfigured(context)) return false to "URL সেট করা নেই"
        val code = runCatching {
            post(url(context), Entry("test", "RELAY-TEST", "OsmanIT SMS Relay test", System.currentTimeMillis()))
        }.getOrNull()
        val result = when (code) {
            HttpURLConnection.HTTP_OK -> true to "সংযোগ ঠিক আছে — ওয়েবসাইট key গ্রহণ করেছে"
            HttpURLConnection.HTTP_FORBIDDEN -> false to "key মিলছে না (403)। URL-টা আবার কপি করে বসান।"
            null -> false to "সার্ভারে পৌঁছানো যায়নি — ইন্টারনেট দেখুন"
            else -> false to "সার্ভার উত্তর দিল $code"
        }
        log(context, "সংযোগ পরীক্ষা: ${result.second}", result.first)
        return result
    }

    fun snapshot(context: Context): Snapshot = synchronized(lock) {
        val state = read(context)
        val pending = state.getJSONArray("pending").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { Entry(it.getString("id"), it.getString("from"), it.getString("text"), it.getLong("at")) }
        }
        val log = state.getJSONArray("log").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { LogLine(it.getLong("at"), it.getString("text"), it.getBoolean("ok")) }
                .reversed()
        }
        Snapshot(pending, state.getJSONArray("sent").length(), log)
    }

    fun log(context: Context, text: String, ok: Boolean) = synchronized(lock) {
        val state = read(context)
        addLog(state, text, ok)
        write(context, state)
    }

    fun timeText(at: Long): String = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(at))

    // ---- internals -------------------------------------------------------------------------------------------

    private fun post(url: String, entry: Entry): Int {
        val body = JSONObject()
            .put("from", entry.from)
            .put("text", entry.text)
            .put("at", entry.at)
            .toString()
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray()) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private fun idOf(from: String, text: String): String =
        MessageDigest.getInstance("SHA-256").digest("$from|$text".toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

    private fun preview(text: String): String {
        val trx = Regex("(?:TrxID|TxnID)\\s*:?\\s*([A-Z0-9]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        val amount = Regex("Tk\\.?\\s*:?\\s*([\\d,]+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        return listOfNotNull(amount?.let { "$it টাকা" }, trx?.let { "TrxID $it" }).joinToString(", ")
            .ifEmpty { text.take(40) }
    }

    private fun removePending(state: JSONObject, id: String) {
        val old = state.getJSONArray("pending")
        val kept = JSONArray()
        for (i in 0 until old.length()) if (old.getJSONObject(i).getString("id") != id) kept.put(old.getJSONObject(i))
        state.put("pending", kept)
    }

    private fun addLog(state: JSONObject, text: String, ok: Boolean) {
        val log = state.getJSONArray("log").put(JSONObject().put("at", System.currentTimeMillis()).put("text", text).put("ok", ok))
        state.put("log", tail(log, KEEP_LOG))
    }

    private fun tail(array: JSONArray, keep: Int): JSONArray {
        if (array.length() <= keep) return array
        val out = JSONArray()
        for (i in array.length() - keep until array.length()) out.put(array.get(i))
        return out
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun read(context: Context): JSONObject {
        val json = runCatching { JSONObject(file(context).readText()) }.getOrElse { JSONObject() }
        for (key in listOf("pending", "sent", "log")) if (!json.has(key)) json.put(key, JSONArray())
        return json
    }

    /** Written to a temporary file and renamed, so a crash halfway can't leave a broken queue. */
    private fun write(context: Context, state: JSONObject) {
        val target = file(context)
        val tmp = File(target.parentFile, "$FILE.tmp")
        tmp.writeText(state.toString())
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }
}
