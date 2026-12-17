// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import java.io.File
import java.util.UUID
import org.citra.citra_emu.utils.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent Nintendo 3DS HOME Menu desktop model:
 * - Up to 60 customizable Folders (each holding up to 60 software items, with 1st-character cover,
 *   optional decorative Badge, and independent 1~6 row zoom level)
 * - Placed decorative Badges on empty HOME slots + Play Coin unlocked badge collection
 * - Custom manual ordering of items on the HOME grid
 * - Gift-wrap unwrap tracking for newly added games/apps
 * - Save / Load up to 8 complete HOME Menu layouts (just like official 3DS firmware!)
 */
data class Fold3DSFolder(
    val id: String,
    var name: String,
    var badgeId: String? = null,
    var gridRows: Int = 3,
    val itemIds: MutableList<String> = mutableListOf()
) {
    fun coverChar(): String {
        val trimmed = name.trim()
        return if (trimmed.isEmpty()) "F" else trimmed.substring(0, 1).uppercase()
    }
}

data class Fold3DSPlacedBadge(
    val instanceId: String,
    val badgeId: String
)

data class Fold3DSLayoutSnapshot(
    val slotIndex: Int, // 1..8
    val label: String,
    val savedAtMs: Long,
    val themeId: String,
    val gridRows: Int,
    val folders: List<Fold3DSFolder>,
    val placedBadges: List<Fold3DSPlacedBadge>,
    val homeOrder: List<String>
)

object Fold3DSDesktopState {
    const val MAX_FOLDERS = 60
    const val MAX_ITEMS_PER_FOLDER = 60
    const val MAX_LAYOUT_SLOTS = 8

    @Volatile private var loaded = false

    val folders: MutableList<Fold3DSFolder> = mutableListOf()
    val placedBadges: MutableList<Fold3DSPlacedBadge> = mutableListOf()
    val homeOrder: MutableList<String> = mutableListOf()
    val seenGameIds: MutableSet<String> = mutableSetOf()
    val unlockedBadgeIds: MutableSet<String> = mutableSetOf()
    var giftBaselineInitialized: Boolean = false

    private fun stateFile(context: Context): File =
        File(context.applicationContext.filesDir, "fold3ds_desktop_v1.json")

    private fun layoutsFile(context: Context): File =
        File(context.applicationContext.filesDir, "fold3ds_layouts_v1.json")

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        // Always unlock free badges
        Fold3DSBadges.ALL.filter { it.coinCost == 0 }.forEach { unlockedBadgeIds.add(it.id) }

        val f = stateFile(context)
        if (!f.exists()) return
        try {
            val root = JSONObject(f.readText())
            giftBaselineInitialized = root.optBoolean("giftBaselineInitialized", false)

            folders.clear()
            val fArr = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until fArr.length()) {
                val obj = fArr.getJSONObject(i)
                val items = mutableListOf<String>()
                val iArr = obj.optJSONArray("itemIds") ?: JSONArray()
                for (j in 0 until iArr.length()) items.add(iArr.getString(j))
                folders.add(
                    Fold3DSFolder(
                        id = obj.getString("id"),
                        name = obj.optString("name", "Folder"),
                        badgeId = obj.optString("badgeId", "").ifEmpty { null },
                        gridRows = obj.optInt("gridRows", 3).coerceIn(1, 6),
                        itemIds = items
                    )
                )
            }

            placedBadges.clear()
            val bArr = root.optJSONArray("placedBadges") ?: JSONArray()
            for (i in 0 until bArr.length()) {
                val obj = bArr.getJSONObject(i)
                placedBadges.add(
                    Fold3DSPlacedBadge(
                        instanceId = obj.getString("instanceId"),
                        badgeId = obj.getString("badgeId")
                    )
                )
            }

            homeOrder.clear()
            val oArr = root.optJSONArray("homeOrder") ?: JSONArray()
            for (i in 0 until oArr.length()) homeOrder.add(oArr.getString(i))

            seenGameIds.clear()
            val sArr = root.optJSONArray("seenGameIds") ?: JSONArray()
            for (i in 0 until sArr.length()) seenGameIds.add(sArr.getString(i))

