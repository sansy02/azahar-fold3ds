// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * Persistent user preferences for the Azahar Fold 3DS console shell, tactile haptics,
 * and integrated dual-screen 3DS OS frontend.
 */
object Fold3DSPreferences {
    private const val KEY_SHELL_ENABLED = "fold3ds_shell_enabled"
    private const val KEY_FRONTEND_ENABLED = "fold3ds_frontend_enabled"
    private const val KEY_DEFAULT_4X_APPLIED = "fold3ds_default_4x_applied"
    private const val KEY_HOME_MENU_RES_SCALE = "fold3ds_home_menu_res_scale"
    private const val KEY_PREFER_CHINESE_HOME = "fold3ds_prefer_chinese_home"
    private const val KEY_SKIN_ID = "fold3ds_skin_id"
    private const val KEY_HAPTIC_ENABLED = "fold3ds_haptic_enabled"
    private const val KEY_HAPTIC_INTENSITY = "fold3ds_haptic_intensity"
    private const val KEY_HAPTIC_RELEASE_TICK = "fold3ds_haptic_release_tick"
    private const val KEY_HAPTIC_STICK_DETENT = "fold3ds_haptic_stick_detent"
    private const val KEY_SHOULDER_SCALE = "fold3ds_shoulder_scale"
    private const val KEY_CONTROLS_SCALE = "fold3ds_controls_scale"
    private const val KEY_SHOW_C_STICK = "fold3ds_show_c_stick"
    private const val KEY_SHOW_ZL_ZR = "fold3ds_show_zl_zr"
    private const val KEY_GRID_ROWS = "fold3ds_grid_rows"
    private const val KEY_ORIENTATION_MODE = "fold3ds_orientation_mode"
    private const val KEY_HOME_FILTER = "fold3ds_home_filter"
    private const val KEY_SOUND_EFFECTS_ENABLED = "fold3ds_sound_effects_enabled"
    private const val KEY_BGM_ENABLED = "fold3ds_bgm_enabled"
    private const val KEY_AUTO_HIDE_GAMEPAD = "fold3ds_auto_hide_gamepad"
    private const val KEY_HINGE_OFFSET_PCT = "fold3ds_hinge_offset_pct"
    private const val KEY_SHOULDER_OFFSET_PCT = "fold3ds_shoulder_offset_pct"
    private const val KEY_HOME_THEME_ID = "fold3ds_home_theme_id"
    private const val KEY_THEME_SHUFFLE_ENABLED = "fold3ds_theme_shuffle_enabled"
    private const val KEY_THEME_SHUFFLE_IDS = "fold3ds_theme_shuffle_ids"
    private const val KEY_PINNED_GAMES = "fold3ds_pinned_games"
    private const val KEY_HOME_SORT_MODE = "fold3ds_home_sort_mode"
    private const val KEY_MIC_SPIN_ENABLED = "fold3ds_mic_spin_enabled"
    private const val KEY_HOME_BRIGHTNESS_LEVEL = "fold3ds_home_brightness_level"
    private const val KEY_POWER_SAVING_MODE = "fold3ds_power_saving_mode"

    const val ORIENTATION_PORTRAIT = 0
    const val ORIENTATION_AUTO = 1
    const val ORIENTATION_LANDSCAPE = 2

    const val FILTER_ALL = 0
    const val FILTER_GAMES = 1
    const val FILTER_SYSTEM = 2
    const val FILTER_TOOLS = 3

