package com.osmanit.screenrecorder.ui

import android.app.Activity
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.facebook.AccessToken
import com.facebook.CallbackManager
import com.facebook.FacebookCallback
import com.facebook.FacebookException
import com.facebook.login.LoginBehavior
import com.facebook.login.LoginManager
import com.facebook.login.LoginResult
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.live.FacebookLive
import com.osmanit.screenrecorder.live.FacebookPrivacy
import com.osmanit.screenrecorder.live.FacebookTarget
import com.osmanit.screenrecorder.live.LiveApiException
import com.osmanit.screenrecorder.live.LiveEndpoint
import com.osmanit.screenrecorder.live.YouTubeLive
import com.osmanit.screenrecorder.live.YouTubePrivacy
import com.osmanit.screenrecorder.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LiveConnect"

/** A line under the button: progress, the outcome, or what went wrong. */
private sealed interface ConnectStatus {
    data object Idle : ConnectStatus
    data object Working : ConnectStatus
    data class Ready(val title: String) : ConnectStatus
    data class Error(val message: String) : ConnectStatus
}

@Composable
fun YouTubeConnectSection(onReady: (LiveEndpoint) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaultTitle = stringResource(R.string.live_default_title)
    val notEnabled = stringResource(R.string.live_error_youtube_not_enabled)
    val cancelled = stringResource(R.string.live_error_cancelled)
    var title by remember { mutableStateOf(defaultTitle) }
    var privacy by remember { mutableStateOf(YouTubePrivacy.PUBLIC) }
    var status by remember { mutableStateOf<ConnectStatus>(ConnectStatus.Idle) }
    val authClient = remember { Identity.getAuthorizationClient(context) }

    fun create(accessToken: String?) {
        if (accessToken.isNullOrBlank()) {
            status = ConnectStatus.Error(cancelled)
            return
        }
        val eventTitle = title.trim().ifBlank { defaultTitle }
        scope.launch {
            status = try {
                val endpoint = withContext(Dispatchers.IO) { YouTubeLive.createEvent(accessToken, eventTitle, privacy) }
                onReady(endpoint)
                ConnectStatus.Ready(eventTitle)
            } catch (e: Exception) {
                Log.w(TAG, "YouTube live event failed", e)
                ConnectStatus.Error(if ((e as? LiveApiException)?.reason == YouTubeLive.REASON_NOT_ENABLED) notEnabled else errorText(context, e))
            }
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            status = ConnectStatus.Error(cancelled)
            return@rememberLauncherForActivityResult
        }
        create(runCatching { authClient.getAuthorizationResultFromIntent(result.data).accessToken }.getOrNull())
    }

    fun start() {
        status = ConnectStatus.Working
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(YouTubeLive.SCOPE))).build()
        authClient.authorize(request)
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                // Already granted once: Google hands the token straight back, no screens shown
                if (result.hasResolution() && pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    create(result.accessToken)
                }
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "YouTube authorization failed", e)
                status = ConnectStatus.Error(errorText(context, e))
            }
    }

    ConnectCard(
        heading = stringResource(R.string.live_connect_youtube_title),
        note = stringResource(R.string.live_connect_youtube_note),
    ) {
        TitleField(title) { title = it }
        PrivacyChips(
            options = listOf(
                YouTubePrivacy.PUBLIC to R.string.live_privacy_public,
                YouTubePrivacy.UNLISTED to R.string.live_privacy_unlisted,
                YouTubePrivacy.PRIVATE to R.string.live_privacy_private,
            ),
            selected = privacy,
            onSelect = { privacy = it },
        )
        ConnectButton(
            text = stringResource(if (status is ConnectStatus.Ready) R.string.live_create_again else R.string.live_connect_youtube),
            working = status == ConnectStatus.Working,
            onClick = ::start,
        )
        StatusLine(status)
    }
}

