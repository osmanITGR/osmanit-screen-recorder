package com.osmanit.screenrecorder.recording

import android.content.ContentValues
import android.content.Context
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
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
 * A new video or screenshot in the shared Movies/Pictures folder. On Android 10+ it is a pending MediaStore
 * item (hidden from galleries until finished); on older versions it is a plain file that gets scanned at the end.
 */
class OutputFile private constructor(
    private val context: Context,
    val kind: MediaKind,
    private val pendingUri: Uri?,
    private val legacyFile: File?,
    private val pfd: ParcelFileDescriptor,
) {

    fun newMuxer(): MediaMuxer =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            // MediaMuxer takes a FileDescriptor only from Android 8; older versions always write a plain file (createLegacy)
            MediaMuxer(legacyFile!!.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }

    /** Writes into the file; closing the stream is safe because [finish] tolerates an already closed descriptor. */
    fun outputStream(): OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(pfd)

    /** Closes the file, then publishes it when [keep] is true or deletes it. Returns the MediaStore uri if kept. */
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
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(kind.mimeType)) { _, uri ->
            scanned.set(uri)
            latch.countDown()
        }
        latch.await(SCAN_TIMEOUT_S, TimeUnit.SECONDS)
        return scanned.get()
    }

    companion object {
        private const val TAG = "OutputFile"
        private const val SCAN_TIMEOUT_S = 5L

        fun fileName(kind: MediaKind, date: Date, suffix: String = ""): String =
            "${kind.prefix}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(date)}$suffix.${kind.extension}"

        /** Android 9 and older need WRITE_EXTERNAL_STORAGE for this. */
        fun create(context: Context, kind: MediaKind, suffix: String = ""): OutputFile {
            val appContext = context.applicationContext
            val name = fileName(kind, Date(), suffix)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                createPending(appContext, kind, name)
            } else {
                createLegacy(appContext, kind, name)
            }
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun createPending(context: Context, kind: MediaKind, name: String): OutputFile {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, kind.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, kind.relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(kind.collection, values) ?: throw IOException("MediaStore insert failed")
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
            return OutputFile(context, kind, uri, null, pfd)
        }

        private fun createLegacy(context: Context, kind: MediaKind, name: String): OutputFile {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(kind.directory), MediaKind.APP_FOLDER)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create $dir")
            val file = File(dir, name)
            val pfd = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE,
            )
            return OutputFile(context, kind, null, file, pfd)
        }

        fun availableBytes(context: Context): Long {
            val dir = context.getExternalFilesDir(null) ?: return Long.MAX_VALUE
            return try {
                StatFs(dir.path).availableBytes
            } catch (e: IllegalArgumentException) {
                Long.MAX_VALUE
            }
        }
    }
}
