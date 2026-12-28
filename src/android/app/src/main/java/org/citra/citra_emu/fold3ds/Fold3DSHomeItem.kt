// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.Color
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.citra.citra_emu.R
import org.citra.citra_emu.model.Game

/**
 * Tile items displayed on the integrated dual-screen 3DS OS desktop ([Fold3DSHomeFragment]).
 */
sealed class Fold3DSHomeItem {
    abstract val stableId: String

    data class GameTile(
        val game: Game,
        val isPinned: Boolean = false,
        val isGiftWrapped: Boolean = false
    ) : Fold3DSHomeItem() {
        override val stableId: String = "game:${game.path}:${game.titleId}"
    }

    /** Authentic Nintendo 3DS HOME Menu folder showing 1st character + optional badge. */
    data class FolderTile(
        val folder: Fold3DSFolder,
        val itemCount: Int
    ) : Fold3DSHomeItem() {
        override val stableId: String = folder.id
    }

    /** Collectible decorative 3DS Badge placed directly onto a HOME Menu slot. */
    data class BadgeTile(
        val placed: Fold3DSPlacedBadge,
        val badge: Fold3DSBadge
    ) : Fold3DSHomeItem() {
        override val stableId: String = placed.instanceId
    }

    data class AppletTile(
        val kind: AppletKind,
        val officialGame: Game? = null
    ) : Fold3DSHomeItem() {
        override val stableId: String = "applet:${kind.name}"
    }

    /** Authentic Nintendo 3DS HOME Menu empty dashed placeholder slot. */
    data class EmptySlotTile(val slotIndex: Int) : Fold3DSHomeItem() {
        override val stableId: String = "empty:$slotIndex"
    }

