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
 * Integrated dual-screen Nintendo 3DS OS frontend for Samsung Galaxy Z Fold7 & foldables.
 *
 * Renders a glossy 3DS Top Screen (status bar + animated 3D banner showcase) and Bottom Screen
 * (zoomable horizontal 3DS icon grid of games, real 3DS system apps, real 3DS HOME Menu, and
 * Azahar RF tools/settings) inside the exact same [Fold3DSShellView] used during gameplay.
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
    private var currentFilter: Int = Fold3DSPreferences.FILTER_ALL
    private var currentGridRows: Int = 3
    private var lastLaunchElapsedMs: Long = 0L
    private var lastStickMoveMs: Long = 0L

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

        // If user explicitly turned off the 3DS OS frontend, redirect cleanly to Classic List
        if (!Fold3DSPreferences.isFrontendEnabled(ctx)) {
            findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
            return
        }

        currentFilter = Fold3DSPreferences.getHomeFilter(ctx)
        currentGridRows = Fold3DSPreferences.getGridRows(ctx)

        setupRecyclerGrid()
        setupBottomScreenControls()
        setupShellOverlay()
        startBannerFloatAnimation()
        applySkinToScreens()
        updateTopStatusBar()

        // Observe game library updates & GPU driver metadata
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    gamesViewModel.games.collect { games ->
                        currentGames = games
                        rebuildHomeTiles()
                    }
                }
                launch {
                    driverViewModel.selectedDriverMetadata.collect { driverName ->
                        if (_binding != null) {
                            binding.textTopDriverBadge.text = if (driverName.isBlank()) {
                                getString(R.string.fold3ds_driver_default_badge)
                            } else {
                                driverName
                            }
                        }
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
                            val best =
                                Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(requireContext())
                            if (best != null) {
                                Fold3DSPreferences.autoBootConsumedThisSession = true
                                launchRealHomeMenu(best)
                            }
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
        (activity as? MainActivity)?.setFold3DSImmersiveMode(true)
        binding.fold3dsHomeShell.reloadPreferences()
        applySkinToScreens()
        rebuildHomeTiles()
        clockHandler.removeCallbacks(clockUpdater)
        clockHandler.post(clockUpdater)

        maybeAutoBootRealHomeMenu()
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
                    NativeLibrary.ButtonType.TRIGGER_L -> stepFilter(-1)
                    NativeLibrary.ButtonType.TRIGGER_R -> stepFilter(1)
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

            override fun onDockMenuPressed() {
                showConsoleQuickMenu()
            }

            override fun onDockGamesPressed() {
                setFilter(Fold3DSPreferences.FILTER_GAMES)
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

        // Scale icon tiles smoothly to fit the exact height of the bottom screen grid!
        val dp = g.density
        val reservedBarsPx = ((32f + 30f + 8f) * dp).roundToInt()
        val availGridH = (botH - reservedBarsPx).coerceAtLeast(100)
        val computedTileSize = (availGridH / currentGridRows).coerceIn(
            (44f * dp).roundToInt(),
            (116f * dp).roundToInt()
        )
        adapter.tileSizePx = computedTileSize

        // Scale top banner showcase slightly for smaller cover screens vs unfolded Z Fold7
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
        // Authentic 3DS top-left HOME Settings button + 5 glossy top-bar applets + (-/+) zoom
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
            launchApplet(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES)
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

    private fun setFilter(filter: Int) {
        if (currentFilter == filter) return
        currentFilter = filter
        Fold3DSPreferences.setHomeFilter(requireContext(), filter)
        binding.fold3dsHomeShell.haptics.playUiTick()
        rebuildHomeTiles()
    }

    private fun stepFilter(delta: Int) {
        val next = (currentFilter + delta + 3) % 3
        setFilter(next)
    }

    private fun adjustGridZoom(deltaRows: Int) {
        val next = (currentGridRows + deltaRows).coerceIn(2, 4)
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
            2 -> 3
            3 -> 4
            else -> 2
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

        val bestHome = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(requireContext())
        val realHomePath = bestHome?.path
        val realHomeRegion = bestHome?.displayLabel
        val regularGames = currentGames.filter { !it.isSystemTitle }
        val systemTitles = currentGames.filter { it.isSystemTitle }

        val systemApplets = mutableListOf<Fold3DSHomeItem>().apply {
            add(Fold3DSHomeItem.RealHomeMenuTile(realHomePath, realHomeRegion))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS))
            if (GpuDriverHelper.supportsCustomDriverLoading()) {
                add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GPU_DRIVER))
            }
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_FOLDERS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.INSTALL_CIA))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.SYSTEM_FILES_MANAGE))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.CLASSIC_LIST))
        }

        val list = when (currentFilter) {
            Fold3DSPreferences.FILTER_GAMES -> {
                if (regularGames.isNotEmpty()) {
                    regularGames.map { Fold3DSHomeItem.GameTile(it) }
                } else {
                    listOf(
                        Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_FOLDERS),
                        Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.INSTALL_CIA)
                    )
                }
            }

            Fold3DSPreferences.FILTER_SYSTEM -> {
                buildList {
                    addAll(systemApplets)
                    systemTitles.forEach { add(Fold3DSHomeItem.GameTile(it)) }
                }
            }

            else -> {
                buildList {
                    // Put Real Chinese 3DS HOME Menu right at slot #0 so launching / downloading is 1 tap!
                    add(Fold3DSHomeItem.RealHomeMenuTile(realHomePath, realHomeRegion))
                    regularGames.forEach { add(Fold3DSHomeItem.GameTile(it)) }
                    systemTitles.forEach { add(Fold3DSHomeItem.GameTile(it)) }
                    // Follow with integrated Azahar RF & Fold3DS system applets
                    addAll(systemApplets.drop(1))
                }
            }
        }

        // Pad trailing empty 3DS placeholder squares to fill complete columns (authentic 3DS look)
        val minSlots = currentGridRows * 5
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

        when (item) {
            is Fold3DSHomeItem.GameTile -> {
                val game = item.game
                binding.textBannerTitle.text = if (game.fileType == "unknown") {
                    getString(R.string.invalid_rom)
                } else {
                    game.title
                }
                val parts = mutableListOf<String>()
                if (game.company.isNotEmpty()) parts.add(game.company)
                if (game.regions.isNotEmpty()) parts.add(game.regions)
                if (game.fileType.isNotEmpty()) parts.add(game.fileType.uppercase())
                binding.textBannerSubtitle.text =
                    parts.joinToString(" · ").ifEmpty { getString(R.string.fold3ds_game_ready) }
                binding.textBannerBadge.text = if (game.isSystemTitle) {
                    getString(R.string.fold3ds_badge_system_title)
                } else {
                    getString(R.string.fold3ds_badge_press_a_play)
                }
                binding.buttonTileLaunch.text = getString(R.string.fold3ds_action_launch)
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_options)
            }

            is Fold3DSHomeItem.RealHomeMenuTile -> {
                binding.textBannerTitle.text = getString(R.string.fold3ds_real_home_title)
                binding.textBannerSubtitle.text = if (item.homeMenuPath != null) {
                    getString(
                        R.string.fold3ds_real_home_ready_desc,
                        item.regionLabel ?: "3DS"
                    )
                } else {
                    getString(R.string.fold3ds_real_home_missing_desc)
                }
                binding.textBannerBadge.text = if (item.homeMenuPath != null) {
                    getString(R.string.fold3ds_badge_real_home_ready)
                } else {
                    getString(R.string.fold3ds_badge_download_needed)
                }
                binding.buttonTileLaunch.text = if (item.homeMenuPath != null) {
                    getString(R.string.fold3ds_action_boot_home)
                } else {
                    getString(R.string.fold3ds_action_download)
                }
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_manage)
            }

            is Fold3DSHomeItem.AppletTile -> {
                binding.textBannerTitle.text = getString(item.kind.titleRes)
                binding.textBannerSubtitle.text = getString(item.kind.subtitleRes)
                binding.textBannerBadge.text = getString(R.string.fold3ds_badge_system_tool)
                binding.buttonTileLaunch.text = getString(R.string.fold3ds_action_open)
                binding.buttonTileOptions.text = getString(R.string.fold3ds_action_quick_menu)
            }

            is Fold3DSHomeItem.EmptySlotTile -> {
                binding.textBannerTitle.text = getString(R.string.fold3ds_empty_slot_title)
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

            is Fold3DSHomeItem.RealHomeMenuTile -> {
                val best = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(requireContext())
                if (best != null) {
                    launchRealHomeMenu(best)
                } else if (NativeLibrary.areKeysAvailable()) {
                    // One-tap official Simplified Chinese (CHN) 3DS system download!
                    DownloadSystemFilesDialogFragment
                        .newInstance(Fold3DSHomeMenuHelper.getChineseSystemTitleIds())
                        .show(childFragmentManager, DownloadSystemFilesDialogFragment.TAG)
                } else {
                    findNavController().navigate(
                        R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
                    )
                }
            }

            is Fold3DSHomeItem.AppletTile -> launchApplet(item.kind)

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
            is Fold3DSHomeItem.RealHomeMenuTile -> {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesFragment
                )
            }
            is Fold3DSHomeItem.AppletTile,
            is Fold3DSHomeItem.EmptySlotTile -> showConsoleQuickMenu()
        }
    }

    private fun showGameOptionsDialog(game: Game) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)
        val isInserted = prefs.getString("insertedCartridge", "") == game.path
        val options = mutableListOf<Pair<String, () -> Unit>>()

        options.add(getString(R.string.fold3ds_action_launch) to { launchGame(game) })

        if (game.titleId != 0L) {
            options.add(
                getString(R.string.application_settings) to {
                    val gameId = String.format("%016X", game.titleId)
                    SettingsActivity.launch(
                        requireContext(),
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
                    Toast.makeText(requireContext(), label, Toast.LENGTH_SHORT).show()
                }
            )
        }

        options.add(
            getString(R.string.fold3ds_settings_title) to { openFold3DSSettings() }
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(game.title)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showConsoleQuickMenu() {
        val bestHome = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(requireContext())
        val options = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_settings_title) to { openFold3DSSettings() },
            getString(R.string.fold3ds_applet_azahar_settings) to {
                SettingsActivity.launch(requireContext(), SettingsFile.FILE_NAME_CONFIG, "", "")
            },
            getString(R.string.fold3ds_applet_download_sys) to {
                findNavController().navigate(
                    R.id.action_fold3dsHomeFragment_to_systemFilesDownloadFragment
                )
            }
        )
        if (bestHome != null) {
            options.add(
                getString(R.string.fold3ds_real_home_title_with_region, bestHome.displayLabel) to {
                    launchRealHomeMenu(bestHome)
                }
            )
        }
        options.add(
            getString(R.string.fold3ds_applet_game_folders) to {
                GameFoldersDialogFragment().show(
                    childFragmentManager,
                    GameFoldersDialogFragment.TAG
                )
            }
        )
        options.add(
            getString(R.string.fold3ds_applet_install_cia) to {
                (activity as? MainActivity)?.ciaFileInstaller?.launch(true)
            }
        )
        options.add(
            getString(R.string.fold3ds_applet_classic_list) to {
                findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
            }
        )

        MaterialAlertDialogBuilder(requireContext())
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
                    if (!Fold3DSPreferences.isFrontendEnabled(requireContext())) {
                        dismiss()
                        findNavController().navigate(R.id.action_fold3dsHomeFragment_to_gamesFragment)
                    }
                }
            }
        }
        dialog.show(parentFragmentManager, Fold3DSSettingsDialogFragment.TAG)
    }

    // ==================== AUTO-BOOT REAL 3DS HOME MENU ====================

    private fun maybeAutoBootRealHomeMenu() {
        val ctx = context ?: return
        if (!Fold3DSPreferences.isAutoBootRealHomeMenu(ctx)) return
        if (Fold3DSPreferences.autoBootConsumedThisSession) return
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return

        val bestHome = Fold3DSHomeMenuHelper.findBestInstalledHomeMenu(ctx)
        if (bestHome != null) {
            Fold3DSPreferences.autoBootConsumedThisSession = true
            binding.root.post {
                if (isAdded) {
                    launchRealHomeMenu(bestHome)
                }
            }
        }
    }

    // ==================== VISUAL POLISH & STATUS BAR ====================

    private fun applySkinToScreens() {
        if (_binding == null || !isAdded) return
        val isDark = Fold3DSPreferences.getSkin(requireContext()) == Fold3DSSkin.METALLIC_BLACK
        if (isDark) {
            binding.topScreenContainer.setBackgroundResource(R.drawable.bg_fold3ds_top_dark)
            binding.bottomScreenContainer.setBackgroundResource(R.drawable.bg_3ds_bottom_dark)
            binding.textTopBrand.setTextColor(Color.parseColor("#6CE0FF"))
            binding.textTopDriverBadge.setTextColor(Color.parseColor("#A5C2DE"))
            binding.textTopDate.setTextColor(Color.parseColor("#B5CBE0"))
            binding.textTopBattery.setTextColor(Color.parseColor("#69F0AE"))
            binding.textTopClock.setTextColor(Color.parseColor("#E6F2FF"))
            binding.textBannerTitle.setTextColor(Color.parseColor("#F1F7FF"))
            binding.textBannerSubtitle.setTextColor(Color.parseColor("#A4BCD4"))
            binding.textTopHints.setTextColor(Color.parseColor("#8FAAC6"))
        } else {
            binding.topScreenContainer.setBackgroundResource(R.drawable.bg_fold3ds_top_light)
            binding.bottomScreenContainer.setBackgroundResource(R.drawable.bg_3ds_bottom_light)
            binding.textTopBrand.setTextColor(Color.parseColor("#006A99"))
            binding.textTopDriverBadge.setTextColor(Color.parseColor("#3A5875"))
            binding.textTopDate.setTextColor(Color.parseColor("#2C4A66"))
            binding.textTopBattery.setTextColor(Color.parseColor("#0B7A4B"))
            binding.textTopClock.setTextColor(Color.parseColor("#17324D"))
            binding.textBannerTitle.setTextColor(Color.parseColor("#10253B"))
            binding.textBannerSubtitle.setTextColor(Color.parseColor("#476480"))
            binding.textTopHints.setTextColor(Color.parseColor("#3B5570"))
        }
    }

    private fun updateTopStatusBar() {
        if (_binding == null || !isAdded) return
        val now = Date()
        binding.textTopClock.text = clockFormatter.format(now)
        binding.textTopDate.text = dateFormatter.format(now)
        val batteryPct = readBatteryPercent()
        binding.textTopBattery.text = if (batteryPct >= 0) "$batteryPct%" else ""
    }

    private fun readBatteryPercent(): Int = try {
        val intent = requireContext().registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100) / scale else -1
    } catch (_: Throwable) {
        -1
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
