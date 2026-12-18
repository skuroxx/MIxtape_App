package com.example.lyrics

import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.engine.asLineLevel
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsV72Test {

    @Test
    fun popIsShortAndSettlesToZero() {
        assertEquals(0f, LyricsEngine.popAt(-0.01f), 0f)
        assertEquals(0f, LyricsEngine.popAt(0f), 0.001f)
        assertEquals(1f, LyricsEngine.popAt(0.10f), 0.02f)          // peak after ~100 ms
        assertTrue(LyricsEngine.popAt(0.20f) in 0.01f..0.99f)       // easing back down, no bounce
        assertEquals(0f, LyricsEngine.popAt(0.33f), 0f)             // done inside ~320 ms
    }

    @Test
    fun scrollWaitsForTheSungLineToFinish() {
        val engine = LyricsEngine()
        val lines = listOf(
            SyncedLine(t = 0f, e = 4f, text = "a b"),
            SyncedLine(t = 3f, e = 6f, text = "c d")   // starts while line 0 is still being sung
        )
        assertEquals(0, engine.currentIndex(lines, 3.5f))   // held on line 0 until it ends
        assertEquals(1, engine.currentIndex(lines, 4.1f))
    }

    @Test
    fun heldNoteBloomsFastStaysLitThenReleases() {
        val w = SyncedWord(t = 10f, e = 11.4f, text = "Damn")
        assertEquals(0f, LyricsEngine.zoomAt(w, 10f), 0.001f)
        assertEquals(1f, LyricsEngine.zoomAt(w, 10.2f), 0.2f)               // attacked by ~120 ms
        assertTrue(LyricsEngine.zoomAt(w, 11.3f) > LyricsEngine.zoomAt(w, 10.5f)) // keeps stretching while held
        assertEquals(0f, LyricsEngine.zoomAt(w, 12f), 0.001f)               // released 0.5 s after the end
    }

    @Test
    fun heldWordMotionFollowsTheVocalClockAndSettles() {
        assertEquals(1f, LyricsEngine.charMotionAt(9.9f, 10f, 4f, 4, 0).scale, 0f)          // not reached yet
        val peak = (0 until 4).maxOf { LyricsEngine.charMotionAt(12f, 10f, 4f, 4, it).scale }
        assertTrue(peak in 1.05f..1.14f)                                                     // swells, never past 1.14x
        val rest = LyricsEngine.charMotionAt(30f, 10f, 4f, 4, 0)
        assertEquals(1f, rest.scale, 0.0001f)                                                // fully settled
        assertEquals(0.92f * LyricsEngine.NORMAL_RISE_DP, rest.dyDp, 0.001f)                 // keeps the resting 2 px rise
        assertEquals(0f, rest.glow, 0f)
        // am-lyrics: one glow per WORD, from the word's start (not staggered per letter), at the same level for every
        // letter, peaking at 0.4 * emphasis (emphasis = clamp(duration - 1, 0, 1)) and gone after the fade.
        val early = (0 until 4).map { LyricsEngine.charMotionAt(10.6f, 10f, 4f, 4, it).glow }
        assertTrue(early.all { it > 0f && it == early[0] })
        assertTrue(LyricsEngine.charMotionAt(13.9f, 10f, 4f, 4, 0).glow <= 0.4f)
        assertEquals(0f, LyricsEngine.charMotionAt(10f, 10f, 4f, 4, 0).glow, 0f)
    }

    @Test
    fun normalWordRiseSpringReachesTwoSecondsAndNeverOvershootsMuch() {
        assertEquals(0f, LyricsEngine.riseProgress(-0.1f), 0f)
        assertTrue(LyricsEngine.riseProgress(0.6f) in 0.5f..0.9f)
        assertEquals(1f, LyricsEngine.riseProgress(2f), 0f)
        assertTrue((0..40).all { LyricsEngine.riseProgress(it * 0.05f) <= 1.01f })
    }

    @Test
    fun lineOnlyLinesAreFlaggedAsEstimatedAndStrippedToLineLevel() {
        val lyrics = SyncedLyrics(
            lines = listOf(
                SyncedLine(t = 1f, e = 3f, text = "hello there friend"),
                SyncedLine(t = 5f, e = 7f, text = "second line here")
            )
        )
        val normalized = LyricsNormalizer.normalize(lyrics)
        val sung = normalized.lines.filter { it.kind != "break" }
        assertTrue(sung.all { it.wordsEstimated })
        assertTrue(sung.all { it.words.isNotEmpty() })               // the normalizer still guesses (for line ends)
        val stripped = sung.map { it.asLineLevel() }
        assertTrue(stripped.all { it.words.isEmpty() && !it.wordsEstimated })
    }

    @Test
    fun realWordTimingsAreNeverFlaggedEstimated() {
        val line = SyncedLine(
            t = 1f, e = 2f, text = "hi there",
            words = listOf(SyncedWord(1f, 1.4f, "hi", true), SyncedWord(1.5f, 2f, "there", true))
        )
        val normalized = LyricsNormalizer.normalize(SyncedLyrics(listOf(line), hasWordSync = true, realWordSync = true))
        assertFalse(normalized.lines.filter { it.kind != "break" }.any { it.wordsEstimated })
    }
}
