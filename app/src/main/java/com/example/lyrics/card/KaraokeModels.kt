package com.example.lyrics.card

import com.example.lyrics.model.SyncedLine
import kotlin.math.max
import kotlin.math.min

/**
 * One selected lyric line with its sing-along timing, expressed on the **audio clock** (the user's lyrics offset is already
 * taken off), so the same numbers drive the karaoke fill, the progress bar and the audio cut.
 */
data class KaraokeLine(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val spans: List<Span>
) {
    /** A run of characters ([startChar] until [endChar]) that is sung between [startMs] and [endMs]. */
    data class Span(val startChar: Int, val endChar: Int, val startMs: Long, val endMs: Long)

    /** How many characters of [text] have been sung at [timeMs] (fractional, 0..text.length). */
    fun sungChars(timeMs: Long): Float {
        if (text.isEmpty() || timeMs <= startMs) return 0f
        if (timeMs >= endMs) return text.length.toFloat()
        var sung = 0f
        for (s in spans) {
            if (timeMs >= s.endMs) {
                sung = s.endChar.toFloat()
                continue
            }
            if (timeMs > s.startMs) {
                val f = (timeMs - s.startMs).toFloat() / (s.endMs - s.startMs).coerceAtLeast(1L)
                sung = s.startChar + (s.endChar - s.startChar) * f
            }
            break
        }
        return sung
    }
}

/** The selected lines plus the stretch of the song they cover. Everything is in audio-clock milliseconds. */
data class KaraokeClip(
    val lines: List<KaraokeLine>,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)

    /** Start of the first selected line: the timestamp shown on a still card. */
    val firstLineMs: Long get() = lines.firstOrNull()?.startMs ?: startMs
}

/** One frame of the karaoke video: the clip and the moment ([timeMs], audio clock) to draw. */
class KaraokeFrame(val clip: KaraokeClip, val timeMs: Long) {
    /** 0..1 through the clip. */
    val progress: Float
        get() = if (clip.durationMs <= 0L) 0f else ((timeMs - clip.startMs).toFloat() / clip.durationMs).coerceIn(0f, 1f)

    fun sungChars(lineIndex: Int): Float = clip.lines.getOrNull(lineIndex)?.sungChars(timeMs) ?: 0f
}

object KaraokeTimeline {
    /** A little music before the first word and after the last one, so the clip does not start or end mid-breath. */
    const val LEAD_IN_MS = 600L
    const val TAIL_MS = 800L

    /** Instagram stories take up to 60 s of video. */
    const val MAX_CLIP_MS = 60_000L

    /** A line that has no usable end time is held for at least this long. */
    private const val MIN_LINE_MS = 1_200L

    /**
     * @param lines      the lines the dialog shows (same indices as [synced])
     * @param synced     timing for those lines, or null when the lyrics are not time-synced
     * @param indices    the selected line indices
     * @param offsetMs   the user's lyrics offset: a line is sung when `audioPosition + offset >= line.t`
     * @param durationMs length of the song, 0 when unknown
     * @return null when the selection has no timing, so no karaoke clip can be made
     */
    fun build(
        lines: List<String>,
        synced: List<SyncedLine>?,
        indices: List<Int>,
        offsetMs: Long,
        durationMs: Long
    ): KaraokeClip? {
        if (synced == null || synced.size != lines.size) return null
        val built = ArrayList<KaraokeLine>()
        for (i in indices.sorted()) {
            val sl = synced.getOrNull(i) ?: continue
            val text = lines.getOrNull(i)?.trim().orEmpty()
            if (text.isEmpty()) continue
            val start = (sl.t * 1000f).toLong() - offsetMs
            val end = max((sl.e * 1000f).toLong() - offsetMs, start + MIN_LINE_MS)
            built += KaraokeLine(text, start, end, spansFor(text, sl, offsetMs, start, end))
        }
        if (built.isEmpty()) return null
        if (built.all { it.startMs <= 0L && it.endMs <= MIN_LINE_MS }) return null   // untimed text

        var clipStart = max(0L, built.minOf { it.startMs } - LEAD_IN_MS)
        var clipEnd = built.maxOf { it.endMs } + TAIL_MS
        if (durationMs > 0L) {
            clipEnd = min(clipEnd, durationMs)
            clipStart = min(clipStart, max(0L, clipEnd - 1_000L))
        }
        if (clipEnd - clipStart > MAX_CLIP_MS) clipEnd = clipStart + MAX_CLIP_MS
        if (clipEnd - clipStart < 1_000L) return null
        return KaraokeClip(built, clipStart, clipEnd)
    }

    /** Word spans mapped onto the characters of [text]; a single sweep over the whole line when word timing is missing. */
    private fun spansFor(text: String, sl: SyncedLine, offsetMs: Long, start: Long, end: Long): List<KaraokeLine.Span> {
        val whole = listOf(KaraokeLine.Span(0, text.length, start, end))
        if (sl.words.isEmpty() || sl.wordsEstimated) return whole
        val out = ArrayList<KaraokeLine.Span>(sl.words.size)
        var cursor = 0
        for (w in sl.words) {
            val piece = w.text.trim()
            if (piece.isEmpty()) continue
            val at = text.indexOf(piece, cursor)
            if (at < 0) return whole
            val s = (w.t * 1000f).toLong() - offsetMs
            val e = max((w.e * 1000f).toLong() - offsetMs, s + 1L)
            out += KaraokeLine.Span(at, at + piece.length, s, e)
            cursor = at + piece.length
        }
        return if (out.isEmpty()) whole else out
    }
}
