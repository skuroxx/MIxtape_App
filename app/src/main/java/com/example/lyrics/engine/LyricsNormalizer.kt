package com.example.lyrics.engine

import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import kotlin.math.max
import kotlin.math.min

/**
 * Kotlin port of the web app's `AMLyrics.normalize` (client/amlyrics.js), so lyrics are laid out and timed
 * exactly like the website:
 *
 * - lines without word timing get words spread over the line by syllables, with pauses after , and .
 * - a line with no known end is sung for a "natural" length and then rests until the next line
 * - "(background vocals)" inside a line become a nested [SyncedLine.bg] line
 * - instrumental breaks are inserted for gaps >= 5 s (guessed line ends never invent breaks)
 *
 * `SyncedWord.sp` here means "a space comes BEFORE this word" (false = continuation syllable).
 */
object LyricsNormalizer {

    private const val MIN_BREAK = 5f
    private const val MAX_ESTIMATE = 8f
    private const val SYLLABLE_GAP_CLOSE = 0.25f
    private const val SENTENCE_PUNCT = ".,!?;:"

    private val SPACE_FIX_1 = Regex("(\\S)\\(")
    private val SPACE_FIX_2 = Regex("\\)(?=[A-Za-z\\u00c0-\\u024f])")
    private val CLOSE_PAREN = Regex("\\)[.,!?;:'\"\\u2019\\u201d\\u2026]*$")
    private val OPEN_STRIP = Regex("^\\(+")
    private val CLOSE_STRIP = Regex("\\)+([.,!?;:'\"\\u2019\\u201d\\u2026]*)$")
    private val STOP_END = Regex("[.!?\\u2026][\"')\\]]*$")
    private val COMMA_END = Regex("[,;:\\u2014\\u2013-][\"')\\]]*$")
    private val SYL_TAIL = Regex("(?:[^laeiouy]es|ed|[^laeiouy]e)$")
    private val VOWELS = Regex("[aeiouy]{1,2}")
    private val CJK = Regex("[\\u3040-\\u30ff\\u3400-\\u9fff\\uac00-\\ud7af]")

    fun normalize(lyrics: SyncedLyrics): SyncedLyrics {
        val items = normalizeLines(lyrics.lines)
        return lyrics.copy(
            lines = items,
            hasWordSync = items.any { it.words.isNotEmpty() },
            hasDuet = items.any { it.agent != 0 }
        )
    }

    // ------------------------------------------------------------------------------------------------------

    private fun normalizeLines(raw: List<SyncedLine>): List<SyncedLine> {
        val src = raw.filter { it.kind == "break" || it.text.isNotBlank() || it.words.isNotEmpty() }
            .sortedBy { if (it.words.isNotEmpty()) it.words.first().t else it.t }

        val items = ArrayList<SyncedLine>()
        val estimated = HashSet<SyncedLine>()
        val explicit = ArrayList<SyncedLine>()

        src.forEachIndexed { k, l ->
            if (l.kind == "break") {
                explicit += SyncedLine(t = l.t, e = if (l.e > l.t) l.e else l.t + 5f, text = "", kind = "break")
                return@forEachIndexed
            }
            var words = cleanWords(l.words)
            var extraBg: List<SyncedWord> = emptyList()
            if (words.isNotEmpty()) {
                splitParen(words)?.let { (main, bg) ->
                    words = cleanWords(main)
                    extraBg = bg
                }
            }
            val t = if (words.isNotEmpty()) words.first().t else l.t
            var e: Float
            var est = false
            if (words.isEmpty()) {
                val txt = l.text.replace(SPACE_FIX_1, "$1 (").replace(SPACE_FIX_2, ") ")
                est = true // a line without word timing never carries a trustworthy end
                val next = src.drop(k + 1).firstOrNull { it.kind != "break" }
                val natural = 0.45f + txt.split(Regex("\\s+")).filter { it.isNotEmpty() }.sumOf { syllables(it) } * 0.3f
                val gap = if (next != null) max(0.3f, next.t - t) else natural * 1.4f
                // sing it, then rest until the next line
                e = t + min(gap * 0.94f, max(natural, min(gap, 6f) * 0.82f))
                words = estimateWords(txt, t, e)
                splitParen(words)?.let { (main, bg) ->
                    words = cleanWords(main)
                    extraBg = bg
                }
            } else {
                e = max(l.e, words.maxOf { it.e })
            }

            val bgRaw = (l.bg.orEmpty()) + if (extraBg.isNotEmpty()) {
                listOf(SyncedLine(t = extraBg.first().t, e = extraBg.maxOf { it.e }, text = "", words = extraBg))
            } else emptyList()
            val bg = bgRaw.mapNotNull { normBg(it, t, e) }
            val end = max(e, bg.maxOfOrNull { it.e } ?: e)
            val line = SyncedLine(
                t = t,
                e = end,
                text = joinWords(words),
                words = words,
                bg = bg.ifEmpty { null },
                agent = l.agent,
                wordsEstimated = est
            )
            items += line
            if (est) estimated += line
        }

        // instrumental gaps: before the first line and between lines (explicit ones win)
        var covered = 0f
        val auto = ArrayList<SyncedLine>()
        items.forEach { it ->
            if (it.t - covered >= MIN_BREAK && explicit.none { b -> b.t < it.t && b.e > covered }) {
                auto += SyncedLine(
                    t = if (covered == 0f) 0.3f else covered + 0.25f,
                    e = it.t - 0.3f,
                    text = "",
                    kind = "break"
                )
            }
            // guessed line ends must not invent instrumental breaks
            covered = max(covered, if (it in estimated) it.t + max(it.e - it.t, 6f) else it.e)
        }

        return (items + explicit + auto).sortedWith(
            compareBy<SyncedLine> { it.t }.thenBy { if (it.kind == "break") 0 else 1 }
        )
    }

