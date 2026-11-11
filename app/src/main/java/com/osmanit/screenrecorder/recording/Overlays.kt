package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.util.Format
import java.text.NumberFormat
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val TAG = "Overlays"
private const val RECORDING_COLOR = 0xFFE53935.toInt()
private const val PAUSED_COLOR = 0xFFFFA000.toInt()
// Overlay panels match the app's premium look: deep navy with a fine gold edge, gold for active tools
internal const val ACTIVE_TINT = 0xFFE9B949.toInt()
internal const val PANEL_COLOR = 0xF2111829.toInt()
internal const val PANEL_EDGE = 0x8CE9B949.toInt()

/** Android 12+ blocks touches passing through an overlay unless it is at most this opaque. */
internal const val PASS_THROUGH_MAX_ALPHA = 0.8f

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

/** Window params for an overlay drawn above every app, including full-screen games and notch areas. */
internal fun overlayParams(width: Int, height: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
    width,
    height,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    },
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
        extraFlags,
    PixelFormat.TRANSLUCENT,
).apply {
    // ALWAYS replaces SHORT_EDGES from Android 11 (and is what Android 15 does anyway for apps targeting it);
    // Play flags SHORT_EDGES as deprecated. Android 9 and 10 have only SHORT_EDGES, so they keep it.
    // The field itself only exists from Android 9; touching it on 7 or 8 would crash.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        @Suppress("DEPRECATION")
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
}

internal fun WindowManager.screenWidth(context: Context): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) maximumWindowMetrics.bounds.width() else context.resources.displayMetrics.widthPixels

internal fun WindowManager.screenHeight(context: Context): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) maximumWindowMetrics.bounds.height() else context.resources.displayMetrics.heightPixels

/** Drag to move a window; tap and long-press are reported separately. */
internal class OverlayTouchHandler(
    context: Context,
    private val params: WindowManager.LayoutParams,
    private val onMoved: () -> Unit,
    private val onTap: () -> Unit,
    private val onLongPress: (() -> Unit)? = null,
    private val onDragStart: () -> Unit = {},
    private val onDragEnd: () -> Unit = {},
) : View.OnTouchListener {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())
    private val longPress = Runnable {
        longPressed = true
        onLongPress?.invoke()
    }
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var longPressed = false

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                dragging = false
                longPressed = false
                if (onLongPress != null) handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && !longPressed && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    handler.removeCallbacks(longPress)
                    onDragStart()
                }
                if (dragging) {
                    params.x = startX + dx.roundToInt()
                    params.y = startY + dy.roundToInt()
                    onMoved()
                }
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                when {
                    dragging -> onDragEnd()
                    !longPressed -> {
                        view.performClick()
                        onTap()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (dragging) onDragEnd()
            }
        }
        return true
    }
}

/** Big "3, 2, 1" in the middle of the screen. It never takes touches, and the service removes it before capture starts. */
class CountdownOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var view: TextView? = null

    fun show(secondsLeft: Int) {
        val label = view ?: createView() ?: return
        label.text = NumberFormat.getInstance().format(secondsLeft)
        label.scaleX = 1.4f
        label.scaleY = 1.4f
        label.alpha = 0f
        label.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(350).start()
    }

    fun hide() {
        view?.let { runCatching { windowManager.removeViewImmediate(it) } }
        view = null
    }

    private fun createView(): TextView? {
        val size = context.dp(150)
        val label = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 72f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(PANEL_COLOR)
                setStroke(context.dp(2), PANEL_EDGE)
            }
        }
        val params = overlayParams(size, size, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.CENTER
            alpha = PASS_THROUGH_MAX_ALPHA
        }
        return try {
            windowManager.addView(label, params)
            view = label
            label
        } catch (e: Exception) {
            Log.w(TAG, "Countdown overlay unavailable", e)
            null
        }
    }
}

/**
 * Draggable recording bubble showing the elapsed time. Tapping it opens pause, stop, screenshot, drawing and
 * facecam controls; it snaps to the nearest side when released and collapses again after a few seconds.
 */
