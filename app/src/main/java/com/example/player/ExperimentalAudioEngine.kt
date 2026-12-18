package com.example.player

import android.content.Context
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.model.ExperimentalSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide coordinator for Settings -> Experimental Features:
 * - Fluid Stereo: 3D Fluid (sensor-free flowing surround, default) or Tilt Motion ([FluidStereoController]),
 *   both rendered by [ExperimentalAudioProcessor]
 * - 3D Spatial Audio (Hybrid in-app 3D Binaural PCM DSP + Android 13+ system Spatializer)
 * - Skull Crusher (Live Extreme Bass + Crisp Vocals & Instruments PCM DSP + optional BassBoost assist)
 *
 * Each feature runs independently and can be toggled without affecting the others.
 */
object ExperimentalAudioEngine {

    sealed interface Event {
        data class SpatialAutoDisabled(val message: String) : Event
    }

    private val _config = MutableStateFlow(ExperimentalSettings())
    val config: StateFlow<ExperimentalSettings> = _config.asStateFlow()

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 8)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    /** Target stereo pan in [-1f..1f] (-1 = left, 0 = center, +1 = right), read by [ExperimentalAudioProcessor]. */
    @Volatile
    var fluidStereoPan: Float = 0f
        internal set

    /**
     * Current 3D Fluid azimuth in radians (0 = straight ahead, + = to the right), written by the audio thread
     * and read by the Settings visualiser. [fluidOrbitUpdatedNanos] tells the UI whether audio is flowing.
     */
    @Volatile
    var fluidOrbitAzimuth: Float = 0f
        internal set

    @Volatile
    var fluidOrbitUpdatedNanos: Long = 0L
        internal set

    fun update(settings: ExperimentalSettings) {
        _config.value = settings
    }

    class Binder(private val context: Context, initialPlayer: ExoPlayer) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var player: ExoPlayer = initialPlayer
        private val fluidStereoController = FluidStereoController(context) { pan ->
            fluidStereoPan = pan
        }
        private val spatialController = SpatialAudioController(context) { reason ->
            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
            _events.tryEmit(Event.SpatialAutoDisabled(reason))
        }
        private val skullCrusher = SkullCrusherController()
        /** One entry per deck (two while crossfading): the bass assist must exist on every deck that can be heard. */
        private val ledger = SessionLedger()
        private val deckListeners = HashMap<ExoPlayer, Player.Listener>()
        private var isPlaying: Boolean = false
        private var lastSpatialEnabled: Boolean? = null

        private val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                applyFluidStereo(_config.value)
            }

        }

        /** Idempotent. Call as soon as a deck exists so the standby deck is configured before it is audible. */
        fun attachDeck(deck: ExoPlayer) {
            if (deckListeners.containsKey(deck)) return
            val l = object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    ledger.attach(deck, audioSessionId)
                    applySkullCrusher(_config.value)
                }
            }
            deckListeners[deck] = l
            deck.addListener(l)
            ledger.attach(deck, deck.audioSessionId)
            applySkullCrusher(_config.value)
        }

        /** The deck is being released: withdraw its session. A session another deck still uses keeps its request. */
        fun detachDeck(deck: ExoPlayer) {
            deckListeners.remove(deck)?.let { runCatching { deck.removeListener(it) } }
            ledger.detach(deck)
            applySkullCrusher(_config.value)
        }

        init {
            player.addListener(playerListener)
            attachDeck(player)
            isPlaying = player.isPlaying

            scope.launch {
                config.collect { cfg ->
                    applyFluidStereo(cfg)
                    if (lastSpatialEnabled != cfg.isSpatialAudioActive) {
                        lastSpatialEnabled = cfg.isSpatialAudioActive
                        applySpatial(cfg)
                    }
                    applySkullCrusher(cfg)
                }
            }
        }

        /** Moves spatial/DSP session bindings cleanly when dual-deck crossfade swaps the active ExoPlayer. */
        fun rebindPlayer(newPlayer: ExoPlayer) {
            if (newPlayer === player) return
            runCatching { player.removeListener(playerListener) }
            player = newPlayer
            player.addListener(playerListener)
            attachDeck(newPlayer)
            isPlaying = player.isPlaying
            val cfg = _config.value
            applyFluidStereo(cfg)
            applySpatial(cfg)
            applySkullCrusher(cfg)
        }

        private fun applyFluidStereo(cfg: ExperimentalSettings) {
            fluidStereoController.updateState(
                // The rotation sensor is only used by Tilt Motion; 3D Fluid never touches it.
                enabled = cfg.isFluidTiltActive,
                isPlaying = isPlaying,
                intensity = cfg.fluidStereoIntensity
            )
        }

        private fun applySpatial(cfg: ExperimentalSettings) {
            val result = spatialController.apply(player, cfg.isSpatialAudioActive)
            if (cfg.isSpatialAudioActive && result is SpatialAudioController.SupportResult.Unsupported) {
                lastSpatialEnabled = false
                _events.tryEmit(Event.SpatialAutoDisabled(result.reason))
            }
        }

        private fun applySkullCrusher(cfg: ExperimentalSettings) {
            skullCrusher.apply(
                audioSessionIds = ledger.sessions(),
                enabled = cfg.isSkullCrusherActive,
                bassLevel = cfg.skullCrusherBassLevel
            )
        }

        fun release() {
            scope.cancel()
            runCatching { player.removeListener(playerListener) }
            fluidStereoController.release()
            fluidStereoPan = 0f
            spatialController.release()
            for ((deck, l) in deckListeners.toList()) runCatching { deck.removeListener(l) }
            deckListeners.clear()
            skullCrusher.release()
        }
    }
}
