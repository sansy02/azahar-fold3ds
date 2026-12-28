// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.HomeNavigationDirections
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.FragmentFold3dsHomeBinding
import org.citra.citra_emu.features.cheats.ui.CheatsFragmentDirections
import org.citra.citra_emu.features.settings.ui.SettingsActivity
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.fragments.DownloadSystemFilesDialogFragment
import org.citra.citra_emu.fragments.GameFoldersDialogFragment
import org.citra.citra_emu.fragments.ModsFragmentDirections
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.ui.main.MainActivity
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.GpuDriverHelper
import org.citra.citra_emu.viewmodel.GamesViewModel
import org.citra.citra_emu.viewmodel.HomeViewModel
import org.citra.citra_emu.viewmodel.SystemFilesViewModel

/**
 * The ONE unified, crash-proof Nintendo 3DS OS frontend for Samsung Galaxy Z Fold7 & foldables.
 *
 * Implements the full native 3DS HOME Menu experience in a single system (discarding any separate
 * emulated HOME Menu boot path while keeping official 3DS system apps directly playable):
 * - 1~6 row icon grid zoom (independent for main HOME & every Folder)
 * - Up to 60 Folders (1st-character cover, decorative Badges, move/put-in/take-out, animations)
 * - Gift-wrap unwrap animation for newly added games/apps
 * - Microphone blow / top-screen tap physics spin of the 3D showcase icon + wind streaks
 * - Hardware pedometer + synced Play Coins (100 steps = 1 coin, 10/day, max 300)
 * - All 6 official free Basic themes + Custom Wallpaper + Shuffle Favorites (up to 10 themes)
 * - Save / Load up to 8 full HOME Menu layouts
 * - Collectible Badges (placed on empty slots or Folder covers; unlockable with Play Coins)
 * - Native Y + D-Pad HOME Menu screenshots saved to Gallery + B-button jump-to-start
 */
class Fold3DSHomeFragment : Fragment() {
    private enum class DualScene {
        HOME,
        HOME_SETTINGS,
        SYSTEM_SETTINGS,
        GAME_NOTES,
        FRIENDS,
        NOTIFICATIONS,
        ACTIVITY_LOG,
        BROWSER,
        CAMERA,
        SOUND,
        MII_MAKER,
        MII_PLAZA,
        AR_GAMES,
        FACE_RAIDERS,
        ESHOP,
        ESHOP_BGM,
        HEALTH_SAFETY,
        DOWNLOAD_PLAY,
        NINTENDO_ZONE,
        MIIVERSE
    }

    private var _binding: FragmentFold3dsHomeBinding? = null
    private val binding get() = _binding!!

    private val homeViewModel: HomeViewModel by activityViewModels()
    private val gamesViewModel: GamesViewModel by activityViewModels()
    private val systemFilesViewModel: SystemFilesViewModel by activityViewModels()

    private lateinit var adapter: Fold3DSHomeAdapter
    private lateinit var gridLayoutManager: GridLayoutManager
    private var micBlowDetector: Fold3DSMicBlowDetector? = null

    private var activeDualScene: DualScene = DualScene.HOME
    private var settingsHost: Fold3DSDualScreenSettingsHost? = null
    private var appletsHost: Fold3DSDualScreenAppletsHost? = null
    private var mediaHost: Fold3DSDualScreenMediaHost? = null
    private var miiHost: Fold3DSDualScreenMiiHost? = null
    private var gamesHost: Fold3DSDualScreenGamesHost? = null
    private var utilityHost: Fold3DSDualScreenUtilityHost? = null
    private var pendingBgmImportSlot: Fold3DSBgmEngine.Slot = Fold3DSBgmEngine.Slot.HOME

    private var currentGames: List<Game> = emptyList()
    private var currentGridRows: Int = 3
    private var currentHomeFilter: Int = Fold3DSPreferences.FILTER_ALL
    private var openFolderId: String? = null
    private var movingItemId: String? = null
    private var lastLaunchElapsedMs: Long = 0L
    private var lastStickMoveMs: Long = 0L
    private var lastBannerStableId: String? = null
    private var hasPlayedWakeAnim: Boolean = false
    private var gridScrollXAccumulator: Float = 0f

    // Y + D-Pad native HOME Menu screenshot chord state & L + R Quick Camera chord state
    private var isButtonYHeld: Boolean = false
    private var yComboConsumed: Boolean = false
    private var isTriggerLHeld: Boolean = false
    private var isTriggerRHeld: Boolean = false
    private var lrComboConsumed: Boolean = false

    // Pedometer & Play Coins alternating pill
    private var todaySteps: Int = 0
    private var playCoins: Int = 0
    private var showCoinsInPill: Boolean = true

    private var noticeDotAnimator: ObjectAnimator? = null

    private val statusHandler = Handler(Looper.getMainLooper())
    private val clockFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormatter = SimpleDateFormat("MM/dd EEE", Locale.getDefault())
    private val numberFormatter = NumberFormat.getIntegerInstance()
    private val clockUpdater: Runnable = object : Runnable {
        override fun run() {
            updateTopStatusBar()
            statusHandler.postDelayed(this, 15_000L)
        }
    }
    private val pillFlipUpdater: Runnable = object : Runnable {
        override fun run() {
            showCoinsInPill = !showCoinsInPill
            updateStepsCoinsPill(animated = true)
            statusHandler.postDelayed(this, 4_000L)
        }
    }

    private val requestStepPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val ctx = context ?: return@registerForActivityResult
        if (granted) {
            Fold3DSPedometer.start(ctx) { steps, coins ->
                todaySteps = steps
                playCoins = coins
                if (_binding != null && isAdded) updateStepsCoinsPill(animated = false)
            }
            Toast.makeText(ctx, R.string.fold3ds_pedometer_enabled_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private val requestMicPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && isResumed && activeDualScene == DualScene.HOME) {
            micBlowDetector?.start()
        }
    }

