package com.example.player.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.decent.usbaudio.UsbAudioDevice
import com.decent.usbaudio.UsbAudioDeviceInfo
import com.decent.usbaudio.UsbAudioStream
import com.example.audio.eq.PcmGain
import com.example.audio.eq.UsbIsoMath
import com.example.playback.dsd.Dop
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Sends decoded PCM straight to a USB DAC (usbdevfs isochronous, via the vendored MIT driver) instead of an AudioTrack.
 * Off unless [UsbDirectConfig.enabled]. It fails closed: any format, permission or clock problem hands the audio back to
 * [wrapped] (Android's normal output), and it never lets a lost DAC play through the phone speaker.
 *
 * What this route bypasses: the whole [wrapped] sink, which holds the native FRONT / FINAL DSP stages (EQ, AutoEq,
 * ReplayGain-on-samples, preamp, limiter), Experimental effects and the visualizer, and Android's effect framework
 * (LoudnessEnhancer / Equalizer / BassBoost). Selecting Direct USB output is itself the request for that bypass.
 * What it still applies: ONE software gain ([effectiveGain]) = system media volume (unless fixed volume) x the player
 * volume, which carries the attenuation-only part of ReplayGain / preamp / master volume. A positive gain cannot be
 * delivered here and is held at 0 dB (see GainOwnership.Inputs.usbDirectStreaming).
 * Bit-exactness: the samples are untouched only while that gain is exactly 1 ([UsbDirectConfig.softwareGain]). Any lower
 * gain is plain PCM scaling and is NOT bit-perfect, whichever mode is selected. Crossfade is off whenever SoundEngine's
 * config is `direct` or this route is engaged. NOT hardware tested: see ENGINEERING_REPORT_V76_GAIN_CHAIN.md.
 */
@UnstableApi
class UsbDirectAudioSink(context: Context, wrapped: AudioSink) : ForwardingAudioSink(wrapped) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val lock = Any()
    private var listener: AudioSink.Listener? = null

    private enum class Route { SYSTEM, UNDECIDED, DIRECT }
    @Volatile private var route = Route.SYSTEM
    @Volatile private var playing = false

    private class Plan(
        val device: UsbDevice, val info: UsbAudioDeviceInfo, val alt: Int, val wireBits: Int,
        val outAddress: Int, val feedbackAddress: Int, val maxPacket: Int, val interval: Int,
        val feedbackPacket: Int, val feedbackInterval: Int, val pollFeedback: Boolean,
    )

    private var inputFormat: Format? = null
    /** Set by the first DoP buffer of a stream: from then on nothing may scale or reroute these bytes. */
    private var dopStream = false
    private var rate = 0
    private var encoding = C.ENCODING_INVALID
    private var plan: Plan? = null
    private var stream: UsbAudioStream? = null
    // Gain inputs. playerVolume (ReplayGain, preamp, master, crossfade, duck, sleep fade) is pushed by ExoPlayer through
    // setVolume() and is known synchronously; only the system media volume has no callback, so only it is polled.
    @Volatile private var playerVolume = 1f
    @Volatile private var systemGain = 1f
    private var lastGainPollMs = 0L
    /** Gain at the end of the previous buffer: the next buffer ramps from it, so no change ever steps. Write thread only. */
    private var lastAppliedGain = 1f
    /** False until the first buffer of a stream: that buffer starts AT its gain (no ramp from an arbitrary old value). */
    private var gainPrimed = false
    private var scratch = ByteArray(0)
    private var floatScratch = FloatArray(0)
    private var startMediaTimeUs = C.TIME_UNSET
    private var framesBase = 0L
    private var lastWriteMs = 0L
    private var endRequested = false
    private var endAtMs = 0L
    private var advancingReported = false
    private var routeWaitUntilMs = 0L
    // Buffer the open stream was built with: a live Settings change must not skew position or end timing mid-stream.
    private var streamBufferMs = UsbDirectConfig.bufferMs

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(listener)
    }

    override fun setVolume(volume: Float) {
        // Recorded immediately: the next buffer written to the DAC uses it (see effectiveGain), no polling in between.
        playerVolume = volume
        super.setVolume(volume)
    }

    /**
     * The gain for the next buffer, derived from the CURRENT values every time (cheap arithmetic on volatile fields):
     * system media volume once (unless fixed-volume mode, which leaves the level to the DAC) times the player volume.
     * Nothing in here is cached, so a volume, ReplayGain, preamp, crossfade, duck or sleep-fade change is heard on the
     * very next buffer instead of up to a poll interval later.
     */
    private fun effectiveGain(): Float =
        PcmGain.effective(if (UsbDirectConfig.fixedVolume) 1f else systemGain, playerVolume)

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        val inputFormat = audioSinkConfig.format
        val outputChannels = audioSinkConfig.outputChannelMapping?.toArray()
        synchronized(lock) {
            this.inputFormat = inputFormat
            dopStream = false
            if (!UsbDirectConfig.enabled || !eligible(inputFormat, outputChannels)) {
                if (route != Route.SYSTEM) { closeStream(); releaseDevice() }
                route = Route.SYSTEM
                return
            }
            val same = route != Route.SYSTEM && rate == inputFormat.sampleRate && encoding == inputFormat.pcmEncoding
            if (!same) {
                // A new rate or sample format needs the DAC reopened (UAC rate-change sequence), not just a new stream.
                closeStream(); releaseDevice()
                rate = inputFormat.sampleRate
                encoding = inputFormat.pcmEncoding
                route = Route.UNDECIDED
            }
        }
    }

    override fun play() {
        playing = true
        super.play()
    }

    override fun pause() {
        playing = false
        super.pause()
        synchronized(lock) {
            if (route == Route.DIRECT) closeStream()
            applyDisabled()
        }
    }

    override fun flush() {
        super.flush()
        synchronized(lock) {
            closeStream()
            framesBase = 0L
            startMediaTimeUs = C.TIME_UNSET
            endRequested = false
            advancingReported = false
            dopStream = false
            applyDisabled()
        }
    }

    /** "Direct USB output" turned off while direct: hand back to Android at this pause or seek instead of waiting for the next track. */
    private fun applyDisabled() {
        if (UsbDirectConfig.enabled || route == Route.SYSTEM) return
        releaseDevice()
        route = Route.SYSTEM
        framesBase = 0L
        startMediaTimeUs = C.TIME_UNSET
        endRequested = false
        advancingReported = false
        super.flush() // the wrapped sink never saw this track: let it start its clock at the next buffer
    }

    override fun reset() {
        synchronized(lock) { closeStream(); releaseDevice(); route = Route.SYSTEM }
        super.reset()
    }

    override fun release() {
        playing = false
        synchronized(lock) { closeStream(); releaseDevice(); route = Route.SYSTEM }
        super.release()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // Claim outside our own lock: another deck's sink may be surrendering the DAC from its thread.
        if (route == Route.UNDECIDED && playing && !acquireClaim()) return false
        synchronized(lock) {
            val format = inputFormat
            if (!dopStream && encoding(format) == C.ENCODING_PCM_24BIT && format != null &&
                Dop.isDop(buffer, format.sampleRate, format.channelCount)
            ) dopStream = true
            when (route) {
                Route.SYSTEM -> {
                    // DoP through Android's output would be loud noise: it becomes silence, and the clock keeps going
                    if (dopStream && !mute(buffer)) return true
                    // After a failed direct attempt the system route needs a moment to come back; never use the speaker meanwhile.
                    if (SystemClock.elapsedRealtime() < routeWaitUntilMs && !usbOutputPresent()) return false
                    return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                }
                Route.UNDECIDED -> {
                    if (!playing) return false
                    val fmt = inputFormat ?: return false
                    val why = openDirect(fmt)
                    if (why != null) { fallBack(why); return false }
                    route = Route.DIRECT
                    UsbDirectConfig.streamRate = rate
                    UsbDirectConfig.streamEncoding = encoding
                    UsbDirectConfig.streaming = true
                }
                Route.DIRECT -> if (!playing) return false
            }
            val s = stream ?: startStream() ?: run { fallBack("could not start the USB stream"); return false }
            if (startMediaTimeUs == C.TIME_UNSET) startMediaTimeUs = presentationTimeUs
            pollSystemVolume()
            write(s, buffer)
            lastWriteMs = SystemClock.elapsedRealtime()
            if (!s.isAlive) return onStreamDied()
            if (!advancingReported) {
                advancingReported = true
                listener?.onPositionAdvancing(System.currentTimeMillis())
            }
            return true
        }
    }

    override fun playToEndOfStream() {
        synchronized(lock) {
            if (route == Route.DIRECT) {
                endRequested = true
                endAtMs = SystemClock.elapsedRealtime() + streamBufferMs + 20
                return
            }
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = synchronized(lock) {
        if (route == Route.DIRECT) endRequested && SystemClock.elapsedRealtime() >= endAtMs else super.isEnded()
    }

    override fun hasPendingData(): Boolean = synchronized(lock) {
        if (route == Route.DIRECT) stream != null && SystemClock.elapsedRealtime() - lastWriteMs <= streamBufferMs + 20
        else super.hasPendingData()
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        synchronized(lock) {
            if (route != Route.DIRECT) return super.getCurrentPositionUs(sourceEnded)
            if (startMediaTimeUs == C.TIME_UNSET) return AudioSink.CURRENT_POSITION_NOT_SET
            val s = stream
            s?.pump() // reap finished transfers while the player is fetching more audio
            // Frames handed to the DAC minus what is still queued in the isochronous buffer.
            val queued = if (s != null) streamBufferMs.toLong() * rate / 1000 else 0L
            val played = (framesBase + (s?.framesWritten ?: 0L) - queued).coerceAtLeast(0L)
            return startMediaTimeUs + played * 1_000_000L / rate
        }
    }

    private fun encoding(format: Format?): Int = format?.pcmEncoding ?: C.ENCODING_INVALID

    /** Zeroes the buffer in place. False (and consumed) if it cannot be written to. */
    private fun mute(buffer: ByteBuffer): Boolean = runCatching {
        for (i in buffer.position() until buffer.limit()) buffer.put(i, 0)
        UsbDirectConfig.report("DSD (DoP) needs direct USB output to this DAC. Muted to avoid noise.")
        true
    }.getOrElse {
        buffer.position(buffer.limit())
        false
    }

    // ---- opening ---------------------------------------------------------------------------------------------------

    private fun eligible(fmt: Format, outputChannels: IntArray?): Boolean {
        if (Build.VERSION.SDK_INT < 29 || outputChannels != null || fmt.channelCount != 2 || fmt.sampleRate <= 0) return false
        if (fmt.pcmEncoding !in SUPPORTED_ENCODINGS) return false
        val p = playbackParameters
        if (p.speed != 1f || p.pitch != 1f || skipSilenceEnabled) return false
        return UsbAudioDevice.getInstance(appContext).findUsbAudioDevice() != null
    }

    /** Returns null when the DAC is open and negotiated, otherwise the reason. */
    private fun openDirect(fmt: Format): String? {
        val usb = UsbAudioDevice.getInstance(appContext)
        val dev = usb.findUsbAudioDevice() ?: return "no USB DAC connected"
        if (!usb.hasPermission(dev)) return "USB permission not granted"
        // On failure the caller's fallBack() releases the DAC, so it still knows the DAC was claimed.
        return runCatching { negotiate(usb, dev, fmt) }.getOrElse { it.message ?: it.javaClass.simpleName }
    }

    private fun negotiate(usb: UsbAudioDevice, dev: UsbDevice, fmt: Format): String? {
        val info = usb.openDevice(dev) ?: return usb.lastOpenError ?: "could not open the DAC"
        deviceOpen = true
        val inBits = when (fmt.pcmEncoding) { C.ENCODING_PCM_16BIT -> 16; C.ENCODING_PCM_24BIT -> 24; else -> 32 }
        val listed = usb.querySupportedSampleRates()
        if (listed.isNotEmpty() && fmt.sampleRate !in listed) return "DAC does not list ${fmt.sampleRate} Hz"
        val (alt, wire) = usb.findAltSetting(inBits, fmt.sampleRate, 2)
        if (fmt.pcmEncoding != C.ENCODING_PCM_FLOAT && wire < inBits) return "DAC has no $inBits-bit mode"
        val out = isoEndpoint(dev, info.interfaceId, alt, UsbConstants.USB_DIR_OUT) ?: return "no output endpoint for mode $alt"
        val fb = isoEndpoint(dev, info.interfaceId, alt, UsbConstants.USB_DIR_IN)
        val maxPacket = UsbIsoMath.isoPacketBytes(out.maxPacketSize)
        val interval = out.interval.coerceAtLeast(1)
        val speed = UsbAudioStream.usbSpeedName(info.fd)
        if (maxPacket > 0 && UsbIsoMath.requiredPacketBytes(fmt.sampleRate, wire, interval, speed) > maxPacket) {
            return "USB link too slow for ${fmt.sampleRate} Hz / $wire-bit"
        }
        val rateSet = usb.setSampleRate(fmt.sampleRate)
        val reported = usb.readSampleRate()
        val clockOk = if (reported > 0) reported == fmt.sampleRate else rateSet && usb.lastRateWriteTrusted
        if (!clockOk) return "could not confirm the DAC clock at ${fmt.sampleRate} Hz"
        if (!usb.setAltSetting(alt)) return "DAC refused mode $alt"
        plan = Plan(
            dev, info, alt, wire, out.address, fb?.address ?: 0, maxPacket, interval,
            fb?.let { UsbIsoMath.isoPacketBytes(it.maxPacketSize) } ?: info.feedbackPacketSize,
            fb?.interval?.coerceAtLeast(1) ?: interval,
            fb != null && UsbAudioDevice.needsContinuousFeedback(dev.vendorId, dev.productId),
        )
        UsbDirectConfig.report(
            "${dev.productName ?: "USB DAC"} · ${"%.1f".format(fmt.sampleRate / 1000.0)} kHz · $wire-bit · " +
                "$speed speed · ${UsbDirectConfig.bufferMs} ms buffer · " +
                if (UsbDirectConfig.fixedVolume) "fixed volume (full scale)" else "software volume",
        )
        return null
    }

    private fun startStream(): UsbAudioStream? {
        val p = plan ?: return null
        val usb = UsbAudioDevice.getInstance(appContext)
        usb.setAltSetting(p.alt)
        streamBufferMs = UsbDirectConfig.bufferMs
        val s = UsbAudioStream(
            p.info.fd, p.info.interfaceId, p.outAddress, p.feedbackAddress, rate, 2, p.wireBits, p.maxPacket,
            p.interval, p.feedbackPacket, p.feedbackInterval, p.pollFeedback, streamBufferMs,
        )
        if (!s.isReady || !s.start()) { s.release { usb.closeDevice() }; return null }
        stream = s
        advancingReported = false
        return s
    }

    private fun closeStream() {
        gainPrimed = false
        UsbDirectConfig.softwareGain = 1f
        val s = stream ?: return
        stream = null
        framesBase += s.framesWritten
        s.stop()
        s.release {
            // Drain failed: the driver closes the device so nothing frees buffers the DAC may still read.
            UsbAudioDevice.getInstance(appContext).closeDevice()
            deviceOpen = false
            route = if (route == Route.DIRECT) Route.UNDECIDED else route
        }
    }

    @Volatile private var deviceOpen = false

    private fun releaseDevice() {
        UsbDirectConfig.streaming = false
        stream?.let { closeStream() }
        plan = null
        if (deviceOpen) {
            deviceOpen = false
            runCatching { UsbAudioDevice.getInstance(appContext).closeDevice() }
        }
        synchronized(UsbDirectConfig.claimLock) { if (UsbDirectConfig.claimOwner === this) UsbDirectConfig.claimOwner = null }
    }

    private fun acquireClaim(): Boolean {
        var previous: UsbDirectAudioSink? = null
        synchronized(UsbDirectConfig.claimLock) {
            val owner = UsbDirectConfig.claimOwner
            when {
                owner == null || owner === this -> { UsbDirectConfig.claimOwner = this }
                // A paused or flushed deck gives the DAC up; a playing one keeps it and the other deck waits.
                !owner.playing -> { UsbDirectConfig.claimOwner = this; previous = owner }
                else -> return false
            }
        }
        // Outside claimLock: surrenderDevice takes the other sink's lock, and releaseDevice takes lock then claimLock.
        previous?.surrenderDevice()
        return true
    }

    private fun surrenderDevice() = synchronized(lock) {
        UsbDirectConfig.streaming = false
        closeStream()
        if (deviceOpen) { deviceOpen = false; runCatching { UsbAudioDevice.getInstance(appContext).closeDevice() } }
        plan = null
        if (route == Route.DIRECT) route = Route.UNDECIDED
    }

    /** Hands the audio back to Android. If we had claimed the DAC, wait (bounded) for the system route to return. */
    private fun fallBack(reason: String) {
        val claimed = deviceOpen
        releaseDevice()
        route = Route.SYSTEM
        if (claimed) routeWaitUntilMs = SystemClock.elapsedRealtime() + ROUTE_WAIT_MS
        UsbDirectConfig.report("Using Android output: $reason")
        Log.w(TAG, "direct USB unavailable: $reason")
    }

    /** The write already consumed the buffer, so the stream-died paths return true (or throw) and never re-send it. */
    private fun onStreamDied(): Boolean {
        val stillThere = UsbAudioDevice.getInstance(appContext).findUsbAudioDevice() != null
        if (stillThere) { fallBack("the USB stream stopped"); return true }
        releaseDevice()
        route = Route.SYSTEM
        UsbDirectConfig.report("USB DAC disconnected")
        // Fail loudly rather than moving the music to the phone speaker.
        throw AudioSink.WriteException(-1, inputFormat ?: Format.Builder().build(), false)
    }

    // ---- writing ---------------------------------------------------------------------------------------------------

    /** The system media volume is the one gain input Android does not push to us, so it alone is polled. */
    private fun pollSystemVolume() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastGainPollMs < SYSTEM_VOLUME_POLL_MS) return
        lastGainPollMs = now
        systemGain = PcmGain.fromVolumeIndex(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC), audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
        )
    }

    private fun write(s: UsbAudioStream, buffer: ByteBuffer) {
        val n = buffer.remaining()
        if (dopStream) {
            // no gain, ramp or dither: any change to these bits destroys the DSD. Volume zero sends DSD silence.
            if (scratch.size != n) scratch = ByteArray(n)
            buffer.get(scratch, 0, n)
            if (effectiveGain() == 0f) Dop.silence(scratch)
            UsbDirectConfig.softwareGain = 1f
            gainPrimed = false
            s.writeRaw(scratch, C.ENCODING_PCM_24BIT)
            return
        }
        val to = effectiveGain()
        val from = if (gainPrimed) lastAppliedGain else to
        gainPrimed = true
        lastAppliedGain = to
        UsbDirectConfig.softwareGain = to
        if (encoding == C.ENCODING_PCM_FLOAT) {
            val count = n / 4
            if (floatScratch.size != count) floatScratch = FloatArray(count)
            buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floatScratch, 0, count)
            buffer.position(buffer.position() + count * 4)
            PcmGain.applyFloat(floatScratch, count, from, to)
            s.write(floatScratch)
        } else {
            if (scratch.size != n) scratch = ByteArray(n)
            buffer.get(scratch, 0, n)
            PcmGain.apply(scratch, n, encoding, from, to)
            s.writeRaw(scratch, encoding)
        }
    }

    // ---- USB descriptor helpers ------------------------------------------------------------------------------------

    private fun isoEndpoint(dev: UsbDevice, interfaceId: Int, alt: Int, direction: Int): UsbEndpoint? {
        for (i in 0 until dev.interfaceCount) {
            val iface = dev.getInterface(i)
            if (iface.id != interfaceId || iface.alternateSetting != alt || iface.interfaceClass != UsbConstants.USB_CLASS_AUDIO) continue
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC && ep.direction == direction) return ep
            }
        }
        return null
    }

    private fun usbOutputPresent(): Boolean = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && it.type == AudioDeviceInfo.TYPE_USB_HEADSET)
    }

    companion object {
        private const val TAG = "UsbDirectAudioSink"
        private const val ROUTE_WAIT_MS = 3000L
        private const val SYSTEM_VOLUME_POLL_MS = 150L
        private val SUPPORTED_ENCODINGS = intArrayOf(
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT,
        )
    }
}
