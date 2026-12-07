// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.nio.IntBuffer
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.ItemFold3dsTileBinding
import org.citra.citra_emu.model.Game

/**
 * Horizontal Nintendo 3DS HOME-style icon grid adapter with fast SMDH bitmap caching
 * and animated aqua-cyan cursor selection highlight.
 */
class Fold3DSHomeAdapter(
    private val onTileClick: (position: Int, item: Fold3DSHomeItem) -> Unit,
    private val onTileLongClick: (position: Int, item: Fold3DSHomeItem) -> Unit
) : RecyclerView.Adapter<Fold3DSHomeAdapter.TileViewHolder>() {

    private var items: List<Fold3DSHomeItem> = emptyList()
    var selectedPosition: Int = 0
        private set

    var tileSizePx: Int = 180
        set(value) {
            val clamped = value.coerceAtLeast(80)
            if (field != clamped) {
                field = clamped
                notifyDataSetChanged()
            }
        }

    fun submitItems(newItems: List<Fold3DSHomeItem>, keepSelectionId: String? = null) {
        items = newItems
        selectedPosition = if (newItems.isEmpty()) {
            0
        } else if (keepSelectionId != null) {
            val found = newItems.indexOfFirst { it.stableId == keepSelectionId }
            if (found >= 0) found else selectedPosition.coerceIn(0, newItems.lastIndex)
        } else {
            selectedPosition.coerceIn(0, newItems.lastIndex)
        }
        notifyDataSetChanged()
    }

    fun getSelectedItem(): Fold3DSHomeItem? = items.getOrNull(selectedPosition)

    fun getItemAt(position: Int): Fold3DSHomeItem? = items.getOrNull(position)

    fun setSelectedIndex(newIndex: Int): Boolean {
        if (items.isEmpty()) return false
        val clamped = newIndex.coerceIn(0, items.lastIndex)
        if (clamped == selectedPosition) return false
        val old = selectedPosition
        selectedPosition = clamped
        notifyItemChanged(old)
        notifyItemChanged(clamped)
        return true
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileViewHolder {
        val binding = ItemFold3dsTileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TileViewHolder, position: Int) {
        holder.bind(items[position], position == selectedPosition)
    }

    override fun getItemCount(): Int = items.size

    inner class TileViewHolder(
        private val binding: ItemFold3dsTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: Fold3DSHomeItem, isSelected: Boolean) {
            val lp = binding.tileRoot.layoutParams
            if (lp.width != tileSizePx || lp.height != tileSizePx) {
                lp.width = tileSizePx
                lp.height = tileSizePx
                binding.tileRoot.layoutParams = lp
            }

            if (isSelected) {
                binding.tileSelectionRing.setBackgroundResource(R.drawable.bg_3ds_cursor_brackets)
                if (item !is Fold3DSHomeItem.EmptySlotTile) {
                    binding.tileCard.animate().scaleX(1.05f).scaleY(1.05f).setDuration(110).start()
                }
            } else {
                binding.tileSelectionRing.background = null
                binding.tileCard.animate().scaleX(1.0f).scaleY(1.0f).setDuration(110).start()
            }

            val ctx = binding.root.context
            bindTileVisuals(ctx, item, binding.imageTileIcon, binding.tileCard, binding.textTileBadge)

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onTileClick(pos, items[pos])
                }
            }
            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onTileLongClick(pos, items[pos])
                }
                true
            }
        }
    }

    companion object {
        private val iconCache = LruCache<String, Bitmap>(128)

        fun decodeGameIcon(game: Game): Bitmap? {
            val cached = iconCache.get(game.path)
            if (cached != null) return cached
            val vector = game.icon ?: return null
            if (vector.size < 1152) return null
            return try {
                val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.RGB_565)
                bitmap.copyPixelsFromBuffer(IntBuffer.wrap(vector))
                iconCache.put(game.path, bitmap)
                bitmap
            } catch (_: Throwable) {
                null
            }
        }

        fun bindTileVisuals(
            context: Context,
            item: Fold3DSHomeItem,
            iconView: ImageView,
            cardContainer: View,
            badgeView: android.widget.TextView?
        ) {
            val dp = context.resources.displayMetrics.density
            when (item) {
                is Fold3DSHomeItem.GameTile -> {
                    iconView.setPadding(0, 0, 0, 0)
                    iconView.imageTintList = null
                    iconView.scaleType = ImageView.ScaleType.CENTER_CROP
                    cardContainer.setBackgroundResource(R.drawable.bg_fold3ds_tile_frame)
                    val bmp = decodeGameIcon(item.game)
                    if (bmp != null) {
                        iconView.setImageBitmap(bmp)
                    } else {
                        iconView.setImageResource(R.drawable.no_icon)
                    }
                    badgeView?.let { badge ->
                        if (item.game.isSystemTitle) {
                            badge.visibility = View.VISIBLE
                            badge.text = "SYS"
                        } else if (item.game.fileType.isNotEmpty() && item.game.fileType != "unknown") {
                            badge.visibility = View.VISIBLE
                            badge.text = item.game.fileType.uppercase().take(4)
                        } else {
                            badge.visibility = View.GONE
                        }
                    }
                }

                is Fold3DSHomeItem.RealHomeMenuTile -> {
                    val pad = (12f * dp).toInt()
                    iconView.setPadding(pad, pad, pad, pad)
                    iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                    iconView.setImageResource(R.drawable.ic_home)
                    iconView.setColorFilter(Color.WHITE)
                    val bg = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        if (item.homeMenuPath != null) {
                            intArrayOf(Color.parseColor("#00B8FF"), Color.parseColor("#0066CC"))
                        } else {
                            intArrayOf(Color.parseColor("#64748B"), Color.parseColor("#334155"))
                        }
                    ).apply {
                        cornerRadius = 14f * dp
                    }
                    cardContainer.background = bg
                    badgeView?.let { badge ->
                        badge.visibility = View.VISIBLE
                        badge.text = if (item.homeMenuPath != null) "HOME" else "GET"
                    }
                }

                is Fold3DSHomeItem.AppletTile -> {
                    val pad = (13f * dp).toInt()
                    iconView.setPadding(pad, pad, pad, pad)
                    iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                    iconView.setImageDrawable(ContextCompat.getDrawable(context, item.kind.iconRes))
                    iconView.setColorFilter(Color.WHITE)
                    val bg = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(item.kind.bgStartColor, item.kind.bgEndColor)
                    ).apply {
                        cornerRadius = 14f * dp
                    }
                    cardContainer.background = bg
                    badgeView?.let { badge ->
                        badge.visibility = View.VISIBLE
                        badge.text = item.kind.badgeText
                    }
                }

                is Fold3DSHomeItem.EmptySlotTile -> {
                    iconView.setImageDrawable(null)
                    iconView.setPadding(0, 0, 0, 0)
                    cardContainer.setBackgroundResource(R.drawable.bg_3ds_empty_slot)
                    cardContainer.elevation = 0f
                    badgeView?.visibility = View.GONE
                }
            }
        }
    }
}
