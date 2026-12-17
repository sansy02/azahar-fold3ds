// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import java.io.File
import java.util.UUID
import org.citra.citra_emu.R
import org.citra.citra_emu.utils.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent storage for the Nintendo 3DS Notifications Center (通知中心),
 * powering both the unread cyan-green SpotPass dot on the HOME top bar and the inbox list.
 */
object Fold3DSNotificationsStore {
    private const val FILE_NAME = "fold3ds_notifications_v1.json"
    private const val MAX_ITEMS = 60

    enum class Category(val code: String) {
        SYSTEM("system"),
        PEDOMETER("pedometer"),
        SOFTWARE("software");

        companion object {
            fun fromCode(code: String?): Category =
                entries.firstOrNull { it.code == code } ?: SYSTEM
        }
    }

    data class Notice(
        val id: String,
        val category: Category,
        val iconEmoji: String,
        val title: String,
        val body: String,
        val timestampMs: Long,
        var read: Boolean
    )

    @Volatile private var loaded = false
    private val notices = ArrayList<Notice>()

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (file.exists()) {
            try {
                val arr = JSONArray(file.readText(Charsets.UTF_8))
                notices.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    notices.add(
                        Notice(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            category = Category.fromCode(o.optString("cat")),
                            iconEmoji = o.optString("icon", "🔔"),
                            title = o.optString("title", ""),
                            body = o.optString("body", ""),
                            timestampMs = o.optLong("ts", System.currentTimeMillis()),
                            read = o.optBoolean("read", false)
                        )
                    )
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSNotificationsStore] Load error: ${e.message}")
            }
        }
        // Seed authentic first-boot welcome letter if inbox has never been created
        if (!file.exists() && notices.isEmpty()) {
            val ctx = context.applicationContext
            notices.add(
                Notice(
                    id = "welcome_fold3ds_v08",
                    category = Category.SYSTEM,
                    iconEmoji = "✨",
                    title = ctx.getString(R.string.fold3ds_notice_welcome_title),
                    body = ctx.getString(R.string.fold3ds_notice_welcome_body),
                    timestampMs = System.currentTimeMillis(),
                    read = false
                )
            )
            notices.add(
                Notice(
                    id = "tips_shortcuts_v08",
                    category = Category.SOFTWARE,
                    iconEmoji = "🎮",
                    title = ctx.getString(R.string.fold3ds_notice_tips_title),
                    body = ctx.getString(R.string.fold3ds_notice_tips_body),
                    timestampMs = System.currentTimeMillis() - 60_000L,
                    read = false
                )
            )
            save(ctx)
        }
    }

    @Synchronized
    private fun save(context: Context) {
        try {
            val arr = JSONArray()
            for (n in notices.take(MAX_ITEMS)) {
                arr.put(
                    JSONObject().apply {
                        put("id", n.id)
                        put("cat", n.category.code)
                        put("icon", n.iconEmoji)
                        put("title", n.title)
                        put("body", n.body)
                        put("ts", n.timestampMs)
                        put("read", n.read)
                    }
                )
            }
            File(context.applicationContext.filesDir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (e: Throwable) {
            Log.error("[Fold3DSNotificationsStore] Save error: ${e.message}")
        }
    }

    @Synchronized
    fun post(
        context: Context,
        category: Category,
        iconEmoji: String,
        title: String,
        body: String,
        dedupeKey: String? = null
    ) {
        ensureLoaded(context)
        if (dedupeKey != null && notices.any { it.id == dedupeKey }) return
        notices.add(
            0,
            Notice(
                id = dedupeKey ?: UUID.randomUUID().toString(),
                category = category,
                iconEmoji = iconEmoji,
                title = title,
                body = body,
                timestampMs = System.currentTimeMillis(),
                read = false
            )
        )
        while (notices.size > MAX_ITEMS) {
            notices.removeAt(notices.lastIndex)
        }
        save(context)
    }

    @Synchronized
    fun getAll(context: Context): List<Notice> {
        ensureLoaded(context)
        return notices.map { it.copy() }
    }

    @Synchronized
    fun getUnreadCount(context: Context): Int {
        ensureLoaded(context)
        return notices.count { !it.read }
    }

    @Synchronized
    fun markRead(context: Context, id: String) {
        ensureLoaded(context)
        notices.firstOrNull { it.id == id }?.let {
            if (!it.read) {
                it.read = true
                save(context)
            }
        }
    }

    @Synchronized
    fun markAllRead(context: Context) {
        ensureLoaded(context)
        var changed = false
        for (n in notices) {
            if (!n.read) {
                n.read = true
                changed = true
            }
        }
        if (changed) save(context)
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        ensureLoaded(context)
        if (notices.removeAll { it.id == id }) {
            save(context)
        }
    }

    @Synchronized
    fun clearAll(context: Context) {
        ensureLoaded(context)
        notices.clear()
        save(context)
    }
}
