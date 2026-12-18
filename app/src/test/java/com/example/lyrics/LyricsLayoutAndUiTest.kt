package com.example.lyrics

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.lyrics.ui.LyricsDisplayFontFamily
import com.example.lyrics.ui.clampScaleToGap
import com.example.lyrics.ui.lyricTextStyle
import com.example.ui.screens.formatPlayerAudioSpec
import com.example.ui.screens.shouldAutoSinkLyricsControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsLayoutAndUiTest {

    @Test
    fun clampScaleToGap_preventsWideWordOverlapWhilePreservingShortWordPop() {
        val gapPx = 30f
        val maxSideExpandPx = gapPx * 0.42f // 12.6 px per side

        // Short word ("to", 60 px): 1.15x only expands 4.5 px per side (< 12.6 px) -> keeps full 1.15x
        val shortWordScale = clampScaleToGap(targetScale = 1.15f, widthPx = 60f, maxSideExpandPx = maxSideExpandPx)
        assertEquals(1.15f, shortWordScale, 0.001f)

        // Wide word ("everything", 450 px): full 1.15x would expand 33.75 px per side (> 30 px gap!)
        // Clamped scale guarantees left/right expansion never exceeds maxSideExpandPx
        val wideWordScale = clampScaleToGap(targetScale = 1.15f, widthPx = 450f, maxSideExpandPx = maxSideExpandPx)
        val actualSideExpansionPx = 450f * (wideWordScale - 1f) / 2f
        assertTrue("Wide word expansion ($actualSideExpansionPx) must fit inside half-gap", actualSideExpansionPx <= maxSideExpandPx + 0.01f)
        assertTrue("Wide word still gets gentle visual emphasis", wideWordScale > 1.04f)
    }

    @Test
    fun formatPlayerAudioSpec_formatsBitrateAndSampleRateCleanly() {
        assertEquals(
            "158 kbps \u00B7 48 kHz",
            formatPlayerAudioSpec(158, 48_000, "OPUS \u2022 158 kbps \u2022 48 kHz")
        )
        assertEquals(
            "320 kbps \u00B7 44.1 kHz",
            formatPlayerAudioSpec(320, 44_100, "MP3 \u2022 44.1 kHz \u2022 320 kbps")
        )
        assertEquals(
            "FLAC \u00B7 44.1 kHz",
            formatPlayerAudioSpec(0, 44_100, "FLAC \u2022 44.1 kHz \u2022 LOSSLESS")
        )
        assertEquals(
            "128 kbps \u00B7 44.1 kHz",
            formatPlayerAudioSpec(0, 0, "AAC \u2022 128 kbps \u2022 44.1 kHz")
        )
        assertEquals("", formatPlayerAudioSpec(0, 0, "On this device"))
    }

    @Test
    fun shouldAutoSinkLyricsControls_onlySinksWhenPlayingCleanlyOnLyricsPane() {
        assertTrue(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = true,
                hasError = false,
                isDraggingSeek = false,
                hasOverlayOpen = false,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = false,
                hasError = false,
                isDraggingSeek = false,
                hasOverlayOpen = false,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = false,
                isPlaying = true,
                hasError = false,
                isDraggingSeek = false,
                hasOverlayOpen = false,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = true,
                hasError = true,
                isDraggingSeek = false,
                hasOverlayOpen = false,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = true,
                hasError = false,
                isDraggingSeek = true,
                hasOverlayOpen = false,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = true,
                hasError = false,
                isDraggingSeek = false,
                hasOverlayOpen = true,
                queueExpanded = false
            )
        )
        assertFalse(
            shouldAutoSinkLyricsControls(
                isLyricsPane = true,
                isPlaying = true,
                hasError = false,
                isDraggingSeek = false,
                hasOverlayOpen = false,
                queueExpanded = true
            )
        )
    }

    @Test
    fun lyricTextStyle_usesDisplaySansBoldMetricsAndComplexScriptSafeFallback() {
        val latin = lyricTextStyle("Cold Shoulder \u0391\u03A9 \u041F\u0440\u0438\u0432\u0435\u0442", 32.sp, FontWeight.ExtraBold)
        assertEquals(LyricsDisplayFontFamily, latin.fontFamily)
        assertEquals(FontWeight.ExtraBold, latin.fontWeight)
        assertTrue("Display lyrics keep tight negative tracking", latin.letterSpacing.value < 0f)

        val devanagari = lyricTextStyle("\u0924\u0941\u092E \u0939\u0940 \u0939\u094B", 32.sp, FontWeight.ExtraBold)
        assertEquals(LyricsDisplayFontFamily, devanagari.fontFamily)
        assertEquals(FontWeight.Bold, devanagari.fontWeight)
        assertEquals(0f, devanagari.letterSpacing.value, 0.001f)
    }
}
