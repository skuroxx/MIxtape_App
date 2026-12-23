package com.example.player.dsp

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.audio.eq.OutputKind
import com.example.audio.eq.RouteDecision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One connected output device. [kind] is null for outputs we keep no profile for (HDMI, ...). */
data class ConnectedOutput(
    val name: String,
    val type: Int,
    val kind: OutputKind?,
    /** Stable across reconnects (see OutputSelection.keyOf): what a chosen output is remembered by. */
    val key: String = ""
) {
    /** Whether it is an output to offer for music (not a call route, the earpiece or a system-internal sink). */
    val selectable: Boolean get() = com.example.player.OutputSelection.isSelectable(type)
}

/**
 * Where the sound is going, and how we know.
 *  - [source] ANDROID_SELECTED: Android itself said which device media uses (Android 13+).
 *  - [source] INFERRED: Android did not say (older versions), so Mixtape ranked the connected outputs
 *    (USB > wired > Bluetooth > speaker). That is a best guess, not a confirmed route.
 *  - [source] ASSUMED: nothing usable was reported at all.
 */
data class RouteInfo(
    val kind: OutputKind = OutputKind.SPEAKER,
    val source: RouteDecision.Source = RouteDecision.Source.ASSUMED,
    /** Name of the device that decided the route, when known. */
    val activeDeviceName: String? = null,
    val connected: List<ConnectedOutput> = emptyList(),
    val androidVersionReportsRoute: Boolean = Build.VERSION.SDK_INT >= 33,
    /** True when the last attempt to read the route failed, so [kind] is the last known value, not a fresh one. */
    val stale: Boolean = false
)

/**
 * Knows where the sound is going (phone speaker, wired headphones, Bluetooth, USB DAC) and tells everyone who cares
 * when it changes. Process-wide, so EQ profile switching keeps working when the UI is gone. The decision itself is
 * [RouteDecision] (pure Java, unit-tested); this class only gathers the facts from Android.
 */
object OutputRouter {
    private val _route = MutableStateFlow(RouteInfo())
    val route: StateFlow<RouteInfo> = _route.asStateFlow()

    private val _kind = MutableStateFlow(OutputKind.SPEAKER)
    /** Just the kind, for code that only needs to pick a profile. Mirrors [route]. */
    val kind: StateFlow<OutputKind> = _kind.asStateFlow()

    private val _deviceNames = MutableStateFlow<List<String>>(emptyList())
    /** Names of the connected outputs of the active kind (kept for older callers; [route] has everything). */
    val deviceNames: StateFlow<List<String>> = _deviceNames.asStateFlow()

    private var audioManager: AudioManager? = null

    private val main = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { refresh() }

    /**
     * Android applies a route change a moment AFTER it reports the device event, so reading the route inside the
     * callback can return the old route and leave it stale until the next event (which may never come). Each trigger
     * therefore reads the route now and again shortly after, so the last read sees the settled state.
     */
    private val RECHECK_DELAYS_MS = longArrayOf(0L, 350L, 1200L)

    @Synchronized
    fun start(context: Context) {
        if (audioManager != null) return
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = am
        refresh()
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = requestRefresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = requestRefresh()
        }, main)
    }

    /** Re-reads the route now and again shortly after. Safe to call from any thread, and cheap. No-op before [start]. */
    fun requestRefresh() {
        if (audioManager == null) return
        main.removeCallbacks(refreshRunnable) // drop reads still queued from an earlier trigger
        for (delay in RECHECK_DELAYS_MS) {
            if (delay == 0L) main.post(refreshRunnable) else main.postDelayed(refreshRunnable, delay)
        }
    }

    private fun kindOf(type: Int): OutputKind? = RouteDecision.kindOf(type)?.let { OutputKind.fromKey(it) }

    private fun refresh() {
        val am = audioManager ?: return
        try {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
            val connected = outputs.map {
                ConnectedOutput(
                    it.productName?.toString().orEmpty().ifBlank { "Unnamed device" },
                    it.type,
                    kindOf(it.type),
                    com.example.player.outputKeyOf(it)
                )
            }
            val reports = Build.VERSION.SDK_INT >= 33
            var androidTypes: IntArray? = null
            if (reports) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                androidTypes = am.getAudioDevicesForAttributes(attrs).map { it.type }.toIntArray()
            }
            val decision = RouteDecision.decide(reports, androidTypes, connected.map { it.type }.toIntArray())
            val kind = OutputKind.fromKey(decision.kind)
            val activeName = connected.firstOrNull { it.type == decision.activeType }?.name
            _route.value = RouteInfo(kind, decision.source, activeName, connected, reports)
            _kind.value = kind
            _deviceNames.value = connected.filter { it.kind == kind }.map { it.name }.distinct()
        } catch (_: Exception) {
            // Routing info is a convenience; never let it break playback. Keep the last known route but say it is
            // not fresh, so the diagnostics do not present an old guess as current.
            _route.update { it.copy(stale = true) }
        }
    }
}