    enum class AppletKind(
        @StringRes val titleRes: Int,
        @StringRes val subtitleRes: Int,
        @DrawableRes val iconRes: Int,
        val badgeText: String,
        val bgStartColor: Int,
        val bgEndColor: Int
    ) {
        REAL_HOME_MENU(
            titleRes = R.string.fold3ds_app_real_home_menu,
            subtitleRes = R.string.fold3ds_app_real_home_menu_desc,
            iconRes = R.drawable.ic_home,
            badgeText = "3DS",
            bgStartColor = Color.parseColor("#38BDF8"),
            bgEndColor = Color.parseColor("#0284C7")
        ),
        SYSTEM_SETTINGS_3DS(
            titleRes = R.string.fold3ds_app_system_settings_3ds,
            subtitleRes = R.string.fold3ds_app_system_settings_3ds_desc,
            iconRes = R.drawable.ic_system_settings,
            badgeText = "SYS",
            bgStartColor = Color.parseColor("#CBD5E1"),
            bgEndColor = Color.parseColor("#64748B")
        ),
        AZAHAR_SETTINGS(
            titleRes = R.string.fold3ds_applet_azahar_settings,
            subtitleRes = R.string.fold3ds_applet_azahar_settings_desc,
            iconRes = R.drawable.ic_settings,
            badgeText = "RF",
            bgStartColor = Color.parseColor("#FB923C"),
            bgEndColor = Color.parseColor("#EA580C")
        ),
        DOWNLOAD_SYSTEM_FILES(
            titleRes = R.string.fold3ds_applet_download_sys,
            subtitleRes = R.string.fold3ds_applet_download_sys_desc,
            iconRes = R.drawable.ic_system_update,
            badgeText = "NUS",
            bgStartColor = Color.parseColor("#0EA5E9"),
            bgEndColor = Color.parseColor("#0284C7")
        ),
        SHELL_AND_HAPTICS(
            titleRes = R.string.fold3ds_applet_shell_settings,
            subtitleRes = R.string.fold3ds_applet_shell_settings_desc,
            iconRes = R.drawable.ic_palette,
            badgeText = "3DS",
            bgStartColor = Color.parseColor("#14B8A6"),
            bgEndColor = Color.parseColor("#0F766E")
        ),
        GPU_DRIVER(
            titleRes = R.string.fold3ds_applet_gpu_driver,
            subtitleRes = R.string.fold3ds_applet_gpu_driver_desc,
            iconRes = R.drawable.ic_install_driver,
            badgeText = "GPU",
            bgStartColor = Color.parseColor("#8B5CF6"),
            bgEndColor = Color.parseColor("#6D28D9")
        ),
        GAME_FOLDERS(
            titleRes = R.string.fold3ds_applet_game_folders,
            subtitleRes = R.string.fold3ds_applet_game_folders_desc,
            iconRes = R.drawable.ic_folder,
            badgeText = "ROM",
            bgStartColor = Color.parseColor("#F59E0B"),
            bgEndColor = Color.parseColor("#D97706")
        ),
        INSTALL_CIA(
            titleRes = R.string.fold3ds_applet_install_cia,
            subtitleRes = R.string.fold3ds_applet_install_cia_desc,
            iconRes = R.drawable.ic_install,
            badgeText = "CIA",
            bgStartColor = Color.parseColor("#10B981"),
            bgEndColor = Color.parseColor("#047857")
        ),
        SYSTEM_FILES_MANAGE(
            titleRes = R.string.fold3ds_applet_system_manage,
            subtitleRes = R.string.fold3ds_applet_system_manage_desc,
            iconRes = R.drawable.ic_system,
            badgeText = "OS",
            bgStartColor = Color.parseColor("#EC4899"),
            bgEndColor = Color.parseColor("#BE185D")
        ),
        CLASSIC_LIST(
            titleRes = R.string.fold3ds_applet_classic_list,
            subtitleRes = R.string.fold3ds_applet_classic_list_desc,
            iconRes = R.drawable.ic_controller,
            badgeText = "LIST",
            bgStartColor = Color.parseColor("#64748B"),
            bgEndColor = Color.parseColor("#475569")
        ),
        CAMERA_3DS(
            titleRes = R.string.fold3ds_applet_camera,
            subtitleRes = R.string.fold3ds_applet_camera_desc,
            iconRes = R.drawable.ic_camera,
            badgeText = "L+R",
            bgStartColor = Color.parseColor("#EC4899"),
            bgEndColor = Color.parseColor("#BE185D")
        ),
        SOUND_3DS(
            titleRes = R.string.fold3ds_applet_sound,
            subtitleRes = R.string.fold3ds_applet_sound_desc,
            iconRes = R.drawable.ic_audio,
            badgeText = "SND",
            bgStartColor = Color.parseColor("#22C55E"),
            bgEndColor = Color.parseColor("#15803D")
        ),
        GAME_CARD_SLOT(
            titleRes = R.string.fold3ds_app_game_card,
            subtitleRes = R.string.fold3ds_app_game_card_desc,
            iconRes = R.drawable.ic_folder,
            badgeText = "",
            bgStartColor = Color.parseColor("#F8FAFC"),
            bgEndColor = Color.parseColor("#CBD5E1")
        ),
        HEALTH_SAFETY(
            titleRes = R.string.fold3ds_app_health_safety,
            subtitleRes = R.string.fold3ds_app_health_safety_desc,
            iconRes = R.drawable.ic_info_outline,
            badgeText = "",
            bgStartColor = Color.parseColor("#FDE047"),
            bgEndColor = Color.parseColor("#EAB308")
        ),
        MII_MAKER(
            titleRes = R.string.fold3ds_app_mii_maker,
            subtitleRes = R.string.fold3ds_app_mii_maker_desc,
            iconRes = R.drawable.ic_user,
            badgeText = "",
            bgStartColor = Color.parseColor("#FFF7ED"),
            bgEndColor = Color.parseColor("#FED7AA")
        ),
        MII_PLAZA(
            titleRes = R.string.fold3ds_app_mii_plaza,
            subtitleRes = R.string.fold3ds_app_mii_plaza_desc,
            iconRes = R.drawable.ic_multiplayer,
            badgeText = "",
            bgStartColor = Color.parseColor("#86EFAC"),
            bgEndColor = Color.parseColor("#22C55E")
        ),
        AR_GAMES(
            titleRes = R.string.fold3ds_app_ar_games,
            subtitleRes = R.string.fold3ds_app_ar_games_desc,
            iconRes = R.drawable.ic_camera,
            badgeText = "",
            bgStartColor = Color.parseColor("#FCD34D"),
            bgEndColor = Color.parseColor("#F59E0B")
        ),
        FACE_RAIDERS(
            titleRes = R.string.fold3ds_app_face_raiders,
            subtitleRes = R.string.fold3ds_app_face_raiders_desc,
            iconRes = R.drawable.ic_controller,
            badgeText = "",
            bgStartColor = Color.parseColor("#38BDF8"),
            bgEndColor = Color.parseColor("#0284C7")
        ),
        ACTIVITY_LOG(
            titleRes = R.string.fold3ds_activity_title,
            subtitleRes = R.string.fold3ds_app_activity_log_desc,
            iconRes = R.drawable.ic_stats,
            badgeText = "",
            bgStartColor = Color.parseColor("#34D399"),
            bgEndColor = Color.parseColor("#059669")
        ),
        DOWNLOAD_PLAY(
            titleRes = R.string.fold3ds_app_download_play,
            subtitleRes = R.string.fold3ds_app_download_play_desc,
            iconRes = R.drawable.ic_network,
            badgeText = "",
            bgStartColor = Color.parseColor("#4ADE80"),
            bgEndColor = Color.parseColor("#16A34A")
        ),
        ESHOP(
            titleRes = R.string.fold3ds_app_eshop,
            subtitleRes = R.string.fold3ds_app_eshop_desc,
            iconRes = R.drawable.ic_system_update,
            badgeText = "",
            bgStartColor = Color.parseColor("#FB923C"),
            bgEndColor = Color.parseColor("#EA580C")
        ),
        NINTENDO_ZONE(
            titleRes = R.string.fold3ds_app_nintendo_zone,
            subtitleRes = R.string.fold3ds_app_nintendo_zone_desc,
            iconRes = R.drawable.ic_website,
            badgeText = "",
            bgStartColor = Color.parseColor("#38BDF8"),
            bgEndColor = Color.parseColor("#0369A1")
        )
    }
}
