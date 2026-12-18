package com.example.player.usb

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Live settings and status for [UsbDirectAudioSink]. The view model pushes the settings; the sink reads them. */
object UsbDirectConfig {
    const val MIN_BUFFER_MS = 40
    const val MAX_BUFFER_MS = 480
    const val STEP_BUFFER_MS = 40
    const val DEFAULT_BUFFER_MS = 80

    @Volatile var enabled: Boolean = false
    @Volatile var bufferMs: Int = DEFAULT_BUFFER_MS
    /** true = send full-scale audio and leave volume to the DAC. false (default) = scale by the system media volume. */
    @Volatile var fixedVolume: Boolean = false

    private val _streaming = MutableStateFlow(false)
    /** [streaming] as a flow, so gain code can re-derive who applies ReplayGain / preamp when the output goes direct. */
    val streamingState: StateFlow<Boolean> = _streaming.asStateFlow()

    /** True while PCM is going straight to the DAC (so the signal path must not claim Android's mixer). */
    var streaming: Boolean
        get() = _streaming.value
        internal set(value) { _streaming.value = value }

    /**
     * Linear software gain the sink applies to the PCM right now (1 = samples untouched). Anything below 1 means the
     * stream is NOT bit-exact, whatever mode is selected. Debug / diagnostics only.
     */
    @Volatile var softwareGain: Float = 1f
        internal set

    /** Format of the PCM currently going to the DAC (the DSP front stage never sees it in direct mode). */
    @Volatile var streamRate: Int = 0
        internal set
    @Volatile var streamEncoding: Int = 0
        internal set

    private val _status = MutableStateFlow("Off")
    /** One line for Settings and the signal path: what the direct output is doing, or why it fell back. */
    val status: StateFlow<String> = _status.asStateFlow()

    internal fun report(line: String) { _status.value = line }

    fun normalizeBufferMs(value: Int): Int =
        (value.coerceIn(MIN_BUFFER_MS, MAX_BUFFER_MS) + STEP_BUFFER_MS / 2) / STEP_BUFFER_MS * STEP_BUFFER_MS

    /** Only one sink may hold the DAC. Guarded by [claimLock]. */
    internal val claimLock = Any()
    internal var claimOwner: UsbDirectAudioSink? = null
}
