package com.example.player

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionResumeIntentTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sessionSavedBeforeIntentExistedNeverAutoResumes() {
        val old = """{"index":0,"positionMs":5000,"savedAtEpochMs":1}"""
        assertFalse(json.decodeFromString<SavedPlaybackSession>(old).resumeIntent)
    }

    @Test
    fun resumeIntentSurvivesSaveAndLoad() {
        val s = SavedPlaybackSession(resumeIntent = true, positionMs = 42_000L)
        assertTrue(json.decodeFromString<SavedPlaybackSession>(json.encodeToString(s)).resumeIntent)
    }
}
