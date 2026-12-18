package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.osmanit.screenrecorder.R
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class DrawingTool {
    PEN, ARROW, RECTANGLE, CIRCLE, HIGHLIGHTER
}

/** Strokes drawn on screen, kept as flat x/y lists so they can be undone and tested without Android graphics. */
class DrawingModel {

    class Stroke(
        val color: Int,
        val widthPx: Float,
        val tool: DrawingTool = DrawingTool.PEN,
    ) {
        val points = ArrayList<Float>()
    }

    private val strokes = ArrayList<Stroke>()

    val strokeList: List<Stroke> get() = strokes

    fun begin(x: Float, y: Float, color: Int, widthPx: Float, tool: DrawingTool = DrawingTool.PEN) {
        strokes += Stroke(color, widthPx, tool).apply {
            points += x
            points += y
        }
    }

    fun extend(x: Float, y: Float) {
        val stroke = strokes.lastOrNull() ?: return
        if (stroke.tool == DrawingTool.PEN || stroke.tool == DrawingTool.HIGHLIGHTER) {
            stroke.points.add(x)
            stroke.points.add(y)
        } else {
            // For ARROW, RECTANGLE, CIRCLE: replace the end point (start point remains at indices 0,1)
            if (stroke.points.size < 4) {
                stroke.points.add(x)
                stroke.points.add(y)
            } else {
                stroke.points[2] = x
                stroke.points[3] = y
            }
        }
    }

    fun undo(): Boolean = strokes.removeLastOrNull() != null

    fun clear() = strokes.clear()
}

/**
 * Screen annotation: a full-screen canvas plus a small toolbar. With the pen off, strokes stay visible while
 * touches pass through to the app underneath.
 */
