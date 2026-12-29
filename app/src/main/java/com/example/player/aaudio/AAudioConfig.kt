package com.example.player.aaudio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The experimental "Direct AAudio output" switches, and what the stream is really doing. */
object AAudioConfig {
    private var prefs: SharedPreferences? = null
    private var enabledState by mutableStateOf(false)
    private var exclusiveState by mutableStateOf(true)

    @Volatile var enabled = false
        private set
    @Volatile var exclusive = true
        private set

    /** Shown in Settings: the open stream, or why Android's normal output is in use. */
    var status by mutableStateOf("Not playing through AAudio")
        private set

    private val modeFlow = MutableStateFlow<String?>(null)

    /** Lets the player move ReplayGain out of the DSP while AAudio is in use. */
    val modeState: StateFlow<String?> = modeFlow.asStateFlow()

    /** Non-null while samples are going to AAudio: "exclusive" or "shared". */
    val activeMode: String? get() = modeFlow.value

    val enabledForUi: Boolean get() = enabledState
    val exclusiveForUi: Boolean get() = exclusiveState

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences("aaudio_output", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("enabled", false)
        exclusive = p.getBoolean("exclusive", true)
        enabledState = enabled
        exclusiveState = exclusive
    }

    fun set(enabled: Boolean, exclusive: Boolean) {
        this.enabled = enabled
        this.exclusive = exclusive
        enabledState = enabled
        exclusiveState = exclusive
        prefs?.edit()?.putBoolean("enabled", enabled)?.putBoolean("exclusive", exclusive)?.apply()
        if (!enabled) status = "Off. Takes effect at the next pause, seek or song."
    }

    internal fun report(text: String, mode: String?) {
        status = text
        modeFlow.value = mode
    }
}
