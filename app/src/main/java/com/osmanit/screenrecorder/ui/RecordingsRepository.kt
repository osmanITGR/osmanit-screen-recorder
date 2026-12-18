package com.osmanit.screenrecorder.ui

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RecordingItem(
    val uri: Uri,
    val kind: MediaKind,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val dateAddedMs: Long,
    val width: Int,
    val height: Int,
)

/** The app's videos (Movies/ScreenRecorder) and screenshots (Pictures/ScreenRecorder) in MediaStore, newest first. */
class RecordingsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    @Suppress("DEPRECATION") // DATA is the only way to find our folder before Android 10
    suspend fun load(kind: MediaKind): List<RecordingItem> = withContext(Dispatchers.IO) {
        val columns = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            if (kind == MediaKind.VIDEO) add(MediaStore.Video.VideoColumns.DURATION)
        }
        val (selection, args) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf("${kind.relativeDir}%")
        } else {
            "${MediaStore.MediaColumns.DATA} LIKE ?" to arrayOf("%/${kind.relativeDir}/%")
        }
        val items = mutableListOf<RecordingItem>()
        try {
            resolver.query(kind.collection, columns.toTypedArray(), selection, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val date = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val width = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
                val height = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
                val duration = cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(name) ?: ""
                    items += RecordingItem(
                        uri = ContentUris.withAppendedId(kind.collection, cursor.getLong(id)),
                        // Screenshots and GIFs share a folder; the file name tells them apart so open, share and rename use the right type
                        kind = if (kind == MediaKind.SCREENSHOT && displayName.endsWith(".gif", ignoreCase = true)) MediaKind.GIF else kind,
                        name = displayName,
                        sizeBytes = cursor.getLong(size),
                        durationMs = if (duration >= 0) cursor.getLong(duration) else 0,
                        dateAddedMs = cursor.getLong(date) * 1000,
                        width = cursor.getInt(width),
                        height = cursor.getInt(height),
                    )
                }
            }
        } catch (e: Exception) {
            // Missing storage permission on Android 9 and older, or a broken media database
            Log.w(TAG, "Query failed", e)
        }
        items
    }

    suspend fun thumbnail(item: RecordingItem, size: Size): Bitmap? {
        // A row scrolled off and back would otherwise decode its thumbnail again, which on a slow phone shows as jank
        val cacheKey = "${item.uri}|${item.sizeBytes}|${size.width}x${size.height}"
        thumbnailCache.get(cacheKey)?.let { return it }
        return loadThumbnail(item, size)?.also { thumbnailCache.put(cacheKey, it) }
    }

    private suspend fun loadThumbnail(item: RecordingItem, size: Size): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.loadThumbnail(item.uri, size, null)
            } else {
                val id = ContentUris.parseId(item.uri)
                @Suppress("DEPRECATION")
                when (item.kind) {
                    MediaKind.VIDEO -> MediaStore.Video.Thumbnails.getThumbnail(resolver, id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                    MediaKind.SCREENSHOT, MediaKind.GIF -> MediaStore.Images.Thumbnails.getThumbnail(resolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
                }
            }
        }.getOrNull()
    }

    /** Renames the file. Returns an IntentSender when the user must first grant access (files from an earlier install). */
    suspend fun rename(item: RecordingItem, newName: String): IntentSender? = withContext(Dispatchers.IO) {
        val extension = ".${item.kind.extension}"
        val fileName = if (newName.endsWith(extension, ignoreCase = true)) newName else newName + extension
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (!renameLegacy(item, fileName)) {
                // Otherwise the dialog just closes and the old name stays, with no word about why
                withContext(Dispatchers.Main) { Toast.makeText(appContext, R.string.rename_failed, Toast.LENGTH_LONG).show() }
            }
            return@withContext null
        }
        try {
            resolver.update(item.uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, fileName) }, null, null)
            null
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createWriteRequest(resolver, listOf(item.uri)).intentSender
            } else {
                (e as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
            }
        }
    }

    /** Moves the file to Recycle Bin / Trash (or deletes permanently on older OS versions). */
    suspend fun delete(item: RecordingItem): IntentSender? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return@withContext try {
                MediaStore.createTrashRequest(resolver, listOf(item.uri), true).intentSender
            } catch (e: Exception) {
                MediaStore.createDeleteRequest(resolver, listOf(item.uri)).intentSender
            }
        }
        try {
            resolver.delete(item.uri, null, null)
            null
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (e as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
            } else {
                Log.w(TAG, "Delete failed", e)
                null
            }
        }
    }

    /** Before Android 10 the display name is just a column; the file itself has to be renamed. */
    @Suppress("DEPRECATION")
    private fun renameLegacy(item: RecordingItem, fileName: String): Boolean {
        val path = resolver.query(item.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return false
        val source = File(path)
        val target = File(source.parentFile, fileName)
        if (target == source) return true
        if (target.exists() || !source.renameTo(target)) return false
        resolver.update(
            item.uri,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DATA, target.path)
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            },
            null, null,
        )
        return true
    }

    private companion object {
        const val TAG = "RecordingsRepository"

        /** Thumbnails already decoded, shared by every screen; at most an eighth of the app's memory, in KB. */
        val thumbnailCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        }
    }
}

/** Changes whenever MediaStore videos or images change; use it as an effect key to reload. */
@Composable
fun rememberMediaStoreChanges(): Int {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                version++
            }
        }
        MediaKind.entries.forEach { context.contentResolver.registerContentObserver(it.collection, true, observer) }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return version
}
