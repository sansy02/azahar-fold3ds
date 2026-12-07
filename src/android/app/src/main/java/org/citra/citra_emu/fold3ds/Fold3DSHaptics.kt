// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.roundToInt

/**
 * Tactile feedback engine tuned for Samsung Galaxy Z Fold7's X-axis linear motor.
 * Uses Android's [VibrationEffect.Composition] primitives for distinct physical dome-switch
 * press/release clicks, directional D-pad steps, and Circle Pad rim detents.
 */
class Fold3DSHaptics(context: Context) {
    private val appContext = context.applicationContext

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Throwable) {
        null
    }

    private val hasVibrator: Boolean = vibrator?.hasVibrator() == true
    private val hasAmplitudeControl: Boolean =
        hasVibrator && vibrator?.hasAmplitudeControl() == true

    private val supportsClick: Boolean
    private val supportsTick: Boolean
    private val supportsLowTick: Boolean

    init {
        if (hasVibrator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val results = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    vibrator!!.arePrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_CLICK,
                        VibrationEffect.Composition.PRIMITIVE_TICK,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    )
                } else {
                    vibrator!!.arePrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_CLICK,
                        VibrationEffect.Composition.PRIMITIVE_TICK
                    )
                }
            } catch (_: Throwable) {
                BooleanArray(0)
            }
            supportsClick = results.getOrNull(0) == true
            supportsTick = results.getOrNull(1) == true
            supportsLowTick = results.getOrNull(2) == true
        } else {
            supportsClick = false
            supportsTick = false
            supportsLowTick = false
        }
    }

    private fun currentIntensity(): Float {
        if (!hasVibrator || !Fold3DSPreferences.isHapticEnabled(appContext)) return 0f
        return Fold3DSPreferences.getHapticIntensity(appContext)
    }

    /** Crisp mechanical dome-switch push for face buttons (A/B/X/Y/START/SELECT). */
    fun playButtonDown() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val scale = (0.38f + 0.62f * intensity).coerceIn(0.15f, 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                    .compose()
            )
        } else {
            vibrateOneShot(11L, scale)
        }
    }

    /** Subtle dome-switch spring-back release micro-click. */
    fun playButtonUp() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f || !Fold3DSPreferences.isHapticReleaseTickEnabled(appContext)) return
        val scale = (0.14f + 0.24f * intensity).coerceIn(0.08f, 0.55f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsLowTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
                    .compose()
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.85f)
                    .compose()
            )
        } else {
            vibrateOneShot(5L, scale * 0.7f)
        }
    }

    /** Shoulder micro-switch press for upper-corner L / R / ZL / ZR zones. */
    fun playTriggerDown() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val scale = (0.42f + 0.58f * intensity).coerceIn(0.18f, 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                    .compose()
            )
        } else {
            vibrateOneShot(13L, scale)
        }
    }

    /** Subtle shoulder trigger release tick. */
    fun playTriggerUp() = playButtonUp()

    /** Crisp pivot click when rocking the D-pad or changing 8-way direction. */
    fun playDpadStep() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val scale = (0.30f + 0.54f * intensity).coerceIn(0.14f, 0.92f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
                    .compose()
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale * 0.8f)
                    .compose()
            )
        } else {
            vibrateOneShot(8L, scale)
        }
    }

    /** Gentle outer-gate detent when Circle Pad reaches full deflection. */
    fun playStickEdge() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f || !Fold3DSPreferences.isHapticStickDetentEnabled(appContext)) return
        val scale = (0.18f + 0.30f * intensity).coerceIn(0.10f, 0.60f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsLowTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
                    .compose()
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.8f)
                    .compose()
            )
        } else {
            vibrateOneShot(6L, scale * 0.7f)
        }
    }

    /** Distinctive double-beat feel for the centered bottom HOME pill. */
    fun playHomeButton() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val primary = (0.42f + 0.55f * intensity).coerceIn(0.20f, 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsClick && supportsLowTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, primary)
                    .addPrimitive(
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                        (primary * 0.55f).coerceIn(0.12f, 0.7f),
                        24
                    )
                    .compose()
            )
        } else {
            playButtonDown()
        }
    }

    /** Light cursor tick when moving focus across 3DS HOME icons. */
    fun playUiTick() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val scale = (0.18f + 0.34f * intensity).coerceIn(0.10f, 0.65f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
                    .compose()
            )
        } else {
            vibrateOneShot(6L, scale)
        }
    }

    /** Confirm pulse when launching a title or opening an applet from the 3DS frontend. */
    fun playUiConfirm() {
        val intensity = currentIntensity()
        if (intensity <= 0.01f) return
        val scale = (0.40f + 0.58f * intensity).coerceIn(0.18f, 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                    .compose()
            )
        } else {
            vibrateOneShot(12L, scale)
        }
    }

    /** Preview pulse for the intensity slider in settings. */
    fun playTestPulse(testIntensity: Float) {
        if (!hasVibrator) return
        val clamped = testIntensity.coerceIn(0.05f, 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsClick && supportsLowTick) {
            vibrateEffect(
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, clamped)
                    .addPrimitive(
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                        (clamped * 0.4f).coerceIn(0.1f, 0.6f),
                        38
                    )
                    .compose()
            )
        } else {
            vibrateOneShot(14L, clamped)
        }
    }

    private fun vibrateOneShot(durationMs: Long, scale: Float) {
        val amplitude = if (hasAmplitudeControl) {
            (scale * 255f).roundToInt().coerceIn(1, 255)
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        vibrateEffect(VibrationEffect.createOneShot(durationMs, amplitude))
    }

    private fun vibrateEffect(effect: VibrationEffect) {
        try {
            vibrator?.vibrate(effect)
        } catch (_: Throwable) {
            // Ignore device-specific haptic exceptions
        }
    }
}
