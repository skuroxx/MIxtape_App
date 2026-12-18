package com.example.canvas

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Time-based one-time password for Spotify's web-player token endpoint. A port of SimpMusic's `SpotifyTotp`
 * (core/service/spotify), which follows misiektoja/spotify_monitor.
 *
 * HOW THE KEY IS MADE (identical in both references):
 *   1. every secret byte is XORed with ((index % 33) + 9),
 *   2. the resulting decimal numbers are written one after another into a text of digits,
 *   3. that text is turned into a base32 string - and the TOTP library immediately DECODES it again
 *      (`pyotp.TOTP(base32)` / `GoogleAuthenticator(base32.toByteArray())` both call a base32 decoder).
 * So the HMAC key is simply the ASCII bytes of the digit text from step 2.
 *
 * An earlier version of this file used the base32 text itself as the key (the comment claimed SimpMusic did that; its
 * library actually decodes it). Every code was therefore wrong, Spotify answered with an anonymous token, and Canvas
 * and Spotify lyrics never worked. See SpotifyTotpTest for reference values produced by `pyotp`.
 */
internal object SpotifyTotp {
    /**
     * Built-in copy of the web player's current secrets (newest first), from xyloflake/spot-secrets-go on 2026-12-06.
     * Spotify rotates them about hourly, so this is only a last resort for when the live list cannot be downloaded
     * (the token source also keeps the last list it downloaded on disk).
     */
    val FALLBACK_SECRETS: List<Pair<Int, List<Int>>> = listOf(
        61 to listOf(44, 55, 47, 42, 70, 40, 34, 114, 76, 74, 50, 111, 120, 97, 75, 76, 94, 102, 43, 69, 49, 120, 118, 80, 64, 78),
        60 to listOf(79, 109, 69, 123, 90, 65, 46, 74, 94, 34, 58, 48, 70, 71, 92, 85, 122, 63, 91, 64, 87, 87),
        59 to listOf(123, 105, 79, 70, 110, 59, 52, 125, 60, 49, 80, 70, 89, 75, 80, 86, 63, 53, 123, 37, 117, 49, 52, 93, 77, 62, 47, 86, 48, 104, 68, 72)
    )

    /** 6-digit, 30 s, HMAC-SHA1 code for [timestampMs]. */
    fun at(timestampMs: Long, cipherBytes: List<Int>): String {
        val counter = timestampMs / 1000L / 30L
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(hmacKey(cipherBytes), "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array())
        val offset = hash.last().toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        return (binary % 1_000_000).toString().padStart(6, '0')
    }

    /** byte xor ((index % 33) + 9), decimal numbers concatenated, as ASCII: the HMAC key (see the class comment). */
    internal fun hmacKey(cipherBytes: List<Int>): ByteArray =
        cipherBytes.mapIndexed { i, b -> b xor ((i % 33) + 9) }.joinToString("").toByteArray(Charsets.US_ASCII)
}
