package com.example.data.search

import com.example.data.constants.SearchCategory
import com.example.data.constants.YtParams
import com.example.data.model.SearchResultItem
import com.example.data.music.InnerTubeMusicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Service for category-isolated InnerTube search.
 *
 * Rules:
 * - Direct POST to InnerTube's search endpoint with context.client.clientName = "WEB_REMIX"
 * - Calls specific category search functions with category-isolated params tokens
 * - Never does general search then client-side filtering
 * - Does not fall back to general search if no results found
 * - Results cached for ~5 minutes by (query, category)
 */
class InnerTubeCategorySearchService(
    private val musicApi: InnerTubeMusicApi,
    private val cache: SearchCache = SearchCache()
) {

    /**
     * Search specifically for Songs using InnerTube WEB_REMIX with YtParams.SONGS.
     */
    suspend fun searchSongs(query: String): Result<List<SearchResultItem>> {
        return searchByCategory(query, SearchCategory.SONGS)
    }

    /**
     * Search specifically for Albums using InnerTube WEB_REMIX with YtParams.ALBUMS.
     */
    suspend fun searchAlbums(query: String): Result<List<SearchResultItem>> {
        return searchByCategory(query, SearchCategory.ALBUMS)
    }

    /**
     * Search specifically for Artists using InnerTube WEB_REMIX with YtParams.ARTISTS.
     */
    suspend fun searchArtists(query: String): Result<List<SearchResultItem>> {
        return searchByCategory(query, SearchCategory.ARTISTS)
    }

    /**
     * Search specifically for Playlists using InnerTube WEB_REMIX with YtParams.PLAYLISTS.
     */
    suspend fun searchPlaylists(query: String): Result<List<SearchResultItem>> {
        return searchByCategory(query, SearchCategory.PLAYLISTS)
    }

    suspend fun search(query: String, category: SearchCategory): Result<List<SearchResultItem>> {
        return searchByCategory(query, category)
    }

    private suspend fun searchByCategory(
        query: String,
        category: SearchCategory
    ): Result<List<SearchResultItem>> = withContext(Dispatchers.IO) {
        val cleanQuery = SearchQueryRefiner.refineQuery(query)
        if (cleanQuery.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        // Check 5-minute cache
        val cached = cache.get(cleanQuery, category)
        if (cached != null) {
            return@withContext Result.success(cached)
        }

        try {
            // Sends refined query + corresponding category params + WEB_REMIX context
            val rawJson = musicApi.search(
                query = cleanQuery,
                params = category.params
            )

            val parsed = SearchQueryRefiner.rankResults(
                query = cleanQuery,
                category = category,
                results = CategorySearchParser.parseCategoryResults(rawJson, category)
            )
            if (parsed.isNotEmpty()) cache.put(cleanQuery, category, parsed)
            Result.success(parsed)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
