package com.example.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorTest {
    @Test fun signedStreamUrlKeepsOnlySafeParams() {
        val out = Redactor.url("https://rr1.googlevideo.com/videoplayback?expire=1&itag=140&sig=SECRET&lsig=L2&pot=P#frag")
        assertEquals("https://rr1.googlevideo.com/videoplayback?expire=<redacted>&itag=140&sig=<redacted>&lsig=<redacted>&pot=<redacted>", out)
    }

    @Test fun userInfoDroppedButAtInPathKept() {
        assertEquals("https://example.com/p", Redactor.url("https://user:pw@example.com/p"))
        assertEquals("https://www.youtube.com/@artist", Redactor.url("https://www.youtube.com/@artist"))
    }

    @Test fun textRedactsHeadersBearerAndEmbeddedUrls() {
        val out = Redactor.text("Authorization: Bearer abcdef123456 failed for https://x.test/a?sig=zzz token=abc12345")
        assertFalse(out.contains("abcdef123456"))
        assertFalse(out.contains("zzz"))
        assertFalse(out.contains("abc12345"))
        assertTrue(out.contains("x.test/a"))
    }

    @Test fun textRedactsCookiesAndVisitorHeadersPreservingFollowingUrls() {
        val out = Redactor.text("Cookie: sp_dc=SECRET_COOKIE; sid=999 X-Goog-Visitor-Id: CgtABCDEF failed https://y.test/path?pot=PO123")
        assertFalse(out.contains("SECRET_COOKIE"))
        assertFalse(out.contains("999"))
        assertFalse(out.contains("CgtABCDEF"))
        assertFalse(out.contains("PO123"))
        assertTrue(out.contains("https://y.test/path"))
    }

    @Test fun throwableMessageIsRedacted() {
        val out = Redactor.throwable(java.io.IOException("GET https://h.test/v?sig=SECRET failed"))
        assertTrue(out.startsWith("IOException"))
        assertFalse(out.contains("SECRET"))
    }

    @Test fun nonUrlInputNeverEchoed() {
        assertEquals("<redacted>", Redactor.url("not a url with secret"))
        assertEquals("", Redactor.url(null))
    }
}
