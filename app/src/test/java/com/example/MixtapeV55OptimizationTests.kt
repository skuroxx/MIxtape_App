package com.example

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import com.example.player.AudioFocusCoordinator
import com.example.player.CrossfadeDeckHost
import com.example.player.WarmAheadTracker
import com.example.ui.theme.SongColorExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MixtapeV55OptimizationTests {

    @Test
    fun canonicalArtworkKey_deduplicatesResolutionVariants() {
        val gSmall = "https://lh3.googleusercontent.com/cover123=w120-h120-l90-rj"
        val gLarge = "https://lh3.googleusercontent.com/cover123=w2048-h2048-l90-rj"
        assertEquals(
            SongColorExtractor.canonicalArtworkKey(gSmall),
            SongColorExtractor.canonicalArtworkKey(gLarge)
        )

        val appleSmall = "https://is1-ssl.mzstatic.com/image/thumb/Music/100x100bb.jpg"
        val appleLarge = "https://is1-ssl.mzstatic.com/image/thumb/Music/3000x3000bb.jpg"
        assertEquals(
            SongColorExtractor.canonicalArtworkKey(appleSmall),
            SongColorExtractor.canonicalArtworkKey(appleLarge)
        )

        val ytHq = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        val ytMax = "https://i.ytimg.com/vi_webp/dQw4w9WgXcQ/maxresdefault.webp"
        assertEquals(
            SongColorExtractor.canonicalArtworkKey(ytHq),
            SongColorExtractor.canonicalArtworkKey(ytMax)
        )
    }

    @Test
    fun paletteFromBitmap_extractsChromaticAndNeutralPalettesInSinglePass() {
        val blueBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(25, 110, 240))
        }
        val bluePalette = SongColorExtractor.paletteFromBitmap(blueBmp)
        assertTrue(bluePalette.accent.blue > bluePalette.accent.red)
        assertTrue(bluePalette.c1.blue > bluePalette.c1.red)
        assertTrue(bluePalette.c3.luminanceCompat() < 0.2f)
        blueBmp.recycle()

        val grayBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(180, 180, 180))
        }
        val grayPalette = SongColorExtractor.paletteFromBitmap(grayBmp)
        assertEquals(grayPalette.c1.red, grayPalette.c1.green, 0.02f)
        assertEquals(grayPalette.c1.green, grayPalette.c1.blue, 0.02f)
        grayBmp.recycle()
    }

    @Test
    fun isColorNoticeablyDifferent_suppressesNegligibleJitter() {
        val base = Color(0.20f, 0.45f, 0.90f)
        val tinyShift = Color(0.21f, 0.46f, 0.91f)
        val largeShift = Color(0.88f, 0.22f, 0.30f)

        assertFalse(SongColorExtractor.isColorNoticeablyDifferent(base, tinyShift))
        assertTrue(SongColorExtractor.isColorNoticeablyDifferent(base, largeShift))
        assertTrue(SongColorExtractor.isColorNoticeablyDifferent(null, base))
        assertFalse(SongColorExtractor.isColorNoticeablyDifferent(null, null))
    }

    @Test
    fun audioFocusCoordinator_handlesTransientLossAndExplicitPause() {
        val coord = AudioFocusCoordinator()
        assertFalse(coord.hasFocus)

        assertTrue(coord.requestFocus { AudioFocusCoordinator.RequestResult.GRANTED })
        assertTrue(coord.hasFocus)

        coord.onTransientFocusLoss(wasPlaying = true)
        assertFalse(coord.hasFocus)
        assertTrue(coord.resumeOnFocusGain)

        // Gain after transient loss must request resume once
        assertTrue(coord.onFocusGain())
        assertTrue(coord.hasFocus)
        assertFalse(coord.onFocusGain())

        var abandoned = 0
        coord.onExplicitPause { abandoned++ }
        assertEquals(1, abandoned)
        assertFalse(coord.hasFocus)
        assertFalse(coord.resumeOnFocusGain)
    }

    @Test
    fun warmAheadTracker_andDeckHostDefaults_behaveSafely() {
        val tracker = WarmAheadTracker()
        assertTrue(tracker.tryBegin("track_1"))
        assertFalse(tracker.tryBegin("track_1"))
        tracker.clearIfMatches("track_1")
        assertTrue(tracker.tryBegin("track_1"))
        assertNotEquals("track_2", tracker.lastWarmAheadId)

        val stubHost = object : CrossfadeDeckHost {
            override val activeMediaId: String? = null
            override val activePositionMs: Long = 0L
            override val activeDurationMs: Long = 0L
            override val activeIsPlaying: Boolean = false
            override val activePlayWhenReady: Boolean = false
            override val activePlaybackState: Int = 1
            override fun setActiveVolume(volume: Float) {}
            override fun setOutgoingVolume(volume: Float) {}
            override fun setPlaybackParameters(params: androidx.media3.common.PlaybackParameters) {}
            override fun setRepeatMode(repeatMode: Int) {}
            override fun playActive() {}
            override fun pauseActive() {}
            override fun seekActive(positionMs: Long) {}
            override fun loadAndPlayOnActive(item: androidx.media3.common.MediaItem, startPositionMs: Long) {}
            override fun stopAndClearActive() {}
            override fun addGaplessNextItem(item: androidx.media3.common.MediaItem) {}
            override fun clearGaplessNextItems() {}
            override suspend fun prepareStandby(
                item: androidx.media3.common.MediaItem,
                playbackParameters: androidx.media3.common.PlaybackParameters,
                timeoutMs: Long
            ) = false
            override fun isStandbyReady(mediaId: String) = false
            override fun commitStandbyToActive(expectedMediaId: String) = null
            override fun pauseBothDecks() {}
            override fun resumeBothDecks() {}
            override fun stopAndClearOutgoing() {}
            override fun clearStandby() {}
            override fun setEventListener(listener: CrossfadeDeckHost.Listener?) {}
        }
        assertFalse(stubHost.seekToGaplessNext())
    }

    @Test
    fun lightweightEffects_downgradesShadersAndBlurWithoutTouchingResolution() {
        val flagship = com.example.ui.theme.DeviceCapabilities(
            isLowRam = false,
            isWeakGpu = false,
            shaderTier = com.example.ui.theme.ShaderTier.FULL_AGSL,
            canUseRenderEffectBlur = true,
            maxCanvasWidth = 1080,
            maxCanvasHeight = 1920,
            recommendedHeroArtworkPx = 1080,
            recommendedListArtworkPx = 300
        )
        assertTrue(flagship.canUseAgsl)
        assertTrue(flagship.canUseRenderEffectBlur)

        val classic = flagship.withLightweightEffects()
        assertFalse(classic.canUseAgsl)
        assertFalse(classic.canUseRenderEffectBlur)
        assertEquals(com.example.ui.theme.ShaderTier.LIGHTWEIGHT_GRADIENT, classic.shaderTier)
        assertEquals(33_000_000L, classic.targetShaderFrameIntervalNs)
        assertEquals(1080, classic.recommendedHeroArtworkPx)

        val defaultSettings = com.example.data.model.UserSettings()
        assertFalse(defaultSettings.lightweightEffects)
        assertTrue(defaultSettings.copy(lightweightEffects = true).lightweightEffects)
        assertEquals("Glass UI", com.example.ui.theme.normalizeUiTheme("Current UI"))
        assertEquals("Material 3 Expressive", com.example.ui.theme.normalizeUiTheme("Material 3 Expressive"))
    }

    @Test
    fun searchQueryRefiner_cleansDecorationsAndDemotesUnrequestedCovers() {
        assertEquals(
            "Sao Paulo The Weeknd",
            com.example.data.search.SearchQueryRefiner.refineQuery("  Sao Paulo — The Weeknd (Official Music Video) [4K]  ")
        )
        val karaoke = com.example.data.model.SearchResultItem(
            id = "k1",
            type = com.example.data.model.BrowseItemType.SONG,
            title = "Sao Paulo (Karaoke Version)",
            artist = "Cover Artist",
            thumbnail = "",
            duration = 150L
        )
        val official = com.example.data.model.SearchResultItem(
            id = "o1",
            type = com.example.data.model.BrowseItemType.SONG,
            title = "Sao Paulo",
            artist = "The Weeknd",
            thumbnail = "",
            duration = 148L
        )
        val ranked = com.example.data.search.SearchQueryRefiner.rankResults(
            query = "Sao Paulo The Weeknd",
            category = com.example.data.constants.SearchCategory.SONGS,
            results = listOf(karaoke, official)
        )
        assertEquals("o1", ranked.first().id)
    }

    @Test
    fun explicitBadge_parsedAcrossSearchShelvesCollectionAndRadio() {
        val searchJson = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "contents": [
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "playlistItemData": { "videoId": "vid_explicit" },
                                    "badges": [{
                                      "musicInlineBadgeRenderer": {
                                        "icon": { "iconType": "MUSIC_EXPLICIT_BADGE" }
                                      }
                                    }],
                                    "flexColumns": [
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Explicit Song" }] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist E • 3:10" }] } } }
                                    ]
                                  }
                                },
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "playlistItemData": { "videoId": "vid_clean" },
                                    "flexColumns": [
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Clean Song" }] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist C • 2:55" }] } } }
                                    ]
                                  }
                                }
                              ]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val catItems = com.example.data.search.CategorySearchParser.parseCategoryResults(
            searchJson,
            com.example.data.constants.SearchCategory.SONGS
        )
        assertEquals(2, catItems.size)
        assertTrue(catItems.first { it.id == "vid_explicit" }.isExplicit)
        assertFalse(catItems.first { it.id == "vid_clean" }.isExplicit)

        val detail = com.example.data.innertube.InnerTubeJsonParser.parseCollectionDetail(
            browseId = "MPREb_test",
            fallbackType = com.example.data.model.BrowseItemType.ALBUM,
            rawJson = searchJson
        )
        assertTrue(detail?.tracks?.first { it.videoId == "vid_explicit" }?.isExplicit == true)
        assertFalse(detail?.tracks?.first { it.videoId == "vid_clean" }?.isExplicit == true)

        val radioJson = """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [{
                        "tabRenderer": {
                          "content": {
                            "musicQueueRenderer": {
                              "content": {
                                "playlistPanelRenderer": {
                                  "contents": [{
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "radio_explicit",
                                      "title": { "runs": [{ "text": "Radio Explicit" }] },
                                      "shortBylineText": { "runs": [{ "text": "Artist R" }] },
                                      "lengthText": { "runs": [{ "text": "3:20" }] },
                                      "badges": [{
                                        "musicInlineBadgeRenderer": {
                                          "icon": { "iconType": "MUSIC_EXPLICIT_BADGE" }
                                        }
                                      }]
                                    }
                                  }]
                                }
                              }
                            }
                          }
                        }
                      }]
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val radio = com.example.data.innertube.InnerTubeJsonParser.parseNextRadio(radioJson)
        assertTrue(radio.tracks.single().isExplicit)
    }

    @Test
    fun fonts_andLyricsFlowColor_resolveCorrectly() {
        val defaultTypo = com.example.ui.theme.getPulseTypography(useBoldFonts = true, material3Ui = false)
        val m3Typo = com.example.ui.theme.getPulseTypography(useBoldFonts = false, material3Ui = true)
        assertEquals(com.example.ui.theme.MontserratFamily, defaultTypo.headlineMedium.fontFamily)
        assertEquals(com.example.ui.theme.MontserratFamily, m3Typo.displayMedium.fontFamily)
        assertEquals(com.example.ui.theme.RobotoFlexFamily, m3Typo.bodyLarge.fontFamily)

        val songAccent = Color(0xFFE03A5A)
        val themeAccent = Color(0xFF3E5BFF)
        assertEquals(
            Color.White,
            com.example.ui.theme.resolveLyricsFlowColor("White", songAccent, themeAccent)
        )
        val songFlow = com.example.ui.theme.resolveLyricsFlowColor("Song Color", songAccent, themeAccent)
        val cobaltFlow = com.example.ui.theme.resolveLyricsFlowColor("Cobalt", songAccent, themeAccent)
        assertTrue(songFlow.red > songFlow.blue)
        assertTrue(cobaltFlow.blue > cobaltFlow.red)
        assertFalse("App Theme" in com.example.ui.theme.LyricsFlowColorOptions)
        assertTrue("Cobalt" in com.example.ui.theme.LyricsFlowColorOptions)
        assertTrue("Rose Gold" in com.example.ui.theme.LyricsFlowColorOptions)
    }

    @Test
    fun normalizationGainDb_andSoundEngine_handleQuietAndHotTracks() {
        // Quiet track (-5.5 dB relative to -14 LUFS) receives positive +5.5 dB boost at -14 LUFS target
        assertEquals(5.5f, com.example.audio.AudioFormatSelector.computeNormalizationGainDb(-5.5, -14), 0.01f)
        // Hot track (+4.0 dB relative to -14 LUFS) is tamed by -4.0 dB at -14 LUFS target
        assertEquals(-4.0f, com.example.audio.AudioFormatSelector.computeNormalizationGainDb(4.0, -14), 0.01f)
        // Clamped within +/-10 dB headroom, null returns 0 dB
        assertEquals(10.0f, com.example.audio.AudioFormatSelector.computeNormalizationGainDb(-18.0, -14), 0.01f)
        assertEquals(0.0f, com.example.audio.AudioFormatSelector.computeNormalizationGainDb(null, -14), 0.01f)

        com.example.player.SoundEngine.setTrackNormalizationDb(4.2f)
        assertEquals(4.2f, com.example.player.SoundEngine.trackNormalizationDb.value, 0.01f)
        com.example.player.SoundEngine.setTrackNormalizationDb(0f)
        assertEquals(0f, com.example.player.SoundEngine.trackNormalizationDb.value, 0.01f)
    }

    @Test
    fun matchesArtistName_creditsCollaborationsAndRejectsUnrelated() {
        assertTrue(com.example.data.recommend.matchesArtistName("SZA", "SZA"))
        assertTrue(com.example.data.recommend.matchesArtistName("Kendrick Lamar & SZA", "sza"))
        assertTrue(com.example.data.recommend.matchesArtistName("The Weeknd feat. Anitta", "Anitta"))
        assertFalse(com.example.data.recommend.matchesArtistName("Random Cover Band", "SZA"))
        assertFalse(com.example.data.recommend.matchesArtistName("Drake Type Beat", "Drake"))
    }

    @Test
    fun lyricsCardRenderer_rendersSongAndLyricsModesAcrossFontsAndAlignments() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val songBitmap = com.example.lyrics.card.LyricsCardRenderer.render(
            context = ctx,
            lyricLines = emptyList(),
            title = "E85",
            artist = "Don Toliver",
            art = art,
            accentColor = AndroidColor.DKGRAY,
            mode = com.example.lyrics.card.CardMode.SONG,
            font = com.example.lyrics.card.CardFont.CLASSY,
            align = com.example.lyrics.card.CardAlign.LEFT,
            bgStyle = com.example.lyrics.card.CardBgStyle.MONO
        )
        assertEquals(1080, songBitmap.width)
        assertEquals(1350, songBitmap.height)
        songBitmap.recycle()

        val lyricsBitmap = com.example.lyrics.card.LyricsCardRenderer.render(
            context = ctx,
            lyricLines = listOf("On the highway and I'm thinkin' that I love her"),
            title = "E85",
            artist = "Don Toliver",
            art = art,
            accentColor = AndroidColor.BLUE,
            mode = com.example.lyrics.card.CardMode.LYRICS,
            font = com.example.lyrics.card.CardFont.WIDE,
            align = com.example.lyrics.card.CardAlign.RIGHT,
            bgStyle = com.example.lyrics.card.CardBgStyle.WARM,
            uppercase = true,
            sticker = com.example.lyrics.card.CardSticker.NOTE
        )
        assertEquals(1080, lyricsBitmap.width)
        assertEquals(1350, lyricsBitmap.height)
        lyricsBitmap.recycle()
        art.recycle()
    }

    private fun Color.luminanceCompat(): Float =
        0.2126f * red + 0.7152f * green + 0.0722f * blue
}
