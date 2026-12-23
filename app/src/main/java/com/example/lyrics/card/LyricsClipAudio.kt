@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.lyrics.card

import android.content.Context
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.example.download.TrackDownloads
import com.example.player.AudioCache
import com.example.security.SafeLog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Cuts the exact stretch of a song that a karaoke clip covers, so the video (or the audio card) carries the real music for
 * the selected lyrics, with the same length and the same timestamps.
 *
 * The audio comes from, in order: the downloaded file, or the bytes ExoPlayer already cached for the track (read through the
 * same cache factory the player uses, so no second download when the song has been played). Whatever the source codec is
 * (AAC, Opus, ...), the range is decoded to PCM, trimmed at sample precision, faded in and out and encoded to AAC-LC, which
 * both MP4 and M4A (and Instagram) accept.
 */
object LyricsClipAudio {
    private const val TAG = "LyricsClipAudio"
    private const val FADE_IN_MS = 120L
    private const val FADE_OUT_MS = 650L
    private const val TIMEOUT_US = 10_000L

    class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    /** AAC samples of the clip with their timestamps starting at 0, plus the format to give a muxer. */
    class EncodedAudio(val format: MediaFormat, val samples: List<Sample>) {
        val durationUs: Long get() = samples.lastOrNull()?.ptsUs ?: 0L
    }

    private class Pcm(val data: ShortArray, val sampleRate: Int, val channels: Int)

