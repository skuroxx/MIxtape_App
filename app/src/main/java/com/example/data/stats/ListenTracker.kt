package com.example.data.stats

import android.app.Application
import android.os.SystemClock
import com.example.data.innertube.InnerTubeRepository
import com.example.data.local.CachedTrackEntity
import com.example.data.local.ListenEntity
import com.example.data.local.PreferencesRepository
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.sync.YtLibrarySync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Time window of the Listening Stats screen. [ALL] keeps using the lifetime play counts. */
enum class StatsPeriod(val label: String, private val days: Long) {
    WEEK("7 days", 7), MONTH("30 days", 30), YEAR("Year", 365), ALL("All time", 0);

    fun sinceMs(now: Long): Long = if (days == 0L) 0L else now - days * 86_400_000L
}

/**
 * Turns playback samples into "qualified listens": a song counts after it genuinely played for
 * max(30 s, min(50% of its length, 4 min)), 90 s when its length is unknown (Last.fm convention).
 * Only real elapsed play time counts, so pauses, buffering and seeks add nothing. A restart of the same song
 * (repeat one) opens a new listen.
 */
class ListenTracker {
    private var key: String? = null
    private var lastPos = 0L
    private var lastAt = 0L
    private var lastAdvancing = false
    private var heardMs = 0L
    private var counted = false

    /** Feed every state; returns the song and heard time once per listen, at the moment it qualifies. */
    fun onState(s: PlaybackState, nowMs: Long): Pair<TrackItem, Long>? {
        val elapsed = (nowMs - lastAt).coerceIn(0L, MAX_GAP_MS)
        val advancing = s.isPlaying && !s.isBuffering
        val wasAdvancing = lastAdvancing
        val restarted = s.positionMs < RESTART_TO_MS && lastPos > RESTART_FROM_MS
        val track = s.currentTrack
        lastAt = nowMs
        lastAdvancing = advancing
        lastPos = s.positionMs
        if (track == null || track.videoId != key || restarted) {
            key = track?.videoId
            heardMs = 0L
            counted = false
            return null
        }
        if (counted) return null
        if (advancing && wasAdvancing) heardMs += elapsed
        if (!advancing || heardMs < requiredMs(s.durationMs)) return null
        counted = true
        return track to heardMs
    }

    companion object {
        const val MAX_GAP_MS = 5_000L
        private const val RESTART_TO_MS = 3_000L
        private const val RESTART_FROM_MS = 10_000L

        fun requiredMs(durationMs: Long): Long =
            maxOf(30_000L, if (durationMs > 0) minOf(durationMs / 2, 240_000L) else 90_000L)
    }
}

/**
 * App-wide (the player outlives the screen): stores every qualified listen for the period stats and, when "Sync with
 * YouTube" is on and an account is signed in, adds it to the account's YouTube Music history.
 */
fun startListenRecording(
    app: Application,
    state: StateFlow<PlaybackState>,
    repository: InnerTubeRepository,
    preferences: PreferencesRepository
) {
    val tracker = ListenTracker()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    scope.launch {
        state.collect { s ->
            val (track, heardMs) = tracker.onState(s, SystemClock.elapsedRealtime()) ?: return@collect
            launch {
                runCatching { repository.recordListen(track, heardMs) }
                if (YtLibrarySync.enabled(app, preferences.userSettings.first())) runCatching { com.example.data.sync.YtSyncQueue.enqueueListen(app, track.videoId) }
            }
        }
    }
}

/** Period stats feed the existing Stats screen, which reads songs with a play count. */
fun List<ListenEntity>.toPlayedTracks(): List<CachedTrackEntity> =
    groupBy { it.videoId }.map { (id, listens) ->
        val last = listens.maxBy { it.listenedAt }
        CachedTrackEntity(
            videoId = id, title = last.title, artist = last.artist, album = last.album,
            thumbnailUrl = last.thumbnailUrl, durationSeconds = last.durationSeconds,
            lastPlayedAt = last.listenedAt, playCount = listens.size
        )
    }.sortedWith(compareByDescending<CachedTrackEntity> { it.playCount }.thenByDescending { it.lastPlayedAt })
