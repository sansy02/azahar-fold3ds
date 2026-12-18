// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot

/**
 * Authentic Nintendo 3DS software-launch luminous concentric wave overlay!
 *
 * Plays a crisp 250ms concentric red-white & cyan-white ripple burst across the Top Screen
 * right as a game or official 3DS system app launches.
 */
class Fold3DSLaunchWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var progress: Float = 0f
    private var active: Boolean = false
    private var animator: ValueAnimator? = null

    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#EF4444")
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#38BDF8")
    }

    fun playLaunchBurst(onMidpointLaunch: () -> Unit) {
        animator?.cancel()
        active = true
        progress = 0f
        visibility = VISIBLE
        var launched = false

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { anim ->
                progress = anim.animatedValue as Float
                invalidate()
                if (!launched && progress >= 0.78f) {
                    launched = true
                    onMidpointLaunch()
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    active = false
                    visibility = GONE
                    if (!launched) {
                        launched = true
                        onMidpointLaunch()
                    }
                }
            })
            start()
        }
    }

    fun cancelBurst() {
        animator?.cancel()
        animator = null
        active = false
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!active || width <= 0 || height <= 0) return

        val cx = width * 0.5f
        val cy = height * 0.5f
        val maxR = hypot(cx.toDouble(), cy.toDouble()).toFloat() * 1.15f
        val dp = resources.displayMetrics.density

        // Soft luminous white 3DS launch veil
        val veilAlpha = (progress * 215f).toInt().coerceIn(0, 215)
        veilPaint.color = Color.argb(veilAlpha, 255, 255, 255)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), veilPaint)

        // Concentric signature Nintendo 3DS crimson & sky-blue launch rings
        val r1 = maxR * progress
        val r2 = maxR * (progress * 0.76f)
        val ringAlpha = ((1f - progress * 0.65f) * 230f).toInt().coerceIn(0, 230)

        outerRingPaint.alpha = ringAlpha
        outerRingPaint.strokeWidth = (10f * (1f - progress * 0.5f)).coerceAtLeast(2f) * dp
        canvas.drawCircle(cx, cy, r1, outerRingPaint)

        innerRingPaint.alpha = ringAlpha
        innerRingPaint.strokeWidth = (6f * (1f - progress * 0.4f)).coerceAtLeast(1.5f) * dp
        canvas.drawCircle(cx, cy, r2, innerRingPaint)
    }

    override fun onDetachedFromWindow() {
        cancelBurst()
        super.onDetachedFromWindow()
    }
}
