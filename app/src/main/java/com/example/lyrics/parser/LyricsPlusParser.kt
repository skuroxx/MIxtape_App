package com.example.lyrics.parser

import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Parses the LyricsPlus / KPoe JSON returned by `GET /v2/lyrics/get`.
 *
 * ```
 * { "type": "Word" | "Line",
 *   "metadata": { "source": "Apple", ... },
 *   "lyrics": [ { "time": 19764, "duration": 2136, "text": "When you were here before",
 *                 "syllabus": [ { "time": 19764, "duration": 341, "text": "When ", "isBackground": false }, ... ],
 *                 "element": { "key": "L1", "singer": "v1" } } ] }
 * ```
 * All times are milliseconds. Mapping onto [SyncedLyrics]:
 * - `syllabus` -> [SyncedWord]s (a syllable whose text ends in a space closes the word, so the next one gets `sp = true`)
 * - `isBackground` syllables -> a nested background vocal line ([SyncedLine.bg])
 * - `element.singer` -> duet side (first singer = left, any other singer = right, `v1000` group = lead side)
 * - `type: "Line"` (or a line without usable syllables) -> a plain line-synced line
 */
object LyricsPlusParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(raw: String, source: String): SyncedLyrics? {
        val root = runCatching { json.parseToJsonElement(raw.removePrefix("\uFEFF").trim()).jsonObject }
            .getOrNull() ?: return null
        val items = (root["lyrics"] as? JsonArray) ?: return null
        if (items.isEmpty()) return null

        val wantsWords = !root.string("type").equals("Line", ignoreCase = true)
        val singers = mutableListOf<String>()
        val lines = mutableListOf<SyncedLine>()

        for (el in items) {
            val obj = el as? JsonObject ?: continue
            parseLine(obj, wantsWords, singers)?.let { lines += it }
        }

        // No real timing at all (every line at 0 ms) means this is not synced data.
        if (lines.isEmpty() || lines.none { it.t > 0.05f }) return null

        val sorted = lines.sortedBy { it.t }.toMutableList()
        // Line-synced payloads often omit per-line duration (leaving dur=0 -> 0.5s): bridge each line cleanly to the next.
        for (i in 0 until sorted.size - 1) {
            val cur = sorted[i]
            val next = sorted[i + 1]
            if (cur.words.isEmpty() && cur.e <= cur.t + 0.6f) {
                sorted[i] = cur.copy(e = next.t.coerceAtLeast(cur.t + 0.5f))
            }
        }
        return LyricsNormalizer.normalize(
            SyncedLyrics(
                lines = sorted,
                source = source,
                hasDuet = sorted.any { it.agent != 0 },
                hasWordSync = sorted.any { it.words.isNotEmpty() },
                realWordSync = sorted.any { it.words.size > 1 }
            )
        )
    }

    private fun parseLine(obj: JsonObject, wantsWords: Boolean, singers: MutableList<String>): SyncedLine? {
        val t = obj.ms("time") ?: return null
        val dur = obj.ms("duration") ?: 0f
        val text = obj.string("text").orEmpty().replace(Regex("\\s+"), " ").trim()
        val agent = agentOf(obj["element"] as? JsonObject, singers)

        if (wantsWords) {
            val syllables = (obj["syllabus"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                .orEmpty()
            if (syllables.isNotEmpty()) {
                val fg = syllables.filter { it.bool("isBackground") != true }
                val bg = syllables.filter { it.bool("isBackground") == true }

                var main = buildWords(fg.ifEmpty { bg })
                val back = if (fg.isNotEmpty() && bg.isNotEmpty()) buildWords(bg) else emptyList()

                if (main.isNotEmpty()) {
                    val bgLine = back.takeIf { it.isNotEmpty() }?.let { w ->
                        SyncedLine(
                            t = w.first().t,
                            e = w.last().e,
                            text = joinWords(w).trim().trimStart('(').trimEnd(')').trim(),
                            words = w
                        )
                    }
                    // A pure-background line (no lead vocal) is shown as a normal line.
                    main = main.sortedBy { it.t }
                    return SyncedLine(
                        t = main.first().t.coerceAtMost(t),
                        e = main.last().e.coerceAtLeast(main.first().t + 0.05f),
                        text = joinWords(main),
                        words = main,
                        bg = if (fg.isEmpty()) null else listOfNotNull(bgLine).takeIf { it.isNotEmpty() },
                        agent = agent
                    )
                }
            }
        }

        if (text.isBlank()) return null
        return SyncedLine(
            t = t,
            e = t + dur.coerceAtLeast(0.5f),
            text = text,
            agent = agent
        )
    }

    private fun buildWords(syllables: List<JsonObject>): List<SyncedWord> {
        val words = mutableListOf<SyncedWord>()
        var pendingSpace = false
        for (s in syllables) {
            val rawText = s.string("text") ?: continue
            val start = s.ms("time") ?: continue
            val dur = s.ms("duration") ?: 0f
            if (rawText.isBlank()) {
                pendingSpace = true
                continue
            }
            val startsNewWord = words.isEmpty() || pendingSpace || rawText.first().isWhitespace()
            words += SyncedWord(
                t = start,
                e = (start + dur).coerceAtLeast(start + 0.01f),
                text = rawText.trim(),
                sp = startsNewWord
            )
            pendingSpace = rawText.last().isWhitespace()
        }
        return words
    }

    private fun joinWords(words: List<SyncedWord>): String = buildString {
        words.forEachIndexed { i, w ->
            if (i > 0 && w.sp) append(' ')
            append(w.text)
        }
    }

    /** First singer = left side (0); any other individual singer = right side (1); groups (v1000) sing with the lead. */
    private fun agentOf(element: JsonObject?, singers: MutableList<String>): Int {
        val singer = element?.string("singer")?.trim()?.lowercase().orEmpty()
        if (singer.isEmpty() || singer == "v1000" || singer == "group") return 0
        if (singer !in singers) singers += singer
        return if (singers.indexOf(singer) == 0) 0 else 1
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    /** Milliseconds (number or numeric string) -> seconds. */
    private fun JsonObject.ms(key: String): Float? {
        val v: JsonElement = this[key] ?: return null
        val n = (v as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: return null
        return (n / 1000.0).toFloat()
    }
}
