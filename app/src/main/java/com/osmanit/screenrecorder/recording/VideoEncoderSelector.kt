package com.osmanit.screenrecorder.recording

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.VideoCodec

data class VideoEncoderSpec(
    val codecName: String,
    val codec: VideoCodec,
    val size: VideoSize,
    val frameRate: Int,
    val bitrate: Int,
    /** Highest level this encoder offers for H.264 High profile, or null when it has none (or for HEVC). */
    val avcHighLevel: Int? = null,
)

object VideoEncoderSelector {

    private const val MIN_FRAME_RATE = 15

    // Older encoders often under-report their size alignment and produce green or skewed frames off a 16 px grid
    private val minAlignment = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) 2 else 16

    /**
     * Encoder configurations to try in order. Size matters most, then the preferred codec, then hardware encoders.
     * Software encoders are only offered when a codec has no hardware encoder, since they can't keep up in real time.
     */
    fun candidates(screenWidth: Int, screenHeight: Int, settings: RecordingSettings): List<VideoEncoderSpec> {
        val codecs = if (settings.codec == VideoCodec.HEVC) listOf(VideoCodec.HEVC, VideoCodec.H264) else listOf(VideoCodec.H264)
        val encodersByCodec = codecs.associateWith { surfaceEncoders(it) }
        val result = mutableListOf<VideoEncoderSpec>()
        val seen = HashSet<Pair<String, VideoSize>>()
        for (shortSide in VideoMath.fallbackShortSides(settings.resolution)) {
            for (codec in codecs) {
                for (info in encodersByCodec.getValue(codec)) {
                    val video = info.getCapabilitiesForType(codec.mimeType).videoCapabilities ?: continue
                    val alignment = maxOf(minAlignment, video.widthAlignment, video.heightAlignment)
                    val size = VideoMath.scaleToShortSide(screenWidth, screenHeight, shortSide, alignment)
                    if (!seen.add(info.name to size) || !video.isSizeSupported(size.width, size.height)) continue
                    val maxFrameRate = video.getSupportedFrameRatesFor(size.width, size.height).upper.toInt()
                    val frameRate = settings.frameRate.coerceAtMost(maxFrameRate).coerceAtLeast(MIN_FRAME_RATE)
                    val bitrate = VideoMath.estimateBitrate(size.width, size.height, frameRate, settings.quality, codec)
                        .coerceIn(video.bitrateRange.lower, video.bitrateRange.upper)
                    val highLevel = if (codec == VideoCodec.H264) {
                        info.getCapabilitiesForType(codec.mimeType).profileLevels
                            .filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }
                            .maxOfOrNull { it.level }
                    } else {
                        null
                    }
                    result += VideoEncoderSpec(info.name, codec, size, frameRate, bitrate, highLevel)
                }
            }
        }
        return result
    }

    fun isSupported(codec: VideoCodec): Boolean = surfaceEncoders(codec).isNotEmpty()

    /**
     * Largest short side, up to [preferred], that an H.264 hardware encoder says it can encode at [frameRate] in real
     * time, judged by the middle of the frame rates the device measured for it. A live stream can't fall behind the
     * way a recording quietly can: on a mid-range chip a full-size 2400 px frame leaves the encoder at its limit, and
     * the camera and network work of a live tip it over, so frames drop and the whole phone slows down.
     */
    fun realtimeShortSide(screenWidth: Int, screenHeight: Int, frameRate: Int, preferred: Int): Int {
        val mime = VideoCodec.H264.mimeType
        val encoders = surfaceEncoders(VideoCodec.H264)
        val sides = VideoMath.fallbackShortSides(preferred)
        for (shortSide in sides) {
            val keepsUp = encoders.any { info ->
                val video = info.getCapabilitiesForType(mime).videoCapabilities ?: return@any false
                val alignment = maxOf(minAlignment, video.widthAlignment, video.heightAlignment)
                val size = VideoMath.scaleToShortSide(screenWidth, screenHeight, shortSide, alignment)
                if (!video.isSizeSupported(size.width, size.height)) return@any false
                // No measurements published for this encoder: nothing to go on, so trust the size
                val measured = runCatching { video.getAchievableFrameRatesFor(size.width, size.height) }.getOrNull()
                    ?: return@any true
                (measured.lower + measured.upper) / 2 >= frameRate
            }
            if (keepsUp) return shortSide
        }
        return sides.last()
    }

    private fun surfaceEncoders(codec: VideoCodec): List<MediaCodecInfo> {
        val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            info.isEncoder &&
                info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) } &&
                runCatching {
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in info.getCapabilitiesForType(codec.mimeType).colorFormats
                }.getOrDefault(false)
        }
        val hardware = all.filter { it.isHardware() }
        return hardware.ifEmpty { all }
    }

    private fun MediaCodecInfo.isHardware(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isHardwareAccelerated
        } else {
            !name.startsWith("OMX.google.", ignoreCase = true) && !name.startsWith("c2.android.", ignoreCase = true)
        }
}
