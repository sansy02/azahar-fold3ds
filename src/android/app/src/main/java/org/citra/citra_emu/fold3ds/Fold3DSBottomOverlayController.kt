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
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.ItemFold3dsToolTileBinding
import org.citra.citra_emu.databinding.LayoutFold3dsBottomOverlayBinding
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.GraphicsAPI
import org.citra.citra_emu.features.settings.model.IntSetting

/**
 * Slim, authentic Nintendo 3DS In-Game HOME Pause Menu rendered strictly inside
 * [Fold3DSGeometry.bottomScreenRect] while keeping the live game Top Screen visible above the hinge.
 */
class Fold3DSBottomOverlayController(
    private val context: Context,
    private val binding: LayoutFold3dsBottomOverlayBinding,
    private val haptics: Fold3DSHaptics,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onOverlayVisibilityChanged(visible: Boolean)
        fun onResolutionChanged(newScale: Int)
        fun onOpenSaveState()
        fun onOpenLoadState()
        fun onOpenShellSettings()
        fun onOpenUpscaling()
        fun onOpenAzaharSettings()
        fun onOpenFullDrawer()
        fun onCloseGameToHome()
        fun onOpenGameNotes()
        fun onOpenFriends()
        fun onOpenNotifications()
        fun onOpenBrowser()
        fun onOpenActivityLog()
    }

    private data class ToolEntry(
        val id: ToolId,
        @StringRes val labelRes: Int,
        @DrawableRes val iconRes: Int,
        val bgStart: Int,
        val bgEnd: Int,
        val enabled: Boolean = true
    )

    private enum class ToolId {
        SAVE_STATE,
        LOAD_STATE,
        SHELL_HAPTICS,
        UPSCALING,
        AZAHAR_SETTINGS,
        MORE_DRAWER
    }

    var isShowing: Boolean = false
        private set

    private var currentResolutionScale: Int = 4

    private val toolAdapter = ToolGridAdapter { entry ->
        if (!entry.enabled) return@ToolGridAdapter
        haptics.playUiConfirm()
        Fold3DSSoundEffects.playConfirmLaunch(context)
        handleToolClick(entry.id)
    }

    init {
        binding.overlayToolsRecycler.layoutManager = GridLayoutManager(context, 3)
        binding.overlayToolsRecycler.adapter = toolAdapter
        binding.overlayToolsRecycler.itemAnimator = null

        binding.overlayBtnClose.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playHomeClose(context)
            hide()
        }
        binding.overlayResMinus.setOnClickListener { stepResolution(-1) }
        binding.overlayResPlus.setOnClickListener { stepResolution(1) }

        binding.overlayBottomLeftBtn.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playHomeClose(context)
            hide()
        }
        binding.overlayBottomRightBtn.setOnClickListener {
            haptics.playUiConfirm()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            hide(notifyCallback = false)
            callbacks.onCloseGameToHome()
        }

        // Authentic 3DS in-game multitasking top 5 applets (keeps game safely paused!)
        binding.overlayAppletNotes.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenGameNotes()
        }
        binding.overlayAppletFriends.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenFriends()
        }
        binding.overlayAppletNotices.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenNotifications()
        }
        binding.overlayAppletBrowser.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenBrowser()
        }
        binding.overlayAppletActivity.setOnClickListener {
            haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(context)
            callbacks.onOpenActivityLog()
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.overlayAppletNotes,
            binding.overlayAppletFriends,
            binding.overlayAppletNotices,
            binding.overlayAppletBrowser,
            binding.overlayAppletActivity,
            binding.overlayResMinus,
            binding.overlayResPlus,
            binding.overlayBtnClose,
            binding.overlayBottomLeftBtn,
            binding.overlayBottomRightBtn
        )

        applySkin()
    }

    fun syncToGeometry(g: Fold3DSGeometry) {
        val w = g.bottomScreenRect.width().roundToInt().coerceAtLeast(1)
        val h = g.bottomScreenRect.height().roundToInt().coerceAtLeast(1)

        val root = binding.root
        val lp = (root.layoutParams as? CoordinatorLayout.LayoutParams)
            ?: CoordinatorLayout.LayoutParams(w, h)
        lp.width = w
        lp.height = h
        lp.leftMargin = g.bottomScreenRect.left.roundToInt()
        lp.topMargin = g.bottomScreenRect.top.roundToInt()
        root.layoutParams = lp
    }

    fun applySkin() {
        val skin = Fold3DSPreferences.getSkin(context)
        val homeTheme = Fold3DSPreferences.getHomeTheme(context)
        val isDark = homeTheme.resolveDark(skin)
        binding.overlayBackdropView.homeTheme = homeTheme
        binding.overlayBackdropView.isDarkTheme = isDark
        toolAdapter.isDarkTheme = isDark
        toolAdapter.notifyDataSetChanged()
        binding.overlayGameTitle.setTextColor(
            if (isDark) Color.parseColor("#E6F2FF") else Color.parseColor("#18324C")
        )
        binding.overlayResValue.setTextColor(
            if (isDark) Color.parseColor("#6CE0FF") else Color.parseColor("#006A99")
        )
    }

    fun show(gameTitle: String) {
        binding.overlayGameTitle.text = gameTitle
        currentResolutionScale =
            (CitraSettings.activeSettings.get(IntSetting.RESOLUTION_FACTOR) / 4).coerceIn(1, 6)
        binding.overlayResValue.text = "${currentResolutionScale}×"

        applySkin()
        refreshTools()
        refreshUnreadNoticeDot()

        if (!isShowing) {
            isShowing = true
            Fold3DSSoundEffects.playHomeOpen(context)
            val root = binding.root
            root.alpha = 0f
            root.scaleX = 0.94f
            root.scaleY = 0.94f
            root.translationY = 16f
            root.visibility = View.VISIBLE
            root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(190L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.1f))
                .start()
            callbacks.onOverlayVisibilityChanged(true)
        }
    }

    fun hide(notifyCallback: Boolean = true) {
        if (!isShowing) return
        isShowing = false
        val root = binding.root
        root.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction {
                if (!isShowing) {
                    root.visibility = View.GONE
                }
            }
            .start()
        if (notifyCallback) {
            callbacks.onOverlayVisibilityChanged(false)
        }
    }

    /** Handles physical 3DS shell button navigation while the in-game pause menu is open. */
    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!isShowing || !pressed) return isShowing
        when (buttonType) {
            NativeLibrary.ButtonType.BUTTON_B -> {
                haptics.playUiTick()
                Fold3DSSoundEffects.playHomeClose(context)
                hide()
            }
            NativeLibrary.ButtonType.DPAD_LEFT -> moveToolSelection(-1)
            NativeLibrary.ButtonType.DPAD_RIGHT -> moveToolSelection(1)
            NativeLibrary.ButtonType.DPAD_UP -> moveToolSelection(-3)
            NativeLibrary.ButtonType.DPAD_DOWN -> moveToolSelection(3)
            NativeLibrary.ButtonType.BUTTON_A -> {
                toolAdapter.getSelected()?.let {
                    if (it.enabled) {
                        haptics.playUiConfirm()
                        Fold3DSSoundEffects.playConfirmLaunch(context)
                        handleToolClick(it.id)
                    }
                }
            }
        }
        return true
    }

    private fun stepResolution(delta: Int) {
        val next = (currentResolutionScale + delta).coerceIn(1, 6)
        if (next == currentResolutionScale) return
        currentResolutionScale = next
        binding.overlayResValue.text = "${next}×"
        haptics.playUiTick()
        Fold3DSSoundEffects.playCursorMove(context)
        callbacks.onResolutionChanged(next)
    }

    fun refreshUnreadNoticeDot() {
        val unread = Fold3DSNotificationsStore.getUnreadCount(context)
        binding.overlayNoticeUnreadDot.visibility = if (unread > 0) View.VISIBLE else View.GONE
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
                    ToolId.AZAHAR_SETTINGS,
                    R.string.fold3ds_tool_rf,
                    R.drawable.ic_settings,
                    Color.parseColor("#3B82F6"),
                    Color.parseColor("#1D4ED8")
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
            ToolId.SAVE_STATE -> callbacks.onOpenSaveState()
            ToolId.LOAD_STATE -> callbacks.onOpenLoadState()
            ToolId.SHELL_HAPTICS -> callbacks.onOpenShellSettings()
            ToolId.UPSCALING -> callbacks.onOpenUpscaling()
            ToolId.AZAHAR_SETTINGS -> callbacks.onOpenAzaharSettings()
            ToolId.MORE_DRAWER -> callbacks.onOpenFullDrawer()
        }
    }

    private fun moveToolSelection(delta: Int) {
        if (toolAdapter.moveSelection(delta)) {
            haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(context)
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
                ).apply { cornerRadius = 13f * dp }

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
