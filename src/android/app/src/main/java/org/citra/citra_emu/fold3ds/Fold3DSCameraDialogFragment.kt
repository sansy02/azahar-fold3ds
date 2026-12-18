// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.atomic.AtomicBoolean
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsCameraBinding
import org.citra.citra_emu.utils.Log

/**
 * Authentic Nintendo 3DS Quick Camera & QR Scanner (L + R 快捷相机):
 * - Live Camera2 rear/front preview with orientation-aware Matrix fit
 * - 6 Creative Modes: Normal / Retro Warm / Pop Vivid / Mono Noir / Sparkle Frame / 3DS Polaroid
 * - Live Graffiti Brush Drawing + 3DS Emoji Stickers composited into Gallery PNGs
 * - Real-time offline ZXing QR Code Scanner + Gallery QR Decoder (opens URLs in 3DS Browser or
 *   adds 12-digit Friend Codes directly to Friend List!)
 */
class Fold3DSCameraDialogFragment : DialogFragment() {

    private enum class CreativeMode {
        NORMAL,
        RETRO_WARM,
        POP_VIVID,
        MONO_NOIR,
        SPARKLE_FRAME,
        CLASSIC_3DS_FRAME
    }

    private var _binding: DialogFold3dsCameraBinding? = null
    private val binding get() = _binding!!

    private var useFrontCamera: Boolean = false
    private var qrScanMode: Boolean = false
    private var creativeMode: CreativeMode = CreativeMode.NORMAL
    private var penColorIdx: Int = 0
    private val penColors = intArrayOf(
        Color.parseColor("#38BDF8"),
        Color.parseColor("#FB7185"),
        Color.parseColor("#FACC15"),
        Color.WHITE
    )
    private val stickerPalette = arrayOf("⭐", "❤️", "✨", "👑", "🎀", "🎮", "🔥", "🌸")

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSize: Size = Size(1280, 960)
    private var sensorOrientation: Int = 90

    private val qrDecodingBusy = AtomicBoolean(false)
    private var qrResultDialogShowing: Boolean = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val qrScanTick: Runnable = object : Runnable {
        override fun run() {
            val b = _binding ?: return
            if (!qrScanMode || !isAdded) return
            if (!qrResultDialogShowing && b.textureCamPreview.isAvailable && qrDecodingBusy.compareAndSet(false, true)) {
                val frame = try {
                    b.textureCamPreview.getBitmap(480, 360)
                } catch (_: Throwable) {
                    null
                }
                if (frame != null) {
                    Thread({
                        val decoded = try {
                            Fold3DSQrHelper.decodeBitmap(frame)
                        } finally {
                            if (!frame.isRecycled) frame.recycle()
                            qrDecodingBusy.set(false)
                        }
                        if (decoded != null) {
                            mainHandler.post {
                                if (isAdded && _binding != null && !qrResultDialogShowing) {
                                    handleDecodedQr(decoded)
                                }
                            }
                        }
                    }, "Fold3DS-QRScan").start()
                } else {
                    qrDecodingBusy.set(false)
                }
            }
            mainHandler.postDelayed(this, 380L)
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (_binding != null && isAdded) {
                binding.panelCamPermission.visibility = View.GONE
                tryStartCamera()
            }
        } else {
            context?.let {
                Toast.makeText(it, R.string.fold3ds_cam_perm_denied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickGalleryQrLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val ctx = context ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        Thread({
            val decoded = Fold3DSQrHelper.decodeImageUri(ctx, uri)
            mainHandler.post {
                if (!isAdded || _binding == null) return@post
                if (decoded != null) {
                    handleDecodedQr(decoded)
                } else {
                    Toast.makeText(ctx, R.string.fold3ds_cam_qr_not_found, Toast.LENGTH_SHORT).show()
                }
            }
        }, "Fold3DS-GalleryQR").start()
    }

    var onPhotoOrQrEventCallback: (() -> Unit)? = null
    var onOpenUrlInBrowserCallback: ((String) -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsCameraBinding.inflate(inflater, container, false)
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

        val dp = resources.displayMetrics.density
        binding.root.background = GradientDrawable().apply {
            setColor(Color.parseColor("#0F172A"))
            cornerRadius = 18f * dp
            setStroke((2f * dp).toInt(), Color.parseColor("#38BDF8"))
        }

        binding.btnCamClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.btnCamGrantPerm.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnCamSwitch.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            useFrontCamera = !useFrontCamera
            restartCamera()
        }

        binding.btnCamQrMode.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            qrScanMode = !qrScanMode
            binding.viewCamOverlay.qrScanMode = qrScanMode
            if (qrScanMode) {
                binding.viewCamOverlay.touchTool = Fold3DSCameraOverlayView.TouchTool.NONE
                mainHandler.removeCallbacks(qrScanTick)
                mainHandler.postDelayed(qrScanTick, 250L)
            } else {
                mainHandler.removeCallbacks(qrScanTick)
            }
            refreshControlsUi()
        }

        binding.btnCamFilter.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            val all = CreativeMode.entries
            creativeMode = all[(creativeMode.ordinal + 1) % all.size]
            applyCreativeModeVisuals()
            refreshControlsUi()
        }

        binding.btnCamDraw.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            qrScanMode = false
            binding.viewCamOverlay.qrScanMode = false
            mainHandler.removeCallbacks(qrScanTick)
            if (binding.viewCamOverlay.touchTool == Fold3DSCameraOverlayView.TouchTool.DRAW) {
                penColorIdx = (penColorIdx + 1) % penColors.size
                binding.viewCamOverlay.penColor = penColors[penColorIdx]
            } else {
                binding.viewCamOverlay.touchTool = Fold3DSCameraOverlayView.TouchTool.DRAW
                binding.viewCamOverlay.penColor = penColors[penColorIdx]
            }
            refreshControlsUi()
        }

