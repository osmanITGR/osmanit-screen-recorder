package com.osmanit.screenrecorder.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NoiseAware
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.ads.Ads
import com.osmanit.screenrecorder.recording.CaptureAssist
import com.osmanit.screenrecorder.recording.InCallAudio
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.OutputFile
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import com.osmanit.screenrecorder.recording.VideoEncoderSelector
import com.osmanit.screenrecorder.settings.AudioSource
import com.osmanit.screenrecorder.settings.FacecamShape
import com.osmanit.screenrecorder.settings.OrientationLock
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.SettingsRepository
import com.osmanit.screenrecorder.settings.VideoCodec
import com.osmanit.screenrecorder.settings.VideoQuality
import com.osmanit.screenrecorder.settings.WatermarkPosition
import com.osmanit.screenrecorder.theme.RecordRed
import com.osmanit.screenrecorder.util.DeviceCompat
import com.osmanit.screenrecorder.util.Format
import com.osmanit.screenrecorder.util.OsmanIT
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val scope = rememberCoroutineScope()
    val loaded by repository.settings.collectAsStateWithLifecycle(initialValue = null)
    val recorderState by RecorderStateHolder.state.collectAsStateWithLifecycle()
    val adPrivacyRequired by Ads.privacyOptionsRequired.collectAsStateWithLifecycle()
    val settings = loaded ?: return

    fun update(transform: (RecordingSettings) -> RecordingSettings) {
        scope.launch { repository.update(transform) }
    }

    val hevcSupported = remember { VideoEncoderSelector.isSupported(VideoCodec.HEVC) }
    val noiseSuppressionAvailable = remember { NoiseSuppressor.isAvailable() }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var batteryUnrestricted by remember { mutableStateOf(DeviceCompat.isIgnoringBatteryOptimizations(context)) }
    var notificationsEnabled by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    var hasCameraPermission by remember { mutableStateOf(isGranted(context, Manifest.permission.CAMERA)) }
    var inCallAudioOn by remember { mutableStateOf(InCallAudio.assistEnabled(context)) }
    // Which toggle to switch on once the user returns from the overlay permission screen
    var pendingOverlayToggle by rememberSaveable { mutableStateOf<String?>(null) }
    var watermarkDialogOpen by rememberSaveable { mutableStateOf(false) }
    var inCallAudioDialogOpen by rememberSaveable { mutableStateOf(false) }
    var inCallGuideOpen by rememberSaveable { mutableStateOf(false) }
    var liveStreamDialogOpen by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        canDrawOverlays = Settings.canDrawOverlays(context)
        batteryUnrestricted = DeviceCompat.isIgnoringBatteryOptimizations(context)
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        hasCameraPermission = isGranted(context, Manifest.permission.CAMERA)
        inCallAudioOn = InCallAudio.assistEnabled(context)
        if (canDrawOverlays) {
            when (pendingOverlayToggle) {
                TOGGLE_BUBBLE -> update { it.copy(floatingBubble = true) }
                TOGGLE_FACECAM -> if (hasCameraPermission) update { it.copy(facecamOnStart = true) }
            }
        }
        pendingOverlayToggle = null
        onPauseOrDispose { }
    }

    // Android may block this one for an app installed from a file; the gate walks the user through lifting it
    val openOverlaySettings = rememberRestrictedSettingsGate(
        permissionName = stringResource(R.string.setup_overlay_title),
        isGranted = { Settings.canDrawOverlays(context) },
    ) {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
        runCatching { context.startActivity(intent) }
    }

    fun requestOverlayPermission(toggle: String) {
        pendingOverlayToggle = toggle
        openOverlaySettings()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            Toast.makeText(context, R.string.toast_camera_denied, Toast.LENGTH_LONG).show()
        } else if (Settings.canDrawOverlays(context)) {
            update { it.copy(facecamOnStart = true) }
        } else {
            requestOverlayPermission(TOGGLE_FACECAM)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.nav_settings),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        )
        if (recorderState != RecorderState.Idle) {
            Text(
                text = stringResource(R.string.settings_apply_next),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        // Under the title, where it is on screen as soon as the tab opens (at the bottom almost nobody scrolled
        // to it). The gap above and below keeps it clear of the settings so nothing is tapped by mistake - see Ads
        Ads.Banner(Modifier.padding(vertical = 12.dp))

        SectionTitle(R.string.settings_section_video)
        SwitchSetting(
            icon = Icons.Rounded.SportsEsports,
            title = stringResource(R.string.setting_game_mode),
            description = stringResource(R.string.setting_game_mode_hint),
            checked = settings.gameMode,
            onCheckedChange = { value -> update { it.copy(gameMode = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.ScreenRotation,
            title = stringResource(R.string.setting_orientation),
            options = OrientationLock.entries,
            selected = settings.orientationLock,
            label = { orientationLabel(it) },
            onSelect = { value -> update { it.copy(orientationLock = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.HighQuality,
            title = stringResource(R.string.setting_resolution),
            options = RecordingSettings.RESOLUTION_OPTIONS,
            selected = settings.resolution,
            label = { resolutionLabel(it) },
            onSelect = { value -> update { it.copy(resolution = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.Speed,
            title = stringResource(R.string.setting_frame_rate),
            options = RecordingSettings.FRAME_RATE_OPTIONS,
            selected = settings.frameRate,
            label = { frameRateLabel(it) },
            description = stringResource(R.string.setting_frame_rate_hint),
            onSelect = { value -> update { it.copy(frameRate = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.Tune,
            title = stringResource(R.string.setting_quality),
            options = VideoQuality.entries,
            selected = settings.quality,
            label = { qualityLabel(it) },
            onSelect = { value -> update { it.copy(quality = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.Movie,
            title = stringResource(R.string.setting_codec),
            options = VideoCodec.entries,
            selected = settings.codec,
            label = { codecLabel(it) },
            enabled = { it != VideoCodec.HEVC || hevcSupported },
            description = if (hevcSupported) stringResource(R.string.setting_codec_hint) else stringResource(R.string.setting_codec_hevc_unsupported),
            onSelect = { value -> update { it.copy(codec = value) } },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SwitchSetting(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.setting_single_app),
                description = stringResource(R.string.setting_single_app_hint),
                checked = settings.captureSingleApp,
                onCheckedChange = { value -> update { it.copy(captureSingleApp = value) } },
            )
        }
        val megabytesPerMinute = remember(settings) { estimateMegabytesPerMinute(context, settings) }
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.setting_estimated_size)) },
            supportingContent = {
                Text(stringResource(R.string.estimate_per_minute, String.format(Locale.getDefault(), "%.0f", megabytesPerMinute)))
            },
            leadingContent = { Icon(Icons.Rounded.Info, contentDescription = null) },
        )

        SectionTitle(R.string.settings_section_audio)
        ChoiceSetting(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.setting_audio_source),
            options = AudioSource.entries,
            selected = settings.audioSource,
            label = { audioSourceLabel(it) },
            enabled = { !it.usesInternal || DeviceCompat.supportsInternalAudio },
            description = stringResource(
                if (DeviceCompat.supportsInternalAudio) R.string.setting_audio_source_hint else R.string.audio_needs_android10
            ),
            onSelect = { value -> update { it.copy(audioSource = value) } },
        )
        if (CaptureAssist.explainsInCallLimit) {
            // This edition can't record during a call. Say so where the user looks for it, rather than leaving
            // them to discover a silent recording, and explain what does have it.
            ActionSetting(
                icon = Icons.Rounded.PhoneInTalk,
                title = stringResource(R.string.setting_in_call_audio),
                description = stringResource(R.string.setting_in_call_audio_unavailable),
                onClick = { inCallAudioDialogOpen = true },
            )
        }
        if (CaptureAssist.serviceClass != null) {
            // Not a stored setting: the switch lives in the system accessibility list and only the user can flip it,
            // so this row reflects the live state (re-read on resume) and sends them there.
            SwitchSetting(
                icon = Icons.Rounded.PhoneInTalk,
                title = stringResource(R.string.setting_in_call_audio),
                description = stringResource(
                    if (inCallAudioOn) R.string.setting_in_call_audio_on else R.string.setting_in_call_audio_hint
                ),
                checked = inCallAudioOn,
                enabled = settings.audioSource.usesMic,
                onCheckedChange = {
                    if (inCallAudioOn) openAccessibilitySettings(context) else inCallGuideOpen = true
                },
            )
        }
        // Premium only: buying or renewing call audio, right under the switch it is about, where people look
        Edition.licenceSection?.invoke()
        VolumeSetting(
            icon = Icons.Rounded.Mic,
            title = stringResource(R.string.setting_mic_volume),
            percent = settings.micVolume,
            enabled = settings.audioSource.usesMic,
            onChange = { value -> update { it.copy(micVolume = value) } },
        )
        VolumeSetting(
            icon = Icons.AutoMirrored.Rounded.VolumeUp,
            title = stringResource(R.string.setting_internal_volume),
            percent = settings.internalVolume,
            enabled = settings.audioSource.usesInternal && DeviceCompat.supportsInternalAudio,
            onChange = { value -> update { it.copy(internalVolume = value) } },
        )
        SwitchSetting(
            icon = Icons.Rounded.NoiseAware,
            title = stringResource(R.string.setting_noise_suppression),
            description = stringResource(
                if (noiseSuppressionAvailable) R.string.setting_noise_suppression_hint else R.string.setting_noise_suppression_unavailable
            ),
            checked = settings.noiseSuppression && noiseSuppressionAvailable,
            enabled = noiseSuppressionAvailable && settings.audioSource.usesMic,
            onCheckedChange = { value -> update { it.copy(noiseSuppression = value) } },
        )
        ChoiceSetting(
            icon = Icons.AutoMirrored.Rounded.VolumeUp,
            title = stringResource(R.string.setting_mic_boost),
            options = RecordingSettings.MIC_BOOST_OPTIONS,
            selected = settings.micBoostDb,
            label = { micBoostLabel(it) },
            description = stringResource(R.string.setting_mic_boost_hint),
            enabled = { settings.audioSource.usesMic },
            onSelect = { value -> update { it.copy(micBoostDb = value) } },
        )
        SwitchSetting(
            icon = Icons.Rounded.BluetoothAudio,
            title = stringResource(R.string.setting_bluetooth_mic),
            description = stringResource(R.string.setting_bluetooth_mic_hint),
            checked = settings.bluetoothMicEnabled,
            enabled = settings.audioSource.usesMic,
            onCheckedChange = { value -> update { it.copy(bluetoothMicEnabled = value) } },
        )

        SectionTitle(R.string.settings_section_facecam)
        SwitchSetting(
            icon = Icons.Rounded.Videocam,
            title = stringResource(R.string.setting_facecam_start),
            description = stringResource(if (hasCamera) R.string.setting_facecam_hint else R.string.setting_facecam_no_camera),
            checked = settings.facecamOnStart && hasCameraPermission && canDrawOverlays,
            enabled = hasCamera,
            onCheckedChange = { value ->
                when {
                    !value -> update { it.copy(facecamOnStart = false) }
                    !hasCameraPermission -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    !canDrawOverlays -> requestOverlayPermission(TOGGLE_FACECAM)
                    else -> update { it.copy(facecamOnStart = true) }
                }
            },
        )
        if (hasCamera) {
            ChoiceSetting(
                icon = Icons.Rounded.Category,
                title = stringResource(R.string.setting_facecam_shape),
                options = FacecamShape.entries,
                selected = settings.facecamShape,
                label = { facecamShapeLabel(it) },
                onSelect = { value -> update { it.copy(facecamShape = value) } },
            )
            ChoiceSetting(
                icon = Icons.Rounded.Cameraswitch,
                title = stringResource(R.string.setting_facecam_camera),
                options = listOf(true, false),
                selected = settings.facecamFrontCamera,
                label = { stringResource(if (it) R.string.camera_front else R.string.camera_back) },
                onSelect = { value -> update { it.copy(facecamFrontCamera = value) } },
            )
        }

        SectionTitle(R.string.settings_section_controls)
        ChoiceSetting(
            icon = Icons.Rounded.HourglassTop,
            title = stringResource(R.string.setting_max_duration),
            options = RecordingSettings.MAX_DURATION_OPTIONS,
            selected = settings.maxDurationMinutes,
            label = { maxDurationLabel(it) },
            onSelect = { value -> update { it.copy(maxDurationMinutes = value) } },
        )
        ChoiceSetting(
            icon = Icons.Rounded.Timer,
            title = stringResource(R.string.setting_countdown),
            options = RecordingSettings.COUNTDOWN_OPTIONS,
            selected = settings.countdownSeconds,
            label = { countdownLabel(it) },
            onSelect = { value -> update { it.copy(countdownSeconds = value) } },
        )
        SwitchSetting(
            icon = Icons.Rounded.BubbleChart,
            title = stringResource(R.string.setting_bubble),
            description = stringResource(if (canDrawOverlays) R.string.setting_bubble_hint else R.string.setting_bubble_permission),
            checked = settings.floatingBubble && canDrawOverlays,
            onCheckedChange = { value ->
                if (value && !canDrawOverlays) requestOverlayPermission(TOGGLE_BUBBLE) else update { it.copy(floatingBubble = value) }
            },
        )
        SwitchSetting(
            icon = Icons.Rounded.VisibilityOff,
            title = stringResource(R.string.setting_bubble_shrink),
            description = stringResource(R.string.setting_bubble_shrink_hint),
            checked = settings.bubbleShrinks,
            onCheckedChange = { value -> update { it.copy(bubbleShrinks = value) } },
            enabled = settings.floatingBubble && canDrawOverlays,
        )
        SwitchSetting(
            icon = Icons.Rounded.Vibration,
            title = stringResource(R.string.setting_shake),
            description = stringResource(R.string.setting_shake_hint),
            checked = settings.shakeToStop,
            onCheckedChange = { value -> update { it.copy(shakeToStop = value) } },
        )
        SwitchSetting(
            icon = Icons.Rounded.ScreenLockPortrait,
            title = stringResource(R.string.setting_screen_off),
            description = stringResource(R.string.setting_screen_off_hint),
            checked = settings.stopOnScreenOff,
            onCheckedChange = { value -> update { it.copy(stopOnScreenOff = value) } },
        )
        ActionSetting(
            icon = Icons.Rounded.TouchApp,
            title = stringResource(R.string.setting_show_touches),
            description = stringResource(R.string.setting_show_touches_dev_summary),
            onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                runCatching { context.startActivity(intent) }
            },
        )
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.setting_watermark)) },
            supportingContent = {
                Text(
                    if (settings.watermarkEnabled && settings.watermarkText.isNotBlank())
                        "${settings.watermarkText} · ${watermarkPositionLabel(settings.watermarkPosition)}"
                    else
                        stringResource(R.string.setting_watermark_hint)
                )
            },
            leadingContent = { Icon(Icons.AutoMirrored.Rounded.BrandingWatermark, contentDescription = null) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.watermarkEnabled) {
                        IconButton(onClick = { watermarkDialogOpen = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null)
                        }
                    }
                    Switch(
                        checked = settings.watermarkEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && settings.watermarkText.isBlank()) {
                                watermarkDialogOpen = true
                            } else {
                                update { it.copy(watermarkEnabled = enabled) }
                            }
                        }
                    )
                }
            },
            modifier = Modifier.clickable { watermarkDialogOpen = true },
        )

        SectionTitle(R.string.settings_section_reliability)
        ActionSetting(
            icon = if (batteryUnrestricted) Icons.Rounded.BatteryFull else Icons.Rounded.BatteryAlert,
            title = stringResource(R.string.setting_battery),
            description = stringResource(if (batteryUnrestricted) R.string.setting_battery_ok else R.string.setting_battery_on),
            highlight = !batteryUnrestricted,
            onClick = { DeviceCompat.openBatteryOptimizationSettings(context) },
        )
        if (!notificationsEnabled) {
            ActionSetting(
                icon = Icons.Rounded.NotificationsOff,
                title = stringResource(R.string.setting_notifications_off),
                description = stringResource(R.string.setting_notifications_off_hint),
                highlight = true,
                onClick = { DeviceCompat.openNotificationSettings(context) },
            )
        }
        if (DeviceCompat.isXiaomiFamily) {
            ActionSetting(
                icon = Icons.Rounded.PhoneAndroid,
                title = stringResource(R.string.setting_xiaomi),
                description = stringResource(R.string.setting_xiaomi_hint),
                onClick = { DeviceCompat.openXiaomiPermissions(context) },
            )
        } else if (DeviceCompat.hasAggressiveBackgroundLimits) {
            ActionSetting(
                icon = Icons.Rounded.PhoneAndroid,
                title = stringResource(R.string.setting_background),
                description = stringResource(R.string.setting_background_hint, DeviceCompat.manufacturerName),
                onClick = { DeviceCompat.openAppDetails(context) },
            )
        }

        SectionTitle(R.string.settings_section_storage)
        val freeBytes = remember { OutputFile.availableBytes(context) }
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.setting_save_location)) },
            supportingContent = {
                val folders = "${MediaKind.VIDEO.relativeDir}\n${MediaKind.SCREENSHOT.relativeDir}"
                Text(folders + if (freeBytes != Long.MAX_VALUE) "\n" + stringResource(R.string.setting_free_space, Format.size(freeBytes)) else "")
            },
            leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
        )
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.setting_cloud_backup)) },
            supportingContent = { Text(stringResource(R.string.setting_cloud_backup_hint)) },
            leadingContent = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
        )

        SectionTitle(R.string.settings_section_live_streaming)
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.setting_rtmp_title)) },
            supportingContent = {
                Text(
                    if (settings.rtmpEnabled && settings.rtmpUrl.isNotBlank())
                        "${settings.rtmpUrl} · ${stringResource(R.string.live_streaming_on)}"
                    else
                        stringResource(R.string.setting_rtmp_hint)
                )
            },
            leadingContent = {
                Icon(
                    Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = if (settings.rtmpEnabled) RecordRed else MaterialTheme.colorScheme.primary,
                )
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.rtmpEnabled) {
                        IconButton(onClick = { liveStreamDialogOpen = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null)
                        }
                    }
                    Switch(
                        checked = settings.rtmpEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && settings.rtmpUrl.isBlank()) {
                                liveStreamDialogOpen = true
                            } else {
                                update { it.copy(rtmpEnabled = enabled) }
                            }
                        }
                    )
                }
            },
            modifier = Modifier.clickable { liveStreamDialogOpen = true },
        )

        SectionTitle(R.string.settings_section_about)
        // Premium only: that edition is distributed outside any store, so it checks for its own updates
        Edition.updateSection?.invoke()
        ActionSetting(
            icon = Icons.Rounded.Email,
            title = stringResource(R.string.about_email),
            description = OsmanIT.SUPPORT_EMAIL,
            onClick = { OsmanIT.emailSupport(context) },
        )
        ActionSetting(
            icon = Icons.Rounded.Chat,
            title = stringResource(R.string.about_whatsapp),
            description = OsmanIT.WHATSAPP_NUMBER,
            onClick = { OsmanIT.whatsAppSupport(context) },
        )
        ActionSetting(
            icon = Icons.Rounded.Language,
            title = stringResource(R.string.about_website),
            description = OsmanIT.WEBSITE_LABEL,
            onClick = { OsmanIT.openWebsite(context) },
        )
        ActionSetting(
            icon = Icons.Rounded.Share,
            title = stringResource(R.string.about_share_app),
            description = stringResource(R.string.about_share_app_hint),
            onClick = { OsmanIT.shareApp(context) },
        )
        ActionSetting(
            icon = Icons.Rounded.Apps,
            title = stringResource(R.string.about_more_apps),
            description = stringResource(R.string.about_more_apps_hint),
            onClick = { OsmanIT.openMoreApps(context) },
        )
        // Only where a consent law applies; elsewhere there is no choice to revisit
        if (adPrivacyRequired) {
            ActionSetting(
                icon = Icons.Rounded.PrivacyTip,
                title = stringResource(R.string.about_ad_privacy),
                description = stringResource(R.string.about_ad_privacy_hint),
                onClick = { context.findActivity()?.let(Ads::showPrivacyOptions) },
            )
        }
        ListItem(
            colors = clearListItemColors(),
            headlineContent = { Text(stringResource(R.string.about_version, stringResource(R.string.app_name), OsmanIT.appVersion(context))) },
            supportingContent = { Text(stringResource(R.string.about_developer)) },
            leadingContent = { Icon(Icons.Rounded.Info, contentDescription = null) },
        )
    }

    if (inCallAudioDialogOpen) {
        InCallAudioEditionDialog(onDismiss = { inCallAudioDialogOpen = false })
    }
    if (inCallGuideOpen) {
        InCallAudioGuideDialog(onDismiss = { inCallGuideOpen = false })
    }

    if (watermarkDialogOpen) {
        WatermarkDialog(
            currentText = settings.watermarkText,
            currentPosition = settings.watermarkPosition,
            onDismiss = { watermarkDialogOpen = false },
            onSave = { text, pos ->
                update { it.copy(watermarkEnabled = text.isNotBlank(), watermarkText = text, watermarkPosition = pos) }
                watermarkDialogOpen = false
            }
        )
    }

    if (liveStreamDialogOpen) {
        LiveStreamDialog(
            currentEnabled = settings.rtmpEnabled,
            currentUrl = settings.rtmpUrl,
            currentKey = settings.rtmpStreamKey,
            currentOrientation = settings.rtmpOrientation,
            onDismiss = { liveStreamDialogOpen = false },
            onSave = { enabled, url, key, orientation ->
                update { it.copy(rtmpEnabled = enabled, rtmpUrl = url, rtmpStreamKey = key, rtmpOrientation = orientation) }
                liveStreamDialogOpen = false
            }
        )
    }
}

