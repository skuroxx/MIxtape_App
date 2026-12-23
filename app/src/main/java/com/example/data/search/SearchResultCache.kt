package com.example.data.search

import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * The last few searches and their results, kept on disk. Two jobs:
 *  - a search you already made shows at once while the fresh answer loads (instant repeat searches);
 *  - with no connection, the saved answer is shown instead of an error.
 * Pure JVM (no Android types) so it can be unit tested; [file] null keeps it in memory only.
 */
class SearchResultCache(
    private val file: File?,
    private val maxEntries: Int = 20,
    private val maxAgeMs: Long = 7L * 24 * 60 * 60 * 1000,
    private val now: () -> Long = System::currentTimeMillis
) {
    data class Entry(val bundle: SearchResultsBundle, val savedAtMs: Long)

    private val entries = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > maxEntries
    }
    private var loaded = false

    private fun key(query: String, category: String) = category + "|" + query.trim().lowercase()

    @Synchronized
    fun get(query: String, category: String): Entry? {
        ensureLoaded()
        val entry = entries[key(query, category)] ?: return null
        return entry.takeIf { now() - it.savedAtMs <= maxAgeMs }
    }

    @Synchronized
    fun put(query: String, category: String, bundle: SearchResultsBundle) {
        if (bundle.isEmpty) return   // an empty answer is not worth showing again
        ensureLoaded()
        entries[key(query, category)] = Entry(bundle, now())
        persist()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val text = runCatching { file?.takeIf { it.isFile }?.readText() }.getOrNull() ?: return
        decodeAll(text).forEach { (k, v) -> entries[k] = v }
    }

    private fun persist() {
        val target = file ?: return
        runCatching {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(encodeAll(entries))
            if (!tmp.renameTo(target)) { target.writeText(tmp.readText()); tmp.delete() }
        }
    }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        fun encodeAll(map: Map<String, Entry>): String = buildJsonObject {
            map.forEach { (k, e) ->
                put(k, buildJsonObject {
                    put("t", e.savedAtMs)
                    put("songs", buildJsonArray { e.bundle.songs.forEach { add(track(it)) } })
                    put("albums", buildJsonArray { e.bundle.albums.forEach { add(card(it)) } })
                    put("artists", buildJsonArray { e.bundle.artists.forEach { add(card(it)) } })
                    put("playlists", buildJsonArray { e.bundle.playlists.forEach { add(card(it)) } })
                })
            }
        }.toString()

        fun decodeAll(text: String): Map<String, Entry> {
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
            val out = LinkedHashMap<String, Entry>()
            for ((k, v) in root) {
                val o = v as? JsonObject ?: continue
                val saved = (o["t"] as? JsonPrimitive)?.longOrNull ?: continue
                out[k] = Entry(
                    SearchResultsBundle(
                        songs = o.list("songs").mapNotNull(::trackOf),
                        albums = o.list("albums").mapNotNull(::cardOf),
                        artists = o.list("artists").mapNotNull(::cardOf),
                        playlists = o.list("playlists").mapNotNull(::cardOf)
                    ),
                    saved
                )
            }
            return out
        }

        private fun JsonObject.list(name: String): List<JsonObject> =
            (this[name] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

        private fun track(t: TrackItem): JsonElement = buildJsonObject {
            put("id", t.videoId); put("title", t.title); put("artist", t.artist); put("album", t.album)
            put("thumb", t.thumbnailUrl); put("dur", t.durationSeconds); put("explicit", t.isExplicit)
            t.artistBrowseId?.let { put("artistId", it) }
            t.albumBrowseId?.let { put("albumId", it) }
        }

        private fun trackOf(o: JsonObject): TrackItem? = TrackItem(
            videoId = o.str("id") ?: return null,
            title = o.str("title") ?: return null,
            artist = o.str("artist").orEmpty(),
            album = o.str("album").orEmpty(),
            thumbnailUrl = o.str("thumb").orEmpty(),
            durationSeconds = (o["dur"] as? JsonPrimitive)?.intOrNull ?: 0,
            artistBrowseId = o.str("artistId"),
            albumBrowseId = o.str("albumId"),
            isExplicit = (o["explicit"] as? JsonPrimitive)?.booleanOrNull ?: false
        )

        private fun card(c: BrowseCard): JsonElement = buildJsonObject {
            put("id", c.id); put("title", c.title); put("sub", c.subtitle); put("thumb", c.thumbnailUrl)
            put("type", c.type.name); put("dur", c.durationSeconds); put("explicit", c.isExplicit)
            c.params?.let { put("params", it) }
        }

        private fun cardOf(o: JsonObject): BrowseCard? = BrowseCard(
            id = o.str("id") ?: return null,
            title = o.str("title") ?: return null,
            subtitle = o.str("sub").orEmpty(),
            thumbnailUrl = o.str("thumb").orEmpty(),
            type = runCatching { BrowseItemType.valueOf(o.str("type") ?: return null) }.getOrNull() ?: return null,
            durationSeconds = (o["dur"] as? JsonPrimitive)?.intOrNull ?: 0,
            params = o.str("params"),
            isExplicit = (o["explicit"] as? JsonPrimitive)?.booleanOrNull ?: false
        )
    }
}
