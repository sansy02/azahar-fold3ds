// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Interactive 60fps Canvas visualizer inspired by Nintendo 3DS Sound (任天堂 3DS 声音):
 * - Mode 0: Signature green 3DS Parakeet dancing on a wooden perch (beak & wings react to audio!)
 * - Mode 1: Classic 3DS Star Tunnel warp field
 * - Mode 2: Radial Pulse Ring spectrum
 * - Mode 3: Fluid Aurora Waves
 */
class Fold3DSSoundVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val MODE_PARAKEET = 0
        const val MODE_STAR_TUNNEL = 1
        const val MODE_PULSE_RING = 2
        const val MODE_AURORA = 3
        const val MODE_COUNT = 4
    }

    private data class FloatingNote(
        var x: Float,
        var y: Float,
        var vy: Float,
        var alpha: Float,
        val glyph: String,
        val color: Int
    )

    private data class Star(var x: Float, var y: Float, var z: Float)

    var visualizerMode: Int = MODE_PARAKEET
        set(value) {
            field = value % MODE_COUNT
            invalidate()
        }

    var isRecordingGlow: Boolean = false
    var onParakeetTapped: (() -> Unit)? = null

    private var targetLevel: Float = 0f
    private var smoothLevel: Float = 0f
    private var hopEnergy: Float = 0f
    private var animTime: Float = 0f
    private var lastTickMs: Long = 0L
    private var running: Boolean = false

    private val notes = ArrayList<FloatingNote>()
    private val stars = Array(42) { idx ->
        val angle = idx * 2.39996f
        val r = 0.15f + (idx % 7) * 0.12f
        Star(cos(angle) * r, sin(angle) * r, (idx % 10) * 0.1f + 0.08f)
    }

    private val bgPaint = Paint()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val wavePath = Path()
    private val beakPath = Path()
    private val rect = RectF()

    private val tickRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastTickMs) / 1000f).coerceIn(0.008f, 0.04f)
            lastTickMs = now
            animTime += dt
            smoothLevel += (targetLevel - smoothLevel) * 0.28f
            targetLevel *= 0.90f
            hopEnergy = (hopEnergy - dt * 2.6f).coerceAtLeast(0f)

            // Spawn musical notes on strong beats
            if (smoothLevel > 0.36f && notes.size < 14 && ((animTime * 20f).toInt() % 3 == 0)) {
                spawnNote(width * 0.5f, height * 0.42f)
            }
            val it = notes.iterator()
            while (it.hasNext()) {
                val n = it.next()
                n.y -= n.vy * dt
                n.x += sin((animTime * 4f + n.y * 0.03f).toDouble()).toFloat() * 18f * dt
                n.alpha -= dt * 0.85f
                if (n.alpha <= 0f) it.remove()
            }

            if (visualizerMode == MODE_STAR_TUNNEL) {
                val speed = 0.42f + smoothLevel * 1.4f
                for (s in stars) {
                    s.z -= dt * speed
                    if (s.z <= 0.04f) s.z = 1.0f
                }
            }

            invalidate()
            postDelayed(this, 16L)
        }
    }

    fun pushAudioLevel(level01: Float) {
        targetLevel = max(targetLevel, level01.coerceIn(0f, 1f))
    }

    fun triggerBeatImpulse(strength: Float = 0.85f) {
        targetLevel = max(targetLevel, strength.coerceIn(0.2f, 1f))
        hopEnergy = max(hopEnergy, strength.coerceIn(0.3f, 1f))
        if (width > 0 && height > 0) {
            spawnNote(width * 0.5f, height * 0.40f)
        }
    }

    private fun spawnNote(cx: Float, cy: Float) {
        val dp = resources.displayMetrics.density
        val glyphs = arrayOf("♪", "♫", "♬", "★")
        val colors = intArrayOf(
            Color.parseColor("#F59E0B"),
            Color.parseColor("#EC4899"),
            Color.parseColor("#0EA5E9"),
            Color.parseColor("#10B981")
        )
        val idx = (SystemClock.uptimeMillis() % 4L).toInt()
        val spread = ((SystemClock.uptimeMillis() % 9L).toInt() - 4) * 14f * dp
        notes.add(
            FloatingNote(
                x = cx + spread,
                y = cy,
                vy = 48f * dp,
                alpha = 1f,
                glyph = glyphs[idx],
                color = colors[idx]
            )
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastTickMs = SystemClock.uptimeMillis()
        post(tickRunnable)
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            triggerBeatImpulse(0.95f)
            onParakeetTapped?.invoke()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        when (visualizerMode) {
            MODE_PARAKEET -> drawParakeetStage(canvas, w, h, dp)
            MODE_STAR_TUNNEL -> drawStarTunnel(canvas, w, h, dp)
            MODE_PULSE_RING -> drawPulseRing(canvas, w, h, dp)
            else -> drawAuroraWaves(canvas, w, h, dp)
        }

        // Draw floating musical notes on top of any mode
        notePaint.textSize = 16f * dp
        for (n in notes) {
            notePaint.color = n.color
            notePaint.alpha = (n.alpha * 255).toInt().coerceIn(0, 255)
            canvas.drawText(n.glyph, n.x, n.y, notePaint)
        }

        // Subtle red pulsing ring if actively recording
        if (isRecordingGlow) {
            strokePaint.color = Color.argb(
                (140 + (sin(animTime * 8.0) * 90).toInt()).coerceIn(60, 240),
                239, 68, 68
            )
            strokePaint.strokeWidth = 4f * dp
            canvas.drawRect(2f * dp, 2f * dp, w - 2f * dp, h - 2f * dp, strokePaint)
        }
    }

    private fun drawParakeetStage(canvas: Canvas, w: Float, h: Float, dp: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            Color.parseColor("#E0F9E8"),
            Color.parseColor("#BAE6FD"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Background reactive sound equalizer bars behind the perch
        val barCount = 16
        val barSlot = w / barCount
        fillPaint.color = Color.argb(60, 16, 185, 129)
        for (i in 0 until barCount) {
            val phase = sin((animTime * 5.2f + i * 0.65f).toDouble()).toFloat() * 0.5f + 0.5f
            val bh = (10f * dp) + h * 0.42f * smoothLevel * (0.35f + 0.65f * phase)
            rect.set(
                i * barSlot + 3f * dp,
                h - bh,
                (i + 1) * barSlot - 3f * dp,
                h
            )
            canvas.drawRoundRect(rect, 4f * dp, 4f * dp, fillPaint)
        }

        // Wooden musical perch bar
        val perchY = h * 0.77f
        fillPaint.color = Color.parseColor("#B45309")
        rect.set(w * 0.14f, perchY, w * 0.86f, perchY + 9f * dp)
        canvas.drawRoundRect(rect, 5f * dp, 5f * dp, fillPaint)

        // Cute Nintendo 3DS Sound Green Parakeet!
        val bounce = sin((animTime * 7f).toDouble()).toFloat() * 3f * dp * smoothLevel +
            sin((hopEnergy * PI).toDouble()).toFloat() * 16f * dp
        val cx = w * 0.5f
        val cy = perchY - 34f * dp - bounce
        val bodyR = 29f * dp

        // Little orange feet gripping the perch
        strokePaint.color = Color.parseColor("#F97316")
        strokePaint.strokeWidth = 3.2f * dp
        canvas.drawLine(cx - 10f * dp, cy + bodyR - 4f * dp, cx - 10f * dp, perchY + 2f * dp, strokePaint)
        canvas.drawLine(cx + 10f * dp, cy + bodyR - 4f * dp, cx + 10f * dp, perchY + 2f * dp, strokePaint)

        // Flapping lime wings
        val wingFlap = (smoothLevel * 28f + hopEnergy * 34f)
        fillPaint.color = Color.parseColor("#16A34A")
        canvas.save()
        canvas.rotate(-16f - wingFlap, cx - bodyR * 0.75f, cy)
        rect.set(cx - bodyR * 1.42f, cy - 10f * dp, cx - bodyR * 0.62f, cy + 16f * dp)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()

        canvas.save()
        canvas.rotate(16f + wingFlap, cx + bodyR * 0.75f, cy)
        rect.set(cx + bodyR * 0.62f, cy - 10f * dp, cx + bodyR * 1.42f, cy + 16f * dp)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()

        // Main plump lime-green body & head tuft
        fillPaint.color = Color.parseColor("#22C55E")
        canvas.drawCircle(cx, cy, bodyR, fillPaint)
        // Soft yellow belly highlight
        fillPaint.color = Color.parseColor("#FEF08A")
        rect.set(cx - bodyR * 0.55f, cy + 2f * dp, cx + bodyR * 0.55f, cy + bodyR * 0.90f)
        canvas.drawOval(rect, fillPaint)
        // Cute feather crest on top of head
        fillPaint.color = Color.parseColor("#16A34A")
        canvas.drawCircle(cx - 5f * dp, cy - bodyR - 2f * dp, 6.5f * dp, fillPaint)
        canvas.drawCircle(cx + 4f * dp, cy - bodyR - 5f * dp, 7.5f * dp, fillPaint)

        // Expressive eyes (periodic blink every ~3.4s)
        val blinking = ((animTime % 3.4f) > 3.26f)
        val eyeY = cy - 7f * dp
        if (blinking) {
            strokePaint.color = Color.parseColor("#0F172A")
            strokePaint.strokeWidth = 2.4f * dp
            canvas.drawLine(cx - 14f * dp, eyeY, cx - 7f * dp, eyeY, strokePaint)
            canvas.drawLine(cx + 7f * dp, eyeY, cx + 14f * dp, eyeY, strokePaint)
        } else {
            fillPaint.color = Color.WHITE
            canvas.drawCircle(cx - 11f * dp, eyeY, 6f * dp, fillPaint)
            canvas.drawCircle(cx + 11f * dp, eyeY, 6f * dp, fillPaint)
            fillPaint.color = Color.parseColor("#0F172A")
            canvas.drawCircle(cx - 10f * dp, eyeY, 3.2f * dp, fillPaint)
            canvas.drawCircle(cx + 10f * dp, eyeY, 3.2f * dp, fillPaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(cx - 11.2f * dp, eyeY - 1.2f * dp, 1.2f * dp, fillPaint)
            canvas.drawCircle(cx + 8.8f * dp, eyeY - 1.2f * dp, 1.2f * dp, fillPaint)
        }

        // Rosy cheeks
        fillPaint.color = Color.argb(120, 244, 114, 182)
        canvas.drawCircle(cx - 17f * dp, cy + 1f * dp, 4.5f * dp, fillPaint)
        canvas.drawCircle(cx + 17f * dp, cy + 1f * dp, 4.5f * dp, fillPaint)

        // Talking orange beak reacting to voice / music amplitude!
        val beakOpen = (smoothLevel * 9f + hopEnergy * 6f) * dp
        fillPaint.color = Color.parseColor("#F97316")
        beakPath.reset()
        beakPath.moveTo(cx - 7f * dp, cy + 1f * dp)
        beakPath.lineTo(cx + 7f * dp, cy + 1f * dp)
        beakPath.lineTo(cx, cy - 5f * dp)
        beakPath.close()
        canvas.drawPath(beakPath, fillPaint)

        if (beakOpen > 1.2f * dp) {
            fillPaint.color = Color.parseColor("#EF4444")
            canvas.drawOval(
                cx - 4.8f * dp,
                cy + 1f * dp,
                cx + 4.8f * dp,
                cy + 2f * dp + beakOpen,
                fillPaint
            )
        }
        fillPaint.color = Color.parseColor("#EA580C")
        beakPath.reset()
        beakPath.moveTo(cx - 6f * dp, cy + 1.5f * dp + beakOpen)
        beakPath.lineTo(cx + 6f * dp, cy + 1.5f * dp + beakOpen)
        beakPath.lineTo(cx, cy + 7f * dp + beakOpen)
        beakPath.close()
        canvas.drawPath(beakPath, fillPaint)
    }

    private fun drawStarTunnel(canvas: Canvas, w: Float, h: Float, dp: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            Color.parseColor("#090D1F"),
            Color.parseColor("#1E1B4B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f
        val cy = h * 0.5f
        val scale = max(w, h) * 0.45f
        for (s in stars) {
            val sx = cx + (s.x / s.z) * scale
            val sy = cy + (s.y / s.z) * scale
            val r = ((1f - s.z) * 4.5f + 1.2f) * dp * (1f + smoothLevel * 0.7f)
            fillPaint.color = Color.argb(
                ((1f - s.z) * 240).toInt().coerceIn(30, 255),
                125, 211, 252
            )
            canvas.drawCircle(sx, sy, r, fillPaint)
        }
        strokePaint.color = Color.argb(170, 56, 189, 248)
        strokePaint.strokeWidth = 3f * dp
        canvas.drawCircle(cx, cy, (22f + smoothLevel * 44f) * dp, strokePaint)
    }

    private fun drawPulseRing(canvas: Canvas, w: Float, h: Float, dp: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            Color.parseColor("#0F172A"),
            Color.parseColor("#164E63"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f
        val cy = h * 0.5f
        val baseR = minOf(w, h) * 0.25f
        val bars = 28
        strokePaint.strokeWidth = 3.5f * dp
        for (i in 0 until bars) {
            val a = (i.toFloat() / bars) * (2.0 * PI) + animTime * 0.65
            val wave = sin(animTime * 6.0 + i * 0.9).toFloat() * 0.5f + 0.5f
            val len = (8f * dp) + (28f * dp) * smoothLevel * (0.4f + 0.6f * wave)
            val hue = ((i * 13 + (animTime * 45).toInt()) % 360).toFloat()
            strokePaint.color = Color.HSVToColor(floatArrayOf(hue, 0.75f, 0.98f))
            val x1 = cx + (cos(a) * baseR).toFloat()
            val y1 = cy + (sin(a) * baseR).toFloat()
            val x2 = cx + (cos(a) * (baseR + len)).toFloat()
            val y2 = cy + (sin(a) * (baseR + len)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, strokePaint)
        }
        fillPaint.color = Color.argb(90, 56, 189, 248)
        canvas.drawCircle(cx, cy, baseR * (0.72f + smoothLevel * 0.22f), fillPaint)
    }

    private fun drawAuroraWaves(canvas: Canvas, w: Float, h: Float, dp: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            Color.parseColor("#064E3B"),
            Color.parseColor("#0F172A"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val colors = intArrayOf(
            Color.argb(180, 52, 211, 153),
            Color.argb(165, 56, 189, 248),
            Color.argb(150, 167, 139, 250)
        )
        val amp = (12f + smoothLevel * 38f) * dp
        strokePaint.strokeWidth = 3.2f * dp
        for (layer in 0..2) {
            wavePath.reset()
            val baseY = h * (0.36f + layer * 0.14f)
            val freq = 0.016f + layer * 0.005f
            val speed = 2.6f + layer * 1.1f
            var x = 0f
            while (x <= w) {
                val y = baseY + sin((x * freq + animTime * speed).toDouble()).toFloat() * amp
                if (x == 0f) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                x += 8f * dp
            }
            strokePaint.color = colors[layer]
            canvas.drawPath(wavePath, strokePaint)
        }
    }
}
