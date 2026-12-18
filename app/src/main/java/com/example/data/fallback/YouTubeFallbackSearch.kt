package com.example.data.fallback

import com.example.data.innertube.InnerTubeJsonParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/** One video from a regular (non-Music) YouTube search. */
data class FallbackCandidate(
    val videoId: String,
    val title: String,
    val channel: String,
    val durationSec: Int,
    val viewCount: Long = 0L,
    val isVerifiedArtist: Boolean = false
)

/** What we know about the track that failed on YouTube Music. */
data class FallbackRequest(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Int = 0
)

/** Thrown (inside a failed Result) when the track is unavailable AND no fallback could be resolved. */
class TrackUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Parses the `videoRenderer` entries of an InnerTube `search` response made with the plain WEB client
 * (the response of the regular youtube.com search, not the strict YouTube Music catalogue).
 */
object YouTubeSearchParser {

    fun parseVideos(rawJson: String): List<FallbackCandidate> {
        val root = runCatching { InnerTubeJsonParser.json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<FallbackCandidate>()
        walk(root, out)
        return out.distinctBy { it.videoId }
    }

    private fun walk(element: JsonElement, out: MutableList<FallbackCandidate>) {
        when (element) {
            is JsonObject -> for ((key, value) in element) {
                if (key == "videoRenderer" && value is JsonObject) {
                    parseRenderer(value)?.let(out::add)
                } else {
                    walk(value, out)
                }
            }
            is JsonArray -> element.forEach { walk(it, out) }
            else -> Unit
        }
    }

    private fun parseRenderer(r: JsonObject): FallbackCandidate? {
        val id = r["videoId"].str() ?: return null
        val title = text(r["title"]).ifBlank { return null }
        // No `lengthText` = live stream / premiere: never a studio track.
        val duration = parseClock(text(r["lengthText"]))
        if (duration <= 0) return null
        val channel = text(r["ownerText"]).ifBlank { text(r["longBylineText"]) }
        val views = text(r["viewCountText"]).filter { it.isDigit() }.toLongOrNull() ?: 0L
        val verifiedArtist = (r["ownerBadges"] as? JsonArray).orEmpty().any {
            (it as? JsonObject)?.get("metadataBadgeRenderer")
                ?.let { badge -> (badge as? JsonObject)?.get("style").str() }
                ?.contains("VERIFIED_ARTIST") == true
        }
        return FallbackCandidate(id, title, channel, duration, views, verifiedArtist)
    }

    private fun text(el: JsonElement?): String {
        val obj = el as? JsonObject ?: return ""
        obj["simpleText"].str()?.let { return it }
        return (obj["runs"] as? JsonArray).orEmpty()
            .joinToString("") { (it as? JsonObject)?.get("text").str().orEmpty() }
    }

    /** "3:45" -> 225, "1:02:03" -> 3723, anything else -> 0. */
    fun parseClock(raw: String): Int {
        val parts = raw.trim().split(":").map { it.toIntOrNull() ?: return 0 }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun JsonElement?.str(): String? = runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()
}

/**
 * Scores candidates against the wanted track. Hard filters drop clips, live streams and wrong songs;
 * everything else is a soft score so an official MV is still picked when it is the only option,
 * but a "Topic" / official-audio upload always beats it.
 */
object FallbackRanker {

    data class Scored(val candidate: FallbackCandidate, val score: Int)

    const val MIN_SCORE = 45

    private val NOISE_TOKENS = setOf(
        "official", "video", "audio", "lyrics", "lyric", "hd", "hq", "4k", "music", "feat", "ft", "featuring",
        "topic", "remastered", "remaster", "version"
    )

    /**
     * Soft markers (penalty): the right song, but not the studio audio. An MV is still accepted when it is the
     * only option. Ignored when the wanted track itself carries the marker (e.g. "Song (Live)").
     */
    private val SOFT_PENALTIES: List<Pair<Regex, Int>> = listOf(
        Regex("\\b(live|concert|performance|unplugged|tour)\\b") to 40,
        Regex("\\b(official (music )?video|music video|m/?v)\\b") to 25
    )

    /** Hard markers: a different recording / not music at all. Dropped unless the wanted track has the marker. */
    private val HARD_REJECT = Regex(
        "\\b(cover|remix|bootleg|karaoke|instrumental|slowed|sped up|speed up|nightcore|8d|reverb|reaction|" +
            "tutorial|lesson|mashup|full album|compilation|shorts)\\b"
    )

    private val AUDIO_HINT = Regex("\\b(official audio|audio|provided to youtube)\\b")
    private val LYRIC_HINT = Regex("\\b(lyrics?|lyric video)\\b")

    fun rank(
        wantedTitle: String,
        wantedArtist: String,
        wantedDurationSec: Int,
        candidates: List<FallbackCandidate>,
        excludeVideoId: String? = null,
        minScore: Int = MIN_SCORE
    ): List<Scored> {
        val wantedNorm = normalize(wantedTitle)
        val coreTokens = tokens(stripDecorations(wantedTitle))
        val artistNorm = normalize(primaryArtist(wantedArtist))
        val artistTokens = artistNorm.split(' ').filter { it.isNotBlank() }
        if (coreTokens.isEmpty()) return emptyList()

        return candidates.asSequence()
            .filter { it.videoId != excludeVideoId }
            .mapNotNull { c ->
                score(c, wantedNorm, coreTokens, artistNorm, artistTokens, wantedDurationSec)
                    ?.takeIf { it >= minScore }
                    ?.let { Scored(c, it) }
            }
            .sortedWith(compareByDescending<Scored> { it.score }.thenByDescending { it.candidate.viewCount })
            .toList()
    }

    private fun score(
        c: FallbackCandidate,
        wantedNorm: String,
        coreTokens: List<String>,
        artistNorm: String,
        artistTokens: List<String>,
        wantedDuration: Int
    ): Int? {
        val titleNorm = normalize(c.title)
        val channelNorm = normalize(c.channel)

        // --- hard filters -------------------------------------------------------------------------------
        val minLen = if (wantedDuration in 1..59) 10 else 45          // Shorts / teasers / clips
        if (c.durationSec < minLen) return null
        // MVs often carry a 30-60 s intro, so allow that much extra (they are penalised below anyway).
        val maxLen = if (wantedDuration > 0) max(wantedDuration + 75, (wantedDuration * 1.4).toInt()) else 20 * 60
        if (c.durationSec > maxLen) return null
        if (wantedDuration > 0 && c.durationSec < wantedDuration - max(45, wantedDuration / 4)) return null

        if (HARD_REJECT.containsMatchIn(titleNorm) && !HARD_REJECT.containsMatchIn(wantedNorm)) return null

        val candTokens = titleNorm.split(' ').toSet()
        val coverage = coreTokens.count { it in candTokens }.toDouble() / coreTokens.size
        if (coverage < 0.7) return null                               // not the same song

        // --- soft score ---------------------------------------------------------------------------------
        var s = (40 * coverage).toInt()

        val artistHit = artistTokens.isNotEmpty() && run {
            val hay = "$titleNorm $channelNorm"
            val hayWords = hay.split(' ')
            // word match, or glued match for channels like "TaylorSwiftVEVO"
            artistTokens.count { it in hayWords }.toDouble() / artistTokens.size >= 0.6 ||
                hay.replace(" ", "").contains(artistNorm.replace(" ", ""))
        }
        // Same title by someone else is a different song: a miss has to be outweighed by duration + popularity.
        s += if (artistHit) 25 else -30

        if (c.channel.endsWith(" - Topic", ignoreCase = true)) s += 30 // auto-generated studio audio
        if (c.isVerifiedArtist) s += 15

        if (AUDIO_HINT.containsMatchIn(titleNorm) && !AUDIO_HINT.containsMatchIn(wantedNorm)) s += 15
        if (LYRIC_HINT.containsMatchIn(titleNorm)) s += 6

        for ((marker, penalty) in SOFT_PENALTIES) {
            if (marker.containsMatchIn(titleNorm) && !marker.containsMatchIn(wantedNorm)) s -= penalty
        }

        if (wantedDuration > 0) {
            val diff = abs(c.durationSec - wantedDuration)
            s += when {
                diff <= 3 -> 20
                diff <= 8 -> 12
                diff <= 15 -> 4
                else -> 0
            }
        }

        if (c.viewCount > 0) s += minOf(8, log10(c.viewCount.toDouble() + 1).toInt())
        return s
    }

    // --- text helpers (also used to build the search queries) -------------------------------------------

    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    /** "Song (feat. X) [Remastered]" -> "Song". */
    fun stripDecorations(title: String): String =
        title.replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("\\s-\\s*(remaster(ed)?|\\d{4}.*|single version|album version).*$", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title.trim() }

    private fun tokens(s: String): List<String> =
        normalize(s).split(' ').filter { it.isNotBlank() && it !in NOISE_TOKENS }

    /** "A, B & C" / "A feat. B" / "A x B" -> "A". */
    fun primaryArtist(artist: String): String =
        artist.split(Regex(",|&|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\sx\\s|•", RegexOption.IGNORE_CASE))
            .firstOrNull()?.trim().orEmpty()
}
