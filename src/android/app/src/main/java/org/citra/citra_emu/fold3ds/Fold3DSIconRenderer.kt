// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache

/**
 * Procedural high-DPI Nintendo 3DS glossy skeuomorphic icon renderer!
 *
 * Eliminates flat Material icons and black English corner badges by drawing genuine 3DS-style
 * polished glass-bezel icons directly onto cached 192×192 ARGB bitmaps:
 * - Authentic 3DS Folder with top-left folder tab, metallic sheen, centered 1st-character glyph
 * - Authentic 3DS Gift Box with crisp white embossed paper, crimson cross-ribbon & bow
 * - Authentic System Settings silver-blue metallic wrench
 * - Authentic 3DS Camera twin-lens hardware icon with crimson shutter dot
 * - Authentic 3DS Sound lime-green cheerful parakeet emblem
 * - Authentic 3DS Shell / Mini New 3DS dual-screen console emblem
 * - Authentic 3DS Game Cartridge (ROM Folders), Blue eShop-style System Bag (NUS), & CIA Disc
 */
object Fold3DSIconRenderer {

    private const val SIZE = 192
    private val cache = LruCache<String, Bitmap>(64)

    fun renderFolderIcon(letter: String, badgeSymbol: String? = null): Bitmap {
        val key = "folder:$letter:${badgeSymbol.orEmpty()}"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAuthenticFolder(c, SIZE.toFloat(), letter.ifBlank { "F" }, badgeSymbol)
        cache.put(key, bmp)
        return bmp
    }

    fun renderGiftBoxIcon(): Bitmap {
        val key = "gift_box_v2"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAuthenticGiftBox(c, SIZE.toFloat())
        cache.put(key, bmp)
        return bmp
    }

    fun renderAppletIcon(kind: Fold3DSHomeItem.AppletKind): Bitmap {
        val key = "applet:${kind.name}"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = SIZE.toFloat()
        when (kind) {
            Fold3DSHomeItem.AppletKind.REAL_HOME_MENU -> drawRealHomeMenuIcon(c, s)
            Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS -> drawSystemSettingsIcon(c, s)
            Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS -> drawAzaharSettingsIcon(c, s)
            Fold3DSHomeItem.AppletKind.CAMERA_3DS -> drawCameraIcon(c, s)
            Fold3DSHomeItem.AppletKind.SOUND_3DS -> drawSoundParakeetIcon(c, s)
            Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS -> drawMini3DSConsoleIcon(c, s)
            Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES -> drawSystemBagIcon(c, s)
            Fold3DSHomeItem.AppletKind.GAME_FOLDERS -> drawCartridgeIcon(c, s)
            Fold3DSHomeItem.AppletKind.INSTALL_CIA -> drawInstallDiscIcon(c, s)
            Fold3DSHomeItem.AppletKind.GPU_DRIVER -> drawGpuChipIcon(c, s)
            Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE -> drawSystemSettingsIcon(c, s)
            Fold3DSHomeItem.AppletKind.CLASSIC_LIST -> drawCartridgeIcon(c, s)
            Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT -> drawEmptyGameCardSlotIcon(c, s)
            Fold3DSHomeItem.AppletKind.HEALTH_SAFETY -> drawHealthSafetyIcon(c, s)
            Fold3DSHomeItem.AppletKind.MII_MAKER -> drawMiiMakerIcon(c, s)
            Fold3DSHomeItem.AppletKind.MII_PLAZA -> drawMiiPlazaIcon(c, s)
            Fold3DSHomeItem.AppletKind.AR_GAMES -> drawArGamesIcon(c, s)
            Fold3DSHomeItem.AppletKind.FACE_RAIDERS -> drawFaceRaidersIcon(c, s)
            Fold3DSHomeItem.AppletKind.ACTIVITY_LOG -> drawActivityLogIcon(c, s)
            Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY -> drawDownloadPlayIcon(c, s)
            Fold3DSHomeItem.AppletKind.ESHOP -> drawEshopBagIcon(c, s)
            Fold3DSHomeItem.AppletKind.NINTENDO_ZONE -> drawNintendoZoneIcon(c, s)
        }
        cache.put(key, bmp)
        return bmp
    }

