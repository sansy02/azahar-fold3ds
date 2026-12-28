// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.Log
import org.citra.citra_emu.utils.SystemSaveGame

/**
 * Coordinates the real emulated Nintendo 3DS HOME Menu experience:
 * - Chinese-first region priority (CHN Simplified Chinese -> TWN Traditional Chinese -> others)
 * - Automatic Chinese system language & country configuration via [SystemSaveGame]
 * - Automatic 4x HD default internal resolution (1600x960) written to the HOME Menu's
 *   per-app config so the 3DS OS looks razor-sharp on Z Fold7's 8-inch AMOLED out of the box.
 */
object Fold3DSHomeMenuHelper {
    const val REGION_JPN = 0
    const val REGION_USA = 1
    const val REGION_EUR = 2
    const val REGION_AUS = 3
    const val REGION_CHN = 4
    const val REGION_KOR = 5
    const val REGION_TWN = 6

    const val LANGUAGE_JAPANESE = 0
    const val LANGUAGE_ENGLISH = 1
    const val LANGUAGE_SIMPLIFIED_CHINESE = 6
    const val LANGUAGE_TRADITIONAL_CHINESE = 11

    const val COUNTRY_CHINA: Short = 160
    const val COUNTRY_TAIWAN: Short = 128

    data class InstalledHomeMenu(
        val region: Int,
        val titleId: Long,
        val path: String,
        val displayLabel: String,
        val isChinese: Boolean
    )

    private val REGION_TITLE_IDS = mapOf(
        REGION_JPN to 0x0004003000008202L,
        REGION_USA to 0x0004003000008F02L,
        REGION_EUR to 0x0004003000009802L,
        REGION_AUS to 0x0004003000009802L,
        REGION_CHN to 0x000400300000A102L,
        REGION_KOR to 0x000400300000A902L,
        REGION_TWN to 0x000400300000B102L
    )

    private val ALL_HOME_TITLE_IDS: Set<Long> = REGION_TITLE_IDS.values.toSet()
    private val perGameResCache = HashMap<Long, Int>()

    // Chinese-first priority order
    private val PRIORITY_REGIONS = intArrayOf(
        REGION_CHN,
        REGION_TWN,
        REGION_USA,
        REGION_JPN,
        REGION_EUR,
        REGION_AUS,
        REGION_KOR
    )

    fun titleIdForRegion(region: Int): Long = REGION_TITLE_IDS[region] ?: 0L

    fun isHomeMenuTitleId(titleId: Long): Boolean = titleId in ALL_HOME_TITLE_IDS

    fun regionLabel(context: Context, region: Int): String = when (region) {
        REGION_CHN -> context.getString(R.string.fold3ds_region_chn_label)
        REGION_TWN -> context.getString(R.string.fold3ds_region_twn_label)
        REGION_JPN -> context.getString(R.string.system_region_jpn)
        REGION_USA -> context.getString(R.string.system_region_usa)
        REGION_EUR -> context.getString(R.string.system_region_eur)
        REGION_AUS -> context.getString(R.string.system_region_aus)
        REGION_KOR -> context.getString(R.string.system_region_kor)
        else -> "3DS"
    }

    fun findAllInstalledHomeMenus(context: Context): List<InstalledHomeMenu> {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return emptyList()
        val results = mutableListOf<InstalledHomeMenu>()
        val seenPaths = HashSet<String>()
        for (region in PRIORITY_REGIONS) {
            val path = try {
                NativeLibrary.getHomeMenuPath(region)
            } catch (_: Throwable) {
                ""
            }
            if (path.isNotEmpty() && seenPaths.add(path)) {
                results.add(
                    InstalledHomeMenu(
                        region = region,
                        titleId = titleIdForRegion(region),
                        path = path,
                        displayLabel = regionLabel(context, region),
                        isChinese = region == REGION_CHN || region == REGION_TWN
                    )
                )
            }
        }
        return results
    }

    fun findBestInstalledHomeMenu(context: Context): InstalledHomeMenu? =
        findAllInstalledHomeMenus(context).firstOrNull()

