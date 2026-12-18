package com.example

import com.example.account.YouTubeAccountSession
import com.example.player.PlaybackSessionStore
import com.example.player.SavedPlaybackSession
import com.example.player.SkipSegment
import com.example.player.SponsorBlockClient
import com.example.queue.QueueItem
import com.example.ui.settings.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixtapeV52FeaturesTest {

    @Test fun restorePosition_rules() {
        assertEquals(0L, PlaybackSessionStore.safeRestorePosition(1_000, 200_000))      // barely started
        assertEquals(120_000L, PlaybackSessionStore.safeRestorePosition(120_000, 180_000))
        assertEquals(0L, PlaybackSessionStore.safeRestorePosition(178_000, 180_000))    // last 3 s: start over
        assertEquals(60_000L, PlaybackSessionStore.safeRestorePosition(60_000, 0))      // unknown duration
    }

    @Test fun queueCap_keepsCurrentSong() {
        val items = (0 until 500).map { QueueItem(trackId = "v$it", title = "t$it", artist = "a") }
        val capped = PlaybackSessionStore.capQueue(SavedPlaybackSession(items = items, index = 300))
        assertEquals("v300", capped.current?.trackId)
        assertTrue(capped.items.size <= PlaybackSessionStore.KEEP_BEFORE + PlaybackSessionStore.KEEP_AFTER + 1)
    }

    @Test fun sponsorSkip_findsSegmentOnce() {
        val seg = listOf(SkipSegment(startMs = 0, endMs = 12_000, category = "intro"))
        assertNotNull(SponsorBlockClient.findSkip(seg, 200))
        assertNull(SponsorBlockClient.findSkip(seg, 11_500))       // inside the 900 ms tail guard
        assertNull(SponsorBlockClient.findSkip(seg, 20_000))
    }

    @Test fun settingsSearch_findsByTitleKeywordAndRejectsNoise() {
        assertTrue(SettingsSearch.search("animated").any { it.title == "Animated artwork" })
        assertTrue(SettingsSearch.search("sponsorblock").isNotEmpty())
        assertTrue(SettingsSearch.search("bypass equalizer").any { it.title == "Pure Direct" }) // matches by description, not title
        assertTrue(SettingsSearch.search("zzzzqq").isEmpty())
        assertTrue(SettingsSearch.search("   ").isEmpty())
    }

    @Test fun youtubeCookie_needsSapisid() {
        assertTrue(YouTubeAccountSession.hasSapisid("VISITOR=1; SAPISID=abc123; HSID=x"))
        assertFalse(YouTubeAccountSession.hasSapisid("VISITOR=1; HSID=x"))
        assertFalse(YouTubeAccountSession.hasSapisid("SAPISID=; HSID=x"))
    }
}
