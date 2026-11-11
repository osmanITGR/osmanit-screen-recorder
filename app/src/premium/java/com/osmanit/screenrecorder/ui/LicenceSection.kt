package com.osmanit.screenrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.licence.Licence
import com.osmanit.screenrecorder.recording.CallAudioTrial
import com.osmanit.screenrecorder.util.OsmanIT

/**
 * Where the user reads off their device ID and types the code that unlocks call audio. Hidden entirely when
 * this build carries no licence secret, so a build made without one behaves as it always did.
 */
@Composable
fun LicenceSection() {
    val context = LocalContext.current
    if (!remember { Licence.isEnforced(context) }) return

    var unlocked by remember { mutableStateOf(Licence.isUnlocked(context)) }
    var dialogOpen by remember { mutableStateOf(false) }

    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(stringResource(if (unlocked) R.string.licence_unlocked_title else R.string.licence_locked_title)) },
        supportingContent = {
            Text(
                text = stringResource(
                    if (unlocked) R.string.licence_unlocked_hint else R.string.licence_locked_hint,
                    CallAudioTrial.TRIAL_MINUTES,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingContent = {
            Icon(
                imageVector = if (unlocked) Icons.Rounded.Verified else Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        modifier = Modifier.clickable(enabled = !unlocked) { dialogOpen = true },
    )

    if (!dialogOpen) return
    UnlockDialog(
        deviceId = remember { Licence.deviceId(context) },
        onDismiss = { dialogOpen = false },
        onUnlocked = {
            unlocked = true
            dialogOpen = false
        },
    )
}

@Composable
private fun UnlockDialog(deviceId: String, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.licence_dialog_title)) },
        text = {
            Column {
                Text(stringResource(R.string.licence_dialog_body, CallAudioTrial.TRIAL_MINUTES))
                Spacer(Modifier.height(16.dp))
                // Tapping copies it, because the user has to get this exact string into a chat message
                Text(
                    text = deviceId,
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copy(context, deviceId) },
                )
                Text(
                    text = stringResource(R.string.licence_device_id_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it
                        wrong = false
                    },
                    label = { Text(stringResource(R.string.licence_code_label)) },
                    singleLine = true,
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.licence_code_wrong)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = code.isNotBlank(),
                onClick = {
                    if (Licence.unlock(context, code)) {
                        Toast.makeText(context, R.string.licence_unlocked_toast, Toast.LENGTH_LONG).show()
                        onUnlocked()
                    } else {
                        wrong = true
                    }
                },
            ) { Text(stringResource(R.string.licence_unlock_action)) }
        },
        dismissButton = {
            TextButton(onClick = { OsmanIT.whatsAppSupport(context) }) {
                Text(stringResource(R.string.licence_ask_action))
            }
        },
    )
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("device id", text))
    Toast.makeText(context, R.string.licence_device_id_copied, Toast.LENGTH_SHORT).show()
}
