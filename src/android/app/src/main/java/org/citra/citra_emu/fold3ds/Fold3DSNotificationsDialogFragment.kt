// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsNotificationsBinding

/**
 * Authentic Nintendo 3DS Notifications Center (通知中心) with SpotPass-style unread cyan dots,
 * category tabs, full letter inspection, and one-tap mark-all-read.
 */
class Fold3DSNotificationsDialogFragment : DialogFragment() {

    private var _binding: DialogFold3dsNotificationsBinding? = null
    private val binding get() = _binding!!

    private var activeFilter: Fold3DSNotificationsStore.Category? = null
    private val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())

    var onUnreadChangedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsNotificationsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { win ->
            val maxW = (resources.displayMetrics.widthPixels * 0.94f).toInt()
            win.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
            win.setBackgroundDrawableResource(android.R.color.transparent)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        Fold3DSSoundEffects.ensureInitialized(ctx)

        binding.root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#ECFDF5"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#10B981"))
        }

        binding.btnNoticesClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.btnNoticesReadAll.setOnClickListener {
            Fold3DSSoundEffects.playPinToggle(ctx)
            Fold3DSNotificationsStore.markAllRead(ctx)
            refreshList()
            onUnreadChangedCallback?.invoke()
        }

        binding.tabNoticeAll.setOnClickListener { selectFilter(null) }
        binding.tabNoticeSys.setOnClickListener { selectFilter(Fold3DSNotificationsStore.Category.SYSTEM) }
        binding.tabNoticeSteps.setOnClickListener { selectFilter(Fold3DSNotificationsStore.Category.PEDOMETER) }
        binding.tabNoticeSoft.setOnClickListener { selectFilter(Fold3DSNotificationsStore.Category.SOFTWARE) }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnNoticesReadAll,
            binding.btnNoticesClose,
            binding.tabNoticeAll,
            binding.tabNoticeSys,
            binding.tabNoticeSteps,
            binding.tabNoticeSoft
        )

        refreshTabsUi()
        refreshList()
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun selectFilter(cat: Fold3DSNotificationsStore.Category?) {
        Fold3DSSoundEffects.playCursorMove(requireContext())
        activeFilter = cat
        refreshTabsUi()
        refreshList()
        Fold3DSAnimationUtils.animatePanelReveal(binding.noticesListContainer, slideDir = 1)
    }

    private fun refreshTabsUi() {
        binding.tabNoticeAll.alpha = if (activeFilter == null) 1.0f else 0.55f
        binding.tabNoticeSys.alpha =
            if (activeFilter == Fold3DSNotificationsStore.Category.SYSTEM) 1.0f else 0.55f
        binding.tabNoticeSteps.alpha =
            if (activeFilter == Fold3DSNotificationsStore.Category.PEDOMETER) 1.0f else 0.55f
        binding.tabNoticeSoft.alpha =
            if (activeFilter == Fold3DSNotificationsStore.Category.SOFTWARE) 1.0f else 0.55f
    }

    private fun refreshList() {
        val ctx = context ?: return
        val container = binding.noticesListContainer
        container.removeAllViews()
        val dp = resources.displayMetrics.density

        val all = Fold3DSNotificationsStore.getAll(ctx)
        val filtered = if (activeFilter == null) all else all.filter { it.category == activeFilter }

        val unread = all.count { !it.read }
        binding.textNoticesTitle.text = if (unread > 0) {
            getString(R.string.fold3ds_notices_title_unread, unread)
        } else {
            getString(R.string.fold3ds_notices_title)
        }

        if (filtered.isEmpty()) {
            val empty = TextView(ctx).apply {
                setText(R.string.fold3ds_notices_empty)
                setTextColor(Color.parseColor("#64748B"))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding((14 * dp).toInt(), (42 * dp).toInt(), (14 * dp).toInt(), (32 * dp).toInt())
            }
            container.addView(empty)
            return
        }

        for (notice in filtered) {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (9 * dp).toInt(), (10 * dp).toInt(), (9 * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(if (notice.read) Color.parseColor("#F8FAFC") else Color.WHITE)
                    cornerRadius = 12f * dp
                    setStroke(
                        (1.4f * dp).toInt(),
                        Color.parseColor(if (notice.read) "#D1FAE5" else "#10B981")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
                setOnClickListener { openNoticeDetail(notice) }
            }

            val iconTv = TextView(ctx).apply {
                text = notice.iconEmoji
                textSize = 20f
                setPadding(0, 0, (9 * dp).toInt(), 0)
            }

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            if (!notice.read) {
                val dot = TextView(ctx).apply {
                    text = "● "
                    setTextColor(Color.parseColor("#06B6D4"))
                    textSize = 10f
                }
                titleRow.addView(dot)
            }
            val titleTv = TextView(ctx).apply {
                text = notice.title
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 13f
                setTypeface(typeface, if (notice.read) Typeface.NORMAL else Typeface.BOLD)
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val timeTv = TextView(ctx).apply {
                text = dateFmt.format(Date(notice.timestampMs))
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 10f
                setPadding((6 * dp).toInt(), 0, 0, 0)
            }
            titleRow.addView(titleTv)
            titleRow.addView(timeTv)

            val previewTv = TextView(ctx).apply {
                text = notice.body.replace("\n", " ")
                setTextColor(Color.parseColor("#475569"))
                textSize = 11.5f
                maxLines = 2
                setPadding(0, (2 * dp).toInt(), 0, 0)
            }

            col.addView(titleRow)
            col.addView(previewTv)
            card.addView(iconTv)
            card.addView(col)
            container.addView(card)
        }
    }

    private fun openNoticeDetail(notice: Fold3DSNotificationsStore.Notice) {
        val ctx = requireContext()
        Fold3DSSoundEffects.playConfirmLaunch(ctx)
        if (!notice.read) {
            Fold3DSNotificationsStore.markRead(ctx, notice.id)
            refreshList()
            onUnreadChangedCallback?.invoke()
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("${notice.iconEmoji} ${notice.title}")
            .setMessage("${dateFmt.format(Date(notice.timestampMs))}\n\n${notice.body}")
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.fold3ds_notices_delete_one) { _, _ ->
                Fold3DSNotificationsStore.delete(ctx, notice.id)
                Fold3DSSoundEffects.playBackCancel(ctx)
                refreshList()
                onUnreadChangedCallback?.invoke()
            }
            .show()
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onUnreadChangedCallback?.invoke()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSNotificationsDialog"
    }
}
