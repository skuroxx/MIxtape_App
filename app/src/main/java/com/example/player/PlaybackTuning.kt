package com.example.player

import android.content.Context

/** Playback knobs that the service (ExoPlayer load control, cache, session) reads live, set from Settings. */
object PlaybackTuning {
    /** How much audio must be buffered before a song starts, in ms. Values under ~1 s mean "start as soon as possible". */
    @Volatile
    var startBufferMs: Int = 0

    /** Disk cache size. Applied when the cache is created (next app start) because SimpleCache can't be resized live. */
    @Volatile
    var cacheLimitBytes: Long = 512L * 1024 * 1024

    /** false = Settings > "Background playback" is off: music pauses when the app is left. (Swiping the app away from Recents always stops it.) */
    @Volatile
    var backgroundPlayback: Boolean = true

    /** Hi-res (32-bit float) audio output. Needs a new player, so it is read when the service starts. */
    @Volatile
    var floatOutput: Boolean = false

    /**
     * What the running service built its players with. [floatOutput] is the choice wanted NOW (it follows the settings
     * and Original quality live); this is the choice the players actually use. It is captured once when the service
     * starts, so both decks always agree and a change needs a restart (swapping the audio sink under a playing deck is
     * not safe). Null = no service / player has been started in this process yet.
     */
    @Volatile
    var activeFloatOutput: Boolean? = null
        private set

    /** Called when the playback service starts, after [restore]. */
    fun beginPlayerLifetime() {
        activeFloatOutput = floatOutput
    }

    /** Called when the playback service is destroyed. */
    fun endPlayerLifetime() {
        activeFloatOutput = null
    }

    /** Settings > "Resume after calls & interruptions": playback continues by itself once a call / alarm ends. */
    @Volatile
    var resumeAfterInterruption: Boolean = true

    private const val PREFS = "mixtape_tuning"

    /** Reads what the service needs *synchronously* at start-up, before DataStore has answered. */
    fun restore(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cacheLimitBytes = p.getLong("cache_bytes", cacheLimitBytes)
        backgroundPlayback = p.getBoolean("bg_playback", true)
        floatOutput = p.getBoolean("float_output", false)
        // Always on now (the setting was removed); an old stored "off" must not keep a call from resuming.
        resumeAfterInterruption = true
    }

    fun persistResumeAfterInterruption(context: Context, enabled: Boolean) {
        resumeAfterInterruption = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("resume_after_interruption", enabled).apply()
    }

    /** Mirrors the settings that must be known synchronously the next time the process starts. */
    fun persist(context: Context, cacheGb: Float, backgroundPlayback: Boolean, floatOutput: Boolean) {
        this.floatOutput = floatOutput
        cacheLimitBytes = (cacheGb.coerceIn(0.25f, 10f) * 1024f * 1024f * 1024f).toLong()
        this.backgroundPlayback = backgroundPlayback
        AudioCache.onCacheLimitChanged()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("cache_bytes", cacheLimitBytes)
            .putBoolean("bg_playback", backgroundPlayback)
            .putBoolean("float_output", floatOutput)
            .apply()
    }
}
