// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Authentic New Nintendo 3DS Internet Browser Easter Egg:
 * Triggered by tapping the iconic 6-beat Super Mario Bros. rhythm on the browser home screen,
 * turning the user's own browser bookmarks into glowing breakable bricks!
 */
class Fold3DSBreakoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Brick(
        val rect: RectF,
        val label: String,
        val color: Int,
        var alive: Boolean = true
    )

    private val bricks = ArrayList<Brick>()
    private var bookmarkTitles: List<String> = emptyList()

    private var paddleX = 0f
    private var paddleW = 140f
    private var paddleH = 18f
    private var paddleY = 0f

    private var ballX = 0f
    private var ballY = 0f
    private var ballVx = 0f
    private var ballVy = 0f
    private var ballRadius = 11f

    private var score = 0
    private var lives = 3
    private var combo = 0
    private var stageCleared = false
    private var gameOver = false
    private var running = false
    private var lastFrameMs = 0L

    private val bgPaint = Paint()
    private val brickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val brickHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(72, 255, 255, 255)
    }
    private val brickTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val paddlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
    }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE047")
    }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0F2FE")
        isFakeBoldText = true
    }
    private val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val frameLoop: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs) / 1000f).coerceIn(0.004f, 0.035f)
            lastFrameMs = now
            stepPhysics(dt)
            invalidate()
            postDelayed(this, 16L)
        }
    }

    fun startWithBookmarks(labels: List<String>) {
        bookmarkTitles = labels.ifEmpty {
            listOf("3DS 百科", "Azahar RF", "攻略检索", "游戏图鉴", "Mii 广场", "商店热榜", "任天堂", "Z Fold7")
        }
        score = 0
        lives = 3
        combo = 0
        stageCleared = false
        gameOver = false
        if (width > 0 && height > 0) {
            setupLevel(width.toFloat(), height.toFloat())
        }
        startLoop()
    }

    fun stopGame() {
        running = false
        removeCallbacks(frameLoop)
    }

    /** Allows bottom-screen touch slider or physical 3DS D-Pad/Circle Pad to steer the paddle! */
    fun setPaddleNormalized(normX: Float) {
        if (width <= 0) return
        val half = paddleW * 0.5f
        paddleX = (normX.coerceIn(0f, 1f) * width).coerceIn(half, (width - half).coerceAtLeast(half))
    }

    fun nudgePaddle(deltaNorm: Float) {
        if (width <= 0) return
        val curNorm = paddleX / width.toFloat()
        setPaddleNormalized(curNorm + deltaNorm)
    }

    fun restartIfEnded() {
        if (stageCleared || gameOver) {
            startWithBookmarks(bookmarkTitles)
        }
    }

    private fun startLoop() {
        removeCallbacks(frameLoop)
        running = true
        lastFrameMs = SystemClock.uptimeMillis()
        post(frameLoop)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.parseColor("#0B172A"),
            Color.parseColor("#163252"),
            Shader.TileMode.CLAMP
        )
        val dp = resources.displayMetrics.density
        hudPaint.textSize = 12f * dp
        brickTextPaint.textSize = 10f * dp
        bannerPaint.textSize = 18f * dp
        setupLevel(w.toFloat(), h.toFloat())
    }

    private fun setupLevel(w: Float, h: Float) {
        val dp = resources.displayMetrics.density
        paddleW = (w * 0.28f).coerceIn(82f * dp, 160f * dp)
        paddleH = 12f * dp
        paddleY = h - 30f * dp
        paddleX = w * 0.5f
        ballRadius = 7.5f * dp

        bricks.clear()
        val cols = 4
        val rows = 3
        val padX = 12f * dp
        val gap = 6f * dp
        val topOffset = 40f * dp
        val brickW = (w - padX * 2 - gap * (cols - 1)) / cols
        val brickH = 26f * dp
        val palette = intArrayOf(
            Color.parseColor("#EF4444"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#10B981"),
            Color.parseColor("#3B82F6"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#EC4899")
        )
        var idx = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = padX + c * (brickW + gap)
                val top = topOffset + r * (brickH + gap)
                val rawTitle = bookmarkTitles[idx % bookmarkTitles.size]
                val label = if (rawTitle.length > 7) rawTitle.take(6) + "…" else rawTitle
                bricks.add(
                    Brick(
                        rect = RectF(left, top, left + brickW, top + brickH),
                        label = label,
                        color = palette[(r * 2 + c) % palette.size]
                    )
                )
                idx++
            }
        }
        resetBall()
    }

    private fun resetBall() {
        val speed = max(width, height) * 0.62f
        ballX = paddleX
        ballY = paddleY - ballRadius - 4f
        val angle = -Math.PI * 0.36
        ballVx = (cos(angle) * speed).toFloat()
        ballVy = (sin(angle) * speed).toFloat()
        combo = 0
    }

    private fun stepPhysics(dt: Float) {
        if (stageCleared || gameOver || width <= 0 || height <= 0) return

        val w = width.toFloat()
        val h = height.toFloat()
        ballX += ballVx * dt
        ballY += ballVy * dt

        if (ballX - ballRadius < 0f) {
            ballX = ballRadius
            ballVx = abs(ballVx)
            Fold3DSSoundEffects.playCursorMove(context)
        } else if (ballX + ballRadius > w) {
            ballX = w - ballRadius
            ballVx = -abs(ballVx)
            Fold3DSSoundEffects.playCursorMove(context)
        }

        if (ballY - ballRadius < 26f * resources.displayMetrics.density) {
            ballY = 26f * resources.displayMetrics.density + ballRadius
            ballVy = abs(ballVy)
            Fold3DSSoundEffects.playCursorMove(context)
        }

        // Paddle collision
        val pLeft = paddleX - paddleW * 0.5f
        val pRight = paddleX + paddleW * 0.5f
        if (ballVy > 0f &&
            ballY + ballRadius >= paddleY &&
            ballY - ballRadius <= paddleY + paddleH &&
            ballX >= pLeft - ballRadius &&
            ballX <= pRight + ballRadius
        ) {
            val hitNorm = ((ballX - paddleX) / (paddleW * 0.5f)).coerceIn(-0.92f, 0.92f)
            val speed = kotlin.math.hypot(ballVx.toDouble(), ballVy.toDouble()).toFloat()
            val bounceAngle = -Math.PI * 0.5 + hitNorm * (Math.PI * 0.34)
            ballVx = (cos(bounceAngle) * speed).toFloat()
            ballVy = (sin(bounceAngle) * speed).toFloat()
            ballY = paddleY - ballRadius - 1f
            combo = 0
            Fold3DSSoundEffects.playZoomStep(context, zoomIn = true)
        }

        // Brick collisions
        var aliveCount = 0
        for (brick in bricks) {
            if (!brick.alive) continue
            aliveCount++
            val closestX = max(brick.rect.left, min(ballX, brick.rect.right))
            val closestY = max(brick.rect.top, min(ballY, brick.rect.bottom))
            val dx = ballX - closestX
            val dy = ballY - closestY
            if (dx * dx + dy * dy <= ballRadius * ballRadius) {
                brick.alive = false
                aliveCount--
                combo++
                score += 100 * combo
                if (abs(dx) > abs(dy)) {
                    ballVx = -ballVx
                } else {
                    ballVy = -ballVy
                }
                Fold3DSSoundEffects.playPinToggle(context)
                break
            }
        }

        if (aliveCount == 0 && bricks.isNotEmpty()) {
            stageCleared = true
            Fold3DSSoundEffects.playGiftUnwrap(context)
            return
        }

        // Missed ball
        if (ballY - ballRadius > h) {
            lives--
            Fold3DSSoundEffects.playBackCancel(context)
            if (lives <= 0) {
                gameOver = true
            } else {
                resetBall()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dp = resources.displayMetrics.density

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // HUD
        val hearts = "❤".repeat(lives.coerceAtLeast(0))
        canvas.drawText("★ SCORE: $score", 12f * dp, 20f * dp, hudPaint)
        val rightText = if (combo > 1) "COMBO ×$combo  $hearts" else hearts
        val tw = hudPaint.measureText(rightText)
        canvas.drawText(rightText, w - tw - 12f * dp, 20f * dp, hudPaint)

        // Bricks
        for (b in bricks) {
            if (!b.alive) continue
            brickPaint.color = b.color
            canvas.drawRoundRect(b.rect, 7f * dp, 7f * dp, brickPaint)
            canvas.drawRoundRect(
                b.rect.left + 2f,
                b.rect.top + 2f,
                b.rect.right - 2f,
                b.rect.top + b.rect.height() * 0.42f,
                5f * dp,
                5f * dp,
                brickHighlightPaint
            )
            val textY = b.rect.centerY() - (brickTextPaint.descent() + brickTextPaint.ascent()) * 0.5f
            canvas.drawText(b.label, b.rect.centerX(), textY, brickTextPaint)
        }

        // Paddle
        val pRect = RectF(
            paddleX - paddleW * 0.5f,
            paddleY,
            paddleX + paddleW * 0.5f,
            paddleY + paddleH
        )
        canvas.drawRoundRect(pRect, 6f * dp, 6f * dp, paddlePaint)

        // Ball
        canvas.drawCircle(ballX, ballY, ballRadius, ballPaint)

        if (stageCleared || gameOver) {
            val dim = Paint().apply { color = Color.argb(150, 8, 15, 28) }
            canvas.drawRect(0f, 0f, w, h, dim)
            val msg = if (stageCleared) "🎉 STAGE CLEAR! · $score" else "GAME OVER · $score"
            canvas.drawText(msg, w * 0.5f, h * 0.48f, bannerPaint)
            bannerPaint.textSize = 12.5f * dp
            canvas.drawText("轻触画面重新开始", w * 0.5f, h * 0.58f, bannerPaint)
            bannerPaint.textSize = 18f * dp
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (stageCleared || gameOver) {
                    startWithBookmarks(bookmarkTitles)
                    return true
                }
                paddleX = event.x.coerceIn(paddleW * 0.5f, (width - paddleW * 0.5f).coerceAtLeast(paddleW * 0.5f))
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                paddleX = event.x.coerceIn(paddleW * 0.5f, (width - paddleW * 0.5f).coerceAtLeast(paddleW * 0.5f))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        stopGame()
        super.onDetachedFromWindow()
    }
}
