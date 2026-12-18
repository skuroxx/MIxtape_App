package com.example.data.search

import com.example.data.constants.SearchCategory
import com.example.data.innertube.InnerTubeJsonParser
import com.example.data.model.BrowseItemType
import com.example.data.model.SearchResultItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

object CategorySearchParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Parses YouTube Music InnerTube search response json strictly for the requested category.
     * Extracts only:
     * - musicShelfRenderer
     * - musicCardShelfRenderer
     * - musicResponsiveListItemRenderer
     * Strictly ignores recommendation shelves (e.g. musicCarouselShelfRenderer).
     * Filters out any item that does not match the requested category.
     */
    fun parseCategoryResults(rawJson: String, category: SearchCategory): List<SearchResultItem> {
        val root = try {
            json.parseToJsonElement(rawJson)
        } catch (_: Exception) {
            return emptyList()
        }

        val results = mutableListOf<SearchResultItem>()

        // 1. Check for card shelf (hero / top result) if directly on sectionListRenderer
        val cardShelves = mutableListOf<JsonObject>()
        collectDirectCardShelves(root, cardShelves)
        for (cardShelf in cardShelves) {
            parseCardShelf(cardShelf, category)?.let { item ->
                if (matchesCategory(item.type, category)) {
                    results.add(item)
                }
            }
        }

        // 2. Collect musicShelfRenderer sections (excluding recommendation carousels)
        val musicShelves = mutableListOf<JsonObject>()
        collectMusicShelves(root, musicShelves)

        for (shelf in musicShelves) {
            val contents = shelf["contents"]?.optArray ?: continue
            for (element in contents) {
                val itemObj = element.optObject ?: continue
                val responsiveRenderer = itemObj["musicResponsiveListItemRenderer"]?.optObject
                if (responsiveRenderer != null) {
                    val parsedItem = parseResponsiveListItem(responsiveRenderer, category)
                    if (parsedItem != null && matchesCategory(parsedItem.type, category)) {
                        results.add(parsedItem)
                    }
                }
            }
        }

        // De-duplicate by ID while maintaining order
        return results.distinctBy { it.id }
    }

    private fun matchesCategory(type: BrowseItemType, category: SearchCategory): Boolean {
        return when (category) {
            SearchCategory.ALL -> true
            SearchCategory.SONGS -> type == BrowseItemType.SONG
            SearchCategory.ALBUMS -> type == BrowseItemType.ALBUM
            SearchCategory.ARTISTS -> type == BrowseItemType.ARTIST
            SearchCategory.PLAYLISTS -> type == BrowseItemType.PLAYLIST
        }
    }

    private fun parseCardShelf(cardShelf: JsonObject, category: SearchCategory): SearchResultItem? {
        val title = cardShelf["title"]?.extractRunsText()?.trim().orEmpty()
        val subtitle = cardShelf["subtitle"]?.extractRunsText()?.trim().orEmpty()
        val thumbnail = cardShelf["thumbnail"]?.extractBestThumbnail()

        // Extract navigation endpoint or play navigation endpoint
        val onTap = cardShelf["onTap"]?.optObject
        val browseEndpoint = onTap?.get("browseEndpoint")?.optObject
            ?: cardShelf["title"]?.optObject?.get("runs")?.optArray?.firstOrNull()?.optObject
                ?.get("navigationEndpoint")?.optObject?.get("browseEndpoint")?.optObject

        val watchEndpoint = onTap?.get("watchEndpoint")?.optObject
            ?: cardShelf["buttons"]?.optArray?.firstNotNullOfOrNull {
                it.optObject?.get("buttonRenderer")?.optObject
                    ?.get("navigationEndpoint")?.optObject?.get("watchEndpoint")?.optObject
            }

        val videoId = watchEndpoint?.get("videoId")?.optPrimitive?.content
        val browseId = browseEndpoint?.get("browseId")?.optPrimitive?.content
        val pageType = browseEndpoint?.get("browseEndpointContextSupportedConfigs")?.optObject
            ?.get("browseEndpointContextMusicConfig")?.optObject
            ?.get("pageType")?.optPrimitive?.content.orEmpty()

        val type: BrowseItemType = when {
            videoId != null && category == SearchCategory.SONGS -> BrowseItemType.SONG
            browseId != null -> inferBrowseType(browseId, pageType, subtitle)
            category == SearchCategory.SONGS -> BrowseItemType.SONG
            category == SearchCategory.ALBUMS -> BrowseItemType.ALBUM
            category == SearchCategory.ARTISTS -> BrowseItemType.ARTIST
            category == SearchCategory.PLAYLISTS -> BrowseItemType.PLAYLIST
            else -> BrowseItemType.SONG
        }

        val id = when (type) {
            BrowseItemType.SONG -> videoId ?: browseId ?: return null
            else -> browseId ?: videoId ?: return null
        }

        if (title.isBlank()) return null

        val artist = cleanArtist(subtitle, type)
        val duration = parseDurationFromSubtitle(subtitle)

        return SearchResultItem(
            id = id,
            type = type,
            title = title,
            artist = artist,
            thumbnail = thumbnail.orEmpty(),
            duration = duration ?: 0L,
            isExplicit = InnerTubeJsonParser.hasExplicitBadge(cardShelf)
        )
    }

    private fun parseResponsiveListItem(
        renderer: JsonObject,
        category: SearchCategory
    ): SearchResultItem? {
        val flexColumns = renderer["flexColumns"]?.optArray ?: return null
        if (flexColumns.isEmpty()) return null

        val column0 = flexColumns.getOrNull(0)?.optObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.optObject
        val column1 = flexColumns.getOrNull(1)?.optObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.optObject

        val title = column0?.get("text")?.extractRunsText()?.trim().orEmpty()
        if (title.isBlank()) return null

        val playlistItemData = renderer["playlistItemData"]?.optObject
        val videoId = playlistItemData?.get("videoId")?.optPrimitive?.content
            ?: renderer["overlay"]?.optObject
                ?.get("musicItemThumbnailOverlayRenderer")?.optObject
                ?.get("content")?.optObject
                ?.get("musicPlayButtonRenderer")?.optObject
                ?.get("playNavigationEndpoint")?.optObject
                ?.get("watchEndpoint")?.optObject
                ?.get("videoId")?.optPrimitive?.content

        val navigationEndpoint = renderer["navigationEndpoint"]?.optObject
            ?: column0?.get("text")?.optObject?.get("runs")?.optArray?.firstOrNull()?.optObject
                ?.get("navigationEndpoint")?.optObject

        val browseEndpoint = navigationEndpoint?.get("browseEndpoint")?.optObject
        val browseId = browseEndpoint?.get("browseId")?.optPrimitive?.content
        val pageType = browseEndpoint?.get("browseEndpointContextSupportedConfigs")?.optObject
            ?.get("browseEndpointContextMusicConfig")?.optObject
            ?.get("pageType")?.optPrimitive?.content.orEmpty()

        val subtitleRuns = column1?.get("text")?.optObject?.get("runs")?.optArray
        val subtitle = column1?.get("text")?.extractRunsText()?.trim().orEmpty()

        val type: BrowseItemType = when {
            videoId != null && (browseId == null || category == SearchCategory.SONGS) -> BrowseItemType.SONG
            browseId != null -> inferBrowseType(browseId, pageType, subtitle)
            videoId != null -> BrowseItemType.SONG
            category == SearchCategory.SONGS -> BrowseItemType.SONG
            category == SearchCategory.ALBUMS -> BrowseItemType.ALBUM
            category == SearchCategory.ARTISTS -> BrowseItemType.ARTIST
            category == SearchCategory.PLAYLISTS -> BrowseItemType.PLAYLIST
            else -> BrowseItemType.SONG
        }

        val id = when (type) {
            BrowseItemType.SONG -> videoId ?: browseId ?: return null
            else -> browseId ?: videoId ?: return null
        }

        val artist = extractArtistFromFlexColumns(flexColumns) ?: cleanArtist(subtitle, type)
        val thumbnail = renderer["thumbnail"]?.extractBestThumbnail()
        val duration = parseDurationFromSubtitle(subtitle)

        return SearchResultItem(
            id = id,
            type = type,
            title = title,
            artist = artist,
            thumbnail = thumbnail.orEmpty(),
            duration = duration ?: 0L,
            isExplicit = InnerTubeJsonParser.hasExplicitBadge(renderer)
        )
    }

    private fun collectDirectCardShelves(element: JsonElement, output: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                val cardShelf = element["musicCardShelfRenderer"]?.optObject
                if (cardShelf != null) {
                    output.add(cardShelf)
                }
                for ((key, value) in element) {
                    // Do not descend into recommendation carousels
                    if (key != "musicCarouselShelfRenderer") {
                        collectDirectCardShelves(value, output)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    collectDirectCardShelves(item, output)
                }
            }
            else -> Unit
        }
    }

    private fun collectMusicShelves(element: JsonElement, output: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                // Strictly ignore musicCarouselShelfRenderer
                if (element.containsKey("musicCarouselShelfRenderer")) {
                    return
                }

                val musicShelf = element["musicShelfRenderer"]?.optObject
                if (musicShelf != null) {
                    output.add(musicShelf)
                }

                for ((key, value) in element) {
                    if (key != "musicCarouselShelfRenderer") {
                        collectMusicShelves(value, output)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    collectMusicShelves(item, output)
                }
            }
            else -> Unit
        }
    }

    private fun extractArtistFromFlexColumns(flexColumns: List<JsonElement>): String? {
        if (flexColumns.size < 2) return null
        val column1 = flexColumns.getOrNull(1)?.optObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.optObject
        val runs = column1?.get("text")?.optObject?.get("runs")?.optArray ?: return null

        for (run in runs) {
            val runObj = run.optObject ?: continue
            val text = runObj["text"]?.optPrimitive?.content?.trim().orEmpty()
            if (text.isEmpty() || text == "•" || text == "|") continue

            val pageType = runObj["navigationEndpoint"]?.optObject
                ?.get("browseEndpoint")?.optObject
                ?.get("browseEndpointContextSupportedConfigs")?.optObject
                ?.get("browseEndpointContextMusicConfig")?.optObject
                ?.get("pageType")?.optPrimitive?.content.orEmpty()

            if (pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                return text
            }
        }

        // Fallback: first non-separator run in column 1
        for (run in runs) {
            val text = run.optObject?.get("text")?.optPrimitive?.content?.trim().orEmpty()
            if (text.isNotEmpty() && text != "•" && text != "|" && !text.contains(":")) {
                return text
            }
        }
        return null
    }

    private fun inferBrowseType(browseId: String, pageType: String, subtitle: String): BrowseItemType {
        val p = pageType.uppercase(Locale.US)
        val s = subtitle.lowercase(Locale.US).trim()
        return when {
            p.contains("ALBUM") || browseId.startsWith("MPREb") -> BrowseItemType.ALBUM
            p.contains("ARTIST") || browseId.startsWith("UC") -> BrowseItemType.ARTIST
            p.contains("PLAYLIST") || browseId.startsWith("VL") || browseId.startsWith("PL") -> BrowseItemType.PLAYLIST
            s == "album" || s == "ep" || s == "single" || s.startsWith("album •") || s.startsWith("ep •") || s.startsWith("single •") -> BrowseItemType.ALBUM
            s == "artist" || s.startsWith("artist •") -> BrowseItemType.ARTIST
            s == "playlist" || s.startsWith("playlist •") -> BrowseItemType.PLAYLIST
            else -> BrowseItemType.PLAYLIST
        }
    }

    private fun cleanArtist(subtitle: String, type: BrowseItemType): String {
        if (subtitle.isBlank()) return ""
        val parts = subtitle.split("•", "·", "|").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return subtitle

        return when (type) {
            BrowseItemType.ARTIST -> parts.firstOrNull { !it.equals("Artist", ignoreCase = true) } ?: subtitle
            BrowseItemType.ALBUM -> parts.firstOrNull { !it.equals("Album", ignoreCase = true) && !it.equals("EP", ignoreCase = true) && !it.equals("Single", ignoreCase = true) } ?: parts.first()
            BrowseItemType.PLAYLIST -> parts.firstOrNull { !it.equals("Playlist", ignoreCase = true) } ?: parts.first()
            BrowseItemType.SONG -> parts.first()
        }
    }

    private fun parseDurationFromSubtitle(subtitle: String): Long? {
        val match = Regex("""(\d{1,2}:\d{2}(?::\d{2})?)""").find(subtitle) ?: return null
        return parseDurationText(match.groupValues[1])
    }

    private fun parseDurationText(durationText: String): Long? {
        val parts = durationText.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private fun JsonElement.extractRunsText(): String {
        val runs = when (this) {
            is JsonObject -> this["runs"]?.optArray ?: return this.optPrimitive?.content.orEmpty()
            is JsonArray -> this
            else -> return ""
        }
        val sb = StringBuilder()
        for (run in runs) {
            val text = run.optObject?.get("text")?.optPrimitive?.content
            if (!text.isNullOrEmpty()) {
                sb.append(text)
            }
        }
        return sb.toString()
    }

    private fun JsonElement.extractBestThumbnail(): String? {
        val thumbnails = when (this) {
            is JsonObject -> {
                this["thumbnails"]?.optArray
                    ?: this["thumbnail"]?.optObject?.get("thumbnails")?.optArray
                    ?: this["musicThumbnailRenderer"]?.optObject?.get("thumbnail")?.optObject?.get("thumbnails")?.optArray
            }
            is JsonArray -> this
            else -> null
        } ?: return null

        var bestUrl: String? = null
        var maxDim = -1
        for (thumb in thumbnails) {
            val obj = thumb.optObject ?: continue
            val url = obj["url"]?.optPrimitive?.content ?: continue
            val width = obj["width"]?.optPrimitive?.content?.toIntOrNull() ?: 0
            val height = obj["height"]?.optPrimitive?.content?.toIntOrNull() ?: 0
            val dim = width * height
            if (bestUrl == null || dim > maxDim) {
                bestUrl = url
                maxDim = dim
            }
        }
        return bestUrl
    }

    private val JsonElement.optObject: JsonObject?
        get() = this as? JsonObject

    private val JsonElement.optArray: JsonArray?
        get() = this as? JsonArray

    private val JsonElement.optPrimitive
        get() = runCatching { this.jsonPrimitive }.getOrNull()
}
