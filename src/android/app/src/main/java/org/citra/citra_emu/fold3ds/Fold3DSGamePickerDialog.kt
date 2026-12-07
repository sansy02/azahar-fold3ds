// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.edit
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsGamePickerBinding
import org.citra.citra_emu.databinding.ItemFold3dsPickerGameBinding
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.GameHelper

/**
 * Visual 3DS Game & Cartridge Picker overlay accessible directly from inside the running
 * real 3DS HOME Menu or gameplay (tapping the "卡带" chin button or dashboard tile).
 * Supports 1-tap direct launch AND inserting/ejecting cartridges for the real 3DS HOME Menu.
 */
class Fold3DSGamePickerDialog : DialogFragment() {

    var onLaunchGame: ((Game) -> Unit)? = null
    var onCartridgeInserted: ((Game) -> Unit)? = null
    var onOpenGameFolders: (() -> Unit)? = null
    var onInstallCia: (() -> Unit)? = null
    var onDialogDismissed: (() -> Unit)? = null

    private var actionConsumed = false
    private lateinit var pickerAdapter: PickerAdapter

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val binding = DialogFold3dsGamePickerBinding.inflate(layoutInflater)
        val prefs = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)

        pickerAdapter = PickerAdapter(
            insertedPathProvider = { prefs.getString("insertedCartridge", "") ?: "" },
            onPlayClick = { game ->
                actionConsumed = true
                dismiss()
                onLaunchGame?.invoke(game)
            },
            onCartridgeClick = { game ->
                val cur = prefs.getString("insertedCartridge", "") ?: ""
                val newPath = if (cur == game.path) "" else game.path
                prefs.edit { putString("insertedCartridge", newPath) }
                try {
                    NativeLibrary.setInsertedCartridge(newPath)
                } catch (_: Throwable) {
                }
                pickerAdapter.notifyDataSetChanged()
                if (newPath.isNotEmpty()) {
                    Toast.makeText(
                        ctx,
                        getString(R.string.fold3ds_picker_cartridge_inserted, game.title),
                        Toast.LENGTH_SHORT
                    ).show()
                    onCartridgeInserted?.invoke(game)
                } else {
                    Toast.makeText(ctx, R.string.fold3ds_eject_cartridge, Toast.LENGTH_SHORT).show()
                }
            }
        )

        binding.recyclerGamePicker.layoutManager = LinearLayoutManager(ctx)
        binding.recyclerGamePicker.adapter = pickerAdapter

        binding.btnPickerAddFolder.setOnClickListener {
            actionConsumed = true
            dismiss()
            onOpenGameFolders?.invoke()
        }
        binding.btnPickerInstallCia.setOnClickListener {
            actionConsumed = true
            dismiss()
            onInstallCia?.invoke()
        }

        // Load cached games immediately, then refresh asynchronously from disk
        val initial = GameHelper.cachedGameList
            .filter { !it.isSystemTitle || it.isVisibleSystemTitle }
            .sortedWith(compareBy({ it.isSystemTitle }, { it.title.lowercase() }))
        updateList(binding, initial)

        lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                try {
                    GameHelper.getGames()
                        .filter { !it.isSystemTitle || it.isVisibleSystemTitle }
                        .sortedWith(compareBy({ it.isSystemTitle }, { it.title.lowercase() }))
                } catch (_: Throwable) {
                    initial
                }
            }
            if (isAdded) {
                updateList(binding, fresh)
            }
        }

        return MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_picker_title)
            .setView(binding.root)
            .setNegativeButton(R.string.close, null)
            .create()
    }

    private fun updateList(binding: DialogFold3dsGamePickerBinding, games: List<Game>) {
        pickerAdapter.submit(games)
        binding.textPickerEmpty.visibility = if (games.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerGamePicker.visibility = if (games.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!actionConsumed) {
            onDialogDismissed?.invoke()
        }
    }

    private class PickerAdapter(
        private val insertedPathProvider: () -> String,
        private val onPlayClick: (Game) -> Unit,
        private val onCartridgeClick: (Game) -> Unit
    ) : RecyclerView.Adapter<PickerAdapter.Holder>() {
        private var items: List<Game> = emptyList()

        fun submit(newItems: List<Game>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemFold3dsPickerGameBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class Holder(
            private val binding: ItemFold3dsPickerGameBinding
        ) : RecyclerView.ViewHolder(binding.root) {
            fun bind(game: Game) {
                val ctx = binding.root.context
                val bmp = Fold3DSHomeAdapter.decodeGameIcon(game)
                if (bmp != null) {
                    binding.imagePickerIcon.setImageBitmap(bmp)
                } else {
                    binding.imagePickerIcon.setImageResource(R.drawable.no_icon)
                }
                binding.textPickerTitle.text = game.title

                val isInserted = insertedPathProvider() == game.path
                val metaParts = mutableListOf<String>()
                if (game.fileType.isNotEmpty()) metaParts.add(game.fileType.uppercase())
                if (game.regions.isNotEmpty()) metaParts.add(game.regions)
                if (isInserted) metaParts.add(ctx.getString(R.string.fold3ds_picker_inserted_tag))
                binding.textPickerMeta.text = metaParts.joinToString(" · ")

                if (game.isInsertable) {
                    binding.btnPickerCartridge.visibility = View.VISIBLE
                    binding.btnPickerCartridge.setText(
                        if (isInserted) {
                            R.string.fold3ds_picker_btn_eject
                        } else {
                            R.string.fold3ds_picker_btn_cartridge
                        }
                    )
                    binding.btnPickerCartridge.setOnClickListener { onCartridgeClick(game) }
                } else {
                    binding.btnPickerCartridge.visibility = View.GONE
                }
                binding.btnPickerPlay.setOnClickListener { onPlayClick(game) }
            }
        }
    }

    companion object {
        const val TAG = "Fold3DSGamePickerDialog"
    }
}
