// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.dialogs.NetPlayDialog
import org.citra.citra_emu.utils.GpuDriverHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Embedded Dual-Screen Host for the remaining 5 native Nintendo 3DS System Software apps:
 * 1. **Nintendo eShop** (Orange shopping bag storefront: NUS official system files, Official BGM
 *    auto-extractor & .bcstm/.mp3/.ogg/.wav importer, CIA installer, ROM folders, Turnip drivers)
 * 2. **Health & Safety Information** (5-page authentic yellow/white 3DS safety manual)
 * 3. **Download Play** (Emerald wireless radar + Azahar NetPlay multiplayer lobby)
 * 4. **Nintendo Zone** (Sky-blue hotspot beacon + 3DS walkthrough/wiki portal into Dual Browser)
 * 5. **Miiverse** (Top-Bar #5 lime-green doodle & Mii community plaza with "Yeah!" likes!)
 */
class Fold3DSDualScreenUtilityHost(
    private val context: Context,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onCloseToHome()
        fun onOpenDownloadSystemFiles()
        fun onOpenManageSystemFiles()
        fun onOpenInstallCia()
        fun onOpenGameFolders()
        fun onOpenGpuDriverManager()
        fun onOpenHomeSettings()
        fun onOpenBrowserUrl(url: String)
        fun onPickOfficialBgmFile(slot: Fold3DSBgmEngine.Slot)
    }

    private val dp: Float get() = context.resources.displayMetrics.density

    private var activeApp: Int = 0 // 0=none,1=eshop,2=health,3=dlplay,4=nzone,5=miiverse
    private var eshopBgmSubPage: Boolean = false
    private var healthPage: Int = 0
    private var officialLauncher: (() -> Unit)? = null
    private var radarView: WirelessRadarView? = null
    private var miiverseCanvas: Fold3DSNoteCanvasView? = null
    private var miiverseFeedHost: FrameLayout? = null

    fun teardownActive() {
        activeApp = 0
        eshopBgmSubPage = false
        officialLauncher = null
        radarView?.stopLoop()
        radarView = null
        miiverseCanvas?.releaseResources()
        miiverseCanvas = null
        miiverseFeedHost = null
    }

    fun handleBackButton(): Boolean {
        if (activeApp == 1 && eshopBgmSubPage) {
            eshopBgmSubPage = false
            Fold3DSSoundEffects.playBackCancel(context)
            renderEshopBottom()
            return true
        }
        return false
    }

    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!pressed) return false
        if (activeApp == 2) {
            when (buttonType) {
                NativeLibrary.ButtonType.DPAD_LEFT, NativeLibrary.ButtonType.TRIGGER_L -> {
                    healthPage = (healthPage + HEALTH_PAGES.size - 1) % HEALTH_PAGES.size
                    Fold3DSSoundEffects.playCursorMove(context)
                    renderHealthBottom()
                    return true
                }
                NativeLibrary.ButtonType.DPAD_RIGHT, NativeLibrary.ButtonType.TRIGGER_R -> {
                    healthPage = (healthPage + 1) % HEALTH_PAGES.size
                    Fold3DSSoundEffects.playCursorMove(context)
                    renderHealthBottom()
                    return true
                }
            }
        }
        return false
    }

    fun refreshAfterBgmChange() {
        if (activeApp == 1) {
            renderEshopTop()
            renderEshopBottom()
        }
    }

    // ==================== 1. NINTENDO eSHOP (ORANGE STOREFRONT & OFFICIAL BGM HUB) ====================

    fun mountEshop(openBgmSubPageDirectly: Boolean = false) {
        teardownActive()
        activeApp = 1
        eshopBgmSubPage = openBgmSubPageDirectly
        Fold3DSBgmEngine.setMode(context, Fold3DSBgmEngine.Mode.ESHOP)
        renderEshopTop()
        renderEshopBottom()
    }

    private fun renderEshopTop() {
        topContainer.removeAllViews()
        val root = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FFF7ED"), Color.parseColor("#FED7AA"), Color.parseColor("#FB923C"))
            )
        }
        val bgmSrc = bgmSourceShortTag(Fold3DSBgmEngine.Slot.HOME)
        val stage = Fold3DS3DBannerStageView(context).apply {
            isDarkTheme = false
            showcaseBitmap = Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.ESHOP)
            titleText = context.getString(R.string.fold3ds_app_eshop)
            subtitleText = "官方系统 · 官方 BGM（$bgmSrc）· 驱动 · CIA"
        }
        root.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun renderEshopBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FFF7ED"))
        }
        val header = TextView(context).apply {
            text = if (eshopBgmSubPage) "🎵 官方 3DS 原声 BGM 管理中心" else "🛍️ Nintendo eShop（系统与扩展商店）"
            setTextColor(Color.WHITE); textSize = 11.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#FB923C"), Color.parseColor("#EA580C")))
        }
        root.addView(header)

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
        }

        if (eshopBgmSubPage) {
            buildOfficialBgmManagerRows(list)
        } else {
            addStoreRow(list, "📥 下载官方 3DS 中文系统文件（NUS）", "获取 Mii / 广场 / AR / 颜射 官方正版软件并自动提取官方 BGM", "#EA580C") {
                callbacks.onOpenDownloadSystemFiles()
            }
            addStoreRow(list, "🎵 官方 3DS 原声 BGM 管理", "自动提取已下载系统原声，或导入 .bcstm / .mp3 / .ogg / .wav", "#0284C7") {
                eshopBgmSubPage = true
                renderEshopBottom()
            }
            addStoreRow(list, "📦 安装 CIA 游戏 / 补丁 / DLC", "支持 .cia / .zcia 格式直装到 3DS 桌面", "#16A34A") {
                callbacks.onOpenInstallCia()
            }
            addStoreRow(list, "📁 添加与管理游戏 ROM 目录", "扫描 .3ds / .z3ds / .cci / .zcci 游戏文件", "#D97706") {
                callbacks.onOpenGameFolders()
            }
            if (GpuDriverHelper.supportsCustomDriverLoading()) {
                addStoreRow(list, "⚡ Adreno Turnip GPU 驱动商店", "管理并切换高通骁龙 Vulkan 驱动", "#7C3AED") {
                    callbacks.onOpenGpuDriverManager()
                }
            }
            addStoreRow(list, "🎨 主题、徽章与桌面布局商店", "前往 HOME 菜单设置更换官方主题与徽章", "#EC4899") {
                callbacks.onOpenHomeSettings()
            }
            addStoreRow(list, "🗂 已安装系统文件管理", "查看/管理 NAND 官方 3DS 系统固件组件", "#475569") {
                callbacks.onOpenManageSystemFiles()
            }
        }
        scroll.addView(list)
        root.addView(scroll)

        root.addView(buildDock(
            leftText = if (eshopBgmSubPage) context.getString(R.string.fold3ds_back_btn) else context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                if (eshopBgmSubPage) {
                    eshopBgmSubPage = false; Fold3DSSoundEffects.playBackCancel(context); renderEshopBottom()
                } else {
                    Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome()
                }
            },
            rightText = null,
            onRight = null
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun buildOfficialBgmManagerRows(list: LinearLayout) {
        addStoreRow(list, "🔍 一键从已下载官方 3DS 系统提取原声 BGM", "自动扫描 NAND 中 HOME 菜单 / 系统设置 / eShop / Mii 工作室的官方 .bcstm/.bcwav", "#EA580C") {
            Toast.makeText(context, "正在从官方 3DS 系统 RomFS 提取原声 BGM…", Toast.LENGTH_SHORT).show()
            Fold3DSBgmEngine.extractOfficialBgmsAsync(context, forceRescan = true) { count ->
                bottomContainer.post {
                    val msg = if (count > 0) "成功提取 $count 首官方 3DS 系统 BGM，已自动切换播放！"
                    else "未检测到已下载的官方系统文件：请先下载官方 NUS 系统文件，或在下方直接导入 .bcstm/.mp3/.ogg！"
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    refreshAfterBgmChange()
                }
            }
        }
        val slots = listOf(
            Fold3DSBgmEngine.Slot.HOME to "🏠 主菜单 HOME BGM",
            Fold3DSBgmEngine.Slot.SETTINGS to "🔧 系统设置 BGM",
            Fold3DSBgmEngine.Slot.ESHOP to "🛍️ Nintendo eShop BGM",
            Fold3DSBgmEngine.Slot.MII_MAKER to "👤 Mii 工作室 BGM"
        )
        for ((slot, label) in slots) {
            val tag = bgmSourceShortTag(slot)
            addStoreRow(list, "$label  [$tag]", "点击选择本地官方 .bcstm / .bcwav / .mp3 / .ogg / .wav 文件", "#0284C7") {
                callbacks.onPickOfficialBgmFile(slot)
            }
        }
        addStoreRow(list, "↩ 清除所有手动导入的自定义 BGM", "恢复自动优先使用官方提取原声", "#64748B") {
            for (s in Fold3DSBgmEngine.Slot.entries) Fold3DSBgmEngine.clearCustomBgm(context, s)
            Fold3DSSoundEffects.playBackCancel(context)
            refreshAfterBgmChange()
            Toast.makeText(context, "已恢复默认官方优先顺序", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bgmSourceShortTag(slot: Fold3DSBgmEngine.Slot): String = when (Fold3DSBgmEngine.detectSourceKind(context, slot)) {
        Fold3DSBgmEngine.SourceKind.CUSTOM_IMPORTED -> "已导入官方音频"
        Fold3DSBgmEngine.SourceKind.OFFICIAL_NAND_EXTRACTED -> "官方 NAND 原声"
        Fold3DSBgmEngine.SourceKind.OFFICIAL_THEME_CACHE -> "官方主题 BCSTM"
        Fold3DSBgmEngine.SourceKind.FALLBACK_SYNTH -> "待提取/导入官方原声"
    }

    // ==================== 2. HEALTH & SAFETY INFORMATION ====================

    fun mountHealthSafety(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        activeApp = 2
        healthPage = 0
        officialLauncher = officialRomLauncher
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val topRoot = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FEF9C3"), Color.parseColor("#FDE047"))
            )
        }
        val stage = Fold3DS3DBannerStageView(context).apply {
            isDarkTheme = false
            showcaseBitmap = Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.HEALTH_SAFETY)
            titleText = context.getString(R.string.fold3ds_app_health_safety)
            subtitleText = "Nintendo 3DS 安全与使用注意事项 · L/R 翻页"
        }
        topRoot.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderHealthBottom()
    }

    private fun renderHealthBottom() {
        bottomContainer.removeAllViews()
        val (pageTitle, pageBody) = HEALTH_PAGES[healthPage]
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FEFCE8"))
        }
        val hdr = TextView(context).apply {
            text = "⚠️ $pageTitle  (${healthPage + 1}/${HEALTH_PAGES.size})"
            setTextColor(Color.parseColor("#713F12")); textSize = 11.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding((8 * dp).toInt(), (7 * dp).toInt(), (8 * dp).toInt(), (7 * dp).toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#FEF08A"), Color.parseColor("#FDE047")))
        }
        root.addView(hdr)

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val bodyTv = TextView(context).apply {
            text = pageBody; setTextColor(Color.parseColor("#1E293B")); textSize = 11.5f
            setLineSpacing(3f * dp, 1.2f); setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }
        scroll.addView(bodyTv)
        root.addView(scroll)

        val navRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding((8 * dp).toInt(), (2 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }
        navRow.addView(makeSmallBtn("◀ 上一页", "#CA8A04") {
            healthPage = (healthPage + HEALTH_PAGES.size - 1) % HEALTH_PAGES.size; renderHealthBottom()
        })
        navRow.addView(makeSmallBtn("下一页 ▶", "#CA8A04") {
            healthPage = (healthPage + 1) % HEALTH_PAGES.size; renderHealthBottom()
        })
        root.addView(navRow)

        root.addView(buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() },
            rightText = if (officialLauncher != null) "官方固件版" else null,
            onRight = officialLauncher?.let { f -> { callbacks.onCloseToHome(); f() } }
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ==================== 3. DOWNLOAD PLAY ====================

    fun mountDownloadPlay(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        activeApp = 3
        officialLauncher = officialRomLauncher
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val radar = WirelessRadarView(context, accentColor = Color.parseColor("#16A34A"), bgTop = Color.parseColor("#DCFCE7"), bgBot = Color.parseColor("#86EFAC"), label = "下载游玩 · 正在搜索附近 3DS 联机房间…")
        radarView = radar
        topContainer.addView(radar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F0FDF4"))
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), 0)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        addStoreRow(body, "📡 Nintendo 3DS 联机大厅（NetPlay）", "一键加入或创建全球/局域网多人联机房间", "#16A34A") {
            try { NetPlayDialog(context).show() } catch (_: Throwable) {}
        }
        if (officialRomLauncher != null) {
            addStoreRow(body, "🎮 启动官方 3DS 下载游玩固件", "运行已下载的官方 Download Play 系统软件", "#0284C7") {
                callbacks.onCloseToHome(); officialRomLauncher()
            }
        }
        root.addView(body)
        root.addView(buildDock(context.getString(R.string.fold3ds_back_home_btn), { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() }, null, null))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ==================== 4. NINTENDO ZONE ====================

    fun mountNintendoZone() {
        teardownActive()
        activeApp = 4
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val radar = WirelessRadarView(context, accentColor = Color.parseColor("#0284C7"), bgTop = Color.parseColor("#E0F2FE"), bgBot = Color.parseColor("#7DD3FC"), label = "Nintendo Zone · 3DS 热点资讯与攻略站")
        radarView = radar
        topContainer.addView(radar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F0F9FF")) }
        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt()) }
        val portals = listOf(
            Triple("⚡ 神奇宝贝百科 52poke", "图鉴、招式、究极日月/XY 全攻略", "https://wiki.52poke.com"),
            Triple("📘 萌娘百科 Nintendo 3DS", "3DS 掌机历史、经典软件与冷知识", "https://zh.moegirl.org.cn/Nintendo_3DS"),
            Triple("🔎 必应 3DS 攻略搜索", "随时在双屏浏览器内查询游戏攻略", "https://www.bing.com"),
            Triple("📺 哔哩哔哩 Bilibili", "查看 3DS 游戏评测与怀旧视频", "https://m.bilibili.com"),
            Triple("🚀 Azahar Fold 3DS 项目主页", "查看最新版本更新日志与反馈建议", "https://github.com/sansy02/azahar-fold3ds")
        )
        for ((t, sub, url) in portals) {
            addStoreRow(list, t, sub, "#0284C7") { callbacks.onOpenBrowserUrl(url) }
        }
        scroll.addView(list)
        root.addView(scroll)
        root.addView(buildDock(context.getString(R.string.fold3ds_back_home_btn), { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() }, null, null))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ==================== 5. MIIVERSE (TOP BAR #5 LIME-GREEN COMMUNITY PLAZA) ====================

    private data class MiiversePost(val id: String, val author: String, val text: String, val imgPath: String?, var yeahs: Int)

    fun mountMiiverse() {
        teardownActive()
        activeApp = 5
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()

        val feedHost = FrameLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#ECFCCB"), Color.parseColor("#BEF264")))
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
        }
        miiverseFeedHost = feedHost
        topContainer.addView(feedHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        renderMiiverseTopFeed()
        renderMiiverseBottomComposer()
    }

    private fun renderMiiverseTopFeed() {
        val host = miiverseFeedHost ?: return
        host.removeAllViews()
        val scroll = ScrollView(context)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(context).apply {
            text = "💚 Miiverse · 3DS 手绘涂鸦广场"
            setTextColor(Color.parseColor("#365314")); textSize = 12f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, 0, 0, (5 * dp).toInt())
        })
        val posts = loadMiiversePosts()
        for (post in posts) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 10f * dp; setStroke((1.2f * dp).toInt(), Color.parseColor("#84CC16")) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (5 * dp).toInt() }
            }
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(TextView(context).apply {
                text = "👤 ${post.author}"; setTextColor(Color.parseColor("#3F6212")); textSize = 10.5f; setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val yeahBtn = TextView(context).apply {
                text = "👍 好棒! (${post.yeahs})"; setTextColor(Color.parseColor("#4D7C0F")); textSize = 9.5f; setTypeface(typeface, Typeface.BOLD)
                setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
                background = GradientDrawable().apply { setColor(Color.parseColor("#ECFCCB")); cornerRadius = 6f * dp }
                setOnClickListener {
                    post.yeahs++
                    saveMiiversePosts(posts)
                    Fold3DSSoundEffects.playPinToggle(context)
                    renderMiiverseTopFeed()
                }
            }
            head.addView(yeahBtn)
            card.addView(head)
            if (post.text.isNotBlank()) {
                card.addView(TextView(context).apply {
                    text = post.text; setTextColor(Color.parseColor("#1E293B")); textSize = 10.5f; setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt())
                })
            }
            if (!post.imgPath.isNullOrBlank()) {
                val f = File(post.imgPath)
                if (f.exists()) {
                    val bmp = try { BitmapFactory.decodeFile(f.absolutePath) } catch (_: Throwable) { null }
                    if (bmp != null) {
                        card.addView(ImageView(context).apply {
                            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (64 * dp).toInt())
                        })
                    }
                }
            }
            col.addView(card)
        }
        scroll.addView(col)
        host.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun renderMiiverseBottomComposer() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F7FEE7")) }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (3 * dp).toInt())
        }
        val caption = EditText(context).apply {
            hint = "写一句动态，或在下方手绘涂鸦…"
            textSize = 10.5f; isSingleLine = true; setTextColor(Color.parseColor("#1E293B"))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 7f * dp; setStroke((1f * dp).toInt(), Color.parseColor("#84CC16")) }
            setPadding((7 * dp).toInt(), (3 * dp).toInt(), (7 * dp).toInt(), (3 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (28 * dp).toInt(), 1f).apply { marginEnd = (4 * dp).toInt() }
        }
        val canvas = Fold3DSNoteCanvasView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
            }
        }
        miiverseCanvas = canvas

        val clearBtn = makeSmallBtn("清空", "#64748B") { canvas.clearInk() }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (26 * dp).toInt())
        }
        topBar.addView(caption); topBar.addView(clearBtn)

        val dock = buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() },
            rightText = "💚 发表到广场",
            onRight = {
                val txt = caption.text?.toString()?.trim().orEmpty()
                if (txt.isEmpty() && !canvas.hasUnsavedInk) {
                    Toast.makeText(context, "先写一句话或画几笔涂鸦再发表吧！", Toast.LENGTH_SHORT).show()
                    return@buildDock
                }
                var savedPath: String? = null
                if (canvas.hasUnsavedInk) {
                    val dir = File(context.filesDir, "fold3ds_miiverse").apply { mkdirs() }
                    val f = File(dir, "post_${System.currentTimeMillis()}.png")
                    val bmp = canvas.exportCompositeBitmap()
                    try {
                        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                        savedPath = f.absolutePath
                    } finally { bmp.recycle() }
                }
                val posts = loadMiiversePosts()
                val me = Fold3DSMiiStore.getMainMii(context).name
                posts.add(0, MiiversePost("mv_${System.currentTimeMillis()}", me, txt, savedPath, 1))
                saveMiiversePosts(posts)
                caption.setText(""); canvas.clearInk()
                Fold3DSSoundEffects.playGiftUnwrap(context)
                renderMiiverseTopFeed()
            }
        )
        root.addView(topBar); root.addView(canvas); root.addView(dock)
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun loadMiiversePosts(): MutableList<MiiversePost> {
        val raw = PreferenceManager.getDefaultSharedPreferences(context.applicationContext).getString("fold3ds_miiverse_posts_v1", null)
        val out = mutableListOf<MiiversePost>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(MiiversePost(o.optString("id"), o.optString("a", "Mii"), o.optString("t"), o.optString("img").ifBlank { null }, o.optInt("y", 1)))
                }
            } catch (_: Throwable) {}
        }
        if (out.isEmpty()) {
            out.add(MiiversePost("mv_welcome", "Miiverse 广场小助手", "欢迎来到 3DS Miiverse 手绘社区！在下屏画一幅像素涂鸦发表到上屏吧！", null, 12))
        }
        return out
    }

    private fun saveMiiversePosts(posts: List<MiiversePost>) {
        val arr = JSONArray()
        for (p in posts.take(25)) {
            arr.put(JSONObject().apply { put("id", p.id); put("a", p.author); put("t", p.text); put("img", p.imgPath.orEmpty()); put("y", p.yeahs) })
        }
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit {
            putString("fold3ds_miiverse_posts_v1", arr.toString())
        }
    }

    // ==================== SHARED ANIMATED RADAR & CHROME ====================

    private class WirelessRadarView(
        context: Context,
        private val accentColor: Int,
        private val bgTop: Int,
        private val bgBot: Int,
        private val label: String
    ) : View(context) {
        private var animSec = 0f; private var lastMs = 0L; private var running = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val loop = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                animSec += ((now - lastMs) / 1000f).coerceIn(0.008f, 0.04f)
                lastMs = now; invalidate(); postDelayed(this, 16L)
            }
        }
        fun stopLoop() { running = false; removeCallbacks(loop) }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastMs = SystemClock.uptimeMillis(); post(loop) }
        override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density
            p.shader = LinearGradient(0f, 0f, 0f, h, bgTop, bgBot, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            val cx = w * 0.5f; val cy = h * 0.45f
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f * dp
            for (k in 0..2) {
                val prog = ((animSec * 0.65f + k * 0.33f) % 1f)
                p.color = Color.argb(((1f - prog) * 200).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                c.drawCircle(cx, cy, (14f + prog * (h * 0.38f)), p)
            }
            p.style = Paint.Style.FILL; p.color = accentColor
            c.drawCircle(cx, cy, (14f + sin(animSec * 3.0).toFloat() * 2f) * dp, p)
            p.color = Color.parseColor("#0F172A"); p.textAlign = Paint.Align.CENTER; p.textSize = 11.5f * dp; p.isFakeBoldText = true
            c.drawText(label, cx, h * 0.88f, p)
        }
    }

    private fun addStoreRow(parent: LinearLayout, title: String, sub: String, accentHex: String, onClick: () -> Unit) {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * dp).toInt(), (7 * dp).toInt(), (10 * dp).toInt(), (7 * dp).toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.WHITE, Color.parseColor("#F8FAFC"))).apply {
                cornerRadius = 10f * dp; setStroke((1.3f * dp).toInt(), Color.parseColor(accentHex))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (5 * dp).toInt() }
            setOnClickListener { Fold3DSSoundEffects.playConfirmLaunch(context); onClick() }
        }
        card.addView(TextView(context).apply { text = title; setTextColor(Color.parseColor("#0F172A")); textSize = 11.5f; setTypeface(typeface, Typeface.BOLD) })
        card.addView(TextView(context).apply { text = sub; setTextColor(Color.parseColor("#64748B")); textSize = 9.5f })
        Fold3DSAnimationUtils.attachJellyPress(card, downScale = 0.96f)
        parent.addView(card)
    }

    private fun makeSmallBtn(txt: String, hex: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = txt; setTextColor(Color.WHITE); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(Color.parseColor(hex)); cornerRadius = 8f * dp }
        setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(0, (26 * dp).toInt(), 1f).apply { marginEnd = (4 * dp).toInt() }
        setOnClickListener { Fold3DSSoundEffects.playCursorMove(context); onClick() }
        Fold3DSAnimationUtils.attachJellyPress(this)
    }

    private fun buildDock(leftText: String, onLeft: () -> Unit, rightText: String?, onRight: (() -> Unit)?): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val l = TextView(context).apply {
            text = leftText; setTextColor(Color.parseColor("#1F4060")); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f).apply { if (rightText != null) marginEnd = (5 * dp).toInt() }
            setOnClickListener { onLeft() }
        }
        Fold3DSAnimationUtils.attachJellyPress(l)
        dock.addView(l)
        if (rightText != null && onRight != null) {
            val r = TextView(context).apply {
                text = rightText; setTextColor(Color.WHITE); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
                layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f)
                setOnClickListener { onRight() }
            }
            Fold3DSAnimationUtils.attachJellyPress(r)
            dock.addView(r)
        }
        return dock
    }

    companion object {
        private val HEALTH_PAGES = listOf(
            "3D 视觉与用眼健康" to "使用 Nintendo 3DS 及高分辨率折叠屏游玩时，建议每游玩 30 分钟休息 10～15 分钟，保持环境光线柔和，避免长时间近距离紧盯屏幕造成视疲劳。",
            "光敏性安全须知" to "极少数人观看闪烁画面或特定几何图形时可能出现不适。若游玩过程中感到头晕、视觉模糊或眼部疲劳，请立即暂停游戏并休息。",
            "电池与散热保养" to "在开启 4× 高清分辨率或高负载 3D 游戏时，如机身温度升高，可随时在游戏内按居中 HOME 键降低分辨率或开启省电模式，延长续航并保护电池寿命。",
            "折叠屏转轴保护提示" to "在悬停翻盖模式（Flex Mode）下游玩时，请平稳放置设备，避免过度用力按压内屏折痕区域。外接蓝牙或 USB 手柄后可自动隐藏虚拟按键，获得纯净双屏视野。",
            "3DS 快捷组合键速查" to "• L + R 同按：秒开任天堂 3DS 相机与 QR 扫码\n• Y + 十字键 上/下/右：主菜单原生截屏保存相册\n• B 键：一键返回首位图标 / 返回上一级\n• 对麦克风吹气或划动上屏：旋转上屏 3D 图标\n• 居中 HOME 键：随时返回主菜单或呼出游戏暂停面板"
        )
    }
}
