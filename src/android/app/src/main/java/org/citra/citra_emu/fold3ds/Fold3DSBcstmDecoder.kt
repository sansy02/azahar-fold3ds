// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.citra.citra_emu.utils.Log

/**
 * Bit-exact Nintendo 3DS BCSTM (`CSTM`) & BCWAV (`CWAV`) audio decoder!
 *
 * Supports:
 * - PCM8 (`0`), PCM16 (`1`), and Nintendo 4-bit DSP-ADPCM (`2`, exact 11-bit fixed-point filter
 *   matching Citra/Azahar's `audio_core/codec.cpp`: 8-byte frames -> 14 samples, 16 s16 coeffs)
 * - Mono & Stereo interleaved output
 * - Exact seamless `loopFlag` + `loopStartSample` + `totalSamples` extraction so official Nintendo
 *   3DS HOME Menu, System Settings, eShop, Mii Maker, and custom 3DS Theme `bgm.bcstm` /
 *   `BgmCache.bin` streams loop identically to real 3DS hardware!
 */
object Fold3DSBcstmDecoder {

    private val SIGNED_NIBBLES = intArrayOf(
        0, 1, 2, 3, 4, 5, 6, 7, -8, -7, -6, -5, -4, -3, -2, -1
    )

    data class DecodedStream(
        val sampleRate: Int,
        val channelCount: Int,
        val loopFlag: Boolean,
        val loopStartFrame: Int,
        val totalFrames: Int,
        /** Interleaved 16-bit PCM samples (`length == totalFrames * channelCount`). */
        val pcm: ShortArray
    )

    fun decodeFile(file: File): DecodedStream? {
        if (!file.exists() || !file.isFile) return null
        val len = file.length()
        if (len < 0x80L || len > 16L * 1024L * 1024L) return null
        return try {
            decodeBytes(file.readBytes())
        } catch (e: Throwable) {
            Log.error("[Fold3DSBcstmDecoder] Failed to read ${file.name}: ${e.message}")
            null
        }
    }

