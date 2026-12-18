package com.example.integrations.discord

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.BuildConfig
import com.example.security.SafeLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Login-free Discord Rich Presence using the official Discord Social SDK (`discord_partner_sdk.aar`).
 * Communicates directly with the installed Discord Android app (`com.discord`) over local RPC
 * without OAuth sign-in or user tokens, keeping all native IPC / callback ticks on [Dispatchers.IO].
 */
class SocialSdkPresenceBackend(
    private val context: Context,
    private val applicationId: Long = BuildConfig.DISCORD_APPLICATION_ID.trim().toLongOrNull() ?: 0L
) : PresenceBackend {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(DiscordLinkState.DISCONNECTED)
    override val state: StateFlow<DiscordLinkState> = _state.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    override val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    @Volatile
    private var clientCreated = false

    @Volatile
    private var wantConnected = false

    @Volatile
    private var pendingPresence: PresenceData? = null

    private var callbackPumpJob: Job? = null

    fun isDiscordAppInstalled(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(
                DISCORD_PACKAGE,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(DISCORD_PACKAGE, 0)
        }
        true
    }.getOrDefault(false)

    fun isSdkBundled(): Boolean = SocialSdkNativeBridge.isSdkReady()

    override val isAvailable: Boolean
        get() = applicationId > 0L && isSdkBundled() && isDiscordAppInstalled()

    override fun connect() {
        wantConnected = true
        if (!isAvailable) {
            _state.value = if (applicationId <= 0L || !isSdkBundled()) {
                DiscordLinkState.UNAVAILABLE
            } else {
                DiscordLinkState.DISCONNECTED
            }
            _statusMessage.value = when {
                !BuildConfig.DISCORD_SDK_BUNDLED -> "Optional Discord Social SDK is not bundled in this build."
                applicationId <= 0L -> "Missing DISCORD_APPLICATION_ID."
                !isSdkBundled() -> "Discord Social SDK native library unavailable."
                !isDiscordAppInstalled() -> "Install the Discord app to use login-free Rich Presence."
                else -> null
            }
            return
        }
        if (!SocialSdkNativeBridge.hasActivity()) {
            _state.value = DiscordLinkState.CONNECTING
            _statusMessage.value = "Waiting for Mixtape UI to bind Discord app RPC…"
            return
        }
        if (clientCreated) {
            _state.value = DiscordLinkState.CONNECTED
            return
        }
        _state.value = DiscordLinkState.CONNECTING
        _statusMessage.value = "Connecting to Discord app…"

        scope.launch {
            startInternal()
            pendingPresence?.let { pushInternal(it) }
        }
    }

    internal fun onActivityReady() {
        if (!wantConnected || !isAvailable) return
        if (!clientCreated) {
            connect()
        } else {
            pendingPresence?.let { data ->
                scope.launch { pushInternal(data) }
            }
        }
    }

    override fun disconnect() {
        wantConnected = false
        pendingPresence = null
        callbackPumpJob?.cancel()
        callbackPumpJob = null
        val hadClient = clientCreated
        clientCreated = false
        if (hadClient) {
            scope.launch {
                runCatching { SocialSdkNativeBridge.destroyClient() }
            }
        }
        _state.value = DiscordLinkState.DISCONNECTED
        _statusMessage.value = null
    }

    override fun update(data: PresenceData?) {
        pendingPresence = data
        if (!isAvailable) return
        if (data != null) {
            wantConnected = true
        }
        if (!SocialSdkNativeBridge.hasActivity()) return
        scope.launch {
            if (!clientCreated && data != null) {
                startInternal()
            }
            if (!clientCreated) return@launch
            if (data == null) {
                runCatching { SocialSdkNativeBridge.clearRichPresence() }
            } else {
                pushInternal(data)
            }
        }
    }

    @Synchronized
    private fun startInternal() {
        if (clientCreated || !isAvailable || !SocialSdkNativeBridge.hasActivity()) return
        runCatching {
            val created = SocialSdkNativeBridge.createClient(applicationId)
            if (!created) {
                _state.value = DiscordLinkState.ERROR
                _statusMessage.value = "Unable to initialize Discord Social SDK client."
                return
            }
            clientCreated = true
            _state.value = DiscordLinkState.CONNECTED
            _statusMessage.value = "Connected via Discord app (no sign-in required)"
            callbackPumpJob?.cancel()
            callbackPumpJob = scope.launch {
                while (isActive && clientCreated) {
                    runCatching { SocialSdkNativeBridge.runCallbacks() }
                    delay(CALLBACK_TICK_MS)
                }
            }
        }.onFailure { err ->
            SafeLog.w(TAG, "Discord Social SDK local RPC failed to start", err)
            _state.value = DiscordLinkState.ERROR
            _statusMessage.value = err.message ?: "Unable to connect to Discord app"
        }
    }

    private fun pushInternal(data: PresenceData) {
        if (!clientCreated) return
        SocialSdkNativeBridge.updateRichPresence(
            appName = APP_NAME,
            details = data.details.take(MAX_STR),
            state = data.state.take(MAX_STR),
            largeImageUrl = data.coverUrl,
            largeText = data.album?.take(MAX_STR),
            startMs = data.startMs ?: 0L,
            endMs = data.endMs ?: 0L
        ) { success, error ->
            if (success) {
                _state.value = DiscordLinkState.CONNECTED
                _statusMessage.value = "Connected via Discord app (no sign-in required)"
            } else if (!error.isNullOrBlank()) {
                SafeLog.w(TAG, "UpdateRichPresence returned: $error")
                _statusMessage.value = error.take(120)
            }
        }
    }

    private companion object {
        private const val TAG = "DiscordSocialSdk"
        private const val DISCORD_PACKAGE = "com.discord"
        private const val APP_NAME = "Mixtape"
        private const val MAX_STR = 128
        private const val CALLBACK_TICK_MS = 250L
    }
}
