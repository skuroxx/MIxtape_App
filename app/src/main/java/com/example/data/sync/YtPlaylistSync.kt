package com.example.data.sync

import android.content.Context
import com.example.data.local.LocalMusic
import com.example.data.model.TrackItem
import com.example.data.playlist.PlaylistStore
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Mirrors the playlists made in Mixtape to PRIVATE playlists on the signed-in YouTube Music account, both ways.
 * Port of LastWave's YtMusicSyncManager on innertubex-style endpoints (playlist/create, browse/edit_playlist).
 *
 * Per playlist a three-way merge against the last agreed list: additions on either side flow to the other, a removal
 * on either side stays removed. A newly linked playlist is authoritative locally. Only playlists made in Mixtape
 * (source "Mixtape") and only YouTube ids are mirrored; imports, device files and ids without a YouTube copy stay local.
 *
 * Safety: link state lives in one file per YouTube account, written atomically. A remote playlist is only deleted for a
 * link this app made, only when the local list loaded fine, and the delete is retried until it succeeds. A create is
 * written down before it is sent, so a lost response is re-linked by title instead of creating a duplicate.
 */
object YtPlaylistSync {
    @Serializable
    data class Link(val remoteId: String, val title: String, val baseline: List<String>? = null)

    @Serializable
    data class LinkState(
        val links: Map<String, Link> = emptyMap(),
        val pendingDelete: List<String> = emptyList(), // remote ids to delete
        val creating: Map<String, String> = emptyMap() // local id -> title, a create was sent but not confirmed
    )

    /** failed > 0: [error] says why (null when it was only the network). */
    data class Report(val synced: Int, val failed: Int, val error: String?)

    private val mutex = Mutex()

    /** Asks the ViewModel's sync loop for another pass (network back, retry timer). Newest request wins. */
    val retry = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    fun wake() { retry.tryEmit(Unit) }
    private val json = Json { ignoreUnknownKeys = true }

    private fun hash(key: String) = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** Reads the account's state; a missing file is empty, an unreadable one throws (never mistaken for "no links"). */
    private fun load(dir: File, key: String): LinkState {
        val f = File(dir, "yt_playlist_links_${hash(key)}.json")
        val legacy = File(dir, "yt_playlist_links.json")
        if (!f.exists() && legacy.exists()) {
            // Older builds kept one file for the one account that was signed in.
            val old = json.decodeFromString<Map<String, Link>>(legacy.readText())
            f.writeAtomic(json.encodeToString(LinkState(links = old)))
            legacy.delete()
        }
        return if (f.exists()) json.decodeFromString<LinkState>(f.readText()) else LinkState()
    }

    /** Pure three-way merge: ids that should exist on both sides afterwards, local order first. */
    fun merge(baseline: List<String>?, local: List<String>, remote: List<String>): List<String> {
        val l = local.toSet(); val r = remote.toSet()
        val keep: Set<String> = if (baseline == null) l else {
            val b = baseline.toSet()
            (b - (b - l) - (b - r)) + (l - b) + (r - b)
        }
        return (local + remote).filter { it in keep }.distinct()
    }

