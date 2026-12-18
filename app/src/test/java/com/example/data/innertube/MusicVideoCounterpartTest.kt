package com.example.data.innertube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicVideoCounterpartTest {
    private fun next(ownId: String, ownType: String, counterpartId: String?, counterpartType: String?): String {
        val cp = if (counterpartId == null) "" else """
          ,"counterpart":[{"counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"$counterpartId",
            "navigationEndpoint":{"watchEndpoint":{"videoId":"$counterpartId","watchEndpointMusicSupportedConfigs":
              {"watchEndpointMusicConfig":{"musicVideoType":"$counterpartType"}}}}}}}]"""
        return """{"contents":{"x":{"contents":[{"playlistPanelVideoWrapperRenderer":{"primaryRenderer":
          {"playlistPanelVideoRenderer":{"videoId":"$ownId","navigationEndpoint":{"watchEndpoint":{"videoId":"$ownId",
          "watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"$ownType"}}}}}}$cp}}]}}}"""
    }

    @Test fun artTrackUsesItsOfficialVideoCounterpart() {
        val d = MusicVideoCounterpart.decide(next("AAAAAAAAAAA", MusicVideoCounterpart.ATV, "BBBBBBBBBBB", MusicVideoCounterpart.OMV), "AAAAAAAAAAA")!!
        assertEquals("BBBBBBBBBBB", d.videoId)
        assertTrue(d.ownIsAudioOnly)
    }

    @Test fun playingTheVideoVersionKeepsItself() {
        val d = MusicVideoCounterpart.decide(next("BBBBBBBBBBB", MusicVideoCounterpart.OMV, "AAAAAAAAAAA", MusicVideoCounterpart.ATV), "BBBBBBBBBBB")!!
        assertEquals("BBBBBBBBBBB", d.videoId)
    }

    @Test fun audioOnlyWithNoVideoYieldsNoVideoId() {
        val d = MusicVideoCounterpart.decide(next("AAAAAAAAAAA", MusicVideoCounterpart.ATV, null, null), "AAAAAAAAAAA")!!
        assertNull(d.videoId)
        assertTrue(d.ownIsAudioOnly)
    }

    @Test fun officialVideoBeatsUserUpload() {
        val d = MusicVideoCounterpart.decide(next("AAAAAAAAAAA", MusicVideoCounterpart.UGC, "BBBBBBBBBBB", MusicVideoCounterpart.OMV), "AAAAAAAAAAA")!!
        assertEquals("BBBBBBBBBBB", d.videoId)
    }

    @Test fun unrelatedOrBrokenJsonGivesNoOpinion() {
        assertNull(MusicVideoCounterpart.decide("not json", "AAAAAAAAAAA"))
        assertNull(MusicVideoCounterpart.decide(next("ZZZZZZZZZZZ", MusicVideoCounterpart.OMV, null, null), "AAAAAAAAAAA"))
    }

    @Test fun unknownOwnTypeIsReported() {
        val d = MusicVideoCounterpart.decide(next("AAAAAAAAAAA", "null", null, null).replace("\"musicVideoType\":\"null\"", "\"x\":1"), "AAAAAAAAAAA")!!
        assertNull(d.ownType)
        assertEquals("AAAAAAAAAAA", d.videoId)
    }

    @Test fun searchMatchesArtistDashTitleAndRejectsTopic() {
        assertTrue(MusicVideoCounterpart.isCandidate("Artist - Living Life, In The Night (Official Video)", "Artist", "livinglifeinthenight"))
        assertTrue(!MusicVideoCounterpart.isCandidate("Living Life, In The Night", "Artist - Topic", "livinglifeinthenight"))
    }

    @Test fun officialArtistVideoOutranksLyricAndReuploads() {
        fun score(title: String, channel: String) = MusicVideoCounterpart.searchScore(title, channel, "Drake", "Janice STFU", 2)
        val official = score("Drake - Janice STFU (Official Video)", "Drake")
        assertTrue(official < score("Drake - Janice STFU (Lyrics)", "SomeLyricsChannel"))
        assertTrue(official < score("Janice STFU (Official Video) slowed + reverb", "Random Uploads"))
        // a song whose own title holds the word is not penalised for it
        assertTrue(MusicVideoCounterpart.searchScore("Live Forever (Official Video)", "Band", "Band", "Live Forever", 0) < 0)
    }
}