        binding.btnCamSticker.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            qrScanMode = false
            binding.viewCamOverlay.qrScanMode = false
            mainHandler.removeCallbacks(qrScanTick)
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.fold3ds_cam_pick_sticker)
                .setItems(stickerPalette) { _, which ->
                    binding.viewCamOverlay.activeStickerEmoji = stickerPalette[which]
                    binding.viewCamOverlay.touchTool = Fold3DSCameraOverlayView.TouchTool.STICKER
                    refreshControlsUi()
                }
                .show()
        }

        binding.btnCamUndo.setOnClickListener {
            if (binding.viewCamOverlay.undoLast()) {
                Fold3DSSoundEffects.playBackCancel(ctx)
            }
        }

        binding.btnCamClear.setOnClickListener {
            binding.viewCamOverlay.clearDoodles()
            Fold3DSSoundEffects.playBackCancel(ctx)
        }

        binding.btnCamScanGallery.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            pickGalleryQrLauncher.launch(arrayOf("image/*"))
        }

        binding.btnCamShutter.setOnClickListener {
            if (qrScanMode) {
                // Force immediate QR scan attempt on tap
                Toast.makeText(ctx, R.string.fold3ds_cam_qr_scanning_hint, Toast.LENGTH_SHORT).show()
            } else {
                captureAndSavePhoto()
            }
        }

        binding.textureCamPreview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                tryStartCamera()
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configurePreviewTransform(width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnCamClose,
            binding.btnCamQrMode,
            binding.btnCamSwitch,
            binding.btnCamFilter,
            binding.btnCamDraw,
            binding.btnCamSticker,
            binding.btnCamUndo,
            binding.btnCamClear,
            binding.btnCamScanGallery,
            binding.btnCamShutter
        )

        applyCreativeModeVisuals()
        refreshControlsUi()
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    override fun onResume() {
        super.onResume()
        startCameraThread()
        if (binding.textureCamPreview.isAvailable) {
            tryStartCamera()
        }
        if (qrScanMode) {
            mainHandler.removeCallbacks(qrScanTick)
            mainHandler.postDelayed(qrScanTick, 350L)
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(qrScanTick)
        closeCamera()
        stopCameraThread()
        super.onPause()
    }

    private fun startCameraThread() {
        if (cameraThread != null) return
        val t = HandlerThread("Fold3DS-Camera2").also { it.start() }
        cameraThread = t
        cameraHandler = Handler(t.looper)
    }

    private fun stopCameraThread() {
        try {
            cameraThread?.quitSafely()
            cameraThread?.join(400L)
        } catch (_: Throwable) {
        }
        cameraThread = null
        cameraHandler = null
    }

    private fun hasCameraPermission(): Boolean {
        val ctx = context ?: return false
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun tryStartCamera() {
        val ctx = context ?: return
        if (!hasCameraPermission()) {
            binding.panelCamPermission.visibility = View.VISIBLE
            return
        }
        binding.panelCamPermission.visibility = View.GONE
        if (!binding.textureCamPreview.isAvailable) return
        if (cameraDevice != null) return

        val mgr = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val chosenId = pickCameraId(mgr, useFrontCamera) ?: pickCameraId(mgr, !useFrontCamera) ?: return
        try {
            val chars = mgr.getCameraCharacteristics(chosenId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java)
            if (!sizes.isNullOrEmpty()) {
                previewSize = sizes
                    .filter { it.width <= 1920 && it.height <= 1440 }
                    .maxByOrNull { it.width * it.height }
                    ?: sizes[0]
            }
            configurePreviewTransform(binding.textureCamPreview.width, binding.textureCamPreview.height)
            mgr.openCamera(chosenId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createPreviewSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    Log.error("[Fold3DSCamera] Camera2 error $error")
                }
            }, cameraHandler)
        } catch (e: Throwable) {
            Log.error("[Fold3DSCamera] Open camera failed: ${e.message}")
        }
    }

    private fun pickCameraId(mgr: CameraManager, front: Boolean): String? {
        val want = if (front) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        return try {
            mgr.cameraIdList.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == want
            }
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun createPreviewSession(camera: CameraDevice) {
        val texture = _binding?.textureCamPreview?.surfaceTexture ?: return
        try {
            texture.setDefaultBufferSize(previewSize.width, previewSize.height)
            val surface = Surface(texture)
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
            }
            camera.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(req.build(), null, cameraHandler)
                        } catch (_: Throwable) {
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.error("[Fold3DSCamera] Preview session configure failed")
                    }
                },
                cameraHandler
            )
        } catch (e: Throwable) {
            Log.error("[Fold3DSCamera] Create preview failed: ${e.message}")
        }
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
        } catch (_: Throwable) {
        }
        captureSession = null
        try {
            cameraDevice?.close()
        } catch (_: Throwable) {
        }
        cameraDevice = null
    }

    private fun restartCamera() {
        closeCamera()
        tryStartCamera()
    }

    @Suppress("DEPRECATION")
    private fun configurePreviewTransform(viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0 || _binding == null) return
        val rotation = activity?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val matrix = Matrix()
        val cx = viewW * 0.5f
        val cy = viewH * 0.5f

        val isLandscapeDisplay = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val bufferW = if (isLandscapeDisplay) previewSize.width.toFloat() else previewSize.height.toFloat()
        val bufferH = if (isLandscapeDisplay) previewSize.height.toFloat() else previewSize.width.toFloat()

        // Center-crop scale so viewfinder fills cleanly without stretching on Z Fold7
        val scale = maxOf(viewW / bufferW, viewH / bufferH)
        val sx = (bufferW * scale) / viewW
        val sy = (bufferH * scale) / viewH
        matrix.setScale(sx, sy, cx, cy)

        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            matrix.postRotate(90f * (rotation - 2), cx, cy)
        } else if (rotation == Surface.ROTATION_180) {
            matrix.postRotate(180f, cx, cy)
        }
        binding.textureCamPreview.setTransform(matrix)
    }

    private fun createColorMatrixForMode(mode: CreativeMode): ColorMatrix? = when (mode) {
        CreativeMode.RETRO_WARM -> ColorMatrix(
            floatArrayOf(
                1.18f, 0.14f, 0.04f, 0f, 12f,
                0.05f, 1.05f, 0.04f, 0f, 6f,
                0.00f, 0.06f, 0.82f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        CreativeMode.POP_VIVID -> ColorMatrix().apply { setSaturation(1.65f) }
        CreativeMode.MONO_NOIR -> ColorMatrix().apply { setSaturation(0f) }
        else -> null
    }

    private fun applyCreativeModeVisuals() {
        val cm = createColorMatrixForMode(creativeMode)
        if (cm != null) {
            val layerPaint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
            binding.textureCamPreview.setLayerType(View.LAYER_TYPE_HARDWARE, layerPaint)
        } else {
            binding.textureCamPreview.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }

        binding.viewCamOverlay.frameStyle = when (creativeMode) {
            CreativeMode.SPARKLE_FRAME -> Fold3DSCameraOverlayView.FrameStyle.SPARKLE
            CreativeMode.CLASSIC_3DS_FRAME -> Fold3DSCameraOverlayView.FrameStyle.CLASSIC_3DS
            else -> Fold3DSCameraOverlayView.FrameStyle.NONE
        }
    }

    private fun captureAndSavePhoto() {
        val ctx = context ?: return
        if (!binding.textureCamPreview.isAvailable) {
            Toast.makeText(ctx, R.string.fold3ds_cam_not_ready, Toast.LENGTH_SHORT).show()
            return
        }
        val raw = binding.textureCamPreview.bitmap ?: return
        Fold3DSSoundEffects.playShutter(ctx)

        // Authentic 3DS white shutter flash
        binding.viewCamFlash.visibility = View.VISIBLE
        binding.viewCamFlash.alpha = 0.88f
        binding.viewCamFlash.animate()
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                if (_binding != null) binding.viewCamFlash.visibility = View.GONE
            }
            .start()

        val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            createColorMatrixForMode(creativeMode)?.let {
                colorFilter = ColorMatrixColorFilter(it)
            }
        }
        canvas.drawBitmap(raw, 0f, 0f, paint)
        raw.recycle()

        // Composite active 3DS decorative frame + graffiti doodles + stickers!
        binding.viewCamOverlay.renderCreativeDecorationsOnto(canvas, out.width.toFloat(), out.height.toFloat())

        val ok = try {
            Fold3DSScreenshotHelper.saveBitmapToGallery(ctx, out, "3DS_CAM")
        } finally {
            out.recycle()
        }
        if (ok) {
            Fold3DSNotificationsStore.post(
                ctx,
                Fold3DSNotificationsStore.Category.SYSTEM,
                "📷",
                getString(R.string.fold3ds_notice_photo_title),
                getString(R.string.fold3ds_notice_photo_body)
            )
            onPhotoOrQrEventCallback?.invoke()
        }
        Toast.makeText(
            ctx,
            if (ok) R.string.fold3ds_cam_saved_toast else R.string.fold3ds_screenshot_failed_toast,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun handleDecodedQr(qr: Fold3DSQrHelper.DecodedQr) {
        val ctx = context ?: return
        qrResultDialogShowing = true
        Fold3DSSoundEffects.playGiftUnwrap(ctx)

        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_cam_qr_result_title)
            .setMessage(qr.rawText)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { qrResultDialogShowing = false }

        when (qr.kind) {
            Fold3DSQrHelper.PayloadKind.URL -> {
                builder.setPositiveButton(R.string.fold3ds_cam_qr_open_browser) { _, _ ->
                    dismiss()
                    onOpenUrlInBrowserCallback?.invoke(qr.rawText)
                }
                builder.setNeutralButton(R.string.fold3ds_cam_qr_copy) { _, _ ->
                    copyToClipboard(ctx, qr.rawText)
                }
            }

            Fold3DSQrHelper.PayloadKind.FRIEND_CODE -> {
                val fc = qr.extractedFriendCode ?: qr.rawText
                builder.setPositiveButton(R.string.fold3ds_cam_qr_add_friend) { _, _ ->
                    Fold3DSFriendsStore.addFriend(
                        ctx,
                        nickname = "QR Player",
                        friendCode = fc,
                        avatarEmoji = "🎮",
                        note = "QR"
                    )
                    Toast.makeText(
                        ctx,
                        getString(R.string.fold3ds_cam_qr_friend_added, fc),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                builder.setNeutralButton(R.string.fold3ds_cam_qr_copy) { _, _ ->
                    copyToClipboard(ctx, fc)
                }
            }

            Fold3DSQrHelper.PayloadKind.TEXT -> {
                builder.setPositiveButton(R.string.fold3ds_cam_qr_copy) { _, _ ->
                    copyToClipboard(ctx, qr.rawText)
                }
            }
        }
        builder.show()
    }

    private fun copyToClipboard(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("3DS QR", text))
        Toast.makeText(ctx, R.string.fold3ds_cam_qr_copied, Toast.LENGTH_SHORT).show()
    }

    private fun refreshControlsUi() {
        binding.btnCamQrMode.setText(
            if (qrScanMode) R.string.fold3ds_cam_photo_mode else R.string.fold3ds_cam_qr_mode
        )
        binding.btnCamFilter.setText(
            when (creativeMode) {
                CreativeMode.NORMAL -> R.string.fold3ds_cam_filter_normal
                CreativeMode.RETRO_WARM -> R.string.fold3ds_cam_filter_warm
                CreativeMode.POP_VIVID -> R.string.fold3ds_cam_filter_vivid
                CreativeMode.MONO_NOIR -> R.string.fold3ds_cam_filter_mono
                CreativeMode.SPARKLE_FRAME -> R.string.fold3ds_cam_filter_sparkle
                CreativeMode.CLASSIC_3DS_FRAME -> R.string.fold3ds_cam_filter_3dsframe
            }
        )
        val tool = binding.viewCamOverlay.touchTool
        binding.btnCamDraw.alpha = if (!qrScanMode && tool == Fold3DSCameraOverlayView.TouchTool.DRAW) 1.0f else 0.65f
        binding.btnCamSticker.alpha = if (!qrScanMode && tool == Fold3DSCameraOverlayView.TouchTool.STICKER) 1.0f else 0.65f
        binding.btnCamShutter.setText(
            if (qrScanMode) R.string.fold3ds_cam_qr_active_btn else R.string.fold3ds_cam_shutter_btn
        )
        binding.textCamStatus.setText(
            when {
                qrScanMode -> R.string.fold3ds_cam_status_qr
                tool == Fold3DSCameraOverlayView.TouchTool.DRAW -> R.string.fold3ds_cam_status_draw
                tool == Fold3DSCameraOverlayView.TouchTool.STICKER -> R.string.fold3ds_cam_status_sticker
                else -> R.string.fold3ds_cam_status_photo
            }
        )
    }

    override fun onDismiss(dialog: DialogInterface) {
        mainHandler.removeCallbacks(qrScanTick)
        closeCamera()
        stopCameraThread()
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        mainHandler.removeCallbacks(qrScanTick)
        closeCamera()
        stopCameraThread()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSCameraDialog"
    }
}
