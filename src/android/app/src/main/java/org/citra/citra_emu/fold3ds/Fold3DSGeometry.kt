// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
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
 * Designed first for the Samsung Galaxy Z Fold7 inner display in Portrait Unfolded
 * (1968 x 2184, vertical crease) and Landscape Clamshell / Flex Mode (2184 x 1968,
 * horizontal crease via Jetpack WindowManager), with a clean compact stacked layout
 * fallback when closed on the narrow cover screen.
 */
data class Fold3DSGeometry(
    val viewWidth: Int,
    val viewHeight: Int,
    val density: Float,
    val isCompactLayout: Boolean,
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
    val homeRect: RectF,
    val dockMenuRect: RectF,
    val dockGamesRect: RectF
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
            shoulderScale: Float = 1.0f,
            controlsScale: Float = 1.0f,
            showCStick: Boolean = true,
            showZlZr: Boolean = false
        ): Fold3DSGeometry {
            val w = viewWidth.coerceAtLeast(1).toFloat()
            val h = viewHeight.coerceAtLeast(1).toFloat()
            val aspect = w / h
            return if (aspect < 0.68f) {
                computeCompactCoverLayout(
                    w = w,
                    h = h,
                    density = density,
                    shoulderScale = shoulderScale,
                    controlsScale = controlsScale,
                    showCStick = showCStick,
                    showZlZr = showZlZr
                )
            } else {
                computeFoldUnfoldedLayout(
                    w = w,
                    h = h,
                    density = density,
                    foldBounds = foldBounds,
                    isHorizontalFold = isHorizontalFold,
                    shoulderScale = shoulderScale,
                    controlsScale = controlsScale,
                    showCStick = showCStick,
                    showZlZr = showZlZr
                )
            }
        }

        /**
         * Primary Z Fold7 unfolded layout (both Portrait 1968x2184 and Landscape 2184x1968).
         * Top half holds the 5:3 screen + speaker grilles + minimal upper-corner L/R zones.
         * Bottom half holds the centered 4:3 touch screen flanked by full-sized physical
         * Circle Pad + D-Pad (left deck) and C-Stick + A/B/X/Y + START/SELECT (right deck),
         * with the wide HOME capsule centered on the bottom chin.
         */
        private fun computeFoldUnfoldedLayout(
            w: Float,
            h: Float,
            density: Float,
            foldBounds: Rect?,
            isHorizontalFold: Boolean,
            shoulderScale: Float,
            controlsScale: Float,
            showCStick: Boolean,
            showZlZr: Boolean
        ): Fold3DSGeometry {
            val dp = density.coerceAtLeast(1f)
            val hingeHeight = (h * 0.024f).coerceIn(14f * dp, 24f * dp)

            val hingeCenterY = if (isHorizontalFold && foldBounds != null &&
                foldBounds.centerY().toFloat() in (h * 0.36f)..(h * 0.60f)
            ) {
                foldBounds.centerY().toFloat()
            } else {
                h * 0.494f
            }
            val hingeRect = RectF(
                0f,
                hingeCenterY - hingeHeight * 0.5f,
                w,
                hingeCenterY + hingeHeight * 0.5f
            )

            // --- TOP SHELL HALF ---
            val topBezelPad = (min(w, h) * 0.012f).coerceIn(6f * dp, 14f * dp)
            val topOuterTop = (h * 0.036f).coerceAtLeast(16f * dp)
            val topOuterBottom = hingeRect.top - (h * 0.022f).coerceAtLeast(10f * dp)
            val availTopH = (topOuterBottom - topOuterTop).coerceAtLeast(120f)
            val minSideBezel = (w * 0.088f).coerceAtLeast(36f * dp)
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

            // Front camera lens centered above top bezel
            val cameraRadius = (topBezelRect.top * 0.16f).coerceIn(3.5f * dp, 6.5f * dp)
            val cameraCenter = PointF(w * 0.5f, topBezelRect.top * 0.52f)

            // Stereo speaker micro-dot grilles centered in left/right top bezels
            val leftBezelMidX = topBezelRect.left * 0.5f
            val rightBezelMidX = topBezelRect.right + (w - topBezelRect.right) * 0.5f
            val speakerY = topScreenRect.centerY()
            val leftSpeakerCenter = PointF(leftBezelMidX, speakerY)
            val rightSpeakerCenter = PointF(rightBezelMidX, speakerY)
            val speakerDotSpacing = (min(topBezelRect.left, w - topBezelRect.right) * 0.14f)
                .coerceIn(4f * dp, 8.5f * dp)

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
            // so index fingers rest naturally on them when holding Z Fold7 unfolded.
            val shoulderEdgeMargin = 7f * dp
            val lBaseW = (w * 0.145f).coerceIn(58f * dp, 122f * dp) * shoulderScale
            val lBaseH = (h * 0.068f).coerceIn(38f * dp, 72f * dp) * shoulderScale
            val lTop = hingeRect.centerY() - lBaseH * 0.5f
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

            // Optional minimal ZL / ZR pills tucked cleanly just above L / R along the side bezels
            val zlRect: RectF?
            val zrRect: RectF?
            if (showZlZr) {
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
            val ledRadius = (hingeHeight * 0.16f).coerceIn(2.2f * dp, 4.0f * dp)
            val powerLedCenter = PointF(w - (w * 0.055f), hingeRect.centerY())
            val wifiLedCenter = PointF(w - (w * 0.088f), hingeRect.centerY())

            // --- BOTTOM SHELL HALF ---
            val chinHeight = (h * 0.068f).coerceIn(36f * dp, 62f * dp)
            val deckTop = hingeRect.bottom + (h * 0.014f).coerceAtLeast(6f * dp)
            val deckBottom = h - chinHeight
            val deckHeight = (deckBottom - deckTop).coerceAtLeast(160f)

            // Reserve balanced left & right thumb decks (~24.5% each on Z Fold7 Portrait,
            // up to ~28% each on Landscape Clamshell) so Circle Pad, D-Pad, and ABXY feel full-sized.
            val sideDeckFraction = if (w > h) 0.275f else 0.248f
            val sideDeckWidth = (w * sideDeckFraction).coerceAtLeast(108f * dp)
            val botBezelPad = (min(w, h) * 0.011f).coerceIn(5f * dp, 12f * dp)

            val availBotW = (w - sideDeckWidth * 2f - botBezelPad * 2f).coerceAtLeast(140f)
            val availBotH = (deckHeight - botBezelPad * 2f - 10f * dp).coerceAtLeast(105f)

            var botW = availBotW
            var botH = botW / BOTTOM_ASPECT
            if (botH > availBotH) {
                botH = availBotH
                botW = botH * BOTTOM_ASPECT
            }
            val botLeft = (w - botW) * 0.5f
            val botTop = deckTop + (deckHeight - botH) * 0.44f
            val bottomScreenRect = RectF(botLeft, botTop, botLeft + botW, botTop + botH)
            val bottomBezelRect = RectF(
                bottomScreenRect.left - botBezelPad,
                bottomScreenRect.top - botBezelPad,
                bottomScreenRect.right + botBezelPad,
                bottomScreenRect.bottom + botBezelPad
            )

            // Actual side deck bounds flanking bottomBezelRect
            val leftDeckW = bottomBezelRect.left
            val rightDeckStart = bottomBezelRect.right
            val rightDeckW = w - rightDeckStart
            val leftCenterX = leftDeckW * 0.5f
            val rightCenterX = rightDeckStart + rightDeckW * 0.5f

            // --- LEFT DECK: Circle Pad (upper) + D-Pad (lower) ---
            val padUnit = min(leftDeckW, deckHeight * 0.52f) * controlsScale
            val circlePadWellRadius = (padUnit * 0.305f).coerceIn(28f * dp, leftDeckW * 0.39f)
            val circlePadCapRadius = circlePadWellRadius * 0.72f
            val circlePadCenter = PointF(
                leftCenterX,
                deckTop + deckHeight * 0.275f
            )

            val dpadSpan = (padUnit * 0.56f).coerceIn(56f * dp, leftDeckW * 0.72f)
            val dpadArmThickness = dpadSpan * 0.32f
            val minDpadCenterY = circlePadCenter.y + circlePadWellRadius + dpadSpan * 0.5f + 12f * dp
            val dpadCenterY = (deckTop + deckHeight * 0.725f)
                .coerceAtLeast(minDpadCenterY)
                .coerceAtMost(deckBottom - dpadSpan * 0.5f - 6f * dp)
            val dpadCenter = PointF(leftCenterX, dpadCenterY)

            // --- RIGHT DECK: Optional C-Stick + ABXY Diamond + START/SELECT ---
            val cStickRadius = (padUnit * 0.105f).coerceIn(10f * dp, 20f * dp)
            val cStickCenter = if (showCStick) {
                PointF(
                    rightDeckStart + rightDeckW * 0.22f,
                    deckTop + deckHeight * 0.135f
                )
            } else {
                null
            }

            val abxyOrbit = (padUnit * 0.275f).coerceIn(28f * dp, rightDeckW * 0.31f)
            val faceButtonRadius = (abxyOrbit * 0.44f).coerceIn(13f * dp, rightDeckW * 0.145f)
            val abxyCenterY = deckTop + deckHeight * (if (showCStick) 0.445f else 0.40f)
            val buttonACenter = PointF(rightCenterX + abxyOrbit, abxyCenterY)
            val buttonYCenter = PointF(rightCenterX - abxyOrbit, abxyCenterY)
            val buttonXCenter = PointF(rightCenterX, abxyCenterY - abxyOrbit)
            val buttonBCenter = PointF(rightCenterX, abxyCenterY + abxyOrbit)

            // START & SELECT stacked on right deck beneath ABXY (classic New 3DS layout)
            val pillW = (rightDeckW * 0.44f).coerceIn(42f * dp, 84f * dp)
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

            // --- BOTTOM CHIN: Centered HOME pill flanked by integrated MENU & GAMES pills ---
            val homeW = (bottomScreenRect.width() * 0.29f).coerceIn(72f * dp, 134f * dp)
            val homeH = (chinHeight * 0.48f).coerceIn(20f * dp, 32f * dp)
            val homeCenterY = deckBottom + chinHeight * 0.48f
            val homeRect = RectF(
                w * 0.5f - homeW * 0.5f,
                homeCenterY - homeH * 0.5f,
                w * 0.5f + homeW * 0.5f,
                homeCenterY + homeH * 0.5f
            )

            val dockGap = 14f * dp
            val dockW = (homeW * 0.88f).coerceIn(64f * dp, 116f * dp)
            val dockMenuRect = RectF(
                (homeRect.left - dockGap - dockW).coerceAtLeast(10f * dp),
                homeRect.top,
                (homeRect.left - dockGap).coerceAtLeast(10f * dp + dockW),
                homeRect.bottom
            )
            val dockGamesRect = RectF(
                (homeRect.right + dockGap).coerceAtMost(w - 10f * dp - dockW),
                homeRect.top,
                (homeRect.right + dockGap + dockW).coerceAtMost(w - 10f * dp),
                homeRect.bottom
            )

            return Fold3DSGeometry(
                viewWidth = viewWidthSafe(w),
                viewHeight = viewHeightSafe(h),
                density = dp,
                isCompactLayout = false,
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
                homeRect = homeRect,
                dockMenuRect = dockMenuRect,
                dockGamesRect = dockGamesRect
            )
        }

        /**
         * Compact vertical layout for narrow phones / Z Fold7 folded cover screen.
         * Stacks 5:3 Top Screen -> Hinge -> 4:3 Bottom Screen -> Full-width Physical Controls Deck.
         */
        private fun computeCompactCoverLayout(
            w: Float,
            h: Float,
            density: Float,
            shoulderScale: Float,
            controlsScale: Float,
            showCStick: Boolean,
            showZlZr: Boolean
        ): Fold3DSGeometry {
            val dp = density.coerceAtLeast(1f)
            val bezelPad = 6f * dp
            val topMargin = (h * 0.045f).coerceAtLeast(28f * dp)

            val topW = (w - 24f * dp).coerceAtLeast(160f)
            val topH = min(topW / TOP_ASPECT, h * 0.255f)
            val actualTopW = topH * TOP_ASPECT
            val topLeft = (w - actualTopW) * 0.5f
            val topScreenRect = RectF(topLeft, topMargin, topLeft + actualTopW, topMargin + topH)
            val topBezelRect = RectF(
                topScreenRect.left - bezelPad,
                topScreenRect.top - bezelPad,
                topScreenRect.right + bezelPad,
                topScreenRect.bottom + bezelPad
            )

            val hingeHeight = (h * 0.017f).coerceIn(11f * dp, 18f * dp)
            val hingeTop = topBezelRect.bottom + 8f * dp
            val hingeRect = RectF(0f, hingeTop, w, hingeTop + hingeHeight)

            val botMaxH = h * 0.245f
            var botW = w * 0.72f
            var botH = botW / BOTTOM_ASPECT
            if (botH > botMaxH) {
                botH = botMaxH
                botW = botH * BOTTOM_ASPECT
            }
            val botLeft = (w - botW) * 0.5f
            val botTop = hingeRect.bottom + 10f * dp
            val bottomScreenRect = RectF(botLeft, botTop, botLeft + botW, botTop + botH)
            val bottomBezelRect = RectF(
                bottomScreenRect.left - bezelPad,
                bottomScreenRect.top - bezelPad,
                bottomScreenRect.right + bezelPad,
                bottomScreenRect.bottom + bezelPad
            )

            // Minimal hinge-level L / R pads on cover screen too
            val edgeMargin = 6f * dp
            val lW = (w * 0.21f * shoulderScale).coerceIn(48f * dp, 96f * dp)
            val lH = (34f * dp * shoulderScale).coerceIn(28f * dp, 52f * dp)
            val lTop = hingeRect.centerY() - lH * 0.5f
            val lRect = RectF(edgeMargin, lTop, edgeMargin + lW, lTop + lH)
            val rRect = RectF(w - edgeMargin - lW, lTop, w - edgeMargin, lTop + lH)
            val zlRect = if (showZlZr) {
                val zH = lH * 0.78f
                val zTop = (lRect.top - 6f * dp - zH).coerceAtLeast(edgeMargin)
                RectF(edgeMargin, zTop, edgeMargin + lW * 0.72f, zTop + zH)
            } else {
                null
            }
            val zrRect = if (showZlZr) {
                val zH = lH * 0.78f
                val zTop = (rRect.top - 6f * dp - zH).coerceAtLeast(edgeMargin)
                RectF(w - edgeMargin - lW * 0.72f, zTop, w - edgeMargin, zTop + zH)
            } else {
                null
            }

            // Compact top-corner quick dock buttons (since L/R sit at the hinge)
            val topDockW = (w * 0.22f).coerceIn(58f * dp, 84f * dp)
            val topDockH = 22f * dp
            val topDockY = ((topBezelRect.top - topDockH) * 0.5f).coerceAtLeast(4f * dp)
            val dockMenuRect = RectF(edgeMargin, topDockY, edgeMargin + topDockW, topDockY + topDockH)
            val dockGamesRect = RectF(w - edgeMargin - topDockW, topDockY, w - edgeMargin, topDockY + topDockH)

            // Full-width physical controls deck underneath the bottom screen
            val controlsTop = bottomBezelRect.bottom + 12f * dp
            val chinHeight = 46f * dp
            val controlsBottom = h - chinHeight
            val controlsH = (controlsBottom - controlsTop).coerceAtLeast(140f)
            val unit = min(w * 0.45f, controlsH * 0.56f) * controlsScale

            val leftX = w * 0.24f
            val rightX = w * 0.76f

            val circlePadWellRadius = (unit * 0.28f).coerceIn(26f * dp, w * 0.16f)
            val circlePadCapRadius = circlePadWellRadius * 0.72f
            val circlePadCenter = PointF(leftX, controlsTop + controlsH * 0.28f)

            val dpadSpan = (unit * 0.54f).coerceIn(54f * dp, w * 0.30f)
            val dpadArmThickness = dpadSpan * 0.32f
            val dpadCenter = PointF(
                leftX,
                (controlsTop + controlsH * 0.74f).coerceAtLeast(
                    circlePadCenter.y + circlePadWellRadius + dpadSpan * 0.5f + 10f * dp
                )
            )

            val cStickRadius = (unit * 0.095f).coerceIn(9f * dp, 16f * dp)
            val cStickCenter = if (showCStick) {
                PointF(w * 0.56f, controlsTop + controlsH * 0.16f)
            } else {
                null
            }

            val abxyOrbit = (unit * 0.27f).coerceIn(26f * dp, w * 0.145f)
            val faceButtonRadius = (abxyOrbit * 0.44f).coerceIn(12f * dp, w * 0.072f)
            val abxyCenterY = controlsTop + controlsH * 0.46f
            val buttonACenter = PointF(rightX + abxyOrbit, abxyCenterY)
            val buttonYCenter = PointF(rightX - abxyOrbit, abxyCenterY)
            val buttonXCenter = PointF(rightX, abxyCenterY - abxyOrbit)
            val buttonBCenter = PointF(rightX, abxyCenterY + abxyOrbit)

            val chinCenterY = controlsBottom + chinHeight * 0.46f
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
            val cameraCenter = PointF(w * 0.5f, topBezelRect.top * 0.55f)
            val ledRadius = 2.4f * dp
            val powerLedCenter = PointF(w - 16f * dp, hingeRect.centerY())
            val wifiLedCenter = PointF(w - 28f * dp, hingeRect.centerY())

            return Fold3DSGeometry(
                viewWidth = viewWidthSafe(w),
                viewHeight = viewHeightSafe(h),
                density = dp,
                isCompactLayout = true,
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
                homeRect = homeRect,
                dockMenuRect = dockMenuRect,
                dockGamesRect = dockGamesRect
            )
        }

        private fun viewWidthSafe(w: Float): Int = w.roundToInt().coerceAtLeast(1)
        private fun viewHeightSafe(h: Float): Int = h.roundToInt().coerceAtLeast(1)
    }
}
