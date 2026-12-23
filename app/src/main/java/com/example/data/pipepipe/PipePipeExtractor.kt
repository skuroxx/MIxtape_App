package com.example.data.pipepipe

import com.example.security.SafeLog
import dev.maxrave.pipepipe.extractor.NewPipe
import dev.maxrave.pipepipe.extractor.ServiceList
import dev.maxrave.pipepipe.extractor.services.youtube.YoutubeApiDecoder
import dev.maxrave.pipepipe.extractor.stream.AudioStream
import dev.maxrave.pipepipe.extractor.stream.DeliveryMethod
import dev.maxrave.pipepipe.extractor.stream.StreamInfo
import java.net.URLEncoder

/** One audio stream PipePipe returned, already reduced to what Mixtape's stream pipeline needs. */
internal data class PipePipeAudio(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val bitrateBps: Int,
    val sampleRate: Int,
    val contentLengthBytes: Long,
    val approxDurationMs: Long,
    /** Headers PipePipe says this URL must be fetched with (usually none). */
    val headers: Map<String, String> = emptyMap()
)

/** Plain view of one PipePipe `AudioStream`, so the mapping rules below need no PipePipe types (and can be unit tested). */
internal data class RawPipePipeAudio(
    val itag: Int,
    val content: String?,
    val isUrl: Boolean,
    /** `deliveryMethod == PROGRESSIVE_HTTP`: a plain file URL. SABR, HLS and DASH entries are not. */
    val progressive: Boolean,
    val baseMime: String?,
    val codec: String?,
    val averageBitrate: Int,
    val bitrate: Int,
    val sampleRate: Int,
    val contentLength: Long,
    val approxDurationMs: Long,
    val headers: Map<String, String>?
)

/**
 * Keeps only what ExoPlayer can fetch with one plain GET. PipePipe also lists SABR entries (their `content` is the SABR
 * server URL, `isUrl = false`: it needs a stateful POST session) and HLS/DASH entries; handing those to the prober would
 * waste the few probes the resolver allows and could serve a URL that cannot play.
 */
internal fun mapPipePipeAudio(raw: RawPipePipeAudio): PipePipeAudio? {
    if (!raw.isUrl || !raw.progressive) return null
    val url = raw.content?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return null
    return PipePipeAudio(
        itag = raw.itag,
        url = url,
        mimeType = buildMime(raw.baseMime, raw.codec),
        // PipePipe's averageBitrate is in kbps (128, 160); bitrate is in bps.
        bitrateBps = raw.averageBitrate.takeIf { it > 0 }?.let { if (it < 4_000) it * 1000 else it } ?: raw.bitrate,
        sampleRate = raw.sampleRate.takeIf { it > 0 } ?: 48_000,
        contentLengthBytes = raw.contentLength.takeIf { it > 0 } ?: 0L,
        approxDurationMs = raw.approxDurationMs.takeIf { it > 0 } ?: 0L,
        headers = raw.headers.orEmpty().filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() }
    )
}

/**
 * PipePipe's media format only says `audio/webm` or `audio/mp4`. [com.example.audio.AudioFormatSelector] ranks by codec
 * (`opus` / `mp4a`), so without it every stream ties on the generic bonus and only bitrate decides.
 */
internal fun buildMime(baseMime: String?, codec: String?): String {
    val base = baseMime?.takeIf { it.isNotBlank() } ?: "audio/mp4"
    val c = codec?.trim()?.trim('"')?.takeIf { it.isNotEmpty() } ?: return base
    return if (base.contains("codecs", ignoreCase = true)) base else "$base; codecs=\"$c\""
}

/** Where [PipePipeResolverModule] gets streams from. The real one is [PipePipeExtractor]; tests inject a fake. */
internal interface PipePipeStreamSource {
    fun warmUp()

    /** Blocking. [scope], when given, receives the extraction's HTTP calls so the caller can abort them. */
    fun audioStreams(videoId: String, scope: PipePipeCallScope? = null): List<PipePipeAudio>
}

/**
 * Thin wrapper over PipePipeExtractor (maxrave-dev fork, same artifact SimpMusic uses).
 *
 * Extraction call is SimpMusic's: `StreamInfo.getInfo(ServiceList.YouTube, "https://music.youtube.com/watch?v=<id>")`,
 * then every audio stream's `itagItem.id` and `content`. SimpMusic runs three tiers (local JS decoder, PipePipe's
 * remote decoder, Brave/NewPipe). Only the REMOTE tier is ported here: the local tier needs SimpMusic's QuickJS
 * "Faraday" cipher engine, which Mixtape does not have. With no local decoder registered PipePipe solves the
 * signature/n challenges through its own server, which is exactly SimpMusic's second tier.
 *
 * Signed-out only, on purpose: the account cookie stays with InnerTubeX and is never handed to this third-party
 * extractor (`ServiceList.YouTube.tokens` is left unset).
 *
 * Blocking: call from [kotlinx.coroutines.Dispatchers.IO].
 */
internal object PipePipeExtractor : PipePipeStreamSource {
    private const val TAG = "PipePipe"
    private val lock = Any()
    @Volatile private var initialized = false
    @Volatile private var downloader: PipePipeDownloader? = null

    private fun ensureInit(): PipePipeDownloader {
        downloader?.takeIf { initialized }?.let { return it }
        synchronized(lock) {
            downloader?.takeIf { initialized }?.let { return it }
            val d = PipePipeDownloader()
            NewPipe.init(d)
            // No local decoder => PipePipe uses its remote decoder (SimpMusic's tier 2).
            YoutubeApiDecoder.setLocalDecoder(null)
            downloader = d
            initialized = true
            return d
        }
    }

    override fun warmUp() {
        ensureInit()
    }

    override fun audioStreams(videoId: String, scope: PipePipeCallScope?): List<PipePipeAudio> {
        val d = ensureInit()
        val url = "https://music.youtube.com/watch?v=" + URLEncoder.encode(videoId, "UTF-8")
        val info = d.withScope(scope) { StreamInfo.getInfo(ServiceList.YouTube, url) }
        return info.audioStreams.orEmpty()
            .mapNotNull { it.toRaw()?.let(::mapPipePipeAudio) }
            .also { SafeLog.d(TAG, "extracted ${it.size} playable audio streams for $videoId (itags=${it.map { a -> a.itag }})") }
    }

    private fun AudioStream.toRaw(): RawPipePipeAudio? {
        val item = itagItem ?: return null
        return RawPipePipeAudio(
            itag = item.id,
            content = content,
            isUrl = isUrl,
            progressive = deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
            baseMime = format?.mimeType,
            codec = codec,
            averageBitrate = item.averageBitrate,
            bitrate = item.bitrate,
            sampleRate = item.sampleRate,
            contentLength = item.contentLength,
            approxDurationMs = item.approxDurationMs,
            headers = requestHeaders
        )
    }
}
