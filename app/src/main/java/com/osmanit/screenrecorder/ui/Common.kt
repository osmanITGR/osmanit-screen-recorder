package com.osmanit.screenrecorder.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import android.util.Size
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.CaptureActivity
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.editor.EditorActivity
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.RecordingEngine
import com.osmanit.screenrecorder.recording.VideoMath
import com.osmanit.screenrecorder.recording.VideoSize
import com.osmanit.screenrecorder.settings.AudioSource
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.VideoCodec
import com.osmanit.screenrecorder.settings.VideoQuality
import com.osmanit.screenrecorder.util.DeviceCompat
import com.osmanit.screenrecorder.util.Format

fun startRecording(context: Context) = context.startActivity(CaptureActivity.recordIntent(context))

fun startScreenshot(context: Context) = context.startActivity(CaptureActivity.screenshotIntent(context))

fun sendRecorderAction(context: Context, intent: Intent) {
    runCatching { context.startService(intent) }
}

/**
 * Sends the user to the system accessibility list, the only place the in-call audio service can be switched on.
 * No app can enable it on the user's behalf, which is the point of the permission. The service's own page is
 * closed to ordinary apps, so instead the list is asked to scroll to and highlight this app's entry, which
 * the Settings app honours on most phones; where it doesn't, the plain list opens.
 */
fun openAccessibilitySettings(context: Context) {
    val intent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
    com.osmanit.screenrecorder.recording.CaptureAssist.serviceClass?.let { service ->
        val key = android.content.ComponentName(context.packageName, service).flattenToString()
        intent.putExtra(SETTINGS_HIGHLIGHT_KEY, key)
            .putExtra(SETTINGS_HIGHLIGHT_ARGS, android.os.Bundle().apply { putString(SETTINGS_HIGHLIGHT_KEY, key) })
    }
    launchOrToast(context, intent)
}

// Not public constants, but long-standing extras of the Settings app for "scroll to and highlight this row"
private const val SETTINGS_HIGHLIGHT_KEY = ":settings:fragment_args_key"
private const val SETTINGS_HIGHLIGHT_ARGS = ":settings:show_fragment_args"

fun openMedia(context: Context, uri: Uri, kind: MediaKind) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, kind.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    launchOrToast(context, intent)
}

fun shareMedia(context: Context, uri: Uri, kind: MediaKind) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(kind.mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    launchOrToast(context, Intent.createChooser(send, context.getString(R.string.action_share)))
}

fun backupMediaToCloud(context: Context, uri: Uri, kind: MediaKind) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(kind.mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    launchOrToast(context, Intent.createChooser(send, context.getString(R.string.action_cloud_backup_chooser)))
}

fun editVideo(context: Context, uri: Uri) = context.startActivity(EditorActivity.intent(context, uri))

fun openWebPage(context: Context, url: String) = launchOrToast(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** Starts [intent], or says "no app can open this" instead of crashing when the phone has none. */
internal fun launchOrToast(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.error_no_app, Toast.LENGTH_SHORT).show()
    }
}

fun screenSize(context: Context): VideoSize {
    val windowManager = context.getSystemService(WindowManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val bounds = windowManager.maximumWindowMetrics.bounds
        return VideoSize(bounds.width(), bounds.height())
    }
    val metrics = DisplayMetrics()
    @Suppress("DEPRECATION")
    windowManager.defaultDisplay.getRealMetrics(metrics)
    return VideoSize(metrics.widthPixels, metrics.heightPixels)
}

/** Rough file size per minute for these settings; the encoder may end up a little different. */
fun estimateMegabytesPerMinute(context: Context, settings: RecordingSettings): Double {
    val screen = screenSize(context)
    val size = VideoMath.scaleToShortSide(screen.width, screen.height, settings.resolution)
    val video = VideoMath.estimateBitrate(size.width, size.height, settings.frameRate, settings.quality, settings.codec)
    val internal = settings.audioSource.usesInternal && DeviceCompat.supportsInternalAudio
    val audio = when {
        internal -> RecordingEngine.audioBitrate(2)
        settings.audioSource.usesMic -> RecordingEngine.audioBitrate(1)
        else -> 0
    }
    return VideoMath.megabytesPerMinute(video, audio)
}

