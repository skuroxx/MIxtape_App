package com.example.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins [SpotifyTotp] to the reference implementation. The expected codes were produced with the real `pyotp` library
 * (what misiektoja/spotify_monitor uses) from the very same secrets:
 *     digits = "".join(str(b ^ ((i % 33) + 9)) for i, b in enumerate(secret))
 *     pyotp.TOTP(base64.b32encode(digits.encode()).decode().rstrip("="), digits=6, interval=30).at(timestamp)
 * An earlier version used the base32 text itself as the HMAC key and produced different (wrong) codes.
 */
class SpotifyTotpTest {
    private fun secret(version: Int) = SpotifyTotp.FALLBACK_SECRETS.first { it.first == version }.second

    @Test fun matchesPyotpReferenceValues() {
        val vectors = listOf(
            Triple(61, 1765000020000L, "285097"),
            Triple(61, 1765000049999L, "285097"),
            Triple(61, 1765000050000L, "471253"),
            Triple(61, 1796545000123L, "430408"),
            Triple(60, 1765000020000L, "788402"),
            Triple(60, 1765000049999L, "788402"),
            Triple(60, 1765000050000L, "756245"),
            Triple(60, 1796545000123L, "568280"),
            Triple(59, 1765000020000L, "883526"),
            Triple(59, 1765000049999L, "883526"),
            Triple(59, 1765000050000L, "459080"),
            Triple(59, 1796545000123L, "966194")
        )
        for ((version, timestampMs, expected) in vectors) {
            assertEquals("v$version at $timestampMs", expected, SpotifyTotp.at(timestampMs, secret(version)))
        }
    }

    @Test fun codeIsStableInsideOneThirtySecondWindowAndChangesAfterIt() {
        val s = secret(61)
        assertEquals(SpotifyTotp.at(1_765_000_020_000L, s), SpotifyTotp.at(1_765_000_049_999L, s))
        assertNotEquals(SpotifyTotp.at(1_765_000_049_999L, s), SpotifyTotp.at(1_765_000_050_000L, s))
    }

    @Test fun keyIsTheAsciiDigitTextNotItsBase32Form() {
        // 99^9 = 106, 101^10 = 111, 119^11 = 124 -> "106111124"
        assertEquals("106111124", String(SpotifyTotp.hmacKey(listOf(99, 101, 119)), Charsets.US_ASCII))
    }

    @Test fun builtInFallbackIsNotTheLongDeadVersion22() {
        assertTrue(SpotifyTotp.FALLBACK_SECRETS.none { it.first == 22 })
        assertTrue(SpotifyTotp.FALLBACK_SECRETS.first().first >= 59)
    }
}
