package com.example.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real Sound & EQ screen: the Original quality status and switch, driven by clicks. */
@RunWith(RobolectricTestRunner::class)
// Tall window: the banner and explanations above the rows are long, and a default-size window would push the
// text under test off-screen (composed, but not displayed).
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class SoundEqScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun originalQualityStatusIsVisibleAndCanBeToggledFromSoundAndEq() {
        var current = UserSettings()
        composeRule.setContent {
            var settings by androidx.compose.runtime.remember { mutableStateOf(current) }
            SoundEqSettingsScreen(settings = settings, onUpdateSettings = { settings = it; current = it }, onBack = {})
        }
        composeRule.onNodeWithText("Original quality").assertIsDisplayed()
        composeRule.onNodeWithText("Original quality is on.", substring = true).assertDoesNotExist()

        composeRule.onNodeWithText("Original quality").performClick()
        composeRule.waitForIdle()
        assertTrue(current.soundOriginalQuality)
        composeRule.onNodeWithText("Original quality is on.", substring = true).assertIsDisplayed()
        // switching it on changed nothing else the user saved
        assertEquals(UserSettings().copy(soundOriginalQuality = true), current)

        composeRule.onNodeWithText("Original quality").performClick()
        composeRule.waitForIdle()
        assertFalse(current.soundOriginalQuality)
        composeRule.onNodeWithText("Original quality is on.", substring = true).assertDoesNotExist()
        assertEquals(UserSettings(), current)
    }

    @Test
    fun savedModesAreNamedSeparatelyFromOriginalQuality() {
        var current = UserSettings().copy(soundPureDirect = true, soundOriginalQuality = true)
        composeRule.setContent { SoundEqSettingsScreen(settings = current, onUpdateSettings = { current = it }, onBack = {}) }
        composeRule.onNodeWithText("Also on, as your saved audio mode: Pure Direct.", substring = true).assertIsDisplayed()
    }
}