            val uArr = root.optJSONArray("unlockedBadgeIds") ?: JSONArray()
            for (i in 0 until uArr.length()) unlockedBadgeIds.add(uArr.getString(i))
        } catch (e: Throwable) {
            Log.error("[Fold3DSDesktopState] Load failed: ${e.message}")
        }
    }

    @Synchronized
    fun save(context: Context) {
        try {
            val root = JSONObject().apply {
                put("giftBaselineInitialized", giftBaselineInitialized)
                put("folders", encodeFolders(folders))
                put("placedBadges", encodePlacedBadges(placedBadges))
                put("homeOrder", JSONArray(homeOrder))
                put("seenGameIds", JSONArray(seenGameIds.toList()))
                put("unlockedBadgeIds", JSONArray(unlockedBadgeIds.toList()))
            }
            stateFile(context).writeText(root.toString())
        } catch (e: Throwable) {
            Log.error("[Fold3DSDesktopState] Save failed: ${e.message}")
        }
    }

    @Synchronized
    fun createFolder(context: Context, name: String): Fold3DSFolder? {
        ensureLoaded(context)
        if (folders.size >= MAX_FOLDERS) return null
        val folder = Fold3DSFolder(
            id = "folder:${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifEmpty { "Folder" },
            gridRows = Fold3DSPreferences.getGridRows(context).coerceIn(1, 6)
        )
        folders.add(folder)
        homeOrder.add(folder.id)
        save(context)
        return folder
    }

    @Synchronized
    fun renameFolder(context: Context, folderId: String, newName: String) {
        ensureLoaded(context)
        val folder = folders.firstOrNull { it.id == folderId } ?: return
        folder.name = newName.trim().ifEmpty { folder.name }
        save(context)
    }

    @Synchronized
    fun setFolderBadge(context: Context, folderId: String, badgeId: String?) {
        ensureLoaded(context)
        val folder = folders.firstOrNull { it.id == folderId } ?: return
        folder.badgeId = badgeId
        save(context)
    }

    @Synchronized
    fun setFolderGridRows(context: Context, folderId: String, rows: Int) {
        ensureLoaded(context)
        val folder = folders.firstOrNull { it.id == folderId } ?: return
        folder.gridRows = rows.coerceIn(1, 6)
        save(context)
    }

    @Synchronized
    fun deleteFolder(context: Context, folderId: String) {
        ensureLoaded(context)
        val idx = folders.indexOfFirst { it.id == folderId }
        if (idx < 0) return
        val removed = folders.removeAt(idx)
        homeOrder.remove(folderId)
        // Return any contained items safely back to the main HOME grid
        for (itemId in removed.itemIds) {
            if (!homeOrder.contains(itemId)) {
                homeOrder.add(itemId)
            }
        }
        save(context)
    }

    @Synchronized
    fun moveItemIntoFolder(context: Context, itemStableId: String, folderId: String): Boolean {
        ensureLoaded(context)
        val target = folders.firstOrNull { it.id == folderId } ?: return false
        if (target.itemIds.size >= MAX_ITEMS_PER_FOLDER) return false
        // Remove from any other folder first
        for (f in folders) {
            f.itemIds.remove(itemStableId)
        }
        homeOrder.remove(itemStableId)
        if (!target.itemIds.contains(itemStableId)) {
            target.itemIds.add(itemStableId)
        }
        save(context)
        return true
    }

    @Synchronized
    fun removeItemFromFolder(context: Context, itemStableId: String, folderId: String) {
        ensureLoaded(context)
        val folder = folders.firstOrNull { it.id == folderId } ?: return
        folder.itemIds.remove(itemStableId)
        if (!homeOrder.contains(itemStableId)) {
            homeOrder.add(0, itemStableId)
        }
        save(context)
    }

    @Synchronized
    fun placeBadgeOnHome(context: Context, badgeId: String): Fold3DSPlacedBadge {
        ensureLoaded(context)
        val placed = Fold3DSPlacedBadge(
            instanceId = "badge:${UUID.randomUUID().toString().take(8)}",
            badgeId = badgeId
        )
        placedBadges.add(placed)
        homeOrder.add(placed.instanceId)
        save(context)
        return placed
    }

    @Synchronized
    fun removePlacedBadge(context: Context, instanceId: String) {
        ensureLoaded(context)
        placedBadges.removeAll { it.instanceId == instanceId }
        homeOrder.remove(instanceId)
        save(context)
    }

    @Synchronized
    fun isBadgeUnlocked(context: Context, badgeId: String): Boolean {
        ensureLoaded(context)
        return unlockedBadgeIds.contains(badgeId)
    }

    @Synchronized
    fun unlockBadge(context: Context, badgeId: String) {
        ensureLoaded(context)
        unlockedBadgeIds.add(badgeId)
        save(context)
    }

    @Synchronized
    fun swapOrMoveHomeItem(
        context: Context,
        activeFolderId: String?,
        movingId: String,
        targetId: String?,
        targetIndex: Int
    ) {
        ensureLoaded(context)
        val list = if (activeFolderId == null) {
            homeOrder
        } else {
            folders.firstOrNull { it.id == activeFolderId }?.itemIds ?: return
        }
        list.remove(movingId)
        val insertIdx = if (targetId != null) {
            val found = list.indexOf(targetId)
            if (found >= 0) found else targetIndex.coerceIn(0, list.size)
        } else {
            targetIndex.coerceIn(0, list.size)
        }
        list.add(insertIdx.coerceIn(0, list.size), movingId)
        save(context)
    }

    @Synchronized
    fun isItemInAnyFolder(stableId: String): Boolean =
        folders.any { it.itemIds.contains(stableId) }

    @Synchronized
    fun isGiftWrapped(context: Context, stableId: String): Boolean {
        ensureLoaded(context)
        return giftBaselineInitialized && !seenGameIds.contains(stableId)
    }

    @Synchronized
    fun markGiftUnwrapped(context: Context, stableId: String) {
        ensureLoaded(context)
        if (seenGameIds.add(stableId)) {
            save(context)
        }
    }

    @Synchronized
    fun rewrapAsGift(context: Context, stableId: String) {
        ensureLoaded(context)
        giftBaselineInitialized = true
        seenGameIds.remove(stableId)
        save(context)
    }

    @Synchronized
    fun ensureGiftBaseline(context: Context, allGameStableIds: List<String>) {
        ensureLoaded(context)
        if (!giftBaselineInitialized && allGameStableIds.isNotEmpty()) {
            seenGameIds.addAll(allGameStableIds)
            giftBaselineInitialized = true
            save(context)
        }
    }

    // ==================== 8 SAVED LAYOUT SLOTS (3DS Official Feature!) ====================

    @Synchronized
    fun listSavedLayouts(context: Context): Map<Int, Fold3DSLayoutSnapshot> {
        val f = layoutsFile(context)
        if (!f.exists()) return emptyMap()
        val result = LinkedHashMap<Int, Fold3DSLayoutSnapshot>()
        try {
            val root = JSONObject(f.readText())
            for (slot in 1..MAX_LAYOUT_SLOTS) {
                val obj = root.optJSONObject(slot.toString()) ?: continue
                val fList = mutableListOf<Fold3DSFolder>()
                val fArr = obj.optJSONArray("folders") ?: JSONArray()
                for (i in 0 until fArr.length()) {
                    val fo = fArr.getJSONObject(i)
                    val items = mutableListOf<String>()
                    val iArr = fo.optJSONArray("itemIds") ?: JSONArray()
                    for (j in 0 until iArr.length()) items.add(iArr.getString(j))
                    fList.add(
                        Fold3DSFolder(
                            id = fo.getString("id"),
                            name = fo.optString("name", "Folder"),
                            badgeId = fo.optString("badgeId", "").ifEmpty { null },
                            gridRows = fo.optInt("gridRows", 3).coerceIn(1, 6),
                            itemIds = items
                        )
                    )
                }
                val bList = mutableListOf<Fold3DSPlacedBadge>()
                val bArr = obj.optJSONArray("placedBadges") ?: JSONArray()
                for (i in 0 until bArr.length()) {
                    val bo = bArr.getJSONObject(i)
                    bList.add(
                        Fold3DSPlacedBadge(
                            instanceId = bo.getString("instanceId"),
                            badgeId = bo.getString("badgeId")
                        )
                    )
                }
                val oList = mutableListOf<String>()
                val oArr = obj.optJSONArray("homeOrder") ?: JSONArray()
                for (i in 0 until oArr.length()) oList.add(oArr.getString(i))

                result[slot] = Fold3DSLayoutSnapshot(
                    slotIndex = slot,
                    label = obj.optString("label", "Layout $slot"),
                    savedAtMs = obj.optLong("savedAtMs", 0L),
                    themeId = obj.optString("themeId", Fold3DSHomeTheme.AUTO.id),
                    gridRows = obj.optInt("gridRows", 3).coerceIn(1, 6),
                    folders = fList,
                    placedBadges = bList,
                    homeOrder = oList
                )
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSDesktopState] Read layouts failed: ${e.message}")
        }
        return result
    }

    @Synchronized
    fun saveCurrentLayoutToSlot(context: Context, slotIndex: Int, label: String) {
        ensureLoaded(context)
        val clamped = slotIndex.coerceIn(1, MAX_LAYOUT_SLOTS)
        try {
            val f = layoutsFile(context)
            val root = if (f.exists()) JSONObject(f.readText()) else JSONObject()
            val snap = JSONObject().apply {
                put("label", label.trim().ifEmpty { "Layout $clamped" })
                put("savedAtMs", System.currentTimeMillis())
                put("themeId", Fold3DSPreferences.getHomeTheme(context).id)
                put("gridRows", Fold3DSPreferences.getGridRows(context))
                put("folders", encodeFolders(folders))
                put("placedBadges", encodePlacedBadges(placedBadges))
                put("homeOrder", JSONArray(homeOrder))
            }
            root.put(clamped.toString(), snap)
            f.writeText(root.toString())
        } catch (e: Throwable) {
            Log.error("[Fold3DSDesktopState] Save layout slot failed: ${e.message}")
        }
    }

    @Synchronized
    fun loadLayoutFromSlot(context: Context, slotIndex: Int): Boolean {
        ensureLoaded(context)
        val snap = listSavedLayouts(context)[slotIndex] ?: return false
        Fold3DSPreferences.setHomeTheme(context, Fold3DSHomeTheme.fromId(snap.themeId))
        Fold3DSPreferences.setGridRows(context, snap.gridRows)
        folders.clear()
        snap.folders.forEach {
            folders.add(
                Fold3DSFolder(
                    id = it.id,
                    name = it.name,
                    badgeId = it.badgeId,
                    gridRows = it.gridRows,
                    itemIds = it.itemIds.toMutableList()
                )
            )
        }
        placedBadges.clear()
        placedBadges.addAll(snap.placedBadges)
        homeOrder.clear()
        homeOrder.addAll(snap.homeOrder)
        save(context)
        return true
    }

    @Synchronized
    fun deleteLayoutSlot(context: Context, slotIndex: Int) {
        try {
            val f = layoutsFile(context)
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            root.remove(slotIndex.toString())
            f.writeText(root.toString())
        } catch (_: Throwable) {
        }
    }

    private fun encodeFolders(list: List<Fold3DSFolder>): JSONArray = JSONArray().apply {
        for (folder in list) {
            put(
                JSONObject().apply {
                    put("id", folder.id)
                    put("name", folder.name)
                    put("badgeId", folder.badgeId ?: "")
                    put("gridRows", folder.gridRows)
                    put("itemIds", JSONArray(folder.itemIds))
                }
            )
        }
    }

    private fun encodePlacedBadges(list: List<Fold3DSPlacedBadge>): JSONArray = JSONArray().apply {
        for (b in list) {
            put(
                JSONObject().apply {
                    put("instanceId", b.instanceId)
                    put("badgeId", b.badgeId)
                }
            )
        }
    }
}
