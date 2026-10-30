package com.osmanit.screenrecorder.recording

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.view.setPadding
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.settings.WatermarkPosition

/**
 * Lightweight, non-clickable overlay text rendered over other apps so MediaProjection captures it
 * directly into the screen recording.
 */
class WatermarkOverlay(
    private val context: Context,
    private val settings: RecordingSettings,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var view: TextView? = null

    val isShowing: Boolean get() = view != null

    fun show() {
        if (view != null || !settings.watermarkEnabled || settings.watermarkText.isBlank()) return
        val gravity = when (settings.watermarkPosition) {
            WatermarkPosition.TOP_LEFT -> Gravity.TOP or Gravity.START
            WatermarkPosition.TOP_RIGHT -> Gravity.TOP or Gravity.END
            WatermarkPosition.BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            WatermarkPosition.BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
        }
        val params = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
        ).apply {
            this.gravity = gravity
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = context.dp(16)
            y = context.dp(24)
            // Android 12+ blocks touches that pass through a window more opaque than this, which would dead-zone the corner
            alpha = (settings.watermarkOpacity.coerceIn(10, 100) / 100f).coerceAtMost(PASS_THROUGH_MAX_ALPHA)
        }
        val tv = TextView(context).apply {
            text = settings.watermarkText
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(4f, 2f, 2f, Color.BLACK)
            setPadding(context.dp(6))
        }
        try {
            windowManager.addView(tv, params)
            view = tv
        } catch (_: Exception) {
        }
    }

    fun hide() {
        view?.let { runCatching { windowManager.removeViewImmediate(it) } }
        view = null
    }
}
