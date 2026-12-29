package com.example.net

import android.content.Context
import com.example.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

/**
 * Anonymous user count. At most once a day it sends a random id made on this install and the app version to
 * INSTALL_COUNTER_URL. No account, device identifier or listening data. Does nothing when the URL is not set.
 */
object InstallCounter {
    fun ping(context: Context) {
        val url = BuildConfig.INSTALL_COUNTER_URL
        if (!url.startsWith("https://") || OfflineMode.enabled) return
        runCatching {
            val prefs = context.getSharedPreferences("install_counter", Context.MODE_PRIVATE)
            val today = System.currentTimeMillis() / 86_400_000L
            if (prefs.getLong("day", -1L) == today) return
            val id = prefs.getString("id", null)
                ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }
            val body = """{"id":"$id","v":"${BuildConfig.VERSION_NAME}"}"""
                .toRequestBody("application/json".toMediaType())
            NetworkResilience.apiClient(callTimeoutSec = 10)
                .newCall(Request.Builder().url(url).post(body).build())
                .execute().use { if (it.isSuccessful) prefs.edit().putLong("day", today).apply() }
        }
    }
}
