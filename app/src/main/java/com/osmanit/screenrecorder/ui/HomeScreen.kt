package com.osmanit.screenrecorder.ui

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.GoldDeep
import com.osmanit.screenrecorder.theme.GoldLight
import com.osmanit.screenrecorder.theme.Hairline
import com.osmanit.screenrecorder.theme.Midnight
import com.osmanit.screenrecorder.theme.NavySurface
import com.osmanit.screenrecorder.theme.NavySurfaceHigh
import com.osmanit.screenrecorder.theme.NavySurfaceHighest
import com.osmanit.screenrecorder.util.OsmanIT
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.CaptureAssist
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.RecorderService
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.SettingsRepository
import com.osmanit.screenrecorder.theme.PausedAmber
import com.osmanit.screenrecorder.theme.RecordRed
import com.osmanit.screenrecorder.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@Composable
fun HomeScreen(onOpenSettings: () -> Unit, onOpenRecordings: () -> Unit) {
    val context = LocalContext.current
    val state by RecorderStateHolder.state.collectAsStateWithLifecycle()
    val settingsRepository = remember { SettingsRepository(context) }
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val elapsedMs = rememberElapsedMs(state)
    val recording = state as? RecorderState.Recording
    val scope = rememberCoroutineScope()
    // Saveable: turning the phone mustn't close the dialog halfway through typing a stream key
    var liveStreamDialogOpen by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = OsmanIT.BRAND_NAME.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(brush = GoldBrush, letterSpacing = 3.sp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        RecordButton(
            state = state,
            onClick = {
                when (state) {
                    RecorderState.Idle -> startRecording(context)
                    is RecorderState.Recording, is RecorderState.Countdown -> sendRecorderAction(context, RecorderService.stopIntent(context))
                    RecorderState.Starting, RecorderState.Saving -> Unit
                }
            },
        )
        Text(statusText(state), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Kept on screen while recording too, so the app's own features show up in a recorded walkthrough
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            PremiumActionButton(
                icon = Icons.Rounded.PhotoCamera,
                text = stringResource(R.string.action_screenshot),
                onClick = {
                    when (state) {
                        RecorderState.Idle -> startScreenshot(context)
                        // A second screen-capture request would end the running recording; grab a frame from it instead
                        is RecorderState.Recording -> sendRecorderAction(context, RecorderService.captureFrameIntent(context))
                        RecorderState.Starting, is RecorderState.Countdown, RecorderState.Saving -> Unit
                    }
                },
                modifier = Modifier.weight(1f),
            )
            val isLiveOn = settings?.rtmpEnabled == true
            PremiumActionButton(
                icon = Icons.Rounded.LiveTv,
                text = if (isLiveOn) stringResource(R.string.live_streaming_on) else stringResource(R.string.action_live_stream),
                onClick = { liveStreamDialogOpen = true },
                accent = if (isLiveOn) RecordRed else null,
                modifier = Modifier.weight(1f),
            )
        }
        if (recording != null) {
            Text(
                text = Format.duration(elapsedMs),
                style = MaterialTheme.typography.displaySmall,
                color = if (recording.isPaused) PausedAmber else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(16.dp))
            RecordingControls(isPaused = recording.isPaused)
            // What this recording started with; a change saved mid-recording only applies to the next one
            val sessionSettings = remember(recording.startedAtMs, settings != null) { settings }
            sessionSettings?.let {
                Spacer(Modifier.height(12.dp))
                LiveStatusBanner(it)
            }
        }

        Spacer(Modifier.height(28.dp))
        settings?.let { SetupCard(it, onOpenSettings) }
        Spacer(Modifier.height(16.dp))
        Edition.homeNotice?.invoke()
        LatestRecordingCard(onOpenRecordings)
        // Premium only: buying or renewing call audio, just above the tips
        Edition.homeOffer?.invoke()
        TipsCard()
    }

    if (liveStreamDialogOpen && settings != null) {
        val current = settings!!
        LiveStreamDialog(
            appliesToNextRecording = state != RecorderState.Idle,
            currentEnabled = current.rtmpEnabled,
            currentUrl = current.rtmpUrl,
            currentKey = current.rtmpStreamKey,
            currentOrientation = current.rtmpOrientation,
            onDismiss = { liveStreamDialogOpen = false },
            onSave = { enabled, url, key, orientation ->
                scope.launch {
                    settingsRepository.update { it.copy(rtmpEnabled = enabled, rtmpUrl = url, rtmpStreamKey = key, rtmpOrientation = orientation) }
                }
                liveStreamDialogOpen = false
            }
        )
    }
}

