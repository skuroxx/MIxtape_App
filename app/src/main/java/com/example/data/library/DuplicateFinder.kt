package com.example.data.library

import com.example.data.model.TrackItem
import kotlin.math.abs

/** Finds one song saved twice under different ids. Remixes, live and other versions count as different songs. */
object DuplicateFinder {
    private val noise = Regex(
        "[(\\[](?:official[^)\\]]*|audio|video|lyrics?|lyrical|visuali[sz]er|feat\\.?[^)\\]]*|ft\\.?[^)\\]]*)[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val artistSplit = Regex("\\s*(?:,|\u2022|\\bfeat\\.?|\\bft\\.?)\\s*", RegexOption.IGNORE_CASE)

    private fun letters(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun key(title: String, artist: String): String =
        letters(noise.replace(title, "")) + "|" + letters(artist.split(artistSplit).first().removeSuffix(" - Topic"))

    fun find(tracks: List<TrackItem>): List<List<TrackItem>> =
        tracks.distinctBy { it.videoId }
            .groupBy { key(it.title, it.artist) }
            .values
            .flatMap { sameName ->
                // the same name with a clearly different length is another cut of the song
                val groups = mutableListOf<MutableList<TrackItem>>()
                for (t in sameName) {
                    val group = groups.firstOrNull { g ->
                        val d = g.first().durationSeconds
                        d <= 0 || t.durationSeconds <= 0 || abs(d - t.durationSeconds) <= 7
                    }
                    if (group != null) group.add(t) else groups.add(mutableListOf(t))
                }
                groups.filter { it.size > 1 }
            }
}
