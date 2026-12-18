package com.example.data.sync

import android.content.Context
import com.example.account.YouTubeAccountSession
import com.example.data.local.CachedTrackEntity
import com.example.data.local.MusicDao
import com.example.data.model.UserSettings
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Library sync with the signed-in YouTube Music account. Everything is gated by [enabled]: the "Sync with YouTube"
 * switch AND a signed-in session, so nothing leaves the device otherwise.
 *
 * Hearts and listens go through [YtSyncQueue] (persistent, retried); the like pull below is additive: it never removes a local like.
 */
object YtLibrarySync {
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    fun enabled(app: Context, settings: UserSettings): Boolean =
        settings.syncYouTube && YouTubeAccountSession.get(app).state.value.signedIn

    /** Local files and imported rows have no YouTube id; they stay local. */
    fun isYouTubeId(id: String): Boolean = VIDEO_ID.matches(id)

    /** [error] is set when the read (or a page of it) failed and should be retried; [complete] is false when only part of the list could be read. */
    data class PullResult(val added: Int, val complete: Boolean, val error: Throwable? = null)

    /**
     * Likes every YouTube liked song that is not liked here yet, newest first. Songs in [skip] (a heart change still
     * waiting to be sent) are left alone, so an un-heart made offline is not undone by the pull.
     */
    suspend fun pullLikes(dao: MusicDao, skip: Set<String> = emptySet()): PullResult = withContext(Dispatchers.IO) {
        val page = YouTube.likedSongs().getOrElse { return@withContext PullResult(0, false, it) }
        val now = System.currentTimeMillis()
        var added = 0
        page.songs.forEachIndexed { i, song ->
            if (song.id in skip) return@forEachIndexed
            val old = dao.getTrackById(song.id)
            if (old?.isLiked == true) return@forEachIndexed
            val base = old ?: CachedTrackEntity(
                videoId = song.id,
                title = song.title,
                artist = song.artists.joinToString(", ") { it.name },
                album = song.album?.name.orEmpty(),
                thumbnailUrl = song.thumbnail,
                durationSeconds = song.duration ?: 0,
                isExplicit = song.explicit
            )
            dao.upsertTrack(base.copy(isLiked = true, likedAt = now - i))
            added++
        }
        // shortcut: a retry re-reads from page 1 (additive, so safe); keep a continuation token if libraries get huge.
        PullResult(added, page.complete, page.failure)
    }
}
