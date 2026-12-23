package com.example.data.search

import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SearchResultCacheTest {
    private val bundle = SearchResultsBundle(
        songs = listOf(TrackItem("v1", "Song", "Artist", "Album", "http://t/1", 200, "UCa", "MPa", true)),
        albums = listOf(BrowseCard("a1", "Album", "Artist", "http://t/2", BrowseItemType.ALBUM, 0, "p", false)),
        artists = listOf(BrowseCard("r1", "Artist", "1M", "http://t/3", BrowseItemType.ARTIST)),
        playlists = listOf(BrowseCard("l1", "List", "Me", "http://t/4", BrowseItemType.PLAYLIST))
    )

    @Test
    fun aSavedSearchComesBackForTheSameQueryAndCategoryIgnoringCaseAndSpaces() {
        val cache = SearchResultCache(file = null)
        cache.put("  Daft Punk ", "ALL", bundle)
        assertEquals(bundle, cache.get("daft punk", "ALL")?.bundle)
        assertNull(cache.get("daft punk", "SONGS"))
    }

    @Test
    fun emptyAnswersAreNotKept() {
        val cache = SearchResultCache(file = null)
        cache.put("nothing", "ALL", SearchResultsBundle())
        assertNull(cache.get("nothing", "ALL"))
    }

    @Test
    fun theOldestSearchIsDroppedPastTheLimit() {
        val cache = SearchResultCache(file = null, maxEntries = 2)
        cache.put("a", "ALL", bundle); cache.put("b", "ALL", bundle); cache.put("c", "ALL", bundle)
        assertNull(cache.get("a", "ALL"))
        assertNotNull(cache.get("c", "ALL"))
    }

    @Test
    fun entriesExpireAfterTheMaximumAge() {
        var clock = 0L
        val cache = SearchResultCache(file = null, maxAgeMs = 1_000, now = { clock })
        cache.put("a", "ALL", bundle)
        clock = 2_000
        assertNull(cache.get("a", "ALL"))
    }

    @Test
    fun theFileFormatRoundTripsEveryField() {
        val text = SearchResultCache.encodeAll(mapOf("ALL|x" to SearchResultCache.Entry(bundle, 42L)))
        val back = SearchResultCache.decodeAll(text)
        assertEquals(bundle, back["ALL|x"]?.bundle)
        assertEquals(42L, back["ALL|x"]?.savedAtMs)
    }

    @Test
    fun garbageOnDiskIsIgnored() {
        assertEquals(emptyMap<String, SearchResultCache.Entry>(), SearchResultCache.decodeAll("not json"))
    }
}
