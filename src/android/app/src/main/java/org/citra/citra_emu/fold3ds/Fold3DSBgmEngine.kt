// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import org.citra.citra_emu.utils.Log

/**
 * Original, royalty-free procedural ambient BGM synthesizer capturing the signature airy,
 * glassy, floating-room soundscape of a real Nintendo 3DS HOME Menu & System Settings.
 *
 * Modes:
 * - [Mode.HOME_LIGHT]: Luminous Cmaj9 / Fmaj9 / G6 glassy Rhodes + celesta droplets
 * - [Mode.HOME_DARK]: Warm starry nocturnal electric-piano pads (Basic Black / dark shell)
 * - [Mode.HOME_FOLDER]: Soft low-pass muffled variation while browsing inside a 3DS Folder
 * - [Mode.SYSTEM_SETTINGS]: Clean, rhythmic 3DS System Settings ambient arpeggio pulse
 *
 * Smoothly fades in/out without stealing game audio focus and stops immediately when launching
 * any game or entering background.
 */
object Fold3DSBgmEngine {

    enum class Mode {
        HOME_LIGHT,
        HOME_DARK,
        HOME_FOLDER,
        SYSTEM_SETTINGS
    }

    private const val SAMPLE_RATE = 22050
    private const val LOOP_SECONDS = 16
    private const val LOOP_SAMPLES = SAMPLE_RATE * LOOP_SECONDS
    private const val TWO_PI = 2.0 * PI

    private val running = AtomicBoolean(false)
    private val sessionToken = AtomicLong(0L)
    @Volatile private var desiredMode: Mode = Mode.HOME_LIGHT
    @Volatile private var currentMode: Mode = Mode.HOME_LIGHT
    @Volatile private var masterGain: Float = 0.0f
    @Volatile private var targetGain: Float = 0.24f
    @Volatile private var playbackThread: Thread? = null

    private val loopCache = HashMap<Mode, ShortArray>()

    @Synchronized
    fun start(context: Context, mode: Mode) {
        desiredMode = mode
        if (!Fold3DSPreferences.isBgmEnabled(context) ||
            !Fold3DSPreferences.isSoundEffectsEnabled(context)
        ) {
            stop()
            return
        }
        targetGain = 0.23f
        if (running.get()) return
        val myToken = sessionToken.incrementAndGet()
        running.set(true)
        currentMode = mode
        masterGain = 0f

        val t = Thread({
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                var activeLoop = getOrSynthLoop(currentMode)
                var pos = 0
                val chunk = ShortArray(1024)
                var crossfade = 1.0f
                var prevLoop: ShortArray? = null

                while (running.get() && sessionToken.get() == myToken) {
                    val want = desiredMode
                    if (want != currentMode) {
                        prevLoop = activeLoop
                        currentMode = want
                        activeLoop = getOrSynthLoop(want)
                        crossfade = 0.0f
                    }

                    val tgt = targetGain
                    for (i in chunk.indices) {
                        masterGain += (tgt - masterGain) * 0.0008f
                        val idx = (pos + i) % activeLoop.size
                        var s = activeLoop[idx].toFloat()
                        if (prevLoop != null && crossfade < 1.0f) {
                            val ps = prevLoop[idx % prevLoop.size].toFloat()
                            s = ps * (1f - crossfade) + s * crossfade
                            crossfade = (crossfade + 0.00018f).coerceAtMost(1.0f)
                            if (crossfade >= 1.0f) prevLoop = null
                        }
                        chunk[i] = (s * masterGain).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    pos = (pos + chunk.size) % activeLoop.size
                    val written = track.write(chunk, 0, chunk.size)
                    if (written <= 0) break
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSBgmEngine] Playback loop error: ${e.message}")
            } finally {
                if (sessionToken.get() == myToken) {
                    running.set(false)
                }
                try {
                    track?.stop()
                } catch (_: Throwable) {
                }
                try {
                    track?.release()
                } catch (_: Throwable) {
                }
            }
        }, "Fold3DS-BGM").apply { isDaemon = true }
        playbackThread = t
        t.start()
    }

    fun setMode(context: Context, mode: Mode) {
        desiredMode = mode
        if (Fold3DSPreferences.isBgmEnabled(context) &&
            Fold3DSPreferences.isSoundEffectsEnabled(context)
        ) {
            if (!running.get()) start(context, mode)
        } else {
            stop()
        }
    }

    @Synchronized
    fun stop() {
        targetGain = 0f
        sessionToken.incrementAndGet()
        running.set(false)
        playbackThread = null
    }

    @Synchronized
    private fun getOrSynthLoop(mode: Mode): ShortArray {
        return loopCache.getOrPut(mode) {
            when (mode) {
                Mode.HOME_LIGHT -> synthesizeHomeLoop(dark = false, muffled = false)
                Mode.HOME_DARK -> synthesizeHomeLoop(dark = true, muffled = false)
                Mode.HOME_FOLDER -> synthesizeHomeLoop(dark = false, muffled = true)
                Mode.SYSTEM_SETTINGS -> synthesizeSystemSettingsLoop()
            }
        }
    }

