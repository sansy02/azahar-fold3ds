// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Renders the authentic Nintendo 3DS HOME Menu live Top Screen backdrop:
 * supports 6 built-in 3DS color themes AND user-chosen custom album wallpaper with a soft
 * translucent readability scrim, micro-grid lattice, drifting ambient 3DS glossy bubbles,
 * and elliptical pedestal shadow beneath the 3D rotating showcase icon.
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

    var homeTheme: Fold3DSHomeTheme = Fold3DSHomeTheme.AUTO
        set(value) {
            if (field != value) {
                field = value
                if (value == Fold3DSHomeTheme.CUSTOM_WALLPAPER) {
                    reloadCustomWallpaper()
                }
                rebuildShaders()
                invalidate()
            }
        }

    private var wallpaperBitmap: Bitmap? = null
    private var wallpaperLastModified: Long = -1L
    private val wallpaperSrcRect = Rect()
    private val wallpaperDstRect = RectF()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val windPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private var startTimeMs = SystemClock.uptimeMillis()
    private var animating = false
    private var windBurstEndMs: Long = 0L
    private var windStrength: Float = 0f

    /** Horizontal parallax shift (px) synced smoothly with Bottom Screen HOME icon scrolling! */
    var parallaxScrollPx: Float = 0f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun triggerWindBurst(strength: Float) {
        windStrength = strength.coerceIn(0.25f, 1.0f)
        windBurstEndMs = SystemClock.uptimeMillis() + 950L
        invalidate()
    }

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
                postDelayed(this, 33L)
            }
        }
    }

    fun reloadCustomWallpaper() {
        val file = Fold3DSHomeTheme.wallpaperFile(context)
        if (!file.exists() || file.length() <= 128L) {
            wallpaperBitmap = null
            wallpaperLastModified = -1L
            invalidate()
            return
        }
        val mtime = file.lastModified()
        if (mtime == wallpaperLastModified && wallpaperBitmap != null) {
            return
        }
        wallpaperBitmap = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > 1280) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
        wallpaperLastModified = mtime
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTimeMs = SystemClock.uptimeMillis()
        if (homeTheme == Fold3DSHomeTheme.CUSTOM_WALLPAPER) {
            reloadCustomWallpaper()
        }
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

    private fun resolveColors(): Quad {
        if (homeTheme != Fold3DSHomeTheme.AUTO) {
            return Quad(
                homeTheme.topGradTop,
                homeTheme.topGradMid,
                homeTheme.topGradBot,
                homeTheme.topGlow
            )
        }
        return when (skin) {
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
    }

    private fun rebuildShaders() {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val (topC, midC, botC, glowC) = resolveColors()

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

        scrimPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            intArrayOf(
                Color.argb(128, 8, 16, 28),
                Color.argb(92, 8, 16, 28),
                Color.argb(148, 8, 16, 28)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )

        val isDark = homeTheme.resolveDark(skin)
        val shadowAlpha = if (isDark) 95 else 46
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
        val isDark = homeTheme.resolveDark(skin)

        val bmp = if (homeTheme == Fold3DSHomeTheme.CUSTOM_WALLPAPER) wallpaperBitmap else null
        if (bmp != null && !bmp.isRecycled) {
            // Center-crop custom album wallpaper smoothly + translucent readability scrim
            val viewAspect = w / h
            val bmpAspect = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
            if (bmpAspect > viewAspect) {
                val cropW = (bmp.height * viewAspect).toInt().coerceAtMost(bmp.width)
                val xOff = (bmp.width - cropW) / 2
                wallpaperSrcRect.set(xOff, 0, xOff + cropW, bmp.height)
            } else {
                val cropH = (bmp.width / viewAspect).toInt().coerceAtMost(bmp.height)
                val yOff = (bmp.height - cropH) / 2
                wallpaperSrcRect.set(0, yOff, bmp.width, yOff + cropH)
            }
            wallpaperDstRect.set(0f, 0f, w, h)
            canvas.drawBitmap(bmp, wallpaperSrcRect, wallpaperDstRect, bitmapPaint)
            canvas.drawRect(0f, 0f, w, h, scrimPaint)
        } else {
            // 1. Base 3DS sky-pearl / themed gradient + center luminance glow
            canvas.drawRect(0f, 0f, w, h, bgPaint)
            canvas.drawRect(0f, 0f, w, h, horizonPaint)

            // 2. Subtle Nintendo 3DS fine dot lattice with real horizontal scroll parallax!
            gridPaint.color = if (isDark) {
                Color.argb(22, 130, 210, 255)
            } else {
                Color.argb(26, 60, 125, 175)
            }
            val step = 16f * dp
            val dotR = 1.1f * dp
            val shiftX = ((-parallaxScrollPx * 0.14f) % step + step) % step
            var y = step * 0.5f
            while (y < h) {
                var x = shiftX - step * 0.5f
                while (x < w + step) {
                    canvas.drawCircle(x, y, dotR, gridPaint)
                    x += step
                }
                y += step
            }
        }

        // 3. Soft drifting Nintendo 3DS ambient glossy bubbles (parallax linked!)
        val t = (SystemClock.uptimeMillis() - startTimeMs) / 1000f
        val accent = homeTheme.accentColor
        val orbRgb = if (isDark) Color.rgb(66, 200, 255) else Color.rgb(255, 255, 255)
        val ringRgb = if (isDark) Color.rgb(110, 224, 255) else accent
        bubbleRingPaint.strokeWidth = 1.1f * dp
        val orbShiftX = ((-parallaxScrollPx * 0.22f) % (w * 1.4f))

        for (orb in orbs) {
            val angle = t * orb.speed + orb.phase
            var cx = w * orb.baseX + orbShiftX + cos(angle.toDouble()).toFloat() * 14f * dp
            while (cx < -w * 0.2f) cx += w * 1.4f
            while (cx > w * 1.2f) cx -= w * 1.4f
            val cy = h * orb.baseY + sin((angle * 1.25f + PI / 3).toDouble()).toFloat() * 10f * dp
            val r = h * orb.radiusFraction
            val alpha = if (bmp != null) (orb.alpha * 0.45f).toInt() else orb.alpha

            bubbleFillPaint.color = Color.argb(alpha, Color.red(orbRgb), Color.green(orbRgb), Color.blue(orbRgb))
            canvas.drawCircle(cx, cy, r, bubbleFillPaint)

            bubbleRingPaint.color = Color.argb((alpha * 0.7f).toInt(), Color.red(ringRgb), Color.green(ringRgb), Color.blue(ringRgb))
            canvas.drawCircle(cx, cy, r, bubbleRingPaint)
        }

        // 4. Breezy wind-streak ribbons when user blows into mic or swipes top screen!
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs < windBurstEndMs) {
            val remain = ((windBurstEndMs - nowMs) / 950f).coerceIn(0f, 1f)
            val progress = 1f - remain
            windPaint.strokeWidth = (2.2f * dp) * remain.coerceAtLeast(0.4f)
            val windColor = if (isDark) Color.rgb(130, 232, 255) else Color.rgb(255, 255, 255)
            windPaint.color = Color.argb(
                (170 * remain * windStrength).toInt().coerceIn(0, 210),
                Color.red(windColor),
                Color.green(windColor),
                Color.blue(windColor)
            )
            for (i in 0 until 5) {
                val yBase = h * (0.24f + i * 0.14f)
                val xStart = -w * 0.15f + progress * w * (1.2f + i * 0.08f)
                val len = w * (0.16f + 0.04f * (i % 3))
                val waveY = sin((progress * 9f + i).toDouble()).toFloat() * 7f * dp
                canvas.drawLine(xStart, yBase + waveY, xStart + len, yBase - waveY * 0.5f, windPaint)
            }
        }
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)
}
