package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.settings.FacecamShape

/**
 * Round/square camera bubble drawn over other apps, so it is captured into the recording. Drag to move, tap to cycle
 * its size, long-press to switch between front and back cameras.
 */
class FacecamOverlay(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private var useFrontCamera: Boolean,
    private var shape: FacecamShape = FacecamShape.CIRCLE,
    private var borderColor: Int = Color.WHITE,
    private val gameMode: Boolean = false,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    // Starts small so the bubble covers little of the screen; a tap steps it up
    private val sizesDp = intArrayOf(80, 110, 150)
    private var sizeIndex = 0
    private val params = overlayParams(context.dp(sizesDp[sizeIndex]), context.dp(sizesDp[sizeIndex])).apply {
        gravity = Gravity.TOP or Gravity.START
        x = context.dp(16)
        y = context.dp(320)
    }

    private var container: FrameLayout? = null
    private var previewView: PreviewView? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var hot = false

    val isShowing: Boolean get() = container != null

    @SuppressLint("ClickableViewAccessibility") // OverlayTouchHandler calls performClick on a tap
    fun show() {
        if (container != null) return
        val preview = PreviewView(context).apply {
            // TextureView-based mode respects the round clip; SurfaceView would ignore it
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        val frame = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    when (shape) {
                        FacecamShape.CIRCLE -> outline.setOval(0, 0, view.width, view.height)
                        FacecamShape.ROUNDED_RECT -> outline.setRoundRect(0, 0, view.width, view.height, context.dp(20).toFloat())
                        FacecamShape.SQUARE -> outline.setRect(0, 0, view.width, view.height)
                    }
                }
            }
            clipToOutline = true
            foreground = GradientDrawable().apply {
                when (this@FacecamOverlay.shape) {
                    FacecamShape.CIRCLE -> shape = GradientDrawable.OVAL
                    FacecamShape.ROUNDED_RECT -> {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = context.dp(20).toFloat()
                    }
                    FacecamShape.SQUARE -> shape = GradientDrawable.RECTANGLE
                }
                setStroke(context.dp(3), borderColor)
            }
            contentDescription = context.getString(R.string.facecam_description)
            addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            setOnTouchListener(
                OverlayTouchHandler(
                    context, params,
                    onMoved = ::updateLayout,
                    onTap = ::cycleSize,
                    onLongPress = ::switchCamera,
                    onDragEnd = ::keepOnScreen,
                )
            )
        }
        try {
            windowManager.addView(frame, params)
        } catch (e: Exception) {
            Log.w(TAG, "Facecam overlay unavailable", e)
            return
        }
        container = frame
        previewView = preview
        bindCamera()
    }

    fun hide() {
        runCatching { cameraProvider?.unbindAll() }
        cameraProvider = null
        container?.let { runCatching { windowManager.removeViewImmediate(it) } }
        container = null
        previewView = null
    }

    fun onConfigurationChanged() = keepOnScreen()

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = runCatching { future.get() }.getOrNull()
            val view = previewView
            if (provider == null || view == null) return@addListener
            cameraProvider = provider
            val selector = chooseCamera(provider) ?: return@addListener
            val preview = Preview.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        // A small stream is plenty for a bubble and keeps older phones from overheating
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build()
                )
                .setTargetFrameRate(previewFrameRate())
                .build()
            preview.setSurfaceProvider(view.surfaceProvider)
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview)
            } catch (e: Exception) {
                Log.w(TAG, "Camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun chooseCamera(provider: ProcessCameraProvider): CameraSelector? {
        fun has(selector: CameraSelector) = runCatching { provider.hasCamera(selector) }.getOrDefault(false)
        val preferred = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val other = if (useFrontCamera) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        return when {
            has(preferred) -> preferred
            has(other) -> other
            else -> null
        }
    }

    private fun cycleSize() {
        sizeIndex = (sizeIndex + 1) % sizesDp.size
        val size = context.dp(sizesDp[sizeIndex])
        params.width = size
        params.height = size
        keepOnScreen()
    }

    private fun switchCamera() {
        useFrontCamera = !useFrontCamera
        if (container != null) bindCamera()
    }

    private fun keepOnScreen() {
        params.x = params.x.coerceIn(0, (windowManager.screenWidth(context) - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (windowManager.screenHeight(context) - params.height).coerceAtLeast(0))
        updateLayout()
    }

    private fun updateLayout() {
        container?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    /**
     * Camera frames cost far more than their size suggests: on a mid-range chip the camera service alone can take a
     * whole CPU core at 30 fps, enough to make a recording, a live stream or a game stutter. Game mode, and phones
     * not certified for a media performance class, get 15, which still looks smooth in a small bubble.
     */
    private fun previewFrameRate(): Range<Int> = when {
        hot -> Range(HOT_FRAME_RATE, HOT_FRAME_RATE)
        !gameMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.VERSION.MEDIA_PERFORMANCE_CLASS >= Build.VERSION_CODES.R ->
            Range(30, 30)
        else -> Range(15, 15)
    }

    /** The phone is running hot: the camera, among the heaviest things running, slows down until it cools. */
    fun setHot(value: Boolean) {
        if (hot == value) return
        hot = value
        if (container != null) bindCamera()
    }

    private companion object {
        const val TAG = "FacecamOverlay"
        const val HOT_FRAME_RATE = 10
    }
}
