package com.example.update

/** Categorized section within an update's changelog / patch notes. */
enum class PatchCategory(val label: String) {
    FEATURES("Features"),
    FIXES("Fixes"),
    CHANGES("Changes")
}

data class PatchSection(
    val category: PatchCategory,
    val title: String,
    val items: List<String>
)

/**
 * Parses GitHub Release Markdown release notes into clean, readable Features / Fixes / Changes
 * sections for display next to the update Download action.
 */
object PatchNotesParser {

    private val headingRegex = Regex("""^#{1,6}\s+(.+)$""")
    private val bulletRegex = Regex("""^(?:[-*+•]|\d+[.)])\s+(.+)$""")
    private val boldRegex = Regex("""\*\*(.+?)\*\*|__(.+?)__""")
    private val codeRegex = Regex("""`([^`]+)`""")
    private val linkRegex = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val featPrefixRegex = Regex("""^(?:feat|feature|features|new|add|added)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val fixPrefixRegex = Regex("""^(?:fix|fixed|fixes|bug|bugfix|patch|hotfix)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun parse(rawNotes: String): List<PatchSection> {
        val trimmed = rawNotes.trim()
        if (trimmed.isEmpty()) return emptyList()

        val grouped = linkedMapOf<Pair<PatchCategory, String>, MutableList<String>>()
        var currentHeadingCategory: PatchCategory? = null
        var currentHeadingTitle = "What's New"

        for (rawLine in trimmed.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("---") || line.startsWith("<!--")) continue

            val headingMatch = headingRegex.matchEntire(line)
            if (headingMatch != null) {
                val cleanHeading = cleanInlineMarkdown(headingMatch.groupValues[1])
                currentHeadingCategory = classifyHeading(cleanHeading)
                currentHeadingTitle = when (currentHeadingCategory) {
                    PatchCategory.FEATURES -> if (cleanHeading.equals("Features", ignoreCase = true)) "Features" else cleanHeading
                    PatchCategory.FIXES -> if (cleanHeading.equals("Fixes", ignoreCase = true) || cleanHeading.equals("Bug Fixes", ignoreCase = true)) "Fixes" else cleanHeading
                    PatchCategory.CHANGES -> cleanHeading
                }
                continue
            }

            val bulletMatch = bulletRegex.matchEntire(line)
            val candidateText = cleanInlineMarkdown(bulletMatch?.groupValues?.get(1) ?: line)
            if (candidateText.isBlank()) continue

            val featMatch = featPrefixRegex.matchEntire(candidateText)
            val fixMatch = fixPrefixRegex.matchEntire(candidateText)
            val (category, title, itemText) = when {
                featMatch != null -> Triple(
                    PatchCategory.FEATURES,
                    if (currentHeadingCategory == PatchCategory.FEATURES) currentHeadingTitle else PatchCategory.FEATURES.label,
                    featMatch.groupValues[1].trim()
                )
                fixMatch != null -> Triple(
                    PatchCategory.FIXES,
                    if (currentHeadingCategory == PatchCategory.FIXES) currentHeadingTitle else PatchCategory.FIXES.label,
                    fixMatch.groupValues[1].trim()
                )
                currentHeadingCategory != null -> Triple(currentHeadingCategory, currentHeadingTitle, candidateText)
                else -> Triple(PatchCategory.CHANGES, "What's New", candidateText)
            }
            if (itemText.isNotEmpty()) {
                grouped.getOrPut(category to title) { mutableListOf() }.add(itemText)
            }
        }

        return grouped.entries.map { (key, items) ->
            PatchSection(category = key.first, title = key.second, items = items.distinct())
        }
    }

    fun formatPublishedDate(publishedAt: String): String {
        val raw = publishedAt.trim()
        if (raw.length >= 10 && raw[4] == '-' && raw[7] == '-') {
            return raw.substring(0, 10)
        }
        return raw
    }

    private fun classifyHeading(heading: String): PatchCategory {
        val lower = heading.lowercase()
        return when {
            listOf("feat", "what's new", "new", "added", "highlight").any { lower.contains(it) } -> PatchCategory.FEATURES
            listOf("fix", "bug", "patch", "hotfix", "resolved").any { lower.contains(it) } -> PatchCategory.FIXES
            else -> PatchCategory.CHANGES
        }
    }

    private fun cleanInlineMarkdown(text: String): String {
        var result = linkRegex.replace(text) { it.groupValues[1] }
        result = boldRegex.replace(result) { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        result = codeRegex.replace(result) { it.groupValues[1] }
        return result.trim()
    }
}
