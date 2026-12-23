package com.example.ui.screens

import com.example.data.model.TrackItem

/**
 * How the Library lists are ordered and filtered. Plain functions on plain data so the rules are testable:
 * the screen only holds the person's choices (sort key, "downloaded only", grid or list).
 */
internal object LibraryOrdering {
    const val DEFAULT = 0
    const val TITLE = 1
    const val ARTIST = 2
    const val LONGEST = 3
    const val MOST_SONGS = 4

    /** Sort choices as (key, label), per kind of list. The first entry is always the default order. */
    val trackOptions = listOf(DEFAULT to "Recently added", TITLE to "Title A\u2013Z", ARTIST to "Artist A\u2013Z", LONGEST to "Longest first")
    val recentOptions = listOf(DEFAULT to "Recently played", TITLE to "Title A\u2013Z", ARTIST to "Artist A\u2013Z", LONGEST to "Longest first")
    val playlistOptions = listOf(DEFAULT to "Recently added", TITLE to "Title A\u2013Z", MOST_SONGS to "Most songs")
    val tileOptions = listOf(DEFAULT to "Most songs", TITLE to "Name A\u2013Z")

    fun optionsFor(category: Int): List<Pair<Int, String>> = when (category) {
        0 -> playlistOptions
        2 -> recentOptions
        3, 4 -> tileOptions
        else -> trackOptions
    }

    fun label(category: Int, key: Int): String = optionsFor(category).firstOrNull { it.first == key }?.second ?: optionsFor(category).first().second

    fun sortTracks(tracks: List<TrackItem>, key: Int): List<TrackItem> = when (key) {
        TITLE -> tracks.sortedBy { it.title.lowercase() }
        ARTIST -> tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
        LONGEST -> tracks.sortedByDescending { it.durationSeconds }
        else -> tracks
    }

    fun downloadedOnly(tracks: List<TrackItem>, downloadedIds: Set<String>, on: Boolean): List<TrackItem> =
        if (on) tracks.filter { it.videoId in downloadedIds } else tracks

    /** Playlists: newest first by default (an explicit choice, so it does not depend on how they happen to be stored). */
    fun <T> sortPlaylists(items: List<T>, key: Int, title: (T) -> String, createdAt: (T) -> Long, size: (T) -> Int): List<T> = when (key) {
        TITLE -> items.sortedBy { title(it).lowercase() }
        MOST_SONGS -> items.sortedByDescending(size)
        else -> items.sortedByDescending(createdAt)
    }

    /** The up to four different covers a playlist mosaic is built from; fewer than four means a single cover is used. */
    fun mosaicCovers(playlistThumb: String, trackThumbs: List<String>): List<String> {
        val distinct = trackThumbs.filter { it.isNotBlank() }.distinct()
        return if (distinct.size >= 4) distinct.take(4) else listOfNotNull(playlistThumb.takeIf { it.isNotBlank() } ?: distinct.firstOrNull())
    }
}
