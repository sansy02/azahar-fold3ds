// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Color
import java.io.File

/**
 * Authentic Nintendo 3DS HOME Menu color themes and custom wallpaper support,
 * independent from (or synchronized with) the physical console shell finish ([Fold3DSSkin]).
 */
enum class Fold3DSHomeTheme(
    val id: String,
    val isDark: Boolean,
    val topGradTop: Int,
    val topGradMid: Int,
    val topGradBot: Int,
    val topGlow: Int,
    val botGradTop: Int,
    val botGradMid: Int,
    val botGradBot: Int,
    val accentColor: Int
) {
    AUTO(
        id = "auto",
        isDark = false,
        topGradTop = Color.parseColor("#FAFDFF"),
        topGradMid = Color.parseColor("#E7F3FC"),
        topGradBot = Color.parseColor("#D2E8F8"),
        topGlow = Color.parseColor("#55FFFFFF"),
        botGradTop = Color.parseColor("#FAFCFF"),
        botGradMid = Color.parseColor("#EFF5FB"),
        botGradBot = Color.parseColor("#E3ECF6"),
        accentColor = Color.parseColor("#00AEEF")
    ),
    SKY_PEARL(
        id = "sky_pearl",
        isDark = false,
        topGradTop = Color.parseColor("#F5FCFF"),
        topGradMid = Color.parseColor("#DCF0FF"),
        topGradBot = Color.parseColor("#C2E3FC"),
        topGlow = Color.parseColor("#66FFFFFF"),
        botGradTop = Color.parseColor("#F8FCFF"),
        botGradMid = Color.parseColor("#EBF4FD"),
        botGradBot = Color.parseColor("#DCEBFA"),
        accentColor = Color.parseColor("#009CE6")
    ),
    BASIC_BLACK(
        id = "basic_black",
        isDark = true,
        topGradTop = Color.parseColor("#1B283A"),
        topGradMid = Color.parseColor("#111B29"),
        topGradBot = Color.parseColor("#0B111C"),
        topGlow = Color.parseColor("#3800C4FF"),
        botGradTop = Color.parseColor("#1D2634"),
        botGradMid = Color.parseColor("#151C27"),
        botGradBot = Color.parseColor("#111722"),
        accentColor = Color.parseColor("#38BDF8")
    ),
    SAKURA_PINK(
        id = "sakura_pink",
        isDark = false,
        topGradTop = Color.parseColor("#FFF8FB"),
        topGradMid = Color.parseColor("#FCE6F0"),
        topGradBot = Color.parseColor("#F8D4E6"),
        topGlow = Color.parseColor("#66FFFFFF"),
        botGradTop = Color.parseColor("#FFFAFC"),
        botGradMid = Color.parseColor("#FBEFF4"),
        botGradBot = Color.parseColor("#F5E1EB"),
        accentColor = Color.parseColor("#EC4899")
    ),
    MINT_LEAF(
        id = "mint_leaf",
        isDark = false,
        topGradTop = Color.parseColor("#F2FDF9"),
        topGradMid = Color.parseColor("#D9F6EB"),
        topGradBot = Color.parseColor("#BEEAD9"),
        topGlow = Color.parseColor("#60FFFFFF"),
        botGradTop = Color.parseColor("#F6FEFA"),
        botGradMid = Color.parseColor("#E7F8F0"),
        botGradBot = Color.parseColor("#D6F0E4"),
        accentColor = Color.parseColor("#10B981")
    ),
    CUSTOM_WALLPAPER(
        id = "custom_wallpaper",
        isDark = true,
        topGradTop = Color.parseColor("#152030"),
        topGradMid = Color.parseColor("#0E1724"),
        topGradBot = Color.parseColor("#090F18"),
        topGlow = Color.parseColor("#2A00B8FF"),
        botGradTop = Color.parseColor("#1A2332"),
        botGradMid = Color.parseColor("#131A26"),
        botGradBot = Color.parseColor("#0E141F"),
        accentColor = Color.parseColor("#38BDF8")
    );

    fun resolveDark(skin: Fold3DSSkin): Boolean = when (this) {
        AUTO -> skin == Fold3DSSkin.METALLIC_BLACK
        else -> isDark
    }

    companion object {
        fun fromId(id: String?): Fold3DSHomeTheme =
            entries.firstOrNull { it.id == id } ?: AUTO

        fun wallpaperFile(context: Context): File =
            File(context.applicationContext.filesDir, "fold3ds_wallpaper.jpg")

        fun hasWallpaper(context: Context): Boolean {
            val f = wallpaperFile(context)
            return f.exists() && f.length() > 128L
        }
    }
}
