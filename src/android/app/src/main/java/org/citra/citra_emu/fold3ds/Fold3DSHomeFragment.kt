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
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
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
 * Features procedural 3DS sound effects, 6 HOME themes + custom album wallpaper, star-pinned
 * favorites, recent/title sorting, instant software search, per-game 1x~6x resolution,
 * 1~4 row grid zoom, DisplayCutout & FoldingFeature posture awareness, and external gamepad mode.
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

        Fold3DSSoundEffects.ensureInitialized(ctx)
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
                    NativeLibrary.ButtonType.BUTTON_A -> {
                        Fold3DSSoundEffects.playConfirmLaunch(requireContext())
                        activateSelectedItem()
                    }
                    NativeLibrary.ButtonType.BUTTON_Y -> {
                        Fold3DSSoundEffects.playCursorMove(requireContext())
                        openOptionsForSelectedItem()
                    }
                    NativeLibrary.ButtonType.BUTTON_X -> cycleGridZoom()
                    NativeLibrary.ButtonType.TRIGGER_L -> moveGridSelection(dRow = 0, dCol = -3)
                    NativeLibrary.ButtonType.TRIGGER_R -> moveGridSelection(dRow = 0, dCol = 3)
                    NativeLibrary.ButtonType.BUTTON_SELECT -> {
                        Fold3DSSoundEffects.playCursorMove(requireContext())
                        openFold3DSSettings()
                    }
                    NativeLibrary.ButtonType.BUTTON_START -> {
                        Fold3DSSoundEffects.playConfirmLaunch(requireContext())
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
                Fold3DSSoundEffects.playHomeOpen(requireContext())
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
                val ctx = requireContext()
                if (position == adapter.selectedPosition) {
                    binding.fold3dsHomeShell.haptics.playUiConfirm()
                    Fold3DSSoundEffects.playConfirmLaunch(ctx)
                    activateItem(item)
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
    }

    private fun setupBottomScreenControls() {
        // Tap software count badge on top screen for instant game search!
        binding.textTopGameCount.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            showGameSearchDialog()
        }

        binding.btn3dsHomeSettings.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            openFold3DSSettings()
        }
        binding.btn3dsAppletFolders.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            launchApplet(Fold3DSHomeItem.AppletKind.GAME_FOLDERS)
        }
        binding.btn3dsAppletCia.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            launchApplet(Fold3DSHomeItem.AppletKind.INSTALL_CIA)
        }
        binding.btn3dsAppletNus.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            openSystemFilesApplet()
        }
        binding.btn3dsAppletDriver.visibility =
            if (GpuDriverHelper.supportsCustomDriverLoading()) View.VISIBLE else View.GONE
        binding.btn3dsAppletDriver.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            launchApplet(Fold3DSHomeItem.AppletKind.GPU_DRIVER)
        }
        binding.btn3dsAppletRf.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            launchApplet(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS)
        }

        binding.btn3dsZoomOut.setOnClickListener { adjustGridZoom(deltaRows = 1) }
        binding.btn3dsZoomIn.setOnClickListener { adjustGridZoom(deltaRows = -1) }

        binding.buttonTileOptions.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiTick()
            Fold3DSSoundEffects.playCursorMove(requireContext())
            openOptionsForSelectedItem()
        }
        binding.buttonTileLaunch.setOnClickListener {
            binding.fold3dsHomeShell.haptics.playUiConfirm()
            Fold3DSSoundEffects.playConfirmLaunch(requireContext())
            activateSelectedItem()
        }
    }

    private fun adjustGridZoom(deltaRows: Int) {
        val next = (currentGridRows + deltaRows).coerceIn(1, 4)
        if (next == currentGridRows) return
        val zoomedIn = next < currentGridRows
        currentGridRows = next
        Fold3DSPreferences.setGridRows(requireContext(), currentGridRows)
        binding.fold3dsHomeShell.haptics.playUiTick()
        Fold3DSSoundEffects.playZoomStep(requireContext(), zoomedIn)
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
        val zoomedIn = next < currentGridRows
        currentGridRows = next
        Fold3DSPreferences.setGridRows(requireContext(), currentGridRows)
        binding.fold3dsHomeShell.haptics.playUiTick()
        Fold3DSSoundEffects.playZoomStep(requireContext(), zoomedIn)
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
            Fold3DSSoundEffects.playCursorMove(requireContext())
            binding.homeGridRecycler.smoothScrollToPosition(nextIndex)
            updateTopBannerForSelectedItem()
        }
    }

    private fun pinKeyFor(game: Game): String =
        if (game.titleId != 0L) "tid:${game.titleId}" else "path:${game.path}"

    private fun rebuildHomeTiles() {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        val prevId = adapter.getSelectedItem()?.stableId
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

        val regularGames = currentGames
            .filter { !it.isSystemTitle }
            .sortedWith(comparator)

        val systemApps = currentGames
            .filter { it.isSystemTitle && !Fold3DSHomeMenuHelper.isHomeMenuTitleId(it.titleId) }
            .sortedWith(comparator)

        val list = buildList {
            regularGames.forEach {
                add(Fold3DSHomeItem.GameTile(it, isPinned = pinnedKeys.contains(pinKeyFor(it))))
            }
            systemApps.forEach {
                add(Fold3DSHomeItem.GameTile(it, isPinned = pinnedKeys.contains(pinKeyFor(it))))
            }
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.AZAHAR_SETTINGS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.SHELL_AND_HAPTICS))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.DOWNLOAD_SYSTEM_FILES))
            add(Fold3DSHomeItem.AppletTile(Fold3DSHomeItem.AppletKind.GAME_FOLDERS))
        }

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
                val prefix = if (item.isPinned) "★ " else ""
                binding.textBannerTitle.text = "$prefix$displayTitle"
                binding.textFloatingTitlePill.text = "$prefix$displayTitle"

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

    // ==================== TILE ACTIVATION, SEARCH & OPTIONS ====================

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
        val key = pinKeyFor(game)
        val isPinned = Fold3DSPreferences.isGamePinned(ctx, key)
        val options = mutableListOf<Pair<String, () -> Unit>>()

        options.add(getString(R.string.fold3ds_action_launch) to {
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            launchGame(game)
        })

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

        val options = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.fold3ds_search_title) to { showGameSearchDialog() },
            sortToggleLabel to {
                val next = if (sortMode == Fold3DSPreferences.SORT_RECENT) {
                    Fold3DSPreferences.SORT_TITLE
                } else {
                    Fold3DSPreferences.SORT_RECENT
                }
                Fold3DSPreferences.setHomeSortMode(ctx, next)
                Fold3DSSoundEffects.playCursorMove(ctx)
                rebuildHomeTiles()
            },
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

        if (isDark) {
            binding.textTopBrand.setTextColor(Color.parseColor("#6CE0FF"))
            binding.textTopDriverBadge.setTextColor(Color.parseColor("#B8D4EE"))
            binding.textTopGameCount.setTextColor(Color.parseColor("#B8D4EE"))
            binding.textTopDate.setTextColor(Color.parseColor("#C2D8EC"))
            binding.textTopBattery.setTextColor(Color.parseColor("#C2D8EC"))
            binding.textTopClock.setTextColor(Color.parseColor("#EEF6FF"))
            binding.textBannerTitle.setTextColor(Color.parseColor("#FFFFFF"))
            binding.textBannerSubtitle.setTextColor(Color.parseColor("#C0D4E8"))
            binding.textTopHints.setTextColor(Color.parseColor("#A5BED8"))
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
