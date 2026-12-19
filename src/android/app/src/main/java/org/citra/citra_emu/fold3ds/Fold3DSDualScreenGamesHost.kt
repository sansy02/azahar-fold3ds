// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R

/**
 * Embedded Dual-Screen Nintendo 3DS Motion & Camera Games Host:
 * 1. **AR Games**: Live Camera2 / Tabletop AR Archery, AR Fishing & AR Mii Photo Studio
 * 2. **Face Raiders**: Live Camera2 / Cosmic Arena Gyroscope + Touch + D-Pad 3D Flying Face Shooter!
 */
class Fold3DSDualScreenGamesHost(
    private val context: Context,
    private val topContainer: FrameLayout,
    private val bottomContainer: FrameLayout,
    private val onCloseToHome: () -> Unit,
    private val onRequestCameraPermission: () -> Unit
) {
    private val dp: Float get() = context.resources.displayMetrics.density

    private var activeApp: Int = 0 // 0=none, 1=AR, 2=FaceRaiders
    private var officialLauncher: (() -> Unit)? = null

    // Optional live Camera2 backdrop shared by AR Games & Face Raiders
    private var camTexture: TextureView? = null
    private var camThread: HandlerThread? = null
    private var camHandler: Handler? = null
    private var camDevice: CameraDevice? = null
    private var camSession: CameraCaptureSession? = null
    private var useFrontCam: Boolean = false

    // Gyroscope motion aiming for Face Raiders & AR Archery
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                val dx = -event.values[1] * 0.032f
                val dy = -event.values[0] * 0.032f
                arView?.nudgeAim(dx, dy)
                raidersView?.nudgeAim(dx * 1.15f, dy * 1.15f)
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private var arView: ArGameStageView? = null
    private var arMode: Int = 0 // 0=archery, 1=fishing, 2=pics
    private var arHudTv: TextView? = null

    private var raidersView: FaceRaidersStageView? = null
    private var raidersHudTv: TextView? = null
    private var customFaceBitmap: Bitmap? = null

    fun onHostPause() {
        if (activeApp == 0) return
        try { sensorManager?.unregisterListener(gyroListener) } catch (_: Throwable) {}
        closeCamera()
        arView?.hasLiveCamera = false
        raidersView?.hasLiveCamera = false
    }

    fun onHostResume() {
        if (activeApp == 0) return
        registerGyro()
        tryOpenCamera()
    }

    fun teardownActive() {
        activeApp = 0
        officialLauncher = null
        try { sensorManager?.unregisterListener(gyroListener) } catch (_: Throwable) {}
        closeCamera()
        stopCamThread()
        camTexture = null
        arView?.stopLoop(); arView = null; arHudTv = null
        raidersView?.stopLoop(); raidersView = null; raidersHudTv = null
        customFaceBitmap?.takeIf { !it.isRecycled }?.recycle()
        customFaceBitmap = null
    }

    fun onCameraPermissionResult(granted: Boolean) {
        if (activeApp == 0) return
        if (granted) tryOpenCamera()
    }

    fun handleShellButton(buttonType: Int, pressed: Boolean): Boolean {
        if (!pressed || activeApp == 0) return false
        when (buttonType) {
            NativeLibrary.ButtonType.DPAD_LEFT -> { arView?.nudgeAim(-0.07f, 0f); raidersView?.nudgeAim(-0.07f, 0f); return true }
            NativeLibrary.ButtonType.DPAD_RIGHT -> { arView?.nudgeAim(0.07f, 0f); raidersView?.nudgeAim(0.07f, 0f); return true }
            NativeLibrary.ButtonType.DPAD_UP -> { arView?.nudgeAim(0f, -0.07f); raidersView?.nudgeAim(0f, -0.07f); return true }
            NativeLibrary.ButtonType.DPAD_DOWN -> { arView?.nudgeAim(0f, 0.07f); raidersView?.nudgeAim(0f, 0.07f); return true }
            NativeLibrary.ButtonType.BUTTON_A,
            NativeLibrary.ButtonType.TRIGGER_L,
            NativeLibrary.ButtonType.TRIGGER_R -> {
                if (activeApp == 1) triggerArPrimaryAction()
                else if (activeApp == 2) triggerRaidersFire()
                return true
            }
        }
        return false
    }

    fun handleShellAnalog(xAxis: Float, yAxis: Float): Boolean {
        if (activeApp == 0) return false
        if (abs(xAxis) > 0.12f || abs(yAxis) > 0.12f) {
            arView?.nudgeAim(xAxis * 0.038f, yAxis * 0.038f)
            raidersView?.nudgeAim(xAxis * 0.042f, yAxis * 0.042f)
            return true
        }
        return false
    }

    // ==================== 1. DUAL-SCREEN AR GAMES ====================

    @SuppressLint("ClickableViewAccessibility")
    fun mountArGames(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        activeApp = 1
        officialLauncher = officialRomLauncher
        useFrontCam = false
        arMode = 0
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        startCamThread()
        registerGyro()

        val topRoot = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#1E293B")) }
        val tv = TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { tryOpenCamera() }
                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { closeCamera(); return true }
                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
            }
        }
        camTexture = tv

        val stage = ArGameStageView(context).apply {
            myMii = Fold3DSMiiStore.getMainMii(context)
            onHudUpdated = { msg -> arHudTv?.text = msg }
        }
        arView = stage
        topRoot.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderArBottom()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun renderArBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FFFBEB"))
        }

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((5 * dp).toInt(), (4 * dp).toInt(), (5 * dp).toInt(), (4 * dp).toInt())
        }
        tabs.addView(makeTab("🎯 AR射箭", arMode == 0, "#D97706") { arMode = 0; arView?.setMode(0); renderArBottom() })
        tabs.addView(makeTab("🎣 AR钓鱼", arMode == 1, "#0284C7") { arMode = 1; arView?.setMode(1); renderArBottom() })
        tabs.addView(makeTab("📸 AR合影", arMode == 2, "#16A34A") { arMode = 2; arView?.setMode(2); renderArBottom() })
        root.addView(tabs)

        val hud = TextView(context).apply {
            text = when (arMode) {
                0 -> "🎯 瞄准移动靶心！陀螺仪/滑屏/摇杆瞄准，按 A 或点下方射箭！"
                1 -> "🎣 点击抛竿钓鱼！出现「！」时迅速收竿钓大鱼！"
                else -> "📸 点击切换 Mii 动作，按快门将 AR 合影保存到相册！"
            }
            textSize = 10f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#78350F"))
            gravity = Gravity.CENTER; setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        }
        arHudTv = hud
        root.addView(hud)

        // Interactive Aim & Action Touchpad!
        val pad = TextView(context).apply {
            text = when (arMode) {
                0 -> "🏹 按住滑动瞄准 · 松手 / 点击射箭！"
                1 -> "🎣 点击抛竿 / 提竿收鱼！（A 键也可）"
                else -> "📸 点击拍摄 AR 合影并保存到相册！"
            }
            textSize = 12f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#F59E0B"), Color.parseColor("#B45309"))).apply {
                cornerRadius = 14f * dp; setStroke((1.6f * dp).toInt(), Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins((8 * dp).toInt(), (2 * dp).toInt(), (8 * dp).toInt(), (5 * dp).toInt())
            }
            setOnTouchListener { v, ev ->
                if (v.width > 0 && v.height > 0 && arMode == 0) {
                    arView?.setAimNormalized(ev.x / v.width.toFloat(), ev.y / v.height.toFloat())
                }
                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    triggerArPrimaryAction()
                }
                true
            }
        }
        root.addView(pad)

        val camPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val rightLabel = when {
            officialLauncher != null -> "官方固件版"
            !camPerm -> "开启实景镜头"
            else -> "切换姿势/重置"
        }
        root.addView(buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); onCloseToHome() },
            rightText = rightLabel,
            onRight = {
                when {
                    officialLauncher != null -> { val f = officialLauncher!!; onCloseToHome(); f() }
                    !camPerm -> onRequestCameraPermission()
                    else -> { arView?.cyclePoseOrReset(); Fold3DSSoundEffects.playCursorMove(context) }
                }
            }
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun triggerArPrimaryAction() {
        val v = arView ?: return
        when (arMode) {
            0 -> {
                val hit = v.fireArrow()
                if (hit) Fold3DSSoundEffects.playGiftUnwrap(context) else Fold3DSSoundEffects.playCursorMove(context)
            }
            1 -> {
                val caught = v.fishAction()
                if (caught) Fold3DSSoundEffects.playGiftUnwrap(context) else Fold3DSSoundEffects.playPinToggle(context)
            }
            2 -> {
                Fold3DSSoundEffects.playShutter(context)
                val out = Bitmap.createBitmap(v.width.coerceAtLeast(400), v.height.coerceAtLeast(240), Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                val camBmp = try { camTexture?.bitmap } catch (_: Throwable) { null }
                if (camBmp != null) {
                    c.drawBitmap(camBmp, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), null)
                    camBmp.recycle()
                }
                v.draw(c)
                val ok = try { Fold3DSScreenshotHelper.saveBitmapToGallery(context, out, "3DS_AR") } finally { out.recycle() }
                Toast.makeText(context, if (ok) "AR 合影已保存到手机相册！" else "保存失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ==================== 2. DUAL-SCREEN FACE RAIDERS ====================

    @SuppressLint("ClickableViewAccessibility")
    fun mountFaceRaiders(officialRomLauncher: (() -> Unit)? = null) {
        teardownActive()
        activeApp = 2
        officialLauncher = officialRomLauncher
        useFrontCam = false
        topContainer.removeAllViews()
        bottomContainer.removeAllViews()
        startCamThread()
        registerGyro()

        customFaceBitmap = Fold3DSMiiStore.renderFacePortraitBitmap(Fold3DSMiiStore.getMainMii(context), 160)

        val topRoot = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#020617")) }
        val tv = TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { tryOpenCamera() }
                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { closeCamera(); return true }
                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
            }
        }
        camTexture = tv

        val stage = FaceRaidersStageView(context).apply {
            faceBitmap = customFaceBitmap
            onHudUpdated = { score, wave, hp ->
                raidersHudTv?.text = "得分：$score  ·  第 $wave 波  ·  生命：${"❤️".repeat(hp.coerceAtLeast(0))}"
            }
        }
        raidersView = stage
        topRoot.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRoot.addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topContainer.addView(topRoot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        renderRaidersBottom()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun renderRaidersBottom() {
        bottomContainer.removeAllViews()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#1E293B")))
        }

        val hud = TextView(context).apply {
            text = "得分：0  ·  第 1 波  ·  生命：❤️❤️❤️❤️❤️"
            textSize = 10.5f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER; setPadding(0, (5 * dp).toInt(), 0, (4 * dp).toInt())
        }
        raidersHudTv = hud
        root.addView(hud)

        val toolRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), (4 * dp).toInt())
        }
        toolRow.addView(makeTab("📸 抓拍人脸贴图", true, "#0284C7") {
            val snap = try { camTexture?.getBitmap(180, 180) } catch (_: Throwable) { null }
            if (snap != null) {
                customFaceBitmap?.takeIf { !it.isRecycled }?.recycle()
                customFaceBitmap = snap
                raidersView?.faceBitmap = snap
                Fold3DSSoundEffects.playShutter(context)
                Toast.makeText(context, "已将实时镜头画面贴到飞行敌人脸上！", Toast.LENGTH_SHORT).show()
            } else {
                onRequestCameraPermission()
            }
        })
        toolRow.addView(makeTab("🔄 前/后镜头", false, "#64748B") {
            useFrontCam = !useFrontCam
            closeCamera(); tryOpenCamera()
        })
        toolRow.addView(makeTab("👤 换Mii脸", false, "#16A34A") {
            customFaceBitmap?.takeIf { !it.isRecycled }?.recycle()
            customFaceBitmap = Fold3DSMiiStore.renderFacePortraitBitmap(Fold3DSMiiStore.getMainMii(context), 160)
            raidersView?.faceBitmap = customFaceBitmap
            Fold3DSSoundEffects.playPinToggle(context)
        })
        root.addView(toolRow)

        val firePad = TextView(context).apply {
            text = "🎯 滑动瞄准 · 点击 / 按 A·L·R 发射能量球！"
            textSize = 12f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#0284C7"))).apply {
                cornerRadius = 14f * dp; setStroke((1.6f * dp).toInt(), Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins((8 * dp).toInt(), (2 * dp).toInt(), (8 * dp).toInt(), (5 * dp).toInt())
            }
            setOnTouchListener { v, ev ->
                if (v.width > 0 && v.height > 0) {
                    raidersView?.setAimNormalized(ev.x / v.width.toFloat(), ev.y / v.height.toFloat())
                }
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    triggerRaidersFire()
                }
                true
            }
        }
        root.addView(firePad)

        val rightTxt = if (officialLauncher != null) "官方固件版" else "重新开局"
        root.addView(buildDock(
            leftText = context.getString(R.string.fold3ds_back_home_btn),
            onLeft = { Fold3DSSoundEffects.playHomeClose(context); onCloseToHome() },
            rightText = rightTxt,
            onRight = {
                val off = officialLauncher
                if (off != null) { onCloseToHome(); off() }
                else { raidersView?.resetGame(); Fold3DSSoundEffects.playConfirmLaunch(context) }
            }
        ))
        bottomContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun triggerRaidersFire() {
        val hit = raidersView?.fireShot() == true
        if (hit) Fold3DSSoundEffects.playGiftUnwrap(context) else Fold3DSSoundEffects.playZoomStep(context, true)
    }

    // ==================== CAMERA2 & GYRO HELPERS ====================

    private fun registerGyro() {
        try {
            val gyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
            sensorManager.registerListener(gyroListener, gyro, SensorManager.SENSOR_DELAY_GAME)
        } catch (_: Throwable) {}
    }

    private fun startCamThread() {
        if (camThread != null) return
        val t = HandlerThread("Fold3DS-GameCam").also { it.start() }
        camThread = t; camHandler = Handler(t.looper)
    }

    private fun stopCamThread() {
        try { camThread?.quitSafely(); camThread?.join(300L) } catch (_: Throwable) {}
        camThread = null; camHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun tryOpenCamera() {
        if (activeApp == 0) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val tv = camTexture ?: return
        if (!tv.isAvailable || camDevice != null) return
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val want = if (useFrontCam) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = try {
            mgr.cameraIdList.firstOrNull { mgr.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want }
                ?: mgr.cameraIdList.firstOrNull()
        } catch (_: Throwable) { null } ?: return
        try {
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (activeApp == 0) { camera.close(); return }
                    camDevice = camera
                    startPreview(camera)
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); camDevice = null }
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); camDevice = null }
            }, camHandler)
        } catch (_: Throwable) {}
    }

    @Suppress("DEPRECATION")
    private fun startPreview(camera: CameraDevice) {
        val st = camTexture?.surfaceTexture ?: return
        try {
            st.setDefaultBufferSize(1280, 720)
            val surface = Surface(st)
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (camDevice == null || activeApp == 0) return
                    camSession = session
                    try { session.setRepeatingRequest(req.build(), null, camHandler) } catch (_: Throwable) {}
                    arView?.let { v -> v.hasLiveCamera = true; v.postInvalidate() }
                    raidersView?.let { v -> v.hasLiveCamera = true; v.postInvalidate() }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {}
            }, camHandler)
        } catch (_: Throwable) {}
    }

    private fun closeCamera() {
        try { camSession?.close() } catch (_: Throwable) {}
        camSession = null
        try { camDevice?.close() } catch (_: Throwable) {}
        camDevice = null
    }

    // ==================== 60FPS AR GAMES CANVAS VIEW ====================

    private class ArGameStageView(context: Context) : View(context) {
        var myMii: Fold3DSMiiData = Fold3DSMiiData("m", "Mii")
        @Volatile var hasLiveCamera: Boolean = false
        var onHudUpdated: ((String) -> Unit)? = null

        private var mode = 0
        private var aimX = 0.5f; private var aimY = 0.5f
        private var targetX = 0.5f; private var targetY = 0.44f
        private var archeryScore = 0; private var hitFlash = 0f
        private var fishState = 0 // 0=idle, 1=waiting, 2=BITE!
        private var fishTimer = 0f; private var fishCaughtCount = 0; private var lastFishName = ""
        private var poseIdx = 0
        private var animSec = 0f; private var lastMs = 0L; private var running = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        private val loop = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastMs) / 1000f).coerceIn(0.008f, 0.04f)
                lastMs = now; animSec += dt
                if (hitFlash > 0f) hitFlash = (hitFlash - dt * 3f).coerceAtLeast(0f)
                if (mode == 0) {
                    targetX = 0.5f + sin(animSec * 1.45).toFloat() * 0.30f
                    targetY = 0.44f + sin(animSec * 2.1).toFloat() * 0.14f
                } else if (mode == 1 && fishState == 1) {
                    fishTimer -= dt
                    if (fishTimer <= 0f) {
                        fishState = 2
                        fishTimer = 1.6f
                        onHudUpdated?.invoke("❗ 鱼上钩啦！！马上点击收竿或按 A 键！")
                    }
                } else if (mode == 1 && fishState == 2) {
                    fishTimer -= dt
                    if (fishTimer <= 0f) {
                        fishState = 0
                        onHudUpdated?.invoke("🐟 鱼溜走了… 再抛一次竿吧！（已钓 $fishCaughtCount 条）")
                    }
                }
                invalidate()
                postDelayed(this, 16L)
            }
        }

        fun setMode(m: Int) { mode = m; fishState = 0; invalidate() }
        fun setAimNormalized(nx: Float, ny: Float) { aimX = nx.coerceIn(0.08f, 0.92f); aimY = ny.coerceIn(0.10f, 0.90f) }
        fun nudgeAim(dx: Float, dy: Float) { setAimNormalized(aimX + dx, aimY + dy) }
        fun cyclePoseOrReset() { poseIdx = (poseIdx + 1) % 3; if (mode == 0) archeryScore = 0 }
        fun stopLoop() { running = false; removeCallbacks(loop) }

        fun fireArrow(): Boolean {
            val d = hypot((aimX - targetX).toDouble(), (aimY - targetY).toDouble()).toFloat()
            val pts = when { d < 0.06f -> 100; d < 0.12f -> 50; d < 0.19f -> 20; else -> 0 }
            if (pts > 0) {
                archeryScore += pts; hitFlash = 1f
                onHudUpdated?.invoke("🎯 命中 +$pts 分！总分：$archeryScore")
                return true
            }
            onHudUpdated?.invoke("💨 偏了一点，继续瞄准！总分：$archeryScore")
            return false
        }

        fun fishAction(): Boolean {
            when (fishState) {
                0 -> {
                    fishState = 1; fishTimer = 1.6f + (0..22).random() * 0.1f
                    onHudUpdated?.invoke("🎣 鱼漂落水了，静静等待咬钩…")
                    return false
                }
                1 -> {
                    fishState = 0
                    onHudUpdated?.invoke("太早提竿啦！等出现「！」再收竿！")
                    return false
                }
                else -> {
                    fishState = 0; fishCaughtCount++
                    val pool = arrayOf("金鲤鱼", "泡泡鲷", "彩虹鳟", "大金枪鱼", "传说泡泡龙鱼")
                    lastFishName = pool.random()
                    hitFlash = 1f
                    onHudUpdated?.invoke("🎉 钓到了【$lastFishName】！（累计 $fishCaughtCount 条）")
                    return true
                }
            }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastMs = SystemClock.uptimeMillis(); post(loop) }
        override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density

            if (!hasLiveCamera) {
                // Warm 3DS wooden AR tabletop studio fallback when camera permission isn't granted
                p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#FEF3C7"), Color.parseColor("#D97706"), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p); p.shader = null
            }

            // Perspective ? AR Card base on table
            val cardW = w * 0.28f; val cardH = h * 0.18f
            p.color = Color.argb(190, 255, 255, 255)
            c.drawRoundRect(RectF(w * 0.5f - cardW * 0.5f, h * 0.74f, w * 0.5f + cardW * 0.5f, h * 0.74f + cardH), 6f * dp, 6f * dp, p)
            p.color = Color.parseColor("#F59E0B"); p.textAlign = Paint.Align.CENTER; p.textSize = 14f * dp; p.isFakeBoldText = true
            c.drawText("?", w * 0.5f, h * 0.85f, p)

            when (mode) {
                0 -> {
                    // 3D Wooden AR Target
                    val tx = w * targetX; val ty = h * targetY
                    val r = 28f * dp
                    p.color = Color.parseColor("#EF4444"); c.drawCircle(tx, ty, r, p)
                    p.color = Color.WHITE; c.drawCircle(tx, ty, r * 0.68f, p)
                    p.color = Color.parseColor("#EF4444"); c.drawCircle(tx, ty, r * 0.36f, p)
                    if (hitFlash > 0f) {
                        p.color = Color.argb((hitFlash * 220).toInt(), 250, 204, 21)
                        c.drawCircle(tx, ty, r * (1f + (1f - hitFlash) * 0.6f), p)
                    }
                    // Aim reticle
                    val ax = w * aimX; val ay = h * aimY
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * dp; p.color = Color.parseColor("#38BDF8")
                    c.drawCircle(ax, ay, 14f * dp, p)
                    c.drawLine(ax - 20f * dp, ay, ax + 20f * dp, ay, p)
                    c.drawLine(ax, ay - 20f * dp, ax, ay + 20f * dp, p)
                    p.style = Paint.Style.FILL
                }
                1 -> {
                    // Shimmering AR Pond
                    p.color = Color.argb(195, 14, 165, 233)
                    c.drawOval(RectF(w * 0.16f, h * 0.44f, w * 0.84f, h * 0.88f), p)
                    // Swimming fish shadow
                    val fx = w * (0.5f + sin(animSec * 1.9).toFloat() * 0.22f)
                    val fy = h * (0.64f + sin(animSec * 2.7).toFloat() * 0.08f)
                    p.color = Color.parseColor("#0369A1")
                    c.drawOval(RectF(fx - 14f * dp, fy - 6f * dp, fx + 14f * dp, fy + 6f * dp), p)
                    // Bobber
                    if (fishState > 0) {
                        val dip = if (fishState == 2) sin(animSec * 28.0).toFloat() * 7f * dp else sin(animSec * 3.0).toFloat() * 2f * dp
                        p.color = Color.parseColor("#EF4444")
                        c.drawCircle(w * 0.5f, h * 0.62f + dip, 8f * dp, p)
                        if (fishState == 2) {
                            p.color = Color.parseColor("#FACC15"); p.textSize = 26f * dp
                            c.drawText("!", w * 0.5f, h * 0.44f, p)
                        }
                    }
                }
                else -> {
                    val hop = if (poseIdx == 1) abs(sin(animSec * 5.0)).toFloat() * 14f * dp else 0f
                    val yaw = if (poseIdx == 2) (animSec * 90f) % 360f else sin(animSec * 1.4).toFloat() * 15f
                    Fold3DSMiiStore.drawMii(c, myMii, w * 0.5f, h * 0.48f - hop, (h / 195f).coerceIn(0.6f, 1.4f), yaw, false, poseIdx > 0)
                }
            }
        }
    }

    // ==================== 60FPS FACE RAIDERS SHOOTER VIEW ====================

    private class FaceRaidersStageView(context: Context) : View(context) {
        private data class Enemy(var x: Float, var y: Float, var z: Float, var vx: Float, var vy: Float, var hp: Int, val boss: Boolean)

        var faceBitmap: Bitmap? = null
        @Volatile var hasLiveCamera: Boolean = false
        var onHudUpdated: ((Int, Int, Int) -> Unit)? = null

        private val enemies = ArrayList<Enemy>()
        private var aimX = 0.5f; private var aimY = 0.5f
        private var score = 0; private var wave = 1; private var kills = 0; private var hp = 5
        private var laserTimer = 0f; private var spawnTimer = 0.6f
        private var animSec = 0f; private var lastMs = 0L; private var running = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private val loop = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastMs) / 1000f).coerceIn(0.008f, 0.04f)
                lastMs = now; animSec += dt
                if (laserTimer > 0f) laserTimer = (laserTimer - dt * 5f).coerceAtLeast(0f)

                if (hp > 0) {
                    spawnTimer -= dt
                    if (spawnTimer <= 0f && enemies.size < 4 + wave.coerceAtMost(4)) {
                        val isBoss = kills > 0 && kills % 8 == 0 && enemies.none { it.boss }
                        enemies.add(
                            Enemy(
                                x = 0.18f + (0..64).random() * 0.01f,
                                y = 0.22f + (0..50).random() * 0.01f,
                                z = 0.25f,
                                vx = ((-18..18).random()) * 0.01f,
                                vy = ((-12..12).random()) * 0.01f,
                                hp = if (isBoss) 3 else 1,
                                boss = isBoss
                            )
                        )
                        spawnTimer = (1.8f - wave * 0.12f).coerceAtLeast(0.75f)
                    }

                    val it = enemies.iterator()
                    while (it.hasNext()) {
                        val e = it.next()
                        e.x += e.vx * dt; e.y += e.vy * dt; e.z += dt * (0.14f + wave * 0.015f)
                        if (e.x < 0.12f || e.x > 0.88f) e.vx = -e.vx
                        if (e.y < 0.16f || e.y > 0.82f) e.vy = -e.vy
                        if (e.z >= 1.15f) {
                            it.remove()
                            hp = (hp - 1).coerceAtLeast(0)
                            onHudUpdated?.invoke(score, wave, hp)
                        }
                    }
                }
                invalidate()
                postDelayed(this, 16L)
            }
        }

        fun setAimNormalized(nx: Float, ny: Float) { aimX = nx.coerceIn(0.06f, 0.94f); aimY = ny.coerceIn(0.08f, 0.92f) }
        fun nudgeAim(dx: Float, dy: Float) { setAimNormalized(aimX + dx, aimY + dy) }
        fun stopLoop() { running = false; removeCallbacks(loop) }

        fun resetGame() {
            enemies.clear(); score = 0; wave = 1; kills = 0; hp = 5; spawnTimer = 0.4f
            onHudUpdated?.invoke(score, wave, hp)
        }

        fun fireShot(): Boolean {
            if (hp <= 0) { resetGame(); return true }
            laserTimer = 1f
            val target = enemies.minByOrNull { hypot((it.x - aimX).toDouble(), (it.y - aimY).toDouble()) }
            if (target != null) {
                val hitR = 0.08f + target.z * (if (target.boss) 0.11f else 0.075f)
                if (hypot((target.x - aimX).toDouble(), (target.y - aimY).toDouble()) <= hitR) {
                    target.hp--
                    if (target.hp <= 0) {
                        enemies.remove(target)
                        kills++
                        score += if (target.boss) 500 else 100
                        wave = 1 + kills / 6
                    } else {
                        score += 30
                    }
                    onHudUpdated?.invoke(score, wave, hp)
                    return true
                }
            }
            return false
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastMs = SystemClock.uptimeMillis(); post(loop) }
        override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density

            if (!hasLiveCamera) {
                p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#0F172A"), Color.parseColor("#1E3A8A"), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p); p.shader = null
            }

            // Draw flying winged metallic Face Raider enemies!
            val bmp = faceBitmap
            for (e in enemies) {
                val ex = w * e.x; val ey = h * e.y
                val r = (12f + e.z * (if (e.boss) 34f else 22f)) * dp
                val flap = sin(animSec * 16.0).toFloat() * r * 0.35f
                // Metallic wings
                p.color = Color.parseColor("#CBD5E1")
                c.drawOval(RectF(ex - r * 1.75f, ey - r * 0.35f + flap, ex - r * 0.75f, ey + r * 0.35f + flap), p)
                c.drawOval(RectF(ex + r * 0.75f, ey - r * 0.35f + flap, ex + r * 1.75f, ey + r * 0.35f + flap), p)
                // Helmet ring
                p.color = if (e.boss) Color.parseColor("#EF4444") else Color.parseColor("#334155")
                c.drawCircle(ex, ey, r * 1.12f, p)
                if (bmp != null && !bmp.isRecycled) {
                    val clipPath = Path().apply { addCircle(ex, ey, r * 0.88f, Path.Direction.CW) }
                    c.save(); c.clipPath(clipPath)
                    c.drawBitmap(bmp, null, RectF(ex - r * 0.9f, ey - r * 0.9f, ex + r * 0.9f, ey + r * 0.9f), bmpPaint)
                    c.restore()
                } else {
                    p.color = Color.parseColor("#FDE68A"); c.drawCircle(ex, ey, r * 0.88f, p)
                }
            }

            // Energy beam flash on fire
            val ax = w * aimX; val ay = h * aimY
            if (laserTimer > 0f) {
                p.color = Color.argb((laserTimer * 220).toInt(), 56, 189, 248)
                p.strokeWidth = 5f * dp
                c.drawLine(w * 0.25f, h, ax, ay, p)
                c.drawLine(w * 0.75f, h, ax, ay, p)
                c.drawCircle(ax, ay, 14f * dp * laserTimer, p)
            }

            // Aim crosshair
            p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * dp; p.color = Color.parseColor("#38BDF8")
            c.drawCircle(ax, ay, 16f * dp, p)
            c.drawLine(ax - 22f * dp, ay, ax - 8f * dp, ay, p); c.drawLine(ax + 8f * dp, ay, ax + 22f * dp, ay, p)
            c.drawLine(ax, ay - 22f * dp, ax, ay - 8f * dp, p); c.drawLine(ax, ay + 8f * dp, ax, ay + 22f * dp, p)
            p.style = Paint.Style.FILL

            if (hp <= 0) {
                p.color = Color.argb(175, 15, 23, 42); c.drawRect(0f, 0f, w, h, p)
                p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.textSize = 18f * dp; p.isFakeBoldText = true
                c.drawText("GAME OVER · 最终得分 $score", w * 0.5f, h * 0.48f, p)
                p.textSize = 11.5f * dp; p.color = Color.parseColor("#38BDF8")
                c.drawText("点击下屏或按 A 键重新出击！", w * 0.5f, h * 0.62f, p)
            }
        }
    }

    private fun makeTab(txt: String, active: Boolean, hex: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = txt; textSize = 9.5f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        setTextColor(if (active) Color.WHITE else Color.parseColor(hex))
        background = GradientDrawable().apply { setColor(if (active) Color.parseColor(hex) else Color.WHITE); cornerRadius = 8f * dp; setStroke((1f * dp).toInt(), Color.parseColor(hex)) }
        layoutParams = LinearLayout.LayoutParams(0, (25 * dp).toInt(), 1f).apply { marginEnd = (3 * dp).toInt() }
        setOnClickListener { Fold3DSSoundEffects.playCursorMove(context); onClick() }
        Fold3DSAnimationUtils.attachJellyPress(this)
    }

    private fun buildDock(leftText: String, onLeft: () -> Unit, rightText: String, onRight: () -> Unit): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (29 * dp).toInt())
        }
        val l = TextView(context).apply {
            text = leftText; setTextColor(Color.parseColor("#1F4060")); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f).apply { marginEnd = (5 * dp).toInt() }
            setOnClickListener { onLeft() }
        }
        val r = TextView(context).apply {
            text = rightText; setTextColor(Color.WHITE); textSize = 10f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, (27 * dp).toInt(), 1f)
            setOnClickListener { onRight() }
        }
        Fold3DSAnimationUtils.attachJellyPress(l, r)
        dock.addView(l); dock.addView(r)
        return dock
    }
}
