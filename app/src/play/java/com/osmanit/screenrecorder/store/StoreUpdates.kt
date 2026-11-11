package com.osmanit.screenrecorder.store

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tells Play edition users about a new version from inside the app, using Google Play's own in-app update
 * flow. Play still does the downloading and installing - this only asks - so it is the update route Play
 * policy allows, unlike the premium edition's self-updater.
 *
 * Without this, people with auto-update on get the new version silently and everyone else never hears of
 * it. The flexible flow is used: Play downloads in the background while the app stays usable, and the app
 * then offers a restart. Two guards come from what this app does:
 *
 *  - The prompt is never raised while a recording is running.
 *  - Installing restarts the app, so [install] refuses while recording; the offer simply waits.
 */
object StoreUpdates {

    private const val TAG = "StoreUpdates"

    private val ready = MutableStateFlow(false)

    /** True once a new version has been downloaded and only needs a restart to take effect. */
    val readyToInstall: StateFlow<Boolean> = ready.asStateFlow()

    private var manager: AppUpdateManager? = null
    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null

    // Asked once per run of the app. Declining is an answer; Play remembers it too, and nagging on every
    // return to the app would be exactly the kind of interruption this is meant to avoid.
    private var offered = false

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) ready.value = true
    }

    /** Call from the activity's onCreate: the result launcher must be registered before the activity starts. */
    fun attach(activity: ComponentActivity) {
        val updateManager = AppUpdateManagerFactory.create(activity)
        manager = updateManager
        launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            // Accepted or declined, Play handles the rest and the listener reports the download
        }
        updateManager.registerListener(listener)
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = check()
            override fun onDestroy(owner: LifecycleOwner) {
                updateManager.unregisterListener(listener)
                // The launcher belongs to this activity; holding it past its life would leak it
                if (manager === updateManager) {
                    manager = null
                    launcher = null
                }
            }
        })
    }

    private fun check() {
        val updateManager = manager ?: return
        updateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                // Downloaded on an earlier visit but never installed: offer the restart again
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    ready.value = true
                    return@addOnSuccessListener
                }
                if (offered) return@addOnSuccessListener
                if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return@addOnSuccessListener
                if (!info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) return@addOnSuccessListener
                if (RecorderStateHolder.state.value !is RecorderState.Idle) return@addOnSuccessListener
                val resultLauncher = launcher ?: return@addOnSuccessListener
                offered = true
                runCatching {
                    updateManager.startUpdateFlowForResult(
                        info,
                        resultLauncher,
                        AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(),
                    )
                }.onFailure { Log.w(TAG, "Could not start the update flow", it) }
            }
            // A copy not installed from Play (a debug build, a sideload) has no update info - stay quiet
            .addOnFailureListener { Log.i(TAG, "No update info: ${it.message}") }
    }

    /** Restarts into the downloaded version. Does nothing while a recording is running. */
    fun install() {
        if (RecorderStateHolder.state.value !is RecorderState.Idle) return
        manager?.completeUpdate()
    }
}
