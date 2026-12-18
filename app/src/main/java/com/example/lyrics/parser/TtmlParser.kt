package com.example.lyrics.parser

import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses Apple-Music style TTML into [SyncedLyrics]:
 *
 * - `<span begin end>` syllables / words -> [SyncedWord] (whitespace between spans marks a new word,
 *   spans glued together are continuation syllables so they never wrap apart)
 * - `ttm:agent="v1" / "v2"` on `<p>` -> duet side (`agent` 0 = left, 1 = right)
 * - `<span ttm:role="x-bg">` -> nested background vocal line, with its own word timings
 * - Line-only TTML (no spans) still parses; the normalizer then estimates word timings.
 */
object TtmlParser {

    fun looksLikeTtml(payload: String): Boolean {
        val head = payload.take(2048).lowercase()
        return "<tt" in head || "w3.org/ns/ttml" in head
    }

    fun parse(xml: String, source: String): SyncedLyrics? {
        val root = runCatching { buildDocument(xml) }.getOrNull() ?: return null

        val agents = readAgents(root)

        val lines = mutableListOf<SyncedLine>()
        collectElements(root, "p").forEach { p ->
            parseParagraph(p, agents)?.let { lines += it }
        }
        if (lines.isEmpty()) return null
        if (lines.size > 1 && lines.none { it.t > 0.05f }) return null

        val sorted = lines.sortedBy { it.t }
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

    // -------------------------------------------------------------------------------------------

    private fun buildDocument(xml: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false // keep "ttm:agent" style attribute names verbatim
            isValidating = false
            // Never resolve external entities / DTDs (not all parsers support every flag).
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val bytes = xml.trim().removePrefix("\uFEFF").toByteArray(Charsets.UTF_8)
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
    }

    private fun collectElements(root: Element, tag: String): List<Element> {
        val out = mutableListOf<Element>()
        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child is Element) {
                    if (child.tagName.equals(tag, ignoreCase = true)) out += child
                    walk(child)
                }
                child = child.nextSibling
            }
        }
        walk(root)
        return out
    }

    private fun parseParagraph(p: Element, agents: Agents): SyncedLine? {
        val words = mutableListOf<SyncedWord>()
        val bgLines = mutableListOf<SyncedLine>()
        val plain = StringBuilder()
        var pendingSpace = false

        var node = p.firstChild
        while (node != null) {
            when (node) {
                is Element -> {
                    if (node.tagName.equals("span", ignoreCase = true)) {
                    val role = node.getAttribute("ttm:role")
                    if (role == "x-translation" || role == "x-roman") {
                        // translations / transliterations are not part of the sung words
                    } else if (role == "x-bg") {
                        parseBackground(node)?.let { bgLines += it }
                        pendingSpace = true
                    } else {
                        val text = node.textContent.orEmpty()
                        val hasTiming = node.hasAttribute("begin")
                        if (text.isNotBlank()) {
                            plain.append(text)
                            if (hasTiming) {
                                val t = parseTime(node.getAttribute("begin"))
                                val e = node.getAttribute("end").takeIf { it.isNotBlank() }?.let(::parseTime)
                                    ?: parseTime(node.getAttribute("dur")).let { d -> t + d }
                                val startsNewWord = words.isEmpty() || pendingSpace || text.first().isWhitespace()
                                words += SyncedWord(
                                    t = t,
                                    e = e.coerceAtLeast(t + 0.01f),
                                    text = text.trim(),
                                    sp = startsNewWord
                                )
                            }
                        }
                        pendingSpace = text.isNotEmpty() && text.last().isWhitespace()
                    }
                    }
                }
                else -> {
                    val text = node.textContent.orEmpty()
                    if (text.isNotEmpty()) {
                        if (text.isBlank()) pendingSpace = true else {
                            plain.append(text)
                            pendingSpace = text.last().isWhitespace()
                        }
                    }
                }
            }
            node = node.nextSibling
        }

        val text = if (words.isNotEmpty()) joinWords(words) else plain.toString().replace(Regex("\\s+"), " ").trim()
        if (text.isBlank() && bgLines.isEmpty()) return null

        val begin = p.getAttribute("begin").takeIf { it.isNotBlank() }?.let(::parseTime)
            ?: words.firstOrNull()?.t
            ?: bgLines.firstOrNull()?.t
            ?: return null
        val end = p.getAttribute("end").takeIf { it.isNotBlank() }?.let(::parseTime)
            ?: words.lastOrNull()?.e
            ?: bgLines.lastOrNull()?.e
            ?: (begin + 3f)

        val agent = agents.sideOf(agentIdOf(p))

        return SyncedLine(
            t = begin,
            e = end.coerceAtLeast(begin + 0.1f),
            text = text,
            words = words,
            bg = bgLines.takeIf { it.isNotEmpty() },
            agent = agent
        )
    }

    /**
     * Who sings what. `person` agents in order of appearance: the first one is the left side, any other singer the
     * right side. Group agents (`type="group"`, or Apple's `v1000` = everyone) sing with the lead, so they stay left
     * and never count as a second singer.
     */
    private class Agents(val persons: List<String>, val groups: Set<String>, var reference: String?) {
        fun sideOf(id: String): Int {
            if (id.isBlank()) return 0
            if (id in groups || isGroupId(id)) return 0
            val ref = reference ?: persons.firstOrNull() ?: id.also { reference = it }
            return if (id == ref) 0 else 1
        }
    }

    private fun isGroupId(id: String) = id.startsWith("v1000")

    private fun readAgents(root: Element): Agents {
        val persons = mutableListOf<String>()
        val groups = mutableSetOf<String>()
        collectElements(root, "ttm:agent").forEach { el ->
            val id = el.getAttribute("xml:id").ifBlank { el.getAttribute("id") }
            if (id.isBlank()) return@forEach
            val type = el.getAttribute("type").lowercase()
            if (type == "group" || type == "other" || isGroupId(id)) groups += id
            else if (id !in persons) persons += id
        }
        return Agents(persons, groups, persons.firstOrNull())
    }

    /** The agent set on the paragraph, or inherited from the nearest `<div>` / `<body>` that sets one. */
    private fun agentIdOf(p: Element): String {
        var cur: Node? = p
        while (cur is Element) {
            val el: Element = cur
            val direct = el.getAttribute("ttm:agent")
            val id = if (direct.isNotBlank()) direct else el.getAttribute("agent")
            if (id.isNotBlank()) return id
            cur = el.parentNode
        }
        return ""
    }

    private fun parseBackground(bg: Element): SyncedLine? {
        val words = mutableListOf<SyncedWord>()
        var pendingSpace = false
        var node = bg.firstChild
        while (node != null) {
            if (node is Element && node.tagName.equals("span", ignoreCase = true) && node.hasAttribute("begin")) {
                val raw = node.textContent.orEmpty()
                val text = raw.trim().trimStart('(').trimEnd(')').trim()
                if (text.isNotEmpty()) {
                    val t = parseTime(node.getAttribute("begin"))
                    val e = node.getAttribute("end").takeIf { it.isNotBlank() }?.let(::parseTime) ?: (t + 0.5f)
                    words += SyncedWord(
                        t = t,
                        e = e.coerceAtLeast(t + 0.01f),
                        text = text,
                        sp = words.isEmpty() || pendingSpace || raw.first().isWhitespace()
                    )
                }
                pendingSpace = raw.isNotEmpty() && raw.last().isWhitespace()
            } else if (node.nodeType == Node.TEXT_NODE && node.textContent.orEmpty().isNotEmpty()) {
                pendingSpace = true
            }
            node = node.nextSibling
        }
        if (words.isEmpty()) {
            val text = bg.textContent.orEmpty().trim().trimStart('(').trimEnd(')').trim()
            if (text.isBlank()) return null
            val t = bg.getAttribute("begin").takeIf { it.isNotBlank() }?.let(::parseTime) ?: return null
            val e = bg.getAttribute("end").takeIf { it.isNotBlank() }?.let(::parseTime) ?: (t + 2f)
            return SyncedLine(t = t, e = e, text = text)
        }
        return SyncedLine(t = words.first().t, e = words.last().e, text = joinWords(words), words = words)
    }

    /** Syllables with sp=false attach to the previous one, everything else is space-separated. */
    private fun joinWords(words: List<SyncedWord>): String = buildString {
        words.forEachIndexed { i, w ->
            if (i > 0 && w.sp) append(' ')
            append(w.text)
        }
    }

    /**
     * TTML clock values: `1:23.456`, `01:23:45.6`, `12.5`, `12.5s`, `1234ms`.
     */
    internal fun parseTime(raw: String): Float {
        val s = raw.trim().lowercase().replace(',', '.')
        if (s.isEmpty()) return 0f
        return when {
            s.endsWith("ms") -> (s.removeSuffix("ms").toFloatOrNull() ?: 0f) / 1000f
            s.endsWith("s") -> s.removeSuffix("s").toFloatOrNull() ?: 0f
            ":" in s -> {
                val parts = s.split(':')
                var seconds = 0f
                for (part in parts) seconds = seconds * 60f + (part.toFloatOrNull() ?: 0f)
                seconds
            }
            else -> s.toFloatOrNull() ?: 0f
        }
    }
}
