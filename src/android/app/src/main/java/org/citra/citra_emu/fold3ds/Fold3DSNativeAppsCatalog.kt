// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import org.citra.citra_emu.model.Game

/**
 * Maps every official Nintendo 3DS built-in system application Title ID (across all 7 regions from
 * `src/core/system_titles.cpp`) to its native desktop [Fold3DSHomeItem.AppletKind].
 *
 * Guarantees:
 * 1. All 13 real factory Nintendo 3DS built-in icons are ALWAYS present, clickable, and playable on
 *    the HOME Menu grid even before downloading NUS system files.
 * 2. After downloading NUS system files, zero duplicate icons ever appear — official installed 3DS
 *    system titles link seamlessly onto their matching native 3DS icons!
 */
object Fold3DSNativeAppsCatalog {

    /** Authentic factory Nintendo 3DS HOME Menu order of built-in pre-installed apps! */
    val FACTORY_DESKTOP_APPS: List<Fold3DSHomeItem.AppletKind> = listOf(
        Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT,
        Fold3DSHomeItem.AppletKind.HEALTH_SAFETY,
        Fold3DSHomeItem.AppletKind.CAMERA_3DS,
        Fold3DSHomeItem.AppletKind.SOUND_3DS,
        Fold3DSHomeItem.AppletKind.MII_MAKER,
        Fold3DSHomeItem.AppletKind.MII_PLAZA,
        Fold3DSHomeItem.AppletKind.ESHOP,
        Fold3DSHomeItem.AppletKind.AR_GAMES,
        Fold3DSHomeItem.AppletKind.FACE_RAIDERS,
        Fold3DSHomeItem.AppletKind.ACTIVITY_LOG,
        Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY,
        Fold3DSHomeItem.AppletKind.NINTENDO_ZONE,
        Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS
    )

    private val TITLE_ID_MAP: Map<Long, Fold3DSHomeItem.AppletKind> = buildMap {
        fun reg(kind: Fold3DSHomeItem.AppletKind, vararg lows: Long) {
            for (low in lows) put(0x0004001000000000L or low, kind)
        }
        // System Settings (JPN, USA, EUR/AUS, CHN, KOR, TWN)
        reg(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS, 0x00020000, 0x00021000, 0x00022000, 0x00026000, 0x00027000, 0x00028000)
        // Download Play
        reg(Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY, 0x00020100, 0x00021100, 0x00022100, 0x00026100, 0x00027100, 0x00028100)
        // Activity Log
        reg(Fold3DSHomeItem.AppletKind.ACTIVITY_LOG, 0x00020200, 0x00021200, 0x00022200, 0x00026200, 0x00027200, 0x00028200)
        // Health and Safety Information (O3DS + N3DS)
        reg(Fold3DSHomeItem.AppletKind.HEALTH_SAFETY, 0x00020300, 0x00021300, 0x00022300, 0x00026300, 0x00027300, 0x00028300, 0x20020300, 0x20021300, 0x20022300, 0x20027300)
        // Nintendo 3DS Camera
        reg(Fold3DSHomeItem.AppletKind.CAMERA_3DS, 0x00020400, 0x00021400, 0x00022400, 0x00026400, 0x00027400, 0x00028400)
        // Nintendo 3DS Sound
        reg(Fold3DSHomeItem.AppletKind.SOUND_3DS, 0x00020500, 0x00021500, 0x00022500, 0x00026500, 0x00027500, 0x00028500)
        // Mii Maker
        reg(Fold3DSHomeItem.AppletKind.MII_MAKER, 0x00020700, 0x00021700, 0x00022700, 0x00026700, 0x00027700, 0x00028700)
        // StreetPass Mii Plaza
        reg(Fold3DSHomeItem.AppletKind.MII_PLAZA, 0x00020800, 0x00021800, 0x00022800, 0x00026800, 0x00027800, 0x00028800)
        // Nintendo eShop
        reg(Fold3DSHomeItem.AppletKind.ESHOP, 0x00020900, 0x00021900, 0x00022900, 0x00027900, 0x00028900)
        // Nintendo Zone
        reg(Fold3DSHomeItem.AppletKind.NINTENDO_ZONE, 0x00020B00, 0x00021B00, 0x00022B00)
        // Face Raiders (O3DS + N3DS)
        reg(Fold3DSHomeItem.AppletKind.FACE_RAIDERS, 0x00020D00, 0x00021D00, 0x00022D00, 0x00026D00, 0x00027D00, 0x00028D00, 0x20020D00, 0x20021D00, 0x20022D00, 0x20027D00)
        // AR Games
        reg(Fold3DSHomeItem.AppletKind.AR_GAMES, 0x00020E00, 0x00021E00, 0x00022E00, 0x00026E00, 0x00027E00, 0x00028E00)
    }

    /** Returns the native built-in [Fold3DSHomeItem.AppletKind] represented by [titleId], or null. */
    fun appletKindForSystemTitleId(titleId: Long): Fold3DSHomeItem.AppletKind? = TITLE_ID_MAP[titleId]

    /** Finds a matching installed official NUS system [Game] for [kind], if downloaded on device. */
    fun findInstalledOfficialTitle(games: List<Game>, kind: Fold3DSHomeItem.AppletKind): Game? =
        games.firstOrNull { TITLE_ID_MAP[it.titleId] == kind }

    /**
     * When the user has downloaded official NUS system files, these built-in 3DS titles can run
     * their authentic official Nintendo 3DS ROM directly (while our built-in dual-screen playable
     * implementation remains instant-ready before NUS download OR selectable anytime via Options!).
     */
    fun supportsOfficialRomLaunch(kind: Fold3DSHomeItem.AppletKind): Boolean = when (kind) {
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
}
