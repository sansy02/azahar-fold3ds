// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.Log

/**
 * Official-First Nintendo 3DS Dual-Screen BGM Engine!
 *
 * Audio source resolution order per slot (`home`, `settings`, `eshop`, `miimaker`):
 * 1. **User-imported Official 3DS BGM** (`.bcstm`, `.bcwav`, `.mp3`, `.ogg`, `.wav`, `.m4a` stored
 *    in `filesDir/fold3ds_custom_bgm/`)
 * 2. **Automatically Extracted Official Nintendo 3DS System BGM** from the user's downloaded NUS
 *    NAND system titles (`HOME Menu 00040030`, `System Settings 00040010/0002x000`, `Nintendo eShop
 *    00040010/0002x900`, `Mii Maker 00040010/0002x700`) via [NativeLibrary.extractOfficialBgmFromTitle],
 *    plus automatic discovery of 3DS Theme ExtData (`BgmCache.bin` / `Themes/<theme>/bgm.bcstm`) on SDMC!
 * 3. **Seamless Built-In 3DS Ambient Fallback** (minimalist floating room ambience for HOME Menu,
 *    playful arpeggio groove for System Settings, breezy eShop/Mii Maker grooves) until official
 *    system files are downloaded or official audio is imported.
 *
 * Native `.bcstm` / `.bcwav` streams play via [Fold3DSBcstmDecoder] at their exact original sample
 * rate with sample-accurate `loopStartFrame -> totalFrames` looping and live folder low-pass!
 */
object Fold3DSBgmEngine {

    enum class Mode(val slot: Slot) {
        HOME_LIGHT(Slot.HOME),
        HOME_DARK(Slot.HOME),
        HOME_FOLDER(Slot.HOME),
        SYSTEM_SETTINGS(Slot.SETTINGS),
        ESHOP(Slot.ESHOP),
        MII_MAKER(Slot.MII_MAKER)
    }

    enum class Slot(val fileKey: String) {
        HOME("home"),
        SETTINGS("settings"),
        ESHOP("eshop"),
        MII_MAKER("miimaker")
    }

    enum class SourceKind {
        CUSTOM_IMPORTED,
        OFFICIAL_NAND_EXTRACTED,
        OFFICIAL_THEME_CACHE,
        FALLBACK_SYNTH
    }

    // All 7 regional Nintendo 3DS system Title IDs (CHN/TWN prioritized first!)
    private val HOME_TITLE_IDS = longArrayOf(
        0x000400300000A102L, 0x000400300000B102L, 0x0004003000008F02L,
        0x0004003000008202L, 0x0004003000009802L, 0x000400300000A902L
    )
    private val SETTINGS_TITLE_IDS = longArrayOf(
        0x0004001000026000L, 0x0004001000028000L, 0x0004001000021000L,
        0x0004001000020000L, 0x0004001000022000L, 0x0004001000027000L
    )
    private val ESHOP_TITLE_IDS = longArrayOf(
        0x0004001000028900L, 0x0004001000021900L, 0x0004001000020900L,
        0x0004001000022900L, 0x0004001000027900L
    )
    private val MII_MAKER_TITLE_IDS = longArrayOf(
        0x0004001000026700L, 0x0004001000028700L, 0x0004001000021700L,
        0x0004001000020700L, 0x0004001000022700L, 0x0004001000027700L
    )

    private const val FALLBACK_RATE = 22050
    private const val LOOP_SECONDS = 16
    private const val LOOP_SAMPLES = FALLBACK_RATE * LOOP_SECONDS
    private const val TWO_PI = 2.0 * PI

    private val running = AtomicBoolean(false)
    private val sessionToken = AtomicLong(0L)
    private val extractionBusy = AtomicBoolean(false)

    @Volatile private var desiredMode: Mode = Mode.HOME_LIGHT
    @Volatile private var activeMode: Mode = Mode.HOME_LIGHT
    @Volatile private var activeMediaPlayer: MediaPlayer? = null

    private val decodedOfficialCache = HashMap<String, Fold3DSBcstmDecoder.DecodedStream>()
    private val synthLoopCache = HashMap<Mode, ShortArray>()

    private fun officialDir(context: Context): File =
        File(context.applicationContext.filesDir, "fold3ds_official_bgm").apply { mkdirs() }

    private fun customDir(context: Context): File =
        File(context.applicationContext.filesDir, "fold3ds_custom_bgm").apply { mkdirs() }

    private fun officialFile(context: Context, slot: Slot): File =
        File(officialDir(context), "${slot.fileKey}.bcstm")

