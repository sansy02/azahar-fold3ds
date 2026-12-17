// Copyright 2026 Azahar Fold 3DS Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.fold3ds

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import org.citra.citra_emu.utils.DirectoryInitialization
import org.citra.citra_emu.utils.Log
import org.citra.citra_emu.utils.SystemSaveGame
import org.json.JSONArray
import org.json.JSONObject

/**
 * Storage for the Nintendo 3DS Friend List card profile, deterministic 12-digit Friend Code
 * derived from [SystemSaveGame.getConsoleId], and locally registered friends.
 */
object Fold3DSFriendsStore {
    private const val FILE_NAME = "fold3ds_friends_v1.json"
    private const val KEY_MY_STATUS_MSG = "fold3ds_friend_status_msg"
    private const val KEY_MY_AVATAR_EMOJI = "fold3ds_friend_avatar_emoji"
    private const val KEY_MY_FAV_GAME = "fold3ds_friend_fav_game"
    private const val KEY_SHOW_ONLINE = "fold3ds_friend_show_online"

    data class FriendCard(
        val id: String,
        var nickname: String,
        var friendCode: String, // XXXX-XXXX-XXXX
        var avatarEmoji: String,
        var note: String,
        var favorite: Boolean
    )

    val AVATAR_CHOICES = listOf("😊", "🦊", "🐱", "🐶", "🐰", "🐼", "🐉", "👾", "⭐", "🎮")

    @Volatile private var loaded = false
    private val friends = ArrayList<FriendCard>()

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            friends.clear()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                friends.add(
                    FriendCard(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        nickname = o.optString("nick", "Player"),
                        friendCode = o.optString("fc", "0000-0000-0000"),
                        avatarEmoji = o.optString("avatar", "😊"),
                        note = o.optString("note", ""),
                        favorite = o.optBoolean("fav", false)
                    )
                )
            }
        } catch (e: Throwable) {
            Log.error("[Fold3DSFriendsStore] Load failed: ${e.message}")
        }
    }

    @Synchronized
    private fun save(context: Context) {
        try {
            val arr = JSONArray()
            for (f in friends) {
                arr.put(
                    JSONObject().apply {
                        put("id", f.id)
                        put("nick", f.nickname)
                        put("fc", f.friendCode)
                        put("avatar", f.avatarEmoji)
                        put("note", f.note)
                        put("fav", f.favorite)
                    }
                )
            }
            File(context.applicationContext.filesDir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (e: Throwable) {
            Log.error("[Fold3DSFriendsStore] Save failed: ${e.message}")
        }
    }

    fun getMyNickname(): String {
        if (!DirectoryInitialization.areCitraDirectoriesReady()) return "Fold3DS"
        return try {
            SystemSaveGame.load()
            SystemSaveGame.getUsername().ifBlank { "Fold3DS" }
        } catch (_: Throwable) {
            "Fold3DS"
        }
    }

    /** Formats a deterministic 12-digit 3DS-style Friend Code (XXXX-XXXX-XXXX) from ConsoleId. */
    fun getMyFriendCode(): String {
        val rawId = if (DirectoryInitialization.areCitraDirectoriesReady()) {
            try {
                SystemSaveGame.load()
                SystemSaveGame.getConsoleId()
            } catch (_: Throwable) {
                0x3D5007L
            }
        } else {
            0x73312026L
        }
        val positive = abs(rawId xor 0x5A3D5F01D7L) % 1_000_000_000_000L
        val digits = String.format(Locale.US, "%012d", positive)
        return "${digits.substring(0, 4)}-${digits.substring(4, 8)}-${digits.substring(8, 12)}"
    }

    fun formatFriendCodeInput(raw: String): String {
        val digits = raw.filter { it.isDigit() }.take(12).padEnd(12, '0')
        return "${digits.substring(0, 4)}-${digits.substring(4, 8)}-${digits.substring(8, 12)}"
    }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    fun getMyStatusMessage(context: Context): String =
        prefs(context).getString(KEY_MY_STATUS_MSG, "") ?: ""

    fun setMyStatusMessage(context: Context, msg: String) {
        prefs(context).edit { putString(KEY_MY_STATUS_MSG, msg.trim().take(32)) }
    }

    fun getMyAvatarEmoji(context: Context): String =
        prefs(context).getString(KEY_MY_AVATAR_EMOJI, "😊") ?: "😊"

    fun setMyAvatarEmoji(context: Context, emoji: String) {
        prefs(context).edit { putString(KEY_MY_AVATAR_EMOJI, emoji) }
    }

    fun getMyFavoriteGame(context: Context): String =
        prefs(context).getString(KEY_MY_FAV_GAME, "") ?: ""

    fun setMyFavoriteGame(context: Context, title: String) {
        prefs(context).edit { putString(KEY_MY_FAV_GAME, title.trim().take(40)) }
    }

    fun isShowOnline(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_ONLINE, true)

    fun setShowOnline(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_ONLINE, show) }
    }

    @Synchronized
    fun getFriends(context: Context): List<FriendCard> {
        ensureLoaded(context)
        return friends.sortedByDescending { it.favorite }.map { it.copy() }
    }

    @Synchronized
    fun addFriend(
        context: Context,
        nickname: String,
        friendCode: String,
        avatarEmoji: String,
        note: String
    ): FriendCard {
        ensureLoaded(context)
        val card = FriendCard(
            id = UUID.randomUUID().toString(),
            nickname = nickname.trim().take(20).ifEmpty { "Player" },
            friendCode = formatFriendCodeInput(friendCode),
            avatarEmoji = avatarEmoji.ifEmpty { "😊" },
            note = note.trim().take(48),
            favorite = false
        )
        friends.add(0, card)
        save(context)
        return card
    }

    @Synchronized
    fun toggleFavorite(context: Context, id: String) {
        ensureLoaded(context)
        friends.firstOrNull { it.id == id }?.let {
            it.favorite = !it.favorite
            save(context)
        }
    }

    @Synchronized
    fun deleteFriend(context: Context, id: String) {
        ensureLoaded(context)
        if (friends.removeAll { it.id == id }) {
            save(context)
        }
    }
}
