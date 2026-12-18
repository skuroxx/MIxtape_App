package com.example.data.recommend

import com.example.data.model.TrackItem
import java.util.Random

/** One "Daily Mix": a named, ready-to-play queue built from what the listener already likes. */
data class DailyMix(
    val title: String,
    /** "Drake, Future and more" */
    val subtitle: String,
    val tracks: List<TrackItem>
)

/**
 * Builds up to [maxMixes] daily mixes from liked + recently played songs. No account, server or network involved.
 *
 * - Artists are ranked by how many of the listener's songs they have, then dealt round-robin into the mixes so each
 *   mix has its own flavour (Mix 1 = the biggest favourites, and so on).
 * - Order inside a mix is shuffled with a seed derived from [dayKey], so a mix stays the same all day and changes
 *   tomorrow.
 * - A mix needs at least [MIN_TRACKS] songs; with a small library fewer mixes (or none) are returned.
 */
fun buildDailyMixes(
    liked: List<TrackItem>,
    recent: List<TrackItem>,
    dayKey: Long,
    maxMixes: Int = 3
): List<DailyMix> {
    val pool = LinkedHashMap<String, TrackItem>()
    (liked + recent).forEach { if (it.videoId.isNotBlank()) pool.putIfAbsent(it.videoId, it) }
    if (pool.size < MIN_TRACKS) return emptyList()

    val byArtist = pool.values.groupBy { firstArtistOf(it.artist).lowercase().ifBlank { "unknown" } }
    val rankedArtists = byArtist.entries.sortedByDescending { it.value.size }

    // With a small library, fewer mixes keep each one worth playing.
    val mixCount = (pool.size / MIN_TRACKS).coerceIn(1, maxMixes)
    val buckets = List(mixCount) { mutableListOf<Map.Entry<String, List<TrackItem>>>() }
    rankedArtists.forEachIndexed { i, entry -> buckets[i % mixCount].add(entry) }

    return buckets.mapIndexedNotNull { index, artists ->
        val tracks = artists.flatMap { it.value }
        if (tracks.size < MIN_TRACKS) return@mapIndexedNotNull null
        val shuffled = tracks.shuffled(Random(dayKey * 31L + index))
        val names = artists.take(3).map { entry -> entry.value.first().let { firstArtistOf(it.artist).ifBlank { it.artist } } }
        DailyMix(
            title = "Daily Mix ${index + 1}",
            subtitle = if (artists.size > 3) names.joinToString(", ") + " and more" else names.joinToString(", "),
            tracks = shuffled.take(MAX_TRACKS)
        )
    }
}

private const val MIN_TRACKS = 5
private const val MAX_TRACKS = 40
