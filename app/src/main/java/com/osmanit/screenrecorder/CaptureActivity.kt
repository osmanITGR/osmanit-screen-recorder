package com.osmanit.screenrecorder

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.osmanit.screenrecorder.recording.RecorderService
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import com.osmanit.screenrecorder.settings.AudioSource
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.SettingsRepository
import com.osmanit.screenrecorder.ui.AppAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Invisible activity that runs the permission and screen-capture consent flow, then hands the token to
 * [RecorderService]. The app's buttons, the Quick Settings tiles and the launcher shortcuts all go through it.
 */
class CaptureActivity : ComponentActivity() {

    private var settings: RecordingSettings? = null
    private var flowLaunched = false
    private var overlayDialog: AlertDialog? = null
    private val isScreenshot: Boolean get() = intent.getStringExtra(EXTRA_MODE) == MODE_SCREENSHOT

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        var current = settings ?: return@registerForActivityResult finish()
        if (results[Manifest.permission.WRITE_EXTERNAL_STORAGE] == false) {
            Toast.makeText(this, R.string.toast_storage_permission, Toast.LENGTH_LONG).show()
            finish()
            return@registerForActivityResult
        }
        if (results[Manifest.permission.RECORD_AUDIO] == false) {
            current = current.copy(audioSource = AudioSource.NONE)
            Toast.makeText(this, R.string.toast_no_audio_permission, Toast.LENGTH_LONG).show()
        }
        if (results[Manifest.permission.CAMERA] == false) current = current.copy(facecamOnStart = false)
        settings = current
        checkOverlayPermission()
    }

    private val overlayLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        requestCapture()
    }

    private val captureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val current = settings
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null && current != null) {
            val serviceIntent = if (isScreenshot) {
                RecorderService.screenshotIntent(this, result.resultCode, data)
            } else {
                RecorderService.startIntent(this, result.resultCode, data, current)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            Toast.makeText(this, R.string.toast_capture_cancelled, Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = savedInstanceState?.getBundle(KEY_SETTINGS)?.let(RecordingSettings::fromBundle)
        flowLaunched = savedInstanceState?.getBoolean(KEY_FLOW_LAUNCHED) ?: false
        if (savedInstanceState?.getBoolean(KEY_OVERLAY_DIALOG) == true) {
            showOverlayExplanation()
            return
        }
        if (flowLaunched) return // recreated while a system dialog is open; its result is still delivered

        // Premium not paid for (or too old to run): the tiles and shortcuts land here, so send them to the main
        // screen, which says what is needed. The Play edition is always open.
        if (!AppAccess.isOpen(this)) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }

        val state = RecorderStateHolder.state.value
        if (isScreenshot && state is RecorderState.Recording) {
            // The running (already foreground) session grabs a frame without new consent; wait for panels to close first
            startService(RecorderService.captureFrameIntent(this, PANEL_CLOSE_DELAY_MS))
            finish()
            return
        }
        if (state != RecorderState.Idle) {
            finish()
            return
        }
        lifecycleScope.launch {
            val loaded = settings ?: SettingsRepository(this@CaptureActivity).settings.first()
            settings = loaded
            requestPermissions(loaded)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        settings?.let { outState.putBundle(KEY_SETTINGS, it.toBundle()) }
        outState.putBoolean(KEY_FLOW_LAUNCHED, flowLaunched)
        outState.putBoolean(KEY_OVERLAY_DIALOG, overlayDialog != null)
    }

    private fun requestPermissions(current: RecordingSettings) {
        val needed = buildList {
            // Android 9 and older can only write to shared Movies/Pictures with the storage permission
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !isGranted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            if (!isScreenshot) {
                if (current.audioSource != AudioSource.NONE && !isGranted(Manifest.permission.RECORD_AUDIO)) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (current.facecamOnStart && !isGranted(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isGranted(Manifest.permission.POST_NOTIFICATIONS)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        flowLaunched = true
        if (needed.isEmpty()) checkOverlayPermission() else permissionLauncher.launch(needed.toTypedArray())
    }

    /** The bubble, facecam and watermark draw over other apps; ask only when one of them is switched on. */
    private fun checkOverlayPermission() {
        val current = settings
        val wantsOverlay = current != null && (current.floatingBubble || current.facecamOnStart || current.watermarkEnabled)
        if (isScreenshot || !wantsOverlay || Settings.canDrawOverlays(this)) {
            requestCapture()
            return
        }
        showOverlayExplanation()
    }

    // Explain first: dropping the user into a system screen with no reason given is what makes people deny it
    private fun showOverlayExplanation() {
        overlayDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.overlay_prompt_title)
            .setMessage(R.string.overlay_prompt_message)
            .setPositiveButton(R.string.setup_open_settings) { _, _ ->
                overlayDialog = null
                try {
                    overlayLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } catch (e: ActivityNotFoundException) {
                    requestCapture()
                }
            }
            .setNegativeButton(R.string.overlay_prompt_skip) { _, _ ->
                overlayDialog = null
                requestCapture()
            }
            .setOnCancelListener {
                overlayDialog = null
                requestCapture()
            }
            .show()
    }

    override fun onDestroy() {
        // Recreated (e.g. rotated) while asking: drop this copy quietly, the new activity shows it again
        overlayDialog?.setOnCancelListener(null)
        overlayDialog?.dismiss()
        super.onDestroy()
    }

    private fun requestCapture() {
        flowLaunched = true
        val manager = getSystemService(MediaProjectionManager::class.java)
        try {
            // Skip the Android 14+ "a single app" choice: that mode ties capture to one app and drops it (silently,
            // with no callback reason) as soon as the user switches away, which is exactly what we record through.
            // Forcing the whole-device config only offers "Entire screen", so recording survives app switches.
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (settings?.captureSingleApp == true) {
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                } else {
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                }
            } else {
                manager.createScreenCaptureIntent()
            }
            captureLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.error_start_failed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val KEY_SETTINGS = "settings"
        private const val KEY_FLOW_LAUNCHED = "flow_launched"
        private const val KEY_OVERLAY_DIALOG = "overlay_dialog"
        private const val EXTRA_MODE = "mode"
        private const val MODE_SCREENSHOT = "screenshot"
        private const val PANEL_CLOSE_DELAY_MS = 600L

        fun recordIntent(context: Context): Intent = Intent(context, CaptureActivity::class.java)

        fun screenshotIntent(context: Context): Intent =
            Intent(context, CaptureActivity::class.java).putExtra(EXTRA_MODE, MODE_SCREENSHOT)
    }
}
