package com.osmanit.screenrecorder.editor

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.OutputFile
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class ExportRequest(
    val source: Uri,
    val startMs: Long,
    val endMs: Long,
    /** 0 keeps the original size. */
    val shortSide: Int,
    val videoBitrate: Int,
    val removeAudio: Boolean,
    val cropRatio: CropRatio = CropRatio.ORIGINAL,
    val bgmUri: Uri? = null,
    /** Source size as shown (rotation applied); needed to work out the crop window. */
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val speed: Float = 1f,
)

fun interface ExportJob {
    fun cancel()
}

/** Re-encodes a trimmed/resized copy with Media3 Transformer, then saves it next to the recordings. */
@OptIn(UnstableApi::class, ExperimentalApi::class) // ExperimentalApi: Transformer's setSpeed, for the speed control
object VideoExporter {

    private const val TAG = "VideoExporter"
    private const val PROGRESS_INTERVAL_MS = 250L
    private val copyExecutor = Executors.newSingleThreadExecutor()

    /** Callbacks arrive on the main thread; [onFinished] gets the saved video's uri, or null on failure. */
    @MainThread
    fun start(context: Context, request: ExportRequest, onProgress: (Int) -> Unit, onFinished: (Uri?) -> Unit): ExportJob {
        val appContext = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val temp = File(appContext.cacheDir, "export_${System.nanoTime()}.mp4")
        var done = false
        // Set by cancel(); read on the copy thread, which may still be running when the user cancels at 100%
        val cancelled = AtomicBoolean(false)
        lateinit var transformer: Transformer

        val progressHolder = ProgressHolder()
        val pollProgress = object : Runnable {
            override fun run() {
                if (done) return
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progressHolder.progress)
                handler.postDelayed(this, PROGRESS_INTERVAL_MS)
            }
        }

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (done) return
                done = true
                onProgress(100)
                copyExecutor.execute {
                    val uri = if (cancelled.get()) null else copyToGallery(appContext, temp)
                    temp.delete()
                    handler.post {
                        if (cancelled.get()) {
                            // Cancelled while the finished video was being copied: don't leave the copy behind,
                            // and don't announce a save the user said no to
                            uri?.let { runCatching { appContext.contentResolver.delete(it, null, null) } }
                        } else {
                            onFinished(uri)
                        }
                    }
                }
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                Log.e(TAG, "Export failed: ${exportException.errorCodeName}", exportException)
                if (done) return
                done = true
                temp.delete()
                onFinished(null)
            }
        }

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(request.startMs)
            .setEndPositionMs(request.endMs)
            .build()
        val mediaItem = MediaItem.Builder().setUri(request.source).setClippingConfiguration(clipping).build()
        val crop = EditorMath.cropEdges(request.sourceWidth, request.sourceHeight, request.cropRatio)
        val videoEffects = buildList {
            // Crop first, then scale: the chosen resolution then describes the finished picture, not the frame
            // before cropping (720p cropped to 16:9 from a portrait video would otherwise end up 405 px tall)
            crop?.let { add(Crop(it.left, it.right, it.bottom, it.top)) }
            if (EditorMath.needsResize(request.sourceWidth, request.sourceHeight, crop, request.shortSide)) {
                add(Presentation.createForShortSide(request.shortSide))
            }
        }
        val edited = EditedMediaItem.Builder(mediaItem)
            .setRemoveAudio(request.removeAudio)
            .setEffects(Effects(emptyList(), videoEffects))
            .apply {
                // Transformer's own speed control retimes audio and video together (pitch kept, as in the preview)
                if (abs(request.speed - 1f) > 0.001f) setSpeed(SpeedParameters(ConstantSpeed(request.speed), true))
            }
            .build()

        val sequences = mutableListOf(EditedMediaItemSequence.Builder(listOf(edited)).build())
        if (request.bgmUri != null) {
            // The music follows the output length, which a speed change shortens or stretches
            val clipDurationMs = ((request.endMs - request.startMs) / request.speed).toLong()
            val bgmClipping = MediaItem.ClippingConfiguration.Builder()
                .setEndPositionMs(clipDurationMs)
                .build()
            val bgmMediaItem = MediaItem.Builder()
                .setUri(request.bgmUri)
                .setClippingConfiguration(bgmClipping)
                .build()
            val bgmEdited = EditedMediaItem.Builder(bgmMediaItem)
                .setRemoveVideo(true)
                .build()
            sequences.add(EditedMediaItemSequence.Builder(listOf(bgmEdited)).build())
        }
        val composition = Composition.Builder(sequences).build()

        transformer = Transformer.Builder(appContext)
            // H.264 plays on every phone, TV and site the video might be shared to
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(appContext)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(request.videoBitrate).build())
                    .setEnableFallback(true)
                    .build()
            )
            .addListener(listener)
            .build()

        try {
            transformer.start(composition, temp.path)
        } catch (e: Exception) {
            Log.e(TAG, "Export could not start", e)
            done = true
            handler.post { onFinished(null) }
            return ExportJob { }
        }
        handler.post(pollProgress)

        return ExportJob {
            cancelled.set(true)
            if (!done) {
                done = true
                transformer.cancel()
                temp.delete()
            }
        }
    }

    private class ConstantSpeed(private val speed: Float) : SpeedProvider {
        override fun getSpeed(timeUs: Long) = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
    }

    private fun copyToGallery(context: Context, temp: File): Uri? = try {
        val output = OutputFile.create(context, MediaKind.VIDEO, suffix = "_edit")
        val copied = try {
            output.outputStream().use { stream -> temp.inputStream().use { it.copyTo(stream) } }
            true
        } catch (e: IOException) {
            Log.e(TAG, "Copying export failed", e)
            false
        }
        output.finish(keep = copied)
    } catch (e: Exception) {
        Log.e(TAG, "Saving export failed", e)
        null
    }
}