    /** Returns null when the song's audio cannot be read (not downloaded, not cached and no network, unsupported). */
    suspend fun cut(context: Context, videoId: String, startMs: Long, endMs: Long): EncodedAudio? {
        if (endMs <= startMs) return null
        val extractor = openExtractor(context, videoId) ?: return null
        return try {
            val pcm = decodeRange(extractor, startMs * 1000L, endMs * 1000L) ?: return null
            applyFades(pcm)
            encodeAac(pcm)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            SafeLog.w(TAG, "clip audio failed: ${e.javaClass.simpleName}")
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    /** Writes [audio] as an .m4a file. */
    fun writeM4a(audio: EncodedAudio, out: File): Boolean = runCatching {
        out.parentFile?.mkdirs()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = muxer.addTrack(audio.format)
            muxer.start()
            val info = MediaCodec.BufferInfo()
            audio.samples.forEach { s ->
                info.set(0, s.data.size, s.ptsUs, s.flags)
                muxer.writeSampleData(track, ByteBuffer.wrap(s.data), info)
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
        out.length() > 0
    }.getOrDefault(false)

    // -------------------------------------------------------------------------------------------- source

    private fun openExtractor(context: Context, videoId: String): MediaExtractor? {
        val app = context.applicationContext
        runCatching {
            TrackDownloads.ensureLoaded(app)
            TrackDownloads.fileFor(videoId)
        }.getOrNull()?.let { file ->
            runCatching {
                return MediaExtractor().apply { setDataSource(file.absolutePath) }
            }
        }
        val entry = runCatching { AudioCache.getPersistedStream(app, videoId) }.getOrNull() ?: return null
        val url = entry.mediaStreamUrl.takeIf { it.startsWith("http") } ?: return null
        return runCatching {
            MediaExtractor().apply {
                setDataSource(CacheBackedMediaDataSource(AudioCache.lazyCachedFactory(app), Uri.parse(url), entry.contentLengthBytes))
            }
        }.getOrNull()
    }

    // -------------------------------------------------------------------------------------------- decode

    private suspend fun decodeRange(extractor: MediaExtractor, startUs: Long, endUs: Long): Pcm? {
        var trackIndex = -1
        var trackFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                trackIndex = i
                trackFormat = f
                break
            }
        }
        val format = trackFormat ?: return null
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        extractor.selectTrack(trackIndex)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val decoder = MediaCodec.createDecoderByType(mime)
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val raw = ByteArrayOutputStream()
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val ii = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        val buf = decoder.getInputBuffer(ii)!!
                        val n = extractor.readSampleData(buf, 0)
                        val t = extractor.sampleTime
                        if (n < 0 || t > endUs + 250_000L) {
                            decoder.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(ii, 0, n, t, 0)
                            extractor.advance()
                        }
                    }
                }
                val oi = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    }
                    oi >= 0 -> {
                        if (info.size > 0) {
                            val out = decoder.getOutputBuffer(oi)!!
                            appendTrimmed(raw, out, info, startUs, endUs, sampleRate, channels, floatPcm)
                        }
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val past = info.presentationTimeUs > endUs
                        decoder.releaseOutputBuffer(oi, false)
                        if (eos || past) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }

        val bytes = raw.toByteArray()
        if (bytes.isEmpty() || channels < 1) return null
        val shorts = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asShortBuffer().get(shorts)
        // keep at most two channels
        if (channels <= 2) return Pcm(shorts, sampleRate, channels)
        val frames = shorts.size / channels
        val stereo = ShortArray(frames * 2)
        for (f in 0 until frames) {
            stereo[f * 2] = shorts[f * channels]
            stereo[f * 2 + 1] = shorts[f * channels + 1]
        }
        return Pcm(stereo, sampleRate, 2)
    }

    /** Appends the part of one decoded buffer that lies inside [startUs, endUs] as 16-bit PCM. */
    private fun appendTrimmed(
        sink: ByteArrayOutputStream, out: ByteBuffer, info: MediaCodec.BufferInfo,
        startUs: Long, endUs: Long, sampleRate: Int, channels: Int, floatPcm: Boolean
    ) {
        val sampleBytes = if (floatPcm) 4 else 2
        val frameBytes = channels * sampleBytes
        val frames = info.size / frameBytes
        if (frames <= 0) return
        val bufStart = info.presentationTimeUs
        val skip = if (bufStart < startUs) ((startUs - bufStart) * sampleRate / 1_000_000L).toInt() else 0
        val until = min(frames.toLong(), (endUs - bufStart) * sampleRate / 1_000_000L).toInt()
        if (until <= skip) return
        val keep = until - skip
        out.order(ByteOrder.nativeOrder())
        out.position(info.offset + skip * frameBytes)
        if (!floatPcm) {
            val bytes = ByteArray(keep * frameBytes)
            out.get(bytes)
            sink.write(bytes)
        } else {
            val floats = FloatArray(keep * channels)
            out.asFloatBuffer().get(floats)
            val bytes = ByteArray(floats.size * 2)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
            floats.forEach { bb.putShort((it.coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
            sink.write(bytes)
        }
    }

    private fun applyFades(pcm: Pcm) {
        val frames = pcm.data.size / pcm.channels
        val fadeIn = min(frames, (pcm.sampleRate * FADE_IN_MS / 1000L).toInt()).coerceAtLeast(1)
        val fadeOut = min(frames, (pcm.sampleRate * FADE_OUT_MS / 1000L).toInt()).coerceAtLeast(1)
        for (f in 0 until frames) {
            var gain = 1f
            if (f < fadeIn) gain = f.toFloat() / fadeIn
            val left = frames - 1 - f
            if (left < fadeOut) gain = min(gain, left.toFloat() / fadeOut)
            if (gain >= 1f) continue
            for (c in 0 until pcm.channels) {
                val i = f * pcm.channels + c
                pcm.data[i] = (pcm.data[i] * gain).toInt().toShort()
            }
        }
    }

    // -------------------------------------------------------------------------------------------- encode

    private suspend fun encodeAac(pcm: Pcm): EncodedAudio? {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, pcm.sampleRate, pcm.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val samples = ArrayList<Sample>()
        var outFormat: MediaFormat? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val bytes = ByteArray(pcm.data.size * 2)
            ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm.data)
            val frameBytes = pcm.channels * 2
            var offset = 0
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val ii = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        val buf = encoder.getInputBuffer(ii)!!
                        buf.clear()
                        val pts = offset / frameBytes * 1_000_000L / pcm.sampleRate
                        val n = min(buf.remaining(), bytes.size - offset) / frameBytes * frameBytes
                        if (n <= 0) {
                            encoder.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(bytes, offset, n)
                            encoder.queueInputBuffer(ii, 0, n, pts, 0)
                            offset += n
                        }
                    }
                }
                val oi = encoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = encoder.outputFormat
                    oi >= 0 -> {
                        val buf = encoder.getOutputBuffer(oi)!!
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val data = ByteArray(info.size)
                            buf.get(data)
                            samples += Sample(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        }
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        encoder.releaseOutputBuffer(oi, false)
                        if (eos) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
        }
        val f = outFormat ?: return null
        return if (samples.isEmpty()) null else EncodedAudio(f, samples)
    }

    // -------------------------------------------------------------------------------------------- data source

    /**
     * Lets [MediaExtractor] read a stream through ExoPlayer's disk cache: bytes the player already stored come from disk,
     * anything missing is fetched with the same headers and URL handling playback uses.
     */
    private class CacheBackedMediaDataSource(
        private val factory: DataSource.Factory,
        private val uri: Uri,
        knownLength: Long
    ) : MediaDataSource() {
        private var source: DataSource? = null
        private var pos = -1L
        private var length = if (knownLength > 0L) knownLength else -1L

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (length in 0..position) return -1
            return try {
                if (source == null || position != pos) reopen(position)
                val n = source!!.read(buffer, offset, size)
                if (n == C.RESULT_END_OF_INPUT) {
                    -1
                } else {
                    pos += n
                    n
                }
            } catch (e: Exception) {
                closeSource()
                -1
            }
        }

        @Synchronized
        override fun getSize(): Long {
            if (length < 0L) runCatching { reopen(0L) }
            return length
        }

        @Synchronized
        override fun close() = closeSource()

        private fun reopen(position: Long) {
            closeSource()
            val ds = factory.createDataSource()
            val opened = ds.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
            source = ds
            pos = position
            if (opened != C.LENGTH_UNSET.toLong()) length = position + opened
        }

        private fun closeSource() {
            runCatching { source?.close() }
            source = null
            pos = -1L
        }
    }
}
