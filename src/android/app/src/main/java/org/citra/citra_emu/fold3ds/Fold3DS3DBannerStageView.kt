// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Authentic Nintendo 3DS + DDSCitra-inspired Top-Screen 3D Rotating Showcase Stage!
 *
 * Features:
 * - Dynamic accent aura extracted directly from the selected game/app icon
 * - Rotating 3D holographic pedestal ring & elliptical studio shadow
 * - Extruded 3D prism rotation with glossy glass sheen (interactive swipe or mic-blow spin)
 * - Clean Nintendo 3DS cartridge / jewel framing & rounded metadata pill chips (Resolution,
 *   Official 3DS Firmware badge, Play Time, Publisher)
 */
class Fold3DS3DBannerStageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Confetti(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Float,
        val color: Int
    )

    var showcaseBitmap: Bitmap? = null
        set(value) {
            if (field !== value) {
                field = value
                dynamicAccentColor = sampleDominantAccent(value)
            }
            invalidate()
        }

    var badgeGlyph: String? = null
    var badgeColor: Int = Color.parseColor("#0EA5E9")
    var titleText: String = ""
    var subtitleText: String = ""
    var metaPills: List<String> = emptyList()
    var isDarkTheme: Boolean = false
    var isGiftBoxMode: Boolean = false
    var isGameCardMode: Boolean = false

    private var dynamicAccentColor: Int = Color.parseColor("#38BDF8")
    private var spinAngleDeg: Float = 0f
    private var spinVelocityDegPerSec: Float = 0f
    private var touchDownX: Float = 0f
    private var lastTouchX: Float = 0f
    private var lastTouchTimeMs: Long = 0L
    private var didDragSpin: Boolean = false
    private var entryPopProgress: Float = 1f
    private var lastFrameMs: Long = 0L
    private var animTimeSec: Float = 0f
    private var running: Boolean = false

    private val confetti = ArrayList<Confetti>()
    private val camera3d = Camera()
    private val matrix3d = Matrix()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val slabSidePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slabFacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val confettiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val frameLoop: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs) / 1000f).coerceIn(0.008f, 0.04f)
            lastFrameMs = now
            animTimeSec += dt

            if (entryPopProgress < 1f) {
                entryPopProgress = (entryPopProgress + dt * 5.2f).coerceAtMost(1f)
            }

            if (abs(spinVelocityDegPerSec) > 12f) {
                spinAngleDeg = (spinAngleDeg + spinVelocityDegPerSec * dt) % 360f
                spinVelocityDegPerSec *= 0.945f
            } else {
                spinVelocityDegPerSec = 0f
                val target = sin(animTimeSec * 1.65).toFloat() * 14f
                var diff = target - spinAngleDeg
                while (diff > 180f) diff -= 360f
                while (diff < -180f) diff += 360f
                spinAngleDeg += diff * 0.12f
            }

            if (confetti.isNotEmpty()) {
                val it = confetti.iterator()
                while (it.hasNext()) {
                    val p = it.next()
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 320f * dt
                    p.alpha -= dt * 1.15f
                    if (p.alpha <= 0f) it.remove()
                }
            }

            invalidate()
            postDelayed(this, 16L)
        }
    }

    fun triggerItemSwapAnimation() {
        entryPopProgress = 0.15f
        spinAngleDeg = -22f
        invalidate()
    }

    fun addSpinImpulse(strength01: Float) {
        val boost = 560f + strength01.coerceIn(0.2f, 1.0f) * 980f
        spinVelocityDegPerSec = (spinVelocityDegPerSec + boost).coerceAtMost(2400f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                lastTouchX = event.x
                lastTouchTimeMs = now
                didDragSpin = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dtSec = ((now - lastTouchTimeMs) / 1000f).coerceIn(0.008f, 0.1f)
                if (abs(event.x - touchDownX) > 10f * resources.displayMetrics.density) {
                    didDragSpin = true
                }
                if (didDragSpin) {
                    spinAngleDeg = (spinAngleDeg + dx * 0.75f) % 360f
                    spinVelocityDegPerSec = ((dx * 0.85f) / dtSec).coerceIn(-2200f, 2200f)
                    invalidate()
                }
                lastTouchX = event.x
                lastTouchTimeMs = now
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!didDragSpin) {
                    performClick()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    fun triggerGiftUnwrapBurst() {
        addSpinImpulse(1.0f)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f
        val cy = h * 0.40f
        val dp = resources.displayMetrics.density
        val colors = intArrayOf(
            Color.parseColor("#FF4D6D"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#34D399"),
            Color.parseColor("#A78BFA")
        )
        confetti.clear()
        for (i in 0 until 26) {
            val angle = (i.toFloat() / 26f) * (2.0 * PI) + (i % 3) * 0.15
            val speed = (110f + (i % 5) * 42f) * dp
            confetti.add(
                Confetti(
                    x = cx,
                    y = cy,
                    vx = (cos(angle) * speed).toFloat(),
                    vy = (sin(angle) * speed - 90f * dp).toFloat(),
                    size = (3.5f + (i % 3) * 1.6f) * dp,
                    alpha = 1f,
                    color = colors[i % colors.size]
                )
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastFrameMs = SystemClock.uptimeMillis()
        post(frameLoop)
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(frameLoop)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        val cx = w * 0.5f
        val bmp = showcaseBitmap
        val hasVisualObject = (bmp != null && !bmp.isRecycled) || !badgeGlyph.isNullOrBlank()
        val hasPills = metaPills.isNotEmpty()
        val cubeSize = (h * (if (hasPills) 0.39f else 0.42f)).coerceIn(54f * dp, 104f * dp)
        val giftHop = if (isGiftBoxMode) abs(sin(animTimeSec * 4.2)).toFloat() * 7f * dp else 0f
        val floatY = sin(animTimeSec * 2.2).toFloat() * 4.0f * dp - giftHop
        val baseCenterY = h * (if (hasPills) 0.36f else 0.40f)
        val cy = baseCenterY + floatY
        val shadowCy = baseCenterY + cubeSize * 0.60f

        if (hasVisualObject) {
            val t = entryPopProgress
            val popScale = if (t < 1f) {
                0.84f + 0.16f * (1f - (1f - t) * (1f - t))
            } else {
                1f
            }

            // 1. Dynamic DDSCitra-style accent aura colored from the selected game/app icon!
            val auraColor = if (badgeGlyph != null) badgeColor else dynamicAccentColor
            haloPaint.shader = RadialGradient(
                cx,
                cy,
                cubeSize * 1.25f,
                intArrayOf(
                    Color.argb(
                        if (isDarkTheme) 88 else 64,
                        Color.red(auraColor),
                        Color.green(auraColor),
                        Color.blue(auraColor)
                    ),
                    Color.argb(if (isDarkTheme) 26 else 42, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, cubeSize * 1.25f, haloPaint)

            // 2. Soft 3DS floor spotlight + rotating holographic turntable ring
            val shadowScale = (1f - (floatY / (28f * dp))).coerceIn(0.75f, 1.15f)
            val shadowRx = cubeSize * 0.64f * shadowScale
            val shadowRy = cubeSize * 0.15f * shadowScale
            shadowPaint.shader = RadialGradient(
                cx, shadowCy, shadowRx.coerceAtLeast(10f),
                intArrayOf(
                    Color.argb(if (isDarkTheme) 128 else 56, 15, 36, 62),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.scale(1f, shadowRy / shadowRx.coerceAtLeast(1f), cx, shadowCy)
            canvas.drawCircle(cx, shadowCy, shadowRx, shadowPaint)
            ringPaint.strokeWidth = 1.6f * dp
            ringPaint.color = Color.argb(
                if (isDarkTheme) 95 else 75,
                Color.red(auraColor),
                Color.green(auraColor),
                Color.blue(auraColor)
            )
            canvas.drawCircle(cx, shadowCy, shadowRx * 1.12f, ringPaint)
            canvas.restore()

            // 3. True 3D extruded prism rotation using Android Graphics Camera
            val half = cubeSize * 0.5f * popScale
            val rad = Math.toRadians(spinAngleDeg.toDouble())
            val depthShiftX = (-sin(rad) * 9.5f * dp).toFloat()

            camera3d.save()
            camera3d.setLocation(0f, 0f, -14f)
            camera3d.rotateY(spinAngleDeg)
            camera3d.getMatrix(matrix3d)
            camera3d.restore()
            matrix3d.preTranslate(-cx, -cy)
            matrix3d.postTranslate(cx, cy)

            val corner = cubeSize * 0.18f

            // Extruded metallic back-slab giving tangible 3D thickness
            canvas.save()
            canvas.translate(depthShiftX, 2.5f * dp)
            canvas.concat(matrix3d)
            rect.set(cx - half, cy - half, cx + half, cy + half)
            slabSidePaint.color = if (isDarkTheme) Color.parseColor("#334155") else Color.parseColor("#B6C8DC")
            canvas.drawRoundRect(rect, corner, corner, slabSidePaint)
            canvas.restore()

            // Front 3D glossy face
            canvas.save()
            canvas.concat(matrix3d)
            rect.set(cx - half, cy - half, cx + half, cy + half)

            if (bmp != null && !bmp.isRecycled) {
                if (isGameCardMode) {
                    // Subtle 3DS jewel-case silver/white bezel framing SMDH game artwork cleanly
                    slabFacePaint.shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        Color.WHITE,
                        Color.parseColor("#E2ECF6"),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(rect, corner, corner, slabFacePaint)
                    slabFacePaint.shader = null
                    val inset = 4.5f * dp
                    val artRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                    canvas.drawBitmap(bmp, null, artRect, bitmapPaint)
                } else {
                    slabFacePaint.color = Color.WHITE
                    canvas.drawRoundRect(rect, corner, corner, slabFacePaint)
                    val inset = 2.5f * dp
                    val artRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                    canvas.drawBitmap(bmp, null, artRect, bitmapPaint)
                }
            } else if (!badgeGlyph.isNullOrBlank()) {
                slabFacePaint.shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    badgeColor,
                    Color.argb(255, Color.red(badgeColor) * 3 / 4, Color.green(badgeColor) * 3 / 4, Color.blue(badgeColor) * 3 / 4),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, corner, corner, slabFacePaint)
                slabFacePaint.shader = null
                glyphPaint.color = Color.WHITE
                glyphPaint.textSize = cubeSize * 0.48f
                val gy = cy - (glyphPaint.descent() + glyphPaint.ascent()) * 0.5f
                canvas.drawText(badgeGlyph!!, cx, gy, glyphPaint)
            }

            // Dynamic sweeping specular glass sheen synchronized with 3D angle
            val sheenShift = (sin(rad + 0.5) * half * 0.7f).toFloat()
            sheenPaint.shader = LinearGradient(
                rect.left + sheenShift, rect.top,
                rect.right + sheenShift, rect.top + half * 1.15f,
                intArrayOf(Color.argb(118, 255, 255, 255), Color.argb(8, 255, 255, 255)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                RectF(rect.left + 2f, rect.top + 2f, rect.right - 2f, rect.top + half * 1.05f),
                corner * 0.85f, corner * 0.85f, sheenPaint
            )

            // Silver-glass 3DS bevel rim
            borderPaint.strokeWidth = 2.2f * dp
            borderPaint.color = if (isDarkTheme) Color.argb(185, 148, 210, 255) else Color.argb(225, 255, 255, 255)
            canvas.drawRoundRect(rect, corner, corner, borderPaint)
            canvas.restore()
        }

        // 4. Clean Nintendo 3DS / DDSCitra Title Banner + Metadata Pills below the 3D stage
        if (titleText.isNotBlank()) {
            titlePaint.textSize = (h * 0.084f).coerceIn(12.5f * dp, 17f * dp)
            titlePaint.color = if (isDarkTheme) Color.parseColor("#F1F5F9") else Color.parseColor("#18324C")
            val titleY = if (hasVisualObject) shadowCy + 18f * dp else h * 0.46f
            val clippedTitle = if (titleText.length > 26) titleText.take(25) + "…" else titleText
            canvas.drawText(clippedTitle, cx, titleY, titlePaint)

            if (hasPills) {
                drawMetaPills(canvas, cx, titleY + 7f * dp, w - 16f * dp, dp)
            } else if (subtitleText.isNotBlank()) {
                subPaint.textSize = (h * 0.055f).coerceIn(9.5f * dp, 11.5f * dp)
                subPaint.color = if (isDarkTheme) Color.parseColor("#94A3B8") else Color.parseColor("#54708C")
                val clippedSub = if (subtitleText.length > 40) subtitleText.take(39) + "…" else subtitleText
                canvas.drawText(clippedSub, cx, titleY + 14.5f * dp, subPaint)
            }
        }

        // 5. Confetti particles on Gift Box Unwrap
        for (p in confetti) {
            confettiPaint.color = p.color
            confettiPaint.alpha = (p.alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.size, confettiPaint)
        }
    }

    private fun drawMetaPills(canvas: Canvas, cx: Float, topY: Float, maxW: Float, dp: Float) {
        val pills = metaPills.filter { it.isNotBlank() }.take(4)
        if (pills.isEmpty()) return

        pillTextPaint.textSize = 9.2f * dp
        val padH = 7f * dp
        val gap = 5f * dp
        val pillH = 16f * dp

        val widths = FloatArray(pills.size) { i ->
            pillTextPaint.measureText(pills[i]) + padH * 2f
        }
        var totalW = widths.sum() + gap * (pills.size - 1)
        val count = if (totalW <= maxW) {
            pills.size
        } else {
            var acc = 0f
            var fit = 0
            for (i in pills.indices) {
                val add = widths[i] + if (i > 0) gap else 0f
                if (acc + add <= maxW) {
                    acc += add
                    fit++
                } else {
                    break
                }
            }
            totalW = acc
            fit.coerceAtLeast(1)
        }

        var x = cx - totalW * 0.5f
        for (i in 0 until count) {
            val pw = widths[i]
            val text = pills[i]
            val isAccentPill = text.contains("原版") || text.contains("×")
            rect.set(x, topY, x + pw, topY + pillH)
            pillBgPaint.color = when {
                isAccentPill && isDarkTheme -> Color.argb(145, 2, 132, 199)
                isAccentPill -> Color.argb(215, 224, 242, 254)
                isDarkTheme -> Color.argb(125, 30, 41, 59)
                else -> Color.argb(195, 255, 255, 255)
            }
            pillStrokePaint.strokeWidth = 1f * dp
            pillStrokePaint.color = when {
                isAccentPill -> Color.argb(if (isDarkTheme) 210 else 190, 56, 189, 248)
                isDarkTheme -> Color.argb(95, 148, 163, 184)
                else -> Color.argb(140, 148, 163, 184)
            }
            canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, pillBgPaint)
            canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, pillStrokePaint)

            pillTextPaint.color = when {
                isAccentPill && isDarkTheme -> Color.WHITE
                isAccentPill -> Color.parseColor("#0369A1")
                isDarkTheme -> Color.parseColor("#E2E8F0")
                else -> Color.parseColor("#334155")
            }
            val ty = rect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) * 0.5f
            canvas.drawText(text, rect.centerX(), ty, pillTextPaint)
            x += pw + gap
        }
    }

    private fun sampleDominantAccent(bmp: Bitmap?): Int {
        if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
            return Color.parseColor("#38BDF8")
        }
        return try {
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            val stepX = (bmp.width / 8).coerceAtLeast(1)
            val stepY = (bmp.height / 8).coerceAtLeast(1)
            var y = stepY / 2
            while (y < bmp.height) {
                var x = stepX / 2
                while (x < bmp.width) {
                    val c = bmp.getPixel(x, y)
                    if (Color.alpha(c) > 120) {
                        val r = Color.red(c)
                        val g = Color.green(c)
                        val b = Color.blue(c)
                        val maxC = maxOf(r, g, b)
                        val minC = minOf(r, g, b)
                        val sat = maxC - minC
                        // Prefer colorful pixels over pure white/black borders
                        val weight = if (sat > 36) 3L else 1L
                        rSum += r * weight
                        gSum += g * weight
                        bSum += b * weight
                        count += weight
                    }
                    x += stepX
                }
                y += stepY
            }
            if (count == 0L) Color.parseColor("#38BDF8")
            else Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        } catch (_: Throwable) {
            Color.parseColor("#38BDF8")
        }
    }
}
