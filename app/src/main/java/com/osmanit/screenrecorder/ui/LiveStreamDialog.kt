package com.osmanit.screenrecorder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.live.FacebookLive
import com.osmanit.screenrecorder.live.LiveEndpoint
import com.osmanit.screenrecorder.settings.OrientationLock

private enum class StreamPlatform(val serverUrl: String, val keyPageUrl: String, val nameRes: Int, val stepsRes: Int) {
    YOUTUBE("rtmp://a.rtmp.youtube.com/live2", "https://studio.youtube.com/channel/UC/livestreaming", R.string.preset_youtube, R.string.rtmp_key_steps_youtube),
    FACEBOOK("rtmps://live-api-s.facebook.com:443/rtmp/", "https://www.facebook.com/live/producer", R.string.preset_facebook, R.string.rtmp_key_steps_facebook),
    TWITCH("rtmp://live.twitch.tv/app", "https://dashboard.twitch.tv/settings/stream", R.string.preset_twitch, R.string.rtmp_key_steps_twitch);

    companion object {
        fun forUrl(url: String): StreamPlatform? = when {
            url.contains("youtube.com") -> YOUTUBE
            url.contains("facebook.com") -> FACEBOOK
            url.contains("twitch.tv") -> TWITCH
            else -> null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveStreamDialog(
    currentEnabled: Boolean,
    currentUrl: String,
    currentKey: String,
    currentOrientation: OrientationLock,
    onDismiss: () -> Unit,
    onSave: (enabled: Boolean, url: String, key: String, orientation: OrientationLock) -> Unit,
    // The stream is set up when a recording starts, so edits made mid-recording only take effect next time
    appliesToNextRecording: Boolean = false,
) {
    // Saveable, so what has been typed survives the phone being turned
    var enabled by rememberSaveable { mutableStateOf(currentEnabled) }
    var url by rememberSaveable { mutableStateOf(currentUrl) }
    var key by rememberSaveable { mutableStateOf(currentKey) }
    var keyVisible by remember { mutableStateOf(false) }
    // No "Auto" here: it reads like the stream would turn with the phone, but a live keeps the shape it started in
    var orientation by rememberSaveable {
        mutableStateOf(if (currentOrientation == OrientationLock.PORTRAIT) OrientationLock.PORTRAIT else OrientationLock.LANDSCAPE)
    }
    // A server URL without its key can't go live, so don't let "enabled" be saved half-configured
    // (the key may also ride at the end of the URL, rtmp://host/app/KEY, which the streamer accepts)
    val keyInUrl = url.substringAfter("://").split("/").count { it.isNotBlank() } >= 3
    val canSave = !enabled || (url.isNotBlank() && (key.isNotBlank() || keyInUrl))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rtmp_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (appliesToNextRecording) {
                    Text(
                        text = stringResource(R.string.rtmp_next_recording_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.rtmp_enable_label), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                Text(stringResource(R.string.rtmp_presets_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StreamPlatform.entries.forEach { platform ->
                        FilterChip(
                            selected = StreamPlatform.forUrl(url) == platform,
                            onClick = { url = platform.serverUrl },
                            label = { Text(stringResource(platform.nameRes)) },
                        )
                    }
                }

                val platform = StreamPlatform.forUrl(url)
                val context = LocalContext.current
                val fillFrom: (LiveEndpoint) -> Unit = { endpoint ->
                    url = endpoint.serverUrl
                    key = endpoint.streamKey
                    enabled = true
                }
                when {
                    platform == StreamPlatform.YOUTUBE && context.resources.getBoolean(R.bool.youtube_connect_enabled) ->
                        YouTubeConnectSection(fillFrom)
                    platform == StreamPlatform.FACEBOOK && FacebookLive.isConfigured(context) ->
                        FacebookConnectSection(fillFrom)
                }

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.rtmp_url_label)) },
                    placeholder = { Text("rtmp://a.rtmp.youtube.com/live2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(stringResource(R.string.rtmp_key_label)) },
                    placeholder = { Text("xxxx-xxxx-xxxx-xxxx") },
                    singleLine = true,
                    // Hidden by default: the dialog is easily caught in a screen recording or a shared screenshot
                    visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(if (keyVisible) R.string.rtmp_key_hide else R.string.rtmp_key_show),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(stringResource(R.string.rtmp_orientation_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(OrientationLock.LANDSCAPE, OrientationLock.PORTRAIT).forEach { option ->
                        FilterChip(
                            selected = orientation == option,
                            onClick = { orientation = option },
                            label = { Text(orientationLabel(option)) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.rtmp_orientation_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                StreamKeyGuide(platform)

                Text(
                    text = stringResource(R.string.rtmp_hint_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(enabled, url.trim(), key.trim(), orientation) },
                enabled = canSave,
            ) {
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

@Composable
private fun StreamKeyGuide(platform: StreamPlatform?) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.rtmp_key_where_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            text = stringResource(platform?.stepsRes ?: R.string.rtmp_key_steps_custom),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (platform != null) {
            OutlinedButton(onClick = { openWebPage(context, platform.keyPageUrl) }) {
                Text(stringResource(R.string.rtmp_key_open_page, stringResource(platform.nameRes)))
            }
        }
    }
}
