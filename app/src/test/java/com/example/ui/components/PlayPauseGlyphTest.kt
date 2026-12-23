package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPauseGlyphTest {
    private val s = 100f

    @Test
    fun theTriangleIsOpticallyCentred() {
        val g = GlyphGeometry.play(s)
        assertEquals(s / 2f, g.opticalCentreX, 0.01f)
    }

    @Test
    fun theTriangleIsCentredVerticallyAndFitsTheSquare() {
        val g = GlyphGeometry.play(s)
        assertEquals(s / 2f, (g.topY + g.bottomY) / 2f, 0.01f)
        assertTrue(g.outerLeft >= 0f && g.outerRight <= s)
        assertTrue(g.topY - g.radius >= 0f && g.bottomY + g.radius <= s)
    }

    @Test
    fun theBoundingBoxIsPushedRightOfCentreWhichIsWhatLooksCentred() {
        val g = GlyphGeometry.play(s)
        val boxCentre = (g.outerLeft + g.outerRight) / 2f
        assertTrue("bounding box centre should be right of the glyph centre", boxCentre > s / 2f)
    }

    @Test
    fun thePauseBarsAreSymmetric() {
        val g = GlyphGeometry.pause(s)
        assertEquals(s - (g.rightBarX + g.barWidth), g.leftBarX, 0.01f)
        assertEquals(s / 2f, g.barTop + g.barHeight / 2f, 0.01f)
    }
}
