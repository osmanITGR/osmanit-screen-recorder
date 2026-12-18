package com.osmanit.screenrecorder.editor

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.ui.PlayerView
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.settings.VideoQuality
import com.osmanit.screenrecorder.ui.openMedia
import com.osmanit.screenrecorder.ui.qualityLabel
import com.osmanit.screenrecorder.ui.resolutionLabel
import com.osmanit.screenrecorder.util.Format
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(source: Uri, onClose: () -> Unit) {
    val context = LocalContext.current
    val viewModel: EditorViewModel = viewModel(
        factory = viewModelFactory { initializer { EditorViewModel(context.applicationContext as Application, source) } },
    )

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.player.pause() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.editor_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        val info = viewModel.info
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val ratio = if (info != null && info.width > 0 && info.height > 0) info.width.toFloat() / info.height else 16f / 9f
                AndroidView(
                    factory = { PlayerView(it).apply { player = viewModel.player } },
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f),
                )
            }
            Spacer(Modifier.height(16.dp))

            when {
                viewModel.loadFailed -> Text(stringResource(R.string.editor_load_failed), color = MaterialTheme.colorScheme.error)
                info == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> EditorControls(viewModel, info)
            }
        }
    }

    ExportDialog(viewModel, onClose)
}

@Composable
private fun EditorControls(viewModel: EditorViewModel, info: VideoInfo) {
    // Loop playback inside the trimmed range so the preview matches the result
    LaunchedEffect(viewModel) {
        while (true) {
            val player = viewModel.player
            if (player.isPlaying && player.currentPosition >= viewModel.trimEndMs) {
                player.pause()
                player.seekTo(viewModel.trimStartMs)
            }
            delay(100)
        }
    }

    Text(stringResource(R.string.editor_trim), style = MaterialTheme.typography.titleMedium)
    RangeSlider(
        value = viewModel.trimStartMs.toFloat()..viewModel.trimEndMs.toFloat(),
        onValueChange = { range ->
            val startMoved = range.start.toLong() != viewModel.trimStartMs
            viewModel.setTrim(range.start.toLong(), range.endInclusive.toLong())
            viewModel.player.seekTo(if (startMoved) viewModel.trimStartMs else viewModel.trimEndMs)
        },
        valueRange = 0f..info.durationMs.toFloat(),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Format.duration(viewModel.trimStartMs), style = MaterialTheme.typography.bodySmall)
        Text(
            stringResource(R.string.editor_length, Format.duration(viewModel.trimEndMs - viewModel.trimStartMs)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(Format.duration(viewModel.trimEndMs), style = MaterialTheme.typography.bodySmall)
    }

    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.editor_speed), style = MaterialTheme.typography.titleMedium)
    ChipRow(
        options = listOf(0.5f, 1.0f, 1.5f, 2.0f),
        selected = viewModel.playbackSpeed,
        label = {
            when (it) {
                0.5f -> stringResource(R.string.speed_05x)
                1.0f -> stringResource(R.string.speed_1x)
                1.5f -> stringResource(R.string.speed_15x)
                2.0f -> stringResource(R.string.speed_2x)
                else -> "${it}x"
            }
        },
        onSelect = { viewModel.setSpeed(it) },
    )

    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.editor_crop), style = MaterialTheme.typography.titleMedium)
    ChipRow(
        options = CropRatio.entries,
        selected = viewModel.cropRatio,
        label = {
            when (it) {
                CropRatio.ORIGINAL -> stringResource(R.string.crop_original)
                CropRatio.RATIO_16_9 -> stringResource(R.string.crop_16_9)
                CropRatio.RATIO_9_16 -> stringResource(R.string.crop_9_16)
                CropRatio.RATIO_1_1 -> stringResource(R.string.crop_1_1)
            }
        },
        onSelect = { viewModel.cropRatio = it },
    )

    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.setting_resolution), style = MaterialTheme.typography.titleMedium)
    ChipRow(
        options = EditorMath.resolutionOptions(info.width, info.height),
        selected = viewModel.shortSide,
        label = { if (it == 0) stringResource(R.string.editor_original) else resolutionLabel(it) },
        onSelect = { viewModel.shortSide = it },
    )

    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.setting_quality), style = MaterialTheme.typography.titleMedium)
    ChipRow(
        options = listOf<VideoQuality?>(null) + VideoQuality.entries,
        selected = viewModel.quality,
        label = { if (it == null) stringResource(R.string.editor_original) else qualityLabel(it) },
        onSelect = { viewModel.quality = it },
    )

    if (info.hasAudio) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.editor_remove_audio)) },
            trailingContent = { Switch(checked = viewModel.removeAudio, onCheckedChange = { viewModel.removeAudio = it }) },
        )
    }

    val context = LocalContext.current
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment ?: "audio.mp3"
            viewModel.setBgm(uri, name)
        }
    }

    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.editor_bgm_title), style = MaterialTheme.typography.titleMedium)
    if (viewModel.bgmUri == null) {
        OutlinedButton(
            onClick = { audioPicker.launch("audio/*") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.editor_add_bgm))
        }
    } else {
        ListItem(
            leadingContent = { Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(viewModel.bgmName ?: stringResource(R.string.editor_bgm_track), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                IconButton(onClick = { viewModel.setBgm(null, null) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // A speed change shortens or stretches the exported video
    val clipMs = ((viewModel.trimEndMs - viewModel.trimStartMs) / viewModel.playbackSpeed).toLong()
    val estimate = EditorMath.estimatedBytes(clipMs, viewModel.outputBitrate(), withAudio = info.hasAudio && !viewModel.removeAudio)
    Text(
        text = stringResource(R.string.editor_estimate, Format.size(estimate)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = viewModel::export,
        enabled = viewModel.hasChanges,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Rounded.Save, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.editor_save))
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = viewModel::exportGif,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Rounded.Gif, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.editor_export_gif))
    }
    // The GIF maker stops at 12 s (GifExporter); say so rather than let a longer trim look broken
    if (viewModel.trimEndMs - viewModel.trimStartMs > 12_000L) {
        Text(
            text = stringResource(R.string.editor_gif_limit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    if (!viewModel.hasChanges) {
        Text(
            text = stringResource(R.string.editor_no_changes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Spacer(Modifier.height(24.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
private fun ExportDialog(viewModel: EditorViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    when (val state = viewModel.exportState) {
        ExportState.Idle -> Unit
        is ExportState.Running -> AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.notification_saving)) },
            text = {
                Column {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.percent_value, state.percent))
                }
            },
            confirmButton = { },
            dismissButton = { TextButton(onClick = viewModel::cancelExport) { Text(stringResource(R.string.action_cancel)) } },
        )
        is ExportState.Done -> AlertDialog(
            onDismissRequest = viewModel::dismissResult,
            title = { Text(stringResource(R.string.editor_saved)) },
            text = { Text(MediaKind.VIDEO.relativeDir) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissResult()
                    openMedia(context, state.uri, MediaKind.VIDEO)
                }) { Text(stringResource(R.string.action_play)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.dismissResult()
                    onClose()
                }) { Text(stringResource(R.string.action_close)) }
            },
        )
        ExportState.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismissResult,
            title = { Text(stringResource(R.string.editor_failed)) },
            confirmButton = { TextButton(onClick = viewModel::dismissResult) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}