@Composable
private fun rememberElapsedMs(state: RecorderState): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state) {
        now = SystemClock.elapsedRealtime()
        while (state is RecorderState.Recording && !state.isPaused) {
            delay(200)
            now = SystemClock.elapsedRealtime()
        }
    }
    return (state as? RecorderState.Recording)?.elapsedMs(now) ?: 0L
}

@Composable
private fun statusText(state: RecorderState): String = stringResource(
    when (state) {
        RecorderState.Idle -> R.string.status_ready
        is RecorderState.Countdown -> R.string.status_countdown
        RecorderState.Starting -> R.string.status_starting
        is RecorderState.Recording -> if (state.isPaused) R.string.status_paused else R.string.status_recording
        RecorderState.Saving -> R.string.status_saving
    }
)

/**
 * The hero control, drawn after the app icon: a red record light set in a dark lens with a gold ring and the two
 * gold side marks. While recording, the glow breathes; at rest it stays still so the screen costs no battery.
 */
@Composable
private fun RecordButton(state: RecorderState, onClick: () -> Unit) {
    val recording = state as? RecorderState.Recording
    val color by animateColorAsState(if (recording?.isPaused == true) PausedAmber else RecordRed, label = "recordColor")
    val description = stringResource(if (state == RecorderState.Idle) R.string.action_start_recording else R.string.action_stop)
    val live = recording != null && !recording.isPaused
    val glow = if (live) {
        rememberInfiniteTransition(label = "glow").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "glowStrength",
        ).value
    } else {
        0.7f
    }

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(260.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color.copy(alpha = 0.42f * glow), Color.Transparent)),
                        radius = size.minDimension / 2,
                    )
                }
        )
        Canvas(Modifier.size(238.dp)) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Gold.copy(alpha = 0.85f), startAngle = 160f, sweepAngle = 40f, useCenter = false, style = stroke)
            drawArc(Gold.copy(alpha = 0.85f), startAngle = -20f, sweepAngle = 40f, useCenter = false, style = stroke)
        }
        Box(
            Modifier
                .size(196.dp)
                .border(BorderStroke(3.dp, Brush.sweepGradient(listOf(GoldLight, GoldDeep, Gold, GoldDeep, GoldLight))), CircleShape)
                .padding(8.dp)
                .border(1.dp, Hairline, CircleShape)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(NavySurfaceHighest, Midnight)))
        )
        Surface(
            onClick = onClick,
            enabled = state != RecorderState.Starting && state != RecorderState.Saving,
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier
                .size(124.dp)
                .semantics { contentDescription = description },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.radialGradient(listOf(lerp(color, Color.White, 0.25f), color, lerp(color, Color.Black, 0.35f)))),
            ) {
                when (state) {
                    RecorderState.Idle -> Icon(Icons.Rounded.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                    is RecorderState.Countdown -> Text(
                        text = NumberFormat.getInstance().format(state.secondsLeft),
                        color = Color.White,
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    RecorderState.Starting, RecorderState.Saving -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(48.dp))
                    is RecorderState.Recording -> Icon(Icons.Rounded.Stop, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
                }
            }
        }
    }
}

