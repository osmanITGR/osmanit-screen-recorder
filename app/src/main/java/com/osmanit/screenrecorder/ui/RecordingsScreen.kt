package com.osmanit.screenrecorder.ui

import android.app.Activity
import android.content.IntentSender
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.ads.Ads
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** An edit the user has to authorize through a system dialog before it can be retried. */
private sealed interface PendingEdit {
    data class Rename(val item: RecordingItem, val name: String) : PendingEdit
    data class Delete(val item: RecordingItem) : PendingEdit
}

@Composable
fun RecordingsScreen() {
    val context = LocalContext.current
    val repository = remember { RecordingsRepository(context) }
    val scope = rememberCoroutineScope()
    val changes = rememberMediaStoreChanges()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val kind = if (tab == 0) MediaKind.VIDEO else MediaKind.SCREENSHOT
    var items by remember(kind) { mutableStateOf<List<RecordingItem>?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var deleteTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var pendingEdit by remember { mutableStateOf<PendingEdit?>(null) }

    LaunchedEffect(changes, kind) {
        if (items != null) delay(400) // MediaStore fires in bursts
        items = repository.load(kind)
    }

    val accessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val edit = pendingEdit
        pendingEdit = null
        if (result.resultCode != Activity.RESULT_OK || edit == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (edit) {
                is PendingEdit.Rename -> repository.rename(edit.item, edit.name)
                // Android 11+ deletes inside the system dialog; Android 10 only grants access, so delete again
                is PendingEdit.Delete -> repository.delete(edit.item)
            }
        }
    }

    fun requestAccess(sender: IntentSender?, edit: PendingEdit) {
        if (sender == null) return
        pendingEdit = edit
        accessLauncher.launch(IntentSenderRequest.Builder(sender).build())
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.nav_recordings),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_videos)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_screenshots)) })
        }
        val list = items
        val filteredList = remember(list, searchQuery) {
            if (searchQuery.isBlank() || list == null) list
            else list.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
        }
        if (list != null && list.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_recordings_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
            )
        }
        val onMenu = MediaMenuActions(
            onRename = { renameTarget = it },
            onDelete = { deleteTarget = it },
        )
        // The list takes the space that is left, so the banner below it always has a place to sit
        Box(Modifier.weight(1f)) {
        when {
            filteredList == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            filteredList.isEmpty() -> EmptyState(kind)
            kind == MediaKind.VIDEO -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Summary(R.plurals.recordings_summary, filteredList) }
                items(filteredList, key = { it.uri.toString() }) { VideoRow(it, onMenu) }
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Summary(R.plurals.screenshots_summary, filteredList) }
                items(filteredList, key = { it.uri.toString() }) { ScreenshotCell(it, onMenu) }
            }
        }
        }
        // Play edition (premium has no ad unit); it takes itself off screen while a recording is running - see Ads
        Ads.Banner()
    }

    renameTarget?.let { target ->
        RenameDialog(
            initialName = target.name.substringBeforeLast('.'),
            extension = ".${target.kind.extension}",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                scope.launch { requestAccess(repository.rename(target, newName), PendingEdit.Rename(target, newName)) }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(if (target.kind == MediaKind.VIDEO) R.string.delete_title else R.string.delete_screenshot_title)) },
            text = { Text(stringResource(R.string.delete_message, target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { requestAccess(repository.delete(target), PendingEdit.Delete(target)) }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private class MediaMenuActions(val onRename: (RecordingItem) -> Unit, val onDelete: (RecordingItem) -> Unit)

@Composable
private fun Summary(pluralRes: Int, list: List<RecordingItem>) {
    Text(
        text = LocalContext.current.resources.getQuantityString(pluralRes, list.size, list.size, Format.size(list.sumOf { it.sizeBytes })),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun VideoRow(item: RecordingItem, actions: MediaMenuActions) {
    val context = LocalContext.current
    Card(onClick = { openMedia(context, item.uri, item.kind) }, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp)) {
            VideoThumbnail(
                item = item,
                modifier = Modifier
                    .size(width = 112.dp, height = 72.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = DateUtils.getRelativeTimeSpanString(item.dateAddedMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val resolution = if (item.width > 0 && item.height > 0) " • ${item.width}×${item.height}" else ""
                Text(
                    text = Format.size(item.sizeBytes) + resolution,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MediaMenu(item, actions)
        }
    }
}

@Composable
private fun ScreenshotCell(item: RecordingItem, actions: MediaMenuActions) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height else 9f / 16f)
            .clip(RoundedCornerShape(10.dp))
            .clickable { openMedia(context, item.uri, item.kind) }
    ) {
        VideoThumbnail(item = item, showDuration = false, modifier = Modifier.matchParentSize())
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp),
        ) {
            MediaMenu(item, actions)
        }
    }
}

@Composable
private fun MediaMenu(item: RecordingItem, actions: MediaMenuActions) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun entry(label: Int, icon: ImageVector, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(label)) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = {
                    open = false
                    onClick()
                },
            )
            if (item.kind == MediaKind.VIDEO) {
                entry(R.string.action_play, Icons.Rounded.PlayArrow) { openMedia(context, item.uri, item.kind) }
                entry(R.string.action_edit, Icons.Rounded.ContentCut) { editVideo(context, item.uri) }
            } else {
                entry(R.string.action_view, Icons.Rounded.Image) { openMedia(context, item.uri, item.kind) }
            }
            entry(R.string.action_share, Icons.Rounded.Share) { shareMedia(context, item.uri, item.kind) }
            entry(R.string.action_cloud_backup, Icons.Rounded.CloudUpload) { backupMediaToCloud(context, item.uri, item.kind) }
            entry(R.string.action_rename, Icons.Rounded.DriveFileRenameOutline) { actions.onRename(item) }
            entry(R.string.action_delete, Icons.Rounded.Delete) { actions.onDelete(item) }
        }
    }
}

@Composable
private fun RenameDialog(initialName: String, extension: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    val valid = name.isNotBlank() && name.none { it in INVALID_FILE_CHARS }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                isError = !valid,
                suffix = { Text(extension) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = valid) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun EmptyState(kind: MediaKind) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (kind == MediaKind.VIDEO) Icons.Rounded.VideoLibrary else Icons.Rounded.Image,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(if (kind == MediaKind.VIDEO) R.string.recordings_empty_title else R.string.screenshots_empty_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(if (kind == MediaKind.VIDEO) R.string.recordings_empty_text else R.string.screenshots_empty_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private const val INVALID_FILE_CHARS = "/\\:*?\"<>|"