    private fun normBg(b: SyncedLine, lineT: Float, lineE: Float): SyncedLine? {
        var words = cleanWords(b.words)
        if (words.isEmpty() && b.text.isNotBlank()) {
            val t = if (b.t > 0f || b.e > 0f) b.t else lineT
            val e = if (b.e > t) b.e else lineE
            words = estimateWords(b.text, t, e)
        }
        if (words.isEmpty()) return null
        return SyncedLine(t = words.first().t, e = words.maxOf { it.e }, text = joinWords(words), words = words)
    }

    private fun joinWords(words: List<SyncedWord>): String =
        words.mapIndexed { i, w -> (if (i > 0 && w.sp) " " else "") + w.text }.joinToString("")

    /**
     * Cleans the words of one line:
     * 1. trims, drops empties, enforces a minimum length, keeps time order
     * 2. a punctuation-only token glued to a syllable (`,` `!` `...`) is merged into it, so it never gets its own
     *    stub of an animation
     * 3. a token glued right after sentence punctuation starts a new word
     * 4. timing continuity: overlapping words are clamped so only one thing fills at a time, and tiny gaps between
     *    the syllables of one word are closed so the fill flows through the word without stalling
     */
    private fun cleanWords(words: List<SyncedWord>): List<SyncedWord> {
        val list = words.filter { it.text.isNotBlank() }.map {
            val t = it.t
            it.copy(text = it.text.trim(), e = max(it.e, t + 0.08f))
        }
        val ordered = if (list.zipWithNext().any { (a, b) -> b.t < a.t - 0.001f }) list.sortedBy { it.t } else list

        // 2. merge glued punctuation-only tokens into the previous syllable
        val merged = ArrayList<SyncedWord>(ordered.size)
        for (w in ordered) {
            val prev = merged.lastOrNull()
            if (prev != null && !w.sp && w.text.none { it.isLetterOrDigit() }) {
                merged[merged.lastIndex] = prev.copy(text = prev.text + w.text, e = max(prev.e, w.e))
            } else {
                merged += w
            }
        }

        // 3. "yeah,hey" glued after punctuation -> two words
        for (i in 1 until merged.size) {
            val prev = merged[i - 1]
            val w = merged[i]
            if (!w.sp && prev.text.last() in SENTENCE_PUNCT && w.text.first().isLetterOrDigit()) {
                merged[i] = w.copy(sp = true)
            }
        }

        // 4. timing continuity
        for (i in 1 until merged.size) {
            val prev = merged[i - 1]
            val cur = merged[i]
            if (cur.t <= prev.t + 0.02f) continue // simultaneous starts: leave as the source has them
            when {
                prev.e > cur.t -> merged[i - 1] = prev.copy(e = cur.t)
                !cur.sp && cur.t - prev.e < SYLLABLE_GAP_CLOSE -> merged[i - 1] = prev.copy(e = cur.t)
            }
        }
        return mergeGlued(merged)
    }