/** A frosted pill button with a gold edge; [accent] replaces the gold when the action is switched on. */
@Composable
private fun PremiumActionButton(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier, accent: Color? = null) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (accent != null) SolidColor(accent) else GoldBrush),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (accent != null) accent.copy(alpha = 0.16f) else NavySurface.copy(alpha = 0.75f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = accent ?: Gold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// The stream is wired up when the recording starts, so mid-recording this only reports what's happening
@Composable
private fun LiveStatusBanner(settings: RecordingSettings) {
    val isLive = settings.rtmpEnabled && settings.rtmpUrl.isNotBlank()
    val accent = if (isLive) RecordRed else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isLive) RecordRed.copy(alpha = 0.14f) else NavySurface.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isLive) {
                    stringResource(R.string.live_status_streaming, Uri.parse(settings.rtmpUrl).host ?: settings.rtmpUrl)
                } else {
                    stringResource(R.string.live_status_off)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun RecordingControls(isPaused: Boolean) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PremiumActionButton(
            icon = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
            text = stringResource(if (isPaused) R.string.action_resume else R.string.action_pause),
            onClick = {
                sendRecorderAction(context, if (isPaused) RecorderService.resumeIntent(context) else RecorderService.pauseIntent(context))
            },
        )
        Button(
            onClick = { sendRecorderAction(context, RecorderService.stopIntent(context)) },
            modifier = Modifier.height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RecordRed, contentColor = Color.White),
        ) {
            Icon(Icons.Rounded.Stop, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_stop))
        }
    }
}

@Composable
private fun CardTitle(icon: ImageVector, title: String, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Gold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupCard(settings: RecordingSettings, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val megabytesPerMinute = remember(settings) { estimateMegabytesPerMinute(context, settings) }
    PremiumCard(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            CardTitle(Icons.Rounded.Tune, stringResource(R.string.home_setup_title)) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Gold)
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoPill(Icons.Rounded.HighQuality, resolutionLabel(settings.resolution))
                InfoPill(Icons.Rounded.Speed, frameRateLabel(settings.frameRate))
                InfoPill(Icons.Rounded.Movie, codecLabel(settings.codec))
                InfoPill(Icons.Rounded.GraphicEq, audioSourceLabel(settings.audioSource))
                if (settings.countdownSeconds > 0) InfoPill(Icons.Rounded.Timer, countdownLabel(settings.countdownSeconds))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.estimate_per_minute, String.format(Locale.getDefault(), "%.0f", megabytesPerMinute)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings.audioSource.usesInternal) {
                Text(
                    text = stringResource(R.string.home_internal_audio_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Said before the recording, not only after a silent one comes out: this edition can't record calls
            if (CaptureAssist.explainsInCallLimit && settings.audioSource.usesMic) {
                Text(
                    text = stringResource(R.string.home_in_call_audio_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoPill(icon: ImageVector, text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = NavySurfaceHigh,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = Gold)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun LatestRecordingCard(onOpenRecordings: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { RecordingsRepository(context) }
    val changes = rememberMediaStoreChanges()
    var latest by remember { mutableStateOf<RecordingItem?>(null) }
    LaunchedEffect(changes) {
        if (changes > 0) delay(400) // MediaStore fires in bursts while a file is finalized
        latest = repository.load(MediaKind.VIDEO).firstOrNull()
    }
    val item = latest ?: return

    PremiumCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 14.dp)) {
            CardTitle(Icons.Rounded.VideoLibrary, stringResource(R.string.home_latest_title)) {
                TextButton(onClick = onOpenRecordings) { Text(stringResource(R.string.home_see_all)) }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                VideoThumbnail(
                    item = item,
                    showDuration = false,
                    modifier = Modifier
                        .size(width = 96.dp, height = 64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Hairline, RoundedCornerShape(14.dp))
                        .clickable { openMedia(context, item.uri, item.kind) },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = "${Format.duration(item.durationMs)} • ${Format.size(item.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { editVideo(context, item.uri) }) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = stringResource(R.string.action_edit), tint = Gold)
                }
                IconButton(onClick = { shareMedia(context, item.uri, item.kind) }) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share), tint = Gold)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun TipsCard() {
    PremiumCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardTitle(Icons.Rounded.Lightbulb, stringResource(R.string.tips_title))
            listOf(R.string.tip_tile, R.string.tip_calls, R.string.tip_bubble, R.string.tip_notification, R.string.tip_edit, R.string.tip_secure, R.string.tip_shake).forEach { tip ->
                Row {
                    Box(
                        Modifier
                            .padding(top = 8.dp, end = 10.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(Gold)
                    )
                    Text(stringResource(tip), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
