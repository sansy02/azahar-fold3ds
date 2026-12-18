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
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsActivityLogBinding
import org.citra.citra_emu.utils.GameHelper

/**
 * Authentic Nintendo 3DS Activity Log (回忆记录簿):
 * - Daily Records: Animated 7-day / 30-day bar charts of Hardware Steps & Software Playtime
 * - Software Library: Per-title ranking by total playtime, launch count, or recency + star ratings
 */
class Fold3DSActivityLogDialogFragment : DialogFragment() {

    private var _binding: DialogFold3dsActivityLogBinding? = null
    private val binding get() = _binding!!

    private var activeTab: Int = TAB_DAILY
    private var showStepsMetric: Boolean = true
    private var chartDays: Int = 7
    private var librarySort: Int = SORT_TIME

    private val numFmt = NumberFormat.getIntegerInstance()
    private val dateFmt = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())

    var onClosedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsActivityLogBinding.inflate(inflater, container, false)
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
            setColor(Color.parseColor("#EEF2FF"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#6366F1"))
        }

        // Pull in any native playtimes recorded by Citra's PlayTimeManager
        val cached = GameHelper.cachedGameList
        if (cached.isNotEmpty()) {
            Fold3DSActivityLogStore.syncNativePlayTimes(
                ctx,
                cached.map { Triple(it.titleId, it.title, it.path) }
            )
        }
        // Ensure today's pedometer steps are also mirrored
        Fold3DSActivityLogStore.recordDailySteps(ctx, Fold3DSPedometer.getTodaySteps(ctx), 0)

        binding.btnActivityClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.tabActivityDaily.setOnClickListener { switchTab(TAB_DAILY) }
        binding.tabActivityLibrary.setOnClickListener { switchTab(TAB_LIBRARY) }

        binding.btnMetricSteps.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            showStepsMetric = true
            refreshDailyChart()
        }
        binding.btnMetricPlay.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            showStepsMetric = false
            refreshDailyChart()
        }
        binding.btnRange7d.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            chartDays = 7
            refreshDailyChart()
        }
        binding.btnRange30d.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            chartDays = 30
            refreshDailyChart()
        }

        binding.btnSortPlaytime.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            librarySort = SORT_TIME
            refreshSoftwareLibrary()
        }
        binding.btnSortLaunches.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            librarySort = SORT_TIMES
            refreshSoftwareLibrary()
        }
        binding.btnSortRecent.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            librarySort = SORT_RECENT
            refreshSoftwareLibrary()
        }

        binding.viewActivityChart.onBarSelected = { bar ->
            binding.textChartSelectedDetail.text = "${bar.fullLabel}  ·  ${bar.formattedValue}"
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnActivityClose,
            binding.tabActivityDaily,
            binding.tabActivityLibrary,
            binding.btnMetricSteps,
            binding.btnMetricPlay,
            binding.btnRange7d,
            binding.btnRange30d,
            binding.btnSortPlaytime,
            binding.btnSortLaunches,
            binding.btnSortRecent
        )

        refreshSummaryHeader()
        switchTab(TAB_DAILY, animate = false)
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun refreshSummaryHeader() {
        val ctx = context ?: return
        val totalSteps = Fold3DSActivityLogStore.getTotalSteps(ctx)
        val totalSec = Fold3DSActivityLogStore.getTotalPlaySeconds(ctx)
        val softwareCount = Fold3DSActivityLogStore.getAllSoftwareRecords(ctx).size

        binding.textStatSteps.text = numFmt.format(totalSteps)
        binding.textStatPlaytime.text = formatDurationShort(totalSec)
        binding.textStatTitles.text = softwareCount.toString()
    }

    private fun switchTab(tab: Int, animate: Boolean = true) {
        val prevTab = activeTab
        activeTab = tab
        val isDaily = tab == TAB_DAILY
        binding.panelActivityDaily.visibility = if (isDaily) View.VISIBLE else View.GONE
        binding.panelActivityLibrary.visibility = if (isDaily) View.GONE else View.VISIBLE
        if (animate && prevTab != tab) {
            Fold3DSAnimationUtils.animatePanelReveal(
                if (isDaily) binding.panelActivityDaily else binding.panelActivityLibrary,
                slideDir = if (tab > prevTab) 1 else -1
            )
        }

        binding.tabActivityDaily.setBackgroundResource(
            if (isDaily) R.drawable.bg_3ds_bottom_bar_btn_primary else R.drawable.bg_3ds_bottom_bar_btn_secondary
        )
        binding.tabActivityDaily.setTextColor(if (isDaily) Color.WHITE else Color.parseColor("#1E3A5F"))

        binding.tabActivityLibrary.setBackgroundResource(
            if (!isDaily) R.drawable.bg_3ds_bottom_bar_btn_primary else R.drawable.bg_3ds_bottom_bar_btn_secondary
        )
        binding.tabActivityLibrary.setTextColor(if (!isDaily) Color.WHITE else Color.parseColor("#1E3A5F"))

        if (isDaily) {
            refreshDailyChart()
        } else {
            refreshSoftwareLibrary()
        }
    }

    private fun refreshDailyChart() {
        val ctx = context ?: return
        binding.btnMetricSteps.alpha = if (showStepsMetric) 1.0f else 0.55f
        binding.btnMetricPlay.alpha = if (!showStepsMetric) 1.0f else 0.55f
        binding.btnRange7d.alpha = if (chartDays == 7) 1.0f else 0.55f
        binding.btnRange30d.alpha = if (chartDays == 30) 1.0f else 0.55f

        val days = Fold3DSActivityLogStore.getRecentDays(ctx, chartDays)
        val bars = days.map { d ->
            val shortDate = if (d.dateKey.length >= 10) d.dateKey.substring(5) else d.dateKey
            if (showStepsMetric) {
                Fold3DSBarChartView.BarItem(
                    shortLabel = shortDate,
                    fullLabel = d.dateKey,
                    value = d.steps.toFloat(),
                    formattedValue = getString(R.string.fold3ds_activity_steps_fmt, numFmt.format(d.steps))
                )
            } else {
                val mins = d.playSeconds / 60f
                Fold3DSBarChartView.BarItem(
                    shortLabel = shortDate,
                    fullLabel = d.dateKey,
                    value = mins,
                    formattedValue = formatDurationShort(d.playSeconds)
                )
            }
        }
        val (c1, c2) = if (showStepsMetric) {
            Color.parseColor("#6366F1") to Color.parseColor("#818CF8")
        } else {
            Color.parseColor("#0284C7") to Color.parseColor("#38BDF8")
        }
        binding.viewActivityChart.submitData(bars, c1, c2)
    }

    private fun refreshSoftwareLibrary() {
        val ctx = context ?: return
        binding.btnSortPlaytime.alpha = if (librarySort == SORT_TIME) 1.0f else 0.55f
        binding.btnSortLaunches.alpha = if (librarySort == SORT_TIMES) 1.0f else 0.55f
        binding.btnSortRecent.alpha = if (librarySort == SORT_RECENT) 1.0f else 0.55f

        val container = binding.activitySoftwareList
        container.removeAllViews()
        val dp = resources.displayMetrics.density

        val records = Fold3DSActivityLogStore.getAllSoftwareRecords(ctx).let { list ->
            when (librarySort) {
                SORT_TIMES -> list.sortedByDescending { it.timesPlayed }
                SORT_RECENT -> list.sortedByDescending { it.lastPlayedMs }
                else -> list.sortedByDescending { it.totalSeconds }
            }
        }

        if (records.isEmpty()) {
            val empty = TextView(ctx).apply {
                setText(R.string.fold3ds_activity_library_empty)
                setTextColor(Color.parseColor("#64748B"))
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding((14 * dp).toInt(), (36 * dp).toInt(), (14 * dp).toInt(), (24 * dp).toInt())
            }
            container.addView(empty)
            return
        }

        records.forEachIndexed { idx, rec ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (9 * dp).toInt(), (10 * dp).toInt(), (9 * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 11f * dp
                    setStroke((1.2f * dp).toInt(), Color.parseColor("#C7D2FE"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
                setOnClickListener { showSoftwareDetailAndRateDialog(rec) }
            }

            val rankTv = TextView(ctx).apply {
                text = "#${idx + 1}"
                setTextColor(Color.parseColor(if (idx < 3) "#4F46E5" else "#64748B"))
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, 0, (10 * dp).toInt(), 0)
            }

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(ctx).apply {
                text = rec.title.ifBlank { rec.key }
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
            }
            val stars = if (rec.starRating > 0) "  " + "★".repeat(rec.starRating) else ""
            val avgSec = if (rec.timesPlayed > 0) rec.totalSeconds / rec.timesPlayed else rec.totalSeconds
            val metaTv = TextView(ctx).apply {
                text = getString(
                    R.string.fold3ds_activity_software_row_meta,
                    formatDurationShort(rec.totalSeconds),
                    rec.timesPlayed,
                    formatDurationShort(avgSec)
                ) + stars
                setTextColor(Color.parseColor("#475569"))
                textSize = 11f
            }
            col.addView(titleTv)
            col.addView(metaTv)

            card.addView(rankTv)
            card.addView(col)
            container.addView(card)
        }
    }

    private fun showSoftwareDetailAndRateDialog(rec: Fold3DSActivityLogStore.SoftwareRecord) {
        val ctx = requireContext()
        val firstStr = if (rec.firstPlayedMs > 0L) dateFmt.format(Date(rec.firstPlayedMs)) else "-"
        val lastStr = if (rec.lastPlayedMs > 0L) dateFmt.format(Date(rec.lastPlayedMs)) else "-"
        val avgSec = if (rec.timesPlayed > 0) rec.totalSeconds / rec.timesPlayed else rec.totalSeconds
        val body = getString(
            R.string.fold3ds_activity_software_detail_body,
            formatDurationShort(rec.totalSeconds),
            rec.timesPlayed,
            formatDurationShort(avgSec),
            firstStr,
            lastStr
        )
        val ratingChoices = arrayOf("☆☆☆☆☆ (未评分)", "★", "★★", "★★★", "★★★★", "★★★★★")
        MaterialAlertDialogBuilder(ctx)
            .setTitle(rec.title.ifBlank { rec.key })
            .setMessage(body)
            .setPositiveButton(R.string.fold3ds_activity_rate_btn) { _, _ ->
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.fold3ds_activity_rate_btn)
                    .setSingleChoiceItems(ratingChoices, rec.starRating) { d, which ->
                        Fold3DSActivityLogStore.setSoftwareRating(ctx, rec.key, which)
                        Fold3DSSoundEffects.playPinToggle(ctx)
                        d.dismiss()
                        refreshSoftwareLibrary()
                    }
                    .show()
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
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

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSActivityLogDialog"
        private const val TAB_DAILY = 0
        private const val TAB_LIBRARY = 1
        private const val SORT_TIME = 0
        private const val SORT_TIMES = 1
        private const val SORT_RECENT = 2
    }
}
