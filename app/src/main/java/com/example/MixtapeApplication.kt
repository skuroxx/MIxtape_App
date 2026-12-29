package com.example

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.diagnostics.AppLog
import com.example.diagnostics.AppVisibility
import com.example.diagnostics.Diagnostics
import com.example.diagnostics.SentryReporting
import com.example.net.NetworkResilience
import com.example.ui.theme.DevicePerformanceTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Custom [Application] providing a single tuned Coil [ImageLoader] and deferred off-main-thread
 * initialization for non-critical subsystems after the first frame renders.
 */
class MixtapeApplication : Application(), ImageLoaderFactory {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Content providers (AndroidX startup, profile installer) are created before onCreate(). Installing here
        // means failures in that earlier phase are recorded too. The previous session's marker is read before this
        // session overwrites it; the exit-history query runs on its own thread, off the startup path.
        Diagnostics.install(this)
        StartupTrail.begin(this)
        StartupTrail.mark("app.attach")
    }

    override fun onCreate() {
        super.onCreate()
        StartupTrail.mark("app.onCreate.start")
        // After Diagnostics: Sentry's crash handler chains to the recorder installed there.
        step("Sentry") { SentryReporting.start(this) }
        step("AppVisibility") { AppVisibility.install(this) }
        step("DoP") { com.example.playback.dsd.Dop.init(this) }
        step("AAudioConfig") { com.example.player.aaudio.AAudioConfig.init(this) }
        step("PlaybackExtras") { com.example.player.PlaybackExtras.init(this) }
        startupScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(8_000L) // never competes with startup
            com.example.net.InstallCounter.ping(applicationContext)
        }
        // Keep Application.onCreate() lean: no Keystore/SharedPreferences or network client init on main thread.
        com.example.player.PlaybackDiagnostics.eventSink = { line ->
            startupScope.launch { PlaybackEventLog.append(applicationContext, line) }
        }
        startupScope.launch {
            // a start with a saved session means the previous process ended; Diagnostics recorded why
            val saved = com.example.player.PlaybackSessionStore(applicationContext).load()
            com.example.player.PlaybackDiagnostics.recordLifecycle(
                "process_created lastTrack=${saved?.current?.trackId} posMs=${saved?.positionMs} " +
                    "intent=${saved?.resumeIntent} ageMs=${saved?.let { System.currentTimeMillis() - it.savedAtEpochMs }}"
            )
        }
        runCatching { com.example.player.SmartCache.start(this) }
        StartupTrail.mark("app.onCreate.end")
    }

    override fun newImageLoader(): ImageLoader {
        val isLowRam = DevicePerformanceTier.isLowRamDevice(this)
        val memPercent = if (isLowRam) 0.14 else 0.18
        val diskBytes = if (isLowRam) 64L * 1024L * 1024L else 200L * 1024L * 1024L
        return ImageLoader.Builder(this)
            .okHttpClient { NetworkResilience.apiClient(callTimeoutSec = 15) }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(memPercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizeBytes(diskBytes)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        private val deferredInitStarted = AtomicBoolean(false)
        private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** A failed optional startup step is logged to disk (AppLog) instead of vanishing, and never reaches startup. */
        private inline fun step(name: String, block: () -> Unit) {
            runCatching(block).onFailure { AppLog.e("MixtapeStartup", "$name unavailable", it) }
        }

        /**
         * Defers non-critical initialization (`DiscordPresence`, `SponsorBlockClient`,
         * `YouTubeAccountSession`, `BotGuardTokenGenerator`, `WarmAheadTracker`, and device capability probing)
         * onto [Dispatchers.IO] after the first frame renders.
         */
        fun runDeferredStartup(context: Context) {
            if (!deferredInitStarted.compareAndSet(false, true)) return
            val app = context.applicationContext
            startupScope.launch {
                step("Discord prefs cleanup") {
                    app.deleteSharedPreferences("discord_rpc_prefs")
                    // a Discord user token is no longer stored or used: wipe any saved by an earlier build
                    app.deleteSharedPreferences("mixtape_discord_vault")
                    runCatching { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("mixtape_discord_vault_key") }
                }
                step("Discord presence") {
                    com.example.integrations.discord.DiscordPresence.selectBestBackend(app)
                }
                step("YouTube session") { com.example.account.YouTubeAccountSession.get(app) }
                step("Device capabilities") { DevicePerformanceTier.capabilities(app) }
                step("Canvas credentials") { com.example.canvas.CanvasServices.credentials(app) }
                // Warm classloading of non-critical playback helpers off the main thread.
                step("SponsorBlock") { com.example.player.SponsorBlockClient }
                step("WarmAheadTracker") { com.example.player.WarmAheadTracker() }
                step("BotGuard") { com.example.data.music.potoken.BotGuardTokenGenerator::class.java }
                step("Update worker") { com.example.update.UpdateWorker.schedulePeriodic(app) }
                step("Release alerts") { com.example.update.ReleaseAlerts.schedule(app) }
                step("Launch update check") { com.example.update.UpdateManager.get(app).checkForUpdatesAsync(manual = false) }
            }
        }
    }
}
