package com.osmanit.screenrecorder.recording

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Stops the display from timing out while a recording runs. Once the screen goes off Android hands screen
 * capture nothing but black frames (the audio carries on), so a CPU wake lock alone is no help: the display
 * itself has to stay on. The power button still turns it off.
 */
class ScreenAwake(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var keepOnView: View? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun start() {
        if (wakeLock != null) return
        // Deprecated but still honoured for a foreground service, and it needs no overlay permission
        @Suppress("DEPRECATION", "WakelockTimeout")
        wakeLock = context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "ScreenRecorder:screen")
            ?.apply { setReferenceCounted(false); acquire() }
        // The window flag is the documented route; some vendors ignore screen wake locks from background apps
        if (Settings.canDrawOverlays(context)) addKeepOnWindow()
    }

    fun stop() {
        keepOnView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        keepOnView = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun addKeepOnWindow() {
        val params = overlayParams(
            1,
            1,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = PASS_THROUGH_MAX_ALPHA
        }
        val view = View(context)
        try {
            windowManager.addView(view, params)
            keepOnView = view
        } catch (_: Exception) {
        }
    }
}
