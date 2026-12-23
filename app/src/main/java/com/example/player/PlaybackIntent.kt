package com.example.player

/** What the listener wants to hear right now, as opposed to what the player is momentarily doing. */
enum class PlaybackIntent { PLAYING, PAUSED, STOPPED }

internal object PlaybackIntentPolicy {
    /**
     * STOPPED: nothing is loaded. PLAYING: the player wants to play, even while it is buffering or backing off after an
     * error (ExoPlayer keeps playWhenReady through both). PAUSED: the user, a headset or audio focus paused it.
     */
    fun resolve(hasTrack: Boolean, playWhenReady: Boolean): PlaybackIntent = when {
        !hasTrack -> PlaybackIntent.STOPPED
        playWhenReady -> PlaybackIntent.PLAYING
        else -> PlaybackIntent.PAUSED
    }
}

/** The quiet "why is it buffering" line shown while an automatic retry is in progress. */
internal object RetryStatus {
    fun message(attempt: Int, maxAttempts: Int, waitingForNetwork: Boolean): String {
        val max = maxAttempts.coerceAtLeast(1)
        val n = attempt.coerceIn(1, max)
        return if (waitingForNetwork) "Waiting for connection, attempt $n of $max" else "Reconnecting, attempt $n of $max"
    }
}

/** Settings > Playback > "Prefetch on mobile data". Only matters while the active network is metered. */
enum class PrefetchDataPolicy(val label: String) {
    ALWAYS("Always"),
    SMALLER_LOOKAHEAD("Smaller lookahead"),
    WIFI_ONLY("Wi-Fi only");

    companion object {
        val labels: List<String> = values().map { it.label }
        fun fromLabel(label: String?): PrefetchDataPolicy = values().firstOrNull { it.label == label } ?: SMALLER_LOOKAHEAD
    }
}

internal object PrefetchPolicyRules {
    /** Audio bytes warmed for the next song on mobile data in [PrefetchDataPolicy.SMALLER_LOOKAHEAD] mode. */
    const val REDUCED_WARM_BYTES = 256L * 1024L

    /** Preloading the next song (gapless). Songs already on the device cost no data, so they are always allowed. */
    fun allowsNextPrefetch(policy: PrefetchDataPolicy, metered: Boolean, nextIsLocal: Boolean): Boolean =
        nextIsLocal || !metered || policy != PrefetchDataPolicy.WIFI_ONLY

    /** Resolving the song after the next one, so quick skips stay instant. */
    fun allowsLookaheadResolve(policy: PrefetchDataPolicy, metered: Boolean): Boolean =
        !metered || policy == PrefetchDataPolicy.ALWAYS

    fun warmByteCap(policy: PrefetchDataPolicy, metered: Boolean): Long =
        if (metered && policy == PrefetchDataPolicy.SMALLER_LOOKAHEAD) REDUCED_WARM_BYTES else Long.MAX_VALUE
}
