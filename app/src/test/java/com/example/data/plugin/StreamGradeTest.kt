package com.example.data.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamGradeTest {
    @Test
    fun lowGradeStreamsAreRecognised() {
        assertTrue(StreamGrade.isLow(false, "audio/mp4; codecs=\"mp4a.40.5\"", 128_000))
        assertTrue(StreamGrade.isLow(false, "audio/mp4", 61_000))
        assertTrue(StreamGrade.isLow(true, "video/mp4", 500_000))
        assertFalse(StreamGrade.isLow(false, "audio/webm; codecs=\"opus\"", 150_000))
        assertFalse(StreamGrade.isLow(false, "audio/mp4; codecs=\"mp4a.40.2\"", 128_000))
        assertFalse(StreamGrade.isLow(false, "audio/flac", 0))
    }
}
