package com.thara.imagetext

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

enum class SelectionMode { RECTANGLE, FREEHAND }

data class SelectionData(val mode: SelectionMode, val bounds: RectF, val path: Path?)

class SelectionOverlayView(context: Context, private val onExtract: (SelectionData) -> Unit) : View(context) {
    var onCancel: (() -> Unit)? = null
    private var mode = SelectionMode.RECTANGLE
    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW; style = Paint.Style.STROKE; strokeWidth = dp(3); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF0202938.toInt() }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF315A9D.toInt() }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF167C55.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = dp(13).toFloat(); textAlign = Paint.Align.CENTER }
    private val path = Path()
    private var startX = 0f
    private var startY = 0f
    private var currentX = 0f
    private var currentY = 0f
    private var drawing = false
    private var hasSelection = false
    private var selectionBounds = RectF()
    private var selectionPath: Path? = null
    private val barHeight get() = dp(76)
    private fun dp(value: Int) = (value * resources.displayMetrics.density)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        if (drawing || hasSelection) {
            if (mode == SelectionMode.RECTANGLE) {
                val r = if (drawing) rectFromPoints(startX, startY, currentX, currentY) else selectionBounds
                canvas.drawRect(r, linePaint)
            } else {
                canvas.drawPath(if (drawing) path else selectionPath ?: path, linePaint)
            }
        }
        val top = height - barHeight
        canvas.drawRect(0f, top, width.toFloat(), height.toFloat(), panelPaint)
        val labels = listOf("Rectangle", "Freehand", "Cancel", "Extract")
        val count = labels.size
        for (i in labels.indices) {
            val left = i * width.toFloat() / count
            val right = (i + 1) * width.toFloat() / count
            val rect = RectF(left + dp(4), top + dp(12), right - dp(4), height - dp(12))
            canvas.drawRoundRect(rect, dp(9), dp(9), if ((i == 0 && mode == SelectionMode.RECTANGLE) || (i == 1 && mode == SelectionMode.FREEHAND)) selectedPaint else buttonPaint)
            canvas.drawText(labels[i], rect.centerX(), rect.centerY() + dp(4), textPaint)
        }
        if (!hasSelection && !drawing) {
            textPaint.textSize = dp(17)
            canvas.drawText("Draw around the text you want", width / 2f, height / 2f, textPaint)
            textPaint.textSize = dp(13)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y >= height - barHeight) return true
                startX = event.x; startY = event.y; currentX = event.x; currentY = event.y
                drawing = true; hasSelection = false
                path.reset()
                if (mode == SelectionMode.FREEHAND) path.moveTo(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drawing) {
                    currentX = event.x; currentY = event.y
                    if (mode == SelectionMode.FREEHAND) path.lineTo(event.x, event.y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (event.y >= height - barHeight) {
                    drawing = false
                    handleButton(event.x)
                    invalidate()
                    return true
                }
                if (drawing) {
                    currentX = event.x; currentY = event.y
                    drawing = false
                    if (mode == SelectionMode.RECTANGLE) {
                        selectionBounds = rectFromPoints(startX, startY, currentX, currentY)
                    } else {
                        path.lineTo(currentX, currentY)
                        selectionPath = Path(path)
                        val bounds = RectF()
                        selectionPath?.computeBounds(bounds, true)
                        selectionBounds = bounds
                    }
                    hasSelection = selectionBounds.width() > dp(8) && selectionBounds.height() > dp(8)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { drawing = false; invalidate(); return true }
        }
        return true
    }

    private fun handleButton(x: Float) {
        when ((x / (width / 4f)).toInt().coerceIn(0, 3)) {
            0 -> { mode = SelectionMode.RECTANGLE; hasSelection = false; selectionPath = null; path.reset() }
            1 -> { mode = SelectionMode.FREEHAND; hasSelection = false; selectionPath = null; path.reset() }
            2 -> onCancel?.invoke()
            3 -> {
                if (hasSelection) onExtract(SelectionData(mode, RectF(selectionBounds), selectionPath?.let { Path(it) }))
            }
        }
    }

    private fun rectFromPoints(x1: Float, y1: Float, x2: Float, y2: Float) =
        RectF(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
}