class DrawingOverlay(private val context: Context, private val onClose: () -> Unit) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val model = DrawingModel()
    private val colors = intArrayOf(0xFFE53935.toInt(), 0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), Color.WHITE)
    private val canvasParams = overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    private val toolbarParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = context.dp(56)
    }

    private var canvasView: CanvasView? = null
    private var toolbar: LinearLayout? = null
    private lateinit var toolButtons: Map<DrawingTool, ImageView>
    private val swatches = ArrayList<View>()
    private var penOn = true
    private var currentTool = DrawingTool.PEN

    val isShowing: Boolean get() = canvasView != null

    fun show() {
        if (canvasView != null) return
        val canvas = CanvasView(context, model).apply { strokeColor = colors[0] }
        val bar = buildToolbar()
        try {
            windowManager.addView(canvas, canvasParams)
            windowManager.addView(bar, toolbarParams)
        } catch (e: Exception) {
            Log.w(TAG, "Drawing overlay unavailable", e)
            runCatching { windowManager.removeViewImmediate(canvas) }
            return
        }
        canvasView = canvas
        toolbar = bar
        selectColor(0)
        selectTool(DrawingTool.PEN)
        setPen(true)
    }

    fun hide() {
        canvasView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        toolbar?.let { runCatching { windowManager.removeViewImmediate(it) } }
        canvasView = null
        toolbar = null
    }

    /** Hides only the toolbar, e.g. while a screenshot is taken; the drawing itself stays. */
    fun setToolbarVisible(visible: Boolean) {
        toolbar?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    /**
     * Tools and actions on one row, colours on a second: a single row was wider than many phones (about 466dp
     * against 360-411dp screens), which pushed the Close button off the screen so drawing couldn't be left.
     */
    private fun buildToolbar(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(context.dp(6), context.dp(4), context.dp(6), context.dp(6))
        background = GradientDrawable().apply {
            cornerRadius = context.dp(26).toFloat()
            setColor(PANEL_COLOR)
            setStroke(context.dp(1), PANEL_EDGE)
        }

        val penBtn = toolButton(R.drawable.ic_brush, R.string.draw_tool_pen) {
            if (!penOn) setPen(true)
            selectTool(DrawingTool.PEN)
        }
        val arrowBtn = toolButton(R.drawable.ic_arrow_tool, R.string.draw_tool_arrow) {
            if (!penOn) setPen(true)
            selectTool(DrawingTool.ARROW)
        }
        val rectBtn = toolButton(R.drawable.ic_rect_tool, R.string.draw_tool_rect) {
            if (!penOn) setPen(true)
            selectTool(DrawingTool.RECTANGLE)
        }
        val circleBtn = toolButton(R.drawable.ic_circle_tool, R.string.draw_tool_circle) {
            if (!penOn) setPen(true)
            selectTool(DrawingTool.CIRCLE)
        }
        val highlighterBtn = toolButton(R.drawable.ic_highlighter_tool, R.string.draw_tool_highlighter) {
            if (!penOn) setPen(true)
            selectTool(DrawingTool.HIGHLIGHTER)
        }

        toolButtons = mapOf(
            DrawingTool.PEN to penBtn,
            DrawingTool.ARROW to arrowBtn,
            DrawingTool.RECTANGLE to rectBtn,
            DrawingTool.CIRCLE to circleBtn,
            DrawingTool.HIGHLIGHTER to highlighterBtn,
        )

        val tools = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val palette = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(2), 0, 0)
        }
        addView(tools)
        addView(palette)

        tools.addView(penBtn)
        tools.addView(arrowBtn)
        tools.addView(rectBtn)
        tools.addView(circleBtn)
        tools.addView(highlighterBtn)

        swatches.clear()
        colors.forEachIndexed { index, color ->
            val swatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
                contentDescription = context.getString(R.string.pen_color)
                setOnClickListener {
                    selectColor(index)
                    setPen(true)
                }
            }
            swatches += swatch
            palette.addView(swatch, LinearLayout.LayoutParams(context.dp(26), context.dp(26)).apply {
                marginStart = context.dp(6)
                marginEnd = context.dp(6)
            })
        }
        tools.addView(toolButton(R.drawable.ic_undo, R.string.action_undo) { if (model.undo()) canvasView?.invalidate() })
        tools.addView(toolButton(R.drawable.ic_delete, R.string.action_clear) {
            model.clear()
            canvasView?.invalidate()
        })
        tools.addView(toolButton(R.drawable.ic_close, R.string.action_close) {
            hide()
            onClose()
        })
    }

    private fun toolButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(Color.WHITE)
        contentDescription = context.getString(label)
        val pad = context.dp(8)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(context.dp(38), context.dp(38))
        setOnClickListener { onClick() }
    }

    private fun selectTool(tool: DrawingTool) {
        currentTool = tool
        canvasView?.activeTool = tool
        toolButtons.forEach { (t, btn) ->
            btn.setColorFilter(if (t == tool && penOn) ACTIVE_TINT else Color.WHITE)
        }
    }

    private fun selectColor(index: Int) {
        canvasView?.strokeColor = colors[index]
        swatches.forEachIndexed { i, swatch ->
            (swatch.background as GradientDrawable).setStroke(if (i == index) context.dp(3) else 0, Color.WHITE)
        }
    }

    private fun setPen(on: Boolean) {
        penOn = on
        val canvas = canvasView ?: return
        canvas.drawingEnabled = on
        toolButtons.forEach { (t, btn) ->
            btn.setColorFilter(if (t == currentTool && on) ACTIVE_TINT else Color.WHITE)
        }
        if (on) {
            canvasParams.flags = canvasParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            canvasParams.alpha = 1f
        } else {
            canvasParams.flags = canvasParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) canvasParams.alpha = PASS_THROUGH_MAX_ALPHA
        }
        runCatching { windowManager.updateViewLayout(canvas, canvasParams) }
    }

    private class CanvasView(context: Context, private val model: DrawingModel) : View(context) {
        var strokeColor = Color.RED
        var drawingEnabled = true
        var activeTool = DrawingTool.PEN
        private val strokeWidthPx = context.dp(5).toFloat()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        /**
         * One path per freehand stroke, extended with only the points added since the last frame. Rebuilding every
         * stroke from its points on every frame made each frame slower the more had been drawn, and on a slow
         * phone that stutter ended up in the recording.
         */
        private class StrokePath(val path: Path = Path(), var builtSize: Int = 0)
        private val strokePaths = HashMap<DrawingModel.Stroke, StrokePath>()

        override fun onDraw(canvas: Canvas) {
            var freehandStrokes = 0
            for (stroke in model.strokeList) {
                val points = stroke.points
                if (points.isEmpty()) continue
                paint.color = stroke.color

                when (stroke.tool) {
                    DrawingTool.HIGHLIGHTER -> {
                        paint.style = Paint.Style.STROKE
                        paint.alpha = 90
                        paint.strokeWidth = stroke.widthPx * 2.5f
                        drawSmoothPath(canvas, stroke)
                        freehandStrokes++
                    }
                    DrawingTool.PEN -> {
                        paint.style = Paint.Style.STROKE
                        paint.alpha = 255
                        paint.strokeWidth = stroke.widthPx
                        drawSmoothPath(canvas, stroke)
                        freehandStrokes++
                    }
                    DrawingTool.ARROW -> {
                        paint.style = Paint.Style.STROKE
                        paint.alpha = 255
                        paint.strokeWidth = stroke.widthPx
                        if (points.size >= 4) {
                            drawArrow(canvas, points[0], points[1], points[2], points[3])
                        }
                    }
                    DrawingTool.RECTANGLE -> {
                        paint.style = Paint.Style.STROKE
                        paint.alpha = 255
                        paint.strokeWidth = stroke.widthPx
                        if (points.size >= 4) {
                            val left = min(points[0], points[2])
                            val top = min(points[1], points[3])
                            val right = max(points[0], points[2])
                            val bottom = max(points[1], points[3])
                            canvas.drawRect(left, top, right, bottom, paint)
                        }
                    }
                    DrawingTool.CIRCLE -> {
                        paint.style = Paint.Style.STROKE
                        paint.alpha = 255
                        paint.strokeWidth = stroke.widthPx
                        if (points.size >= 4) {
                            val left = min(points[0], points[2])
                            val top = min(points[1], points[3])
                            val right = max(points[0], points[2])
                            val bottom = max(points[1], points[3])
                            canvas.drawOval(left, top, right, bottom, paint)
                        }
                    }
                }
            }
            // Undo and Clear drop strokes from the model; let their paths go too
            if (strokePaths.size > freehandStrokes) strokePaths.keys.retainAll(model.strokeList.toSet())
        }

        private fun drawSmoothPath(canvas: Canvas, stroke: DrawingModel.Stroke) {
            val points = stroke.points
            if (points.size == 2) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(points[0], points[1], paint.strokeWidth / 2, paint)
                return
            }
            val cached = strokePaths.getOrPut(stroke) { StrokePath() }
            if (cached.builtSize == 0) {
                cached.path.moveTo(points[0], points[1])
                cached.builtSize = 2
            }
            var i = cached.builtSize
            while (i + 1 < points.size) {
                cached.path.lineTo(points[i], points[i + 1])
                i += 2
            }
            cached.builtSize = i
            canvas.drawPath(cached.path, paint)
        }

        private fun drawArrow(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float) {
            canvas.drawLine(fromX, fromY, toX, toY, paint)
            val headLength = 40f
            val angle = atan2((toY - fromY).toDouble(), (toX - fromX).toDouble())
            val arrowAngle = Math.PI / 6.0
            val x1 = toX - headLength * cos(angle - arrowAngle).toFloat()
            val y1 = toY - headLength * sin(angle - arrowAngle).toFloat()
            val x2 = toX - headLength * cos(angle + arrowAngle).toFloat()
            val y2 = toY - headLength * sin(angle + arrowAngle).toFloat()

            path.reset()
            path.moveTo(toX, toY)
            path.lineTo(x1, y1)
            path.moveTo(toX, toY)
            path.lineTo(x2, y2)
            canvas.drawPath(path, paint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!drawingEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> model.begin(event.x, event.y, strokeColor, strokeWidthPx, activeTool)
                MotionEvent.ACTION_MOVE -> {
                    for (h in 0 until event.historySize) model.extend(event.getHistoricalX(h), event.getHistoricalY(h))
                    model.extend(event.x, event.y)
                }
                MotionEvent.ACTION_UP -> {
                    model.extend(event.x, event.y)
                    performClick()
                }
            }
            invalidate()
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    private companion object {
        const val TAG = "DrawingOverlay"
    }
}
