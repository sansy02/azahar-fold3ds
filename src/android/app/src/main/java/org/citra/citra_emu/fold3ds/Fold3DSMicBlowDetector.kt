// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Lightweight ambient microphone blow/sound detector powering the classic Nintendo 3DS HOME Menu
 * Easter egg: blowing into the microphone spins the top-screen 3D software icon with physics inertia!
 *
 * Only listens while the HOME desktop is actively foregrounded, user preference is enabled, and
 * RECORD_AUDIO permission is already granted; automatically stops on pause.
 */
class Fold3DSMicBlowDetector(
    private val context: Context,
    private val onBlowStrength: (strength: Float) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var workerThread: Thread? = null

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        if (!Fold3DSPreferences.isMicSpinEnabled(context)) return
        if (!hasMicPermission()) return
        if (!running.compareAndSet(false, true)) return

        val t = Thread({
            var recorder: AudioRecord? = null
            try {
                val sampleRate = 8000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(1024)
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    return@Thread
                }
                recorder.startRecording()
                val buf = ShortArray(256)
                while (running.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val v = buf[i].toDouble()
                            sumSq += v * v
                        }
                        val rms = sqrt(sumSq / read)
                        // Quiet room ~100-500; blowing/loud voice ~2800-18000
                        if (rms > 2600.0) {
                            val strength = ((rms - 2600.0) / 11000.0).toFloat().coerceIn(0.15f, 1.0f)
                            mainHandler.post {
                                if (running.get()) onBlowStrength(strength)
                            }
                        }
                    }
                    Thread.sleep(45L)
                }
            } catch (_: Throwable) {
            } finally {
                running.set(false)
                try {
                    recorder?.stop()
                } catch (_: Throwable) {
                }
                try {
                    recorder?.release()
                } catch (_: Throwable) {
                }
            }
        }, "Fold3DS-MicBlow").apply { isDaemon = true }
        workerThread = t
        t.start()
    }

    fun stop() {
        running.set(false)
        workerThread = null
    }
}
