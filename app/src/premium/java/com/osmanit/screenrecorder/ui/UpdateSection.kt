package com.osmanit.screenrecorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.update.PremiumUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Check for updates" for the premium edition, which is distributed from the developer's own site and so has to
 * update itself. Shown only when an update URL was configured at build time. The Play edition has no such
 * section at all - see Edition.
 */
@Composable
fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    if (!remember { PremiumUpdater.isConfigured(context) }) return

    var checking by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf<PremiumUpdater.Release?>(null) }
    var status by remember { mutableStateOf<Int?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(stringResource(R.string.update_check_title)) },
        supportingContent = {
            Text(
                text = stringResource(status ?: if (checking) R.string.update_checking else R.string.update_check_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingContent = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(enabled = !checking && !downloading) {
            status = null
            checking = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { PremiumUpdater.check(context) }
                checking = false
                when (outcome) {
                    is PremiumUpdater.Outcome.Available -> available = outcome.release
                    PremiumUpdater.Outcome.UpToDate -> status = R.string.update_up_to_date
                    is PremiumUpdater.Outcome.Failed -> status = outcome.messageRes
                }
            }
        },
    )

    val release = available ?: return
    AlertDialog(
        onDismissRequest = { if (!downloading) available = null },
        title = { Text(stringResource(R.string.update_available_title, release.versionName)) },
        text = {
            Column {
                Text(release.notes.ifBlank { stringResource(R.string.update_no_notes) })
                if (downloading) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.update_downloading), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    // Android will not let any app install without this grant; ask for it before downloading
                    if (PremiumUpdater.needsInstallPermission(context)) {
                        PremiumUpdater.requestInstallPermission(context)
                        return@TextButton
                    }
                    downloading = true
                    progress = 0f
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) {
                            PremiumUpdater.downloadAndInstall(context, release) { progress = it }
                        }
                        downloading = false
                        available = null
                        status = failure
                    }
                },
            ) {
                Text(stringResource(if (PremiumUpdater.needsInstallPermission(context)) R.string.update_allow else R.string.update_install))
            }
        },
        dismissButton = {
            TextButton(enabled = !downloading, onClick = { available = null }) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
