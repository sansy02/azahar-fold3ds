// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.json.JSONArray
import org.json.JSONObject

data class Fold3DSMiiData(
    val id: String,
    var name: String,
    var skinIdx: Int = 0,
    var faceShape: Int = 0, // 0=round, 1=oval, 2=square, 3=chubby
    var hairStyle: Int = 0, // 0=short, 1=spiky, 2=bob, 3=long, 4=ponytail, 5=curly, 6=parted, 7=bald
    var hairColorIdx: Int = 0,
    var eyeStyle: Int = 0,  // 0=classic, 1=happy, 2=cool, 3=sparkle, 4=sleepy, 5=wink
    var mouthStyle: Int = 0,// 0=smile, 1=grin, 2=cat, 3=surprised, 4=calm, 5=smirk
    var glassesStyle: Int = 0, // 0=none, 1=round, 2=rect, 3=shades
    var shirtColorIdx: Int = 0,
    var hatStyle: Int = 0, // 0=none, 1=cap, 2=crown, 3=heroHood, 4=catEars, 5=astro
    var greeting: String = "你好！一起玩 3DS 吧！"
)

/** Persistent storage for user Miis, StreetPass visitors, Puzzle Swap panels & Find Mii progress. */
object Fold3DSMiiStore {
    private const val PREF_MIIS = "fold3ds_miis_v1"
    private const val PREF_MAIN_MII = "fold3ds_main_mii_id_v1"
    private const val PREF_PLAZA_PASSES = "fold3ds_plaza_passes_v1"
    private const val PREF_PUZZLES = "fold3ds_plaza_puzzles_v1"
    private const val PREF_FINDMII_FLOOR = "fold3ds_findmii_floor_v1"
    private const val PREF_UNLOCKED_HATS = "fold3ds_unlocked_hats_v1"

    val SKIN_TONES = intArrayOf(
        Color.parseColor("#FFDFC4"), Color.parseColor("#F5C8A3"),
        Color.parseColor("#E5AC7E"), Color.parseColor("#C68642"),
        Color.parseColor("#8D5524"), Color.parseColor("#FFE8D6")
    )
    val HAIR_COLORS = intArrayOf(
        Color.parseColor("#1E293B"), Color.parseColor("#5C3A21"),
        Color.parseColor("#B45309"), Color.parseColor("#EAB308"),
        Color.parseColor("#DC2626"), Color.parseColor("#2563EB"),
        Color.parseColor("#9333EA"), Color.parseColor("#E2E8F0")
    )
    val SHIRT_COLORS = intArrayOf(
        Color.parseColor("#0284C7"), Color.parseColor("#EF4444"),
        Color.parseColor("#22C55E"), Color.parseColor("#F59E0B"),
        Color.parseColor("#A855F7"), Color.parseColor("#EC4899"),
        Color.parseColor("#14B8A6"), Color.parseColor("#1E293B"),
        Color.parseColor("#F97316"), Color.parseColor("#6366F1")
    )
    val HAT_NAMES = arrayOf("无帽子", "红白棒球帽", "王者皇冠", "绿林勇者帽", "萌系猫耳", "星际宇航盔")

    private val VISITOR_PRESETS = listOf(
        Fold3DSMiiData("npc_1", "马里奥迷", 0, 0, 1, 1, 1, 1, 0, 1, 1, "刚在擦肩广场遇到你！"),
        Fold3DSMiiData("npc_2", "林克酱", 5, 1, 6, 3, 2, 4, 0, 2, 3, "今天收集到新拼图了吗？"),
        Fold3DSMiiData("npc_3", "小光", 0, 0, 2, 0, 3, 0, 1, 5, 4, "Z Fold7 玩 3DS 太爽了！"),
        Fold3DSMiiData("npc_4", "皮卡训练家", 1, 3, 5, 2, 1, 2, 0, 3, 0, "宝可梦究极之日启动！"),
        Fold3DSMiiData("npc_5", "星之卡比粉", 5, 0, 3, 4, 3, 1, 0, 5, 2, "最喜欢 3DS 的主菜单音乐！"),
        Fold3DSMiiData("npc_6", "猎人阿豪", 2, 2, 1, 0, 2, 5, 3, 7, 0, "怪物猎人 4G 集会所等你！"),
        Fold3DSMiiData("npc_7", "动森村长", 0, 1, 4, 1, 0, 0, 2, 6, 0, "来我的村庄摘水果吧！"),
        Fold3DSMiiData("npc_8", "星际领航员", 1, 1, 0, 5, 5, 1, 0, 9, 5, "祝你每天走满 10 枚游戏币！")
    )