/**
 * Explains why recordings go silent during a call, for the editions that cannot lift the restriction. It is an
 * explanation and nothing else: no upsell, no other edition named and no link out. The Play edition is the one
 * that shows it, and a Play app may neither point people at an APK of itself nor steer them to a purchase made
 * outside Play - so the dialog sells nothing and simply tells the user what Android is doing.
 */
@Composable
private fun InCallAudioEditionDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.in_call_audio_edition_title)) },
        text = { Text(stringResource(R.string.in_call_audio_edition_body)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun WatermarkDialog(
    currentText: String,
    currentPosition: WatermarkPosition,
    onDismiss: () -> Unit,
    onSave: (String, WatermarkPosition) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(currentText) }
    var position by rememberSaveable { mutableStateOf(currentPosition) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setting_watermark)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.watermark_text_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.watermark_position_label),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                Column(Modifier.selectableGroup()) {
                    WatermarkPosition.entries.forEach { pos ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .selectable(
                                    selected = pos == position,
                                    onClick = { position = pos },
                                    role = Role.RadioButton,
                                ),
                        ) {
                            RadioButton(selected = pos == position, onClick = null)
                            Text(
                                text = watermarkPositionLabel(pos),
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim(), position) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

private const val TOGGLE_BUBBLE = "bubble"
private const val TOGGLE_FACECAM = "facecam"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun isGranted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun SectionTitle(title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun <T> ChoiceSetting(
    icon: ImageVector,
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    description: String? = null,
    enabled: (T) -> Boolean = { true },
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                Text(label(selected), color = MaterialTheme.colorScheme.primary)
                if (description != null) Text(description)
            }
        },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable { open = true },
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { option ->
                    val optionEnabled = enabled(option)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .selectable(
                                selected = option == selected,
                                enabled = optionEnabled,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelect(option)
                                    open = false
                                },
                            ),
                    ) {
                        RadioButton(selected = option == selected, onClick = null, enabled = optionEnabled)
                        Text(
                            text = label(option),
                            modifier = Modifier.padding(start = 16.dp),
                            color = if (optionEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun SwitchSetting(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) },
    )
}

@Composable
private fun ActionSetting(icon: ImageVector, title: String, description: String, onClick: () -> Unit, highlight: Boolean = false) {
    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(title) },
        supportingContent = {
            Text(description, color = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        leadingContent = { Icon(icon, contentDescription = null, tint = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun VolumeSetting(icon: ImageVector, title: String, percent: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    var value by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.percent_value, value.roundToInt()))
                Slider(
                    value = value,
                    onValueChange = { value = it },
                    onValueChangeFinished = { onChange(value.roundToInt()) },
                    valueRange = 0f..200f,
                    steps = 19,
                    enabled = enabled,
                )
            }
        },
        leadingContent = { Icon(icon, contentDescription = null) },
    )
}
