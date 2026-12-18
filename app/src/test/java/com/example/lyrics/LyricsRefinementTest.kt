package com.example.lyrics

import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import com.example.lyrics.parser.LrcParser
import com.example.lyrics.parser.TtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRefinementTest {

    // ------------------------------------------------------------------ duet: TTML

    private val ttmlHead = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <head><metadata>
            <ttm:agent type="person" xml:id="v1"/>
            <ttm:agent type="person" xml:id="v2"/>
            <ttm:agent type="group" xml:id="v1000"/>
          </metadata></head>
    """.trimIndent()

    @Test
    fun groupAgentStaysLeftAndSecondSingerGoesRight() {
        val xml = ttmlHead + """
          <body><div>
            <p begin="0:01.000" end="0:02.000" ttm:agent="v1"><span begin="0:01.000" end="0:02.000">One</span></p>
            <p begin="0:03.000" end="0:04.000" ttm:agent="v2"><span begin="0:03.000" end="0:04.000">Two</span></p>
            <p begin="0:05.000" end="0:06.000" ttm:agent="v1000"><span begin="0:05.000" end="0:06.000">Both</span></p>
          </div></body></tt>
        """.trimIndent()
        val lyrics = TtmlParser.parse(xml, "t")
        assertNotNull(lyrics)
        val sides = lyrics!!.lines.filter { it.kind == null }.map { it.agent }
        assertEquals(listOf(0, 1, 0), sides)
        assertTrue(lyrics.hasDuet)
    }

    @Test
    fun groupAgentAloneIsNotADuet() {
        val xml = ttmlHead + """
          <body><div>
            <p begin="0:01.000" end="0:02.000" ttm:agent="v1"><span begin="0:01.000" end="0:02.000">One</span></p>
            <p begin="0:03.000" end="0:04.000" ttm:agent="v1000"><span begin="0:03.000" end="0:04.000">All</span></p>
          </div></body></tt>
        """.trimIndent()
        assertFalse(TtmlParser.parse(xml, "t")!!.hasDuet)
    }

    @Test
    fun agentCanBeSetOnTheDiv() {
        val xml = ttmlHead + """
          <body>
            <div ttm:agent="v1"><p begin="0:01.000" end="0:02.000"><span begin="0:01.000" end="0:02.000">One</span></p></div>
            <div ttm:agent="v2"><p begin="0:03.000" end="0:04.000"><span begin="0:03.000" end="0:04.000">Two</span></p></div>
          </body></tt>
        """.trimIndent()
        val sides = TtmlParser.parse(xml, "t")!!.lines.filter { it.kind == null }.map { it.agent }
        assertEquals(listOf(0, 1), sides)
    }

    // ------------------------------------------------------------------ duet: LRC singer labels

    @Test
    fun lrcSingerLabelsBecomeDuetSides() {
        val lrc = """
            [00:01.00]v1: Hello there
            [00:03.00]v2: General Kenobi
            [00:05.00]v1: You are bold
            [00:07.00]a line with no label
        """.trimIndent()
        val parsed = LrcParser.parse(lrc, "t")
        val lines = parsed.lines.filter { it.kind == null }
        assertEquals(listOf("Hello there", "General Kenobi", "You are bold", "a line with no label"), lines.map { it.text })
        // an unlabeled line keeps the singer before it
        assertEquals(listOf(0, 1, 0, 0), lines.map { it.agent })
        assertTrue(parsed.hasDuet)
    }

    @Test
    fun ordinaryLyricsWithColonsAreNotSplit() {
        val lrc = """
            [00:01.00]Note: this is not a singer label
            [00:03.00]He said: run away
            [00:05.00]She said: stay here
        """.trimIndent()
        val parsed = LrcParser.parse(lrc, "t")
        assertFalse(parsed.hasDuet)
        assertEquals("Note: this is not a singer label", parsed.lines.first { it.kind == null }.text)
    }

    // ------------------------------------------------------------------ syllables / timing

    @Test
    fun glueedPunctuationMergesAndTimingFlowsContinuously() {
        val words = listOf(
            SyncedWord(0f, 0.5f, "Hel", true),
            SyncedWord(0.6f, 1.0f, "lo", false),
            SyncedWord(1.0f, 1.1f, ",", false),
            SyncedWord(1.2f, 2.0f, "world", true),
            SyncedWord(1.8f, 2.5f, "you", true)
        )
        val line = SyncedLine(t = 0f, e = 2.5f, text = "Hello, world you", words = words)
        val out = LyricsNormalizer.normalize(SyncedLyrics(listOf(line))).lines.first { it.kind == null }.words
        assertEquals(listOf("Hel", "lo,", "world", "you"), out.map { it.text })
        // small gap inside one word is closed so the fill does not stall
        assertEquals(0.6f, out[0].e, 0.001f)
        // overlapping words never fill at the same time
        assertEquals(1.8f, out[2].e, 0.001f)
    }

    @Test
    fun syllablesOfOneWordLiftTogether() {
        val words = listOf(SyncedWord(0f, 0.4f, "Hel", true), SyncedWord(0.4f, 0.8f, "lo", false))
        val lyrics = SyncedLyrics(listOf(SyncedLine(t = 0f, e = 1.2f, text = "Hello", words = words)))
        val states = LyricsEngine().computeState(lyrics, 0.3f).first().wordStates
        assertEquals(2, states.size)
        assertTrue(states[0].popAmp > 0f)
        assertEquals(states[0].popAmp, states[1].popAmp, 0.0001f)
    }

    @Test
    fun lrcParser_handlesSpacingFourDigitFracHoursAndRejectsAllZeroPlaceholder() {
        val good = LrcParser.parse(
            """
            [ti:Track]
            [ar:Artist]
            [ 00:05.2500 ] First line
            [00:01:02.50] Second line
            """.trimIndent(),
            "SimpMusic"
        )
        val sung = good.lines.filter { it.kind == null }
        assertTrue(good.isTimeSynced)
        assertEquals(listOf("First line", "Second line"), sung.map { it.text })
        assertEquals(5.25f, sung.first().t, 0.01f)
        assertEquals(62.5f, sung.last().t, 0.01f)

        val brokenZeros = LrcParser.parse(
            """
            [00:00.00] Line one
            [00:00.00] Line two
            """.trimIndent(),
            "BadProvider"
        )
        assertFalse("All-zero stamps must not claim time sync", brokenZeros.isTimeSynced)
    }

    @Test
    fun lyricsPlusParser_bridgesLineSyncedDurationsAcrossConsecutiveLines() {
        val json = """
            {
              "type": "Line",
              "lyrics": [
                {"time": 2000, "duration": 0, "text": "Line A"},
                {"time": 8000, "duration": 0, "text": "Line B"}
              ]
            }
        """.trimIndent()
        val parsed = com.example.lyrics.parser.LyricsPlusParser.parse(json, "LyricsPlus")
        assertNotNull(parsed)
        assertTrue(parsed!!.isTimeSynced)
        val first = parsed.lines.first { it.kind == null }
        assertTrue("Line A should extend smoothly toward Line B (${first.e})", first.e in 5.5f..8.0f)
        assertEquals(12, TtmlParser.parseTime("0:12,50").toInt())
    }
}
