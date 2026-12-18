package com.example.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import java.nio.ByteOrder
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import com.example.playback.automix.analysis.AnalysisInput
import com.example.playback.automix.analysis.AutoMixCamelotClassifier
import com.example.playback.automix.analysis.PcmWindowDecoder
import com.example.playback.automix.analysis.TrackAnalyzer
import com.example.playback.automix.api.CamelotKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Beat-Grid / BPM analyzer & phrase alignment matcher for `DJ EQ Cut` crossfades:
 * - Scans the final [OUTRO_SCAN_MS] (20 s) of outgoing audio & first [INTRO_SCAN_MS] (15 s) of incoming audio
 * - Computes a 50 Hz (20 ms frame) RMS onset flux envelope
 * - Estimates tempo (`68..176` BPM) via normalized autocorrelation & aligns phase to beat timestamps
 * - Nudges crossfade trigger timing within ±[MAX_NUDGE_MS] (±1.5 s) onto the closest beat/phrase boundary
 */
object BeatGridAnalyzer {
    const val OUTRO_SCAN_MS = 20_000L
    const val INTRO_SCAN_MS = 15_000L
    const val MAX_NUDGE_MS = 1_500L
    const val FRAME_RATE_HZ = 50 // 20 ms per analysis frame
    private const val MIN_BPM = 68f
    private const val MAX_BPM = 176f

    data class BeatGridEstimate(
        val bpm: Float,
        val beatPeriodMs: Long,
        val beatTimestampsMs: List<Long>,
        val confidence: Float
    )

    data class MatchedCrossfadePlan(
        val matchedTriggerRemainingMs: Long,
        val nudgeDeltaMs: Long,
        val outgoingBpm: Float,
        val incomingBpm: Float
    )

    /** Downsamples mono/normalized PCM samples (-1..1) into a normalized onset-strength envelope at [frameRateHz]. */
    fun computeOnsetEnvelope(
        pcmSamples: FloatArray,
        sampleRateHz: Int,
        frameRateHz: Int = FRAME_RATE_HZ
    ): FloatArray {
        if (pcmSamples.isEmpty() || sampleRateHz <= 0 || frameRateHz <= 0) return FloatArray(0)
        val hop = (sampleRateHz / frameRateHz).coerceAtLeast(1)
        val frameCount = pcmSamples.size / hop
        if (frameCount < 4) return FloatArray(0)

        val energy = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            val start = f * hop
            val end = minOf(pcmSamples.size, start + hop)
            var sumSq = 0.0
            for (i in start until end) {
                val v = pcmSamples[i].toDouble()
                sumSq += v * v
            }
            energy[f] = sqrt((sumSq / (end - start).coerceAtLeast(1)).toFloat())
        }

