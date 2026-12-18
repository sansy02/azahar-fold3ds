// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Shared Nintendo 3DS UI animation toolkit powering tactile jelly presses, spring dialog pops,
 * tab cross-slides, top-screen showcase transitions, and console wake choreography.
 */
object Fold3DSAnimationUtils {

    private val overshoot = OvershootInterpolator(1.35f)
    private val softOvershoot = OvershootInterpolator(1.12f)
    private val decel = DecelerateInterpolator(1.6f)
    private val accel = AccelerateInterpolator(1.4f)

    /**
     * Attaches authentic Nintendo 3DS squishy jelly press feedback without consuming clicks.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachJellyPress(vararg views: View, downScale: Float = 0.88f) {
        for (v in views) {
            v.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.animate().cancel()
                        view.animate()
                            .scaleX(downScale)
                            .scaleY(downScale)
                            .setDuration(75L)
                            .setInterpolator(decel)
                            .start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.animate().cancel()
                        view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(190L)
                            .setInterpolator(overshoot)
                            .start()
                    }
                }
                false
            }
        }
    }

    /** Crisp 3DS floating pill / button selection pop. */
    fun popView(view: View, startScale: Float = 0.92f, durationMs: Long = 175L) {
        view.animate().cancel()
        view.scaleX = startScale
        view.scaleY = startScale
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(durationMs)
            .setInterpolator(softOvershoot)
            .start()
    }

    /** Authentic Nintendo 3DS multitasking applet spring-in open animation. */
    fun animateDialogEnter(rootView: View) {
        val dp = rootView.resources.displayMetrics.density
        rootView.animate().cancel()
        rootView.alpha = 0f
        rootView.scaleX = 0.90f
        rootView.scaleY = 0.90f
        rootView.translationY = 20f * dp
        rootView.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(230L)
            .setInterpolator(softOvershoot)
            .start()
    }

    /** Smooth Nintendo 3DS applet collapse-out animation before dismissing a DialogFragment. */
    fun animateDialogExit(rootView: View, onFinished: () -> Unit) {
        val dp = rootView.resources.displayMetrics.density
        rootView.animate().cancel()
        rootView.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .translationY(14f * dp)
            .setDuration(130L)
            .setInterpolator(accel)
            .withEndAction { onFinished() }
            .start()
    }

    /** Silky directional fade+slide switch between applet panels / tabs. */
    fun animatePanelReveal(target: View, slideDir: Int = 1) {
        val dp = target.resources.displayMetrics.density
        target.animate().cancel()
        target.visibility = View.VISIBLE
        target.alpha = 0f
        target.translationX = slideDir * 24f * dp
        target.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(190L)
            .setInterpolator(decel)
            .start()
    }

    /** Cascading Nintendo 3DS console wake-up stagger for top-bar applets & dock buttons. */
    fun animateWakeStagger(views: List<View>, baseDelayMs: Long = 45L, stepDelayMs: Long = 32L) {
        views.forEachIndexed { idx, v ->
            if (v.visibility != View.VISIBLE) return@forEachIndexed
            val dp = v.resources.displayMetrics.density
            v.animate().cancel()
            v.alpha = 0f
            v.translationY = -8f * dp
            v.scaleX = 0.86f
            v.scaleY = 0.86f
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(baseDelayMs + idx * stepDelayMs)
                .setDuration(230L)
                .setInterpolator(softOvershoot)
                .start()
        }
    }

    /** Subtle 3D lift & fade swap on the Top Screen showcase when moving the HOME cursor. */
    fun animateTopBannerSwap(
        iconCard: View,
        titleView: View,
        subtitleView: View,
        animateCardRotation: Boolean
    ) {
        val dp = iconCard.resources.displayMetrics.density
        if (animateCardRotation) {
            iconCard.scaleX = 0.91f
            iconCard.scaleY = 0.91f
            iconCard.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(185L)
                .setInterpolator(softOvershoot)
                .start()
        }
        titleView.animate().cancel()
        titleView.alpha = 0.45f
        titleView.translationY = 5f * dp
        titleView.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(165L)
            .setInterpolator(decel)
            .start()

        subtitleView.animate().cancel()
        subtitleView.alpha = 0.45f
        subtitleView.animate()
            .alpha(1f)
            .setDuration(185L)
            .setInterpolator(decel)
            .start()
    }
}
