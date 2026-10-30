package com.osmanit.screenrecorder.editor

import android.app.Application
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.osmanit.screenrecorder.settings.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CropRatio {
    ORIGINAL, RATIO_16_9, RATIO_9_16, RATIO_1_1
}

data class VideoInfo(val durationMs: Long, val width: Int, val height: Int, val bitrate: Int, val hasAudio: Boolean)

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int) : ExportState
    data class Done(val uri: Uri) : ExportState
    data object Failed : ExportState
}

@OptIn(UnstableApi::class)
class EditorViewModel(application: Application, val source: Uri) : AndroidViewModel(application) {

    val player: ExoPlayer = ExoPlayer.Builder(application).build().apply {
        // Exact seeks so the preview shows the real cut point, not the nearest key frame
        setSeekParameters(SeekParameters.EXACT)
        setMediaItem(MediaItem.fromUri(source))
        prepare()
    }

    /** Null while loading; stays null with [loadFailed] set if the video can't be read. */
    var info by mutableStateOf<VideoInfo?>(null)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var trimStartMs by mutableLongStateOf(0)
        private set
    var trimEndMs by mutableLongStateOf(0)
        private set
    var shortSide by mutableIntStateOf(0)
    var quality by mutableStateOf<VideoQuality?>(null)
    var removeAudio by mutableStateOf(false)
    var playbackSpeed by mutableFloatStateOf(1.0f)
    var cropRatio by mutableStateOf(CropRatio.ORIGINAL)
    var bgmUri by mutableStateOf<Uri?>(null)
    var bgmName by mutableStateOf<String?>(null)
    var exportState by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    private var exportJob: ExportJob? = null

    init {
        viewModelScope.launch {
            val loaded = readInfo(application, source)
            if (loaded == null || loaded.durationMs <= 0) {
                loadFailed = true
            } else {
                info = loaded
                trimEndMs = loaded.durationMs
            }
        }
    }

    val hasChanges: Boolean
        get() {
            val current = info ?: return false
            return trimStartMs > 0 || trimEndMs < current.durationMs || shortSide > 0 || quality != null || (removeAudio && current.hasAudio) || cropRatio != CropRatio.ORIGINAL || bgmUri != null || playbackSpeed != 1.0f
        }

    fun setBgm(uri: Uri?, name: String? = null) {
        bgmUri = uri
        bgmName = name
    }

    fun setSpeed(speed: Float) {
        playbackSpeed = speed
        player.setPlaybackSpeed(speed)
    }

    fun setTrim(startMs: Long, endMs: Long) {
        val current = info ?: return
        val (start, end) = EditorMath.clampRange(startMs, endMs, current.durationMs)
        trimStartMs = start
        trimEndMs = end
    }

    fun outputBitrate(): Int {
        val current = info ?: return 0
        val crop = EditorMath.cropEdges(current.width, current.height, cropRatio)
        return EditorMath.croppedVideoBitrate(current.width, current.height, current.bitrate, crop, shortSide, quality)
    }

    fun export() {
        val current = info ?: return
        if (exportState is ExportState.Running) return
        player.pause()
        exportState = ExportState.Running(0)
        val request = ExportRequest(
            source = source,
            startMs = trimStartMs,
            endMs = trimEndMs,
            shortSide = shortSide,
            videoBitrate = outputBitrate(),
            removeAudio = removeAudio && current.hasAudio,
            cropRatio = cropRatio,
            bgmUri = bgmUri,
            sourceWidth = current.width,
            sourceHeight = current.height,
            speed = playbackSpeed,
        )
        exportJob = VideoExporter.start(
            getApplication(),
            request,
            onProgress = { percent -> if (exportState is ExportState.Running) exportState = ExportState.Running(percent) },
            onFinished = { uri -> exportState = if (uri != null) ExportState.Done(uri) else ExportState.Failed },
        )
    }

    fun exportGif() {
        val current = info ?: return
        if (exportState is ExportState.Running) return
        player.pause()
        exportState = ExportState.Running(0)
        val job = viewModelScope.launch {
            val uri = GifExporter.createGif(
                context = getApplication(),
                source = source,
                startMs = trimStartMs,
                endMs = trimEndMs,
                onProgress = { percent ->
                    if (exportState is ExportState.Running) exportState = ExportState.Running(percent)
                }
            )
            exportState = if (uri != null) ExportState.Done(uri) else ExportState.Failed
        }
        // Cancelling stops the frame loop, which deletes the partial file, instead of letting it run on to a "done" result
        exportJob = ExportJob { job.cancel() }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        exportState = ExportState.Idle
    }

    fun dismissResult() {
        exportState = ExportState.Idle
    }

    override fun onCleared() {
        exportJob?.cancel()
        player.release()
    }

    private companion object {
        const val TAG = "EditorViewModel"

        suspend fun readInfo(context: Context, uri: Uri): VideoInfo? = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                fun int(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
                val rotation = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                var width = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                var height = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                if (rotation == 90 || rotation == 270) width = height.also { height = width }
                VideoInfo(
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                    width = width,
                    height = height,
                    bitrate = int(MediaMetadataRetriever.METADATA_KEY_BITRATE),
                    hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                )
            } catch (e: Exception) {
                Log.e(TAG, "Could not read $uri", e)
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
}
