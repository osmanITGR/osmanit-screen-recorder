package com.osmanit.screenrecorder.usage

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import com.osmanit.screenrecorder.R
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Premium edition: tells the website, at most once a day, that this phone is using the app, so the developer can
 * see how many people use it. The premium edition is handed out from the website and passed from phone to phone,
 * so the website's own download count can't see most of its users; this is the only way to count them.
 *
 * What is sent, and nothing else: an anonymous id (a hash of Android's per-app device id, so it can't be traced
 * back to the phone and is different from the id any other app sees), the app version, the Android version, the
 * phone's make and model, its country, and which app installed this one (a browser, SHAREit, WhatsApp, ...).
 * No recordings, no accounts, no phone numbers, no location.
 *
 * It goes to ping.php beside update.json, so a build without an update URL sends nothing at all.
 */
object UsagePing {

    private const val TAG = "UsagePing"
    private const val PREFS = "usage_ping"
    private const val KEY_LAST_DAY = "last_day"
    private const val KEY_SOURCE = "install_source"
    private const val KEY_FALLBACK_ID = "fallback_id"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun maybeSend(context: Context) {
        val app = context.applicationContext
        val endpoint = endpoint(app) ?: return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val day = System.currentTimeMillis() / DAY_MS
        if (prefs.getLong(KEY_LAST_DAY, -1) == day) return

        // Read once and kept: an in-app update reinstalls the app from itself, which would otherwise replace
        // "installed from SHAREit" with "installed by Screen Recorder" from the first update on
        val source = prefs.getString(KEY_SOURCE, null)
            ?: installSource(app).also { prefs.edit { putString(KEY_SOURCE, it) } }

        thread(name = TAG, isDaemon = true) {
            val sent = runCatching { post(endpoint, body(app, prefs, source)) }
                .onFailure { Log.i(TAG, "Not sent: ${it.message}") }
                .getOrDefault(false)
            if (sent) prefs.edit { putLong(KEY_LAST_DAY, day) }
        }
    }

    /** ping.php in the same folder as update.json. */
    private fun endpoint(context: Context): String? {
        val updateUrl = context.getString(R.string.premium_update_url).trim()
        if (!updateUrl.startsWith("https://")) return null
        return updateUrl.substringBeforeLast('/') + "/ping.php"
    }

    private fun body(context: Context, prefs: SharedPreferences, source: String): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return JSONObject()
            .put("id", anonymousId(context, prefs))
            .put("v", PackageInfoCompat.getLongVersionCode(info))
            .put("vn", info.versionName.orEmpty())
            .put("sdk", Build.VERSION.SDK_INT)
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("src", source)
            .put("cc", country(context))
            .toString()
    }

    /**
     * Android's device id is already unique to this app's signing key on this phone, and it survives a reinstall,
     * so reinstalling doesn't count as a new user. It is hashed anyway, so the raw value never leaves the phone.
     */
    private fun anonymousId(context: Context, prefs: SharedPreferences): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val seed = androidId.ifEmpty {
            prefs.getString(KEY_FALLBACK_ID, null)
                ?: UUID.randomUUID().toString().also { prefs.edit { putString(KEY_FALLBACK_ID, it) } }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest("osmanit-usage:$seed".toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    /** The app that started the install: a browser for a website download, SHAREit or WhatsApp for a shared copy. */
    private fun installSource(context: Context): String = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val info = pm.getInstallSourceInfo(context.packageName)
            info.initiatingPackageName ?: info.installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(context.packageName)
        }
    }.getOrNull().orEmpty()

    private fun country(context: Context): String {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        return sequenceOf(
            runCatching { telephony?.simCountryIso }.getOrNull(),
            runCatching { telephony?.networkCountryIso }.getOrNull(),
            Locale.getDefault().country,
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty().uppercase(Locale.ROOT)
    }

    private fun post(endpoint: String, json: String): Boolean {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(json.toByteArray()) }
            connection.responseCode == HttpURLConnection.HTTP_OK
        } finally {
            connection.disconnect()
        }
    }
}