    private fun findCustomFile(context: Context, slot: Slot): File? {
        val dir = customDir(context)
        val prefix = "${slot.fileKey}."
        return dir.listFiles()?.firstOrNull { it.isFile && it.name.startsWith(prefix) && it.length() > 128L }
    }

    /** Searches SDMC for official Nintendo 3DS Theme BGM caches (`BgmCache.bin` or `bgm.bcstm`). */
    private fun findSdmcThemeBgmFile(): File? {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return null
        val sdmcRoot = try {
            NativeLibrary.getSdmcRootPath()
        } catch (_: Throwable) {
            ""
        }
        if (sdmcRoot.isBlank()) return null
        val rootDir = File(sdmcRoot)
        if (!rootDir.exists()) return null

        // Check standard 3DS Theme Management ExtData BgmCache.bin (JPN 2cc / USA 2cd / EUR 2ce)
        val extBase = File(rootDir, "Nintendo 3DS/00000000000000000000000000000000/00000000000000000000000000000000/extdata/00000000")
        for (extId in arrayOf("000002cd", "000002cc", "000002ce", "000002cf", "000002d0")) {
            val f = File(extBase, "$extId/user/BgmCache.bin")
            if (f.exists() && f.length() > 4096L) return f
        }
        // Also check common SDMC /Themes/*/bgm.bcstm or /3ds/bgm.bcstm
        val themesDir = File(rootDir, "Themes")
        if (themesDir.isDirectory) {
            themesDir.listFiles()?.forEach { sub ->
                val bgm = File(sub, "bgm.bcstm")
                if (bgm.exists() && bgm.length() > 4096L) return bgm
            }
        }
        val rootBgm = File(rootDir, "bgm.bcstm")
        if (rootBgm.exists() && rootBgm.length() > 4096L) return rootBgm
        return null
    }

    /**
     * Scans installed official Nintendo 3DS NAND titles (downloaded via NUS) on a background thread
     * and extracts their real official `.bcstm`/`.bcwav` BGM streams automatically!
     */
    fun extractOfficialBgmsAsync(context: Context, forceRescan: Boolean = false, onComplete: ((Int) -> Unit)? = null) {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) {
            onComplete?.invoke(0)
            return
        }
        if (!extractionBusy.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        Thread({
            var extractedCount = 0
            try {
                val jobs = listOf(
                    Slot.HOME to HOME_TITLE_IDS,
                    Slot.SETTINGS to SETTINGS_TITLE_IDS,
                    Slot.ESHOP to ESHOP_TITLE_IDS,
                    Slot.MII_MAKER to MII_MAKER_TITLE_IDS
                )
                for ((slot, tids) in jobs) {
                    val out = officialFile(appCtx, slot)
                    if (!forceRescan && out.exists() && out.length() > 4096L) {
                        extractedCount++
                        continue
                    }
                    for (tid in tids) {
                        val ok = try {
                            NativeLibrary.extractOfficialBgmFromTitle(tid, out.absolutePath)
                        } catch (_: Throwable) {
                            false
                        }
                        if (ok && out.exists() && out.length() > 4096L) {
                            synchronized(decodedOfficialCache) {
                                decodedOfficialCache.remove(out.absolutePath)
                            }
                            extractedCount++
                            break
                        }
                    }
                }
                if (extractedCount > 0 && running.get()) {
                    // Hot-reload active BGM immediately so the official track starts playing!
                    val modeToResume = desiredMode
                    stop()
                    start(appCtx, modeToResume)
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSBgmEngine] Official BGM extraction error: ${e.message}")
            } finally {
                extractionBusy.set(false)
                onComplete?.invoke(extractedCount)
            }
        }, "Fold3DS-OfficialBGM-Extract").apply { isDaemon = true }.start()
    }

