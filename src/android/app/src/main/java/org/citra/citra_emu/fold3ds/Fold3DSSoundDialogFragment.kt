// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.sin
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsSoundBinding

/**
 * Authentic Nintendo 3DS Sound (任天堂 3DS 声音) enhanced applet:
 * - Signature animated Green Parakeet + Star Tunnel / Pulse Ring / Aurora visualizers
 * - Playable 3DS Sound percussion instruments (Drum / Tambourine / Clap / Woodblock)
 * - 10-slot 10-second Voice Recorder with real-time 3DS DSP voice filters & pitch/speed sliders
 * - Local audio file player with live PlaybackParams pitch & speed modulation
 */
class Fold3DSSoundDialogFragment : DialogFragment() {

    private var _binding: DialogFold3dsSoundBinding? = null
    private val binding get() = _binding!!

    private var activeTab: Int = TAB_RECORDER
    private var selectedSlot: Int = 0
    private var selectedFilter: Fold3DSSoundDspEngine.VoiceFilter =
        Fold3DSSoundDspEngine.VoiceFilter.PARAKEET
    private var pitchFactor: Float = 1.0f
    private var speedFactor: Float = 1.0f

    private var mediaPlayer: MediaPlayer? = null
    private var currentMusicUri: Uri? = null
    private var currentMusicTitle: String = ""
    private var isMusicPlaying: Boolean = false