    const val SORT_RECENT = 0
    const val SORT_TITLE = 1

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    fun isShellEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHELL_ENABLED, true)

    fun setShellEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHELL_ENABLED, enabled) }
    }

    fun isFrontendEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FRONTEND_ENABLED, true)

    fun setFrontendEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_FRONTEND_ENABLED, enabled) }
    }

    fun isDefault4xApplied(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEFAULT_4X_APPLIED, false)

    fun setDefault4xApplied(context: Context, applied: Boolean) {
        prefs(context).edit { putBoolean(KEY_DEFAULT_4X_APPLIED, applied) }
    }

    /** Default 4x internal resolution (1600x960) on Z Fold7. */
    fun getHomeMenuResolutionScale(context: Context): Int =
        prefs(context).getInt(KEY_HOME_MENU_RES_SCALE, 4).coerceIn(1, 6)

    fun setHomeMenuResolutionScale(context: Context, scale: Int) {
        prefs(context).edit { putInt(KEY_HOME_MENU_RES_SCALE, scale.coerceIn(1, 6)) }
    }

    fun isPreferChineseHomeMenu(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PREFER_CHINESE_HOME, true)

    fun setPreferChineseHomeMenu(context: Context, prefer: Boolean) {
        prefs(context).edit { putBoolean(KEY_PREFER_CHINESE_HOME, prefer) }
    }

    fun getSkin(context: Context): Fold3DSSkin =
        Fold3DSSkin.fromId(prefs(context).getString(KEY_SKIN_ID, Fold3DSSkin.PEARL_WHITE.id))

    fun setSkin(context: Context, skin: Fold3DSSkin) {
        prefs(context).edit { putString(KEY_SKIN_ID, skin.id) }
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_ENABLED, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_HAPTIC_ENABLED, enabled) }
    }

    fun getHapticIntensity(context: Context): Float =
        prefs(context).getFloat(KEY_HAPTIC_INTENSITY, 0.78f).coerceIn(0.0f, 1.0f)

    fun setHapticIntensity(context: Context, intensity: Float) {
        prefs(context).edit { putFloat(KEY_HAPTIC_INTENSITY, intensity.coerceIn(0.0f, 1.0f)) }
    }

    fun isHapticReleaseTickEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_RELEASE_TICK, true)

    fun setHapticReleaseTickEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_HAPTIC_RELEASE_TICK, enabled) }
    }

    fun isHapticStickDetentEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_STICK_DETENT, true)

    fun setHapticStickDetentEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_HAPTIC_STICK_DETENT, enabled) }
    }

    fun getShoulderScale(context: Context): Float =
        prefs(context).getFloat(KEY_SHOULDER_SCALE, 1.0f).coerceIn(0.75f, 1.35f)

    fun setShoulderScale(context: Context, scale: Float) {
        prefs(context).edit { putFloat(KEY_SHOULDER_SCALE, scale.coerceIn(0.75f, 1.35f)) }
    }

    fun getControlsScale(context: Context): Float =
        prefs(context).getFloat(KEY_CONTROLS_SCALE, 1.0f).coerceIn(0.80f, 1.20f)

    fun setControlsScale(context: Context, scale: Float) {
        prefs(context).edit { putFloat(KEY_CONTROLS_SCALE, scale.coerceIn(0.80f, 1.20f)) }
    }

    fun isShowCStick(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_C_STICK, true)

    fun setShowCStick(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_C_STICK, show) }
    }

    fun isShowZlZr(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_ZL_ZR, true)

    fun setShowZlZr(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_ZL_ZR, show) }
    }

    fun getGridRows(context: Context): Int =
        prefs(context).getInt(KEY_GRID_ROWS, 3).coerceIn(1, 6)

    fun setGridRows(context: Context, rows: Int) {
        prefs(context).edit { putInt(KEY_GRID_ROWS, rows.coerceIn(1, 6)) }
    }

    fun getOrientationMode(context: Context): Int =
        prefs(context).getInt(KEY_ORIENTATION_MODE, ORIENTATION_PORTRAIT)

    fun setOrientationMode(context: Context, mode: Int) {
        prefs(context).edit { putInt(KEY_ORIENTATION_MODE, mode) }
    }

    fun toRequestedActivityOrientation(context: Context): Int =
        when (getOrientationMode(context)) {
            ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }

    fun getHomeFilter(context: Context): Int =
        prefs(context).getInt(KEY_HOME_FILTER, FILTER_ALL)

    fun setHomeFilter(context: Context, filter: Int) {
        prefs(context).edit { putInt(KEY_HOME_FILTER, filter) }
    }

    fun isSoundEffectsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SOUND_EFFECTS_ENABLED, true)

    fun setSoundEffectsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SOUND_EFFECTS_ENABLED, enabled) }
    }

    fun isBgmEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BGM_ENABLED, true)

    fun setBgmEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_BGM_ENABLED, enabled) }
    }

    fun isAutoHideControlsForGamepad(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_HIDE_GAMEPAD, true)

    fun setAutoHideControlsForGamepad(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_AUTO_HIDE_GAMEPAD, enabled) }
    }

    /** Vertical fine-tuning offset for the 3DS hinge line (-10..+10 percent of height). */
    fun getHingeOffsetPercent(context: Context): Int =
        prefs(context).getInt(KEY_HINGE_OFFSET_PCT, 0).coerceIn(-10, 10)

    fun setHingeOffsetPercent(context: Context, percent: Int) {
        prefs(context).edit { putInt(KEY_HINGE_OFFSET_PCT, percent.coerceIn(-10, 10)) }
    }

    /** Vertical fine-tuning offset for hinge-mounted L/R pads (-12..+12 percent of height). */
    fun getShoulderOffsetPercent(context: Context): Int =
        prefs(context).getInt(KEY_SHOULDER_OFFSET_PCT, 0).coerceIn(-12, 12)

    fun setShoulderOffsetPercent(context: Context, percent: Int) {
        prefs(context).edit { putInt(KEY_SHOULDER_OFFSET_PCT, percent.coerceIn(-12, 12)) }
    }

    fun getHomeTheme(context: Context): Fold3DSHomeTheme =
        Fold3DSHomeTheme.fromId(prefs(context).getString(KEY_HOME_THEME_ID, Fold3DSHomeTheme.AUTO.id))

    fun setHomeTheme(context: Context, theme: Fold3DSHomeTheme) {
        prefs(context).edit { putString(KEY_HOME_THEME_ID, theme.id) }
    }

    fun getPinnedGameKeys(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_PINNED_GAMES, emptySet())?.toSet() ?: emptySet()

    fun isGamePinned(context: Context, key: String): Boolean =
        getPinnedGameKeys(context).contains(key)

    fun toggleGamePinned(context: Context, key: String): Boolean {
        val next = getPinnedGameKeys(context).toMutableSet()
        val nowPinned = if (next.contains(key)) {
            next.remove(key)
            false
        } else {
            next.add(key)
            true
        }
        prefs(context).edit { putStringSet(KEY_PINNED_GAMES, next) }
        return nowPinned
    }

    fun getHomeSortMode(context: Context): Int =
        prefs(context).getInt(KEY_HOME_SORT_MODE, SORT_RECENT)

    fun setHomeSortMode(context: Context, mode: Int) {
        prefs(context).edit { putInt(KEY_HOME_SORT_MODE, mode) }
    }

    fun isMicSpinEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MIC_SPIN_ENABLED, true)

    fun setMicSpinEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_MIC_SPIN_ENABLED, enabled) }
    }

    /** 0 = Follow Android System brightness; 1..5 = 3DS Brightness levels 1..5. */
    fun getHomeBrightnessLevel(context: Context): Int =
        prefs(context).getInt(KEY_HOME_BRIGHTNESS_LEVEL, 0).coerceIn(0, 5)

    fun setHomeBrightnessLevel(context: Context, level: Int) {
        prefs(context).edit { putInt(KEY_HOME_BRIGHTNESS_LEVEL, level.coerceIn(0, 5)) }
    }

    fun isPowerSavingMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POWER_SAVING_MODE, false)

    fun setPowerSavingMode(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_POWER_SAVING_MODE, enabled) }
    }

    fun isThemeShuffleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_THEME_SHUFFLE_ENABLED, false)

    fun setThemeShuffleEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_THEME_SHUFFLE_ENABLED, enabled) }
    }

    fun getShuffleThemeIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_THEME_SHUFFLE_IDS, emptySet())?.toSet() ?: emptySet()

    fun setShuffleThemeIds(context: Context, ids: Set<String>) {
        prefs(context).edit { putStringSet(KEY_THEME_SHUFFLE_IDS, ids.take(10).toSet()) }
    }

    /** Rotates to a random favorite theme from the Shuffle Favorites pool (up to 10 themes). */
    fun rollNextShuffledTheme(context: Context): Fold3DSHomeTheme? {
        if (!isThemeShuffleEnabled(context)) return null
        val pool = getShuffleThemeIds(context).map { Fold3DSHomeTheme.fromId(it) }.distinct()
        if (pool.isEmpty()) return null
        val current = getHomeTheme(context)
        val candidates = if (pool.size > 1) pool.filter { it != current } else pool
        val picked = candidates.random()
        setHomeTheme(context, picked)
        return picked
    }
}
