package com.example.lyrics

import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.engine.SyncClock
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import com.example.lyrics.parser.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsEngineTest {

    @Test
    fun testSyllableCounting() {
        assertEquals(1, LyricsNormalizer.countSyllables("cat"))
        assertEquals(2, LyricsNormalizer.countSyllables("hello"))
        assertEquals(3, LyricsNormalizer.countSyllables("beautiful"))
        assertEquals(1, LyricsNormalizer.countSyllables("the"))
    }

    @Test
    fun testSyncClockInterpolation() {
        val clock = SyncClock()
        clock.bufferLeadMs = 60f
        clock.userOffsetMs = 0f

        // Play at 10.0s
        clock.update(positionSec = 10.0f, isPlaying = true)
        val t0 = clock.currentTime()
        // Should include +60ms lead = ~10.06s
        assertTrue(t0 >= 10.05f)

        // Paused at 15.0s
        clock.update(positionSec = 15.0f, isPlaying = false)
        val tPaused = clock.currentTime()
        assertEquals(15.06f, tPaused, 0.01f)
    }

    @Test
    fun testSyncClockSeekRunsFromTargetWhilePlayerEchoesIt() {
        val clock = SyncClock()
        clock.bufferLeadMs = 0f
        clock.userOffsetMs = 0f
        clock.update(positionSec = 10.0f, isPlaying = true)

        clock.seekTo(30.0f)
        assertEquals(30.0f, clock.currentTime(), 0.05f)
        // the player keeps reporting the requested target until the seek lands: that is not a stall
        clock.update(positionSec = 30.0f, isPlaying = true)
        Thread.sleep(200)
        clock.update(positionSec = 30.0f, isPlaying = true)
        assertTrue(clock.currentTime() >= 30.15f)
    }

    @Test
    fun testSyncClockTrustsFirstRealSampleAfterSeek() {
        val clock = SyncClock()
        clock.bufferLeadMs = 0f
        clock.userOffsetMs = 0f
        clock.update(positionSec = 10.0f, isPlaying = true)
        clock.seekTo(30.0f)
        Thread.sleep(300)
        // the seek landed a little behind the optimistic clock: follow the player, do not keep 80 % of the error
        clock.update(positionSec = 30.05f, isPlaying = true)
        assertEquals(30.05f, clock.currentTime(), 0.05f)
    }

    @Test
    fun testNormalizerInjectsBreaksForGapsGte5s() {
        val lines = listOf(
            SyncedLine(
                t = 0f, e = 3f, text = "First line",
                words = listOf(SyncedWord(0f, 1.5f, "First"), SyncedWord(1.5f, 3f, "line"))
            ),
            SyncedLine(
                t = 10f, e = 13f, text = "Second line after 7s break",
                words = listOf(SyncedWord(10f, 11f, "Second"), SyncedWord(11f, 13f, "line"))
            )
        )
        val normalized = LyricsNormalizer.normalize(SyncedLyrics(lines))
        assertEquals(3, normalized.lines.size)
        assertEquals("break", normalized.lines[1].kind)
        // like the web: the break starts 0.25 s after the last line ends and stops 0.3 s before the next one
        assertEquals(3.25f, normalized.lines[1].t, 0.01f)
        assertEquals(9.7f, normalized.lines[1].e, 0.01f)
    }

    @Test
    fun testNormalizerSplitsParentheticalBackgroundVocals() {
        val lines = listOf(
            SyncedLine(t = 0f, e = 4f, text = "I love you (always and forever)")
        )
        val normalized = LyricsNormalizer.normalize(SyncedLyrics(lines))
        val mainLine = normalized.lines.first()
        assertEquals("I love you", mainLine.text)
        assertNotNull(mainLine.bg)
        assertEquals(1, mainLine.bg?.size)
        assertEquals("always and forever", mainLine.bg?.first()?.text)
    }

    @Test
    fun testLrcParserWithTimestamps() {
        val lrc = """
            [00:01.00]First line of the song
            [00:05.50]Second line with words
            [00:10.00]Final line
        """.trimIndent()

        val parsed = LrcParser.parse(lrc, source = "TestProvider")
        assertEquals(3, parsed.lines.size)
        assertEquals("First line of the song", parsed.lines[0].text)
        assertEquals(1.0f, parsed.lines[0].t, 0.01f)
        // no word timing: sung for a natural length, then rests until the next line (never past it)
        assertTrue(parsed.lines[0].e > 1.0f && parsed.lines[0].e < 5.5f)
    }

    @Test
    fun testLyricsEngineFindActiveLine() {
        val engine = LyricsEngine()
        val lines = listOf(
            SyncedLine(t = 1.0f, e = 4.0f, text = "Line 1"),
            SyncedLine(t = 5.0f, e = 8.0f, text = "Line 2")
        )

        // 50ms lookahead: 0.96s activates Line 1
        assertEquals(0, engine.findActiveLine(lines, 0.96f))
        assertEquals(0, engine.findActiveLine(lines, 2.5f))
        // 250ms linger: 4.2s still active for Line 1
        assertEquals(0, engine.findActiveLine(lines, 4.2f))
        // Line 2 starts at 5.0s, lookahead at 4.96s
        assertEquals(1, engine.findActiveLine(lines, 4.96f))
        assertEquals(1, engine.findActiveLine(lines, 6.0f))
    }

    @Test
    fun testWordClassificationShortVsLong() {
        val engine = LyricsEngine()
        val shortWord = SyncedWord(t = 0f, e = 0.5f, text = "quick") // 0.5s < 1.1s
        val longWord = SyncedWord(t = 0f, e = 2.0f, text = "stretch") // 2.0s >= 1.1s

        val lines = listOf(
            SyncedLine(t = 0f, e = 2.5f, text = "quick stretch", words = listOf(shortWord, longWord))
        )
        val states = engine.computeState(SyncedLyrics(lines), timeSec = 0.2f)
        val wordStates = states.first().wordStates

        assertTrue(wordStates[0].isShortPop)
        assertFalse(wordStates[0].isLongZoom)

        assertFalse(wordStates[1].isShortPop)
        assertTrue(wordStates[1].isLongZoom)
    }
}
