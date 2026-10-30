package com.osmanit.screenrecorder.settings

import android.os.Bundle
import androidx.core.os.bundleOf

enum class AudioSource {
    NONE, MIC, INTERNAL, BOTH;

    val usesMic: Boolean get() = this == MIC || this == BOTH
    val usesInternal: Boolean get() = this == INTERNAL || this == BOTH
}

enum class VideoCodec(val mimeType: String) {
    H264("video/avc"),
    HEVC("video/hevc"),
}

enum class OrientationLock {
    AUTO, PORTRAIT, LANDSCAPE;
}

enum class WatermarkPosition {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;
}

enum class FacecamShape {
    CIRCLE, ROUNDED_RECT, SQUARE;
}

enum class CallRecordRule {
    ALL, UNKNOWN_ONLY, MANUAL;
}

/** Bits spent per pixel per frame at 30 fps; see [com.osmanit.screenrecorder.recording.VideoMath.estimateBitrate]. */
enum class VideoQuality(val bitsPerPixel: Double) {
    LOW(0.05),
    MEDIUM(0.09),
    HIGH(0.15),
    ULTRA(0.24),
}

data class RecordingSettings(
    /** Target length of the video's short side in pixels; 0 keeps the screen's native size. */
    val resolution: Int = 1080,
    val frameRate: Int = 30,
    val quality: VideoQuality = VideoQuality.HIGH,
    val codec: VideoCodec = VideoCodec.H264,
    /**
     * Keeps a game running beside the recording smooth: the frame size is what the encoder handles comfortably
     * rather than the most it can do, and the facecam runs at a lower frame rate.
     */
    val gameMode: Boolean = true,
    val audioSource: AudioSource = AudioSource.BOTH,
    /** Percent, 100 = unchanged. */
    val micVolume: Int = 100,
    val internalVolume: Int = 100,
    val noiseSuppression: Boolean = true,
    val countdownSeconds: Int = 3,
    val floatingBubble: Boolean = true,
    /** Between uses the bubble shrinks to a small dot, so it barely shows in the video. */
    val bubbleShrinks: Boolean = true,
    val shakeToStop: Boolean = false,
    val stopOnScreenOff: Boolean = false,
    val facecamOnStart: Boolean = false,
    val facecamFrontCamera: Boolean = true,
    val orientationLock: OrientationLock = OrientationLock.AUTO,
    val maxDurationMinutes: Int = 0,
    val captureSingleApp: Boolean = false,
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val watermarkOpacity: Int = 80,
    val facecamShape: FacecamShape = FacecamShape.CIRCLE,
    val facecamBorderColor: Int = 0xFFFFFFFF.toInt(),
    val micBoostDb: Int = 0,
    val bluetoothMicEnabled: Boolean = true,
    val callRecordRule: CallRecordRule = CallRecordRule.ALL,
    val rtmpEnabled: Boolean = false,
    val rtmpUrl: String = "",
    val rtmpStreamKey: String = "",
    /** Frame shape while live; landscape fills YouTube and Facebook players, which a portrait frame would only pillarbox. */
    val rtmpOrientation: OrientationLock = OrientationLock.LANDSCAPE,
) {
    fun toBundle(): Bundle = bundleOf(
        KEY_RESOLUTION to resolution,
        KEY_FRAME_RATE to frameRate,
        KEY_QUALITY to quality.name,
        KEY_GAME_MODE to gameMode,
        KEY_CODEC to codec.name,
        KEY_AUDIO_SOURCE to audioSource.name,
        KEY_MIC_VOLUME to micVolume,
        KEY_INTERNAL_VOLUME to internalVolume,
        KEY_NOISE_SUPPRESSION to noiseSuppression,
        KEY_COUNTDOWN to countdownSeconds,
        KEY_FLOATING_BUBBLE to floatingBubble,
        KEY_BUBBLE_SHRINKS to bubbleShrinks,
        KEY_SHAKE_TO_STOP to shakeToStop,
        KEY_STOP_ON_SCREEN_OFF to stopOnScreenOff,
        KEY_FACECAM_ON_START to facecamOnStart,
        KEY_FACECAM_FRONT to facecamFrontCamera,
        KEY_ORIENTATION_LOCK to orientationLock.name,
        KEY_MAX_DURATION to maxDurationMinutes,
        KEY_CAPTURE_SINGLE_APP to captureSingleApp,
        KEY_WATERMARK_ENABLED to watermarkEnabled,
        KEY_WATERMARK_TEXT to watermarkText,
        KEY_WATERMARK_POSITION to watermarkPosition.name,
        KEY_WATERMARK_OPACITY to watermarkOpacity,
        KEY_FACECAM_SHAPE to facecamShape.name,
        KEY_FACECAM_BORDER_COLOR to facecamBorderColor,
        KEY_MIC_BOOST_DB to micBoostDb,
        KEY_BLUETOOTH_MIC to bluetoothMicEnabled,
        KEY_CALL_RECORD_RULE to callRecordRule.name,
        KEY_RTMP_ENABLED to rtmpEnabled,
        KEY_RTMP_URL to rtmpUrl,
        KEY_RTMP_STREAM_KEY to rtmpStreamKey,
        KEY_RTMP_ORIENTATION to rtmpOrientation.name,
    )

    companion object {
        val RESOLUTION_OPTIONS = listOf(0, 1440, 1080, 720, 480)
        val FRAME_RATE_OPTIONS = listOf(24, 30, 60, 90, 120)
        val COUNTDOWN_OPTIONS = listOf(0, 3, 5, 10)
        val MAX_DURATION_OPTIONS = listOf(0, 15, 30, 60, 120)
        val MIC_BOOST_OPTIONS = listOf(0, 3, 6, 12)

        private const val KEY_RESOLUTION = "resolution"
        private const val KEY_FRAME_RATE = "frame_rate"
        private const val KEY_QUALITY = "quality"
        private const val KEY_GAME_MODE = "game_mode"
        private const val KEY_CODEC = "codec"
        private const val KEY_AUDIO_SOURCE = "audio_source"
        private const val KEY_MIC_VOLUME = "mic_volume"
        private const val KEY_INTERNAL_VOLUME = "internal_volume"
        private const val KEY_NOISE_SUPPRESSION = "noise_suppression"
        private const val KEY_COUNTDOWN = "countdown"
        private const val KEY_FLOATING_BUBBLE = "floating_bubble"
        private const val KEY_BUBBLE_SHRINKS = "bubble_shrinks"
        private const val KEY_SHAKE_TO_STOP = "shake_to_stop"
        private const val KEY_STOP_ON_SCREEN_OFF = "stop_on_screen_off"
        private const val KEY_FACECAM_ON_START = "facecam_on_start"
        private const val KEY_FACECAM_FRONT = "facecam_front"
        private const val KEY_ORIENTATION_LOCK = "orientation_lock"
        private const val KEY_MAX_DURATION = "max_duration"
        private const val KEY_CAPTURE_SINGLE_APP = "capture_single_app"
        private const val KEY_WATERMARK_ENABLED = "watermark_enabled"
        private const val KEY_WATERMARK_TEXT = "watermark_text"
        private const val KEY_WATERMARK_POSITION = "watermark_position"
        private const val KEY_WATERMARK_OPACITY = "watermark_opacity"
        private const val KEY_FACECAM_SHAPE = "facecam_shape"
        private const val KEY_FACECAM_BORDER_COLOR = "facecam_border_color"
        private const val KEY_MIC_BOOST_DB = "mic_boost_db"
        private const val KEY_BLUETOOTH_MIC = "bluetooth_mic"
        private const val KEY_CALL_RECORD_RULE = "call_record_rule"
        private const val KEY_RTMP_ENABLED = "rtmp_enabled"
        private const val KEY_RTMP_URL = "rtmp_url"
        private const val KEY_RTMP_STREAM_KEY = "rtmp_stream_key"
        private const val KEY_RTMP_ORIENTATION = "rtmp_orientation"

        fun fromBundle(bundle: Bundle): RecordingSettings {
            val defaults = RecordingSettings()
            return RecordingSettings(
                resolution = bundle.getInt(KEY_RESOLUTION, defaults.resolution),
                frameRate = bundle.getInt(KEY_FRAME_RATE, defaults.frameRate),
                quality = enumOrDefault(bundle.getString(KEY_QUALITY), defaults.quality),
                gameMode = bundle.getBoolean(KEY_GAME_MODE, defaults.gameMode),
                codec = enumOrDefault(bundle.getString(KEY_CODEC), defaults.codec),
                audioSource = enumOrDefault(bundle.getString(KEY_AUDIO_SOURCE), defaults.audioSource),
                micVolume = bundle.getInt(KEY_MIC_VOLUME, defaults.micVolume),
                internalVolume = bundle.getInt(KEY_INTERNAL_VOLUME, defaults.internalVolume),
                noiseSuppression = bundle.getBoolean(KEY_NOISE_SUPPRESSION, defaults.noiseSuppression),
                countdownSeconds = bundle.getInt(KEY_COUNTDOWN, defaults.countdownSeconds),
                floatingBubble = bundle.getBoolean(KEY_FLOATING_BUBBLE, defaults.floatingBubble),
                bubbleShrinks = bundle.getBoolean(KEY_BUBBLE_SHRINKS, defaults.bubbleShrinks),
                shakeToStop = bundle.getBoolean(KEY_SHAKE_TO_STOP, defaults.shakeToStop),
                stopOnScreenOff = bundle.getBoolean(KEY_STOP_ON_SCREEN_OFF, defaults.stopOnScreenOff),
                facecamOnStart = bundle.getBoolean(KEY_FACECAM_ON_START, defaults.facecamOnStart),
                facecamFrontCamera = bundle.getBoolean(KEY_FACECAM_FRONT, defaults.facecamFrontCamera),
                orientationLock = enumOrDefault(bundle.getString(KEY_ORIENTATION_LOCK), defaults.orientationLock),
                maxDurationMinutes = bundle.getInt(KEY_MAX_DURATION, defaults.maxDurationMinutes),
                captureSingleApp = bundle.getBoolean(KEY_CAPTURE_SINGLE_APP, defaults.captureSingleApp),
                watermarkEnabled = bundle.getBoolean(KEY_WATERMARK_ENABLED, defaults.watermarkEnabled),
                watermarkText = bundle.getString(KEY_WATERMARK_TEXT, defaults.watermarkText),
                watermarkPosition = enumOrDefault(bundle.getString(KEY_WATERMARK_POSITION), defaults.watermarkPosition),
                watermarkOpacity = bundle.getInt(KEY_WATERMARK_OPACITY, defaults.watermarkOpacity),
                facecamShape = enumOrDefault(bundle.getString(KEY_FACECAM_SHAPE), defaults.facecamShape),
                facecamBorderColor = bundle.getInt(KEY_FACECAM_BORDER_COLOR, defaults.facecamBorderColor),
                micBoostDb = bundle.getInt(KEY_MIC_BOOST_DB, defaults.micBoostDb),
                bluetoothMicEnabled = bundle.getBoolean(KEY_BLUETOOTH_MIC, defaults.bluetoothMicEnabled),
                callRecordRule = enumOrDefault(bundle.getString(KEY_CALL_RECORD_RULE), defaults.callRecordRule),
                rtmpEnabled = bundle.getBoolean(KEY_RTMP_ENABLED, defaults.rtmpEnabled),
                rtmpUrl = bundle.getString(KEY_RTMP_URL, defaults.rtmpUrl),
                rtmpStreamKey = bundle.getString(KEY_RTMP_STREAM_KEY, defaults.rtmpStreamKey),
                rtmpOrientation = enumOrDefault(bundle.getString(KEY_RTMP_ORIENTATION), defaults.rtmpOrientation),
            )
        }
    }
}

inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
