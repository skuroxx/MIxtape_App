package com.example.data.innertube

import com.example.audio.TrackMetadataFormatter
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Resilient JSON parser for InnerTubeX YouTube Music responses (WEB_REMIX).
 * Safely extracts home shelves, search results, suggestions, albums, playlists,
 * artists, Up Next radio tracks, and lyrics without crashing on schema variations.
 */
object InnerTubeJsonParser {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseHomeShelves(rawJson: String): List<HomeShelf> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()

        val shelves = mutableListOf<HomeShelf>()
        val carouselRenderers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicCarouselShelfRenderer", carouselRenderers)

        for (carousel in carouselRenderers) {
            val headerObj = carousel["header"]?.asObj()
                ?.get("musicCarouselShelfBasicHeaderRenderer")?.asObj()
            val title = extractRunsText(headerObj?.get("title"))
            val subtitle = extractRunsText(headerObj?.get("strapline"))
            val contents = carousel["contents"]?.asArr() ?: continue

            val items = mutableListOf<BrowseCard>()
            for (entry in contents) {
                val obj = entry.asObj() ?: continue
                obj["musicTwoRowItemRenderer"]?.asObj()?.let { twoRow ->
                    parseTwoRowItem(twoRow)?.let { items.add(it) }
                }
                obj["musicResponsiveListItemRenderer"]?.asObj()?.let { listItem ->
                    parseResponsiveListItem(listItem)?.let { items.add(it) }
                }
            }
            if (items.isNotEmpty() && title.isNotBlank()) {
                shelves.add(
                    HomeShelf(
                        title = title,
                        subtitle = subtitle,
                        items = items.distinctBy { it.id }
                    )
                )
            }
        }

        // Fallback: also capture musicShelfRenderer blocks if present
        if (shelves.isEmpty()) {
            val musicShelves = mutableListOf<JsonObject>()
            collectObjectsByKey(root, "musicShelfRenderer", musicShelves)
            for (shelf in musicShelves) {
                val title = extractRunsText(shelf["title"]).ifBlank { "Featured Tracks" }
                val items = shelf["contents"]?.asArr().orEmpty().mapNotNull { entry ->
                    entry.asObj()?.get("musicResponsiveListItemRenderer")?.asObj()
                        ?.let { parseResponsiveListItem(it) }
                }
                if (items.isNotEmpty()) {
                    shelves.add(HomeShelf(title = title, items = items.distinctBy { it.id }))
                }
            }
        }

