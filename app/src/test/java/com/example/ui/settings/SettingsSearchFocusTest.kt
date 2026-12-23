package com.example.ui.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search must land on the exact setting: the title (or focus title) of every search entry has to be a real row title
 * on that entry's page, otherwise tapping the result only opens the page. Plain JVM test: reads the checked-in sources.
 */
class SettingsSearchFocusTest {

    private val pageFiles = mapOf(
        "Appearance" to listOf("AppearanceSettingsScreen.kt", "AppLogoPickerRow.kt"),
        "Playback" to listOf("PlaybackSettingsScreen.kt", "AtmosSettings.kt"),
        "SoundEq" to listOf("SoundEqSettingsScreen.kt", "AutoEqSettings.kt", "CustomEqEditor.kt", "AudioDiagnosticsPanel.kt"),
        "Lyrics" to listOf("LyricsSettingsScreen.kt"),
        "Library" to listOf("LibrarySettingsScreen.kt"),
        "Integrations" to listOf("IntegrationsSettingsScreen.kt"),
        "Experimental" to listOf("ExperimentalSettingsScreen.kt"),
        "About" to listOf("AboutSettingsScreen.kt"),
        "Updates" to listOf("UpdatesSettingsScreen.kt")
    )

    /** Entries that point at a section (a header or a graph), not at a row: they open the page at the top. */
    private val sectionOnly = setOf("Frequency response graph")

    private fun settingsDir(): File = listOf(
        "src/main/java/com/example/ui/settings",
        "app/src/main/java/com/example/ui/settings"
    ).map { File(it) }.first { it.isDirectory }

    @Test
    fun everySearchEntryPointsAtARealRow() {
        val dir = settingsDir()
        val index = File(dir, "SettingsSearchIndex.kt").readText()
        val entry = Regex(
            """SettingsSearchEntry\(SettingsRoute\.(\w+), "(?:[^"\\]|\\.)*", "((?:[^"\\]|\\.)*)", "(?:[^"\\]|\\.)*"(?:, "(?:[^"\\]|\\.)*")?(?:, focus = "((?:[^"\\]|\\.)*)")?\)"""
        )
        val missing = mutableListOf<String>()
        var count = 0
        for (m in entry.findAll(index)) {
            val route = m.groupValues[1]
            val title = m.groupValues[2]
            if (title in sectionOnly) continue
            val target = m.groupValues[3].ifEmpty { title }
            val source = pageFiles[route].orEmpty().joinToString("\n") { File(dir, it).readText() }
            count++
            if ("\"$target\"" !in source) missing += "$route: $target"
        }
        assertTrue("no search entries were parsed", count > 50)
        assertTrue("search entries without a matching row title: $missing", missing.isEmpty())
    }
}
