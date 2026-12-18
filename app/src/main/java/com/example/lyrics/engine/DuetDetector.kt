package com.example.lyrics.engine

import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedWord
import kotlin.math.min

/**
 * Finds duets in sources that have no real singer data (LRC / Enhanced LRC), from the singer labels that people
 * write in front of lines: `v1: ...`, `v2: ...`, `M: ...`, `F: ...`, `Jennie: ...`, `男: ...`.
 *
 * It is deliberately conservative so ordinary lyrics are never split:
 *  - a label counts as a singer only if it is an explicit tag (`v1`, `M`, `F`, `male`, `female`, `男`, `女`) or
 *    shows up at least [MIN_NAME_LINES] times (a name like `Jennie:`),
 *  - at least two different singers must qualify, otherwise nothing changes,
 *  - section labels (`Chorus:`, `Verse:` ...) never count.
 *
 * The first singer is the left side, every other singer the right side. Group labels (`Both:`, `All:`) sing with
 * the lead and stay left. A line with no label keeps the singer of the line before it, as in written duet lyrics.
 */
object DuetDetector {

    private const val MIN_NAME_LINES = 3

    private val PREFIX = Regex("^\\s*([\\p{L}][\\p{L}0-9 .'&\\-]{0,23}|[男女])\\s*[:：]\\s*(?=\\S)")
    /** `[Jennie] line` / `[V1]: line` (square brackets only: round brackets are background vocals). */
    private val PREFIX_SQ = Regex("^\\s*\\[([\\p{L}][\\p{L}0-9 .'&\\-]{0,23}|[男女])]\\s*:?\\s*(?=\\S)")
    private val EXPLICIT = Regex("^(v\\d{1,4}|m|f|male|female|man|woman|boy|girl|男|女)$")
    private val GROUP = setOf("both", "all", "together", "everyone", "duet", "chorus all", "合", "全")
    private val SECTION = setOf(
        "chorus", "verse", "bridge", "intro", "outro", "hook", "pre-chorus", "pre chorus", "refrain",
        "instrumental", "solo", "interlude", "note", "notes", "lyrics", "translation", "romanization"
    )

    fun assignSides(lines: List<SyncedLine>): List<SyncedLine> {
        val matches = lines.map { if (it.kind == "break") null else (PREFIX.find(it.text) ?: PREFIX_SQ.find(it.text)) }
        fun key(m: MatchResult) = m.groupValues[1].trim().lowercase()

        val counts = HashMap<String, Int>()
        val firstSeen = ArrayList<String>()
        matches.forEach { m ->
            if (m == null) return@forEach
            val k = key(m)
            if (k in SECTION || k in GROUP) return@forEach
            if (k !in counts) firstSeen += k
            counts[k] = (counts[k] ?: 0) + 1
        }
        val singers = firstSeen.filter { k -> EXPLICIT.matches(k) || (counts[k] ?: 0) >= MIN_NAME_LINES }
        if (singers.size < 2) return lines
        val lead = singers.first()

        var current = 0
        val out = ArrayList<SyncedLine>(lines.size)
        lines.forEachIndexed { i, line ->
            val m = matches[i]
            val k = m?.let(::key)
            when {
                m != null && k in singers -> {
                    current = if (k == lead) 0 else 1
                    stripped(line, m.range.last + 1, current)?.let { out += it }
                }
                m != null && k in GROUP -> {
                    current = 0
                    stripped(line, m.range.last + 1, 0)?.let { out += it }
                }
                else -> out += if (line.kind == "break") line else line.copy(agent = current)
            }
        }
        return out
    }

    /** [line] without its first [prefixLen] characters (the label), on [agent]'s side; null if nothing is left. */
    private fun stripped(line: SyncedLine, prefixLen: Int, agent: Int): SyncedLine? {
        val text = line.text.substring(min(prefixLen, line.text.length)).trim()
        val words = stripWords(line.words, prefixLen)
        if (text.isBlank() && words.isEmpty()) return null
        return line.copy(text = text, words = words, agent = agent)
    }

    /** Removes the first [prefixLen] characters of the joined text of [words] (words joined by a space when `sp`). */
    private fun stripWords(words: List<SyncedWord>, prefixLen: Int): List<SyncedWord> {
        if (words.isEmpty()) return words
        var remaining = prefixLen
        val out = ArrayList<SyncedWord>(words.size)
        words.forEachIndexed { i, w ->
            if (remaining <= 0) { out += w; return@forEachIndexed }
            val space = if (i > 0 && w.sp) 1 else 0
            remaining -= min(remaining, space)
            when {
                remaining >= w.text.length -> remaining -= w.text.length // whole word is part of the label
                else -> { out += w.copy(text = w.text.substring(remaining)); remaining = 0 }
            }
        }
        return out
    }
}
