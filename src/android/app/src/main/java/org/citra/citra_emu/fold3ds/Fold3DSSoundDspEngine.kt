// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.citra.citra_emu.utils.Log

/**
 * Authentic Nintendo 3DS Sound (任天堂 3DS 声音) 10-slot Voice Recorder & Real-Time DSP Engine.
 *
 * Records up to 10 clips (10 seconds each, 22.05 kHz 16-bit mono PCM WAV) and plays them back
 * with authentic 3DS Sound voice filters (Normal / Parakeet / Robot / Echo / 8-Bit / Giant) plus
 * continuous pitch & speed sliders, streaming live RMS amplitude to drive the Parakeet visualizer.
 */
object Fold3DSSoundDspEngine {
    const val SAMPLE_RATE = 22050
    const val MAX_CLIPS = 10
    const val MAX_RECORD_SECONDS = 10
    private const val DIR_NAME = "fold3ds_sound_clips_v1"

    enum class VoiceFilter(val code: Int) {
        NORMAL(0),
        PARAKEET(1),
        ROBOT(2),
        ECHO(3),
        RETRO_8BIT(4),
        GIANT(5)
    }

    data class ClipInfo(
        val slotIndex: Int,
        val exists: Boolean,
        val durationSec: Float
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isRecordingFlag = AtomicBoolean(false)
    private val isPlayingFlag = AtomicBoolean(false)

    @Volatile private var activeAudioTrack: AudioTrack? = null

    fun hasRecordPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun clipsDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun clipFile(context: Context, slot: Int): File =
        File(clipsDir(context), "clip_${slot.coerceIn(0, MAX_CLIPS - 1)}.wav")

    fun getClipInfo(context: Context, slot: Int): ClipInfo {
        val f = clipFile(context, slot)
        if (!f.exists() || f.length() <= 44L) {
            return ClipInfo(slot, false, 0f)
        }
        val pcmBytes = (f.length() - 44L).coerceAtLeast(0L)
        val samples = pcmBytes / 2L
        return ClipInfo(slot, true, samples.toFloat() / SAMPLE_RATE.toFloat())
    }

    fun deleteClip(context: Context, slot: Int) {
        try {
            clipFile(context, slot).delete()
        } catch (_: Throwable) {
        }
    }

    fun isRecording(): Boolean = isRecordingFlag.get()

    fun isPlayingClip(): Boolean = isPlayingFlag.get()

    fun stopAll() {
        isRecordingFlag.set(false)
        isPlayingFlag.set(false)
        try {
            activeAudioTrack?.stop()
        } catch (_: Throwable) {
        }
    }

    fun startRecording(
        context: Context,
        slot: Int,
        onLevel: (level01: Float, elapsedSec: Float) -> Unit,
        onFinished: (saved: Boolean, durationSec: Float) -> Unit
    ): Boolean {
        if (!hasRecordPermission(context)) return false
        stopAll()
        if (!isRecordingFlag.compareAndSet(false, true)) return false

        val appCtx = context.applicationContext
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Throwable) {
            Log.error("[Fold3DSSoundDspEngine] AudioRecord init failed: ${e.message}")
            isRecordingFlag.set(false)
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            isRecordingFlag.set(false)
            return false
        }

        Thread({
            val maxSamples = SAMPLE_RATE * MAX_RECORD_SECONDS
            val captured = ShortArray(maxSamples)
            var totalSamples = 0
            val chunk = ShortArray(1024)
            var saved = false
            try {
                recorder.startRecording()
                while (isRecordingFlag.get() && totalSamples < maxSamples) {
                    val toRead = minOf(chunk.size, maxSamples - totalSamples)
                    val read = recorder.read(chunk, 0, toRead)
                    if (read > 0) {
                        System.arraycopy(chunk, 0, captured, totalSamples, read)
                        totalSamples += read
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = chunk[i].toDouble() / 32768.0
                            sumSq += s * s
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        val level = (rms * 4.5f).coerceIn(0f, 1f)
                        val elapsed = totalSamples.toFloat() / SAMPLE_RATE.toFloat()
                        mainHandler.post { onLevel(level, elapsed) }
                    }
                }
                if (totalSamples >= SAMPLE_RATE / 5) {
                    val trimmed = captured.copyOf(totalSamples)
                    writeWav(clipFile(appCtx, slot), trimmed)
                    saved = true
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSSoundDspEngine] Recording error: ${e.message}")
            } finally {
                isRecordingFlag.set(false)
                try {
                    recorder.stop()
                } catch (_: Throwable) {
                }
                try {
                    recorder.release()
                } catch (_: Throwable) {
                }
                val dur = totalSamples.toFloat() / SAMPLE_RATE.toFloat()
                mainHandler.post { onFinished(saved, dur) }
            }
        }, "Fold3DS-SoundRec").start()
        return true
    }

