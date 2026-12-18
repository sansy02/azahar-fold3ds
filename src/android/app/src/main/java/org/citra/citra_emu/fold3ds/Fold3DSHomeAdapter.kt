// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.view.animation.AccelerateDecelerateInterpolator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.nio.IntBuffer
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.ItemFold3dsTileBinding
import org.citra.citra_emu.model.Game

/**
 * Horizontal Nintendo 3DS HOME-style icon grid adapter supporting 1~6 row zoom,
 * SMDH bitmap caching, 3DS Folders with 1st-character covers & badges, decorative Badges,
 * bouncing 3DS Gift-Wrap boxes, move-mode lift feedback, and 4-corner cyan selection brackets.
 */
class Fold3DSHomeAdapter(
    private val onTileClick: (position: Int, item: Fold3DSHomeItem, itemView: View) -> Unit,
    private val onTileLongClick: (position: Int, item: Fold3DSHomeItem) -> Unit
) : RecyclerView.Adapter<Fold3DSHomeAdapter.TileViewHolder>() {

    private var items: List<Fold3DSHomeItem> = emptyList()
    var selectedPosition: Int = 0
        private set

    /** Non-null while carrying an icon to another slot or into a folder. */
    var movingStableId: String? = null
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    var tileSizePx: Int = 180
        set(value) {
            val clamped = value.coerceAtLeast(48)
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

    override fun onViewRecycled(holder: TileViewHolder) {
        holder.stopAnimations()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = items.size

    inner class TileViewHolder(
        private val binding: ItemFold3dsTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var giftHopAnimator: ObjectAnimator? = null
        private var cursorPulseAnimator: ObjectAnimator? = null
        private var moveWiggleAnimator: ObjectAnimator? = null

        fun stopAnimations() {
            giftHopAnimator?.cancel()
            giftHopAnimator = null
            cursorPulseAnimator?.cancel()
            cursorPulseAnimator = null
            moveWiggleAnimator?.cancel()
            moveWiggleAnimator = null
            binding.tileCard.translationY = 0f
            binding.tileCard.rotation = 0f
            binding.tileSelectionRing.scaleX = 1f
            binding.tileSelectionRing.scaleY = 1f
            binding.tileSelectionRing.alpha = 1f
        }

        fun bind(item: Fold3DSHomeItem, isSelected: Boolean) {
            stopAnimations()
            val ctx = binding.root.context
            val dp = ctx.resources.displayMetrics.density
            val isDense = tileSizePx < (44f * dp)

            val lp = binding.tileRoot.layoutParams
            if (lp.width != tileSizePx || lp.height != tileSizePx) {
                lp.width = tileSizePx
                lp.height = tileSizePx
                binding.tileRoot.layoutParams = lp
            }
            val outerPad = if (isDense) (1.5f * dp).toInt() else (3f * dp).toInt()
            binding.tileRoot.setPadding(outerPad, outerPad, outerPad, outerPad)

            val isMoving = movingStableId != null && movingStableId == item.stableId
            if (isSelected || isMoving) {
                binding.tileSelectionRing.setBackgroundResource(R.drawable.bg_3ds_cursor_brackets)
                // Iconic Nintendo 3DS gentle breathing cyan 4-corner cursor!
                val sx = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.985f, 1.032f)
                val sy = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.985f, 1.032f)
                val al = PropertyValuesHolder.ofFloat(View.ALPHA, 0.78f, 1.0f)
                cursorPulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
                    binding.tileSelectionRing,
                    sx,
                    sy,
                    al
                ).apply {
                    duration = 780L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    interpolator = AccelerateDecelerateInterpolator()
                    start()
                }
                if (item !is Fold3DSHomeItem.EmptySlotTile) {
                    val scale = if (isMoving) 1.10f else 1.05f
                    binding.tileCard.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
                }
                if (isMoving) {
                    // Authentic Nintendo 3DS lifted-icon playful hover wiggle while moving!
                    moveWiggleAnimator = ObjectAnimator.ofFloat(
                        binding.tileCard,
                        View.ROTATION,
                        -2.6f,
                        2.6f
                    ).apply {
                        duration = 260L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                }
            } else {
                binding.tileSelectionRing.background = null
                binding.tileCard.animate().scaleX(1.0f).scaleY(1.0f).setDuration(110).start()
            }
            binding.tileCard.alpha = if (isMoving) 0.80f else 1.0f

            bindTileVisuals(
                context = ctx,
                item = item,
                iconView = binding.imageTileIcon,
                cardContainer = binding.tileCard,
                badgeView = if (isDense) null else binding.textTileBadge,
                centerGlyphView = binding.textTileCenterGlyph,
                folderBadgeView = if (isDense) null else binding.textTileFolderBadge,
                tileSizePx = tileSizePx
            )
            if (isDense) {
                binding.textTileBadge.visibility = View.GONE
                binding.textTileFolderBadge.visibility = View.GONE
            }

            binding.textTilePin.visibility =
                if (!isDense && item is Fold3DSHomeItem.GameTile && item.isPinned && !item.isGiftWrapped) {
                    View.VISIBLE
                } else {
                    View.GONE
                }

            // Iconic Nintendo 3DS gentle bobbing bounce on wrapped gift boxes!
            if (item is Fold3DSHomeItem.GameTile && item.isGiftWrapped) {
                giftHopAnimator = ObjectAnimator.ofFloat(
                    binding.tileCard,
                    View.TRANSLATION_Y,
                    0f,
                    -3.5f * dp,
                    0f
                ).apply {
                    duration = 1200L
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    Fold3DSAnimationUtils.popView(binding.tileCard, startScale = 0.90f, durationMs = 170L)
                    onTileClick(pos, items[pos], binding.tileCard)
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
        private val iconCache = LruCache<String, Bitmap>(160)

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
            badgeView: TextView?,
            centerGlyphView: TextView? = null,
            folderBadgeView: TextView? = null,
            tileSizePx: Int = 160
        ) {
            val dp = context.resources.displayMetrics.density
            val cornerR = (tileSizePx * 0.16f).coerceIn(6f * dp, 15f * dp)

            centerGlyphView?.visibility = View.GONE
            folderBadgeView?.visibility = View.GONE

            when (item) {
                is Fold3DSHomeItem.GameTile -> {
                    if (item.isGiftWrapped) {
                        // Authentic Nintendo 3DS cream-pink Gift Box!
                        iconView.setImageDrawable(null)
                        iconView.setPadding(0, 0, 0, 0)
                        cardContainer.background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(Color.parseColor("#FFF7FB"), Color.parseColor("#FCE1EE"))
                        ).apply {
                            cornerRadius = cornerR
                            setStroke((2f * dp).toInt(), Color.parseColor("#F43F5E"))
                        }
                        cardContainer.elevation = 3f * dp
                        centerGlyphView?.let { gv ->
                            gv.visibility = View.VISIBLE
                            gv.text = "🎁"
                            gv.setTextSize(
                                TypedValue.COMPLEX_UNIT_PX,
                                (tileSizePx * 0.44f).coerceIn(14f * dp, 44f * dp)
                            )
                        }
                        badgeView?.let { b ->
                            b.visibility = View.VISIBLE
                            b.text = "NEW"
                        }
                    } else {
                        iconView.setPadding(0, 0, 0, 0)
                        iconView.imageTintList = null
                        iconView.scaleType = ImageView.ScaleType.CENTER_CROP
                        cardContainer.setBackgroundResource(R.drawable.bg_fold3ds_tile_frame)
                        cardContainer.elevation = 2f * dp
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
                }

                is Fold3DSHomeItem.FolderTile -> {
                    iconView.setImageDrawable(null)
                    iconView.setPadding(0, 0, 0, 0)
                    cardContainer.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.parseColor("#FFFDF7"), Color.parseColor("#DCE7F3"))
                    ).apply {
                        cornerRadius = cornerR
                        setStroke((1.8f * dp).toInt(), Color.parseColor("#7CA2C8"))
                    }
                    cardContainer.elevation = 2.5f * dp
                    centerGlyphView?.let { gv ->
                        gv.visibility = View.VISIBLE
                        gv.text = item.folder.coverChar()
                        gv.setTextColor(Color.parseColor("#1D3E5E"))
                        gv.setTextSize(
                            TypedValue.COMPLEX_UNIT_PX,
                            (tileSizePx * 0.42f).coerceIn(13f * dp, 42f * dp)
                        )
                    }
                    val attachedBadge = Fold3DSBadges.byId(item.folder.badgeId)
                    folderBadgeView?.let { fb ->
                        if (attachedBadge != null) {
                            fb.visibility = View.VISIBLE
                            fb.text = attachedBadge.symbol
                            fb.setTextColor(attachedBadge.bgEnd)
                        }
                    }
                    badgeView?.let { b ->
                        b.visibility = View.VISIBLE
                        b.text = "${item.itemCount}"
                    }
                }

                is Fold3DSHomeItem.BadgeTile -> {
                    iconView.setImageDrawable(null)
                    iconView.setPadding(0, 0, 0, 0)
                    cardContainer.background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(item.badge.bgStart, item.badge.bgEnd)
                    ).apply {
                        cornerRadius = cornerR * 1.35f
                        setStroke((1.5f * dp).toInt(), Color.argb(170, 255, 255, 255))
                    }
                    cardContainer.elevation = 2.5f * dp
                    centerGlyphView?.let { gv ->
                        gv.visibility = View.VISIBLE
                        gv.text = item.badge.symbol
                        gv.setTextColor(Color.WHITE)
                        gv.setTextSize(
                            TypedValue.COMPLEX_UNIT_PX,
                            (tileSizePx * 0.46f).coerceIn(14f * dp, 46f * dp)
                        )
                    }
                    badgeView?.visibility = View.GONE
                }

                is Fold3DSHomeItem.AppletTile -> {
                    val pad = (tileSizePx * 0.18f).toInt().coerceIn((4f * dp).toInt(), (16f * dp).toInt())
                    iconView.setPadding(pad, pad, pad, pad)
                    iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                    iconView.setImageDrawable(ContextCompat.getDrawable(context, item.kind.iconRes))
                    iconView.setColorFilter(Color.WHITE)
                    cardContainer.background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(item.kind.bgStartColor, item.kind.bgEndColor)
                    ).apply {
                        cornerRadius = cornerR
                    }
                    cardContainer.elevation = 2f * dp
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
