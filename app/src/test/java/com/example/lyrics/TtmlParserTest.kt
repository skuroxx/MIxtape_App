package com.example.lyrics

import com.example.lyrics.parser.LrcParser
import com.example.lyrics.parser.TtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlParserTest {

    private val sample = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word">
          <head><metadata>
            <ttm:agent type="person" xml:id="v1"/>
            <ttm:agent type="person" xml:id="v2"/>
          </metadata></head>
          <body><div>
            <p begin="0:10.000" end="0:13.000" ttm:agent="v1"><span begin="0:10.000" end="0:10.400">Hel</span><span begin="0:10.400" end="0:10.800">lo</span> <span begin="0:10.800" end="0:11.500">world</span> <span ttm:role="x-bg"><span begin="0:11.600" end="0:12.000">(ooh)</span></span></p>
            <p begin="0:13.500" end="0:16.000" ttm:agent="v2"><span begin="0:13.500" end="0:14.500">Answer</span> <span begin="0:14.500" end="0:15.900">me</span></p>
          </div></body>
        </tt>
    """.trimIndent()

    @Test
    fun parsesSyllablesDuetAndBackgroundVocals() {
        val lyrics = TtmlParser.parse(sample, "BetterLyrics")
        assertNotNull(lyrics)
        lyrics!!
        assertTrue(lyrics.realWordSync)
        assertTrue(lyrics.hasDuet)

        val first = lyrics.lines.first { it.kind == null }
        assertEquals(10f, first.t, 0.001f)
        assertEquals("Hello world", first.text)
        // "Hel" + "lo" are one word (second syllable not space-started), "world" starts a new word.
        assertEquals(listOf(true, false, true), first.words.map { it.sp })
        assertEquals(0, first.agent)
        assertEquals("ooh", first.bg?.first()?.text)

        val second = lyrics.lines.last { it.kind == null }
        assertEquals(1, second.agent)
    }

    @Test
    fun parsesClockFormats() {
        assertEquals(83.456f, TtmlParser.parseTime("1:23.456"), 0.001f)
        assertEquals(3723.5f, TtmlParser.parseTime("01:02:03.5"), 0.001f)
        assertEquals(12.5f, TtmlParser.parseTime("12.5s"), 0.001f)
        assertEquals(1.234f, TtmlParser.parseTime("1234ms"), 0.001f)
    }

    @Test
    fun rejectsNonTtml() {
        assertFalse(TtmlParser.looksLikeTtml("[00:01.00] hello"))
        assertNull(TtmlParser.parse("not xml at all", "x"))
    }

    @Test
    fun enhancedLrcClosingTagEndsLastWord() {
        val parsed = LrcParser.parse("[00:12.00]<00:12.00>Hello <00:12.50>world <00:13.20>", "SimpMusic")
        val words = parsed.lines.first { it.kind == null }.words
        assertEquals(2, words.size)
        assertEquals(13.2f, words.last().e, 0.01f)
        assertTrue(parsed.realWordSync)
        assertTrue(parsed.isTimeSynced)
    }

    @Test
    fun plainTextIsNotTimeSynced() {
        val parsed = LrcParser.parse("just some\nplain lyrics", "LRCLIB", 120f)
        assertFalse(parsed.isTimeSynced)
        assertFalse(parsed.realWordSync)
    }
}
