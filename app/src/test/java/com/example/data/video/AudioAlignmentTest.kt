package com.example.data.video

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class AudioAlignmentTest {
    @Test
    fun findsIntroOffset() {
        val rnd = Random(7)
        val song = FloatArray(1_200) { if (rnd.nextInt(5) == 0) rnd.nextFloat() else 0f }
        val video = FloatArray(40) + song // 40 hops * 50 ms = 2 s intro
        assertEquals(2_000L, estimateVideoOffsetMs(song, video))
    }
}
