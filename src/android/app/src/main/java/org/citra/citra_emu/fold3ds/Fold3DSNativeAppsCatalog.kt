// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.DirectoryInitialization

/**
 * Maps every official Nintendo 3DS built-in system application Title ID (across all 7 regions from
 * `src/core/system_titles.cpp`) to its native desktop [Fold3DSHomeItem.AppletKind].
 *
 * Guarantees:
 * 1. The real original Nintendo 3DS HOME Menu ([Fold3DSHomeItem.AppletKind.REAL_HOME_MENU]) and
 *    real original Nintendo 3DS System Settings ([Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS])
 *    are preserved as first-class entries alongside Azahar's real native SettingsActivity
 *    ([Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS]).
 * 2. Whenever official NUS firmware titles are installed in NAND, tapping ANY real 3DS system app
 *    (System Settings, Mii Maker, StreetPass Mii Plaza, Camera, Sound, AR Games, Face Raiders,
 *    Activity Log, Health & Safety, Download Play) boots the REAL official Nintendo 3DS firmware
 *    title directly (at 4x HD resolution inside our 3DS shell) instead of our replica screen!
 * 3. Before NUS download, every desktop app stays clickable & playable with zero dead icons, and
 *    zero duplicate icons ever appear once NUS system files are installed.
 */
object Fold3DSNativeAppsCatalog {

    /** Authentic factory Nintendo 3DS built-in system software list (including Real 3DS HOME Menu). */
    val OFFICIAL_3DS_SYSTEM_APPS: List<Fold3DSHomeItem.AppletKind> = listOf(
        Fold3DSHomeItem.AppletKind.REAL_HOME_MENU,
        Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS,
        Fold3DSHomeItem.AppletKind.CAMERA_3DS,
        Fold3DSHomeItem.AppletKind.SOUND_3DS,
        Fold3DSHomeItem.AppletKind.MII_MAKER,
        Fold3DSHomeItem.AppletKind.MII_PLAZA,
        Fold3DSHomeItem.AppletKind.AR_GAMES,
        Fold3DSHomeItem.AppletKind.FACE_RAIDERS,
        Fold3DSHomeItem.AppletKind.ACTIVITY_LOG,
        Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY,
        Fold3DSHomeItem.AppletKind.HEALTH_SAFETY,
        Fold3DSHomeItem.AppletKind.ESHOP,
        Fold3DSHomeItem.AppletKind.NINTENDO_ZONE
    )

    /** Azahar-RF native tools & real original Azahar settings tiles for the Tools tab. */
    val AZAHAR_TOOL_APPS: List<Fold3DSHomeItem.AppletKind> = listOf(
        Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS,
        Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES,
        Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE,
        Fold3DSHomeItem.AppletKind.GAME_FOLDERS,
        Fold3DSHomeItem.AppletKind.INSTALL_CIA,
        Fold3DSHomeItem.AppletKind.GPU_DRIVER,
        Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS,
        Fold3DSHomeItem.AppletKind.CLASSIC_LIST
    )

    /** Backward-compatible list of desktop native 3DS apps. */
    val FACTORY_DESKTOP_APPS: List<Fold3DSHomeItem.AppletKind> = listOf(
        Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT,
        Fold3DSHomeItem.AppletKind.REAL_HOME_MENU,
        Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS,
        Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS,
        Fold3DSHomeItem.AppletKind.CAMERA_3DS,
        Fold3DSHomeItem.AppletKind.SOUND_3DS,
        Fold3DSHomeItem.AppletKind.MII_MAKER,
        Fold3DSHomeItem.AppletKind.MII_PLAZA,
        Fold3DSHomeItem.AppletKind.AR_GAMES,
        Fold3DSHomeItem.AppletKind.FACE_RAIDERS,
        Fold3DSHomeItem.AppletKind.ACTIVITY_LOG,
        Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY,
        Fold3DSHomeItem.AppletKind.HEALTH_SAFETY,
        Fold3DSHomeItem.AppletKind.ESHOP,
        Fold3DSHomeItem.AppletKind.NINTENDO_ZONE
    )