        return shelves
    }

    fun parseSearchResults(rawJson: String): SearchResultsBundle {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return SearchResultsBundle()

        val songs = mutableListOf<TrackItem>()
        val albums = mutableListOf<BrowseCard>()
        val artists = mutableListOf<BrowseCard>()
        val playlists = mutableListOf<BrowseCard>()

        // Top card shelf (often the best exact match)
        val cardShelves = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicCardShelfRenderer", cardShelves)
        for (card in cardShelves) {
            val title = extractRunsText(card["title"])
            val subtitle = extractRunsText(card["subtitle"])
            val thumb = extractBestThumbnail(card["thumbnail"])
            val nav = card["title"]?.asObj()?.get("runs")?.asArr()
                ?.firstOrNull()?.asObj()?.get("navigationEndpoint")?.asObj()
                ?: card["onTap"]?.asObj()

            val videoId = nav?.get("watchEndpoint")?.asObj()?.get("videoId")?.str()
            val browseId = nav?.get("browseEndpoint")?.asObj()?.get("browseId")?.str()
            val pageType = nav?.get("browseEndpoint")?.asObj()
                ?.get("browseEndpointContextSupportedConfigs")?.asObj()
                ?.get("browseEndpointContextMusicConfig")?.asObj()
                ?.get("pageType")?.str().orEmpty()

            if (!videoId.isNullOrBlank() && title.isNotBlank()) {
                songs.add(
                    TrackItem(
                        videoId = videoId,
                        title = title,
                        artist = cleanArtistFromSubtitle(subtitle),
                        thumbnailUrl = TrackMetadataFormatter.upscaleArtworkUrl(thumb, 544),
                        durationSeconds = parseDurationFromSubtitle(subtitle),
                        isExplicit = hasExplicitBadge(card)
                    )
                )
            } else if (!browseId.isNullOrBlank() && title.isNotBlank()) {
                val type = inferBrowseType(browseId, pageType, subtitle)
                val item = BrowseCard(
                    id = browseId,
                    title = title,
                    subtitle = subtitle,
                    thumbnailUrl = TrackMetadataFormatter.upscaleArtworkUrl(thumb, 544),
                    type = type,
                    isExplicit = hasExplicitBadge(card)
                )
                when (type) {
                    BrowseItemType.ALBUM -> albums.add(item)
                    BrowseItemType.ARTIST -> artists.add(item)
                    BrowseItemType.PLAYLIST -> playlists.add(item)
                    BrowseItemType.SONG -> Unit
                }
            }
        }

        val listItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", listItems)
        for (renderer in listItems) {
            val parsed = parseResponsiveListItem(renderer) ?: continue
            when (parsed.type) {
                BrowseItemType.SONG -> songs.add(parsed.toTrackItem())
                BrowseItemType.ALBUM -> albums.add(parsed)
                BrowseItemType.ARTIST -> artists.add(parsed)
                BrowseItemType.PLAYLIST -> playlists.add(parsed)
            }
        }

        return SearchResultsBundle(
            songs = songs.distinctBy { it.videoId },
            albums = albums.distinctBy { it.id },
            artists = artists.distinctBy { it.id },
            playlists = playlists.distinctBy { it.id }
        )
    }

    fun parseSearchSuggestions(rawJson: String): List<String> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val suggestions = mutableListOf<String>()
        val renderers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "searchSuggestionRenderer", renderers)
        for (r in renderers) {
            val query = r["navigationEndpoint"]?.asObj()
                ?.get("searchEndpoint")?.asObj()
                ?.get("query")?.str()
                ?: extractRunsText(r["suggestion"])
            if (query.isNotBlank()) {
                suggestions.add(query)
            }
        }
        return suggestions.distinct().take(8)
    }

    fun parseCollectionDetail(
        browseId: String,
        fallbackType: BrowseItemType,
        rawJson: String
    ): BrowseCollectionDetail? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null

        val headerObj = findFirstObjectByKey(root, "musicResponsiveHeaderRenderer")
            ?: findFirstObjectByKey(root, "musicDetailHeaderRenderer")
            ?: findFirstObjectByKey(root, "musicImmersiveHeaderRenderer")
            ?: findFirstObjectByKey(root, "musicVisualHeaderRenderer")

        val title = extractRunsText(headerObj?.get("title")).ifBlank { "Collection" }
        val subtitleParts = listOfNotNull(
            extractRunsText(headerObj?.get("straplineTextOne")).takeIf { it.isNotBlank() },
            extractRunsText(headerObj?.get("subtitle")).takeIf { it.isNotBlank() },
            extractRunsText(headerObj?.get("secondSubtitle")).takeIf { it.isNotBlank() }
        )
        val subtitle = subtitleParts.joinToString(" • ").ifBlank {
            when (fallbackType) {
                BrowseItemType.ALBUM -> "Album"
                BrowseItemType.ARTIST -> "Artist"
                BrowseItemType.PLAYLIST -> "Playlist"
                BrowseItemType.SONG -> "Track"
            }
        }
        val description = extractRunsText(
            headerObj?.get("description")?.asObj()
                ?.get("musicDescriptionShelfRenderer")?.asObj()
                ?.get("description")
                ?: headerObj?.get("description")
        )
        val headerThumb = TrackMetadataFormatter.upscaleArtworkUrl(
            extractBestThumbnail(headerObj?.get("thumbnail")),
            720
        )

        val listItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", listItems)
        // Album header: the artist(s) are in the strapline (or the first non-label part of the subtitle)
        val headerArtist = extractRunsText(headerObj?.get("straplineTextOne")).takeIf { it.isNotBlank() }
            ?: extractRunsText(headerObj?.get("subtitle")).split("•", "·")
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() && !isNonArtistToken(it) &&
                    !it.equals("Album", true) && !it.equals("Single", true) && !it.equals("EP", true) && !it.equals("Playlist", true) }
        val tracks = listItems.mapNotNull { renderer ->
            val card = parseResponsiveListItem(renderer) ?: return@mapNotNull null
            if (card.type != BrowseItemType.SONG) return@mapNotNull null
            val resolvedArtist = when {
                card.subtitle.isNotBlank() && !card.subtitle.equals("Unknown Artist", ignoreCase = true) -> card.subtitle
                fallbackType == BrowseItemType.ARTIST -> title
                fallbackType == BrowseItemType.ALBUM && !headerArtist.isNullOrBlank() -> headerArtist
                subtitle.isNotBlank() && !subtitle.equals("Playlist", ignoreCase = true) && !subtitle.equals("Album", ignoreCase = true) -> {
                    subtitle.split("•").firstOrNull()?.trim().orEmpty().ifBlank { title }
                }
                else -> title
            }
            TrackItem(
                videoId = card.id,
                title = card.title,
                artist = resolvedArtist,
                album = if (fallbackType == BrowseItemType.ALBUM) title else "",
                thumbnailUrl = card.thumbnailUrl.ifBlank { headerThumb },
                durationSeconds = card.durationSeconds,
                isExplicit = card.isExplicit
            )
        }.distinctBy { it.videoId }

        // Extract related carousel shelves (e.g. Artist's Albums, Singles & EPs, Featured on, Fans might also like)
        val relatedShelves = mutableListOf<HomeShelf>()
        val carousels = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicCarouselShelfRenderer", carousels)
        for (carousel in carousels) {
            val cHeader = carousel["header"]?.asObj()
                ?.get("musicCarouselShelfBasicHeaderRenderer")?.asObj()
            val cTitle = extractRunsText(cHeader?.get("title"))
            val cSubtitle = extractRunsText(cHeader?.get("strapline"))
            val contents = carousel["contents"]?.asArr() ?: continue
            val items = mutableListOf<BrowseCard>()
            for (entry in contents) {
                val obj = entry.asObj() ?: continue
                obj["musicTwoRowItemRenderer"]?.asObj()?.let { twoRow ->
                    parseTwoRowItem(twoRow)?.let { items.add(it) }
                }
            }
            if (items.isNotEmpty() && cTitle.isNotBlank()) {
                relatedShelves.add(
                    HomeShelf(
                        title = cTitle,
                        subtitle = cSubtitle,
                        items = items.distinctBy { it.id }
                    )
                )
            }
        }

        return BrowseCollectionDetail(
            id = browseId,
            title = title,
            subtitle = subtitle,
            description = description,
            thumbnailUrl = headerThumb.ifBlank { tracks.firstOrNull()?.thumbnailUrl.orEmpty() },
            type = fallbackType,
            tracks = tracks,
            relatedShelves = relatedShelves.distinctBy { it.title }
        )
    }

    data class NextRadioData(
        val tracks: List<TrackItem>,
        val lyricsBrowseId: String?
    )

    fun parseNextRadio(rawJson: String): NextRadioData {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return NextRadioData(emptyList(), null)

        val tracks = mutableListOf<TrackItem>()
        val panelRenderers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "playlistPanelVideoRenderer", panelRenderers)
        for (renderer in panelRenderers) {
            val videoId = renderer["videoId"]?.str() ?: continue
            val title = extractRunsText(renderer["title"])
            if (title.isBlank()) continue
            val byline = extractRunsText(renderer["shortBylineText"])
                .ifBlank { extractRunsText(renderer["longBylineText"]) }
            val lengthText = extractRunsText(renderer["lengthText"])
            val thumb = extractBestThumbnail(renderer["thumbnail"])
            // longBylineText runs: artist (UC...), album (MPREb...), year. The links are what Now Playing opens.
            val linked = renderer["longBylineText"]?.asObj()?.get("runs")?.asArr().orEmpty().mapNotNull { run ->
                val o = run.asObj() ?: return@mapNotNull null
                val id = o["navigationEndpoint"]?.asObj()?.get("browseEndpoint")?.asObj()?.get("browseId")?.str() ?: return@mapNotNull null
                Triple(id, o["text"]?.str().orEmpty().trim(), Unit)
            }
            val albumRun = linked.firstOrNull { it.first.startsWith("MPREb") }
            tracks.add(
                TrackItem(
                    videoId = videoId,
                    title = title,
                    artist = cleanArtistFromSubtitle(byline),
                    album = albumRun?.second.orEmpty(),
                    thumbnailUrl = TrackMetadataFormatter.upscaleArtworkUrl(thumb, 544),
                    durationSeconds = parseDurationText(lengthText),
                    artistBrowseId = linked.firstOrNull { it.first.startsWith("UC") }?.first,
                    albumBrowseId = albumRun?.first,
                    isExplicit = hasExplicitBadge(renderer)
                )
            )
        }

        // Locate lyrics tab browseId if provided by YouTube Music
        var lyricsBrowseId: String? = null
        val tabs = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "tabRenderer", tabs)
        for (tab in tabs) {
            val tabTitle = tab["title"]?.str().orEmpty()
            val browseId = tab["endpoint"]?.asObj()
                ?.get("browseEndpoint")?.asObj()
                ?.get("browseId")?.str()
            if (!browseId.isNullOrBlank() &&
                (tabTitle.equals("Lyrics", ignoreCase = true) || browseId.startsWith("MPLYt"))
            ) {
                lyricsBrowseId = browseId
                break
            }
        }

        return NextRadioData(
            tracks = tracks.distinctBy { it.videoId },
            lyricsBrowseId = lyricsBrowseId
        )
    }

    fun parseLyricsText(rawJson: String): Pair<String, String>? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val descShelf = findFirstObjectByKey(root, "musicDescriptionShelfRenderer") ?: return null
        val lyrics = extractRunsText(descShelf["description"]).trim()
        if (lyrics.isBlank()) return null
        val footer = extractRunsText(descShelf["footer"]).ifBlank { "Lyrics" }
        return lyrics to footer
    }

    private fun parseTwoRowItem(obj: JsonObject): BrowseCard? {
        val title = extractRunsText(obj["title"])
        if (title.isBlank()) return null
        val subtitle = extractRunsText(obj["subtitle"])
        val thumb = TrackMetadataFormatter.upscaleArtworkUrl(
            extractBestThumbnail(obj["thumbnailRenderer"]),
            544
        )
        val isExplicit = hasExplicitBadge(obj)
        val nav = obj["navigationEndpoint"]?.asObj()
        val watchVideoId = nav?.get("watchEndpoint")?.asObj()?.get("videoId")?.str()
        if (!watchVideoId.isNullOrBlank()) {
            return BrowseCard(
                id = watchVideoId,
                title = title,
                subtitle = cleanArtistFromSubtitle(subtitle),
                thumbnailUrl = thumb,
                type = BrowseItemType.SONG,
                durationSeconds = parseDurationFromSubtitle(subtitle),
                isExplicit = isExplicit
            )
        }
        val browseEndpoint = nav?.get("browseEndpoint")?.asObj()
        val browseId = browseEndpoint?.get("browseId")?.str() ?: return null
        val pageType = browseEndpoint["browseEndpointContextSupportedConfigs"]?.asObj()
            ?.get("browseEndpointContextMusicConfig")?.asObj()
            ?.get("pageType")?.str().orEmpty()
        val type = inferBrowseType(browseId, pageType, subtitle)
        return BrowseCard(
            id = browseId,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = type,
            isExplicit = isExplicit
        )
    }

    private fun parseResponsiveListItem(obj: JsonObject): BrowseCard? {
        val flexColumns = obj["flexColumns"]?.asArr().orEmpty()
        val titleRuns = flexColumns.getOrNull(0)?.asObj()
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.asObj()
            ?.get("text")

        var title = extractRunsText(titleRuns).trim()
        if (title.isBlank()) return null

        // Try extracting artist from all flexColumns (prioritize runs with Artist endpoint)
        val extractedArtist = extractArtistFromFlexColumns(flexColumns)

        val fixedDuration = obj["fixedColumns"]?.asArr()?.firstOrNull()?.asObj()
            ?.get("musicResponsiveListItemFixedColumnRenderer")?.asObj()
            ?.get("text")?.let { extractRunsText(it) }.orEmpty()

        val thumb = TrackMetadataFormatter.upscaleArtworkUrl(
            extractBestThumbnail(obj["thumbnail"]),
            544
        )

        // Check for playable videoId first
        val videoId = obj["playlistItemData"]?.asObj()?.get("videoId")?.str()
            ?: obj["overlay"]?.asObj()
                ?.get("musicItemThumbnailOverlayRenderer")?.asObj()
                ?.get("content")?.asObj()
                ?.get("musicPlayButtonRenderer")?.asObj()
                ?.get("playNavigationEndpoint")?.asObj()
                ?.get("watchEndpoint")?.asObj()
                ?.get("videoId")?.str()
            ?: titleRuns?.asObj()?.get("runs")?.asArr()?.firstOrNull()?.asObj()
                ?.get("navigationEndpoint")?.asObj()
                ?.get("watchEndpoint")?.asObj()
                ?.get("videoId")?.str()

        var finalArtist = extractedArtist
        if (finalArtist.isBlank() || finalArtist.equals("Unknown Artist", ignoreCase = true)) {
            // Check if title has "Artist - Title" format
            if (title.contains(" - ")) {
                val parts = title.split(" - ", limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    finalArtist = parts[0].trim()
                    title = parts[1].trim()
                }
            }
        }
        if (finalArtist.isBlank()) {
            finalArtist = "Unknown Artist"
        }

        val rawSubtitle = flexColumns.drop(1).joinToString(" • ") { col ->
            extractRunsText(
                col.asObj()?.get("musicResponsiveListItemFlexColumnRenderer")?.asObj()?.get("text")
            )
        }

        val isExplicit = hasExplicitBadge(obj)
        if (!videoId.isNullOrBlank()) {
            val duration = parseDurationText(fixedDuration)
                .takeIf { it > 0 }
                ?: parseDurationFromSubtitle(rawSubtitle)
            return BrowseCard(
                id = videoId,
                title = title,
                subtitle = finalArtist,
                thumbnailUrl = thumb,
                type = BrowseItemType.SONG,
                durationSeconds = duration,
                isExplicit = isExplicit
            )
        }

        val browseEndpoint = obj["navigationEndpoint"]?.asObj()?.get("browseEndpoint")?.asObj()
        val browseId = browseEndpoint?.get("browseId")?.str() ?: return null
        val pageType = browseEndpoint["browseEndpointContextSupportedConfigs"]?.asObj()
            ?.get("browseEndpointContextMusicConfig")?.asObj()
            ?.get("pageType")?.str().orEmpty()
        val type = inferBrowseType(browseId, pageType, rawSubtitle)
        return BrowseCard(
            id = browseId,
            title = title,
            subtitle = finalArtist.ifBlank { rawSubtitle },
            thumbnailUrl = thumb,
            type = type,
            isExplicit = isExplicit
        )
    }

    private fun extractArtistFromFlexColumns(flexColumns: List<JsonElement>): String {
        // 1. First pass: look specifically for runs linking to an artist page
        val artistRuns = mutableListOf<String>()
        for (col in flexColumns.drop(1)) {
            val runs = col.asObj()?.get("musicResponsiveListItemFlexColumnRenderer")?.asObj()
                ?.get("text")?.asObj()?.get("runs")?.asArr().orEmpty()
            for (run in runs) {
                val runObj = run.asObj() ?: continue
                val text = runObj["text"]?.str()?.trim().orEmpty()
                if (text.isBlank() || text == "•" || text == "·") continue
                val nav = runObj["navigationEndpoint"]?.asObj()?.get("browseEndpoint")?.asObj()
                val pageType = nav?.get("browseEndpointContextSupportedConfigs")?.asObj()
                    ?.get("browseEndpointContextMusicConfig")?.asObj()
                    ?.get("pageType")?.str().orEmpty()
                val browseId = nav?.get("browseId")?.str().orEmpty()
                if (pageType.contains("ARTIST", ignoreCase = true) || browseId.startsWith("UC")) {
                    artistRuns.add(text)
                }
            }
        }
        if (artistRuns.isNotEmpty()) {
            return artistRuns.map { TrackMetadataFormatter.tidyArtist(it) }.filter { it.isNotBlank() }.distinct().joinToString(", ")
        }

        // 2. Second pass: examine column 1 text and clean tokens
        for (col in flexColumns.drop(1)) {
            val text = extractRunsText(
                col.asObj()?.get("musicResponsiveListItemFlexColumnRenderer")?.asObj()?.get("text")
            )
            val cleaned = cleanArtistFromSubtitle(text)
            if (cleaned.isNotBlank() && !cleaned.equals("Unknown Artist", ignoreCase = true)) {
                return cleaned
            }
        }
        return ""
    }

    private fun inferBrowseType(browseId: String, pageType: String, subtitle: String): BrowseItemType {
        return when {
            pageType.contains("ALBUM", ignoreCase = true) || browseId.startsWith("MPREb") -> BrowseItemType.ALBUM
            pageType.contains("ARTIST", ignoreCase = true) || browseId.startsWith("UC") -> BrowseItemType.ARTIST
            pageType.contains("PLAYLIST", ignoreCase = true) ||
                browseId.startsWith("VL") ||
                browseId.startsWith("PL") ||
                browseId.startsWith("RDCLAK") -> BrowseItemType.PLAYLIST
            subtitle.contains("Album", ignoreCase = true) ||
                subtitle.contains("Single", ignoreCase = true) ||
                subtitle.contains("EP", ignoreCase = true) -> BrowseItemType.ALBUM
            subtitle.contains("Artist", ignoreCase = true) -> BrowseItemType.ARTIST
            else -> BrowseItemType.PLAYLIST
        }
    }

    private fun cleanArtistFromSubtitle(rawSubtitle: String): String {
        if (rawSubtitle.isBlank()) return "Unknown Artist"
        val parts = rawSubtitle.split("•", "·").map { it.trim() }.filter { it.isNotBlank() }
        val filtered = parts.filterNot { token -> isNonArtistToken(token) }
        // Album rows only carry a play count ("37 crore plays"): that is NOT an artist, so say "unknown"
        // and let the caller fall back to the album / playlist artist.
        val candidate = filtered.firstOrNull() ?: ""
        return if (candidate.equals("Song", ignoreCase = true) || candidate.equals("Video", ignoreCase = true)) {
            "Unknown Artist"
        } else {
            TrackMetadataFormatter.joinArtists(candidate, "")
        }
    }

    /** Tokens of a YT Music subtitle that are not an artist: type labels, play/view counts (incl. "lakh"/"crore"), years, durations. */
    private fun isNonArtistToken(token: String): Boolean {
        val t = token.trim()
        if (t.isBlank()) return true
        if (t.equals("Song", ignoreCase = true) || t.equals("Video", ignoreCase = true)) return true
        if (t.contains("plays", ignoreCase = true) ||
            t.contains("views", ignoreCase = true) ||
            t.contains("listeners", ignoreCase = true) ||
            t.contains("streams", ignoreCase = true) ||
            t.contains("subscribers", ignoreCase = true)
        ) return true
        // bare numbers such as "5.3M", "37 crore", "2020"
        if (Regex("^[\\d.,]+\\s*(k|m|b|thousand|million|billion|lakh|crore)?$", RegexOption.IGNORE_CASE).matches(t)) return true
        return parseDurationText(t) > 0
    }

    private fun parseDurationFromSubtitle(subtitle: String): Int {
        val parts = subtitle.split("•", "·").map { it.trim() }
        for (part in parts.reversed()) {
            val sec = parseDurationText(part)
            if (sec > 0) return sec
        }
        return 0
    }

    private fun parseDurationText(text: String): Int {
        val trimmed = text.trim()
        if (!trimmed.contains(":")) return 0
        val segments = trimmed.split(":").mapNotNull { it.toIntOrNull() }
        return when (segments.size) {
            2 -> segments[0] * 60 + segments[1]
            3 -> segments[0] * 3600 + segments[1] * 60 + segments[2]
            else -> 0
        }
    }

    private fun extractRunsText(element: JsonElement?): String {
        val obj = element?.asObj() ?: return ""
        obj["simpleText"]?.str()?.let { return it }
        val runs = obj["runs"]?.asArr() ?: return ""
        return runs.mapNotNull { it.asObj()?.get("text")?.str() }.joinToString("")
    }

    private fun extractBestThumbnail(element: JsonElement?): String {
        val obj = element?.asObj() ?: return ""
        val thumbList = obj["musicThumbnailRenderer"]?.asObj()
            ?.get("thumbnail")?.asObj()
            ?.get("thumbnails")?.asArr()
            ?: obj["croppedSquareThumbnailRenderer"]?.asObj()
                ?.get("thumbnail")?.asObj()
                ?.get("thumbnails")?.asArr()
            ?: obj["thumbnails"]?.asArr()
            ?: return ""
        return thumbList.lastOrNull()?.asObj()?.get("url")?.str().orEmpty()
    }

    private fun collectObjectsByKey(
        element: JsonElement,
        targetKey: String,
        results: MutableList<JsonObject>
    ) {
        when (element) {
            is JsonObject -> {
                for ((key, value) in element) {
                    if (key == targetKey && value is JsonObject) {
                        results.add(value)
                    } else {
                        collectObjectsByKey(value, targetKey, results)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    collectObjectsByKey(item, targetKey, results)
                }
            }
            else -> Unit
        }
    }

    private fun findFirstObjectByKey(element: JsonElement, targetKey: String): JsonObject? {
        when (element) {
            is JsonObject -> {
                for ((key, value) in element) {
                    if (key == targetKey && value is JsonObject) return value
                    val nested = findFirstObjectByKey(value, targetKey)
                    if (nested != null) return nested
                }
            }
            is JsonArray -> {
                for (item in element) {
                    val nested = findFirstObjectByKey(item, targetKey)
                    if (nested != null) return nested
                }
            }
            else -> Unit
        }
        return null
    }

    fun hasExplicitBadge(obj: JsonObject?): Boolean {
        if (obj == null) return false
        return badgeArrayHasExplicit(obj["badges"]?.asArr()) ||
            badgeArrayHasExplicit(obj["subtitleBadges"]?.asArr())
    }

    private fun badgeArrayHasExplicit(badges: JsonArray?): Boolean {
        if (badges == null) return false
        return badges.any { entry ->
            val badge = entry.asObj()?.get("musicInlineBadgeRenderer")?.asObj() ?: return@any false
            val iconType = badge["icon"]?.asObj()?.get("iconType")?.str()
            val accLabel = badge["accessibilityData"]?.asObj()
                ?.get("accessibilityData")?.asObj()
                ?.get("label")?.str()
            iconType == "MUSIC_EXPLICIT_BADGE" ||
                accLabel.equals("Explicit", ignoreCase = true)
        }
    }

    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArr(): JsonArray? = this as? JsonArray
    private fun JsonElement.str(): String? = runCatching { this.jsonPrimitive.contentOrNull }.getOrNull()
}
