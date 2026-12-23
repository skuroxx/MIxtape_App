package com.example.data.atmos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Robolectric supplies a real org.json. The documented genuine reply must pass; every deviation must not. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36])
class AtmosResponseParserTest {

    private fun body(
        url: String = "https://example.com/track-atmos.mpd", format: String = "dash", manifest: String? = "dash",
        codec: String = "eac3-joc", container: String = "mp4", sampleRate: Int = 48000,
        quality: String = "Dolby Atmos", audioMode: String = "DOLBY_ATMOS", encrypted: Boolean = false
    ) = buildString {
        append("{\"url\":\"$url\",\"format\":\"$format\",")
        if (manifest != null) append("\"manifest\":\"$manifest\",")
        append("\"codec\":\"$codec\",\"container\":\"$container\",\"sampleRate\":$sampleRate,")
        append("\"quality\":\"$quality\",\"audioMode\":\"$audioMode\",\"encrypted\":$encrypted}")
    }

    private fun notAtmos(b: String) = AtmosResponseParser.parse(b) is AtmosParseResult.NotAtmos

    @Test fun documentedReplyIsGenuine() {
        val r = AtmosResponseParser.parse(body()) as AtmosParseResult.Genuine
        assertEquals("https://example.com/track-atmos.mpd", r.info.manifestUrl)
        assertEquals(48000, r.info.sampleRateHz)
        assertEquals(0, r.info.bitrateBps)
    }

    @Test fun manifestFieldIsOptional() = assertTrue(AtmosResponseParser.parse(body(manifest = null)) is AtmosParseResult.Genuine)

    @Test fun anyDeviationIsNotAtmos() {
        assertTrue(notAtmos(body(codec = "flac")))
        assertTrue(notAtmos(body(codec = "eac3")))
        assertTrue(notAtmos(body(audioMode = "STEREO")))
        assertTrue(notAtmos(body(quality = "Lossless")))
        assertTrue(notAtmos(body(format = "hls")))
        assertTrue(notAtmos(body(manifest = "hls")))
        assertTrue(notAtmos(body(container = "webm")))
        assertTrue(notAtmos(body(encrypted = true)))
        assertTrue(notAtmos(body(url = "http://example.com/a.mpd")))
        assertTrue(notAtmos(body(url = "")))
    }

    @Test fun badSampleRateFallsBackTo48k() {
        val r = AtmosResponseParser.parse(body(sampleRate = 5)) as AtmosParseResult.Genuine
        assertEquals(48000, r.info.sampleRateHz)
    }

    @Test fun garbageIsInvalid() {
        assertTrue(AtmosResponseParser.parse("<html>") is AtmosParseResult.Invalid)
        assertTrue(AtmosResponseParser.parse("") is AtmosParseResult.Invalid)
    }

    @Test fun manifestCheck() {
        val ok = "<MPD><AdaptationSet><Representation codecs=\"ec-3\"/><SupplementalProperty schemeIdUri=\"tag:dolby.com,2018:dash:EC3_ExtensionType:2018\" value=\"JOC\"/></AdaptationSet></MPD>"
        assertTrue(AtmosManifestCheck.check(ok).ok)
        assertTrue(AtmosManifestCheck.check(ok).jocSignalled)
        assertFalse(AtmosManifestCheck.check("<MPD><Representation codecs=\"mp4a.40.2\"/></MPD>").ok)
        assertFalse(AtmosManifestCheck.check("hello").ok)
        assertTrue(AtmosManifestCheck.check("<MPD><Representation codecs=\"ec-3\"/></MPD>").ok)
    }

    @Test fun configNeedsEnabledHttps() {
        assertEquals(null, AtmosConfig.from(false, "https://a.example"))
        assertEquals(null, AtmosConfig.from(true, ""))
        assertEquals(null, AtmosConfig.from(true, "http://a.example"))
        assertTrue(AtmosConfig.from(true, " https://a.example/x ") != null)
    }
}
