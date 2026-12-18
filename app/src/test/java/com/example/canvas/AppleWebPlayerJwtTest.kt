package com.example.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Apple Music web-player token finder (plain JVM: no Android classes). */
class AppleWebPlayerJwtTest {
    private val expired = "eyJ0eXAiOiJKV1QiLCJhbGciOiJFUzI1NiIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBTVBXZWJQbGF5IiwiaWF0IjoxNzgxMDMyODU1LCJleHAiOjE3ODQwNTY4NTV9.AAAAAAAAAAAAAAAAAAAABBBBBBBBBBBBBBBBBBBB"
    private val validTypFirst = "eyJ0eXAiOiJKV1QiLCJhbGciOiJFUzI1NiIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBTVBXZWJQbGF5IiwiaWF0IjoxNzk2MDAwMDAwLCJleHAiOjE3OTgwMDAwMDB9.AAAAAAAAAAAAAAAAAAAABBBBBBBBBBBBBBBBBBBB"
    private val validAlgFirstLater = "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBTVBXZWJQbGF5IiwiaWF0IjoxNzk2MDAwMDAwLCJleHAiOjE3OTkwMDAwMDB9.AAAAAAAAAAAAAAAAAAAABBBBBBBBBBBBBBBBBBBB"
    private val notApple = "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJzb21lb25lLWVsc2UiLCJpYXQiOjE3OTYwMDAwMDAsImV4cCI6MTk5OTk5OTk5OX0.AAAAAAAAAAAAAAAAAAAABBBBBBBBBBBBBBBBBBBB"
    private val now = 1_796_545_000L   // 2026-12-06

    @Test fun theEmbeddedDefaultTokenIsExpired() {
        assertNull(AppleMusicCanvasProvider.findWebPlayerJwt(AppleMusicCanvasProvider.DEFAULT_APPLE_MUSIC_TOKEN, now))
    }

    @Test fun findsATypFirstTokenTheOldSearchMissed() {
        val bundle = "var a=1;var t='$expired';var u='$notApple';var w=\"$validTypFirst\";"
        assertEquals(validTypFirst, AppleMusicCanvasProvider.findWebPlayerJwt(bundle, now))
    }

    @Test fun prefersTheTokenThatLastsLonger() {
        val bundle = "x='$validTypFirst' y='$validAlgFirstLater'"
        assertEquals(validAlgFirstLater, AppleMusicCanvasProvider.findWebPlayerJwt(bundle, now))
    }

    @Test fun ignoresTokensNotIssuedByTheWebPlayerAndReturnsNullWhenNothingIsValid() {
        assertNull(AppleMusicCanvasProvider.findWebPlayerJwt("a='$notApple' b='$expired'", now))
        assertNull(AppleMusicCanvasProvider.findWebPlayerJwt("no token in here", now))
    }

    @Test fun decodesBase64UrlWithoutPadding() {
        assertEquals("{\"a\":1}", AppleMusicCanvasProvider.decodeBase64Url("eyJhIjoxfQ"))
        assertNull(AppleMusicCanvasProvider.decodeBase64Url("not valid!"))
    }
}