    fun findInstalledByGame(context: Context, game: Game?): InstalledHomeMenu? {
        if (game == null) return null
        val all = findAllInstalledHomeMenus(context)
        return all.firstOrNull {
            (game.titleId != 0L && it.titleId == game.titleId) ||
                (game.path.isNotEmpty() && it.path == game.path)
        }
    }

    fun isRealHomeMenu(context: Context, game: Game?): Boolean {
        if (game == null) return false
        if (game.titleId != 0L && isHomeMenuTitleId(game.titleId)) return true
        return findInstalledByGame(context, game) != null
    }

    fun createHomeMenuGame(context: Context, menu: InstalledHomeMenu): Game = Game(
        valid = true,
        title = context.getString(R.string.fold3ds_real_home_title_with_region, menu.displayLabel),
        path = menu.path,
        titleId = menu.titleId,
        isInstalled = false,
        isSystemTitle = true,
        isVisibleSystemTitle = true,
        filename = ""
    )

    /**
     * One-time default initialization on Z Fold7: sets default global internal resolution to 4x
     * (16 quarters -> resolution_factor=4) and defaults emulated system language to Simplified
     * Chinese when running on Chinese locale, without ever overwriting user changes later.
     */
    fun ensureFirstLaunch4xAndChineseDefaults(context: Context) {
        if (Fold3DSPreferences.isDefault4xApplied(context)) return
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        try {
            val settings = CitraSettings.activeSettings
            val targetScale = Fold3DSPreferences.getHomeMenuResolutionScale(context)
            val quarters = targetScale * 4
            // Only bump if still at stock 1x (4 quarters) or unset
            if (settings.getGlobalOrNull(IntSetting.RESOLUTION_FACTOR) == null ||
                settings.getGlobalOrDefault(IntSetting.RESOLUTION_FACTOR) <= 4
            ) {
                settings.setGlobal(IntSetting.RESOLUTION_FACTOR, quarters)
                SettingsFile.saveSetting(IntSetting.RESOLUTION_FACTOR, settings)
            }
            if (Fold3DSPreferences.isPreferChineseHomeMenu(context)) {
                SystemSaveGame.load()
                SystemSaveGame.setSystemLanguage(LANGUAGE_SIMPLIFIED_CHINESE)
                SystemSaveGame.setCountryCode(COUNTRY_CHINA)
                SystemSaveGame.save()
            }
            // Show genuine installed 3DS system apps (Mii Maker, Face Raiders, AR Games,
            // StreetPass Mii Plaza, Camera, Sound, Activity Log, Download Play) on our desktop!
            PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext).edit {
                putBoolean(CitraSettings.PREF_SHOW_HOME_APPS, true)
            }
            Fold3DSPreferences.setDefault4xApplied(context, true)
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to apply first-launch defaults: ${e.message}")
        }
    }

    /**
     * Ensures the real 3DS HOME Menu boots with:
     * 1. Default 4x internal resolution (configurable 1x..6x via [Fold3DSPreferences])
     * 2. Chinese system language & country when CHN/TWN is used (and auto-select region)
     */
    fun applyHomeMenuLaunchDefaults(context: Context, menu: InstalledHomeMenu) {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return

        // 1. Write HOME Menu per-app resolution (default 4x = 16 quarters)
        val scale = Fold3DSPreferences.getHomeMenuResolutionScale(context)
        writeHomeMenuResolutionOverride(menu.titleId, scale)

        // 2. Configure Chinese language & country for CHN / TWN system menus
        try {
            if (Fold3DSPreferences.isPreferChineseHomeMenu(context)) {
                SystemSaveGame.load()
                when (menu.region) {
                    REGION_CHN -> {
                        SystemSaveGame.setSystemLanguage(LANGUAGE_SIMPLIFIED_CHINESE)
                        SystemSaveGame.setCountryCode(COUNTRY_CHINA)
                        SystemSaveGame.save()
                    }
                    REGION_TWN -> {
                        SystemSaveGame.setSystemLanguage(LANGUAGE_TRADITIONAL_CHINESE)
                        SystemSaveGame.setCountryCode(COUNTRY_TAIWAN)
                        SystemSaveGame.save()
                    }
                }
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to update SystemSaveGame: ${e.message}")
        }

        // 3. Ensure Emulated Region is Auto-Select (-1) so CHN/TWN HOME Menu isn't overridden
        try {
            val settings = CitraSettings.activeSettings
            if (settings.get(IntSetting.EMULATED_REGION) != -1 &&
                (menu.region == REGION_CHN || menu.region == REGION_TWN)
            ) {
                settings.setGlobal(IntSetting.EMULATED_REGION, -1)
                SettingsFile.saveSetting(IntSetting.EMULATED_REGION, settings)
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to ensure auto region: ${e.message}")
        }
    }

    /**
     * Prepares an official Nintendo 3DS system title (e.g. System Settings, Mii Maker, Camera,
     * Sound, Activity Log, AR Games, Face Raiders) for direct launch: ensures Auto-Select region
     * (-1) so CHN/TWN/JPN/USA NAND titles boot cleanly at the user's preferred HD resolution.
     */
    fun applySystemTitleLaunchDefaults(context: Context, game: Game) {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        try {
            val settings = CitraSettings.activeSettings
            if (settings.get(IntSetting.EMULATED_REGION) != -1) {
                settings.setGlobal(IntSetting.EMULATED_REGION, -1)
                SettingsFile.saveSetting(IntSetting.EMULATED_REGION, settings)
            }
            if (game.titleId != 0L && getPerGameResolutionScale(game.titleId) == 0) {
                writeHomeMenuResolutionOverride(
                    game.titleId,
                    Fold3DSPreferences.getHomeMenuResolutionScale(context)
                )
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to prepare system title launch: ${e.message}")
        }
    }

    /**
     * Writes [scale]x internal resolution to the per-app INI of [titleId] (where 1x = 4 quarters,
     * so 4x = 16 quarters -> `resolution_factor=4` on disk) and keeps bottom screen synced (`0`).
     */
    fun writeHomeMenuResolutionOverride(titleId: Long, scale: Int) {
        if (titleId == 0L || !DirectoryInitialization.areCitraDirectoriesReady()) return
        val clamped = scale.coerceIn(1, 6)
        val quarters = clamped * 4
        val gameId = String.format("%016X", titleId)
        try {
            val temp = CitraSettings()
            SettingsFile.loadGlobalSettings(temp)
            SettingsFile.loadCustomSettings(temp, gameId)
            val changed = !temp.hasOverride(IntSetting.RESOLUTION_FACTOR) ||
                temp.get(IntSetting.RESOLUTION_FACTOR) != quarters ||
                !temp.hasOverride(IntSetting.BOTTOM_RESOLUTION_FACTOR) ||
                temp.get(IntSetting.BOTTOM_RESOLUTION_FACTOR) != 0
            if (changed) {
                temp.setOverride(IntSetting.RESOLUTION_FACTOR, quarters)
                temp.setOverride(IntSetting.BOTTOM_RESOLUTION_FACTOR, 0)
                SettingsFile.saveCustomFile(temp)
            }
            // Also update activeSettings if currently pointing at this HOME Menu
            if (CitraSettings.activeSettings.gameId == gameId) {
                CitraSettings.activeSettings.setOverride(IntSetting.RESOLUTION_FACTOR, quarters)
                CitraSettings.activeSettings.setOverride(IntSetting.BOTTOM_RESOLUTION_FACTOR, 0)
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to write 4x override: ${e.message}")
        }
    }

    /**
     * Returns the per-game resolution scale (1..6) for [titleId], or `0` if inheriting global.
     */
    fun getPerGameResolutionScale(titleId: Long): Int {
        if (titleId == 0L || !DirectoryInitialization.areCitraDirectoriesReady()) return 0
        perGameResCache[titleId]?.let { return it }
        val gameId = String.format("%016X", titleId)
        val result = try {
            val temp = CitraSettings()
            SettingsFile.loadGlobalSettings(temp)
            SettingsFile.loadCustomSettings(temp, gameId)
            if (temp.hasOverride(IntSetting.RESOLUTION_FACTOR)) {
                (temp.get(IntSetting.RESOLUTION_FACTOR) / 4).coerceIn(1, 6)
            } else {
                0
            }
        } catch (_: Throwable) {
            0
        }
        perGameResCache[titleId] = result
        return result
    }

    /**
     * Sets a per-game internal resolution override (`1..6`), or clears it to inherit global (`0`).
     */
    fun setPerGameResolutionScale(titleId: Long, scaleOrZeroForGlobal: Int) {
        if (titleId == 0L || !DirectoryInitialization.areCitraDirectoriesReady()) return
        val gameId = String.format("%016X", titleId)
        try {
            val temp = CitraSettings()
            SettingsFile.loadGlobalSettings(temp)
            SettingsFile.loadCustomSettings(temp, gameId)
            val normalized = if (scaleOrZeroForGlobal <= 0) 0 else scaleOrZeroForGlobal.coerceIn(1, 6)
            if (normalized == 0) {
                temp.clearOverride(IntSetting.RESOLUTION_FACTOR)
                temp.clearOverride(IntSetting.BOTTOM_RESOLUTION_FACTOR)
            } else {
                val quarters = normalized * 4
                temp.setOverride(IntSetting.RESOLUTION_FACTOR, quarters)
                temp.setOverride(IntSetting.BOTTOM_RESOLUTION_FACTOR, 0)
            }
            SettingsFile.saveCustomFile(temp)
            perGameResCache[titleId] = normalized
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to set per-game resolution: ${e.message}")
        }
    }

    /**
     * Live-updates the HOME Menu resolution while running and reloads the renderer settings.
     */
    fun updateRunningHomeMenuResolution(context: Context, titleId: Long, newScale: Int) {
        val clamped = newScale.coerceIn(1, 6)
        Fold3DSPreferences.setHomeMenuResolutionScale(context, clamped)
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        val quarters = clamped * 4
        try {
            if (titleId != 0L && isHomeMenuTitleId(titleId)) {
                writeHomeMenuResolutionOverride(titleId, clamped)
            } else {
                val settings = CitraSettings.activeSettings
                settings.setByCurrentState(IntSetting.RESOLUTION_FACTOR, quarters)
                settings.setByCurrentState(IntSetting.BOTTOM_RESOLUTION_FACTOR, 0)
                SettingsFile.saveSetting(IntSetting.RESOLUTION_FACTOR, settings)
                SettingsFile.saveSetting(IntSetting.BOTTOM_RESOLUTION_FACTOR, settings)
            }
            NativeLibrary.reloadSettings()
        } catch (e: Throwable) {
            Log.error("[Fold3DSHomeMenuHelper] Failed to reload resolution: ${e.message}")
        }
    }

    /**
     * Called right after NUS system files finish downloading: configures Chinese defaults and
     * pre-writes 4x resolution for every installed HOME Menu.
     */
    fun onSystemFilesDownloaded(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext).edit {
            putBoolean(CitraSettings.PREF_SHOW_HOME_APPS, true)
        }
        Fold3DSNativeAppsCatalog.clearNandCache()
        // Automatically extract official Nintendo 3DS BGM tracks (.bcstm/.bcwav) from downloaded NAND!
        Fold3DSBgmEngine.extractOfficialBgmsAsync(context, forceRescan = true)
        val installed = findAllInstalledHomeMenus(context)
        val best = installed.firstOrNull() ?: return
        for (menu in installed) {
            writeHomeMenuResolutionOverride(
                menu.titleId,
                Fold3DSPreferences.getHomeMenuResolutionScale(context)
            )
        }
        applyHomeMenuLaunchDefaults(context, best)
    }

    /** Returns official NUS title IDs for Simplified Chinese (CHN) 3DS system files. */
    fun getChineseSystemTitleIds(): LongArray = NativeLibrary.getSystemTitleIds(6, REGION_CHN)

    /** Returns official NUS title IDs for Traditional Chinese (TWN) 3DS system files. */
    fun getTraditionalChineseSystemTitleIds(): LongArray =
        NativeLibrary.getSystemTitleIds(6, REGION_TWN)
}