    /** Imports a user-supplied official 3DS `.bcstm`/`.bcwav`/`.mp3`/`.ogg`/`.wav`/`.m4a` BGM. */
    fun importCustomOfficialBgm(context: Context, slot: Slot, uri: Uri): Boolean {
        val appCtx = context.applicationContext
        return try {
            val dispName = resolveFileName(appCtx, uri).lowercase()
            val ext = when {
                dispName.endsWith(".bcstm") || dispName.endsWith(".cstm") || dispName.endsWith(".bin") -> "bcstm"
                dispName.endsWith(".bcwav") || dispName.endsWith(".cwav") -> "bcwav"
                dispName.endsWith(".ogg") -> "ogg"
                dispName.endsWith(".wav") -> "wav"
                dispName.endsWith(".m4a") -> "m4a"
                dispName.endsWith(".flac") -> "flac"
                else -> "mp3"
            }
            // Clear any previous custom file for this slot
            customDir(appCtx).listFiles()?.forEach {
                if (it.name.startsWith("${slot.fileKey}.")) it.delete()
            }
            val dst = File(customDir(appCtx), "${slot.fileKey}.$ext")
            appCtx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dst).use { output -> input.copyTo(output) }
            } ?: return false
            if (dst.length() < 512L) {
                dst.delete()
                return false
            }
            // Validate BCSTM/BCWAV header if chosen
            if (ext == "bcstm" || ext == "bcwav") {
                val decoded = Fold3DSBcstmDecoder.decodeFile(dst)
                if (decoded == null) {
                    dst.delete()
                    return false
                }
                synchronized(decodedOfficialCache) {
                    decodedOfficialCache[dst.absolutePath] = decoded
                }
            }
            if (running.get() && desiredMode.slot == slot) {
                val m = desiredMode
                stop()
                start(appCtx, m)
            }
            true
        } catch (e: Throwable) {
            Log.error("[Fold3DSBgmEngine] Import failed: ${e.message}")
            false
        }
    }

    fun clearCustomBgm(context: Context, slot: Slot) {
        val appCtx = context.applicationContext
        customDir(appCtx).listFiles()?.forEach {
            if (it.name.startsWith("${slot.fileKey}.")) {
                synchronized(decodedOfficialCache) { decodedOfficialCache.remove(it.absolutePath) }
                it.delete()
            }
        }
        if (running.get() && desiredMode.slot == slot) {
            val m = desiredMode
            stop()
            start(appCtx, m)
        }
    }

    fun detectSourceKind(context: Context, slot: Slot): SourceKind {
        if (findCustomFile(context, slot) != null) return SourceKind.CUSTOM_IMPORTED
        val off = officialFile(context, slot)
        if (off.exists() && off.length() > 4096L) return SourceKind.OFFICIAL_NAND_EXTRACTED
        if (slot == Slot.HOME && findSdmcThemeBgmFile() != null) return SourceKind.OFFICIAL_THEME_CACHE
        return SourceKind.FALLBACK_SYNTH
    }

    @Synchronized
    fun start(context: Context, mode: Mode) {
        val appCtx = context.applicationContext
        desiredMode = mode
        if (!Fold3DSPreferences.isBgmEnabled(appCtx) ||
            !Fold3DSPreferences.isSoundEffectsEnabled(appCtx)
        ) {
            stop()
            return
        }

        // If already playing the exact same slot & folder state, keep smooth continuity!
        if (running.get() && activeMode == mode) return

        // Stop any previous session cleanly before starting new track
        stopInternal()

        val myToken = sessionToken.incrementAndGet()
        running.set(true)
        activeMode = mode

        // Priority 1: Custom imported standard Android audio (.mp3/.ogg/.wav/.m4a) via MediaPlayer
        val custom = findCustomFile(appCtx, mode.slot)
        if (custom != null && !custom.name.endsWith(".bcstm") && !custom.name.endsWith(".bcwav")) {
            if (startMediaPlayerLoop(custom, muffled = (mode == Mode.HOME_FOLDER), token = myToken)) {
                return
            }
        }

        // Priority 2: Native Official 3DS BCSTM / BCWAV stream (Custom BCSTM -> Extracted NAND -> SDMC BgmCache.bin)
        val bcstmFile = when {
            custom != null && (custom.name.endsWith(".bcstm") || custom.name.endsWith(".bcwav")) -> custom
            officialFile(appCtx, mode.slot).let { it.exists() && it.length() > 4096L } -> officialFile(appCtx, mode.slot)
            mode.slot == Slot.HOME -> findSdmcThemeBgmFile()
            else -> null
        }

        val t = Thread({
            var track: AudioTrack? = null
            try {
                val decodedOfficial = bcstmFile?.let { f ->
                    synchronized(decodedOfficialCache) {
                        decodedOfficialCache.getOrPut(f.absolutePath) {
                            Fold3DSBcstmDecoder.decodeFile(f) ?: return@let null
                        }
                    }
                }

                if (decodedOfficial != null && running.get() && sessionToken.get() == myToken) {
                    streamDecodedOfficialLoop(decodedOfficial, muffled = (mode == Mode.HOME_FOLDER), token = myToken)
                } else if (running.get() && sessionToken.get() == myToken) {
                    streamFallbackSynthLoop(mode, token = myToken)
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSBgmEngine] Playback thread error: ${e.message}")
            } finally {
                try { track?.stop(); track?.release() } catch (_: Throwable) {}
                if (sessionToken.get() == myToken) {
                    running.set(false)
                }
            }
        }, "Fold3DS-BGM").apply { isDaemon = true }
        t.start()
    }

    fun setMode(context: Context, mode: Mode) {
        if (desiredMode == mode && running.get()) return
        start(context, mode)
    }

    @Synchronized
    fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        sessionToken.incrementAndGet()
        running.set(false)
        try {
            activeMediaPlayer?.stop()
        } catch (_: Throwable) {}
        try {
            activeMediaPlayer?.release()
        } catch (_: Throwable) {}
        activeMediaPlayer = null
    }

    private fun startMediaPlayerLoop(file: File, muffled: Boolean, token: Long): Boolean {
        return try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(file.absolutePath)
                isLooping = true
                val vol = if (muffled) 0.24f else 0.42f
                setVolume(vol, vol)
                prepare()
                if (running.get() && sessionToken.get() == token) {
                    start()
                }
            }
            activeMediaPlayer = mp
            true
        } catch (e: Throwable) {
            Log.error("[Fold3DSBgmEngine] MediaPlayer official BGM error: ${e.message}")
            false
        }
    }

    /** Plays a decoded official Nintendo 3DS `.bcstm` / `.bcwav` with exact hardware loop points! */
    private fun streamDecodedOfficialLoop(
        stream: Fold3DSBcstmDecoder.DecodedStream,
        muffled: Boolean,
        token: Long
    ) {
        val chMask = if (stream.channelCount >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(
            stream.sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(stream.sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(chMask)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            track.play()
            val ch = stream.channelCount
            val chunkFrames = 1024
            val chunk = ShortArray(chunkFrames * ch)
            var framePos = 0
            var fadeGain = 0.0f
            val targetGain = if (muffled) 0.48f else 0.72f
            var lpL = 0f
            var lpR = 0f

            while (running.get() && sessionToken.get() == token) {
                for (f in 0 until chunkFrames) {
                    fadeGain += (targetGain - fadeGain) * 0.0007f
                    val base = framePos * ch
                    if (ch == 2) {
                        var l = stream.pcm[base].toFloat()
                        var r = stream.pcm[base + 1].toFloat()
                        if (muffled) {
                            lpL += (l - lpL) * 0.16f
                            lpR += (r - lpR) * 0.16f
                            l = lpL; r = lpR
                        }
                        chunk[f * 2] = (l * fadeGain).toInt().coerceIn(-32767, 32767).toShort()
                        chunk[f * 2 + 1] = (r * fadeGain).toInt().coerceIn(-32767, 32767).toShort()
                    } else {
                        var m = stream.pcm[base].toFloat()
                        if (muffled) {
                            lpL += (m - lpL) * 0.16f
                            m = lpL
                        }
                        chunk[f] = (m * fadeGain).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    framePos++
                    if (framePos >= stream.totalFrames) {
                        framePos = if (stream.loopFlag) stream.loopStartFrame else 0
                    }
                }
                if (track.write(chunk, 0, chunk.size) <= 0) break
            }
        } finally {
            try { track.stop() } catch (_: Throwable) {}
            try { track.release() } catch (_: Throwable) {}
        }
    }

    private fun streamFallbackSynthLoop(mode: Mode, token: Long) {
        val minBuf = AudioTrack.getMinBufferSize(
            FALLBACK_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(FALLBACK_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            track.play()
            val activeLoop = getOrSynthLoop(mode)
            var pos = 0
            val chunk = ShortArray(1024)
            var fadeGain = 0f
            val targetGain = 0.24f

            while (running.get() && sessionToken.get() == token) {
                for (i in chunk.indices) {
                    fadeGain += (targetGain - fadeGain) * 0.0008f
                    val s = activeLoop[(pos + i) % activeLoop.size].toFloat()
                    chunk[i] = (s * fadeGain).toInt().coerceIn(-32767, 32767).toShort()
                }
                pos = (pos + chunk.size) % activeLoop.size
                if (track.write(chunk, 0, chunk.size) <= 0) break
            }
        } finally {
            try { track.stop() } catch (_: Throwable) {}
            try { track.release() } catch (_: Throwable) {}
        }
    }

    @Synchronized
    private fun getOrSynthLoop(mode: Mode): ShortArray = synthLoopCache.getOrPut(mode) {
        when (mode) {
            Mode.HOME_LIGHT -> synthesize3DSFloatingRoomAmbience(dark = false, muffled = false)
            Mode.HOME_DARK -> synthesize3DSFloatingRoomAmbience(dark = true, muffled = false)
            Mode.HOME_FOLDER -> synthesize3DSFloatingRoomAmbience(dark = false, muffled = true)
            Mode.SYSTEM_SETTINGS -> synthesizeGrooveLoop(
                notes = doubleArrayOf(
                    392.00, 493.88, 587.33, 783.99, 440.00, 523.25, 659.25, 880.00,
                    349.23, 440.00, 523.25, 698.46, 392.00, 493.88, 659.25, 783.99
                ),
                stepSec = 0.50
            )
            Mode.ESHOP -> synthesizeGrooveLoop(
                notes = doubleArrayOf(
                    523.25, 659.25, 783.99, 1046.50, 880.00, 783.99, 659.25, 587.33,
                    523.25, 587.33, 659.25, 783.99, 659.25, 587.33, 523.25, 392.00
                ),
                stepSec = 0.40
            )
            Mode.MII_MAKER -> synthesizeGrooveLoop(
                notes = doubleArrayOf(
                    329.63, 392.00, 440.00, 523.25, 493.88, 440.00, 392.00, 329.63,
                    349.23, 440.00, 523.25, 587.33, 523.25, 440.00, 392.00, 392.00
                ),
                stepSec = 0.36
            )
        }
    }

    /**
     * Authentic minimalist floating white-room harmonic breath matching real Nintendo 3DS Basic
     * HOME Menu ambience (used only as a clean fallback until official NAND/BCSTM is loaded).
     */
    private fun synthesize3DSFloatingRoomAmbience(dark: Boolean, muffled: Boolean): ShortArray {
        val out = FloatArray(LOOP_SAMPLES)
        val freqs = if (dark) {
            doubleArrayOf(130.81, 196.00, 246.94, 293.66, 392.00)
        } else {
            doubleArrayOf(174.61, 261.63, 329.63, 392.00, 523.25)
        }
        for (i in 0 until LOOP_SAMPLES) {
            val t = i.toDouble() / FALLBACK_RATE
            val swell1 = 0.52 + 0.48 * sin(TWO_PI * (t / 8.0))
            val swell2 = 0.55 + 0.45 * cos(TWO_PI * (t / 16.0))
            var sum = 0.0
            for (k in freqs.indices) {
                val f = freqs[k]
                val detune = 1.0 + (k - 2) * 0.0006
                val mod = 0.72 + 0.28 * sin(TWO_PI * (t / (4.0 + k * 2.0)) + k)
                sum += sin(TWO_PI * f * detune * t) * mod / freqs.size
            }
            out[i] = (sum * (0.45 * swell1 + 0.35 * swell2)).toFloat()
        }
        if (muffled) {
            var lp = 0f
            for (i in out.indices) {
                lp += (out[i] - lp) * 0.14f
                out[i] = lp * 0.88f
            }
        }
        return toPcm16(out)
    }

    private fun synthesizeGrooveLoop(notes: DoubleArray, stepSec: Double): ShortArray {
        val out = FloatArray(LOOP_SAMPLES)
        for (i in 0 until LOOP_SAMPLES) {
            val t = i.toDouble() / FALLBACK_RATE
            val stepIdx = (t / stepSec).toInt()
            val dt = t - stepIdx * stepSec
            val note = notes[stepIdx % notes.size]
            val att = (dt / 0.008).coerceAtMost(1.0)
            val dec = exp(-dt * 8.2)
            val pluck = (sin(TWO_PI * note * dt) * 0.80 + sin(TWO_PI * note * 2.0 * dt) * 0.20) * att * dec
            val bassNote = notes[(stepIdx / 4 * 4) % notes.size] * 0.5
            val bass = sin(TWO_PI * bassNote * t) * 0.34
            out[i] = (pluck * 0.42 + bass * 0.44).toFloat()
        }
        return toPcm16(out)
    }

    private fun toPcm16(src: FloatArray): ShortArray {
        val pcm = ShortArray(src.size)
        for (i in src.indices) {
            pcm[i] = (src[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return pcm
    }

    private fun resolveFileName(context: Context, uri: Uri): String = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment ?: "bgm.bcstm"
    } catch (_: Throwable) {
        uri.lastPathSegment ?: "bgm.bcstm"
    }
}
