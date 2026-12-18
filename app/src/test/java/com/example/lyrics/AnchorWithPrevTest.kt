package com.example.lyrics.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AnchorWithPrevTest {
    @Test fun leavesRoomForThePreviousLineOnlyWhenThereIsOne() {
        assertEquals(6f, anchorWithPrev(6f, 80f, 4f, 0, true), 0f)   // first line: nothing above it
        assertEquals(90f, anchorWithPrev(6f, 80f, 4f, 3, true), 0f)
        assertEquals(6f, anchorWithPrev(6f, 80f, 4f, 3, false), 0f)  // other screens unchanged
    }
}
