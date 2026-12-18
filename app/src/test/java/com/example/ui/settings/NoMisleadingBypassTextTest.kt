package com.example.ui.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Cheap regression guard (plain JVM, reads source files): every screen must take its bypass wording from BypassModes, so
 * none may hard-code the old "Pure Direct / Bit-perfect" blame, and the docs must not claim Original quality deletes
 * anything. Skips itself when the sources are not where Gradle's working directory expects them.
 */
class NoMisleadingBypassTextTest {
    private fun sources(): List<File> {
        val root = File("src/main/java/com/example/ui")
        assumeTrue("sources not found from ${File(".").absolutePath}", root.isDirectory)
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun noScreenHardCodesAPureDirectBitPerfectExplanation() {
        val offenders = sources().filter { it.readText().contains("Pure Direct / Bit-perfect") }.map { it.name }
        assertTrue("These screens blame Pure Direct / Bit-perfect directly: $offenders", offenders.isEmpty())
    }

    @Test
    fun noScreenSaysRemovingAnOutputProfileDeletesIt() {
        val offenders = sources().filter { f -> f.readText().let { it.contains("Deletes this output") || it.contains("deletes per-output") } }.map { it.name }
        assertTrue("Still describes a destructive removal: $offenders", offenders.isEmpty())
    }

    @Test
    fun docsDoNotClaimOriginalQualityDeletesProfiles() {
        val docs = listOf("../CHANGELOG_BETA.md", "../ENGINEERING_REPORT_V59_SOUND_EQ.md").map { File(it) }.filter { it.isFile }
        assumeTrue("docs not found", docs.isNotEmpty())
        for (doc in docs) {
            val text = doc.readText().lowercase()
            assertTrue("${doc.name} says Original quality deletes overrides", !text.contains("deletes per-output overrides"))
        }
    }
}
