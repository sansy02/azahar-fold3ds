// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.citra.citra_emu.R
import org.citra.citra_emu.dialogs.NetPlayDialog
import org.citra.citra_emu.utils.GameHelper
import org.citra.citra_emu.utils.NetPlayManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Embedded 1:1 Nintendo 3DS Dual-Screen Host for the Top 5 Multitasking Applets:
 * 1. Game Notes (Top: 16-page & saved/live game screenshot preview | Bottom: full ruled notepad)
 * 2. Friend List (Top: 3D orange Friend Card showcase | Bottom: friend cards + NetPlay rooms)
 * 3. Notifications (Top: green-bordered full letter reader | Bottom: inbox with SpotPass dots)
 * 4. Activity Log (Top: animated 7d/30d bar chart + totals | Bottom: Daily & Software Library)
 * 5. Internet Browser (Top: live WebView or 60fps Bookmark Breakout | Bottom: URL, bookmarks & pad)
 */
class Fold3DSDualScreenAppletsHost(
    private val context: Context,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val onCloseToHome: () -> Unit,
    private val onUnreadChanged: () -> Unit
) {
    private val dp: Float get() = context.resources.displayMetrics.density
    private val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
    private val shortDateFmt = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
    private val numFmt = NumberFormat.getIntegerInstance()

    // Active cleanup handles
    private var activeNoteCanvas: Fold3DSNoteCanvasView? = null
    private var activeNotePage: Int = 0
    private var activeNoteRefBitmap: Bitmap? = null
    private var activeWebView: WebView? = null
    private var activeBreakoutView: Fold3DSBreakoutView? = null
    private var browserMode: Int = 0 // 0=home, 1=web, 2=breakout

    fun teardownActive() {
        saveActiveNotePageIfDirty()
        activeNoteCanvas?.releaseResources()
        activeNoteCanvas = null
        activeNoteRefBitmap?.takeIf { !it.isRecycled }?.recycle()
        activeNoteRefBitmap = null

        activeBreakoutView?.stopGame()
        activeBreakoutView = null
        activeWebView?.apply {
            stopLoading()
            destroy()
        }
        activeWebView = null
    }

    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!pressed) return false
        // In Browser Breakout: D-Pad Left / Right steers paddle, A restarts!
        val breakout = activeBreakoutView
        if (breakout != null && browserMode == 2) {
            when (buttonType) {
                org.citra.citra_emu.NativeLibrary.ButtonType.DPAD_LEFT -> {
                    breakout.nudgePaddle(-0.14f)
                    return true
                }
                org.citra.citra_emu.NativeLibrary.ButtonType.DPAD_RIGHT -> {
                    breakout.nudgePaddle(0.14f)
                    return true
                }
                org.citra.citra_emu.NativeLibrary.ButtonType.BUTTON_A -> {
                    breakout.restartIfEnded()
                    return true
                }
            }
        }
        // In Game Notes: L / R flips pages!
        if (activeNoteCanvas != null) {
            when (buttonType) {
                org.citra.citra_emu.NativeLibrary.ButtonType.TRIGGER_L -> {
                    switchNotePage((activeNotePage - 1 + Fold3DSGameNotesStore.PAGE_COUNT) % Fold3DSGameNotesStore.PAGE_COUNT)
                    return true
                }
                org.citra.citra_emu.NativeLibrary.ButtonType.TRIGGER_R -> {
                    switchNotePage((activeNotePage + 1) % Fold3DSGameNotesStore.PAGE_COUNT)
                    return true
                }
            }
        }
        return false
    }

    fun handleShellAnalog(xAxis: Float): Boolean {
        val breakout = activeBreakoutView
        if (breakout != null && browserMode == 2 && kotlin.math.abs(xAxis) > 0.12f) {
            breakout.nudgePaddle(xAxis * 0.045f)
            return true
        }
        return false
    }

    // ==================== 1. DUAL-SCREEN 16-PAGE GAME NOTES ====================

    private var notesTopPreviewImg: ImageView? = null
    private var notesTopSubtitle: TextView? = null
    private var notesPageLabel: TextView? = null
    private var notesBrushIdx: Int = 1

    fun mountGameNotes(initialPage: Int = 0) {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        activeNotePage = initialPage.coerceIn(0, Fold3DSGameNotesStore.PAGE_COUNT - 1)

        // TOP SCREEN: Authentic warm-yellow 3DS Game Notes Top Stage (page banner + saved screenshot)
        val topRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FEF9C3"), Color.parseColor("#FDE68A"))
            )
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
        }
        val topTitle = TextView(context).apply {
            text = context.getString(R.string.fold3ds_notes_title)
            setTextColor(Color.parseColor("#92400E"))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val topSub = TextView(context).apply {
            setTextColor(Color.parseColor("#78350F"))
            textSize = 10f
            gravity = Gravity.CENTER
            setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt())
        }
        notesTopSubtitle = topSub

        val imgFrame = FrameLayout(context).apply {
            background = makeBg(Color.parseColor("#FFFDF5"), Color.parseColor("#FEF3C7"), Color.parseColor("#F59E0B"), 10f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val previewImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        notesTopPreviewImg = previewImg
        imgFrame.addView(previewImg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        topRoot.addView(topTitle)
        topRoot.addView(topSub)
        topRoot.addView(imgFrame)
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // BOTTOM SCREEN: Full 4:3 Ruled 3DS Notepad Canvas + Compact Top Pencil Bar
        val botRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FEF9C3"))
        }

        val toolBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * dp).toInt(), (3 * dp).toInt(), (4 * dp).toInt(), (3 * dp).toInt())
        }
        val prevBtn = makeMiniPill("◀", "#92400E") {
            switchNotePage((activeNotePage - 1 + Fold3DSGameNotesStore.PAGE_COUNT) % Fold3DSGameNotesStore.PAGE_COUNT)
        }
        val pageTv = TextView(context).apply {
            setTextColor(Color.parseColor("#78350F"))
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((5 * dp).toInt(), 0, (5 * dp).toInt(), 0)
        }
        notesPageLabel = pageTv
        val nextBtn = makeMiniPill("▶", "#92400E") {
            switchNotePage((activeNotePage + 1) % Fold3DSGameNotesStore.PAGE_COUNT)
        }
        val canvasView = Fold3DSNoteCanvasView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins((4 * dp).toInt(), 0, (4 * dp).toInt(), (2 * dp).toInt())
            }
            onInkModified = { saveActiveNotePageIfDirty() }
        }
        activeNoteCanvas = canvasView

        val penBlack = makeMiniPill("●", "#1E293B") { canvasView.strokeColor = Fold3DSNoteCanvasView.COLOR_BLACK }
        val penRed = makeMiniPill("●", "#DC2626") { canvasView.strokeColor = Fold3DSNoteCanvasView.COLOR_RED }
        val penBlue = makeMiniPill("●", "#2563EB") { canvasView.strokeColor = Fold3DSNoteCanvasView.COLOR_BLUE }
        val eraserBtn = makeMiniPill(context.getString(R.string.fold3ds_notes_eraser), "#475569") {
            canvasView.isEraser = true
        }
        val sizeBtn = makeMiniPill(context.getString(R.string.fold3ds_notes_size_med), "#475569") {
            notesBrushIdx = (notesBrushIdx + 1) % 3
            canvasView.brushSizePx = when (notesBrushIdx) { 0 -> 4.5f; 2 -> 14f; else -> 8.5f }
            Toast.makeText(
                context,
                when (notesBrushIdx) { 0 -> R.string.fold3ds_notes_size_fine; 2 -> R.string.fold3ds_notes_size_bold; else -> R.string.fold3ds_notes_size_med },
                Toast.LENGTH_SHORT
            ).show()
        }
        val undoBtn = makeMiniPill("↩", "#334155") { canvasView.undo() }

        toolBar.addView(prevBtn)
        toolBar.addView(pageTv)
        toolBar.addView(nextBtn)
        toolBar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        toolBar.addView(penBlack)
        toolBar.addView(penRed)
        toolBar.addView(penBlue)
        toolBar.addView(eraserBtn)
        toolBar.addView(sizeBtn)
        toolBar.addView(undoBtn)

        val footer = buildDualBottomDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                Fold3DSSoundEffects.playHomeClose(context)
                onCloseToHome()
            },
            midText = context.getString(R.string.fold3ds_notes_clear),
            onMid = {
                Fold3DSSoundEffects.playBackCancel(context)
                canvasView.clearInk()
                Fold3DSGameNotesStore.clearPage(context, activeNotePage)
                refreshNotesPage()
            },
            rightText = context.getString(R.string.fold3ds_notes_export),
            onRight = {
                Fold3DSSoundEffects.playShutter(context)
                val comp = canvasView.exportCompositeBitmap()
                val ok = try {
                    Fold3DSScreenshotHelper.saveBitmapToGallery(context, comp, "3DS_NOTE_P${activeNotePage + 1}")
                } finally { comp.recycle() }
                Toast.makeText(context, if (ok) R.string.fold3ds_notes_exported_toast else R.string.fold3ds_screenshot_failed_toast, Toast.LENGTH_SHORT).show()
            }
        )

        botRoot.addView(toolBar)
        botRoot.addView(canvasView)
        botRoot.addView(footer)
        bottomContainer.addView(botRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        refreshNotesPage()
    }

    private fun switchNotePage(nextPage: Int) {
        saveActiveNotePageIfDirty()
        activeNotePage = nextPage.coerceIn(0, Fold3DSGameNotesStore.PAGE_COUNT - 1)
        Fold3DSSoundEffects.playCursorMove(context)
        refreshNotesPage()
        activeNoteCanvas?.let { Fold3DSAnimationUtils.animatePanelReveal(it, slideDir = 1) }
    }

    private fun refreshNotesPage() {
        notesPageLabel?.text = "${activeNotePage + 1}/${Fold3DSGameNotesStore.PAGE_COUNT}"
        val savedInk = Fold3DSGameNotesStore.loadInkBitmap(context, activeNotePage)
        try {
            activeNoteCanvas?.loadInk(savedInk)
        } finally {
            savedInk?.recycle()
        }
        activeNoteRefBitmap?.takeIf { !it.isRecycled }?.recycle()
        activeNoteRefBitmap = Fold3DSGameNotesStore.loadReferenceSnapshot(context, activeNotePage, topScreen = true)
            ?: Fold3DSGameNotesStore.loadReferenceSnapshot(context, activeNotePage, topScreen = false)
        val meta = Fold3DSGameNotesStore.loadMeta(context, activeNotePage)
        notesTopSubtitle?.text = if (meta.gameTitle.isNotBlank()) {
            context.getString(R.string.fold3ds_notes_saved_game_label, meta.gameTitle) + " · L/R 翻页"
        } else {
            "第 ${activeNotePage + 1} / 16 页 · 按 L / R 快速翻页 · 游戏中按 HOME 可对照画面"
        }
        val ref = activeNoteRefBitmap
        if (ref != null && !ref.isRecycled) {
            notesTopPreviewImg?.setImageBitmap(ref)
        } else {
            notesTopPreviewImg?.setImageBitmap(Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS))
        }
    }

    private fun saveActiveNotePageIfDirty() {
        val c = activeNoteCanvas ?: return
        if (!c.hasUnsavedInk) return
        val copy = c.getInkBitmapCopy()
        try {
            Fold3DSGameNotesStore.saveInkBitmap(context, activeNotePage, copy)
        } finally {
            copy.recycle()
        }
    }

    // ==================== 2. DUAL-SCREEN FRIEND LIST & NETPLAY ====================

    private var selectedFriendId: String? = null // null = My Card
    private var friendTopCardHost: FrameLayout? = null

    fun mountFriends() {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        selectedFriendId = null

        val topHost = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FFEDD5"), Color.parseColor("#FDBA74"))
            )
            setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
        }
        friendTopCardHost = topHost
        topContainer.addView(topHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderFriendsTopCard()
        renderFriendsBottomList()
    }

    private fun renderFriendsTopCard() {
        val host = friendTopCardHost ?: return
        host.removeAllViews()

        val friends = Fold3DSFriendsStore.getFriends(context)
        val friend = selectedFriendId?.let { id -> friends.firstOrNull { it.id == id } }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            background = makeBg(Color.WHITE, Color.parseColor("#FFF7ED"), Color.parseColor("#F97316"), 16f)
        }
        val avatarTv = TextView(context).apply {
            text = friend?.avatarEmoji ?: Fold3DSFriendsStore.getMyAvatarEmoji(context)
            textSize = 36f
            gravity = Gravity.CENTER
            background = makeBg(Color.parseColor("#FFF7ED"), Color.parseColor("#FED7AA"), Color.parseColor("#F97316"), 14f)
            layoutParams = LinearLayout.LayoutParams((64 * dp).toInt(), (64 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() }
        }
        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameTv = TextView(context).apply {
            text = if (friend != null) {
                (if (friend.favorite) "★ " else "") + friend.nickname
            } else {
                Fold3DSFriendsStore.getMyNickname() + "  " + context.getString(
                    if (Fold3DSFriendsStore.isShowOnline(context)) R.string.fold3ds_friends_online else R.string.fold3ds_friends_offline
                )
            }
            setTextColor(Color.parseColor("#0F172A"))
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        }
        val codeStr = friend?.friendCode ?: Fold3DSFriendsStore.getMyFriendCode()
        val codeTv = TextView(context).apply {
            text = context.getString(R.string.fold3ds_friends_my_code, codeStr)
            setTextColor(Color.parseColor("#EA580C"))
            textSize = 12f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt())
            setOnClickListener {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("3DS Friend Code", codeStr))
                Fold3DSSoundEffects.playPinToggle(context)
                Toast.makeText(context, context.getString(R.string.fold3ds_friends_code_copied, codeStr), Toast.LENGTH_SHORT).show()
            }
        }
        val joined = try { NetPlayManager.netPlayIsJoined() } catch (_: Throwable) { false }
        val bioText = if (friend != null) {
            friend.note.ifBlank { "Nintendo 3DS Friend Card" }
        } else {
            val status = Fold3DSFriendsStore.getMyStatusMessage(context)
            val net = if (joined) "🌐 已在联机房间中" else "🌐 点击下屏进入联机大厅"
            if (status.isNotBlank()) "💬 $status\n$net" else net
        }
        val bioTv = TextView(context).apply {
            text = bioText
            setTextColor(Color.parseColor("#475569"))
            textSize = 11f
        }
        infoCol.addView(nameTv)
        infoCol.addView(codeTv)
        infoCol.addView(bioTv)
        card.addView(avatarTv)
        card.addView(infoCol)
        host.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Fold3DSAnimationUtils.popView(card, startScale = 0.94f, durationMs = 175L)
    }

    private fun renderFriendsBottomList() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FFF7ED"))
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * dp).toInt(), (5 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        }
        topBar.addView(makeMiniPill(context.getString(R.string.fold3ds_friends_add_btn), "#C2410C") { showAddFriendDialog() })
        topBar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        topBar.addView(makeMiniPill("🌐 " + context.getString(R.string.fold3ds_friends_netplay_btn), "#0284C7") {
            try { NetPlayDialog(context).show() } catch (_: Throwable) {}
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
        }

        // My Own Card entry
        addSelectableCardRow(
            list,
            "${Fold3DSFriendsStore.getMyAvatarEmoji(context)} ${Fold3DSFriendsStore.getMyNickname()}（我的名片）",
            Fold3DSFriendsStore.getMyFriendCode(),
            selected = selectedFriendId == null,
            accentHex = "#F97316"
        ) {
            selectedFriendId = null
            renderFriendsTopCard()
            renderFriendsBottomList()
        }

        val friends = Fold3DSFriendsStore.getFriends(context)
        for (f in friends) {
            addSelectableCardRow(
                list,
                "${f.avatarEmoji} ${if (f.favorite) "★ " else ""}${f.nickname}",
                f.friendCode,
                selected = selectedFriendId == f.id,
                accentHex = "#F97316"
            ) {
                selectedFriendId = f.id
                renderFriendsTopCard()
                renderFriendsBottomList()
            }
        }
        scroll.addView(list)

        val footer = buildDualBottomDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                Fold3DSSoundEffects.playHomeClose(context)
                onCloseToHome()
            },
            midText = null,
            onMid = null,
            rightText = if (selectedFriendId == null) context.getString(R.string.fold3ds_friends_edit_status_title) else context.getString(R.string.fold3ds_friends_delete_action),
            onRight = {
                val sel = selectedFriendId
                if (sel == null) {
                    showEditMyGreetingDialog()
                } else {
                    Fold3DSFriendsStore.deleteFriend(context, sel)
                    selectedFriendId = null
                    Fold3DSSoundEffects.playBackCancel(context)
                    renderFriendsTopCard()
                    renderFriendsBottomList()
                }
            }
        )
        root.addView(topBar)
        root.addView(scroll)
        root.addView(footer)
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showAddFriendDialog() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), 0)
        }
        val nick = EditText(context).apply { hint = context.getString(R.string.fold3ds_friends_input_nick); isSingleLine = true }
        val code = EditText(context).apply { hint = context.getString(R.string.fold3ds_friends_input_code); isSingleLine = true }
        val note = EditText(context).apply { hint = context.getString(R.string.fold3ds_friends_input_note); isSingleLine = true }
        box.addView(nick); box.addView(code); box.addView(note)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_friends_add_btn)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val n = nick.text?.toString()?.trim().orEmpty()
                if (n.isEmpty()) return@setPositiveButton
                val created = Fold3DSFriendsStore.addFriend(
                    context, n, code.text?.toString().orEmpty(),
                    Fold3DSFriendsStore.AVATAR_CHOICES.random(), note.text?.toString().orEmpty()
                )
                selectedFriendId = created.id
                Fold3DSSoundEffects.playGiftUnwrap(context)
                renderFriendsTopCard()
                renderFriendsBottomList()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showEditMyGreetingDialog() {
        val edit = EditText(context).apply {
            setText(Fold3DSFriendsStore.getMyStatusMessage(context))
            hint = context.getString(R.string.fold3ds_friends_status_placeholder)
            isSingleLine = true
        }
        val wrap = FrameLayout(context).apply {
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(edit)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_friends_edit_status_title)
            .setView(wrap)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Fold3DSFriendsStore.setMyStatusMessage(context, edit.text?.toString().orEmpty())
                renderFriendsTopCard()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== 3. DUAL-SCREEN NOTIFICATIONS CENTER ====================

    private var selectedNoticeId: String? = null
    private var noticeFilter: Fold3DSNotificationsStore.Category? = null
    private var noticeTopReaderHost: FrameLayout? = null

    fun mountNotifications() {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        noticeFilter = null
        val all = Fold3DSNotificationsStore.getAll(context)
        selectedNoticeId = all.firstOrNull()?.id

        val topHost = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#D1FAE5"), Color.parseColor("#A7F3D0"))
            )
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }
        noticeTopReaderHost = topHost
        topContainer.addView(topHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderNoticeTopLetter()
        renderNoticeBottomInbox()
    }

    private fun renderNoticeTopLetter() {
        val host = noticeTopReaderHost ?: return
        host.removeAllViews()
        val all = Fold3DSNotificationsStore.getAll(context)
        val n = selectedNoticeId?.let { id -> all.firstOrNull { it.id == id } } ?: all.firstOrNull()

        val letter = ScrollView(context).apply {
            background = makeBg(Color.WHITE, Color.parseColor("#F0FDF4"), Color.parseColor("#10B981"), 14f)
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (n == null) {
            col.addView(TextView(context).apply {
                setText(R.string.fold3ds_notices_empty)
                setTextColor(Color.parseColor("#64748B"))
                gravity = Gravity.CENTER
                setPadding(0, (32 * dp).toInt(), 0, 0)
            })
        } else {
            col.addView(TextView(context).apply {
                text = "${n.iconEmoji}  ${n.title}"
                setTextColor(Color.parseColor("#047857"))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            })
            col.addView(TextView(context).apply {
                text = dateFmt.format(Date(n.timestampMs))
                setTextColor(Color.parseColor("#64748B"))
                textSize = 10f
                setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt())
            })
            col.addView(TextView(context).apply {
                text = n.body
                setTextColor(Color.parseColor("#1E293B"))
                textSize = 11.5f
                setLineSpacing(2f * dp, 1.15f)
            })
        }
        letter.addView(col)
        host.addView(letter, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Fold3DSAnimationUtils.popView(letter, startScale = 0.96f, durationMs = 160L)
    }

    private fun renderNoticeBottomInbox() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#ECFDF5"))
        }

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((6 * dp).toInt(), (5 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        }
        val addTab = { labelRes: Int, cat: Fold3DSNotificationsStore.Category? ->
            val tv = makeMiniPill(context.getString(labelRes), "#047857") {
                noticeFilter = cat
                renderNoticeBottomInbox()
            }
            tv.alpha = if (noticeFilter == cat) 1.0f else 0.52f
            tv.layoutParams = LinearLayout.LayoutParams(0, (24 * dp).toInt(), 1f).apply { marginEnd = (3 * dp).toInt() }
            tabs.addView(tv)
        }
        addTab(R.string.fold3ds_notices_tab_all, null)
        addTab(R.string.fold3ds_notices_tab_sys, Fold3DSNotificationsStore.Category.SYSTEM)
        addTab(R.string.fold3ds_notices_tab_steps, Fold3DSNotificationsStore.Category.PEDOMETER)
        addTab(R.string.fold3ds_notices_tab_soft, Fold3DSNotificationsStore.Category.SOFTWARE)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
        }
        val items = Fold3DSNotificationsStore.getAll(context).let { all ->
            if (noticeFilter == null) all else all.filter { it.category == noticeFilter }
        }
        for (n in items) {
            val prefix = (if (!n.read) "● " else "") + "${n.iconEmoji} ${n.title}"
            addSelectableCardRow(list, prefix, dateFmt.format(Date(n.timestampMs)), selectedNoticeId == n.id, "#10B981") {
                selectedNoticeId = n.id
                if (!n.read) {
                    Fold3DSNotificationsStore.markRead(context, n.id)
                    onUnreadChanged()
                }
                renderNoticeTopLetter()
                renderNoticeBottomInbox()
            }
        }
        scroll.addView(list)

        val footer = buildDualBottomDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                Fold3DSSoundEffects.playHomeClose(context)
                onCloseToHome()
            },
            midText = context.getString(R.string.fold3ds_notices_mark_all_read),
            onMid = {
                Fold3DSNotificationsStore.markAllRead(context)
                onUnreadChanged()
                Fold3DSSoundEffects.playPinToggle(context)
                renderNoticeBottomInbox()
            },
            rightText = context.getString(R.string.fold3ds_notices_delete_one),
            onRight = {
                selectedNoticeId?.let { id ->
                    Fold3DSNotificationsStore.delete(context, id)
                    selectedNoticeId = Fold3DSNotificationsStore.getAll(context).firstOrNull()?.id
                    onUnreadChanged()
                    Fold3DSSoundEffects.playBackCancel(context)
                    renderNoticeTopLetter()
                    renderNoticeBottomInbox()
                }
            }
        )
        root.addView(tabs)
        root.addView(scroll)
        root.addView(footer)
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ==================== 4. DUAL-SCREEN ACTIVITY LOG ====================

    private var activityShowLibrary: Boolean = false
    private var activityShowSteps: Boolean = true
    private var activityDays: Int = 7
    private var activitySort: Int = 0
    private var activityChartView: Fold3DSBarChartView? = null
    private var activityTopDetailTv: TextView? = null

    fun mountActivityLog() {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        val cached = GameHelper.cachedGameList
        if (cached.isNotEmpty()) {
            Fold3DSActivityLogStore.syncNativePlayTimes(context, cached.map { Triple(it.titleId, it.title, it.path) })
        }
        Fold3DSActivityLogStore.recordDailySteps(context, Fold3DSPedometer.getTodaySteps(context), 0)

        // TOP SCREEN: Animated 3DS Bar Chart + Totals
        val topRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#EEF2FF"), Color.parseColor("#C7D2FE"))
            )
            setPadding((10 * dp).toInt(), (7 * dp).toInt(), (10 * dp).toInt(), (7 * dp).toInt())
        }
        val summary = TextView(context).apply {
            val steps = numFmt.format(Fold3DSActivityLogStore.getTotalSteps(context))
            val time = formatDurationShort(Fold3DSActivityLogStore.getTotalPlaySeconds(context))
            val count = Fold3DSActivityLogStore.getAllSoftwareRecords(context).size
            text = "📊  👣 $steps  ·  ⏱ $time  ·  🎮 $count"
            setTextColor(Color.parseColor("#312E81"))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (4 * dp).toInt())
        }
        val chart = Fold3DSBarChartView(context).apply {
            background = makeBg(Color.WHITE, Color.parseColor("#F8FAFC"), Color.parseColor("#818CF8"), 12f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val detailTv = TextView(context).apply {
            setTextColor(Color.parseColor("#3730A3"))
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, (4 * dp).toInt(), 0, 0)
        }
        chart.onBarSelected = { bar -> detailTv.text = "${bar.fullLabel}  ·  ${bar.formattedValue}" }
        activityChartView = chart
        activityTopDetailTv = detailTv

        topRoot.addView(summary)
        topRoot.addView(chart)
        topRoot.addView(detailTv)
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        refreshActivityChart()
        renderActivityBottom()
    }

    private fun refreshActivityChart() {
        val chart = activityChartView ?: return
        val days = Fold3DSActivityLogStore.getRecentDays(context, activityDays)
        val bars = days.map { d ->
            val shortDate = if (d.dateKey.length >= 10) d.dateKey.substring(5) else d.dateKey
            if (activityShowSteps) {
                Fold3DSBarChartView.BarItem(
                    shortDate, d.dateKey, d.steps.toFloat(),
                    context.getString(R.string.fold3ds_activity_steps_fmt, numFmt.format(d.steps))
                )
            } else {
                Fold3DSBarChartView.BarItem(
                    shortDate, d.dateKey, d.playSeconds / 60f,
                    formatDurationShort(d.playSeconds)
                )
            }
        }
        val (c1, c2) = if (activityShowSteps) {
            Color.parseColor("#6366F1") to Color.parseColor("#818CF8")
        } else {
            Color.parseColor("#0284C7") to Color.parseColor("#38BDF8")
        }
        chart.submitData(bars, c1, c2)
    }

    private fun renderActivityBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EEF2FF"))
        }

        val modeBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((6 * dp).toInt(), (5 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        }
        val dailyTab = makeMiniPill(context.getString(R.string.fold3ds_activity_tab_daily), "#3730A3") {
            activityShowLibrary = false
            renderActivityBottom()
        }.apply {
            alpha = if (!activityShowLibrary) 1f else 0.55f
            layoutParams = LinearLayout.LayoutParams(0, (26 * dp).toInt(), 1f).apply { marginEnd = (4 * dp).toInt() }
        }
        val libTab = makeMiniPill(context.getString(R.string.fold3ds_activity_tab_library), "#3730A3") {
            activityShowLibrary = true
            renderActivityBottom()
        }.apply {
            alpha = if (activityShowLibrary) 1f else 0.55f
            layoutParams = LinearLayout.LayoutParams(0, (26 * dp).toInt(), 1f)
        }
        modeBar.addView(dailyTab)
        modeBar.addView(libTab)
        root.addView(modeBar)

        val content = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }

        if (!activityShowLibrary) {
            addSelectableCardRow(body, context.getString(R.string.fold3ds_activity_metric_steps), context.getString(R.string.fold3ds_activity_range_7d), activityShowSteps && activityDays == 7, "#6366F1") {
                activityShowSteps = true; activityDays = 7; refreshActivityChart(); renderActivityBottom()
            }
            addSelectableCardRow(body, context.getString(R.string.fold3ds_activity_metric_steps), context.getString(R.string.fold3ds_activity_range_30d), activityShowSteps && activityDays == 30, "#6366F1") {
                activityShowSteps = true; activityDays = 30; refreshActivityChart(); renderActivityBottom()
            }
            addSelectableCardRow(body, context.getString(R.string.fold3ds_activity_metric_play), context.getString(R.string.fold3ds_activity_range_7d), !activityShowSteps && activityDays == 7, "#0284C7") {
                activityShowSteps = false; activityDays = 7; refreshActivityChart(); renderActivityBottom()
            }
            addSelectableCardRow(body, context.getString(R.string.fold3ds_activity_metric_play), context.getString(R.string.fold3ds_activity_range_30d), !activityShowSteps && activityDays == 30, "#0284C7") {
                activityShowSteps = false; activityDays = 30; refreshActivityChart(); renderActivityBottom()
            }
        } else {
            val sortBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (5 * dp).toInt() }
            }
            val addSort = { res: Int, idx: Int ->
                val p = makeMiniPill(context.getString(res), "#4F46E5") { activitySort = idx; renderActivityBottom() }
                p.alpha = if (activitySort == idx) 1f else 0.55f
                p.layoutParams = LinearLayout.LayoutParams(0, (24 * dp).toInt(), 1f).apply { marginEnd = (3 * dp).toInt() }
                sortBar.addView(p)
            }
            addSort(R.string.fold3ds_activity_sort_time, 0)
            addSort(R.string.fold3ds_activity_sort_times, 1)
            addSort(R.string.fold3ds_activity_sort_recent, 2)
            body.addView(sortBar)

            val recs = Fold3DSActivityLogStore.getAllSoftwareRecords(context).let { l ->
                when (activitySort) {
                    1 -> l.sortedByDescending { it.timesPlayed }
                    2 -> l.sortedByDescending { it.lastPlayedMs }
                    else -> l.sortedByDescending { it.totalSeconds }
                }
            }
            if (recs.isEmpty()) {
                body.addView(TextView(context).apply {
                    setText(R.string.fold3ds_activity_library_empty)
                    setTextColor(Color.parseColor("#64748B"))
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setPadding(0, (20 * dp).toInt(), 0, 0)
                })
            } else {
                recs.forEachIndexed { i, r ->
                    val stars = if (r.starRating > 0) " " + "★".repeat(r.starRating) else ""
                    val meta = "${formatDurationShort(r.totalSeconds)} · ${r.timesPlayed}次$stars"
                    addSelectableCardRow(body, "#${i + 1} ${r.title.ifBlank { r.key }}", meta, false, "#6366F1") {
                        val choices = arrayOf("☆☆☆☆☆", "★", "★★", "★★★", "★★★★", "★★★★★")
                        MaterialAlertDialogBuilder(context)
                            .setTitle(r.title.ifBlank { r.key })
                            .setSingleChoiceItems(choices, r.starRating) { d, which ->
                                Fold3DSActivityLogStore.setSoftwareRating(context, r.key, which)
                                Fold3DSSoundEffects.playPinToggle(context)
                                d.dismiss()
                                renderActivityBottom()
                            }
                            .show()
                    }
                }
            }
        }
        content.addView(body)
        root.addView(content)
        root.addView(buildDualBottomDock(context.getString(R.string.fold3ds_back_home_btn), {
            Fold3DSSoundEffects.playHomeClose(context)
            onCloseToHome()
        }, null, null, null, null))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ==================== 5. DUAL-SCREEN BROWSER + NEW 3DS MARIO BREAKOUT ====================

    private data class Bookmark(val title: String, val url: String)
    private val bookmarks = ArrayList<Bookmark>()
    private var browserUrlEdit: EditText? = null
    private var browserProgressBar: ProgressBar? = null
    private var browserBreakoutTouchPad: View? = null
    private var browserBookmarksScroll: ScrollView? = null
    private var browserBookmarksList: LinearLayout? = null
    private var browserRhythmPad: TextView? = null
    private var browserRhythmCount = 0
    private var browserLastTapMs = 0L
    private var browserCurUrl = ""
    private var browserCurTitle = ""

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun mountBrowser(initialUrl: String? = null) {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        loadBrowserBookmarks()

        // TOP SCREEN: Full-bleed WebView + 60fps Bookmark Breakout Game + Progress Bar
        val topRoot = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#0B172A")) }
        val wv = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val s = request?.url?.scheme?.lowercase()
                    return s != "http" && s != "https"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    browserCurUrl = url.orEmpty()
                    browserCurTitle = view?.title.orEmpty()
                    browserUrlEdit?.setText(browserCurUrl)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    val pb = browserProgressBar ?: return
                    if (newProgress in 1..99) {
                        pb.visibility = View.VISIBLE
                        pb.progress = newProgress
                    } else {
                        pb.visibility = View.GONE
                    }
                }
            }
        }
        val breakout = Fold3DSBreakoutView(context).apply { visibility = View.GONE }
        val pb = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        activeWebView = wv
        activeBreakoutView = breakout
        browserProgressBar = pb

        topRoot.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(breakout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(pb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * dp).toInt(), Gravity.TOP))
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // BOTTOM SCREEN: Sky-Blue 3DS Browser Deck + Bookmarks + Breakout Touch Paddle Pad!
        val botRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F0F9FF"))
        }
        val urlBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((5 * dp).toInt(), (4 * dp).toInt(), (5 * dp).toInt(), (3 * dp).toInt())
        }
        val backBtn = makeMiniPill("◀", "#0369A1") {
            if (browserMode == 2) setBrowserMode(1) else if (wv.canGoBack()) wv.goBack()
        }
        val urlEdit = EditText(context).apply {
            hint = context.getString(R.string.fold3ds_browser_url_hint)
            textSize = 11f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setTextColor(Color.parseColor("#0F172A"))
            background = makeBg(Color.WHITE, Color.parseColor("#F8FAFC"), Color.parseColor("#7DD3FC"), 8f)
            setPadding((7 * dp).toInt(), (3 * dp).toInt(), (7 * dp).toInt(), (3 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (28 * dp).toInt(), 1f).apply { marginStart = (3 * dp).toInt(); marginEnd = (3 * dp).toInt() }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    navigateBrowserFromInput(); true
                } else false
            }
        }
        browserUrlEdit = urlEdit
        val goBtn = makeMiniPill(context.getString(R.string.fold3ds_browser_go), "#0284C7") { navigateBrowserFromInput() }
        val eggBtn = makeMiniPill("🎮", "#EA580C") {
            if (browserMode == 2) setBrowserMode(1) else launchBrowserBreakout()
        }
        urlBar.addView(backBtn); urlBar.addView(urlEdit); urlBar.addView(goBtn); urlBar.addView(eggBtn)
        botRoot.addView(urlBar)

        // Authentic New 3DS 6-Beat Mario Rhythm Pad!
        val rhythm = TextView(context).apply {
            setText(R.string.fold3ds_browser_rhythm_hint)
            setTextColor(Color.parseColor("#0369A1"))
            textSize = 9.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = makeBg(Color.WHITE, Color.parseColor("#E0F2FE"), Color.parseColor("#38BDF8"), 8f)
            setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins((6 * dp).toInt(), 0, (6 * dp).toInt(), (4 * dp).toInt())
            }
            setOnClickListener {
                val now = SystemClock.uptimeMillis()
                if (now - browserLastTapMs > 1400L) browserRhythmCount = 0
                browserLastTapMs = now
                browserRhythmCount++
                Fold3DSSoundEffects.playZoomStep(context, browserRhythmCount % 2 == 1)
                if (browserRhythmCount >= 6) {
                    browserRhythmCount = 0
                    launchBrowserBreakout()
                } else {
                    text = "♪ ".repeat(browserRhythmCount) + "○ ".repeat(6 - browserRhythmCount) + "(${browserRhythmCount}/6)"
                }
            }
        }
        browserRhythmPad = rhythm
        botRoot.addView(rhythm)

        // Middle area switches between Bookmarks list and Dual-Screen Breakout Touch Paddle Pad!
        val midStack = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val bmScroll = ScrollView(context)
        val bmList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
        }
        bmScroll.addView(bmList)
        browserBookmarksScroll = bmScroll
        browserBookmarksList = bmList

        val pad = TextView(context).apply {
            text = "◀  左右滑动此处或按十字键操控上屏挡板  ▶\n（点击重开）"
            setTextColor(Color.parseColor("#0284C7"))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = makeBg(Color.parseColor("#E0F2FE"), Color.parseColor("#BAE6FD"), Color.parseColor("#0284C7"), 14f)
            visibility = View.GONE
            setOnTouchListener { v, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    activeBreakoutView?.restartIfEnded()
                }
                if (v.width > 0) {
                    activeBreakoutView?.setPaddleNormalized(ev.x / v.width.toFloat())
                }
                true
            }
        }
        browserBreakoutTouchPad = pad
        midStack.addView(bmScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        midStack.addView(pad, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        })
        botRoot.addView(midStack)

        val footer = buildDualBottomDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = {
                Fold3DSSoundEffects.playHomeClose(context)
                onCloseToHome()
            },
            midText = null,
            onMid = null,
            rightText = "★ " + context.getString(R.string.fold3ds_browser_bookmark_added).take(4),
            onRight = { toggleCurrentBrowserBookmark() }
        )
        botRoot.addView(footer)
        bottomContainer.addView(botRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderBrowserBookmarksList()
        val startUrl = initialUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: bookmarks.firstOrNull()?.url ?: "https://www.bing.com"
        openBrowserUrl(startUrl)
    }

    private fun setBrowserMode(mode: Int) {
        browserMode = mode
        val isGame = mode == 2
        activeWebView?.visibility = if (isGame) View.GONE else View.VISIBLE
        activeBreakoutView?.visibility = if (isGame) View.VISIBLE else View.GONE
        browserBookmarksScroll?.visibility = if (isGame) View.GONE else View.VISIBLE
        browserBreakoutTouchPad?.visibility = if (isGame) View.VISIBLE else View.GONE
        if (!isGame) {
            activeBreakoutView?.stopGame()
            browserRhythmPad?.setText(R.string.fold3ds_browser_rhythm_hint)
        }
    }

    private fun launchBrowserBreakout() {
        Fold3DSSoundEffects.playGiftUnwrap(context)
        setBrowserMode(2)
        activeBreakoutView?.startWithBookmarks(bookmarks.map { it.title })
        Toast.makeText(context, R.string.fold3ds_browser_easter_toast, Toast.LENGTH_SHORT).show()
    }

    private fun navigateBrowserFromInput() {
        val raw = browserUrlEdit?.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return
        val url = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            raw.contains(".") && !raw.contains(" ") -> "https://$raw"
            else -> "https://www.bing.com/search?q=${URLEncoder.encode(raw, "UTF-8")}"
        }
        openBrowserUrl(url)
    }

    private fun openBrowserUrl(url: String) {
        setBrowserMode(1)
        browserCurUrl = url
        browserUrlEdit?.setText(url)
        activeWebView?.loadUrl(url)
    }

    private fun toggleCurrentBrowserBookmark() {
        if (browserCurUrl.isBlank()) return
        val idx = bookmarks.indexOfFirst { it.url == browserCurUrl }
        if (idx >= 0) {
            bookmarks.removeAt(idx)
            Toast.makeText(context, R.string.fold3ds_browser_bookmark_removed, Toast.LENGTH_SHORT).show()
        } else {
            val host = try { Uri.parse(browserCurUrl).host ?: browserCurUrl } catch (_: Throwable) { browserCurUrl }
            bookmarks.add(0, Bookmark(browserCurTitle.ifBlank { host }.take(24), browserCurUrl))
            Toast.makeText(context, R.string.fold3ds_browser_bookmark_added, Toast.LENGTH_SHORT).show()
        }
        saveBrowserBookmarks()
        renderBrowserBookmarksList()
    }

    private fun renderBrowserBookmarksList() {
        val list = browserBookmarksList ?: return
        list.removeAllViews()
        for (bm in bookmarks) {
            addSelectableCardRow(list, "🌐 ${bm.title}", bm.url, bm.url == browserCurUrl, "#0284C7") {
                openBrowserUrl(bm.url)
            }
        }
    }

    private fun loadBrowserBookmarks() {
        bookmarks.clear()
        val raw = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .getString("fold3ds_browser_bookmarks_v1", null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val t = o.optString("t").takeIf { it.isNotBlank() } ?: continue
                    val u = o.optString("u").takeIf { it.isNotBlank() } ?: continue
                    bookmarks.add(Bookmark(t, u))
                }
            } catch (_: Throwable) {}
        }
        if (bookmarks.isEmpty()) {
            bookmarks.addAll(
                listOf(
                    Bookmark("必应攻略搜索", "https://www.bing.com"),
                    Bookmark("神奇宝贝百科 52poke", "https://wiki.52poke.com"),
                    Bookmark("萌娘百科 3DS", "https://zh.moegirl.org.cn/Nintendo_3DS"),
                    Bookmark("哔哩哔哩 Bilibili", "https://m.bilibili.com"),
                    Bookmark("Azahar Fold 3DS", "https://github.com/sansy02/azahar-fold3ds")
                )
            )
        }
    }

    private fun saveBrowserBookmarks() {
        val arr = JSONArray()
        for (b in bookmarks.take(12)) arr.put(JSONObject().apply { put("t", b.title); put("u", b.url) })
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit {
            putString("fold3ds_browser_bookmarks_v1", arr.toString())
        }
    }

    // ==================== SHARED 3DS CHROME BUILDERS ====================

    private fun addSelectableCardRow(
        parent: LinearLayout,
        title: String,
        subtitle: String,
        selected: Boolean,
        accentHex: String,
        onClick: () -> Unit
    ) {
        val accent = Color.parseColor(accentHex)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((9 * dp).toInt(), (6 * dp).toInt(), (9 * dp).toInt(), (6 * dp).toInt())
            background = makeBg(
                if (selected) Color.WHITE else Color.parseColor("#FAFCFF"),
                if (selected) Color.parseColor("#E8F4FD") else Color.parseColor("#EDF2F7"),
                if (selected) accent else Color.parseColor("#CBD5E1"),
                9f
            )
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (4 * dp).toInt()
            }
            setOnClickListener {
                Fold3DSSoundEffects.playCursorMove(context)
                onClick()
            }
        }
        row.addView(TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#0F172A"))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
        })
        if (subtitle.isNotBlank()) {
            row.addView(TextView(context).apply {
                text = subtitle
                setTextColor(Color.parseColor("#64748B"))
                textSize = 9.5f
                maxLines = 1
            })
        }
        Fold3DSAnimationUtils.attachJellyPress(row, downScale = 0.97f)
        parent.addView(row)
    }

    private fun makeMiniPill(label: String, textHex: String, onClick: () -> Unit): TextView {
        val tv = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = makeBg(Color.WHITE, Color.parseColor("#E2ECF5"), Color.parseColor("#9FB7CE"), 7f)
            setPadding((7 * dp).toInt(), (3 * dp).toInt(), (7 * dp).toInt(), (3 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (25 * dp).toInt()).apply {
                marginEnd = (3 * dp).toInt()
            }
            setOnClickListener {
                Fold3DSSoundEffects.playCursorMove(context)
                onClick()
            }
        }
        Fold3DSAnimationUtils.attachJellyPress(tv)
        return tv
    }

    private fun buildDualBottomDock(
        leftText: String,
        onLeft: () -> Unit,
        midText: String?,
        onMid: (() -> Unit)?,
        rightText: String?,
        onRight: (() -> Unit)?
    ): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val leftBtn = TextView(context).apply {
            text = leftText
            setTextColor(Color.parseColor("#1F4060"))
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f).apply { marginEnd = (4 * dp).toInt() }
            setOnClickListener { onLeft() }
        }
        Fold3DSAnimationUtils.attachJellyPress(leftBtn)
        dock.addView(leftBtn)

        if (midText != null && onMid != null) {
            val midBtn = TextView(context).apply {
                text = midText
                setTextColor(Color.parseColor("#1F4060"))
                textSize = 9.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
                setPadding((8 * dp).toInt(), 0, (8 * dp).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 0.9f).apply { marginEnd = (4 * dp).toInt() }
                setOnClickListener { onMid() }
            }
            Fold3DSAnimationUtils.attachJellyPress(midBtn)
            dock.addView(midBtn)
        }

        if (rightText != null && onRight != null) {
            val rightBtn = TextView(context).apply {
                text = rightText
                setTextColor(Color.WHITE)
                textSize = 10f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
                setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1.1f)
                setOnClickListener { onRight() }
            }
            Fold3DSAnimationUtils.attachJellyPress(rightBtn)
            dock.addView(rightBtn)
        }
        return dock
    }

    private fun makeBg(top: Int, bot: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            cornerRadius = radiusDp * dp
            setStroke((1.2f * dp).toInt(), stroke)
        }

    private fun formatDurationShort(totalSec: Long): String {
        val sec = totalSec.coerceAtLeast(0L)
        val hours = sec / 3600L
        val mins = (sec % 3600L) / 60L
        return when {
            hours > 0 -> "${hours}h ${mins}m"
            mins > 0 -> "${mins}m"
            sec > 0 -> "${sec}s"
            else -> "0m"
        }
    }
}
