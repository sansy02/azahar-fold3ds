// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.display.PortraitScreenLayout
import org.citra.citra_emu.display.ScreenLayout
import org.citra.citra_emu.features.settings.model.BooleanSetting
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.Log

/**
 * Exact pixel geometry for the Azahar Fold 3DS console shell and dual-screen cutouts.
 *
 * Automatically adapts across foldable form factors using DisplayCutout safe insets and
 * Jetpack WindowManager FoldingFeature posture:
 * - Book-style inner displays (Galaxy Z Fold series, Find N, Magic V, X Fold, Pixel Fold)
 *   in Portrait Unfolded, Landscape Clamshell, and Half-Opened Flex Mode
 * - Vertical Flip clamshell phones (Galaxy Z Flip, Razr, Mix Flip) aligned to the real fold
 * - Narrow cover screens & standard phones
 * - Pure Dual-Screen Console Mode when an external Bluetooth/USB gamepad is connected
 */
data class Fold3DSGeometry(
    val viewWidth: Int,
    val viewHeight: Int,
    val density: Float,
    val isCompactLayout: Boolean,
    val hideVirtualControls: Boolean,
    val topScreenRect: RectF,
    val topBezelRect: RectF,
    val bottomScreenRect: RectF,
    val bottomBezelRect: RectF,
    val hingeRect: RectF,
    val cameraCenter: PointF,
    val cameraRadius: Float,
    val leftSpeakerCenter: PointF,
    val rightSpeakerCenter: PointF,
    val speakerDotSpacing: Float,
    val slider3dRect: RectF,
    val powerLedCenter: PointF,
    val wifiLedCenter: PointF,
    val ledRadius: Float,
    val lRect: RectF,
    val rRect: RectF,
    val zlRect: RectF?,
    val zrRect: RectF?,
    val circlePadCenter: PointF,
    val circlePadWellRadius: Float,
    val circlePadCapRadius: Float,
    val dpadCenter: PointF,
    val dpadSpan: Float,
    val dpadArmThickness: Float,
    val cStickCenter: PointF?,
    val cStickRadius: Float,
    val buttonACenter: PointF,
    val buttonBCenter: PointF,
    val buttonXCenter: PointF,
    val buttonYCenter: PointF,
    val faceButtonRadius: Float,
    val startRect: RectF,
    val selectRect: RectF,
    val homeRect: RectF
) {
    /**
     * Writes the exact [topScreenRect] and [bottomScreenRect] pixel coordinates into Azahar's
     * custom framebuffer layout settings so Vulkan/OpenGL frames and bottom-screen touch input
     * align pixel-for-pixel inside the 3DS shell bezels.
     */
    fun applyToEmulatorSettings(isPortrait: Boolean) {
        if (viewWidth <= 0 || viewHeight <= 0) return

        val topX = topScreenRect.left.roundToInt().coerceAtLeast(0)
        val topY = topScreenRect.top.roundToInt().coerceAtLeast(0)
        val topW = topScreenRect.width().roundToInt().coerceAtLeast(16)
        val topH = topScreenRect.height().roundToInt().coerceAtLeast(16)

        val botX = bottomScreenRect.left.roundToInt().coerceAtLeast(0)
        val botY = bottomScreenRect.top.roundToInt().coerceAtLeast(0)
        val botW = bottomScreenRect.width().roundToInt().coerceAtLeast(16)
        val botH = bottomScreenRect.height().roundToInt().coerceAtLeast(16)

        val settings = CitraSettings.activeSettings
        var changed = false

        fun setIntIfChanged(setting: IntSetting, value: Int) {
            if (settings.get(setting) != value) {
                settings.setByCurrentState(setting, value)
                changed = true
            }
        }

        if (settings.get(BooleanSetting.UPRIGHT_SCREEN)) {
            settings.setByCurrentState(BooleanSetting.UPRIGHT_SCREEN, false)
            changed = true
        }

        if (isPortrait) {
            setIntIfChanged(
                IntSetting.PORTRAIT_SCREEN_LAYOUT,
                PortraitScreenLayout.CUSTOM_PORTRAIT_LAYOUT.int
            )
            setIntIfChanged(IntSetting.PORTRAIT_TOP_X, topX)
            setIntIfChanged(IntSetting.PORTRAIT_TOP_Y, topY)
            setIntIfChanged(IntSetting.PORTRAIT_TOP_WIDTH, topW)
            setIntIfChanged(IntSetting.PORTRAIT_TOP_HEIGHT, topH)
            setIntIfChanged(IntSetting.PORTRAIT_BOTTOM_X, botX)
            setIntIfChanged(IntSetting.PORTRAIT_BOTTOM_Y, botY)
            setIntIfChanged(IntSetting.PORTRAIT_BOTTOM_WIDTH, botW)
            setIntIfChanged(IntSetting.PORTRAIT_BOTTOM_HEIGHT, botH)
        } else {
            setIntIfChanged(IntSetting.SCREEN_LAYOUT, ScreenLayout.CUSTOM_LAYOUT.int)
            setIntIfChanged(IntSetting.LANDSCAPE_TOP_X, topX)
            setIntIfChanged(IntSetting.LANDSCAPE_TOP_Y, topY)
            setIntIfChanged(IntSetting.LANDSCAPE_TOP_WIDTH, topW)
            setIntIfChanged(IntSetting.LANDSCAPE_TOP_HEIGHT, topH)
            setIntIfChanged(IntSetting.LANDSCAPE_BOTTOM_X, botX)
            setIntIfChanged(IntSetting.LANDSCAPE_BOTTOM_Y, botY)
            setIntIfChanged(IntSetting.LANDSCAPE_BOTTOM_WIDTH, botW)
            setIntIfChanged(IntSetting.LANDSCAPE_BOTTOM_HEIGHT, botH)
        }

        try {
            if (changed && DirectoryInitialization.areCitraDirectoriesReady()) {
                SettingsFile.saveGlobalFile(settings)
                if (settings.isPerApp()) {
                    SettingsFile.saveCustomFile(settings)
                }
            }
            NativeLibrary.reloadSettings()
            NativeLibrary.updateFramebuffer(isPortrait)
        } catch (e: Throwable) {
            Log.error("[Fold3DSGeometry] Failed to apply emulator layout: ${e.message}")
        }
    }

    companion object {
        private const val TOP_ASPECT = 400f / 240f // 5:3 exact Nintendo 3DS top screen
        private const val BOTTOM_ASPECT = 320f / 240f // 4:3 exact Nintendo 3DS bottom screen

        fun compute(
            viewWidth: Int,
            viewHeight: Int,
            density: Float,
            foldBounds: Rect? = null,
            isHorizontalFold: Boolean = false,
            isHalfOpened: Boolean = false,
            isFoldSeparating: Boolean = false,
            cutoutTop: Int = 0,
            cutoutBottom: Int = 0,
            cutoutLeft: Int = 0,
            cutoutRight: Int = 0,
            shoulderScale: Float = 1.0f,
            controlsScale: Float = 1.0f,
            showCStick: Boolean = true,
            showZlZr: Boolean = false,
            hingeOffsetPct: Int = 0,
            shoulderOffsetPct: Int = 0,
            hideVirtualControls: Boolean = false
        ): Fold3DSGeometry {
            val w = viewWidth.coerceAtLeast(1).toFloat()
            val h = viewHeight.coerceAtLeast(1).toFloat()
            val aspect = w / h
            return if (aspect < 0.68f) {
                computeCompactCoverLayout(
                    w = w,
                    h = h,
                    density = density,
                    foldBounds = foldBounds,
                    isHorizontalFold = isHorizontalFold,
                    isFoldSeparating = isFoldSeparating,
                    cutoutTop = cutoutTop.toFloat(),
                    cutoutBottom = cutoutBottom.toFloat(),
                    shoulderScale = shoulderScale,
                    controlsScale = controlsScale,
                    showCStick = showCStick,
                    showZlZr = showZlZr,
                    hingeOffsetPct = hingeOffsetPct,
                    shoulderOffsetPct = shoulderOffsetPct,
                    hideVirtualControls = hideVirtualControls
                )
            } else {
                computeFoldUnfoldedLayout(
                    w = w,
                    h = h,
                    density = density,
                    foldBounds = foldBounds,
                    isHorizontalFold = isHorizontalFold,
                    isHalfOpened = isHalfOpened,
                    isFoldSeparating = isFoldSeparating,
                    cutoutTop = cutoutTop.toFloat(),
                    cutoutBottom = cutoutBottom.toFloat(),
                    cutoutLeft = cutoutLeft.toFloat(),
                    cutoutRight = cutoutRight.toFloat(),
                    shoulderScale = shoulderScale,
                    controlsScale = controlsScale,
                    showCStick = showCStick,
                    showZlZr = showZlZr,
                    hingeOffsetPct = hingeOffsetPct,
                    shoulderOffsetPct = shoulderOffsetPct,
                    hideVirtualControls = hideVirtualControls
                )
            }
        }

        /**
         * Primary book-style unfolded layout (Galaxy Z Fold7 Portrait 1968x2184, Landscape
         * Clamshell / Flex Mode 2184x1968, and other square/wide foldables).
         * Respects DisplayCutout safe areas, full physical hinge separation, user offset tweaks,
         * and Pure Dual-Screen Mode when an external Bluetooth/USB gamepad is active.
         */
        private fun computeFoldUnfoldedLayout(
            w: Float,
            h: Float,
            density: Float,
            foldBounds: Rect?,
            isHorizontalFold: Boolean,
            isHalfOpened: Boolean,
            isFoldSeparating: Boolean,
            cutoutTop: Float,
            cutoutBottom: Float,
            cutoutLeft: Float,
            cutoutRight: Float,
            shoulderScale: Float,
            controlsScale: Float,
            showCStick: Boolean,
            showZlZr: Boolean,
            hingeOffsetPct: Int,
            shoulderOffsetPct: Int,
            hideVirtualControls: Boolean
        ): Fold3DSGeometry {
            val dp = density.coerceAtLeast(1f)
            val safeSideInset = max(cutoutLeft, cutoutRight)
            val baseHingeHeight = (h * 0.024f).coerceIn(14f * dp, 24f * dp)

            val hasValidHorizFold = isHorizontalFold && foldBounds != null &&
                foldBounds.centerY().toFloat() in (h * 0.34f)..(h * 0.64f)

            val userHingeShift = (hingeOffsetPct / 100f) * h
            val defaultHingeY = when {
                hasValidHorizFold -> foldBounds!!.centerY().toFloat()
                hideVirtualControls -> h * 0.515f
                else -> h * 0.494f
            }
            val hingeCenterY = (defaultHingeY + userHingeShift).coerceIn(h * 0.36f, h * 0.62f)

            val hingeRect = if (hasValidHorizFold && isFoldSeparating &&
                foldBounds!!.height().toFloat() > baseHingeHeight
            ) {
                RectF(
                    0f,
                    (foldBounds.top + userHingeShift).coerceIn(h * 0.32f, h * 0.60f),
                    w,
                    (foldBounds.bottom + userHingeShift).coerceIn(h * 0.38f, h * 0.66f)
                )
            } else {
                RectF(
                    0f,
                    hingeCenterY - baseHingeHeight * 0.5f,
                    w,
                    hingeCenterY + baseHingeHeight * 0.5f
                )
            }

            // --- TOP SHELL HALF ---
            val topBezelPad = (min(w, h) * 0.012f).coerceIn(6f * dp, 14f * dp)
            val topOuterTop = max(max(h * 0.036f, 16f * dp), cutoutTop + 8f * dp)
            val topOuterBottom = hingeRect.top - max(h * (if (isHalfOpened) 0.026f else 0.020f), 10f * dp)
            val availTopH = (topOuterBottom - topOuterTop).coerceAtLeast(120f)
            val minSideBezel = if (hideVirtualControls) {
                max(max(w * 0.040f, 18f * dp), safeSideInset + 8f * dp)
            } else {
                max(max(w * 0.088f, 36f * dp), safeSideInset + 10f * dp)
            }
            val availTopW = (w - minSideBezel * 2f).coerceAtLeast(160f)

            var topW = availTopW
            var topH = topW / TOP_ASPECT
            if (topH > availTopH) {
                topH = availTopH
                topW = topH * TOP_ASPECT
            }
            val topLeft = (w - topW) * 0.5f
            val topTop = topOuterTop + (availTopH - topH) * 0.5f
            val topScreenRect = RectF(topLeft, topTop, topLeft + topW, topTop + topH)
            val topBezelRect = RectF(
                topScreenRect.left - topBezelPad,
                topScreenRect.top - topBezelPad,
                topScreenRect.right + topBezelPad,
                topScreenRect.bottom + topBezelPad
            )

            // Front camera lens centered above top bezel (shifted safely away from cutout)
            val cameraRadius = (topBezelRect.top * 0.16f).coerceIn(3.5f * dp, 6.5f * dp)
            val cameraCenter = PointF(w * 0.5f, (topBezelRect.top * 0.52f).coerceAtLeast(cutoutTop + 6f * dp))

            // Stereo speaker micro-dot grilles centered in left/right top bezels
            val leftBezelMidX = topBezelRect.left * 0.5f
            val rightBezelMidX = topBezelRect.right + (w - topBezelRect.right) * 0.5f
            val speakerY = topScreenRect.centerY()
            val leftSpeakerCenter = PointF(leftBezelMidX, speakerY)
            val rightSpeakerCenter = PointF(rightBezelMidX, speakerY)
            val speakerDotSpacing = (min(topBezelRect.left, w - topBezelRect.right) * 0.14f)
                .coerceIn(3.5f * dp, 8.5f * dp)

            // Decorative New 3DS 3D depth slider on right bezel below speaker
            val sliderW = (6f * dp).coerceAtMost((w - topBezelRect.right) * 0.25f)
            val sliderH = (topScreenRect.height() * 0.20f).coerceIn(28f * dp, 64f * dp)
            val sliderTop = (speakerY + topScreenRect.height() * 0.17f)
                .coerceAtMost(topScreenRect.bottom - sliderH)
            val slider3dRect = RectF(
                rightBezelMidX - sliderW * 0.5f,
                sliderTop,
                rightBezelMidX + sliderW * 0.5f,
                sliderTop + sliderH
            )

            // Minimal non-skeuomorphic L / R shoulder pads mounted right on the HINGE edges
            val shoulderEdgeMargin = max(7f * dp, safeSideInset + 4f * dp)
            val lBaseW = (w * 0.145f).coerceIn(58f * dp, 122f * dp) * shoulderScale
            val lBaseH = (h * 0.068f).coerceIn(38f * dp, 72f * dp) * shoulderScale
            val shoulderShift = (shoulderOffsetPct / 100f) * h
            val lTop = (hingeRect.centerY() - lBaseH * 0.5f + shoulderShift)
                .coerceIn(topOuterTop, h - lBaseH - 64f * dp)
            val lRect = RectF(
                shoulderEdgeMargin,
                lTop,
                shoulderEdgeMargin + lBaseW,
                lTop + lBaseH
            )
            val rRect = RectF(
                w - shoulderEdgeMargin - lBaseW,
                lTop,
                w - shoulderEdgeMargin,
                lTop + lBaseH
            )

            val zlRect: RectF?
            val zrRect: RectF?
            if (showZlZr && !hideVirtualControls) {
                val zW = min(
                    lBaseW * 0.78f,
                    (topBezelRect.left - shoulderEdgeMargin * 1.5f).coerceAtLeast(36f * dp)
                )
                val zH = lBaseH * 0.68f
                val zBottom = (lRect.top - 8f * dp).coerceAtLeast(zH + 8f * dp)
                val zTop = zBottom - zH
                zlRect = RectF(shoulderEdgeMargin, zTop, shoulderEdgeMargin + zW, zBottom)
                zrRect = RectF(w - shoulderEdgeMargin - zW, zTop, w - shoulderEdgeMargin, zBottom)
            } else {
                zlRect = null
                zrRect = null
            }

            // Hinge status LEDs (Power emerald + Wi-Fi cyan) on the right side of the hinge barrel
            val ledRadius = (hingeRect.height() * 0.16f).coerceIn(2.2f * dp, 4.0f * dp)
            val powerLedCenter = PointF(w - max(w * 0.055f, safeSideInset + 16f * dp), hingeRect.centerY())
            val wifiLedCenter = PointF(powerLedCenter.x - max(w * 0.032f, 14f * dp), hingeRect.centerY())

            // --- BOTTOM SHELL HALF ---
            val chinHeight = max((h * 0.064f).coerceIn(34f * dp, 58f * dp), cutoutBottom + 32f * dp)
            val deckTop = hingeRect.bottom + max(h * (if (isHalfOpened) 0.022f else 0.014f), 6f * dp)
            val deckBottom = h - chinHeight
            val deckHeight = (deckBottom - deckTop).coerceAtLeast(140f)

            val botBezelPad = (min(w, h) * 0.011f).coerceIn(5f * dp, 12f * dp)

            // Continuous aspect interpolation for wide vs portrait foldables, or slim trim in Gamepad Mode
            val aspect = w / h
            val sideDeckWidth = if (hideVirtualControls) {
                max(max(w * 0.050f, 20f * dp), safeSideInset + 8f * dp)
            } else {
                val t = ((aspect - 0.85f) / 0.45f).coerceIn(0f, 1f)
                val sideDeckFraction = 0.244f + t * 0.044f
                max(w * sideDeckFraction, 106f * dp) + safeSideInset * 0.4f
            }

            val availBotW = (w - sideDeckWidth * 2f - botBezelPad * 2f).coerceAtLeast(140f)
            val availBotH = (deckHeight - botBezelPad * 2f - 8f * dp).coerceAtLeast(100f)

            var botW = availBotW
            var botH = botW / BOTTOM_ASPECT
            if (botH > availBotH) {
                botH = availBotH
                botW = botH * BOTTOM_ASPECT
            }
            val botLeft = (w - botW) * 0.5f
            val botTop = deckTop + (deckHeight - botH) * (if (hideVirtualControls) 0.50f else 0.44f)
            val bottomScreenRect = RectF(botLeft, botTop, botLeft + botW, botTop + botH)
            val bottomBezelRect = RectF(
                bottomScreenRect.left - botBezelPad,
                bottomScreenRect.top - botBezelPad,
                bottomScreenRect.right + botBezelPad,
                bottomScreenRect.bottom + botBezelPad
            )

            // Side deck controls (computed cleanly even if hidden, skipped in draw/touch when hidden)
            val leftDeckW = bottomBezelRect.left.coerceAtLeast(1f)
            val rightDeckStart = bottomBezelRect.right
            val rightDeckW = (w - rightDeckStart).coerceAtLeast(1f)
            val leftCenterX = (safeSideInset * 0.5f) + (leftDeckW - safeSideInset * 0.5f) * 0.5f
            val rightCenterX = rightDeckStart + (rightDeckW - safeSideInset * 0.5f) * 0.5f

            val padUnit = min(leftDeckW, deckHeight * 0.52f) * controlsScale
            val circlePadWellRadius = (padUnit * 0.305f).coerceIn(24f * dp, max(24f * dp, leftDeckW * 0.39f))
            val circlePadCapRadius = circlePadWellRadius * 0.72f
            val circlePadCenter = PointF(leftCenterX, deckTop + deckHeight * 0.275f)

            val dpadSpan = (padUnit * 0.56f).coerceIn(48f * dp, max(48f * dp, leftDeckW * 0.72f))
            val dpadArmThickness = dpadSpan * 0.32f
            val minDpadCenterY = circlePadCenter.y + circlePadWellRadius + dpadSpan * 0.5f + 12f * dp
            val dpadCenterY = (deckTop + deckHeight * 0.725f)
                .coerceAtLeast(minDpadCenterY)
                .coerceAtMost(deckBottom - dpadSpan * 0.5f - 6f * dp)
            val dpadCenter = PointF(leftCenterX, dpadCenterY)

            val cStickRadius = (padUnit * 0.105f).coerceIn(10f * dp, 20f * dp)
            val cStickCenter = if (showCStick && !hideVirtualControls) {
                PointF(rightDeckStart + rightDeckW * 0.22f, deckTop + deckHeight * 0.135f)
            } else {
                null
            }

            val abxyOrbit = (padUnit * 0.275f).coerceIn(24f * dp, max(24f * dp, rightDeckW * 0.31f))
            val faceButtonRadius = (abxyOrbit * 0.44f).coerceIn(12f * dp, max(12f * dp, rightDeckW * 0.145f))
            val abxyCenterY = deckTop + deckHeight * (if (showCStick) 0.445f else 0.40f)
            val buttonACenter = PointF(rightCenterX + abxyOrbit, abxyCenterY)
            val buttonYCenter = PointF(rightCenterX - abxyOrbit, abxyCenterY)
            val buttonXCenter = PointF(rightCenterX, abxyCenterY - abxyOrbit)
            val buttonBCenter = PointF(rightCenterX, abxyCenterY + abxyOrbit)

            val pillW = (rightDeckW * 0.44f).coerceIn(40f * dp, 84f * dp)
            val pillH = (pillW * 0.29f).coerceIn(13f * dp, 23f * dp)
            val startTop = (buttonBCenter.y + faceButtonRadius + 18f * dp)
                .coerceAtMost(deckBottom - pillH * 2f - 26f * dp)
            val startRect = RectF(
                rightCenterX - pillW * 0.5f,
                startTop,
                rightCenterX + pillW * 0.5f,
                startTop + pillH
            )
            val selectTop = (startRect.bottom + 15f * dp)
                .coerceAtMost(deckBottom - pillH - 6f * dp)
            val selectRect = RectF(
                rightCenterX - pillW * 0.5f,
                selectTop,
                rightCenterX + pillW * 0.5f,
                selectTop + pillH
            )

            // --- BOTTOM CHIN: Authentic single centered wide HOME pill ---
            val homeW = (bottomScreenRect.width() * 0.30f).coerceIn(76f * dp, 140f * dp)
            val homeH = (chinHeight * 0.48f).coerceIn(20f * dp, 32f * dp)
            val homeCenterY = deckBottom + (chinHeight - cutoutBottom * 0.4f) * 0.48f
            val homeRect = RectF(
                w * 0.5f - homeW * 0.5f,
                homeCenterY - homeH * 0.5f,
                w * 0.5f + homeW * 0.5f,
                homeCenterY + homeH * 0.5f
            )

            return Fold3DSGeometry(
                viewWidth = viewWidthSafe(w),
                viewHeight = viewHeightSafe(h),
                density = dp,
                isCompactLayout = false,
                hideVirtualControls = hideVirtualControls,
                topScreenRect = topScreenRect,
                topBezelRect = topBezelRect,
                bottomScreenRect = bottomScreenRect,
                bottomBezelRect = bottomBezelRect,
                hingeRect = hingeRect,
                cameraCenter = cameraCenter,
                cameraRadius = cameraRadius,
                leftSpeakerCenter = leftSpeakerCenter,
                rightSpeakerCenter = rightSpeakerCenter,
                speakerDotSpacing = speakerDotSpacing,
                slider3dRect = slider3dRect,
                powerLedCenter = powerLedCenter,
                wifiLedCenter = wifiLedCenter,
                ledRadius = ledRadius,
                lRect = lRect,
                rRect = rRect,
                zlRect = zlRect,
                zrRect = zrRect,
                circlePadCenter = circlePadCenter,
                circlePadWellRadius = circlePadWellRadius,
                circlePadCapRadius = circlePadCapRadius,
                dpadCenter = dpadCenter,
                dpadSpan = dpadSpan,
                dpadArmThickness = dpadArmThickness,
                cStickCenter = cStickCenter,
                cStickRadius = cStickRadius,
                buttonACenter = buttonACenter,
                buttonBCenter = buttonBCenter,
                buttonXCenter = buttonXCenter,
                buttonYCenter = buttonYCenter,
                faceButtonRadius = faceButtonRadius,
                startRect = startRect,
                selectRect = selectRect,
                homeRect = homeRect
            )
        }

        /**
         * Vertical layout for narrow cover screens (Z Fold7 folded) AND vertical Flip clamshell
         * foldables (Galaxy Z Flip, Razr, Mix Flip — auto-aligns 3DS hinge to horizontal fold!).
         */
        private fun computeCompactCoverLayout(
            w: Float,
            h: Float,
            density: Float,
            foldBounds: Rect?,
            isHorizontalFold: Boolean,
            isFoldSeparating: Boolean,
            cutoutTop: Float,
            cutoutBottom: Float,
            shoulderScale: Float,
            controlsScale: Float,
            showCStick: Boolean,
            showZlZr: Boolean,
            hingeOffsetPct: Int,
            shoulderOffsetPct: Int,
            hideVirtualControls: Boolean
        ): Fold3DSGeometry {
            val dp = density.coerceAtLeast(1f)
            val bezelPad = 6f * dp
            val topMargin = max(max(h * 0.042f, 24f * dp), cutoutTop + 10f * dp)
            val chinHeight = max(44f * dp, cutoutBottom + 36f * dp)
            val hingeHeight = (h * 0.017f).coerceIn(11f * dp, 18f * dp)
            val userHingeShift = (hingeOffsetPct / 100f) * h

            // Detect vertical Flip clamshell foldables (horizontal crease right near middle of tall screen)
            val isFlipClamshell = isHorizontalFold && foldBounds != null &&
                foldBounds.centerY().toFloat() in (h * 0.38f)..(h * 0.62f)

            val topScreenRect: RectF
            val topBezelRect: RectF
            val hingeRect: RectF
            val bottomScreenRect: RectF
            val bottomBezelRect: RectF

            if (isFlipClamshell) {
                val foldY = (foldBounds!!.centerY().toFloat() + userHingeShift)
                    .coerceIn(h * 0.36f, h * 0.62f)
                hingeRect = if (isFoldSeparating && foldBounds.height().toFloat() > hingeHeight) {
                    RectF(0f, foldBounds.top + userHingeShift, w, foldBounds.bottom + userHingeShift)
                } else {
                    RectF(0f, foldY - hingeHeight * 0.5f, w, foldY + hingeHeight * 0.5f)
                }

                // Upper flip half holds 5:3 Top Screen centered cleanly
                val availTopH = (hingeRect.top - topMargin - bezelPad * 2f - 8f * dp).coerceAtLeast(100f)
                val availTopW = (w - 20f * dp).coerceAtLeast(150f)
                var topW = availTopW
                var topH = topW / TOP_ASPECT
                if (topH > availTopH) {
                    topH = availTopH
                    topW = topH * TOP_ASPECT
                }
                val topLeft = (w - topW) * 0.5f
                val topTop = topMargin + (availTopH - topH) * 0.5f
                topScreenRect = RectF(topLeft, topTop, topLeft + topW, topTop + topH)
                topBezelRect = RectF(
                    topScreenRect.left - bezelPad,
                    topScreenRect.top - bezelPad,
                    topScreenRect.right + bezelPad,
                    topScreenRect.bottom + bezelPad
                )

                // Lower flip half holds 4:3 Bottom Screen + (optional) tactile controls deck
                val lowerH = (h - chinHeight - hingeRect.bottom - 12f * dp).coerceAtLeast(140f)
                val botMaxH = if (hideVirtualControls) lowerH - bezelPad * 2f else lowerH * 0.48f
                var botW = w * (if (hideVirtualControls) 0.90f else 0.72f)
                var botH = botW / BOTTOM_ASPECT
                if (botH > botMaxH) {
                    botH = botMaxH
                    botW = botH * BOTTOM_ASPECT
                }
                val botLeft = (w - botW) * 0.5f
                val botTop = if (hideVirtualControls) {
                    hingeRect.bottom + 8f * dp + (lowerH - botH) * 0.5f
                } else {
                    hingeRect.bottom + 10f * dp
                }
                bottomScreenRect = RectF(botLeft, botTop, botLeft + botW, botTop + botH)
                bottomBezelRect = RectF(
                    bottomScreenRect.left - bezelPad,
                    bottomScreenRect.top - bezelPad,
                    bottomScreenRect.right + bezelPad,
                    bottomScreenRect.bottom + bezelPad
                )
            } else {
                val topMaxH = if (hideVirtualControls) h * 0.39f else h * 0.255f
                val topW = (w - 22f * dp).coerceAtLeast(160f)
                val topH = min(topW / TOP_ASPECT, topMaxH)
                val actualTopW = topH * TOP_ASPECT
                val topLeft = (w - actualTopW) * 0.5f
                topScreenRect = RectF(topLeft, topMargin, topLeft + actualTopW, topMargin + topH)
                topBezelRect = RectF(
                    topScreenRect.left - bezelPad,
                    topScreenRect.top - bezelPad,
                    topScreenRect.right + bezelPad,
                    topScreenRect.bottom + bezelPad
                )

                val hingeTop = (topBezelRect.bottom + 8f * dp + userHingeShift)
                    .coerceIn(topBezelRect.bottom + 4f * dp, h * 0.58f)
                hingeRect = RectF(0f, hingeTop, w, hingeTop + hingeHeight)

                val botMaxH = if (hideVirtualControls) {
                    (h - chinHeight - hingeRect.bottom - 24f * dp).coerceAtLeast(120f)
                } else {
                    h * 0.245f
                }
                var botW = w * (if (hideVirtualControls) 0.90f else 0.72f)
                var botH = botW / BOTTOM_ASPECT
                if (botH > botMaxH) {
                    botH = botMaxH
                    botW = botH * BOTTOM_ASPECT
                }
                val botLeft = (w - botW) * 0.5f
                val botTop = hingeRect.bottom + 10f * dp
                bottomScreenRect = RectF(botLeft, botTop, botLeft + botW, botTop + botH)
                bottomBezelRect = RectF(
                    bottomScreenRect.left - bezelPad,
                    bottomScreenRect.top - bezelPad,
                    bottomScreenRect.right + bezelPad,
                    bottomScreenRect.bottom + bezelPad
                )
            }

            // Minimal hinge-level L / R pads on cover / flip screen
            val edgeMargin = 6f * dp
            val lW = (w * 0.21f * shoulderScale).coerceIn(48f * dp, 96f * dp)
            val lH = (34f * dp * shoulderScale).coerceIn(28f * dp, 52f * dp)
            val shoulderShift = (shoulderOffsetPct / 100f) * h
            val lTop = (hingeRect.centerY() - lH * 0.5f + shoulderShift)
                .coerceIn(topMargin, h - chinHeight - lH)
            val lRect = RectF(edgeMargin, lTop, edgeMargin + lW, lTop + lH)
            val rRect = RectF(w - edgeMargin - lW, lTop, w - edgeMargin, lTop + lH)
            val zlRect = if (showZlZr && !hideVirtualControls) {
                val zH = lH * 0.78f
                val zTop = (lRect.top - 6f * dp - zH).coerceAtLeast(edgeMargin)
                RectF(edgeMargin, zTop, edgeMargin + lW * 0.72f, zTop + zH)
            } else {
                null
            }
            val zrRect = if (showZlZr && !hideVirtualControls) {
                val zH = lH * 0.78f
                val zTop = (rRect.top - 6f * dp - zH).coerceAtLeast(edgeMargin)
                RectF(w - edgeMargin - lW * 0.72f, zTop, w - edgeMargin, zTop + zH)
            } else {
                null
            }

            // Full-width physical controls deck underneath the bottom screen
            val controlsTop = bottomBezelRect.bottom + 10f * dp
            val controlsBottom = h - chinHeight
            val controlsH = (controlsBottom - controlsTop).coerceAtLeast(120f)
            val unit = min(w * 0.45f, controlsH * 0.56f) * controlsScale

            val leftX = w * 0.24f
            val rightX = w * 0.76f

            val circlePadWellRadius = (unit * 0.28f).coerceIn(24f * dp, w * 0.16f)
            val circlePadCapRadius = circlePadWellRadius * 0.72f
            val circlePadCenter = PointF(leftX, controlsTop + controlsH * 0.28f)

            val dpadSpan = (unit * 0.54f).coerceIn(48f * dp, w * 0.30f)
            val dpadArmThickness = dpadSpan * 0.32f
            val dpadCenter = PointF(
                leftX,
                (controlsTop + controlsH * 0.74f).coerceAtLeast(
                    circlePadCenter.y + circlePadWellRadius + dpadSpan * 0.5f + 8f * dp
                )
            )

            val cStickRadius = (unit * 0.095f).coerceIn(9f * dp, 16f * dp)
            val cStickCenter = if (showCStick && !hideVirtualControls) {
                PointF(w * 0.56f, controlsTop + controlsH * 0.16f)
            } else {
                null
            }

            val abxyOrbit = (unit * 0.27f).coerceIn(24f * dp, w * 0.145f)
            val faceButtonRadius = (abxyOrbit * 0.44f).coerceIn(11f * dp, w * 0.072f)
            val abxyCenterY = controlsTop + controlsH * 0.46f
            val buttonACenter = PointF(rightX + abxyOrbit, abxyCenterY)
            val buttonYCenter = PointF(rightX - abxyOrbit, abxyCenterY)
            val buttonXCenter = PointF(rightX, abxyCenterY - abxyOrbit)
            val buttonBCenter = PointF(rightX, abxyCenterY + abxyOrbit)

            val chinCenterY = controlsBottom + (chinHeight - cutoutBottom * 0.4f) * 0.46f
            val homeW = (w * 0.26f).coerceIn(66f * dp, 112f * dp)
            val homeH = 24f * dp
            val homeRect = RectF(
                w * 0.5f - homeW * 0.5f,
                chinCenterY - homeH * 0.5f,
                w * 0.5f + homeW * 0.5f,
                chinCenterY + homeH * 0.5f
            )

            val pillW = (w * 0.20f).coerceIn(48f * dp, 74f * dp)
            val pillH = 18f * dp
            val selectRect = RectF(
                homeRect.left - 12f * dp - pillW,
                chinCenterY - pillH * 0.5f,
                homeRect.left - 12f * dp,
                chinCenterY + pillH * 0.5f
            )
            val startRect = RectF(
                homeRect.right + 12f * dp,
                chinCenterY - pillH * 0.5f,
                homeRect.right + 12f * dp + pillW,
                chinCenterY + pillH * 0.5f
            )

            val cameraRadius = 3.5f * dp
            val cameraCenter = PointF(w * 0.5f, (topBezelRect.top * 0.55f).coerceAtLeast(cutoutTop + 6f * dp))
            val ledRadius = 2.4f * dp
            val powerLedCenter = PointF(w - 16f * dp, hingeRect.centerY())
            val wifiLedCenter = PointF(w - 28f * dp, hingeRect.centerY())

            return Fold3DSGeometry(
                viewWidth = viewWidthSafe(w),
                viewHeight = viewHeightSafe(h),
                density = dp,
                isCompactLayout = true,
                hideVirtualControls = hideVirtualControls,
                topScreenRect = topScreenRect,
                topBezelRect = topBezelRect,
                bottomScreenRect = bottomScreenRect,
                bottomBezelRect = bottomBezelRect,
                hingeRect = hingeRect,
                cameraCenter = cameraCenter,
                cameraRadius = cameraRadius,
                leftSpeakerCenter = PointF(-100f, -100f),
                rightSpeakerCenter = PointF(-100f, -100f),
                speakerDotSpacing = 0f,
                slider3dRect = RectF(),
                powerLedCenter = powerLedCenter,
                wifiLedCenter = wifiLedCenter,
                ledRadius = ledRadius,
                lRect = lRect,
                rRect = rRect,
                zlRect = zlRect,
                zrRect = zrRect,
                circlePadCenter = circlePadCenter,
                circlePadWellRadius = circlePadWellRadius,
                circlePadCapRadius = circlePadCapRadius,
                dpadCenter = dpadCenter,
                dpadSpan = dpadSpan,
                dpadArmThickness = dpadArmThickness,
                cStickCenter = cStickCenter,
                cStickRadius = cStickRadius,
                buttonACenter = buttonACenter,
                buttonBCenter = buttonBCenter,
                buttonXCenter = buttonXCenter,
                buttonYCenter = buttonYCenter,
                faceButtonRadius = faceButtonRadius,
                startRect = startRect,
                selectRect = selectRect,
                homeRect = homeRect
            )
        }

        private fun viewWidthSafe(w: Float): Int = w.roundToInt().coerceAtLeast(1)
        private fun viewHeightSafe(h: Float): Int = h.roundToInt().coerceAtLeast(1)
    }
}