    fun playClipWithDsp(
        context: Context,
        slot: Int,
        filter: VoiceFilter,
        pitchFactor: Float,
        speedFactor: Float,
        onLevel: (level01: Float, progress01: Float) -> Unit,
        onFinished: () -> Unit
    ): Boolean {
        val file = clipFile(context, slot)
        if (!file.exists() || file.length() <= 44L) return false
        stopAll()
        if (!isPlayingFlag.compareAndSet(false, true)) return false

        Thread({
            var track: AudioTrack? = null
            try {
                val rawPcm = readWavPcm(file) ?: return@Thread
                val processed = apply3DSVoiceDsp(rawPcm, filter, pitchFactor, speedFactor)
                if (processed.isEmpty()) return@Thread

                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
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

                activeAudioTrack = track
                track.play()

                val chunkSize = 1024
                var offset = 0
                while (isPlayingFlag.get() && offset < processed.size) {
                    val count = minOf(chunkSize, processed.size - offset)
                    val written = track.write(processed, offset, count)
                    if (written <= 0) break
                    var sumSq = 0.0
                    for (i in offset until (offset + count)) {
                        val s = processed[i].toDouble() / 32768.0
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / count).toFloat()
                    val level = (rms * 4.2f).coerceIn(0f, 1f)
                    offset += count
                    val progress = (offset.toFloat() / processed.size.toFloat()).coerceIn(0f, 1f)
                    mainHandler.post { onLevel(level, progress) }
                }
            } catch (e: Throwable) {
                Log.error("[Fold3DSSoundDspEngine] Playback error: ${e.message}")
            } finally {
                isPlayingFlag.set(false)
                try {
                    track?.stop()
                } catch (_: Throwable) {
                }
                try {
                    track?.release()
                } catch (_: Throwable) {
                }
                activeAudioTrack = null
                mainHandler.post { onFinished() }
            }
        }, "Fold3DS-SoundPlay").start()
        return true
    }

    /**
     * Applies Nintendo 3DS Sound-style resampling & real-time DSP effects to 16-bit PCM.
     */
    private fun apply3DSVoiceDsp(
        input: ShortArray,
        filter: VoiceFilter,
        userPitch: Float,
        userSpeed: Float
    ): ShortArray {
        val filterRateMul = when (filter) {
            VoiceFilter.PARAKEET -> 1.48f
            VoiceFilter.GIANT -> 0.68f
            else -> 1.0f
        }
        // Combined resampling step gives playful 3DS-style chipmunk/giant pitch-speed response
        val step = (userPitch * 0.65f + userSpeed * 0.35f).coerceIn(0.45f, 2.25f) * filterRateMul
        val outLen = ((input.size / step).roundToInt()).coerceIn(1, SAMPLE_RATE * 20)
        val out = FloatArray(outLen)

        for (i in 0 until outLen) {
            val srcPos = i * step
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = (idx0 + 1).coerceAtMost(input.lastIndex)
            val frac = srcPos - idx0
            val s0 = input[idx0].toFloat() / 32768f
            val s1 = input[idx1].toFloat() / 32768f
            out[i] = s0 + (s1 - s0) * frac
        }

        when (filter) {
            VoiceFilter.ROBOT -> {
                // Classic 3DS metallic ring-modulator robot voice (58 Hz + 116 Hz carrier)
                val twoPi = 2.0 * PI
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val carrier = 0.65 * sin(twoPi * 58.0 * t) + 0.35 * sin(twoPi * 116.0 * t)
                    out[i] = (out[i] * carrier.toFloat() * 1.45f).coerceIn(-1f, 1f)
                }
            }
            VoiceFilter.ECHO -> {
                // Concert hall multi-tap feedback delay
                val delaySamples = (SAMPLE_RATE * 0.21f).toInt()
                val extended = FloatArray(out.size + delaySamples * 2)
                for (i in out.indices) extended[i] = out[i]
                for (i in delaySamples until extended.size) {
                    extended[i] = (extended[i] + extended[i - delaySamples] * 0.52f).coerceIn(-1f, 1f)
                }
                return floatToPcm16(extended)
            }
            VoiceFilter.RETRO_8BIT -> {
                // Classic Game Boy / NES 8-bit sample-and-hold + 4-bit quantizer
                val hold = 4
                var held = 0f
                for (i in out.indices) {
                    if (i % hold == 0) {
                        held = ((out[i] * 12f).roundToInt() / 12f).coerceIn(-1f, 1f)
                    }
                    out[i] = held
                }
            }
            VoiceFilter.PARAKEET -> {
                // Crisp high-pass bright parakeet boost
                var prev = 0f
                for (i in out.indices) {
                    val cur = out[i]
                    out[i] = ((cur - prev * 0.55f) * 1.35f).coerceIn(-1f, 1f)
                    prev = cur
                }
            }
            VoiceFilter.GIANT -> {
                // Warm low-pass bass boost
                var lp = 0f
                for (i in out.indices) {
                    lp += (out[i] - lp) * 0.32f
                    out[i] = (lp * 1.45f).coerceIn(-1f, 1f)
                }
            }
            VoiceFilter.NORMAL -> Unit
        }

        // Normalize gently so quiet phone recordings sound punchy like a real 3DS speaker
        var peak = 0.05f
        for (v in out) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val gain = (0.88f / peak).coerceIn(1.0f, 2.8f)
        for (i in out.indices) {
            out[i] = (out[i] * gain).coerceIn(-1f, 1f)
        }
        return floatToPcm16(out)
    }

    private fun floatToPcm16(samples: FloatArray): ShortArray {
        val pcm = ShortArray(samples.size)
        for (i in samples.indices) {
            pcm[i] = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        }
        return pcm
    }

    private fun readWavPcm(file: File): ShortArray? {
        val bytes = file.readBytes()
        if (bytes.size <= 44) return null
        val sampleCount = (bytes.size - 44) / 2
        val out = ShortArray(sampleCount)
        val bb = ByteBuffer.wrap(bytes, 44, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            out[i] = bb.short
        }
        return out
    }

    private fun writeWav(file: File, samples: ShortArray) {
        val dataBytes = samples.size * 2
        val totalLen = 36 + dataBytes
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalLen)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(SAMPLE_RATE)
        buf.putInt(SAMPLE_RATE * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (s in samples) buf.putShort(s)
        FileOutputStream(file).use { it.write(buf.array()) }
    }
}
