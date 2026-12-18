package com.example.lyrics.parser

import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord

/**
 * Parses LRC (line-synced) and Enhanced LRC / word-synced format strings.
 *
 * Supported formats:
 * - Line sync: `[00:12.34]Lyric line here`
 * - Word sync: `[00:12.34]<00:12.34>Word <00:12.80>another <00:13.10>word <00:13.60>`
 *   (a trailing empty tag closes the last word)
 * - Plain text fallback: lines without timestamps get estimated timing based on track duration.
 */
object LrcParser {

    private val LINE_TIME_REGEX = Regex("^\\[\\s*(?:(\\d{1,2}):)?(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,4}))?\\s*\\](.*)$")
    private val OFFSET_REGEX = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)
    private val WORD_TIME_REGEX = Regex("<\\s*(?:(\\d{1,2}):)?(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,4}))?\\s*>([^<]*)")
    private val META_TAG_REGEX = Regex("^\\[(?:ti|ar|al|au|by|length|offset|re|ve):.*]$", RegexOption.IGNORE_CASE)

    private const val DEFAULT_LAST_WORD_SEC = 1.2f

    private data class Tag(val time: Float, val text: String)

    fun parse(raw: String, source: String = "InnerTubeX", trackDurationSec: Float = 0f): SyncedLyrics {
        val allLines = raw.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() }
        // [offset:+500] shifts every line (positive = lyrics appear earlier), as in the LRC spec
        val offsetSec = allLines.firstNotNullOfOrNull { OFFSET_REGEX.find(it)?.groupValues?.get(1)?.toIntOrNull() }
            ?.let { it / 1000f } ?: 0f
        // "[00:10.00][00:50.00]chorus" = the same text at several times: expand into one line per timestamp
        val lines = allLines.filterNot { META_TAG_REGEX.matches(it) }
        val parsedLines = mutableListOf<SyncedLine>()

        var hasTimestamp = false
        for (rawLine in lines) {
            var rest = rawLine
            val stamps = ArrayList<Float>()
            while (true) {
                val m = LINE_TIME_REGEX.find(rest) ?: break
                stamps += toSeconds(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                rest = m.groupValues[5].trimStart()
                if (!rest.startsWith("[")) break
            }
            if (stamps.isEmpty()) continue
            hasTimestamp = true
            for (stamp in stamps) {
            val startTime = (stamp - offsetSec).coerceAtLeast(0f)
            val content = rest.trim()

            val tags = WORD_TIME_REGEX.findAll(content).map { wm ->
                Tag(
                    (toSeconds(wm.groupValues[1], wm.groupValues[2], wm.groupValues[3], wm.groupValues[4]) - offsetSec).coerceAtLeast(0f),
                    wm.groupValues[5]
                )
            }.toList()

            if (tags.any { it.text.isNotBlank() }) {
                val words = mutableListOf<SyncedWord>()
                tags.forEachIndexed { i, tag ->
                    val text = tag.text.trim()
                    if (text.isBlank()) return@forEachIndexed // closing tag, only used as an end time
                    val nextTime = tags.getOrNull(i + 1)?.time
                    val wEnd = nextTime?.takeIf { it > tag.time } ?: (tag.time + DEFAULT_LAST_WORD_SEC)
                    // Glued tags (no whitespace between them) are continuation syllables of one word.
                    val prev = tags.getOrNull(i - 1)
                    val glued = prev != null && words.isNotEmpty() &&
                        prev.text.isNotEmpty() && !prev.text.last().isWhitespace() &&
                        !tag.text.first().isWhitespace()
                    words += SyncedWord(t = tag.time, e = wEnd, text = text, sp = !glued)
                }
                parsedLines += SyncedLine(
                    t = startTime,
                    e = words.lastOrNull()?.e ?: (startTime + 3f),
                    text = words.joinToString("") { (if (it.sp) " " else "") + it.text }.trim(),
                    words = words
                )
            } else {
                // Line-synced only: end is patched below to the next line start.
                parsedLines += SyncedLine(
                    t = startTime,
                    e = startTime + 3.5f,
                    text = content.replace(WORD_TIME_REGEX, "").trim().ifBlank { content }
                )
            }
            }
        }

        if (!hasTimestamp) {
            // Plain text (unsynced): give an initial intro before the vocals begin.
            val introDuration = 6.0f
            val duration = if (trackDurationSec > 20f) trackDurationSec - introDuration else (lines.size * 3.5f)
            val lineDuration = (duration / lines.size.coerceAtLeast(1)).coerceAtLeast(2.5f)
            lines.forEachIndexed { i, text ->
                val start = introDuration + i * lineDuration
                parsedLines += SyncedLine(t = start, e = start + lineDuration, text = text)
            }
        } else {
            parsedLines.sortBy { it.t }
            // Placeholder-stamped unsynced LRC ([00:00.00] on every line) is not genuinely time-synced.
            if (parsedLines.size > 1 && parsedLines.none { it.t > 0.05f }) {
                hasTimestamp = false
            }
            // Each line ends when the next one starts (word-synced lines keep their own, tighter end).
            for (i in 0 until parsedLines.size - 1) {
                val current = parsedLines[i]
                val next = parsedLines[i + 1]
                val naturalEnd = next.t.coerceAtLeast(current.t + 0.5f)
                val end = if (current.words.isNotEmpty()) current.e.coerceAtMost(naturalEnd) else naturalEnd
                parsedLines[i] = current.copy(e = end)
            }
        }

        // singer labels ("v1:", "M:", "Jennie:") -> duet sides; leaves ordinary lyrics untouched
        val sidedLines = if (hasTimestamp) com.example.lyrics.engine.DuetDetector.assignSides(parsedLines) else parsedLines

        val rawLyrics = SyncedLyrics(
            lines = sidedLines,
            source = source,
            hasWordSync = sidedLines.any { it.words.isNotEmpty() },
            realWordSync = sidedLines.any { it.words.size > 1 },
            isTimeSynced = hasTimestamp
        )
        return LyricsNormalizer.normalize(rawLyrics)
    }

    private fun toSeconds(hour: String, min: String, sec: String, frac: String): Float {
        val ms = when (frac.length) {
            0 -> 0
            1 -> (frac.toIntOrNull() ?: 0) * 100
            2 -> (frac.toIntOrNull() ?: 0) * 10
            3 -> frac.toIntOrNull() ?: 0
            else -> frac.take(3).toIntOrNull() ?: 0
        }
        val h = hour.toIntOrNull() ?: 0
        return h * 3600f + (min.toIntOrNull() ?: 0) * 60f + (sec.toIntOrNull() ?: 0) + ms / 1000f
    }
}
