// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.ItemFold3dsToolTileBinding
import org.citra.citra_emu.databinding.LayoutFold3dsBottomOverlayBinding
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.GraphicsAPI
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.GameHelper

/**
 * Controls the authentic DDScitra / Nintendo 3DS-styled Bottom-Screen Fused Overlay inside
 * [org.citra.citra_emu.fragments.EmulationFragment].
 *
 * Renders strictly within [Fold3DSGeometry.bottomScreenRect] so the live real 3DS Top Screen
 * stays completely visible above the hinge while giving 1-tap access to all Azahar RF settings,
 * 1x~6x resolution (default 4x), Chinese system download/language, savestates, shell skins,
 * and an authentic 3DS SMDH icon grid for launching games or inserting cartridges.
 */
class Fold3DSBottomOverlayController(
    private val context: Context,
    private val binding: LayoutFold3dsBottomOverlayBinding,
    private val haptics: Fold3DSHaptics,
    private val scope: CoroutineScope,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onOverlayVisibilityChanged(visible: Boolean)
        fun onResolutionChanged(newScale: Int)
        fun onOpenAzaharSettings()
        fun onOpenShellSettings()
        fun onOpenUpscaling()
        fun onOpenRegionLanguage()
        fun onOpenSaveState()
        fun onOpenLoadState()
        fun onOpenDownloadSystem()
        fun onDownloadChineseNow()
        fun onOpenFullDrawer()
        fun onOpenGameFolders()
        fun onInstallCia()
        fun onSendRealHomeButton()
        fun onReturnToRealHomeOrDesktop()
        fun onLaunchGame(game: Game)
        fun onCartridgeInserted(game: Game)
    }

    enum class Tab { TOOLS, GAMES }

    private data class ToolEntry(
        val id: ToolId,
        @StringRes val labelRes: Int,
        @DrawableRes val iconRes: Int,
        val bgStart: Int,
        val bgEnd: Int,
        val enabled: Boolean = true
    )

    private enum class ToolId {
        AZAHAR_SETTINGS,
        SHELL_HAPTICS,
        UPSCALING,
        REGION_LANG,
        SAVE_STATE,
        LOAD_STATE,
        DOWNLOAD_SYS,
        MORE_DRAWER
    }

    var isShowing: Boolean = false
        private set

    var activeTab: Tab = Tab.TOOLS
        private set

    private var isRunningHomeMenu: Boolean = false
    private var currentResolutionScale: Int = 4
    private var lastBottomRectHeightPx: Int = 480

    private val toolAdapter = ToolGridAdapter { entry ->
        if (!entry.enabled) return@ToolGridAdapter
        haptics.playUiConfirm()
        handleToolClick(entry.id)
    }

    private lateinit var gameAdapter: Fold3DSHomeAdapter
    private var loadedGames: List<Game> = emptyList()

    init {
        setupToolGrid()
        setupGameGrid()
        setupClickListeners()
        applySkin()
    }

    fun syncToGeometry(g: Fold3DSGeometry) {
        val w = g.bottomScreenRect.width().roundToInt().coerceAtLeast(1)
        val h = g.bottomScreenRect.height().roundToInt().coerceAtLeast(1)
        lastBottomRectHeightPx = h

        val lp = (binding.fold3dsBottomOverlay.layoutParams as? CoordinatorLayout.LayoutParams)
            ?: CoordinatorLayout.LayoutParams(w, h)
        lp.width = w
        lp.height = h
        lp.leftMargin = g.bottomScreenRect.left.roundToInt()
        lp.topMargin = g.bottomScreenRect.top.roundToInt()
        binding.fold3dsBottomOverlay.layoutParams = lp

        // Size game grid icons cleanly to 2 rows inside the 4:3 bottom screen
        val dp = g.density
        val availH = (h - (30f + 24f + 30f + 12f) * dp).roundToInt().coerceAtLeast(88)
        gameAdapter.tileSizePx = (availH / 2).coerceIn((44f * dp).roundToInt(), (108f * dp).roundToInt())
    }

    fun applySkin() {
        val isDark = Fold3DSPreferences.getSkin(context) == Fold3DSSkin.METALLIC_BLACK
        binding.fold3dsBottomOverlay.setBackgroundResource(
            if (isDark) R.drawable.bg_3ds_bottom_dark else R.drawable.bg_3ds_bottom_light
        )
        toolAdapter.isDarkTheme = isDark
        toolAdapter.notifyDataSetChanged()
        val textColor = if (isDark) Color.parseColor("#E6F2FF") else Color.parseColor("#18324C")
        binding.overlaySelectedGameTitle.setTextColor(textColor)
        binding.overlayResValue.setTextColor(
            if (isDark) Color.parseColor("#6CE0FF") else Color.parseColor("#006A99")
        )
        updateTabVisuals()
    }

    fun show(tab: Tab, isHomeMenu: Boolean) {
        isRunningHomeMenu = isHomeMenu
        currentResolutionScale = if (isHomeMenu) {
            Fold3DSPreferences.getHomeMenuResolutionScale(context)
        } else {
            (CitraSettings.activeSettings.get(IntSetting.RESOLUTION_FACTOR) / 4).coerceIn(1, 6)
        }
        binding.overlayResValue.text = "${currentResolutionScale}×"

        val hasChinese = Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(context).any { it.isChinese }
        binding.overlayChineseBanner.visibility = if (!hasChinese) View.VISIBLE else View.GONE

        applySkin()
        refreshTools()
        switchTab(tab)

        if (!isShowing) {
            isShowing = true
            binding.fold3dsBottomOverlay.alpha = 0f
            binding.fold3dsBottomOverlay.translationY = 18f
            binding.fold3dsBottomOverlay.visibility = View.VISIBLE
            binding.fold3dsBottomOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140L)
                .start()
            callbacks.onOverlayVisibilityChanged(true)
        }

        if (tab == Tab.GAMES) {
            refreshGamesAsync()
        }
    }

    fun hide(notifyCallback: Boolean = true) {
        if (!isShowing) return
        isShowing = false
        binding.fold3dsBottomOverlay.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction {
                if (!isShowing) {
                    binding.fold3dsBottomOverlay.visibility = View.GONE
                }
            }
            .start()
        if (notifyCallback) {
            callbacks.onOverlayVisibilityChanged(false)
        }
    }

    /** Handles physical 3DS shell button navigation while the bottom overlay is open. */
    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!isShowing || !pressed) return isShowing
        when (buttonType) {
            NativeLibrary.ButtonType.BUTTON_B -> {
                haptics.playUiTick()
                hide()
            }
            NativeLibrary.ButtonType.TRIGGER_L,
            NativeLibrary.ButtonType.TRIGGER_R -> {
                haptics.playUiTick()
                switchTab(if (activeTab == Tab.TOOLS) Tab.GAMES else Tab.TOOLS)
            }
            NativeLibrary.ButtonType.DPAD_LEFT -> {
                if (activeTab == Tab.GAMES) moveGameSelection(-2) else moveToolSelection(-1)
            }
            NativeLibrary.ButtonType.DPAD_RIGHT -> {
                if (activeTab == Tab.GAMES) moveGameSelection(2) else moveToolSelection(1)
            }
            NativeLibrary.ButtonType.DPAD_UP -> {
                if (activeTab == Tab.GAMES) moveGameSelection(-1) else moveToolSelection(-4)
            }
            NativeLibrary.ButtonType.DPAD_DOWN -> {
                if (activeTab == Tab.GAMES) moveGameSelection(1) else moveToolSelection(4)
            }
            NativeLibrary.ButtonType.BUTTON_A -> {
                haptics.playUiConfirm()
                if (activeTab == Tab.TOOLS) {
                    toolAdapter.getSelected()?.let {
                        if (it.enabled) handleToolClick(it.id)
                    }
                } else {
                    launchSelectedGame()
                }
            }
            NativeLibrary.ButtonType.BUTTON_Y -> {
                if (activeTab == Tab.GAMES) {
                    toggleCartridgeForSelectedGame()
                }
            }
        }
        return true
    }

    private fun setupToolGrid() {
        binding.overlayToolsRecycler.layoutManager = GridLayoutManager(context, 4)
        binding.overlayToolsRecycler.adapter = toolAdapter
        binding.overlayToolsRecycler.itemAnimator = null
    }

    private fun setupGameGrid() {
        gameAdapter = Fold3DSHomeAdapter(
            onTileClick = { pos, item ->
                if (item !is Fold3DSHomeItem.GameTile) return@Fold3DSHomeAdapter
                if (pos == gameAdapter.selectedPosition) {
                    haptics.playUiConfirm()
                    hide(notifyCallback = false)
                    callbacks.onLaunchGame(item.game)
                } else {
                    haptics.playUiTick()
                    gameAdapter.setSelectedIndex(pos)
                    updateSelectedGameBar()
                }
            },
            onTileLongClick = { pos, item ->
                if (item !is Fold3DSHomeItem.GameTile) return@Fold3DSHomeAdapter
                haptics.playButtonDown()
                gameAdapter.setSelectedIndex(pos)
                updateSelectedGameBar()
                toggleCartridgeForSelectedGame()
            }
        )
        binding.overlayGamesRecycler.layoutManager =
            GridLayoutManager(context, 2, RecyclerView.HORIZONTAL, false)
        binding.overlayGamesRecycler.adapter = gameAdapter
        binding.overlayGamesRecycler.itemAnimator = null
    }

    private fun setupClickListeners() {
        binding.overlayTabTools.setOnClickListener {
            haptics.playUiTick()
            switchTab(Tab.TOOLS)
        }
        binding.overlayTabGames.setOnClickListener {
            haptics.playUiTick()
            switchTab(Tab.GAMES)
        }
        binding.overlayBtnClose.setOnClickListener {
            haptics.playUiTick()
            hide()
        }
        binding.overlayResMinus.setOnClickListener { stepResolution(-1) }
        binding.overlayResPlus.setOnClickListener { stepResolution(1) }

        binding.overlayChineseBanner.setOnClickListener {
            haptics.playUiConfirm()
            hide(notifyCallback = false)
            callbacks.onDownloadChineseNow()
        }

        binding.overlayGamesAddFolder.setOnClickListener {
            haptics.playUiTick()
            hide(notifyCallback = false)
            callbacks.onOpenGameFolders()
        }
        binding.overlayGamesInstallCia.setOnClickListener {
            haptics.playUiTick()
            hide(notifyCallback = false)
            callbacks.onInstallCia()
        }

        binding.overlayBottomLeftBtn.setOnClickListener {
            haptics.playUiConfirm()
            if (activeTab == Tab.TOOLS) {
                if (isRunningHomeMenu) {
                    hide(notifyCallback = false)
                    callbacks.onReturnToRealHomeOrDesktop()
                } else {
                    hide(notifyCallback = false)
                    callbacks.onSendRealHomeButton()
                }
            } else {
                toggleCartridgeForSelectedGame()
            }
        }

        binding.overlayBottomRightBtn.setOnClickListener {
            haptics.playUiConfirm()
            if (activeTab == Tab.TOOLS) {
                if (!isRunningHomeMenu) {
                    hide(notifyCallback = false)
                    callbacks.onReturnToRealHomeOrDesktop()
                } else {
                    hide()
                }
            } else {
                launchSelectedGame()
            }
        }
    }

    private fun switchTab(tab: Tab) {
        activeTab = tab
        binding.overlayToolsRecycler.visibility = if (tab == Tab.TOOLS) View.VISIBLE else View.GONE
        binding.overlayGamesPage.visibility = if (tab == Tab.GAMES) View.VISIBLE else View.GONE
        updateTabVisuals()
        updateBottomButtons()
        if (tab == Tab.GAMES) {
            refreshGamesAsync()
        }
    }

    private fun updateTabVisuals() {
        val isDark = Fold3DSPreferences.getSkin(context) == Fold3DSSkin.METALLIC_BLACK
        val activeColor = if (isDark) Color.parseColor("#6CE0FF") else Color.parseColor("#006A99")
        val inactiveColor = if (isDark) Color.parseColor("#8BA3BC") else Color.parseColor("#4B6580")

        if (activeTab == Tab.TOOLS) {
            binding.overlayTabTools.setBackgroundResource(R.drawable.bg_fold3ds_pill)
            binding.overlayTabTools.setTextColor(activeColor)
            binding.overlayTabGames.background = null
            binding.overlayTabGames.setTextColor(inactiveColor)
        } else {
            binding.overlayTabGames.setBackgroundResource(R.drawable.bg_fold3ds_pill)
            binding.overlayTabGames.setTextColor(activeColor)
            binding.overlayTabTools.background = null
            binding.overlayTabTools.setTextColor(inactiveColor)
        }
    }

    private fun updateBottomButtons() {
        if (activeTab == Tab.TOOLS) {
            if (isRunningHomeMenu) {
                binding.overlayBottomLeftBtn.setText(R.string.fold3ds_fusion_open_fallback_desktop)
                binding.overlayBottomRightBtn.setText(R.string.fold3ds_overlay_back_to_screen)
            } else {
                val hasHome = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(context) != null
                binding.overlayBottomLeftBtn.setText(R.string.fold3ds_overlay_send_home)
                binding.overlayBottomRightBtn.setText(
                    if (hasHome) {
                        R.string.fold3ds_fusion_return_real_home
                    } else {
                        R.string.fold3ds_quick_exit_to_home
                    }
                )
            }
        } else {
            updateSelectedGameBar()
        }
    }

    private fun stepResolution(delta: Int) {
        val next = (currentResolutionScale + delta).coerceIn(1, 6)
        if (next == currentResolutionScale) return
        currentResolutionScale = next
        binding.overlayResValue.text = "${next}×"
        haptics.playUiTick()
        callbacks.onResolutionChanged(next)
    }

    private fun refreshTools() {
        val isVulkan =
            CitraSettings.activeSettings.get(IntSetting.GRAPHICS_API) == GraphicsAPI.VULKAN.int
        val hasSavestates = try {
            NativeLibrary.getSavestateInfo() != null
        } catch (_: Throwable) {
            false
        }
        toolAdapter.submit(
            listOf(
                ToolEntry(
                    ToolId.AZAHAR_SETTINGS,
                    R.string.fold3ds_tool_rf,
                    R.drawable.ic_settings,
                    Color.parseColor("#3B82F6"),
                    Color.parseColor("#1D4ED8")
                ),
                ToolEntry(
                    ToolId.SHELL_HAPTICS,
                    R.string.fold3ds_tool_shell,
                    R.drawable.ic_palette,
                    Color.parseColor("#14B8A6"),
                    Color.parseColor("#0F766E")
                ),
                ToolEntry(
                    ToolId.UPSCALING,
                    R.string.fold3ds_tool_upscale,
                    R.drawable.ic_graphics,
                    Color.parseColor("#8B5CF6"),
                    Color.parseColor("#6D28D9"),
                    enabled = isVulkan
                ),
                ToolEntry(
                    ToolId.REGION_LANG,
                    R.string.fold3ds_tool_lang,
                    R.drawable.ic_system,
                    Color.parseColor("#EC4899"),
                    Color.parseColor("#BE185D")
                ),
                ToolEntry(
                    ToolId.SAVE_STATE,
                    R.string.fold3ds_tool_save,
                    R.drawable.ic_save,
                    Color.parseColor("#10B981"),
                    Color.parseColor("#047857"),
                    enabled = hasSavestates
                ),
                ToolEntry(
                    ToolId.LOAD_STATE,
                    R.string.fold3ds_tool_load,
                    R.drawable.ic_restore,
                    Color.parseColor("#F59E0B"),
                    Color.parseColor("#D97706"),
                    enabled = hasSavestates
                ),
                ToolEntry(
                    ToolId.DOWNLOAD_SYS,
                    R.string.fold3ds_tool_nus,
                    R.drawable.ic_system_update,
                    Color.parseColor("#0EA5E9"),
                    Color.parseColor("#0284C7")
                ),
                ToolEntry(
                    ToolId.MORE_DRAWER,
                    R.string.fold3ds_tool_more,
                    R.drawable.ic_more,
                    Color.parseColor("#64748B"),
                    Color.parseColor("#475569")
                )
            )
        )
    }

    private fun handleToolClick(id: ToolId) {
        hide(notifyCallback = false)
        when (id) {
            ToolId.AZAHAR_SETTINGS -> callbacks.onOpenAzaharSettings()
            ToolId.SHELL_HAPTICS -> callbacks.onOpenShellSettings()
            ToolId.UPSCALING -> callbacks.onOpenUpscaling()
            ToolId.REGION_LANG -> callbacks.onOpenRegionLanguage()
            ToolId.SAVE_STATE -> callbacks.onOpenSaveState()
            ToolId.LOAD_STATE -> callbacks.onOpenLoadState()
            ToolId.DOWNLOAD_SYS -> callbacks.onOpenDownloadSystem()
            ToolId.MORE_DRAWER -> callbacks.onOpenFullDrawer()
        }
    }

    private fun refreshGamesAsync() {
        val cached = GameHelper.cachedGameList
            .filter { !it.isSystemTitle || it.isVisibleSystemTitle }
            .sortedWith(compareBy({ it.isSystemTitle }, { it.title.lowercase() }))
        applyGameTiles(cached)

        scope.launch {
            val fresh = withContext(Dispatchers.IO) {
                try {
                    GameHelper.getGames()
                        .filter { !it.isSystemTitle || it.isVisibleSystemTitle }
                        .sortedWith(compareBy({ it.isSystemTitle }, { it.title.lowercase() }))
                } catch (_: Throwable) {
                    cached
                }
            }
            if (isShowing) {
                applyGameTiles(fresh)
            }
        }
    }

    private fun applyGameTiles(games: List<Game>) {
        loadedGames = games
        if (games.isEmpty()) {
            binding.overlayGamesEmpty.visibility = View.VISIBLE
            binding.overlayGamesRecycler.visibility = View.GONE
            binding.overlaySelectedGameTitle.setText(R.string.fold3ds_picker_title)
        } else {
            binding.overlayGamesEmpty.visibility = View.GONE
            binding.overlayGamesRecycler.visibility = View.VISIBLE
            val tiles = mutableListOf<Fold3DSHomeItem>()
            games.forEach { tiles.add(Fold3DSHomeItem.GameTile(it)) }
            // Pad empty 3DS placeholder slots to fill at least 4 columns (8 slots)
            val target = maxOf(8, ((tiles.size + 1) / 2) * 2)
            for (i in tiles.size until target) {
                tiles.add(Fold3DSHomeItem.EmptySlotTile(i))
            }
            gameAdapter.submitItems(tiles, keepSelectionId = gameAdapter.getSelectedItem()?.stableId)
        }
        updateSelectedGameBar()
    }

    private fun updateSelectedGameBar() {
        val selected = (gameAdapter.getSelectedItem() as? Fold3DSHomeItem.GameTile)?.game
        if (selected == null) {
            binding.overlaySelectedGameTitle.setText(R.string.fold3ds_picker_title)
            binding.overlayBottomLeftBtn.setText(R.string.fold3ds_overlay_short_folder)
            binding.overlayBottomRightBtn.setText(R.string.fold3ds_overlay_back_to_screen)
            return
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        val isInserted = prefs.getString("insertedCartridge", "") == selected.path
        val tag = if (isInserted) " · [${context.getString(R.string.fold3ds_picker_inserted_tag)}]" else ""
        binding.overlaySelectedGameTitle.text = "${selected.title}$tag"

        if (selected.isInsertable) {
            binding.overlayBottomLeftBtn.setText(
                if (isInserted) R.string.fold3ds_picker_btn_eject else R.string.fold3ds_overlay_insert_card
            )
        } else {
            binding.overlayBottomLeftBtn.setText(R.string.fold3ds_overlay_back_to_screen)
        }
        binding.overlayBottomRightBtn.setText(R.string.fold3ds_action_launch)
    }

    private fun launchSelectedGame() {
        val selected = (gameAdapter.getSelectedItem() as? Fold3DSHomeItem.GameTile)?.game
        if (selected == null) {
            hide()
            return
        }
        hide(notifyCallback = false)
        callbacks.onLaunchGame(selected)
    }

    private fun toggleCartridgeForSelectedGame() {
        val selected = (gameAdapter.getSelectedItem() as? Fold3DSHomeItem.GameTile)?.game
        if (selected == null) {
            hide(notifyCallback = false)
            callbacks.onOpenGameFolders()
            return
        }
        if (!selected.isInsertable) {
            hide()
            return
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        val cur = prefs.getString("insertedCartridge", "") ?: ""
        val newPath = if (cur == selected.path) "" else selected.path
        prefs.edit { putString("insertedCartridge", newPath) }
        try {
            NativeLibrary.setInsertedCartridge(newPath)
        } catch (_: Throwable) {
        }
        updateSelectedGameBar()
        if (newPath.isNotEmpty()) {
            Toast.makeText(
                context,
                context.getString(R.string.fold3ds_picker_cartridge_inserted, selected.title),
                Toast.LENGTH_SHORT
            ).show()
            callbacks.onCartridgeInserted(selected)
        } else {
            Toast.makeText(context, R.string.fold3ds_eject_cartridge, Toast.LENGTH_SHORT).show()
        }
    }

    private fun moveToolSelection(delta: Int) {
        if (toolAdapter.moveSelection(delta)) {
            haptics.playUiTick()
        }
    }

    private fun moveGameSelection(delta: Int) {
        if (loadedGames.isEmpty()) return
        val next = (gameAdapter.selectedPosition + delta).coerceIn(0, loadedGames.lastIndex)
        if (gameAdapter.setSelectedIndex(next)) {
            haptics.playUiTick()
            binding.overlayGamesRecycler.smoothScrollToPosition(next)
            updateSelectedGameBar()
        }
    }

    private class ToolGridAdapter(
        private val onClick: (ToolEntry) -> Unit
    ) : RecyclerView.Adapter<ToolGridAdapter.Holder>() {

        private var items: List<ToolEntry> = emptyList()
        private var selectedPos: Int = 0
        var isDarkTheme: Boolean = false

        fun submit(newItems: List<ToolEntry>) {
            items = newItems
            selectedPos = selectedPos.coerceIn(0, (newItems.size - 1).coerceAtLeast(0))
            notifyDataSetChanged()
        }

        fun getSelected(): ToolEntry? = items.getOrNull(selectedPos)

        fun moveSelection(delta: Int): Boolean {
            if (items.isEmpty()) return false
            val next = (selectedPos + delta).coerceIn(0, items.lastIndex)
            if (next == selectedPos) return false
            val old = selectedPos
            selectedPos = next
            notifyItemChanged(old)
            notifyItemChanged(next)
            return true
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val b = ItemFold3dsToolTileBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return Holder(b)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(items[position], position == selectedPos)
        }

        override fun getItemCount(): Int = items.size

        inner class Holder(
            private val b: ItemFold3dsToolTileBinding
        ) : RecyclerView.ViewHolder(b.root) {
            fun bind(entry: ToolEntry, selected: Boolean) {
                val ctx = b.root.context
                val dp = ctx.resources.displayMetrics.density

                b.toolTileRing.setBackgroundResource(
                    if (selected) R.drawable.bg_3ds_cursor_brackets else 0
                )
                b.toolTileCard.background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(entry.bgStart, entry.bgEnd)
                ).apply { cornerRadius = 12f * dp }

                b.imageToolIcon.setImageDrawable(ContextCompat.getDrawable(ctx, entry.iconRes))
                b.imageToolIcon.setColorFilter(Color.WHITE)

                b.textToolLabel.setText(entry.labelRes)
                b.textToolLabel.setTextColor(
                    if (isDarkTheme) Color.parseColor("#E6F2FF") else Color.parseColor("#18324C")
                )

                b.root.alpha = if (entry.enabled) 1.0f else 0.40f
                b.root.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        val old = selectedPos
                        selectedPos = pos
                        notifyItemChanged(old)
                        notifyItemChanged(pos)
                        onClick(items[pos])
                    }
                }
            }
        }
    }
}
