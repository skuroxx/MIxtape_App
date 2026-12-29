package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.PulseTubeApp
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.MixtapeCobalt
import com.example.ui.theme.PresetPalettes
import com.example.ui.theme.PulseTubeTheme
import com.example.ui.theme.rememberActiveAlbumColorCoordinator
import com.example.viewmodel.PulseViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openUpdateRequests = kotlinx.coroutines.flow.MutableStateFlow(0)

    override fun onStart() {
        super.onStart()
        com.example.integrations.discord.SocialSdkNativeBridge.attachActivity(this)
        com.example.update.UpdateManager.get(applicationContext).refreshInstallPermission()
        // Only refresh stale URLs synchronously on warm resume when controller is already initialized;
        // cold start avoids constructing MediaController/DB synchronously before frame 1.
        if (com.example.player.PulseServices.hasController()) {
            com.example.player.PulseServices.playerController(application).onAppForegrounded()
        }
    }

    override fun onStop() {
        super.onStop()
        // The log writer batches; flush so lines logged just before backgrounding are not lost to a later kill.
        com.example.diagnostics.AppLog.flushAsync()
        if (com.example.player.PulseServices.hasController()) {
            val controller = com.example.player.PulseServices.playerController(application)
            controller.persistSessionNow()
            if (!isChangingConfigurations) {
                controller.onAppBackgrounded()
            }
        }
    }

    /** "Open with Mixtape" on a .flac / .mp3 / ... in a file manager or browser downloads. */
    private fun playSharedAudio(intent: android.content.Intent?) {
        val view = intent?.takeIf { it.action == android.content.Intent.ACTION_VIEW } ?: return
        val uri = view.data ?: return
        // Not an audio file (for example the Discord OAuth redirect, which also arrives as ACTION_VIEW): leave the
        // current playback alone.
        if (!isSharedAudioScheme(uri.scheme)) return
        // handled once: a rotation / recreate must not restart the song
        view.action = null
        val vm = androidx.lifecycle.ViewModelProvider(this)[PulseViewModel::class.java]
        lifecycleScope.launch {
            val track = com.example.data.local.LocalMusic.trackFromUri(applicationContext, uri)
            vm.playTrack(track)
        }
    }

    private fun handleUpdateIntent(intent: android.content.Intent?) {
        if (intent == null) return
        val wantsUpdate = intent.action == com.example.update.UpdateNotificationManager.ACTION_OPEN_UPDATE ||
            intent.getBooleanExtra(com.example.update.UpdateNotificationManager.EXTRA_OPEN_UPDATE, false)
        if (wantsUpdate) {
            intent.removeExtra(com.example.update.UpdateNotificationManager.EXTRA_OPEN_UPDATE)
            if (intent.action == com.example.update.UpdateNotificationManager.ACTION_OPEN_UPDATE) {
                intent.action = null
            }
            openUpdateRequests.value = openUpdateRequests.value + 1
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        playSharedAudio(intent)
        handleUpdateIntent(intent)
    }

    /** Marks the session as ended on purpose; `isFinishing` excludes configuration changes (session still alive). */
    override fun onDestroy() {
        if (isFinishing) com.example.diagnostics.Diagnostics.markCleanShutdown(this)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupTrail.mark("activity.onCreate.start")
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.example.integrations.discord.SocialSdkNativeBridge.attachActivity(this)
        if (savedInstanceState == null) playSharedAudio(intent)
        handleUpdateIntent(intent)
        setContent {
            val openUpdateTick by openUpdateRequests.collectAsStateWithLifecycle()
            val viewModel: PulseViewModel = viewModel()
            val settings by viewModel.userSettings.collectAsStateWithLifecycle()
            val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()

            // Defer non-critical integrations & warmups until after the first frame is ready.
            LaunchedEffect(settingsLoaded) {
                if (settingsLoaded) {
                    MixtapeApplication.runDeferredStartup(applicationContext)
                }
            }

            // Only the current song's cover (not the 100 ms position tick) drives the app colour.
            val cover by remember(viewModel) {
                viewModel.stablePlaybackState
                    .map { s ->
                        s.currentTrack?.let {
                            com.example.data.model.ArtworkRegistry.peekUrl(it) to it.videoId
                        }
                    }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = null)
            val palettePrimary = remember(settings.selectedPalette) {
                if (settings.selectedPalette == "Electric Carmine") Color(0xFFFF0000)
                else (PresetPalettes[settings.selectedPalette] ?: MixtapeCobalt)
            }
            // Authoritative single album-colour coordinator: extracts once off-thread per canonical artwork,
            // skips MaterialTheme rebuilds when colour barely changes, and isolates animations to draw phase.
            val (albumColorState, settledAccent) = rememberActiveAlbumColorCoordinator(
                artworkUrl = cover?.first,
                trackId = cover?.second,
                enabled = settings.albumArtExtractionEnabled,
                fallbackColor = palettePrimary
            )
            val isMaterial3Ui = com.example.ui.theme.isMaterial3UiTheme(settings.uiTheme)

            PulseTubeTheme(
                themeMode = settings.themeMode,
                paletteName = settings.selectedPalette,
                useBoldFonts = settings.useBoldFonts,
                songAccent = settledAccent,
                material3Ui = isMaterial3Ui
            ) {
                // Hold the first frame until the saved settings are read: no flash of default theme / "enter your name".
                if (settingsLoaded) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalAlbumColorState provides albumColorState,
                        com.example.ui.theme.LocalLightweightEffects provides settings.lightweightEffects,
                        com.example.ui.theme.LocalSolidMaterial provides (!settings.iosTranslucentMaterial || settings.lightweightEffects || isMaterial3Ui),
                        com.example.ui.theme.LocalFloatingDock provides (settings.floatingDockNavigation && !isMaterial3Ui),
                        com.example.ui.theme.LocalSquircleMiniPlayer provides settings.miniPlayerSquircle,
                        com.example.ui.theme.LocalMiniEdgeArt provides settings.miniPlayerEdgeArt,
                        com.example.ui.theme.LocalMiniSeekStyle provides com.example.data.model.MiniSeekStyle.from(settings.miniSeekStyle),
                        com.example.ui.theme.LocalTactileHaptics provides settings.tactileHapticsEnabled,
                        com.example.ui.theme.LocalMaterial3Ui provides isMaterial3Ui,
                        com.example.ui.theme.LocalLyricsTextStyle provides settings.lyricsTextStyle,
                        com.example.ui.theme.LocalMiniPlayerSwipeSkip provides settings.miniPlayerSwipeSkip,
                        com.example.ui.theme.LocalMiniPlayerCoverLyrics provides settings.miniPlayerCoverOpensLyrics,
                        com.example.ui.theme.LocalArtworkResolutionPx provides com.example.ui.theme.artworkResolutionPx(settings.artworkResolution)
                    ) {
                        PulseTubeApp(viewModel = viewModel, openUpdateEvent = openUpdateTick)
                    }
                } else {
                    Box(Modifier.fillMaxSize().background(Color.Black))
                }
            }
        }
        StartupTrail.mark("activity.content.set")
        // First drawn frame: a death between content.set and here points at first composition (theme, mini player).
        runCatching {
            window.decorView.viewTreeObserver.addOnPreDrawListener(
                object : android.view.ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        runCatching { window.decorView.viewTreeObserver.removeOnPreDrawListener(this) }
                        StartupTrail.mark("activity.firstFrame")
                        return true
                    }
                },
            )
        }
    }
}