    private val requestCameraPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        mediaHost?.onCameraPermissionResult(granted)
        gamesHost?.onCameraPermissionResult(granted)
    }

    private val requestSoundMicPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        mediaHost?.onMicPermissionResult(granted)
    }

    private val pickGalleryQrLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) mediaHost?.onGalleryQrImagePicked(uri)
    }

    private val pickLocalAudioLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) mediaHost?.onLocalAudioFilePicked(uri)
    }

    private val pickOfficialBgmLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val ctx = context ?: return@registerForActivityResult
        if (uri != null) {
            val ok = Fold3DSBgmEngine.importCustomOfficialBgm(ctx, pendingBgmImportSlot, uri)
            if (ok) {
                Fold3DSSoundEffects.playGiftUnwrap(ctx)
                Toast.makeText(ctx, R.string.fold3ds_bgm_import_ok_toast, Toast.LENGTH_SHORT).show()
                utilityHost?.refreshAfterBgmChange()
                syncBgmToCurrentState()
            } else {
                Fold3DSSoundEffects.playBackCancel(ctx)
                Toast.makeText(ctx, R.string.fold3ds_bgm_import_fail_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFold3dsHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()

        if (!Fold3DSPreferences.isFrontendEnabled(ctx)) {
            findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
            return
        }

        Fold3DSSoundEffects.ensureInitialized(ctx)
        Fold3DSDesktopState.ensureLoaded(ctx)
        Fold3DSPreferences.rollNextShuffledTheme(ctx)
        // Automatically extract official Nintendo 3DS BGM (.bcstm/.bcwav) from downloaded NAND titles if present!
        Fold3DSBgmEngine.extractOfficialBgmsAsync(ctx, forceRescan = false)

        currentGridRows = getActiveGridRows()
        currentHomeFilter = Fold3DSPreferences.getHomeFilter(ctx)
        micBlowDetector = Fold3DSMicBlowDetector(ctx) { strength ->
            triggerBannerSpinImpulse(strength)
        }

        setupRecyclerGrid()
        setupBottomScreenControls()
        setupShellOverlay()
        initDualScreenHosts()
        registerBackNavigationGuard()
        applySkinToScreens()
        applyWindowBrightness()
        updateTopStatusBar()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    gamesViewModel.games.collect { games ->
                        currentGames = games
                        val validIds = games
                            .filter { !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId) }
                            .map { "game:${it.path}:${it.titleId}" }
                        Fold3DSDesktopState.ensureGiftBaseline(requireContext(), validIds)
                        rebuildHomeTiles()
                        updateTopStatusBar()
                    }
                }
                launch {
                    WindowInfoTracker.getOrCreate(requireActivity())
                        .windowLayoutInfo(requireActivity())
                        .collect { layoutInfo ->
                            val feature = layoutInfo.displayFeatures
                                .filterIsInstance<FoldingFeature>()
                                .firstOrNull()
                            binding.fold3dsHomeShell.updateFoldingFeature(
                                bounds = feature?.bounds,
                                horizontal = feature?.orientation == FoldingFeature.Orientation.HORIZONTAL,
                                halfOpened = feature?.state == FoldingFeature.State.HALF_OPENED,
                                separating = feature?.isSeparating == true
                            )
                        }
                }
                launch {
                    systemFilesViewModel.shouldRefresh.collect { refreshed ->
                        if (refreshed && isAdded) {
                            systemFilesViewModel.setShouldRefresh(false)
                            Fold3DSNativeAppsCatalog.clearNandCache()
                            gamesViewModel.setShouldSwapData(true)
                            rebuildHomeTiles()
                            Fold3DSNotificationsStore.post(
                                requireContext(),
                                Fold3DSNotificationsStore.Category.SOFTWARE,
                                "📥",
                                getString(R.string.fold3ds_notice_sys_ready_title),
                                getString(R.string.fold3ds_notice_sys_ready_body)
                            )
                            refreshUnreadNotificationDot()
                            Toast.makeText(
                                requireContext(),
                                R.string.fold3ds_sys_download_ready_toast,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }

        rebuildHomeTiles()
        if (!hasPlayedWakeAnim) {
            hasPlayedWakeAnim = true
            playConsoleWakeAnimation()
        }
    }

    override fun onStart() {
        super.onStart()
        homeViewModel.setNavigationVisibility(visible = false, animated = false)
        homeViewModel.setStatusBarShadeVisibility(visible = false)
        (activity as? MainActivity)?.setFold3DSImmersiveMode(true)
    }

    override fun onResume() {
        super.onResume()
        val ctx = context ?: return
        if (!Fold3DSPreferences.isFrontendEnabled(ctx)) return

        Fold3DSHomeMenuHelper.ensureFirstLaunch4xAndChineseDefaults(ctx)
        Fold3DSDesktopState.ensureLoaded(ctx)
        Fold3DSNativeAppsCatalog.clearNandCache()

        (activity as? MainActivity)?.setFold3DSImmersiveMode(true)
        binding.fold3dsHomeShell.reloadPreferences()
        applySkinToScreens()
        applyWindowBrightness()
        rebuildHomeTiles()
        refreshUnreadNotificationDot()

        // Start hardware pedometer & synced Play Coins
        Fold3DSPedometer.start(ctx) { steps, coins ->
            todaySteps = steps
            playCoins = coins
            if (_binding != null && isAdded) updateStepsCoinsPill(animated = false)
        }
        // Start optional mic blow-to-spin listener only when HOME screen is active
        if (activeDualScene == DualScene.HOME) {
            micBlowDetector?.start()
        } else {
            mediaHost?.onHostResume()
            gamesHost?.onHostResume()
        }
        // Start authentic Nintendo 3DS ambient BGM matching active scene/theme/folder
        syncBgmToCurrentState()

        statusHandler.removeCallbacks(clockUpdater)
        statusHandler.removeCallbacks(pillFlipUpdater)
        statusHandler.post(clockUpdater)
        statusHandler.postDelayed(pillFlipUpdater, 4_000L)
    }

    override fun onPause() {
        statusHandler.removeCallbacks(clockUpdater)
        statusHandler.removeCallbacks(pillFlipUpdater)
        isButtonYHeld = false
        yComboConsumed = false
        isTriggerLHeld = false
        isTriggerRHeld = false
        lrComboConsumed = false
        micBlowDetector?.stop()
        Fold3DSPedometer.stop()
        Fold3DSBgmEngine.stop()
        // Gracefully pause camera/audio/gyro hardware WITHOUT unmounting active dual-screen scene,
        // so returning from Android permission dialogs or document pickers keeps the app live!
        mediaHost?.onHostPause()
        gamesHost?.onHostPause()
        _binding?.viewLaunchWave?.cancelBurst()
        _binding?.fold3dsHomeShell?.releaseAllInputs()
        super.onPause()
    }

    override fun onStop() {
        (activity as? MainActivity)?.setFold3DSImmersiveMode(false)
        super.onStop()
    }

    override fun onDestroyView() {
        noticeDotAnimator?.cancel()
        noticeDotAnimator = null
        statusHandler.removeCallbacks(clockUpdater)
        statusHandler.removeCallbacks(pillFlipUpdater)
        micBlowDetector?.stop()
        micBlowDetector = null
        Fold3DSBgmEngine.stop()
        appletsHost?.teardownActive()
        mediaHost?.teardownActive()
        miiHost?.teardownActive()
        gamesHost?.teardownActive()
        utilityHost?.teardownActive()
        settingsHost?.resetSubPages()
        appletsHost = null
        mediaHost = null
        miiHost = null
        gamesHost = null
        utilityHost = null
        settingsHost = null
        activeDualScene = DualScene.HOME
        _binding = null
        super.onDestroyView()
    }

    // ==================== DUAL-SCREEN EMBEDDED 3DS OS SCENE MANAGER ====================

    private fun initDualScreenHosts() {
        val ctx = requireContext()
        settingsHost = Fold3DSDualScreenSettingsHost(
            context = ctx,
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            callbacks = object : Fold3DSDualScreenSettingsHost.Callbacks {
                override fun onCloseToHome() {
                    closeDualSceneToHome()
                }

                override fun onApplyThemeAndDisplay() {
                    if (!isAdded || _binding == null) return
                    val c = requireContext()
                    applySkinToScreens()
                    applyWindowBrightness()
                    binding.fold3dsHomeShell.reloadPreferences()
                    if (activeDualScene == DualScene.HOME && Fold3DSPreferences.isMicSpinEnabled(c)) {
                        micBlowDetector?.start()
                    } else if (!Fold3DSPreferences.isMicSpinEnabled(c)) {
                        micBlowDetector?.stop()
                    }
                    syncBgmToCurrentState()
                }

                override fun onOpenThemeShuffle() {
                    if (isAdded) showThemeShuffleDialog()
                }

                override fun onOpenBadges() {
                    if (isAdded) showBadgeManagerDialog()
                }

                override fun onOpenLayoutSlots() {
                    if (isAdded) showLayoutSlotsDialog()
                }

                override fun onOpenScreenshotPicker() {
                    if (isAdded) showScreenshotPickerDialog()
                }

                override fun onOpenShellSettings() {
                    if (isAdded) openFold3DSSettings()
                }

                override fun onOpenGameFolders() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
                }

                override fun onOpenInstallCia() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.INSTALL_CIA)
                }

                override fun onOpenDownloadSystemFiles() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES)
                }

                override fun onOpenManageSystemFiles() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE)
                }

                override fun onOpenGpuDriverManager() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.GPU_DRIVER)
                }

                override fun onOpenClassicListMode() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.CLASSIC_LIST)
                }

                override fun onRefreshTopStatus() {
                    if (isAdded && _binding != null) updateTopStatusBar()
                }

                override fun onRefreshHomeGrid(selectId: String?) {
                    if (!isAdded || _binding == null) return
                    openFolderId = null
                    currentGridRows = Fold3DSPreferences.getGridRows(requireContext()).coerceIn(1, 6)
                    gridLayoutManager.spanCount = currentGridRows
                    binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
                    rebuildHomeTiles(preferSelectId = selectId)
                }

                override fun onOpenOfficialBgmManager() {
                    if (isAdded && _binding != null) openDualScene(DualScene.ESHOP_BGM)
                }

                override fun onLaunchRealHomeMenu() {
                    if (isAdded) launchReal3DSHomeMenu()
                }
            }
        )

        appletsHost = Fold3DSDualScreenAppletsHost(
            context = ctx,
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            onCloseToHome = { closeDualSceneToHome() },
            onUnreadChanged = {
                if (isAdded && _binding != null) refreshUnreadNotificationDot()
            }
        )

        mediaHost = Fold3DSDualScreenMediaHost(
            context = ctx,
            activityProvider = { activity },
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            callbacks = object : Fold3DSDualScreenMediaHost.Callbacks {
                override fun onCloseToHome() {
                    closeDualSceneToHome()
                }

                override fun onRequestCameraPermission() {
                    requestCameraPermLauncher.launch(Manifest.permission.CAMERA)
                }

                override fun onRequestMicPermission() {
                    requestSoundMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }

                override fun onPickGalleryQrImage() {
                    pickGalleryQrLauncher.launch(arrayOf("image/*"))
                }

                override fun onPickLocalAudioFile() {
                    pickLocalAudioLauncher.launch(arrayOf("audio/*"))
                }

                override fun onOpenScannedUrlInBrowser(url: String) {
                    if (isAdded && _binding != null) {
                        openDualScene(DualScene.BROWSER, browserUrl = url)
                    }
                }

                override fun onNotificationPosted() {
                    if (isAdded && _binding != null) refreshUnreadNotificationDot()
                }
            }
        )

        miiHost = Fold3DSDualScreenMiiHost(
            context = ctx,
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            onCloseToHome = { closeDualSceneToHome() },
            onMainMiiUpdated = {
                if (isAdded && _binding != null) updateTopStatusBar()
            }
        )

        gamesHost = Fold3DSDualScreenGamesHost(
            context = ctx,
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            onCloseToHome = { closeDualSceneToHome() },
            onRequestCameraPermission = {
                requestCameraPermLauncher.launch(Manifest.permission.CAMERA)
            }
        )

        utilityHost = Fold3DSDualScreenUtilityHost(
            context = ctx,
            topContainer = binding.topAppletOverlay,
            bottomContainer = binding.bottomAppletOverlay,
            callbacks = object : Fold3DSDualScreenUtilityHost.Callbacks {
                override fun onCloseToHome() { closeDualSceneToHome() }
                override fun onOpenDownloadSystemFiles() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES)
                }
                override fun onOpenManageSystemFiles() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE)
                }
                override fun onOpenInstallCia() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.INSTALL_CIA)
                }
                override fun onOpenGameFolders() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
                }
                override fun onOpenGpuDriverManager() {
                    if (isAdded) launchApplet(Fold3DSHomeItem.AppletKind.GPU_DRIVER)
                }
                override fun onOpenHomeSettings() {
                    if (isAdded && _binding != null) openDualScene(DualScene.HOME_SETTINGS)
                }
                override fun onOpenBrowserUrl(url: String) {
                    if (isAdded && _binding != null) openDualScene(DualScene.BROWSER, browserUrl = url)
                }
                override fun onPickOfficialBgmFile(slot: Fold3DSBgmEngine.Slot) {
                    pendingBgmImportSlot = slot
                    pickOfficialBgmLauncher.launch(arrayOf("*/*"))
                }
            }
        )
    }

    private fun registerBackNavigationGuard() {
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val ctx = context ?: return
                    if (activeDualScene != DualScene.HOME) {
                        if ((activeDualScene == DualScene.HOME_SETTINGS || activeDualScene == DualScene.SYSTEM_SETTINGS) &&
                            settingsHost?.handleBackButton() == true
                        ) {
                            return
                        }
                        if (utilityHost?.handleBackButton() == true) {
                            return
                        }
                        Fold3DSSoundEffects.playHomeClose(ctx)
                        closeDualSceneToHome()
                        return
                    }
                    if (movingItemId != null) {
                        Fold3DSSoundEffects.playBackCancel(ctx)
                        cancelMoveMode()
                        return
                    }
                    if (openFolderId != null) {
                        closeActiveFolder()
                        return
                    }
                    isEnabled = false
                    requireActivity().onBackPressedDispatcher.onBackPressed()
                }
            }
        )
    }

    private fun officialRomLauncherFor(kind: Fold3DSHomeItem.AppletKind): (() -> Unit)? {
        val ctx = context ?: return null
        val installed = Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(ctx, currentGames, kind)
            ?: return null
        return {
            if (isAdded) {
                Fold3DSSoundEffects.playConfirmLaunch(requireContext())
                launchOfficialSystemTitle(installed)
            }
        }
    }

    private fun openDualScene(scene: DualScene, browserUrl: String? = null) {
        if (_binding == null || !isAdded) return
        if (scene == DualScene.HOME) {
            closeDualSceneToHome()
            return
        }
        // Cleanly release any previous embedded applet / camera / audio before mounting the new scene
        appletsHost?.teardownActive()
        mediaHost?.teardownActive()
        miiHost?.teardownActive()
        gamesHost?.teardownActive()
        utilityHost?.teardownActive()
        settingsHost?.resetSubPages()
        micBlowDetector?.stop()

        activeDualScene = scene
        binding.topHomeLayer.visibility = View.GONE
        binding.bottomHomeLayer.visibility = View.GONE
        binding.topAppletOverlay.visibility = View.VISIBLE
        binding.bottomAppletOverlay.visibility = View.VISIBLE

        when (scene) {
            DualScene.HOME_SETTINGS -> settingsHost?.mountHomeSettings()
            DualScene.SYSTEM_SETTINGS -> settingsHost?.mountSystemSettings()
            DualScene.GAME_NOTES -> appletsHost?.mountGameNotes()
            DualScene.FRIENDS -> appletsHost?.mountFriends()
            DualScene.NOTIFICATIONS -> appletsHost?.mountNotifications()
            DualScene.ACTIVITY_LOG -> appletsHost?.mountActivityLog()
            DualScene.BROWSER -> appletsHost?.mountBrowser(browserUrl)
            DualScene.CAMERA -> mediaHost?.mountCamera()
            DualScene.SOUND -> mediaHost?.mountSound()
            DualScene.MII_MAKER -> miiHost?.mountMiiMaker(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.MII_MAKER))
            DualScene.MII_PLAZA -> miiHost?.mountMiiPlaza(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.MII_PLAZA))
            DualScene.AR_GAMES -> gamesHost?.mountArGames(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.AR_GAMES))
            DualScene.FACE_RAIDERS -> gamesHost?.mountFaceRaiders(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.FACE_RAIDERS))
            DualScene.ESHOP -> utilityHost?.mountEshop(openBgmSubPageDirectly = false)
            DualScene.ESHOP_BGM -> utilityHost?.mountEshop(openBgmSubPageDirectly = true)
            DualScene.HEALTH_SAFETY -> utilityHost?.mountHealthSafety(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.HEALTH_SAFETY))
            DualScene.DOWNLOAD_PLAY -> utilityHost?.mountDownloadPlay(officialRomLauncherFor(Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY))
            DualScene.NINTENDO_ZONE -> utilityHost?.mountNintendoZone()
            DualScene.MIIVERSE -> utilityHost?.mountMiiverse()
            DualScene.HOME -> Unit
        }

        // Authentic Nintendo 3DS dual-screen spring-in transition
        Fold3DSAnimationUtils.popView(binding.topAppletOverlay, startScale = 0.96f, durationMs = 190L)
        Fold3DSAnimationUtils.popView(binding.bottomAppletOverlay, startScale = 0.96f, durationMs = 190L)
        syncBgmToCurrentState()
    }

    private fun closeDualSceneToHome() {
        if (_binding == null || !isAdded) return
        if (activeDualScene == DualScene.HOME) return

        appletsHost?.teardownActive()
        mediaHost?.teardownActive()
        miiHost?.teardownActive()
        gamesHost?.teardownActive()
        utilityHost?.teardownActive()
        settingsHost?.resetSubPages()

        binding.topAppletOverlay.removeAllViews()
        binding.bottomAppletOverlay.removeAllViews()
        binding.topAppletOverlay.visibility = View.GONE
        binding.bottomAppletOverlay.visibility = View.GONE

        binding.topHomeLayer.visibility = View.VISIBLE
        binding.bottomHomeLayer.visibility = View.VISIBLE
        Fold3DSAnimationUtils.popView(binding.topHomeLayer, startScale = 0.97f, durationMs = 175L)
        Fold3DSAnimationUtils.popView(binding.bottomHomeLayer, startScale = 0.97f, durationMs = 175L)

        activeDualScene = DualScene.HOME
        applySkinToScreens()
        updateTopStatusBar()
        refreshUnreadNotificationDot()
        if (isResumed) {
            micBlowDetector?.start()
        }
        syncBgmToCurrentState()
    }

    private fun syncBgmToCurrentState() {
        val ctx = context ?: return
        if (!isResumed) return
        when (activeDualScene) {
            DualScene.CAMERA,
            DualScene.SOUND,
            DualScene.AR_GAMES,
            DualScene.FACE_RAIDERS -> Fold3DSBgmEngine.stop()
            DualScene.SYSTEM_SETTINGS -> Fold3DSBgmEngine.start(ctx, Fold3DSBgmEngine.Mode.SYSTEM_SETTINGS)
            DualScene.ESHOP, DualScene.ESHOP_BGM -> Fold3DSBgmEngine.start(ctx, Fold3DSBgmEngine.Mode.ESHOP)
            DualScene.MII_MAKER -> Fold3DSBgmEngine.start(ctx, Fold3DSBgmEngine.Mode.MII_MAKER)
            else -> {
                val skin = Fold3DSPreferences.getSkin(ctx)
                val isDark = Fold3DSPreferences.getHomeTheme(ctx).resolveDark(skin)
                val mode = when {
                    openFolderId != null -> Fold3DSBgmEngine.Mode.HOME_FOLDER
                    isDark -> Fold3DSBgmEngine.Mode.HOME_DARK
                    else -> Fold3DSBgmEngine.Mode.HOME_LIGHT
                }
                Fold3DSBgmEngine.start(ctx, mode)
            }
        }
    }

    // ==================== SHELL & SCREEN LAYOUT SYNC ====================

    private fun setupShellOverlay() {
        val shell = binding.fold3dsHomeShell
        shell.passThroughScreens = true
        shell.geometryListener = object : Fold3DSShellView.GeometryListener {
            override fun onGeometryUpdated(geometry: Fold3DSGeometry) {
                syncScreenContainersToGeometry(geometry)
            }
        }
        shell.inputListener = object : Fold3DSShellView.ShellInputListener {
            override fun onButtonChanged(buttonType: Int, pressed: Boolean) {
                val ctx = context ?: return

                // Route hardware shell inputs directly into the active embedded dual-screen 3DS app!
                if (activeDualScene != DualScene.HOME) {
                    if (mediaHost?.handleShellButton(buttonType, pressed) == true) return
                    if (appletsHost?.handleShellButton(buttonType, pressed) == true) return
                    if (miiHost?.handleShellButton(buttonType, pressed) == true) return
                    if (gamesHost?.handleShellButton(buttonType, pressed) == true) return
                    if (utilityHost?.handleShellButton(buttonType, pressed) == true) return
                    if (pressed && buttonType == NativeLibrary.ButtonType.BUTTON_B) {
                        if ((activeDualScene == DualScene.HOME_SETTINGS || activeDualScene == DualScene.SYSTEM_SETTINGS) &&
                            settingsHost?.handleBackButton() == true
                        ) {
                            return
                        }
                        if (utilityHost?.handleBackButton() == true) {
                            return
                        }
                        Fold3DSSoundEffects.playHomeClose(ctx)
                        closeDualSceneToHome()
                    }
                    return
                }

                // Authentic Nintendo 3DS shortcut: pressing L + R together on HOME launches Quick Camera!
                if (buttonType == NativeLibrary.ButtonType.TRIGGER_L ||
                    buttonType == NativeLibrary.ButtonType.TRIGGER_R
                ) {
                    if (pressed) {
                        if (buttonType == NativeLibrary.ButtonType.TRIGGER_L) {
                            isTriggerLHeld = true
                        } else {
                            isTriggerRHeld = true
                        }
                        if (isTriggerLHeld && isTriggerRHeld && !lrComboConsumed) {
                            lrComboConsumed = true
                            triggerQuickCameraFromLR()
                        }
                    } else {
                        val wasCombo = lrComboConsumed
                        if (buttonType == NativeLibrary.ButtonType.TRIGGER_L) {
                            isTriggerLHeld = false
                        } else {
                            isTriggerRHeld = false
                        }
                        if (!isTriggerLHeld && !isTriggerRHeld) {
                            lrComboConsumed = false
                        }
                        if (!wasCombo) {
                            moveGridSelection(
                                dRow = 0,
                                dCol = if (buttonType == NativeLibrary.ButtonType.TRIGGER_L) -3 else 3
                            )
                        }
                    }
                    return
                }

                // Track Y button chord for official 3DS HOME Menu Screenshots (Y + Up/Down/Right)
                if (buttonType == NativeLibrary.ButtonType.BUTTON_Y) {
                    if (pressed) {
                        isButtonYHeld = true
                        yComboConsumed = false
                    } else {
                        val wasCombo = yComboConsumed
                        isButtonYHeld = false
                        yComboConsumed = false
                        if (!wasCombo) {
                            Fold3DSSoundEffects.playCursorMove(ctx)
                            openOptionsForSelectedItem()
                        }
                    }
                    return
                }

                if (!pressed) return

                if (isButtonYHeld) {
                    when (buttonType) {
                        NativeLibrary.ButtonType.DPAD_UP -> {
                            yComboConsumed = true
                            captureHomeScreenshot(Fold3DSScreenshotHelper.Target.TOP)
                            return
                        }
                        NativeLibrary.ButtonType.DPAD_DOWN -> {
                            yComboConsumed = true
                            captureHomeScreenshot(Fold3DSScreenshotHelper.Target.BOTTOM)
                            return
                        }
                        NativeLibrary.ButtonType.DPAD_RIGHT -> {
                            yComboConsumed = true
                            captureHomeScreenshot(Fold3DSScreenshotHelper.Target.BOTH)
                            return
                        }
                    }
                }

                when (buttonType) {
                    NativeLibrary.ButtonType.DPAD_UP -> moveGridSelection(dRow = -1, dCol = 0)
                    NativeLibrary.ButtonType.DPAD_DOWN -> moveGridSelection(dRow = 1, dCol = 0)
                    NativeLibrary.ButtonType.DPAD_LEFT -> moveGridSelection(dRow = 0, dCol = -1)
                    NativeLibrary.ButtonType.DPAD_RIGHT -> moveGridSelection(dRow = 0, dCol = 1)
                    NativeLibrary.ButtonType.BUTTON_ZL -> stepHomeCategory(-1)
                    NativeLibrary.ButtonType.BUTTON_ZR -> stepHomeCategory(1)
                    NativeLibrary.ButtonType.BUTTON_A -> activateSelectedItem()
                    NativeLibrary.ButtonType.BUTTON_B -> handleBackOrJumpHome()
                    NativeLibrary.ButtonType.BUTTON_X -> cycleGridZoom()
                    NativeLibrary.ButtonType.BUTTON_SELECT -> {
                        Fold3DSSoundEffects.playCursorMove(ctx)
                        showHomeMenuSettingsSheet()
                    }
                    NativeLibrary.ButtonType.BUTTON_START -> {
                        Fold3DSSoundEffects.playConfirmLaunch(ctx)
                        openOriginalAzaharSettings()
                    }
                }
            }

            override fun onAnalogStickChanged(stickType: Int, xAxis: Float, yAxis: Float) {
                if (stickType != NativeLibrary.ButtonType.STICK_LEFT) return
                if (activeDualScene != DualScene.HOME) {
                    if (gamesHost?.handleShellAnalog(xAxis, yAxis) == true) return
                    appletsHost?.handleShellAnalog(xAxis)
                    return
                }
                val now = SystemClock.uptimeMillis()
                if (now - lastStickMoveMs < 185L) return
                if (abs(xAxis) < 0.62f && abs(yAxis) < 0.62f) return
                lastStickMoveMs = now
                if (abs(xAxis) >= abs(yAxis)) {
                    moveGridSelection(dRow = 0, dCol = if (xAxis > 0f) 1 else -1)
                } else {
                    moveGridSelection(dRow = if (yAxis > 0f) 1 else -1, dCol = 0)
                }
            }

            override fun onHomeButtonPressed() {
                if (activeDualScene != DualScene.HOME) {
                    Fold3DSSoundEffects.playHomeClose(requireContext())
                    closeDualSceneToHome()
                    return
                }
                Fold3DSSoundEffects.playHomeOpen(requireContext())
                showConsoleQuickMenu()
            }
        }
    }

    private fun handleBackOrJumpHome() {
        val ctx = requireContext()
        when {
            movingItemId != null -> {
                Fold3DSSoundEffects.playBackCancel(ctx)
                cancelMoveMode()
            }
            openFolderId != null -> {
                closeActiveFolder()
            }
            else -> {
                // Authentic 3DS shortcut: pressing B on HOME Menu snaps back to slot #0!
                if (adapter.selectedPosition != 0 && adapter.itemCount > 0) {
                    adapter.setSelectedIndex(0)
                    binding.homeGridRecycler.smoothScrollToPosition(0)
                    binding.fold3dsHomeShell.haptics.playUiTick()
                    Fold3DSSoundEffects.playCursorMove(ctx)
                    updateTopBannerForSelectedItem()
                }
            }
        }
    }

    private fun syncScreenContainersToGeometry(g: Fold3DSGeometry) {
        if (_binding == null) return

        val topParams = FrameLayout.LayoutParams(
            g.topScreenRect.width().roundToInt().coerceAtLeast(1),
            g.topScreenRect.height().roundToInt().coerceAtLeast(1)
        ).apply {
            leftMargin = g.topScreenRect.left.roundToInt()
            topMargin = g.topScreenRect.top.roundToInt()
        }
        binding.topScreenContainer.layoutParams = topParams

        val botW = g.bottomScreenRect.width().roundToInt().coerceAtLeast(1)
        val botH = g.bottomScreenRect.height().roundToInt().coerceAtLeast(1)
        val botParams = FrameLayout.LayoutParams(botW, botH).apply {
            leftMargin = g.bottomScreenRect.left.roundToInt()
            topMargin = g.bottomScreenRect.top.roundToInt()
        }
        binding.bottomScreenContainer.layoutParams = botParams

        val dp = g.density
        // Top header (29) + Category/Context bar (23) + Floating title (22) + Page dots (11) + Bottom dock (29) + padding (6)
        val reservedBarsPx = (120f * dp).roundToInt()
        val availGridH = (botH - reservedBarsPx).coerceAtLeast(86)
        val maxTilePx = when (currentGridRows) {
            1 -> (150f * dp).roundToInt()
            2 -> (112f * dp).roundToInt()
            else -> (104f * dp).roundToInt()
        }
        val minTilePx = (24f * dp).roundToInt()
        val computedTileSize = (availGridH / currentGridRows).coerceIn(minTilePx, maxTilePx)
        adapter.tileSizePx = computedTileSize
    }

    // ==================== GRID, FOLDERS, ZOOM & GIFT UNWRAP ====================

    private fun getActiveGridRows(): Int {
        val ctx = context ?: return 3
        val fId = openFolderId
        if (fId != null) {
            Fold3DSDesktopState.folders.firstOrNull { it.id == fId }?.let {
                return it.gridRows.coerceIn(1, 6)
            }
        }
        return Fold3DSPreferences.getGridRows(ctx).coerceIn(1, 6)
    }

    private fun setupRecyclerGrid() {
        adapter = Fold3DSHomeAdapter(
            onTileClick = { position, item, itemView ->
                val ctx = requireContext()
                // If carrying an icon in Move Mode, place it cleanly at tapped slot or inside tapped Folder!
                val carryId = movingItemId
                if (carryId != null) {
                    handleMoveTargetClick(carryId, position, item)
                    return@Fold3DSHomeAdapter
                }

                if (position == adapter.selectedPosition) {
                    activateItem(item, itemView)
                } else {
                    binding.fold3dsHomeShell.haptics.playUiTick()
                    Fold3DSSoundEffects.playCursorMove(ctx)
                    adapter.setSelectedIndex(position)
                    updateTopBannerForSelectedItem()
                }
            },
            onTileLongClick = { position, item ->
                val ctx = requireContext()
                binding.fold3dsHomeShell.haptics.playButtonDown()
                Fold3DSSoundEffects.playCursorMove(ctx)
                adapter.setSelectedIndex(position)
                updateTopBannerForSelectedItem()
                openOptionsForItem(item)
            }
        )
        gridLayoutManager = GridLayoutManager(
            requireContext(),
            currentGridRows,
            RecyclerView.HORIZONTAL,
            false
        )
        binding.homeGridRecycler.layoutManager = gridLayoutManager
        binding.homeGridRecycler.adapter = adapter
        binding.homeGridRecycler.itemAnimator = null
        // Authentic Nintendo 3DS Top + Bottom Dual-Screen Wallpaper Parallax synchronized with icon scrolling!
        binding.homeGridRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dx != 0 && _binding != null) {
                    gridScrollXAccumulator += dx
                    binding.topBackdropView.parallaxScrollPx = gridScrollXAccumulator
                    binding.bottomBackdropView.parallaxScrollPx = gridScrollXAccumulator
                    updateHomePageDots()
                }
            }
        })
    }

    private fun setupBottomScreenControls() {
        // Blow-to-spin fallback: tapping the top 3D showcase stage gives it a joyful 3D spin + wind gust!
        binding.view3dBannerStage.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            triggerBannerSpinImpulse(0.85f)
        }

        // Authentic Blue Top-Left Internet Pill -> Friend List / NetPlay Rooms
        binding.btnTopWifiPill.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openFriendsApplet()
        }

        // Tap Play Coins / Steps pill -> Pedometer & Play Coins sheet
        binding.textTopStepsCoins.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            showPedometerAndCoinsDialog()
        }

        // Tap Date / Clock -> instant software search
        binding.textTopDate.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            showGameSearchDialog()
        }

        // DDSCitra-inspired 4-Category HOME Tab Strip (also switchable via Hinge LT / RT!)
        binding.tabCatAll.setOnClickListener { selectHomeCategory(Fold3DSPreferences.FILTER_ALL) }
        binding.tabCatGames.setOnClickListener { selectHomeCategory(Fold3DSPreferences.FILTER_GAMES) }
        binding.tabCatSystem.setOnClickListener { selectHomeCategory(Fold3DSPreferences.FILTER_SYSTEM) }
        binding.tabCatTools.setOnClickListener { selectHomeCategory(Fold3DSPreferences.FILTER_TOOLS) }

        // Direct 1-tap Original 3DS HOME Menu & Original Azahar Settings pills in bottom dock
        binding.btnBottomReal3ds.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiConfirm()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            launchReal3DSHomeMenu()
        }
        binding.btnBottomAzaharSettings.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openOriginalAzaharSettings()
        }

        // Top-left authentic 3DS HOME Menu Settings
        binding.btn3dsHomeSettings.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            showHomeMenuSettingsSheet()
        }

        // Center 5 Authentic 3DS Multitasking Applet Bubbles:
        // Game Notes · Friend List / NetPlay · Notifications · Browser (Breakout) · Activity Log
        binding.btn3dsAppletNotes.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openGameNotesApplet()
        }
        binding.btn3dsAppletFriends.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openFriendsApplet()
        }
        binding.btn3dsAppletNotices.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openNotificationsApplet()
        }
        binding.btn3dsAppletBrowser.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openBrowserApplet()
        }
        binding.btn3dsAppletMiiverse.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openDualScene(DualScene.MIIVERSE)
        }
        refreshUnreadNotificationDot()

        // Top-right 1~6 row zoom pair
        binding.btn3dsZoomOut.setOnClickListener { adjustGridZoom(deltaRows = 1) }
        binding.btn3dsZoomIn.setOnClickListener { adjustGridZoom(deltaRows = -1) }

        // Authentic Nintendo 3DS squishy jelly tap animations on all chrome controls
        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnTopWifiPill,
            binding.btn3dsHomeSettings,
            binding.btn3dsAppletNotes,
            binding.btn3dsAppletFriends,
            binding.btn3dsAppletNotices,
            binding.btn3dsAppletBrowser,
            binding.btn3dsAppletMiiverse,
            binding.btn3dsZoomOut,
            binding.btn3dsZoomIn,
            binding.tabCatAll,
            binding.tabCatGames,
            binding.tabCatSystem,
            binding.tabCatTools,
            binding.buttonTileOptions,
            binding.btnBottomReal3ds,
            binding.btnBottomAzaharSettings,
            binding.buttonTileLaunch
        )

        // Contextual Folder / Move bar action button
        binding.btnContextBarAction.setOnClickListener {
            handleBackOrJumpHome()
        }

        // Bottom curved twin 3DS action tabs
        binding.buttonTileOptions.setOnClickListener {
            val ctx = requireContext()
            binding.fold3dsHomeShell.haptics.playUiTick()
            if (movingItemId != null) {
                Fold3DSSoundEffects.playBackCancel(ctx)
                cancelMoveMode()
            } else {
                val sel = adapter.getSelectedItem()
                if (sel is Fold3DSHomeItem.EmptySlotTile && openFolderId == null) {
                    Fold3DSSoundEffects.playCursorMove(ctx)
                    showCreateFolderDialog()
                } else {
                    Fold3DSSoundEffects.playCursorMove(ctx)
                    openOptionsForSelectedItem()
                }
            }
        }
        binding.buttonTileLaunch.setOnClickListener {
            if (movingItemId != null) {
                val sel = adapter.getSelectedItem() ?: return@setOnClickListener
                handleMoveTargetClick(movingItemId!!, adapter.selectedPosition, sel)
            } else {
                activateSelectedItem()
            }
        }
    }

    private fun adjustGridZoom(deltaRows: Int) {
        val ctx = requireContext()
        val next = (currentGridRows + deltaRows).coerceIn(1, 6)
        if (next == currentGridRows) return
        val zoomedIn = next < currentGridRows
        applyGridRows(ctx, next, zoomedIn)
    }

    private fun cycleGridZoom() {
        val ctx = requireContext()
        val next = if (currentGridRows >= 6) 1 else currentGridRows + 1
        val zoomedIn = next < currentGridRows
        applyGridRows(ctx, next, zoomedIn)
    }

    private fun applyGridRows(ctx: android.content.Context, newRows: Int, zoomedIn: Boolean) {
        currentGridRows = newRows.coerceIn(1, 6)
        val fId = openFolderId
        if (fId != null) {
            Fold3DSDesktopState.setFolderGridRows(ctx, fId, currentGridRows)
        } else {
            Fold3DSPreferences.setGridRows(ctx, currentGridRows)
        }
        binding.fold3dsHomeShell.haptics.playUiTick()
        Fold3DSSoundEffects.playZoomStep(ctx, zoomedIn)
        gridLayoutManager.spanCount = currentGridRows
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        animateGridZoomPop(zoomedIn)
        rebuildHomeTiles()
    }

    private fun animateGridZoomPop(zoomedIn: Boolean) {
        val startScale = if (zoomedIn) 0.90f else 1.08f
        binding.homeGridRecycler.scaleX = startScale
        binding.homeGridRecycler.scaleY = startScale
        binding.homeGridRecycler.alpha = 0.72f
        binding.homeGridRecycler.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(190L)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()
    }

    private fun openFolder(folder: Fold3DSFolder) {
        val ctx = requireContext()
        openFolderId = folder.id
        gridScrollXAccumulator = 0f
        binding.topBackdropView.parallaxScrollPx = 0f
        binding.bottomBackdropView.parallaxScrollPx = 0f
        currentGridRows = folder.gridRows.coerceIn(1, 6)
        gridLayoutManager.spanCount = currentGridRows
        Fold3DSSoundEffects.playFolderToggle(ctx, opening = true)
        binding.fold3dsHomeShell.haptics.playUiConfirm()
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        animateGridZoomPop(zoomedIn = true)
        rebuildHomeTiles()
        syncBgmToCurrentState()
    }

    private fun closeActiveFolder() {
        val ctx = requireContext()
        val prevFolderId = openFolderId ?: return
        openFolderId = null
        gridScrollXAccumulator = 0f
        binding.topBackdropView.parallaxScrollPx = 0f
        binding.bottomBackdropView.parallaxScrollPx = 0f
        currentGridRows = Fold3DSPreferences.getGridRows(ctx).coerceIn(1, 6)
        gridLayoutManager.spanCount = currentGridRows
        Fold3DSSoundEffects.playFolderToggle(ctx, opening = false)
        binding.fold3dsHomeShell.haptics.playUiTick()
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        animateGridZoomPop(zoomedIn = false)
        rebuildHomeTiles(preferSelectId = prevFolderId)
        syncBgmToCurrentState()
    }

    private fun startMoveMode(stableId: String) {
        movingItemId = stableId
        adapter.movingStableId = stableId
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        updateContextBar()
        updateTopBannerForSelectedItem()
    }

    private fun cancelMoveMode() {
        movingItemId = null
        adapter.movingStableId = null
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        updateContextBar()
        updateTopBannerForSelectedItem()
    }

    private fun handleMoveTargetClick(carryId: String, position: Int, target: Fold3DSHomeItem) {
        val ctx = requireContext()
        if (target is Fold3DSHomeItem.FolderTile &&
            carryId != target.stableId &&
            carryId.startsWith("game:")
        ) {
            if (Fold3DSDesktopState.moveItemIntoFolder(ctx, carryId, target.folder.id)) {
                Fold3DSSoundEffects.playFolderToggle(ctx, opening = true)
                binding.fold3dsHomeShell.haptics.playUiConfirm()
                Toast.makeText(
                    ctx,
                    getString(R.string.fold3ds_moved_into_folder_toast, target.folder.name),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(ctx, R.string.fold3ds_folder_full_toast, Toast.LENGTH_SHORT).show()
            }
            cancelMoveMode()
            rebuildHomeTiles()
            return
        }

        val targetId = if (target is Fold3DSHomeItem.EmptySlotTile) null else target.stableId
        Fold3DSDesktopState.swapOrMoveHomeItem(
            context = ctx,
            activeFolderId = openFolderId,
            movingId = carryId,
            targetId = targetId,
            targetIndex = position
        )
        Fold3DSSoundEffects.playPinToggle(ctx)
        binding.fold3dsHomeShell.haptics.playUiConfirm()
        cancelMoveMode()
        rebuildHomeTiles(preferSelectId = carryId)
    }

    private fun moveGridSelection(dRow: Int, dCol: Int) {
        val total = adapter.itemCount
        if (total <= 0) return
        val rows = gridLayoutManager.spanCount.coerceAtLeast(1)
        val cur = adapter.selectedPosition
        val curCol = cur / rows
        val curRow = cur % rows

        var targetRow = curRow + dRow
        var targetCol = curCol + dCol
        if (targetRow < 0) {
            targetRow = rows - 1
            targetCol -= 1
        } else if (targetRow >= rows) {
            targetRow = 0
            targetCol += 1
        }
        val nextIndex = (targetCol * rows + targetRow).coerceIn(0, total - 1)
        if (adapter.setSelectedIndex(nextIndex)) {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            binding.homeGridRecycler.smoothScrollToPosition(nextIndex)
            updateTopBannerForSelectedItem()
        }
    }

    private fun pinKeyFor(game: Game): String =
        if (game.titleId != 0L) "tid:${game.titleId}" else "path:${game.path}"

    private fun rebuildHomeTiles(preferSelectId: String? = null) {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        Fold3DSDesktopState.ensureLoaded(ctx)
        val prevId = preferSelectId ?: adapter.getSelectedItem()?.stableId
        val pinnedKeys = Fold3DSPreferences.getPinnedGameKeys(ctx)
        val sortMode = Fold3DSPreferences.getHomeSortMode(ctx)
        val appPrefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)

        val comparator = Comparator<Game> { a, b ->
            val aPin = pinnedKeys.contains(pinKeyFor(a))
            val bPin = pinnedKeys.contains(pinKeyFor(b))
            if (aPin != bPin) return@Comparator if (aPin) -1 else 1
            if (sortMode == Fold3DSPreferences.SORT_RECENT) {
                val aTime = appPrefs.getLong(a.keyLastPlayedTime, 0L)
                val bTime = appPrefs.getLong(b.keyLastPlayedTime, 0L)
                if (aTime != bTime) return@Comparator bTime.compareTo(aTime)
            }
            a.title.lowercase(Locale.getDefault()).compareTo(b.title.lowercase(Locale.getDefault()))
        }

        val visibleGames = currentGames.filter { !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId) }
        val gameByStableId = visibleGames.associateBy { "game:${it.path}:${it.titleId}" }

        fun makeAppletTile(kind: Fold3DSHomeItem.AppletKind): Fold3DSHomeItem.AppletTile {
            val official = if (Fold3DSNativeAppsCatalog.supportsOfficialRomLaunch(kind)) {
                Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(ctx, visibleGames, kind)
            } else {
                null
            }
            return Fold3DSHomeItem.AppletTile(kind = kind, officialGame = official)
        }

        val activeFolder = openFolderId?.let { fId ->
            Fold3DSDesktopState.folders.firstOrNull { it.id == fId }
        }
        if (openFolderId != null && activeFolder == null) {
            openFolderId = null
        }

        val insertedPath = appPrefs.getString("insertedCartridge", "").orEmpty()
        val insertedGame = if (insertedPath.isNotEmpty()) {
            visibleGames.firstOrNull { it.path == insertedPath }
        } else {
            null
        }
        val regularGames = visibleGames.filter { !it.isSystemTitle }.sortedWith(comparator)
        val extraSystemApps = visibleGames.filter {
            it.isSystemTitle && Fold3DSNativeAppsCatalog.appletKindForSystemTitleId(it.titleId) == null
        }.sortedWith(comparator)

        val list: List<Fold3DSHomeItem> = if (activeFolder != null) {
            // Inside a Nintendo 3DS Folder: render items in the folder's custom order
            activeFolder.itemIds.mapNotNull { id ->
                gameByStableId[id]?.let { g ->
                    Fold3DSHomeItem.GameTile(
                        game = g,
                        isPinned = pinnedKeys.contains(pinKeyFor(g)),
                        isGiftWrapped = Fold3DSDesktopState.isGiftWrapped(ctx, id)
                    )
                }
            }
        } else when (currentHomeFilter) {
            Fold3DSPreferences.FILTER_GAMES -> {
                // DDSCitra Games Tab: Game Card Slot + User Games + Folders (clean, clutter-free!)
                val out = mutableListOf<Fold3DSHomeItem>()
                if (insertedGame != null) {
                    out.add(
                        Fold3DSHomeItem.GameTile(
                            game = insertedGame,
                            isPinned = pinnedKeys.contains(pinKeyFor(insertedGame)),
                            isGiftWrapped = false
                        )
                    )
                } else {
                    out.add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT))
                }
                for (g in regularGames) {
                    if (insertedGame != null && g.path == insertedGame.path && g.titleId == insertedGame.titleId) continue
                    val sid = "game:${g.path}:${g.titleId}"
                    if (!Fold3DSDesktopState.isItemInAnyFolder(sid)) {
                        out.add(
                            Fold3DSHomeItem.GameTile(
                                game = g,
                                isPinned = pinnedKeys.contains(pinKeyFor(g)),
                                isGiftWrapped = Fold3DSDesktopState.isGiftWrapped(ctx, sid)
                            )
                        )
                    }
                }
                for (folder in Fold3DSDesktopState.folders) {
                    val validCount = folder.itemIds.count { gameByStableId.containsKey(it) }
                    out.add(Fold3DSHomeItem.FolderTile(folder, validCount))
                }
                out
            }

            Fold3DSPreferences.FILTER_SYSTEM -> {
                // Official Nintendo 3DS System Apps Tab (Real 3DS HOME Menu + Real 3DS Firmware Apps!)
                val out = mutableListOf<Fold3DSHomeItem>()
                for (kind in Fold3DSNativeAppsCatalog.OFFICIAL_3DS_SYSTEM_APPS) {
                    out.add(makeAppletTile(kind))
                }
                for (g in extraSystemApps) {
                    val sid = "game:${g.path}:${g.titleId}"
                    out.add(
                        Fold3DSHomeItem.GameTile(
                            game = g,
                            isPinned = pinnedKeys.contains(pinKeyFor(g)),
                            isGiftWrapped = false
                        )
                    )
                }
                out
            }

            Fold3DSPreferences.FILTER_TOOLS -> {
                // Azahar-RF Native Tools & Original Settings Tab
                Fold3DSNativeAppsCatalog.AZAHAR_TOOL_APPS.map { makeAppletTile(it) }
            }

            else -> {
                // FILTER_ALL (DDSCitra + Real 3DS unified desktop):
                // Slot #0 Card Slot -> Real 3DS HOME -> User Games & Folders FIRST -> Original 3DS System Apps & Azahar Settings!
                val itemPool = LinkedHashMap<String, Fold3DSHomeItem>()

                // 1. Slot #0: Authentic 3DS Game Card Slot (shows inserted cartridge live, or empty slot)
                if (insertedGame != null) {
                    val sid = "game:${insertedGame.path}:${insertedGame.titleId}"
                    itemPool[sid] = Fold3DSHomeItem.GameTile(
                        game = insertedGame,
                        isPinned = pinnedKeys.contains(pinKeyFor(insertedGame)),
                        isGiftWrapped = false
                    )
                } else {
                    val slotTile = Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT)
                    itemPool[slotTile.stableId] = slotTile
                }

                // 2. Original Nintendo 3DS HOME Menu right up front!
                val realHomeTile = makeAppletTile(Fold3DSHomeItem.AppletKind.REAL_HOME_MENU)
                itemPool[realHomeTile.stableId] = realHomeTile

                // 3. Regular user games (Pinned & Recent first so games appear right on Page 1 like DDSCitra!)
                for (g in regularGames) {
                    if (insertedGame != null && g.path == insertedGame.path && g.titleId == insertedGame.titleId) continue
                    val sid = "game:${g.path}:${g.titleId}"
                    if (!Fold3DSDesktopState.isItemInAnyFolder(sid)) {
                        itemPool[sid] = Fold3DSHomeItem.GameTile(
                            game = g,
                            isPinned = pinnedKeys.contains(pinKeyFor(g)),
                            isGiftWrapped = Fold3DSDesktopState.isGiftWrapped(ctx, sid)
                        )
                    }
                }

                // 4. Folders
                for (folder in Fold3DSDesktopState.folders) {
                    val validCount = folder.itemIds.count { gameByStableId.containsKey(it) }
                    itemPool[folder.id] = Fold3DSHomeItem.FolderTile(folder, validCount)
                }

                // 5. Original 3DS System Settings + Original Azahar Settings + All remaining 3DS native apps
                for (kind in Fold3DSNativeAppsCatalog.FACTORY_DESKTOP_APPS) {
                    if (kind == Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT ||
                        kind == Fold3DSHomeItem.AppletKind.REAL_HOME_MENU
                    ) continue
                    val tile = makeAppletTile(kind)
                    itemPool[tile.stableId] = tile
                }

                // 6. Any extra installed system titles not mapped in our catalog
                for (g in extraSystemApps) {
                    val sid = "game:${g.path}:${g.titleId}"
                    if (!Fold3DSDesktopState.isItemInAnyFolder(sid)) {
                        itemPool[sid] = Fold3DSHomeItem.GameTile(
                            game = g,
                            isPinned = pinnedKeys.contains(pinKeyFor(g)),
                            isGiftWrapped = Fold3DSDesktopState.isGiftWrapped(ctx, sid)
                        )
                    }
                }

                // 7. Placed Decorative Badges
                for (placed in Fold3DSDesktopState.placedBadges) {
                    Fold3DSBadges.byId(placed.badgeId)?.let { b ->
                        itemPool[placed.instanceId] = Fold3DSHomeItem.BadgeTile(placed, b)
                    }
                }

                // Respect user's manual ordering from Fold3DSDesktopState.homeOrder first!
                val ordered = mutableListOf<Fold3DSHomeItem>()
                val used = HashSet<String>()
                for (id in Fold3DSDesktopState.homeOrder) {
                    itemPool[id]?.let {
                        ordered.add(it)
                        used.add(id)
                    }
                }
                for ((id, item) in itemPool) {
                    if (used.add(id)) {
                        ordered.add(item)
                    }
                }
                ordered
            }
        }

        val minCols = when (currentGridRows) {
            1 -> 4
            2 -> 5
            3, 4 -> 5
            else -> 7
        }
        val minSlots = currentGridRows * minCols
        val padded = list.toMutableList()
        val targetCount = maxOf(
            minSlots,
            ((padded.size + currentGridRows - 1) / currentGridRows) * currentGridRows
        )
        for (idx in padded.size until targetCount) {
            padded.add(Fold3DSHomeItem.EmptySlotTile(idx))
        }

        updateContextBar()
        updateCategoryTabsUi()
        adapter.submitItems(padded, keepSelectionId = prevId)
        updateTopBannerForSelectedItem()
        updateHomePageDots()
    }

    private fun stepHomeCategory(delta: Int) {
        if (openFolderId != null || movingItemId != null) return
        val next = (currentHomeFilter + delta + 4) % 4
        selectHomeCategory(next)
    }

    private fun selectHomeCategory(filter: Int) {
        if (filter == currentHomeFilter && openFolderId == null) return
        val ctx = context ?: return
        currentHomeFilter = filter.coerceIn(Fold3DSPreferences.FILTER_ALL, Fold3DSPreferences.FILTER_TOOLS)
        Fold3DSPreferences.setHomeFilter(ctx, currentHomeFilter)
        openFolderId = null
        gridScrollXAccumulator = 0f
        binding.topBackdropView.parallaxScrollPx = 0f
        binding.bottomBackdropView.parallaxScrollPx = 0f
        binding.fold3dsHomeShell.haptics.playUiTick()
        Fold3DSSoundEffects.playCursorMove(ctx)
        rebuildHomeTiles()
        binding.homeGridRecycler.scrollToPosition(0)
        adapter.setSelectedIndex(0)
        updateTopBannerForSelectedItem()
        updateHomePageDots()
    }

    private fun updateCategoryTabsUi() {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        val isDark = Fold3DSPreferences.getHomeTheme(ctx).resolveDark(Fold3DSPreferences.getSkin(ctx))
        val tabs = arrayOf(
            Fold3DSPreferences.FILTER_ALL to binding.tabCatAll,
            Fold3DSPreferences.FILTER_GAMES to binding.tabCatGames,
            Fold3DSPreferences.FILTER_SYSTEM to binding.tabCatSystem,
            Fold3DSPreferences.FILTER_TOOLS to binding.tabCatTools
        )
        for ((id, tv) in tabs) {
            val active = id == currentHomeFilter
            if (active) {
                tv.setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_primary)
                tv.setTextColor(Color.WHITE)
            } else {
                tv.setBackgroundResource(
                    if (isDark) R.drawable.bg_3ds_top_tab_dark else R.drawable.bg_fold3ds_pill
                )
                tv.setTextColor(if (isDark) Color.parseColor("#CBD5E1") else Color.parseColor("#475569"))
            }
        }
        val hintColor = if (isDark) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
        binding.textCatLtHint.setTextColor(hintColor)
        binding.textCatRtHint.setTextColor(hintColor)
    }

    private fun updateHomePageDots() {
        if (_binding == null || !isAdded) return
        val total = adapter.itemCount
        val rows = gridLayoutManager.spanCount.coerceAtLeast(1)
        val totalCols = ((total + rows - 1) / rows).coerceAtLeast(1)
        val visibleCols = (binding.homeGridRecycler.width / adapter.tileSizePx.coerceAtLeast(1)).coerceAtLeast(3)
        val pageCount = ((totalCols + visibleCols - 1) / visibleCols).coerceIn(1, 9)
        val firstVisible = gridLayoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
        val curCol = firstVisible / rows
        val curPage = (curCol / visibleCols).coerceIn(0, pageCount - 1)
        val dots = buildString {
            for (i in 0 until pageCount) {
                if (i > 0) append(' ')
                append(if (i == curPage) '●' else '○')
            }
        }
        binding.textHomePageDots.text = dots
    }

    private fun formatCompactPlayTime(seconds: Long): String? {
        if (seconds < 60L) return null
        val mins = seconds / 60L
        val hrs = mins / 60L
        val remMins = mins % 60L
        return if (hrs > 0L) "⏱ ${hrs}h ${remMins}m" else "⏱ ${mins}m"
    }

    private fun updateContextBar() {
        if (_binding == null || !isAdded) return
        val carry = movingItemId
        val activeFolder = openFolderId?.let { id ->
            Fold3DSDesktopState.folders.firstOrNull { it.id == id }
        }
        when {
            carry != null -> {
                binding.barHomeCategoryTabs.visibility = View.GONE
                binding.barFolderOrMove.visibility = View.VISIBLE
                binding.textContextBarTitle.setText(R.string.fold3ds_move_mode_banner)
                binding.btnContextBarAction.setText(R.string.fold3ds_move_cancel)
            }
            activeFolder != null -> {
                binding.barHomeCategoryTabs.visibility = View.GONE
                binding.barFolderOrMove.visibility = View.VISIBLE
                binding.textContextBarTitle.text = "📁 ${activeFolder.name} (${activeFolder.itemIds.size})"
                binding.btnContextBarAction.setText(R.string.fold3ds_folder_back_home)
            }
            else -> {
                binding.barFolderOrMove.visibility = View.GONE
                binding.barHomeCategoryTabs.visibility = View.VISIBLE
            }
        }
    }

    private fun updateTopBannerForSelectedItem() {
        if (_binding == null || !isAdded) return
        val item = adapter.getSelectedItem() ?: return
        val ctx = requireContext()
        val itemChanged = lastBannerStableId != null && lastBannerStableId != item.stableId
        lastBannerStableId = item.stableId

        val stage = binding.view3dBannerStage
        val defaultScale = Fold3DSPreferences.getHomeMenuResolutionScale(ctx)

        if (movingItemId != null) {
            binding.buttonTileOptions.setText(R.string.fold3ds_move_cancel)
            binding.buttonTileLaunch.setText(
                if (item is Fold3DSHomeItem.FolderTile) {
                    R.string.fold3ds_move_put_in_folder
                } else {
                    R.string.fold3ds_move_place_here
                }
            )
        }

        when (item) {
            is Fold3DSHomeItem.GameTile -> {
                if (item.isGiftWrapped) {
                    val giftTitle = getString(R.string.fold3ds_gift_box_title)
                    stage.showcaseBitmap = Fold3DSIconRenderer.renderGiftBoxIcon()
                    stage.badgeGlyph = null
                    stage.isGiftBoxMode = true
                    stage.isGameCardMode = false
                    stage.titleText = giftTitle
                    stage.subtitleText = getString(R.string.fold3ds_gift_box_desc)
                    stage.metaPills = emptyList()
                    binding.textFloatingTitlePill.text = giftTitle
                    if (movingItemId == null) {
                        binding.buttonTileLaunch.setText(R.string.fold3ds_gift_unwrap_action)
                        binding.buttonTileOptions.setText(R.string.fold3ds_action_options)
                    }
                } else {
                    val game = item.game
                    val displayTitle = if (game.fileType == "unknown") {
                        getString(R.string.invalid_rom)
                    } else {
                        game.title
                    }
                    val prefix = if (item.isPinned) "★ " else ""
                    stage.showcaseBitmap = Fold3DSHomeAdapter.decodeGameIcon(game)
                        ?: Fold3DSIconRenderer.renderAppletIcon(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
                    stage.badgeGlyph = null
                    stage.isGiftBoxMode = false
                    stage.isGameCardMode = true
                    stage.titleText = "$prefix$displayTitle"
                    binding.textFloatingTitlePill.text = "$prefix$displayTitle"

                    val pills = mutableListOf<String>()
                    val perGameScale = Fold3DSHomeMenuHelper.getPerGameResolutionScale(game.titleId)
                    val activeScale = if (perGameScale > 0) perGameScale else defaultScale
                    pills.add("${activeScale}× HD")
                    if (game.isSystemTitle) pills.add(getString(R.string.fold3ds_pill_official_3ds))
                    if (game.company.isNotEmpty()) pills.add(game.company.take(14))
                    val playedSec = if (game.titleId != 0L) {
                        try {
                            NativeLibrary.playTimeManagerGetPlayTime(game.titleId)
                        } catch (_: Throwable) {
                            0L
                        }
                    } else {
                        0L
                    }
                    formatCompactPlayTime(playedSec)?.let { pills.add(it) }
                    stage.metaPills = pills
                    stage.subtitleText = pills.joinToString(" · ")
                    if (movingItemId == null) {
                        binding.buttonTileLaunch.setText(R.string.fold3ds_action_launch)
                        binding.buttonTileOptions.setText(R.string.fold3ds_action_options)
                    }
                }
            }

            is Fold3DSHomeItem.FolderTile -> {
                val attachedBadge = Fold3DSBadges.byId(item.folder.badgeId)
                stage.showcaseBitmap = Fold3DSIconRenderer.renderFolderIcon(
                    letter = item.folder.coverChar(),
                    badgeSymbol = attachedBadge?.symbol
                )
                stage.badgeGlyph = null
                stage.isGiftBoxMode = false
                stage.isGameCardMode = false
                stage.titleText = item.folder.name
                stage.subtitleText = getString(R.string.fold3ds_folder_subtitle, item.itemCount)
                stage.metaPills = listOf(getString(R.string.fold3ds_folder_subtitle, item.itemCount))
                binding.textFloatingTitlePill.text = "📁 ${item.folder.name}"
                if (movingItemId == null) {
                    binding.buttonTileLaunch.setText(R.string.fold3ds_action_open)
                    binding.buttonTileOptions.setText(R.string.fold3ds_folder_settings_btn)
                }
            }

            is Fold3DSHomeItem.BadgeTile -> {
                val badgeTitle = badgeDisplayName(item.badge)
                stage.showcaseBitmap = null
                stage.badgeGlyph = item.badge.symbol
                stage.badgeColor = item.badge.bgStart
                stage.isGiftBoxMode = false
                stage.isGameCardMode = false
                stage.titleText = badgeTitle
                stage.subtitleText = getString(R.string.fold3ds_badge_tile_desc)
                stage.metaPills = emptyList()
                binding.textFloatingTitlePill.text = "${item.badge.symbol} $badgeTitle"
                if (movingItemId == null) {
                    binding.buttonTileLaunch.setText(R.string.fold3ds_badges_manage_btn)
                    binding.buttonTileOptions.setText(R.string.fold3ds_action_options)
                }
            }

            is Fold3DSHomeItem.AppletTile -> {
                val official = item.officialGame
                val officialBmp = official?.let { Fold3DSHomeAdapter.decodeGameIcon(it) }
                val title = if (official != null && official.title.isNotBlank() &&
                    item.kind != Fold3DSHomeItem.AppletKind.ESHOP
                ) {
                    official.title
                } else {
                    getString(item.kind.titleRes)
                }
                stage.showcaseBitmap = officialBmp ?: Fold3DSIconRenderer.renderAppletIcon(item.kind)
                stage.badgeGlyph = null
                stage.isGiftBoxMode = false
                stage.isGameCardMode = officialBmp != null
                stage.titleText = title
                binding.textFloatingTitlePill.text = title

                val pills = mutableListOf<String>()
                when (item.kind) {
                    Fold3DSHomeItem.AppletKind.REAL_HOME_MENU -> {
                        val best = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(ctx)
                        if (best != null) {
                            pills.add("${getString(R.string.fold3ds_pill_official_3ds)} · ${best.displayLabel}")
                            pills.add("${defaultScale}× HD")
                        } else {
                            pills.add(getString(R.string.fold3ds_pill_download_nus))
                        }
                    }
                    Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS -> {
                        pills.add(getString(R.string.fold3ds_pill_azahar_native))
                        pills.add("Azahar-RF")
                    }
                    else -> {
                        if (official != null && Fold3DSNativeAppsCatalog.shouldLaunchOfficialDirectly(item.kind)) {
                            pills.add(getString(R.string.fold3ds_pill_official_3ds))
                            pills.add("${defaultScale}× HD")
                        } else if (Fold3DSNativeAppsCatalog.shouldLaunchOfficialDirectly(item.kind)) {
                            pills.add(getString(R.string.fold3ds_pill_builtin_fallback))
                        } else {
                            pills.add(getString(item.kind.subtitleRes).take(18))
                        }
                    }
                }
                stage.metaPills = pills
                stage.subtitleText = getString(item.kind.subtitleRes)
                if (movingItemId == null) {
                    binding.buttonTileLaunch.setText(
                        if (item.kind == Fold3DSHomeItem.AppletKind.REAL_HOME_MENU ||
                            (official != null && Fold3DSNativeAppsCatalog.shouldLaunchOfficialDirectly(item.kind))
                        ) {
                            R.string.fold3ds_action_launch
                        } else {
                            R.string.fold3ds_action_open
                        }
                    )
                    binding.buttonTileOptions.setText(R.string.fold3ds_action_options)
                }
            }

            is Fold3DSHomeItem.EmptySlotTile -> {
                val title = getString(R.string.fold3ds_empty_slot_title)
                stage.showcaseBitmap = null
                stage.badgeGlyph = null
                stage.isGiftBoxMode = false
                stage.isGameCardMode = false
                stage.titleText = ""
                stage.subtitleText = ""
                stage.metaPills = emptyList()
                binding.textFloatingTitlePill.text = title
                if (movingItemId == null) {
                    binding.buttonTileLaunch.setText(R.string.fold3ds_applet_game_folders)
                    binding.buttonTileOptions.setText(
                        if (openFolderId == null) {
                            R.string.fold3ds_create_folder_btn
                        } else {
                            R.string.fold3ds_folder_back_home
                        }
                    )
                }
            }
        }

        if (itemChanged) {
            stage.triggerItemSwapAnimation()
            Fold3DSAnimationUtils.popView(binding.textFloatingTitlePill, startScale = 0.93f, durationMs = 155L)
        } else {
            stage.invalidate()
        }
    }

    // ==================== TILE ACTIVATION, GIFT UNWRAP & SPIN ====================

    private fun activateSelectedItem() {
        val item = adapter.getSelectedItem() ?: return
        val holder = binding.homeGridRecycler.findViewHolderForAdapterPosition(adapter.selectedPosition)
        activateItem(item, holder?.itemView)
    }

    private fun activateItem(item: Fold3DSHomeItem, itemView: View?) {
        val ctx = requireContext()
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunchElapsedMs < 500L) return
        lastLaunchElapsedMs = now

        when (item) {
            is Fold3DSHomeItem.GameTile -> {
                if (item.isGiftWrapped) {
                    unwrapGiftTile(item, itemView)
                } else {
                    binding.fold3dsHomeShell.haptics.playUiConfirm()
                    Fold3DSSoundEffects.playConfirmLaunch(ctx)
                    launchGame(item.game)
                }
            }

            is Fold3DSHomeItem.FolderTile -> openFolder(item.folder)

            is Fold3DSHomeItem.BadgeTile -> {
                binding.fold3dsHomeShell.haptics.playUiTick()
                Fold3DSSoundEffects.playCursorMove(ctx)
                showBadgeManagerDialog()
            }

            is Fold3DSHomeItem.AppletTile -> {
                binding.fold3dsHomeShell.haptics.playUiConfirm()
                Fold3DSSoundEffects.playConfirmLaunch(ctx)
                if (item.kind == Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES) {
                    openSystemFilesApplet()
                } else {
                    launchApplet(item.kind)
                }
            }

            is Fold3DSHomeItem.EmptySlotTile -> {
                binding.fold3dsHomeShell.haptics.playUiTick()
                Fold3DSSoundEffects.playCursorMove(ctx)
                launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
            }
        }
    }

    /** Plays the joyous Nintendo 3DS gift-box unwrap flip + sparkle gust + confetti burst + fanfare! */
    private fun unwrapGiftTile(item: Fold3DSHomeItem.GameTile, itemView: View?) {
        val ctx = requireContext()
        Fold3DSSoundEffects.playGiftUnwrap(ctx)
        binding.fold3dsHomeShell.haptics.playUiConfirm()
        binding.topBackdropView.triggerWindBurst(1.0f)
        binding.view3dBannerStage.triggerGiftUnwrapBurst()

        val finishUnwrap = {
            Fold3DSDesktopState.markGiftUnwrapped(ctx, item.stableId)
            Fold3DSNotificationsStore.post(
                ctx,
                Fold3DSNotificationsStore.Category.SOFTWARE,
                "🎁",
                getString(R.string.fold3ds_notice_gift_title),
                getString(R.string.fold3ds_notice_gift_body, item.game.title),
                dedupeKey = "gift_${item.stableId}"
            )
            if (_binding != null && isAdded) {
                rebuildHomeTiles(preferSelectId = item.stableId)
                refreshUnreadNotificationDot()
                Toast.makeText(
                    ctx,
                    getString(R.string.fold3ds_gift_unwrapped_toast, item.game.title),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        if (itemView != null) {
            itemView.animate()
                .scaleX(1.25f)
                .scaleY(1.25f)
                .rotationY(360f)
                .setDuration(420L)
                .setInterpolator(OvershootInterpolator(1.3f))
                .withEndAction {
                    itemView.scaleX = 1f
                    itemView.scaleY = 1f
                    itemView.rotationY = 0f
                    finishUnwrap()
                }
                .start()
        } else {
            finishUnwrap()
        }
    }

    private fun triggerBannerSpinImpulse(strength: Float) {
        if (_binding == null || !isAdded) return
        binding.topBackdropView.triggerWindBurst(strength)
        binding.view3dBannerStage.addSpinImpulse(strength)
    }

    private fun launchGame(game: Game) {
        val now = SystemClock.uptimeMillis()
        if (now - lastLaunchElapsedMs < 900L) return
        lastLaunchElapsedMs = now
        Fold3DSBgmEngine.stop()
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        prefs.edit {
            putLong(game.keyLastPlayedTime, System.currentTimeMillis())
        }
        val b = _binding
        if (b == null || !isAdded) {
            val action = HomeNavigationDirections.actionGlobalEmulationActivity(game)
            findNavController().navigate(action)
            return
        }
        // Authentic Nintendo 3DS luminous concentric launch wave & 3D icon flourish!
        b.view3dBannerStage.addSpinImpulse(0.70f)
        b.viewLaunchWave.playLaunchBurst {
            if (isAdded) {
                try {
                    val action = HomeNavigationDirections.actionGlobalEmulationActivity(game)
                    findNavController().navigate(action)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Authentic Nintendo 3DS dual-screen console wake choreography + crystalline wake chime on app open. */
    private fun playConsoleWakeAnimation() {
        val b = _binding ?: return
        val ctx = context ?: return
        b.root.postDelayed({
            if (isAdded) Fold3DSSoundEffects.playBootChime(ctx)
        }, 120L)
        b.view3dBannerStage.alpha = 0f
        b.view3dBannerStage.scaleX = 0.93f
        b.view3dBannerStage.scaleY = 0.93f
        b.view3dBannerStage.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260L)
            .setInterpolator(OvershootInterpolator(1.08f))
            .start()

        Fold3DSAnimationUtils.animateWakeStagger(
            listOf(
                b.btn3dsHomeSettings,
                b.btn3dsAppletNotes,
                b.btn3dsAppletFriends,
                b.btn3dsAppletNotices,
                b.btn3dsAppletBrowser,
                b.btn3dsAppletMiiverse,
                b.btn3dsZoomOut,
                b.btn3dsZoomIn
            ),
            baseDelayMs = 40L,
            stepDelayMs = 26L
        )

        b.homeGridRecycler.alpha = 0f
        b.homeGridRecycler.translationY = 14f * resources.displayMetrics.density
        b.homeGridRecycler.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(85L)
            .setDuration(240L)
            .start()
    }

    private fun openSystemFilesApplet() {
        val ctx = requireContext()
        val installedMenus = Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(ctx)
        val options = mutableListOf<Pair<String, () -> Unit>>()
        if (installedMenus.isNotEmpty()) {
            val best = installedMenus.first()
            options.add(
                getString(R.string.fold3ds_launch_real_home_option, best.displayLabel) to {
                    launchReal3DSHomeMenu(best)
                }
            )
        }
        options.add(
            getString(R.string.fold3ds_sys_action_download_nus) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment)
            }
        )
        options.add(
            getString(R.string.fold3ds_applet_system_manage) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesFragment)
            }
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_applet_download_sys)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Boots the REAL original Nintendo 3DS HOME Menu (4x HD + Chinese defaults) or opens NUS downloader. */
    private fun launchReal3DSHomeMenu(explicitMenu: Fold3DSHomeMenuHelper.InstalledHomeMenu? = null) {
        val ctx = requireContext()
        val target = explicitMenu ?: Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(ctx)
        if (target == null) {
            Toast.makeText(ctx, R.string.fold3ds_real_home_need_nus_toast, Toast.LENGTH_LONG).show()
            findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment)
            return
        }
        Fold3DSHomeMenuHelper.applyHomeMenuLaunchDefaults(ctx, target)
        val homeGame = Fold3DSHomeMenuHelper.createHomeMenuGame(ctx, target)
        launchGame(homeGame)
    }

    /** Boots an official installed Nintendo 3DS firmware title (00040010...) at 4x HD & auto-region. */
    private fun launchOfficialSystemTitle(game: Game) {
        val ctx = requireContext()
        Fold3DSHomeMenuHelper.applySystemTitleLaunchDefaults(ctx, game)
        launchGame(game)
    }

    /** Opens Azahar's REAL original Android SettingsActivity directly (no custom replica wrapper). */
    private fun openOriginalAzaharSettings() {
        val ctx = requireContext()
        SettingsActivity.launch(ctx, SettingsFile.FILE_NAME_CONFIG, "", "")
    }

    /** Opens the REAL original Nintendo 3DS System Settings ROM if installed, else guides to NUS / Azahar Settings. */
    private fun openOriginal3DSSystemSettings() {
        val ctx = requireContext()
        val official = Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(
            ctx,
            currentGames,
            Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS
        )
        if (official != null) {
            launchOfficialSystemTitle(official)
            return
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_app_system_settings_3ds)
            .setMessage(R.string.fold3ds_real_sysset_need_nus_msg)
            .setPositiveButton(R.string.fold3ds_sys_action_download_nus) { _, _ ->
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment)
            }
            .setNeutralButton(R.string.fold3ds_applet_azahar_settings) { _, _ ->
                openOriginalAzaharSettings()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun launchApplet(kind: Fold3DSHomeItem.AppletKind) {
        val ctx = requireContext()
        val mainActivity = activity as? MainActivity

        // First-class rule: for EVERY official Nintendo 3DS built-in system app, if the official NUS
        // firmware title is installed, launch the REAL original Nintendo 3DS interface directly!
        if (Fold3DSNativeAppsCatalog.shouldLaunchOfficialDirectly(kind)) {
            if (kind == Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS) {
                openOriginal3DSSystemSettings()
                return
            }
            val official = Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(ctx, currentGames, kind)
            if (official != null) {
                launchOfficialSystemTitle(official)
                return
            }
        }

        when (kind) {
            Fold3DSHomeItem.AppletKind.REAL_HOME_MENU -> launchReal3DSHomeMenu()
            Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS -> openOriginal3DSSystemSettings()
            Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS -> openOriginalAzaharSettings()
            Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
                )
            }
            Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS -> openFold3DSSettings()
            Fold3DSHomeItem.AppletKind.GPU_DRIVER -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_driverManagerFragment
                )
            }
            Fold3DSHomeItem.AppletKind.GAME_FOLDERS -> {
                GameFoldersDialogFragment().show(
                    childFragmentManager,
                    GameFoldersDialogFragment.TAG
                )
            }
            Fold3DSHomeItem.AppletKind.INSTALL_CIA -> {
                mainActivity?.ciaFileInstaller?.launch(true)
            }
            Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesFragment
                )
            }
            Fold3DSHomeItem.AppletKind.CLASSIC_LIST -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_gamesFragment
                )
            }
            Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT -> openGameCardSlotPicker()
            else -> launchBuiltinFallbackApplet(kind)
        }
    }

    /** Opens our offline built-in dual-screen version (used before NUS download or from Options menu). */
    private fun launchBuiltinFallbackApplet(kind: Fold3DSHomeItem.AppletKind) {
        when (kind) {
            Fold3DSHomeItem.AppletKind.CAMERA_3DS -> openCameraApplet()
            Fold3DSHomeItem.AppletKind.SOUND_3DS -> openSoundApplet()
            Fold3DSHomeItem.AppletKind.HEALTH_SAFETY -> openDualScene(DualScene.HEALTH_SAFETY)
            Fold3DSHomeItem.AppletKind.MII_MAKER -> openDualScene(DualScene.MII_MAKER)
            Fold3DSHomeItem.AppletKind.MII_PLAZA -> openDualScene(DualScene.MII_PLAZA)
            Fold3DSHomeItem.AppletKind.AR_GAMES -> openDualScene(DualScene.AR_GAMES)
            Fold3DSHomeItem.AppletKind.FACE_RAIDERS -> openDualScene(DualScene.FACE_RAIDERS)
            Fold3DSHomeItem.AppletKind.ACTIVITY_LOG -> openActivityLogApplet()
            Fold3DSHomeItem.AppletKind.DOWNLOAD_PLAY -> openDualScene(DualScene.DOWNLOAD_PLAY)
            Fold3DSHomeItem.AppletKind.ESHOP -> openDualScene(DualScene.ESHOP)
            Fold3DSHomeItem.AppletKind.NINTENDO_ZONE -> openDualScene(DualScene.NINTENDO_ZONE)
            Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS -> openSystemSettingsHub()
            else -> Unit
        }
    }

    /** Handles tapping the authentic 3DS Game Card Slot when no cartridge is currently inserted. */
    private fun openGameCardSlotPicker() {
        val ctx = requireContext()
        val cartGames = currentGames.filter { !it.isSystemTitle && it.isInsertable }
        if (cartGames.isEmpty()) {
            GameFoldersDialogFragment().show(childFragmentManager, GameFoldersDialogFragment.TAG)
            Toast.makeText(ctx, R.string.fold3ds_app_game_card_add_hint, Toast.LENGTH_SHORT).show()
            return
        }
        val names = cartGames.map { "🎴 ${it.title}" }.toTypedArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_app_game_card)
            .setItems(names) { _, which ->
                val chosen = cartGames[which]
                PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext).edit {
                    putString("insertedCartridge", chosen.path)
                }
                Fold3DSSoundEffects.playPinToggle(ctx)
                rebuildHomeTiles(preferSelectId = "game:${chosen.path}:${chosen.titleId}")
                Toast.makeText(ctx, getString(R.string.fold3ds_insert_cartridge) + ": ${chosen.title}", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.fold3ds_applet_game_folders) { _, _ ->
                GameFoldersDialogFragment().show(childFragmentManager, GameFoldersDialogFragment.TAG)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== HOME MENU SETTINGS (3DS TOP-LEFT CORNER — DUAL SCREEN) ====================

    private fun showHomeMenuSettingsSheet() {
        openDualScene(DualScene.HOME_SETTINGS)
    }

    private fun showBrightnessDialog() {
        val ctx = requireContext()
        val powerSave = Fold3DSPreferences.isPowerSavingMode(ctx)
        val labels = arrayOf(
            getString(R.string.fold3ds_brightness_auto),
            getString(R.string.fold3ds_brightness_level, 1),
            getString(R.string.fold3ds_brightness_level, 2),
            getString(R.string.fold3ds_brightness_level, 3),
            getString(R.string.fold3ds_brightness_level, 4),
            getString(R.string.fold3ds_brightness_level, 5),
            getString(
                R.string.fold3ds_power_saving_toggle,
                if (powerSave) getString(R.string.fold3ds_state_on) else getString(R.string.fold3ds_state_off)
            )
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_brightness_dialog_title)
            .setItems(labels) { _, which ->
                if (which == 6) {
                    Fold3DSPreferences.setPowerSavingMode(ctx, !powerSave)
                } else {
                    Fold3DSPreferences.setHomeBrightnessLevel(ctx, which)
                }
                Fold3DSSoundEffects.playCursorMove(ctx)
                applyWindowBrightness()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyWindowBrightness() {
        val act = activity ?: return
        val ctx = context ?: return
        val level = Fold3DSPreferences.getHomeBrightnessLevel(ctx)
        val powerSave = Fold3DSPreferences.isPowerSavingMode(ctx)
        val lp = act.window.attributes
        lp.screenBrightness = if (level == 0) {
            if (powerSave) 0.35f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            val base = 0.16f + (level - 1) * 0.21f
            if (powerSave) (base * 0.72f).coerceAtLeast(0.12f) else base.coerceAtMost(1.0f)
        }
        act.window.attributes = lp
    }

    private fun showThemeShuffleDialog() {
        val ctx = requireContext()
        val allThemes = Fold3DSHomeTheme.entries.filter { it != Fold3DSHomeTheme.AUTO }
        val names = allThemes.map { themeDisplayName(it) }.toTypedArray()
        val savedIds = Fold3DSPreferences.getShuffleThemeIds(ctx)
        val checked = BooleanArray(allThemes.size) { i -> savedIds.contains(allThemes[i].id) }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_shuffle_dialog_title)
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(R.string.fold3ds_shuffle_enable_btn) { _, _ ->
                val chosen = allThemes.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
                if (chosen.isEmpty()) {
                    Fold3DSPreferences.setThemeShuffleEnabled(ctx, false)
                    Toast.makeText(ctx, R.string.fold3ds_shuffle_disabled_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Fold3DSPreferences.setShuffleThemeIds(ctx, chosen)
                    Fold3DSPreferences.setThemeShuffleEnabled(ctx, true)
                    Fold3DSPreferences.rollNextShuffledTheme(ctx)
                    Fold3DSSoundEffects.playPinToggle(ctx)
                    applySkinToScreens()
                    Toast.makeText(
                        ctx,
                        getString(R.string.fold3ds_shuffle_enabled_toast, chosen.size),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNeutralButton(R.string.fold3ds_shuffle_disable_btn) { _, _ ->
                Fold3DSPreferences.setThemeShuffleEnabled(ctx, false)
                Toast.makeText(ctx, R.string.fold3ds_shuffle_disabled_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLayoutSlotsDialog() {
        val ctx = requireContext()
        val saved = Fold3DSDesktopState.listSavedLayouts(ctx)
        val labels = Array(Fold3DSDesktopState.MAX_LAYOUT_SLOTS) { idx ->
            val slot = idx + 1
            val snap = saved[slot]
            if (snap != null) {
                getString(
                    R.string.fold3ds_layout_slot_occupied,
                    slot,
                    snap.label,
                    snap.gridRows,
                    snap.folders.size
                )
            } else {
                getString(R.string.fold3ds_layout_slot_empty, slot)
            }
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_home_setting_layouts)
            .setItems(labels) { _, which ->
                val slot = which + 1
                val snap = saved[slot]
                val actions = mutableListOf<Pair<String, () -> Unit>>()
                if (snap != null) {
                    actions.add(getString(R.string.fold3ds_layout_action_load) to {
                        if (Fold3DSDesktopState.loadLayoutFromSlot(ctx, slot)) {
                            openFolderId = null
                            currentGridRows = Fold3DSPreferences.getGridRows(ctx)
                            gridLayoutManager.spanCount = currentGridRows
                            Fold3DSSoundEffects.playConfirmLaunch(ctx)
                            applySkinToScreens()
                            binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
                            rebuildHomeTiles()
                            Toast.makeText(
                                ctx,
                                getString(R.string.fold3ds_layout_loaded_toast, slot),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    })
                }
                actions.add(getString(R.string.fold3ds_layout_action_save) to {
                    val input = EditText(ctx).apply {
                        setText(snap?.label ?: getString(R.string.fold3ds_layout_default_name, slot))
                        isSingleLine = true
                    }
                    MaterialAlertDialogBuilder(ctx)
                        .setTitle(getString(R.string.fold3ds_layout_save_title, slot))
                        .setView(wrapDialogPadding(input))
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            Fold3DSDesktopState.saveCurrentLayoutToSlot(
                                ctx,
                                slot,
                                input.text?.toString() ?: ""
                            )
                            Fold3DSSoundEffects.playPinToggle(ctx)
                            Toast.makeText(
                                ctx,
                                getString(R.string.fold3ds_layout_saved_toast, slot),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                })
                if (snap != null) {
                    actions.add(getString(R.string.fold3ds_layout_action_delete) to {
                        Fold3DSDesktopState.deleteLayoutSlot(ctx, slot)
                        Fold3DSSoundEffects.playBackCancel(ctx)
                    })
                }
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(labels[which])
                    .setItems(actions.map { it.first }.toTypedArray()) { _, aIdx ->
                        actions[aIdx].second.invoke()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showBadgeManagerDialog(attachToFolderId: String? = null) {
        val ctx = requireContext()
        val coins = Fold3DSPedometer.getPlayCoins(ctx)
        val items = Fold3DSBadges.ALL.map { b ->
            val unlocked = Fold3DSDesktopState.isBadgeUnlocked(ctx, b.id)
            val name = badgeDisplayName(b)
            if (unlocked) {
                "${b.symbol} $name"
            } else {
                "${b.symbol} $name  🔒 (🪙 ${b.coinCost})"
            }
        }.toTypedArray()

        val title = if (attachToFolderId != null) {
            getString(R.string.fold3ds_badge_pick_for_folder, coins)
        } else {
            getString(R.string.fold3ds_home_setting_badges, coins)
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(items) { _, which ->
                val badge = Fold3DSBadges.ALL[which]
                val unlocked = Fold3DSDesktopState.isBadgeUnlocked(ctx, badge.id)
                if (!unlocked) {
                    if (Fold3DSPedometer.spendPlayCoins(ctx, badge.coinCost)) {
                        Fold3DSDesktopState.unlockBadge(ctx, badge.id)
                        Fold3DSSoundEffects.playGiftUnwrap(ctx)
                        Toast.makeText(
                            ctx,
                            getString(R.string.fold3ds_badge_unlocked_toast, badgeDisplayName(badge)),
                            Toast.LENGTH_SHORT
                        ).show()
                        applyChosenBadge(ctx, badge, attachToFolderId)
                    } else {
                        Fold3DSSoundEffects.playBackCancel(ctx)
                        Toast.makeText(
                            ctx,
                            getString(R.string.fold3ds_badge_need_coins_toast, badge.coinCost),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    applyChosenBadge(ctx, badge, attachToFolderId)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyChosenBadge(ctx: android.content.Context, badge: Fold3DSBadge, folderId: String?) {
        if (folderId != null) {
            Fold3DSDesktopState.setFolderBadge(ctx, folderId, badge.id)
            Fold3DSSoundEffects.playPinToggle(ctx)
            rebuildHomeTiles(preferSelectId = folderId)
        } else {
            val placed = Fold3DSDesktopState.placeBadgeOnHome(ctx, badge.id)
            Fold3DSSoundEffects.playPinToggle(ctx)
            openFolderId = null
            rebuildHomeTiles(preferSelectId = placed.instanceId)
        }
    }

    private fun showPedometerAndCoinsDialog() {
        val ctx = requireContext()
        val hasStepPerm = Fold3DSPedometer.hasStepPermission(ctx)
        val hasMicPerm = micBlowDetector?.hasMicPermission() == true
        val msg = buildString {
            append(getString(R.string.fold3ds_pedometer_dialog_body, todaySteps, playCoins))
            if (!hasStepPerm) {
                append("\n\n")
                append(getString(R.string.fold3ds_pedometer_need_perm_hint))
            }
        }
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_pedometer_dialog_title)
            .setMessage(msg)
            .setPositiveButton(R.string.fold3ds_badges_manage_btn) { _, _ ->
                showBadgeManagerDialog()
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (!hasStepPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setNeutralButton(R.string.fold3ds_pedometer_grant_btn) { _, _ ->
                requestStepPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        } else if (!hasMicPerm && Fold3DSPreferences.isMicSpinEnabled(ctx)) {
            builder.setNeutralButton(R.string.fold3ds_mic_grant_btn) { _, _ ->
                requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        builder.show()
    }

    private fun showScreenshotPickerDialog() {
        val labels = arrayOf(
            getString(R.string.fold3ds_screenshot_top),
            getString(R.string.fold3ds_screenshot_bottom),
            getString(R.string.fold3ds_screenshot_both)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.fold3ds_home_setting_screenshot)
            .setItems(labels) { _, which ->
                val target = when (which) {
                    0 -> Fold3DSScreenshotHelper.Target.TOP
                    1 -> Fold3DSScreenshotHelper.Target.BOTTOM
                    else -> Fold3DSScreenshotHelper.Target.BOTH
                }
                binding.root.postDelayed({ captureHomeScreenshot(target) }, 160L)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun captureHomeScreenshot(target: Fold3DSScreenshotHelper.Target) {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        Fold3DSSoundEffects.playShutter(ctx)
        binding.fold3dsHomeShell.haptics.playButtonDown()

        // Crisp Nintendo 3DS camera shutter flash!
        binding.viewShutterFlash.visibility = View.VISIBLE
        binding.viewShutterFlash.alpha = 0.85f
        binding.viewShutterFlash.animate()
            .alpha(0f)
            .setDuration(240L)
            .withEndAction {
                if (_binding != null) binding.viewShutterFlash.visibility = View.GONE
            }
            .start()

        val ok = Fold3DSScreenshotHelper.captureAndSave(
            ctx,
            binding.topScreenContainer,
            binding.bottomScreenContainer,
            target
        )
        if (ok) {
            Fold3DSNotificationsStore.post(
                ctx,
                Fold3DSNotificationsStore.Category.SYSTEM,
                "📸",
                getString(R.string.fold3ds_notice_shot_title),
                getString(R.string.fold3ds_notice_shot_body)
            )
            refreshUnreadNotificationDot()
        }
        Toast.makeText(
            ctx,
            if (ok) R.string.fold3ds_screenshot_saved_toast else R.string.fold3ds_screenshot_failed_toast,
            Toast.LENGTH_SHORT
        ).show()
    }

    // ==================== FOLDER / GAME / BADGE OPTIONS ====================

    private fun openOptionsForSelectedItem() {
        val item = adapter.getSelectedItem() ?: return
        openOptionsForItem(item)
    }

    private fun openOptionsForItem(item: Fold3DSHomeItem) {
        when (item) {
            is Fold3DSHomeItem.GameTile -> showGameOptionsDialog(item)
            is Fold3DSHomeItem.FolderTile -> showFolderOptionsDialog(item.folder)
            is Fold3DSHomeItem.BadgeTile -> showPlacedBadgeOptionsDialog(item)
            is Fold3DSHomeItem.AppletTile -> showAppletOptionsDialog(item)
            is Fold3DSHomeItem.EmptySlotTile -> {
                if (openFolderId == null) showCreateFolderDialog() else showConsoleQuickMenu()
            }
        }
    }

    private fun showAppletOptionsDialog(tile: Fold3DSHomeItem.AppletTile) {
        val ctx = requireContext()
        val options = mutableListOf<Pair<String, () -> Unit>>()

        if (tile.kind == Fold3DSHomeItem.AppletKind.REAL_HOME_MENU) {
            val installedMenus = Fold3DSHomeMenuHelper.findAllInstalledHomeMenus(ctx)
            if (installedMenus.isNotEmpty()) {
                for (menu in installedMenus) {
                    options.add(
                        getString(R.string.fold3ds_launch_real_home_option, menu.displayLabel) to {
                            Fold3DSSoundEffects.playConfirmLaunch(ctx)
                            launchReal3DSHomeMenu(menu)
                        }
                    )
                }
            }
            options.add(getString(R.string.fold3ds_sys_action_download_nus) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment)
            })
            options.add(getString(R.string.fold3ds_applet_system_manage) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesFragment)
            })
        } else {
            val installedOfficial = tile.officialGame
                ?: Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(ctx, currentGames, tile.kind)

            if (installedOfficial != null && Fold3DSNativeAppsCatalog.supportsOfficialRomLaunch(tile.kind)) {
                options.add(getString(R.string.fold3ds_option_launch_official_3ds) to {
                    Fold3DSSoundEffects.playConfirmLaunch(ctx)
                    launchOfficialSystemTitle(installedOfficial)
                })
                if (tile.kind != Fold3DSHomeItem.AppletKind.SYSTEM_SETTINGS_3DS) {
                    options.add(getString(R.string.fold3ds_option_open_builtin) to {
                        Fold3DSSoundEffects.playConfirmLaunch(ctx)
                        launchBuiltinFallbackApplet(tile.kind)
                    })
                }
                if (installedOfficial.titleId != 0L) {
                    options.add(getString(R.string.application_settings) to {
                        val gameId = String.format("%016X", installedOfficial.titleId)
                        SettingsActivity.launch(ctx, SettingsFile.FILE_NAME_CONFIG, gameId, installedOfficial.title)
                    })
                }
            } else {
                options.add(getString(R.string.fold3ds_action_open) to {
                    Fold3DSSoundEffects.playConfirmLaunch(ctx)
                    launchApplet(tile.kind)
                })
                if (Fold3DSNativeAppsCatalog.supportsOfficialRomLaunch(tile.kind)) {
                    options.add(getString(R.string.fold3ds_sys_action_download_nus) to {
                        findNavController().navigate(R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment)
                    })
                }
            }
        }

        if (tile.kind != Fold3DSHomeItem.AppletKind.GAME_CARD_SLOT &&
            currentHomeFilter == Fold3DSPreferences.FILTER_ALL
        ) {
            options.add(getString(R.string.fold3ds_move_icon_option) to {
                startMoveMode(tile.stableId)
            })
        }
        options.add(getString(R.string.fold3ds_action_quick_menu) to { showConsoleQuickMenu() })

        MaterialAlertDialogBuilder(ctx)
            .setTitle(tile.kind.titleRes)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCreateFolderDialog() {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            hint = getString(R.string.fold3ds_folder_name_hint)
            isSingleLine = true
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_create_folder_btn)
            .setView(wrapDialogPadding(input))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                    .ifEmpty { getString(R.string.fold3ds_folder_default_name, Fold3DSDesktopState.folders.size + 1) }
                val created = Fold3DSDesktopState.createFolder(ctx, name)
                if (created != null) {
                    Fold3DSSoundEffects.playFolderToggle(ctx, opening = true)
                    rebuildHomeTiles(preferSelectId = created.id)
                } else {
                    Toast.makeText(ctx, R.string.fold3ds_folder_limit_toast, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showFolderOptionsDialog(folder: Fold3DSFolder) {
        val ctx = requireContext()
        val options = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_action_open) to { openFolder(folder) },
            getString(R.string.fold3ds_folder_rename) to {
                val input = EditText(ctx).apply {
                    setText(folder.name)
                    isSingleLine = true
                }
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.fold3ds_folder_rename)
                    .setView(wrapDialogPadding(input))
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        Fold3DSDesktopState.renameFolder(ctx, folder.id, input.text?.toString() ?: "")
                        Fold3DSSoundEffects.playCursorMove(ctx)
                        rebuildHomeTiles(preferSelectId = folder.id)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            },
            getString(R.string.fold3ds_folder_attach_badge) to {
                showBadgeManagerDialog(attachToFolderId = folder.id)
            },
            getString(R.string.fold3ds_move_icon_option) to {
                startMoveMode(folder.id)
            },
            getString(R.string.fold3ds_folder_delete) to {
                Fold3DSDesktopState.deleteFolder(ctx, folder.id)
                Fold3DSSoundEffects.playBackCancel(ctx)
                rebuildHomeTiles()
            }
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle("📁 ${folder.name}")
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showPlacedBadgeOptionsDialog(item: Fold3DSHomeItem.BadgeTile) {
        val ctx = requireContext()
        val options = arrayOf(
            getString(R.string.fold3ds_move_icon_option),
            getString(R.string.fold3ds_badge_remove_from_home),
            getString(R.string.fold3ds_badges_manage_btn)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle("${item.badge.symbol} ${badgeDisplayName(item.badge)}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startMoveMode(item.stableId)
                    1 -> {
                        Fold3DSDesktopState.removePlacedBadge(ctx, item.stableId)
                        Fold3DSSoundEffects.playBackCancel(ctx)
                        rebuildHomeTiles()
                    }
                    2 -> showBadgeManagerDialog()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showGameOptionsDialog(tile: Fold3DSHomeItem.GameTile) {
        val game = tile.game
        val ctx = requireContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        val isInserted = prefs.getString("insertedCartridge", "") == game.path
        val key = pinKeyFor(game)
        val isPinned = Fold3DSPreferences.isGamePinned(ctx, key)
        val options = mutableListOf<Pair<String, () -> Unit>>()

        options.add(getString(R.string.fold3ds_action_launch) to {
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            launchGame(game)
        })

        // Move / Folder organization
        if (openFolderId != null || currentHomeFilter == Fold3DSPreferences.FILTER_ALL) {
            options.add(getString(R.string.fold3ds_move_icon_option) to {
                startMoveMode(tile.stableId)
            })
        }

        val curFolderId = openFolderId
        if (curFolderId != null) {
            options.add(getString(R.string.fold3ds_remove_from_folder) to {
                Fold3DSDesktopState.removeItemFromFolder(ctx, tile.stableId, curFolderId)
                Fold3DSSoundEffects.playFolderToggle(ctx, opening = false)
                rebuildHomeTiles()
            })
        } else if (Fold3DSDesktopState.folders.isNotEmpty()) {
            options.add(getString(R.string.fold3ds_put_into_folder) to {
                val folders = Fold3DSDesktopState.folders
                val names = folders.map { "📁 ${it.name} (${it.itemIds.size})" }.toTypedArray()
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.fold3ds_put_into_folder)
                    .setItems(names) { _, idx ->
                        val target = folders[idx]
                        if (Fold3DSDesktopState.moveItemIntoFolder(ctx, tile.stableId, target.id)) {
                            Fold3DSSoundEffects.playFolderToggle(ctx, opening = true)
                            rebuildHomeTiles()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            })
        }

        val pinLabel = if (isPinned) {
            getString(R.string.fold3ds_unpin_game)
        } else {
            getString(R.string.fold3ds_pin_game)
        }
        options.add(pinLabel to {
            val nowPinned = Fold3DSPreferences.toggleGamePinned(ctx, key)
            Fold3DSSoundEffects.playPinToggle(ctx)
            rebuildHomeTiles()
            Toast.makeText(
                ctx,
                if (nowPinned) R.string.fold3ds_pinned_toast else R.string.fold3ds_unpinned_toast,
                Toast.LENGTH_SHORT
            ).show()
        })

        if (game.titleId != 0L) {
            val currentPerGame = Fold3DSHomeMenuHelper.getPerGameResolutionScale(game.titleId)
            val globalScale = Fold3DSPreferences.getHomeMenuResolutionScale(ctx)
            val resLabel = if (currentPerGame > 0) {
                getString(R.string.fold3ds_game_res_option_custom, currentPerGame)
            } else {
                getString(R.string.fold3ds_game_res_option_global, globalScale)
            }
            options.add(resLabel to { showPerGameResolutionPicker(game) })

            options.add(
                getString(R.string.application_settings) to {
                    val gameId = String.format("%016X", game.titleId)
                    SettingsActivity.launch(ctx, SettingsFile.FILE_NAME_CONFIG, gameId, game.title)
                }
            )
            options.add(
                getString(R.string.cheats) to {
                    val action = CheatsFragmentDirections.actionGlobalCheatsFragment(game.titleId)
                    findNavController().navigate(action)
                }
            )
            options.add(
                getString(R.string.mods) to {
                    val action = ModsFragmentDirections.actionGlobalModsFragment(game.titleId, game.title)
                    findNavController().navigate(action)
                }
            )
        }

        if (!tile.isGiftWrapped) {
            options.add(getString(R.string.fold3ds_rewrap_gift_option) to {
                Fold3DSDesktopState.rewrapAsGift(ctx, tile.stableId)
                Fold3DSSoundEffects.playPinToggle(ctx)
                rebuildHomeTiles(preferSelectId = tile.stableId)
            })
        }

        if (game.isInsertable) {
            val label = if (isInserted) {
                getString(R.string.fold3ds_eject_cartridge)
            } else {
                getString(R.string.fold3ds_insert_cartridge)
            }
            options.add(
                label to {
                    prefs.edit { putString("insertedCartridge", if (isInserted) "" else game.path) }
                    Toast.makeText(ctx, label, Toast.LENGTH_SHORT).show()
                }
            )
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(game.title)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showPerGameResolutionPicker(game: Game) {
        val ctx = requireContext()
        val globalScale = Fold3DSPreferences.getHomeMenuResolutionScale(ctx)
        val current = Fold3DSHomeMenuHelper.getPerGameResolutionScale(game.titleId)
        val labels = arrayOf(
            getString(R.string.fold3ds_game_res_follow_global, globalScale),
            "1× (400×240)",
            "2× (800×480)",
            "3× (1200×720)",
            "4× (1600×960)",
            "5× (2000×1200)",
            "6× (2400×1440)"
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(game.title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Fold3DSHomeMenuHelper.setPerGameResolutionScale(game.titleId, which)
                Fold3DSSoundEffects.playCursorMove(ctx)
                updateTopBannerForSelectedItem()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showGameSearchDialog() {
        val ctx = requireContext()
        val searchable = currentGames.filter { !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId) }
        if (searchable.isEmpty()) {
            Toast.makeText(ctx, R.string.fold3ds_picker_empty, Toast.LENGTH_SHORT).show()
            return
        }

        val dp = resources.displayMetrics.density
        val pad = (16f * dp).roundToInt()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10f * dp).roundToInt(), pad, 0)
        }
        val input = EditText(ctx).apply {
            hint = getString(R.string.fold3ds_search_hint)
            isSingleLine = true
        }
        val listView = ListView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (260f * dp).roundToInt()
            )
        }
        container.addView(input)
        container.addView(listView)

        var filtered: List<Game> = searchable
        val listAdapter = ArrayAdapter(
            ctx,
            android.R.layout.simple_list_item_1,
            filtered.map { it.title }.toMutableList()
        )
        listView.adapter = listAdapter

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.getDefault()) ?: ""
                filtered = if (q.isEmpty()) {
                    searchable
                } else {
                    searchable.filter {
                        it.title.lowercase(Locale.getDefault()).contains(q) ||
                            it.company.lowercase(Locale.getDefault()).contains(q)
                    }
                }
                listAdapter.clear()
                listAdapter.addAll(filtered.map { it.title })
                listAdapter.notifyDataSetChanged()
            }
        })

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_search_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = filtered.getOrNull(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            val targetStableId = "game:${picked.path}:${picked.titleId}"
            // If game is inside a folder, open that folder automatically!
            val containingFolder = Fold3DSDesktopState.folders.firstOrNull {
                it.itemIds.contains(targetStableId)
            }
            if (containingFolder != null) {
                openFolder(containingFolder)
            } else if (openFolderId != null) {
                closeActiveFolder()
            }
            for (i in 0 until adapter.itemCount) {
                if (adapter.getItemAt(i)?.stableId == targetStableId) {
                    adapter.setSelectedIndex(i)
                    binding.homeGridRecycler.smoothScrollToPosition(i)
                    updateTopBannerForSelectedItem()
                    Fold3DSSoundEffects.playCursorMove(ctx)
                    break
                }
            }
        }
        dialog.show()
    }

    private fun showConsoleQuickMenu() {
        val ctx = requireContext()
        val sortMode = Fold3DSPreferences.getHomeSortMode(ctx)
        val sortToggleLabel = if (sortMode == Fold3DSPreferences.SORT_RECENT) {
            getString(R.string.fold3ds_sort_switch_title)
        } else {
            getString(R.string.fold3ds_sort_switch_recent)
        }

        val options = mutableListOf<Pair<String, () -> Unit>>()
        val bestHome = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(ctx)
        if (bestHome != null) {
            options.add(
                getString(R.string.fold3ds_launch_real_home_option, bestHome.displayLabel) to {
                    launchReal3DSHomeMenu(bestHome)
                }
            )
        }
        options.add(getString(R.string.fold3ds_applet_azahar_settings) to { openOriginalAzaharSettings() })
        options.add(getString(R.string.fold3ds_app_system_settings_3ds) to { openOriginal3DSSystemSettings() })
        options.add(getString(R.string.fold3ds_home_settings_title) to { showHomeMenuSettingsSheet() })
        options.add(getString(R.string.fold3ds_create_folder_btn) to { showCreateFolderDialog() })
        options.add(getString(R.string.fold3ds_search_title) to { showGameSearchDialog() })
        options.add(
            sortToggleLabel to {
                val next = if (sortMode == Fold3DSPreferences.SORT_RECENT) {
                    Fold3DSPreferences.SORT_TITLE
                } else {
                    Fold3DSPreferences.SORT_RECENT
                }
                Fold3DSPreferences.setHomeSortMode(ctx, next)
                Fold3DSSoundEffects.playCursorMove(ctx)
                rebuildHomeTiles()
            }
        )
        options.add(getString(R.string.fold3ds_applet_shell_settings) to { openFold3DSSettings() })
        options.add(
            getString(R.string.fold3ds_applet_game_folders) to {
                GameFoldersDialogFragment().show(childFragmentManager, GameFoldersDialogFragment.TAG)
            }
        )
        options.add(
            getString(R.string.fold3ds_applet_install_cia) to {
                (activity as? MainActivity)?.ciaFileInstaller?.launch(true)
            }
        )
        options.add(getString(R.string.fold3ds_applet_download_sys) to { openSystemFilesApplet() })
        if (GpuDriverHelper.supportsCustomDriverLoading()) {
            options.add(
                getString(R.string.fold3ds_applet_gpu_driver) to {
                    findNavController().navigate(R.id.action_fold3dsHomeFragment_to_driverManagerFragment)
                }
            )
        }
        if (DirectoryInitialization.areCitraDirectoriesReady() &&
            NativeLibrary.areKeysAvailable() &&
            Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(ctx) == null
        ) {
            options.add(
                getString(R.string.fold3ds_overlay_chn_quick_banner) to {
                    DownloadSystemFilesDialogFragment
                        .newInstance(Fold3DSHomeMenuHelper.getChineseSystemTitleIds())
                        .show(childFragmentManager, DownloadSystemFilesDialogFragment.TAG)
                }
            )
        }
        options.add(
            getString(R.string.fold3ds_applet_classic_list) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
            }
        )

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.app_name)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ==================== TOP 5 MULTITASKING APPLETS, CAMERA, SOUND & 5-PANEL SYSTEM SETTINGS ====================

    private fun openGameNotesApplet() {
        Fold3DSLiveGameSnapshot.clear()
        openDualScene(DualScene.GAME_NOTES)
    }

    private fun openFriendsApplet() {
        openDualScene(DualScene.FRIENDS)
    }

    private fun openNotificationsApplet() {
        openDualScene(DualScene.NOTIFICATIONS)
    }

    private fun openBrowserApplet(initialUrl: String? = null) {
        openDualScene(DualScene.BROWSER, browserUrl = initialUrl)
    }

    private fun openActivityLogApplet() {
        openDualScene(DualScene.ACTIVITY_LOG)
    }

    private fun triggerQuickCameraFromLR() {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        Fold3DSSoundEffects.playShutter(ctx)
        binding.fold3dsHomeShell.haptics.playUiConfirm()
        binding.viewShutterFlash.visibility = View.VISIBLE
        binding.viewShutterFlash.alpha = 0.65f
        binding.viewShutterFlash.animate()
            .alpha(0f)
            .setDuration(180L)
            .withEndAction {
                if (_binding != null) binding.viewShutterFlash.visibility = View.GONE
            }
            .start()
        val officialCam = Fold3DSNativeAppsCatalog.resolveInstalledOfficialGame(
            ctx,
            currentGames,
            Fold3DSHomeItem.AppletKind.CAMERA_3DS
        )
        if (officialCam != null) {
            launchOfficialSystemTitle(officialCam)
        } else {
            openCameraApplet()
        }
    }

    private fun openCameraApplet() {
        openDualScene(DualScene.CAMERA)
    }

    private fun openSoundApplet() {
        openDualScene(DualScene.SOUND)
    }

    private fun openSystemSettingsHub() {
        openDualScene(DualScene.SYSTEM_SETTINGS)
    }

    private fun refreshUnreadNotificationDot() {
        val b = _binding ?: return
        val ctx = context ?: return
        val unread = Fold3DSNotificationsStore.getUnreadCount(ctx)
        if (unread > 0) {
            b.viewNoticeUnreadDot.visibility = View.VISIBLE
            if (noticeDotAnimator == null) {
                noticeDotAnimator = ObjectAnimator.ofFloat(
                    b.viewNoticeUnreadDot,
                    View.ALPHA,
                    1.0f,
                    0.32f
                ).apply {
                    duration = 900L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    start()
                }
            }
        } else {
            noticeDotAnimator?.cancel()
            noticeDotAnimator = null
            b.viewNoticeUnreadDot.alpha = 1f
            b.viewNoticeUnreadDot.visibility = View.GONE
        }
    }

    private fun openFold3DSSettings() {
        if (parentFragmentManager.findFragmentByTag(Fold3DSSettingsDialogFragment.TAG) != null) return
        val dialog = Fold3DSSettingsDialogFragment().apply {
            onSettingsChanged = {
                if (isAdded && _binding != null) {
                    binding.fold3dsHomeShell.reloadPreferences()
                    applySkinToScreens()
                    updateTopBannerForSelectedItem()
                    syncBgmToCurrentState()
                    if (activeDualScene == DualScene.HOME && Fold3DSPreferences.isMicSpinEnabled(requireContext())) {
                        micBlowDetector?.start()
                    } else {
                        micBlowDetector?.stop()
                    }
                    if (!Fold3DSPreferences.isFrontendEnabled(requireContext())) {
                        dismiss()
                        findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
                    }
                }
            }
        }
        dialog.show(parentFragmentManager, Fold3DSSettingsDialogFragment.TAG)
    }

    // ==================== VISUAL POLISH, STATUS BAR & HELPERS ====================

    private fun applySkinToScreens() {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        val skin = Fold3DSPreferences.getSkin(ctx)
        val homeTheme = Fold3DSPreferences.getHomeTheme(ctx)
        val isDark = homeTheme.resolveDark(skin)

        binding.topBackdropView.skin = skin
        binding.topBackdropView.homeTheme = homeTheme
        if (homeTheme == Fold3DSHomeTheme.CUSTOM_WALLPAPER) {
            binding.topBackdropView.reloadCustomWallpaper()
        }
        binding.bottomBackdropView.homeTheme = homeTheme
        binding.bottomBackdropView.isDarkTheme = isDark
        binding.viewTopBattery.isDarkTheme = isDark
        binding.view3dBannerStage.isDarkTheme = isDark
        binding.view3dBannerStage.invalidate()

        if (isDark) {
            binding.topStatusBar.setBackgroundColor(Color.parseColor("#5508121E"))
            binding.viewTopStatusDivider.setBackgroundColor(Color.parseColor("#38FFFFFF"))
            binding.textTopStepsCoins.setTextColor(Color.parseColor("#FCD34D"))
            binding.textTopDate.setTextColor(Color.parseColor("#C2D8EC"))
            binding.textTopClock.setTextColor(Color.parseColor("#EEF6FF"))
            binding.textFloatingTitlePill.setBackgroundResource(R.drawable.bg_3ds_floating_title_dark)
            binding.textFloatingTitlePill.setTextColor(Color.parseColor("#E6F2FF"))
            binding.btn3dsHomeSettings.setBackgroundResource(R.drawable.bg_3ds_top_tab_dark)
            binding.btn3dsZoomOut.setBackgroundResource(R.drawable.bg_3ds_top_tab_dark)
            binding.btn3dsZoomOut.setTextColor(Color.parseColor("#E2E8F0"))
            binding.btn3dsZoomIn.setBackgroundResource(R.drawable.bg_3ds_top_tab_dark)
            binding.btn3dsZoomIn.setTextColor(Color.parseColor("#E2E8F0"))
            binding.buttonTileOptions.setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary_dark)
            binding.buttonTileOptions.setTextColor(Color.parseColor("#E2E8F0"))
            binding.btnBottomReal3ds.setBackgroundResource(R.drawable.bg_3ds_top_tab_dark)
            binding.btnBottomReal3ds.setTextColor(Color.parseColor("#38BDF8"))
            binding.btnBottomAzaharSettings.setBackgroundResource(R.drawable.bg_3ds_top_tab_dark)
            binding.btnBottomAzaharSettings.setTextColor(Color.parseColor("#E2E8F0"))
            binding.textHomePageDots.setTextColor(Color.parseColor("#94A3B8"))
        } else {
            binding.topStatusBar.setBackgroundColor(Color.parseColor("#38FFFFFF"))
            binding.viewTopStatusDivider.setBackgroundColor(Color.parseColor("#280B1B2E"))
            binding.textTopStepsCoins.setTextColor(Color.parseColor("#B45309"))
            binding.textTopDate.setTextColor(Color.parseColor("#2C4A66"))
            binding.textTopClock.setTextColor(Color.parseColor("#17324D"))
            binding.textFloatingTitlePill.setBackgroundResource(R.drawable.bg_3ds_floating_title)
            binding.textFloatingTitlePill.setTextColor(Color.parseColor("#18324C"))
            binding.btn3dsHomeSettings.setBackgroundResource(R.drawable.bg_3ds_top_tab_silver)
            binding.btn3dsZoomOut.setBackgroundResource(R.drawable.bg_3ds_top_tab_silver)
            binding.btn3dsZoomOut.setTextColor(Color.parseColor("#25405A"))
            binding.btn3dsZoomIn.setBackgroundResource(R.drawable.bg_3ds_top_tab_silver)
            binding.btn3dsZoomIn.setTextColor(Color.parseColor("#25405A"))
            binding.buttonTileOptions.setBackgroundResource(R.drawable.bg_3ds_bottom_bar_btn_secondary)
            binding.buttonTileOptions.setTextColor(Color.parseColor("#1F4060"))
            binding.btnBottomReal3ds.setBackgroundResource(R.drawable.bg_fold3ds_pill)
            binding.btnBottomReal3ds.setTextColor(Color.parseColor("#0284C7"))
            binding.btnBottomAzaharSettings.setBackgroundResource(R.drawable.bg_fold3ds_pill)
            binding.btnBottomAzaharSettings.setTextColor(Color.parseColor("#475569"))
            binding.textHomePageDots.setTextColor(Color.parseColor("#64748B"))
        }
        updateCategoryTabsUi()
    }

    private fun updateStepsCoinsPill(animated: Boolean) {
        if (_binding == null || !isAdded) return
        val iconRes = if (showCoinsInPill) R.drawable.ic_3ds_play_coin else R.drawable.ic_3ds_steps
        val nextText = if (showCoinsInPill) {
            playCoins.toString()
        } else {
            numberFormatter.format(todaySteps)
        }
        val applyNow = {
            if (_binding != null) {
                binding.textTopStepsCoins.setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0)
                binding.textTopStepsCoins.text = nextText
            }
        }
        if (!animated) {
            applyNow()
            return
        }
        binding.textTopStepsCoins.animate()
            .alpha(0f)
            .setDuration(140L)
            .withEndAction {
                if (_binding != null) {
                    applyNow()
                    binding.textTopStepsCoins.animate().alpha(1f).setDuration(160L).start()
                }
            }
            .start()
    }

    private fun updateTopStatusBar() {
        if (_binding == null || !isAdded) return
        val now = Date()
        binding.textTopClock.text = clockFormatter.format(now)
        binding.textTopDate.text = dateFormatter.format(now)

        updateStepsCoinsPill(animated = false)

        val (pct, charging) = readBatteryState()
        if (pct >= 0) {
            binding.viewTopBattery.visibility = View.VISIBLE
            binding.viewTopBattery.batteryPercent = pct
            binding.viewTopBattery.isCharging = charging
        } else {
            binding.viewTopBattery.visibility = View.GONE
        }
    }

    private fun readBatteryState(): Pair<Int, Boolean> = try {
        val intent = requireContext().registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        pct to charging
    } catch (_: Throwable) {
        -1 to false
    }

    private fun wrapDialogPadding(view: View): FrameLayout {
        val dp = resources.displayMetrics.density
        val pad = (20f * dp).roundToInt()
        return FrameLayout(requireContext()).apply {
            setPadding(pad, (10f * dp).roundToInt(), pad, 0)
            addView(view)
        }
    }

    private fun badgeDisplayName(badge: Fold3DSBadge): String =
        if (Locale.getDefault().language == "zh") badge.nameZh else badge.nameEn

    private fun themeDisplayName(theme: Fold3DSHomeTheme): String = when (theme) {
        Fold3DSHomeTheme.AUTO -> getString(R.string.fold3ds_theme_auto)
        Fold3DSHomeTheme.BASIC_WHITE -> getString(R.string.fold3ds_theme_basic_white)
        Fold3DSHomeTheme.BASIC_BLACK -> getString(R.string.fold3ds_theme_basic_black)
        Fold3DSHomeTheme.BASIC_RED -> getString(R.string.fold3ds_theme_basic_red)
        Fold3DSHomeTheme.BASIC_BLUE -> getString(R.string.fold3ds_theme_basic_blue)
        Fold3DSHomeTheme.BASIC_YELLOW -> getString(R.string.fold3ds_theme_basic_yellow)
        Fold3DSHomeTheme.BASIC_PINK -> getString(R.string.fold3ds_theme_basic_pink)
        Fold3DSHomeTheme.MINT_LEAF -> getString(R.string.fold3ds_theme_mint_leaf)
        Fold3DSHomeTheme.CUSTOM_WALLPAPER -> getString(R.string.fold3ds_theme_custom_wallpaper)
    }
}