    /**
     * Synthesizes a seamless 16-second airy Nintendo 3DS HOME-style glass pad + gentle bell loop.
     */
    private fun synthesizeHomeLoop(dark: Boolean, muffled: Boolean): ShortArray {
        val out = FloatArray(LOOP_SAMPLES)
        // 4 floating 4-second chords (pure seamless periodic cycle)
        val chords = if (dark) {
            arrayOf(
                doubleArrayOf(196.00, 246.94, 293.66, 369.99), // Gmaj7
                doubleArrayOf(164.81, 246.94, 293.66, 392.00), // Em9
                doubleArrayOf(130.81, 196.00, 246.94, 329.63), // Cmaj7
                doubleArrayOf(146.83, 220.00, 261.63, 329.63)  // D9sus4
            )
        } else {
            arrayOf(
                doubleArrayOf(261.63, 329.63, 392.00, 493.88, 587.33), // Cmaj9
                doubleArrayOf(220.00, 261.63, 329.63, 392.00, 493.88), // Am9
                doubleArrayOf(174.61, 261.63, 329.63, 392.00, 440.00), // Fmaj9
                doubleArrayOf(196.00, 246.94, 329.63, 392.00, 440.00)  // G6/9
            )
        }

        // Delicate celesta/marimba glass droplets spaced gently across the 16 seconds
        val droplets = if (dark) {
            arrayOf(
                0.5 to 587.33, 2.2 to 739.99, 4.5 to 659.25, 6.8 to 493.88,
                8.5 to 523.25, 10.6 to 659.25, 12.6 to 587.33, 14.4 to 783.99
            )
        } else {
            arrayOf(
                0.4 to 783.99, 1.8 to 987.77, 3.1 to 1174.66,
                4.6 to 880.00, 6.2 to 1046.50,
                8.4 to 659.25, 9.9 to 783.99, 11.2 to 1046.50,
                12.5 to 880.00, 14.0 to 783.99, 15.1 to 659.25
            )
        }

        for (i in 0 until LOOP_SAMPLES) {
            val t = i.toDouble() / SAMPLE_RATE
            val chordIdx = ((t / 4.0).toInt()).coerceIn(0, 3)
            val localT = t - chordIdx * 4.0
            // Smooth raised-cosine pad envelope per 4-second bar
            val padEnv = 0.5 - 0.5 * cos(TWO_PI * (localT / 4.0))
            val breath = 0.85 + 0.15 * sin(TWO_PI * (t / 8.0))
            var pad = 0.0
            val chord = chords[chordIdx]
            for (nIdx in chord.indices) {
                val f = chord[nIdx]
                val w = sin(TWO_PI * f * t) * 0.78 + sin(TWO_PI * f * 2.0 * t) * 0.14
                pad += w / chord.size
            }
            var sum = pad * (0.28 + 0.44 * padEnv) * breath

            // Add glassy bell droplets
            for ((startSec, freq) in droplets) {
                var dt = t - startSec
                if (dt < 0.0) dt += LOOP_SECONDS
                if (dt in 0.0..1.6) {
                    val att = (dt / 0.012).coerceAtMost(1.0)
                    val dec = exp(-dt * 3.8)
                    val bell = sin(TWO_PI * freq * dt) * 0.82 + sin(TWO_PI * freq * 2.0 * dt) * 0.18
                    sum += bell * att * dec * (if (muffled) 0.14 else 0.28)
                }
            }
            out[i] = sum.toFloat()
        }

        if (muffled) {
            // Soft low-pass warmth when inside a 3DS folder
            var lp = 0f
            for (i in out.indices) {
                lp += (out[i] - lp) * 0.16f
                out[i] = lp * 0.92f
            }
        }
        return toPcm16(out)
    }

    /**
     * Synthesizes a crisp, playful 3DS System Settings rhythmic glassy arpeggio loop (16s).
     */
    private fun synthesizeSystemSettingsLoop(): ShortArray {
        val out = FloatArray(LOOP_SAMPLES)
        val arpNotes = doubleArrayOf(
            392.00, 493.88, 587.33, 783.99,
            440.00, 523.25, 659.25, 880.00,
            349.23, 440.00, 523.25, 698.46,
            392.00, 493.88, 659.25, 783.99
        )
        val stepSec = 0.5 // 120 BPM eighth-feel clean pulse
        for (i in 0 until LOOP_SAMPLES) {
            val t = i.toDouble() / SAMPLE_RATE
            val stepIdx = (t / stepSec).toInt()
            val dt = t - stepIdx * stepSec
            val note = arpNotes[stepIdx % arpNotes.size]
            val att = (dt / 0.008).coerceAtMost(1.0)
            val dec = exp(-dt * 8.5)
            val pluck = (sin(TWO_PI * note * dt) * 0.80 + sin(TWO_PI * note * 2.0 * dt) * 0.20) * att * dec

            // Soft bass foundation every 2 seconds
            val bassNote = arpNotes[(stepIdx / 4 * 4) % arpNotes.size] * 0.5
            val bass = sin(TWO_PI * bassNote * t) * 0.34
            out[i] = (pluck * 0.42 + bass * 0.45).toFloat()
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
}