@Composable
fun VideoThumbnail(item: RecordingItem, modifier: Modifier = Modifier, showDuration: Boolean = true) {
    val context = LocalContext.current
    val repository = remember { RecordingsRepository(context) }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, item.uri, item.sizeBytes) {
        value = repository.thumbnail(item, Size(480, 480))?.asImageBitmap()
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Icon(
                if (item.kind == MediaKind.VIDEO) Icons.Rounded.Movie else Icons.Rounded.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
        if (showDuration && item.durationMs > 0) {
            Text(
                text = Format.duration(item.durationMs),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
fun resolutionLabel(value: Int): String =
    if (value <= 0) stringResource(R.string.resolution_native) else stringResource(R.string.resolution_value, value.toString())

@Composable
fun frameRateLabel(value: Int): String = stringResource(R.string.fps_value, value.toString())

@Composable
fun qualityLabel(value: VideoQuality): String = stringResource(
    when (value) {
        VideoQuality.LOW -> R.string.quality_low
        VideoQuality.MEDIUM -> R.string.quality_medium
        VideoQuality.HIGH -> R.string.quality_high
        VideoQuality.ULTRA -> R.string.quality_ultra
    }
)

@Composable
fun codecLabel(value: VideoCodec): String = stringResource(
    when (value) {
        VideoCodec.H264 -> R.string.codec_h264
        VideoCodec.HEVC -> R.string.codec_hevc
    }
)

@Composable
fun audioSourceLabel(value: AudioSource): String = stringResource(
    when (value) {
        AudioSource.NONE -> R.string.audio_none
        AudioSource.MIC -> R.string.audio_mic
        AudioSource.INTERNAL -> R.string.audio_internal
        AudioSource.BOTH -> R.string.audio_both
    }
)

@Composable
fun countdownLabel(seconds: Int): String =
    if (seconds <= 0) stringResource(R.string.countdown_off) else LocalContext.current.resources.getQuantityString(R.plurals.seconds_value, seconds, seconds)

@Composable
fun orientationLabel(value: com.osmanit.screenrecorder.settings.OrientationLock): String = stringResource(
    when (value) {
        com.osmanit.screenrecorder.settings.OrientationLock.AUTO -> R.string.orientation_auto
        com.osmanit.screenrecorder.settings.OrientationLock.PORTRAIT -> R.string.orientation_portrait
        com.osmanit.screenrecorder.settings.OrientationLock.LANDSCAPE -> R.string.orientation_landscape
    }
)

@Composable
fun maxDurationLabel(minutes: Int): String = stringResource(
    when (minutes) {
        0 -> R.string.max_duration_off
        15 -> R.string.max_duration_15m
        30 -> R.string.max_duration_30m
        60 -> R.string.max_duration_1h
        120 -> R.string.max_duration_2h
        else -> R.string.max_duration_off
    }
)

@Composable
fun facecamShapeLabel(value: com.osmanit.screenrecorder.settings.FacecamShape): String = stringResource(
    when (value) {
        com.osmanit.screenrecorder.settings.FacecamShape.CIRCLE -> R.string.shape_circle
        com.osmanit.screenrecorder.settings.FacecamShape.ROUNDED_RECT -> R.string.shape_rounded_rect
        com.osmanit.screenrecorder.settings.FacecamShape.SQUARE -> R.string.shape_square
    }
)

@Composable
fun micBoostLabel(boostDb: Int): String = stringResource(
    when (boostDb) {
        0 -> R.string.boost_none
        3 -> R.string.boost_3db
        6 -> R.string.boost_6db
        12 -> R.string.boost_12db
        else -> R.string.boost_none
    }
)

@Composable
fun watermarkPositionLabel(value: com.osmanit.screenrecorder.settings.WatermarkPosition): String = stringResource(
    when (value) {
        com.osmanit.screenrecorder.settings.WatermarkPosition.TOP_LEFT -> R.string.pos_top_left
        com.osmanit.screenrecorder.settings.WatermarkPosition.TOP_RIGHT -> R.string.pos_top_right
        com.osmanit.screenrecorder.settings.WatermarkPosition.BOTTOM_LEFT -> R.string.pos_bottom_left
        com.osmanit.screenrecorder.settings.WatermarkPosition.BOTTOM_RIGHT -> R.string.pos_bottom_right
    }
)
