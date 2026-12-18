// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * Authentic miniature Nintendo 3DS 4-segment battery indicator for the Top Screen status bar.
 */
class Fold3DSBatteryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var batteryPercent: Int = 100
        set(value) {
            val clamped = value.coerceIn(0, 100)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var isCharging: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                updateChargingAnimator()
                invalidate()
            }
        }

    var isDarkTheme: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tempRect = RectF()
    private var chargePulseAlpha: Float = 1f
    private var chargeAnimator: ValueAnimator? = null

    private fun updateChargingAnimator() {
        chargeAnimator?.cancel()
        chargeAnimator = null
        chargePulseAlpha = 1f
        if (isCharging && isAttachedToWindow) {
            chargeAnimator = ValueAnimator.ofFloat(0.45f, 1.0f).apply {
                duration = 950L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    chargePulseAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateChargingAnimator()
    }

    override fun onDetachedFromWindow() {
        chargeAnimator?.cancel()
        chargeAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        val nubW = 2.2f * dp
        val bodyRight = w - nubW - 0.5f * dp
        val strokeW = 1.2f * dp

        // Outer shell
        framePaint.style = Paint.Style.STROKE
        framePaint.strokeWidth = strokeW
        framePaint.color = if (isDarkTheme) Color.parseColor("#B8D2EC") else Color.parseColor("#314A66")
        tempRect.set(strokeW * 0.5f, strokeW * 0.5f, bodyRight, h - strokeW * 0.5f)
        canvas.drawRoundRect(tempRect, 2.2f * dp, 2.2f * dp, framePaint)

        // Right terminal nub
        framePaint.style = Paint.Style.FILL
        val nubH = h * 0.46f
        tempRect.set(bodyRight, (h - nubH) * 0.5f, w, (h + nubH) * 0.5f)
        canvas.drawRoundRect(tempRect, 1f * dp, 1f * dp, framePaint)

        // 4 iconic Nintendo 3DS battery bars (cyan-blue on healthy, amber when charging, red <= 20%)
        val barsLit = when {
            batteryPercent >= 78 -> 4
            batteryPercent >= 52 -> 3
            batteryPercent >= 24 -> 2
            batteryPercent > 0 -> 1
            else -> 0
        }
        val activeColor = when {
            isCharging -> Color.parseColor("#FFB300")
            barsLit <= 1 -> Color.parseColor("#EF4444")
            else -> Color.parseColor("#00A8E8")
        }
        val dimColor = if (isDarkTheme) Color.argb(40, 255, 255, 255) else Color.argb(36, 30, 55, 85)

        val innerPad = strokeW + 1.2f * dp
        val gap = 1.1f * dp
        val availW = (bodyRight - innerPad * 2f - gap * 3f).coerceAtLeast(4f)
        val barW = availW / 4f

        for (i in 0 until 4) {
            barPaint.color = if (i < barsLit) activeColor else dimColor
            if (isCharging && i < barsLit) {
                barPaint.alpha = (chargePulseAlpha * 255f).toInt().coerceIn(90, 255)
            } else {
                barPaint.alpha = 255
            }
            val left = innerPad + i * (barW + gap)
            tempRect.set(left, innerPad, left + barW, h - innerPad)
            canvas.drawRoundRect(tempRect, 0.8f * dp, 0.8f * dp, barPaint)
        }
    }
}
