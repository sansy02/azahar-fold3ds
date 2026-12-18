// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

/**
 * Interactive overlay for Nintendo 3DS Camera (任天堂 3DS 相机):
 * - QR Scanner reticle & animated cyan laser sweep
 * - Authentic 3DS decorative photo frames (Sparkle / Classic 3DS Polaroid border)
 * - Live graffiti brush drawing & emoji stamp stickers that composite onto saved PNG photos!
 */
class Fold3DSCameraOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class FrameStyle {
        NONE,
        SPARKLE,
        CLASSIC_3DS
    }

    enum class TouchTool {
        NONE,
        DRAW,
        STICKER
    }

    private data class NormStroke(
        val points: MutableList<Pair<Float, Float>>, // normalized 0..1 coordinates
        val color: Int,
        val widthNorm: Float
    )

    private data class PlacedSticker(
        val xNorm: Float,
        val yNorm: Float,
        val emoji: String
    )

    var qrScanMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var frameStyle: FrameStyle = FrameStyle.NONE
        set(value) {
            field = value
            invalidate()
        }

    var touchTool: TouchTool = TouchTool.NONE
    var penColor: Int = Color.parseColor("#38BDF8")
    var activeStickerEmoji: String = "⭐"

    private val strokes = ArrayList<NormStroke>()
    private val stickers = ArrayList<PlacedSticker>()
    private val undoOrder = ArrayDeque<Boolean>() // true = stroke, false = sticker
    private var currentStroke: NormStroke? = null

    private val dateStampFmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val qrBracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val qrLaserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 56, 189, 248)
        style = Paint.Style.STROKE
    }
    private val dimPaint = Paint().apply {
        color = Color.argb(95, 6, 12, 24)
    }
    private val frameFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val scratchPath = Path()
    private val scratchRect = RectF()

    private var animRunning = false
    private val animTick: Runnable = object : Runnable {
        override fun run() {
            if (!animRunning) return
            if (qrScanMode || frameStyle == FrameStyle.SPARKLE) {
                invalidate()
            }
            postDelayed(this, 33L)
        }
    }

    fun undoLast(): Boolean {
        if (undoOrder.isEmpty()) return false
        val wasStroke = undoOrder.removeLast()
        if (wasStroke && strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
        } else if (!wasStroke && stickers.isNotEmpty()) {
            stickers.removeAt(stickers.lastIndex)
        }
        invalidate()
        return true
    }

    fun clearDoodles() {
        strokes.clear()
        stickers.clear()
        undoOrder.clear()
        currentStroke = null
        invalidate()
    }

    fun hasDoodles(): Boolean = strokes.isNotEmpty() || stickers.isNotEmpty()

    /** Renders the active decorative frame + all hand-drawn doodles & stickers onto a photo bitmap. */
    fun renderCreativeDecorationsOnto(canvas: Canvas, w: Float, h: Float) {
        drawCreativeFrame(canvas, w, h)
        drawDoodlesAndStickers(canvas, w, h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animRunning = true
        post(animTick)
    }

    override fun onDetachedFromWindow() {
        animRunning = false
        removeCallbacks(animTick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (qrScanMode) {
            drawQrScannerReticle(canvas, w, h)
        } else {
            drawCreativeFrame(canvas, w, h)
            drawDoodlesAndStickers(canvas, w, h)
        }
    }

    private fun drawQrScannerReticle(canvas: Canvas, w: Float, h: Float) {
        val dp = resources.displayMetrics.density
        val boxSize = minOf(w, h) * 0.62f
        val left = (w - boxSize) * 0.5f
        val top = (h - boxSize) * 0.5f
        val right = left + boxSize
        val bottom = top + boxSize

        // Dim outside the scan box
        canvas.drawRect(0f, 0f, w, top, dimPaint)
        canvas.drawRect(0f, bottom, w, h, dimPaint)
        canvas.drawRect(0f, top, left, bottom, dimPaint)
        canvas.drawRect(right, top, w, bottom, dimPaint)

        // Authentic 3DS glowing cyan corner brackets
        val corner = 22f * dp
        qrBracketPaint.strokeWidth = 4f * dp
        // TL
        canvas.drawLine(left, top + corner, left, top, qrBracketPaint)
        canvas.drawLine(left, top, left + corner, top, qrBracketPaint)
        // TR
        canvas.drawLine(right - corner, top, right, top, qrBracketPaint)
        canvas.drawLine(right, top, right, top + corner, qrBracketPaint)
        // BL
        canvas.drawLine(left, bottom - corner, left, bottom, qrBracketPaint)
        canvas.drawLine(left, bottom, left + corner, bottom, qrBracketPaint)
        // BR
        canvas.drawLine(right - corner, bottom, right, bottom, qrBracketPaint)
        canvas.drawLine(right, bottom, right, bottom - corner, qrBracketPaint)

        // Animated sweeping scan line
        val t = (SystemClock.uptimeMillis() % 1800L) / 1800f
        val sweep = sin(t * Math.PI).toFloat()
        val lineY = top + 10f * dp + (boxSize - 20f * dp) * sweep
        qrLaserPaint.strokeWidth = 2.5f * dp
        canvas.drawLine(left + 8f * dp, lineY, right - 8f * dp, lineY, qrLaserPaint)
    }

    private fun drawCreativeFrame(canvas: Canvas, w: Float, h: Float) {
        val unit = minOf(w, h)
        when (frameStyle) {
            FrameStyle.NONE -> Unit

            FrameStyle.SPARKLE -> {
                frameStrokePaint.color = Color.argb(215, 253, 224, 71)
                frameStrokePaint.strokeWidth = unit * 0.022f
                scratchRect.set(
                    unit * 0.025f,
                    unit * 0.025f,
                    w - unit * 0.025f,
                    h - unit * 0.025f
                )
                canvas.drawRoundRect(scratchRect, unit * 0.05f, unit * 0.05f, frameStrokePaint)

                val pulse = 0.72f + 0.28f * sin(SystemClock.uptimeMillis() / 240.0).toFloat()
                stickerPaint.textSize = unit * 0.085f * pulse
                val pts = arrayOf(
                    0.09f to 0.14f,
                    0.91f to 0.14f,
                    0.09f to 0.90f,
                    0.91f to 0.90f,
                    0.50f to 0.10f
                )
                val glyphs = arrayOf("✨", "⭐", "⭐", "✨", "🌟")
                for (i in pts.indices) {
                    canvas.drawText(glyphs[i], w * pts[i].first, h * pts[i].second, stickerPaint)
                }
            }

            FrameStyle.CLASSIC_3DS -> {
                val sideBorder = unit * 0.045f
                val bottomBar = unit * 0.145f
                frameFillPaint.color = Color.parseColor("#F8FAFC")
                // Top, left, right, thick bottom Polaroid strip
                canvas.drawRect(0f, 0f, w, sideBorder, frameFillPaint)
                canvas.drawRect(0f, 0f, sideBorder, h, frameFillPaint)
                canvas.drawRect(w - sideBorder, 0f, w, h, frameFillPaint)
                canvas.drawRect(0f, h - bottomBar, w, h, frameFillPaint)

                // Accent Nintendo 3DS cyan stripe
                frameFillPaint.color = Color.parseColor("#0EA5E9")
                canvas.drawRect(
                    sideBorder,
                    h - bottomBar,
                    w - sideBorder,
                    h - bottomBar + unit * 0.012f,
                    frameFillPaint
                )

                textPaint.color = Color.parseColor("#1E3A5F")
                textPaint.textSize = unit * 0.052f
                val stamp = "AZAHAR FOLD 3DS  ·  ${dateStampFmt.format(Date())}"
                canvas.drawText(stamp, w * 0.5f, h - bottomBar * 0.34f, textPaint)
            }
        }
    }

    private fun drawDoodlesAndStickers(canvas: Canvas, w: Float, h: Float) {
        val unit = minOf(w, h)
        for (s in strokes) {
            if (s.points.isEmpty()) continue
            drawPaint.color = s.color
            drawPaint.strokeWidth = (s.widthNorm * unit).coerceAtLeast(3f)
            if (s.points.size == 1) {
                val p = s.points[0]
                val prev = drawPaint.style
                drawPaint.style = Paint.Style.FILL
                canvas.drawCircle(p.first * w, p.second * h, drawPaint.strokeWidth * 0.5f, drawPaint)
                drawPaint.style = prev
            } else {
                scratchPath.reset()
                val first = s.points[0]
                scratchPath.moveTo(first.first * w, first.second * h)
                for (i in 1 until s.points.size) {
                    val p = s.points[i]
                    scratchPath.lineTo(p.first * w, p.second * h)
                }
                canvas.drawPath(scratchPath, drawPaint)
            }
        }

        stickerPaint.textSize = unit * 0.125f
        for (st in stickers) {
            val cy = st.yNorm * h - (stickerPaint.descent() + stickerPaint.ascent()) * 0.5f
            canvas.drawText(st.emoji, st.xNorm * w, cy, stickerPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (qrScanMode || touchTool == TouchTool.NONE || width <= 0 || height <= 0) {
            return false
        }
        val nx = (event.x / width.toFloat()).coerceIn(0f, 1f)
        val ny = (event.y / height.toFloat()).coerceIn(0f, 1f)

        when (touchTool) {
            TouchTool.STICKER -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    stickers.add(PlacedSticker(nx, ny, activeStickerEmoji))
                    undoOrder.addLast(false)
                    Fold3DSSoundEffects.playPinToggle(context)
                    invalidate()
                    return true
                }
            }

            TouchTool.DRAW -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        val stroke = NormStroke(mutableListOf(nx to ny), penColor, 0.018f)
                        strokes.add(stroke)
                        undoOrder.addLast(true)
                        currentStroke = stroke
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val s = currentStroke ?: return true
                        val last = s.points.lastOrNull()
                        if (last == null || abs(nx - last.first) > 0.004f || abs(ny - last.second) > 0.004f) {
                            s.points.add(nx to ny)
                            invalidate()
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        currentStroke = null
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                }
            }

            TouchTool.NONE -> return false
        }
        return super.onTouchEvent(event)
    }
}
