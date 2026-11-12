package com.osmanit.screenrecorder.ui

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.InCallAudio
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.util.DeviceCompat

/**
 * Walks the user through switching on the in-call audio service before sending them to Settings. Android 13+
 * blocks accessibility for apps installed from outside a store ("Restricted setting") until the user allows it
 * from App info, and nothing in Settings says how, so the steps are spelled out here.
 */
@Composable
fun InCallAudioGuideDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val restrictedSettingsPossible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    // Close by itself once the user comes back with the service switched on
    LifecycleResumeEffect(Unit) {
        if (InCallAudio.assistEnabled(context)) onDismiss()
        onPauseOrDispose { }
    }
    // Accessibility is the setting Android restricts most often for an app installed from a file
    val openAccessibility = rememberRestrictedSettingsGate(
        permissionName = stringResource(R.string.setup_incall_title),
        isGranted = { InCallAudio.assistEnabled(context) },
    ) { openAccessibilitySettings(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PhoneInTalk, contentDescription = null, tint = Gold) },
        title = { Text(stringResource(R.string.in_call_guide_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.in_call_guide_intro))
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.in_call_guide_step_enable), fontWeight = FontWeight.SemiBold)
                if (restrictedSettingsPossible) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.in_call_guide_step_restricted))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.in_call_guide_speaker),
                    color = Gold,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { openAccessibility() }) {
                Text(stringResource(R.string.in_call_guide_open))
            }
        },
        dismissButton = {
            Row {
                if (restrictedSettingsPossible) {
                    TextButton(onClick = { DeviceCompat.openAppDetails(context) }) {
                        Text(stringResource(R.string.in_call_guide_app_info))
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
    )
}
