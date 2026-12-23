package com.example.player

import java.util.Locale

/** Value shown when a fact is not known (also what the reference design shows). */
internal const val PIPELINE_UNKNOWN = "\u2014"

internal data class PipelineRow(val label: String, val value: String)

internal data class PipelineSection(val kind: Kind, val title: String, val rows: List<PipelineRow>) {
    enum class Kind { TRACK, DECODER, RESAMPLER, DSP, OUTPUT }
}

/**
 * Everything the Audio Pipeline sheet shows, as plain values. 0, null or blank mean "not known": the sheet then shows
 * a dash instead of a guess. No Android types here so the rules can be unit tested on the JVM.
 */
internal data class AudioPipelineInput(
    val isLocal: Boolean = false,
    /** PlaybackState.activeFormatBadge, e.g. "Opus \u2022 141 kbps \u2022 48 kHz". */
    val badge: String = "",
    val bitrateKbps: Int = 0,
    val streamRateHz: Int = 0,
    val channels: Int = 0,
    /** Encoding the decoder hands to the DSP (Media3 / AudioFormat constant), 0 when unknown. */
    val decodedEncoding: Int = 0,
    val dspRateHz: Int = 0,
    /** Null until the engine has published once; true = samples are copied untouched. */
    val bypass: Boolean? = null,
    val bypassReason: String? = null,
    val filterCount: Int = 0,
    val autoEqName: String? = null,
    val customBands: Int = 0,
    /** ReplayGain / loudness normalization plus preamp, in dB. Null when no gain has been calculated yet. */
    val gainDb: Float? = null,
    /** Limiter gain reduction right now, in dB. Null while the engine is idle. */
    val limiterReductionDb: Float? = null,
    /** True only while PCM is really streaming straight to a USB DAC. */
    val usbDirect: Boolean = false,
    /** True only when a bit-perfect mixer was really set (BitPerfectStatus.isEngaged). */
    val bitPerfectEngaged: Boolean = false,
    /** Sample rate leaving the player: the USB stream rate or the AudioTrack rate. 0 when unknown. */
    val outputRateHz: Int = 0,
    val trackEncoding: Int = 0,
    val trackRateHz: Int = 0,
    val routeLabel: String = "",
    val deviceName: String? = null,
    /** "Dolby Atmos \u2022 passthrough" while an Atmos stream plays (see AtmosPlaybackEngine.pipelineLabel), else null. */
    val atmosLabel: String? = null
)

private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV")
private val KNOWN_CODECS = mapOf(
    "OPUS" to "Opus", "AAC" to "AAC", "MP3" to "MP3", "FLAC" to "FLAC",
    "ALAC" to "ALAC", "WAV" to "WAV", "VORBIS" to "Vorbis", "OGG" to "Vorbis",
    "ATMOS" to "Dolby Atmos (E-AC-3 JOC)", "E-AC-3" to "E-AC-3"
)

/** Same numeric values as android.media.AudioFormat / androidx.media3 C.ENCODING_PCM_*. */
internal fun pipelineEncodingLabel(encoding: Int): String? = when (encoding) {
    2 -> "PCM16"
    3 -> "PCM8"
    4 -> "Float32"
    21 -> "PCM24"
    22 -> "PCM32"
    // Dolby bitstreams sent straight to the output (same values as AudioFormat.ENCODING_E_AC3 / _E_AC3_JOC).
    6 -> "E-AC-3 (passthrough)"
    18 -> "E-AC-3 JOC (passthrough)"
    else -> null
}

private fun integerPcmDepth(encoding: Int): Int? = when (encoding) {
    2 -> 16
    21 -> 24
    22 -> 32
    else -> null
}

internal fun pipelineKhz(hz: Int): String? = when {
    hz <= 0 -> null
    hz % 1000 == 0 -> "${hz / 1000} kHz"
    else -> String.format(Locale.US, "%.1f kHz", hz / 1000.0)
}

/** The codec named in the format badge ("Opus \u2022 141 kbps"), or null when it is not one we recognise. */
internal fun pipelineCodec(badge: String): String? =
    badge.split('\u2022', '\u00B7', ' ', ',')
        .map { it.trim().uppercase(Locale.US) }
        .firstNotNullOfOrNull { KNOWN_CODECS[it] }

private fun channelsLabel(channels: Int): String = when {
    channels <= 0 -> PIPELINE_UNKNOWN
    channels == 1 -> "Mono"
    channels == 2 -> "Stereo"
    else -> "$channels channels"
}

private fun eqLabel(i: AudioPipelineInput): String = when {
    i.bypass == null -> PIPELINE_UNKNOWN
    i.bypass -> "Bypassed" + (i.bypassReason?.let { " ($it)" } ?: "")
    i.autoEqName != null -> i.autoEqName
    i.customBands > 0 -> "Custom (${i.customBands} bands)"
    i.filterCount > 0 -> "${i.filterCount} filters"
    else -> "Flat"
}

