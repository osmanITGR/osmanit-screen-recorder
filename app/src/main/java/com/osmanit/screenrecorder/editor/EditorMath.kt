package com.osmanit.screenrecorder.editor

import com.osmanit.screenrecorder.recording.VideoMath
import com.osmanit.screenrecorder.recording.VideoSize
import com.osmanit.screenrecorder.settings.VideoCodec
import com.osmanit.screenrecorder.settings.VideoQuality
import kotlin.math.min
import kotlin.math.roundToInt

/** Pure calculations behind the editor's options and size estimate. */
object EditorMath {

    const val MIN_CLIP_MS = 1_000L
    private const val AUDIO_BITRATE = 128_000

    /** Short-side choices smaller than the source; 0 means keep the original size. */
    fun resolutionOptions(width: Int, height: Int): List<Int> =
        listOf(0) + listOf(1080, 720, 480).filter { it < min(width, height) }

    fun outputSize(width: Int, height: Int, shortSide: Int): VideoSize =
        VideoMath.scaleToShortSide(width, height, shortSide)

    /**
     * Video bitrate for the export. With [quality] null the source's bitrate is kept, scaled down with the pixel
     * count when the resolution shrinks, so "original quality" doesn't inflate a smaller video.
     */
    fun videoBitrate(width: Int, height: Int, sourceBitrate: Int, shortSide: Int, quality: VideoQuality?, frameRate: Int = 30): Int {
        val size = outputSize(width, height, shortSide)
        if (quality != null) return VideoMath.estimateBitrate(size.width, size.height, frameRate, quality, VideoCodec.H264)
        if (sourceBitrate <= 0) return VideoMath.estimateBitrate(size.width, size.height, frameRate, VideoQuality.HIGH, VideoCodec.H264)
        val pixelRatio = size.width.toDouble() * size.height / (width.toDouble() * height)
        return (sourceBitrate * pixelRatio).toInt().coerceAtLeast(VideoMath.MIN_BITRATE)
    }

    fun estimatedBytes(durationMs: Long, videoBitrate: Int, withAudio: Boolean): Long {
        val totalBitrate = videoBitrate.toLong() + if (withAudio) AUDIO_BITRATE else 0
        return totalBitrate * durationMs / 8_000
    }

    /** Crop window in normalized device coordinates (-1..1), the form Media3's Crop effect takes. */
    data class CropEdges(val left: Float, val right: Float, val bottom: Float, val top: Float)

    /**
     * The largest centred window of a [width] x [height] frame that has the aspect ratio of [ratio], or null to keep
     * the frame as is. The window depends on the source shape: a portrait phone video cropped to 16:9 keeps its full
     * width and a thin horizontal band, not a fixed fraction of both sides.
     */
    fun cropEdges(width: Int, height: Int, ratio: CropRatio): CropEdges? {
        val target = when (ratio) {
            CropRatio.ORIGINAL -> return null
            CropRatio.RATIO_16_9 -> 16f / 9f
            CropRatio.RATIO_9_16 -> 9f / 16f
            CropRatio.RATIO_1_1 -> 1f
        }
        if (width <= 0 || height <= 0) return null
        val source = width.toFloat() / height
        return if (source > target) {
            val half = target / source
            CropEdges(-half, half, -1f, 1f)
        } else {
            val half = source / target
            CropEdges(-1f, 1f, -half, half)
        }
    }

    /** Size of the picture left after [crop] (null = uncropped). */
    fun croppedSize(width: Int, height: Int, crop: CropEdges?): VideoSize {
        if (crop == null) return VideoSize(width, height)
        return VideoSize(
            (width * (crop.right - crop.left) / 2f).roundToInt(),
            (height * (crop.top - crop.bottom) / 2f).roundToInt(),
        )
    }

    /** True when [shortSide] actually shrinks the cropped picture; it is never scaled up past its own size. */
    fun needsResize(width: Int, height: Int, crop: CropEdges?, shortSide: Int): Boolean {
        if (shortSide <= 0) return false
        val cropped = croppedSize(width, height, crop)
        return shortSide < min(cropped.width, cropped.height)
    }

    /** [videoBitrate] for the cropped picture: a smaller frame needs proportionally fewer bits. */
    fun croppedVideoBitrate(width: Int, height: Int, sourceBitrate: Int, crop: CropEdges?, shortSide: Int, quality: VideoQuality?): Int {
        val cropped = croppedSize(width, height, crop)
        if (cropped.width <= 0 || cropped.height <= 0) return videoBitrate(width, height, sourceBitrate, shortSide, quality)
        val areaRatio = cropped.width.toDouble() * cropped.height / (width.toDouble() * height)
        return videoBitrate(cropped.width, cropped.height, (sourceBitrate * areaRatio).toInt(), shortSide, quality)
    }

    /** Keeps a trim range valid: inside the video and at least [MIN_CLIP_MS] long (or the whole video if shorter). */
    fun clampRange(startMs: Long, endMs: Long, durationMs: Long): Pair<Long, Long> {
        if (durationMs <= MIN_CLIP_MS) return 0L to durationMs
        val end = endMs.coerceIn(MIN_CLIP_MS, durationMs)
        val start = startMs.coerceIn(0, end - MIN_CLIP_MS)
        return start to end
    }
}
