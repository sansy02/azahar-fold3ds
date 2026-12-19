// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Subtle Nintendo 3DS HOME Menu Bottom Screen satin dot-grid surface, synchronized with
 * the active [Fold3DSHomeTheme] and hardware shell finish.
 */
class Fold3DSBottomGridBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var isDarkTheme: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                rebuildShader()
                invalidate()
            }
        }

    var homeTheme: Fold3DSHomeTheme = Fold3DSHomeTheme.AUTO
        set(value) {
            if (field != value) {
                field = value
                rebuildShader()
                invalidate()
            }
        }

    /** Horizontal parallax shift (px) synced smoothly with Bottom Screen HOME icon scrolling! */
    var parallaxScrollPx: Float = 0f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    private fun rebuildShader() {
        if (width <= 0 || height <= 0) return
        val h = height.toFloat()
        val colors = when {
            homeTheme != Fold3DSHomeTheme.AUTO -> intArrayOf(
                homeTheme.botGradTop,
                homeTheme.botGradMid,
                homeTheme.botGradBot
            )
            isDarkTheme -> intArrayOf(
                Color.parseColor("#1D2634"),
                Color.parseColor("#151C27"),
                Color.parseColor("#111722")
            )
            else -> intArrayOf(
                Color.parseColor("#FAFCFF"),
                Color.parseColor("#EFF5FB"),
                Color.parseColor("#E3ECF6")
            )
        }
        bgPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            colors,
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val dark = if (homeTheme == Fold3DSHomeTheme.AUTO) isDarkTheme else homeTheme.isDark
        dotPaint.color = if (dark) {
            Color.argb(24, 150, 210, 255)
        } else {
            Color.argb(30, 88, 128, 168)
        }
        val step = 12f * dp
        val r = 0.9f * dp
        val shiftX = ((-parallaxScrollPx * 0.35f) % step + step) % step
        var y = step * 0.5f
        while (y < h) {
            var x = shiftX - step * 0.5f
            while (x < w + step) {
                canvas.drawCircle(x, y, r, dotPaint)
                x += step
            }
            y += step
        }
    }
}
