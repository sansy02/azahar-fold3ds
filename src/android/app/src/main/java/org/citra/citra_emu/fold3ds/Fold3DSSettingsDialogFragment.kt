// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsSettingsBinding

/**
 * Interactive settings dialog for customizing the Azahar Fold 3DS console shell finish,
 * orientation mode, upper L/R trigger sizing, and Z Fold7 linear-motor haptic feel.
 */
class Fold3DSSettingsDialogFragment : DialogFragment() {

    var onSettingsChanged: (() -> Unit)? = null
    var onDialogClosed: (() -> Unit)? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val binding = DialogFold3dsSettingsBinding.inflate(layoutInflater)
        val haptics = Fold3DSHaptics(ctx)

        // Initial values
        val initialSkin = Fold3DSPreferences.getSkin(ctx)
        binding.chipGroupSkin.check(
            when (initialSkin) {
                Fold3DSSkin.PEARL_WHITE -> R.id.chip_skin_pearl_white
                Fold3DSSkin.METALLIC_BLACK -> R.id.chip_skin_metallic_black
                Fold3DSSkin.SFC_GREY -> R.id.chip_skin_sfc_grey
                Fold3DSSkin.MINT_WHITE -> R.id.chip_skin_mint_white
            }
        )

        binding.switchShellEnabled.isChecked = Fold3DSPreferences.isShellEnabled(ctx)
        binding.switchFrontendEnabled.isChecked = Fold3DSPreferences.isFrontendEnabled(ctx)
        binding.switchAutoBootHome.isChecked = Fold3DSPreferences.isAutoBootRealHomeMenu(ctx)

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

        val shoulderPct = snapStep(Fold3DSPreferences.getShoulderScale(ctx) * 100f, 75f, 135f, 5f)
        binding.sliderShoulderScale.value = shoulderPct
        binding.textShoulderScale.text =
            getString(R.string.fold3ds_settings_shoulder_scale, shoulderPct.toInt())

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

        // Live listeners
        binding.chipGroupSkin.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = when (checkedIds.firstOrNull()) {
                R.id.chip_skin_metallic_black -> Fold3DSSkin.METALLIC_BLACK
                R.id.chip_skin_sfc_grey -> Fold3DSSkin.SFC_GREY
                R.id.chip_skin_mint_white -> Fold3DSSkin.MINT_WHITE
                else -> Fold3DSSkin.PEARL_WHITE
            }
            Fold3DSPreferences.setSkin(ctx, selected)
            haptics.playUiTick()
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

        binding.switchAutoBootHome.setOnCheckedChangeListener { _, isChecked ->
            Fold3DSPreferences.setAutoBootRealHomeMenu(ctx, isChecked)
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
            for (menu in Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(ctx)) {
                Fold3DSHomeMenuHelper.writeHomeMenuResolutionOverride(menu.titleId, scale)
            }
            haptics.playUiTick()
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

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onDialogClosed?.invoke()
    }

    companion object {
        const val TAG = "Fold3DSSettingsDialogFragment"
    }
}
