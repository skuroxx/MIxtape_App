package com.example.ui.settings

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DropdownPlacementTest {
    private val window = IntSize(1080, 2400)
    private val menu = IntSize(700, 600)

    private fun place(anchor: IntRect, content: IntSize = menu, alignRight: Boolean = true) =
        computeMenuOffset(anchor, window, content, alignRight, margin = 24, gap = 12, topInset = 100, bottomInset = 130)

    @Test
    fun opensRightUnderTheSelectorLinedUpWithItsRightEdge() {
        val anchor = IntRect(700, 800, 1040, 900)
        assertEquals(IntOffset(1040 - 700, 900 + 12), place(anchor))
    }

    @Test
    fun canAlignToTheLeftEdgeInstead() {
        val anchor = IntRect(60, 800, 400, 900)
        assertEquals(IntOffset(60, 912), place(anchor, alignRight = false))
    }

    @Test
    fun flipsAboveWhenThereIsNoRoomBelowButMoreAbove() {
        val anchor = IntRect(700, 2000, 1040, 2100)   // near the bottom: 2100 + 600 would run past the navigation bar
        val at = place(anchor)
        assertEquals(2000 - 12 - 600, at.y)
    }

    @Test
    fun staysInsideTheWindowAtTheLeftAndRightEdges() {
        assertEquals(24, place(IntRect(0, 800, 200, 900)).x)                 // right-aligned would start off screen
        assertEquals(1080 - 700 - 24, place(IntRect(900, 800, 1080, 900), alignRight = false).x)
    }

    @Test
    fun staysClearOfTheSystemBars() {
        val tall = IntSize(700, 2300)
        val at = place(IntRect(700, 1200, 1040, 1300), tall)
        assertTrue(at.y >= 100 + 24)
        assertTrue(at.y + tall.height <= 2400 - 130 - 24 || at.y == 100 + 24)
    }

    @Test
    fun maxHeightIsTheRoomOnTheRoomierSideCappedAt320dpWorthOfPixels() {
        val cap = 960
        // plenty of room below: capped
        assertEquals(cap, menuMaxHeightPx(800, 900, 2400, 100, 130, 24, 12, cap, 360))
        // selector near the bottom: the room above is what is left, still capped
        assertEquals(cap, menuMaxHeightPx(2100, 2200, 2400, 100, 130, 24, 12, cap, 360))
        // short window: whatever fits, but never below the floor
        assertEquals(360, menuMaxHeightPx(300, 360, 700, 100, 130, 24, 12, cap, 360))
    }
}
