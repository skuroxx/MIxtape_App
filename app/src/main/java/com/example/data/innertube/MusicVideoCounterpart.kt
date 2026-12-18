package com.example.data.innertube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * YouTube Music marks every track as an audio-only "Art Track" (ATV, a still cover), an official music video (OMV),
 * user-uploaded video (UGC) etc., and links a song to its video through the "counterpart" of the watch-next entry
 * (the same link the official app's Song/Video switch uses). Reading it is exact; searching by title is a guess.
 * Pure JSON logic: no Android types.
 */
object MusicVideoCounterpart {
    const val ATV = "MUSIC_VIDEO_TYPE_ATV"
    const val OMV = "MUSIC_VIDEO_TYPE_OMV"
    const val UGC = "MUSIC_VIDEO_TYPE_UGC"
    const val OFFICIAL_SOURCE = "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC"

    data class Entry(val videoId: String, val type: String?)

    /** [videoId] to play as the music video, and whether the requested track itself is audio only (a still cover). */
    data class Decision(val videoId: String?, val ownIsAudioOnly: Boolean, val ownType: String? = null)

    /** A search result is a usable music video when it is not an auto-generated "- Topic" upload and its full title holds the song's [wantedCore] title. */
    fun isCandidate(title: String, channel: String, wantedCore: String): Boolean =
        !channel.trim().endsWith("- Topic", ignoreCase = true) &&
            (wantedCore.length < 3 || title.lowercase().filter { it.isLetterOrDigit() }.contains(wantedCore))

    private val notTheVideo = listOf("lyric", "audio", "visualizer", "visualiser", "live", "cover", "remix", "slowed", "sped up", "reverb", "karaoke", "instrumental", "reaction", "8d", "nightcore")

    /**
     * Lower is better. Ranks search hits so the artist's own official video beats re-uploads, lyric / audio / visualizer
     * cuts and fan edits. A word the wanted song title itself contains (a song called "Live Forever") is not held against a hit.
     */
    fun searchScore(title: String, channel: String, artist: String, wantedTitle: String, durDiffSec: Int): Int {
        val t = title.lowercase()
        val wanted = wantedTitle.lowercase()
        var score = durDiffSec
        if (!(t.contains("official") || t.contains("video"))) score += 10
        score += notTheVideo.count { t.contains(it) && !wanted.contains(it) } * 40
        val ch = channel.lowercase().filter { it.isLetterOrDigit() }
        val a = artist.lowercase().filter { it.isLetterOrDigit() }
        val ownChannel = ch.endsWith("vevo") || (a.length >= 2 && (ch.startsWith(a) || ch.contains(a)))
        if (ownChannel) score -= 60
        return score
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun rank(type: String?): Int = when (type) {
        OMV -> 0
        OFFICIAL_SOURCE -> 1
        UGC -> 2
        null -> 3        // unknown type: usable, but behind anything known to be a real video
        else -> 99       // ATV (audio only) and anything else: never a video
    }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** First value stored under [key] anywhere below [node]. */
    private fun findString(node: JsonElement?, key: String): String? {
        when (node) {
            is JsonObject -> {
                node[key]?.str()?.let { return it }
                for (v in node.values) findString(v, key)?.let { return it }
            }
            is JsonArray -> for (v in node) findString(v, key)?.let { return it }
            else -> Unit
        }
        return null
    }

    private fun findWrapper(node: JsonElement?, videoId: String): JsonObject? {
        when (node) {
            is JsonObject -> {
                val wrapper = node["playlistPanelVideoWrapperRenderer"].obj()
                if (wrapper != null) {
                    val primary = wrapper["primaryRenderer"].obj()?.get("playlistPanelVideoRenderer").obj()
                    if (primary?.get("videoId").str() == videoId) return wrapper
                }
                for (v in node.values) findWrapper(v, videoId)?.let { return it }
            }
            is JsonArray -> for (v in node) findWrapper(v, videoId)?.let { return it }
            else -> Unit
        }
        return null
    }

    private fun entryOf(renderer: JsonObject?): Entry? {
        val id = renderer?.get("videoId").str() ?: return null
        return Entry(id, findString(renderer, "musicVideoType"))
    }

    /** Decides which video id to show for [requestedVideoId] from a raw `next` response. Null response parts => no opinion. */
    fun decide(rawNextJson: String, requestedVideoId: String): Decision? {
        val root = runCatching { json.parseToJsonElement(rawNextJson) }.getOrNull() ?: return null
        val wrapper = findWrapper(root, requestedVideoId) ?: return null
        val own = entryOf(wrapper["primaryRenderer"].obj()?.get("playlistPanelVideoRenderer").obj())
            ?: Entry(requestedVideoId, null)
        val counterpart = (wrapper["counterpart"] as? JsonArray)
            ?.mapNotNull { entryOf(it.obj()?.get("counterpartRenderer").obj()?.get("playlistPanelVideoRenderer").obj()) }
            .orEmpty()
        val best = (listOf(own) + counterpart).filter { rank(it.type) < 99 }.minByOrNull { rank(it.type) }
        return Decision(videoId = best?.videoId, ownIsAudioOnly = own.type == ATV, ownType = own.type)
    }
}
