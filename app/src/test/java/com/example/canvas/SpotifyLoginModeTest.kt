package com.example.canvas

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyLoginModeTest {
    private val value = "AQ" + "x".repeat(100)

    @Test fun acceptsBareValueAndPairAndCookieHeader() {
        assertEquals(value, SpDcCookie.normalize(value))
        assertEquals(value, SpDcCookie.normalize("sp_dc=$value"))
        assertEquals(value, SpDcCookie.normalize("  \"$value\"; "))
        assertEquals(value, SpDcCookie.normalize("sp_t=abc; sp_dc=$value; sp_key=zzz"))
    }

    @Test fun rejectsGarbage() {
        assertNull(SpDcCookie.normalize(null))
        assertNull(SpDcCookie.normalize(""))
        assertNull(SpDcCookie.normalize("hunter2"))
        assertNull(SpDcCookie.normalize("my password is not a cookie value at all, really"))
    }

    @Test fun cookieHeaderNeedsARealSpDcPair() {
        // The sign-in page itself already sets long cookies; none of them may count as "signed in".
        val deviceId = "__Host-device_id=" + "A".repeat(90)
        assertNull(SpDcCookie.fromCookieHeader(deviceId))
        assertNull(SpDcCookie.fromCookieHeader("sp_sso_csrf_token=" + "b".repeat(60) + "; sp_t=abc"))
        assertNull(SpDcCookie.fromCookieHeader(null))
        assertEquals(value, SpDcCookie.fromCookieHeader("$deviceId; sp_dc=$value; sp_key=zzz"))
        assertEquals(value, SpDcCookie.fromCookieHeader("sp_dc=$value"))
    }

    @Test fun typicalHintOnlyForAqPrefix() {
        assertTrue(SpDcCookie.looksTypical(value))
        assertFalse(SpDcCookie.looksTypical("BQ" + "x".repeat(60)))
    }

    private class FakeGate(var cookie: String?) : SpotifyCredentialGate {
        var rejected = 0; var accepted = 0
        override fun cookie() = cookie
        override fun onRejected() { rejected++ }
        override fun onAccepted() { accepted++ }
    }

    private fun provider(gate: SpotifyCredentialGate, tokens: SpotifyTokenSource) = SpotifyCanvasProvider(
        http = OkHttpClient(), enabled = { true }, gate = gate,
        throttle = RequestThrottle(0, clock = { System.nanoTime() / 1_000_000 }), tokenSource = tokens
    )

    @Test fun noLoginModeNeverTouchesSpotify() = runBlocking {
        var tokenCalls = 0
        val p = provider(FakeGate(null)) { _, _ -> tokenCalls++; error("must not be called") }
        val r = p.fetch(CanvasQuery("Song", "Artist"))
        assertTrue(r.isSuccess); assertNull(r.getOrNull()); assertEquals(0, tokenCalls)
    }

    @Test fun rejectedCookieFailsQuietlyAndIsReported() = runBlocking {
        val gate = FakeGate(value)
        val p = provider(gate) { _, _ -> throw SpotifyAuthRejected(403) }
        val r = p.fetch(CanvasQuery("Song", "Artist"))
        // a failed Result (never an exception) lets the resolver fall through to Apple Music
        assertTrue(r.isFailure)
        assertEquals(1, gate.rejected)
    }

    private class GuestGate : SpotifyCredentialGate {
        var rejected = 0
        override fun cookie(): String? = null
        override fun onRejected() { rejected++ }
        override fun onAccepted() {}
        override fun isLoggedOut() = true
    }

    @Test fun guestRefusalIsQuietPausesAndNeverTouchesTheGate() = runBlocking {
        val gate = GuestGate()
        var tokenCalls = 0
        val p = provider(gate) { _, spDc ->
            tokenCalls++
            assertEquals("", spDc)               // guest: no cookie is ever sent
            throw SpotifyAuthRejected(403)
        }
        val first = p.fetch(CanvasQuery("Song", "Artist"))
        assertTrue(first.isSuccess); assertNull(first.getOrNull())
        // refused once: paused, so the next song does not ask Spotify again
        p.fetch(CanvasQuery("Other", "Artist"))
        assertEquals(1, tokenCalls)
        assertEquals(0, gate.rejected)
    }

    @Test fun disabledSwitchMeansNoRequests() = runBlocking {
        val p = SpotifyCanvasProvider(OkHttpClient(), { false }, FakeGate(value), tokenSource = { _, _ -> error("no") })
        assertNull(p.fetch(CanvasQuery("a", "b")).getOrNull())
    }
}
