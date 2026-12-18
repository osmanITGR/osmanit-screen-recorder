package com.osmanit.screenrecorder.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.WorkerThread
import androidx.core.net.toUri
import com.osmanit.screenrecorder.R
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Keeps the premium edition up to date from the developer's own site, because it isn't on a store that would do
 * it. Only the premium flavor has this: an app distributed through Google Play may not update itself by any
 * route other than Play's own, so none of this - and no REQUEST_INSTALL_PACKAGES - exists in that APK.
 *
 * The APK is taken on trust from nobody. It is fetched over HTTPS, checked against the SHA-256 in the manifest,
 * and then checked to be the same application, signed with the same key, as the copy already installed. Only
 * then is the system installer asked to install it, and the user still confirms by hand.
 */
object PremiumUpdater {

    /** What the site publishes at the update URL. Anything missing or malformed means "no update". */
    data class Release(
        val versionCode: Long,
        val versionName: String,
        val apkUrl: String,
        val sha256: String,
        val notes: String,
        /** Any installed version below this must update before the app can be used. 0 = no such floor. */
        val minVersionCode: Long = 0,
    )

    sealed interface Outcome {
        data class Available(val release: Release) : Outcome
        data object UpToDate : Outcome
        data class Failed(val messageRes: Int) : Outcome
    }

    private const val TIMEOUT_MS = 20_000
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_APK_BYTES = 300L * 1024 * 1024
    private const val APK_NAME = "premium-update.apk"

    /** False when no update URL was configured at build time, in which case the whole feature stays hidden. */
    fun isConfigured(context: Context): Boolean = updateUrl(context).startsWith("https://")

    private fun updateUrl(context: Context): String = context.getString(R.string.premium_update_url).trim()

    /** True from Android 8, where installing needs a per-app grant the user makes in system settings. */
    fun needsInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()

    /** Sends the user to the system screen that grants this app permission to install. */
    fun requestInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    @WorkerThread
    fun check(context: Context): Outcome {
        val url = updateUrl(context)
        if (!url.startsWith("https://")) return Outcome.Failed(R.string.update_error_not_configured)
        val body = try {
            readText(url, MAX_MANIFEST_BYTES)
        } catch (e: IOException) {
            return Outcome.Failed(R.string.update_error_network)
        }
        val release = parse(body) ?: return Outcome.Failed(R.string.update_error_manifest)
        // Told on every successful check, so a floor raised on the site is remembered even when offline later
        UpdateGate.record(context, release.minVersionCode)
        return if (release.versionCode > installedVersionCode(context)) Outcome.Available(release) else Outcome.UpToDate
    }

    /**
     * Downloads [release], verifies it, and hands it to the system installer. Returns null on success (the
     * installer takes over and the user confirms), or a message resource saying what went wrong.
     */
    @WorkerThread
    fun downloadAndInstall(context: Context, release: Release, onProgress: (Float) -> Unit): Int? {
        val apk = File(context.cacheDir, APK_NAME)
        try {
            if (!release.apkUrl.startsWith("https://")) return R.string.update_error_manifest
            download(release.apkUrl, apk, onProgress)
            if (!sha256(apk).equals(release.sha256, ignoreCase = true)) return R.string.update_error_corrupt
            if (!sameAppAndKey(context, apk)) return R.string.update_error_signature
            install(context, apk)
            return null
        } catch (e: IOException) {
            return R.string.update_error_network
        } catch (e: SecurityException) {
            return R.string.update_error_install
        } finally {
            // The session holds its own copy once committed; keeping ours would just waste the cache
            if (apk.exists()) apk.delete()
        }
    }

    private fun parse(body: String): Release? = runCatching {
        val json = JSONObject(body)
        val release = Release(
            versionCode = json.getLong("versionCode"),
            versionName = json.getString("versionName"),
            apkUrl = json.getString("apkUrl"),
            sha256 = json.getString("sha256"),
            notes = json.optString("notes"),
            minVersionCode = json.optLong("minVersionCode", 0L),
        )
        if (release.versionName.isBlank() || release.apkUrl.isBlank() || release.sha256.length != 64) null else release
    }.getOrNull()

    fun installedVersionCode(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
    }

    /** Reads at most [limit] bytes, so a server answering with something enormous can't exhaust memory. */
    private fun readText(url: String, limit: Int): String {
        val connection = open(url)
        try {
            val buffer = ByteArray(limit)
            var filled = 0
            connection.inputStream.use { stream ->
                while (filled < limit) {
                    val read = stream.read(buffer, filled, limit - filled)
                    if (read <= 0) break
                    filled += read
                }
            }
            return String(buffer, 0, filled)
        } finally {
            connection.disconnect()
        }
    }

    private fun download(url: String, target: File, onProgress: (Float) -> Unit) {
        val connection = open(url)
        try {
            val total = connection.contentLengthLong
            if (total > MAX_APK_BYTES) throw IOException("Update is implausibly large: $total bytes")
            var written = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        output.write(chunk, 0, read)
                        written += read
                        if (written > MAX_APK_BYTES) throw IOException("Update exceeded the size limit while downloading")
                        if (total > 0) onProgress(written.toFloat() / total)
                    }
                }
            }
            if (total > 0 && written != total) throw IOException("Download ended early: $written of $total bytes")
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = true
        // An APK is already compressed, and a server that gzips it anyway would make Content-Length describe the
        // compressed size while the stream hands back the expanded bytes - the length check would then fail a
        // download that was perfectly fine. Asking for the bytes as they are keeps the two in agreement.
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (connection.responseCode !in 200..299) {
            val code = connection.responseCode
            connection.disconnect()
            throw IOException("Server answered $code")
        }
        // A redirect from https to http would quietly drop the transport check the whole design rests on
        if (!connection.url.protocol.equals("https", ignoreCase = true)) {
            connection.disconnect()
            throw IOException("Redirected off HTTPS")
        }
        return connection
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(chunk)
                if (read <= 0) break
                digest.update(chunk, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * The downloaded file must be this same app, signed with the same key. Android would refuse a mismatch
     * anyway, but refusing it here means a tampered APK is never offered to the user as an update at all.
     */
    private fun sameAppAndKey(context: Context, apk: File): Boolean {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val candidate = manager.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
        if (candidate.packageName != context.packageName) return false
        val installed = manager.getPackageInfo(context.packageName, flags)
        return certificates(candidate) == certificates(installed) && certificates(installed).isNotEmpty()
    }

    private fun certificates(info: android.content.pm.PackageInfo): Set<String> {
        @Suppress("DEPRECATION")
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: info.signatures
        } else {
            info.signatures
        }
        return signatures.orEmpty().filterNotNull().map { it.toCharsString() }.toSet()
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        try {
            stageAndCommit(context, installer, sessionId, apk)
        } catch (e: Exception) {
            // A half-written session would otherwise sit staged on the phone, holding the space it took
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    private fun stageAndCommit(context: Context, installer: PackageInstaller, sessionId: Int, apk: File) {
        installer.openSession(sessionId).use { session ->
            session.openWrite(APK_NAME, 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val callback = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
            session.commit(pending.intentSender)
        }
    }
}
