// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.citra.citra_emu.utils.Log

/**
 * App-scoped, low-latency procedural Nintendo 3DS-inspired UI sound effect engine.
 *
 * Synthesizes warm, glassy handheld chimes as tiny 22.05 kHz 16-bit PCM WAV files inside
 * cacheDir once and plays them through a single shared Android [SoundPool] without stealing
 * audio focus from games or bundling copyrighted assets.
 */
object Fold3DSSoundEffects {

    private const val SAMPLE_RATE = 22050
    private const val TWO_PI = 2.0 * PI

    private val initialized = AtomicBoolean(false)
    private val synthExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Fold3DS-SFX-Synth").apply { isDaemon = true }
    }

    @Volatile private var soundPool: SoundPool? = null
    @Volatile private var idCursor: Int = 0
    @Volatile private var idConfirm: Int = 0
    @Volatile private var idCancel: Int = 0
    @Volatile private var idZoomIn: Int = 0
    @Volatile private var idZoomOut: Int = 0
    @Volatile private var idHomeOpen: Int = 0
    @Volatile private var idHomeClose: Int = 0
    @Volatile private var idPin: Int = 0
    @Volatile private var idGiftUnwrap: Int = 0
    @Volatile private var idShutter: Int = 0
    @Volatile private var idFolderOpen: Int = 0
    @Volatile private var idFolderClose: Int = 0
    @Volatile private var idDrum: Int = 0
    @Volatile private var idTambourine: Int = 0
    @Volatile private var idClap: Int = 0
    @Volatile private var idWoodblock: Int = 0
    @Volatile private var idParakeet: Int = 0
    @Volatile private var idBootChime: Int = 0

    fun ensureInitialized(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val pool = SoundPool.Builder()
            .setMaxStreams(5)
            .setAudioAttributes(attrs)
            .build()
        soundPool = pool

        synthExecutor.execute {
            try {
                val dir = File(appContext.cacheDir, "fold3ds_sfx_v1")
                if (!dir.exists()) dir.mkdirs()

                idCursor = loadSynth(pool, File(dir, "cursor.wav")) { synthesizeCursor() }
                idConfirm = loadSynth(pool, File(dir, "confirm.wav")) { synthesizeConfirm() }
                idCancel = loadSynth(pool, File(dir, "cancel.wav")) { synthesizeCancel() }
                idZoomIn = loadSynth(pool, File(dir, "zoom_in.wav")) { synthesizeZoom(zoomIn = true) }
                idZoomOut = loadSynth(pool, File(dir, "zoom_out.wav")) { synthesizeZoom(zoomIn = false) }
                idHomeOpen = loadSynth(pool, File(dir, "home_open.wav")) { synthesizeHomeOpen() }
                idHomeClose = loadSynth(pool, File(dir, "home_close.wav")) { synthesizeHomeClose() }
                idPin = loadSynth(pool, File(dir, "pin.wav")) { synthesizePin() }
                idGiftUnwrap = loadSynth(pool, File(dir, "gift_unwrap.wav")) { synthesizeGiftUnwrap() }
                idShutter = loadSynth(pool, File(dir, "shutter.wav")) { synthesizeShutter() }
                idFolderOpen = loadSynth(pool, File(dir, "folder_open.wav")) { synthesizeFolder(opening = true) }
                idFolderClose = loadSynth(pool, File(dir, "folder_close.wav")) { synthesizeFolder(opening = false) }
                idDrum = loadSynth(pool, File(dir, "perc_drum.wav")) { synthesizeDrum() }
                idTambourine = loadSynth(pool, File(dir, "perc_tambourine.wav")) { synthesizeTambourine() }
                idClap = loadSynth(pool, File(dir, "perc_clap.wav")) { synthesizeClap() }
                idWoodblock = loadSynth(pool, File(dir, "perc_woodblock.wav")) { synthesizeWoodblock() }
                idParakeet = loadSynth(pool, File(dir, "parakeet_chirp.wav")) { synthesizeParakeetChirp() }
                idBootChime = loadSynth(pool, File(dir, "boot_chime.wav")) { synthesizeBootChime() }
            } catch (e: Throwable) {
                Log.error("[Fold3DSSoundEffects] Init failed: ${e.message}")
            }
        }
    }

    fun playCursorMove(context: Context) = play(context, idCursor, 0.42f)

    fun playConfirmLaunch(context: Context) = play(context, idConfirm, 0.52f)

    fun playBackCancel(context: Context) = play(context, idCancel, 0.44f)

    fun playZoomStep(context: Context, zoomIn: Boolean) =
        play(context, if (zoomIn) idZoomIn else idZoomOut, 0.45f)

    fun playHomeOpen(context: Context) = play(context, idHomeOpen, 0.48f)

    fun playHomeClose(context: Context) = play(context, idHomeClose, 0.42f)

    fun playPinToggle(context: Context) = play(context, idPin, 0.46f)

    fun playGiftUnwrap(context: Context) = play(context, idGiftUnwrap, 0.56f)

    fun playShutter(context: Context) = play(context, idShutter, 0.50f)

    fun playFolderToggle(context: Context, opening: Boolean) =
        play(context, if (opening) idFolderOpen else idFolderClose, 0.46f)

    fun playPercussionDrum(context: Context) = play(context, idDrum, 0.65f)

    fun playPercussionTambourine(context: Context) = play(context, idTambourine, 0.56f)

    fun playPercussionClap(context: Context) = play(context, idClap, 0.60f)

    fun playPercussionWoodblock(context: Context) = play(context, idWoodblock, 0.60f)

    fun playParakeetChirp(context: Context) = play(context, idParakeet, 0.58f)

    fun playBootChime(context: Context) = play(context, idBootChime, 0.50f)

    private fun play(context: Context, soundId: Int, volume: Float) {
        ensureInitialized(context)
        if (soundId == 0) return
        if (!Fold3DSPreferences.isSoundEffectsEnabled(context)) return
        try {
            soundPool?.play(soundId, volume, volume, 1, 0, 1.0f)
        } catch (_: Throwable) {
        }
    }

    private fun loadSynth(pool: SoundPool, file: File, synth: () -> ShortArray): Int {
        if (!file.exists() || file.length() < 64L) {
            writeWav(file, synth())
        }
        return pool.load(file.absolutePath, 1)
    }

    // ==================== PROCEDURAL ACOUSTIC SYNTHESIS ====================

    private fun synthesizeCursor(): ShortArray {
        val n = (SAMPLE_RATE * 0.042).toInt()
        val out = ShortArray(n)
        var phase1 = 0.0
        var phase2 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / n
            val freq = 940.0 + 220.0 * progress
            phase1 += TWO_PI * freq / SAMPLE_RATE
            phase2 += TWO_PI * (freq * 2.0) / SAMPLE_RATE
            val attack = (t / 0.0028).coerceAtMost(1.0)
            val decay = exp(-t * 92.0)
            val sample = (sin(phase1) * 0.82 + sin(phase2) * 0.18) * attack * decay
            out[i] = toPcm16(sample * 0.65)
        }
        return out
    }

    private fun synthesizeConfirm(): ShortArray {
        val n = (SAMPLE_RATE * 0.27).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 659.25, 0.55),
            Triple(0.045, 987.77, 0.58),
            Triple(0.092, 1318.51, 0.65)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.005).coerceAtMost(1.0)
                    val decay = exp(-lt * 16.5)
                    val wave = sin(TWO_PI * freq * lt) * 0.80 +
                        sin(TWO_PI * freq * 2.0 * lt) * 0.15 +
                        sin(TWO_PI * freq * 3.0 * lt) * 0.05
                    sum += wave * attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.52)
        }
        return out
    }

    private fun synthesizeCancel(): ShortArray {
        val n = (SAMPLE_RATE * 0.115).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 720.0, 0.55),
            Triple(0.042, 523.25, 0.62)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.004).coerceAtMost(1.0)
                    val decay = exp(-lt * 34.0)
                    sum += (sin(TWO_PI * freq * lt) * 0.86 + sin(TWO_PI * freq * 2.0 * lt) * 0.14) *
                        attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.58)
        }
        return out
    }

    private fun synthesizeZoom(zoomIn: Boolean): ShortArray {
        val n = (SAMPLE_RATE * 0.075).toInt()
        val out = ShortArray(n)
        val fStart = if (zoomIn) 620.0 else 860.0
        val fEnd = if (zoomIn) 1020.0 else 560.0
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i.toDouble() / n
            val freq = fStart + (fEnd - fStart) * p
            phase += TWO_PI * freq / SAMPLE_RATE
            val attack = (t / 0.0035).coerceAtMost(1.0)
            val decay = exp(-t * 48.0)
            val sample = (sin(phase) * 0.85 + sin(phase * 2.0) * 0.15) * attack * decay
            out[i] = toPcm16(sample * 0.64)
        }
        return out
    }

    private fun synthesizeHomeOpen(): ShortArray {
        val n = (SAMPLE_RATE * 0.18).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 523.25, 0.48),
            Triple(0.020, 783.99, 0.50),
            Triple(0.048, 1046.50, 0.56)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.006).coerceAtMost(1.0)
                    val decay = exp(-lt * 20.0)
                    sum += (sin(TWO_PI * freq * lt) * 0.84 + sin(TWO_PI * freq * 2.0 * lt) * 0.16) *
                        attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.52)
        }
        return out
    }

    private fun synthesizeHomeClose(): ShortArray {
        val n = (SAMPLE_RATE * 0.125).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 880.0, 0.50),
            Triple(0.038, 659.25, 0.56)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.004).coerceAtMost(1.0)
                    val decay = exp(-lt * 30.0)
                    sum += sin(TWO_PI * freq * lt) * attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.56)
        }
        return out
    }

    private fun synthesizePin(): ShortArray {
        val n = (SAMPLE_RATE * 0.145).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 1046.50, 0.52),
            Triple(0.052, 1567.98, 0.58)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.003).coerceAtMost(1.0)
                    val decay = exp(-lt * 28.0)
                    sum += (sin(TWO_PI * freq * lt) * 0.82 + sin(TWO_PI * freq * 2.0 * lt) * 0.18) *
                        attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.52)
        }
        return out
    }

    /** Celebratory sparkling Nintendo 3DS gift-box unwrap fanfare (C5 -> E5 -> G5 -> C6). */
    private fun synthesizeGiftUnwrap(): ShortArray {
        val n = (SAMPLE_RATE * 0.42).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 523.25, 0.50),
            Triple(0.055, 659.25, 0.52),
            Triple(0.110, 783.99, 0.56),
            Triple(0.165, 1046.50, 0.65),
            Triple(0.220, 1567.98, 0.42)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.004).coerceAtMost(1.0)
                    val decay = exp(-lt * 13.5)
                    val wave = sin(TWO_PI * freq * lt) * 0.78 +
                        sin(TWO_PI * freq * 2.0 * lt) * 0.16 +
                        sin(TWO_PI * freq * 3.0 * lt) * 0.06
                    sum += wave * attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.48)
        }
        return out
    }

    /** Crisp 3DS camera shutter snap for HOME Menu screenshots (Y + D-Pad). */
    private fun synthesizeShutter(): ShortArray {
        val n = (SAMPLE_RATE * 0.095).toInt()
        val out = ShortArray(n)
        var seed = 0x5EED1234
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val e1 = exp(-t * 160.0)
            val e2 = if (t >= 0.034) exp(-(t - 0.034) * 140.0) * 0.85 else 0.0
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            val tone = sin(TWO_PI * 1950.0 * t) * 0.35 + noise * 0.65
            out[i] = toPcm16(tone * (e1 + e2) * 0.60)
        }
        return out
    }

    /** Soft wooden 3DS folder open/close chime. */
    private fun synthesizeFolder(opening: Boolean): ShortArray {
        val n = (SAMPLE_RATE * 0.13).toInt()
        val out = ShortArray(n)
        val notes = if (opening) {
            arrayOf(Triple(0.0, 587.33, 0.54), Triple(0.042, 880.0, 0.58))
        } else {
            arrayOf(Triple(0.0, 880.0, 0.54), Triple(0.042, 587.33, 0.56))
        }
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.004).coerceAtMost(1.0)
                    val decay = exp(-lt * 32.0)
                    sum += (sin(TWO_PI * freq * lt) * 0.85 + sin(TWO_PI * freq * 2.0 * lt) * 0.15) *
                        attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.54)
        }
        return out
    }

    /** Punchy 3DS Sound snare/tom drum hit. */
    private fun synthesizeDrum(): ShortArray {
        val n = (SAMPLE_RATE * 0.14).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        var seed = 0x1234ABCD
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 195.0 * exp(-t * 16.0) + 72.0
            phase += TWO_PI * freq / SAMPLE_RATE
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            val body = sin(phase) * exp(-t * 24.0) * 0.78
            val snap = noise * exp(-t * 58.0) * 0.36
            out[i] = toPcm16((body + snap) * 0.85)
        }
        return out
    }

    /** Bright shimmering 3DS Sound tambourine shake. */
    private fun synthesizeTambourine(): ShortArray {
        val n = (SAMPLE_RATE * 0.17).toInt()
        val out = ShortArray(n)
        var seed = 0x77771111
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            val jingle = (sin(TWO_PI * 3850.0 * t) * 0.4 + sin(TWO_PI * 5240.0 * t) * 0.35 + noise * 0.55)
            val env = exp(-t * 22.0) * (0.7 + 0.3 * sin(TWO_PI * 45.0 * t))
            out[i] = toPcm16(jingle * env * 0.65)
        }
        return out
    }

    /** Crisp 3DS Sound hand clap. */
    private fun synthesizeClap(): ShortArray {
        val n = (SAMPLE_RATE * 0.15).toInt()
        val out = ShortArray(n)
        var seed = 0x99ABCDEF.toInt()
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            val burst = exp(-t * 110.0) +
                (if (t >= 0.012) exp(-(t - 0.012) * 100.0) * 0.85 else 0.0) +
                (if (t >= 0.024) exp(-(t - 0.024) * 38.0) * 0.78 else 0.0)
            val bp = noise * (0.65 + 0.35 * sin(TWO_PI * 1400.0 * t))
            out[i] = toPcm16(bp * burst * 0.65)
        }
        return out
    }

    /** Hollow resonant wooden block knock. */
    private fun synthesizeWoodblock(): ShortArray {
        val n = (SAMPLE_RATE * 0.095).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val wave = sin(TWO_PI * 845.0 * t) * 0.75 + sin(TWO_PI * 1690.0 * t) * 0.25
            val env = (t / 0.002).coerceAtMost(1.0) * exp(-t * 48.0)
            out[i] = toPcm16(wave * env * 0.85)
        }
        return out
    }

    /** Joyful Nintendo 3DS Sound green parakeet double chirp! */
    private fun synthesizeParakeetChirp(): ShortArray {
        val n = (SAMPLE_RATE * 0.24).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val chirp1 = if (t < 0.095) {
                val p = t / 0.095
                val f = 1480.0 + 1120.0 * sin(PI * p)
                phase += TWO_PI * f / SAMPLE_RATE
                sin(phase) * sin(PI * p)
            } else {
                0.0
            }
            val chirp2 = if (t in 0.115..0.22) {
                val p = (t - 0.115) / 0.105
                val f = 1720.0 + 1350.0 * p
                sin(TWO_PI * f * (t - 0.115)) * sin(PI * p)
            } else {
                0.0
            }
            out[i] = toPcm16((chirp1 + chirp2) * 0.62)
        }
        return out
    }

    /** Airy, luminous Nintendo 3DS HOME Menu cold-wake crystalline chord! */
    private fun synthesizeBootChime(): ShortArray {
        val n = (SAMPLE_RATE * 0.62).toInt()
        val out = ShortArray(n)
        val notes = arrayOf(
            Triple(0.000, 523.25, 0.42), // C5
            Triple(0.045, 659.25, 0.45), // E5
            Triple(0.095, 783.99, 0.48), // G5
            Triple(0.150, 987.77, 0.46), // B5
            Triple(0.205, 1174.66, 0.52) // D6 (glassy Cmaj9 wake shimmer)
        )
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((start, freq, gain) in notes) {
                val lt = t - start
                if (lt >= 0.0) {
                    val attack = (lt / 0.012).coerceAtMost(1.0)
                    val decay = exp(-lt * 6.8)
                    val wave = sin(TWO_PI * freq * lt) * 0.78 +
                        sin(TWO_PI * freq * 2.0 * lt) * 0.16 +
                        sin(TWO_PI * freq * 3.0 * lt) * 0.06
                    sum += wave * attack * decay * gain
                }
            }
            out[i] = toPcm16(sum * 0.42)
        }
        return out
    }

    private fun toPcm16(value: Double): Short =
        (value.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()

    private fun writeWav(file: File, pcm: ShortArray) {
        val dataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        val body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) body.putShort(s)

        FileOutputStream(file).use { fos ->
            fos.write(header.array())
            fos.write(body.array())
        }
    }
}
