package com.osmanit.screenrecorder.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.calls.CallRecorderService
import com.osmanit.screenrecorder.calls.shizuku.ShizukuAvailability
import com.osmanit.screenrecorder.calls.shizuku.ShizukuState
import com.osmanit.screenrecorder.settings.CallRecordRule
import com.osmanit.screenrecorder.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PrivilegedAccessState { NONE, SHIZUKU_NEEDS_PERMISSION, SHIZUKU_READY, ROOT_READY }

private fun requiredRuntimePermissions(): List<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}

private fun privilegedAccessState(context: Context): PrivilegedAccessState = when {
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAPTURE_AUDIO_OUTPUT) == PackageManager.PERMISSION_GRANTED ->
        PrivilegedAccessState.ROOT_READY
    else -> when (ShizukuAvailability.state()) {
        ShizukuState.READY -> PrivilegedAccessState.SHIZUKU_READY
        ShizukuState.NEEDS_PERMISSION -> PrivilegedAccessState.SHIZUKU_NEEDS_PERMISSION
        ShizukuState.NOT_RUNNING -> PrivilegedAccessState.NONE
    }
}

/**
 * Bottom-nav tab for call recording. Needs a Magisk priv-app mount or Shizuku to actually produce non-silent
 * audio (see calls/CallRecorderService.kt and magisk-module/README.md) - runtime mic/phone-state permissions
 * alone are never enough, which is why this has its own gating separate from the rest of the app's permissions.
 */
@Composable
fun CallsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var runtimeGranted by remember { mutableStateOf(requiredRuntimePermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) }
    var privilegedAccess by remember { mutableStateOf(privilegedAccessState(context)) }

    fun refresh() {
        runtimeGranted = requiredRuntimePermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        privilegedAccess = privilegedAccessState(context)
        if (runtimeGranted && privilegedAccess != PrivilegedAccessState.NONE) CallRecorderService.start(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    // Re-checks Shizuku/priv-app state whenever the user comes back to this tab/app (e.g. after starting Shizuku)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when {
        !runtimeGranted -> PermissionGate(
            modifier = modifier,
            icon = Icons.Rounded.Mic,
            title = stringResource(R.string.calls_permission_title),
            body = stringResource(R.string.calls_permission_body),
            actionLabel = stringResource(R.string.calls_action_grant),
            onAction = {
                val missing = requiredRuntimePermissions().filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
            },
        )
        privilegedAccess == PrivilegedAccessState.NONE -> PermissionGate(
            modifier = modifier,
            icon = Icons.Rounded.Lock,
            title = stringResource(R.string.calls_privileged_access_title),
            body = stringResource(R.string.calls_privileged_access_body),
        )
        privilegedAccess == PrivilegedAccessState.SHIZUKU_NEEDS_PERMISSION -> PermissionGate(
            modifier = modifier,
            icon = Icons.Rounded.LockOpen,
            title = stringResource(R.string.calls_shizuku_permission_title),
            body = stringResource(R.string.calls_shizuku_permission_body),
            actionLabel = stringResource(R.string.calls_action_grant),
            onAction = { ShizukuAvailability.requestPermission { refresh() } },
        )
        else -> CallRecordingsList(modifier = modifier)
    }
}

@Composable
private fun PermissionGate(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(bottom = 16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

private data class CallRecordingItem(val uri: Uri, val name: String, val dateAddedMs: Long)

@Composable
private fun CallRecordingsList(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<CallRecordingItem>?>(null) }
    var deleteTarget by remember { mutableStateOf<CallRecordingItem?>(null) }

    val repository = remember { SettingsRepository(context) }
    val settingsState by repository.settings.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { loadCallRecordings(context) }
    }

    Column(modifier.fillMaxSize()) {
        settingsState?.let { s ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // "Unknown numbers only" needs the caller's number, which apps can't read without call-log access
                val offered = CallRecordRule.entries.filter { it != CallRecordRule.UNKNOWN_ONLY }
                val effective = if (s.callRecordRule == CallRecordRule.UNKNOWN_ONLY) CallRecordRule.ALL else s.callRecordRule
                offered.forEach { rule ->
                    val selected = effective == rule
                    FilterChip(
                        selected = selected,
                        onClick = { scope.launch { repository.update { it.copy(callRecordRule = rule) } } },
                        label = {
                            Text(
                                stringResource(
                                    when (rule) {
                                        CallRecordRule.ALL -> R.string.call_rule_all
                                        CallRecordRule.UNKNOWN_ONLY -> R.string.call_rule_unknown
                                        CallRecordRule.MANUAL -> R.string.call_rule_manual
                                    }
                                )
                            )
                        }
                    )
                }
            }
        }
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.calls_recordings_empty_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.calls_recordings_empty_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(list, key = { it.uri.toString() }) { item ->
                    CallRecordingRow(item, onDelete = { deleteTarget = item })
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.calls_delete_title)) },
            text = { Text(stringResource(R.string.calls_delete_message, target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        withContext(Dispatchers.IO) { context.contentResolver.delete(target.uri, null, null) }
                        items = withContext(Dispatchers.IO) { loadCallRecordings(context) }
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun CallRecordingRow(item: CallRecordingItem, onDelete: () -> Unit) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = DateUtils.getRelativeTimeSpanString(item.dateAddedMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(item.uri, "audio/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                launchOrToast(context, intent)
            }) { Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_play)) }
            IconButton(onClick = {
                val share = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, item.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                launchOrToast(context, Intent.createChooser(share, null))
            }) { Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share)) }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete)) }
        }
    }
}

private fun loadCallRecordings(context: Context): List<CallRecordingItem> {
    val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATE_ADDED)
    val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
    val args = arrayOf("Music/CallRecordings%")
    val result = mutableListOf<CallRecordingItem>()
    context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, args, "${MediaStore.Audio.Media.DATE_ADDED} DESC")
        ?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            while (cursor.moveToNext()) {
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol))
                result += CallRecordingItem(uri = uri, name = cursor.getString(nameCol), dateAddedMs = cursor.getLong(dateCol) * 1000)
            }
        }
    return result
}
