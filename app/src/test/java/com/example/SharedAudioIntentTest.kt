package com.example

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression: a BROWSABLE Discord redirect (or any other VIEW scheme) used to be played as an audio file. */
class SharedAudioIntentTest {
    @Test fun fileManagerSchemesArePlayable() {
        assertTrue(isSharedAudioScheme("content"))
        assertTrue(isSharedAudioScheme("file"))
        assertTrue(isSharedAudioScheme("CONTENT"))
    }

    @Test fun discordRedirectIsNotAudio() {
        assertFalse(isSharedAudioScheme("discord-1576237742906413127"))
    }

    @Test fun webAndOtherSchemesAreNotAudio() {
        for (s in listOf("http", "https", "javascript", "intent", "ftp", "data", "")) assertFalse(s, isSharedAudioScheme(s))
        assertFalse(isSharedAudioScheme(null))
    }
}
