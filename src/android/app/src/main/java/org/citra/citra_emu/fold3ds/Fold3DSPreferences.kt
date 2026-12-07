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
    private const val KEY_AUTO_BOOT_REAL_HOME = "fold3ds_auto_boot_real_home_v2"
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

    const val ORIENTATION_PORTRAIT = 0
    const val ORIENTATION_AUTO = 1
    const val ORIENTATION_LANDSCAPE = 2

    const val FILTER_ALL = 0
    const val FILTER_GAMES = 1
    const val FILTER_SYSTEM = 2

    /** Process-scoped guard so Auto-Boot Real 3DS HOME Menu only triggers once per app launch. */
    @Volatile
    var autoBootConsumedThisSession: Boolean = false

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

    fun isAutoBootRealHomeMenu(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_BOOT_REAL_HOME, true)

    fun setAutoBootRealHomeMenu(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_AUTO_BOOT_REAL_HOME, enabled) }
    }

    /** Default 4x internal resolution (1600x960) for crisp 3DS HOME Menu on Z Fold7. */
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
        prefs(context).getBoolean(KEY_SHOW_ZL_ZR, false)

    fun setShowZlZr(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_ZL_ZR, show) }
    }

    fun getGridRows(context: Context): Int =
        prefs(context).getInt(KEY_GRID_ROWS, 3).coerceIn(2, 4)

    fun setGridRows(context: Context, rows: Int) {
        prefs(context).edit { putInt(KEY_GRID_ROWS, rows.coerceIn(2, 4)) }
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
}