    private fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx.applicationContext)

    fun loadMiis(ctx: Context): MutableList<Fold3DSMiiData> {
        val raw = prefs(ctx).getString(PREF_MIIS, null)
        val out = mutableListOf<Fold3DSMiiData>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(
                        Fold3DSMiiData(
                            id = o.optString("id", "mii_$i"),
                            name = o.optString("name", "Mii"),
                            skinIdx = o.optInt("skin", 0).coerceIn(0, SKIN_TONES.lastIndex),
                            faceShape = o.optInt("face", 0).coerceIn(0, 3),
                            hairStyle = o.optInt("hair", 0).coerceIn(0, 7),
                            hairColorIdx = o.optInt("hc", 0).coerceIn(0, HAIR_COLORS.lastIndex),
                            eyeStyle = o.optInt("eye", 0).coerceIn(0, 5),
                            mouthStyle = o.optInt("mouth", 0).coerceIn(0, 5),
                            glassesStyle = o.optInt("gl", 0).coerceIn(0, 3),
                            shirtColorIdx = o.optInt("sh", 0).coerceIn(0, SHIRT_COLORS.lastIndex),
                            hatStyle = o.optInt("hat", 0).coerceIn(0, HAT_NAMES.lastIndex),
                            greeting = o.optString("g", "你好！一起玩 3DS 吧！")
                        )
                    )
                }
            } catch (_: Throwable) {}
        }
        if (out.isEmpty()) {
            val myName = Fold3DSFriendsStore.getMyNickname().ifBlank { "Fold3DS" }
            out.add(Fold3DSMiiData("mii_main", myName, 0, 0, 1, 0, 3, 0, 0, 0, 0, "欢迎来到我的 3DS 广场！"))
            saveMiis(ctx, out)
        }
        return out
    }

    fun saveMiis(ctx: Context, miis: List<Fold3DSMiiData>) {
        val arr = JSONArray()
        for (m in miis.take(20)) {
            arr.put(JSONObject().apply {
                put("id", m.id); put("name", m.name); put("skin", m.skinIdx); put("face", m.faceShape)
                put("hair", m.hairStyle); put("hc", m.hairColorIdx); put("eye", m.eyeStyle)
                put("mouth", m.mouthStyle); put("gl", m.glassesStyle); put("sh", m.shirtColorIdx)
                put("hat", m.hatStyle); put("g", m.greeting)
            })
        }
        prefs(ctx).edit { putString(PREF_MIIS, arr.toString()) }
    }

    fun getMainMii(ctx: Context): Fold3DSMiiData {
        val list = loadMiis(ctx)
        val id = prefs(ctx).getString(PREF_MAIN_MII, null)
        return list.firstOrNull { it.id == id } ?: list.first()
    }

    fun setMainMiiId(ctx: Context, id: String) {
        prefs(ctx).edit { putString(PREF_MAIN_MII, id) }
    }

    fun getPlazaPassCount(ctx: Context): Int = prefs(ctx).getInt(PREF_PLAZA_PASSES, 3)

    fun incrementPlazaPasses(ctx: Context): Int {
        val next = getPlazaPassCount(ctx) + 1
        prefs(ctx).edit { putInt(PREF_PLAZA_PASSES, next) }
        return next
    }

    fun getPlazaVisitors(ctx: Context): List<Fold3DSMiiData> {
        val count = getPlazaPassCount(ctx).coerceIn(1, VISITOR_PRESETS.size)
        return VISITOR_PRESETS.take(count)
    }

    /** 3 Puzzle Swap panels × 15 tiles (bitmask stored per panel). */
    fun getPuzzleMask(ctx: Context, panelIdx: Int): Int {
        val p = prefs(ctx).getString(PREF_PUZZLES, "3,1,0") ?: "3,1,0"
        val parts = p.split(",")
        return parts.getOrNull(panelIdx)?.toIntOrNull() ?: 0
    }

    fun unlockRandomPuzzlePiece(ctx: Context, panelIdx: Int): Int {
        val cur = getPuzzleMask(ctx, panelIdx)
        val missing = (0 until 15).filter { (cur and (1 shl it)) == 0 }
        if (missing.isEmpty()) return -1
        val picked = missing.random()
        val nextMask = cur or (1 shl picked)
        val masks = IntArray(3) { i -> if (i == panelIdx) nextMask else getPuzzleMask(ctx, i) }
        prefs(ctx).edit { putString(PREF_PUZZLES, masks.joinToString(",")) }
        return picked
    }

    fun getFindMiiFloor(ctx: Context): Int = prefs(ctx).getInt(PREF_FINDMII_FLOOR, 1).coerceIn(1, 5)

    fun setFindMiiFloor(ctx: Context, floor: Int) {
        prefs(ctx).edit { putInt(PREF_FINDMII_FLOOR, floor.coerceIn(1, 5)) }
    }

    fun getUnlockedHatMask(ctx: Context): Int = prefs(ctx).getInt(PREF_UNLOCKED_HATS, 0b000011)

    fun unlockHat(ctx: Context, hatIdx: Int) {
        val next = getUnlockedHatMask(ctx) or (1 shl hatIdx)
        prefs(ctx).edit { putInt(PREF_UNLOCKED_HATS, next) }
    }

    /** Renders a crisp Mii character onto any Canvas (reused by Mii Maker, Plaza, Face Raiders & AR!). */
    fun drawMii(
        c: Canvas,
        mii: Fold3DSMiiData,
        cx: Float,
        cy: Float,
        scale: Float,
        yawDeg: Float = 0f,
        blinkClosed: Boolean = false,
        happyArms: Boolean = false
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val headR = 32f * scale
        val yawShift = sin(Math.toRadians(yawDeg.toDouble())).toFloat() * headR * 0.24f

        // Ground shadow
        p.color = Color.argb(46, 15, 23, 42)
        c.drawOval(RectF(cx - headR * 0.9f, cy + headR * 1.95f, cx + headR * 0.9f, cy + headR * 2.28f), p)

        // Legs
        p.color = Color.parseColor("#334155")
        c.drawRoundRect(RectF(cx - headR * 0.42f, cy + headR * 1.50f, cx - headR * 0.08f, cy + headR * 2.12f), 6f * scale, 6f * scale, p)
        c.drawRoundRect(RectF(cx + headR * 0.08f, cy + headR * 1.50f, cx + headR * 0.42f, cy + headR * 2.12f), 6f * scale, 6f * scale, p)

        // Shirt torso
        val shirt = SHIRT_COLORS[mii.shirtColorIdx.coerceIn(0, SHIRT_COLORS.lastIndex)]
        p.color = shirt
        val bodyRect = RectF(cx - headR * 0.62f, cy + headR * 0.72f, cx + headR * 0.62f, cy + headR * 1.66f)
        c.drawRoundRect(bodyRect, headR * 0.34f, headR * 0.34f, p)

        // Arms (raised in cheer when happy!)
        val armY = if (happyArms) cy + headR * 0.50f else cy + headR * 1.18f
        p.strokeWidth = headR * 0.24f
        p.strokeCap = Paint.Cap.ROUND
        p.style = Paint.Style.STROKE
        c.drawLine(cx - headR * 0.56f, cy + headR * 0.95f, cx - headR * 0.95f, armY, p)
        c.drawLine(cx + headR * 0.56f, cy + headR * 0.95f, cx + headR * 0.95f, armY, p)
        p.style = Paint.Style.FILL
        val skin = SKIN_TONES[mii.skinIdx.coerceIn(0, SKIN_TONES.lastIndex)]
        p.color = skin
        c.drawCircle(cx - headR * 0.95f, armY, headR * 0.14f, p)
        c.drawCircle(cx + headR * 0.95f, armY, headR * 0.14f, p)

        // Back hair for long/bob styles
        val hair = HAIR_COLORS[mii.hairColorIdx.coerceIn(0, HAIR_COLORS.lastIndex)]
        if (mii.hairStyle == 2 || mii.hairStyle == 3 || mii.hairStyle == 4) {
            p.color = hair
            val hBot = if (mii.hairStyle == 3) cy + headR * 0.95f else cy + headR * 0.55f
            c.drawRoundRect(RectF(cx - headR * 1.10f, cy - headR * 0.78f, cx + headR * 1.10f, hBot), headR * 0.48f, headR * 0.48f, p)
        }

        // Head shape
        p.color = skin
        when (mii.faceShape) {
            1 -> c.drawOval(RectF(cx - headR * 0.88f, cy - headR * 1.05f, cx + headR * 0.88f, cy + headR * 0.85f), p)
            2 -> c.drawRoundRect(RectF(cx - headR * 0.92f, cy - headR * 0.96f, cx + headR * 0.92f, cy + headR * 0.82f), headR * 0.42f, headR * 0.42f, p)
            3 -> c.drawOval(RectF(cx - headR * 1.08f, cy - headR * 0.92f, cx + headR * 1.08f, cy + headR * 0.82f), p)
            else -> c.drawCircle(cx, cy - headR * 0.08f, headR * 0.96f, p)
        }

        // Subtle rosy cheeks
        p.color = Color.argb(55, 244, 63, 94)
        c.drawCircle(cx + yawShift - headR * 0.46f, cy + headR * 0.14f, headR * 0.15f, p)
        c.drawCircle(cx + yawShift + headR * 0.46f, cy + headR * 0.14f, headR * 0.15f, p)

        // Eyes
        val fx = cx + yawShift
        val eyeY = cy - headR * 0.08f
        val eyeSep = headR * 0.34f
        p.color = Color.parseColor("#0F172A")
        p.strokeWidth = 3.2f * scale
        p.strokeCap = Paint.Cap.ROUND
        if (blinkClosed || mii.eyeStyle == 1) {
            p.style = Paint.Style.STROKE
            c.drawArc(RectF(fx - eyeSep - headR * 0.14f, eyeY - headR * 0.12f, fx - eyeSep + headR * 0.14f, eyeY + headR * 0.12f), 195f, 150f, false, p)
            c.drawArc(RectF(fx + eyeSep - headR * 0.14f, eyeY - headR * 0.12f, fx + eyeSep + headR * 0.14f, eyeY + headR * 0.12f), 195f, 150f, false, p)
            p.style = Paint.Style.FILL
        } else {
            val er = when (mii.eyeStyle) { 3 -> headR * 0.14f; 2 -> headR * 0.10f; else -> headR * 0.115f }
            c.drawCircle(fx - eyeSep, eyeY, er, p)
            if (mii.eyeStyle == 5) {
                p.style = Paint.Style.STROKE
                c.drawArc(RectF(fx + eyeSep - headR * 0.14f, eyeY - headR * 0.10f, fx + eyeSep + headR * 0.14f, eyeY + headR * 0.10f), 195f, 150f, false, p)
                p.style = Paint.Style.FILL
            } else {
                c.drawCircle(fx + eyeSep, eyeY, er, p)
            }
            if (mii.eyeStyle == 3) {
                p.color = Color.WHITE
                c.drawCircle(fx - eyeSep - er * 0.3f, eyeY - er * 0.3f, er * 0.38f, p)
                c.drawCircle(fx + eyeSep - er * 0.3f, eyeY - er * 0.3f, er * 0.38f, p)
            }
            if (mii.eyeStyle == 4) {
                p.color = skin
                c.drawRect(fx - eyeSep - er, eyeY - er, fx - eyeSep + er, eyeY - er * 0.1f, p)
                c.drawRect(fx + eyeSep - er, eyeY - er, fx + eyeSep + er, eyeY - er * 0.1f, p)
            }
        }

        // Eyebrows
        p.color = hair
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3.2f * scale
        c.drawLine(fx - eyeSep - headR * 0.14f, eyeY - headR * 0.24f, fx - eyeSep + headR * 0.14f, eyeY - headR * 0.22f, p)
        c.drawLine(fx + eyeSep - headR * 0.14f, eyeY - headR * 0.22f, fx + eyeSep + headR * 0.14f, eyeY - headR * 0.24f, p)

        // Nose
        p.color = Color.argb(90, 120, 60, 20)
        p.strokeWidth = 2.4f * scale
        c.drawLine(fx, eyeY + headR * 0.06f, fx + headR * 0.05f, eyeY + headR * 0.22f, p)

        // Mouth
        val mY = cy + headR * 0.34f
        p.color = Color.parseColor("#B91C1C")
        when (mii.mouthStyle) {
            1 -> { p.style = Paint.Style.FILL; c.drawArc(RectF(fx - headR * 0.28f, mY - headR * 0.10f, fx + headR * 0.28f, mY + headR * 0.22f), 0f, 180f, true, p) }
            2 -> { p.style = Paint.Style.STROKE; c.drawArc(RectF(fx - headR * 0.22f, mY - headR * 0.08f, fx, mY + headR * 0.10f), 10f, 160f, false, p); c.drawArc(RectF(fx, mY - headR * 0.08f, fx + headR * 0.22f, mY + headR * 0.10f), 10f, 160f, false, p) }
            3 -> { p.style = Paint.Style.FILL; c.drawCircle(fx, mY + headR * 0.04f, headR * 0.11f, p) }
            4 -> { p.style = Paint.Style.STROKE; c.drawLine(fx - headR * 0.20f, mY + headR * 0.04f, fx + headR * 0.20f, mY + headR * 0.04f, p) }
            5 -> { p.style = Paint.Style.STROKE; c.drawLine(fx - headR * 0.16f, mY + headR * 0.06f, fx + headR * 0.24f, mY - headR * 0.02f, p) }
            else -> { p.style = Paint.Style.STROKE; c.drawArc(RectF(fx - headR * 0.26f, mY - headR * 0.12f, fx + headR * 0.26f, mY + headR * 0.16f), 15f, 150f, false, p) }
        }

        // Glasses
        if (mii.glassesStyle > 0) {
            p.color = if (mii.glassesStyle == 3) Color.parseColor("#0F172A") else Color.parseColor("#334155")
            p.strokeWidth = 2.6f * scale
            p.style = if (mii.glassesStyle == 3) Paint.Style.FILL else Paint.Style.STROKE
            when (mii.glassesStyle) {
                1 -> {
                    c.drawCircle(fx - eyeSep, eyeY, headR * 0.22f, p)
                    c.drawCircle(fx + eyeSep, eyeY, headR * 0.22f, p)
                }
                else -> {
                    c.drawRoundRect(RectF(fx - eyeSep - headR * 0.25f, eyeY - headR * 0.16f, fx - eyeSep + headR * 0.25f, eyeY + headR * 0.18f), 4f * scale, 4f * scale, p)
                    c.drawRoundRect(RectF(fx + eyeSep - headR * 0.25f, eyeY - headR * 0.16f, fx + eyeSep + headR * 0.25f, eyeY + headR * 0.18f), 4f * scale, 4f * scale, p)
                }
            }
            p.style = Paint.Style.STROKE
            c.drawLine(fx - eyeSep + headR * 0.22f, eyeY, fx + eyeSep - headR * 0.22f, eyeY, p)
        }

        // Front hair cap
        p.style = Paint.Style.FILL
        p.color = hair
        if (mii.hairStyle != 7) {
            c.drawArc(RectF(cx - headR * 1.03f, cy - headR * 1.12f, cx + headR * 1.03f, cy + headR * 0.22f), 182f, 176f, true, p)
            if (mii.hairStyle == 1) {
                // Spiky bangs
                val spike = Path().apply {
                    moveTo(cx - headR * 0.7f, cy - headR * 0.85f)
                    lineTo(cx - headR * 0.45f, cy - headR * 1.32f)
                    lineTo(cx - headR * 0.10f, cy - headR * 0.95f)
                    lineTo(cx + headR * 0.18f, cy - headR * 1.38f)
                    lineTo(cx + headR * 0.42f, cy - headR * 0.92f)
                    lineTo(cx + headR * 0.75f, cy - headR * 1.20f)
                    lineTo(cx + headR * 0.75f, cy - headR * 0.75f)
                    close()
                }
                c.drawPath(spike, p)
            } else if (mii.hairStyle == 5) {
                for (k in -2..2) c.drawCircle(cx + k * headR * 0.36f, cy - headR * 0.92f, headR * 0.28f, p)
            }
        }

        // Collectible Plaza Hat!
        when (mii.hatStyle) {
            1 -> {
                p.color = Color.parseColor("#EF4444")
                c.drawArc(RectF(cx - headR * 1.06f, cy - headR * 1.36f, cx + headR * 1.06f, cy - headR * 0.45f), 180f, 180f, true, p)
                c.drawRoundRect(RectF(cx - headR * 1.15f, cy - headR * 0.94f, cx + headR * 1.15f, cy - headR * 0.76f), 6f * scale, 6f * scale, p)
                p.color = Color.WHITE; c.drawCircle(fx, cy - headR * 1.08f, headR * 0.18f, p)
            }
            2 -> {
                p.color = Color.parseColor("#FACC15")
                val crown = Path().apply {
                    moveTo(cx - headR * 0.60f, cy - headR * 0.88f)
                    lineTo(cx - headR * 0.68f, cy - headR * 1.42f)
                    lineTo(cx - headR * 0.25f, cy - headR * 1.14f)
                    lineTo(cx, cy - headR * 1.50f)
                    lineTo(cx + headR * 0.25f, cy - headR * 1.14f)
                    lineTo(cx + headR * 0.68f, cy - headR * 1.42f)
                    lineTo(cx + headR * 0.60f, cy - headR * 0.88f)
                    close()
                }
                c.drawPath(crown, p)
            }
            3 -> {
                p.color = Color.parseColor("#16A34A")
                val hood = Path().apply {
                    moveTo(cx - headR * 1.02f, cy - headR * 0.82f)
                    lineTo(cx - headR * 0.20f, cy - headR * 1.48f)
                    lineTo(cx + headR * 1.18f, cy - headR * 1.05f)
                    lineTo(cx + headR * 1.02f, cy - headR * 0.82f)
                    close()
                }
                c.drawPath(hood, p)
            }
            4 -> {
                p.color = Color.parseColor("#EC4899")
                val lEar = Path().apply { moveTo(cx - headR * 0.85f, cy - headR * 0.82f); lineTo(cx - headR * 0.65f, cy - headR * 1.42f); lineTo(cx - headR * 0.25f, cy - headR * 0.95f); close() }
                val rEar = Path().apply { moveTo(cx + headR * 0.85f, cy - headR * 0.82f); lineTo(cx + headR * 0.65f, cy - headR * 1.42f); lineTo(cx + headR * 0.25f, cy - headR * 0.95f); close() }
                c.drawPath(lEar, p); c.drawPath(rEar, p)
            }
            5 -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f * scale; p.color = Color.argb(190, 56, 189, 248)
                c.drawCircle(cx, cy - headR * 0.08f, headR * 1.24f, p)
                p.style = Paint.Style.FILL
            }
        }
    }

    fun renderFacePortraitBitmap(mii: Fold3DSMiiData, size: Int = 192): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#FFF7ED"))
        drawMii(c, mii, size * 0.5f, size * 0.52f, size / 86f)
        return bmp
    }
}

