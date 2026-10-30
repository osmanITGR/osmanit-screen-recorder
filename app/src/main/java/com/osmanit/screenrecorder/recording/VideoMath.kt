package com.osmanit.screenrecorder.recording

import com.osmanit.screenrecorder.settings.VideoCodec
import com.osmanit.screenrecorder.settings.VideoQuality
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class VideoSize(val width: Int, val height: Int)

object VideoMath {

    const val MIN_BITRATE = 1_000_000
    const val MAX_BITRATE = 80_000_000

    /**
     * Scales the screen so its short side becomes [targetShortSide] (0 = native size), never upscaling and
     * rounding both sides down to a multiple of [alignment]. "1080p" therefore means 1080 px wide in portrait.
     */
    fun scaleToShortSide(screenWidth: Int, screenHeight: Int, targetShortSide: Int, alignment: Int = 2): VideoSize {
        val shortSide = min(screenWidth, screenHeight)
        val scale = if (targetShortSide <= 0 || targetShortSide >= shortSide) 1.0 else targetShortSide.toDouble() / shortSide
        return VideoSize(
            alignDown((screenWidth * scale).roundToInt(), alignment),
            alignDown((screenHeight * scale).roundToInt(), alignment),
        )
    }

    fun alignDown(value: Int, alignment: Int): Int = max(alignment, value / alignment * alignment)

    /** Short sides to try, best first, when an encoder can't handle the preferred one. */
    fun fallbackShortSides(preferred: Int): List<Int> =
        (listOf(preferred) + listOf(1440, 1080, 720, 540, 480, 360))
            .filter { preferred <= 0 || it <= preferred }
            .distinct()

    /**
     * Bits per second for screen content. Grows sub-linearly with frame rate because extra frames of mostly
     * static UI compress very well; HEVC needs roughly two thirds of the H.264 bitrate for the same quality.
     */
    fun estimateBitrate(width: Int, height: Int, frameRate: Int, quality: VideoQuality, codec: VideoCodec): Int {
        val base = width.toLong() * height * 30 * quality.bitsPerPixel
        val fpsFactor = (frameRate / 30.0).pow(0.75)
        val codecFactor = if (codec == VideoCodec.HEVC) 0.65 else 1.0
        return (base * fpsFactor * codecFactor).roundToLong()
            .coerceIn(MIN_BITRATE.toLong(), MAX_BITRATE.toLong())
            .toInt()
    }

    fun megabytesPerMinute(videoBitrate: Int, audioBitrate: Int): Double =
        (videoBitrate.toLong() + audioBitrate) * 60.0 / 8 / 1_000_000
}
