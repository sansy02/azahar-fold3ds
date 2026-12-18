// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.citra.citra_emu.BuildConfig
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsSystemSettingsBinding
import org.citra.citra_emu.dialogs.NetPlayDialog
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.ui.SettingsActivity
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.GpuDriverHelper
import org.citra.citra_emu.utils.SystemSaveGame

/**
 * Authentic Nintendo 3DS 5-Panel System Settings Hub (本体设置 · 5 宫格面板).
 *
 * Unifies genuine [SystemSaveGame] console profile/language/audio/MAC management, Fold3DS shell
 * & display preferences, NUS / CIA / ROM Data Management, and deep links into Azahar RF settings
 * inside a single 3DS-native hub.
 */
class Fold3DSSystemSettingsDialogFragment : DialogFragment() {

    interface HostCallbacks {
        fun onOpenGameFolders()
        fun onOpenInstallCia()
        fun onOpenDownloadSystemFiles()
        fun onOpenManageSystemFiles()
        fun onOpenGpuDriverManager()
        fun onOpenShellSettings()
        fun onOpenClassicListMode()
        fun onDisplayPrefsChanged()
    }

    private var _binding: DialogFold3dsSystemSettingsBinding? = null
    private val binding get() = _binding!!

    var hostCallbacks: HostCallbacks? = null
    var onClosedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsSystemSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { win ->
            val maxW = (resources.displayMetrics.widthPixels * 0.94f).toInt()
            win.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
            win.setBackgroundDrawableResource(android.R.color.transparent)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        Fold3DSSoundEffects.ensureInitialized(ctx)

        val dp = resources.displayMetrics.density
        binding.root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#F1F5F9"))
            cornerRadius = 18f * dp
            setStroke((2f * dp).toInt(), Color.parseColor("#94A3B8"))
        }

        stylePanel(binding.panelSysInternet, "#0EA5E9", "#0284C7", dp)
        stylePanel(binding.panelSysParental, "#F97316", "#EA580C", dp)
        stylePanel(binding.panelSysData, "#10B981", "#047857", dp)
        stylePanel(binding.panelSysShell, "#8B5CF6", "#6D28D9", dp)
        stylePanel(binding.panelSysOther, "#475569", "#1E293B", dp)

        binding.btnSyssetClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.panelSysInternet.setOnClickListener {
            animatePress(it)
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            showInternetPanel()
        }
        binding.panelSysParental.setOnClickListener {
            animatePress(it)
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            showParentalAndDisplayPanel()
        }
        binding.panelSysData.setOnClickListener {
            animatePress(it)
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            showDataManagementPanel()
        }
        binding.panelSysShell.setOnClickListener {
            animatePress(it)
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            showShellAndPerformancePanel()
        }
        binding.panelSysOther.setOnClickListener {
            animatePress(it)
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            showOtherSettingsPanel()
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnSyssetClose,
            binding.panelSysInternet,
            binding.panelSysParental,
            binding.panelSysData,
            binding.panelSysShell,
            binding.panelSysOther,
            downScale = 0.94f
        )

