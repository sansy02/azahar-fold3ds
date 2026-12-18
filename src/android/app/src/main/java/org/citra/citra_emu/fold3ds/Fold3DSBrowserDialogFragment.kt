// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.annotation.SuppressLint
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.fragment.app.DialogFragment
import androidx.preference.PreferenceManager
import java.net.URLEncoder
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsBrowserBinding
import org.json.JSONArray
import org.json.JSONObject

/**
 * Authentic Nintendo 3DS Internet Browser applet (互联网浏览器) with:
 * - Real WebView with search/URL navigation & persistent bookmarks
 * - Authentic New 3DS Easter Egg: tap the 6-beat Super Mario Bros. rhythm on the home pad
 *   (or tap the Breakout pill) to transform your bookmarks into a playable Breakout game!
 */
class Fold3DSBrowserDialogFragment : DialogFragment() {

    private data class Bookmark(val title: String, val url: String)

    private var _binding: DialogFold3dsBrowserBinding? = null
    private val binding get() = _binding!!

    private val bookmarks = ArrayList<Bookmark>()
    private var currentUrl: String = ""
    private var currentTitle: String = ""
    private var mode: Int = MODE_HOME

    // Mario 6-beat rhythm tap tracker (da-da-da, da-da, da!)
    private var rhythmCount: Int = 0
    private var lastRhythmTapMs: Long = 0L

    var onClosedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsBrowserBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { win ->
            val maxW = (resources.displayMetrics.widthPixels * 0.95f).toInt()
            win.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
            win.setBackgroundDrawableResource(android.R.color.transparent)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        Fold3DSSoundEffects.ensureInitialized(ctx)

        binding.root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#F0F9FF"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#0EA5E9"))
        }

        loadBookmarks()

