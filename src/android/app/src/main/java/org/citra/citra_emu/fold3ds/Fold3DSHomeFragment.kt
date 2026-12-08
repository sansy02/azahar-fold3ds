// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.Toast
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
import org.citra.citra_emu.viewmodel.DriverViewModel
import org.citra.citra_emu.viewmodel.GamesViewModel
import org.citra.citra_emu.viewmodel.HomeViewModel
import org.citra.citra_emu.viewmodel.SystemFilesViewModel

/**
 * The ONE unified, crash-proof Nintendo 3DS OS frontend for Samsung Galaxy Z Fold7 & foldables.
 *
 * Designed to look and feel like a native Chinese Nintendo 3DS HOME Menu with all Azahar RF,
 * NUS official system files, GPU driver, CIA installer, and hardware shell features cleanly
 * integrated inside a single dual-screen system — zero auto-boot crash loops, zero redundant menus.
 */
class Fold3DSHomeFragment : Fragment() {
    private var _binding: FragmentFold3dsHomeBinding? = null
    private val binding get() = _binding!!

    private val homeViewModel: HomeViewModel by activityViewModels()
    private val gamesViewModel: GamesViewModel by activityViewModels()
    private val driverViewModel: DriverViewModel by activityViewModels()
    private val systemFilesViewModel: SystemFilesViewModel by activityViewModels()

    private lateinit var adapter: Fold3DSHomeAdapter
    private lateinit var gridLayoutManager: GridLayoutManager

    private var currentGames: List<Game> = emptyList()
    private var currentGridRows: Int = 3
    private var lastLaunchElapsedMs: Long = 0L
    private var lastStickMoveMs: Long = 0L
    private var cachedDriverName: String = ""

