package com.example.data.playlist

import android.content.Context
import androidx.compose.runtime.Immutable
import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.example.data.sync.writeAtomic
import java.io.File
import java.util.UUID

@Immutable
@Serializable
data class SavedTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val isExplicit: Boolean = false
) {
    fun toTrackItem() = TrackItem(
        videoId = videoId,
        title = title,
        artist = artist,
        album = album,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        isExplicit = isExplicit
    )
}

private fun TrackItem.toSavedTrack() = SavedTrack(
    videoId = videoId,
    title = title,
    artist = artist,
    album = album,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    isExplicit = isExplicit
)

@Immutable
@Serializable
data class SavedPlaylist(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val thumbnailUrl: String = "",
    val source: String = "",
    /** The playlist's id on [source] (YouTube list id, Spotify id): what makes a second import update this one. Blank for older copies. */
    val sourceId: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val tracks: List<SavedTrack>
)

/** [refreshed] is true when an existing playlist was updated in place instead of a new one being added. */
data class ImportSave(val playlist: SavedPlaylist, val refreshed: Boolean)

/**
 * The user's imported playlists, kept in a small JSON file in app storage (separate from the Room database, so
 * no migration and no risk to likes / history). Exposed as a [StateFlow] the Library screen observes.
 */
class PlaylistStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "saved_playlists.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val persistLock = Mutex()

    /** False when the file existed but could not be read: the empty list then means "unknown", not "no playlists". */
    @Volatile var loadedOk = true
        private set

    private val _playlists = MutableStateFlow(load())
    val playlists: StateFlow<List<SavedPlaylist>> = _playlists.asStateFlow()

    private fun load(): List<SavedPlaylist> = runCatching {
        if (!file.exists()) emptyList()
        else json.decodeFromString<List<SavedPlaylist>>(file.readText())
    }.getOrElse { loadedOk = false; emptyList() }

    private suspend fun persist() = withContext(Dispatchers.IO) {
        persistLock.withLock {
            runCatching {
                // The file existed but could not be read: keep a copy before the first write replaces it, so the
                // user's playlists stay recoverable instead of being silently lost (the local scan writes on startup).
                if (!loadedOk) {
                    val backup = File(file.parentFile, "saved_playlists.json.unreadable")
                    if (file.exists() && !backup.exists()) file.copyTo(backup)
                }
                // Always write the latest StateFlow snapshot so concurrent mutations cannot overwrite newer data.
                // Empty is a valid state (last playlist deleted), so never fall back to an older snapshot.
                file.writeAtomic(json.encodeToString(_playlists.value))
            }.onFailure { com.example.security.SafeLog.w("PlaylistStore", "Could not save playlists", it) }
        }
    }

    /**
     * Adds an imported playlist (newest first). Importing the same playlist again (see [PlaylistIdentity]) refreshes the
     * saved one in place and keeps its id and creation date, so nothing that points at it breaks; a different
     * playlist that happens to share the title is added next to it, never merged. Each song appears once.
     */
    suspend fun saveImport(result: ImportedPlaylistResult): ImportSave {
        val title = result.title.ifBlank { "Imported playlist" }
        val tracks = result.tracks.map { it.toSavedTrack() }.distinctBy { it.videoId }
        var refreshed = false
        lateinit var saved: SavedPlaylist
        _playlists.update { old ->
            // update { } can run again if another change lands first: decide from the list this attempt sees
            val match = old.firstOrNull {
                PlaylistIdentity.isSameImport(it.source, it.sourceId, it.title, result.source, result.sourceId, title)
            }
            refreshed = match != null
            // A partial read must never shrink a saved playlist: new songs first, then the ones already there.
            val merged = if (result.complete || match == null) tracks
                else (tracks + match.tracks).distinctBy { it.videoId }
            saved = SavedPlaylist(
                id = match?.id ?: UUID.randomUUID().toString(),
                title = title,
                description = result.description,
                thumbnailUrl = result.thumbnailUrl.ifBlank { tracks.firstOrNull()?.thumbnailUrl.orEmpty() },
                source = result.source,
                sourceId = result.sourceId.ifBlank { match?.sourceId.orEmpty() },
                createdAt = match?.createdAt ?: System.currentTimeMillis(),
                tracks = merged
            )
            listOf(saved) + old.filterNot { it.id == match?.id }
        }
        persist()
        return ImportSave(saved, refreshed)
    }

    suspend fun save(result: ImportedPlaylistResult): SavedPlaylist = saveImport(result).playlist

    /**
     * Puts a playlist from a backup back with its own id and dates. Returns false (and changes nothing) when it is
     * already here: the same id, or the same title with exactly the same songs (a copy restored by an older version
     * got a new id). Restoring the same backup twice therefore adds nothing the second time.
     */
    suspend fun restore(playlist: SavedPlaylist): Boolean {
        var added = false
        val restored = playlist.copy(tracks = playlist.tracks.distinctBy { it.videoId })
        val ids = restored.tracks.map { it.videoId }.toSet()
        _playlists.update { old ->
            val present = old.any {
                PlaylistIdentity.isAlreadyPresent(it.id, it.title, it.tracks.map { t -> t.videoId }.toSet(), restored.id, restored.title, ids)
            }
            added = !present
            if (present) old else old + restored
        }
        if (added) persist()
        return added
    }

    /** Creates a new user playlist and persists it to app storage (newest first). */
    suspend fun create(
        title: String,
        description: String = "",
        tracks: List<TrackItem> = emptyList()
    ): SavedPlaylist {
        val saved = SavedPlaylist(
            title = title.trim().ifBlank { "My Playlist" },
            description = description.trim(),
            thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
            source = "Mixtape",
            tracks = tracks.map { it.toSavedTrack() }
        )
        _playlists.update { listOf(saved) + it }
        persist()
        return saved
    }

    /** Appends [track] to an existing playlist (skipping duplicates by videoId). */
    suspend fun addTrack(playlistId: String, track: TrackItem): Boolean {
        var added = false
        _playlists.update { old ->
            added = false // update { } can run again if another change lands first; judge only the attempt that sticks
            old.map { pl ->
                if (pl.id != playlistId) pl
                else if (pl.tracks.any { it.videoId == track.videoId }) pl
                else {
                    added = true
                    val savedTrack = track.toSavedTrack()
                    pl.copy(
                        thumbnailUrl = pl.thumbnailUrl.ifBlank { track.thumbnailUrl },
                        tracks = pl.tracks + savedTrack
                    )
                }
            }
        }
        if (added) persist()
        return added
    }

    /**
     * Removes the song with [videoId] from a user playlist. The "On this device" list is rebuilt from the phone's
     * files on every scan, so it is never edited here. Returns false when nothing was removed.
     */
    suspend fun removeTrack(playlistId: String, videoId: String): Boolean {
        if (playlistId == com.example.data.local.LocalMusic.PLAYLIST_ID) return false
        var removed = false
        _playlists.update { old ->
            removed = false // update { } can run again if another change lands first
            old.map { pl ->
                val gone = pl.tracks.firstOrNull { it.videoId == videoId }
                if (pl.id != playlistId || gone == null) pl
                else {
                    removed = true
                    val rest = pl.tracks.filterNot { it.videoId == videoId }
                    pl.copy(
                        // the playlist cover follows its songs: if it was this song's picture, use the next one
                        thumbnailUrl = if (pl.thumbnailUrl == gone.thumbnailUrl) rest.firstOrNull()?.thumbnailUrl.orEmpty() else pl.thumbnailUrl,
                        tracks = rest
                    )
                }
            }
        }
        if (removed) persist()
        return removed
    }

    /** Creates or refreshes the "On this device" playlist (fixed id), pinned first in the list. */
    suspend fun upsertLocal(tracks: List<TrackItem>) {
        if (tracks.isEmpty()) { delete(com.example.data.local.LocalMusic.PLAYLIST_ID); return }
        val saved = SavedPlaylist(
            id = com.example.data.local.LocalMusic.PLAYLIST_ID,
            title = "On this device",
            description = "${tracks.size} songs stored on your phone",
            thumbnailUrl = tracks.first().thumbnailUrl,
            source = "Local",
            tracks = tracks.map { it.toSavedTrack() }
        )
        _playlists.update { old -> listOf(saved) + old.filterNot { it.id == saved.id } }
        persist()
    }

    suspend fun delete(id: String) {
        _playlists.update { old -> old.filterNot { it.id == id } }
        persist()
    }

    fun get(id: String): SavedPlaylist? = _playlists.value.firstOrNull { it.id == id }
}