    private fun drawGlossyTileBase(c: Canvas, s: Float, topColor: Int, botColor: Int, rimColor: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = s * 0.18f
        val rect = RectF(s * 0.03f, s * 0.03f, s * 0.97f, s * 0.97f)
        p.shader = LinearGradient(0f, 0f, 0f, s, topColor, botColor, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, p)

        // Authentic Nintendo 3DS top-half liquid glass highlight
        p.shader = LinearGradient(
            0f, s * 0.04f, 0f, s * 0.50f,
            Color.argb(145, 255, 255, 255),
            Color.argb(10, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.06f, s * 0.05f, s * 0.94f, s * 0.48f), r * 0.8f, r * 0.8f, p)

        // Crisp double bezel rim
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.032f
        p.color = rimColor
        c.drawRoundRect(rect, r, r, p)
    }

    /** Authentic Nintendo 3DS HOME Menu Folder with top-left ear tab & crisp letter plate. */
    private fun drawAuthenticFolder(c: Canvas, s: Float, letter: String, badgeSymbol: String?) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Folder back ear tab (top-left)
        val tabPath = Path().apply {
            moveTo(s * 0.08f, s * 0.30f)
            lineTo(s * 0.08f, s * 0.16f)
            quadTo(s * 0.08f, s * 0.10f, s * 0.16f, s * 0.10f)
            lineTo(s * 0.44f, s * 0.10f)
            quadTo(s * 0.50f, s * 0.10f, s * 0.55f, s * 0.19f)
            lineTo(s * 0.92f, s * 0.19f)
            lineTo(s * 0.92f, s * 0.36f)
            close()
        }
        p.shader = LinearGradient(
            0f, s * 0.10f, 0f, s * 0.36f,
            Color.parseColor("#B8C8D8"),
            Color.parseColor("#8FA4B8"),
            Shader.TileMode.CLAMP
        )
        c.drawPath(tabPath, p)

        // Main glossy pearl-white folder body (just like real Nintendo 3DS folders!)
        val body = RectF(s * 0.06f, s * 0.22f, s * 0.94f, s * 0.92f)
        p.shader = LinearGradient(
            0f, body.top, 0f, body.bottom,
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#DCE6F2"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(body, s * 0.13f, s * 0.13f, p)

        // Subtle cyan accent stripe along the folder flap
        p.shader = null
        p.color = Color.parseColor("#38BDF8")
        c.drawRoundRect(RectF(s * 0.12f, s * 0.27f, s * 0.88f, s * 0.31f), s * 0.02f, s * 0.02f, p)

        // Crisp bevel border
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.028f
        p.color = Color.parseColor("#94AEC6")
        c.drawRoundRect(body, s * 0.13f, s * 0.13f, p)

        // Centered iconic 3DS Folder 1st-character plate
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#244466")
        p.textAlign = Paint.Align.CENTER
        p.textSize = s * 0.42f
        p.isFakeBoldText = true
        val cy = s * 0.60f - (p.descent() + p.ascent()) * 0.5f
        c.drawText(letter.take(1).uppercase(), s * 0.50f, cy, p)

        if (!badgeSymbol.isNullOrBlank()) {
            p.textSize = s * 0.22f
            c.drawText(badgeSymbol, s * 0.78f, s * 0.44f, p)
        }
    }

    /** Authentic Nintendo 3DS embossed white Gift Box wrapped with crimson silk ribbon & bow. */
    private fun drawAuthenticGiftBox(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#ECEFF4"),
            Color.parseColor("#CBD5E1")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Subtle box lid crease shadow
        p.color = Color.argb(30, 15, 23, 42)
        c.drawRect(s * 0.06f, s * 0.34f, s * 0.94f, s * 0.38f, p)

        // Vertical & horizontal crimson satin ribbons
        p.shader = LinearGradient(
            0f, 0f, s, s,
            Color.parseColor("#FF4D6D"),
            Color.parseColor("#D90429"),
            Shader.TileMode.CLAMP
        )
        c.drawRect(s * 0.41f, s * 0.05f, s * 0.59f, s * 0.95f, p)
        c.drawRect(s * 0.05f, s * 0.42f, s * 0.95f, s * 0.58f, p)

        // Satin ribbon loops (3DS bow)
        val leftBow = RectF(s * 0.22f, s * 0.20f, s * 0.50f, s * 0.46f)
        val rightBow = RectF(s * 0.50f, s * 0.20f, s * 0.78f, s * 0.46f)
        c.save()
        c.rotate(-22f, s * 0.42f, s * 0.36f)
        c.drawOval(leftBow, p)
        c.restore()
        c.save()
        c.rotate(22f, s * 0.58f, s * 0.36f)
        c.drawOval(rightBow, p)
        c.restore()

        // Center bow knot highlight
        p.shader = null
        p.color = Color.parseColor("#FF758F")
        c.drawCircle(s * 0.50f, s * 0.44f, s * 0.095f, p)
        p.color = Color.argb(120, 255, 255, 255)
        c.drawCircle(s * 0.48f, s * 0.41f, s * 0.035f, p)
    }

