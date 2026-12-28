// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import org.citra.citra_emu.BuildConfig
import org.citra.citra_emu.R
import org.citra.citra_emu.dialogs.NetPlayDialog
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.ui.SettingsActivity
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.GpuDriverHelper
import org.citra.citra_emu.utils.SystemSaveGame

/**
 * Renders 1:1 authentic Nintendo 3DS embedded dual-screen views for:
 * 1. HOME Menu Settings (top-left wrench/house tab -> bottom-screen white glossy 3DS sheet with
 *    5-level brightness blocks, power-saving toggle, live theme gallery, BGM/SFX switches,
 *    badges, 8 layouts, screenshots & shell settings while Top Screen previews live!)
 * 2. 5-Panel System Settings Hub (Top Screen: authentic blue 3DS studio with spinning 3D metallic
 *    wrench & "Ver. 11.17.0-50C"; Bottom Screen: iconic 4 big glossy color tiles + wide Other
 *    Settings bar + in-screen sliding subpages with ZERO Android AlertDialogs covering the shell!)
 */
class Fold3DSDualScreenSettingsHost(
    private val context: Context,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onCloseToHome()
        fun onApplyThemeAndDisplay()
        fun onOpenThemeShuffle()
        fun onOpenBadges()
        fun onOpenLayoutSlots()
        fun onOpenScreenshotPicker()
        fun onOpenShellSettings()
        fun onOpenGameFolders()
        fun onOpenInstallCia()
        fun onOpenDownloadSystemFiles()
        fun onOpenManageSystemFiles()
        fun onOpenGpuDriverManager()
        fun onOpenClassicListMode()
        fun onRefreshTopStatus()
        fun onRefreshHomeGrid(selectId: String? = null)
        fun onOpenOfficialBgmManager()
        fun onLaunchRealHomeMenu()
    }

    private val dp: Float get() = context.resources.displayMetrics.density

    private var sysSubPage: Int = SYS_MAIN
    private var sysTopStage: Fold3DS3DBannerStageView? = null
    private var sysTopVerLabel: TextView? = null
    private var homeSubPage: Int = HOME_MAIN // 0=main, 1=themes, 2=badges, 3=layouts
    private var previewBadge: Fold3DSBadge? = null

    // ==================== 1. DUAL-SCREEN HOME MENU SETTINGS ====================

    fun mountHomeSettings() {
        homeSubPage = HOME_MAIN
        previewBadge = null
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        renderHomeSettingsTop()
        renderHomeSettingsBottom()
    }

    private fun renderHomeSettingsTop() {
        topContainer.removeAllViews()
        val theme = Fold3DSPreferences.getHomeTheme(context)
        val skin = Fold3DSPreferences.getSkin(context)
        val isDark = theme.resolveDark(skin)

        val root = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(theme.topGradTop, theme.topGradBot)
            )
        }
        val b = previewBadge
        val stage = Fold3DS3DBannerStageView(context).apply {
            this.isDarkTheme = isDark
            if (homeSubPage == HOME_BADGES && b != null) {
                showcaseBitmap = null
                badgeGlyph = b.symbol
                badgeColor = b.bgStart
                titleText = if (Locale.getDefault().language == "zh") b.nameZh else b.nameEn
                val unlocked = Fold3DSDesktopState.isBadgeUnlocked(context, b.id)
                subtitleText = if (unlocked) {
                    context.getString(R.string.fold3ds_badge_tile_desc)
                } else {
                    "🔒 ${b.coinCost} · ${context.getString(R.string.fold3ds_home_setting_badges, Fold3DSPedometer.getPlayCoins(context))}"
                }
            } else {
                showcaseBitmap = Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS)
                badgeGlyph = null
                titleText = when (homeSubPage) {
                    HOME_THEMES -> context.getString(R.string.fold3ds_home_setting_change_theme)
                    HOME_BADGES -> context.getString(R.string.fold3ds_home_setting_badges, Fold3DSPedometer.getPlayCoins(context))
                    HOME_LAYOUTS -> context.getString(R.string.fold3ds_home_setting_layouts)
                    else -> context.getString(R.string.fold3ds_home_settings_title)
                }
                val bright = Fold3DSPreferences.getHomeBrightnessLevel(context)
                val bStr = if (bright == 0) context.getString(R.string.fold3ds_brightness_auto)
                else context.getString(R.string.fold3ds_brightness_level, bright)
                subtitleText = "${themeName(theme)} · $bStr"
            }
        }
        root.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun renderHomeSettingsBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EEF4FA"))
        }

        // Top gloss bar
        val header = TextView(context).apply {
            text = when (homeSubPage) {
                HOME_THEMES -> context.getString(R.string.fold3ds_home_setting_change_theme)
                HOME_BADGES -> context.getString(R.string.fold3ds_home_setting_badges, Fold3DSPedometer.getPlayCoins(context))
                HOME_LAYOUTS -> context.getString(R.string.fold3ds_home_setting_layouts)
                else -> context.getString(R.string.fold3ds_home_settings_title)
            }
            setTextColor(Color.parseColor("#1E3A5F"))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.WHITE, Color.parseColor("#DCE7F3"))
            )
        }
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
        }

        when (homeSubPage) {
            HOME_THEMES -> buildInlineThemeGrid(list)
            HOME_BADGES -> buildInlineBadgesGrid(list)
            HOME_LAYOUTS -> buildInlineLayoutSlots(list)
            else -> buildHomeSettingsMainRows(list)
        }
        scroll.addView(list)
        root.addView(scroll)

        // Authentic Nintendo 3DS Bottom Return Dock
        val footer = buildBottomReturnDock(
            leftText = if (homeSubPage != HOME_MAIN) context.getString(R.string.fold3ds_back_btn) else context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                Fold3DSSoundEffects.playBackCancel(context)
                if (homeSubPage != HOME_MAIN) {
                    homeSubPage = HOME_MAIN
                    previewBadge = null
                    renderHomeSettingsTop()
                    renderHomeSettingsBottom()
                } else {
                    callbacks.onCloseToHome()
                }
            }
        )
        root.addView(footer)
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Fold3DSAnimationUtils.animatePanelReveal(root, slideDir = if (homeSubPage != HOME_MAIN) 1 else -1)
    }

    private fun buildHomeSettingsMainRows(list: LinearLayout) {
        // Authentic 3DS 5-Segment Brightness Bar + Auto + Power Save!
        val brightCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (7 * dp).toInt())
            background = make3DSCardBg(Color.WHITE, Color.parseColor("#E8F0F8"), Color.parseColor("#9FB7CE"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * dp).toInt()
            }
        }
        val curBright = Fold3DSPreferences.getHomeBrightnessLevel(context)
        val powerSave = Fold3DSPreferences.isPowerSavingMode(context)

        val brightRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bLabels = arrayOf("A", "1", "2", "3", "4", "5")
        for (lvl in 0..5) {
            val active = curBright == lvl
            val btn = TextView(context).apply {
                text = bLabels[lvl]
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else Color.parseColor("#1E3A5F"))
                background = make3DSCardBg(
                    if (active) Color.parseColor("#38BDF8") else Color.WHITE,
                    if (active) Color.parseColor("#0284C7") else Color.parseColor("#DCE7F2"),
                    if (active) Color.parseColor("#0284C7") else Color.parseColor("#9FB7CE"),
                    radiusDp = 7f
                )
                layoutParams = LinearLayout.LayoutParams(0, (26 * dp).toInt(), 1f).apply {
                    marginEnd = if (lvl < 5) (3 * dp).toInt() else 0
                }
                setOnClickListener {
                    Fold3DSSoundEffects.playCursorMove(context)
                    Fold3DSPreferences.setHomeBrightnessLevel(context, lvl)
                    callbacks.onApplyThemeAndDisplay()
                    renderHomeSettingsTop()
                    renderHomeSettingsBottom()
                }
            }
            Fold3DSAnimationUtils.attachJellyPress(btn)
            brightRow.addView(btn)
        }
        val psBtn = TextView(context).apply {
            text = context.getString(R.string.fold3ds_sysset_powersave_label) + ": " +
                context.getString(if (powerSave) R.string.fold3ds_state_on else R.string.fold3ds_state_off)
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (powerSave) Color.parseColor("#047857") else Color.parseColor("#475569"))
            gravity = Gravity.CENTER
            setPadding(0, (5 * dp).toInt(), 0, (2 * dp).toInt())
            setOnClickListener {
                Fold3DSSoundEffects.playCursorMove(context)
                Fold3DSPreferences.setPowerSavingMode(context, !powerSave)
                callbacks.onApplyThemeAndDisplay()
                renderHomeSettingsBottom()
            }
        }
        brightCard.addView(brightRow)
        brightCard.addView(psBtn)
        list.addView(brightCard)

        val bgmOn = Fold3DSPreferences.isBgmEnabled(context)
        val sfxOn = Fold3DSPreferences.isSoundEffectsEnabled(context)
        val onStr = context.getString(R.string.fold3ds_state_on)
        val offStr = context.getString(R.string.fold3ds_state_off)

        add3DSListRow(list, "🎨 " + context.getString(R.string.fold3ds_home_setting_change_theme)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            homeSubPage = HOME_THEMES
            renderHomeSettingsTop()
            renderHomeSettingsBottom()
        }
        add3DSListRow(list, "🔀 " + context.getString(R.string.fold3ds_home_setting_shuffle_theme,
            if (Fold3DSPreferences.isThemeShuffleEnabled(context)) onStr else offStr)) {
            Fold3DSSoundEffects.playCursorMove(context)
            callbacks.onOpenThemeShuffle()
        }
        add3DSListRow(list, "🏅 " + context.getString(R.string.fold3ds_home_setting_badges, Fold3DSPedometer.getPlayCoins(context))) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            homeSubPage = HOME_BADGES
            previewBadge = Fold3DSBadges.ALL.firstOrNull()
            renderHomeSettingsTop()
            renderHomeSettingsBottom()
        }
        add3DSListRow(list, "💾 " + context.getString(R.string.fold3ds_home_setting_layouts)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            homeSubPage = HOME_LAYOUTS
            renderHomeSettingsTop()
            renderHomeSettingsBottom()
        }
        add3DSListRow(list, "🎵 " + context.getString(R.string.fold3ds_home_bgm_toggle, if (bgmOn) onStr else offStr)) {
            val next = !bgmOn
            Fold3DSPreferences.setBgmEnabled(context, next)
            if (next) {
                val dark = Fold3DSPreferences.getHomeTheme(context).resolveDark(Fold3DSPreferences.getSkin(context))
                Fold3DSBgmEngine.start(context, if (dark) Fold3DSBgmEngine.Mode.HOME_DARK else Fold3DSBgmEngine.Mode.HOME_LIGHT)
            } else {
                Fold3DSBgmEngine.stop()
            }
            Fold3DSSoundEffects.playCursorMove(context)
            renderHomeSettingsBottom()
        }
        add3DSListRow(list, "🎼 " + context.getString(R.string.fold3ds_home_official_bgm_btn)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenOfficialBgmManager()
        }
        add3DSListRow(list, "🔊 " + context.getString(R.string.fold3ds_settings_sound_effects) + " · " + if (sfxOn) onStr else offStr) {
            val next = !sfxOn
            Fold3DSPreferences.setSoundEffectsEnabled(context, next)
            if (!next) {
                Fold3DSBgmEngine.stop()
            } else if (Fold3DSPreferences.isBgmEnabled(context)) {
                val dark = Fold3DSPreferences.getHomeTheme(context).resolveDark(Fold3DSPreferences.getSkin(context))
                Fold3DSBgmEngine.start(context, if (dark) Fold3DSBgmEngine.Mode.HOME_DARK else Fold3DSBgmEngine.Mode.HOME_LIGHT)
            }
            renderHomeSettingsBottom()
        }
        add3DSListRow(list, "🏠 " + context.getString(R.string.fold3ds_app_real_home_menu)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onCloseToHome()
            callbacks.onLaunchRealHomeMenu()
        }
        add3DSListRow(list, "⚙️ " + context.getString(R.string.fold3ds_applet_azahar_settings)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            SettingsActivity.launch(context, SettingsFile.FILE_NAME_CONFIG, "", "")
        }
        add3DSListRow(list, "📸 " + context.getString(R.string.fold3ds_home_setting_screenshot)) {
            Fold3DSSoundEffects.playCursorMove(context)
            callbacks.onCloseToHome()
            callbacks.onOpenScreenshotPicker()
        }
        add3DSListRow(list, "🎮 " + context.getString(R.string.fold3ds_applet_shell_settings)) {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenShellSettings()
        }
    }

    private fun buildInlineThemeGrid(list: LinearLayout) {
        val curTheme = Fold3DSPreferences.getHomeTheme(context)
        val themes = Fold3DSHomeTheme.entries
        for (t in themes) {
            val selected = t == curTheme
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (7 * dp).toInt(), (10 * dp).toInt(), (7 * dp).toInt())
                background = make3DSCardBg(
                    if (selected) Color.parseColor("#E0F2FE") else Color.WHITE,
                    if (selected) Color.parseColor("#BAE6FD") else Color.parseColor("#E6EFF8"),
                    if (selected) Color.parseColor("#0284C7") else Color.parseColor("#9FB7CE")
                )
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (5 * dp).toInt()
                }
                setOnClickListener {
                    Fold3DSSoundEffects.playPinToggle(context)
                    Fold3DSPreferences.setHomeTheme(context, t)
                    callbacks.onApplyThemeAndDisplay()
                    renderHomeSettingsTop()
                    renderHomeSettingsBottom()
                }
            }
            val swatch = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(t.topGradTop, t.accentColor)
                ).apply {
                    cornerRadius = 7f * dp
                    setStroke((1.2f * dp).toInt(), Color.parseColor("#94A3B8"))
                }
                layoutParams = LinearLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt()).apply {
                    marginEnd = (8 * dp).toInt()
                }
            }
            val label = TextView(context).apply {
                text = (if (selected) "✓ " else "") + themeName(t)
                textSize = 11.5f
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(Color.parseColor("#18324C"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(swatch)
            row.addView(label)
            Fold3DSAnimationUtils.attachJellyPress(row, downScale = 0.96f)
            list.addView(row)
        }
    }

    private fun buildInlineBadgesGrid(list: LinearLayout) {
        val isZh = Locale.getDefault().language == "zh"
        val badges = Fold3DSBadges.ALL
        var i = 0
        while (i < badges.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (5 * dp).toInt()
                }
            }
            for (col in 0 until 2) {
                val b = badges.getOrNull(i + col)
                if (b == null) {
                    row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                    continue
                }
                val unlocked = Fold3DSDesktopState.isBadgeUnlocked(context, b.id)
                val name = if (isZh) b.nameZh else b.nameEn
                val isPreview = previewBadge?.id == b.id
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((7 * dp).toInt(), (6 * dp).toInt(), (7 * dp).toInt(), (6 * dp).toInt())
                    background = make3DSCardBg(
                        if (isPreview) Color.parseColor("#E0F2FE") else Color.WHITE,
                        if (isPreview) Color.parseColor("#BAE6FD") else Color.parseColor("#E8F0F8"),
                        if (isPreview) Color.parseColor("#0284C7") else Color.parseColor("#9FB7CE"),
                        9f
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (col == 0) marginEnd = (5 * dp).toInt()
                    }
                    setOnClickListener {
                        if (previewBadge?.id != b.id) {
                            previewBadge = b
                            Fold3DSSoundEffects.playCursorMove(context)
                            renderHomeSettingsTop()
                            renderHomeSettingsBottom()
                            return@setOnClickListener
                        }
                        // Second tap unlocks (if locked) and places badge directly on HOME desktop!
                        if (!unlocked) {
                            if (Fold3DSPedometer.spendPlayCoins(context, b.coinCost)) {
                                Fold3DSDesktopState.unlockBadge(context, b.id)
                                Fold3DSSoundEffects.playGiftUnwrap(context)
                                Toast.makeText(context, context.getString(R.string.fold3ds_badge_unlocked_toast, name), Toast.LENGTH_SHORT).show()
                                val placed = Fold3DSDesktopState.placeBadgeOnHome(context, b.id)
                                callbacks.onRefreshHomeGrid(placed.instanceId)
                                callbacks.onCloseToHome()
                            } else {
                                Fold3DSSoundEffects.playBackCancel(context)
                                Toast.makeText(context, context.getString(R.string.fold3ds_badge_need_coins_toast, b.coinCost), Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            val placed = Fold3DSDesktopState.placeBadgeOnHome(context, b.id)
                            Fold3DSSoundEffects.playPinToggle(context)
                            callbacks.onRefreshHomeGrid(placed.instanceId)
                            callbacks.onCloseToHome()
                        }
                    }
                }
                val icon = TextView(context).apply {
                    text = b.symbol
                    textSize = 15f
                    gravity = Gravity.CENTER
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(b.bgStart, b.bgEnd)).apply {
                        cornerRadius = 7f * dp
                    }
                    layoutParams = LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply { marginEnd = (6 * dp).toInt() }
                }
                val txtCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                txtCol.addView(TextView(context).apply {
                    text = name
                    textSize = 10f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#18324C"))
                    maxLines = 1
                })
                txtCol.addView(TextView(context).apply {
                    text = if (unlocked) (if (isPreview) "再点摆放" else "✓ 已解锁") else "🔒 ${b.coinCost}币"
                    textSize = 8.5f
                    setTextColor(if (unlocked) Color.parseColor("#0284C7") else Color.parseColor("#B45309"))
                    maxLines = 1
                })
                card.addView(icon)
                card.addView(txtCol)
                Fold3DSAnimationUtils.attachJellyPress(card, downScale = 0.95f)
                row.addView(card)
            }
            list.addView(row)
            i += 2
        }
    }

    private fun buildInlineLayoutSlots(list: LinearLayout) {
        val saved = Fold3DSDesktopState.listSavedLayouts(context)
        for (slot in 1..Fold3DSDesktopState.MAX_LAYOUT_SLOTS) {
            val snap = saved[slot]
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((8 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt())
                background = make3DSCardBg(Color.WHITE, Color.parseColor("#E6EFF8"), Color.parseColor("#9FB7CE"), 9f)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (5 * dp).toInt()
                }
            }
            val label = TextView(context).apply {
                text = if (snap != null) {
                    context.getString(R.string.fold3ds_layout_slot_occupied, slot, snap.label, snap.gridRows, snap.folders.size)
                } else {
                    context.getString(R.string.fold3ds_layout_slot_empty, slot)
                }
                textSize = 10f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#18324C"))
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            card.addView(label)

            if (snap != null) {
                val loadBtn = makeTinyActionPill(context.getString(R.string.fold3ds_layout_action_load), "#0284C7") {
                    if (Fold3DSDesktopState.loadLayoutFromSlot(context, slot)) {
                        Fold3DSSoundEffects.playConfirmLaunch(context)
                        callbacks.onApplyThemeAndDisplay()
                        callbacks.onRefreshHomeGrid(null)
                        Toast.makeText(context, context.getString(R.string.fold3ds_layout_loaded_toast, slot), Toast.LENGTH_SHORT).show()
                        callbacks.onCloseToHome()
                    }
                }
                card.addView(loadBtn)
            }
            val saveBtn = makeTinyActionPill(context.getString(R.string.fold3ds_layout_action_save), "#10B981") {
                val defName = snap?.label ?: context.getString(R.string.fold3ds_layout_default_name, slot)
                Fold3DSDesktopState.saveCurrentLayoutToSlot(context, slot, defName)
                Fold3DSSoundEffects.playPinToggle(context)
                Toast.makeText(context, context.getString(R.string.fold3ds_layout_saved_toast, slot), Toast.LENGTH_SHORT).show()
                renderHomeSettingsBottom()
            }
            card.addView(saveBtn)
            if (snap != null) {
                val delBtn = makeTinyActionPill("✕", "#EF4444") {
                    Fold3DSDesktopState.deleteLayoutSlot(context, slot)
                    Fold3DSSoundEffects.playBackCancel(context)
                    renderHomeSettingsBottom()
                }
                card.addView(delBtn)
            }
            list.addView(card)
        }
    }

    private fun makeTinyActionPill(txt: String, bgHex: String, onClick: () -> Unit): TextView {
        val tv = TextView(context).apply {
            text = txt
            setTextColor(Color.WHITE)
            textSize = 9.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 6f * dp
            }
            setPadding((7 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (4 * dp).toInt()
            }
            setOnClickListener { onClick() }
        }
        Fold3DSAnimationUtils.attachJellyPress(tv)
        return tv
    }

    // ==================== 2. DUAL-SCREEN 1:1 5-PANEL SYSTEM SETTINGS ====================

    fun mountSystemSettings() {
        sysSubPage = SYS_MAIN
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        Fold3DSBgmEngine.setMode(context, Fold3DSBgmEngine.Mode.SYSTEM_SETTINGS)
        renderSystemSettingsTop()
        renderSystemSettingsBottom()
    }

    fun resetSubPages() {
        homeSubPage = HOME_MAIN
        previewBadge = null
        sysSubPage = SYS_MAIN
        sysTopStage = null
        sysTopVerLabel = null
    }

    fun handleBackButton(): Boolean {
        if (homeSubPage != HOME_MAIN) {
            homeSubPage = HOME_MAIN
            previewBadge = null
            Fold3DSSoundEffects.playBackCancel(context)
            renderHomeSettingsTop()
            renderHomeSettingsBottom()
            return true
        }
        if (sysSubPage != SYS_MAIN) {
            sysSubPage = SYS_MAIN
            Fold3DSSoundEffects.playBackCancel(context)
            updateSystemSettingsTopForPage()
            renderSystemSettingsBottom()
            return true
        }
        return false
    }

    private fun renderSystemSettingsTop() {
        topContainer.removeAllViews()
        val root = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#E6F4FE"),
                    Color.parseColor("#C5E4FA"),
                    Color.parseColor("#A5D3F6")
                )
            )
        }
        val stage = Fold3DS3DBannerStageView(context).apply {
            isDarkTheme = false
            showcaseBitmap = Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS)
            titleText = context.getString(R.string.fold3ds_sysset_title)
            subtitleText = Fold3DSFriendsStore.getMyNickname()
        }
        sysTopStage = stage
        root.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Authentic Nintendo 3DS System Settings bottom-right firmware version stamp!
        val ver = TextView(context).apply {
            text = "Ver. 11.17.0-50C"
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#1D4E89"))
            textSize = 10.5f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }
        sysTopVerLabel = ver
        root.addView(
            ver,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        )
        topContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        updateSystemSettingsTopForPage()
    }

    private fun updateSystemSettingsTopForPage() {
        val stage = sysTopStage ?: return
        val (titleRes, subText) = when (sysSubPage) {
            SYS_INTERNET -> R.string.fold3ds_sysset_panel_internet to "MAC: ${readSystemMac()}"
            SYS_PARENTAL -> R.string.fold3ds_sysset_panel_parental to context.getString(R.string.fold3ds_sysset_panel_parental_sub)
            SYS_DATA -> R.string.fold3ds_sysset_panel_data to context.getString(R.string.fold3ds_sysset_panel_data_sub)
            SYS_SHELL -> R.string.fold3ds_sysset_panel_shell to context.getString(R.string.fold3ds_sysset_panel_shell_sub)
            SYS_OTHER -> R.string.fold3ds_sysset_panel_other to "${Fold3DSFriendsStore.getMyNickname()} · ${Fold3DSFriendsStore.getMyFriendCode()}"
            else -> R.string.fold3ds_sysset_title to "${Fold3DSFriendsStore.getMyNickname()} · Ver. 11.17.0-50C"
        }
        stage.titleText = context.getString(titleRes)
        stage.subtitleText = subText
        stage.triggerItemSwapAnimation()
    }

    private fun renderSystemSettingsBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#EDF6FD"), Color.parseColor("#D6E8F8"))
            )
        }

        if (sysSubPage == SYS_MAIN) {
            // 1:1 Authentic Nintendo 3DS 5-Panel Hub (2x2 Glossy Tiles + Full-Width Other Settings Bar)
            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((7 * dp).toInt(), (7 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }

            val row1 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = (6 * dp).toInt()
                }
            }
            val p1 = makeBig3DSPanel(R.drawable.ic_network, R.string.fold3ds_sysset_panel_internet, "#38BDF8", "#0284C7") {
                openSysSubPage(SYS_INTERNET)
            }
            val p2 = makeBig3DSPanel(R.drawable.ic_lock, R.string.fold3ds_sysset_panel_parental, "#FB923C", "#EA580C") {
                openSysSubPage(SYS_PARENTAL)
            }
            (p1.layoutParams as LinearLayout.LayoutParams).marginEnd = (6 * dp).toInt()
            row1.addView(p1)
            row1.addView(p2)

            val row2 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = (6 * dp).toInt()
                }
            }
            val p3 = makeBig3DSPanel(R.drawable.ic_folder, R.string.fold3ds_sysset_panel_data, "#34D399", "#047857") {
                openSysSubPage(SYS_DATA)
            }
            val p4 = makeBig3DSPanel(R.drawable.ic_controller, R.string.fold3ds_sysset_panel_shell, "#A78BFA", "#6D28D9") {
                openSysSubPage(SYS_SHELL)
            }
            (p3.layoutParams as LinearLayout.LayoutParams).marginEnd = (6 * dp).toInt()
            row2.addView(p3)
            row2.addView(p4)

            // 5th Wide Bar: Other Settings (Glossy Slate 3DS Glass Bar + Crisp Vector Gear!)
            val p5 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = makeGlossy3DSGlassBg(Color.parseColor("#64748B"), Color.parseColor("#334155"), 11f)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * dp).toInt())
                setOnClickListener { openSysSubPage(SYS_OTHER) }
            }
            p5.addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_system_settings))
                setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                layoutParams = LinearLayout.LayoutParams((18 * dp).toInt(), (18 * dp).toInt()).apply { marginEnd = (7 * dp).toInt() }
            })
            p5.addView(TextView(context).apply {
                setText(R.string.fold3ds_sysset_panel_other)
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
            })
            Fold3DSAnimationUtils.attachJellyPress(p1, p2, p3, p4, p5, downScale = 0.94f)

            content.addView(row1)
            content.addView(row2)
            content.addView(p5)
            root.addView(content)
            root.addView(buildBottomReturnDock(context.getString(R.string.fold3ds_back_home_btn)) {
                Fold3DSSoundEffects.playHomeClose(context)
                callbacks.onCloseToHome()
            })
            Fold3DSAnimationUtils.animateWakeStagger(listOf(p1, p2, p3, p4, p5), baseDelayMs = 20L, stepDelayMs = 28L)
        } else {
            val scroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val list = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((8 * dp).toInt(), (7 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            }
            populateSysSubPage(list)
            scroll.addView(list)
            root.addView(scroll)
            root.addView(buildBottomReturnDock(context.getString(R.string.fold3ds_back_btn)) {
                Fold3DSSoundEffects.playBackCancel(context)
                sysSubPage = SYS_MAIN
                updateSystemSettingsTopForPage()
                renderSystemSettingsBottom()
            })
            Fold3DSAnimationUtils.animatePanelReveal(root, slideDir = 1)
        }
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun openSysSubPage(page: Int) {
        Fold3DSSoundEffects.playConfirmLaunch(context)
        sysSubPage = page
        updateSystemSettingsTopForPage()
        renderSystemSettingsBottom()
    }

    private fun populateSysSubPage(list: LinearLayout) {
        when (sysSubPage) {
            SYS_INTERNET -> {
                add3DSListRow(list, "🌐 " + context.getString(R.string.fold3ds_sysset_net_rooms)) {
                    try { NetPlayDialog(context).show() } catch (_: Throwable) {}
                }
                add3DSListRow(list, "⚙️ " + context.getString(R.string.fold3ds_sysset_net_azahar)) {
                    SettingsActivity.launch(context, CitraSettings.SECTION_NETWORK, "", "")
                }
                add3DSListRow(list, "📡 " + context.getString(R.string.fold3ds_sysset_net_mac_info, readSystemMac())) {
                    Toast.makeText(context, "MAC: ${readSystemMac()}", Toast.LENGTH_SHORT).show()
                }
                add3DSListRow(list, "🔄 " + context.getString(R.string.fold3ds_sysset_net_regen_mac)) {
                    if (DirectoryInitialization.areCitraDirectoriesReady()) {
                        try {
                            SystemSaveGame.load()
                            SystemSaveGame.regenerateMac()
                            SystemSaveGame.save()
                            Fold3DSSoundEffects.playPinToggle(context)
                            updateSystemSettingsTopForPage()
                            renderSystemSettingsBottom()
                        } catch (_: Throwable) {}
                    }
                }
            }

            SYS_PARENTAL -> {
                val onOff = { v: Boolean -> context.getString(if (v) R.string.fold3ds_state_on else R.string.fold3ds_state_off) }
                val ps = Fold3DSPreferences.isPowerSavingMode(context)
                val autoHide = Fold3DSPreferences.isAutoHideControlsForGamepad(context)
                val micSpin = Fold3DSPreferences.isMicSpinEnabled(context)
                val bgm = Fold3DSPreferences.isBgmEnabled(context)
                val sfx = Fold3DSPreferences.isSoundEffectsEnabled(context)

                add3DSListRow(list, "${context.getString(R.string.fold3ds_sysset_powersave_label)}：${onOff(ps)}") {
                    Fold3DSPreferences.setPowerSavingMode(context, !ps)
                    callbacks.onApplyThemeAndDisplay()
                    renderSystemSettingsBottom()
                }
                add3DSListRow(list, "${context.getString(R.string.fold3ds_settings_auto_hide_gamepad)}：${onOff(autoHide)}") {
                    Fold3DSPreferences.setAutoHideControlsForGamepad(context, !autoHide)
                    callbacks.onApplyThemeAndDisplay()
                    renderSystemSettingsBottom()
                }
                add3DSListRow(list, "${context.getString(R.string.fold3ds_settings_mic_spin)}：${onOff(micSpin)}") {
                    Fold3DSPreferences.setMicSpinEnabled(context, !micSpin)
                    callbacks.onApplyThemeAndDisplay()
                    renderSystemSettingsBottom()
                }
                add3DSListRow(list, context.getString(R.string.fold3ds_home_bgm_toggle, onOff(bgm))) {
                    Fold3DSPreferences.setBgmEnabled(context, !bgm)
                    if (!bgm) Fold3DSBgmEngine.start(context, Fold3DSBgmEngine.Mode.SYSTEM_SETTINGS) else Fold3DSBgmEngine.stop()
                    renderSystemSettingsBottom()
                }
                add3DSListRow(list, "${context.getString(R.string.fold3ds_settings_sound_effects)}：${onOff(sfx)}") {
                    val next = !sfx
                    Fold3DSPreferences.setSoundEffectsEnabled(context, next)
                    if (!next) {
                        Fold3DSBgmEngine.stop()
                    } else if (Fold3DSPreferences.isBgmEnabled(context)) {
                        Fold3DSBgmEngine.start(context, Fold3DSBgmEngine.Mode.SYSTEM_SETTINGS)
                    }
                    renderSystemSettingsBottom()
                }
            }

            SYS_DATA -> {
                add3DSListRow(list, "📁 " + context.getString(R.string.fold3ds_applet_game_folders)) {
                    callbacks.onOpenGameFolders()
                }
                add3DSListRow(list, "📦 " + context.getString(R.string.fold3ds_applet_install_cia)) {
                    callbacks.onOpenInstallCia()
                }
                add3DSListRow(list, "📥 " + context.getString(R.string.fold3ds_applet_download_sys)) {
                    callbacks.onOpenDownloadSystemFiles()
                }
                add3DSListRow(list, "🗂 " + context.getString(R.string.fold3ds_applet_system_manage)) {
                    callbacks.onOpenManageSystemFiles()
                }
                add3DSListRow(list, "⚙️ " + context.getString(R.string.fold3ds_sysset_data_core_settings)) {
                    SettingsActivity.launch(context, CitraSettings.SECTION_CORE, "", "")
                }
            }

            SYS_SHELL -> {
                add3DSListRow(list, "🎮 " + context.getString(R.string.fold3ds_applet_shell_settings)) {
                    callbacks.onOpenShellSettings()
                }
                if (GpuDriverHelper.supportsCustomDriverLoading()) {
                    add3DSListRow(list, "⚡ " + context.getString(R.string.fold3ds_applet_gpu_driver)) {
                        callbacks.onOpenGpuDriverManager()
                    }
                }
                add3DSListRow(list, "✨ " + context.getString(R.string.fold3ds_sysset_graphics_rf)) {
                    SettingsActivity.launch(context, CitraSettings.SECTION_RENDERER, "", "")
                }
                add3DSListRow(list, "🕹 " + context.getString(R.string.fold3ds_sysset_controls_map)) {
                    SettingsActivity.launch(context, CitraSettings.SECTION_CONTROLS, "", "")
                }
                add3DSListRow(list, "📐 " + context.getString(R.string.fold3ds_sysset_layout_screen)) {
                    SettingsActivity.launch(context, CitraSettings.SECTION_LAYOUT, "", "")
                }
            }

            SYS_OTHER -> {
                add3DSListRow(list, "👤 " + context.getString(R.string.fold3ds_sysset_other_profile)) {
                    showEditProfileDialog()
                }
                add3DSListRow(list, "🈯 " + context.getString(R.string.fold3ds_sysset_other_language)) {
                    showSystemLanguagePicker()
                }
                add3DSListRow(list, "🔊 " + context.getString(R.string.fold3ds_sysset_other_sound_mode)) {
                    showSoundOutputModePicker()
                }
                add3DSListRow(list, "🔧 " + context.getString(R.string.fold3ds_sysset_other_azahar_all)) {
                    SettingsActivity.launch(context, SettingsFile.FILE_NAME_CONFIG, "", "")
                }
                add3DSListRow(list, "🆔 " + context.getString(R.string.fold3ds_sysset_other_console_id)) {
                    showConsoleIdDialog()
                }
                add3DSListRow(list, "ℹ️ " + context.getString(R.string.fold3ds_sysset_other_about)) {
                    showAboutConsoleDialog()
                }
                add3DSListRow(list, "📋 " + context.getString(R.string.fold3ds_applet_classic_list)) {
                    callbacks.onOpenClassicListMode()
                }
            }
        }
    }

    private fun makeBig3DSPanel(iconRes: Int, titleRes: Int, c1: String, c2: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = makeGlossy3DSGlassBg(Color.parseColor(c1), Color.parseColor(c2), 12f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { onClick() }
            addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, iconRes))
                setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                layoutParams = LinearLayout.LayoutParams((27 * dp).toInt(), (27 * dp).toInt())
            })
            addView(TextView(context).apply {
                setText(titleRes)
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), 0)
            })
        }
    }

    /** Two-layer Nintendo 3DS liquid-glass button drawable (base color gradient + upper white gloss shine). */
    private fun makeGlossy3DSGlassBg(topColor: Int, botColor: Int, radiusDp: Float): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, botColor)).apply {
            cornerRadius = radiusDp * dp
            setStroke((1.5f * dp).toInt(), Color.argb(175, 255, 255, 255))
        }
        val gloss = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(128, 255, 255, 255), Color.argb(12, 255, 255, 255))
        ).apply {
            cornerRadii = floatArrayOf(radiusDp * dp, radiusDp * dp, radiusDp * dp, radiusDp * dp, 4f * dp, 4f * dp, 4f * dp, 4f * dp)
        }
        return LayerDrawable(arrayOf(base, gloss)).apply {
            setLayerInset(1, (2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (24 * dp).toInt())
        }
    }

    private fun add3DSListRow(parent: LinearLayout, label: String, onClick: () -> Unit) {
        val row = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#18324C"))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding((11 * dp).toInt(), (9 * dp).toInt(), (11 * dp).toInt(), (9 * dp).toInt())
            background = make3DSCardBg(Color.WHITE, Color.parseColor("#E3EDF7"), Color.parseColor("#9DB6CE"), 9f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (5 * dp).toInt()
            }
            setOnClickListener {
                Fold3DSSoundEffects.playCursorMove(context)
                onClick()
            }
        }
        Fold3DSAnimationUtils.attachJellyPress(row, downScale = 0.96f)
        parent.addView(row)
    }

    private fun buildBottomReturnDock(leftText: String, onLeft: () -> Unit): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.START
            setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val backBtn = TextView(context).apply {
            text = leftText
            setTextColor(Color.parseColor("#1F4060"))
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (27 * dp).toInt())
            setOnClickListener { onLeft() }
        }
        Fold3DSAnimationUtils.attachJellyPress(backBtn)
        dock.addView(backBtn)
        return dock
    }

    private fun make3DSCardBg(top: Int, bot: Int, stroke: Int, radiusDp: Float = 10f): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            cornerRadius = radiusDp * dp
            setStroke((1.2f * dp).toInt(), stroke)
        }

    // ==================== SYSTEM SAVE GAME EDITORS ====================

    private fun showEditProfileDialog() {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) {
            Toast.makeText(context, R.string.fold3ds_sysset_not_ready_toast, Toast.LENGTH_SHORT).show()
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
        } catch (_: Throwable) {}

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        }
        val nameEdit = EditText(context).apply {
            setText(curName)
            hint = context.getString(R.string.fold3ds_sysset_profile_name_hint)
            isSingleLine = true
        }
        val bdayEdit = EditText(context).apply {
            setText(String.format("%02d-%02d", curMonth, curDay))
            hint = context.getString(R.string.fold3ds_sysset_profile_bday_hint)
            isSingleLine = true
        }
        box.addView(nameEdit)
        box.addView(bdayEdit)

        MaterialAlertDialogBuilder(context)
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
                    Fold3DSSoundEffects.playPinToggle(context)
                    updateSystemSettingsTopForPage()
                    Toast.makeText(context, R.string.fold3ds_sysset_profile_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSystemLanguagePicker() {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val langs = listOf(
            Fold3DSHomeMenuHelper.LANGUAGE_SIMPLIFIED_CHINESE to "简体中文",
            Fold3DSHomeMenuHelper.LANGUAGE_TRADITIONAL_CHINESE to "繁體中文",
            Fold3DSHomeMenuHelper.LANGUAGE_JAPANESE to "日本語",
            Fold3DSHomeMenuHelper.LANGUAGE_ENGLISH to "English"
        )
        val cur = try { SystemSaveGame.load(); SystemSaveGame.getSystemLanguage() } catch (_: Throwable) { 6 }
        val checked = langs.indexOfFirst { it.first == cur }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_sysset_other_language)
            .setSingleChoiceItems(langs.map { it.second }.toTypedArray(), checked) { dlg, which ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.setSystemLanguage(langs[which].first)
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(context)
                    Toast.makeText(context, R.string.fold3ds_sysset_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
                dlg.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSoundOutputModePicker() {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val modes = arrayOf(
            context.getString(R.string.fold3ds_sound_mode_mono),
            context.getString(R.string.fold3ds_sound_mode_stereo),
            context.getString(R.string.fold3ds_sound_mode_surround)
        )
        val cur = try { SystemSaveGame.load(); SystemSaveGame.getSoundOutputMode().coerceIn(0, 2) } catch (_: Throwable) { 1 }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_sysset_other_sound_mode)
            .setSingleChoiceItems(modes, cur) { dlg, which ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.setSoundOutputMode(which)
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(context)
                    Toast.makeText(context, R.string.fold3ds_sysset_saved_toast, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
                dlg.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showConsoleIdDialog() {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val curId = try { SystemSaveGame.load(); String.format("%016X", SystemSaveGame.getConsoleId()) } catch (_: Throwable) { "N/A" }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_sysset_other_console_id)
            .setMessage(context.getString(R.string.fold3ds_sysset_console_id_body, curId, Fold3DSFriendsStore.getMyFriendCode()))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.fold3ds_sysset_regen_console_id) { _, _ ->
                try {
                    SystemSaveGame.load()
                    SystemSaveGame.regenerateConsoleId()
                    SystemSaveGame.save()
                    Fold3DSSoundEffects.playPinToggle(context)
                    updateSystemSettingsTopForPage()
                } catch (_: Throwable) {}
            }
            .show()
    }

    private fun showAboutConsoleDialog() {
        val info = context.getString(
            R.string.fold3ds_sysset_about_body,
            BuildConfig.VERSION_NAME,
            "${Build.MANUFACTURER} ${Build.MODEL}",
            Build.VERSION.RELEASE,
            Fold3DSPreferences.getSkin(context).id
        )
        MaterialAlertDialogBuilder(context)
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

    private fun themeName(theme: Fold3DSHomeTheme): String = when (theme) {
        Fold3DSHomeTheme.AUTO -> context.getString(R.string.fold3ds_theme_auto)
        Fold3DSHomeTheme.BASIC_WHITE -> context.getString(R.string.fold3ds_theme_basic_white)
        Fold3DSHomeTheme.BASIC_BLACK -> context.getString(R.string.fold3ds_theme_basic_black)
        Fold3DSHomeTheme.BASIC_RED -> context.getString(R.string.fold3ds_theme_basic_red)
        Fold3DSHomeTheme.BASIC_BLUE -> context.getString(R.string.fold3ds_theme_basic_blue)
        Fold3DSHomeTheme.BASIC_YELLOW -> context.getString(R.string.fold3ds_theme_basic_yellow)
        Fold3DSHomeTheme.BASIC_PINK -> context.getString(R.string.fold3ds_theme_basic_pink)
        Fold3DSHomeTheme.MINT_LEAF -> context.getString(R.string.fold3ds_theme_mint_leaf)
        Fold3DSHomeTheme.CUSTOM_WALLPAPER -> context.getString(R.string.fold3ds_theme_custom_wallpaper)
    }

    companion object {
        private const val HOME_MAIN = 0
        private const val HOME_THEMES = 1
        private const val HOME_BADGES = 2
        private const val HOME_LAYOUTS = 3

        private const val SYS_MAIN = 0
        private const val SYS_INTERNET = 1
        private const val SYS_PARENTAL = 2
        private const val SYS_DATA = 3
        private const val SYS_SHELL = 4
        private const val SYS_OTHER = 5
    }
}
