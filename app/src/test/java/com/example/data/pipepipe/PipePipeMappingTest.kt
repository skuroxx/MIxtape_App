package com.example.data.pipepipe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PipePipeMappingTest {

    private fun raw(
        itag: Int = 251,
        content: String? = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=251",
        isUrl: Boolean = true,
        progressive: Boolean = true,
        baseMime: String? = "audio/webm",
        codec: String? = "opus",
        averageBitrate: Int = 130_000,
        bitrate: Int = 140_000,
        sampleRate: Int = 48_000,
        contentLength: Long = 3_000_000L,
        approxDurationMs: Long = 200_000L,
        headers: Map<String, String>? = null
    ) = RawPipePipeAudio(itag, content, isUrl, progressive, baseMime, codec, averageBitrate, bitrate, sampleRate, contentLength, approxDurationMs, headers)

    @Test fun kbpsAverageBitrateIsConvertedToBps() {
        assertEquals(160_000, mapPipePipeAudio(raw(averageBitrate = 160))!!.bitrateBps)
    }

    @Test fun progressiveHttpsStreamIsAccepted() {
        val a = mapPipePipeAudio(raw())
        assertNotNull(a)
        assertEquals(251, a!!.itag)
        assertEquals(130_000, a.bitrateBps)
        assertEquals("audio/webm; codecs=\"opus\"", a.mimeType)
    }

    @Test fun sabrStreamIsRejected() {
        // SABR entries carry the SABR server URL as `content` with isUrl=false: it would pass a bare "https://" check.
        assertNull(mapPipePipeAudio(raw(isUrl = false, progressive = false)))
        assertNull(mapPipePipeAudio(raw(isUrl = false, progressive = true)))
    }

    @Test fun hlsAndDashStreamsAreRejected() {
        assertNull(mapPipePipeAudio(raw(isUrl = true, progressive = false, content = "https://manifest.googlevideo.com/api/manifest/hls_playlist/x.m3u8")))
    }

    @Test fun nonHttpsOrMissingContentIsRejected() {
        assertNull(mapPipePipeAudio(raw(content = "http://insecure.example/a")))
        assertNull(mapPipePipeAudio(raw(content = "<MPD/>")))
        assertNull(mapPipePipeAudio(raw(content = null)))
    }

    @Test fun bitrateAndSampleRateFallBackWhenUnknown() {
        val a = mapPipePipeAudio(raw(averageBitrate = -1, bitrate = 96_000, sampleRate = 0, contentLength = -1, approxDurationMs = -1))!!
        assertEquals(96_000, a.bitrateBps)
        assertEquals(48_000, a.sampleRate)
        assertEquals(0L, a.contentLengthBytes)
        assertEquals(0L, a.approxDurationMs)
    }

    @Test fun blankHeadersAreDropped() {
        val a = mapPipePipeAudio(raw(headers = mapOf("X-A" to "1", "" to "x", "X-B" to " ")))!!
        assertEquals(mapOf("X-A" to "1"), a.headers)
    }

    @Test fun mimeCarriesCodecOnlyWhenKnownAndNotAlreadyPresent() {
        assertEquals("audio/mp4; codecs=\"mp4a.40.2\"", buildMime("audio/mp4", "mp4a.40.2"))
        assertEquals("audio/mp4", buildMime("audio/mp4", null))
        assertEquals("audio/mp4", buildMime("audio/mp4", "  "))
        assertEquals("audio/webm; codecs=\"opus\"", buildMime("audio/webm", "\"opus\""))
        assertEquals("audio/webm; codecs=\"opus\"", buildMime("audio/webm; codecs=\"opus\"", "vorbis"))
        assertEquals("audio/mp4", buildMime(null, null))
    }

    @Test fun requestBodyMatchesWhatOkHttpAccepts() {
        // POST with no payload must still get a (empty) body, or OkHttp throws IllegalArgumentException.
        assertArrayEquals(ByteArray(0), requestBodyBytes("POST", null))
        assertArrayEquals(ByteArray(0), requestBodyBytes("post", null))
        assertArrayEquals(ByteArray(0), requestBodyBytes("PUT", null))
        assertArrayEquals(byteArrayOf(1, 2), requestBodyBytes("POST", byteArrayOf(1, 2)))
        // GET/HEAD must never carry one.
        assertNull(requestBodyBytes("GET", null))
        assertNull(requestBodyBytes("GET", byteArrayOf(1)))
        assertNull(requestBodyBytes("HEAD", byteArrayOf(1)))
        assertNull(requestBodyBytes("DELETE", null))
        assertTrue(requestBodyBytes("DELETE", byteArrayOf(9))!!.size == 1)
    }
}
