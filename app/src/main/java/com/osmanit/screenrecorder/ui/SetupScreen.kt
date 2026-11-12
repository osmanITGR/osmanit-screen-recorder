package com.osmanit.screenrecorder.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.CaptureAssist
import com.osmanit.screenrecorder.recording.InCallAudio
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.GoldLight
import com.osmanit.screenrecorder.util.DeviceCompat

@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val asksNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    var micGranted by remember { mutableStateOf(isGranted(context, Manifest.permission.RECORD_AUDIO)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var notifGranted by remember {
        mutableStateOf(!asksNotifications || isGranted(context, Manifest.permission.POST_NOTIFICATIONS))
    }
    var batteryOk by remember { mutableStateOf(DeviceCompat.isIgnoringBatteryOptimizations(context)) }
    var inCallOn by remember { mutableStateOf(InCallAudio.assistEnabled(context)) }
    // After a second "Deny" Android stops showing the dialog, so the button has to go to Settings instead
    var micBlocked by rememberSaveable { mutableStateOf(false) }
    var notifBlocked by rememberSaveable { mutableStateOf(false) }
    var inCallGuideOpen by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        micGranted = isGranted(context, Manifest.permission.RECORD_AUDIO)
        overlayGranted = Settings.canDrawOverlays(context)
        notifGranted = !asksNotifications || isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        batteryOk = DeviceCompat.isIgnoringBatteryOptimizations(context)
        inCallOn = InCallAudio.assistEnabled(context)
        onPauseOrDispose { }
    }

    fun blockedAfterDenial(granted: Boolean, permission: String): Boolean =
        !granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        micBlocked = blockedAfterDenial(granted, Manifest.permission.RECORD_AUDIO)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifGranted = granted
        notifBlocked = blockedAfterDenial(granted, Manifest.permission.POST_NOTIFICATIONS)
    }
    // Android may block this one for an app installed from a file; the gate walks the user through lifting it
    val openOverlaySettings = rememberRestrictedSettingsGate(
        permissionName = stringResource(R.string.setup_overlay_title),
        isGranted = { Settings.canDrawOverlays(context) },
    ) {
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        } catch (_: ActivityNotFoundException) {
            DeviceCompat.openAppDetails(context)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .premiumBackground()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.setup_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Gold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.setup_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))

        PermissionItem(
            icon = Icons.Rounded.Mic,
            title = stringResource(R.string.setup_mic_title),
            description = stringResource(R.string.setup_mic_desc),
            granted = micGranted,
            required = true,
            actionLabel = stringResource(if (micBlocked) R.string.setup_open_settings else R.string.setup_grant),
            hint = if (micBlocked) stringResource(R.string.setup_blocked_hint) else null,
        ) {
            if (micBlocked) DeviceCompat.openAppDetails(context) else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        Spacer(Modifier.height(12.dp))

        PermissionItem(
            icon = Icons.Rounded.Layers,
            title = stringResource(R.string.setup_overlay_title),
            description = stringResource(R.string.setup_overlay_desc),
            granted = overlayGranted,
            required = true,
            actionLabel = stringResource(R.string.setup_open_settings),
        ) {
            openOverlaySettings()
        }
        Spacer(Modifier.height(12.dp))

        if (asksNotifications) {
            PermissionItem(
                icon = if (notifGranted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                title = stringResource(R.string.setup_notif_title),
                description = stringResource(R.string.setup_notif_desc),
                granted = notifGranted,
                required = true,
                actionLabel = stringResource(if (notifBlocked) R.string.setup_open_settings else R.string.setup_grant),
                hint = if (notifBlocked) stringResource(R.string.setup_blocked_hint) else null,
            ) {
                if (notifBlocked) {
                    DeviceCompat.openNotificationSettings(context)
                } else {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        PermissionItem(
            icon = if (batteryOk) Icons.Rounded.BatteryFull else Icons.Rounded.BatteryAlert,
            title = stringResource(R.string.setup_battery_title),
            description = stringResource(R.string.setup_battery_desc),
            granted = batteryOk,
            required = false,
            actionLabel = stringResource(R.string.setup_open_settings),
        ) {
            DeviceCompat.openBatteryOptimizationSettings(context)
        }
        Spacer(Modifier.height(12.dp))

        if (DeviceCompat.isXiaomiFamily) {
            // MIUI/HyperOS keep their own pop-up switch that Android can't report, so there's no status to show
            PermissionItem(
                icon = Icons.Rounded.PhoneAndroid,
                title = stringResource(R.string.setting_xiaomi),
                description = stringResource(R.string.setting_xiaomi_hint),
                granted = null,
                required = false,
                actionLabel = stringResource(R.string.setup_open_settings),
            ) {
                DeviceCompat.openXiaomiPermissions(context)
            }
            Spacer(Modifier.height(12.dp))
        }

        if (CaptureAssist.serviceClass != null) {
            PermissionItem(
                icon = Icons.Rounded.PhoneInTalk,
                title = stringResource(R.string.setup_incall_title),
                description = stringResource(R.string.setup_incall_desc),
                granted = inCallOn,
                required = false,
                actionLabel = stringResource(R.string.setup_incall_action),
            ) {
                inCallGuideOpen = true
            }
            Spacer(Modifier.height(12.dp))
        }

        PremiumCard(modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = GoldLight, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.setup_screen_off_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
            shape = RoundedCornerShape(50),
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.setup_done),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onDone) {
            Text(
                text = stringResource(R.string.setup_skip),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.setup_later_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }

    if (inCallGuideOpen) InCallAudioGuideDialog(onDismiss = { inCallGuideOpen = false })
}

/** [granted] is null when Android gives no way to read the setting back. */
@Composable
private fun PermissionItem(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean?,
    required: Boolean,
    actionLabel: String,
    hint: String? = null,
    onAction: () -> Unit,
) {
    PremiumCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (granted == true) Gold else GoldLight.copy(alpha = 0.6f),
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (granted != null) StatusBadge(granted = granted, required = required)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hint != null && granted != true) {
                Spacer(Modifier.height(6.dp))
                Text(text = hint, style = MaterialTheme.typography.bodySmall, color = GoldLight)
            }
            if (granted != true) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onAction,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Gold),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(granted: Boolean, required: Boolean) {
    val (icon, tint, background) = when {
        granted -> Triple(Icons.Rounded.Check, Color(0xFF4CAF50), Color(0x2232B54A))
        required -> Triple(Icons.Rounded.Warning, Color(0xFFFF7043), Color(0x22FF7043))
        else -> Triple(Icons.Rounded.Warning, Color(0xFFF9A825), Color(0x22F9A825))
    }
    Surface(shape = RoundedCornerShape(50), color = background) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(4.dp)
                .size(16.dp),
        )
    }
}

private fun isGranted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
