package com.example.integrations.discord

/** What Mixtape wants Discord to show. Pure data: no Android or SDK types, so it is unit-testable. */
data class PresenceData(
    val details: String,        // song title
    val state: String,          // artist
    val startMs: Long?,         // epoch ms the song (virtually) started; drives the elapsed timer
    val endMs: Long?,           // epoch ms the song ends; drives the progress bar. null when duration is unknown
    val coverUrl: String?,      // https only
    /** Album name for the cover's hover text. null = none: it must never repeat the title (Discord shows it as a 3rd line). */
    val album: String? = null
)

object PresenceMapper {
    /** Discord rejects very long strings and strings shorter than 2 characters. */
    private const val MAX_LEN = 128

    private fun clean(raw: String?): String? {
        val t = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (t.isEmpty()) return null
        val cut = if (t.length > MAX_LEN) t.take(MAX_LEN - 1) + "\u2026" else t
        return if (cut.length < 2) "$cut " else cut
    }

    /**
     * Maps player state to presence. Returns null (= clear presence) when nothing is playing,
     * the song is paused, or there is no usable title.
     */
    fun map(
        title: String?,
        artist: String?,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        artworkUrl: String?,
        nowMs: Long,
        album: String? = null
    ): PresenceData? {
        if (!isPlaying) return null
        val details = clean(title) ?: return null
        val state = clean(artist) ?: "Mixtape"
        val pos = positionMs.coerceAtLeast(0L)
        val start = nowMs - pos
        val end = if (durationMs > 0L && durationMs >= pos) start + durationMs else null
        val cover = artworkUrl?.takeIf { it.startsWith("https://", ignoreCase = true) && it.length <= 512 }
        // Discord's "Listening" card shows the cover's hover text as a third line. Using the song title there printed the
        // title twice, so only a real album name that differs from the title / artist is sent.
        val albumText = clean(album)?.takeIf { !it.equals(details, ignoreCase = true) && !it.equals(state, ignoreCase = true) }
        return PresenceData(details, state, start, end, cover, albumText)
    }
}