    /**
     * Tokens with no space between them are one word ("D","a","m","n" -> "Damn": first start, last end). Ordinary
     * syllables ("sun","shine") keep their own timing so the fill still follows the syllables; only character tokens
     * and a single syllable held >= the long-word threshold are fused (the sum of short syllables is not a held note).
     */
    private fun mergeGlued(words: List<SyncedWord>): List<SyncedWord> {
        val out = ArrayList<SyncedWord>(words.size)
        var i = 0
        while (i < words.size) {
            var j = i + 1
            while (j < words.size && !words[j].sp) j++
            val run = words.subList(i, j)
            val fuse = run.size > 1 && (run.all { it.text.length == 1 } ||
                run.any { it.e - it.t >= LyricsEngine.LONG_WORD_THRESHOLD })
            if (fuse) out += run.first().copy(text = run.joinToString("") { it.text }, e = run.last().e)
            else out += run
            i = j
        }
        return out
    }

    /** "(i love you)" inside a line = background vocal. Returns main to bg, or null when nothing to split. */
    private fun splitParen(words: List<SyncedWord>): Pair<List<SyncedWord>, List<SyncedWord>>? {
        if (words.none { w -> w.text.any { it == '(' || it == ')' } }) return null
        val main = ArrayList<SyncedWord>()
        val bg = ArrayList<SyncedWord>()
        var depth = 0
        for (w in words) {
            val open = w.text.startsWith("(")
            val close = CLOSE_PAREN.containsMatchIn(w.text)
            if (open) depth = 1
            val inside = depth > 0
            if (close) depth = 0
            val text = w.text.replace(OPEN_STRIP, "").replace(CLOSE_STRIP, "\$1")
            if (text.isNotEmpty()) (if (inside) bg else main) += w.copy(text = text)
        }
        return if (depth == 0 && main.isNotEmpty() && bg.isNotEmpty()) main to bg else null
    }

    /** Rough syllable count: how long a word takes to sing is closer to its syllables than to its letters. */
    internal fun syllables(word: String): Int {
        val s = word.lowercase().filter { it in 'a'..'z' || it in '\u00c0'..'\u024f' }
        if (s.isEmpty()) {
            val n = word.count { it.isLetterOrDigit() }
            return if (CJK.containsMatchIn(word)) max(1, n) else max(1, Math.round(n / 2.5f))
        }
        if (s.length <= 3) return 1
        val t = s.replace(SYL_TAIL, "").removePrefix("y")
        return max(1, VOWELS.findAll(t).count())
    }

    /** No word timing from the source: spread the line over its words by syllables. */
    private fun estimateWords(text: String, t: Float, e: Float): List<SyncedWord> {
        val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        val span = max(0.2f, e - t)
        val w = parts.map { syllables(it) }
        val pause = parts.mapIndexed { i, p ->
            when {
                i == parts.lastIndex -> 0f
                STOP_END.containsMatchIn(p) -> 0.7f
                COMMA_END.containsMatchIn(p) -> 0.35f
                else -> 0f
            }
        }
        val total = w.sum() + pause.sum()
        var acc = 0f
        return parts.mapIndexed { i, p ->
            val st = t + (acc / total) * span
            acc += w[i]
            val en = t + (acc / total) * span
            acc += pause[i]
            SyncedWord(t = st, e = en, text = p, sp = true)
        }
    }

    // ------------------------------------------------------------------------------------------------------

    /** Vowel-cluster syllable count (kept for existing callers / tests). */
    internal fun countSyllables(word: String): Int {
        val cleaned = word.lowercase().replace(Regex("[^a-z]"), "")
        if (cleaned.isEmpty()) return 1
        var count = 0
        var prevVowel = false
        for (c in cleaned) {
            val isVowel = c in "aeiouy"
            if (isVowel && !prevVowel) count++
            prevVowel = isVowel
        }
        if (cleaned.endsWith("e") && count > 1) count--
        return count.coerceAtLeast(1)
    }
}