    /** Authentic Nintendo 3DS System Settings silver-blue wrench tile. */
    private fun drawSystemSettingsIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#F8FBFF"),
            Color.parseColor("#DCE7F5"),
            Color.parseColor("#9FB5CE")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.save()
        c.rotate(-42f, s * 0.50f, s * 0.50f)
        // Metallic blue wrench handle
        p.shader = LinearGradient(
            s * 0.38f, s * 0.22f, s * 0.62f, s * 0.86f,
            Color.parseColor("#38BDF8"),
            Color.parseColor("#1D4ED8"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.42f, s * 0.36f, s * 0.58f, s * 0.84f), s * 0.08f, s * 0.08f, p)
        // Wrench jaw circle
        c.drawCircle(s * 0.50f, s * 0.32f, s * 0.17f, p)
        // Wrench jaw notch cutout
        p.shader = null
        p.color = Color.parseColor("#EEF4FB")
        c.drawRoundRect(RectF(s * 0.43f, s * 0.13f, s * 0.57f, s * 0.34f), s * 0.04f, s * 0.04f, p)
        // Handle hole
        c.drawCircle(s * 0.50f, s * 0.75f, s * 0.04f, p)
        c.restore()
    }

    /** Authentic Nintendo 3DS Camera metallic twin-lens tile with red shutter button. */
    private fun drawCameraIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#FFF0F7"),
            Color.parseColor("#FBCFE8"),
            Color.parseColor("#F472B6")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Camera body
        p.shader = LinearGradient(
            0f, s * 0.28f, 0f, s * 0.78f,
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#CBD5E1"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.14f, s * 0.28f, s * 0.86f, s * 0.78f), s * 0.11f, s * 0.11f, p)
        // Red shutter nub on top
        p.shader = null
        p.color = Color.parseColor("#EF4444")
        c.drawRoundRect(RectF(s * 0.24f, s * 0.20f, s * 0.40f, s * 0.29f), s * 0.03f, s * 0.03f, p)
        // Twin 3DS stereo lenses!
        for (cx in floatArrayOf(s * 0.37f, s * 0.65f)) {
            p.color = Color.parseColor("#1E293B")
            c.drawCircle(cx, s * 0.53f, s * 0.14f, p)
            p.color = Color.parseColor("#0EA5E9")
            c.drawCircle(cx, s * 0.53f, s * 0.085f, p)
            p.color = Color.argb(200, 255, 255, 255)
            c.drawCircle(cx - s * 0.03f, s * 0.50f, s * 0.028f, p)
        }
    }

    /** Authentic Nintendo 3DS Sound bright green parakeet emblem! */
    private fun drawSoundParakeetIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#ECFDF5"),
            Color.parseColor("#BBF7D0"),
            Color.parseColor("#4ADE80")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Plump green parakeet head/body
        p.color = Color.parseColor("#22C55E")
        c.drawCircle(s * 0.50f, s * 0.55f, s * 0.29f, p)
        // Head crest feathers
        p.color = Color.parseColor("#16A34A")
        c.drawCircle(s * 0.44f, s * 0.24f, s * 0.075f, p)
        c.drawCircle(s * 0.55f, s * 0.21f, s * 0.085f, p)
        // Yellow belly
        p.color = Color.parseColor("#FEF08A")
        c.drawOval(RectF(s * 0.34f, s * 0.58f, s * 0.66f, s * 0.81f), p)
        // Bright eyes
        p.color = Color.WHITE
        c.drawCircle(s * 0.39f, s * 0.47f, s * 0.065f, p)
        c.drawCircle(s * 0.61f, s * 0.47f, s * 0.065f, p)
        p.color = Color.parseColor("#0F172A")
        c.drawCircle(s * 0.40f, s * 0.47f, s * 0.036f, p)
        c.drawCircle(s * 0.60f, s * 0.47f, s * 0.036f, p)
        // Orange beak
        p.color = Color.parseColor("#F97316")
        val beak = Path().apply {
            moveTo(s * 0.43f, s * 0.55f)
            lineTo(s * 0.57f, s * 0.55f)
            lineTo(s * 0.50f, s * 0.67f)
            close()
        }
        c.drawPath(beak, p)
    }

    /** Authentic miniature New 3DS console shell icon. */
    private fun drawMini3DSConsoleIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#F0FDFA"),
            Color.parseColor("#CCFBF1"),
            Color.parseColor("#2DD4BF")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Top half shell + 5:3 screen
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.20f, s * 0.14f, s * 0.80f, s * 0.48f), s * 0.07f, s * 0.07f, p)
        p.color = Color.parseColor("#0EA5E9")
        c.drawRoundRect(RectF(s * 0.27f, s * 0.19f, s * 0.73f, s * 0.43f), s * 0.03f, s * 0.03f, p)
        // Hinge strip
        p.color = Color.parseColor("#94A3B8")
        c.drawRoundRect(RectF(s * 0.18f, s * 0.47f, s * 0.82f, s * 0.53f), s * 0.025f, s * 0.025f, p)
        // Bottom half shell + 4:3 screen + SFC buttons
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.20f, s * 0.52f, s * 0.80f, s * 0.86f), s * 0.07f, s * 0.07f, p)
        p.color = Color.parseColor("#38BDF8")
        c.drawRoundRect(RectF(s * 0.34f, s * 0.56f, s * 0.66f, s * 0.78f), s * 0.03f, s * 0.03f, p)
        // Tiny colorful New 3DS ABXY dots
        p.color = Color.parseColor("#EF4444"); c.drawCircle(s * 0.74f, s * 0.67f, s * 0.024f, p)
        p.color = Color.parseColor("#FACC15"); c.drawCircle(s * 0.70f, s * 0.71f, s * 0.024f, p)
        p.color = Color.parseColor("#3B82F6"); c.drawCircle(s * 0.70f, s * 0.63f, s * 0.024f, p)
        p.color = Color.parseColor("#22C55E"); c.drawCircle(s * 0.66f, s * 0.67f, s * 0.024f, p)
    }

    /** Classic Nintendo 3DS sky-blue shopping/system download bag (for NUS System Files). */
    private fun drawSystemBagIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#F0F9FF"),
            Color.parseColor("#BAE6FD"),
            Color.parseColor("#38BDF8")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Bag handle arc
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.055f
        p.color = Color.parseColor("#0284C7")
        c.drawArc(RectF(s * 0.35f, s * 0.16f, s * 0.65f, s * 0.44f), 180f, 180f, false, p)
        // Bag body
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            0f, s * 0.32f, 0f, s * 0.84f,
            Color.parseColor("#38BDF8"),
            Color.parseColor("#0284C7"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.22f, s * 0.32f, s * 0.78f, s * 0.83f), s * 0.10f, s * 0.10f, p)
        // Crisp downward download arrow inside bag
        p.shader = null
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.45f, s * 0.42f, s * 0.55f, s * 0.63f), s * 0.02f, s * 0.02f, p)
        val tri = Path().apply {
            moveTo(s * 0.36f, s * 0.59f)
            lineTo(s * 0.64f, s * 0.59f)
            lineTo(s * 0.50f, s * 0.74f)
            close()
        }
        c.drawPath(tri, p)
    }

    /** Authentic white notched Nintendo 3DS Game Card icon (for ROM Game Folders). */
    private fun drawCartridgeIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#FFFBEB"),
            Color.parseColor("#FDE68A"),
            Color.parseColor("#F59E0B")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic 3DS Game Card silhouette with top-right notch
        val card = Path().apply {
            moveTo(s * 0.22f, s * 0.18f)
            lineTo(s * 0.70f, s * 0.18f)
            lineTo(s * 0.70f, s * 0.27f)
            lineTo(s * 0.78f, s * 0.27f)
            lineTo(s * 0.78f, s * 0.82f)
            lineTo(s * 0.22f, s * 0.82f)
            close()
        }
        p.color = Color.WHITE
        c.drawPath(card, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.025f
        p.color = Color.parseColor("#94A3B8")
        c.drawPath(card, p)
        // Colorful game label sticker on cartridge
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            s * 0.28f, s * 0.30f, s * 0.72f, s * 0.74f,
            Color.parseColor("#F59E0B"),
            Color.parseColor("#EA580C"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.28f, s * 0.32f, s * 0.72f, s * 0.74f), s * 0.05f, s * 0.05f, p)
    }

    /** Polished emerald CIA package installation emblem. */
    private fun drawInstallDiscIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#ECFDF5"),
            Color.parseColor("#A7F3D0"),
            Color.parseColor("#10B981")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            s * 0.20f, s * 0.20f, s * 0.80f, s * 0.80f,
            Color.parseColor("#34D399"),
            Color.parseColor("#047857"),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(s * 0.50f, s * 0.50f, s * 0.31f, p)
        p.shader = null
        p.color = Color.WHITE
        // Crisp plus / install symbol
        c.drawRoundRect(RectF(s * 0.44f, s * 0.33f, s * 0.56f, s * 0.67f), s * 0.04f, s * 0.04f, p)
        c.drawRoundRect(RectF(s * 0.33f, s * 0.44f, s * 0.67f, s * 0.56f), s * 0.04f, s * 0.04f, p)
    }

    /** Glossy violet-cyan Snapdragon/Adreno GPU Driver chip emblem. */
    private fun drawGpuChipIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(
            c, s,
            Color.parseColor("#F5F3FF"),
            Color.parseColor("#DDD6FE"),
            Color.parseColor("#8B5CF6")
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Metallic chip pins
        p.color = Color.parseColor("#6D28D9")
        for (i in 0..2) {
            val pos = s * (0.31f + i * 0.19f)
            c.drawRoundRect(RectF(pos - s * 0.03f, s * 0.16f, pos + s * 0.03f, s * 0.84f), s * 0.015f, s * 0.015f, p)
            c.drawRoundRect(RectF(s * 0.16f, pos - s * 0.03f, s * 0.84f, pos + s * 0.03f), s * 0.015f, s * 0.015f, p)
        }
        // Central glossy silicon die
        p.shader = LinearGradient(
            s * 0.24f, s * 0.24f, s * 0.76f, s * 0.76f,
            Color.parseColor("#A78BFA"),
            Color.parseColor("#4C1D95"),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(s * 0.25f, s * 0.25f, s * 0.75f, s * 0.75f), s * 0.10f, s * 0.10f, p)
        p.shader = null
        p.color = Color.parseColor("#38BDF8")
        c.drawCircle(s * 0.50f, s * 0.50f, s * 0.13f, p)
        p.color = Color.WHITE
        c.drawCircle(s * 0.47f, s * 0.47f, s * 0.045f, p)
    }

    /** Authentic Nintendo 3DS Empty Game Card Slot (recessed notched white cartridge bay). */
    private fun drawEmptyGameCardSlotIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FFFFFF"), Color.parseColor("#E2E8F0"), Color.parseColor("#94A3B8"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val card = Path().apply {
            moveTo(s * 0.22f, s * 0.19f)
            lineTo(s * 0.68f, s * 0.19f)
            lineTo(s * 0.68f, s * 0.28f)
            lineTo(s * 0.78f, s * 0.28f)
            lineTo(s * 0.78f, s * 0.81f)
            lineTo(s * 0.22f, s * 0.81f)
            close()
        }
        p.shader = LinearGradient(0f, s * 0.2f, 0f, s * 0.8f, Color.parseColor("#F1F5F9"), Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP)
        c.drawPath(card, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.026f
        p.color = Color.parseColor("#94A3B8")
        c.drawPath(card, p)
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#94A3B8")
        c.drawRoundRect(RectF(s * 0.30f, s * 0.34f, s * 0.70f, s * 0.64f), s * 0.05f, s * 0.05f, p)
        p.color = Color.parseColor("#F8FAFC")
        p.textAlign = Paint.Align.CENTER
        p.textSize = s * 0.16f
        p.isFakeBoldText = true
        c.drawText("3DS", s * 0.50f, s * 0.55f, p)
    }

    /** Authentic Nintendo 3DS Health & Safety yellow triangle exclamation icon. */
    private fun drawHealthSafetyIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FEF9C3"), Color.parseColor("#FDE047"), Color.parseColor("#CA8A04"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val tri = Path().apply {
            moveTo(s * 0.50f, s * 0.16f)
            lineTo(s * 0.84f, s * 0.79f)
            lineTo(s * 0.16f, s * 0.79f)
            close()
        }
        p.color = Color.parseColor("#FACC15")
        c.drawPath(tri, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.055f
        p.strokeJoin = Paint.Join.ROUND
        p.color = Color.parseColor("#1E293B")
        c.drawPath(tri, p)
        p.style = Paint.Style.FILL
        c.drawRoundRect(RectF(s * 0.455f, s * 0.36f, s * 0.545f, s * 0.59f), s * 0.04f, s * 0.04f, p)
        c.drawCircle(s * 0.50f, s * 0.69f, s * 0.05f, p)
    }

    /** Authentic Nintendo 3DS Mii Maker smiling pair of Mii silhouettes icon. */
    private fun drawMiiMakerIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FFFFFF"), Color.parseColor("#E0F2FE"), Color.parseColor("#7DD3FC"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Background coral Mii
        p.color = Color.parseColor("#FB7185")
        c.drawRoundRect(RectF(s * 0.50f, s * 0.54f, s * 0.82f, s * 0.84f), s * 0.14f, s * 0.14f, p)
        p.color = Color.parseColor("#FED7AA")
        c.drawCircle(s * 0.66f, s * 0.42f, s * 0.14f, p)
        p.color = Color.parseColor("#7C2D12")
        c.drawArc(RectF(s * 0.52f, s * 0.27f, s * 0.80f, s * 0.48f), 180f, 180f, true, p)
        // Foreground blue-shirt Mii
        p.color = Color.parseColor("#0284C7")
        c.drawRoundRect(RectF(s * 0.18f, s * 0.56f, s * 0.58f, s * 0.88f), s * 0.16f, s * 0.16f, p)
        p.color = Color.parseColor("#FFEDD5")
        c.drawCircle(s * 0.38f, s * 0.40f, s * 0.17f, p)
        p.color = Color.parseColor("#1E293B")
        c.drawArc(RectF(s * 0.21f, s * 0.22f, s * 0.55f, s * 0.46f), 185f, 170f, true, p)
        c.drawCircle(s * 0.32f, s * 0.41f, s * 0.024f, p)
        c.drawCircle(s * 0.44f, s * 0.41f, s * 0.024f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.024f; p.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(s * 0.32f, s * 0.44f, s * 0.44f, s * 0.51f), 15f, 150f, false, p)
    }

    /** Authentic Nintendo 3DS StreetPass Mii Plaza sunny green meadow & Mii crowd icon. */
    private fun drawMiiPlazaIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#E0F7FA"), Color.parseColor("#86EFAC"), Color.parseColor("#22C55E"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Rolling green plaza lawn
        p.color = Color.parseColor("#22C55E")
        c.drawOval(RectF(s * -0.08f, s * 0.54f, s * 1.08f, s * 1.08f), p)
        // 3 cheerful tiny Miis standing in the plaza!
        val xs = floatArrayOf(s * 0.28f, s * 0.72f, s * 0.50f)
        val ys = floatArrayOf(s * 0.54f, s * 0.54f, s * 0.48f)
        val shirts = intArrayOf(Color.parseColor("#F97316"), Color.parseColor("#A855F7"), Color.parseColor("#3B82F6"))
        for (i in 0..2) {
            p.color = shirts[i]
            c.drawRoundRect(RectF(xs[i] - s * 0.11f, ys[i] + s * 0.08f, xs[i] + s * 0.11f, ys[i] + s * 0.30f), s * 0.08f, s * 0.08f, p)
            p.color = Color.parseColor("#FFEDD5")
            c.drawCircle(xs[i], ys[i], s * 0.11f, p)
            p.color = Color.parseColor("#1E293B")
            c.drawCircle(xs[i] - s * 0.035f, ys[i] - s * 0.01f, s * 0.016f, p)
            c.drawCircle(xs[i] + s * 0.035f, ys[i] - s * 0.01f, s * 0.016f, p)
        }
    }

    /** Authentic Nintendo 3DS AR Games golden ? Question Card icon. */
    private fun drawArGamesIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FEF3C7"), Color.parseColor("#F59E0B"), Color.parseColor("#D97706"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic white-framed ? AR Card tilted slightly
        c.save()
        c.rotate(-6f, s * 0.50f, s * 0.50f)
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.20f, s * 0.15f, s * 0.80f, s * 0.85f), s * 0.09f, s * 0.09f, p)
        p.shader = LinearGradient(0f, s * 0.20f, 0f, s * 0.80f, Color.parseColor("#FBBF24"), Color.parseColor("#D97706"), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * 0.25f, s * 0.20f, s * 0.75f, s * 0.80f), s * 0.06f, s * 0.06f, p)
        p.shader = null
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.textSize = s * 0.48f
        p.isFakeBoldText = true
        val cy = s * 0.53f - (p.descent() + p.ascent()) * 0.5f
        c.drawText("?", s * 0.50f, cy, p)
        c.restore()
    }

    /** Authentic Nintendo 3DS Face Raiders winged metallic helmet grinning face icon. */
    private fun drawFaceRaidersIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#E0F2FE"), Color.parseColor("#38BDF8"), Color.parseColor("#0284C7"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Silver side wings
        p.color = Color.parseColor("#E2E8F0")
        c.drawOval(RectF(s * 0.08f, s * 0.36f, s * 0.32f, s * 0.56f), p)
        c.drawOval(RectF(s * 0.68f, s * 0.36f, s * 0.92f, s * 0.56f), p)
        // Metallic helmet shell
        p.shader = LinearGradient(0f, s * 0.18f, 0f, s * 0.82f, Color.parseColor("#64748B"), Color.parseColor("#1E293B"), Shader.TileMode.CLAMP)
        c.drawCircle(s * 0.50f, s * 0.52f, s * 0.31f, p)
        // Mischievous face inside helmet visor
        p.shader = null
        p.color = Color.parseColor("#FDE68A")
        c.drawCircle(s * 0.50f, s * 0.56f, s * 0.22f, p)
        // Red forehead crest gem
        p.color = Color.parseColor("#EF4444")
        c.drawCircle(s * 0.50f, s * 0.28f, s * 0.055f, p)
        // Eyes & mischievous grin
        p.color = Color.parseColor("#0F172A")
        c.drawCircle(s * 0.42f, s * 0.52f, s * 0.036f, p)
        c.drawCircle(s * 0.58f, s * 0.52f, s * 0.036f, p)
        p.color = Color.parseColor("#DC2626")
        c.drawArc(RectF(s * 0.37f, s * 0.55f, s * 0.63f, s * 0.72f), 0f, 180f, true, p)
    }

    /** Authentic Nintendo 3DS Activity Log emerald rising bar-chart & footprints icon. */
    private fun drawActivityLogIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#ECFDF5"), Color.parseColor("#A7F3D0"), Color.parseColor("#10B981"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cols = intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#22C55E"), Color.parseColor("#F59E0B"), Color.parseColor("#10B981"))
        val hs = floatArrayOf(0.28f, 0.46f, 0.36f, 0.56f)
        for (i in 0..3) {
            p.color = cols[i]
            val l = s * (0.17f + i * 0.175f)
            c.drawRoundRect(RectF(l, s * (0.80f - hs[i]), l + s * 0.13f, s * 0.80f), s * 0.04f, s * 0.04f, p)
        }
        p.color = Color.parseColor("#047857")
        c.drawRoundRect(RectF(s * 0.14f, s * 0.80f, s * 0.86f, s * 0.85f), s * 0.02f, s * 0.02f, p)
    }

    /** Authentic Nintendo 3DS Download Play bright green wireless cubes icon. */
    private fun drawDownloadPlayIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#F0FDF4"), Color.parseColor("#86EFAC"), Color.parseColor("#16A34A"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Concentric wireless signal arcs
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.045f
        p.strokeCap = Paint.Cap.ROUND
        p.color = Color.parseColor("#16A34A")
        c.drawArc(RectF(s * 0.28f, s * 0.16f, s * 0.72f, s * 0.52f), 215f, 110f, false, p)
        c.drawArc(RectF(s * 0.17f, s * 0.09f, s * 0.83f, s * 0.62f), 215f, 110f, false, p)
        // Bright green 3DS wireless download cube
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, s * 0.44f, 0f, s * 0.84f, Color.parseColor("#22C55E"), Color.parseColor("#15803D"), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * 0.27f, s * 0.44f, s * 0.73f, s * 0.83f), s * 0.10f, s * 0.10f, p)
        p.shader = null
        p.color = Color.WHITE
        val arrow = Path().apply {
            moveTo(s * 0.43f, s * 0.52f); lineTo(s * 0.57f, s * 0.52f); lineTo(s * 0.57f, s * 0.65f)
            lineTo(s * 0.65f, s * 0.65f); lineTo(s * 0.50f, s * 0.77f); lineTo(s * 0.35f, s * 0.65f)
            lineTo(s * 0.43f, s * 0.65f); close()
        }
        c.drawPath(arrow, p)
    }

    /** Iconic Nintendo eShop tangerine-orange smiling shopping bag icon! */
    private fun drawEshopBagIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FFF7ED"), Color.parseColor("#FED7AA"), Color.parseColor("#F97316"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Handle arch
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.06f
        p.color = Color.parseColor("#EA580C")
        c.drawArc(RectF(s * 0.34f, s * 0.14f, s * 0.66f, s * 0.44f), 180f, 180f, false, p)
        // Bright orange eShop bag body
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, s * 0.32f, 0f, s * 0.86f, Color.parseColor("#FB923C"), Color.parseColor("#EA580C"), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * 0.20f, s * 0.32f, s * 0.80f, s * 0.85f), s * 0.11f, s * 0.11f, p)
        // Iconic eShop white eyes & happy smile!
        p.shader = null
        p.color = Color.WHITE
        c.drawCircle(s * 0.38f, s * 0.52f, s * 0.045f, p)
        c.drawCircle(s * 0.62f, s * 0.52f, s * 0.045f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.045f; p.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(s * 0.36f, s * 0.54f, s * 0.64f, s * 0.72f), 15f, 150f, false, p)
    }

    /** Authentic Nintendo Zone blue-white glowing hotspot beacon icon. */
    private fun drawNintendoZoneIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#E0F2FE"), Color.parseColor("#7DD3FC"), Color.parseColor("#0284C7"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.045f
        p.color = Color.parseColor("#0284C7")
        c.drawCircle(s * 0.50f, s * 0.45f, s * 0.30f, p)
        p.color = Color.parseColor("#0EA5E9")
        c.drawCircle(s * 0.50f, s * 0.45f, s * 0.20f, p)
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#0369A1")
        c.drawCircle(s * 0.50f, s * 0.45f, s * 0.09f, p)
        // Antenna stand
        val stand = Path().apply {
            moveTo(s * 0.44f, s * 0.55f); lineTo(s * 0.56f, s * 0.55f)
            lineTo(s * 0.64f, s * 0.84f); lineTo(s * 0.36f, s * 0.84f); close()
        }
        c.drawPath(stand, p)
    }

    /** Iconic glossy Original Nintendo 3DS HOME Menu tile: sky-blue 3DS clamshell silhouette + HOME house! */
    private fun drawRealHomeMenuIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#38BDF8"), Color.parseColor("#0284C7"), Color.parseColor("#7DD3FC"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Top screen panel
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.22f, s * 0.16f, s * 0.78f, s * 0.46f), s * 0.06f, s * 0.06f, p)
        p.color = Color.parseColor("#0C4A6E")
        c.drawRoundRect(RectF(s * 0.26f, s * 0.20f, s * 0.74f, s * 0.42f), s * 0.03f, s * 0.03f, p)
        // Tiny 3DS red-white "3DS" accent bar inside top screen
        p.color = Color.parseColor("#EF4444")
        c.drawRoundRect(RectF(s * 0.32f, s * 0.27f, s * 0.45f, s * 0.35f), s * 0.02f, s * 0.02f, p)
        p.color = Color.parseColor("#38BDF8")
        c.drawRoundRect(RectF(s * 0.48f, s * 0.27f, s * 0.68f, s * 0.35f), s * 0.02f, s * 0.02f, p)
        // Hinge divider
        p.color = Color.parseColor("#BAE6FD")
        c.drawRoundRect(RectF(s * 0.20f, s * 0.48f, s * 0.80f, s * 0.53f), s * 0.025f, s * 0.025f, p)
        // Bottom screen with iconic 3DS HOME house emblem
        p.color = Color.WHITE
        c.drawRoundRect(RectF(s * 0.26f, s * 0.55f, s * 0.74f, s * 0.84f), s * 0.06f, s * 0.06f, p)
        val house = Path().apply {
            moveTo(s * 0.50f, s * 0.60f)
            lineTo(s * 0.64f, s * 0.70f)
            lineTo(s * 0.60f, s * 0.70f)
            lineTo(s * 0.60f, s * 0.79f)
            lineTo(s * 0.40f, s * 0.79f)
            lineTo(s * 0.40f, s * 0.70f)
            lineTo(s * 0.36f, s * 0.70f)
            close()
        }
        p.color = Color.parseColor("#0284C7")
        c.drawPath(house, p)
    }

    /** Sleek Azahar-RF tangerine-orange precision gear icon (visually distinct from 3DS silver wrench). */
    private fun drawAzaharSettingsIcon(c: Canvas, s: Float) {
        drawGlossyTileBase(c, s, Color.parseColor("#FB923C"), Color.parseColor("#EA580C"), Color.parseColor("#FED7AA"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = s * 0.50f
        val cy = s * 0.50f
        // 8 crisp gear teeth
        p.color = Color.WHITE
        for (i in 0 until 8) {
            c.save()
            c.rotate(i * 45f, cx, cy)
            c.drawRoundRect(RectF(cx - s * 0.07f, cy - s * 0.34f, cx + s * 0.07f, cy - s * 0.18f), s * 0.03f, s * 0.03f, p)
            c.restore()
        }
        // Main gear wheel
        c.drawCircle(cx, cy, s * 0.24f, p)
        // Inner orange core + crisp center pin
        p.color = Color.parseColor("#EA580C")
        c.drawCircle(cx, cy, s * 0.12f, p)
        p.color = Color.parseColor("#FEF3C7")
        c.drawCircle(cx, cy, s * 0.055f, p)
    }
}
