package com.example.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SentryPrivacyTest {
    @Test
    fun apiKeysAndSessionAreFiltered() {
        val url = "https://ws.audioscrobbler.com/2.0/?method=track.getInfo&api_key=abc123def456&sk=sessionKey99&api_sig=f00d&format=json"
        val clean = SentryPrivacy.scrub("Request failed: $url")!!
        assertFalse(clean.contains("abc123def456"))
        assertFalse(clean.contains("sessionKey99"))
        assertFalse(clean.contains("f00d"))
        assertEquals("Request failed: https://ws.audioscrobbler.com/2.0/", clean.substringBefore("?"))
    }

    @Test
    fun bearerTokensAreFiltered() {
        val clean = SentryPrivacy.scrub("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload")!!
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
    }

    @Test
    fun signedStreamUrlsAndCookiesNeverLeave() {
        val clean = SentryPrivacy.scrub(
            "GET https://rr1.googlevideo.com/videoplayback?itag=251&sig=AAA111&pot=BBB222 failed, Cookie: SAPISID=ccc333; SID=ddd444",
        )!!
        listOf("AAA111", "BBB222", "ccc333", "ddd444").forEach { assertFalse(clean, clean.contains(it)) }
        assertEquals(true, clean.contains("itag=251"))
    }

    @Test
    fun ordinaryTextIsUntouched() {
        val text = "Artwork miss for Blinding Lights by The Weeknd (HTTP 404)"
        assertEquals(text, SentryPrivacy.scrub(text))
    }
}
