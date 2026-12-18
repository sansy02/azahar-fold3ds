// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogFold3dsFriendsBinding
import org.citra.citra_emu.dialogs.NetPlayDialog
import org.citra.citra_emu.utils.NetPlayManager

/**
 * Authentic Nintendo 3DS Friend List & Live NetPlay Lobby applet (好友列表 / 联机房间).
 */
class Fold3DSFriendsDialogFragment : DialogFragment() {

    private var _binding: DialogFold3dsFriendsBinding? = null
    private val binding get() = _binding!!

    private var publicRoomsCount: Int = -1
    var onClosedCallback: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogFold3dsFriendsBinding.inflate(inflater, container, false)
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
            setColor(Color.parseColor("#FFF7ED"))
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((2f * resources.displayMetrics.density).toInt(), Color.parseColor("#F97316"))
        }

        binding.btnFriendsClose.setOnClickListener {
            Fold3DSSoundEffects.playHomeClose(ctx)
            Fold3DSAnimationUtils.animateDialogExit(binding.root) {
                if (isAdded) dismissAllowingStateLoss()
            }
        }

        binding.btnFriendsAdd.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            showAddFriendDialog()
        }

        binding.btnMyAvatar.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            val choices = Fold3DSFriendsStore.AVATAR_CHOICES.toTypedArray()
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.fold3ds_friends_pick_avatar)
                .setItems(choices) { _, which ->
                    Fold3DSFriendsStore.setMyAvatarEmoji(ctx, choices[which])
                    refreshMyCard()
                }
                .show()
        }

        binding.btnMyOnlineToggle.setOnClickListener {
            Fold3DSSoundEffects.playCursorMove(ctx)
            Fold3DSFriendsStore.setShowOnline(ctx, !Fold3DSFriendsStore.isShowOnline(ctx))
            refreshMyCard()
        }

        binding.textMyFriendCode.setOnClickListener {
            val code = Fold3DSFriendsStore.getMyFriendCode()
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("3DS Friend Code", code))
            Fold3DSSoundEffects.playPinToggle(ctx)
            Toast.makeText(
                ctx,
                getString(R.string.fold3ds_friends_code_copied, code),
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.textMyStatusMsg.setOnClickListener {
            showEditStatusDialog()
        }

        binding.btnOpenNetplayRooms.setOnClickListener {
            Fold3DSSoundEffects.playConfirmLaunch(ctx)
            try {
                NetPlayDialog(ctx).show()
            } catch (e: Throwable) {
                Toast.makeText(ctx, e.message ?: "NetPlay unavailable", Toast.LENGTH_SHORT).show()
            }
        }

        Fold3DSAnimationUtils.attachJellyPress(
            binding.btnFriendsAdd,
            binding.btnFriendsClose,
            binding.btnMyAvatar,
            binding.btnMyOnlineToggle,
            binding.btnOpenNetplayRooms
        )

        refreshMyCard()
        refreshFriendsAndRoomsList()
        fetchPublicRoomsCountAsync()
        Fold3DSAnimationUtils.animateDialogEnter(binding.root)
    }

    private fun refreshMyCard() {
        val ctx = context ?: return
        binding.btnMyAvatar.text = Fold3DSFriendsStore.getMyAvatarEmoji(ctx)
        binding.textMyNickname.text = Fold3DSFriendsStore.getMyNickname()
        val fc = Fold3DSFriendsStore.getMyFriendCode()
        binding.textMyFriendCode.text = getString(R.string.fold3ds_friends_my_code, fc)

        val online = Fold3DSFriendsStore.isShowOnline(ctx)
        binding.btnMyOnlineToggle.text =
            getString(if (online) R.string.fold3ds_friends_online else R.string.fold3ds_friends_offline)
        binding.btnMyOnlineToggle.setTextColor(
            Color.parseColor(if (online) "#15803D" else "#64748B")
        )

        val msg = Fold3DSFriendsStore.getMyStatusMessage(ctx)
        binding.textMyStatusMsg.text = if (msg.isNotBlank()) {
            "💬 $msg"
        } else {
            getString(R.string.fold3ds_friends_status_placeholder)
        }

        val joined = try {
            NetPlayManager.netPlayIsJoined()
        } catch (_: Throwable) {
            false
        }
        binding.textNetplayStatus.text = if (joined) {
            val roomName = try {
                NetPlayManager.netPlayRoomInfo().firstOrNull()?.split("|")?.firstOrNull().orEmpty()
            } catch (_: Throwable) {
                ""
            }
            getString(R.string.fold3ds_friends_netplay_joined, roomName.ifEmpty { "NetPlay" })
        } else if (publicRoomsCount >= 0) {
            getString(R.string.fold3ds_friends_netplay_lobby_count, publicRoomsCount)
        } else {
            getString(R.string.fold3ds_friends_netplay_idle)
        }
    }

    private fun fetchPublicRoomsCountAsync() {
        try {
            NetPlayManager.refreshRoomListAsync { rooms ->
                if (_binding != null && isAdded) {
                    publicRoomsCount = rooms.size
                    refreshMyCard()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun refreshFriendsAndRoomsList() {
        val ctx = context ?: return
        val container = binding.friendsListContainer
        container.removeAllViews()
        val dp = resources.displayMetrics.density

        val friends = Fold3DSFriendsStore.getFriends(ctx)
        if (friends.isEmpty()) {
            val empty = TextView(ctx).apply {
                setText(R.string.fold3ds_friends_empty_hint)
                setTextColor(Color.parseColor("#78716C"))
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding((14 * dp).toInt(), (32 * dp).toInt(), (14 * dp).toInt(), (24 * dp).toInt())
            }
            container.addView(empty)
            return
        }

        for (friend in friends) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (9 * dp).toInt(), (10 * dp).toInt(), (9 * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 12f * dp
                    setStroke(
                        (1.2f * dp).toInt(),
                        Color.parseColor(if (friend.favorite) "#F97316" else "#FED7AA")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
                setOnClickListener {
                    showFriendCardActions(friend)
                }
            }

            val avatar = TextView(ctx).apply {
                text = friend.avatarEmoji
                textSize = 22f
                setPadding(0, 0, (10 * dp).toInt(), 0)
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val nameTv = TextView(ctx).apply {
                text = (if (friend.favorite) "★ " else "") + friend.nickname
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD)
            }
            val codeTv = TextView(ctx).apply {
                text = friend.friendCode + if (friend.note.isNotBlank()) " · ${friend.note}" else ""
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11f
            }
            col.addView(nameTv)
            col.addView(codeTv)

            row.addView(avatar)
            row.addView(col)
            container.addView(row)
        }
    }

    private fun showFriendCardActions(friend: Fold3DSFriendsStore.FriendCard) {
        val ctx = requireContext()
        val items = arrayOf(
            getString(
                if (friend.favorite) R.string.fold3ds_friends_unstar else R.string.fold3ds_friends_star
            ),
            getString(R.string.fold3ds_friends_copy_code_action),
            getString(R.string.fold3ds_friends_delete_action)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle("${friend.avatarEmoji} ${friend.nickname}")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        Fold3DSFriendsStore.toggleFavorite(ctx, friend.id)
                        Fold3DSSoundEffects.playPinToggle(ctx)
                        refreshFriendsAndRoomsList()
                    }
                    1 -> {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("3DS Friend Code", friend.friendCode))
                        Toast.makeText(
                            ctx,
                            getString(R.string.fold3ds_friends_code_copied, friend.friendCode),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    2 -> {
                        Fold3DSFriendsStore.deleteFriend(ctx, friend.id)
                        Fold3DSSoundEffects.playBackCancel(ctx)
                        refreshFriendsAndRoomsList()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddFriendDialog() {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        }
        val nickEdit = EditText(ctx).apply {
            hint = getString(R.string.fold3ds_friends_input_nick)
            isSingleLine = true
        }
        val codeEdit = EditText(ctx).apply {
            hint = getString(R.string.fold3ds_friends_input_code)
            isSingleLine = true
        }
        val noteEdit = EditText(ctx).apply {
            hint = getString(R.string.fold3ds_friends_input_note)
            isSingleLine = true
        }
        box.addView(nickEdit)
        box.addView(codeEdit)
        box.addView(noteEdit)

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_friends_add_btn)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val nick = nickEdit.text?.toString()?.trim().orEmpty()
                if (nick.isEmpty()) return@setPositiveButton
                val avatar = Fold3DSFriendsStore.AVATAR_CHOICES.random()
                Fold3DSFriendsStore.addFriend(
                    ctx,
                    nickname = nick,
                    friendCode = codeEdit.text?.toString().orEmpty(),
                    avatarEmoji = avatar,
                    note = noteEdit.text?.toString().orEmpty()
                )
                Fold3DSSoundEffects.playGiftUnwrap(ctx)
                refreshFriendsAndRoomsList()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showEditStatusDialog() {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val edit = EditText(ctx).apply {
            setText(Fold3DSFriendsStore.getMyStatusMessage(ctx))
            hint = getString(R.string.fold3ds_friends_status_placeholder)
            isSingleLine = true
        }
        val wrap = LinearLayout(ctx).apply {
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
            addView(edit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.fold3ds_friends_edit_status_title)
            .setView(wrap)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Fold3DSFriendsStore.setMyStatusMessage(ctx, edit.text?.toString().orEmpty())
                refreshMyCard()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onClosedCallback?.invoke()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "Fold3DSFriendsDialog"
    }
}