private fun bitExact(i: AudioPipelineInput, inRate: Int): String = when {
    i.bypass == null -> PIPELINE_UNKNOWN
    i.bypass == false -> "No \u2014 DSP is processing"
    inRate > 0 && i.outputRateHz > 0 && inRate != i.outputRateHz -> "No \u2014 converted downstream"
    i.usbDirect -> "Yes \u2014 direct USB, DSP bypassed"
    i.bitPerfectEngaged -> "Yes \u2014 bit-perfect USB mixer"
    else -> "No \u2014 mixed by Android"
}

/** The five sections of the Audio Pipeline sheet, in signal order: track, decoder, resampler, DSP, output device. */
internal fun buildAudioPipeline(i: AudioPipelineInput): List<PipelineSection> {
    val codec = pipelineCodec(i.badge)
    val lossless = codec != null && codec.uppercase(Locale.US) in LOSSLESS_CODECS
    val depth = if (lossless) integerPcmDepth(i.decodedEncoding) else null
    val inRate = if (i.streamRateHz > 0) i.streamRateHz else i.dspRateHz
    val pcmRateKbps = if (depth != null && inRate > 0 && i.channels > 0) {
        (inRate.toLong() * i.channels * depth / 1000L).toString() + " kbps"
    } else PIPELINE_UNKNOWN

    val track = PipelineSection(
        PipelineSection.Kind.TRACK, "TRACK INFO", listOf(
            PipelineRow("Source", if (i.isLocal) "Local file" else "YouTube"),
            PipelineRow("Format", codec ?: PIPELINE_UNKNOWN),
            PipelineRow("Bit Depth", depth?.let { "$it-bit" } ?: PIPELINE_UNKNOWN),
            PipelineRow("Sample Rate", pipelineKhz(inRate) ?: PIPELINE_UNKNOWN),
            PipelineRow("Bitrate", if (i.bitrateKbps > 0) "${i.bitrateKbps} kbps" else PIPELINE_UNKNOWN),
            PipelineRow("PCM Data Rate", pcmRateKbps),
            PipelineRow("Channels", channelsLabel(i.channels))
        )
    )

    // The decoder's name is not recorded by the player yet, so it is shown as unknown rather than guessed.
    val decoder = PipelineSection(
        PipelineSection.Kind.DECODER, "DECODER",
        listOf(PipelineRow("Decoder Name", PIPELINE_UNKNOWN)) +
            (i.atmosLabel?.let { listOf(PipelineRow("Dolby Atmos", it)) } ?: emptyList())
    )

    val ratesKnown = inRate > 0 && i.outputRateHz > 0
    val sameRate = ratesKnown && inRate == i.outputRateHz
    val resampler = PipelineSection(
        PipelineSection.Kind.RESAMPLER, "RESAMPLER", listOf(
            PipelineRow(
                "I/O Rate",
                if (ratesKnown) "${pipelineKhz(inRate)} \u2192 ${pipelineKhz(i.outputRateHz)}" else PIPELINE_UNKNOWN
            ),
            PipelineRow("Type", if (!ratesKnown) PIPELINE_UNKNOWN else if (sameRate) "None" else "System (Android mixer)"),
            PipelineRow("Cutoff", PIPELINE_UNKNOWN),
            PipelineRow("Quality", if (sameRate) "Passthrough" else PIPELINE_UNKNOWN)
        )
    )

    val dsp = PipelineSection(
        PipelineSection.Kind.DSP, "DSP", listOf(
            PipelineRow("PCM Format", pipelineEncodingLabel(i.decodedEncoding) ?: PIPELINE_UNKNOWN),
            PipelineRow("Sample Rate", pipelineKhz(i.dspRateHz) ?: PIPELINE_UNKNOWN),
            PipelineRow("Gain", i.gainDb?.let { String.format(Locale.US, "%+.1f dB", it) } ?: PIPELINE_UNKNOWN),
            PipelineRow("Limiter", i.limiterReductionDb?.let { String.format(Locale.US, "%.1f dB reduction", it) } ?: PIPELINE_UNKNOWN),
            PipelineRow("EQ Preset", eqLabel(i)),
            PipelineRow("Output API", if (i.usbDirect) "Direct USB" else "AudioTrack"),
            PipelineRow("Bit-exact", bitExact(i, inRate))
        )
    )

    val route = i.routeLabel.ifBlank { PIPELINE_UNKNOWN }
    val audioTrack = if (i.usbDirect) "Not used (direct USB)" else {
        val enc = pipelineEncodingLabel(i.trackEncoding)
        val khz = pipelineKhz(i.trackRateHz)
        if (enc != null && khz != null) "$enc / $khz" else PIPELINE_UNKNOWN
    }
    val output = PipelineSection(
        PipelineSection.Kind.OUTPUT, "OUTPUT DEVICE", listOf(
            PipelineRow("Device Name", i.deviceName?.takeIf { it.isNotBlank() } ?: route),
            PipelineRow("Route", route),
            PipelineRow("Transport", if (i.usbDirect) "Direct USB" else "AudioTrack"),
            PipelineRow("Direct", if (i.usbDirect) "Active" else "Not active (mixed path)"),
            PipelineRow("AudioTrack", audioTrack)
        )
    )

    return listOf(track, decoder, resampler, dsp, output)
}
