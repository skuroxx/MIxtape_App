package com.example.ui.screens

import com.example.data.model.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Test

class AppleAlbumScreenTest {
    @Test
    fun metaLineDropsTheArtistBecauseItHasItsOwnLine() {
        assertEquals("Album \u00B7 2026", albumMetaLine("Album \u2022 Megan Moroney \u2022 2026", "Megan Moroney"))
    }

    @Test
    fun footerCountsSongsAndWholeMinutes() {
        val t = { d: Int -> TrackItem(videoId = "v$d", title = "t", artist = "a", durationSeconds = d) }
        assertEquals("2 songs, 5 minutes", albumFooterText(listOf(t(180), t(150))))
        assertEquals("1 song", albumFooterText(listOf(t(0))))
        assertEquals("", albumFooterText(emptyList()))
    }
}
