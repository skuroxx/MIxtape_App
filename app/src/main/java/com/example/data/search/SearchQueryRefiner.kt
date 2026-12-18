package com.example.data.search

import com.example.data.constants.SearchCategory
import com.example.data.model.SearchResultItem
import java.text.Normalizer

/**
 * Refines user search keywords, deduplicates autocomplete suggestions, and ranks InnerTube results
 * so exact official matches surface above unrequested covers, karaoke, or sped-up/slowed edits.
 */
object SearchQueryRefiner {

    private val zeroWidthRegex = Regex("[\u200B-\u200D\uFEFF]")
    private val whitespaceRegex = Regex("\\s+")
    private val smartSingleQuoteRegex = Regex("[‘’‚‛]")
    private val smartDoubleQuoteRegex = Regex("[“”„‟]")
    private val dashSeparatorRegex = Regex("\\s+[–—−]+\\s+")
    private val trailingNoiseTagRegex = Regex(
        """\s*[\(\[]\s*(official\s*(music\s*)?(video|audio|lyric\s*video|visualizer)|lyrics?\s*video|audio\s*only|hd|4k|hq)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val unrequestedModifierWords = setOf(
        "karaoke", "cover", "8d", "nightcore", "slowed", "reverb", "sped", "instrumental", "tribute", "mashup"
    )
    private val diacriticsRegex = Regex("\\p{Mn}+")

    fun refineQuery(raw: String): String {
        val cleaned = raw
            .replace(zeroWidthRegex, "")
            .replace(smartSingleQuoteRegex, "'")
            .replace(smartDoubleQuoteRegex, "\"")
            .replace(dashSeparatorRegex, " ")
            .replace(trailingNoiseTagRegex, "")
            .replace(whitespaceRegex, " ")
            .trim()
        return cleaned
    }

    fun refineSuggestions(query: String, suggestions: List<String>, maxCount: Int = 10): List<String> {
        val qFold = foldForMatch(query)
        val seen = HashSet<String>()
        val unique = mutableListOf<String>()
        for (raw in suggestions) {
            val trimmed = raw.replace(whitespaceRegex, " ").trim()
            if (trimmed.isBlank()) continue
            val key = foldForMatch(trimmed)
            if (key.isEmpty() || key == qFold || !seen.add(key)) continue
            unique.add(trimmed)
        }
        val queryTokens = tokens(qFold)
        return unique.sortedWith(
            compareByDescending<String> { s ->
                val f = foldForMatch(s)
                when {
                    qFold.isNotEmpty() && f.startsWith(qFold) -> 3
                    queryTokens.isNotEmpty() && queryTokens.all { it in f } -> 2
                    else -> 1
                }
            }.thenBy { it.length }
        ).take(maxCount)
    }

    fun rankResults(
        query: String,
        category: SearchCategory,
        results: List<SearchResultItem>
    ): List<SearchResultItem> {
        if (results.size <= 1) return results
        val qFold = foldForMatch(query)
        val qTokens = tokens(qFold)
        if (qTokens.isEmpty()) return results
        val requestedModifiers = unrequestedModifierWords.filter { it in qTokens }.toSet()

        return results.withIndex().sortedWith(
            compareByDescending<IndexedValue<SearchResultItem>> { (_, item) ->
                scoreItem(qFold, qTokens, requestedModifiers, category, item)
            }.thenBy { it.index }
        ).map { it.value }
    }

    private fun scoreItem(
        qFold: String,
        qTokens: Set<String>,
        requestedModifiers: Set<String>,
        category: SearchCategory,
        item: SearchResultItem
    ): Int {
        val titleFold = foldForMatch(item.title)
        val artistFold = foldForMatch(item.artist)
        val combinedTokens = tokens("$titleFold $artistFold")

        var score = 0
        if (titleFold == qFold || artistFold == qFold) score += 120
        else if (titleFold.startsWith(qFold)) score += 70

        val matchedCount = qTokens.count { tok -> tok in combinedTokens || tok in titleFold || tok in artistFold }
        if (matchedCount == qTokens.size) score += 55 else score += matchedCount * 12

        if (category == SearchCategory.SONGS) {
            for (mod in unrequestedModifierWords) {
                if (mod !in requestedModifiers && mod in combinedTokens) {
                    score -= 45
                }
            }
        }
        return score
    }

    private fun foldForMatch(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return diacriticsRegex.replace(nfd, "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s']"), " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    private fun tokens(folded: String): Set<String> =
        folded.split(' ').filter { it.length >= 2 }.toSet()
}
