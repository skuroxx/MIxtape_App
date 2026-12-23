package com.example.player.atmos

/** How a Dolby Atmos (E-AC-3 JOC) stream can reach the listener on this device and output route right now. */
enum class AtmosRoute {
    /** The output (HDMI receiver, soundbar, supporting Bluetooth device) takes the E-AC-3 bitstream and renders the objects itself. */
    PASSTHROUGH,
    /** A decoder that understands the Atmos objects renders them to multichannel PCM; Android spatialises or downmixes it. */
    DECODED_ATMOS,
    /** Only a plain E-AC-3 decoder exists: it plays the 5.1 core of the stream, without the height / object layer. */
    DECODED_CORE,
    UNSUPPORTED
}

/** What the platform reported. Gathered by [AtmosDeviceProbe]; kept free of Android types so the decision is unit-testable. */
data class AtmosDeviceFacts(
    /** A MediaCodec decoder for audio/eac3-joc exists. */
    val jocDecoder: Boolean = false,
    /** A MediaCodec decoder for audio/eac3 exists. */
    val eac3Decoder: Boolean = false,
    /** The current output route accepts E-AC-3 JOC bitstreams directly (AudioTrack.isDirectPlaybackSupported). */
    val passthroughJoc: Boolean = false,
    /** The current output route accepts E-AC-3 bitstreams directly. The JOC objects ride inside that bitstream. */
    val passthroughEac3: Boolean = false,
    /** Android 13+ system Spatializer can process multichannel PCM for the current output. */
    val spatializerActive: Boolean = false
)

data class AtmosCompatibility(
    val route: AtmosRoute,
    /** Short label for a status row, e.g. "Passthrough". */
    val headline: String,
    /** One honest sentence for the settings screen. */
    val detail: String
) {
    /** False only when nothing on this device can play the stream: the addon is then never asked. */
    val canPlay: Boolean get() = route != AtmosRoute.UNSUPPORTED
}

/**
 * Pure decision, best route first:
 *  1. passthrough to an output that decodes Atmos itself (nothing is lost, the app does not touch the audio),
 *  2. a JOC-aware decoder (full object audio, rendered by Android's spatializer when it is active),
 *  3. a plain E-AC-3 decoder (plays, but only the 5.1 core),
 *  4. nothing.
 */
fun decideAtmosRoute(f: AtmosDeviceFacts): AtmosCompatibility = when {
    f.passthroughJoc || f.passthroughEac3 -> AtmosCompatibility(
        AtmosRoute.PASSTHROUGH, "Passthrough",
        "The connected output decodes Dolby Atmos itself. Equalizer and loudness processing are bypassed for these tracks."
    )
    f.jocDecoder -> AtmosCompatibility(
        AtmosRoute.DECODED_ATMOS,
        if (f.spatializerActive) "Decoded and spatialised" else "Decoded",
        if (f.spatializerActive) "This phone decodes Dolby Atmos and Android renders it spatially for the connected output."
        else "This phone decodes Dolby Atmos, but the connected output does not render it spatially, so it is mixed down to stereo."
    )
    f.eac3Decoder -> AtmosCompatibility(
        AtmosRoute.DECODED_CORE, "5.1 core only",
        "This phone can decode Dolby Digital Plus but not the Atmos object layer, so tracks play as 5.1 mixed down to your output."
    )
    else -> AtmosCompatibility(
        AtmosRoute.UNSUPPORTED, "Not supported",
        "No Dolby decoder was found on this device and the current output does not accept Dolby bitstreams. Tracks play normally."
    )
}
