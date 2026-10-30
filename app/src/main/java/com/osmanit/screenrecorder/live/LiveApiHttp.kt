package com.osmanit.screenrecorder.live

import androidx.annotation.WorkerThread
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A platform refused a request; [reason] is its machine-readable cause when it gave one (e.g. YouTube's "liveStreamingNotEnabled"). */
class LiveApiException(message: String, val reason: String? = null) : IOException(message)

/** Just enough HTTP for the two live APIs: JSON or form bodies in, JSON out, the platform's own error text on failure. */
internal object LiveApiHttp {

    private const val TIMEOUT_MS = 15_000

    @WorkerThread
    fun get(url: String, bearer: String? = null): JSONObject = request("GET", url, bearer, null, null)

    @WorkerThread
    fun postJson(url: String, bearer: String, body: JSONObject?): JSONObject =
        request("POST", url, bearer, body?.toString(), "application/json; charset=utf-8")

    @WorkerThread
    fun postForm(url: String, fields: Map<String, String>): JSONObject =
        request("POST", url, null, formEncode(fields), "application/x-www-form-urlencoded")

    fun formEncode(fields: Map<String, String>): String =
        fields.entries.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }

    private fun request(method: String, url: String, bearer: String?, body: String?, contentType: String?): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            bearer?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body.toByteArray()) }
            } else if (method == "POST") {
                // Some endpoints (YouTube's bind) take everything in the query string and still want a POST body
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(0)
            }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (code !in 200..299) throw errorFrom(json, code)
            return json ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    /** Both Google ({"error":{"message","errors":[{"reason"}]}}) and Graph ({"error":{"message","code"}}) nest it alike. */
    private fun errorFrom(json: JSONObject?, code: Int): LiveApiException {
        val error = json?.optJSONObject("error")
        val text = error?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
        // The platform's own numbers (Graph: code / subcode) are what its documentation and support search by
        val numbers = listOfNotNull(
            error?.optInt("code", 0)?.takeIf { it != 0 },
            error?.optInt("error_subcode", 0)?.takeIf { it != 0 },
        )
        val message = if (numbers.isEmpty()) text else "$text (${numbers.joinToString("/")})"
        val reason = error?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")?.takeIf { it.isNotBlank() }
            ?: error?.optString("error_subcode")?.takeIf { it.isNotBlank() && it != "0" }
        return LiveApiException(message, reason)
    }
}
