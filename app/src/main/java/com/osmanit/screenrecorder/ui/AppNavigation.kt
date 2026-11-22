package com.osmanit.screenrecorder.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.ads.Ads
import com.osmanit.screenrecorder.recording.CaptureAssist
import com.osmanit.screenrecorder.store.StoreUpdates
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.RecorderEvent
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import com.osmanit.screenrecorder.recording.RecordingNotifications
import com.osmanit.screenrecorder.settings.SettingsRepository
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.InkMuted
import com.osmanit.screenrecorder.theme.Navy
import com.osmanit.screenrecorder.theme.OnGold
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class Destination(val route: String, @param:StringRes val label: Int, val icon: ImageVector) {
    HOME("home", R.string.nav_record, Icons.Rounded.RadioButtonChecked),
    RECORDINGS("recordings", R.string.nav_recordings, Icons.Rounded.VideoLibrary),
    CALLS("calls", R.string.nav_calls, Icons.Rounded.Call),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings),
}

@Composable
fun MainAppNavigation() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val repo = remember { SettingsRepository(context) }
    val setupFlow = remember(repo) { repo.setupDone.map<Boolean, Boolean?> { it } }
    val setupDone by setupFlow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var inCallGuideOpen by rememberSaveable { mutableStateOf(false) }

    when (setupDone) {
        // Still reading; showing the main screen here would flash it before the setup guide on first launch
        null -> {
            Box(Modifier.fillMaxSize().premiumBackground())
            return
        }
        false -> {
            SetupScreen(onDone = { scope.launch { repo.markSetupDone() } })
            return
        }
        true -> Unit
    }

    if (inCallGuideOpen) InCallAudioGuideDialog(onDismiss = { inCallGuideOpen = false })

    // Play edition only: a new version has been downloaded by Play and only needs a restart. It stays on
    // screen until answered, since dismissing it by accident would mean waiting for the next run.
    val updateReady by StoreUpdates.readyToInstall.collectAsStateWithLifecycle()
    LaunchedEffect(updateReady) {
        if (!updateReady) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = context.getString(R.string.store_update_ready),
            actionLabel = context.getString(R.string.store_update_restart),
            duration = SnackbarDuration.Indefinite,
        )
        if (result == SnackbarResult.ActionPerformed) StoreUpdates.install()
    }

    LaunchedEffect(Unit) {
        RecorderStateHolder.events.collect { event ->
            when (event) {
                is RecorderEvent.Saved -> {
                    val message = when {
                        event.stoppedByProjectionRevoked -> R.string.notification_saved_projection_revoked
                        event.stoppedForLowStorage -> R.string.notification_saved_low_storage
                        else -> R.string.snackbar_saved
                    }
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(message),
                        actionLabel = context.getString(R.string.action_play),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) openMedia(context, event.uri, MediaKind.VIDEO)
                }
                is RecorderEvent.Failed -> snackbarHostState.showSnackbar(context.getString(RecordingNotifications.failureText(event.reason)))
                RecorderEvent.AudioLimited -> snackbarHostState.showSnackbar(context.getString(R.string.toast_audio_limited))
                is RecorderEvent.MicSilencedByCall -> {
                    // Either the fix is one tap away, or this edition can only explain what Android is doing
                    val explainOnly = !event.assistAvailable && CaptureAssist.explainsInCallLimit
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(
                            if (event.assistAvailable) R.string.in_call_audio_offer_message
                            else R.string.mic_silenced_by_call_message
                        ),
                        actionLabel = when {
                            event.assistAvailable -> context.getString(R.string.action_enable)
                            explainOnly -> context.getString(R.string.action_learn_more)
                            else -> null
                        },
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        if (event.assistAvailable) {
                            inCallGuideOpen = true
                        } else {
                            // Settings › Audio holds the full explanation
                            navController.navigateTo(Destination.SETTINGS.route)
                        }
                    }
                }
                RecorderEvent.SecureContentDetected -> snackbarHostState.showSnackbar(
                    message = context.getString(R.string.secure_content_message),
                    duration = SnackbarDuration.Long,
                )
                is RecorderEvent.ScreenshotSaved -> {
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.notification_screenshot_saved),
                        actionLabel = context.getString(R.string.action_view),
                        withDismissAction = true,
                    )
                    if (result == SnackbarResult.ActionPerformed) openMedia(context, event.uri, MediaKind.SCREENSHOT)
                }
            }
        }
    }

    // Every tab draws on the same premium backdrop; the scaffold itself stays transparent over it
    Scaffold(
        modifier = Modifier.premiumBackground(),
        containerColor = Color.Transparent,
        // A transparent container gives no content colour of its own, so text would fall back to black
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = Navy.copy(alpha = 0.96f), tonalElevation = 0.dp) {
                Destination.entries.filter { it != Destination.CALLS || Edition.callsScreen != null }.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            // A tab switch is a break between tasks; an interstitial may take it (see FullScreenAds)
                            if (currentRoute != destination.route) Ads.onTabChanged()
                            navController.navigateTo(destination.route)
                        },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(stringResource(destination.label)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = OnGold,
                            selectedTextColor = Gold,
                            indicatorColor = Gold,
                            unselectedIconColor = InkMuted,
                            unselectedTextColor = InkMuted,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Destination.HOME.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Destination.HOME.route) {
                HomeScreen(
                    onOpenSettings = { navController.navigateTo(Destination.SETTINGS.route) },
                    onOpenRecordings = { navController.navigateTo(Destination.RECORDINGS.route) },
                )
            }
            composable(Destination.RECORDINGS.route) { RecordingsScreen() }
            // Only the premium edition has the Calls tab; the Play edition leaves it out entirely
            Edition.callsScreen?.let { calls -> composable(Destination.CALLS.route) { calls() } }
            composable(Destination.SETTINGS.route) { SettingsScreen() }
        }
        // Scrolled content passes under the status bar; a navy veil keeps the clock and icons readable over it
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(Navy.copy(alpha = 0.92f))
        )
    }
}

private fun NavHostController.navigateTo(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
