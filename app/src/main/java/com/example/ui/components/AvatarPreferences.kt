package com.example.ui.components

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lightweight SharedPreferences store for the selected M3 avatar, profile border, and one-time promo pop-up state. */
object AvatarPreferences {
    private const val PREFS_NAME = "mixtape_avatar_prefs"
    private const val KEY_SELECTED_AVATAR = "selected_avatar_id"
    private const val KEY_SELECTED_BORDER = "selected_border_id"
    private const val KEY_PROMO_SEEN = "avatar_promo_seen_v1"

    private val _selectedAvatarId = MutableStateFlow<String?>(null)
    val selectedAvatarId: StateFlow<String?> = _selectedAvatarId.asStateFlow()

    private val _selectedBorderId = MutableStateFlow<String?>(null)
    val selectedBorderId: StateFlow<String?> = _selectedBorderId.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _selectedAvatarId.value = prefs.getString(KEY_SELECTED_AVATAR, null)?.takeIf { it.isNotBlank() }
        _selectedBorderId.value = prefs.getString(KEY_SELECTED_BORDER, null)?.takeIf { it.isNotBlank() }
        loaded = true
    }

    fun selectAvatar(context: Context, avatarId: String?) {
        val clean = avatarId?.takeIf { it.isNotBlank() }
        _selectedAvatarId.value = clean
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (clean == null) remove(KEY_SELECTED_AVATAR) else putString(KEY_SELECTED_AVATAR, clean)
            }
            .apply()
    }

    fun selectBorder(context: Context, borderId: String?) {
        val clean = borderId?.takeIf { it.isNotBlank() }
        _selectedBorderId.value = clean
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (clean == null) remove(KEY_SELECTED_BORDER) else putString(KEY_SELECTED_BORDER, clean)
            }
            .apply()
    }

    fun hasSeenPromo(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PROMO_SEEN, false)

    fun markPromoSeen(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PROMO_SEEN, true)
            .apply()
    }
}
