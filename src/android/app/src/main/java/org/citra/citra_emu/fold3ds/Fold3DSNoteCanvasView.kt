// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Authentic Nintendo 3DS Game Notes ruled notepad canvas view.
 *
 * Features smooth Bézier stylus/finger drawing on a fixed 960×640 ink layer over warm ruled
 * Nintendo 3DS memo paper, 3 ink colors (Black / Red / Blue), Eraser, 3 brush widths,
 * 15-step Undo history, and crisp PNG export.
 */
class Fold3DSNoteCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val INK_WIDTH = 960
        const val INK_HEIGHT = 640
        private const val MAX_UNDO = 15

        val COLOR_BLACK = Color.parseColor("#1E293B")
        val COLOR_RED = Color.parseColor("#DC2626")
        val COLOR_BLUE = Color.parseColor("#2563EB")
    }

    var strokeColor: Int = COLOR_BLACK
        set(value) {
            field = value
            isEraser = false
        }

    var isEraser: Boolean = false
    var brushSizePx: Float = 8f
    var onInkModified: (() -> Unit)? = null

    private var inkBitmap: Bitmap = Bitmap.createBitmap(INK_WIDTH, INK_HEIGHT, Bitmap.Config.ARGB_8888)
    private var inkCanvas: Canvas = Canvas(inkBitmap)
    private val undoStack = ArrayDeque<Bitmap>()

    private val paperBgPaint = Paint().apply {
        color = Color.parseColor("#FFFDF5")
        style = Paint.Style.FILL
    }
    private val ruleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D5E6F5")
        strokeWidth = 2f
    }
    private val marginLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5C2C7")
        strokeWidth = 2.5f
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val bitmapDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dstRect = RectF()

    private val activePath = Path()
    private var lastInkX = 0f
    private var lastInkY = 0f
    private var hasDragged = false
    var hasUnsavedInk: Boolean = false
        private set

    init {
        isClickable = true
        isFocusable = true
    }

    fun loadInk(bitmap: Bitmap?) {
        clearUndoStack()
        inkBitmap.eraseColor(Color.TRANSPARENT)
        if (bitmap != null && !bitmap.isRecycled) {
            val dest = RectF(0f, 0f, INK_WIDTH.toFloat(), INK_HEIGHT.toFloat())
            inkCanvas.drawBitmap(bitmap, null, dest, bitmapDrawPaint)
        }
        hasUnsavedInk = false
        invalidate()
    }

    fun getInkBitmapCopy(): Bitmap = inkBitmap.copy(Bitmap.Config.ARGB_8888, false)

    /** Exports ruled Nintendo 3DS notepad paper + ink composited cleanly for Gallery saving. */
    fun exportCompositeBitmap(): Bitmap {
        val out = Bitmap.createBitmap(INK_WIDTH, INK_HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        drawPaperBackground(c, INK_WIDTH.toFloat(), INK_HEIGHT.toFloat())
        c.drawBitmap(inkBitmap, 0f, 0f, bitmapDrawPaint)
        return out
    }

    fun clearInk() {
        pushUndoSnapshot()
        inkBitmap.eraseColor(Color.TRANSPARENT)
        hasUnsavedInk = true
        invalidate()
        onInkModified?.invoke()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val prev = undoStack.removeLast()
        inkBitmap.eraseColor(Color.TRANSPARENT)
        inkCanvas.drawBitmap(prev, 0f, 0f, null)
        prev.recycle()
        hasUnsavedInk = true
        invalidate()
        onInkModified?.invoke()
        return true
    }

    fun releaseResources() {
        clearUndoStack()
        if (!inkBitmap.isRecycled) {
            inkBitmap.recycle()
        }
    }

    private fun pushUndoSnapshot() {
        if (undoStack.size >= MAX_UNDO) {
            undoStack.removeFirst().recycle()
        }
        undoStack.addLast(inkBitmap.copy(Bitmap.Config.ARGB_8888, false))
    }

    private fun clearUndoStack() {
        while (undoStack.isNotEmpty()) {
            undoStack.removeFirst().recycle()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        drawPaperBackground(canvas, w, h)
        dstRect.set(0f, 0f, w, h)
        if (!inkBitmap.isRecycled) {
            canvas.drawBitmap(inkBitmap, null, dstRect, bitmapDrawPaint)
        }
        canvas.drawRect(1.5f, 1.5f, w - 1.5f, h - 1.5f, borderPaint)
    }

    private fun drawPaperBackground(canvas: Canvas, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, paperBgPaint)
        val rows = 10
        val rowH = h / rows
        for (i in 1 until rows) {
            val y = i * rowH
            canvas.drawLine(0f, y, w, y, ruleLinePaint)
        }
        val marginX = w * 0.08f
        canvas.drawLine(marginX, 0f, marginX, h, marginLinePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || inkBitmap.isRecycled) return false

        val ix = (event.x / w) * INK_WIDTH
        val iy = (event.y / h) * INK_HEIGHT

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                pushUndoSnapshot()
                activePath.reset()
                activePath.moveTo(ix, iy)
                lastInkX = ix
                lastInkY = iy
                hasDragged = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ix - lastInkX)
                val dy = abs(iy - lastInkY)
                if (dx >= 1.2f || dy >= 1.2f) {
                    hasDragged = true
                    val midX = (lastInkX + ix) * 0.5f
                    val midY = (lastInkY + iy) * 0.5f
                    activePath.quadTo(lastInkX, lastInkY, midX, midY)
                    commitPathSegment()
                    activePath.reset()
                    activePath.moveTo(midX, midY)
                    lastInkX = ix
                    lastInkY = iy
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!hasDragged) {
                    // Render crisp stylus tap dot
                    val p = currentActivePaint()
                    val prevStyle = p.style
                    p.style = Paint.Style.FILL
                    inkCanvas.drawCircle(ix, iy, p.strokeWidth * 0.5f, p)
                    p.style = prevStyle
                } else {
                    activePath.lineTo(ix, iy)
                    commitPathSegment()
                }
                activePath.reset()
                hasUnsavedInk = true
                invalidate()
                onInkModified?.invoke()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun currentActivePaint(): Paint {
        return if (isEraser) {
            erasePaint.strokeWidth = brushSizePx * 2.6f
            erasePaint
        } else {
            drawPaint.color = strokeColor
            drawPaint.strokeWidth = brushSizePx
            drawPaint
        }
    }

    private fun commitPathSegment() {
        inkCanvas.drawPath(activePath, currentActivePaint())
    }
}
