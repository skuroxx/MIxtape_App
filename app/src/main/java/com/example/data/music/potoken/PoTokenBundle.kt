package com.example.data.music.potoken

/**
 * Tokens for one playback request.
 *
 * @property sessionPoToken VM-minted token bound to [visitorData]; appended as `&pot=` to streaming URLs.
 * @property contentPoToken per-video token bound to (session token, [videoId]); sent as
 *   `serviceIntegrityDimensions.poToken` in `/youtubei/v1/player`.
 * @property attested true only when [sessionPoToken] came from the real BotGuard VM.
 *
 * toString() never prints token values.
 */
data class PoTokenBundle(
    val visitorData: String,
    val sessionPoToken: String,
    val contentPoToken: String,
    val videoId: String,
    val attested: Boolean
) {
    override fun toString(): String =
        "PoTokenBundle(videoId=$videoId, attested=$attested, session=<redacted>, content=<redacted>)"
}

/** Appends / replaces the `pot` query parameter on googlevideo stream URLs. */
object PotUrl {
    fun withPot(url: String, pot: String): String {
        if (pot.isBlank() || !url.startsWith("https://", ignoreCase = true)) return url
        // Manifest URLs carry the token in the path, not the query: leave them alone.
        if (url.contains(".m3u8", ignoreCase = true) || url.contains(".mpd", ignoreCase = true)) return url
        val fragment = url.substringAfter('#', "")
        val base = url.substringBefore('#')
        val head = base.substringBefore('?')
        val query = if (base.contains('?')) base.substringAfter('?') else ""
        val kept = query.split('&').filter { it.isNotEmpty() && !it.startsWith("pot=") }
        val out = head + "?" + (kept + "pot=$pot").joinToString("&")
        return if (fragment.isEmpty()) out else "$out#$fragment"
    }

    fun hasPot(url: String): Boolean = Regex("[?&]pot=[^&]+").containsMatchIn(url)
}
