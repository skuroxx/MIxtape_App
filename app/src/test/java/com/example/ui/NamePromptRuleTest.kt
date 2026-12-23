package com.example.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.ui.components.cleanName

class NamePromptRuleTest {
    private fun ask(
        loaded: Boolean = true,
        entry: Boolean = true,
        asked: Boolean = false,
        name: String = "Guest"
    ) = shouldAskForName(loaded, entry, asked, name)

    @Test fun aNewListenerWithAPlaceholderNameIsAsked() {
        for (name in listOf("", " ", "Guest", "listener", "LISTENER")) assertTrue(name, ask(name = name))
    }

    @Test fun someoneWithARealNameIsNeverAsked() = assertFalse(ask(name = "Maya"))

    @Test fun nobodyIsAskedTwice() = assertFalse(ask(asked = true))

    @Test fun nothingIsAskedBeforeTheSettingsAreReadOrWhileTheEntryScreenIsUp() {
        assertFalse(ask(loaded = false))
        assertFalse(ask(entry = false))
    }

    @Test fun aTypedNameIsTrimmedAndAnEmptyOneIsRejected() {
        assertEquals("Maya", cleanName("  Maya "))
        assertEquals(null, cleanName("   "))
    }
}