    fun decodeBytes(bytes: ByteArray): DecodedStream? {
        if (bytes.size < 0x60) return null
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        val bomLE = (bytes[4].toInt() and 0xFF) == 0xFF && (bytes[5].toInt() and 0xFF) == 0xFE
        val bomBE = (bytes[4].toInt() and 0xFF) == 0xFE && (bytes[5].toInt() and 0xFF) == 0xFF
        if (!bomLE && !bomBE) return null
        val buf = ByteBuffer.wrap(bytes).order(if (bomLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        return when (magic) {
            "CSTM" -> decodeBcstm(bytes, buf)
            "CWAV" -> decodeBcwav(bytes, buf)
            else -> null
        }
    }

    private fun decodeBcstm(bytes: ByteArray, buf: ByteBuffer): DecodedStream? {
        val blockCount = buf.getShort(0x10).toInt() and 0xFFFF
        var infoOffset = -1
        var dataOffset = -1
        for (i in 0 until blockCount.coerceAtMost(6)) {
            val entryOff = 0x14 + i * 12
            if (entryOff + 12 > bytes.size) break
            val typeId = buf.getShort(entryOff).toInt() and 0xFFFF
            val offset = buf.getInt(entryOff + 4)
            when (typeId) {
                0x4000 -> infoOffset = offset
                0x4002 -> dataOffset = offset
            }
        }
        if (infoOffset < 0 || dataOffset < 0 || infoOffset + 0x58 > bytes.size || dataOffset + 8 > bytes.size) {
            return null
        }
        if (String(bytes, infoOffset, 4, Charsets.US_ASCII) != "INFO") return null
        if (String(bytes, dataOffset, 4, Charsets.US_ASCII) != "DATA") return null

        val infoBase = infoOffset + 8
        val streamInfoOff = infoBase + buf.getInt(infoBase + 4)
        val chanTableOff = infoBase + buf.getInt(infoBase + 20)
        if (streamInfoOff + 0x38 > bytes.size || chanTableOff + 4 > bytes.size) return null

        val encoding = bytes[streamInfoOff].toInt() and 0xFF
        val loopFlag = (bytes[streamInfoOff + 1].toInt() and 0xFF) != 0
        val rawChannels = bytes[streamInfoOff + 2].toInt() and 0xFF
        val channels = rawChannels.coerceIn(1, 2)
        val sampleRate = buf.getInt(streamInfoOff + 4).coerceIn(8000, 96000)
        val loopStart = buf.getInt(streamInfoOff + 8).coerceAtLeast(0)
        val totalSamplesRaw = buf.getInt(streamInfoOff + 12)
        val blockCnt = buf.getInt(streamInfoOff + 16)
        val blockSize = buf.getInt(streamInfoOff + 20)
        val blockSamples = buf.getInt(streamInfoOff + 24)
        val lastBlockSize = buf.getInt(streamInfoOff + 28)
        val lastBlockSamples = buf.getInt(streamInfoOff + 32)
        val lastBlockPadded = buf.getInt(streamInfoOff + 36)
        val sampleDataRelOff = buf.getInt(streamInfoOff + 0x34)
        val dataStart = dataOffset + 8 + sampleDataRelOff

        if (blockCnt <= 0 || totalSamplesRaw <= 0 || dataStart < 0 || dataStart >= bytes.size) return null
        // Guard memory: max ~120 seconds at 32kHz stereo (~15 MB ShortArray)
        val totalSamples = totalSamplesRaw.coerceAtMost(sampleRate * 125)

        val coeffs = Array(rawChannels.coerceAtLeast(1)) { ShortArray(16) }
        val initYn1 = IntArray(rawChannels.coerceAtLeast(1))
        val initYn2 = IntArray(rawChannels.coerceAtLeast(1))

        if (encoding == 2) {
            val chEntryCount = buf.getInt(chanTableOff).coerceIn(1, rawChannels)
            for (ch in 0 until chEntryCount) {
                val chRefOff = chanTableOff + 4 + ch * 8
                if (chRefOff + 8 > bytes.size) break
                val chInfoOff = chanTableOff + buf.getInt(chRefOff + 4)
                if (chInfoOff + 8 > bytes.size) break
                val dspInfoOff = chInfoOff + buf.getInt(chInfoOff + 4)
                if (dspInfoOff + 0x26 <= bytes.size) {
                    for (k in 0 until 16) {
                        coeffs[ch][k] = buf.getShort(dspInfoOff + k * 2)
                    }
                    initYn1[ch] = buf.getShort(dspInfoOff + 0x22).toInt()
                    initYn2[ch] = buf.getShort(dspInfoOff + 0x24).toInt()
                }
            }
        }

        val outPcm = ShortArray(totalSamples * channels)
        val curYn1 = initYn1.copyOf()
        val curYn2 = initYn2.copyOf()
        var blockCursor = dataStart
        var writtenFrames = 0

        for (b in 0 until blockCnt) {
            if (writtenFrames >= totalSamples) break
            val isLast = (b == blockCnt - 1)
            val stride = if (isLast) lastBlockPadded.coerceAtLeast(lastBlockSize) else blockSize
            val samplesInBlock = (if (isLast) lastBlockSamples else blockSamples)
                .coerceAtMost(totalSamples - writtenFrames)
            if (samplesInBlock <= 0 || stride <= 0) break

            for (ch in 0 until rawChannels) {
                val chOff = blockCursor + ch * stride
                if (ch < channels && chOff >= 0 && chOff < bytes.size) {
                    decodeChannelChunk(
                        bytes = bytes,
                        buf = buf,
                        encoding = encoding,
                        srcOffset = chOff,
                        sampleCount = samplesInBlock,
                        coeffs = coeffs[ch],
                        yn1InOut = curYn1,
                        yn2InOut = curYn2,
                        chIdx = ch,
                        outInterleaved = outPcm,
                        outFrameOffset = writtenFrames,
                        outChannels = channels
                    )
                }
            }
            writtenFrames += samplesInBlock
            blockCursor += stride * rawChannels
        }

        if (writtenFrames < 1024) return null
        val safeLoopStart = if (loopFlag && loopStart in 0 until writtenFrames) loopStart else 0
        return DecodedStream(
            sampleRate = sampleRate,
            channelCount = channels,
            loopFlag = loopFlag,
            loopStartFrame = safeLoopStart,
            totalFrames = writtenFrames,
            pcm = if (writtenFrames == totalSamples) outPcm else outPcm.copyOf(writtenFrames * channels)
        )
    }

    private fun decodeBcwav(bytes: ByteArray, buf: ByteBuffer): DecodedStream? {
        val blockCount = buf.getShort(0x10).toInt() and 0xFFFF
        var infoOffset = -1
        var dataOffset = -1
        for (i in 0 until blockCount.coerceAtMost(4)) {
            val entryOff = 0x14 + i * 12
            if (entryOff + 12 > bytes.size) break
            val typeId = buf.getShort(entryOff).toInt() and 0xFFFF
            val offset = buf.getInt(entryOff + 4)
            when (typeId) {
                0x7000 -> infoOffset = offset
                0x7001 -> dataOffset = offset
            }
        }
        if (infoOffset < 0 || dataOffset < 0 || infoOffset + 0x20 > bytes.size || dataOffset + 8 > bytes.size) {
            return null
        }
        if (String(bytes, infoOffset, 4, Charsets.US_ASCII) != "INFO") return null
        if (String(bytes, dataOffset, 4, Charsets.US_ASCII) != "DATA") return null

        val encoding = bytes[infoOffset + 8].toInt() and 0xFF
        val loopFlag = (bytes[infoOffset + 9].toInt() and 0xFF) != 0
        val sampleRate = buf.getInt(infoOffset + 0x0C).coerceIn(8000, 96000)
        val loopStart = buf.getInt(infoOffset + 0x10).coerceAtLeast(0)
        val loopEnd = buf.getInt(infoOffset + 0x14)
        val chanTableOff = infoOffset + 0x1C
        if (chanTableOff + 4 > bytes.size || loopEnd <= 0) return null

        val rawChannels = buf.getInt(chanTableOff).coerceIn(1, 4)
        val channels = rawChannels.coerceIn(1, 2)
        val totalSamples = loopEnd.coerceAtMost(sampleRate * 125)
        val outPcm = ShortArray(totalSamples * channels)
        val dataBase = dataOffset + 8

        val yn1 = IntArray(rawChannels)
        val yn2 = IntArray(rawChannels)

        for (ch in 0 until channels) {
            val chRefOff = chanTableOff + 4 + ch * 8
            if (chRefOff + 8 > bytes.size) break
            val chInfoOff = chanTableOff + buf.getInt(chRefOff + 4)
            if (chInfoOff + 16 > bytes.size) break
            val sampleRelOff = buf.getInt(chInfoOff + 4)
            val adpcmRelOff = buf.getInt(chInfoOff + 12)
            val coeffs = ShortArray(16)
            if (encoding == 2 && adpcmRelOff > 0) {
                val dspOff = chInfoOff + adpcmRelOff
                if (dspOff + 0x26 <= bytes.size) {
                    for (k in 0 until 16) coeffs[k] = buf.getShort(dspOff + k * 2)
                    yn1[ch] = buf.getShort(dspOff + 0x22).toInt()
                    yn2[ch] = buf.getShort(dspOff + 0x24).toInt()
                }
            }
            val srcOff = dataBase + sampleRelOff
            if (srcOff in 0 until bytes.size) {
                decodeChannelChunk(
                    bytes = bytes,
                    buf = buf,
                    encoding = encoding,
                    srcOffset = srcOff,
                    sampleCount = totalSamples,
                    coeffs = coeffs,
                    yn1InOut = yn1,
                    yn2InOut = yn2,
                    chIdx = ch,
                    outInterleaved = outPcm,
                    outFrameOffset = 0,
                    outChannels = channels
                )
            }
        }

        if (totalSamples < 1024) return null
        return DecodedStream(
            sampleRate = sampleRate,
            channelCount = channels,
            loopFlag = loopFlag,
            loopStartFrame = if (loopFlag && loopStart in 0 until totalSamples) loopStart else 0,
            totalFrames = totalSamples,
            pcm = outPcm
        )
    }

    private fun decodeChannelChunk(
        bytes: ByteArray,
        buf: ByteBuffer,
        encoding: Int,
        srcOffset: Int,
        sampleCount: Int,
        coeffs: ShortArray,
        yn1InOut: IntArray,
        yn2InOut: IntArray,
        chIdx: Int,
        outInterleaved: ShortArray,
        outFrameOffset: Int,
        outChannels: Int
    ) {
        when (encoding) {
            0 -> {
                // PCM8
                for (i in 0 until sampleCount) {
                    val p = srcOffset + i
                    if (p >= bytes.size) break
                    val s = (bytes[p].toInt() shl 8).toShort()
                    outInterleaved[(outFrameOffset + i) * outChannels + chIdx] = s
                }
            }
            1 -> {
                // PCM16
                for (i in 0 until sampleCount) {
                    val p = srcOffset + i * 2
                    if (p + 2 > bytes.size) break
                    outInterleaved[(outFrameOffset + i) * outChannels + chIdx] = buf.getShort(p)
                }
            }
            2 -> {
                // Nintendo 3DS DSP-ADPCM (8-byte frames -> 14 samples, 11-bit fixed point!)
                var yn1 = yn1InOut[chIdx]
                var yn2 = yn2InOut[chIdx]
                val numFrames = (sampleCount + 13) / 14
                var outIdx = 0
                for (f in 0 until numFrames) {
                    val fOff = srcOffset + f * 8
                    if (fOff >= bytes.size) break
                    val header = bytes[fOff].toInt() and 0xFF
                    val scale = 1 shl (header and 0x0F)
                    val predIdx = (header ushr 4) and 0x07
                    val c1 = coeffs[predIdx * 2].toInt()
                    val c2 = coeffs[predIdx * 2 + 1].toInt()

                    var bOff = fOff + 1
                    for (pair in 0 until 7) {
                        if (outIdx >= sampleCount || bOff >= bytes.size) break
                        val packed = bytes[bOff++].toInt() and 0xFF

                        val n1 = SIGNED_NIBBLES[packed ushr 4]
                        var v1 = (((n1 * scale) shl 11) + 0x400 + c1 * yn1 + c2 * yn2) shr 11
                        v1 = v1.coerceIn(-32768, 32767)
                        yn2 = yn1
                        yn1 = v1
                        outInterleaved[(outFrameOffset + outIdx) * outChannels + chIdx] = v1.toShort()
                        outIdx++

                        if (outIdx >= sampleCount) break
                        val n2 = SIGNED_NIBBLES[packed and 0x0F]
                        var v2 = (((n2 * scale) shl 11) + 0x400 + c1 * yn1 + c2 * yn2) shr 11
                        v2 = v2.coerceIn(-32768, 32767)
                        yn2 = yn1
                        yn1 = v2
                        outInterleaved[(outFrameOffset + outIdx) * outChannels + chIdx] = v2.toShort()
                        outIdx++
                    }
                }
                yn1InOut[chIdx] = yn1
                yn2InOut[chIdx] = yn2
            }
        }
    }
}
