package com.example.lyrics

import com.example.lyrics.provider.SpotifyLyricsMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SpotifyLyricsMapperTest {
    @Test
    fun lineSyncedBecomesLrcAndDropsNoteOnlyGaps() {
        val json = """{"lyrics":{"syncType":"LINE_SYNCED","lines":[
            {"startTimeMs":"1260","words":"Hello"},
            {"startTimeMs":"5000","words":"♪"},
            {"startTimeMs":"61230","words":"World"}]}}"""
        val m = SpotifyLyricsMapper.map(json)!!
        assertTrue(m.timeSynced)
        assertEquals("[00:01.26]Hello\n[01:01.23]World", m.text)
    }

    @Test
    fun unsyncedIsPlainText() {
        val json = """{"lyrics":{"syncType":"UNSYNCED","lines":[{"startTimeMs":"0","words":"a"},{"startTimeMs":"0","words":"b"}]}}"""
        val m = SpotifyLyricsMapper.map(json)!!
        assertFalse(m.timeSynced)
        assertEquals("a\nb", m.text)
    }

    @Test
    fun garbageOrEmptyGivesNull() {
        assertNull(SpotifyLyricsMapper.map("not json"))
        assertNull(SpotifyLyricsMapper.map("""{"lyrics":{"syncType":"LINE_SYNCED","lines":[]}}"""))
        assertNull(SpotifyLyricsMapper.map("{}"))
    }
}