        val onset = FloatArray(frameCount)
        var peak = 0f
        for (f in 1 until frameCount) {
            val diff = (energy[f] - energy[f - 1]).coerceAtLeast(0f)
            onset[f] = diff
            if (diff > peak) peak = diff
        }
        if (peak > 1e-6f) {
            for (f in onset.indices) onset[f] = onset[f] / peak
        }
        return onset
    }

    /** Estimates tempo & phase-aligned beat timestamps across [onsetEnvelope]. */
    fun estimateBeatGrid(
        onsetEnvelope: FloatArray,
        frameRateHz: Int = FRAME_RATE_HZ,
        windowOffsetMs: Long = 0L
    ): BeatGridEstimate {
        if (onsetEnvelope.size < frameRateHz * 2) {
            return BeatGridEstimate(bpm = 120f, beatPeriodMs = 500L, beatTimestampsMs = emptyList(), confidence = 0f)
        }
        val frameMs = 1000f / frameRateHz
        val minLag = ((60f / MAX_BPM) * frameRateHz).roundToInt().coerceAtLeast(4)
        val maxLag = ((60f / MIN_BPM) * frameRateHz).roundToInt().coerceAtMost(onsetEnvelope.size / 2)
        if (maxLag <= minLag) {
            return BeatGridEstimate(bpm = 120f, beatPeriodMs = 500L, beatTimestampsMs = emptyList(), confidence = 0f)
        }

        var bestLag = (minLag + maxLag) / 2
        var bestScore = -1f
        var meanEnergy = 0f
        for (v in onsetEnvelope) meanEnergy += v
        meanEnergy /= onsetEnvelope.size

        for (lag in minLag..maxLag) {
            var corr = 0f
            val limit = onsetEnvelope.size - lag
            if (limit <= 0) continue
            for (i in 0 until limit) {
                corr += onsetEnvelope[i] * onsetEnvelope[i + lag]
            }
            val score = corr / limit
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        val confidence = if (meanEnergy > 1e-5f) {
            (bestScore / (meanEnergy * 2.5f)).coerceIn(0f, 1f)
        } else 0f
        val periodFrames = bestLag.coerceAtLeast(4)
        val beatPeriodMs = (periodFrames * frameMs).roundToInt().toLong().coerceAtLeast(250L)
        val bpm = (60_000f / beatPeriodMs).coerceIn(MIN_BPM, MAX_BPM)

        // Find optimal phase within 0..periodFrames that hits the highest onset peaks
        var bestPhase = 0
        var bestPhaseScore = -1f
        for (phase in 0 until periodFrames) {
            var sum = 0f
            var count = 0
            var idx = phase
            while (idx < onsetEnvelope.size) {
                sum += onsetEnvelope[idx]
                count++
                idx += periodFrames
            }
            val avg = if (count > 0) sum / count else 0f
            if (avg > bestPhaseScore) {
                bestPhaseScore = avg
                bestPhase = phase
            }
        }

        val beats = ArrayList<Long>()
        var idx = bestPhase
        while (idx < onsetEnvelope.size) {
            beats += windowOffsetMs + (idx * frameMs).roundToInt().toLong()
            idx += periodFrames
        }
        return BeatGridEstimate(bpm = bpm, beatPeriodMs = beatPeriodMs, beatTimestampsMs = beats, confidence = confidence)
    }

    /**
     * Searches [outgoingGrid] (final 20 s) near nominal trigger position (`outgoingDurationMs - nominalFadeMs`),
     * optionally weighting alignment against [incomingGrid] bar/beat phase, and returns the matched remaining ms
     * nudged within ±1.5 s ([MAX_NUDGE_MS]).
     */
    fun matchCrossfadeTrigger(
        outgoingDurationMs: Long,
        nominalFadeMs: Long,
        outgoingGrid: BeatGridEstimate,
        incomingGrid: BeatGridEstimate? = null
    ): MatchedCrossfadePlan {
        val safeNominal = minOf(nominalFadeMs, outgoingDurationMs / 3L)
            .coerceIn(CrossfadeVolumeCurve.MIN_TRIGGER_REMAINING_MS, CrossfadeVolumeCurve.MAX_CROSSFADE_DURATION_MS)
        if (outgoingGrid.beatTimestampsMs.isEmpty() || outgoingGrid.confidence < 0.08f) {
            return MatchedCrossfadePlan(
                matchedTriggerRemainingMs = safeNominal,
                nudgeDeltaMs = 0L,
                outgoingBpm = outgoingGrid.bpm,
                incomingBpm = incomingGrid?.bpm ?: outgoingGrid.bpm
            )
        }

        val nominalTriggerPosMs = outgoingDurationMs - safeNominal
        val minRemaining = max(CrossfadeVolumeCurve.MIN_TRIGGER_REMAINING_MS, safeNominal - MAX_NUDGE_MS)
        val maxRemaining = minOf((outgoingDurationMs * 0.45).toLong(), safeNominal + MAX_NUDGE_MS, CrossfadeVolumeCurve.MAX_CROSSFADE_DURATION_MS)

        // Prefer every 2nd/4th beat (phrase/half-bar) when confidence is solid, still allowing nearest strong beat within ±1.5 s.
        val phraseStep = if (outgoingGrid.beatTimestampsMs.size >= 8) 2 else 1
        var bestRemaining = safeNominal
        var bestCost = Long.MAX_VALUE

        outgoingGrid.beatTimestampsMs.forEachIndexed { index, beatPosMs ->
            val candidateRemaining = outgoingDurationMs - beatPosMs
            if (candidateRemaining in minRemaining..maxRemaining) {
                val dist = abs(beatPosMs - nominalTriggerPosMs)
                val phrasePenalty = if (index % phraseStep == 0) 0L else 140L
                val cost = dist + phrasePenalty
                if (cost < bestCost) {
                    bestCost = cost
                    bestRemaining = candidateRemaining
                }
            }
        }

        val nudgeDelta = bestRemaining - safeNominal
        return MatchedCrossfadePlan(
            matchedTriggerRemainingMs = bestRemaining,
            nudgeDeltaMs = nudgeDelta,
            outgoingBpm = outgoingGrid.bpm,
            incomingBpm = incomingGrid?.bpm ?: outgoingGrid.bpm
        )
    }
}

