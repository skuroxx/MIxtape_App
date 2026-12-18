package com.example.ui

import com.example.audio.TrackMetadataFormatter
import com.example.data.model.ArtworkRegistry
import com.example.data.model.TrackItem
import com.example.ui.components.sharpArtworkUrl
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ArtworkResolutionTest {

    @Test
    fun sharpArtworkUrl_preservesOriginalHighResAndNeverDowngrades() {
        val original2048 = "https://lh3.googleusercontent.com/abc123=w2048-h2048-l90-rj"
        assertEquals(original2048, sharpArtworkUrl(original2048, 2048))
        assertEquals(original2048, sharpArtworkUrl(original2048, 544))

        val tiny = "https://lh3.googleusercontent.com/abc123=w60-h60-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=w2048-h2048-l90-rj",
            sharpArtworkUrl(tiny, 2048)
        )

        val tinyS = "https://lh3.googleusercontent.com/abc123=s120-c-k"
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=s2048-c-k",
            sharpArtworkUrl(tinyS, 2048)
        )
    }

    @Test
    fun trackMetadataFormatter_upscalesAllGoogleArtworkHostsToTargetResolution() {
        val yt3 = "https://yt3.googleusercontent.com/cover=w120-h120-l90-rj"
        assertEquals(
            "https://yt3.googleusercontent.com/cover=w2048-h2048-l90-rj",
            TrackMetadataFormatter.upscaleArtworkUrl(yt3, 2048)
        )

        val bare = "https://lh4.googleusercontent.com/cover"
        assertEquals(
            "https://lh4.googleusercontent.com/cover=w2048-h2048-l90-rj",
            TrackMetadataFormatter.upscaleArtworkUrl(bare, 2048)
        )
    }

    @Test
    fun artworkRegistry_upgradesCachedSameHostUrlWhenHigherResolutionArrives() {
        val track = TrackItem(
            videoId = "upgrade_test_vid",
            title = "Song",
            artist = "Artist",
            thumbnailUrl = "https://lh3.googleusercontent.com/x=w120-h120-l90-rj"
        )
        assertEquals("https://lh3.googleusercontent.com/x=w120-h120-l90-rj", ArtworkRegistry.canonicalUrl(track))

        ArtworkRegistry.remember("upgrade_test_vid", "https://lh3.googleusercontent.com/x=w2048-h2048-l90-rj")
        assertEquals(
            "https://lh3.googleusercontent.com/x=w2048-h2048-l90-rj",
            ArtworkRegistry.canonicalUrl(track)
        )
    }

    @Test
    fun capAppleSize_preserves3000pxOriginalForOriginalSetting() {
        val apple = "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/aa/bb/cc/100x100bb.jpg"
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/aa/bb/cc/3000x3000bb.jpg",
            ArtworkRegistry.capAppleSize(apple, 2048)
        )
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/aa/bb/cc/1080x1080bb.jpg",
            ArtworkRegistry.capAppleSize(apple, 1080)
        )
    }

    @Test
    fun uiThemeOptions_defaultToGlassUiAndMapMaterial3() {
        val defaults = com.example.data.model.UserSettings()
        assertEquals("Glass UI", defaults.uiTheme)
        assertEquals(listOf("Glass UI", "Material 3 Expressive"), com.example.ui.theme.UiThemeOptions)
        assertEquals(false, com.example.ui.theme.isMaterial3UiTheme("Glass UI"))
        assertEquals(false, com.example.ui.theme.isMaterial3UiTheme("Current UI"))
        assertEquals("Glass UI", com.example.ui.theme.normalizeUiTheme("Current UI"))
        assertEquals(true, com.example.ui.theme.isMaterial3UiTheme("Material 3 Expressive"))
        assertEquals(true, com.example.ui.theme.isMaterial3UiTheme("Material 3"))
        assertEquals(false, com.example.ui.theme.isMaterial3UiTheme("Unknown"))
    }
}
