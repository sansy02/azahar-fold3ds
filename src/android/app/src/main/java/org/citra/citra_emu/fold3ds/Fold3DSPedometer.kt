// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.Log
import org.citra.citra_emu.utils.SystemSaveGame

/**
 * Hardware pedometer & authentic Nintendo 3DS Play Coin manager.
 *
 * Mirrors official Nintendo 3DS Play Coin rules:
 * - 100 steps = 1 Play Coin
 * - Up to 10 Play Coins earned per calendar day
 * - Bank cap of 300 Play Coins total
 *
 * Syncs earned & spent Play Coins directly with Citra/Azahar's real [SystemSaveGame] so
 * Play Coins walked on Z Fold7 work seamlessly inside official 3DS titles (AR Games Shop,
 * StreetPass Mii Plaza, etc.) AND inside our decorative Badge collection!
 */
object Fold3DSPedometer {
    private const val KEY_LAST_DAY = "fold3ds_pedometer_day"
    private const val KEY_DAY_BASE_SENSOR = "fold3ds_pedometer_base_sensor"
    private const val KEY_TODAY_STEPS = "fold3ds_pedometer_today_steps"
    private const val KEY_TODAY_COINS_EARNED = "fold3ds_pedometer_today_coins"
    private const val KEY_LOCAL_PLAY_COINS = "fold3ds_local_play_coins"

    const val STEPS_PER_COIN = 100
    const val MAX_COINS_PER_DAY = 10
    const val MAX_TOTAL_COINS = 300

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private var sensorManager: SensorManager? = null
    private var activeListener: SensorEventListener? = null
    private var onUpdatedCallback: ((steps: Int, coins: Int) -> Unit)? = null

    fun hasStepPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun start(context: Context, onUpdated: (steps: Int, coins: Int) -> Unit) {
        stop()
        val appCtx = context.applicationContext
        onUpdatedCallback = onUpdated
        ensureDayRolledOver(appCtx)
        syncCoinsFromSystemSave(appCtx)
        onUpdated(getTodaySteps(appCtx), getPlayCoins(appCtx))

        if (!hasStepPermission(appCtx)) return
        val mgr = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val stepSensor = mgr.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val totalSinceBoot = event?.values?.firstOrNull()?.toInt() ?: return
                handleSensorReading(appCtx, totalSinceBoot)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        try {
            mgr.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_UI)
            sensorManager = mgr
            activeListener = listener
        } catch (e: Throwable) {
            Log.error("[Fold3DSPedometer] Failed to register step counter: ${e.message}")
        }
    }

    fun stop() {
        try {
            activeListener?.let { sensorManager?.unregisterListener(it) }
        } catch (_: Throwable) {
        }
        activeListener = null
        sensorManager = null
        onUpdatedCallback = null
    }

    fun getTodaySteps(context: Context): Int {
        ensureDayRolledOver(context)
        return prefs(context).getInt(KEY_TODAY_STEPS, 0).coerceAtLeast(0)
    }

    fun getPlayCoins(context: Context): Int {
        syncCoinsFromSystemSave(context)
        return prefs(context).getInt(KEY_LOCAL_PLAY_COINS, 0).coerceIn(0, MAX_TOTAL_COINS)
    }

    fun spendPlayCoins(context: Context, cost: Int): Boolean {
        if (cost <= 0) return true
        val cur = getPlayCoins(context)
        if (cur < cost) return false
        val next = (cur - cost).coerceIn(0, MAX_TOTAL_COINS)
        prefs(context).edit { putInt(KEY_LOCAL_PLAY_COINS, next) }
        writeCoinsToSystemSave(next)
        onUpdatedCallback?.invoke(getTodaySteps(context), next)
        return true
    }

    private fun handleSensorReading(context: Context, totalSinceBoot: Int) {
        ensureDayRolledOver(context)
        val p = prefs(context)
        var base = p.getInt(KEY_DAY_BASE_SENSOR, -1)
        if (base < 0 || totalSinceBoot < base) {
            // First reading of day or phone rebooted since last reading
            base = totalSinceBoot
            p.edit { putInt(KEY_DAY_BASE_SENSOR, base) }
        }
        val todaySteps = (totalSinceBoot - base).coerceAtLeast(0)
        val targetDailyCoins = (todaySteps / STEPS_PER_COIN).coerceAtMost(MAX_COINS_PER_DAY)
        val alreadyEarned = p.getInt(KEY_TODAY_COINS_EARNED, 0)
        val deltaCoins = (targetDailyCoins - alreadyEarned).coerceAtLeast(0)

        var coins = getPlayCoins(context)
        if (deltaCoins > 0) {
            coins = (coins + deltaCoins).coerceAtMost(MAX_TOTAL_COINS)
            writeCoinsToSystemSave(coins)
        }

        p.edit {
            putInt(KEY_TODAY_STEPS, todaySteps)
            putInt(KEY_TODAY_COINS_EARNED, alreadyEarned + deltaCoins)
            putInt(KEY_LOCAL_PLAY_COINS, coins)
        }
        Fold3DSActivityLogStore.recordDailySteps(context, todaySteps, alreadyEarned + deltaCoins)
        if (deltaCoins > 0) {
            val today = dayFormat.format(Date())
            Fold3DSNotificationsStore.post(
                context = context,
                category = Fold3DSNotificationsStore.Category.PEDOMETER,
                iconEmoji = "🪙",
                title = context.getString(org.citra.citra_emu.R.string.fold3ds_notice_coins_title, deltaCoins),
                body = context.getString(org.citra.citra_emu.R.string.fold3ds_notice_coins_body, todaySteps, coins),
                dedupeKey = "coins_${today}_${alreadyEarned + deltaCoins}"
            )
        }
        onUpdatedCallback?.invoke(todaySteps, coins)
    }

    private fun ensureDayRolledOver(context: Context) {
        val today = dayFormat.format(Date())
        val p = prefs(context)
        if (p.getString(KEY_LAST_DAY, "") != today) {
            p.edit {
                putString(KEY_LAST_DAY, today)
                putInt(KEY_DAY_BASE_SENSOR, -1)
                putInt(KEY_TODAY_STEPS, 0)
                putInt(KEY_TODAY_COINS_EARNED, 0)
            }
        }
    }

    private fun syncCoinsFromSystemSave(context: Context) {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        try {
            SystemSaveGame.load()
            val sysCoins = SystemSaveGame.getPlayCoins().coerceIn(0, MAX_TOTAL_COINS)
            val local = prefs(context).getInt(KEY_LOCAL_PLAY_COINS, -1)
            if (local < 0) {
                prefs(context).edit { putInt(KEY_LOCAL_PLAY_COINS, sysCoins) }
            } else if (sysCoins != local) {
                // Keep SystemSaveGame authoritative if changed inside a 3DS title
                prefs(context).edit { putInt(KEY_LOCAL_PLAY_COINS, sysCoins) }
            }
        } catch (_: Throwable) {
        }
    }

    private fun writeCoinsToSystemSave(coins: Int) {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return
        try {
            SystemSaveGame.load()
            SystemSaveGame.setPlayCoins(coins.coerceIn(0, MAX_TOTAL_COINS))
            SystemSaveGame.save()
        } catch (_: Throwable) {
        }
    }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
}
