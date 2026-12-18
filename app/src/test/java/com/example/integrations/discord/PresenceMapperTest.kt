package com.example.integrations.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceMapperTest {
    private fun map(title: String? = "Song", artist: String? = "Artist", playing: Boolean = true, pos: Long = 30_000,
                    dur: Long = 200_000, art: String? = "https://x.test/a.jpg") =
        PresenceMapper.map(title, artist, playing, pos, dur, art, nowMs = 1_000_000L)

    @Test fun timestampsDriveTimerAndProgress() {
        val d = map()!!
        assertEquals(970_000L, d.startMs)
        assertEquals(1_170_000L, d.endMs)
    }

    @Test fun pausedOrUntitledClearsPresence() {
        assertNull(map(playing = false))
        assertNull(map(title = "  "))
        assertNull(map(title = null))
    }

    @Test fun unknownDurationHasNoEndTime() {
        assertNull(map(dur = -9_223_372_036_854_775_807L)!!.endMs)
        assertNull(map(dur = 0)!!.endMs)
    }

    @Test fun longTextTruncatedAndShortPadded() {
        assertTrue(map(title = "x".repeat(500))!!.details.length <= 128)
        assertTrue(map(title = "a")!!.details.length >= 2)
    }

    @Test fun missingArtistFallsBack_nonHttpsCoverDropped() {
        assertEquals("Mixtape", map(artist = null)!!.state)
        assertNull(map(art = "http://x.test/a.jpg")!!.coverUrl)
        assertNull(map(art = "content://media/1")!!.coverUrl)
    }

    @Test fun albumNeverRepeatsTitleOrArtist() {
        val base = PresenceMapper.map("Song", "Artist", true, 30_000, 200_000, null, nowMs = 1_000_000L, album = "Song")
        assertNull(base!!.album)
        assertNull(PresenceMapper.map("Song", "Artist", true, 0, 0, null, 1L, album = "artist")!!.album)
        assertNull(PresenceMapper.map("Song", "Artist", true, 0, 0, null, 1L, album = "  ")!!.album)
        assertEquals("Greatest Hits", PresenceMapper.map("Song", "Artist", true, 0, 0, null, 1L, album = "Greatest Hits")!!.album)
    }

    @Test fun negativePositionClamped() {
        assertEquals(1_000_000L, map(pos = -5)!!.startMs)
    }
}
