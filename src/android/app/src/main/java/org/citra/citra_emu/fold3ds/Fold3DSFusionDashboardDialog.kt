// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsFusionDashboardBinding
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.GraphicsAPI
import org.citra.citra_emu.features.settings.model.IntSetting

/**
 * RP Duo / DDScitra-inspired unified Console Dashboard overlay directly fused on top of
 * the running real Nintendo 3DS HOME Menu and gameplay.
 */
class Fold3DSFusionDashboardDialog : DialogFragment() {

    interface Callbacks {
        fun onResolutionSelected(scale: Int)
        fun onOpenGamePicker()
        fun onOpenShellSettings()
        fun onOpenAzaharSettings()
        fun onOpenUpscaling()
        fun onOpenSavestates()
        fun onOpenRegionAndLanguage()
        fun onOpenGameFolders()
        fun onInstallCia()
        fun onDownloadChineseSystem()
        fun onOpenSystemDownloadOptions()
        fun onOpenFullDrawer()
        fun onSendRealHomeButton()
        fun onReturnToRealHomeOrDesktop()
        fun onDashboardDismissedWithoutAction()
    }

    var runningTitle: String = ""
    var isRunningRealHomeMenu: Boolean = false
    var currentTitleId: Long = 0L
    var callbacks: Callbacks? = null

    private var actionTaken = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val binding = DialogFold3dsFusionDashboardBinding.inflate(layoutInflater)
        val haptics = Fold3DSHaptics(ctx)

        val installedMenus = Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(ctx)
        val hasChineseHome = installedMenus.any { it.isChinese }
        val currentScale = if (isRunningRealHomeMenu) {
            Fold3DSPreferences.getHomeMenuResolutionScale(ctx)
        } else {
            (CitraSettings.activeSettings.get(IntSetting.RESOLUTION_FACTOR) / 4).coerceIn(1, 6)
        }

        binding.textFusionStatus.text = if (isRunningRealHomeMenu) {
            getString(R.string.fold3ds_fusion_status_home, runningTitle, currentScale)
        } else {
            getString(R.string.fold3ds_fusion_status_game, runningTitle, currentScale)
        }

        binding.textFusionResLabel.text = if (isRunningRealHomeMenu) {
            getString(R.string.fold3ds_fusion_res_label_home)
        } else {
            getString(R.string.fold3ds_fusion_res_label)
        }

        binding.chipGroupResolution.check(
            when (currentScale) {
                1 -> R.id.chip_res_1x
                2 -> R.id.chip_res_2x
                3 -> R.id.chip_res_3x
                5 -> R.id.chip_res_5x
                6 -> R.id.chip_res_6x
                else -> R.id.chip_res_4x
            }
        )

        binding.chipGroupResolution.setOnCheckedStateChangeListener { _, checkedIds ->
            val newScale = when (checkedIds.firstOrNull()) {
                R.id.chip_res_1x -> 1
                R.id.chip_res_2x -> 2
                R.id.chip_res_3x -> 3
                R.id.chip_res_5x -> 5
                R.id.chip_res_6x -> 6
                else -> 4
            }
            haptics.playUiTick()
            binding.textFusionStatus.text = if (isRunningRealHomeMenu) {
                getString(R.string.fold3ds_fusion_status_home, runningTitle, newScale)
            } else {
                getString(R.string.fold3ds_fusion_status_game, runningTitle, newScale)
            }
            callbacks?.onResolutionSelected(newScale)
        }

        // Show 1-tap Chinese system prompt if CHN/TWN hasn't been installed yet
        binding.cardChinesePrompt.visibility = if (!hasChineseHome) View.VISIBLE else View.GONE
        binding.btnQuickDownloadChn.setOnClickListener {
            runAction { callbacks?.onDownloadChineseSystem() }
        }

        // Upscaling button only active under Vulkan
        val isVulkan =
            CitraSettings.activeSettings.get(IntSetting.GRAPHICS_API) == GraphicsAPI.VULKAN.int
        binding.btnFusionUpscaling.isEnabled = isVulkan

        // Savestates availability
        val hasSavestates = try {
            NativeLibrary.getSavestateInfo() != null
        } catch (_: Throwable) {
            false
        }
        binding.btnFusionSavestates.isEnabled = hasSavestates

        // Bottom navigation button adapts cleanly depending on whether we're in a game or HOME Menu
        if (isRunningRealHomeMenu) {
            binding.btnFusionExitOrHome.setText(R.string.fold3ds_fusion_open_fallback_desktop)
        } else if (installedMenus.isNotEmpty()) {
            binding.btnFusionExitOrHome.setText(R.string.fold3ds_fusion_return_real_home)
        } else {
            binding.btnFusionExitOrHome.setText(R.string.fold3ds_quick_exit_to_home)
        }

        binding.btnFusionGamePicker.setOnClickListener { runAction { callbacks?.onOpenGamePicker() } }
        binding.btnFusionShellSettings.setOnClickListener { runAction { callbacks?.onOpenShellSettings() } }
        binding.btnFusionAzaharSettings.setOnClickListener { runAction { callbacks?.onOpenAzaharSettings() } }
        binding.btnFusionUpscaling.setOnClickListener { runAction { callbacks?.onOpenUpscaling() } }
        binding.btnFusionSavestates.setOnClickListener { runAction { callbacks?.onOpenSavestates() } }
        binding.btnFusionRegionLang.setOnClickListener { runAction { callbacks?.onOpenRegionAndLanguage() } }
        binding.btnFusionGameFolders.setOnClickListener { runAction { callbacks?.onOpenGameFolders() } }
        binding.btnFusionInstallCia.setOnClickListener { runAction { callbacks?.onInstallCia() } }
        binding.btnFusionDownloadSys.setOnClickListener { runAction { callbacks?.onOpenSystemDownloadOptions() } }
        binding.btnFusionFullDrawer.setOnClickListener { runAction { callbacks?.onOpenFullDrawer() } }
        binding.btnFusionRealHomeAction.setOnClickListener { runAction { callbacks?.onSendRealHomeButton() } }
        binding.btnFusionExitOrHome.setOnClickListener { runAction { callbacks?.onReturnToRealHomeOrDesktop() } }

        return MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_fusion_title)
            .setView(binding.root)
            .setPositiveButton(R.string.fold3ds_quick_resume, null)
            .create()
    }

    private fun runAction(block: () -> Unit) {
        actionTaken = true
        dismiss()
        block()
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!actionTaken) {
            callbacks?.onDashboardDismissedWithoutAction()
        }
    }

    companion object {
        const val TAG = "Fold3DSFusionDashboardDialog"
    }
}
