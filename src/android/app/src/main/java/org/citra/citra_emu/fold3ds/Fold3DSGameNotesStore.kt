// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import org.citra.citra_emu.utils.Log
import org.json.JSONObject

/**
 * Persistent 16-page storage for authentic Nintendo 3DS Game Notes (游戏笔记).
 *
 * Each page (0..15) stores:
 * - Hand-drawn ink PNG (`page_N.png`)
 * - Optional attached paused-game Top & Bottom reference screenshots (`page_N_top.jpg`, `page_N_bot.jpg`)
 * - Page metadata (`page_N.json`: linked game title & updated timestamp)
 */
object Fold3DSGameNotesStore {
    const val PAGE_COUNT = 16
    private const val DIR_NAME = "fold3ds_game_notes_v1"

    data class PageMeta(
        val pageIndex: Int,
        val gameTitle: String,
        val updatedAtMs: Long,
        val hasInk: Boolean,
        val hasTopSnapshot: Boolean,
        val hasBottomSnapshot: Boolean
    )

    private fun notesDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun inkFile(context: Context, page: Int): File =
        File(notesDir(context), "page_${page.coerceIn(0, PAGE_COUNT - 1)}.png")

    private fun topSnapFile(context: Context, page: Int): File =
        File(notesDir(context), "page_${page.coerceIn(0, PAGE_COUNT - 1)}_top.jpg")

    private fun bottomSnapFile(context: Context, page: Int): File =
        File(notesDir(context), "page_${page.coerceIn(0, PAGE_COUNT - 1)}_bot.jpg")

    private fun metaFile(context: Context, page: Int): File =
        File(notesDir(context), "page_${page.coerceIn(0, PAGE_COUNT - 1)}.json")

    fun loadInkBitmap(context: Context, page: Int): Bitmap? {
        val file = inkFile(context, page)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    fun loadReferenceSnapshot(context: Context, page: Int, topScreen: Boolean): Bitmap? {
        val file = if (topScreen) topSnapFile(context, page) else bottomSnapFile(context, page)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    fun saveInkBitmap(context: Context, page: Int, bitmap: Bitmap, linkedGameTitle: String? = null) {
        try {
            FileOutputStream(inkFile(context, page)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val existing = loadMeta(context, page)
            saveMeta(
                context,
                page,
                linkedGameTitle?.takeIf { it.isNotBlank() } ?: existing.gameTitle
            )
        } catch (e: Throwable) {
            Log.error("[Fold3DSGameNotesStore] Failed saving ink page $page: ${e.message}")
        }
    }

    fun saveReferenceSnapshots(
        context: Context,
        page: Int,
        gameTitle: String,
        topBitmap: Bitmap?,
        bottomBitmap: Bitmap?
    ) {
        try {
            if (topBitmap != null && !topBitmap.isRecycled) {
                FileOutputStream(topSnapFile(context, page)).use { out ->
                    topBitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            }
            if (bottomBitmap != null && !bottomBitmap.isRecycled) {
                FileOutputStream(bottomSnapFile(context, page)).use { out ->
                    bottomBitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            }
            saveMeta(context, page, gameTitle)
        } catch (e: Throwable) {
            Log.error("[Fold3DSGameNotesStore] Failed saving snapshots page $page: ${e.message}")
        }
    }

    fun clearPage(context: Context, page: Int) {
        try {
            inkFile(context, page).delete()
            topSnapFile(context, page).delete()
            bottomSnapFile(context, page).delete()
            metaFile(context, page).delete()
        } catch (_: Throwable) {
        }
    }

    fun loadMeta(context: Context, page: Int): PageMeta {
        val idx = page.coerceIn(0, PAGE_COUNT - 1)
        var title = ""
        var ts = 0L
        val mf = metaFile(context, idx)
        if (mf.exists()) {
            try {
                val o = JSONObject(mf.readText(Charsets.UTF_8))
                title = o.optString("game", "")
                ts = o.optLong("ts", 0L)
            } catch (_: Throwable) {
            }
        }
        return PageMeta(
            pageIndex = idx,
            gameTitle = title,
            updatedAtMs = ts,
            hasInk = inkFile(context, idx).exists(),
            hasTopSnapshot = topSnapFile(context, idx).exists(),
            hasBottomSnapshot = bottomSnapFile(context, idx).exists()
        )
    }

    private fun saveMeta(context: Context, page: Int, gameTitle: String) {
        try {
            val o = JSONObject().apply {
                put("game", gameTitle)
                put("ts", System.currentTimeMillis())
            }
            metaFile(context, page).writeText(o.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }
}
