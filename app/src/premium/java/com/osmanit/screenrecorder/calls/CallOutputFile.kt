package com.osmanit.screenrecorder.calls

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * A new call recording in shared storage (Music/CallRecordings), so it shows up for any file manager or
 * player, not just this app. Mirrors the pending-MediaStore-entry pattern the sibling recording/OutputFile.kt
 * uses for video, adapted for MediaRecorder (which needs a plain file descriptor, not a MediaMuxer).
 */
class CallOutputFile private constructor(
    private val context: Context,
    private val pendingUri: Uri?,
    private val legacyFile: File?,
    private val pfd: ParcelFileDescriptor,
) {
    /** MediaRecorder.setOutputFile() takes a FileDescriptor directly; no path needed for the Q+ path. */
    val fileDescriptor get() = pfd.fileDescriptor

    /** Only used pre-Android 10, where MediaRecorder is given a path instead of a descriptor. */
    val legacyPath: String? get() = legacyFile?.path

    /**
     * Writes into the file through the descriptor's owner. A plain FileOutputStream on [fileDescriptor] would close
     * the descriptor behind the ParcelFileDescriptor's back, which Android's fdsan treats as a double close and can
     * abort the app for; closing this stream is safe because [finish] tolerates an already closed descriptor.
     */
    fun outputStream(): OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(pfd)

    @WorkerThread
    fun finish(keep: Boolean): Uri? {
        try {
            pfd.close()
        } catch (e: IOException) {
            Log.w(TAG, "Closing output failed", e)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pendingUri != null) {
            finishPending(pendingUri, keep)
        } else {
            finishLegacy(legacyFile!!, keep)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun finishPending(uri: Uri, keep: Boolean): Uri? = try {
        if (keep) {
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } else {
            context.contentResolver.delete(uri, null, null)
            null
        }
    } catch (e: Exception) {
        Log.e(TAG, "Finalizing output failed", e)
        if (keep) uri else null
    }

    private fun finishLegacy(file: File, keep: Boolean): Uri? {
        if (!keep) {
            file.delete()
            return null
        }
        val scanned = AtomicReference<Uri?>()
        val latch = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(MIME_TYPE)) { _, uri ->
            scanned.set(uri)
            latch.countDown()
        }
        latch.await(SCAN_TIMEOUT_S, TimeUnit.SECONDS)
        return scanned.get()
    }

    companion object {
        private const val TAG = "CallOutputFile"
        private const val SCAN_TIMEOUT_S = 5L
        private const val MIME_TYPE = "audio/mp4"
        private const val RELATIVE_DIR = "Music/CallRecordings"

        /** [callerLabel] is folded into the file name when available, e.g. a phone number from the call log. */
        fun create(context: Context, callerLabel: String?): CallOutputFile {
            val appContext = context.applicationContext
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeLabel = callerLabel?.filter { it.isLetterOrDigit() || it == '+' }?.takeIf { it.isNotBlank() }
            val name = if (safeLabel != null) "Call_${stamp}_$safeLabel.m4a" else "Call_$stamp.m4a"
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                createPending(appContext, name)
            } else {
                createLegacy(appContext, name)
            }
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun createPending(context: Context, name: String): CallOutputFile {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("MediaStore insert failed")
            val pfd = try {
                resolver.openFileDescriptor(uri, "rw")
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            if (pfd == null) {
                resolver.delete(uri, null, null)
                throw IOException("Could not open $uri")
            }
            return CallOutputFile(context, uri, null, pfd)
        }

        private fun createLegacy(context: Context, name: String): CallOutputFile {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "CallRecordings")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create $dir")
            val file = File(dir, name)
            val pfd = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE,
            )
            return CallOutputFile(context, null, file, pfd)
        }
    }
}