@Composable
fun FacebookConnectSection(onReady: (LiveEndpoint) -> Unit) {
    val context = LocalContext.current
    remember { FacebookLive.ensureInitialized(context) }
    val scope = rememberCoroutineScope()
    val defaultTitle = stringResource(R.string.live_default_title)
    val profileLabel = stringResource(R.string.live_target_profile)
    val cancelled = stringResource(R.string.live_error_cancelled)
    var token by remember { mutableStateOf(FacebookLive.currentToken()) }
    var targets by remember { mutableStateOf<List<FacebookTarget>>(emptyList()) }
    var target by remember { mutableStateOf<FacebookTarget?>(null) }
    var title by remember { mutableStateOf(defaultTitle) }
    var privacy by remember { mutableStateOf(FacebookPrivacy.EVERYONE) }
    var status by remember { mutableStateOf<ConnectStatus>(ConnectStatus.Idle) }

    val callbackManager = remember { CallbackManager.Factory.create() }
    // Prefer handing off to the Facebook app itself (no browser tab) when it's installed; fall back to the web dialog otherwise
    val contract = remember {
        LoginManager.getInstance().setLoginBehavior(LoginBehavior.NATIVE_WITH_FALLBACK)
        LoginManager.getInstance().createLogInActivityResultContract(callbackManager, null)
    }
    val login = rememberLauncherForActivityResult(contract) { }
    DisposableEffect(callbackManager) {
        LoginManager.getInstance().registerCallback(callbackManager, object : FacebookCallback<LoginResult> {
            override fun onSuccess(result: LoginResult) {
                status = ConnectStatus.Idle
                token = FacebookLive.currentToken()
                if (token == null) status = ConnectStatus.Error(context.getString(R.string.live_error_facebook_permission))
            }

            override fun onCancel() {
                status = ConnectStatus.Error(cancelled)
            }

            override fun onError(error: FacebookException) {
                Log.w(TAG, "Facebook login failed", error)
                status = ConnectStatus.Error(errorText(context, error))
            }
        })
        onDispose { LoginManager.getInstance().unregisterCallback(callbackManager) }
    }

    // Pages are listed once per sign-in; the profile is always the first choice
    LaunchedEffect(token) {
        val signedIn = token ?: return@LaunchedEffect
        val loaded = runCatching { withContext(Dispatchers.IO) { FacebookLive.targets(signedIn, profileLabel) } }
            .onFailure { Log.w(TAG, "Listing Facebook pages failed", it) }
            .getOrElse { listOf(FacebookTarget(signedIn.userId, profileLabel, pageToken = null)) }
        targets = loaded
        target = loaded.firstOrNull { it.id == target?.id } ?: loaded.first()
    }

    fun create(signedIn: AccessToken, chosen: FacebookTarget) {
        val eventTitle = title.trim().ifBlank { defaultTitle }
        status = ConnectStatus.Working
        scope.launch {
            status = try {
                val endpoint = withContext(Dispatchers.IO) { FacebookLive.createLiveVideo(signedIn, chosen, eventTitle, privacy) }
                onReady(endpoint)
                ConnectStatus.Ready(eventTitle)
            } catch (e: Exception) {
                Log.w(TAG, "Facebook live video failed", e)
                ConnectStatus.Error(errorText(context, e))
            }
        }
    }

    ConnectCard(
        heading = stringResource(R.string.live_connect_facebook_title),
        note = stringResource(R.string.live_connect_facebook_note),
    ) {
        val signedIn = token
        if (signedIn == null) {
            ConnectButton(
                text = stringResource(R.string.live_connect_facebook),
                working = status == ConnectStatus.Working,
                onClick = {
                    status = ConnectStatus.Working
                    login.launch(FacebookLive.PERMISSIONS)
                },
            )
            StatusLine(status)
            return@ConnectCard
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.live_facebook_signed_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                FacebookLive.signOut()
                token = null
                targets = emptyList()
                target = null
                status = ConnectStatus.Idle
            }) { Text(stringResource(R.string.live_facebook_sign_out)) }
        }
        if (targets.size > 1) {
            Text(stringResource(R.string.live_target_label), style = MaterialTheme.typography.labelMedium)
            TargetChips(targets, target) { target = it }
        }
        TitleField(title) { title = it }
        if (target?.isProfile != false) {
            PrivacyChips(
                options = listOf(
                    FacebookPrivacy.EVERYONE to R.string.live_privacy_public,
                    FacebookPrivacy.FRIENDS to R.string.live_privacy_friends,
                    FacebookPrivacy.ONLY_ME to R.string.live_privacy_only_me,
                ),
                selected = privacy,
                onSelect = { privacy = it },
            )
        }
        ConnectButton(
            text = stringResource(if (status is ConnectStatus.Ready) R.string.live_create_again else R.string.live_create_facebook),
            working = status == ConnectStatus.Working,
            onClick = { target?.let { create(signedIn, it) } },
        )
        StatusLine(status)
    }
}

@Composable
private fun ConnectCard(heading: String, note: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, Gold.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(heading, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun TitleField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.live_event_title_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> PrivacyChips(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(stringResource(label)) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetChips(targets: List<FacebookTarget>, selected: FacebookTarget?, onSelect: (FacebookTarget) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        targets.forEach { target ->
            FilterChip(selected = selected?.id == target.id, onClick = { onSelect(target) }, label = { Text(target.name) })
        }
    }
}

@Composable
private fun ConnectButton(text: String, working: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !working, modifier = Modifier.fillMaxWidth()) {
        if (working) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.live_connecting))
        } else {
            Text(text)
        }
    }
}

@Composable
private fun StatusLine(status: ConnectStatus) {
    when (status) {
        is ConnectStatus.Ready -> Text(
            stringResource(R.string.live_key_ready, status.title),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is ConnectStatus.Error -> Text(status.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        ConnectStatus.Idle, ConnectStatus.Working -> Unit
    }
}

private fun errorText(context: android.content.Context, error: Throwable): String =
    context.getString(R.string.live_error_generic, error.message ?: error.javaClass.simpleName)
