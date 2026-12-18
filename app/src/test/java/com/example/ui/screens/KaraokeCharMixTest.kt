package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class KaraokeCharMixTest {
    @Test fun wipeSweepsLeftToRight() {
        assertEquals(1f, karaokeCharMix(0.5f, 1, 4), 0f)
        assertEquals(0f, karaokeCharMix(0.5f, 2, 4), 0f)
        assertEquals(0.5f, karaokeCharMix(0.125f, 0, 4), 1e-6f)
    }

    @Test fun vowelSignStaysWithItsConsonant() {
        assertEquals(listOf("\u0995\u09BF", "\u09A4"), graphemes("\u0995\u09BF\u09A4")) // Bengali "কিত"
        assertEquals(listOf("a", "b"), graphemes("ab"))
    }
}
