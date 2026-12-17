// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.Color

/**
 * Collectible Nintendo 3DS-style decorative badges that can be placed onto empty HOME Menu
 * slots or stamped onto Folder covers. The first 8 are free out of the box; the rest can be
 * unlocked using walked Play Coins!
 */
data class Fold3DSBadge(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val symbol: String,
    val bgStart: Int,
    val bgEnd: Int,
    val coinCost: Int
)

object Fold3DSBadges {
    val ALL: List<Fold3DSBadge> = listOf(
        Fold3DSBadge("star", "无敌星", "Super Star", "★", Color.parseColor("#FBBF24"), Color.parseColor("#D97706"), 0),
        Fold3DSBadge("heart", "生命之心", "Heart Container", "♥", Color.parseColor("#FB7185"), Color.parseColor("#E11D48"), 0),
        Fold3DSBadge("music", "跃动音符", "Melody Note", "♪", Color.parseColor("#38BDF8"), Color.parseColor("#0284C7"), 0),
        Fold3DSBadge("gamepad", "掌机徽章", "Handheld", "🎮", Color.parseColor("#60A5FA"), Color.parseColor("#2563EB"), 0),
        Fold3DSBadge("sakura", "樱花花瓣", "Sakura", "✿", Color.parseColor("#F472B6"), Color.parseColor("#DB2777"), 0),
        Fold3DSBadge("leaf", "森之新叶", "Forest Leaf", "♣", Color.parseColor("#34D399"), Color.parseColor("#059669"), 0),
        Fold3DSBadge("coin", "幸运金币", "Gold Coin", "◉", Color.parseColor("#F59E0B"), Color.parseColor("#B45309"), 0),
        Fold3DSBadge("sparkle", "星尘微光", "Sparkle", "✦", Color.parseColor("#A78BFA"), Color.parseColor("#7C3AED"), 0),
        // Play Coin unlockable badges (earned by walking!)
        Fold3DSBadge("crown", "王者皇冠", "Royal Crown", "♛", Color.parseColor("#FACC15"), Color.parseColor("#CA8A04"), 2),
        Fold3DSBadge("triforce", "黄金三角", "Golden Crest", "▲", Color.parseColor("#EAB308"), Color.parseColor("#A16207"), 2),
        Fold3DSBadge("mushroom", "活力蘑菇", "Power Shroom", "🍄", Color.parseColor("#EF4444"), Color.parseColor("#B91C1C"), 2),
        Fold3DSBadge("pokeball", "精灵球", "Capture Ball", "◎", Color.parseColor("#F43F5E"), Color.parseColor("#9F1239"), 3),
        Fold3DSBadge("paw", "萌宠脚印", "Lucky Paw", "🐾", Color.parseColor("#FB923C"), Color.parseColor("#EA580C"), 3),
        Fold3DSBadge("ribbon", "礼物缎带", "Gift Ribbon", "🎀", Color.parseColor("#EC4899"), Color.parseColor("#BE185D"), 3),
        Fold3DSBadge("shield", "勇者之盾", "Hero Shield", "🛡", Color.parseColor("#2DD4BF"), Color.parseColor("#0F766E"), 4),
        Fold3DSBadge("diamond", "梦幻钻石", "Dream Gem", "◆", Color.parseColor("#22D3EE"), Color.parseColor("#0891B2"), 5)
    )

    fun byId(id: String?): Fold3DSBadge? = ALL.firstOrNull { it.id == id }
}