/**
 * Asynchronous local scanner for downloaded / local device tracks.
 * Reads up to [BeatGridAnalyzer.OUTRO_SCAN_MS] from the end of outgoing audio and [BeatGridAnalyzer.INTRO_SCAN_MS]
 * from the start of incoming audio via `MediaExtractor` + `MediaCodec`, streaming directly into 50 Hz onset envelopes.
 */
internal object LocalBeatGridScanner {
    private val cache = LruCache<String, Long>(24)
    private val harmonic = LruCache<String, Float>(24)
    private const val KEY_WINDOW_MS = 20_000L

    /** Fade-length factor from the Camelot match of this pair, once analysed (null until then). */
    fun harmonicMultiplier(outgoingId: String, incomingId: String, nominalFadeMs: Long): Float? =
        harmonic.get(key(outgoingId, incomingId, nominalFadeMs))

    fun cachedTriggerRemainingMs(outgoingId: String, incomingId: String, nominalFadeMs: Long): Long? =
        cache.get(key(outgoingId, incomingId, nominalFadeMs))

    suspend fun analyzeAndCache(
        context: Context,
        outgoingId: String,
        incomingId: String,
        outgoingDurationMs: Long,
        nominalFadeMs: Long
    ): Long? = withContext(Dispatchers.IO) {
        val k = key(outgoingId, incomingId, nominalFadeMs)
        cache.get(k)?.let { return@withContext it }

        val outSource = resolveLocalSource(outgoingId) ?: return@withContext null
        val inSource = resolveLocalSource(incomingId)
        val mult = if (inSource == null) 1f else AutoMixCamelotClassifier.evaluateCompatibility(
            keyAt(context, outSource, (outgoingDurationMs - KEY_WINDOW_MS).coerceAtLeast(0L)),
            keyAt(context, inSource, 0L)
        ).allowedDurationMultiplier
        harmonic.put(k, mult)
        val harmonicFadeMs = (nominalFadeMs * mult).toLong()
        val outStartMs = (outgoingDurationMs - BeatGridAnalyzer.OUTRO_SCAN_MS).coerceAtLeast(0L)
        val outEnvelope = decodeOnsetEnvelope(
            context = context,
            source = outSource,
            startUs = outStartMs * 1000L,
            durationMs = BeatGridAnalyzer.OUTRO_SCAN_MS
        )
        if (outEnvelope.isEmpty()) return@withContext null

        val outGrid = BeatGridAnalyzer.estimateBeatGrid(
            onsetEnvelope = outEnvelope,
            frameRateHz = BeatGridAnalyzer.FRAME_RATE_HZ,
            windowOffsetMs = outStartMs
        )

        val inGrid = if (inSource != null) {
            val inEnv = decodeOnsetEnvelope(
                context = context,
                source = inSource,
                startUs = 0L,
                durationMs = BeatGridAnalyzer.INTRO_SCAN_MS
            )
            if (inEnv.isNotEmpty()) BeatGridAnalyzer.estimateBeatGrid(inEnv) else null
        } else null

        val plan = BeatGridAnalyzer.matchCrossfadeTrigger(
            outgoingDurationMs = outgoingDurationMs,
            nominalFadeMs = harmonicFadeMs,
            outgoingGrid = outGrid,
            incomingGrid = inGrid
        )
        cache.put(k, plan.matchedTriggerRemainingMs)
        plan.matchedTriggerRemainingMs
    }

