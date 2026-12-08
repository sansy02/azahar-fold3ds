// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders the authentic Nintendo 3DS HOME Menu live Top Screen backdrop:
 * soft pearlescent horizon glow, subtle micro-grid texture, gently drifting
 * translucent glossy 3DS ambient rings, and a soft elliptical pedestal shadow
 * beneath the rotating 3D software showcase.
 */
class Fold3DSTopBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var skin: Fold3DSSkin = Fold3DSSkin.PEARL_WHITE
        set(value) {
            if (field != value) {
                field = value
                rebuildShaders()
                invalidate()
            }
        }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var startTimeMs = SystemClock.uptimeMillis()
    private var animating = false

    private data class AmbientOrb(
        val baseX: Float,
        val baseY: Float,
        val radiusFraction: Float,
        val speed: Float,
        val phase: Float,
        val alpha: Int
    )

    private val orbs = arrayOf(
        AmbientOrb(0.14f, 0.34f, 0.14f, 0.28f, 0.0f, 34),
        AmbientOrb(0.84f, 0.28f, 0.17f, 0.22f, 1.4f, 30),
        AmbientOrb(0.24f, 0.76f, 0.11f, 0.33f, 2.6f, 26),
        AmbientOrb(0.76f, 0.72f, 0.13f, 0.26f, 4.1f, 28),
        AmbientOrb(0.52f, 0.22f, 0.09f, 0.36f, 5.2f, 22)
    )

    private val frameTick: Runnable = object : Runnable {
        override fun run() {
            if (animating && visibility == VISIBLE && isAttachedToWindow) {
                invalidate()
                postDelayed(this, 33L) // Smooth ~30fps ambient drift, negligible CPU
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTimeMs = SystemClock.uptimeMillis()
        startAmbientLoop()
    }

    override fun onDetachedFromWindow() {
        stopAmbientLoop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startAmbientLoop() else stopAmbientLoop()
    }

    private fun startAmbientLoop() {
        if (!animating) {
            animating = true
            removeCallbacks(frameTick)
            post(frameTick)
        }
    }

    private fun stopAmbientLoop() {
        animating = false
        removeCallbacks(frameTick)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()

        val (topC, midC, botC, glowC) = when (skin) {
            Fold3DSSkin.METALLIC_BLACK -> Quad(
                Color.parseColor("#1B283A"),
                Color.parseColor("#111B29"),
                Color.parseColor("#0B111C"),
                Color.parseColor("#3800C4FF")
            )
            Fold3DSSkin.SFC_GREY -> Quad(
                Color.parseColor("#F5F4EE"),
                Color.parseColor("#E6E5DC"),
                Color.parseColor("#D4D6CE"),
                Color.parseColor("#44FFFFFF")
            )
            Fold3DSSkin.MINT_WHITE -> Quad(
                Color.parseColor("#F2FDF9"),
                Color.parseColor("#DAF6ED"),
                Color.parseColor("#C2ECE0"),
                Color.parseColor("#55FFFFFF")
            )
            Fold3DSSkin.PEARL_WHITE -> Quad(
                Color.parseColor("#FAFDFF"),
                Color.parseColor("#E7F3FC"),
                Color.parseColor("#D2E8F8"),
                Color.parseColor("#55FFFFFF")
            )
        }

        bgPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            intArrayOf(topC, midC, botC),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        horizonPaint.shader = RadialGradient(
            w * 0.5f,
            h * 0.48f,
            w * 0.52f,
            intArrayOf(glowC, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        val shadowAlpha = if (skin == Fold3DSSkin.METALLIC_BLACK) 95 else 46
        shadowPaint.shader = RadialGradient(
            w * 0.5f,
            h * 0.57f,
            w * 0.14f,
            intArrayOf(Color.argb(shadowAlpha, 12, 34, 58), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        // 1. Base 3DS sky-pearl gradient + center luminance glow
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        canvas.drawRect(0f, 0f, w, h, horizonPaint)

        // 2. Subtle Nintendo 3DS fine dot lattice
        val isDark = skin == Fold3DSSkin.METALLIC_BLACK
        gridPaint.color = if (isDark) Color.argb(22, 130, 210, 255) else Color.argb(26, 60, 125, 175)
        val step = 16f * dp
        val dotR = 1.1f * dp
        var y = step * 0.5f
        while (y < h) {
            var x = step * 0.5f
            while (x < w) {
                canvas.drawCircle(x, y, dotR, gridPaint)
                x += step
            }
            y += step
        }

        // 3. Soft drifting Nintendo 3DS ambient glossy bubbles
        val t = (SystemClock.uptimeMillis() - startTimeMs) / 1000f
        val orbRgb = if (isDark) Color.rgb(66, 200, 255) else Color.rgb(255, 255, 255)
        val ringRgb = if (isDark) Color.rgb(110, 224, 255) else Color.rgb(0, 174, 239)
        bubbleRingPaint.strokeWidth = 1.1f * dp

        for (orb in orbs) {
            val angle = t * orb.speed + orb.phase
            val cx = w * orb.baseX + cos(angle.toDouble()).toFloat() * 14f * dp
            val cy = h * orb.baseY + sin((angle * 1.25f + PI / 3).toDouble()).toFloat() * 10f * dp
            val r = h * orb.radiusFraction

            bubbleFillPaint.color = Color.argb(orb.alpha, Color.red(orbRgb), Color.green(orbRgb), Color.blue(orbRgb))
            canvas.drawCircle(cx, cy, r, bubbleFillPaint)

            bubbleRingPaint.color = Color.argb((orb.alpha * 0.7f).toInt(), Color.red(ringRgb), Color.green(ringRgb), Color.blue(ringRgb))
            canvas.drawCircle(cx, cy, r, bubbleRingPaint)
        }

        // 4. Subtle elliptical floor shadow under the floating 3D showcase icon
        canvas.save()
        canvas.scale(1f, 0.28f, w * 0.5f, h * 0.57f)
        canvas.drawCircle(w * 0.5f, h * 0.57f, w * 0.14f, shadowPaint)
        canvas.restore()
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)
}