/**
 * Embedded Dual-Screen Nintendo 3DS Mii Maker & StreetPass Mii Plaza Host!
 */
class Fold3DSDualScreenMiiHost(
    private val context: Context,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val onCloseToHome: () -> Unit,
    private val onMainMiiUpdated: () -> Unit
) {
    private val dp: Float get() = context.resources.displayMetrics.density

    private var miis: MutableList<Fold3DSMiiData> = mutableListOf()
    private var activeMiiIdx: Int = 0
    private var makerTab: Int = 0 // 0=face, 1=hair, 2=eyes/mouth, 3=glasses/hat/shirt, 4=roster
    private var studioView: MiiStudioStageView? = null
    private var officialLauncher: (() -> Unit)? = null

    // Plaza state
    private var plazaMode: Int = 0 // 0=lobby, 1=puzzle, 2=findmii
    private var puzzlePanelIdx: Int = 0
    private var plazaStageView: PlazaStageView? = null
    private var monsterHp: Int = 30
    private var monsterMaxHp: Int = 30
    private var battleLog: String = "选择剑击或色彩魔法击败阻路的怪物！"
    private var isMiiMakerActive: Boolean = false
    private var isPlazaActive: Boolean = false

    fun teardownActive() {
        isMiiMakerActive = false
        isPlazaActive = false
        studioView?.stopLoop()
        studioView = null
        plazaStageView?.stopLoop()
        plazaStageView = null
        officialLauncher = null
    }

    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!pressed) return false
        if (isMiiMakerActive) {
            when (buttonType) {
                NativeLibrary.ButtonType.DPAD_LEFT -> { studioView?.nudgeYaw(-24f); return true }
                NativeLibrary.ButtonType.DPAD_RIGHT -> { studioView?.nudgeYaw(24f); return true }
                NativeLibrary.ButtonType.BUTTON_A -> { studioView?.triggerHappyJump(); return true }
            }
        }
        if (isPlazaActive) {
            when (buttonType) {
                NativeLibrary.ButtonType.TRIGGER_L -> {
                    plazaMode = (plazaMode + 2) % 3
                    Fold3DSSoundEffects.playCursorMove(context)
                    plazaStageView?.plazaMode = plazaMode
                    renderPlazaBottom()
                    return true
                }
                NativeLibrary.ButtonType.TRIGGER_R -> {
                    plazaMode = (plazaMode + 1) % 3
                    Fold3DSSoundEffects.playCursorMove(context)
                    plazaStageView?.plazaMode = plazaMode
                    renderPlazaBottom()
                    return true
                }
                NativeLibrary.ButtonType.BUTTON_A -> {
                    triggerPlazaPrimaryAction()
                    return true
                }
            }
        }
        return false
    }

    // ==================== 1. DUAL-SCREEN MII MAKER ====================

    fun mountMiiMaker(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        isMiiMakerActive = true
        officialLauncher = officialRomLauncher
        miis = Fold3DSMiiStore.loadMiis(context)
        val mainId = Fold3DSMiiStore.getMainMii(context).id
        activeMiiIdx = miis.indexOfFirst { it.id == mainId }.coerceAtLeast(0)
        makerTab = 0

        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val stage = MiiStudioStageView(context).apply { currentMii = miis[activeMiiIdx] }
        studioView = stage
        topContainer.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        renderMiiMakerBottom()
    }

    private fun renderMiiMakerBottom() {
        bottomContainer.removeAllViews()
        val mii = miis[activeMiiIdx]
        studioView?.currentMii = mii

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F0F9FF"))
        }

        // 5 Tabs
        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((5 * dp).toInt(), (4 * dp).toInt(), (5 * dp).toInt(), (4 * dp).toInt())
        }
        val names = arrayOf("脸型", "发型", "五官", "装扮", "名册")
        names.forEachIndexed { idx, label ->
            val t = makeTabPill(label, makerTab == idx, "#0284C7") {
                makerTab = idx; renderMiiMakerBottom()
            }
            tabs.addView(t)
        }
        root.addView(tabs)

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
        }

        when (makerTab) {
            0 -> {
                addOptionRow(body, "肤色", Fold3DSMiiStore.SKIN_TONES.indices.map { "肤${it + 1}" }, mii.skinIdx) {
                    mii.skinIdx = it; persistAndBounce()
                }
                addOptionRow(body, "脸型", listOf("圆润", "鹅蛋", "方正", "萌胖"), mii.faceShape) {
                    mii.faceShape = it; persistAndBounce()
                }
                addActionRow(body, "✏️ 改名：${mii.name}", "🎲 随机捏脸") { isSecond ->
                    if (!isSecond) showRenameMiiDialog(mii)
                    else {
                        mii.skinIdx = Fold3DSMiiStore.SKIN_TONES.indices.random()
                        mii.faceShape = (0..3).random(); mii.hairStyle = (0..7).random()
                        mii.hairColorIdx = Fold3DSMiiStore.HAIR_COLORS.indices.random()
                        mii.eyeStyle = (0..5).random(); mii.mouthStyle = (0..5).random()
                        mii.glassesStyle = (0..3).random(); mii.shirtColorIdx = Fold3DSMiiStore.SHIRT_COLORS.indices.random()
                        Fold3DSSoundEffects.playGiftUnwrap(context)
                        persistAndBounce(); renderMiiMakerBottom()
                    }
                }
            }
            1 -> {
                addOptionRow(body, "发型", listOf("短发", "刺猬", "波波", "长发", "马尾", "卷毛", "分头", "光头"), mii.hairStyle) {
                    mii.hairStyle = it; persistAndBounce()
                }
                addOptionRow(body, "发色", listOf("黑", "棕", "栗", "金", "红", "蓝", "紫", "白"), mii.hairColorIdx) {
                    mii.hairColorIdx = it; persistAndBounce()
                }
            }
            2 -> {
                addOptionRow(body, "眼睛", listOf("经典", "笑眼", "酷炫", "星眸", "慵懒", "眨眼"), mii.eyeStyle) {
                    mii.eyeStyle = it; persistAndBounce()
                }
                addOptionRow(body, "嘴巴", listOf("微笑", "大笑", "猫嘴", "惊讶", "淡定", "坏笑"), mii.mouthStyle) {
                    mii.mouthStyle = it; persistAndBounce()
                }
            }
            3 -> {
                addOptionRow(body, "眼镜", listOf("无", "圆框", "方框", "墨镜"), mii.glassesStyle) {
                    mii.glassesStyle = it; persistAndBounce()
                }
                addOptionRow(body, "服饰", listOf("蓝", "红", "绿", "黄", "紫", "粉", "青", "黑", "橙", "靛"), mii.shirtColorIdx) {
                    mii.shirtColorIdx = it; persistAndBounce()
                }
                val unlockedHats = Fold3DSMiiStore.getUnlockedHatMask(context)
                addOptionRow(
                    body,
                    "帽子",
                    Fold3DSMiiStore.HAT_NAMES.mapIndexed { i, n -> if ((unlockedHats and (1 shl i)) != 0) n else "🔒$n" },
                    mii.hatStyle
                ) { idx ->
                    if ((unlockedHats and (1 shl idx)) != 0) {
                        mii.hatStyle = idx; persistAndBounce()
                    } else {
                        Fold3DSSoundEffects.playBackCancel(context)
                        Toast.makeText(context, "去「擦肩 Mii 广场 → 擦肩传说」通关即可解锁此帽子！", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            4 -> {
                miis.forEachIndexed { idx, item ->
                    val sel = idx == activeMiiIdx
                    val row = TextView(context).apply {
                        text = "${if (sel) "▶ " else ""}${item.name}（${Fold3DSMiiStore.HAT_NAMES[item.hatStyle]}）"
                        setTextColor(Color.parseColor("#0F172A"))
                        textSize = 11f; setTypeface(typeface, Typeface.BOLD)
                        setPadding((9 * dp).toInt(), (7 * dp).toInt(), (9 * dp).toInt(), (7 * dp).toInt())
                        background = makeCardBg(if (sel) "#E0F2FE" else "#FFFFFF", if (sel) "#0284C7" else "#CBD5E1")
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (4 * dp).toInt() }
                        setOnClickListener {
                            activeMiiIdx = idx; Fold3DSSoundEffects.playCursorMove(context); studioView?.triggerHappyJump(); renderMiiMakerBottom()
                        }
                    }
                    body.addView(row)
                }
                addActionRow(body, "+ 新建 Mii", "★ 设为我的主力 Mii") { isSecond ->
                    if (!isSecond) {
                        if (miis.size >= 20) return@addActionRow
                        val created = Fold3DSMiiData("mii_${System.currentTimeMillis()}", "Mii #${miis.size + 1}", (0..5).random(), (0..3).random(), (0..6).random(), (0..6).random(), (0..5).random(), (0..5).random(), 0, (0..9).random())
                        miis.add(created); activeMiiIdx = miis.lastIndex
                        Fold3DSMiiStore.saveMiis(context, miis)
                        Fold3DSSoundEffects.playGiftUnwrap(context)
                        renderMiiMakerBottom()
                    } else {
                        Fold3DSMiiStore.setMainMiiId(context, mii.id)
                        Fold3DSSoundEffects.playPinToggle(context)
                        onMainMiiUpdated()
                        Toast.makeText(context, "已将 ${mii.name} 设为主力 Mii！", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        scroll.addView(body)
        root.addView(scroll)

        val rightTxt = if (officialLauncher != null) "官方固件版" else "★ 保存"
        root.addView(buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); onCloseToHome() },
            rightText = rightTxt,
            onRight = {
                Fold3DSMiiStore.saveMiis(context, miis)
                val off = officialLauncher
                if (off != null) {
                    onCloseToHome(); off()
                } else {
                    Fold3DSSoundEffects.playPinToggle(context)
                    studioView?.triggerHappyJump()
                    Toast.makeText(context, "Mii 已保存！", Toast.LENGTH_SHORT).show()
                }
            }
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun persistAndBounce() {
        Fold3DSMiiStore.saveMiis(context, miis)
        Fold3DSSoundEffects.playCursorMove(context)
        studioView?.triggerHappyJump()
        renderMiiMakerBottom()
    }

    private fun showRenameMiiDialog(mii: Fold3DSMiiData) {
        val edit = EditText(context).apply { setText(mii.name); isSingleLine = true }
        val wrap = FrameLayout(context).apply { setPadding((18 * dp).toInt(), (8 * dp).toInt(), (18 * dp).toInt(), 0); addView(edit) }
        MaterialAlertDialogBuilder(context)
            .setTitle("修改 Mii 昵称")
            .setView(wrap)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val n = edit.text?.toString()?.trim().orEmpty().take(10)
                if (n.isNotEmpty()) {
                    mii.name = n
                    Fold3DSMiiStore.saveMiis(context, miis)
                    renderMiiMakerBottom()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== 2. DUAL-SCREEN STREETPASS MII PLAZA ====================

    fun mountMiiPlaza(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        isPlazaActive = true
        officialLauncher = officialRomLauncher
        plazaMode = 0
        val floor = Fold3DSMiiStore.getFindMiiFloor(context)
        monsterMaxHp = 22 + floor * 10
        monsterHp = monsterMaxHp
        battleLog = "第 $floor 层怪物出现！点击下方攻击或按 A 键出击！"

        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val stage = PlazaStageView(context).apply {
            myMii = Fold3DSMiiStore.getMainMii(context)
            visitors = Fold3DSMiiStore.getPlazaVisitors(context)
            plazaMode = 0
            puzzlePanelIdx = this@Fold3DSDualScreenMiiHost.puzzlePanelIdx
            puzzleMask = Fold3DSMiiStore.getPuzzleMask(context, 0)
            findMiiFloor = floor
            enemyHp = monsterHp
            enemyMaxHp = monsterMaxHp
        }
        plazaStageView = stage
        topContainer.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        renderPlazaBottom()
    }

    private fun renderPlazaBottom() {
        bottomContainer.removeAllViews()
        val coins = Fold3DSPedometer.getPlayCoins(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F0FDF4"))
        }

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((5 * dp).toInt(), (4 * dp).toInt(), (5 * dp).toInt(), (4 * dp).toInt())
        }
        tabs.addView(makeTabPill("擦肩大厅", plazaMode == 0, "#16A34A") { plazaMode = 0; syncPlazaStage(); renderPlazaBottom() })
        tabs.addView(makeTabPill("拼图收集板", plazaMode == 1, "#0284C7") { plazaMode = 1; syncPlazaStage(); renderPlazaBottom() })
        tabs.addView(makeTabPill("擦肩传说", plazaMode == 2, "#D97706") { plazaMode = 2; syncPlazaStage(); renderPlazaBottom() })
        root.addView(tabs)

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        when (plazaMode) {
            0 -> {
                val passes = Fold3DSMiiStore.getPlazaPassCount(context)
                body.addView(makeInfoBanner("广场已有 $passes 位擦肩 Mii  ·  当前游戏币：$coins 枚"))
                val latest = Fold3DSMiiStore.getPlazaVisitors(context).lastOrNull()
                if (latest != null) {
                    body.addView(makeInfoBanner("${latest.name} 说：「${latest.greeting}」"))
                }
                val inviteBtn = makePrimaryBigBtn("迎接新擦肩 Mii（消耗 2 游戏币 / 免费每日体验）", "#16A34A") {
                    triggerPlazaPrimaryAction()
                }
                body.addView(inviteBtn)
            }
            1 -> {
                val panelNames = arrayOf("星河冒险", "海拉鲁神殿", "掌机编年史")
                val mask = Fold3DSMiiStore.getPuzzleMask(context, puzzlePanelIdx)
                val got = Integer.bitCount(mask)
                body.addView(makeInfoBanner("${panelNames[puzzlePanelIdx]} 拼图进度：$got / 15  ·  游戏币：$coins"))
                addOptionRow(body, "展板", panelNames.toList(), puzzlePanelIdx) { idx ->
                    puzzlePanelIdx = idx; syncPlazaStage(); renderPlazaBottom()
                }
                body.addView(makePrimaryBigBtn("抽取新拼图碎片（2 游戏币）", "#0284C7") {
                    triggerPlazaPrimaryAction()
                })
            }
            2 -> {
                val floor = Fold3DSMiiStore.getFindMiiFloor(context)
                body.addView(makeInfoBanner("擦肩传说 第 $floor / 5 层  ·  怪物 HP：$monsterHp / $monsterMaxHp"))
                body.addView(makeInfoBanner(battleLog))
                addActionRow(body, "⚔️ 勇者剑击 (A)", "✨ 色彩魔法") { isMagic ->
                    performFindMiiTurn(isMagic)
                }
            }
        }
        root.addView(body)

        val rightTxt = if (officialLauncher != null) "官方固件版" else "L/R 切页"
        root.addView(buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); onCloseToHome() },
            rightText = rightTxt,
            onRight = {
                val off = officialLauncher
                if (off != null) { onCloseToHome(); off() }
                else { plazaMode = (plazaMode + 1) % 3; syncPlazaStage(); renderPlazaBottom() }
            }
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun triggerPlazaPrimaryAction() {
        when (plazaMode) {
            0 -> {
                Fold3DSPedometer.spendPlayCoins(context, 2) // Always welcome even at 0 coins in demo!
                val total = Fold3DSMiiStore.incrementPlazaPasses(context)
                Fold3DSSoundEffects.playGiftUnwrap(context)
                plazaStageView?.visitors = Fold3DSMiiStore.getPlazaVisitors(context)
                plazaStageView?.triggerCelebration()
                Toast.makeText(context, "新 Mii 来到广场打招呼！累计擦肩 $total 次", Toast.LENGTH_SHORT).show()
                renderPlazaBottom()
            }
            1 -> {
                val piece = Fold3DSMiiStore.unlockRandomPuzzlePiece(context, puzzlePanelIdx)
                if (piece < 0) {
                    Toast.makeText(context, "这块拼图展板已经 15/15 全部集齐啦！切换下一块展板吧！", Toast.LENGTH_SHORT).show()
                    return
                }
                Fold3DSPedometer.spendPlayCoins(context, 2)
                Fold3DSSoundEffects.playGiftUnwrap(context)
                plazaStageView?.puzzleMask = Fold3DSMiiStore.getPuzzleMask(context, puzzlePanelIdx)
                plazaStageView?.lastUnlockedPiece = piece
                plazaStageView?.triggerCelebration()
                renderPlazaBottom()
            }
            2 -> performFindMiiTurn(isMagic = false)
        }
    }

    private fun performFindMiiTurn(isMagic: Boolean) {
        val dmg = if (isMagic) (9..15).random() else (6..11).random()
        monsterHp = (monsterHp - dmg).coerceAtLeast(0)
        plazaStageView?.enemyHp = monsterHp
        plazaStageView?.triggerHitFlash()
        if (monsterHp <= 0) {
            Fold3DSSoundEffects.playGiftUnwrap(context)
            val floor = Fold3DSMiiStore.getFindMiiFloor(context)
            val unlockHatIdx = (floor + 1).coerceIn(1, Fold3DSMiiStore.HAT_NAMES.lastIndex)
            Fold3DSMiiStore.unlockHat(context, unlockHatIdx)
            val nextFloor = if (floor >= 5) 1 else floor + 1
            Fold3DSMiiStore.setFindMiiFloor(context, nextFloor)
            monsterMaxHp = 22 + nextFloor * 10
            monsterHp = monsterMaxHp
            battleLog = "击败怪物！解锁帽子【${Fold3DSMiiStore.HAT_NAMES[unlockHatIdx]}】，前往第 $nextFloor 层！"
        } else {
            Fold3DSSoundEffects.playConfirmLaunch(context)
            battleLog = if (isMagic) "释放色彩魔法造成 $dmg 点爆发伤害！" else "勇者冲锋斩击造成 $dmg 点伤害！"
        }
        syncPlazaStage()
        renderPlazaBottom()
    }

    private fun syncPlazaStage() {
        val st = plazaStageView ?: return
        st.plazaMode = plazaMode
        st.puzzlePanelIdx = puzzlePanelIdx
        st.puzzleMask = Fold3DSMiiStore.getPuzzleMask(context, puzzlePanelIdx)
        st.findMiiFloor = Fold3DSMiiStore.getFindMiiFloor(context)
        st.enemyHp = monsterHp
        st.enemyMaxHp = monsterMaxHp
        st.invalidate()
    }

    // ==================== CUSTOM 60FPS TOP-SCREEN VIEWS ====================

    private class MiiStudioStageView(context: Context) : View(context) {
        var currentMii: Fold3DSMiiData = Fold3DSMiiData("tmp", "Mii")
        private var yawDeg = 0f
        private var jumpEnergy = 0f
        private var animSec = 0f
        private var lastMs = 0L
        private var running = false
        private var lastTouchX = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        private val loop = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastMs) / 1000f).coerceIn(0.008f, 0.04f)
                lastMs = now
                animSec += dt
                if (jumpEnergy > 0f) jumpEnergy = (jumpEnergy - dt * 2.8f).coerceAtLeast(0f)
                invalidate()
                postDelayed(this, 16L)
            }
        }

        fun nudgeYaw(delta: Float) { yawDeg = (yawDeg + delta).coerceIn(-65f, 65f) }
        fun triggerHappyJump() { jumpEnergy = 1f }
        fun stopLoop() { running = false; removeCallbacks(loop) }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastMs = SystemClock.uptimeMillis(); post(loop) }
        override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastTouchX = event.x; return true }
                MotionEvent.ACTION_MOVE -> { nudgeYaw((event.x - lastTouchX) * 0.45f); lastTouchX = event.x; return true }
                MotionEvent.ACTION_UP -> { triggerHappyJump(); performClick(); return true }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean = super.performClick()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density
            p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#FFFFFF"), Color.parseColor("#DBEAFE"), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = null

            // Studio spotlight turntable ring
            p.color = Color.parseColor("#BAE6FD")
            canvas.drawOval(RectF(w * 0.24f, h * 0.72f, w * 0.76f, h * 0.90f), p)
            p.color = Color.WHITE
            canvas.drawOval(RectF(w * 0.29f, h * 0.75f, w * 0.71f, h * 0.87f), p)

            val hop = sin(jumpEnergy * PI).toFloat() * 18f * dp
            val breath = sin(animSec * 2.6).toFloat() * 2.5f * dp
            val blink = (animSec % 3.8f) > 3.64f
            val autoYaw = yawDeg + sin(animSec * 1.1).toFloat() * 12f
            val sc = (h / 185f).coerceIn(0.65f, 1.55f)
            Fold3DSMiiStore.drawMii(canvas, currentMii, w * 0.5f, h * 0.44f - hop + breath, sc, autoYaw, blink, jumpEnergy > 0.2f)

            // Crisp Mii nameplate
            p.color = Color.parseColor("#1E3A5F"); p.textAlign = Paint.Align.CENTER; p.textSize = 13f * dp; p.isFakeBoldText = true
            canvas.drawText(currentMii.name, w * 0.5f, h * 0.13f, p)
        }
    }

    private class PlazaStageView(context: Context) : View(context) {
        var myMii: Fold3DSMiiData = Fold3DSMiiData("m", "Mii")
        var visitors: List<Fold3DSMiiData> = emptyList()
        var plazaMode: Int = 0
        var puzzlePanelIdx: Int = 0
        var puzzleMask: Int = 0
        var lastUnlockedPiece: Int = -1
        var findMiiFloor: Int = 1
        var enemyHp: Int = 30
        var enemyMaxHp: Int = 30

        private var animSec = 0f
        private var celebTimer = 0f
        private var hitTimer = 0f
        private var lastMs = 0L
        private var running = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        private val loop = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastMs) / 1000f).coerceIn(0.008f, 0.04f)
                lastMs = now; animSec += dt
                if (celebTimer > 0f) celebTimer = (celebTimer - dt).coerceAtLeast(0f)
                if (hitTimer > 0f) hitTimer = (hitTimer - dt * 3f).coerceAtLeast(0f)
                invalidate()
                postDelayed(this, 16L)
            }
        }

        fun triggerCelebration() { celebTimer = 1.4f }
        fun triggerHitFlash() { hitTimer = 1f }
        fun stopLoop() { running = false; removeCallbacks(loop) }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastMs = SystemClock.uptimeMillis(); post(loop) }
        override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density
            when (plazaMode) {
                0 -> drawLobby(canvas, w, h, dp)
                1 -> drawPuzzleBoard(canvas, w, h, dp)
                else -> drawFindMiiBattle(canvas, w, h, dp)
            }
        }

        private fun drawLobby(c: Canvas, w: Float, h: Float, dp: Float) {
            p.shader = LinearGradient(0f, 0f, 0f, h * 0.65f, Color.parseColor("#7DD3FC"), Color.parseColor("#E0F2FE"), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            // Floating clouds
            p.color = Color.argb(210, 255, 255, 255)
            val cx1 = ((animSec * 14f * dp) % (w + 60f * dp)) - 30f * dp
            c.drawOval(RectF(cx1, h * 0.10f, cx1 + 56f * dp, h * 0.22f), p)
            // Sunny emerald hill
            p.color = Color.parseColor("#4ADE80")
            c.drawOval(RectF(-w * 0.15f, h * 0.56f, w * 1.15f, h * 1.25f), p)

            val crowd = listOf(myMii) + visitors.take(5)
            val sc = (h / 245f).coerceIn(0.45f, 1.05f)
            crowd.forEachIndexed { i, mii ->
                val bx = w * (0.14f + i * (0.72f / crowd.size.coerceAtLeast(1)))
                val sway = sin((animSec * 1.8f + i * 1.3f).toDouble()).toFloat() * 6f * dp
                val hop = abs(sin((animSec * 4.0f + i).toDouble())).toFloat() * (if (celebTimer > 0f) 10f * dp else 2.5f * dp)
                val by = h * (if (i % 2 == 0) 0.58f else 0.50f) - hop
                Fold3DSMiiStore.drawMii(c, mii, bx + sway, by, sc, sin(animSec + i).toFloat() * 14f, false, celebTimer > 0f)
            }
            p.color = Color.parseColor("#14532D"); p.textAlign = Paint.Align.CENTER; p.textSize = 12f * dp; p.isFakeBoldText = true
            c.drawText("擦肩 Mii 广场 · ${visitors.size} 位访客在散步", w * 0.5f, h * 0.13f, p)
        }

        private fun drawPuzzleBoard(c: Canvas, w: Float, h: Float, dp: Float) {
            p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#EFF6FF"), Color.parseColor("#BFDBFE"), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            val cols = 5; val rows = 3
            val boardW = w * 0.80f; val boardH = h * 0.72f
            val left = (w - boardW) * 0.5f; val top = (h - boardH) * 0.55f
            val cw = boardW / cols; val ch = boardH / rows
            val palettes = arrayOf(
                intArrayOf(Color.parseColor("#EF4444"), Color.parseColor("#F59E0B"), Color.parseColor("#3B82F6")),
                intArrayOf(Color.parseColor("#16A34A"), Color.parseColor("#EAB308"), Color.parseColor("#0EA5E9")),
                intArrayOf(Color.parseColor("#8B5CF6"), Color.parseColor("#EC4899"), Color.parseColor("#14B8A6"))
            )
            val pal = palettes[puzzlePanelIdx % 3]
            val symbols = arrayOf("⭐", "🍄", "👑", "🛡️", "🗡️", "💎", "🎮", "🚀", "🌈", "🔥", "⚡", "🎵", "🌸", "🏆", "✨")
            for (r in 0 until rows) {
                for (col in 0 until cols) {
                    val idx = r * cols + col
                    val got = (puzzleMask and (1 shl idx)) != 0
                    val rect = RectF(left + col * cw + 2f * dp, top + r * ch + 2f * dp, left + (col + 1) * cw - 2f * dp, top + (r + 1) * ch - 2f * dp)
                    p.color = if (got) pal[(r + col) % 3] else Color.parseColor("#94A3B8")
                    c.drawRoundRect(rect, 5f * dp, 5f * dp, p)
                    p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.textSize = (ch * 0.45f).coerceIn(10f * dp, 20f * dp)
                    val ty = rect.centerY() - (p.descent() + p.ascent()) * 0.5f
                    c.drawText(if (got) symbols[idx] else "?", rect.centerX(), ty, p)
                    if (idx == lastUnlockedPiece && celebTimer > 0f) {
                        p.style = Paint.Style.STROKE; p.strokeWidth = 3f * dp; p.color = Color.parseColor("#FACC15")
                        c.drawRoundRect(rect, 5f * dp, 5f * dp, p); p.style = Paint.Style.FILL
                    }
                }
            }
            p.color = Color.parseColor("#1E3A5F"); p.textAlign = Paint.Align.CENTER; p.textSize = 11.5f * dp; p.isFakeBoldText = true
            c.drawText("拼图收集板 (${Integer.bitCount(puzzleMask)}/15)", w * 0.5f, h * 0.12f, p)
        }

        private fun drawFindMiiBattle(c: Canvas, w: Float, h: Float, dp: Float) {
            p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#1E1B4B"), Color.parseColor("#312E81"), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            // Dungeon floor
            p.color = Color.parseColor("#4338CA")
            c.drawRect(0f, h * 0.72f, w, h, p)

            val sc = (h / 215f).coerceIn(0.55f, 1.2f)
            Fold3DSMiiStore.drawMii(c, myMii, w * 0.28f + hitTimer * 16f * dp, h * 0.50f, sc, 18f, false, hitTimer > 0.2f)

            // Monster sprite on right!
            val shakeX = if (hitTimer > 0f) sin(hitTimer * 35.0).toFloat() * 8f * dp else 0f
            val mx = w * 0.72f + shakeX; val my = h * 0.52f + sin(animSec * 3.0).toFloat() * 5f * dp
            val monsterColors = intArrayOf(Color.parseColor("#22C55E"), Color.parseColor("#A855F7"), Color.parseColor("#F97316"), Color.parseColor("#0EA5E9"), Color.parseColor("#EF4444"))
            p.color = if (hitTimer > 0.5f) Color.WHITE else monsterColors[(findMiiFloor - 1) % 5]
            c.drawCircle(mx, my, 28f * dp, p)
            p.color = Color.parseColor("#FEF08A")
            c.drawCircle(mx - 9f * dp, my - 4f * dp, 5f * dp, p)
            c.drawCircle(mx + 9f * dp, my - 4f * dp, 5f * dp, p)
            // Monster HP bar
            val bw = 84f * dp
            p.color = Color.parseColor("#0F172A")
            c.drawRoundRect(RectF(mx - bw * 0.5f, my - 42f * dp, mx + bw * 0.5f, my - 34f * dp), 4f * dp, 4f * dp, p)
            p.color = Color.parseColor("#EF4444")
            val pct = (enemyHp.toFloat() / enemyMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
            c.drawRoundRect(RectF(mx - bw * 0.5f, my - 42f * dp, mx - bw * 0.5f + bw * pct, my - 34f * dp), 4f * dp, 4f * dp, p)
        }
    }

    // ==================== SHARED UI HELPERS ====================

    private fun addOptionRow(parent: LinearLayout, title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        parent.addView(TextView(context).apply {
            text = title; textSize = 9.5f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#475569"))
            setPadding((2 * dp).toInt(), (3 * dp).toInt(), 0, (2 * dp).toInt())
        })
        var i = 0
        while (i < labels.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (4 * dp).toInt() }
            }
            for (k in 0 until 4) {
                val idx = i + k
                if (idx >= labels.size) { row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }); continue }
                val active = idx == selected
                val b = TextView(context).apply {
                    text = labels[idx]; textSize = 9.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                    setTextColor(if (active) Color.WHITE else Color.parseColor("#1E3A5F"))
                    background = makeCardBg(if (active) "#0284C7" else "#FFFFFF", if (active) "#0369A1" else "#CBD5E1")
                    setPadding((2 * dp).toInt(), (5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = if (k < 3) (3 * dp).toInt() else 0 }
                    setOnClickListener { onPick(idx) }
                }
                Fold3DSAnimationUtils.attachJellyPress(b)
                row.addView(b)
            }
            parent.addView(row)
            i += 4
        }
    }

    private fun addActionRow(parent: LinearLayout, left: String, right: String, onClick: (Boolean) -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (32 * dp).toInt()).apply { topMargin = (4 * dp).toInt() }
        }
        val b1 = makeTabPill(left, true, "#0284C7") { onClick(false) }
        val b2 = makeTabPill(right, true, "#16A34A") { onClick(true) }
        row.addView(b1); row.addView(b2)
        parent.addView(row)
    }

    private fun makeInfoBanner(txt: String): TextView = TextView(context).apply {
        text = txt; textSize = 10.5f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#1E293B")); gravity = Gravity.CENTER
        background = makeCardBg("#FFFFFF", "#94A3B8")
        setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (5 * dp).toInt() }
    }

    private fun makePrimaryBigBtn(txt: String, hex: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = txt; textSize = 11.5f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = makeCardBg(hex, "#FFFFFF")
        setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (4 * dp).toInt() }
        setOnClickListener { onClick() }
        Fold3DSAnimationUtils.attachJellyPress(this)
    }

    private fun makeTabPill(txt: String, active: Boolean, hex: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = txt; textSize = 9.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        setTextColor(if (active) Color.WHITE else Color.parseColor(hex))
        background = makeCardBg(if (active) hex else "#FFFFFF", hex)
        layoutParams = LinearLayout.LayoutParams(0, (25 * dp).toInt(), 1f).apply { marginEnd = (3 * dp).toInt() }
        setOnClickListener { Fold3DSSoundEffects.playCursorMove(context); onClick() }
        Fold3DSAnimationUtils.attachJellyPress(this)
    }

    private fun buildDock(leftText: String, onLeft: () -> Unit, rightText: String, onRight: () -> Unit): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val l = TextView(context).apply {
            text = leftText; setTextColor(Color.parseColor("#1F4060")); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f).apply { marginEnd = (5 * dp).toInt() }
            setOnClickListener { onLeft() }
        }
        val r = TextView(context).apply {
            text = rightText; setTextColor(Color.WHITE); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f)
            setOnClickListener { onRight() }
        }
        Fold3DSAnimationUtils.attachJellyPress(l, r)
        dock.addView(l); dock.addView(r)
        return dock
    }

    private fun makeCardBg(fillHex: String, strokeHex: String): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(fillHex)); cornerRadius = 8f * dp; setStroke((1.1f * dp).toInt(), Color.parseColor(strokeHex))
    }
}
