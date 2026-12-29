package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AudioPipelineModelTest {
    private val dash = PIPELINE_UNKNOWN

    private fun List<PipelineSection>.value(kind: PipelineSection.Kind, label: String): String =
        first { it.kind == kind }.rows.first { it.label == label }.value

    /** The situation in the reference screenshots: YouTube Opus 141 kbps / 48 kHz on the phone speaker, DSP flat. */
    private val opusOnSpeaker = AudioPipelineInput(
        badge = "Opus \u2022 141 kbps \u2022 48 kHz", bitrateKbps = 141, streamRateHz = 48000, channels = 2,
        decodedEncoding = 4, dspRateHz = 48000, bypass = true, filterCount = 0,
        outputRateHz = 48000, trackEncoding = 2, trackRateHz = 48000, routeLabel = "Phone", deviceName = "SM-G996B"
    )

    @Test fun sectionsComeInSignalOrder() {
        val s = buildAudioPipeline(opusOnSpeaker)
        assertEquals(
            listOf("TRACK INFO", "DECODER", "RESAMPLER", "DSP", "OUTPUT DEVICE"),
            s.map { it.title }
        )
        assertEquals(PipelineSection.Kind.values().toList(), s.map { it.kind })
    }

    @Test fun headroomAndSpeakerNoteAreReported() {
        val d = PipelineSection.Kind.DSP
        val s = buildAudioPipeline(opusOnSpeaker.copy(bypass = false, headroomTrimDb = -5f, routeLabel = "Phone speaker"))
        assertEquals("-5.0 dB", s.value(d, "Auto headroom"))
        assertEquals(true, s.first { it.kind == PipelineSection.Kind.OUTPUT }.rows.any { it.label == "Note" })
        assertEquals("Not needed", buildAudioPipeline(opusOnSpeaker.copy(bypass = false, headroomTrimDb = 0f)).value(d, "Auto headroom"))
    }

    @Test fun opusStreamMatchesTheReferenceScreens() {
        val s = buildAudioPipeline(opusOnSpeaker)
        val t = PipelineSection.Kind.TRACK
        assertEquals("YouTube", s.value(t, "Source"))
        assertEquals("Opus", s.value(t, "Format"))
        assertEquals(dash, s.value(t, "Bit Depth"))        // lossy: no source bit depth
        assertEquals("48 kHz", s.value(t, "Sample Rate"))
        assertEquals("141 kbps", s.value(t, "Bitrate"))
        assertEquals(dash, s.value(t, "PCM Data Rate"))
        assertEquals("Stereo", s.value(t, "Channels"))
        assertEquals(dash, s.value(PipelineSection.Kind.DECODER, "Decoder Name"))
        val r = PipelineSection.Kind.RESAMPLER
        assertEquals("48 kHz \u2192 48 kHz", s.value(r, "I/O Rate"))
        assertEquals("None", s.value(r, "Type"))
        assertEquals("Passthrough", s.value(r, "Quality"))
        val d = PipelineSection.Kind.DSP
        assertEquals("Float32", s.value(d, "Decoder Output"))
        assertEquals("Bypassed", s.value(d, "EQ Preset"))
        assertEquals("AudioTrack", s.value(d, "Output API"))
        assertEquals("No \u2014 mixed by Android", s.value(d, "Bit-exact"))
        val o = PipelineSection.Kind.OUTPUT
        assertEquals("SM-G996B", s.value(o, "Device Name"))
        assertEquals("Phone", s.value(o, "Route"))
        assertEquals("Not active (mixed path)", s.value(o, "Direct"))
        assertEquals("PCM16 / 48 kHz", s.value(o, "AudioTrack"))
    }

    @Test fun losslessLocalFileShowsDepthAndPcmRate() {
        val s = buildAudioPipeline(
            AudioPipelineInput(
                isLocal = true, badge = "FLAC \u2022 44.1 kHz", streamRateHz = 44100, channels = 2,
                decodedEncoding = 2, dspRateHz = 44100, bypass = true, outputRateHz = 44100
            )
        )
        val t = PipelineSection.Kind.TRACK
        assertEquals("Local file", s.value(t, "Source"))
        assertEquals("FLAC", s.value(t, "Format"))
        assertEquals("16-bit", s.value(t, "Bit Depth"))
        assertEquals("44.1 kHz", s.value(t, "Sample Rate"))
        assertEquals("1411 kbps", s.value(t, "PCM Data Rate")) // 44100 * 2 * 16 / 1000
    }

    @Test fun floatDecodeOfLosslessDoesNotInventABitDepth() {
        val s = buildAudioPipeline(AudioPipelineInput(badge = "FLAC", streamRateHz = 96000, channels = 2, decodedEncoding = 4))
        assertEquals(dash, s.value(PipelineSection.Kind.TRACK, "Bit Depth"))
        assertEquals(dash, s.value(PipelineSection.Kind.TRACK, "PCM Data Rate"))
    }

    @Test fun differentOutputRateIsReportedAsConverted() {
        val s = buildAudioPipeline(opusOnSpeaker.copy(streamRateHz = 44100, dspRateHz = 44100))
        val r = PipelineSection.Kind.RESAMPLER
        assertEquals("44.1 kHz \u2192 48 kHz", s.value(r, "I/O Rate"))
        assertEquals("System (Android mixer)", s.value(r, "Type"))
        assertEquals(dash, s.value(r, "Quality"))
        assertEquals("No \u2014 converted downstream", s.value(PipelineSection.Kind.DSP, "Bit-exact"))
    }

    @Test fun dspProcessingIsNeverBitExact() {
        val s = buildAudioPipeline(opusOnSpeaker.copy(bypass = false, usbDirect = true, autoEqName = "Sennheiser HD 600"))
        assertEquals("No \u2014 DSP is processing", s.value(PipelineSection.Kind.DSP, "Bit-exact"))
        assertEquals("Sennheiser HD 600", s.value(PipelineSection.Kind.DSP, "EQ Preset"))
    }

    @Test fun usbDirectIsOnlyClaimedWhenStreaming() {
        val on = buildAudioPipeline(opusOnSpeaker.copy(usbDirect = true, routeLabel = "USB DAC", deviceName = "FiiO KA3"))
        assertEquals("Yes \u2014 direct USB, DSP bypassed", on.value(PipelineSection.Kind.DSP, "Bit-exact"))
        assertEquals("Direct USB", on.value(PipelineSection.Kind.OUTPUT, "Transport"))
        assertEquals("Active", on.value(PipelineSection.Kind.OUTPUT, "Direct"))
        assertEquals("Not used (direct USB)", on.value(PipelineSection.Kind.OUTPUT, "AudioTrack"))
        val off = buildAudioPipeline(opusOnSpeaker)
        assertFalse(off.value(PipelineSection.Kind.DSP, "Bit-exact").startsWith("Yes"))
    }

    @Test fun bitPerfectMixerCountsOnlyWhenEngaged() {
        val s = buildAudioPipeline(opusOnSpeaker.copy(bitPerfectEngaged = true))
        assertEquals("Yes \u2014 bit-perfect USB mixer", s.value(PipelineSection.Kind.DSP, "Bit-exact"))
    }

    @Test fun eqLabels() {
        fun eq(i: AudioPipelineInput) = buildAudioPipeline(i).value(PipelineSection.Kind.DSP, "EQ Preset")
        assertEquals("Flat", eq(AudioPipelineInput(bypass = false)))
        assertEquals("Custom (3 bands)", eq(AudioPipelineInput(bypass = false, customBands = 3, filterCount = 3)))
        assertEquals("7 filters", eq(AudioPipelineInput(bypass = false, filterCount = 7)))
        assertEquals("Bypassed (Pure Direct)", eq(AudioPipelineInput(bypass = true, bypassReason = "Pure Direct")))
        assertEquals(dash, eq(AudioPipelineInput()))
    }

    @Test fun gainAndLimiterAreFormattedWithSign() {
        val s = buildAudioPipeline(AudioPipelineInput(gainDb = -3.5f, limiterReductionDb = 1.5f))
        assertEquals("-3.5 dB", s.value(PipelineSection.Kind.DSP, "Gain"))
        assertEquals("1.5 dB reduction", s.value(PipelineSection.Kind.DSP, "Limiter"))
        val plus = buildAudioPipeline(AudioPipelineInput(gainDb = 2f))
        assertEquals("+2.0 dB", plus.value(PipelineSection.Kind.DSP, "Gain"))
    }

    @Test fun nothingKnownShowsDashesNotGuesses() {
        val s = buildAudioPipeline(AudioPipelineInput())
        assertEquals(dash, s.value(PipelineSection.Kind.TRACK, "Format"))
        assertEquals(dash, s.value(PipelineSection.Kind.TRACK, "Bitrate"))
        assertEquals(dash, s.value(PipelineSection.Kind.TRACK, "Channels"))
        assertEquals(dash, s.value(PipelineSection.Kind.RESAMPLER, "I/O Rate"))
        assertEquals(dash, s.value(PipelineSection.Kind.RESAMPLER, "Type"))
        assertEquals(dash, s.value(PipelineSection.Kind.DSP, "Gain"))
        assertEquals(dash, s.value(PipelineSection.Kind.DSP, "Bit-exact"))
        assertEquals(dash, s.value(PipelineSection.Kind.OUTPUT, "AudioTrack"))
        assertEquals(dash, s.value(PipelineSection.Kind.OUTPUT, "Device Name"))
    }

    @Test fun codecAndKhzParsing() {
        assertEquals("Opus", pipelineCodec("Opus \u2022 141 kbps"))
        assertEquals("AAC", pipelineCodec("AAC \u00B7 128 kbps"))
        assertNull(pipelineCodec("141 kbps"))
        assertNull(pipelineCodec(""))
        assertEquals("48 kHz", pipelineKhz(48000))
        assertEquals("44.1 kHz", pipelineKhz(44100))
        assertNull(pipelineKhz(0))
    }
}
