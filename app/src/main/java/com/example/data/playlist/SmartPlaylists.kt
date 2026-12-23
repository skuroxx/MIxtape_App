package com.example.data.playlist

import com.example.data.local.CachedTrackEntity

/**
 * Self-updating playlists made from what is already stored on the device (play counts, last played, likes).
 * Nothing is saved: they are rebuilt whenever that data changes, and one with too few songs is not shown.
 */
object SmartPlaylists {
    const val ID_PREFIX = "smart-"
    private const val DAY = 24L * 3600 * 1000
    private const val MIN_SONGS = 4
    private const val MAX_SONGS = 50
    private const val ARTIST_PLAYLISTS = 3

    fun build(played: List<CachedTrackEntity>, liked: List<CachedTrackEntity>, now: Long): List<SavedPlaylist> {
        val all = (played + liked).distinctBy { it.videoId }
        val result = mutableListOf<SavedPlaylist>()
        fun add(id: String, title: String, description: String, songs: List<CachedTrackEntity>) {
            if (songs.size < MIN_SONGS) return
            val tracks = songs.take(MAX_SONGS).map {
                SavedTrack(it.videoId, it.title, it.artist, it.album, it.thumbnailUrl, it.durationSeconds, it.isExplicit)
            }
            result += SavedPlaylist(
                id = ID_PREFIX + id, title = title, description = description,
                thumbnailUrl = "", source = "Smart", createdAt = 0L, tracks = tracks
            )
        }

        add(
            "repeat", "On repeat", "Most played lately",
            all.filter { it.playCount >= 3 && now - it.lastPlayedAt <= 30 * DAY }.sortedByDescending { it.playCount }
        )
        add(
            "new-likes", "Fresh likes", "Liked in the last 30 days",
            all.filter { it.isLiked && it.likedAt > 0 && now - it.likedAt <= 30 * DAY }.sortedByDescending { it.likedAt }
        )
        add(
            "rediscover", "Rediscover", "Favourites you haven't played in a month",
            all.filter { (it.isLiked || it.playCount >= 3) && it.lastPlayedAt > 0 && now - it.lastPlayedAt > 30 * DAY }
                .sortedByDescending { it.playCount }
        )
        // organiser: one playlist for each of the artists played the most
        all.filter { it.artist.isNotBlank() }
            .groupBy { com.example.data.model.displayArtists(it.artist).substringBefore(" \u2022 ") }
            .filterValues { it.size >= MIN_SONGS }
            .entries.sortedByDescending { entry -> entry.value.sumOf { it.playCount } }
            .take(ARTIST_PLAYLISTS)
            .forEach { (artist, songs) ->
                add("artist-" + artist.lowercase(), "Best of $artist", "Organised by artist", songs.sortedByDescending { it.playCount })
            }
        return result
    }
}
