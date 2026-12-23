package com.example

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Guards which components other apps can reach. Regression for the widget provider, which was exported and whose
 * onReceive acts on play/pause/next/previous/like actions without checking the sender: any installed app could control
 * playback. Plain JVM test: it parses the checked-in manifest, no Android classes needed.
 */
class ManifestExposureTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val toolsNs = "http://schemas.android.com/tools"

    private fun manifest(): Element {
        // Gradle runs unit tests with the module directory as working directory; a repo-root run is also accepted.
        val file = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
            .map { File(it) }.firstOrNull { it.isFile }
        assertNotNull("AndroidManifest.xml not found from ${File(".").absolutePath}", file)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(file!!).documentElement
    }

    private class Component(val tag: String, val name: String, val exported: String?, val permission: String?)

    private fun components(): List<Component> {
        val app = manifest().getElementsByTagName("application").item(0) as Element
        val out = mutableListOf<Component>()
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val nodes = app.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as Element
                // tools:node="remove" only deletes a component that a library manifest would merge in; it ships nothing.
                if (e.getAttributeNS(toolsNs, "node") == "remove") continue
                out += Component(
                    tag = tag,
                    name = e.getAttributeNS(androidNs, "name"),
                    exported = e.getAttributeNS(androidNs, "exported").ifEmpty { null },
                    permission = e.getAttributeNS(androidNs, "permission").ifEmpty { null }
                )
            }
        }
        return out
    }

    @Test
    fun widgetProviderIsNotExported() {
        val widget = components().single { it.name == ".widget.MixtapeWidgetProvider" }
        assertEquals("false", widget.exported)
    }

    @Test
    fun exportedComponentsAreExactlyTheKnownEntryPoints() {
        val exported = components().filter { it.exported == "true" }.map { it.name }.toSet()
        // Each entry is exported for a reason: launcher / deep links, Media3 session clients, the media-button
        // broadcast from the system, the wallpaper service (protected by BIND_WALLPAPER below), and the launcher
        // activity-aliases behind Settings > Appearance > App logo (exactly one is enabled; each needs exported=true
        // for its LAUNCHER intent filter).
        val expected = setOf(
            ".MainActivity",
            ".LauncherMixtape",
            ".LauncherStatic",
            ".LauncherMercury",
            ".LauncherPrism",
            ".LauncherNitrous",
            ".player.MusicPlaybackService",
            "androidx.media3.session.MediaButtonReceiver",
            ".wallpaper.MixtapeLiveWallpaperService"
        )
        assertEquals("A component was newly exported (or one stopped being exported). Review it, then update this list.", expected, exported)
    }

    @Test
    fun wallpaperServiceRequiresTheSystemBindPermission() {
        val wp = components().single { it.name == ".wallpaper.MixtapeLiveWallpaperService" }
        assertEquals("android.permission.BIND_WALLPAPER", wp.permission)
    }

    @Test
    fun everyComponentStatesExportedExplicitly() {
        val missing = components().filter { it.exported == null }.map { it.name }
        assertTrue("Components without an explicit android:exported: $missing", missing.isEmpty())
    }

    @Test
    fun applicationDoesNotAllowCleartextTraffic() {
        val app = manifest().getElementsByTagName("application").item(0) as Element
        assertFalse(app.getAttributeNS(androidNs, "usesCleartextTraffic") == "true")
    }
}