        refreshVersionBanner()
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
        Fold3DSAnimationUtils.animateWakeStagger(
            listOf(
                binding.panelSysInternet,
                binding.panelSysParental,
                binding.panelSysData,
                binding.panelSysShell,
                binding.panelSysOther
            ),
            baseDelayMs = 60L,
            stepDelayMs = 36L
        )
    }

    private fun stylePanel(v: View, startHex: String, endHex: String, dp: Float) {
        v.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor(startHex), Color.parseColor(endHex))
        ).apply {
            cornerRadius = 14f * dp
            setStroke((1.5f * dp).toInt(), Color.argb(90, 255, 255, 255))
        }
    }

    private fun animatePress(v: View) {
        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(65L).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
        }.start()
    }

    private fun refreshVersionBanner() {
        val nick = Fold3DSFriendsStore.getMyNickname()
        val scale = Fold3DSPreferences.getHomeMenuResolutionScale(requireContext())
        binding.textSyssetVersion.text =
            "Ver. 11.17.0-50C · Fold3DS v0.9.1 · $nick · ${scale}×"
    }

    // ==================== PANEL 1: INTERNET & NETPLAY ====================

    private fun showInternetPanel() {
        val ctx = requireContext()
        val mac = readSystemMac()
        val options = arrayOf(
            getString(R.string.fold3ds_sysset_net_rooms),
            getString(R.string.fold3ds_sysset_net_azahar),
            getString(R.string.fold3ds_sysset_net_mac_info, mac),
            getString(R.string.fold3ds_sysset_net_regen_mac)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_panel_internet)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        try {
                            NetPlayDialog(ctx).show()
                        } catch (_: Throwable) {
                        }
                    }
                    1 -> SettingsActivity.launch(ctx, CitraSettings.SECTION_NETWORK, "", "")
                    2 -> Toast.makeText(ctx, "MAC: $mac", Toast.LENGTH_LONG).show()
                    3 -> {
                        if (DirectoryInitialization.areCitraDirectoriesReady()) {
                            try {
                                SystemSaveGame.load()
                                SystemSaveGame.regenerateMac()
                                SystemSaveGame.save()
                                Toast.makeText(
                                    ctx,
                                    getString(R.string.fold3ds_sysset_mac_regenerated, readSystemMac()),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== PANEL 2: PARENTAL & DISPLAY GUARD ====================

    private fun showParentalAndDisplayPanel() {
        val ctx = requireContext()
        val bright = Fold3DSPreferences.getHomeBrightnessLevel(ctx)
        val powerSave = Fold3DSPreferences.isPowerSavingMode(ctx)
        val autoHidePad = Fold3DSPreferences.isAutoHideControlsForGamepad(ctx)
        val micSpin = Fold3DSPreferences.isMicSpinEnabled(ctx)
        val sfx = Fold3DSPreferences.isSoundEffectsEnabled(ctx)

        val brightStr = if (bright == 0) {
            getString(R.string.fold3ds_brightness_auto)
        } else {
            getString(R.string.fold3ds_brightness_level, bright)
        }
        val onOff = { v: Boolean -> getString(if (v) R.string.fold3ds_state_on else R.string.fold3ds_state_off) }

        val items = arrayOf(
            getString(R.string.fold3ds_home_setting_brightness, brightStr),
            "${getString(R.string.fold3ds_sysset_powersave_label)}：${onOff(powerSave)}",
            "${getString(R.string.fold3ds_settings_auto_hide_gamepad)}：${onOff(autoHidePad)}",
            "${getString(R.string.fold3ds_settings_mic_spin)}：${onOff(micSpin)}",
            "${getString(R.string.fold3ds_settings_sound_effects)}：${onOff(sfx)}"
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_panel_parental)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val next = (bright + 1) % 6
                        Fold3DSPreferences.setHomeBrightnessLevel(ctx, next)
                    }
                    1 -> Fold3DSPreferences.setPowerSavingMode(ctx, !powerSave)
                    2 -> Fold3DSPreferences.setAutoHideControlsForGamepad(ctx, !autoHidePad)
                    3 -> Fold3DSPreferences.setMicSpinEnabled(ctx, !micSpin)
                    4 -> Fold3DSPreferences.setSoundEffectsEnabled(ctx, !sfx)
                }
                Fold3DSSoundEffects.playCursorMove(ctx)
                hostCallbacks?.onDisplayPrefsChanged()
                showParentalAndDisplayPanel()
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    // ==================== PANEL 3: DATA MANAGEMENT ====================

    private fun showDataManagementPanel() {
        val ctx = requireContext()
        val items = arrayOf(
            getString(R.string.fold3ds_applet_game_folders),
            getString(R.string.fold3ds_applet_install_cia),
            getString(R.string.fold3ds_applet_download_sys),
            getString(R.string.fold3ds_applet_system_manage),
            getString(R.string.fold3ds_sysset_data_core_settings)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_panel_data)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        dismiss()
                        hostCallbacks?.onOpenGameFolders()
                    }
                    1 -> {
                        dismiss()
                        hostCallbacks?.onOpenInstallCia()
                    }
                    2 -> {
                        dismiss()
                        hostCallbacks?.onOpenDownloadSystemFiles()
                    }
                    3 -> {
                        dismiss()
                        hostCallbacks?.onOpenManageSystemFiles()
                    }
                    4 -> SettingsActivity.launch(ctx, CitraSettings.SECTION_CORE, "", "")
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== PANEL 4: SHELL, CONTROLS & GPU ====================

    private fun showShellAndPerformancePanel() {
        val ctx = requireContext()
        val entries = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_applet_shell_settings) to {
                dismiss()
                hostCallbacks?.onOpenShellSettings()
            },
            getString(R.string.fold3ds_sysset_graphics_rf) to {
                SettingsActivity.launch(ctx, CitraSettings.SECTION_RENDERER, "", "")
            },
            getString(R.string.fold3ds_sysset_controls_map) to {
                SettingsActivity.launch(ctx, CitraSettings.SECTION_CONTROLS, "", "")
            },
            getString(R.string.fold3ds_sysset_layout_screen) to {
                SettingsActivity.launch(ctx, CitraSettings.SECTION_LAYOUT, "", "")
            }
        )
        if (GpuDriverHelper.supportsCustomDriverLoading()) {
            entries.add(
                1,
                getString(R.string.fold3ds_applet_gpu_driver) to {
                    dismiss()
                    hostCallbacks?.onOpenGpuDriverManager()
                }
            )
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_panel_shell)
            .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                entries[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== PANEL 5: OTHER SETTINGS (REAL SYSTEM PROFILE + AZAHAR) ====================

    private fun showOtherSettingsPanel() {
        val ctx = requireContext()
        val items = arrayOf(
            getString(R.string.fold3ds_sysset_other_profile),
            getString(R.string.fold3ds_sysset_other_language),
            getString(R.string.fold3ds_sysset_other_sound_mode),
            getString(R.string.fold3ds_sysset_other_azahar_all),
            getString(R.string.fold3ds_sysset_other_audio_cam),
            getString(R.string.fold3ds_sysset_other_console_id),
            getString(R.string.fold3ds_sysset_other_about),
            getString(R.string.fold3ds_applet_classic_list)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_panel_other)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showEditProfileDialog()
                    1 -> showSystemLanguagePicker()
                    2 -> showSoundOutputModePicker()
                    3 -> SettingsActivity.launch(ctx, SettingsFile.FILE_NAME_CONFIG, "", "")
                    4 -> SettingsActivity.launch(ctx, CitraSettings.SECTION_AUDIO, "", "")
                    5 -> showConsoleIdDialog()
                    6 -> showAboutConsoleDialog()
                    7 -> {
                        dismiss()
                        hostCallbacks?.onOpenClassicListMode()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showEditProfileDialog() {
        val ctx = requireContext()
        if (!DirectoryInitialization.areCitraDirectoriesReady()) {
            Toast.makeText(ctx, R.string.fold3ds_sysset_not_ready_toast, Toast.LENGTH_SHORT).show()
            return
        }
        var curName = "Fold3DS"
        var curMonth = 1
        var curDay = 1
        try {
            SystemSaveGame.load()
            curName = SystemSaveGame.getUsername().ifBlank { "Fold3DS" }
            val bd = SystemSaveGame.getBirthday()
            if (bd.size >= 2) {
                curMonth = bd[0].toInt().coerceIn(1, 12)
                curDay = bd[1].toInt().coerceIn(1, 31)
            }
        } catch (_: Throwable) {
        }

        val dp = resources.displayMetrics.density
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        }
        val nameEdit = EditText(ctx).apply {
            setText(curName)
            hint = getString(R.string.fold3ds_sysset_profile_name_hint)
            isSingleLine = true
        }
        val bdayEdit = EditText(ctx).apply {
            setText(String.format("%02d-%02d", curMonth, curDay))
            hint = getString(R.string.fold3ds_sysset_profile_bday_hint)
            isSingleLine = true
        }
        box.addView(nameEdit)
        box.addView(bdayEdit)

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_other_profile)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val newName = nameEdit.text?.toString()?.trim().orEmpty().take(10)
                val bParts = bdayEdit.text?.toString()?.trim().orEmpty().split("-", "/", ".")
                val m = bParts.getOrNull(0)?.toIntOrNull()?.coerceIn(1, 12) ?: curMonth
                val d = bParts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 31) ?: curDay
                try {
                    SystemSaveGame.load()
                    if (newName.isNotEmpty()) SystemSaveGame.setUsername(newName)
                    SystemSaveGame.setBirthday(m.toShort(), d.toShort())
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(ctx)
                    refreshVersionBanner()
                    Toast.makeText(ctx, R.string.fold3ds_sysset_profile_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSystemLanguagePicker() {
        val ctx = requireContext()
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val langs = listOf(
            Fold3DSHomeMenuHelper.LANGUAGE_SIMPLIFIED_CHINESE to "简体中文",
            Fold3DSHomeMenuHelper.LANGUAGE_TRADITIONAL_CHINESE to "繁體中文",
            Fold3DSHomeMenuHelper.LANGUAGE_JAPANESE to "日本語",
            Fold3DSHomeMenuHelper.LANGUAGE_ENGLISH to "English"
        )
        val curLang = try {
            SystemSaveGame.load()
            SystemSaveGame.getSystemLanguage()
        } catch (_: Throwable) {
            Fold3DSHomeMenuHelper.LANGUAGE_SIMPLIFIED_CHINESE
        }
        val checkedIdx = langs.indexOfFirst { it.first == curLang }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_other_language)
            .setSingleChoiceItems(langs.map { it.second }.toTypedArray(), checkedIdx) { dlg, which ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.setSystemLanguage(langs[which].first)
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(ctx)
                    Toast.makeText(ctx, R.string.fold3ds_sysset_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
                dlg.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSoundOutputModePicker() {
        val ctx = requireContext()
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val modes = arrayOf(
            getString(R.string.fold3ds_sound_mode_mono),
            getString(R.string.fold3ds_sound_mode_stereo),
            getString(R.string.fold3ds_sound_mode_surround)
        )
        val cur = try {
            SystemSaveGame.load()
            SystemSaveGame.getSoundOutputMode().coerceIn(0, 2)
        } catch (_: Throwable) {
            1
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_other_sound_mode)
            .setSingleChoiceItems(modes, cur) { dlg, which ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.setSoundOutputMode(which)
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(ctx)
                    Toast.makeText(ctx, R.string.fold3ds_sysset_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
                dlg.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showConsoleIdDialog() {
        val ctx = requireContext()
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val curId = try {
            SystemSaveGame.load()
            String.format("%016X", SystemSaveGame.getConsoleId())
        } catch (_: Throwable) {
            "N/A"
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_other_console_id)
            .setMessage(getString(R.string.fold3ds_sysset_console_id_body, curId, Fold3DSFriendsStore.getMyFriendCode()))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.fold3ds_sysset_regen_console_id) { _, _ ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.regenerateConsoleId()
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(ctx)
                    Toast.makeText(ctx, R.string.fold3ds_sysset_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
            .show()
    }

    private fun showAboutConsoleDialog() {
        val ctx = requireContext()
        val info = getString(
            R.string.fold3ds_sysset_about_body,
            BuildConfig.VERSION_NAME,
            "${Build.MANUFACTURER} ${Build.MODEL}",
            Build.VERSION.RELEASE,
            Fold3DSPreferences.getSkin(ctx).id
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sysset_other_about)
            .setMessage(info)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun readSystemMac(): String {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return "00:00:00:00:00:00"
        return try {
            SystemSaveGame.load()
            SystemSaveGame.getMac().ifBlank { "00:00:00:00:00:00" }
        } catch (_: Throwable) {
            "00:00:00:00:00:00"
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSSystemSettingsDialog"
    }
}
