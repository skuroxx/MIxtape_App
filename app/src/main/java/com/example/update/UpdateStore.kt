package com.example.update

import android.content.Context

/** Persistent metadata for throttling checks and avoiding duplicate update notifications/popups. */
interface UpdatePreferences {
    var autoCheckEnabled: Boolean
    var lastCheckedAtMs: Long
    var latestKnownVersion: String?
    var lastNotifiedVersion: String?
    var dismissedPopupVersion: String?
}

class SharedPrefsUpdatePreferences(context: Context) : UpdatePreferences {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply() }

    override var lastCheckedAtMs: Long
        get() = prefs.getLong(KEY_LAST_CHECKED_MS, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_CHECKED_MS, value).apply() }

    override var latestKnownVersion: String?
        get() = prefs.getString(KEY_LATEST_VERSION, null)
        set(value) { prefs.edit().putString(KEY_LATEST_VERSION, value).apply() }

    override var lastNotifiedVersion: String?
        get() = prefs.getString(KEY_LAST_NOTIFIED_VERSION, null)
        set(value) { prefs.edit().putString(KEY_LAST_NOTIFIED_VERSION, value).apply() }

    override var dismissedPopupVersion: String?
        get() = prefs.getString(KEY_DISMISSED_POPUP_VERSION, null)
        set(value) { prefs.edit().putString(KEY_DISMISSED_POPUP_VERSION, value).apply() }

    private companion object {
        const val PREFS_NAME = "mixtape_updates"
        const val KEY_AUTO_CHECK = "auto_check_enabled"
        const val KEY_LAST_CHECKED_MS = "last_checked_at_ms"
        const val KEY_LATEST_VERSION = "latest_known_version"
        const val KEY_LAST_NOTIFIED_VERSION = "last_notified_version"
        const val KEY_DISMISSED_POPUP_VERSION = "dismissed_popup_version"
    }
}

class InMemoryUpdatePreferences(
    override var autoCheckEnabled: Boolean = true,
    override var lastCheckedAtMs: Long = 0L,
    override var latestKnownVersion: String? = null,
    override var lastNotifiedVersion: String? = null,
    override var dismissedPopupVersion: String? = null
) : UpdatePreferences
