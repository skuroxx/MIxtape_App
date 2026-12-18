package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import org.json.JSONObject
import java.util.Locale

enum class StreamTransportKind {
    DIRECT_AUDIO,
    DASH_SYNTHETIC,
    DASH_MANIFEST,
    HLS_MANIFEST,
    /** Muxed audio+video file (tokenless itag 18); the player must disable the video track. */
    PROGRESSIVE_MUXED
}

data class ByteRangeSpec(
    val start: Long,
    val end: Long
) {
    fun toAttribute(): String = "$start-$end"
}

data class DashFormatMeta(
    val itag: Int,
    val initRange: ByteRangeSpec?,
    val indexRange: ByteRangeSpec?
)

data class ResolvedPlaybackSource(
    val playbackUri: String,
    val mediaStreamUrl: String,
    val candidate: StreamFormatCandidate,
    val headers: Map<String, String> = emptyMap(),
    val clientName: String,
    val moduleId: String,
    val transport: StreamTransportKind,
    val mimeTypeOverride: String? = null,
    val resolvedAtMs: Long = System.currentTimeMillis(),
    /** InnerTubeX profile that minted the URL (e.g. `IOS_PRODUCER__nopo`), for failure cooldowns. */
    val profileId: String? = null,
    val useRangeChunks: Boolean = false,
    val rangeChunkSizeBytes: Long = 0L
)

data class ModuleHealthStatus(
    val moduleId: String,
    val displayName: String,
    val priority: Int,
    val enabled: Boolean = true,
    val initialized: Boolean = false,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastLatencyMs: Long = 0L,
    val lastError: String? = null
)

/**
 * Contract for built-in native playback stream resolver modules.
 * All modules are compiled natively in Kotlin/Java (no external dynamic code loading).
 */
interface PlaybackResolverModule {
    val id: String
    val displayName: String
    val priority: Int

    suspend fun initialize() {}
    suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource?
    suspend fun shutdown() {}
}

/**
 * Processes native DASH manifests and synthesizes valid MPEG-DASH MPD XML descriptors from
 * YouTube adaptive audio formats (`initRange` + `indexRange`), enabling ExoPlayer's
 * DashMediaSource to stream byte-range audio segments without single-request throttling.
 */
object DashDescriptorProcessor {

    data class DashAudioTrackSpec(
        val id: String,
        val url: String,
        val mimeType: String,
        val codecs: String,
        val bitrate: Int,
        val sampleRate: Int,
        val initRange: ByteRangeSpec,
        val indexRange: ByteRangeSpec,
        val durationMs: Long
    )

    fun extractFormatRanges(rawPlayerJson: String): Pair<String?, Map<Int, DashFormatMeta>> {
        return runCatching {
            val root = JSONObject(rawPlayerJson)
            val streamingData = root.optJSONObject("streamingData")
                ?: return@runCatching Pair(null, emptyMap<Int, DashFormatMeta>())
            val dashUrl = streamingData.optString("dashManifestUrl").takeIf { it.isNotBlank() }
            val ranges = mutableMapOf<Int, DashFormatMeta>()
            val adaptive = streamingData.optJSONArray("adaptiveFormats")
            if (adaptive != null) {
                for (i in 0 until adaptive.length()) {
                    val obj = adaptive.optJSONObject(i) ?: continue
                    val itag = obj.optInt("itag", -1)
                    if (itag <= 0) continue
                    val initObj = obj.optJSONObject("initRange")
                    val idxObj = obj.optJSONObject("indexRange")
                    val init = if (initObj != null) {
                        val s = initObj.optString("start").toLongOrNull()
                        val e = initObj.optString("end").toLongOrNull()
                        if (s != null && e != null && e > s) ByteRangeSpec(s, e) else null
                    } else null
                    val idx = if (idxObj != null) {
                        val s = idxObj.optString("start").toLongOrNull()
                        val e = idxObj.optString("end").toLongOrNull()
                        if (s != null && e != null && e > s) ByteRangeSpec(s, e) else null
                    } else null
                    if (init != null && idx != null) {
                        ranges[itag] = DashFormatMeta(itag = itag, initRange = init, indexRange = idx)
                    }
                }
            }
            Pair(dashUrl, ranges)
        }.getOrDefault(Pair(null, emptyMap()))
    }

    /**
     * Generates a standards-compliant MPEG-DASH MPD XML descriptor for an adaptive audio stream.
     */
    fun buildSyntheticAudioMpd(spec: DashAudioTrackSpec): String {
        val durationSec = (spec.durationMs.coerceAtLeast(1_000L)) / 1000.0
        val isoDuration = String.format(Locale.US, "PT%.3fS", durationSec)
        val baseMime = spec.mimeType.substringBefore(';').trim().ifBlank { "audio/webm" }
        val escapedUrl = escapeXml(spec.url)
        val escapedCodecs = escapeXml(
            spec.codecs.ifBlank { if (baseMime.contains("mp4")) "mp4a.40.2" else "opus" }
        )
        val safeBitrate = spec.bitrate.coerceAtLeast(32_000)
        val safeSampleRate = spec.sampleRate.coerceAtLeast(22_050)

        return buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append('\n')
            append(
                """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="$isoDuration" minBufferTime="PT1.5S" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011">"""
            )
            append('\n')
            append("""  <Period id="0" duration="$isoDuration">""")
            append('\n')
            append("""    <AdaptationSet id="0" mimeType="$baseMime" contentType="audio" subsegmentAlignment="true">""")
            append('\n')
            append(
                """      <Representation id="${escapeXml(spec.id)}" codecs="$escapedCodecs" bandwidth="$safeBitrate" audioSamplingRate="$safeSampleRate">"""
            )
            append('\n')
            append("""        <AudioChannelConfiguration schemeIdUri="urn:mpeg:dash:23003:3:audio_channel_configuration:2011" value="2"/>""")
            append('\n')
            append("""        <BaseURL>$escapedUrl</BaseURL>""")
            append('\n')
            append("""        <SegmentBase indexRange="${spec.indexRange.toAttribute()}" indexRangeExact="true">""")
            append('\n')
            append("""          <Initialization range="${spec.initRange.toAttribute()}"/>""")
            append('\n')
            append("""        </SegmentBase>""")
            append('\n')
            append("""      </Representation>""")
            append('\n')
            append("""    </AdaptationSet>""")
            append('\n')
            append("""  </Period>""")
            append('\n')
            append("""</MPD>""")
        }
    }

    fun parseCodecsFromMime(mimeType: String): String {
        val match = Regex("""codecs="?([^";]+)"?""", RegexOption.IGNORE_CASE).find(mimeType)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    fun escapeXml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
