// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import org.citra.citra_emu.utils.Log

/**
 * Native Nintendo 3DS HOME Menu screenshot capture (`Y + Up` Top / `Y + Down` Bottom /
 * `Y + Right` Combined Dual-Screen), saving crisp PNG files directly to `Pictures/AzaharFold3DS`.
 */
object Fold3DSScreenshotHelper {
    enum class Target { TOP, BOTTOM, BOTH }

    private val stampFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun captureAndSave(
        context: Context,
        topView: View,
        bottomView: View,
        target: Target
    ): Boolean {
        val bmp = try {
            when (target) {
                Target.TOP -> renderView(topView)
                Target.BOTTOM -> renderView(bottomView)
                Target.BOTH -> renderBoth(topView, bottomView)
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSScreenshotHelper] Capture error: ${e.message}")
            null
        } ?: return false

        val suffix = when (target) {
            Target.TOP -> "TOP"
            Target.BOTTOM -> "BOT"
            Target.BOTH -> "DUAL"
        }
        val filename = "3DS_HOME_${stampFmt.format(Date())}_$suffix.png"
        return try {
            savePngToGallery(context, bmp, filename)
        } finally {
            bmp.recycle()
        }
    }

    private fun renderView(view: View): Bitmap? {
        if (view.width <= 0 || view.height <= 0) return null
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        view.draw(c)
        return bmp
    }

    private fun renderBoth(topView: View, bottomView: View): Bitmap? {
        val topBmp = renderView(topView) ?: return null
        val botBmp = renderView(bottomView) ?: run {
            topBmp.recycle()
            return null
        }
        val gap = 16
        val outW = max(topBmp.width, botBmp.width)
        val outH = topBmp.height + gap + botBmp.height
        val combined = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combined)
        canvas.drawColor(Color.parseColor("#11161E"))
        canvas.drawBitmap(topBmp, (outW - topBmp.width) * 0.5f, 0f, null)
        canvas.drawBitmap(botBmp, (outW - botBmp.width) * 0.5f, (topBmp.height + gap).toFloat(), null)
        topBmp.recycle()
        botBmp.recycle()
        return combined
    }

    fun saveBitmapToGallery(context: Context, bmp: Bitmap, prefix: String = "3DS_NOTE"): Boolean {
        val filename = "${prefix}_${stampFmt.format(Date())}.png"
        return savePngToGallery(context, bmp, filename)
    }

    private fun savePngToGallery(context: Context, bmp: Bitmap, filename: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/AzaharFold3DS"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                resolver.openOutputStream(uri)?.use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "AzaharFold3DS"
                )
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, filename)).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSScreenshotHelper] Save failed: ${e.message}")
            false
        }
    }
}
