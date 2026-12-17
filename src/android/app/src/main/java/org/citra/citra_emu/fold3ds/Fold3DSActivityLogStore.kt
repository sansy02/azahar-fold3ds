// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.utils.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent storage for the native Nintendo 3DS Activity Log (回忆记录簿):
 * - Daily step counts & Play Coins earned (rolling 90 days)
 * - Daily software play time breakdown
 * - Per-title launch count, accumulated play time, first/last played timestamps, and personal rating
 *
 * Also merges live native play times reported by [NativeLibrary.playTimeManagerGetPlayTime].
 */
object Fold3DSActivityLogStore {
    private const val FILE_NAME = "fold3ds_activity_log_v1.json"
    private const val MAX_DAYS_KEPT = 90

    data class DailyRecord(
        val dateKey: String, // yyyy-MM-dd
        var steps: Int = 0,
        var coinsEarned: Int = 0,
        var playSeconds: Long = 0L,
        val perTitleSeconds: MutableMap<String, Long> = LinkedHashMap()
    )

    data class SoftwareRecord(
        val key: String, // hex titleId or path fallback
        var titleId: Long = 0L,
        var title: String = "",
        var totalSeconds: Long = 0L,
        var timesPlayed: Int = 0,
        var firstPlayedMs: Long = 0L,
        var lastPlayedMs: Long = 0L,
        var starRating: Int = 0 // 0..5
    )

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    @Volatile private var loaded = false
    private val dailyMap = LinkedHashMap<String, DailyRecord>()
    private val softwareMap = LinkedHashMap<String, SoftwareRecord>()

