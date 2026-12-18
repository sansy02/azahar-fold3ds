// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * Offline ZXing QR Code decoder for Nintendo 3DS Camera (QR 扫码) & Gallery QR scanning.
 */
object Fold3DSQrHelper {

    enum class PayloadKind {
        URL,
        FRIEND_CODE,
        TEXT
    }

    data class DecodedQr(
        val rawText: String,
        val kind: PayloadKind,
        val extractedFriendCode: String? = null
    )

    private val friendCodeRegex = Regex("\\b(\\d{4}[-\\s]?\\d{4}[-\\s]?\\d{4})\\b")

    private fun createReader(): MultiFormatReader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            )
        )
    }

    fun decodeBitmap(bitmap: Bitmap): DecodedQr? {
        if (bitmap.isRecycled || bitmap.width < 16 || bitmap.height < 16) return null
        return try {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val result = createReader().decodeWithState(binary)
            val text = result.text?.trim().orEmpty()
            if (text.isEmpty()) null else classify(text)
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeImageUri(context: Context, uri: Uri): DecodedQr? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                val bmp = BitmapFactory.decodeStream(stream, null, opts) ?: return null
                try {
                    decodeBitmap(bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun classify(text: String): DecodedQr {
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return DecodedQr(text, PayloadKind.URL)
        }
        val fcMatch = friendCodeRegex.find(text)
        if (fcMatch != null) {
            val digits = fcMatch.groupValues[1].filter { it.isDigit() }
            if (digits.length == 12) {
                val formatted = "${digits.substring(0, 4)}-${digits.substring(4, 8)}-${digits.substring(8, 12)}"
                return DecodedQr(text, PayloadKind.FRIEND_CODE, extractedFriendCode = formatted)
            }
        }
        return DecodedQr(text, PayloadKind.TEXT)
    }
}