/**
 * Timer and controls over other apps while recording. With [shrinkWhenIdle] it shrinks to a small dot at the screen
 * edge a few seconds after each use: Android gives apps no way to keep their own overlay out of a screen capture, so
 * the smallest mark that still shows where it is keeps it out of the way in the video. The dot sits in a larger
 * transparent touch area, which draws nothing, so it is easy to tap.
 */
class FloatingBubble(private val context: Context, private val listener: Listener, private val shrinkWhenIdle: Boolean = false) {

    interface Listener {
        fun onTogglePause()
        fun onStop()
        fun onScreenshot()
        fun onToggleDrawing()
        fun onToggleFacecam()
    }

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val collapse = Runnable { setExpanded(false) }
    private val shrink = Runnable { if (!expanded) setMinimized(true) }
    // Survives hide()/show() (around a screenshot, or to restack over a new tool) so it can't flash into the video
    private var minimized = false
    private var elapsedMs = 0L
    private lateinit var bubbleShape: GradientDrawable
    private val params = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = context.dp(200)
    }

    private var root: LinearLayout? = null
    private lateinit var bubble: TextView
    private lateinit var actions: LinearLayout
    private lateinit var pauseButton: ImageView
    private lateinit var drawButton: ImageView
    private lateinit var facecamButton: ImageView
    private var expanded = false
    private var onRightSide = false
    private var paused = false
    private var drawingActive = false
    private var facecamActive = false

    val isShowing: Boolean get() = root != null

    @SuppressLint("ClickableViewAccessibility") // OverlayTouchHandler calls performClick on a tap
    fun show() {
        if (root != null) return
        bubble = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = context.getString(R.string.bubble_description)
            bubbleShape = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (paused) PAUSED_COLOR else RECORDING_COLOR)
            }
            val touch = OverlayTouchHandler(
                context, params,
                onMoved = ::updateLayout,
                onTap = { setExpanded(!expanded) },
                onDragStart = { if (expanded) setExpanded(false) },
                onDragEnd = {
                    snapToSide()
                    if (!expanded) scheduleShrink()
                },
            )
            setOnTouchListener { view, event ->
                // Grows back at the first touch, so a tap on the dot opens the controls straight away
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    handler.removeCallbacks(shrink)
                    if (minimized) setMinimized(false)
                }
                touch.onTouch(view, event)
            }
        }
        pauseButton = actionButton(R.drawable.ic_pause, R.string.action_pause) { listener.onTogglePause() }
        drawButton = actionButton(R.drawable.ic_brush, R.string.action_draw) { listener.onToggleDrawing() }
        facecamButton = actionButton(R.drawable.ic_facecam, R.string.action_facecam) { listener.onToggleFacecam() }
        actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(context.dp(4), context.dp(2), context.dp(4), context.dp(2))
            background = GradientDrawable().apply {
                cornerRadius = context.dp(26).toFloat()
                setColor(PANEL_COLOR)
                setStroke(context.dp(1), PANEL_EDGE)
            }
            addView(pauseButton)
            addView(actionButton(R.drawable.ic_stop, R.string.action_stop) { listener.onStop() })
            addView(actionButton(R.drawable.ic_screenshot, R.string.action_screenshot) { listener.onScreenshot() })
            addView(drawButton)
            addView(facecamButton)
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (onRightSide) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val pad = context.dp(6)
            setPadding(pad, pad, pad, pad)
            addView(bubble, LinearLayout.LayoutParams(context.dp(BUBBLE_DP), context.dp(BUBBLE_DP)))
            addView(actions, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = context.dp(8)
            })
        }
        try {
            applyBubbleLook()
            windowManager.addView(layout, params)
            root = layout
            refreshButtons()
            if (!minimized) scheduleShrink()
        } catch (e: Exception) {
            Log.w(TAG, "Floating bubble unavailable", e)
        }
    }

    fun hide() {
        handler.removeCallbacks(collapse)
        handler.removeCallbacks(shrink)
        root?.let { runCatching { windowManager.removeViewImmediate(it) } }
        root = null
        expanded = false
    }

    fun update(elapsedMs: Long, paused: Boolean) {
        this.paused = paused
        this.elapsedMs = elapsedMs
        if (root == null) return
        if (!minimized) bubble.text = Format.duration(elapsedMs)
        // The dot keeps the colour, so it still tells recording from paused
        bubbleShape.setColor(if (paused) PAUSED_COLOR else RECORDING_COLOR)
        refreshButtons()
    }

    fun setToolsActive(drawing: Boolean, facecam: Boolean) {
        drawingActive = drawing
        facecamActive = facecam
        if (root != null) refreshButtons()
    }

    /** Re-snaps after rotation so the bubble can't end up off screen. */
    fun onConfigurationChanged() {
        if (root != null) snapToSide()
    }

    private fun refreshButtons() {
        pauseButton.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        pauseButton.contentDescription = context.getString(if (paused) R.string.action_resume else R.string.action_pause)
        drawButton.setColorFilter(if (drawingActive) ACTIVE_TINT else Color.WHITE)
        facecamButton.setColorFilter(if (facecamActive) ACTIVE_TINT else Color.WHITE)
    }

    private fun actionButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(Color.WHITE)
        contentDescription = context.getString(label)
        val pad = context.dp(10)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(44))
        setOnClickListener {
            onClick()
            scheduleCollapse()
        }
    }

    private fun setExpanded(value: Boolean) {
        val layout = root ?: return
        expanded = value
        actions.visibility = if (value) View.VISIBLE else View.GONE
        if (onRightSide) {
            layout.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            params.x = windowManager.screenWidth(context) - layout.measuredWidth
            updateLayout()
        }
        if (value) {
            scheduleCollapse()
            handler.removeCallbacks(shrink)
        } else {
            handler.removeCallbacks(collapse)
            scheduleShrink()
        }
    }

    private fun setMinimized(value: Boolean) {
        if (minimized == value) return
        minimized = value
        if (root == null) return
        applyBubbleLook()
        snapToSide()
    }

    /** Full bubble with the timer, or a small dot inset in a transparent, still finger-sized touch area. */
    private fun applyBubbleLook() {
        val size = context.dp(if (minimized) DOT_TOUCH_DP else BUBBLE_DP)
        bubble.layoutParams = (bubble.layoutParams as LinearLayout.LayoutParams).apply {
            width = size
            height = size
        }
        bubbleShape.setStroke(context.dp(if (minimized) 1 else 2), 0x80FFFFFF.toInt())
        bubble.background = if (minimized) InsetDrawable(bubbleShape, context.dp((DOT_TOUCH_DP - DOT_DP) / 2)) else bubbleShape
        bubble.elevation = if (minimized) 0f else context.dp(6).toFloat()
        bubble.text = if (minimized) "" else Format.duration(elapsedMs)
    }

    private fun scheduleShrink() {
        if (!shrinkWhenIdle) return
        handler.removeCallbacks(shrink)
        handler.postDelayed(shrink, SHRINK_DELAY_MS)
    }

    private fun scheduleCollapse() {
        handler.removeCallbacks(collapse)
        handler.postDelayed(collapse, COLLAPSE_DELAY_MS)
    }

    private fun snapToSide() {
        val layout = root ?: return
        layout.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val width = layout.measuredWidth
        val screenWidth = windowManager.screenWidth(context)
        onRightSide = params.x + width / 2 > screenWidth / 2
        // Keep the bubble on the screen edge and let the actions open towards the middle
        layout.layoutDirection = if (onRightSide) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        params.x = if (onRightSide) screenWidth - width else 0
        params.y = params.y.coerceIn(0, (windowManager.screenHeight(context) - layout.measuredHeight).coerceAtLeast(0))
        updateLayout()
    }

    private fun updateLayout() {
        root?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private companion object {
        const val COLLAPSE_DELAY_MS = 5_000L
        const val SHRINK_DELAY_MS = 3_000L
        const val BUBBLE_DP = 58
        const val DOT_DP = 10
        const val DOT_TOUCH_DP = 34
    }
}
