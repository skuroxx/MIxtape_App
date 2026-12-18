package com.example.integrations.discord

import android.app.Activity
import android.os.Build
import androidx.annotation.Keep
import com.example.BuildConfig
import com.example.security.SafeLog
import java.lang.ref.WeakReference

/**
 * Safe Kotlin/JNI bridge for the optional Discord Social SDK (`discord_partner_sdk.aar` v1.11+).
 * Uses reflection for `DiscordSocialSdkInit` and gates native loading on [BuildConfig.DISCORD_SDK_BUNDLED]
 * so open-source GPL-3.0 builds compile and run cleanly without the proprietary AAR.
 */
@Keep
object SocialSdkNativeBridge {

    private const val TAG = "SocialSdkNative"

    @Volatile
    private var librariesLoaded = false

    @Volatile
    private var loadAttempted = false

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    @Keep
    fun interface PresenceCallback {
        fun onPresenceResult(success: Boolean, error: String?)
    }

    private fun isRobolectric(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            Build.PRODUCT.contains("robolectric", ignoreCase = true)

    fun ensureLoaded(): Boolean {
        if (!BuildConfig.DISCORD_SDK_BUNDLED) return false
        if (librariesLoaded) {
            bindActivityIfNeeded()
            return true
        }
        if (isRobolectric()) return false
        synchronized(this) {
            if (librariesLoaded) {
                bindActivityIfNeeded()
                return true
            }
            if (loadAttempted) return false
            loadAttempted = true
            librariesLoaded = runCatching {
                System.loadLibrary("discord_partner_sdk")
                System.loadLibrary("mixtape_discord")
                true
            }.onFailure { err ->
                SafeLog.w(TAG, "Discord Social SDK native libraries unavailable", err)
            }.getOrDefault(false)
            if (librariesLoaded) {
                bindActivityIfNeeded()
            }
            return librariesLoaded
        }
    }

    private fun bindActivityIfNeeded() {
        if (!BuildConfig.DISCORD_SDK_BUNDLED) return
        val act = activityRef?.get() ?: return
        runCatching {
            Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                .getMethod("setEngineActivity", Activity::class.java)
                .invoke(null, act)
        }.onFailure { err ->
            SafeLog.w(TAG, "Failed to bind engine activity to DiscordSocialSdkInit", err)
        }
    }

    fun isSdkReady(): Boolean = BuildConfig.DISCORD_SDK_BUNDLED && !isRobolectric() && ensureLoaded()

    fun hasActivity(): Boolean = activityRef?.get() != null

    /**
     * Records the host [Activity] without loading native libraries on the main thread
     * so cold-start frame 1 stays unaffected. Native library loading & binding run lazily
     * on [Dispatchers.IO] via [ensureLoaded].
     */
    fun attachActivity(activity: Activity) {
        if (isRobolectric()) return
        activityRef = WeakReference(activity)
        if (librariesLoaded) {
            bindActivityIfNeeded()
            (DiscordPresence.backend as? SocialSdkPresenceBackend)?.onActivityReady()
        }
    }

    fun createClient(applicationId: Long): Boolean {
        if (!ensureLoaded()) return false
        return nativeCreateClient(applicationId)
    }

    fun destroyClient() {
        if (!librariesLoaded) return
        nativeDestroyClient()
    }

    fun runCallbacks() {
        if (!librariesLoaded) return
        nativeRunCallbacks()
    }

    fun clearRichPresence() {
        if (!librariesLoaded) return
        nativeClearRichPresence()
    }

    fun updateRichPresence(
        appName: String,
        details: String,
        state: String,
        largeImageUrl: String?,
        largeText: String?,
        startMs: Long,
        endMs: Long,
        callback: PresenceCallback
    ) {
        if (!librariesLoaded) {
            callback.onPresenceResult(false, "Native library not loaded")
            return
        }
        nativeUpdateRichPresence(
            appName = appName,
            details = details,
            state = state,
            largeImageUrl = largeImageUrl,
            largeText = largeText,
            startMs = startMs,
            endMs = endMs,
            callback = callback
        )
    }

    private external fun nativeCreateClient(applicationId: Long): Boolean
    private external fun nativeDestroyClient()
    private external fun nativeRunCallbacks()
    private external fun nativeClearRichPresence()
    private external fun nativeUpdateRichPresence(
        appName: String,
        details: String,
        state: String,
        largeImageUrl: String?,
        largeText: String?,
        startMs: Long,
        endMs: Long,
        callback: Any?
    )
}
