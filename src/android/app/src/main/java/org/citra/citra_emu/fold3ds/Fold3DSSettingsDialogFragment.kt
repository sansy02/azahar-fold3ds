// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsSettingsBinding

/**
 * Interactive settings dialog for customizing the Azahar Fold 3DS console shell finish,
 * 3DS HOME themes & custom album wallpaper, sound effects, external gamepad mode,
 * hinge/shoulder fine-tuning, and Z Fold7 linear-motor haptic feel.
 */
class Fold3DSSettingsDialogFragment : DialogFragment() {

    var onSettingsChanged: (() -> Unit)? = null
    var onDialogClosed: (() -> Unit)? = null

    private var activeBinding: DialogFold3dsSettingsBinding? = null

    private val pickWallpaperLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val ctx = context ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        if (savePickedWallpaper(ctx, uri)) {
            Fold3DSPreferences.setHomeTheme(ctx, Fold3DSHomeTheme.CUSTOM_WALLPAPER)
            activeBinding?.chipGroupHomeTheme?.check(R.id.chip_theme_wallpaper)
            Fold3DSSoundEffects.playPinToggle(ctx)
            Toast.makeText(ctx, R.string.fold3ds_wallpaper_saved_toast, Toast.LENGTH_SHORT).show()
            onSettingsChanged?.invoke()
        } else {
            Toast.makeText(ctx, R.string.fold3ds_wallpaper_failed_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val binding = DialogFold3dsSettingsBinding.inflate(layoutInflater)
        activeBinding = binding
        val haptics = Fold3DSHaptics(ctx)

        // Shell finish
        val initialSkin = Fold3DSPreferences.getSkin(ctx)
        binding.chipGroupSkin.check(
            when (initialSkin) {
                Fold3DSSkin.PEARL_WHITE -> R.id.chip_skin_pearl_white
                Fold3DSSkin.METALLIC_BLACK -> R.id.chip_skin_metallic_black
                Fold3DSSkin.SFC_GREY -> R.id.chip_skin_sfc_grey
                Fold3DSSkin.MINT_WHITE -> R.id.chip_skin_mint_white
            }
        )

        // 3DS HOME theme & custom wallpaper (all 6 official free Basic colors + Mint + Wallpaper)
        binding.chipGroupHomeTheme.check(
            when (Fold3DSPreferences.getHomeTheme(ctx)) {
                Fold3DSHomeTheme.BASIC_WHITE -> R.id.chip_theme_white
                Fold3DSHomeTheme.BASIC_BLACK -> R.id.chip_theme_black
                Fold3DSHomeTheme.BASIC_RED -> R.id.chip_theme_red
                Fold3DSHomeTheme.BASIC_BLUE -> R.id.chip_theme_blue
                Fold3DSHomeTheme.BASIC_YELLOW -> R.id.chip_theme_yellow
                Fold3DSHomeTheme.BASIC_PINK -> R.id.chip_theme_pink
                Fold3DSHomeTheme.MINT_LEAF -> R.id.chip_theme_mint
                Fold3DSHomeTheme.CUSTOM_WALLPAPER -> R.id.chip_theme_wallpaper
                Fold3DSHomeTheme.AUTO -> R.id.chip_theme_auto
            }
        )

        binding.switchShellEnabled.isChecked = Fold3DSPreferences.isShellEnabled(ctx)
        binding.switchFrontendEnabled.isChecked = Fold3DSPreferences.isFrontendEnabled(ctx)
        binding.switchSoundEffects.isChecked = Fold3DSPreferences.isSoundEffectsEnabled(ctx)
        binding.switchMicSpin.isChecked = Fold3DSPreferences.isMicSpinEnabled(ctx)
        binding.switchAutoHideGamepad.isChecked =
            Fold3DSPreferences.isAutoHideControlsForGamepad(ctx)

        binding.chipGroupHomeRes.check(
            when (Fold3DSPreferences.getHomeMenuResolutionScale(ctx)) {
                1 -> R.id.chip_home_res_1x
                2 -> R.id.chip_home_res_2x
                3 -> R.id.chip_home_res_3x
                5 -> R.id.chip_home_res_5x
                6 -> R.id.chip_home_res_6x
                else -> R.id.chip_home_res_4x
            }
        )

        binding.chipGroupOrientation.check(
            when (Fold3DSPreferences.getOrientationMode(ctx)) {
                Fold3DSPreferences.ORIENTATION_PORTRAIT -> R.id.chip_orient_portrait
                Fold3DSPreferences.ORIENTATION_LANDSCAPE -> R.id.chip_orient_landscape
                else -> R.id.chip_orient_auto
            }
        )

        binding.switchShowCStick.isChecked = Fold3DSPreferences.isShowCStick(ctx)
        binding.switchShowZlZr.isChecked = Fold3DSPreferences.isShowZlZr(ctx)

        fun snapStep(value: Float, from: Float, to: Float, step: Float): Float {
            val steps = ((value - from) / step).roundToInt()
            return (from + steps * step).coerceIn(from, to)
        }

        fun formatSignedPct(pct: Int): String = if (pct > 0) "+$pct%" else "$pct%"

        val shoulderPct = snapStep(Fold3DSPreferences.getShoulderScale(ctx) * 100f, 75f, 135f, 5f)
        binding.sliderShoulderScale.value = shoulderPct
        binding.textShoulderScale.text =
            getString(R.string.fold3ds_settings_shoulder_scale, shoulderPct.toInt())

        val shoulderOffset = Fold3DSPreferences.getShoulderOffsetPercent(ctx)
        binding.sliderShoulderOffset.value = shoulderOffset.toFloat()
        binding.textShoulderOffset.text =
            getString(R.string.fold3ds_settings_shoulder_offset, formatSignedPct(shoulderOffset))

        val hingeOffset = Fold3DSPreferences.getHingeOffsetPercent(ctx)
        binding.sliderHingeOffset.value = hingeOffset.toFloat()
        binding.textHingeOffset.text =
            getString(R.string.fold3ds_settings_hinge_offset, formatSignedPct(hingeOffset))

        val controlsPct = snapStep(Fold3DSPreferences.getControlsScale(ctx) * 100f, 80f, 120f, 5f)
        binding.sliderControlsScale.value = controlsPct
        binding.textControlsScale.text =
            getString(R.string.fold3ds_settings_controls_scale, controlsPct.toInt())

        val hapticEnabled = Fold3DSPreferences.isHapticEnabled(ctx)
        binding.switchHapticEnabled.isChecked = hapticEnabled
        val intensityPct = snapStep(Fold3DSPreferences.getHapticIntensity(ctx) * 100f, 5f, 100f, 5f)
        binding.sliderHapticIntensity.value = intensityPct
        binding.textHapticIntensity.text =
            getString(R.string.fold3ds_settings_haptic_intensity, intensityPct.toInt())
        binding.switchHapticReleaseTick.isChecked = Fold3DSPreferences.isHapticReleaseTickEnabled(ctx)
        binding.switchHapticStickDetent.isChecked = Fold3DSPreferences.isHapticStickDetentEnabled(ctx)

        fun updateHapticEnabledUi(enabled: Boolean) {
            binding.sliderHapticIntensity.isEnabled = enabled
            binding.buttonTestHaptics.isEnabled = enabled
            binding.switchHapticReleaseTick.isEnabled = enabled
            binding.switchHapticStickDetent.isEnabled = enabled
        }
        updateHapticEnabledUi(hapticEnabled)

        // ==================== LIVE LISTENERS ====================

        binding.chipGroupSkin.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = when (checkedIds.firstOrNull()) {
                R.id.chip_skin_metallic_black -> Fold3DSSkin.METALLIC_BLACK
                R.id.chip_skin_sfc_grey -> Fold3DSSkin.SFC_GREY
                R.id.chip_skin_mint_white -> Fold3DSSkin.MINT_WHITE
                else -> Fold3DSSkin.PEARL_WHITE
            }
            Fold3DSPreferences.setSkin(ctx, selected)
            haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(ctx)
            onSettingsChanged?.invoke()
        }

        binding.buttonPickWallpaper.setOnClickListener {
            haptics.playUiTick()
            pickWallpaperLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.chipGroupHomeTheme.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = when (checkedIds.firstOrNull()) {
                R.id.chip_theme_white -> Fold3DSHomeTheme.BASIC_WHITE
                R.id.chip_theme_black -> Fold3DSHomeTheme.BASIC_BLACK
                R.id.chip_theme_red -> Fold3DSHomeTheme.BASIC_RED
                R.id.chip_theme_blue -> Fold3DSHomeTheme.BASIC_BLUE
                R.id.chip_theme_yellow -> Fold3DSHomeTheme.BASIC_YELLOW
                R.id.chip_theme_pink -> Fold3DSHomeTheme.BASIC_PINK
                R.id.chip_theme_mint -> Fold3DSHomeTheme.MINT_LEAF
                R.id.chip_theme_wallpaper -> Fold3DSHomeTheme.CUSTOM_WALLPAPER
                else -> Fold3DSHomeTheme.AUTO
            }
            if (selected == Fold3DSHomeTheme.CUSTOM_WALLPAPER &&
                !Fold3DSHomeTheme.hasWallpaper(ctx)
            ) {
                pickWallpaperLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            Fold3DSPreferences.setHomeTheme(ctx, selected)
            haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(ctx)
            onSettingsChanged?.invoke()
        }

        binding.switchShellEnabled.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setShellEnabled(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.switchFrontendEnabled.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setFrontendEnabled(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.switchSoundEffects.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setSoundEffectsEnabled(ctx, isChecked)
            if (isChecked) {
                Fold3DSSoundEffects.playConfirmLaunch(ctx)
            }
            onSettingsChanged?.invoke()
        }

        binding.switchMicSpin.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setMicSpinEnabled(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.switchAutoHideGamepad.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setAutoHideControlsForGamepad(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.chipGroupHomeRes.setOnCheckedStateChangeListener { _, checkedIds ->
            val scale = when (checkedIds.firstOrNull()) {
                R.id.chip_home_res_1x -> 1
                R.id.chip_home_res_2x -> 2
                R.id.chip_home_res_3x -> 3
                R.id.chip_home_res_5x -> 5
                R.id.chip_home_res_6x -> 6
                else -> 4
            }
            Fold3DSPreferences.setHomeMenuResolutionScale(ctx, scale)
            Fold3DSHomeMenuHelper.updateRunningHomeMenuResolution(ctx, 0L, scale)
            for (menu in Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(ctx)) {
                Fold3DSHomeMenuHelper.writeHomeMenuResolutionOverride(menu.titleId, scale)
            }
            haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(ctx)
            onSettingsChanged?.invoke()
        }

        binding.chipGroupOrientation.setOnCheckedStateChangeListener { _, checkedIds ->
            val mode = when (checkedIds.firstOrNull()) {
                R.id.chip_orient_landscape -> Fold3DSPreferences.ORIENTATION_LANDSCAPE
                R.id.chip_orient_auto -> Fold3DSPreferences.ORIENTATION_AUTO
                else -> Fold3DSPreferences.ORIENTATION_PORTRAIT
            }
            Fold3DSPreferences.setOrientationMode(ctx, mode)
            haptics.playUiTick()
            onSettingsChanged?.invoke()
        }

        binding.switchShowCStick.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setShowCStick(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.switchShowZlZr.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setShowZlZr(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.sliderShoulderScale.addOnChangeListener { _, value, _ ->
            binding.textShoulderScale.text =
                getString(R.string.fold3ds_settings_shoulder_scale, value.toInt())
            Fold3DSPreferences.setShoulderScale(ctx, value / 100f)
            onSettingsChanged?.invoke()
        }

        binding.sliderShoulderOffset.addOnChangeListener { _, value, _ ->
            val v = value.roundToInt()
            binding.textShoulderOffset.text =
                getString(R.string.fold3ds_settings_shoulder_offset, formatSignedPct(v))
            Fold3DSPreferences.setShoulderOffsetPercent(ctx, v)
            onSettingsChanged?.invoke()
        }

        binding.sliderHingeOffset.addOnChangeListener { _, value, _ ->
            val v = value.roundToInt()
            binding.textHingeOffset.text =
                getString(R.string.fold3ds_settings_hinge_offset, formatSignedPct(v))
            Fold3DSPreferences.setHingeOffsetPercent(ctx, v)
            onSettingsChanged?.invoke()
        }

        binding.sliderControlsScale.addOnChangeListener { _, value, _ ->
            binding.textControlsScale.text =
                getString(R.string.fold3ds_settings_controls_scale, value.toInt())
            Fold3DSPreferences.setControlsScale(ctx, value / 100f)
            onSettingsChanged?.invoke()
        }

        binding.switchHapticEnabled.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setHapticEnabled(ctx, isChecked)
            updateHapticEnabledUi(isChecked)
            if (isChecked) {
                haptics.playTestPulse(Fold3DSPreferences.getHapticIntensity(ctx))
            }
            onSettingsChanged?.invoke()
        }

        binding.sliderHapticIntensity.addOnChangeListener { _, value, fromUser ->
            binding.textHapticIntensity.text =
                getString(R.string.fold3ds_settings_haptic_intensity, value.toInt())
            Fold3DSPreferences.setHapticIntensity(ctx, value / 100f)
            if (fromUser) {
                haptics.playTestPulse(value / 100f)
            }
            onSettingsChanged?.invoke()
        }

        binding.buttonTestHaptics.setOnClickListener {
            haptics.playTestPulse(Fold3DSPreferences.getHapticIntensity(ctx))
        }

        binding.switchHapticReleaseTick.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setHapticReleaseTickEnabled(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        binding.switchHapticStickDetent.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setHapticStickDetentEnabled(ctx, isChecked)
            onSettingsChanged?.invoke()
        }

        return MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_settings_title)
            .setView(binding.root)
            .setPositiveButton(R.string.emulation_done, null)
            .create()
    }

    private fun savePickedWallpaper(context: Context, uri: Uri): Boolean {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > 1440) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return false

            val outFile = Fold3DSHomeTheme.wallpaperFile(context)
            FileOutputStream(outFile).use { fos ->
                decoded.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            decoded.recycle()
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun onDestroyView() {
        activeBinding = null
        super.onDestroyView()
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onDialogClosed?.invoke()
    }

    companion object {
        const val TAG = "Fold3DSSettingsDialogFragment"
    }
}