    private var activeSessionKey: String? = null
    private var activeSessionTitleId: Long = 0L
    private var activeSessionTitle: String = ""
    private var activeSessionStartMs: Long = 0L

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            dailyMap.clear()
            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val key = o.optString("date").takeIf { it.isNotBlank() } ?: continue
                    val rec = DailyRecord(
                        dateKey = key,
                        steps = o.optInt("steps", 0).coerceAtLeast(0),
                        coinsEarned = o.optInt("coins", 0).coerceAtLeast(0),
                        playSeconds = o.optLong("playSec", 0L).coerceAtLeast(0L)
                    )
                    o.optJSONObject("titles")?.let { tObj ->
                        val keys = tObj.keys()
                        while (keys.hasNext()) {
                            val tk = keys.next()
                            rec.perTitleSeconds[tk] = tObj.optLong(tk, 0L).coerceAtLeast(0L)
                        }
                    }
                    dailyMap[key] = rec
                }
            }
            softwareMap.clear()
            root.optJSONArray("software")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val key = o.optString("key").takeIf { it.isNotBlank() } ?: continue
                    softwareMap[key] = SoftwareRecord(
                        key = key,
                        titleId = o.optLong("titleId", 0L),
                        title = o.optString("title", ""),
                        totalSeconds = o.optLong("totalSec", 0L).coerceAtLeast(0L),
                        timesPlayed = o.optInt("times", 0).coerceAtLeast(0),
                        firstPlayedMs = o.optLong("firstMs", 0L),
                        lastPlayedMs = o.optLong("lastMs", 0L),
                        starRating = o.optInt("rating", 0).coerceIn(0, 5)
                    )
                }
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSActivityLogStore] Failed to load: ${e.message}")
        }
    }

    @Synchronized
    private fun save(context: Context) {
        try {
            // Trim to newest MAX_DAYS_KEPT days
            val sortedDays = dailyMap.values.sortedBy { it.dateKey }
            val keepDays = if (sortedDays.size > MAX_DAYS_KEPT) {
                sortedDays.takeLast(MAX_DAYS_KEPT)
            } else {
                sortedDays
            }

            val root = JSONObject()
            val dArr = JSONArray()
            for (d in keepDays) {
                val tObj = JSONObject()
                for ((k, v) in d.perTitleSeconds) {
                    tObj.put(k, v)
                }
                dArr.put(
                    JSONObject().apply {
                        put("date", d.dateKey)
                        put("steps", d.steps)
                        put("coins", d.coinsEarned)
                        put("playSec", d.playSeconds)
                        put("titles", tObj)
                    }
                )
            }
            root.put("days", dArr)

            val sArr = JSONArray()
            for (s in softwareMap.values) {
                sArr.put(
                    JSONObject().apply {
                        put("key", s.key)
                        put("titleId", s.titleId)
                        put("title", s.title)
                        put("totalSec", s.totalSeconds)
                        put("times", s.timesPlayed)
                        put("firstMs", s.firstPlayedMs)
                        put("lastMs", s.lastPlayedMs)
                        put("rating", s.starRating)
                    }
                )
            }
            root.put("software", sArr)

            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(root.toString(), Charsets.UTF_8)
        } catch (e: Throwable) {
            Log.error("[Fold3DSActivityLogStore] Failed to save: ${e.message}")
        }
    }

    fun keyForTitle(titleId: Long, path: String): String =
        if (titleId != 0L) String.format(Locale.US, "%016X", titleId) else path

    @Synchronized
    fun recordDailySteps(context: Context, steps: Int, coinsEarnedToday: Int) {
        ensureLoaded(context)
        val today = todayKey()
        val rec = dailyMap.getOrPut(today) { DailyRecord(today) }
        val changed = steps > rec.steps || coinsEarnedToday > rec.coinsEarned
        if (steps > rec.steps) rec.steps = steps
        if (coinsEarnedToday > rec.coinsEarned) rec.coinsEarned = coinsEarnedToday
        if (changed) save(context)
    }

    @Synchronized
    fun onGameSessionStart(context: Context, titleId: Long, title: String, path: String) {
        ensureLoaded(context)
        val key = keyForTitle(titleId, path)
        val now = System.currentTimeMillis()
        val isNewLaunch = activeSessionKey != key
        activeSessionKey = key
        activeSessionTitleId = titleId
        activeSessionTitle = title
        activeSessionStartMs = now

        val rec = softwareMap.getOrPut(key) {
            SoftwareRecord(
                key = key,
                titleId = titleId,
                title = title,
                firstPlayedMs = now,
                lastPlayedMs = now
            )
        }
        if (title.isNotBlank()) rec.title = title
        if (titleId != 0L) rec.titleId = titleId
        if (rec.firstPlayedMs == 0L) rec.firstPlayedMs = now
        rec.lastPlayedMs = now
        if (isNewLaunch) {
            rec.timesPlayed += 1
        }
        save(context)
    }

    @Synchronized
    fun onGameSessionPauseOrStop(context: Context, clearActive: Boolean) {
        ensureLoaded(context)
        val key = activeSessionKey ?: return
        val now = System.currentTimeMillis()
        val elapsedSec = ((now - activeSessionStartMs) / 1000L).coerceIn(0L, 12 * 3600L)
        if (elapsedSec > 0L) {
            val today = todayKey()
            val dRec = dailyMap.getOrPut(today) { DailyRecord(today) }
            dRec.playSeconds += elapsedSec
            dRec.perTitleSeconds[key] = (dRec.perTitleSeconds[key] ?: 0L) + elapsedSec

            val sRec = softwareMap.getOrPut(key) {
                SoftwareRecord(
                    key = key,
                    titleId = activeSessionTitleId,
                    title = activeSessionTitle,
                    firstPlayedMs = now,
                    lastPlayedMs = now,
                    timesPlayed = 1
                )
            }
            sRec.totalSeconds += elapsedSec
            sRec.lastPlayedMs = now
            save(context)
        }
        if (clearActive) {
            activeSessionKey = null
            activeSessionStartMs = 0L
        } else {
            activeSessionStartMs = now
        }
    }

    @Synchronized
    fun setSoftwareRating(context: Context, key: String, rating: Int) {
        ensureLoaded(context)
        softwareMap[key]?.let {
            it.starRating = rating.coerceIn(0, 5)
            save(context)
        }
    }

    @Synchronized
    fun getRecentDays(context: Context, dayCount: Int): List<DailyRecord> {
        ensureLoaded(context)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(dayCount - 1))
        val out = ArrayList<DailyRecord>(dayCount)
        for (i in 0 until dayCount) {
            val k = dayFormat.format(cal.time)
            out.add(dailyMap[k] ?: DailyRecord(k))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    @Synchronized
    fun getTotalSteps(context: Context): Long {
        ensureLoaded(context)
        return dailyMap.values.sumOf { it.steps.toLong() }
    }

    @Synchronized
    fun getTotalPlaySeconds(context: Context): Long {
        ensureLoaded(context)
        val localTotal = softwareMap.values.sumOf { effectivePlaySeconds(it) }
        return localTotal
    }

    /** Merges local tracked seconds with Azahar's native C++ PlayTimeManager seconds. */
    fun effectivePlaySeconds(rec: SoftwareRecord): Long {
        val nativeSec = if (rec.titleId != 0L) {
            try {
                NativeLibrary.playTimeManagerGetPlayTime(rec.titleId).coerceAtLeast(0L)
            } catch (_: Throwable) {
                0L
            }
        } else {
            0L
        }
        return maxOf(rec.totalSeconds, nativeSec)
    }

    @Synchronized
    fun getAllSoftwareRecords(context: Context): List<SoftwareRecord> {
        ensureLoaded(context)
        return softwareMap.values.map { it.copy(totalSeconds = effectivePlaySeconds(it)) }
    }

    /** Ensures games with native play time already recorded by Azahar appear in Activity Log too. */
    @Synchronized
    fun syncNativePlayTimes(context: Context, titles: List<Triple<Long, String, String>>) {
        ensureLoaded(context)
        var dirty = false
        for ((tid, title, path) in titles) {
            if (tid == 0L) continue
            val nativeSec = try {
                NativeLibrary.playTimeManagerGetPlayTime(tid)
            } catch (_: Throwable) {
                0L
            }
            if (nativeSec > 0L) {
                val key = keyForTitle(tid, path)
                val existing = softwareMap[key]
                if (existing == null) {
                    val now = System.currentTimeMillis()
                    softwareMap[key] = SoftwareRecord(
                        key = key,
                        titleId = tid,
                        title = title,
                        totalSeconds = nativeSec,
                        timesPlayed = 1,
                        firstPlayedMs = now,
                        lastPlayedMs = now
                    )
                    dirty = true
                } else {
                    if (title.isNotBlank() && existing.title != title) {
                        existing.title = title
                        dirty = true
                    }
                    if (nativeSec > existing.totalSeconds) {
                        existing.totalSeconds = nativeSec
                        dirty = true
                    }
                }
            }
        }
        if (dirty) save(context)
    }

    private fun todayKey(): String = dayFormat.format(Date())
}