    // Ordered in Chinese-first region priority (CHN -> TWN -> JPN -> USA -> EUR -> KOR),
    // with New 3DS variants ahead of Old 3DS variants where applicable.
    private val KIND_TO_TITLE_IDS: Map<Fold3DSHomeItem.AppletKind, LongArray> = buildMap {
        fun reg(kind: Fold3DSHomeItem.AppletKind, vararg lows: Long) {
            put(kind, LongArray(lows.size) { i -> 0x0004001000000000L or lows[i] })
        }
        // System Settings (CHN, TWN, JPN, USA, EUR/AUS, KOR)
        reg(Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS, 0x00026000, 0x00028000, 0x00020000, 0x00021000, 0x00022000, 0x00027000)
        // Download Play
        reg(Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY, 0x00026100, 0x00028100, 0x00020100, 0x00021100, 0x00022100, 0x00027100)
        // Activity Log
        reg(Fold3DSHomeItem.AppletKind.ACTIVITY_LOG, 0x00026200, 0x00028200, 0x00020200, 0x00021200, 0x00022200, 0x00027200)
        // Health and Safety Information (CHN/TWN O3DS + N3DS + O3DS)
        reg(Fold3DSHomeItem.AppletKind.HEALTH_SAFETY, 0x00026300, 0x00028300, 0x20020300, 0x20021300, 0x20022300, 0x20027300, 0x00020300, 0x00021300, 0x00022300, 0x00027300)
        // Nintendo 3DS Camera
        reg(Fold3DSHomeItem.AppletKind.CAMERA_3DS, 0x00026400, 0x00028400, 0x00020400, 0x00021400, 0x00022400, 0x00027400)
        // Nintendo 3DS Sound
        reg(Fold3DSHomeItem.AppletKind.SOUND_3DS, 0x00026500, 0x00028500, 0x00020500, 0x00021500, 0x00022500, 0x00027500)
        // Mii Maker
        reg(Fold3DSHomeItem.AppletKind.MII_MAKER, 0x00026700, 0x00028700, 0x00020700, 0x00021700, 0x00022700, 0x00027700)
        // StreetPass Mii Plaza
        reg(Fold3DSHomeItem.AppletKind.MII_PLAZA, 0x00026800, 0x00028800, 0x00020800, 0x00021800, 0x00022800, 0x00027800)
        // Nintendo eShop
        reg(Fold3DSHomeItem.AppletKind.ESHOP, 0x00028900, 0x00020900, 0x00021900, 0x00022900, 0x00027900)
        // Nintendo Zone
        reg(Fold3DSHomeItem.AppletKind.NINTENDO_ZONE, 0x00020B00, 0x00021B00, 0x00022B00)
        // Face Raiders (CHN/TWN + N3DS + O3DS)
        reg(Fold3DSHomeItem.AppletKind.FACE_RAIDERS, 0x00026D00, 0x00028D00, 0x20020D00, 0x20021D00, 0x20022D00, 0x20027D00, 0x00020D00, 0x00021D00, 0x00022D00, 0x00027D00)
        // AR Games
        reg(Fold3DSHomeItem.AppletKind.AR_GAMES, 0x00026E00, 0x00028E00, 0x00020E00, 0x00021E00, 0x00022E00, 0x00027E00)
    }

    private val TITLE_ID_MAP: Map<Long, Fold3DSHomeItem.AppletKind> = buildMap {
        for ((kind, ids) in KIND_TO_TITLE_IDS) {
            for (tid in ids) put(tid, kind)
        }
    }

    /** Returns the native built-in [Fold3DSHomeItem.AppletKind] represented by [titleId], or null. */
    fun appletKindForSystemTitleId(titleId: Long): Fold3DSHomeItem.AppletKind? = TITLE_ID_MAP[titleId]

    /** Finds a matching installed official NUS system [Game] from [games] in Chinese-first priority. */
    fun findInstalledOfficialTitle(games: List<Game>, kind: Fold3DSHomeItem.AppletKind): Game? {
        val ids = KIND_TO_TITLE_IDS[kind] ?: return null
        val byTid = games.associateBy { it.titleId }
        for (tid in ids) {
            byTid[tid]?.let { return it }
        }
        return null
    }

    private val nandPathCache = HashMap<Long, String>()

    /** Clears cached NAND title paths (call on resume & right after NUS system download). */
    fun clearNandCache() {
        synchronized(nandPathCache) {
            nandPathCache.clear()
        }
    }

    /**
     * Resolves the official installed Nintendo 3DS firmware [Game] for [kind] — checking the
     * loaded [games] list first (which carries real SMDH icons & localized titles), then probing
     * NAND via cached [NativeLibrary.getNandTitlePath] so newly downloaded NUS titles are ALWAYS
     * launchable immediately with zero repeated disk-stat overhead while scrolling.
     */
    fun resolveInstalledOfficialGame(
        context: Context,
        games: List<Game>,
        kind: Fold3DSHomeItem.AppletKind
    ): Game? {
        findInstalledOfficialTitle(games, kind)?.let { return it }
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return null
        val ids = KIND_TO_TITLE_IDS[kind] ?: return null
        for (tid in ids) {
            val path = synchronized(nandPathCache) {
                nandPathCache[tid] ?: try {
                    NativeLibrary.getNandTitlePath(tid)
                } catch (_: Throwable) {
                    ""
                }.also { nandPathCache[tid] = it }
            }
            if (path.isNotEmpty()) {
                return Game(
                    valid = true,
                    title = context.getString(kind.titleRes),
                    path = path,
                    titleId = tid,
                    isInstalled = true,
                    isSystemTitle = true,
                    isVisibleSystemTitle = true,
                    filename = ""
                )
            }
        }
        return null
    }

    /**
     * Official Nintendo 3DS firmware apps that should boot DIRECTLY into the real Nintendo 3DS
     * firmware interface whenever official NUS system files are installed on device!
     */
    fun shouldLaunchOfficialDirectly(kind: Fold3DSHomeItem.AppletKind): Boolean = when (kind) {
        Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS,
        Fold3DSHomeItem.AppletKind.MII_MAKER,
        Fold3DSHomeItem.AppletKind.MII_PLAZA,
        Fold3DSHomeItem.AppletKind.AR_GAMES,
        Fold3DSHomeItem.AppletKind.FACE_RAIDERS,
        Fold3DSHomeItem.AppletKind.HEALTH_SAFETY,
        Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY,
        Fold3DSHomeItem.AppletKind.CAMERA_3DS,
        Fold3DSHomeItem.AppletKind.SOUND_3DS,
        Fold3DSHomeItem.AppletKind.ACTIVITY_LOG -> true
        else -> false
    }

    fun supportsOfficialRomLaunch(kind: Fold3DSHomeItem.AppletKind): Boolean =
        shouldLaunchOfficialDirectly(kind) ||
            kind == Fold3DSHomeItem.AppletKind.ESHOP ||
            kind == Fold3DSHomeItem.AppletKind.NINTENDO_ZONE
}
