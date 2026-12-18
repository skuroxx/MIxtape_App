package com.example.player

/**
 * Coordinates 2-ahead track warm-up marker state (`warmSongAfter`) so cancelled, failed, or shifted
 * warm-ahead tasks clear the stale marker instead of blocking future warm-ups of the same track.
 */
internal class WarmAheadTracker {
    @Volatile
    var lastWarmAheadId: String? = null
        private set

    fun tryBegin(trackId: String): Boolean {
        if (trackId.isBlank() || trackId == lastWarmAheadId) return false
        lastWarmAheadId = trackId
        return true
    }

    fun clearIfMatches(trackId: String) {
        if (lastWarmAheadId == trackId) lastWarmAheadId = null
    }

    fun reset() {
        lastWarmAheadId = null
    }
}