    private var bannerAnimator: ObjectAnimator? = null
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormatter = SimpleDateFormat("MM/dd EEE", Locale.getDefault())
    private val clockUpdater = object : Runnable {
        override fun run() {
            updateTopStatusBar()
            clockHandler.postDelayed(this, 15_000L)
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

        currentGridRows = Fold3DSPreferences.getGridRows(ctx)

        setupRecyclerGrid()
        setupBottomScreenControls()
        setupShellOverlay()
        startBannerFloatAnimation()
        applySkinToScreens()
        updateTopStatusBar()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    gamesViewModel.games.collect { games ->
                        currentGames = games
                        rebuildHomeTiles()
                        updateTopStatusBar()
                    }
                }
                launch {
                    driverViewModel.selectedDriverMetadata.collect { driverName ->
                        cachedDriverName = driverName
                        updateDriverAndResolutionBadge()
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
                                feature?.bounds,
                                feature?.orientation == FoldingFeature.Orientation.HORIZONTAL
                            )
                        }
                }
                launch {
                    systemFilesViewModel.shouldRefresh.collect { refreshed ->
                        if (refreshed && isAdded) {
                            systemFilesViewModel.setShouldRefresh(false)
                            rebuildHomeTiles()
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
        if (!Fold3DSPreferences.isFrontendEnabled(ctx)) {
            return
        }
        // Safe one-time setup: 4x default internal resolution + Simplified Chinese system defaults
        Fold3DSHomeMenuHelper.ensureFirstLaunch4xAndChineseDefaults(ctx)

        (activity as? MainActivity)?.setFold3DSImmersiveMode(true)
        binding.fold3dsHomeShell.reloadPreferences()
        applySkinToScreens()
        updateDriverAndResolutionBadge()
        rebuildHomeTiles()
        clockHandler.removeCallbacks(clockUpdater)
        clockHandler.post(clockUpdater)
    }

    override fun onPause() {
        clockHandler.removeCallbacks(clockUpdater)
        _binding?.fold3dsHomeShell?.releaseAllInputs()
        super.onPause()
    }

    override fun onStop() {
        (activity as? MainActivity)?.setFold3DSImmersiveMode(false)
        super.onStop()
    }

    override fun onDestroyView() {
        bannerAnimator?.cancel()
        bannerAnimator = null
        clockHandler.removeCallbacks(clockUpdater)
        _binding = null
        super.onDestroyView()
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
                if (!pressed) return
                when (buttonType) {
                    NativeLibrary.ButtonType.DPAD_UP -> moveGridSelection(dRow = -1, dCol = 0)
                    NativeLibrary.ButtonType.DPAD_DOWN -> moveGridSelection(dRow = 1, dCol = 0)
                    NativeLibrary.ButtonType.DPAD_LEFT -> moveGridSelection(dRow = 0, dCol = -1)
                    NativeLibrary.ButtonType.DPAD_RIGHT -> moveGridSelection(dRow = 0, dCol = 1)
                    NativeLibrary.ButtonType.BUTTON_A -> activateSelectedItem()
                    NativeLibrary.ButtonType.BUTTON_Y -> openOptionsForSelectedItem()
                    NativeLibrary.ButtonType.BUTTON_X -> cycleGridZoom()
                    NativeLibrary.ButtonType.TRIGGER_L -> moveGridSelection(dRow = 0, dCol = -3)
                    NativeLibrary.ButtonType.TRIGGER_R -> moveGridSelection(dRow = 0, dCol = 3)
                    NativeLibrary.ButtonType.BUTTON_SELECT -> openFold3DSSettings()
                    NativeLibrary.ButtonType.BUTTON_START -> {
                        SettingsActivity.launch(
                            requireContext(),
                            SettingsFile.FILE_NAME_CONFIG,
                            "",
                            ""
                        )
                    }
                }
            }

            override fun onAnalogStickChanged(stickType: Int, xAxis: Float, yAxis: Float) {
                if (stickType != NativeLibrary.ButtonType.STICK_LEFT) return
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
                showConsoleQuickMenu()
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

        // Scale icon tiles smoothly to fit 1~4 rows cleanly inside the bottom screen
        val dp = g.density
        val reservedBarsPx = ((31f + 22f + 30f + 8f) * dp).roundToInt()
        val availGridH = (botH - reservedBarsPx).coerceAtLeast(96)
        val maxTilePx = if (currentGridRows == 1) (156f * dp).roundToInt() else (116f * dp).roundToInt()
        val computedTileSize = (availGridH / currentGridRows).coerceIn(
            (42f * dp).roundToInt(),
            maxTilePx
        )
        adapter.tileSizePx = computedTileSize

        val bannerIconPx = (g.topScreenRect.height() * 0.30f)
            .roundToInt()
            .coerceIn((50f * dp).roundToInt(), (92f * dp).roundToInt())
        val cardLp = binding.bannerIconCard.layoutParams
        if (cardLp.width != bannerIconPx || cardLp.height != bannerIconPx) {
            cardLp.width = bannerIconPx
            cardLp.height = bannerIconPx
            binding.bannerIconCard.layoutParams = cardLp
        }
    }

    // ==================== GRID & INTERACTIONS ====================

    private fun setupRecyclerGrid() {
        adapter = Fold3DSHomeAdapter(
            onTileClick = { position, item ->
                if (position == adapter.selectedPosition) {
                    binding.fold3dsHomeShell.haptics.playUiConfirm()
                    activateItem(item)
                } else {
                    binding.fold3dsHomeShell.haptics.playUiTick()
                    adapter.setSelectedIndex(position)
                    updateTopBannerForSelectedItem()
                }
            },
            onTileLongClick = { position, item ->
                binding.fold3dsHomeShell.haptics.playButtonDown()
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
    }

    private fun setupBottomScreenControls() {
        binding.btn3dsHomeSettings.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            openFold3DSSettings()
        }
        binding.btn3dsAppletFolders.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
        }
        binding.btn3dsAppletCia.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            launchApplet(Fold3DSHomeItem.AppletKind.INSTALL_CIA)
        }
        binding.btn3dsAppletNus.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            openSystemFilesApplet()
        }
        binding.btn3dsAppletDriver.visibility =
            if (GpuDriverHelper.supportsCustomDriverLoading()) View.VISIBLE else View.GONE
        binding.btn3dsAppletDriver.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            launchApplet(Fold3DSHomeItem.AppletKind.GPU_DRIVER)
        }
        binding.btn3dsAppletRf.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            launchApplet(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS)
        }

        binding.btn3dsZoomOut.setOnClickListener { adjustGridZoom(deltaRows = 1) }
        binding.btn3dsZoomIn.setOnClickListener { adjustGridZoom(deltaRows = -1) }

        binding.buttonTileOptions.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            openOptionsForSelectedItem()
        }
        binding.buttonTileLaunch.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiConfirm()
            activateSelectedItem()
        }
    }

    private fun adjustGridZoom(deltaRows: Int) {
        val next = (currentGridRows + deltaRows).coerceIn(1, 4)
        if (next == currentGridRows) return
        currentGridRows = next
        Fold3DSPreferences.setGridRows(requireContext(), currentGridRows)
        binding.fold3dsHomeShell.haptics.playUiTick()
        gridLayoutManager.spanCount = currentGridRows
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        rebuildHomeTiles()
    }

    private fun cycleGridZoom() {
        val next = when (currentGridRows) {
            1 -> 2
            2 -> 3
            3 -> 4
            else -> 1
        }
        currentGridRows = next
        Fold3DSPreferences.setGridRows(requireContext(), currentGridRows)
        binding.fold3dsHomeShell.haptics.playUiTick()
        gridLayoutManager.spanCount = currentGridRows
        binding.fold3dsHomeShell.geometry?.let { syncScreenContainersToGeometry(it) }
        rebuildHomeTiles()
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
            binding.homeGridRecycler.smoothScrollToPosition(nextIndex)
            updateTopBannerForSelectedItem()
        }
    }

    private fun rebuildHomeTiles() {
        if (_binding == null || !isAdded) return
        val prevId = adapter.getSelectedItem()?.stableId

        val regularGames = currentGames.filter { !it.isSystemTitle }
        // Exclude raw HOME Menu system titles from the grid so there is only ONE unified 3DS OS
        val systemApps = currentGames.filter {
            it.isSystemTitle && !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId)
        }

        // Clean, non-redundant native 3DS console software icons
        val list = buildList {
            // 1. User's 3DS games first (like cartridge + installed titles on a real 3DS!)
            regularGames.forEach { add(Fold3DSHomeItem.GameTile(it)) }
            // 2. Installed official 3DS system software (Mii Maker, Camera, Sound, etc.)
            systemApps.forEach { add(Fold3DSHomeItem.GameTile(it)) }
            // 3. Core built-in 3DS OS software icons (4 clean native icons; all tools also on top bar)
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_FOLDERS))
        }

        // Pad trailing authentic Nintendo 3DS empty dashed slots to complete full columns
        val minCols = if (currentGridRows == 1) 4 else 5
        val minSlots = currentGridRows * minCols
        val padded = list.toMutableList()
        val targetCount = maxOf(
            minSlots,
            ((padded.size + currentGridRows - 1) / currentGridRows) * currentGridRows
        )
        for (idx in padded.size until targetCount) {
            padded.add(Fold3DSHomeItem.EmptySlotTile(idx))
        }

        adapter.submitItems(padded, keepSelectionId = prevId)
        updateTopBannerForSelectedItem()
    }

    private fun updateTopBannerForSelectedItem() {
        if (_binding == null || !isAdded) return
        val item = adapter.getSelectedItem() ?: return
        val ctx = requireContext()

        Fold3DSHomeAdapter.bindTileVisuals(
            context = ctx,
            item = item,
            iconView = binding.imageBannerIcon,
            cardContainer = binding.bannerIconFrame,
            badgeView = null
        )

        val defaultScale = Fold3DSPreferences.getHomeMenuResolutionScale(ctx)

        when (item) {
            is Fold3DSHomeItem.GameTile -> {
                val game = item.game
                val displayTitle = if (game.fileType == "unknown") {
                    getString(R.string.invalid_rom)
                } else {
                    game.title
                }
                binding.textBannerTitle.text = displayTitle
                binding.textFloatingTitlePill.text = displayTitle

                val parts = mutableListOf<String>()
                if (game.company.isNotEmpty()) parts.add(game.company)
                if (game.regions.isNotEmpty()) parts.add(game.regions)
                if (game.fileType.isNotEmpty()) parts.add(game.fileType.uppercase())
                binding.textBannerSubtitle.text =
                    parts.joinToString(" · ").ifEmpty { getString(R.string.fold3ds_game_ready) }

                val perGameScale = Fold3DSHomeMenuHelper.getPerGameResolutionScale(game.titleId)
                val activeScale = if (perGameScale > 0) perGameScale else defaultScale
                binding.textBannerBadge.text = if (game.isSystemTitle) {
                    "${getString(R.string.fold3ds_badge_system_title)} · ${activeScale}×"
                } else {
                    "${getString(R.string.fold3ds_badge_press_a_play)} · ${activeScale}×"
                }
                binding.buttonTileLaunch.text = getString(R.string.fold3ds_action_launch)
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_options)
            }

            is Fold3DSHomeItem.AppletTile -> {
                val title = getString(item.kind.titleRes)
                binding.textBannerTitle.text = title
                binding.textFloatingTitlePill.text = title
                binding.textBannerSubtitle.text = getString(item.kind.subtitleRes)
                binding.textBannerBadge.text = getString(R.string.fold3ds_badge_system_tool)
                binding.buttonTileLaunch.text = getString(R.string.fold3ds_action_open)
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_quick_menu)
            }

            is Fold3DSHomeItem.EmptySlotTile -> {
                val title = getString(R.string.fold3ds_empty_slot_title)
                binding.textBannerTitle.text = title
                binding.textFloatingTitlePill.text = title
                binding.textBannerSubtitle.text = getString(R.string.fold3ds_empty_slot_desc)
                binding.textBannerBadge.text = getString(R.string.fold3ds_badge_empty_slot)
                binding.buttonTileLaunch.text = getString(R.string.fold3ds_applet_game_folders)
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_quick_menu)
            }
        }
    }

    // ==================== TILE ACTIVATION & OPTIONS ====================

    private fun activateSelectedItem() {
        val item = adapter.getSelectedItem() ?: return
        activateItem(item)
    }

    private fun activateItem(item: Fold3DSHomeItem) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunchElapsedMs < 550L) return
        lastLaunchElapsedMs = now

        when (item) {
            is Fold3DSHomeItem.GameTile -> launchGame(item.game)
            is Fold3DSHomeItem.AppletTile -> {
                if (item.kind == Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES) {
                    openSystemFilesApplet()
                } else {
                    launchApplet(item.kind)
                }
            }
            is Fold3DSHomeItem.EmptySlotTile -> launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
        }
    }

    private fun launchGame(game: Game) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        prefs.edit {
            putLong(game.keyLastPlayedTime, System.currentTimeMillis())
        }
        val action = HomeNavigationDirections.actionGlobalEmulationActivity(game)
        findNavController().navigate(action)
    }

    private fun launchRealHomeMenu(menu: Fold3DSHomeMenuHelper.InstalledHomeMenu) {
        Fold3DSHomeMenuHelper.applyHomeMenuLaunchDefaults(requireContext(), menu)
        val homeMenuGame = Fold3DSHomeMenuHelper.createHomeMenuGame(requireContext(), menu)
        val action = HomeNavigationDirections.actionGlobalEmulationActivity(homeMenuGame)
        findNavController().navigate(action)
    }

    private fun openSystemFilesApplet() {
        val installed = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(requireContext())
        if (installed == null) {
            findNavController().navigate(
                R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
            )
            return
        }
        val options = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_applet_download_sys) to {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
                )
            },
            getString(R.string.fold3ds_applet_system_manage) to {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesFragment
                )
            },
            getString(R.string.fold3ds_real_home_title_with_region, installed.displayLabel) to {
                launchRealHomeMenu(installed)
            }
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.fold3ds_applet_download_sys)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun launchApplet(kind: Fold3DSHomeItem.AppletKind) {
        val mainActivity = activity as? MainActivity
        when (kind) {
            Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS -> {
                SettingsActivity.launch(requireContext(), SettingsFile.FILE_NAME_CONFIG, "", "")
            }

            Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
                )
            }

            Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS -> {
                openFold3DSSettings()
            }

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
        }
    }

    private fun openOptionsForSelectedItem() {
        val item = adapter.getSelectedItem() ?: return
        openOptionsForItem(item)
    }

    private fun openOptionsForItem(item: Fold3DSHomeItem) {
        when (item) {
            is Fold3DSHomeItem.GameTile -> showGameOptionsDialog(item.game)
            is Fold3DSHomeItem.AppletTile,
            is Fold3DSHomeItem.EmptySlotTile -> showConsoleQuickMenu()
        }
    }

    private fun showGameOptionsDialog(game: Game) {
        val ctx = requireContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        val isInserted = prefs.getString("insertedCartridge", "") == game.path
        val options = mutableListOf<Pair<String, () -> Unit>>()

        options.add(getString(R.string.fold3ds_action_launch) to { launchGame(game) })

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
                    SettingsActivity.launch(
                        ctx,
                        SettingsFile.FILE_NAME_CONFIG,
                        gameId,
                        game.title
                    )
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
                    val action = ModsFragmentDirections.actionGlobalModsFragment(
                        game.titleId,
                        game.title
                    )
                    findNavController().navigate(action)
                }
            )
        }

        if (game.isInsertable) {
            val label = if (isInserted) {
                getString(R.string.fold3ds_eject_cartridge)
            } else {
                getString(R.string.fold3ds_insert_cartridge)
            }
            options.add(
                label to {
                    prefs.edit {
                        putString("insertedCartridge", if (isInserted) "" else game.path)
                    }
                    Toast.makeText(ctx, label, Toast.LENGTH_SHORT).show()
                }
            )
        }

        options.add(
            getString(R.string.fold3ds_settings_title) to { openFold3DSSettings() }
        )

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
                updateTopBannerForSelectedItem()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showConsoleQuickMenu() {
        val ctx = requireContext()
        val options = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_settings_title) to { openFold3DSSettings() },
            getString(R.string.fold3ds_applet_azahar_settings) to {
                SettingsActivity.launch(ctx, SettingsFile.FILE_NAME_CONFIG, "", "")
            },
            getString(R.string.fold3ds_applet_game_folders) to {
                GameFoldersDialogFragment().show(
                    childFragmentManager,
                    GameFoldersDialogFragment.TAG
                )
            },
            getString(R.string.fold3ds_applet_install_cia) to {
                (activity as? MainActivity)?.ciaFileInstaller?.launch(true)
            },
            getString(R.string.fold3ds_applet_download_sys) to { openSystemFilesApplet() }
        )
        if (GpuDriverHelper.supportsCustomDriverLoading()) {
            options.add(
                getString(R.string.fold3ds_applet_gpu_driver) to {
                    findNavController().navigate(
                        R.id.action_fold3dsHomeFragment_to_driverManagerFragment
                    )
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

    private fun openFold3DSSettings() {
        val dialog = Fold3DSSettingsDialogFragment().apply {
            onSettingsChanged = {
                if (isAdded && _binding != null) {
                    binding.fold3dsHomeShell.reloadPreferences()
                    applySkinToScreens()
                    updateDriverAndResolutionBadge()
                    updateTopBannerForSelectedItem()
                    if (!Fold3DSPreferences.isFrontendEnabled(requireContext())) {
                        dismiss()
                        findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
                    }
                }
            }
        }
        dialog.show(parentFragmentManager, Fold3DSSettingsDialogFragment.TAG)
    }

    // ==================== VISUAL POLISH & STATUS BAR ====================

    private fun applySkinToScreens() {
        if (_binding == null || !isAdded) return
        val skin = Fold3DSPreferences.getSkin(requireContext())
        val isDark = skin == Fold3DSSkin.METALLIC_BLACK

        binding.topBackdropView.skin = skin
        binding.bottomBackdropView.isDarkTheme = isDark
        binding.viewTopBattery.isDarkTheme = isDark

        if (isDark) {
            binding.textTopBrand.setTextColor(Color.parseColor("#6CE0FF"))
            binding.textTopDriverBadge.setTextColor(Color.parseColor("#A5C2DE"))
            binding.textTopGameCount.setTextColor(Color.parseColor("#A5C2DE"))
            binding.textTopDate.setTextColor(Color.parseColor("#B5CBE0"))
            binding.textTopBattery.setTextColor(Color.parseColor("#B5CBE0"))
            binding.textTopClock.setTextColor(Color.parseColor("#E6F2FF"))
            binding.textBannerTitle.setTextColor(Color.parseColor("#F1F7FF"))
            binding.textBannerSubtitle.setTextColor(Color.parseColor("#A4BCD4"))
            binding.textTopHints.setTextColor(Color.parseColor("#8FAAC6"))
            binding.textFloatingTitlePill.setBackgroundResource(R.drawable.bg_3ds_floating_title_dark)
            binding.textFloatingTitlePill.setTextColor(Color.parseColor("#E6F2FF"))
        } else {
            binding.textTopBrand.setTextColor(Color.parseColor("#006A99"))
            binding.textTopDriverBadge.setTextColor(Color.parseColor("#3A5875"))
            binding.textTopGameCount.setTextColor(Color.parseColor("#3A5875"))
            binding.textTopDate.setTextColor(Color.parseColor("#2C4A66"))
            binding.textTopBattery.setTextColor(Color.parseColor("#2C4A66"))
            binding.textTopClock.setTextColor(Color.parseColor("#17324D"))
            binding.textBannerTitle.setTextColor(Color.parseColor("#10253B"))
            binding.textBannerSubtitle.setTextColor(Color.parseColor("#476480"))
            binding.textTopHints.setTextColor(Color.parseColor("#3B5570"))
            binding.textFloatingTitlePill.setBackgroundResource(R.drawable.bg_3ds_floating_title)
            binding.textFloatingTitlePill.setTextColor(Color.parseColor("#18324C"))
        }
    }

    private fun updateDriverAndResolutionBadge() {
        if (_binding == null || !isAdded) return
        val scale = Fold3DSPreferences.getHomeMenuResolutionScale(requireContext())
        val base = if (cachedDriverName.isBlank()) {
            getString(R.string.fold3ds_driver_default_badge)
        } else {
            cachedDriverName
        }
        binding.textTopDriverBadge.text = "$base · ${scale}×"
    }

    private fun updateTopStatusBar() {
        if (_binding == null || !isAdded) return
        val now = Date()
        binding.textTopClock.text = clockFormatter.format(now)
        binding.textTopDate.text = dateFormatter.format(now)

        val count = currentGames.count { !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId) }
        binding.textTopGameCount.text = getString(R.string.fold3ds_top_software_count, count)

        val (pct, charging) = readBatteryState()
        if (pct >= 0) {
            binding.viewTopBattery.visibility = View.VISIBLE
            binding.viewTopBattery.batteryPercent = pct
            binding.viewTopBattery.isCharging = charging
            binding.textTopBattery.text = "$pct%"
        } else {
            binding.viewTopBattery.visibility = View.GONE
            binding.textTopBattery.text = ""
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

    private fun startBannerFloatAnimation() {
        bannerAnimator?.cancel()
        val pvhY = PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, -4f, 4f)
        val pvhRot = PropertyValuesHolder.ofFloat(View.ROTATION_Y, -9f, 9f)
        bannerAnimator = ObjectAnimator.ofPropertyValuesHolder(
            binding.bannerIconCard,
            pvhY,
            pvhRot
        ).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }
}