    /** One pass. A playlist that fails never stops the others; the next pass retries it. */
    suspend fun sync(app: Context, store: PlaylistStore): Report = mutex.withLock {
        withContext(Dispatchers.IO) {
            val key = com.example.account.YouTubeAccountSession.get(app).accountKey
                ?: return@withContext Report(0, 0, null) // account not identified yet; its links file is unknown
            val dir = app.applicationContext.filesDir
            val file = File(dir, "yt_playlist_links_${hash(key)}.json")
            var st = try { load(dir, key) } catch (e: Exception) {
                return@withContext Report(0, 1, "YouTube playlist sync state is unreadable; sync paused to avoid duplicates")
            }
            fun save() = file.writeAtomic(json.encodeToString(st))
            var firstError: Throwable? = null
            fun fail(e: Throwable) { if (e is kotlinx.coroutines.CancellationException) throw e; if (firstError == null && !YtSyncQueue.isTransient(e)) firstError = e }
            var failed = 0

            val playlists = store.playlists.value
            // Only a healthy local load may say "this playlist is gone"; an empty list from a failed read must not.
            if (store.loadedOk) {
                val gone = st.links.keys - playlists.map { it.id }.toSet()
                if (gone.isNotEmpty()) {
                    st = st.copy(links = st.links - gone, pendingDelete = (st.pendingDelete + gone.map { st.links.getValue(it).remoteId }).distinct())
                    save()
                }
            }
            for (remoteId in st.pendingDelete.toList()) {
                val e = YouTube.deletePlaylist(remoteId).exceptionOrNull()
                if (e == null) { st = st.copy(pendingDelete = st.pendingDelete - remoteId); save() }
                else { failed++; fail(e) }
            }

            var ok = 0
            for (pl in playlists) {
                if (pl.source != "Mixtape" || pl.id == LocalMusic.PLAYLIST_ID) continue
                val local = pl.tracks.map { it.videoId }.filter(YtLibrarySync::isYouTubeId).distinct()
                try {
                    var link = st.links[pl.id]
                    var remote: List<SongItem> = emptyList()
                    if (link == null) {
                        if (local.isEmpty()) continue
                        // Write the intent down first: if the response is lost, the next pass re-links instead of creating again.
                        val attempted = pl.id in st.creating
                        if (!attempted) { st = st.copy(creating = st.creating + (pl.id to pl.title)); save() }
                        val linked = st.links.values.map { it.remoteId }.toSet()
                        val found = if (attempted) YouTube.likedPlaylists().getOrThrow()
                            .filter { it.title == pl.title && it.id.removePrefix("VL") !in linked }.singleOrNull()?.id?.removePrefix("VL") else null
                        link = Link(found ?: YouTube.createPlaylist(pl.title).getOrThrow(), pl.title)
                        st = st.copy(links = st.links + (pl.id to link), creating = st.creating - pl.id)
                        save() // linked before anything is added, so a later failure cannot orphan it
                    } else {
                        val owned = YouTube.ownedPlaylist(link.remoteId).getOrThrow()
                        // A truncated read makes present songs look removed remotely: retry next pass instead.
                        check(owned.complete) { "Incomplete remote read" }
                        remote = owned.songs
                        if (link.title != pl.title) YouTube.renamePlaylist(link.remoteId, pl.title).getOrThrow()
                    }
                    val remoteIds = remote.map { it.id }
                    val final = merge(link.baseline, local, remoteIds)
                    val finalSet = final.toSet()

                    val stale = remote.filter { it.id !in finalSet }.map { (it.setVideoId ?: error("Missing removal token")) to it.id }
                    if (stale.isNotEmpty()) YouTube.removeFromPlaylist(link.remoteId, stale).getOrThrow()
                    val missing = final.filter { it !in remoteIds }
                    if (missing.isNotEmpty()) YouTube.addToPlaylist(link.remoteId, missing).getOrThrow()

                    val byId = remote.associateBy { it.id }
                    final.filter { it !in local }.forEach { id -> byId[id]?.let { store.addTrack(pl.id, it.toTrackItem()) } }
                    local.filter { it !in finalSet }.forEach { store.removeTrack(pl.id, it) }

                    st = st.copy(links = st.links + (pl.id to link.copy(title = pl.title, baseline = final)))
                    save()
                    ok++
                } catch (e: Exception) { failed++; fail(e) }
            }
            Report(ok, failed, firstError?.let { "YouTube playlist sync failed: ${it.message ?: it.javaClass.simpleName}" })
        }
    }

    private fun SongItem.toTrackItem() = TrackItem(
        videoId = id,
        title = title,
        artist = artists.joinToString(", ") { it.name },
        album = album?.name.orEmpty(),
        thumbnailUrl = thumbnail,
        durationSeconds = duration ?: 0,
        isExplicit = explicit,
    )
}
