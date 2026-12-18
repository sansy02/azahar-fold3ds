// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsGameNotesBinding

/**
 * Authentic 16-page Nintendo 3DS Game Notes (游戏笔记) multitasking applet.
 *
 * Works both from the HOME desktop AND directly while paused mid-game (automatically displaying
 * live Top/Bottom paused-game reference screenshots via [Fold3DSLiveGameSnapshot]).
 */
class Fold3DSGameNotesDialogFragment : DialogFragment() {

    private var _binding: DialogFold3dsGameNotesBinding? = null
    private val binding get() = _binding!!

    private var currentPage: Int = 0
    private var refMode: Int = REF_AUTO // 0 = hidden, 1 = top, 2 = bottom
    private var brushSizeIdx: Int = 1 // 0 = fine, 1 = med, 2 = bold
    private var loadedSavedRefBitmap: Bitmap? = null

    var onClosedCallback: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentPage = arguments?.getInt(ARG_INITIAL_PAGE, 0)?.coerceIn(0, Fold3DSGameNotesStore.PAGE_COUNT - 1) ?: 0
        refMode = if (Fold3DSLiveGameSnapshot.hasAny()) REF_TOP else REF_NONE
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsGameNotesBinding.inflate(inflater, container, false)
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

        // Round dialog corners cleanly
        binding.root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#FFFBEB"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#F59E0B"))
        }

        binding.viewNoteCanvas.onInkModified = {
            updateUndoButtonState()
            saveCurrentPageInk()
        }

        binding.btnNotesClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.btnNotesPrevPage.setOnClickListener {
            val prev = (currentPage - 1 + Fold3DSGameNotesStore.PAGE_COUNT) % Fold3DSGameNotesStore.PAGE_COUNT
            switchToPage(prev, slideDir = -1)
        }

        binding.btnNotesNextPage.setOnClickListener {
            val next = (currentPage + 1) % Fold3DSGameNotesStore.PAGE_COUNT
            switchToPage(next, slideDir = 1)
        }

        binding.btnNotesPagePicker.setOnClickListener {
            showPageIndexPicker()
        }

        binding.btnRefNone.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            refMode = REF_NONE
            refreshReferencePreview()
        }
        binding.btnRefTop.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            refMode = REF_TOP
            refreshReferencePreview()
        }
        binding.btnRefBottom.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            refMode = REF_BOTTOM
            refreshReferencePreview()
        }
        binding.btnRefPinSave.setOnClickListener {
            if (!Fold3DSLiveGameSnapshot.hasAny()) return@setOnClickListener
            Fold3DSSoundEffects.playPinToggle(ctx)
            Fold3DSGameNotesStore.saveReferenceSnapshots(
                ctx,
                currentPage,
                Fold3DSLiveGameSnapshot.gameTitle.orEmpty(),
                Fold3DSLiveGameSnapshot.topScreenBitmap,
                Fold3DSLiveGameSnapshot.bottomScreenBitmap
            )
            Toast.makeText(ctx, R.string.fold3ds_notes_snapshot_saved_toast, Toast.LENGTH_SHORT).show()
            refreshReferencePreview()
        }

        binding.btnPenBlack.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            binding.viewNoteCanvas.strokeColor = Fold3DSNoteCanvasView.COLOR_BLACK
            updatePaletteSelectionUi()
        }
        binding.btnPenRed.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            binding.viewNoteCanvas.strokeColor = Fold3DSNoteCanvasView.COLOR_RED
            updatePaletteSelectionUi()
        }
        binding.btnPenBlue.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            binding.viewNoteCanvas.strokeColor = Fold3DSNoteCanvasView.COLOR_BLUE
            updatePaletteSelectionUi()
        }
        binding.btnPenEraser.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            binding.viewNoteCanvas.isEraser = true
            updatePaletteSelectionUi()
        }
        binding.btnPenSize.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            brushSizeIdx = (brushSizeIdx + 1) % 3
            applyBrushSize()
        }

        binding.btnNotesUndo.setOnClickListener {
            if (binding.viewNoteCanvas.undo()) {
                Fold3DSSoundEffects.playBackCancel(ctx)
                updateUndoButtonState()
            }
        }
        binding.btnNotesClear.setOnClickListener {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.fold3ds_notes_clear_confirm_title)
                .setMessage(getString(R.string.fold3ds_notes_clear_confirm_msg, currentPage + 1))
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    Fold3DSSoundEffects.playBackCancel(ctx)
                    binding.viewNoteCanvas.clearInk()
                    Fold3DSGameNotesStore.clearPage(ctx, currentPage)
                    refreshReferencePreview()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        binding.btnNotesExport.setOnClickListener {
            Fold3DSSoundEffects.playShutter(ctx)
            val composite = binding.viewNoteCanvas.exportCompositeBitmap()
            val ok = try {
                Fold3DSScreenshotHelper.saveBitmapToGallery(
                    ctx,
                    composite,
                    "3DS_NOTE_P${currentPage + 1}"
                )
            } finally {
                composite.recycle()
            }
            Toast.makeText(
                ctx,
                if (ok) R.string.fold3ds_notes_exported_toast else R.string.fold3ds_screenshot_failed_toast,
                Toast.LENGTH_SHORT
            ).show()
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnNotesPrevPage,
            binding.btnNotesPagePicker,
            binding.btnNotesNextPage,
            binding.btnNotesClose,
            binding.btnPenBlack,
            binding.btnPenRed,
            binding.btnPenBlue,
            binding.btnPenEraser,
            binding.btnPenSize,
            binding.btnNotesUndo,
            binding.btnNotesClear,
            binding.btnNotesExport
        )

        applyBrushSize()
        updatePaletteSelectionUi()
        loadPage(currentPage, animatedDir = 0)
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun switchToPage(targetPage: Int, slideDir: Int) {
        saveCurrentPageInk()
        currentPage = targetPage.coerceIn(0, Fold3DSGameNotesStore.PAGE_COUNT - 1)
        Fold3DSSoundEffects.playCursorMove(requireContext())
        loadPage(currentPage, animatedDir = slideDir)
    }

    private fun loadPage(page: Int, animatedDir: Int) {
        val ctx = requireContext()
        binding.btnNotesPagePicker.text =
            getString(R.string.fold3ds_notes_page_indicator, page + 1, Fold3DSGameNotesStore.PAGE_COUNT)

        val savedInk = Fold3DSGameNotesStore.loadInkBitmap(ctx, page)
        try {
            binding.viewNoteCanvas.loadInk(savedInk)
        } finally {
            savedInk?.recycle()
        }

        if (animatedDir != 0) {
            val offset = animatedDir * 44f * resources.displayMetrics.density
            binding.cardNotesCanvas.translationX = offset
            binding.cardNotesCanvas.alpha = 0.45f
            binding.cardNotesCanvas.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(170L)
                .start()
        }

        // If user isn't currently holding a live paused game, show saved page snapshot if present
        if (!Fold3DSLiveGameSnapshot.hasAny()) {
            val meta = Fold3DSGameNotesStore.loadMeta(ctx, page)
            refMode = when {
                meta.hasTopSnapshot -> REF_TOP
                meta.hasBottomSnapshot -> REF_BOTTOM
                else -> REF_NONE
            }
        }
        updateUndoButtonState()
        refreshReferencePreview()
    }

    private fun refreshReferencePreview() {
        val ctx = requireContext()
        val hasLive = Fold3DSLiveGameSnapshot.hasAny()
        val meta = Fold3DSGameNotesStore.loadMeta(ctx, currentPage)

        binding.btnRefPinSave.visibility = if (hasLive) View.VISIBLE else View.GONE

        val gameLabel = when {
            hasLive && !Fold3DSLiveGameSnapshot.gameTitle.isNullOrBlank() ->
                getString(R.string.fold3ds_notes_live_game_label, Fold3DSLiveGameSnapshot.gameTitle)
            meta.gameTitle.isNotBlank() ->
                getString(R.string.fold3ds_notes_saved_game_label, meta.gameTitle)
            else -> getString(R.string.fold3ds_notes_no_game_ref)
        }
        binding.textNotesLinkedGame.text = gameLabel

        // Clean up any previously decoded saved bitmap
        loadedSavedRefBitmap?.takeIf { !it.isRecycled }?.recycle()
        loadedSavedRefBitmap = null

        val activeBitmap: Bitmap? = when (refMode) {
            REF_TOP -> {
                if (hasLive && Fold3DSLiveGameSnapshot.topScreenBitmap != null) {
                    Fold3DSLiveGameSnapshot.topScreenBitmap
                } else {
                    Fold3DSGameNotesStore.loadReferenceSnapshot(ctx, currentPage, topScreen = true)
                        ?.also { loadedSavedRefBitmap = it }
                }
            }
            REF_BOTTOM -> {
                if (hasLive && Fold3DSLiveGameSnapshot.bottomScreenBitmap != null) {
                    Fold3DSLiveGameSnapshot.bottomScreenBitmap
                } else {
                    Fold3DSGameNotesStore.loadReferenceSnapshot(ctx, currentPage, topScreen = false)
                        ?.also { loadedSavedRefBitmap = it }
                }
            }
            else -> null
        }

        if (activeBitmap != null && !activeBitmap.isRecycled) {
            binding.cardNotesRefPreview.visibility = View.VISIBLE
            binding.imageNotesRefPreview.setImageBitmap(activeBitmap)
        } else {
            binding.cardNotesRefPreview.visibility = View.GONE
            binding.imageNotesRefPreview.setImageDrawable(null)
        }

        binding.btnRefNone.alpha = if (refMode == REF_NONE) 1.0f else 0.55f
        binding.btnRefTop.alpha = if (refMode == REF_TOP) 1.0f else 0.55f
        binding.btnRefBottom.alpha = if (refMode == REF_BOTTOM) 1.0f else 0.55f
    }

    private fun showPageIndexPicker() {
        val ctx = requireContext()
        val labels = Array(Fold3DSGameNotesStore.PAGE_COUNT) { idx ->
            val meta = Fold3DSGameNotesStore.loadMeta(ctx, idx)
            val status = when {
                meta.hasInk && meta.gameTitle.isNotBlank() -> "📝 ${meta.gameTitle}"
                meta.hasInk -> getString(R.string.fold3ds_notes_page_written)
                else -> getString(R.string.fold3ds_notes_page_blank)
            }
            getString(R.string.fold3ds_notes_page_row, idx + 1, status)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_notes_pick_page_title)
            .setSingleChoiceItems(labels, currentPage) { dlg, which ->
                dlg.dismiss()
                if (which != currentPage) {
                    switchToPage(which, slideDir = if (which > currentPage) 1 else -1)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyBrushSize() {
        val (px, labelRes) = when (brushSizeIdx) {
            0 -> 4.5f to R.string.fold3ds_notes_size_fine
            2 -> 14f to R.string.fold3ds_notes_size_bold
            else -> 8.5f to R.string.fold3ds_notes_size_med
        }
        binding.viewNoteCanvas.brushSizePx = px
        binding.btnPenSize.setText(labelRes)
    }

    private fun updatePaletteSelectionUi() {
        val canvas = binding.viewNoteCanvas
        val eraser = canvas.isEraser
        binding.btnPenBlack.scaleX = if (!eraser && canvas.strokeColor == Fold3DSNoteCanvasView.COLOR_BLACK) 1.15f else 0.94f
        binding.btnPenBlack.scaleY = binding.btnPenBlack.scaleX
        binding.btnPenRed.scaleX = if (!eraser && canvas.strokeColor == Fold3DSNoteCanvasView.COLOR_RED) 1.15f else 0.94f
        binding.btnPenRed.scaleY = binding.btnPenRed.scaleX
        binding.btnPenBlue.scaleX = if (!eraser && canvas.strokeColor == Fold3DSNoteCanvasView.COLOR_BLUE) 1.15f else 0.94f
        binding.btnPenBlue.scaleY = binding.btnPenBlue.scaleX
        binding.btnPenEraser.alpha = if (eraser) 1.0f else 0.62f
    }

    private fun updateUndoButtonState() {
        val can = binding.viewNoteCanvas.canUndo()
        binding.btnNotesUndo.isEnabled = can
        binding.btnNotesUndo.alpha = if (can) 1.0f else 0.40f
    }

    private fun saveCurrentPageInk() {
        val b = _binding ?: return
        val ctx = context ?: return
        if (!b.viewNoteCanvas.hasUnsavedInk) return
        val copy = b.viewNoteCanvas.getInkBitmapCopy()
        try {
            Fold3DSGameNotesStore.saveInkBitmap(
                ctx,
                currentPage,
                copy,
                linkedGameTitle = Fold3DSLiveGameSnapshot.gameTitle
            )
        } finally {
            copy.recycle()
        }
    }

    override fun onPause() {
        saveCurrentPageInk()
        super.onPause()
    }

    override fun onDismiss(dialog: DialogInterface) {
        saveCurrentPageInk()
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        loadedSavedRefBitmap?.takeIf { !it.isRecycled }?.recycle()
        loadedSavedRefBitmap = null
        _binding?.viewNoteCanvas?.releaseResources()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSGameNotesDialog"
        private const val ARG_INITIAL_PAGE = "initial_page"
        private const val REF_NONE = 0
        private const val REF_TOP = 1
        private const val REF_BOTTOM = 2
        private const val REF_AUTO = 1

        fun newInstance(initialPage: Int = 0): Fold3DSGameNotesDialogFragment =
            Fold3DSGameNotesDialogFragment().apply {
                arguments = Bundle().apply { putInt(ARG_INITIAL_PAGE, initialPage) }
            }
    }
}
