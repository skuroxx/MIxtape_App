package com.example.lyrics.card

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.security.SafeLog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Renders a [KaraokeClip] to an MP4: one card frame per video frame (the karaoke fill moves with the real timestamps) and
 * the song's audio for the same stretch ([LyricsClipAudio]) muxed in, so picture and music have exactly the same length.
 *
 * Frames are handed to the H.264 encoder as YUV buffers with explicit timestamps. That is slower than an EGL surface
 * pipeline but identical on every device and gives exact timing, and a 15 to 30 s story clip still exports in well under
 * a minute.
 */
object KaraokeVideoExporter {
    private const val TAG = "KaraokeVideoExporter"
    private const val TIMEOUT_US = 10_000L

    /** Draws the card for [timeMs] (audio clock) at design-space scale [scale]; may draw into [reuse]. */
    fun interface FrameSource {
        fun frame(timeMs: Long, scale: Float, reuse: Bitmap?): Bitmap
    }

    /**
     * @param isStatic every frame is identical (audio card): one frame is rendered and repeated at a low frame rate
     * @return true when [out] holds a finished video
     */
    suspend fun export(
        clip: KaraokeClip,
        audio: LyricsClipAudio.EncodedAudio?,
        out: File,
        isStatic: Boolean,
        source: FrameSource,
        onProgress: (Float) -> Unit
    ): Boolean {
        // 1080 x 1920 first, 720 x 1280 when the device's encoder refuses the big size
        for (scale in floatArrayOf(1f, 2f / 3f)) {
            val ok = try {
                encode(clip, audio, out, isStatic, source, scale, onProgress)
            } catch (e: kotlinx.coroutines.CancellationException) {
                out.delete()
                throw e
            } catch (e: Throwable) {
                SafeLog.w(TAG, "export at scale $scale failed: ${e.javaClass.simpleName}")
                false
            }
            if (ok) return true
            out.delete()
        }
        return false
    }

    private suspend fun encode(
        clip: KaraokeClip,
        audio: LyricsClipAudio.EncodedAudio?,
        out: File,
        isStatic: Boolean,
        source: FrameSource,
        scale: Float,
        onProgress: (Float) -> Unit
    ): Boolean {
        val width = (CardFormat.STORY.width * scale).roundToInt() and 1.inv()
        val height = (CardFormat.STORY.height * scale).roundToInt() and 1.inv()
        val fps = if (isStatic) 5 else 30
        val frameCount = ceil(clip.durationMs * fps / 1000.0).toInt().coerceAtLeast(1)

        out.parentFile?.mkdirs()
        if (out.exists()) out.delete()

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, if (width >= 1080) 7_000_000 else 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val px = IntArray(width * height)
            val yPlane = ByteArray(width * height)
            val uPlane = ByteArray(width * height / 4)
            val vPlane = ByteArray(width * height / 4)
            var reuse: Bitmap? = null
            var staticReady = false

            var videoTrack = -1
            var audioTrack = -1
            var audioIndex = 0
            val audioInfo = MediaCodec.BufferInfo()
            fun writeAudioUpTo(ptsUs: Long) {
                val samples = audio?.samples ?: return
                while (audioIndex < samples.size && samples[audioIndex].ptsUs <= ptsUs) {
                    val s = samples[audioIndex++]
                    audioInfo.set(0, s.data.size, s.ptsUs, s.flags)
                    muxer.writeSampleData(audioTrack, ByteBuffer.wrap(s.data), audioInfo)
                }
            }

            val info = MediaCodec.BufferInfo()
            var frameIndex = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val ii = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        val ptsUs = frameIndex * 1_000_000L / fps
                        if (frameIndex >= frameCount) {
                            encoder.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if (!isStatic || !staticReady) {
                                val bmp = source.frame(clip.startMs + ptsUs / 1000L, scale, reuse)
                                reuse = bmp
                                toI420(bmp, px, yPlane, uPlane, vPlane)
                                staticReady = true
                            }
                            val image = encoder.getInputImage(ii) ?: error("no input image")
                            fillImage(image, yPlane, uPlane, vPlane, width, height)
                            encoder.queueInputBuffer(ii, 0, width * height * 3 / 2, ptsUs, 0)
                            frameIndex++
                            onProgress((frameIndex.toFloat() / frameCount).coerceIn(0f, 1f))
                        }
                    }
                }
                val oi = encoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        if (audio != null) audioTrack = muxer.addTrack(audio.format)
                        muxer.start()
                        muxerStarted = true
                    }
                    oi >= 0 -> {
                        val buf = encoder.getOutputBuffer(oi)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            writeAudioUpTo(info.presentationTimeUs)
                            muxer.writeSampleData(videoTrack, buf, info)
                        }
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        encoder.releaseOutputBuffer(oi, false)
                        if (eos) outputDone = true
                    }
                }
            }
            if (!muxerStarted) return false
            writeAudioUpTo(Long.MAX_VALUE)
            muxer.stop()
            muxerStarted = false
            reuse?.recycle()
            return out.length() > 0
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { if (muxerStarted) muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    /** ARGB bitmap -> planar I420 (BT.601, limited range). */
    private fun toI420(bmp: Bitmap, px: IntArray, y: ByteArray, u: ByteArray, v: ByteArray) {
        val w = bmp.width
        val h = bmp.height
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var yi = 0
        for (i in 0 until w * h) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            y[yi++] = ((((66 * r + 129 * g + 25 * b + 128) shr 8)) + 16).toByte()
        }
        var ci = 0
        var row = 0
        while (row < h) {
            var col = 0
            while (col < w) {
                val i0 = row * w + col
                val i1 = i0 + w
                val p0 = px[i0]
                val p1 = px[i0 + 1]
                val p2 = px[i1]
                val p3 = px[i1 + 1]
                val r = (((p0 shr 16) and 0xFF) + ((p1 shr 16) and 0xFF) + ((p2 shr 16) and 0xFF) + ((p3 shr 16) and 0xFF)) shr 2
                val g = (((p0 shr 8) and 0xFF) + ((p1 shr 8) and 0xFF) + ((p2 shr 8) and 0xFF) + ((p3 shr 8) and 0xFF)) shr 2
                val b = ((p0 and 0xFF) + (p1 and 0xFF) + (p2 and 0xFF) + (p3 and 0xFF)) shr 2
                u[ci] = ((((-38 * r - 74 * g + 112 * b + 128) shr 8)) + 128).toByte()
                v[ci] = ((((112 * r - 94 * g - 18 * b + 128) shr 8)) + 128).toByte()
                ci++
                col += 2
            }
            row += 2
        }
    }

    private fun fillImage(image: Image, y: ByteArray, u: ByteArray, v: ByteArray, w: Int, h: Int) {
        val planes = image.planes
        copyPlane(planes[0], y, w, h)
        copyPlane(planes[1], u, w / 2, h / 2)
        copyPlane(planes[2], v, w / 2, h / 2)
    }

    private fun copyPlane(plane: Image.Plane, src: ByteArray, w: Int, h: Int) {
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (r in 0 until h) {
            val base = r * rowStride
            if (pixelStride == 1) {
                buf.position(base)
                buf.put(src, r * w, w)
            } else {
                for (c in 0 until w) buf.put(base + c * pixelStride, src[r * w + c])
            }
        }
    }
}
