// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max

/**
 * Custom animated bar chart view for the Nintendo 3DS Activity Log (回忆记录簿),
 * displaying Daily Steps or Daily Playtime with glossy rounded bars and tap inspection.
 */
class Fold3DSBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class BarItem(
        val shortLabel: String,
        val fullLabel: String,
        val value: Float,
        val formattedValue: String
    )

    var barColorStart: Int = Color.parseColor("#6366F1")
    var barColorEnd: Int = Color.parseColor("#38BDF8")
    var onBarSelected: ((BarItem) -> Unit)? = null

    private var items: List<BarItem> = emptyList()
    private var selectedIndex: Int = -1
    private var animProgress: Float = 1f
    private var animator: ValueAnimator? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        strokeWidth = 1.5f
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rect = RectF()

    fun submitData(data: List<BarItem>, startColor: Int, endColor: Int) {
        items = data
        barColorStart = startColor
        barColorEnd = endColor
        selectedIndex = data.indexOfLast { it.value > 0f }.takeIf { it >= 0 } ?: (data.lastIndex)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        if (selectedIndex in items.indices) {
            onBarSelected?.invoke(items[selectedIndex])
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || items.isEmpty()) return

        val dp = resources.displayMetrics.density
        labelPaint.textSize = 9.5f * dp
        valuePaint.textSize = 10f * dp

        val padLeft = 10f * dp
        val padRight = 10f * dp
        val padTop = 22f * dp
        val padBottom = 22f * dp
        val chartW = (w - padLeft - padRight).coerceAtLeast(1f)
        val chartH = (h - padTop - padBottom).coerceAtLeast(1f)
        val baseY = padTop + chartH

        // Subtle horizontal 3DS-style guide lines
        for (i in 0..3) {
            val gy = padTop + chartH * (i / 3f)
            canvas.drawLine(padLeft, gy, w - padRight, gy, gridPaint)
        }

        val maxVal = max(1f, items.maxOf { it.value })
        val count = items.size
        val slotW = chartW / count
        val barW = (slotW * 0.64f).coerceIn(5f * dp, 28f * dp)
        val labelStep = when {
            count <= 7 -> 1
            count <= 14 -> 2
            else -> 5
        }

        for (i in 0 until count) {
            val item = items[i]
            val cx = padLeft + slotW * (i + 0.5f)
            val norm = (item.value / maxVal).coerceIn(0f, 1f) * animProgress
            val bh = if (item.value > 0f) max(4f * dp, chartH * norm) else 2f * dp
            val top = baseY - bh
            rect.set(cx - barW * 0.5f, top, cx + barW * 0.5f, baseY)

            barPaint.shader = LinearGradient(
                0f, top, 0f, baseY,
                barColorStart, barColorEnd, Shader.TileMode.CLAMP
            )
            val r = minOf(5f * dp, barW * 0.45f)
            canvas.drawRoundRect(rect, r, r, barPaint)

            if (i == selectedIndex) {
                canvas.drawRoundRect(rect, r, r, selectedBorderPaint)
                canvas.drawText(item.formattedValue, cx, (top - 5f * dp).coerceAtLeast(12f * dp), valuePaint)
            }

            if (i % labelStep == 0 || i == count - 1) {
                canvas.drawText(item.shortLabel, cx, baseY + 14f * dp, labelPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty() || width <= 0) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            val dp = resources.displayMetrics.density
            val padLeft = 10f * dp
            val chartW = (width - padLeft * 2f).coerceAtLeast(1f)
            val idx = (((event.x - padLeft) / chartW) * items.size).toInt().coerceIn(0, items.lastIndex)
            if (idx != selectedIndex) {
                selectedIndex = idx
                invalidate()
                onBarSelected?.invoke(items[idx])
            }
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
