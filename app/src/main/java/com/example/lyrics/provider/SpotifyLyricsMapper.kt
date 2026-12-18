package com.example.lyrics.provider

import org.json.JSONObject

/**
 * Turns Spotify's lyrics JSON (`color-lyrics/v2/track/{id}`) into LRC text that [com.example.lyrics.parser.LrcParser]
 * already understands. Pure Kotlin + org.json, so it is unit-testable.
 *
 * Shape of the answer:
 * `{"lyrics":{"syncType":"LINE_SYNCED","lines":[{"startTimeMs":"1260","words":"..."},...]}}`
 * (`startTimeMs` is a string; for UNSYNCED lyrics it is "0" on every line).
 */
object SpotifyLyricsMapper {

    data class Mapped(val text: String, val timeSynced: Boolean)

    /** Spotify shows an instrumental gap as a lone note; the lyrics engine draws its own break dots instead. */
    private val GAP_ONLY = Regex("^[\\s♪♫•·…-]*$")

    fun map(json: String): Mapped? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val lyrics = root.optJSONObject("lyrics") ?: return null
        val lines = lyrics.optJSONArray("lines") ?: return null
        val synced = lyrics.optString("syncType").equals("LINE_SYNCED", ignoreCase = true)

        val out = StringBuilder()
        var kept = 0
        for (i in 0 until lines.length()) {
            val line = lines.optJSONObject(i) ?: continue
            val words = line.optString("words").trim()
            if (GAP_ONLY.matches(words)) continue
            if (synced) {
                val startMs = line.optString("startTimeMs").toLongOrNull() ?: continue
                out.append(stamp(startMs)).append(words).append('\n')
            } else {
                out.append(words).append('\n')
            }
            kept++
        }
        if (kept == 0) return null
        return Mapped(out.toString().trimEnd(), synced)
    }

    /** `[mm:ss.xx]` (hundredths), the format LrcParser reads. */
    internal fun stamp(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        val minutes = total / 60_000
        val seconds = (total % 60_000) / 1_000
        val hundredths = (total % 1_000) / 10
        return "[%02d:%02d.%02d]".format(minutes, seconds, hundredths)
    }
}