        binding.browserWebview.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase()
                    return scheme != "http" && scheme != "https"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (_binding == null) return
                    currentUrl = url.orEmpty()
                    currentTitle = view?.title.orEmpty()
                    if (mode == MODE_WEB) {
                        binding.editBrowserUrl.setText(currentUrl)
                        updateBookmarkStar()
                        updateNavButtons()
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    val b = _binding ?: return
                    if (mode != MODE_WEB) return
                    if (newProgress in 1..99) {
                        b.progressBrowser.visibility = View.VISIBLE
                        b.progressBrowser.progress = newProgress
                    } else {
                        b.progressBrowser.visibility = View.GONE
                    }
                }
            }
        }

        binding.btnBrowserClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }
        binding.btnBrowserHome.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            showMode(MODE_HOME)
        }
        binding.btnBrowserBack.setOnClickListener {
            if (mode == MODE_BREAKOUT) {
                showMode(MODE_HOME)
            } else if (mode == MODE_WEB && binding.browserWebview.canGoBack()) {
                Fold3DSSoundEffects.playCursorMove(ctx)
                binding.browserWebview.goBack()
            } else {
                showMode(MODE_HOME)
            }
        }
        binding.btnBrowserForward.setOnClickListener {
            if (mode == MODE_WEB && binding.browserWebview.canGoForward()) {
                Fold3DSSoundEffects.playCursorMove(ctx)
                binding.browserWebview.goForward()
            }
        }
        binding.btnBrowserGo.setOnClickListener { navigateFromInput() }
        binding.editBrowserUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateFromInput()
                true
            } else {
                false
            }
        }
        binding.btnBrowserBookmarkToggle.setOnClickListener { toggleCurrentBookmark() }

        // Direct toggle for Breakout Easter Egg
        binding.btnBrowserBreakout.setOnClickListener {
            if (mode == MODE_BREAKOUT) {
                Fold3DSSoundEffects.playBackCancel(ctx)
                showMode(MODE_HOME)
            } else {
                launchBreakoutEasterEgg()
            }
        }

        // Authentic New 3DS 6-beat Mario rhythm tap pad!
        binding.textRhythmPad.setOnClickListener {
            val now = SystemClock.uptimeMillis()
            if (now - lastRhythmTapMs > 1400L) {
                rhythmCount = 0
            }
            lastRhythmTapMs = now
            rhythmCount++
            Fold3DSSoundEffects.playZoomStep(ctx, zoomIn = rhythmCount % 2 == 1)
            if (rhythmCount >= 6) {
                rhythmCount = 0
                launchBreakoutEasterEgg()
            } else {
                val notes = "♪ ".repeat(rhythmCount).trim()
                val dots = "○ ".repeat(6 - rhythmCount).trim()
                binding.textRhythmPad.text = "$notes  $dots  (${rhythmCount}/6)"
            }
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnBrowserBack,
            binding.btnBrowserForward,
            binding.btnBrowserHome,
            binding.btnBrowserBookmarkToggle,
            binding.btnBrowserGo,
            binding.btnBrowserBreakout,
            binding.btnBrowserClose,
            binding.textRhythmPad
        )

        renderBookmarksList()
        val initialUrl = arguments?.getString(ARG_INITIAL_URL)?.trim().orEmpty()
        if (initialUrl.startsWith("http://", ignoreCase = true) ||
            initialUrl.startsWith("https://", ignoreCase = true)
        ) {
            openUrl(initialUrl)
        } else {
            showMode(MODE_HOME)
        }
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun showMode(newMode: Int) {
        val prevMode = mode
        mode = newMode
        val slideDir = if (newMode >= prevMode) 1 else -1
        binding.browserHomeContainer.visibility = if (mode == MODE_HOME) View.VISIBLE else View.GONE
        binding.browserWebview.visibility = if (mode == MODE_WEB) View.VISIBLE else View.GONE
        binding.browserBreakoutView.visibility = if (mode == MODE_BREAKOUT) View.VISIBLE else View.GONE
        if (prevMode != newMode) {
            val activeView = when (mode) {
                MODE_WEB -> binding.browserWebview
                MODE_BREAKOUT -> binding.browserBreakoutView
                else -> binding.browserHomeContainer
            }
            Fold3DSAnimationUtils.animatePanelReveal(activeView, slideDir)
        }
        if (mode != MODE_BREAKOUT) {
            binding.browserBreakoutView.stopGame()
        }
        if (mode == MODE_HOME) {
            binding.progressBrowser.visibility = View.GONE
            binding.textRhythmPad.setText(R.string.fold3ds_browser_rhythm_hint)
            rhythmCount = 0
            renderBookmarksList()
        }
        binding.btnBrowserBreakout.setText(
            if (mode == MODE_BREAKOUT) R.string.fold3ds_browser_back_web else R.string.fold3ds_browser_easter_btn
        )
        updateBookmarkStar()
        updateNavButtons()
    }

    private fun launchBreakoutEasterEgg() {
        val ctx = requireContext()
        Fold3DSSoundEffects.playGiftUnwrap(ctx)
        showMode(MODE_BREAKOUT)
        binding.browserBreakoutView.startWithBookmarks(bookmarks.map { it.title })
        Toast.makeText(ctx, R.string.fold3ds_browser_easter_toast, Toast.LENGTH_SHORT).show()
    }

    private fun navigateFromInput() {
        val raw = binding.editBrowserUrl.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return
        val url = when {
            raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true) -> raw
            raw.contains(".") && !raw.contains(" ") -> "https://$raw"
            else -> {
                val q = URLEncoder.encode(raw, "UTF-8")
                "https://www.bing.com/search?q=$q"
            }
        }
        openUrl(url)
    }

    private fun openUrl(url: String) {
        Fold3DSSoundEffects.playConfirmLaunch(requireContext())
        currentUrl = url
        binding.editBrowserUrl.setText(url)
        showMode(MODE_WEB)
        binding.browserWebview.loadUrl(url)
    }

    private fun toggleCurrentBookmark() {
        val ctx = requireContext()
        val url = currentUrl.ifBlank { binding.editBrowserUrl.text?.toString()?.trim().orEmpty() }
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            Toast.makeText(ctx, R.string.fold3ds_browser_open_page_first, Toast.LENGTH_SHORT).show()
            return
        }
        val existingIdx = bookmarks.indexOfFirst { it.url == url }
        if (existingIdx >= 0) {
            bookmarks.removeAt(existingIdx)
            Fold3DSSoundEffects.playBackCancel(ctx)
            Toast.makeText(ctx, R.string.fold3ds_browser_bookmark_removed, Toast.LENGTH_SHORT).show()
        } else {
            val host = try {
                Uri.parse(url).host ?: url
            } catch (_: Throwable) {
                url
            }
            val title = currentTitle.ifBlank { host }.take(24)
            bookmarks.add(0, Bookmark(title, url))
            while (bookmarks.size > 12) bookmarks.removeAt(bookmarks.lastIndex)
            Fold3DSSoundEffects.playPinToggle(ctx)
            Toast.makeText(ctx, R.string.fold3ds_browser_bookmark_added, Toast.LENGTH_SHORT).show()
        }
        saveBookmarks()
        updateBookmarkStar()
        if (mode == MODE_HOME) renderBookmarksList()
    }

    private fun updateBookmarkStar() {
        val isSaved = currentUrl.isNotBlank() && bookmarks.any { it.url == currentUrl }
        binding.btnBrowserBookmarkToggle.text = if (isSaved) "★" else "☆"
    }

    private fun updateNavButtons() {
        binding.btnBrowserBack.alpha = if (mode != MODE_HOME) 1.0f else 0.45f
        val canFwd = mode == MODE_WEB && binding.browserWebview.canGoForward()
        binding.btnBrowserForward.alpha = if (canFwd) 1.0f else 0.45f
    }

    private fun renderBookmarksList() {
        val container = binding.browserBookmarksList
        container.removeAllViews()
        val ctx = requireContext()
        val dp = resources.displayMetrics.density

        for (bm in bookmarks) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (9 * dp).toInt(), (10 * dp).toInt(), (9 * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 11f * dp
                    setStroke((1.2f * dp).toInt(), Color.parseColor("#BAE6FD"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
                setOnClickListener { openUrl(bm.url) }
            }

            val icon = TextView(ctx).apply {
                text = "🌐"
                textSize = 15f
                setPadding(0, 0, (8 * dp).toInt(), 0)
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(ctx).apply {
                text = bm.title
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
            }
            val urlTv = TextView(ctx).apply {
                text = bm.url
                setTextColor(Color.parseColor("#64748B"))
                textSize = 10.5f
                maxLines = 1
            }
            textCol.addView(titleTv)
            textCol.addView(urlTv)

            val delBtn = TextView(ctx).apply {
                text = "✕"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 13f
                setPadding((8 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                setOnClickListener {
                    bookmarks.removeAll { it.url == bm.url }
                    saveBookmarks()
                    renderBookmarksList()
                }
            }

            row.addView(icon)
            row.addView(textCol)
            row.addView(delBtn)
            container.addView(row)
        }
    }

    private fun loadBookmarks() {
        bookmarks.clear()
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext().applicationContext)
        val raw = prefs.getString(KEY_BOOKMARKS, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val t = o.optString("t").takeIf { it.isNotBlank() } ?: continue
                    val u = o.optString("u").takeIf { it.isNotBlank() } ?: continue
                    bookmarks.add(Bookmark(t, u))
                }
            } catch (_: Throwable) {
            }
        }
        if (bookmarks.isEmpty()) {
            bookmarks.addAll(
                listOf(
                    Bookmark("Azahar Fold 3DS 项目页", "https://github.com/sansy02/azahar-fold3ds"),
                    Bookmark("必应攻略搜索", "https://www.bing.com"),
                    Bookmark("神奇宝贝百科 52poke", "https://wiki.52poke.com"),
                    Bookmark("萌娘百科 3DS", "https://zh.moegirl.org.cn/Nintendo_3DS"),
                    Bookmark("3DS 汉化与百科 Wiki", "https://zh.wikipedia.org/wiki/任天堂3DS"),
                    Bookmark("哔哩哔哩 Bilibili", "https://m.bilibili.com")
                )
            )
        }
    }

    private fun saveBookmarks() {
        val arr = JSONArray()
        for (b in bookmarks) {
            arr.put(JSONObject().apply {
                put("t", b.title)
                put("u", b.url)
            })
        }
        PreferenceManager.getDefaultSharedPreferences(requireContext().applicationContext).edit {
            putString(KEY_BOOKMARKS, arr.toString())
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        _binding?.browserBreakoutView?.stopGame()
        _binding?.browserWebview?.apply {
            stopLoading()
            destroy()
        }
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSBrowserDialog"
        private const val ARG_INITIAL_URL = "initial_url"
        private const val KEY_BOOKMARKS = "fold3ds_browser_bookmarks_v1"
        private const val MODE_HOME = 0
        private const val MODE_WEB = 1
        private const val MODE_BREAKOUT = 2

        fun newInstance(initialUrl: String? = null): Fold3DSBrowserDialogFragment =
            Fold3DSBrowserDialogFragment().apply {
                if (!initialUrl.isNullOrBlank()) {
                    arguments = Bundle().apply { putString(ARG_INITIAL_URL, initialUrl) }
                }
            }
    }
}
