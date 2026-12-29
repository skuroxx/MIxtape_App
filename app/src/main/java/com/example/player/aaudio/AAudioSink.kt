package com.example.player.aaudio

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.example.audio.eq.PcmGain
import com.example.player.usb.UsbDirectConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Sends decoded PCM to an AAudio stream instead of an AudioTrack. Off unless [AAudioConfig.enabled].
 *
 * Bypasses [wrapped] completely, so EQ, AutoEq, the other DSP stages and the visualizer do not apply. The one software
 * gain is the player volume (ReplayGain, crossfade, sleep fade); Android applies the system media volume itself.
 * Falls back to [wrapped] for anything it cannot play unchanged: not stereo PCM, a speed or pitch change, skip
 * silence, USB direct output, or a device that will not open the exact rate and format.
 */
@UnstableApi
class AAudioSink(wrapped: AudioSink) : ForwardingAudioSink(wrapped) {
    private enum class Route { SYSTEM, DIRECT }

    private val lock = Any()
    private var listener: AudioSink.Listener? = null
    private var route = Route.SYSTEM
    private var playing = false
    private var format: Format? = null
    private var rate = 0
    private var encoding = C.ENCODING_INVALID
    private var handle = 0L
    private var started = false
    private var exclusive = false

    private var startMediaTimeUs = C.TIME_UNSET
    /** Frames played by earlier streams of this run, and frames written to the current one. */
    private var framesBase = 0L
    private var framesWritten = 0L
    private var endRequested = false
    private var endDeadlineMs = 0L
    private var advancingReported = false
    /** The buffer that was only partly taken, if any. */
    private var partial: ByteBuffer? = null

