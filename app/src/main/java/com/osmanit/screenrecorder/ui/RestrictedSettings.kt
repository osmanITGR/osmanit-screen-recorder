package com.osmanit.screenrecorder.ui

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.util.DeviceCompat

/**
 * Android 13+ "restricted settings": an app installed from a file rather than a store may not be given
 * "display over other apps" or an accessibility service until the user allows it from App info → ⋮ →
 * "Allow restricted settings". No app can lift that itself, and Android's own message doesn't say how.
 */
object RestrictedSettings {

    private const val OP = "android:access_restricted_settings"

    /**
     * True while Android is holding this app's restricted settings back, false once the user has allowed them
     * (or on Android 12 and older, which never restrict). Null when the phone won't say.
     */
    fun blocked(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return null
        return runCatching {
            ops.unsafeCheckOpNoThrow(OP, Process.myUid(), context.packageName) == AppOpsManager.MODE_ERRORED
        }.getOrNull()
    }
}

/**
 * Use the returned function in place of [open] wherever a restricted permission screen is opened.
 *
 * It opens the screen as before. If the user comes back without the permission and Android was blocking it,
 * the steps to lift the block are shown, with a button straight to App info. When they come back from there
 * with the block lifted, the permission screen opens again by itself, so they only have to flip the switch.
 *
 * The screen is always opened first: Android only offers "Allow restricted settings" in App info after the
 * user has tried to turn the permission on once.
 */
@Composable
fun rememberRestrictedSettingsGate(permissionName: String, isGranted: () -> Boolean, open: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var tried by rememberSaveable { mutableStateOf(false) }
    var awaitingAppInfo by rememberSaveable { mutableStateOf(false) }
    var showSteps by rememberSaveable { mutableStateOf(false) }
    val currentOpen by rememberUpdatedState(open)
    val currentGranted by rememberUpdatedState(isGranted)

    LifecycleResumeEffect(Unit) {
        when {
            currentGranted() -> {
                tried = false
                awaitingAppInfo = false
                showSteps = false
            }
            awaitingAppInfo -> {
                awaitingAppInfo = false
                // Lifted, or the phone won't say: straight back to the switch. Still blocked: the steps again.
                if (RestrictedSettings.blocked(context) == true) showSteps = true else {
                    tried = true
                    currentOpen()
                }
            }
            tried -> {
                tried = false
                val blocked = RestrictedSettings.blocked(context)
                if (blocked == true || (blocked == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)) {
                    showSteps = true
                }
            }
        }
        onPauseOrDispose { }
    }

    if (showSteps) {
        RestrictedSettingsDialog(
            permissionName = permissionName,
            onOpenAppInfo = {
                showSteps = false
                awaitingAppInfo = true
                DeviceCompat.openAppDetails(context)
            },
            onDismiss = { showSteps = false },
        )
    }

    return {
        tried = true
        currentOpen()
    }
}

@Composable
private fun RestrictedSettingsDialog(permissionName: String, onOpenAppInfo: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = Gold) },
        title = { Text(stringResource(R.string.restricted_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.restricted_body, permissionName))
                Spacer(Modifier.height(12.dp))
                listOf(
                    R.string.restricted_step_1,
                    R.string.restricted_step_2,
                    R.string.restricted_step_3,
                    R.string.restricted_step_4,
                ).forEach { step ->
                    Text(stringResource(step), fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.restricted_no_menu),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenAppInfo) { Text(stringResource(R.string.restricted_open_app_info)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}
