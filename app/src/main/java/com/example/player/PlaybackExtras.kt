package com.example.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Crossfeed, mono, balance and the two network helpers. The sound ones are off by default. */
object PlaybackExtras {
    data class Values(
        val crossfeed: Boolean = false,
        val mono: Boolean = false,
        /** -1 = left only, 0 = centre, 1 = right only. */
        val balance: Float = 0f,
        val weakNetworkFallback: Boolean = true,
        val deepPreload: Boolean = true
    )

    private var prefs: SharedPreferences? = null
    private var state by mutableStateOf(Values())

    /** Read by the audio thread, which must not touch Compose state. */
    @Volatile
    var current = Values()
        private set

    val values: Values get() = state

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences("playback_extras", Context.MODE_PRIVATE)
        prefs = p
        current = Values(
            p.getBoolean("crossfeed", false), p.getBoolean("mono", false), p.getFloat("balance", 0f),
            p.getBoolean("weak_network", true), p.getBoolean("deep_preload", true)
        )
        state = current
    }

    fun set(values: Values) {
        current = values
        state = values
        prefs?.edit()
            ?.putBoolean("crossfeed", values.crossfeed)?.putBoolean("mono", values.mono)
            ?.putFloat("balance", values.balance)?.putBoolean("weak_network", values.weakNetworkFallback)
            ?.putBoolean("deep_preload", values.deepPreload)?.apply()
    }
}