    /** Key of a 20 s window via the Krumhansl-Kessler chromagram; UNKNOWN when it can't be decoded. */
    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun keyAt(context: Context, source: LocalSource, fromMs: Long): CamelotKey = runCatching {
        val (factory, uri) = when (source) {
            is LocalSource.DiskFile -> FileDataSource.Factory() to Uri.fromFile(source.file)
            is LocalSource.ContentUri -> DefaultDataSource.Factory(context) to source.uri
        }
        PcmWindowDecoder(AnalysisInput(factory, DataSpec(uri))).use { decoder ->
            decoder.decode(fromMs, KEY_WINDOW_MS)?.let { TrackAnalyzer.analyze(it.pcm, it.sampleRate, it.startMs).camelotKey }
        }
    }.getOrNull().let(AutoMixCamelotClassifier::parseToCamelotKey)

    private fun key(outId: String, inId: String, nominalFadeMs: Long): String =
        "$outId->$inId:$nominalFadeMs"

    private sealed class LocalSource {
        data class DiskFile(val file: File) : LocalSource()
        data class ContentUri(val uri: Uri) : LocalSource()
    }

    private fun resolveLocalSource(trackId: String): LocalSource? {
        com.example.download.TrackDownloads.fileFor(trackId)?.takeIf { it.isFile }?.let {
            return LocalSource.DiskFile(it)
        }
        com.example.data.local.LocalMusic.uriFor(trackId)?.let {
            return LocalSource.ContentUri(it)
        }
        return null
    }

    private fun decodeOnsetEnvelope(
        context: Context,
        source: LocalSource,
        startUs: Long,
        durationMs: Long
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            when (source) {
                is LocalSource.DiskFile -> extractor.setDataSource(source.file.absolutePath)
                is LocalSource.ContentUri -> extractor.setDataSource(context, source.uri, null)
            }
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = fmt
                    break
                }
            }
            val fmt = format ?: return FloatArray(0)
            extractor.selectTrack(audioTrackIndex)
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            var sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2
            var pcmEncoding = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT
            var hopSamples = (sampleRate / BeatGridAnalyzer.FRAME_RATE_HZ).coerceAtLeast(1)
            val maxFrames = ((durationMs / 1000f) * BeatGridAnalyzer.FRAME_RATE_HZ).roundToInt().coerceIn(50, 1200)

            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(fmt, null, null, 0)
                start()
            }

            val energyFrames = ArrayList<Float>(maxFrames)
            var accumSq = 0.0
            var accumSamples = 0
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            val deadlineNs = System.nanoTime() + 2_200_000_000L

            while (!outputDone && energyFrames.size < maxFrames && System.nanoTime() < deadlineNs) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)
                        if (buf != null) {
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 4_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val changed = codec.outputFormat
                    if (changed.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = changed.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        hopSamples = (sampleRate / BeatGridAnalyzer.FRAME_RATE_HZ).coerceAtLeast(1)
                    }
                    if (changed.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = changed.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    pcmEncoding = if (changed.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        changed.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else AudioFormat.ENCODING_PCM_16BIT
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val ordered = outBuf.duplicate().order(ByteOrder.nativeOrder())
                        val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                        val bytesPerSample = if (isFloat) 4 else 2
                        val frameBytes = channels * bytesPerSample
                        val framesInBuf = if (frameBytes > 0) info.size / frameBytes else 0
                        val base = info.offset
                        for (f in 0 until framesInBuf) {
                            if (energyFrames.size >= maxFrames) break
                            var mono = 0.0
                            for (c in 0 until channels) {
                                val byteOffset = base + (f * channels + c) * bytesPerSample
                                mono += if (isFloat) {
                                    ordered.getFloat(byteOffset).toDouble().coerceIn(-1.0, 1.0)
                                } else {
                                    ordered.getShort(byteOffset).toDouble() / 32768.0
                                }
                            }
                            mono /= channels
                            accumSq += mono * mono
                            accumSamples++
                            if (accumSamples >= hopSamples) {
                                energyFrames += sqrt((accumSq / accumSamples).toFloat())
                                accumSq = 0.0
                                accumSamples = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                }
            }

            if (energyFrames.size < 4) return FloatArray(0)
            val onset = FloatArray(energyFrames.size)
            var peak = 0f
            for (i in 1 until energyFrames.size) {
                val d = (energyFrames[i] - energyFrames[i - 1]).coerceAtLeast(0f)
                onset[i] = d
                if (d > peak) peak = d
            }
            if (peak > 1e-6f) {
                for (i in onset.indices) onset[i] /= peak
            }
            onset
        } catch (_: Throwable) {
            FloatArray(0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
