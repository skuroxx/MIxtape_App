package com.example.ui.screens

import com.example.data.model.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrderingTest {
    private val a = TrackItem("1", "Beta", "Zed", durationSeconds = 100)
    private val b = TrackItem("2", "alpha", "Yan", durationSeconds = 300)
    private val c = TrackItem("3", "Gamma", "Yan", durationSeconds = 200)
    private val all = listOf(a, b, c)

    @Test fun defaultKeepsTheGivenOrder() = assertEquals(all, LibraryOrdering.sortTracks(all, LibraryOrdering.DEFAULT))

    @Test fun titleSortIgnoresCase() = assertEquals(listOf(b, a, c), LibraryOrdering.sortTracks(all, LibraryOrdering.TITLE))

    @Test fun artistSortBreaksTiesByTitle() = assertEquals(listOf(b, c, a), LibraryOrdering.sortTracks(all, LibraryOrdering.ARTIST))

    @Test fun longestFirst() = assertEquals(listOf(b, c, a), LibraryOrdering.sortTracks(all, LibraryOrdering.LONGEST))

    @Test fun downloadedOnlyKeepsJustTheDownloadedOnes() {
        assertEquals(listOf(a, c), LibraryOrdering.downloadedOnly(all, setOf("1", "3"), true))
        assertEquals(all, LibraryOrdering.downloadedOnly(all, setOf("1"), false))
    }

    @Test fun playlistsDefaultToNewestFirst() {
        val items = listOf("x" to 1L, "y" to 3L, "z" to 2L)
        val out = LibraryOrdering.sortPlaylists(items, LibraryOrdering.DEFAULT, { it.first }, { it.second }, { 0 })
        assertEquals(listOf("y", "z", "x"), out.map { it.first })
    }

    @Test fun aMosaicNeedsFourDifferentCovers() {
        assertEquals(listOf("a", "b", "c", "d"), LibraryOrdering.mosaicCovers("p", listOf("a", "a", "b", "c", "d", "e")))
        assertEquals(listOf("p"), LibraryOrdering.mosaicCovers("p", listOf("a", "b", "c")))
        assertEquals(listOf("a"), LibraryOrdering.mosaicCovers("", listOf("a", "a")))
    }

    @Test fun unknownSortKeyFallsBackToTheFirstLabel() = assertEquals("Recently added", LibraryOrdering.label(1, 99))
}
