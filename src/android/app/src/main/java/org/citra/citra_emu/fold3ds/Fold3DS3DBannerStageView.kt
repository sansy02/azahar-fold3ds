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
 * Authentic Nintendo 3DS Top-Screen 3D Rotating Showcase Stage!
 *
 * Replaces flat Material cards with a genuine extruded 3D prism banner (front glossy artwork +
 * extruded metallic side rim + moving specular glass reflection + breathing elliptical floor
 * shadow + confetti burst on Gift Unwrap + blow/tap physics angular momentum!).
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
            field = value
            invalidate()
        }

    var badgeGlyph: String? = null
    var badgeColor: Int = Color.parseColor("#0EA5E9")
    var titleText: String = ""
    var subtitleText: String = ""
    var isDarkTheme: Boolean = false
    var isGiftBoxMode: Boolean = false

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
                // Gentle Nintendo 3DS idle 3D turntable rock (-14° .. +14°)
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
        val cy = h * 0.42f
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
        val cubeSize = (h * 0.42f).coerceIn(58f * dp, 108f * dp)
        val giftHop = if (isGiftBoxMode) abs(sin(animTimeSec * 4.2)).toFloat() * 7f * dp else 0f
        val floatY = sin(animTimeSec * 2.2).toFloat() * 4.5f * dp - giftHop
        val cy = h * 0.40f + floatY
        val shadowCy = h * 0.40f + cubeSize * 0.62f

        if (hasVisualObject) {
            // Overshoot spring scale on swap
            val t = entryPopProgress
            val popScale = if (t < 1f) {
                0.84f + 0.16f * (1f - (1f - t) * (1f - t))
            } else {
                1f
            }

            // 1. Soft 3DS floor spotlight & elliptical shadow beneath floating 3D object
            val shadowScale = (1f - (floatY / (28f * dp))).coerceIn(0.75f, 1.15f)
            val shadowRx = cubeSize * 0.58f * shadowScale
            val shadowRy = cubeSize * 0.14f * shadowScale
            shadowPaint.shader = RadialGradient(
                cx, shadowCy, shadowRx.coerceAtLeast(10f),
                intArrayOf(
                    Color.argb(if (isDarkTheme) 125 else 54, 15, 36, 62),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.scale(1f, shadowRy / shadowRx.coerceAtLeast(1f), cx, shadowCy)
            canvas.drawCircle(cx, shadowCy, shadowRx, shadowPaint)
            canvas.restore()

            // 2. Subtle glowing radial aura behind the 3D showcase icon
            haloPaint.shader = RadialGradient(
                cx, cy, cubeSize * 0.92f,
                intArrayOf(
                    Color.argb(if (isDarkTheme) 56 else 90, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, cubeSize * 0.92f, haloPaint)

            // 3. True 3D extruded prism rotation using Android Graphics Camera!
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

            // Extruded metallic back-slab giving tangible 3D thickness
            canvas.save()
            canvas.translate(depthShiftX, 2.5f * dp)
            canvas.concat(matrix3d)
            rect.set(cx - half, cy - half, cx + half, cy + half)
            slabSidePaint.color = if (isDarkTheme) Color.parseColor("#334155") else Color.parseColor("#B6C8DC")
            val corner = cubeSize * 0.18f
            canvas.drawRoundRect(rect, corner, corner, slabSidePaint)
            canvas.restore()

            // Front 3D glossy face
            canvas.save()
            canvas.concat(matrix3d)
            rect.set(cx - half, cy - half, cx + half, cy + half)

            if (bmp != null && !bmp.isRecycled) {
                // White porcelain backing card + crisp artwork
                slabFacePaint.color = Color.WHITE
                canvas.drawRoundRect(rect, corner, corner, slabFacePaint)
                val inset = 2.5f * dp
                val artRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                canvas.drawBitmap(bmp, null, artRect, bitmapPaint)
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

            // Dynamic sweeping specular glass sheen synchronized with 3D angle!
            val sheenShift = (sin(rad + 0.5) * half * 0.7f).toFloat()
            sheenPaint.shader = LinearGradient(
                rect.left + sheenShift, rect.top,
                rect.right + sheenShift, rect.top + half * 1.15f,
                intArrayOf(Color.argb(120, 255, 255, 255), Color.argb(10, 255, 255, 255)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                RectF(rect.left + 2f, rect.top + 2f, rect.right - 2f, rect.top + half * 1.05f),
                corner * 0.85f, corner * 0.85f, sheenPaint
            )

            // Silver-glass 3DS bevel rim
            borderPaint.strokeWidth = 2.2f * dp
            borderPaint.color = if (isDarkTheme) Color.argb(180, 148, 210, 255) else Color.argb(220, 255, 255, 255)
            canvas.drawRoundRect(rect, corner, corner, borderPaint)
            canvas.restore()
        }

        // 4. Clean Nintendo 3DS Title Banner below the 3D stage (or calm centered text for empty slot)
        if (titleText.isNotBlank()) {
            titlePaint.textSize = (h * 0.088f).coerceIn(13f * dp, 17.5f * dp)
            titlePaint.color = if (isDarkTheme) Color.parseColor("#F1F5F9") else Color.parseColor("#18324C")
            val titleY = if (hasVisualObject) shadowCy + 20f * dp else h * 0.46f
            val clippedTitle = if (titleText.length > 26) titleText.take(25) + "…" else titleText
            canvas.drawText(clippedTitle, cx, titleY, titlePaint)

            if (subtitleText.isNotBlank()) {
                subPaint.textSize = (h * 0.056f).coerceIn(9.5f * dp, 11.5f * dp)
                subPaint.color = if (isDarkTheme) Color.parseColor("#94A3B8") else Color.parseColor("#54708C")
                val clippedSub = if (subtitleText.length > 40) subtitleText.take(39) + "…" else subtitleText
                canvas.drawText(clippedSub, cx, titleY + 15f * dp, subPaint)
            }
        }

        // 5. Confetti particles on Gift Box Unwrap!
        for (p in confetti) {
            confettiPaint.color = p.color
            confettiPaint.alpha = (p.alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.size, confettiPaint)
        }
    }
}
