package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingLayoutTest {
    @Test fun phoneUsesThreeByFour() = assertEquals(520f, edgeArtHeightDp(390f, 844f), 0.5f)
    @Test fun squareSourceStaysSquare() = assertEquals(390f, edgeArtHeightDp(390f, 844f, 1f), 0.5f)

    @Test fun splitsMovement() {
        val t = parseClassicalTitle("Beethoven: Symphony No. 5: I. Allegro con brio")
        assertEquals("Beethoven", t.composer)
        assertEquals("Symphony No. 5", t.work)
        assertEquals("I. Allegro con brio", t.movement)
    }

    @Test fun popTitleIsUntouched() = assertNull(parseClassicalTitle("Kill Bill").movement)
}
