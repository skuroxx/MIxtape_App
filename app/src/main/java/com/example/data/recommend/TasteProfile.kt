package com.example.data.recommend

import com.example.data.local.ListenEntity
import com.example.data.model.TrackItem
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** "Drake, Future & Metro Boomin" -> "Drake". Same splitting the web app uses. */
fun firstArtistOf(raw: String): String =
    raw.split(Regex(",|&| feat\\.?| ft\\.?| x ", RegexOption.IGNORE_CASE)).firstOrNull()?.trim().orEmpty()

/** True when [trackArtist] credits [targetArtist] (including multi-artist / featured credits, never title-only matches). */
fun matchesArtistName(trackArtist: String, targetArtist: String): Boolean {
    val want = targetArtist.trim().lowercase()
    if (want.isEmpty()) return false
    return trackArtist
        .split(Regex(",|&|/|\\u00B7| feat\\.?| ft\\.?| with | x ", RegexOption.IGNORE_CASE))
        .any { it.trim().lowercase() == want }
}

/**
 * Identity of a SONG, independent of which upload it came from: "Blinding Lights", "Blinding Lights (Official Audio)"
 * and the lyric-video upload all get the same key. Autoplay uses it so the same song never comes back under a
 * different videoId.
 */
fun trackContentKey(title: String, artist: String): String {
    val t = title.lowercase()
        .replace(Regex("[(\\[].*?[)\\]]"), " ")
        .replace(Regex("\\b(feat|ft|remix|slowed|reverb|sped up|official|audio|video|lyrics|lyric|live|cover|version|remastered|remaster|visualizer)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return t + "|" + firstArtistOf(artist).lowercase().trim()
}

/**
 * What the app knows about the listener, built from the local play history:
 *
 * - [seedTracks]: up to three songs to start radios from (latest plays first, then liked songs)
 * - [artistWeights]: how much each artist is played (play counts + likes + recency), keyed by lower-case name
 * - [recentIds] / [recentKeys]: songs played lately (by id and by song identity), so autoplay doesn't hand them back
 * - [familiarKeys]: songs the listener has already played many times, ranked lower so autoplay brings fresh ones
 */
data class TasteProfile(
    val seedTracks: List<TrackItem> = emptyList(),
    val artistWeights: Map<String, Float> = emptyMap(),
    val artistNames: Map<String, String> = emptyMap(),
    val recentIds: Set<String> = emptySet(),
    val recentKeys: Set<String> = emptySet(),
    val familiarKeys: Set<String> = emptySet()
) {
    /** Favourite artists, most played first (display names). */
    val topArtists: List<String>
        get() = artistWeights.entries
            .sortedByDescending { it.value }
            .map { artistNames[it.key] ?: it.key }

    /** 0..25 ranking bonus for songs by an artist the listener already plays a lot. */
    fun affinity(artist: String): Float {
        val w = artistWeights[firstArtistOf(artist).lowercase()] ?: return 0f
        return if (w <= 0f) 0f else min(25f, 6f * ln(1f + w))
    }

    companion object {
        val EMPTY = TasteProfile()
    }
}

private const val LISTEN_HALF_LIFE_DAYS = 45.0

/**
 * How much one qualified listen says about the listener's taste now: it halves every [LISTEN_HALF_LIFE_DAYS] days
 * (what you play lately outweighs what you played a year ago), and a song heard to the end counts more than one
 * left halfway (0.5 .. 1.0). Unknown length counts as a 0.75 listen.
 */
fun listenAmount(listen: ListenEntity, nowMs: Long): Float {
    val ageDays = max(0L, nowMs - listen.listenedAt) / 86_400_000.0
    val decay = 0.5.pow(ageDays / LISTEN_HALF_LIFE_DAYS)
    val completion = if (listen.durationSeconds > 0) {
        (listen.listenedMs / (listen.durationSeconds * 1000.0)).coerceIn(0.0, 1.0)
    } else 0.5
    return (decay * (0.5 + 0.5 * completion)).toFloat()
}
