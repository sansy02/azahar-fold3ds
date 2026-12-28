// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.util.AttributeSet
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary

/**
 * Full-screen realistic New Nintendo 3DS console shell overlay with transparent cutouts for the
 * top (5:3) and bottom (4:3) screens, physical press-down button animations, 3D-tilting D-Pad,
 * spring-return Circle Pad, minimal upper-corner L/R touch pads, and Z Fold7 linear-motor haptics.
 *
 * Shared cleanly by both gameplay ([org.citra.citra_emu.fragments.EmulationFragment]) and the
 * integrated dual-screen 3DS OS frontend ([Fold3DSHomeFragment]).
 */
class Fold3DSShellView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface ShellInputListener {
        fun onButtonChanged(buttonType: Int, pressed: Boolean)
        fun onAnalogStickChanged(stickType: Int, xAxis: Float, yAxis: Float)
        fun onHomeButtonPressed()
        fun onTouchScreenDown(x: Float, y: Float) {}
        fun onTouchScreenMove(x: Float, y: Float) {}
        fun onTouchScreenUp() {}
    }

    interface GeometryListener {
        fun onGeometryUpdated(geometry: Fold3DSGeometry)
    }

    var inputListener: ShellInputListener? = null
    var geometryListener: GeometryListener? = null

    /**
     * When true (used in [Fold3DSHomeFragment]), touches starting inside [topScreenRect] or
     * [bottomScreenRect] return false from [onTouchEvent] so underlying interactive Android views
     * receive native taps/scrolls. When false (gameplay), touches inside [bottomScreenRect] are
     * routed to [ShellInputListener.onTouchScreenDown]/[onTouchScreenMove]/[onTouchScreenUp].
     */
    var passThroughScreens: Boolean = false

    val haptics = Fold3DSHaptics(context)

    var skin: Fold3DSSkin = Fold3DSPreferences.getSkin(context)
        private set

    var geometry: Fold3DSGeometry? = null
        private set

    private var foldBounds: Rect? = null
    private var isHorizontalFold: Boolean = false
    private var isHalfOpened: Boolean = false
    private var isFoldSeparating: Boolean = false
    private var cutoutTop: Int = 0
    private var cutoutBottom: Int = 0
    private var cutoutLeft: Int = 0
    private var cutoutRight: Int = 0
    private var externalGamepadConnected: Boolean = false

    private val inputManager: InputManager? =
        context.getSystemService(Context.INPUT_SERVICE) as? InputManager

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshExternalGamepadState()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshExternalGamepadState()
        override fun onInputDeviceChanged(deviceId: Int) = refreshExternalGamepadState()
    }

    // --- Live input & smooth animation state ---
    private val buttonTargets = HashMap<Int, Boolean>()
    private val buttonAnim = HashMap<Int, Float>()

    private var stickXTarget = 0f
    private var stickYTarget = 0f
    private var stickXVisual = 0f
    private var stickYVisual = 0f
    private var stickEdgeTriggered = false

    private var cStickXTarget = 0f
    private var cStickYTarget = 0f
    private var cStickXVisual = 0f
    private var cStickYVisual = 0f

    private var dpadTiltXTarget = 0f
    private var dpadTiltYTarget = 0f
    private var dpadTiltXVisual = 0f
    private var dpadTiltYVisual = 0f
    private var activeDpadMask = 0

    // Independent multi-touch pointer bindings
    private enum class PointerRole {
        CIRCLE_PAD,
        C_STICK,
        DPAD,
        FACE_CLUSTER,
        SIMPLE_BUTTON,
        TOUCHSCREEN
    }

    private data class PointerBinding(
        val role: PointerRole,
        var buttonId: Int = -1
    )

    private val activePointers = HashMap<Int, PointerBinding>()
    private var circlePadPointerId = -1
    private var cStickPointerId = -1
    private var dpadPointerId = -1
    private var touchscreenPointerId = -1

    // --- Cached paths & paints ---
    private val shellCutoutPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
    private val topBezelCutoutPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
    private val botBezelCutoutPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
    private val dpadCrossPath = Path()
    private val homeHousePath = Path()
    private val tempRect = RectF()

    private val shellBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shellEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hingePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hingeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val microLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val animatorRunnable = Runnable { tickAnimations() }
    private var animationRunning = false

    init {
        isClickable = true
        isFocusable = false
        setWillNotDraw(false)
        initButtonStates()
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            if (cut.top != cutoutTop || cut.bottom != cutoutBottom ||
                cut.left != cutoutLeft || cut.right != cutoutRight
            ) {
                cutoutTop = cut.top
                cutoutBottom = cut.bottom
                cutoutLeft = cut.left
                cutoutRight = cut.right
                if (width > 0 && height > 0) {
                    recomputeGeometry(width, height)
                    invalidate()
                }
            }
            insets
        }
    }

    private fun initButtonStates() {
        val allIds = intArrayOf(
            NativeLibrary.ButtonType.BUTTON_A,
            NativeLibrary.ButtonType.BUTTON_B,
            NativeLibrary.ButtonType.BUTTON_X,
            NativeLibrary.ButtonType.BUTTON_Y,
            NativeLibrary.ButtonType.BUTTON_START,
            NativeLibrary.ButtonType.BUTTON_SELECT,
            NativeLibrary.ButtonType.BUTTON_HOME,
            NativeLibrary.ButtonType.TRIGGER_L,
            NativeLibrary.ButtonType.TRIGGER_R,
            NativeLibrary.ButtonType.BUTTON_ZL,
            NativeLibrary.ButtonType.BUTTON_ZR,
            NativeLibrary.ButtonType.DPAD_UP,
            NativeLibrary.ButtonType.DPAD_DOWN,
            NativeLibrary.ButtonType.DPAD_LEFT,
            NativeLibrary.ButtonType.DPAD_RIGHT
        )
        for (id in allIds) {
            buttonTargets[id] = false
            buttonAnim[id] = 0f
        }
    }

    fun reloadPreferences() {
        skin = Fold3DSPreferences.getSkin(context)
        externalGamepadConnected = detectExternalGamepad()
        if (width > 0 && height > 0) {
            recomputeGeometry(width, height)
        }
        invalidate()
    }

    fun updateFoldingFeature(
        bounds: Rect?,
        horizontal: Boolean,
        halfOpened: Boolean = false,
        separating: Boolean = false
    ) {
        if (foldBounds == bounds &&
            isHorizontalFold == horizontal &&
            isHalfOpened == halfOpened &&
            isFoldSeparating == separating
        ) {
            return
        }
        foldBounds = bounds?.let { Rect(it) }
        isHorizontalFold = horizontal
        isHalfOpened = halfOpened
        isFoldSeparating = separating
        if (width > 0 && height > 0) {
            recomputeGeometry(width, height)
            invalidate()
        }
    }

    fun isExternalGamepadActive(): Boolean = externalGamepadConnected

    private fun refreshExternalGamepadState() {
        val connected = detectExternalGamepad()
        if (connected != externalGamepadConnected) {
            externalGamepadConnected = connected
            if (connected) {
                releaseAllInputs()
            }
            if (width > 0 && height > 0) {
                recomputeGeometry(width, height)
                invalidate()
            }
        }
    }

    private fun detectExternalGamepad(): Boolean {
        val mgr = inputManager ?: return false
        return try {
            for (id in mgr.inputDeviceIds) {
                val dev = mgr.getInputDevice(id) ?: continue
                if (dev.isVirtual) continue
                val src = dev.sources
                val isGamepad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                val isJoystick = (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                if (isGamepad || isJoystick) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun releaseAllInputs() {
        val pressedButtons = buttonTargets.filterValues { it }.keys.toList()
        for (btn in pressedButtons) {
            setButtonState(btn, pressed = false, withHaptic = false)
        }
        if (stickXTarget != 0f || stickYTarget != 0f) {
            stickXTarget = 0f
            stickYTarget = 0f
            stickEdgeTriggered = false
            inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_LEFT, 0f, 0f)
        }
        if (cStickXTarget != 0f || cStickYTarget != 0f) {
            cStickXTarget = 0f
            cStickYTarget = 0f
            inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_C, 0f, 0f)
        }
        if (touchscreenPointerId != -1) {
            touchscreenPointerId = -1
            inputListener?.onTouchScreenUp()
        }
        activeDpadMask = 0
        dpadTiltXTarget = 0f
        dpadTiltYTarget = 0f
        circlePadPointerId = -1
        cStickPointerId = -1
        dpadPointerId = -1
        activePointers.clear()
        startAnimationLoop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            recomputeGeometry(w, h)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        externalGamepadConnected = detectExternalGamepad()
        try {
            inputManager?.registerInputDeviceListener(inputDeviceListener, null)
        } catch (_: Throwable) {
        }
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        try {
            inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        } catch (_: Throwable) {
        }
        removeCallbacks(animatorRunnable)
        animationRunning = false
        releaseAllInputs()
        super.onDetachedFromWindow()
    }

    private fun recomputeGeometry(w: Int, h: Int) {
        val hideControls = externalGamepadConnected &&
            Fold3DSPreferences.isAutoHideControlsForGamepad(context)
        val g = Fold3DSGeometry.compute(
            viewWidth = w,
            viewHeight = h,
            density = resources.displayMetrics.density,
            foldBounds = foldBounds,
            isHorizontalFold = isHorizontalFold,
            isHalfOpened = isHalfOpened,
            isFoldSeparating = isFoldSeparating,
            cutoutTop = cutoutTop,
            cutoutBottom = cutoutBottom,
            cutoutLeft = cutoutLeft,
            cutoutRight = cutoutRight,
            shoulderScale = Fold3DSPreferences.getShoulderScale(context),
            controlsScale = Fold3DSPreferences.getControlsScale(context),
            showCStick = Fold3DSPreferences.isShowCStick(context),
            showZlZr = Fold3DSPreferences.isShowZlZr(context),
            hingeOffsetPct = Fold3DSPreferences.getHingeOffsetPercent(context),
            shoulderOffsetPct = Fold3DSPreferences.getShoulderOffsetPercent(context),
            hideVirtualControls = hideControls
        )
        geometry = g
        rebuildStaticShellGeometry(g)
        geometryListener?.onGeometryUpdated(g)
    }

    private fun rebuildStaticShellGeometry(g: Fold3DSGeometry) {
        val w = g.viewWidth.toFloat()
        val h = g.viewHeight.toFloat()
        val dp = g.density

        // Shell body path with exact transparent cutouts for top & bottom screens
        shellCutoutPath.reset()
        shellCutoutPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        shellCutoutPath.addRect(g.topScreenRect, Path.Direction.CCW)
        shellCutoutPath.addRect(g.bottomScreenRect, Path.Direction.CCW)

        // Recessed bezels surrounding each screen (still leaving inner screen 100% open)
        val bezelRadius = 10f * dp
        topBezelCutoutPath.reset()
        topBezelCutoutPath.addRoundRect(g.topBezelRect, bezelRadius, bezelRadius, Path.Direction.CW)
        topBezelCutoutPath.addRect(g.topScreenRect, Path.Direction.CCW)

        botBezelCutoutPath.reset()
        botBezelCutoutPath.addRoundRect(
            g.bottomBezelRect,
            bezelRadius * 0.85f,
            bezelRadius * 0.85f,
            Path.Direction.CW
        )
        botBezelCutoutPath.addRect(g.bottomScreenRect, Path.Direction.CCW)

        // Pearlescent body vertical gradient
        shellBodyPaint.shader = LinearGradient(
            0f,
            0f,
            w * 0.25f,
            h,
            intArrayOf(skin.bodyTopColor, skin.bodyMidColor, skin.bodyBottomColor),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )

        // Metallic cylindrical hinge shader
        hingePaint.shader = LinearGradient(
            0f,
            g.hingeRect.top,
            0f,
            g.hingeRect.bottom,
            intArrayOf(
                skin.hingeShadowColor,
                skin.hingeTopColor,
                skin.hingeHighlightColor,
                skin.hingeTopColor,
                skin.hingeShadowColor
            ),
            floatArrayOf(0f, 0.22f, 0.44f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        // Sculpted D-Pad cross path centered at origin (translated when drawn)
        buildDpadPath(g.dpadSpan, g.dpadArmThickness, dp)
    }

    private fun buildDpadPath(span: Float, arm: Float, dp: Float) {
        val halfS = span * 0.5f
        val halfA = arm * 0.5f
        val r = (3.5f * dp).coerceAtMost(halfA * 0.35f)
        dpadCrossPath.reset()
        // Vertical bar + horizontal bar merged cleanly as a smooth Nintendo cross
        dpadCrossPath.addRoundRect(-halfA, -halfS, halfA, halfS, r, r, Path.Direction.CW)
        dpadCrossPath.addRoundRect(-halfS, -halfA, halfS, halfA, r, r, Path.Direction.CW)
    }

    // ==================== DRAWING ====================

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = geometry ?: return
        val dp = g.density

        // 1. Shell body (with transparent screen cutouts)
        canvas.drawPath(shellCutoutPath, shellBodyPaint)

        // Subtle curved edge bevel around outer console perimeter
        shellEdgePaint.strokeWidth = 2f * dp
        shellEdgePaint.color = skin.bodyEdgeHighlight
        canvas.drawLine(0f, 1f * dp, g.viewWidth.toFloat(), 1f * dp, shellEdgePaint)
        shellEdgePaint.color = skin.bodyEdgeShadow
        canvas.drawLine(
            0f,
            g.viewHeight - 1f * dp,
            g.viewWidth.toFloat(),
            g.viewHeight - 1f * dp,
            shellEdgePaint
        )

        // 2. Recessed screen bezels
        drawScreenBezel(canvas, topBezelCutoutPath, g.topBezelRect, g.topScreenRect, dp)
        drawScreenBezel(canvas, botBezelCutoutPath, g.bottomBezelRect, g.bottomScreenRect, dp)

        // 3. Top shell hardware details (camera lens, stereo speaker grilles, 3D slider accent)
        drawTopHardwareDetails(canvas, g, dp)

        // 4. Cylindrical 3DS Hinge + Power/Wi-Fi LEDs
        drawHinge(canvas, g, dp)

        if (!g.hideVirtualControls) {
            // 5. Hinge-embedded mechanical L / LT(ZL) / RT(ZR) / R shoulder triggers
            drawHingeEmbeddedTrigger(canvas, g.lRect, "L", null, NativeLibrary.ButtonType.TRIGGER_L, dp, isOuter = true)
            drawHingeEmbeddedTrigger(canvas, g.rRect, "R", null, NativeLibrary.ButtonType.TRIGGER_R, dp, isOuter = true)
            g.zlRect?.let {
                drawHingeEmbeddedTrigger(canvas, it, "LT", "ZL", NativeLibrary.ButtonType.BUTTON_ZL, dp, isOuter = false)
            }
            g.zrRect?.let {
                drawHingeEmbeddedTrigger(canvas, it, "RT", "ZR", NativeLibrary.ButtonType.BUTTON_ZR, dp, isOuter = false)
            }

            // 6. Physical Circle Pad
            drawCirclePad(canvas, g, dp)

            // 7. Physical 3D-tilting D-Pad
            drawDpad(canvas, g, dp)

            // 8. Optional New 3DS C-Stick
            g.cStickCenter?.let { drawCStick(canvas, it.x, it.y, g.cStickRadius, dp) }

            // 9. Physical A / B / X / Y Face Buttons with sink animation
            drawFaceButton(
                canvas,
                g.buttonACenter.x,
                g.buttonACenter.y,
                g.faceButtonRadius,
                "A",
                skin.buttonAColor,
                NativeLibrary.ButtonType.BUTTON_A,
                dp
            )
            drawFaceButton(
                canvas,
                g.buttonBCenter.x,
                g.buttonBCenter.y,
                g.faceButtonRadius,
                "B",
                skin.buttonBColor,
                NativeLibrary.ButtonType.BUTTON_B,
                dp
            )
            drawFaceButton(
                canvas,
                g.buttonXCenter.x,
                g.buttonXCenter.y,
                g.faceButtonRadius,
                "X",
                skin.buttonXColor,
                NativeLibrary.ButtonType.BUTTON_X,
                dp
            )
            drawFaceButton(
                canvas,
                g.buttonYCenter.x,
                g.buttonYCenter.y,
                g.faceButtonRadius,
                "Y",
                skin.buttonYColor,
                NativeLibrary.ButtonType.BUTTON_Y,
                dp
            )

            // 10. Physical START / SELECT pills
            drawSmallPillButton(
                canvas,
                g.startRect,
                "START",
                NativeLibrary.ButtonType.BUTTON_START,
                dp
            )
            drawSmallPillButton(
                canvas,
                g.selectRect,
                "SELECT",
                NativeLibrary.ButtonType.BUTTON_SELECT,
                dp
            )
        }

        // 11. Centered bottom-chin HOME capsule button (authentic single New 3DS HOME pill)
        drawHomeButton(canvas, g.homeRect, dp)
    }

    private fun drawScreenBezel(
        canvas: Canvas,
        bezelPath: Path,
        bezelRect: RectF,
        screenRect: RectF,
        dp: Float
    ) {
        bezelPaint.shader = null
        bezelPaint.color = skin.bezelOuterColor
        canvas.drawPath(bezelPath, bezelPaint)

        // Crisp subtle outer highlight rim
        bezelRimPaint.strokeWidth = 1.2f * dp
        bezelRimPaint.color = skin.bezelHighlightColor
        canvas.drawRoundRect(bezelRect, 10f * dp, 10f * dp, bezelRimPaint)

        // Deep inner glass shadow lip hugging screen cutout
        bezelRimPaint.strokeWidth = 2f * dp
        bezelRimPaint.color = skin.bezelInnerColor
        canvas.drawRect(screenRect, bezelRimPaint)
    }

    private fun drawTopHardwareDetails(canvas: Canvas, g: Fold3DSGeometry, dp: Float) {
        // Front camera lens centered above top screen
        fillPaint.shader = null
        fillPaint.color = skin.wellDarkColor
        canvas.drawCircle(g.cameraCenter.x, g.cameraCenter.y, g.cameraRadius * 1.45f, fillPaint)
        fillPaint.color = Color.parseColor("#10141D")
        canvas.drawCircle(g.cameraCenter.x, g.cameraCenter.y, g.cameraRadius, fillPaint)
        fillPaint.color = Color.parseColor("#4C8DFF")
        canvas.drawCircle(
            g.cameraCenter.x - g.cameraRadius * 0.28f,
            g.cameraCenter.y - g.cameraRadius * 0.28f,
            g.cameraRadius * 0.34f,
            fillPaint
        )

        if (!g.isCompactLayout && g.speakerDotSpacing > 0f) {
            drawSpeakerGrille(canvas, g.leftSpeakerCenter.x, g.leftSpeakerCenter.y, g.speakerDotSpacing, dp)
            drawSpeakerGrille(canvas, g.rightSpeakerCenter.x, g.rightSpeakerCenter.y, g.speakerDotSpacing, dp)

            // Decorative 3D slider accent on right bezel
            if (g.slider3dRect.width() > 2f && g.slider3dRect.height() > 10f) {
                val r = g.slider3dRect.width() * 0.5f
                fillPaint.color = skin.wellDarkColor
                canvas.drawRoundRect(g.slider3dRect, r, r, fillPaint)

                // Slider knob near bottom (2D default position)
                val knobH = g.slider3dRect.height() * 0.28f
                tempRect.set(
                    g.slider3dRect.left - 2f * dp,
                    g.slider3dRect.bottom - knobH - 2f * dp,
                    g.slider3dRect.right + 2f * dp,
                    g.slider3dRect.bottom - 2f * dp
                )
                fillPaint.color = skin.buttonCapTopColor
                canvas.drawRoundRect(tempRect, 3f * dp, 3f * dp, fillPaint)
                strokePaint.color = skin.wellDarkColor
                strokePaint.strokeWidth = 1f * dp
                canvas.drawRoundRect(tempRect, 3f * dp, 3f * dp, strokePaint)

                microLabelPaint.color = skin.labelMutedColor
                microLabelPaint.textSize = 8.5f * dp
                canvas.drawText(
                    "3D",
                    g.slider3dRect.centerX(),
                    g.slider3dRect.top - 5f * dp,
                    microLabelPaint
                )
            }
        }
    }

    private fun drawSpeakerGrille(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        spacing: Float,
        dp: Float
    ) {
        // Authentic New 3DS 6-dot hexagonal stereo grille pattern
        fillPaint.shader = null
        fillPaint.color = skin.speakerDotColor
        val dotR = (spacing * 0.23f).coerceIn(1.2f * dp, 2.6f * dp)
        val rows = arrayOf(
            floatArrayOf(-0.5f, 0.5f),
            floatArrayOf(-1f, 0f, 1f),
            floatArrayOf(-0.5f, 0.5f)
        )
        for (rowIdx in rows.indices) {
            val dy = (rowIdx - 1) * spacing * 0.92f
            for (xMult in rows[rowIdx]) {
                canvas.drawCircle(cx + xMult * spacing, cy + dy, dotR, fillPaint)
            }
        }
    }

    private fun drawHinge(canvas: Canvas, g: Fold3DSGeometry, dp: Float) {
        canvas.drawRect(g.hingeRect, hingePaint)

        // Crisp top/bottom hinge shadow seams
        hingeLinePaint.color = skin.hingeGrooveColor
        hingeLinePaint.strokeWidth = 1.2f * dp
        canvas.drawLine(0f, g.hingeRect.top, g.viewWidth.toFloat(), g.hingeRect.top, hingeLinePaint)
        canvas.drawLine(
            0f,
            g.hingeRect.bottom,
            g.viewWidth.toFloat(),
            g.hingeRect.bottom,
            hingeLinePaint
        )

        // Left & right cylindrical hinge split grooves framing the embedded trigger bays
        val grooveLeft = if (!g.hideVirtualControls) {
            ((g.zlRect?.right ?: g.lRect.right) + 5f * dp).coerceAtMost(g.viewWidth * 0.44f)
        } else {
            g.viewWidth * 0.145f
        }
        val grooveRight = if (!g.hideVirtualControls) {
            ((g.zrRect?.left ?: g.rRect.left) - 5f * dp).coerceAtLeast(g.viewWidth * 0.56f)
        } else {
            g.viewWidth * 0.855f
        }
        hingeLinePaint.strokeWidth = 1.6f * dp
        canvas.drawLine(grooveLeft, g.hingeRect.top, grooveLeft, g.hingeRect.bottom, hingeLinePaint)
        canvas.drawLine(grooveRight, g.hingeRect.top, grooveRight, g.hingeRect.bottom, hingeLinePaint)

        // Subtle recessed center LED capsule on hinge barrel when triggers flank left/right
        if (!g.hideVirtualControls && (grooveRight - grooveLeft) > 36f * dp) {
            val midHalfW = ((grooveRight - grooveLeft) * 0.28f).coerceIn(16f * dp, 34f * dp)
            val midHalfH = (g.hingeRect.height() * 0.22f).coerceIn(4f * dp, 8f * dp)
            tempRect.set(
                g.viewWidth * 0.5f - midHalfW,
                g.hingeRect.centerY() - midHalfH,
                g.viewWidth * 0.5f + midHalfW,
                g.hingeRect.centerY() + midHalfH
            )
            fillPaint.shader = null
            fillPaint.color = Color.argb(72, Color.red(skin.hingeShadowColor), Color.green(skin.hingeShadowColor), Color.blue(skin.hingeShadowColor))
            canvas.drawRoundRect(tempRect, midHalfH, midHalfH, fillPaint)
        }

        // Glowing Power (emerald) & Wi-Fi (cyan) micro-LEDs
        drawLed(canvas, g.powerLedCenter.x, g.powerLedCenter.y, g.ledRadius, Color.parseColor("#2BE86D"))
        drawLed(canvas, g.wifiLedCenter.x, g.wifiLedCenter.y, g.ledRadius * 0.86f, Color.parseColor("#2BC4FF"))
    }

    private fun drawLed(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        fillPaint.shader = RadialGradient(
            cx,
            cy,
            r * 2.8f,
            intArrayOf(
                Color.argb(150, Color.red(color), Color.green(color), Color.blue(color)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.25f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 2.8f, fillPaint)
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.color = Color.argb(200, 255, 255, 255)
        canvas.drawCircle(cx - r * 0.25f, cy - r * 0.25f, r * 0.35f, fillPaint)
    }

    /**
     * Machined cylindrical shoulder trigger recessed directly INSIDE the 3DS hinge barrel
     * (`L`, `LT/ZL`, `RT/ZR`, `R`), with recessed housing pocket, hinge-matched metallic sheen,
     * inward mechanical sink animation, and aqua edge highlight when pressed.
     */
    private fun drawHingeEmbeddedTrigger(
        canvas: Canvas,
        rect: RectF,
        primaryLabel: String,
        secondaryLabel: String?,
        buttonId: Int,
        dp: Float,
        isOuter: Boolean
    ) {
        val press = buttonAnim[buttonId] ?: 0f
        val outerR = (rect.height() * 0.42f).coerceAtMost(14f * dp)

        // 1. Dark recessed slot carved into the hinge barrel
        tempRect.set(
            rect.left - 1.3f * dp,
            rect.top - 1.3f * dp,
            rect.right + 1.3f * dp,
            rect.bottom + 1.3f * dp
        )
        fillPaint.shader = null
        fillPaint.color = skin.hingeGrooveColor
        canvas.drawRoundRect(tempRect, outerR + 1.3f * dp, outerR + 1.3f * dp, fillPaint)

        // 2. Soft luminous accent rim glow when depressed
        if (press > 0.03f) {
            strokePaint.strokeWidth = 2.0f * dp
            strokePaint.color = Color.argb(
                (press * 175f).toInt(),
                Color.red(skin.homeAccentColor),
                Color.green(skin.homeAccentColor),
                Color.blue(skin.homeAccentColor)
            )
            canvas.drawRoundRect(tempRect, outerR + 1.3f * dp, outerR + 1.3f * dp, strokePaint)
        }

        // 3. Recessed mechanical paddle cap matching cylindrical hinge curvature
        val inset = press * 1.4f * dp
        val sinkY = press * 1.1f * dp
        tempRect.set(
            rect.left + inset,
            rect.top + inset * 0.5f + sinkY,
            rect.right - inset,
            rect.bottom - inset * 0.5f + sinkY * 0.4f
        )
        val capR = (tempRect.height() * 0.40f).coerceAtMost(13f * dp)

        val idleTop = if (isOuter) skin.buttonCapTopColor else skin.smallPillTopColor
        val idleMid = if (isOuter) skin.hingeHighlightColor else skin.hingeTopColor
        val idleBot = if (isOuter) skin.smallPillBottomColor else skin.hingeShadowColor
        val topC = blendColors(idleTop, skin.shoulderActiveFill, press * 0.82f)
        val midC = blendColors(idleMid, skin.shoulderActiveFill, press * 0.90f)
        val botC = blendColors(idleBot, darken(skin.homeAccentColor, 0.28f), press * 0.85f)

        fillPaint.shader = LinearGradient(
            tempRect.left,
            tempRect.top,
            tempRect.left,
            tempRect.bottom,
            intArrayOf(topC, midC, botC),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tempRect, capR, capR, fillPaint)

        // Subtle metallic bevel edge + upper specular ridge
        fillPaint.shader = null
        strokePaint.strokeWidth = (1.0f + 0.5f * press) * dp
        strokePaint.color = blendColors(skin.bodyEdgeHighlight, skin.shoulderActiveBorder, press)
        canvas.drawRoundRect(tempRect, capR, capR, strokePaint)

        // 4. Crisp engraved label: `L` / `R` or `LT · ZL` / `RT · ZR`
        val txtColor = blendColors(skin.labelMutedColor, Color.WHITE, press)
        if (secondaryLabel != null && tempRect.width() >= 54f * dp) {
            labelPaint.color = txtColor
            labelPaint.textSize = (tempRect.height() * 0.44f).coerceIn(10.5f * dp, 14.5f * dp)
            microLabelPaint.color = Color.argb(
                if (press > 0.2f) 225 else 175,
                Color.red(txtColor),
                Color.green(txtColor),
                Color.blue(txtColor)
            )
            microLabelPaint.textSize = (tempRect.height() * 0.30f).coerceIn(7.5f * dp, 10.5f * dp)
            val mainY = tempRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            val subY = tempRect.centerY() - (microLabelPaint.descent() + microLabelPaint.ascent()) * 0.5f
            val offset = tempRect.width() * 0.16f
            canvas.drawText(primaryLabel, tempRect.centerX() - offset * 0.85f, mainY, labelPaint)
            canvas.drawText(secondaryLabel, tempRect.centerX() + offset * 1.15f, subY, microLabelPaint)
        } else {
            labelPaint.color = txtColor
            labelPaint.textSize = (tempRect.height() * 0.48f).coerceIn(11.5f * dp, 16.5f * dp)
            val textY = tempRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            canvas.drawText(primaryLabel, tempRect.centerX(), textY, labelPaint)
        }
    }

    private fun drawCirclePad(canvas: Canvas, g: Fold3DSGeometry, dp: Float) {
        val cx = g.circlePadCenter.x
        val cy = g.circlePadCenter.y
        val wellR = g.circlePadWellRadius
        val capR = g.circlePadCapRadius

        // Recessed circular socket well
        fillPaint.shader = LinearGradient(
            cx - wellR,
            cy - wellR,
            cx + wellR,
            cy + wellR,
            skin.wellDarkColor,
            skin.wellLightColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, wellR, fillPaint)

        // Inner dark socket shadow
        fillPaint.shader = RadialGradient(
            cx,
            cy,
            wellR,
            intArrayOf(
                Color.argb(38, 0, 0, 0),
                Color.argb(95, 0, 0, 0)
            ),
            floatArrayOf(0.58f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, wellR * 0.94f, fillPaint)

        // Live sliding cap position
        val maxTravel = (wellR - capR * 0.78f).coerceAtLeast(8f * dp)
        val capX = cx + stickXVisual * maxTravel
        val capY = cy + stickYVisual * maxTravel

        // Dynamic directional drop shadow opposite thumb push
        val shadowOffsetX = 2.2f * dp - stickXVisual * 2.4f * dp
        val shadowOffsetY = 3.8f * dp - stickYVisual * 2.4f * dp
        fillPaint.shader = RadialGradient(
            capX + shadowOffsetX,
            capY + shadowOffsetY,
            capR * 1.14f,
            intArrayOf(
                Color.argb(115, 0, 0, 0),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.68f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(capX + shadowOffsetX, capY + shadowOffsetY, capR * 1.14f, fillPaint)

        // Outer rubberized rim of the Circle Pad
        fillPaint.shader = LinearGradient(
            capX - capR,
            capY - capR,
            capX + capR,
            capY + capR,
            skin.stickCapLightColor,
            skin.stickCapDarkColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(capX, capY, capR, fillPaint)

        // Concave inner thumb dish (inverted gradient creates authentic concave bowl look!)
        val dishR = capR * 0.78f
        fillPaint.shader = LinearGradient(
            capX - dishR,
            capY - dishR,
            capX + dishR,
            capY + dishR,
            skin.stickCapDarkColor,
            skin.stickCapLightColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(capX, capY, dishR, fillPaint)

        // Tactile grip ring
        strokePaint.strokeWidth = 1.2f * dp
        strokePaint.color = skin.stickRingColor
        canvas.drawCircle(capX, capY, dishR, strokePaint)
    }

    private fun drawDpad(canvas: Canvas, g: Fold3DSGeometry, dp: Float) {
        val cx = g.dpadCenter.x
        val cy = g.dpadCenter.y
        val halfS = g.dpadSpan * 0.5f
        val halfA = g.dpadArmThickness * 0.5f

        // Recessed circular/rounded well underneath D-Pad cross
        val wellR = halfS * 1.09f
        fillPaint.shader = LinearGradient(
            cx - wellR,
            cy - wellR,
            cx + wellR,
            cy + wellR,
            skin.wellDarkColor,
            skin.wellLightColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, wellR, fillPaint)

        // Physical tilt shift (2.2dp into pressed direction + subtle shading rock)
        val tiltDx = dpadTiltXVisual * 2.2f * dp
        val tiltDy = dpadTiltYVisual * 2.2f * dp
        val pressedAny = hypot(dpadTiltXVisual.toDouble(), dpadTiltYVisual.toDouble()).toFloat()
            .coerceIn(0f, 1f)

        canvas.save()
        canvas.translate(cx, cy)

        // Cast shadow shrinks slightly on pressed side
        canvas.save()
        canvas.translate(1.2f * dp - tiltDx * 0.6f, (3.2f - pressedAny * 1.2f) * dp - tiltDy * 0.6f)
        fillPaint.shader = null
        fillPaint.color = Color.argb(95, 0, 0, 0)
        canvas.drawPath(dpadCrossPath, fillPaint)
        canvas.restore()

        // Cross body translated with directional tilt
        canvas.translate(tiltDx, tiltDy)
        // Shift light direction dynamically as D-Pad rocks!
        val gradStartX = -halfS + dpadTiltXVisual * halfS * 0.7f
        val gradStartY = -halfS + dpadTiltYVisual * halfS * 0.7f
        fillPaint.shader = LinearGradient(
            gradStartX,
            gradStartY,
            -gradStartX + halfS * 0.4f,
            -gradStartY + halfS * 0.4f,
            skin.dpadTopColor,
            skin.dpadBottomColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(dpadCrossPath, fillPaint)

        // Highlight / darken individual pressed arm for clear tactile feedback
        val armPad = 2.5f * dp
        drawDpadArmPressTint(
            canvas,
            -halfA + armPad,
            -halfS + armPad,
            halfA - armPad,
            -halfA,
            buttonAnim[NativeLibrary.ButtonType.DPAD_UP] ?: 0f,
            dp
        )
        drawDpadArmPressTint(
            canvas,
            -halfA + armPad,
            halfA,
            halfA - armPad,
            halfS - armPad,
            buttonAnim[NativeLibrary.ButtonType.DPAD_DOWN] ?: 0f,
            dp
        )
        drawDpadArmPressTint(
            canvas,
            -halfS + armPad,
            -halfA + armPad,
            -halfA,
            halfA - armPad,
            buttonAnim[NativeLibrary.ButtonType.DPAD_LEFT] ?: 0f,
            dp
        )
        drawDpadArmPressTint(
            canvas,
            halfA,
            -halfA + armPad,
            halfS - armPad,
            halfA - armPad,
            buttonAnim[NativeLibrary.ButtonType.DPAD_RIGHT] ?: 0f,
            dp
        )

        // Subtle rim outline + center concave dimple + etched directional dashes
        strokePaint.strokeWidth = 1.1f * dp
        strokePaint.color = skin.wellDarkColor
        canvas.drawPath(dpadCrossPath, strokePaint)

        fillPaint.shader = RadialGradient(
            0f,
            0f,
            halfA * 0.72f,
            intArrayOf(Color.argb(36, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.1f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, halfA * 0.72f, fillPaint)

        // Embossed directional lines on the 4 arms (authentic Nintendo 3DS style)
        strokePaint.strokeWidth = 2.0f * dp
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.color = skin.dpadArrowColor
        val markStart = halfA * 1.18f
        val markEnd = halfS * 0.76f
        canvas.drawLine(0f, -markStart, 0f, -markEnd, strokePaint)
        canvas.drawLine(0f, markStart, 0f, markEnd, strokePaint)
        canvas.drawLine(-markStart, 0f, -markEnd, 0f, strokePaint)
        canvas.drawLine(markStart, 0f, markEnd, 0f, strokePaint)

        canvas.restore()
    }

    private fun drawDpadArmPressTint(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        press: Float,
        dp: Float
    ) {
        if (press <= 0.02f) return
        fillPaint.shader = null
        fillPaint.color = Color.argb((press * 52f).toInt(), 0, 0, 0)
        tempRect.set(left, top, right, bottom)
        canvas.drawRoundRect(tempRect, 3f * dp, 3f * dp, fillPaint)
    }

    private fun drawCStick(canvas: Canvas, cx: Float, cy: Float, r: Float, dp: Float) {
        // Recessed mini ring
        fillPaint.shader = null
        fillPaint.color = skin.wellDarkColor
        canvas.drawCircle(cx, cy, r * 1.16f, fillPaint)

        val nubX = cx + cStickXVisual * r * 0.34f
        val nubY = cy + cStickYVisual * r * 0.34f
        fillPaint.shader = RadialGradient(
            nubX - r * 0.25f,
            nubY - r * 0.25f,
            r * 1.2f,
            intArrayOf(lighten(skin.cStickColor, 0.22f), darken(skin.cStickColor, 0.20f)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(nubX, nubY, r, fillPaint)
        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = skin.stickRingColor
        canvas.drawCircle(nubX, nubY, r, strokePaint)
    }

    private fun drawFaceButton(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        label: String,
        accentColor: Int,
        buttonId: Int,
        dp: Float
    ) {
        val press = buttonAnim[buttonId] ?: 0f

        // Recessed socket rim
        fillPaint.shader = null
        fillPaint.color = skin.wellDarkColor
        canvas.drawCircle(cx, cy, r * 1.09f, fillPaint)

        // Physical sink translation & shadow collapse when pressed!
        val sinkY = press * 3.1f * dp
        val drawY = cy + sinkY
        val shadowDrop = (3.4f - 2.4f * press) * dp
        val shadowAlpha = (115 - (press * 55f).toInt()).coerceIn(30, 140)

        fillPaint.color = Color.argb(
            shadowAlpha,
            Color.red(skin.buttonShadowColor),
            Color.green(skin.buttonShadowColor),
            Color.blue(skin.buttonShadowColor)
        )
        canvas.drawCircle(cx, drawY + shadowDrop, r * (1.02f - 0.03f * press), fillPaint)

        // Glossy dome cap gradient (colored solid cap for SFC Grey skin, pearl/graphite cap otherwise)
        val capTop = if (skin.useColoredButtonCaps) {
            lighten(accentColor, 0.20f * (1f - press * 0.5f))
        } else {
            blendColors(skin.buttonCapTopColor, skin.buttonCapBottomColor, press * 0.45f)
        }
        val capBottom = if (skin.useColoredButtonCaps) {
            darken(accentColor, 0.22f + 0.12f * press)
        } else {
            darken(skin.buttonCapBottomColor, 0.05f + 0.10f * press)
        }
        fillPaint.shader = LinearGradient(
            cx - r * 0.4f,
            drawY - r,
            cx + r * 0.4f,
            drawY + r,
            capTop,
            capBottom,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, drawY, r, fillPaint)

        // Specular top dome highlight (dims slightly as button sinks into shadow)
        fillPaint.shader = RadialGradient(
            cx - r * 0.28f,
            drawY - r * 0.34f,
            r * 0.72f,
            intArrayOf(
                Color.argb((92 * (1f - press * 0.55f)).toInt(), 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, drawY, r * 0.92f, fillPaint)

        // Crisp colored legend
        labelPaint.color = if (skin.useColoredButtonCaps) Color.WHITE else accentColor
        labelPaint.textSize = r * 0.96f
        val textY = drawY - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
        canvas.drawText(label, cx, textY, labelPaint)
    }

    private fun drawSmallPillButton(
        canvas: Canvas,
        rect: RectF,
        label: String,
        buttonId: Int,
        dp: Float
    ) {
        val press = buttonAnim[buttonId] ?: 0f
        val sinkY = press * 2.0f * dp
        val corner = rect.height() * 0.5f

        // Recessed socket
        tempRect.set(rect.left - 1.5f * dp, rect.top - 1.5f * dp, rect.right + 1.5f * dp, rect.bottom + 1.5f * dp)
        fillPaint.shader = null
        fillPaint.color = skin.wellDarkColor
        canvas.drawRoundRect(tempRect, corner + 1.5f * dp, corner + 1.5f * dp, fillPaint)

        // Physical pill body
        tempRect.set(rect.left, rect.top + sinkY, rect.right, rect.bottom + sinkY)
        fillPaint.shader = LinearGradient(
            tempRect.left,
            tempRect.top,
            tempRect.left,
            tempRect.bottom,
            blendColors(skin.smallPillTopColor, skin.smallPillBottomColor, press * 0.55f),
            darken(skin.smallPillBottomColor, 0.08f * press),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tempRect, corner, corner, fillPaint)

        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = skin.wellDarkColor
        canvas.drawRoundRect(tempRect, corner, corner, strokePaint)

        // Micro-label printed on pill or cleanly underneath (for compact)
        microLabelPaint.color = skin.labelMutedColor
        microLabelPaint.textSize = (rect.height() * 0.50f).coerceIn(8.5f * dp, 11.5f * dp)
        val textY = tempRect.centerY() - (microLabelPaint.descent() + microLabelPaint.ascent()) * 0.5f
        canvas.drawText(label, tempRect.centerX(), textY, microLabelPaint)
    }

    private fun drawHomeButton(canvas: Canvas, rect: RectF, dp: Float) {
        val press = buttonAnim[NativeLibrary.ButtonType.BUTTON_HOME] ?: 0f
        val sinkY = press * 2.0f * dp
        val corner = rect.height() * 0.45f

        // Soft aqua glow halo on press
        if (press > 0.02f) {
            tempRect.set(
                rect.left - 4f * dp,
                rect.top - 4f * dp,
                rect.right + 4f * dp,
                rect.bottom + 4f * dp
            )
            fillPaint.shader = null
            fillPaint.color = Color.argb(
                (press * 95f).toInt(),
                Color.red(skin.homeAccentColor),
                Color.green(skin.homeAccentColor),
                Color.blue(skin.homeAccentColor)
            )
            canvas.drawRoundRect(tempRect, corner + 4f * dp, corner + 4f * dp, fillPaint)
        }

        // Recessed capsule socket
        tempRect.set(rect.left - 1.5f * dp, rect.top - 1.5f * dp, rect.right + 1.5f * dp, rect.bottom + 1.5f * dp)
        fillPaint.shader = null
        fillPaint.color = skin.wellDarkColor
        canvas.drawRoundRect(tempRect, corner + 1.5f * dp, corner + 1.5f * dp, fillPaint)

        // Capsule button cap
        tempRect.set(rect.left, rect.top + sinkY, rect.right, rect.bottom + sinkY)
        fillPaint.shader = LinearGradient(
            tempRect.left,
            tempRect.top,
            tempRect.left,
            tempRect.bottom,
            blendColors(skin.smallPillTopColor, skin.smallPillBottomColor, press * 0.5f),
            darken(skin.smallPillBottomColor, 0.08f * press),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tempRect, corner, corner, fillPaint)

        strokePaint.strokeWidth = (1.1f + 0.5f * press) * dp
        strokePaint.color = blendColors(skin.wellDarkColor, skin.homeAccentColor, press)
        canvas.drawRoundRect(tempRect, corner, corner, strokePaint)

        // Vector 3DS house icon + HOME text
        val iconColor = blendColors(skin.labelMutedColor, skin.homeAccentColor, press)
        val iconSize = tempRect.height() * 0.44f
        val iconCx = tempRect.centerX() - iconSize * 1.45f
        val iconCy = tempRect.centerY()

        homeHousePath.reset()
        homeHousePath.moveTo(iconCx, iconCy - iconSize * 0.52f)
        homeHousePath.lineTo(iconCx + iconSize * 0.62f, iconCy + iconSize * 0.02f)
        homeHousePath.lineTo(iconCx + iconSize * 0.42f, iconCy + iconSize * 0.02f)
        homeHousePath.lineTo(iconCx + iconSize * 0.42f, iconCy + iconSize * 0.52f)
        homeHousePath.lineTo(iconCx - iconSize * 0.42f, iconCy + iconSize * 0.52f)
        homeHousePath.lineTo(iconCx - iconSize * 0.42f, iconCy + iconSize * 0.02f)
        homeHousePath.lineTo(iconCx - iconSize * 0.62f, iconCy + iconSize * 0.02f)
        homeHousePath.close()

        strokePaint.strokeWidth = 1.6f * dp
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.color = iconColor
        canvas.drawPath(homeHousePath, strokePaint)

        microLabelPaint.color = iconColor
        microLabelPaint.textSize = (tempRect.height() * 0.40f).coerceIn(9.5f * dp, 12.5f * dp)
        val textY = tempRect.centerY() - (microLabelPaint.descent() + microLabelPaint.ascent()) * 0.5f
        canvas.drawText("HOME", tempRect.centerX() + iconSize * 0.65f, textY, microLabelPaint)
    }

    // ==================== MULTI-TOUCH INPUT HANDLING ====================

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val g = geometry ?: return false
        val actionMasked = event.actionMasked
        val actionIndex = event.actionIndex

        when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pointerId = event.getPointerId(actionIndex)
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)
                val handled = handlePointerDown(g, pointerId, x, y)
                if (actionMasked == MotionEvent.ACTION_DOWN && !handled) {
                    // Let touches inside screens pass cleanly to underlying interactive frontend views
                    return false
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    val binding = activePointers[pointerId] ?: continue
                    handlePointerMove(g, pointerId, binding, event.getX(i), event.getY(i))
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pointerId = event.getPointerId(actionIndex)
                handlePointerUp(pointerId)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                releaseAllInputs()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePointerDown(g: Fold3DSGeometry, pointerId: Int, x: Float, y: Float): Boolean {
        val dp = g.density
        val padSlop = 10f * dp

        // 1. Screen windows (always active even in Pure External Gamepad Mode)
        if (g.bottomScreenRect.contains(x, y)) {
            if (passThroughScreens) return false
            if (touchscreenPointerId == -1) {
                touchscreenPointerId = pointerId
                activePointers[pointerId] = PointerBinding(PointerRole.TOUCHSCREEN)
                inputListener?.onTouchScreenDown(x, y)
            }
            return true
        }
        if (g.topScreenRect.contains(x, y)) {
            return !passThroughScreens
        }

        // 2. Centered HOME pill (always active even when external gamepad hides virtual controls)
        if (containsWithSlop(g.homeRect, x, y, padSlop)) {
            activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.BUTTON_HOME)
            setButtonState(NativeLibrary.ButtonType.BUTTON_HOME, pressed = true, withHaptic = true)
            return true
        }

        if (g.hideVirtualControls) {
            return true
        }

        // 3. Hinge-embedded L / LT(ZL) / RT(ZR) / R triggers (tight horizontal slop so L/LT never bleed, generous vertical slop)
        val trigSlopX = 2.5f * dp
        val trigSlopY = 10f * dp
        if (containsWithSlopXY(g.lRect, x, y, trigSlopX, trigSlopY)) {
            activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.TRIGGER_L)
            setButtonState(NativeLibrary.ButtonType.TRIGGER_L, pressed = true, withHaptic = true)
            return true
        }
        if (containsWithSlopXY(g.rRect, x, y, trigSlopX, trigSlopY)) {
            activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.TRIGGER_R)
            setButtonState(NativeLibrary.ButtonType.TRIGGER_R, pressed = true, withHaptic = true)
            return true
        }
        g.zlRect?.let {
            if (containsWithSlopXY(it, x, y, trigSlopX, trigSlopY)) {
                activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.BUTTON_ZL)
                setButtonState(NativeLibrary.ButtonType.BUTTON_ZL, pressed = true, withHaptic = true)
                return true
            }
        }
        g.zrRect?.let {
            if (containsWithSlopXY(it, x, y, trigSlopX, trigSlopY)) {
                activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.BUTTON_ZR)
                setButtonState(NativeLibrary.ButtonType.BUTTON_ZR, pressed = true, withHaptic = true)
                return true
            }
        }

        // 4. Circle Pad
        if (circlePadPointerId == -1 &&
            hypot((x - g.circlePadCenter.x).toDouble(), (y - g.circlePadCenter.y).toDouble()) <=
            g.circlePadWellRadius + 14f * dp
        ) {
            circlePadPointerId = pointerId
            activePointers[pointerId] = PointerBinding(PointerRole.CIRCLE_PAD)
            haptics.playDpadStep()
            updateCirclePad(g, x, y)
            return true
        }

        // 5. D-Pad
        val dpadHitR = g.dpadSpan * 0.56f + 10f * dp
        if (dpadPointerId == -1 &&
            hypot((x - g.dpadCenter.x).toDouble(), (y - g.dpadCenter.y).toDouble()) <= dpadHitR
        ) {
            dpadPointerId = pointerId
            activePointers[pointerId] = PointerBinding(PointerRole.DPAD)
            updateDpadFromTouch(g, x, y)
            return true
        }

        // 6. Optional C-Stick
        g.cStickCenter?.let { cCenter ->
            if (cStickPointerId == -1 &&
                hypot((x - cCenter.x).toDouble(), (y - cCenter.y).toDouble()) <= g.cStickRadius + 14f * dp
            ) {
                cStickPointerId = pointerId
                activePointers[pointerId] = PointerBinding(PointerRole.C_STICK)
                haptics.playDpadStep()
                updateCStick(g, x, y)
                return true
            }
        }

        // 7. A / B / X / Y Face Buttons (supports rolling thumb between buttons)
        val hitFace = hitTestFaceButton(g, x, y, g.faceButtonRadius + 10f * dp)
        if (hitFace != -1) {
            activePointers[pointerId] = PointerBinding(PointerRole.FACE_CLUSTER, hitFace)
            setButtonState(hitFace, pressed = true, withHaptic = true)
            return true
        }

        // 8. START / SELECT
        if (containsWithSlop(g.startRect, x, y, padSlop)) {
            activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.BUTTON_START)
            setButtonState(NativeLibrary.ButtonType.BUTTON_START, pressed = true, withHaptic = true)
            return true
        }
        if (containsWithSlop(g.selectRect, x, y, padSlop)) {
            activePointers[pointerId] = PointerBinding(PointerRole.SIMPLE_BUTTON, NativeLibrary.ButtonType.BUTTON_SELECT)
            setButtonState(NativeLibrary.ButtonType.BUTTON_SELECT, pressed = true, withHaptic = true)
            return true
        }

        // Touch fell on inert shell plastic; consume in gameplay, pass through only inside screens
        return true
    }

    private fun handlePointerMove(
        g: Fold3DSGeometry,
        pointerId: Int,
        binding: PointerBinding,
        x: Float,
        y: Float
    ) {
        when (binding.role) {
            PointerRole.CIRCLE_PAD -> updateCirclePad(g, x, y)
            PointerRole.C_STICK -> updateCStick(g, x, y)
            PointerRole.DPAD -> updateDpadFromTouch(g, x, y)
            PointerRole.TOUCHSCREEN -> {
                val clampedX = x.coerceIn(g.bottomScreenRect.left, g.bottomScreenRect.right - 1f)
                val clampedY = y.coerceIn(g.bottomScreenRect.top, g.bottomScreenRect.bottom - 1f)
                inputListener?.onTouchScreenMove(clampedX, clampedY)
            }
            PointerRole.FACE_CLUSTER -> {
                // Allow seamless thumb rolling across A / B / X / Y
                val hit = hitTestFaceButton(g, x, y, g.faceButtonRadius + 12f * g.density)
                if (hit != binding.buttonId) {
                    val prev = binding.buttonId
                    if (prev != -1 && !isOtherPointerHoldingButton(pointerId, prev)) {
                        setButtonState(prev, pressed = false, withHaptic = true)
                    }
                    binding.buttonId = hit
                    if (hit != -1) {
                        setButtonState(hit, pressed = true, withHaptic = true)
                    }
                }
            }
            PointerRole.SIMPLE_BUTTON -> {
                // Keep held until finger lifts (standard tactile virtual button behavior)
            }
        }
    }

    private fun handlePointerUp(pointerId: Int) {
        val binding = activePointers.remove(pointerId) ?: return
        when (binding.role) {
            PointerRole.CIRCLE_PAD -> {
                circlePadPointerId = -1
                stickXTarget = 0f
                stickYTarget = 0f
                stickEdgeTriggered = false
                haptics.playButtonUp()
                inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_LEFT, 0f, 0f)
                startAnimationLoop()
            }
            PointerRole.C_STICK -> {
                cStickPointerId = -1
                cStickXTarget = 0f
                cStickYTarget = 0f
                haptics.playButtonUp()
                inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_C, 0f, 0f)
                startAnimationLoop()
            }
            PointerRole.DPAD -> {
                dpadPointerId = -1
                applyDpadMask(0, withHaptic = false)
                haptics.playButtonUp()
            }
            PointerRole.TOUCHSCREEN -> {
                touchscreenPointerId = -1
                inputListener?.onTouchScreenUp()
            }
            PointerRole.FACE_CLUSTER, PointerRole.SIMPLE_BUTTON -> {
                val btn = binding.buttonId
                if (btn != -1 && !isOtherPointerHoldingButton(pointerId, btn)) {
                    setButtonState(btn, pressed = false, withHaptic = true)
                    if (btn == NativeLibrary.ButtonType.BUTTON_HOME) {
                        inputListener?.onHomeButtonPressed()
                    }
                }
            }
        }
    }

    private fun isOtherPointerHoldingButton(excludePointerId: Int, buttonId: Int): Boolean =
        activePointers.any { (pid, binding) -> pid != excludePointerId && binding.buttonId == buttonId }

    private fun updateCirclePad(g: Fold3DSGeometry, x: Float, y: Float) {
        val maxR = g.circlePadWellRadius * 0.92f
        val dx = (x - g.circlePadCenter.x) / maxR
        val dy = (y - g.circlePadCenter.y) / maxR
        var radius = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val angle = atan2(dy.toDouble(), dx.toDouble())
        if (radius > 1f) radius = 1f

        val nx = (cos(angle) * radius).toFloat()
        val ny = (sin(angle) * radius).toFloat()

        if (radius >= 0.92f && !stickEdgeTriggered) {
            stickEdgeTriggered = true
            haptics.playStickEdge()
        } else if (radius < 0.76f) {
            stickEdgeTriggered = false
        }

        stickXTarget = nx
        stickYTarget = ny
        stickXVisual = nx
        stickYVisual = ny
        // Matches Azahar InputOverlayDrawableJoystick axis convention: +X = right, +Y = down
        inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_LEFT, nx, ny)
        invalidate()
    }

    private fun updateCStick(g: Fold3DSGeometry, x: Float, y: Float) {
        val center = g.cStickCenter ?: return
        val maxR = g.cStickRadius * 1.45f
        val dx = (x - center.x) / maxR
        val dy = (y - center.y) / maxR
        var radius = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val angle = atan2(dy.toDouble(), dx.toDouble())
        if (radius > 1f) radius = 1f

        val nx = (cos(angle) * radius).toFloat()
        val ny = (sin(angle) * radius).toFloat()
        cStickXTarget = nx
        cStickYTarget = ny
        cStickXVisual = nx
        cStickYVisual = ny
        inputListener?.onAnalogStickChanged(NativeLibrary.ButtonType.STICK_C, nx, ny)
        invalidate()
    }

    private fun updateDpadFromTouch(g: Fold3DSGeometry, x: Float, y: Float) {
        val dx = x - g.dpadCenter.x
        val dy = y - g.dpadCenter.y
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val deadzone = g.dpadArmThickness * 0.28f
        if (dist < deadzone) {
            applyDpadMask(0, withHaptic = false)
            return
        }
        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        // 8-way sector mapping: Right = 0°, Down = 90°, Left = ±180°, Up = -90°
        val mask = when {
            deg >= -22.5 && deg < 22.5 -> MASK_RIGHT
            deg >= 22.5 && deg < 67.5 -> MASK_RIGHT or MASK_DOWN
            deg >= 67.5 && deg < 112.5 -> MASK_DOWN
            deg >= 112.5 && deg < 157.5 -> MASK_DOWN or MASK_LEFT
            deg >= 157.5 || deg < -157.5 -> MASK_LEFT
            deg >= -157.5 && deg < -112.5 -> MASK_LEFT or MASK_UP
            deg >= -112.5 && deg < -67.5 -> MASK_UP
            else -> MASK_UP or MASK_RIGHT
        }
        applyDpadMask(mask, withHaptic = true)
    }

    private fun applyDpadMask(newMask: Int, withHaptic: Boolean) {
        if (newMask == activeDpadMask) return
        val prevMask = activeDpadMask
        activeDpadMask = newMask
        if (withHaptic && newMask != 0) {
            haptics.playDpadStep()
        }

        updateDirectionBit(prevMask, newMask, MASK_UP, NativeLibrary.ButtonType.DPAD_UP)
        updateDirectionBit(prevMask, newMask, MASK_DOWN, NativeLibrary.ButtonType.DPAD_DOWN)
        updateDirectionBit(prevMask, newMask, MASK_LEFT, NativeLibrary.ButtonType.DPAD_LEFT)
        updateDirectionBit(prevMask, newMask, MASK_RIGHT, NativeLibrary.ButtonType.DPAD_RIGHT)

        dpadTiltXTarget = (if ((newMask and MASK_RIGHT) != 0) 1f else 0f) -
            (if ((newMask and MASK_LEFT) != 0) 1f else 0f)
        dpadTiltYTarget = (if ((newMask and MASK_DOWN) != 0) 1f else 0f) -
            (if ((newMask and MASK_UP) != 0) 1f else 0f)
        startAnimationLoop()
    }

    private fun updateDirectionBit(prevMask: Int, newMask: Int, bit: Int, buttonId: Int) {
        val wasOn = (prevMask and bit) != 0
        val isOn = (newMask and bit) != 0
        if (wasOn != isOn) {
            buttonTargets[buttonId] = isOn
            inputListener?.onButtonChanged(buttonId, isOn)
        }
    }

    private fun setButtonState(buttonId: Int, pressed: Boolean, withHaptic: Boolean) {
        val prev = buttonTargets[buttonId] ?: false
        if (prev == pressed) return
        buttonTargets[buttonId] = pressed

        if (withHaptic) {
            when (buttonId) {
                NativeLibrary.ButtonType.TRIGGER_L,
                NativeLibrary.ButtonType.TRIGGER_R,
                NativeLibrary.ButtonType.BUTTON_ZL,
                NativeLibrary.ButtonType.BUTTON_ZR -> {
                    if (pressed) haptics.playTriggerDown() else haptics.playTriggerUp()
                }
                NativeLibrary.ButtonType.BUTTON_HOME -> {
                    if (pressed) haptics.playHomeButton() else haptics.playButtonUp()
                }
                else -> {
                    if (pressed) haptics.playButtonDown() else haptics.playButtonUp()
                }
            }
        }

        if (buttonId != NativeLibrary.ButtonType.BUTTON_HOME) {
            inputListener?.onButtonChanged(buttonId, pressed)
        }
        startAnimationLoop()
    }

    private fun hitTestFaceButton(g: Fold3DSGeometry, x: Float, y: Float, maxDist: Float): Int {
        var bestId = -1
        var bestDist = maxDist
        val candidates = arrayOf(
            Triple(NativeLibrary.ButtonType.BUTTON_A, g.buttonACenter.x, g.buttonACenter.y),
            Triple(NativeLibrary.ButtonType.BUTTON_B, g.buttonBCenter.x, g.buttonBCenter.y),
            Triple(NativeLibrary.ButtonType.BUTTON_X, g.buttonXCenter.x, g.buttonXCenter.y),
            Triple(NativeLibrary.ButtonType.BUTTON_Y, g.buttonYCenter.x, g.buttonYCenter.y)
        )
        for ((id, bx, by) in candidates) {
            val d = hypot((x - bx).toDouble(), (y - by).toDouble()).toFloat()
            if (d <= bestDist) {
                bestDist = d
                bestId = id
            }
        }
        return bestId
    }

    private fun containsWithSlop(rect: RectF, x: Float, y: Float, slop: Float): Boolean =
        x >= rect.left - slop && x <= rect.right + slop &&
            y >= rect.top - slop && y <= rect.bottom + slop

    private fun containsWithSlopXY(rect: RectF, x: Float, y: Float, slopX: Float, slopY: Float): Boolean =
        x >= rect.left - slopX && x <= rect.right + slopX &&
            y >= rect.top - slopY && y <= rect.bottom + slopY

    // ==================== SMOOTH SPRING ANIMATION LOOP ====================

    private fun startAnimationLoop() {
        if (!animationRunning) {
            animationRunning = true
            postOnAnimation(animatorRunnable)
        }
    }

    private fun tickAnimations() {
        var needsMore = false

        for ((id, pressed) in buttonTargets) {
            val target = if (pressed) 1f else 0f
            val cur = buttonAnim[id] ?: 0f
            val speed = if (pressed) 0.55f else 0.36f
            val next = cur + (target - cur) * speed
            if (abs(target - next) > 0.015f) {
                buttonAnim[id] = next
                needsMore = true
            } else {
                buttonAnim[id] = target
            }
        }

        // Smooth Circle Pad spring-back when released
        if (circlePadPointerId == -1) {
            val nextX = stickXVisual + (stickXTarget - stickXVisual) * 0.34f
            val nextY = stickYVisual + (stickYTarget - stickYVisual) * 0.34f
            if (abs(nextX - stickXTarget) > 0.01f || abs(nextY - stickYTarget) > 0.01f) {
                stickXVisual = nextX
                stickYVisual = nextY
                needsMore = true
            } else {
                stickXVisual = stickXTarget
                stickYVisual = stickYTarget
            }
        }

        // Smooth C-Stick spring-back
        if (cStickPointerId == -1) {
            val nextX = cStickXVisual + (cStickXTarget - cStickXVisual) * 0.38f
            val nextY = cStickYVisual + (cStickYTarget - cStickYVisual) * 0.38f
            if (abs(nextX - cStickXTarget) > 0.01f || abs(nextY - cStickYTarget) > 0.01f) {
                cStickXVisual = nextX
                cStickYVisual = nextY
                needsMore = true
            } else {
                cStickXVisual = cStickXTarget
                cStickYVisual = cStickYTarget
            }
        }

        // Smooth D-Pad rock interpolation
        val nextDx = dpadTiltXVisual + (dpadTiltXTarget - dpadTiltXVisual) * 0.44f
        val nextDy = dpadTiltYVisual + (dpadTiltYTarget - dpadTiltYVisual) * 0.44f
        if (abs(nextDx - dpadTiltXTarget) > 0.015f || abs(nextDy - dpadTiltYTarget) > 0.015f) {
            dpadTiltXVisual = nextDx
            dpadTiltYVisual = nextDy
            needsMore = true
        } else {
            dpadTiltXVisual = dpadTiltXTarget
            dpadTiltYVisual = dpadTiltYTarget
        }

        invalidate()
        if (needsMore) {
            postOnAnimation(animatorRunnable)
        } else {
            animationRunning = false
        }
    }

    // ==================== COLOR UTILS ====================

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (Color.alpha(c1) * inv + Color.alpha(c2) * t).toInt()
        val r = (Color.red(c1) * inv + Color.red(c2) * t).toInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * t).toInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * t).toInt()
        return Color.argb(a, r, g, b)
    }

    private fun lighten(color: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        val r = (Color.red(color) + (255 - Color.red(color)) * f).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * f).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).toInt()
        return Color.argb(Color.alpha(color), r, g, b)
    }

    private fun darken(color: Int, factor: Float): Int {
        val f = 1f - factor.coerceIn(0f, 1f)
        val r = (Color.red(color) * f).toInt()
        val g = (Color.green(color) * f).toInt()
        val b = (Color.blue(color) * f).toInt()
        return Color.argb(Color.alpha(color), r, g, b)
    }

    companion object {
        private const val MASK_UP = 1
        private const val MASK_DOWN = 2
        private const val MASK_LEFT = 4
        private const val MASK_RIGHT = 8
    }
}