    private val pulseHandler = Handler(Looper.getMainLooper())
    private var musicPulsePhase: Float = 0f
    private val musicPulseRunnable: Runnable = object : Runnable {
        override fun run() {
            val b = _binding ?: return
            if (!isMusicPlaying || mediaPlayer?.isPlaying != true) return
            musicPulsePhase += 0.35f * speedFactor
            val level = (0.35f + 0.45f * kotlin.math.abs(sin(musicPulsePhase.toDouble())).toFloat())
                .coerceIn(0.15f, 0.92f)
            b.viewSoundVisualizer.pushAudioLevel(level)
            pulseHandler.postDelayed(this, 60L)
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecording()
        } else {
            context?.let {
                Toast.makeText(it, R.string.fold3ds_sound_mic_denied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickAudioLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            loadAndPlayMusicUri(uri)
        }
    }

    var onClosedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsSoundBinding.inflate(inflater, container, false)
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
            setColor(Color.parseColor("#F0FDF4"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#22C55E"))
        }

        binding.btnSoundClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.viewSoundVisualizer.onParakeetTapped = {
            Fold3DSSoundEffects.playParakeetChirp(ctx)
        }

        binding.btnSoundVisMode.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            val next = (binding.viewSoundVisualizer.visualizerMode + 1) %
                Fold3DSSoundVisualizerView.MODE_COUNT
            binding.viewSoundVisualizer.visualizerMode = next
            updateVisModeLabel()
        }

        // Playable 3DS Sound Percussion Toys
        binding.btnPercDrum.setOnClickListener {
            Fold3DSSoundEffects.playPercussionDrum(ctx)
            binding.viewSoundVisualizer.triggerBeatImpulse(0.95f)
        }
        binding.btnPercTamb.setOnClickListener {
            Fold3DSSoundEffects.playPercussionTambourine(ctx)
            binding.viewSoundVisualizer.triggerBeatImpulse(0.75f)
        }
        binding.btnPercClap.setOnClickListener {
            Fold3DSSoundEffects.playPercussionClap(ctx)
            binding.viewSoundVisualizer.triggerBeatImpulse(0.85f)
        }
        binding.btnPercWood.setOnClickListener {
            Fold3DSSoundEffects.playPercussionWoodblock(ctx)
            binding.viewSoundVisualizer.triggerBeatImpulse(0.70f)
        }

        binding.tabSoundRecorder.setOnClickListener { switchTab(TAB_RECORDER) }
        binding.tabSoundMusic.setOnClickListener { switchTab(TAB_MUSIC) }

        binding.btnRecSlotPicker.setOnClickListener { showSlotPicker() }
        binding.btnRecFilterPicker.setOnClickListener { showFilterPicker() }

        binding.btnRecRecord.setOnClickListener {
            if (Fold3DSSoundDspEngine.isRecording()) {
                Fold3DSSoundDspEngine.stopAll()
            } else {
                stopMusicPlayback()
                if (Fold3DSSoundDspEngine.hasRecordPermission(ctx)) {
                    startVoiceRecording()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }

        binding.btnRecPlay.setOnClickListener {
            if (Fold3DSSoundDspEngine.isPlayingClip()) {
                Fold3DSSoundDspEngine.stopAll()
                return@setOnClickListener
            }
            stopMusicPlayback()
            val ok = Fold3DSSoundDspEngine.playClipWithDsp(
                context = ctx,
                slot = selectedSlot,
                filter = selectedFilter,
                pitchFactor = pitchFactor,
                speedFactor = speedFactor,
                onLevel = { lvl, prog ->
                    if (_binding != null && isAdded) {
                        binding.viewSoundVisualizer.pushAudioLevel(lvl)
                        binding.textRecStatus.text =
                            getString(R.string.fold3ds_sound_playing_pct, (prog * 100).toInt())
                    }
                },
                onFinished = {
                    if (_binding != null && isAdded) {
                        binding.btnRecPlay.setText(R.string.fold3ds_sound_play_btn)
                        binding.textRecStatus.setText(R.string.fold3ds_sound_rec_ready_hint)
                    }
                }
            )
            if (ok) {
                binding.btnRecPlay.setText(R.string.fold3ds_sound_stop_btn)
            } else {
                Toast.makeText(ctx, R.string.fold3ds_sound_slot_empty_toast, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnRecDelete.setOnClickListener {
            Fold3DSSoundDspEngine.stopAll()
            Fold3DSSoundDspEngine.deleteClip(ctx, selectedSlot)
            Fold3DSSoundEffects.playBackCancel(ctx)
            refreshRecorderUi()
        }

        // Music player controls
        binding.btnMusicPickFile.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            pickAudioLauncher.launch(arrayOf("audio/*"))
        }
        binding.btnMusicPlayPause.setOnClickListener {
            toggleMusicPlayPause()
        }
        binding.btnMusicStop.setOnClickListener {
            Fold3DSSoundEffects.playBackCancel(ctx)
            stopMusicPlayback()
        }

        // Shared Pitch & Speed sliders (0.55x .. 1.85x, default 1.00x = progress 45)
        binding.seekSoundPitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                pitchFactor = 0.55f + progress * 0.01f
                updatePitchSpeedLabels()
                applyLiveMusicParams()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        binding.seekSoundSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                speedFactor = 0.55f + progress * 0.01f
                updatePitchSpeedLabels()
                applyLiveMusicParams()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        binding.btnSoundResetPitchSpeed.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            binding.seekSoundPitch.progress = 45
            binding.seekSoundSpeed.progress = 45
            pitchFactor = 1.0f
            speedFactor = 1.0f
            updatePitchSpeedLabels()
            applyLiveMusicParams()
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnSoundClose,
            binding.btnSoundVisMode,
            binding.btnPercDrum,
            binding.btnPercTamb,
            binding.btnPercClap,
            binding.btnPercWood,
            binding.tabSoundRecorder,
            binding.tabSoundMusic,
            binding.btnRecSlotPicker,
            binding.btnRecFilterPicker,
            binding.btnRecRecord,
            binding.btnRecPlay,
            binding.btnRecDelete,
            binding.btnMusicPickFile,
            binding.btnMusicPlayPause,
            binding.btnMusicStop,
            binding.btnSoundResetPitchSpeed
        )

        updateVisModeLabel()
        updatePitchSpeedLabels()
        refreshRecorderUi()
        switchTab(TAB_RECORDER, animate = false)
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun startVoiceRecording() {
        val ctx = context ?: return
        binding.viewSoundVisualizer.isRecordingGlow = true
        binding.btnRecRecord.setText(R.string.fold3ds_sound_stop_rec_btn)
        val started = Fold3DSSoundDspEngine.startRecording(
            context = ctx,
            slot = selectedSlot,
            onLevel = { lvl, sec ->
                if (_binding != null && isAdded) {
                    binding.viewSoundVisualizer.pushAudioLevel(lvl)
                    binding.textRecStatus.text = getString(
                        R.string.fold3ds_sound_recording_sec,
                        String.format(Locale.US, "%.1f", sec),
                        Fold3DSSoundDspEngine.MAX_RECORD_SECONDS
                    )
                }
            },
            onFinished = { saved, dur ->
                if (_binding != null && isAdded) {
                    binding.viewSoundVisualizer.isRecordingGlow = false
                    binding.btnRecRecord.setText(R.string.fold3ds_sound_record_btn)
                    refreshRecorderUi()
                    if (saved) {
                        Fold3DSSoundEffects.playPinToggle(ctx)
                        binding.textRecStatus.text = getString(
                            R.string.fold3ds_sound_recorded_done,
                            String.format(Locale.US, "%.1f", dur)
                        )
                    } else {
                        binding.textRecStatus.setText(R.string.fold3ds_sound_rec_too_short)
                    }
                }
            }
        )
        if (!started) {
            binding.viewSoundVisualizer.isRecordingGlow = false
            binding.btnRecRecord.setText(R.string.fold3ds_sound_record_btn)
        }
    }

    private fun loadAndPlayMusicUri(uri: Uri) {
        val ctx = context ?: return
        Fold3DSSoundDspEngine.stopAll()
        stopMusicPlayback()
        currentMusicUri = uri
        currentMusicTitle = resolveDisplayName(uri)
        binding.textMusicNowPlaying.text = "🎵 $currentMusicTitle"

        try {
            val mp = MediaPlayer().apply {
                setDataSource(ctx, uri)
                setOnCompletionListener {
                    isMusicPlaying = false
                    pulseHandler.removeCallbacks(musicPulseRunnable)
                    if (_binding != null && isAdded) {
                        binding.btnMusicPlayPause.setText(R.string.fold3ds_sound_play_btn)
                    }
                }
                prepare()
            }
            mediaPlayer = mp
            applyLiveMusicParams()
            mp.start()
            isMusicPlaying = true
            binding.btnMusicPlayPause.setText(R.string.fold3ds_sound_pause_btn)
            pulseHandler.removeCallbacks(musicPulseRunnable)
            pulseHandler.post(musicPulseRunnable)
        } catch (e: Throwable) {
            Toast.makeText(ctx, R.string.fold3ds_sound_music_load_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleMusicPlayPause() {
        val ctx = context ?: return
        val mp = mediaPlayer
        if (mp == null) {
            if (currentMusicUri != null) {
                loadAndPlayMusicUri(currentMusicUri!!)
            } else {
                pickAudioLauncher.launch(arrayOf("audio/*"))
            }
            return
        }
        if (mp.isPlaying) {
            mp.pause()
            isMusicPlaying = false
            pulseHandler.removeCallbacks(musicPulseRunnable)
            binding.btnMusicPlayPause.setText(R.string.fold3ds_sound_play_btn)
        } else {
            Fold3DSSoundDspEngine.stopAll()
            applyLiveMusicParams()
            mp.start()
            isMusicPlaying = true
            binding.btnMusicPlayPause.setText(R.string.fold3ds_sound_pause_btn)
            pulseHandler.removeCallbacks(musicPulseRunnable)
            pulseHandler.post(musicPulseRunnable)
        }
    }

    private fun stopMusicPlayback() {
        isMusicPlaying = false
        pulseHandler.removeCallbacks(musicPulseRunnable)
        try {
            mediaPlayer?.stop()
        } catch (_: Throwable) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Throwable) {
        }
        mediaPlayer = null
        if (_binding != null) {
            binding.btnMusicPlayPause.setText(R.string.fold3ds_sound_play_btn)
        }
    }

    private fun applyLiveMusicParams() {
        val mp = mediaPlayer ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val wasPlaying = mp.isPlaying
                val params = mp.playbackParams
                params.pitch = pitchFactor.coerceIn(0.55f, 1.85f)
                params.speed = speedFactor.coerceIn(0.55f, 1.85f)
                mp.playbackParams = params
                if (!wasPlaying && mp.isPlaying) {
                    mp.pause()
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val ctx = context ?: return uri.lastPathSegment ?: "Audio"
        return try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            } ?: uri.lastPathSegment ?: "Audio"
        } catch (_: Throwable) {
            uri.lastPathSegment ?: "Audio"
        }
    }

    private fun switchTab(tab: Int, animate: Boolean = true) {
        val prevTab = activeTab
        activeTab = tab
        val isRec = tab == TAB_RECORDER
        binding.panelSoundRecorder.visibility = if (isRec) View.VISIBLE else View.GONE
        binding.panelSoundMusic.visibility = if (isRec) View.GONE else View.VISIBLE
        if (animate && prevTab != tab) {
            Fold3DSAnimationUtils.animatePanelReveal(
                if (isRec) binding.panelSoundRecorder else binding.panelSoundMusic,
                slideDir = if (tab > prevTab) 1 else -1
            )
        }

        binding.tabSoundRecorder.setBackgroundResource(
            if (isRec) R.drawable.bg_3ds_bottom_bar_btn_primary else R.drawable.bg_3ds_bottom_bar_btn_secondary
        )
        binding.tabSoundRecorder.setTextColor(if (isRec) Color.WHITE else Color.parseColor("#1E3A5F"))

        binding.tabSoundMusic.setBackgroundResource(
            if (!isRec) R.drawable.bg_3ds_bottom_bar_btn_primary else R.drawable.bg_3ds_bottom_bar_btn_secondary
        )
        binding.tabSoundMusic.setTextColor(if (!isRec) Color.WHITE else Color.parseColor("#1E3A5F"))
    }

    private fun showSlotPicker() {
        val ctx = requireContext()
        val labels = Array(Fold3DSSoundDspEngine.MAX_CLIPS) { idx ->
            val info = Fold3DSSoundDspEngine.getClipInfo(ctx, idx)
            if (info.exists) {
                getString(
                    R.string.fold3ds_sound_slot_filled,
                    idx + 1,
                    String.format(Locale.US, "%.1f", info.durationSec)
                )
            } else {
                getString(R.string.fold3ds_sound_slot_empty, idx + 1)
            }
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sound_pick_slot_title)
            .setSingleChoiceItems(labels, selectedSlot) { d, which ->
                selectedSlot = which
                Fold3DSSoundEffects.playCursorMove(ctx)
                refreshRecorderUi()
                d.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showFilterPicker() {
        val ctx = requireContext()
        val filters = Fold3DSSoundDspEngine.VoiceFilter.entries
        val labels = filters.map { filterLabel(it) }.toTypedArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_sound_pick_filter_title)
            .setSingleChoiceItems(labels, selectedFilter.ordinal) { d, which ->
                selectedFilter = filters[which]
                Fold3DSSoundEffects.playCursorMove(ctx)
                refreshRecorderUi()
                d.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshRecorderUi() {
        val ctx = context ?: return
        val info = Fold3DSSoundDspEngine.getClipInfo(ctx, selectedSlot)
        binding.btnRecSlotPicker.text = if (info.exists) {
            getString(
                R.string.fold3ds_sound_slot_filled,
                selectedSlot + 1,
                String.format(Locale.US, "%.1f", info.durationSec)
            )
        } else {
            getString(R.string.fold3ds_sound_slot_empty, selectedSlot + 1)
        }
        binding.btnRecFilterPicker.text =
            getString(R.string.fold3ds_sound_filter_btn_fmt, filterLabel(selectedFilter))
    }

    private fun filterLabel(f: Fold3DSSoundDspEngine.VoiceFilter): String = when (f) {
        Fold3DSSoundDspEngine.VoiceFilter.NORMAL -> getString(R.string.fold3ds_sound_filter_normal)
        Fold3DSSoundDspEngine.VoiceFilter.PARAKEET -> getString(R.string.fold3ds_sound_filter_parakeet)
        Fold3DSSoundDspEngine.VoiceFilter.ROBOT -> getString(R.string.fold3ds_sound_filter_robot)
        Fold3DSSoundDspEngine.VoiceFilter.ECHO -> getString(R.string.fold3ds_sound_filter_echo)
        Fold3DSSoundDspEngine.VoiceFilter.RETRO_8BIT -> getString(R.string.fold3ds_sound_filter_8bit)
        Fold3DSSoundDspEngine.VoiceFilter.GIANT -> getString(R.string.fold3ds_sound_filter_giant)
    }

    private fun updateVisModeLabel() {
        val res = when (binding.viewSoundVisualizer.visualizerMode) {
            Fold3DSSoundVisualizerView.MODE_STAR_TUNNEL -> R.string.fold3ds_sound_vis_stars
            Fold3DSSoundVisualizerView.MODE_PULSE_RING -> R.string.fold3ds_sound_vis_ring
            Fold3DSSoundVisualizerView.MODE_AURORA -> R.string.fold3ds_sound_vis_aurora
            else -> R.string.fold3ds_sound_vis_parakeet
        }
        binding.btnSoundVisMode.setText(res)
    }

    private fun updatePitchSpeedLabels() {
        binding.textPitchLabel.text = getString(
            R.string.fold3ds_sound_pitch_fmt,
            String.format(Locale.US, "%.2f", pitchFactor)
        )
        binding.textSpeedLabel.text = getString(
            R.string.fold3ds_sound_speed_fmt,
            String.format(Locale.US, "%.2f", speedFactor)
        )
    }

    override fun onPause() {
        Fold3DSSoundDspEngine.stopAll()
        stopMusicPlayback()
        super.onPause()
    }

    override fun onDismiss(dialog: DialogInterface) {
        Fold3DSSoundDspEngine.stopAll()
        stopMusicPlayback()
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        pulseHandler.removeCallbacks(musicPulseRunnable)
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSSoundDialog"
        private const val TAB_RECORDER = 0
        private const val TAB_MUSIC = 1
    }
}
