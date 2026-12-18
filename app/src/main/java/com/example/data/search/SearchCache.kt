package com.example.data.search

import android.util.LruCache
import com.example.data.constants.SearchCategory
import com.example.data.model.SearchResultItem

/**
 * Bounded in-memory LRU cache for category-isolated InnerTube search results.
 * Caches up to 40 queries for ~5 minutes by (query.trim().lowercase(), category).
 */
class SearchCache(private val ttlMs: Long = 5 * 60 * 1000L) {

    private data class CacheEntry(
        val results: List<SearchResultItem>,
        val timestamp: Long
    )

    private val cache = LruCache<Pair<String, SearchCategory>, CacheEntry>(40)

    fun get(query: String, category: SearchCategory): List<SearchResultItem>? {
        val key = normalizeKey(query, category)
        val entry = cache.get(key) ?: return null
        if (System.currentTimeMillis() - entry.timestamp > ttlMs) {
            cache.remove(key)
            return null
        }
        return entry.results
    }

    fun put(query: String, category: SearchCategory, results: List<SearchResultItem>) {
        val key = normalizeKey(query, category)
        cache.put(key, CacheEntry(results, System.currentTimeMillis()))
    }

    fun clear() {
        cache.evictAll()
    }

    private fun normalizeKey(query: String, category: SearchCategory): Pair<String, SearchCategory> {
        return query.trim().lowercase() to category
    }
}
