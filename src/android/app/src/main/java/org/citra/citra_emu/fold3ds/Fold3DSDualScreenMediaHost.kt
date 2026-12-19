// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.utils.Log

/**
 * Embedded 1:1 Nintendo 3DS Dual-Screen Host for Hardware Media Apps:
 * 1. Nintendo 3DS Camera (L + R):
 *    - Top Screen: Live Camera2 5:3 viewfinder + 6 creative filters/frames + QR laser reticle
 *    - Bottom Screen: Authentic 3DS Camera control deck (big shutter, front/rear, filters,
 *      graffiti/stickers, live QR scanner, gallery QR scan) + physical A/L/R snaps photo!
 * 2. Nintendo 3DS Sound:
 *    - Top Screen: Full 5:3 60fps Interactive Green Parakeet / Star Tunnel / Pulse / Aurora stage
 *    - Bottom Screen: 4 percussion toy pads + 10-slot 6-filter DSP voice changer + local music
 *      player + continuous Pitch & Speed sliders!
 */
class Fold3DSDualScreenMediaHost(
    private val context: Context,
    private val activityProvider: () -> Activity?,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onCloseToHome()
        fun onRequestCameraPermission()
        fun onRequestMicPermission()
        fun onPickGalleryQrImage()
        fun onPickLocalAudioFile()
        fun onOpenScannedUrlInBrowser(url: String)
        fun onNotificationPosted()
    }

    private val dp: Float get() = context.resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    // ==================== CAMERA STATE ====================
    private var isCameraMounted: Boolean = false
    private var useFrontCamera: Boolean = false
    private var qrScanMode: Boolean = false
    private var camFilterIdx: Int = 0 // 0=normal,1=warm,2=vivid,3=mono,4=sparkle,5=3dsframe
    private var camPenIdx: Int = 0
    private val camPenColors = intArrayOf(
        Color.parseColor("#38BDF8"),
        Color.parseColor("#FB7185"),
        Color.parseColor("#FACC15"),
        Color.WHITE
    )
    private val stickerPalette = arrayOf("⭐", "❤️", "✨", "👑", "🎀", "🎮", "🔥", "🌸")

    private var camTexture: TextureView? = null
    private var camOverlay: Fold3DSCameraOverlayView? = null
    private var camFlashView: View? = null
    private var camPermOverlay: View? = null
    private var camStatusTv: TextView? = null
    private var camFilterBtn: TextView? = null
    private var camQrBtn: TextView? = null
    private var camShutterBtn: TextView? = null

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSize: Size = Size(1280, 960)
    private val qrBusy = AtomicBoolean(false)
    private var qrDialogOpen = false

    private val qrScanTick: Runnable = object : Runnable {
        override fun run() {
            val tv = camTexture ?: return
            if (!isCameraMounted || !qrScanMode) return
            if (!qrDialogOpen && tv.isAvailable && qrBusy.compareAndSet(false, true)) {
                val frame = try { tv.getBitmap(480, 360) } catch (_: Throwable) { null }
                if (frame != null) {
                    Thread({
                        val res = try {
                            Fold3DSQrHelper.decodeBitmap(frame)
                        } finally {
                            if (!frame.isRecycled) frame.recycle()
                            qrBusy.set(false)
                        }
                        if (res != null) {
                            mainHandler.post {
                                if (isCameraMounted && !qrDialogOpen) handleDecodedQr(res)
                            }
                        }
                    }, "Fold3DS-DualQR").start()
                } else {
                    qrBusy.set(false)
                }
            }
            mainHandler.postDelayed(this, 380L)
        }
    }

    // ==================== SOUND STATE ====================
    private var isSoundMounted: Boolean = false
    private var soundVisView: Fold3DSSoundVisualizerView? = null
    private var soundShowMusicTab: Boolean = false
    private var soundSlot: Int = 0
    private var soundFilter: Fold3DSSoundDspEngine.VoiceFilter = Fold3DSSoundDspEngine.VoiceFilter.PARAKEET
    private var soundPitch: Float = 1.0f
    private var soundSpeed: Float = 1.0f
    private var soundStatusTv: TextView? = null
    private var soundRecBtn: TextView? = null
    private var soundPlayBtn: TextView? = null
    private var soundMusicTitleTv: TextView? = null
    private var soundMusicPlayBtn: TextView? = null
    private var mediaPlayer: MediaPlayer? = null
    private var musicUri: Uri? = null
    private var isMusicPlaying: Boolean = false
    private var musicPhase: Float = 0f

    private val musicPulseTick: Runnable = object : Runnable {
        override fun run() {
            if (!isSoundMounted || !isMusicPlaying || mediaPlayer?.isPlaying != true) return
            musicPhase += 0.35f * soundSpeed
            val lvl = (0.36f + 0.48f * abs(sin(musicPhase.toDouble())).toFloat()).coerceIn(0.15f, 0.94f)
            soundVisView?.pushAudioLevel(lvl)
            mainHandler.postDelayed(this, 60L)
        }
    }

    fun onHostPause() {
        if (isCameraMounted) {
            mainHandler.removeCallbacks(qrScanTick)
            closeCamera()
        }
        if (isSoundMounted) {
            Fold3DSSoundDspEngine.stopAll()
            if (mediaPlayer?.isPlaying == true) {
                try { mediaPlayer?.pause() } catch (_: Throwable) {}
                isMusicPlaying = false
                mainHandler.removeCallbacks(musicPulseTick)
                soundMusicPlayBtn?.setText(R.string.fold3ds_sound_play_btn)
            }
        }
    }

    fun onHostResume() {
        if (isCameraMounted) {
            tryStartCamera()
            if (qrScanMode) {
                mainHandler.removeCallbacks(qrScanTick)
                mainHandler.postDelayed(qrScanTick, 300L)
            }
        }
    }

    fun teardownActive() {
        isCameraMounted = false
        mainHandler.removeCallbacks(qrScanTick)
        closeCamera()
        stopCameraThread()
        camTexture = null
        camOverlay = null
        camFlashView = null
        camPermOverlay = null

        isSoundMounted = false
        mainHandler.removeCallbacks(musicPulseTick)
        Fold3DSSoundDspEngine.stopAll()
        stopMusicPlayback()
        soundVisView = null
    }

    fun onCameraPermissionResult(granted: Boolean) {
        if (!isCameraMounted) return
        if (granted) {
            camPermOverlay?.visibility = View.GONE
            tryStartCamera()
        } else {
            Toast.makeText(context, R.string.fold3ds_cam_perm_denied, Toast.LENGTH_SHORT).show()
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        if (!isSoundMounted) return
        if (granted) startVoiceRecording()
        else Toast.makeText(context, R.string.fold3ds_sound_mic_denied, Toast.LENGTH_SHORT).show()
    }

    fun onGalleryQrImagePicked(uri: Uri) {
        if (!isCameraMounted) return
        Thread({
            val res = Fold3DSQrHelper.decodeImageUri(context, uri)
            mainHandler.post {
                if (!isCameraMounted) return@post
                if (res != null) handleDecodedQr(res)
                else Toast.makeText(context, R.string.fold3ds_cam_qr_not_found, Toast.LENGTH_SHORT).show()
            }
        }, "Fold3DS-DualGalQR").start()
    }

    fun onLocalAudioFilePicked(uri: Uri) {
        if (!isSoundMounted) return
        loadAndPlayMusicUri(uri)
    }

    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!pressed) return false
        if (isCameraMounted) {
            when (buttonType) {
                NativeLibrary.ButtonType.BUTTON_A,
                NativeLibrary.ButtonType.TRIGGER_L,
                NativeLibrary.ButtonType.TRIGGER_R -> {
                    if (!qrScanMode) captureCameraPhoto()
                    return true
                }
                NativeLibrary.ButtonType.BUTTON_X -> {
                    useFrontCamera = !useFrontCamera
                    restartCamera()
                    return true
                }
            }
        }
        if (isSoundMounted) {
            // Authentic Nintendo 3DS Sound physical button percussion toys!
            when (buttonType) {
                NativeLibrary.ButtonType.TRIGGER_L -> {
                    Fold3DSSoundEffects.playPercussionDrum(context)
                    soundVisView?.triggerBeatImpulse(0.95f)
                    return true
                }
                NativeLibrary.ButtonType.TRIGGER_R -> {
                    Fold3DSSoundEffects.playPercussionTambourine(context)
                    soundVisView?.triggerBeatImpulse(0.88f)
                    return true
                }
                NativeLibrary.ButtonType.BUTTON_X -> {
                    Fold3DSSoundEffects.playPercussionClap(context)
                    soundVisView?.triggerBeatImpulse(0.92f)
                    return true
                }
                NativeLibrary.ButtonType.BUTTON_Y -> {
                    Fold3DSSoundEffects.playPercussionWoodblock(context)
                    soundVisView?.triggerBeatImpulse(0.85f)
                    return true
                }
                NativeLibrary.ButtonType.BUTTON_A -> {
                    if (soundShowMusicTab) toggleMusicPlay() else playSelectedVoiceClip()
                    return true
                }
            }
        }
        return false
    }

    // ==================== 1. DUAL-SCREEN 3DS CAMERA (L + R) ====================

    fun mountCamera() {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        Fold3DSBgmEngine.stop()
        isCameraMounted = true
        qrScanMode = false
        startCameraThread()

        // TOP SCREEN: Full 5:3 Live Camera2 Viewfinder + Creative Frames + QR Reticle + Flash
        val topRoot = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#020617")) }
        val tv = TextureView(context)
        val overlay = Fold3DSCameraOverlayView(context)
        val flash = View(context).apply { setBackgroundColor(Color.WHITE); alpha = 0f; visibility = View.GONE }

        val permOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#CC0F172A"))
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
            visibility = View.GONE
            addView(TextView(context).apply {
                setText(R.string.fold3ds_cam_perm_hint)
                setTextColor(Color.WHITE)
                textSize = 11.5f
                gravity = Gravity.CENTER
            })
            val grant = TextView(context).apply {
                setText(R.string.fold3ds_cam_grant_btn)
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
                setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (10 * dp).toInt()
                }
                setOnClickListener { callbacks.onRequestCameraPermission() }
            }
            addView(grant)
        }

        camTexture = tv
        camOverlay = overlay
        camFlashView = flash
        camPermOverlay = permOverlay

        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) { tryStartCamera() }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) { configurePreviewTransform(width, height) }
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { closeCamera(); return true }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }

        topRoot.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(flash, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(permOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // BOTTOM SCREEN: Authentic Nintendo 3DS Dark-Metallic Camera Control Deck
        val botRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#1E293B"), Color.parseColor("#0F172A"))
            )
            setPadding((7 * dp).toInt(), (6 * dp).toInt(), (7 * dp).toInt(), 0)
        }

        val statusTv = TextView(context).apply {
            setText(R.string.fold3ds_cam_status_photo)
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 9.5f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (5 * dp).toInt())
        }
        camStatusTv = statusTv
        botRoot.addView(statusTv)

        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (34 * dp).toInt()).apply { bottomMargin = (6 * dp).toInt() }
        }
        val qrBtn = makeDarkCamBtn(context.getString(R.string.fold3ds_cam_qr_mode), "#0284C7") {
            qrScanMode = !qrScanMode
            camOverlay?.qrScanMode = qrScanMode
            if (qrScanMode) {
                camOverlay?.touchTool = Fold3DSCameraOverlayView.TouchTool.NONE
                mainHandler.removeCallbacks(qrScanTick)
                mainHandler.postDelayed(qrScanTick, 250L)
            } else {
                mainHandler.removeCallbacks(qrScanTick)
            }
            refreshCamUi()
        }
        camQrBtn = qrBtn
        val flipBtn = makeDarkCamBtn(context.getString(R.string.fold3ds_cam_switch), "#475569") {
            useFrontCamera = !useFrontCamera
            restartCamera()
        }
        val filterBtn = makeDarkCamBtn(context.getString(R.string.fold3ds_cam_filter_normal), "#7C3AED") {
            camFilterIdx = (camFilterIdx + 1) % 6
            applyCamFilter()
            refreshCamUi()
        }
        camFilterBtn = filterBtn
        row1.addView(qrBtn); row1.addView(flipBtn); row1.addView(filterBtn)
        botRoot.addView(row1)

        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (32 * dp).toInt()).apply { bottomMargin = (6 * dp).toInt() }
        }
        row2.addView(makeDarkCamBtn(context.getString(R.string.fold3ds_cam_tool_draw), "#0EA5E9") {
            qrScanMode = false; camOverlay?.qrScanMode = false; mainHandler.removeCallbacks(qrScanTick)
            if (camOverlay?.touchTool == Fold3DSCameraOverlayView.TouchTool.DRAW) {
                camPenIdx = (camPenIdx + 1) % camPenColors.size
            }
            camOverlay?.penColor = camPenColors[camPenIdx]
            camOverlay?.touchTool = Fold3DSCameraOverlayView.TouchTool.DRAW
            refreshCamUi()
        })
        row2.addView(makeDarkCamBtn(context.getString(R.string.fold3ds_cam_tool_sticker), "#F59E0B") {
            qrScanMode = false; camOverlay?.qrScanMode = false; mainHandler.removeCallbacks(qrScanTick)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.fold3ds_cam_pick_sticker)
                .setItems(stickerPalette) { _, which ->
                    camOverlay?.activeStickerEmoji = stickerPalette[which]
                    camOverlay?.touchTool = Fold3DSCameraOverlayView.TouchTool.STICKER
                    refreshCamUi()
                }.show()
        })
        row2.addView(makeDarkCamBtn("↩", "#334155") { camOverlay?.undoLast() })
        row2.addView(makeDarkCamBtn("🗑", "#334155") { camOverlay?.clearDoodles() })
        botRoot.addView(row2)

        // Big Authentic Center 3DS Shutter Button (A / L / R also snaps!)
        val shutter = TextView(context).apply {
            setText(R.string.fold3ds_cam_shutter_btn)
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#0284C7"))
            ).apply {
                cornerRadius = 18f * dp
                setStroke((2f * dp).toInt(), Color.argb(180, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                bottomMargin = (6 * dp).toInt()
            }
            setOnClickListener {
                if (qrScanMode) Toast.makeText(context, R.string.fold3ds_cam_qr_scanning_hint, Toast.LENGTH_SHORT).show()
                else captureCameraPhoto()
            }
        }
        Fold3DSAnimationUtils.attachJellyPress(shutter)
        camShutterBtn = shutter
        botRoot.addView(shutter)

        // Bottom Return + Gallery QR dock
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val backBtn = TextView(context).apply {
            text = context.getString(R.string.fold3ds_back_home_btn)
            setTextColor(Color.parseColor("#1F4060"))
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f).apply { marginEnd = (5 * dp).toInt() }
            setOnClickListener { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() }
        }
        val galBtn = TextView(context).apply {
            text = context.getString(R.string.fold3ds_cam_scan_gallery)
            setTextColor(Color.WHITE)
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1.1f)
            setOnClickListener { callbacks.onPickGalleryQrImage() }
        }
        Fold3DSAnimationUtils.attachJellyPress(backBtn, galBtn)
        dock.addView(backBtn); dock.addView(galBtn)
        botRoot.addView(dock)

        bottomContainer.addView(botRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyCamFilter()
        refreshCamUi()
    }

    private fun startCameraThread() {
        if (cameraThread != null) return
        val t = HandlerThread("Fold3DS-DualCam").also { it.start() }
        cameraThread = t
        cameraHandler = Handler(t.looper)
    }

    private fun stopCameraThread() {
        try { cameraThread?.quitSafely(); cameraThread?.join(350L) } catch (_: Throwable) {}
        cameraThread = null
        cameraHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun tryStartCamera() {
        if (!isCameraMounted) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            camPermOverlay?.visibility = View.VISIBLE
            return
        }
        camPermOverlay?.visibility = View.GONE
        val tv = camTexture ?: return
        if (!tv.isAvailable || cameraDevice != null) return

        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val want = if (useFrontCamera) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = try {
            mgr.cameraIdList.firstOrNull { mgr.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want }
                ?: mgr.cameraIdList.firstOrNull()
        } catch (_: Throwable) { null } ?: return

        try {
            val chars = mgr.getCameraCharacteristics(id)
            val sizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)
            if (!sizes.isNullOrEmpty()) {
                previewSize = sizes.filter { it.width <= 1920 && it.height <= 1440 }.maxByOrNull { it.width * it.height } ?: sizes[0]
            }
            configurePreviewTransform(tv.width, tv.height)
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!isCameraMounted) { camera.close(); return }
                    cameraDevice = camera
                    createPreviewSession(camera)
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); cameraDevice = null }
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); cameraDevice = null }
            }, cameraHandler)
        } catch (e: Throwable) {
            Log.error("[Fold3DSDualCam] Open failed: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun createPreviewSession(camera: CameraDevice) {
        val st = camTexture?.surfaceTexture ?: return
        try {
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            val surface = Surface(st)
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null || !isCameraMounted) return
                    captureSession = session
                    try { session.setRepeatingRequest(req.build(), null, cameraHandler) } catch (_: Throwable) {}
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {}
            }, cameraHandler)
        } catch (_: Throwable) {}
    }

    private fun closeCamera() {
        try { captureSession?.close() } catch (_: Throwable) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Throwable) {}
        cameraDevice = null
    }

    private fun restartCamera() {
        closeCamera()
        tryStartCamera()
    }

    @Suppress("DEPRECATION")
    private fun configurePreviewTransform(viewW: Int, viewH: Int) {
        val tv = camTexture ?: return
        if (viewW <= 0 || viewH <= 0) return
        val rot = activityProvider()?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val m = Matrix()
        val cx = viewW * 0.5f; val cy = viewH * 0.5f
        val land = rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270
        val bw = if (land) previewSize.width.toFloat() else previewSize.height.toFloat()
        val bh = if (land) previewSize.height.toFloat() else previewSize.width.toFloat()
        val sc = maxOf(viewW / bw, viewH / bh)
        m.setScale((bw * sc) / viewW, (bh * sc) / viewH, cx, cy)
        if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) m.postRotate(90f * (rot - 2), cx, cy)
        else if (rot == Surface.ROTATION_180) m.postRotate(180f, cx, cy)
        tv.setTransform(m)
    }

    private fun camColorMatrix(): ColorMatrix? = when (camFilterIdx) {
        1 -> ColorMatrix(floatArrayOf(1.18f, 0.14f, 0.04f, 0f, 12f, 0.05f, 1.05f, 0.04f, 0f, 6f, 0f, 0.06f, 0.82f, 0f, -8f, 0f, 0f, 0f, 1f, 0f))
        2 -> ColorMatrix().apply { setSaturation(1.65f) }
        3 -> ColorMatrix().apply { setSaturation(0f) }
        else -> null
    }

    private fun applyCamFilter() {
        val cm = camColorMatrix()
        camTexture?.setLayerType(View.LAYER_TYPE_HARDWARE, cm?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
        camOverlay?.frameStyle = when (camFilterIdx) {
            4 -> Fold3DSCameraOverlayView.FrameStyle.SPARKLE
            5 -> Fold3DSCameraOverlayView.FrameStyle.CLASSIC_3DS
            else -> Fold3DSCameraOverlayView.FrameStyle.NONE
        }
    }

    private fun captureCameraPhoto() {
        val tv = camTexture ?: return
        if (!tv.isAvailable) return
        val raw = tv.bitmap ?: return
        Fold3DSSoundEffects.playShutter(context)
        camFlashView?.let { f ->
            f.visibility = View.VISIBLE; f.alpha = 0.88f
            f.animate().alpha(0f).setDuration(210L).withEndAction { f.visibility = View.GONE }.start()
        }
        val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { camColorMatrix()?.let { colorFilter = ColorMatrixColorFilter(it) } }
        c.drawBitmap(raw, 0f, 0f, p)
        raw.recycle()
        camOverlay?.renderCreativeDecorationsOnto(c, out.width.toFloat(), out.height.toFloat())
        val ok = try { Fold3DSScreenshotHelper.saveBitmapToGallery(context, out, "3DS_CAM") } finally { out.recycle() }
        if (ok) {
            Fold3DSNotificationsStore.post(
                context, Fold3DSNotificationsStore.Category.SYSTEM, "📷",
                context.getString(R.string.fold3ds_notice_photo_title),
                context.getString(R.string.fold3ds_notice_photo_body)
            )
            callbacks.onNotificationPosted()
        }
        Toast.makeText(context, if (ok) R.string.fold3ds_cam_saved_toast else R.string.fold3ds_screenshot_failed_toast, Toast.LENGTH_SHORT).show()
    }

    private fun handleDecodedQr(qr: Fold3DSQrHelper.DecodedQr) {
        qrDialogOpen = true
        Fold3DSSoundEffects.playGiftUnwrap(context)
        val b = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_cam_qr_result_title)
            .setMessage(qr.rawText)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { qrDialogOpen = false }
        when (qr.kind) {
            Fold3DSQrHelper.PayloadKind.URL -> b.setPositiveButton(R.string.fold3ds_cam_qr_open_browser) { _, _ ->
                callbacks.onOpenScannedUrlInBrowser(qr.rawText)
            }
            Fold3DSQrHelper.PayloadKind.FRIEND_CODE -> {
                val fc = qr.extractedFriendCode ?: qr.rawText
                b.setPositiveButton(R.string.fold3ds_cam_qr_add_friend) { _, _ ->
                    Fold3DSFriendsStore.addFriend(context, "QR Player", fc, "🎮", "QR")
                    Toast.makeText(context, context.getString(R.string.fold3ds_cam_qr_friend_added, fc), Toast.LENGTH_SHORT).show()
                }
            }
            Fold3DSQrHelper.PayloadKind.TEXT -> b.setPositiveButton(R.string.fold3ds_cam_qr_copy) { _, _ ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("3DS QR", qr.rawText))
                Toast.makeText(context, R.string.fold3ds_cam_qr_copied, Toast.LENGTH_SHORT).show()
            }
        }
        b.show()
    }

    private fun refreshCamUi() {
        camQrBtn?.setText(if (qrScanMode) R.string.fold3ds_cam_photo_mode else R.string.fold3ds_cam_qr_mode)
        camFilterBtn?.setText(when (camFilterIdx) {
            1 -> R.string.fold3ds_cam_filter_warm; 2 -> R.string.fold3ds_cam_filter_vivid
            3 -> R.string.fold3ds_cam_filter_mono; 4 -> R.string.fold3ds_cam_filter_sparkle
            5 -> R.string.fold3ds_cam_filter_3dsframe; else -> R.string.fold3ds_cam_filter_normal
        })
        camShutterBtn?.setText(if (qrScanMode) R.string.fold3ds_cam_qr_active_btn else R.string.fold3ds_cam_shutter_btn)
        camStatusTv?.setText(if (qrScanMode) R.string.fold3ds_cam_status_qr else R.string.fold3ds_cam_status_photo)
    }

    private fun makeDarkCamBtn(label: String, hex: String, onClick: () -> Unit): TextView {
        val tv = TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(hex))
                cornerRadius = 8f * dp
                setStroke((1f * dp).toInt(), Color.argb(90, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4 * dp).toInt() }
            setOnClickListener { Fold3DSSoundEffects.playCursorMove(context); onClick() }
        }
        Fold3DSAnimationUtils.attachJellyPress(tv)
        return tv
    }

    // ==================== 2. DUAL-SCREEN NINTENDO 3DS SOUND ====================

    fun mountSound() {
        teardownActive()
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        Fold3DSBgmEngine.stop()
        isSoundMounted = true
        soundShowMusicTab = false

        // TOP SCREEN: Full 5:3 Interactive Green Parakeet / Star Tunnel / Pulse / Aurora Stage!
        val vis = Fold3DSSoundVisualizerView(context).apply {
            onParakeetTapped = { Fold3DSSoundEffects.playParakeetChirp(context) }
        }
        soundVisView = vis
        topContainer.addView(vis, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderSoundBottomDeck()
    }

    private fun renderSoundBottomDeck() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F0FDF4"), Color.parseColor("#DCFCE7"))
            )
            setPadding((6 * dp).toInt(), (5 * dp).toInt(), (6 * dp).toInt(), 0)
        }

        // Row 1: 4 Playable 3DS Sound Percussion Toys + Visualizer Mode Switch
        val percRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (26 * dp).toInt()).apply { bottomMargin = (5 * dp).toInt() }
        }
        val addPerc = { txt: String, act: () -> Unit ->
            val b = TextView(context).apply {
                text = txt; textSize = 9.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#166534"))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.WHITE, Color.parseColor("#BBF7D0"))).apply {
                    cornerRadius = 7f * dp; setStroke((1f * dp).toInt(), Color.parseColor("#4ADE80"))
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (3 * dp).toInt() }
                setOnClickListener { act(); soundVisView?.triggerBeatImpulse(0.92f) }
            }
            Fold3DSAnimationUtils.attachJellyPress(b)
            percRow.addView(b)
        }
        addPerc("🥁") { Fold3DSSoundEffects.playPercussionDrum(context) }
        addPerc("🔔") { Fold3DSSoundEffects.playPercussionTambourine(context) }
        addPerc("👏") { Fold3DSSoundEffects.playPercussionClap(context) }
        addPerc("🪵") { Fold3DSSoundEffects.playPercussionWoodblock(context) }
        addPerc("🎨 视觉") {
            val v = soundVisView ?: return@addPerc
            v.visualizerMode = (v.visualizerMode + 1) % Fold3DSSoundVisualizerView.MODE_COUNT
            Fold3DSSoundEffects.playCursorMove(context)
        }
        root.addView(percRow)

        // Row 2: Tab Switch (Voice Changer vs Local Music)
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (26 * dp).toInt()).apply { bottomMargin = (5 * dp).toInt() }
        }
        val recTab = makeSoundTab(context.getString(R.string.fold3ds_sound_tab_recorder), !soundShowMusicTab) {
            soundShowMusicTab = false; renderSoundBottomDeck()
        }
        val musTab = makeSoundTab(context.getString(R.string.fold3ds_sound_tab_music), soundShowMusicTab) {
            soundShowMusicTab = true; renderSoundBottomDeck()
        }
        tabRow.addView(recTab); tabRow.addView(musTab)
        root.addView(tabRow)

        // Row 3: Mode Controls
        val midBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        if (!soundShowMusicTab) {
            val slotInfo = Fold3DSSoundDspEngine.getClipInfo(context, soundSlot)
            val pickRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (27 * dp).toInt()).apply { bottomMargin = (5 * dp).toInt() }
            }
            val slotText = if (slotInfo.exists) context.getString(R.string.fold3ds_sound_slot_filled, soundSlot + 1, String.format(Locale.US, "%.1f", slotInfo.durationSec))
            else context.getString(R.string.fold3ds_sound_slot_empty, soundSlot + 1)
            pickRow.addView(makeSoundTab(slotText, false) { showSlotPicker() })
            pickRow.addView(makeSoundTab(context.getString(R.string.fold3ds_sound_filter_btn_fmt, filterLabel(soundFilter)), true) { showFilterPicker() })
            midBox.addView(pickRow)

            val actRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (30 * dp).toInt()).apply { bottomMargin = (3 * dp).toInt() }
            }
            val recBtn = makeSoundTab(context.getString(R.string.fold3ds_sound_record_btn), true) {
                if (Fold3DSSoundDspEngine.isRecording()) Fold3DSSoundDspEngine.stopAll()
                else if (Fold3DSSoundDspEngine.hasRecordPermission(context)) startVoiceRecording()
                else callbacks.onRequestMicPermission()
            }
            val playBtn = makeSoundTab(context.getString(R.string.fold3ds_sound_play_btn), false) { playSelectedVoiceClip() }
            soundRecBtn = recBtn; soundPlayBtn = playBtn
            actRow.addView(recBtn); actRow.addView(playBtn)
            midBox.addView(actRow)

            val st = TextView(context).apply {
                setText(R.string.fold3ds_sound_rec_ready_hint)
                setTextColor(Color.parseColor("#475569"))
                textSize = 9.5f
                gravity = Gravity.CENTER
            }
            soundStatusTv = st
            midBox.addView(st)
        } else {
            val titleTv = TextView(context).apply {
                text = musicUri?.let { "🎵 ${resolveAudioName(it)}" } ?: context.getString(R.string.fold3ds_sound_music_empty)
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt())
            }
            soundMusicTitleTv = titleTv
            midBox.addView(titleTv)

            val mRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (32 * dp).toInt())
            }
            mRow.addView(makeSoundTab(context.getString(R.string.fold3ds_sound_music_pick), false) { callbacks.onPickLocalAudioFile() })
            val mpBtn = makeSoundTab(context.getString(if (isMusicPlaying) R.string.fold3ds_sound_pause_btn else R.string.fold3ds_sound_play_btn), true) { toggleMusicPlay() }
            soundMusicPlayBtn = mpBtn
            mRow.addView(mpBtn)
            midBox.addView(mRow)
        }

        // Compact Pitch & Speed Sliders
        val sliderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (3 * dp).toInt(), 0, (2 * dp).toInt())
        }
        val pitchLbl = TextView(context).apply {
            text = "音调 ${String.format(Locale.US, "%.1f", soundPitch)}×"; textSize = 9f; setTextColor(Color.parseColor("#166534")); setTypeface(typeface, Typeface.BOLD)
        }
        val pitchSeek = SeekBar(context).apply {
            max = 130; progress = ((soundPitch - 0.55f) * 100f).toInt().coerceIn(0, 130)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    soundPitch = 0.55f + p * 0.01f
                    pitchLbl.text = "音调 ${String.format(Locale.US, "%.1f", soundPitch)}×"
                    applyLiveMusicParams()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val speedLbl = TextView(context).apply {
            text = "速 ${String.format(Locale.US, "%.1f", soundSpeed)}×"; textSize = 9f; setTextColor(Color.parseColor("#0284C7")); setTypeface(typeface, Typeface.BOLD)
        }
        val speedSeek = SeekBar(context).apply {
            max = 130; progress = ((soundSpeed - 0.55f) * 100f).toInt().coerceIn(0, 130)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    soundSpeed = 0.55f + p * 0.01f
                    speedLbl.text = "速 ${String.format(Locale.US, "%.1f", soundSpeed)}×"
                    applyLiveMusicParams()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        sliderRow.addView(pitchLbl); sliderRow.addView(pitchSeek); sliderRow.addView(speedLbl); sliderRow.addView(speedSeek)
        midBox.addView(sliderRow)
        root.addView(midBox)

        // Bottom Return Dock
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val back = TextView(context).apply {
            text = context.getString(R.string.fold3ds_back_home_btn)
            setTextColor(Color.parseColor("#1F4060")); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (27 * dp).toInt())
            setOnClickListener { Fold3DSSoundEffects.playHomeClose(context); callbacks.onCloseToHome() }
        }
        Fold3DSAnimationUtils.attachJellyPress(back)
        dock.addView(back)
        root.addView(dock)
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun startVoiceRecording() {
        stopMusicPlayback()
        soundVisView?.isRecordingGlow = true
        soundRecBtn?.setText(R.string.fold3ds_sound_stop_rec_btn)
        Fold3DSSoundDspEngine.startRecording(
            context, soundSlot,
            onLevel = { lvl, sec ->
                if (isSoundMounted) {
                    soundVisView?.pushAudioLevel(lvl)
                    soundStatusTv?.text = context.getString(R.string.fold3ds_sound_recording_sec, String.format(Locale.US, "%.1f", sec), Fold3DSSoundDspEngine.MAX_RECORD_SECONDS)
                }
            },
            onFinished = { saved, dur ->
                if (isSoundMounted) {
                    soundVisView?.isRecordingGlow = false
                    renderSoundBottomDeck()
                    if (saved) Fold3DSSoundEffects.playPinToggle(context)
                    soundStatusTv?.text = if (saved) context.getString(R.string.fold3ds_sound_recorded_done, String.format(Locale.US, "%.1f", dur))
                    else context.getString(R.string.fold3ds_sound_rec_too_short)
                }
            }
        )
    }

    private fun playSelectedVoiceClip() {
        if (Fold3DSSoundDspEngine.isPlayingClip()) { Fold3DSSoundDspEngine.stopAll(); return }
        stopMusicPlayback()
        val ok = Fold3DSSoundDspEngine.playClipWithDsp(
            context, soundSlot, soundFilter, soundPitch, soundSpeed,
            onLevel = { lvl, p ->
                if (isSoundMounted) {
                    soundVisView?.pushAudioLevel(lvl)
                    soundStatusTv?.text = context.getString(R.string.fold3ds_sound_playing_pct, (p * 100).toInt())
                }
            },
            onFinished = {
                if (isSoundMounted) {
                    soundPlayBtn?.setText(R.string.fold3ds_sound_play_btn)
                    soundStatusTv?.setText(R.string.fold3ds_sound_rec_ready_hint)
                }
            }
        )
        if (ok) soundPlayBtn?.setText(R.string.fold3ds_sound_stop_btn)
        else Toast.makeText(context, R.string.fold3ds_sound_slot_empty_toast, Toast.LENGTH_SHORT).show()
    }

    private fun loadAndPlayMusicUri(uri: Uri) {
        Fold3DSSoundDspEngine.stopAll()
        stopMusicPlayback()
        musicUri = uri
        try {
            val mp = MediaPlayer().apply {
                setDataSource(context, uri)
                setOnCompletionListener {
                    isMusicPlaying = false
                    mainHandler.removeCallbacks(musicPulseTick)
                    if (isSoundMounted) soundMusicPlayBtn?.setText(R.string.fold3ds_sound_play_btn)
                }
                prepare()
            }
            mediaPlayer = mp
            applyLiveMusicParams()
            mp.start()
            isMusicPlaying = true
            soundMusicTitleTv?.text = "🎵 ${resolveAudioName(uri)}"
            soundMusicPlayBtn?.setText(R.string.fold3ds_sound_pause_btn)
            mainHandler.removeCallbacks(musicPulseTick)
            mainHandler.post(musicPulseTick)
        } catch (_: Throwable) {
            Toast.makeText(context, R.string.fold3ds_sound_music_load_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleMusicPlay() {
        val mp = mediaPlayer
        if (mp == null) {
            musicUri?.let { loadAndPlayMusicUri(it) } ?: callbacks.onPickLocalAudioFile()
            return
        }
        if (mp.isPlaying) {
            mp.pause(); isMusicPlaying = false; mainHandler.removeCallbacks(musicPulseTick)
            soundMusicPlayBtn?.setText(R.string.fold3ds_sound_play_btn)
        } else {
            applyLiveMusicParams(); mp.start(); isMusicPlaying = true
            soundMusicPlayBtn?.setText(R.string.fold3ds_sound_pause_btn)
            mainHandler.post(musicPulseTick)
        }
    }

    private fun stopMusicPlayback() {
        isMusicPlaying = false
        mainHandler.removeCallbacks(musicPulseTick)
        try { mediaPlayer?.stop() } catch (_: Throwable) {}
        try { mediaPlayer?.release() } catch (_: Throwable) {}
        mediaPlayer = null
    }

    private fun applyLiveMusicParams() {
        val mp = mediaPlayer ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val wasPlaying = mp.isPlaying
                val params = mp.playbackParams
                params.pitch = soundPitch.coerceIn(0.55f, 1.85f)
                params.speed = soundSpeed.coerceIn(0.55f, 1.85f)
                mp.playbackParams = params
                if (!wasPlaying && mp.isPlaying) mp.pause()
            } catch (_: Throwable) {}
        }
    }

    private fun showSlotPicker() {
        val labels = Array(Fold3DSSoundDspEngine.MAX_CLIPS) { idx ->
            val info = Fold3DSSoundDspEngine.getClipInfo(context, idx)
            if (info.exists) context.getString(R.string.fold3ds_sound_slot_filled, idx + 1, String.format(Locale.US, "%.1f", info.durationSec))
            else context.getString(R.string.fold3ds_sound_slot_empty, idx + 1)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_sound_pick_slot_title)
            .setSingleChoiceItems(labels, soundSlot) { d, which -> soundSlot = which; d.dismiss(); renderSoundBottomDeck() }
            .show()
    }

    private fun showFilterPicker() {
        val all = Fold3DSSoundDspEngine.VoiceFilter.entries
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.fold3ds_sound_pick_filter_title)
            .setSingleChoiceItems(all.map { filterLabel(it) }.toTypedArray(), soundFilter.ordinal) { d, which ->
                soundFilter = all[which]; d.dismiss(); renderSoundBottomDeck()
            }.show()
    }

    private fun filterLabel(f: Fold3DSSoundDspEngine.VoiceFilter): String = when (f) {
        Fold3DSSoundDspEngine.VoiceFilter.NORMAL -> context.getString(R.string.fold3ds_sound_filter_normal)
        Fold3DSSoundDspEngine.VoiceFilter.PARAKEET -> context.getString(R.string.fold3ds_sound_filter_parakeet)
        Fold3DSSoundDspEngine.VoiceFilter.ROBOT -> context.getString(R.string.fold3ds_sound_filter_robot)
        Fold3DSSoundDspEngine.VoiceFilter.ECHO -> context.getString(R.string.fold3ds_sound_filter_echo)
        Fold3DSSoundDspEngine.VoiceFilter.RETRO_8BIT -> context.getString(R.string.fold3ds_sound_filter_8bit)
        Fold3DSSoundDspEngine.VoiceFilter.GIANT -> context.getString(R.string.fold3ds_sound_filter_giant)
    }

    private fun resolveAudioName(uri: Uri): String = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment ?: "Audio"
    } catch (_: Throwable) { uri.lastPathSegment ?: "Audio" }

    private fun makeSoundTab(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        val tv = TextView(context).apply {
            text = label; textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(if (primary) Color.WHITE else Color.parseColor("#166534"))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (primary) intArrayOf(Color.parseColor("#22C55E"), Color.parseColor("#15803D"))
                else intArrayOf(Color.WHITE, Color.parseColor("#DCFCE7"))
            ).apply { cornerRadius = 8f * dp; setStroke((1f * dp).toInt(), Color.parseColor("#4ADE80")) }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4 * dp).toInt() }
            setOnClickListener { Fold3DSSoundEffects.playCursorMove(context); onClick() }
        }
        Fold3DSAnimationUtils.attachJellyPress(tv)
        return tv
    }
}
