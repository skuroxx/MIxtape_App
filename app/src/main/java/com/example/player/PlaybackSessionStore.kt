package com.example.player

import android.content.Context
import com.example.queue.QueueItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What was playing when the app was last used: the queue, which song, and how far into it. */
@Serializable
data class SavedPlaybackSession(
    val items: List<QueueItem> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: String = "OFF",
    val savedAtEpochMs: Long = 0L,
    /** Was playWhenReady true at save time. A pause / stop saves false, so a stopped session never auto-resumes. */
    val resumeIntent: Boolean = false,
    val activeStreamUrl: String = "",
    val activePlaybackUri: String = "",
    val activeCacheKey: String = "",
    val activeMimeType: String? = null,
    val activeTransportLabel: String = "DIRECT",
    val activeHeaders: Map<String, String> = emptyMap(),
    val activeContentLengthBytes: Long = 0L,
    val activeBitrateKbps: Int = 0,
    val activeSampleRateHz: Int = 0,
    val activeFormatBadge: String = "",
    val activeBaseVolume: Float = 1f,
    val activeStreamResolvedAtMs: Long = 0L,
    val activeProfileId: String? = null,
    val activeModuleId: String? = null,
    /** Bounded Range chunks are needed to read the active stream. Sessions saved before v67 lack it: false. */
    val activeUseRangeChunks: Boolean = false,
    val activeRangeChunkSizeBytes: Long = 0L
) {
    val current: QueueItem? get() = items.getOrNull(index)
}

@Serializable
data class SavedTrackPosition(
    val videoId: String,
    val positionMs: Long,
    val durationMs: Long = 0L,
    val savedAtEpochMs: Long = 0L
)

/**
 * Tiny SharedPreferences-backed store for [SavedPlaybackSession] and per-track resume positions.
 * Writes use apply() (asynchronous, never blocks the UI thread); the queue is capped so the blob
 * stays small even for huge playlists.
 */
class PlaybackSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val trackPosLock = Any()
    private val trackPositions = LinkedHashMap<String, SavedTrackPosition>(MAX_TRACK_POSITIONS, 0.75f, true)
    @Volatile private var trackPositionsLoaded = false

    fun save(session: SavedPlaybackSession) {
        if (session.items.isEmpty() || session.current == null) {
            clear()
            return
        }
        // Plain SharedPreferences: never write credential-style headers to disk.
        val capped = capQueue(session).let { it.copy(activeHeaders = AudioCache.headersSafeToPersist(it.activeHeaders)) }
        runCatching {
            prefs.edit().putString(KEY, json.encodeToString(capped)).apply()
        }
    }

    fun load(): SavedPlaybackSession? = runCatching {
        val text = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() } ?: return null
        json.decodeFromString<SavedPlaybackSession>(text).takeIf { it.current != null }
    }.getOrNull()

    fun clear() {
        runCatching { prefs.edit().remove(KEY).apply() }
    }

    /** Records a genuine resume position (>= 3s and before last 3s), or clears it if finished/at start. */
    fun saveTrackPosition(videoId: String, positionMs: Long, durationMs: Long) {
        if (videoId.isBlank()) return
        ensureTrackPositionsLoaded()
        val safe = safeRestorePosition(positionMs, durationMs)
        val encoded = synchronized(trackPosLock) {
            if (safe <= 0L) {
                trackPositions.remove(videoId)
            } else {
                trackPositions[videoId] = SavedTrackPosition(
                    videoId = videoId,
                    positionMs = safe,
                    durationMs = durationMs,
                    savedAtEpochMs = System.currentTimeMillis()
                )
                while (trackPositions.size > MAX_TRACK_POSITIONS) {
                    val eldest = trackPositions.keys.firstOrNull() ?: break
                    trackPositions.remove(eldest)
                }
            }
            runCatching { json.encodeToString(trackPositions.values.toList()) }.getOrNull()
        }
        if (encoded != null) {
            runCatching { prefs.edit().putString(KEY_TRACK_POSITIONS, encoded).apply() }
        }
    }

    fun getTrackPosition(videoId: String): Long {
        if (videoId.isBlank()) return 0L
        ensureTrackPositionsLoaded()
        return synchronized(trackPosLock) {
            val entry = trackPositions[videoId] ?: return@synchronized 0L
            safeRestorePosition(entry.positionMs, entry.durationMs)
        }
    }

    fun hasResumablePosition(videoId: String): Boolean = getTrackPosition(videoId) > 0L

    fun clearTrackPosition(videoId: String) {
        if (videoId.isBlank()) return
        ensureTrackPositionsLoaded()
        val encoded = synchronized(trackPosLock) {
            if (trackPositions.remove(videoId) == null) return
            runCatching { json.encodeToString(trackPositions.values.toList()) }.getOrNull()
        }
        if (encoded != null) {
            runCatching { prefs.edit().putString(KEY_TRACK_POSITIONS, encoded).apply() }
        }
    }

    private fun ensureTrackPositionsLoaded() {
        if (trackPositionsLoaded) return
        synchronized(trackPosLock) {
            if (trackPositionsLoaded) return
            runCatching {
                val raw = prefs.getString(KEY_TRACK_POSITIONS, null)
                if (!raw.isNullOrBlank()) {
                    json.decodeFromString<List<SavedTrackPosition>>(raw).forEach { entry ->
                        if (entry.videoId.isNotBlank()) trackPositions[entry.videoId] = entry
                    }
                }
            }
            trackPositionsLoaded = true
        }
    }

    companion object {
        private const val PREFS = "mixtape_playback_session"
        private const val KEY = "session_v1"
        private const val KEY_TRACK_POSITIONS = "track_positions_v1"
        private const val MAX_TRACK_POSITIONS = 32
        /** Songs kept before / after the current one. */
        internal const val KEEP_BEFORE = 20
        internal const val KEEP_AFTER = 150

        /** Position to restart from: a song saved in its last seconds starts over instead of ending at once. */
        internal fun safeRestorePosition(positionMs: Long, durationMs: Long): Long {
            val pos = positionMs.coerceAtLeast(0L)
            if (pos < MIN_RESUME_MS) return 0L                 // barely started: nothing worth resuming
            if (durationMs > 0L && pos >= durationMs - END_GUARD_MS) return 0L
            return pos
        }

        internal fun capQueue(session: SavedPlaybackSession): SavedPlaybackSession {
            val from = (session.index - KEEP_BEFORE).coerceAtLeast(0)
            val to = (session.index + KEEP_AFTER + 1).coerceAtMost(session.items.size)
            if (from == 0 && to == session.items.size) return session
            return session.copy(items = session.items.subList(from, to), index = session.index - from)
        }

        private const val MIN_RESUME_MS = 3_000L
        private const val END_GUARD_MS = 3_000L
    }
}