    @Volatile private var playerVolume = 1f
    private var lastGain = 1f
    private var bytes = ByteArray(0)
    private var floats = FloatArray(0)
    private var direct: ByteBuffer = ByteBuffer.allocateDirect(0)

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(listener)
    }

    override fun setVolume(volume: Float) {
        playerVolume = volume
        super.setVolume(volume)
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        val next = audioSinkConfig.format
        synchronized(lock) {
            val remapped = audioSinkConfig.outputChannelMapping != null
            if (AAudioConfig.enabled && !remapped && eligible(next)) {
                if (route != Route.DIRECT || next.sampleRate != rate || next.pcmEncoding != encoding) {
                    closeStream()
                    resetPosition()
                    rate = next.sampleRate
                    encoding = next.pcmEncoding
                    route = Route.DIRECT
                }
                format = next
            } else {
                if (route == Route.DIRECT) toSystem(null)
                format = next
            }
        }
    }

    override fun play() {
        synchronized(lock) {
            playing = true
            // the end-of-stream allowance starts again after a pause
            if (endRequested) endDeadlineMs = SystemClock.elapsedRealtime() + 600L
            startStream()
        }
        super.play()
    }

    override fun pause() {
        synchronized(lock) {
            playing = false
            if (handle != 0L && started) {
                AAudioNative.nativePause(handle)
                started = false
            }
            if (route == Route.DIRECT && !AAudioConfig.enabled) toSystem(null)
        }
        super.pause()
    }

    override fun flush() {
        super.flush()
        synchronized(lock) {
            closeStream()
            resetPosition()
            if (route == Route.DIRECT && !AAudioConfig.enabled) leave()
        }
    }

    override fun reset() {
        synchronized(lock) { closeStream(); resetPosition(); leave() }
        super.reset()
    }

    override fun release() {
        synchronized(lock) { closeStream(); leave() }
        super.release()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        synchronized(lock) {
            if (route == Route.DIRECT && !unchanged()) toSystem("speed, pitch, skip silence or USB output is in use")
            if (route == Route.SYSTEM) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            if (handle == 0L && !openStream()) {
                toSystem("this device would not open ${rate} Hz in this format")
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }
            if (startMediaTimeUs == C.TIME_UNSET) startMediaTimeUs = presentationTimeUs
            startStream()
            endRequested = false
            // a jump in timestamps (next song joined without a flush) moves the clock. Not checked while the same
            // buffer is being offered again, because part of it has already been counted.
            if (buffer !== partial) {
                val expectedUs = startMediaTimeUs + (framesBase + framesWritten) * 1_000_000L / rate
                if (abs(presentationTimeUs - expectedUs) > 200_000L) startMediaTimeUs += presentationTimeUs - expectedUs
            }
            val done = write(buffer)
            partial = if (done) null else buffer
            return done
        }
    }

    override fun playToEndOfStream() {
        synchronized(lock) {
            if (route == Route.DIRECT) {
                if (!endRequested) endDeadlineMs = SystemClock.elapsedRealtime() + 600L
                endRequested = true
                return
            }
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = synchronized(lock) {
        // the deadline covers devices whose read counter stops short of the last frames
        if (route == Route.DIRECT) endRequested && (pending() <= 0L || SystemClock.elapsedRealtime() >= endDeadlineMs)
        else super.isEnded()
    }

    override fun hasPendingData(): Boolean = synchronized(lock) {
        if (route == Route.DIRECT) pending() > 0L && !(endRequested && SystemClock.elapsedRealtime() >= endDeadlineMs)
        else super.hasPendingData()
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        synchronized(lock) {
            if (route != Route.DIRECT) return super.getCurrentPositionUs(sourceEnded)
            if (startMediaTimeUs == C.TIME_UNSET) return AudioSink.CURRENT_POSITION_NOT_SET
            return startMediaTimeUs + (framesBase + played()) * 1_000_000L / rate
        }
    }

    // ---- stream --------------------------------------------------------------------------------------------------

    private fun unchanged(): Boolean {
        val p = playbackParameters
        return p.speed == 1f && p.pitch == 1f && !skipSilenceEnabled && !UsbDirectConfig.enabled
    }

    private fun eligible(f: Format): Boolean =
        AAudioNative.available && f.channelCount == 2 && f.sampleRate > 0 &&
            nativeFormat(f.pcmEncoding) != 0 && unchanged()

    /** AAudio's format codes; 24 and 32-bit integer need Android 12. */
    private fun nativeFormat(pcm: Int): Int = when {
        pcm == C.ENCODING_PCM_16BIT -> 1
        pcm == C.ENCODING_PCM_FLOAT -> 2
        pcm == C.ENCODING_PCM_24BIT && Build.VERSION.SDK_INT >= 31 -> 3
        pcm == C.ENCODING_PCM_32BIT && Build.VERSION.SDK_INT >= 31 -> 4
        else -> 0
    }

    private fun openStream(): Boolean {
        handle = AAudioNative.nativeOpen(rate, 2, nativeFormat(encoding), AAudioConfig.exclusive)
        // an unusable exclusive stream is not a reason to give up on AAudio: shared mode usually works
        if (handle == 0L && AAudioConfig.exclusive) handle = AAudioNative.nativeOpen(rate, 2, nativeFormat(encoding), false)
        if (handle == 0L) return false
        framesWritten = 0L
        started = false
        exclusive = AAudioNative.nativeIsExclusive(handle)
        val mode = if (exclusive) "exclusive" else "shared"
        val bits = when (encoding) {
            C.ENCODING_PCM_16BIT -> "16-bit"
            C.ENCODING_PCM_24BIT -> "24-bit"
            C.ENCODING_PCM_32BIT -> "32-bit"
            else -> "32-bit float"
        }
        AAudioConfig.report("AAudio $mode, $rate Hz, $bits. EQ and effects are bypassed.", mode)
        return true
    }

    private fun startStream() {
        if (handle != 0L && playing && !started) started = AAudioNative.nativeStart(handle) == 0
    }

    private fun closeStream() {
        if (handle == 0L) return
        if (framesWritten > 0L) framesBase += played()
        AAudioNative.nativeClose(handle)
        handle = 0L
        started = false
        framesWritten = 0L
    }

    private fun stopReporting() = AAudioConfig.report("Not playing through AAudio", null)

    private fun resetPosition() {
        framesBase = 0L
        framesWritten = 0L
        startMediaTimeUs = C.TIME_UNSET
        endRequested = false
        advancingReported = false
        partial = null
    }

    private fun toSystem(reason: String?) {
        closeStream()
        resetPosition()
        leave()
        super.flush() // the wrapped sink starts its clock at the next buffer
        if (playing) super.play()
        if (reason != null) {
            AAudioConfig.report("Using Android output: $reason", null)
            Log.w("AAudioSink", reason)
        }
    }

    private fun leave() {
        if (route == Route.DIRECT) stopReporting()
        route = Route.SYSTEM
    }

    private fun played(): Long =
        framesWritten - pending()

    private fun pending(): Long =
        if (handle == 0L) 0L else AAudioNative.nativePending(handle).coerceIn(0L, framesWritten)

    /** True once the whole buffer is taken. A full stream takes part of it, and the rest is offered again. */
    private fun write(buffer: ByteBuffer): Boolean {
        val frameBytes = 2 * when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        val size = buffer.remaining() / frameBytes * frameBytes
        if (size == 0) {
            buffer.position(buffer.limit())
            return true
        }
        if (direct.capacity() < size) direct = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        direct.clear()
        val gain = playerVolume
        if (gain == 1f && lastGain == 1f) {
            direct.put(buffer.duplicate().apply { limit(position() + size) })
        } else if (encoding == C.ENCODING_PCM_FLOAT) {
            val count = size / 4
            if (floats.size != count) floats = FloatArray(count)
            buffer.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer().get(floats)
            PcmGain.applyFloat(floats, count, lastGain, gain)
            direct.asFloatBuffer().put(floats)
        } else {
            if (bytes.size != size) bytes = ByteArray(size)
            buffer.duplicate().get(bytes)
            PcmGain.apply(bytes, size, encoding, lastGain, gain)
            direct.put(bytes)
        }
        val frames = AAudioNative.nativeWrite(handle, direct, size / frameBytes)
        if (frames < 0) {
            // usually the output changed (headphones, Bluetooth): open a new stream on the next call.
            // What was still queued is lost, but it belongs to the past as far as the position goes.
            framesBase += framesWritten
            framesWritten = 0L
            closeStream()
            return false
        }
        if (frames > 0) {
            lastGain = gain
            framesWritten += frames
            buffer.position(buffer.position() + frames * frameBytes)
            if (!advancingReported) {
                advancingReported = true
                listener?.onPositionAdvancing(System.currentTimeMillis())
            }
        }
        return !buffer.hasRemaining()
    }
}
