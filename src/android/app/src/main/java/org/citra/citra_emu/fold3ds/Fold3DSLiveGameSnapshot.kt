// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.Bitmap

/**
 * Holds temporary live paused-game Top & Bottom screen bitmaps when the user opens
 * Game Notes (游戏笔记) directly from the in-game HOME pause menu — allowing real
 * 1:1 Nintendo 3DS multitasking screenshot comparison while drawing notes!
 */
object Fold3DSLiveGameSnapshot {
    @Volatile var gameTitle: String? = null
    @Volatile var topScreenBitmap: Bitmap? = null
    @Volatile var bottomScreenBitmap: Bitmap? = null

    fun set(title: String?, top: Bitmap?, bottom: Bitmap?) {
        clear()
        gameTitle = title
        topScreenBitmap = top
        bottomScreenBitmap = bottom
    }

    fun hasAny(): Boolean =
        (topScreenBitmap != null && topScreenBitmap?.isRecycled == false) ||
            (bottomScreenBitmap != null && bottomScreenBitmap?.isRecycled == false)

    fun clear() {
        gameTitle = null
        try {
            topScreenBitmap?.takeIf { !it.isRecycled }?.recycle()
        } catch (_: Throwable) {
        }
        try {
            bottomScreenBitmap?.takeIf { !it.isRecycled }?.recycle()
        } catch (_: Throwable) {
        }
        topScreenBitmap = null
        bottomScreenBitmap = null
    }
}
