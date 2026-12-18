package com.example.lyrics.engine

import androidx.compose.runtime.Immutable
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord

/**
 * Core state machine that determines which line, word, and character is active
 * at any given playback time. Produces per-frame rendering state consumed by Compose UI.
 *
 * Key timing behaviors from the spec:
 * - Lookahead window starts 50ms early (t >= line.t - 0.05)
 * - Line lingers 250ms past end (t < line.e + 0.25)
 * - Short words (< 1.1s) → pop animation
 * - Long words (>= 1.1s, <= 16 graphemes) → per-letter wave + zoom
 */
class LyricsEngine {

    companion object {
        const val LOOKAHEAD_MS = 0.05f       // 50ms early activation
        const val LINGER_MS = 0.6f           // matches the word "live" window (500 ms) so the last word's pop / swell settles instead of being cut off
        const val SCROLL_HEADSTART_S = 0.1f   // am-lyrics SCROLL_HEADSTART_MS
        const val SCROLL_HOLD_MAX_S = 6f     // scroll waits until a line (and its backing vocal) is done; this only guards a bogus end time
        const val HOLD_MAX_S = 3.0f          // a sung line stays lit up to this long while waiting for the next
        const val LONG_WORD_THRESHOLD = 0.8f // seconds: Apple Music stretches (per-letter swell) every held word, not just very long ones
        const val MAX_LETTER_GRAPHEMES = 16
        const val POP_DURATION_MS = 320f
        const val POP_RISE_MS = 120f
        const val ZOOM_SETTLE_MS = 600f
        const val BG_EXPAND_MS = 450f
        const val BREAK_FADE_LEAD = 0.5f     // seconds before break ends

        // ---- motion curves, identical to the web app (amlyrics.js) ----
        private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v
        private fun easeOut(x: Float): Float { val c = 1f - clamp01(x); return 1f - c * c * c }
        private fun easeInOut(x: Float): Float {
            val v = clamp01(x)
            return if (v < 0.5f) 4f * v * v * v else { val k = -2f * v + 2f; 1f - k * k * k / 2f }
        }

        /**
         * Short-word pop, 0..1..0 over [POP_SECONDS] (~320 ms) from the word's start: a quick rise (~100 ms) and an
         * eased, overshoot-free settle (~220 ms). The renderer maps this to scaleX 1.035 / scaleY 1.12.
         * Neighbouring words overlap in this window, so a fast line reads as one continuous wave.
         */
        const val POP_SECONDS = 0.32f
        private const val POP_RISE = 0.10f
        fun popAt(u: Float): Float = when {
            u < 0f || u > POP_SECONDS -> 0f
            u < POP_RISE -> easeInOut(u / POP_RISE)
            else -> 1f - easeOut((u - POP_RISE) / (POP_SECONDS - POP_RISE))
        }

        /**
         * Held-note envelope (0..[ZOOM_PEAK]): a quick attack to 1 (the renderer's spring turns it into the pop), then a
         * slow stretch creep to [ZOOM_PEAK] for as long as the note is held, then a [ZOOM_RELEASE_S] release back to 0.
         * Drives scale, glow and letter spacing together, so the word blooms on entry and stays lit until it ends.
         */
        const val ZOOM_ATTACK_S = 0.12f
        const val ZOOM_RELEASE_S = 0.5f
        const val ZOOM_PEAK = 1.3f
        fun zoomAt(w: SyncedWord, t: Float): Float {
            val hold = (w.e - w.t).coerceAtLeast(0.05f)
            val u = ((t - w.t) / hold).coerceIn(0f, 1f)
            val held = (easeOut((t - w.t) / ZOOM_ATTACK_S) * (1f + (ZOOM_PEAK - 1f) * u))
            return if (t <= w.e) held else held * (1f - easeInOut((t - w.e) / ZOOM_RELEASE_S))
        }

        internal fun countGraphemes(text: String): Int {
            return try {
                val bi = java.text.BreakIterator.getCharacterInstance()
                bi.setText(text)
                var count = 0
                while (bi.next() != java.text.BreakIterator.DONE) count++
                count
            } catch (_: Exception) {
                text.length
            }
        }

        internal fun splitGraphemes(text: String): List<String> {
            return try {
                val bi = java.text.BreakIterator.getCharacterInstance()
                bi.setText(text)
                val result = mutableListOf<String>()
                var start = 0
                var end = bi.next()
                while (end != java.text.BreakIterator.DONE) {
                    result.add(text.substring(start, end))
                    start = end
                    end = bi.next()
                }
                result
            } catch (_: Exception) {
                text.map { it.toString() }
            }
        }

        // ---- am-lyrics (LyricMotion.ts / AmLyrics.ts) motion, ported 1:1 ----

        /** Critically damped unit step, omega = 2 pi / [response] (the web's `springProgress`). */
        fun springProgress(t: Float, response: Float): Float {
            if (t <= 0f) return 0f
            val phase = (2.0 * Math.PI * t / maxOf(0.001f, response)).toFloat()
            return 1f - (1f + phase) * kotlin.math.exp(-phase)
        }

        const val NORMAL_RISE_S = 2f
        const val NORMAL_RISE_DP = -2f    // --char-rise-y: every sung word settles 2 px higher

        /** Normal word rise 0..1: spring with stiffness 14, damping 7 (omega sqrt(14), c 3.5), 2 s. */
        fun riseProgress(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= NORMAL_RISE_S) return 1f
            val omega = kotlin.math.sqrt(14f - 3.5f * 3.5f)
            val x = kotlin.math.exp(-3.5f * t) * (kotlin.math.cos(omega * t) + 3.5f / omega * kotlin.math.sin(omega * t))
            return 1f - x
        }

        const val HELD_MIN_S = 1f
        const val HELD_MAX_GRAPHEMES = 7
        const val HELD_TAIL_CAP_S = 6f    // never keep a line's motion alive longer than this after it ended
        private const val PRE_WIPE_MAX_GAP_S = 0.18f
        private const val PRE_WIPE_HANDOFF_S = 0.1f

        /** One character of a held word: offsets are relative to the character's resting place. */
        @Immutable
        data class CharMotion(
            val dxEm: Float,     // spreads the letters apart from the word centre
            val dyDp: Float,     // negative = up
            val scale: Float,
            val glow: Float      // 0..0.4 opacity of a 0.3 em text-shadow
        )

        private fun heldSpanS(duration: Float, count: Int): Float {
            val hold = 2f * duration / count
            val response = minOf(3f, duration)
            return maxOf(hold + response * 2f, hold + 2.25f)
        }

        private fun charDelayS(duration: Float, count: Int): Float = minOf(duration / count * 0.4f, 0.4f)

        /** Held-word character motion: `getCharacterFrames` + `createWordGlowFrames`, sampled at [timeSec]. */
        fun charMotionAt(timeSec: Float, wordStart: Float, duration: Float, count: Int, index: Int): CharMotion {
            val hold = 2f * duration / count
            val response = minOf(3f, duration)
            val emphasis = (duration - 1f).coerceIn(0f, 1f)
            val t = timeSec - wordStart - (index + 1) * charDelayS(duration, count)
            val span = hold + response * 2f
            val risen = if (t >= span) 1f else springProgress(t, response)
            val env = if (t <= 0f || t >= span) 0f else springProgress(t, response) * (1f - springProgress(t - hold, response))
            // The glow is one animation per word (createWordGlowFrames(duration, duration, 0.4 * emphasis)): it starts with
            // the word, not with each letter, and holds for the whole word before it fades over 1.5 s.
            val glowPeak = 0.4f * emphasis
            val tg = timeSec - wordStart
            val gResponse = minOf(3f, maxOf(0.05f, duration))
            val glowSpan = maxOf(duration + gResponse * 2f, duration + 2.25f)
            val glow = when {
                glowPeak <= 0f || tg <= 0f || tg >= glowSpan -> 0f
                tg <= duration -> glowPeak * springProgress(tg, gResponse)
                else -> glowPeak * springProgress(duration, gResponse) * (1f - springProgress(tg - duration, 1.5f))
            }
            return CharMotion(
                dxEm = (index - (count - 1) / 2f) * 0.5f * 0.14f * emphasis * env,
                dyDp = 0.92f * NORMAL_RISE_DP * risen - 2f * emphasis * env,
                scale = 1f + 0.14f * emphasis * env,
                glow = glow
            )
        }

        /** Words the web gives per-character emphasis: main vocal, >= 1 s, at most 7 graphemes, no connected RTL script. */
        internal fun isHeldGroup(words: List<SyncedWord>, group: List<Int>, background: Boolean): Boolean {
            if (background) return false
            if (words[group.last()].e - words[group.first()].t < HELD_MIN_S) return false
            val text = group.joinToString("") { words[it].text }
            if (text.any { it.code in 0x0590..0x08FF || it.code in 0x3040..0x30FF || it.code in 0x3400..0x9FFF }) return false
            return countGraphemes(text.trim()) in 1..HELD_MAX_GRAPHEMES
        }

        /** When the last held-word spring of this line has settled (capped), or 0 if it has none. */
        internal fun heldMotionEnd(line: SyncedLine): Float {
            var end = 0f
            for (g in WordGroups.groups(line.words)) {
                if (!isHeldGroup(line.words, g, false)) continue
                val start = line.words[g.first()].t
                val d = line.words[g.last()].e - start
                val count = g.sumOf { countGraphemes(line.words[it].text) }
                val glowEnd = start + maxOf(d + minOf(3f, maxOf(0.05f, d)) * 2f, d + 2.25f)
                end = maxOf(end, minOf(maxOf(start + (count + 1) * charDelayS(d, count) + heldSpanS(d, count), glowEnd), line.e + HELD_TAIL_CAP_S))
            }
            return end
        }

        private fun applyMotion(words: List<SyncedWord>, states: List<WordRenderState>, timeSec: Float, background: Boolean): List<WordRenderState> {
            if (states.isEmpty() || states.size != words.size) return states
            val out = states.toMutableList()
            val groups = WordGroups.groups(words)
            groups.forEachIndexed { gi, g ->
                val start = words[g.first()].t
                val duration = words[g.last()].e - start
                val rise = riseProgress(timeSec - start)
                // pre-wipe: when the previous word ends <= 180 ms before this one, the soft edge starts entering a little early
                var pre = -1f
                if (gi > 0) {
                    val pg = groups[gi - 1]
                    val pStart = words[pg.first()].t
                    val pEnd = minOf(words[pg.last()].e, start)
                    if (pStart < start && pEnd > pStart && start - pEnd <= PRE_WIPE_MAX_GAP_S) {
                        val chars = g.sumOf { countGraphemes(words[it].text) }
                        val lead = ((64 + chars * 9) / 1000f).coerceIn(0.08f, 0.24f)
                        val epoch = maxOf(start - lead, pEnd - PRE_WIPE_HANDOFF_S)
                        if (epoch < start) pre = ((timeSec - epoch) / (start - epoch)).coerceIn(0f, 1f)
                    }
                }
                val held = isHeldGroup(words, g, background)
                val count = if (held) g.sumOf { countGraphemes(words[it].text) } else 0
                var next = 0
                for (i in g) {
                    var motion: List<CharMotion>? = null
                    if (held) {
                        val n = countGraphemes(words[i].text)
                        val first = next
                        motion = List(n) { k -> charMotionAt(timeSec, start, duration, count, first + k) }
                        next += n
                    }
                    out[i] = out[i].copy(isLongZoom = held, rise = rise, preWipe = pre, charMotion = motion)
                }
            }
            return out
        }
    }

    /**
     * The "current" line, as the web decides it: the last one that has started, looking ~120 ms ahead so the
     * scroll leads the voice slightly. Used for scroll position and the depth-of-field blur.
     */
    private fun lineTriggerStart(line: SyncedLine): Float =
        minOf(line.t, line.bg?.minOfOrNull { it.t } ?: line.t)

    /** am-lyrics: the scroll leads the voice by the gap before the line, 100..500 ms (iOS head start). */
    private fun scrollLookAhead(lines: List<SyncedLine>, i: Int): Float {
        val prev = lines.getOrNull(i - 1) ?: return SCROLL_HEADSTART_S
        return (lineTriggerStart(lines[i]) - prev.e).coerceIn(SCROLL_HEADSTART_S, 0.5f)
    }

    fun currentIndex(lines: List<SyncedLine>, timeSec: Float): Int {
        var lo = 0
        var hi = lines.lastIndex
        var cur = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lineTriggerStart(lines[mid]) <= timeSec + scrollLookAhead(lines, mid)) { cur = mid; lo = mid + 1 } else hi = mid - 1
        }
        // Hold the pane on a line until it has fully finished being sung before scrolling on. The cap stops a long
        // overlap (backing vocals, echoes) from freezing the scroll.
        while (cur > 0) {
            val prev = lines[cur - 1]
            if (prev.kind == "break" || lines[cur].kind == "break") break
            if (timeSec + SCROLL_HEADSTART_S >= prev.e || timeSec >= lineTriggerStart(lines[cur]) + SCROLL_HOLD_MAX_S) break
            cur--
        }
        return cur
    }

    /**
     * Per-frame rendering state for a single line.
     */
    @Immutable
    data class LineRenderState(
        val line: SyncedLine,
        val index: Int,
        val isActive: Boolean,
        val distanceFromActive: Int, // for depth-of-field blur
        val wordStates: List<WordRenderState>,
        val bgActive: Boolean = false,
        val bgProgress: Float = 0f, // 0..1 for grid expansion
        val bgWordStates: List<List<WordRenderState>> = emptyList(),
        val breakProgress: Float = 0f, // 0..1 for instrumental break dots
        val breakEnding: Boolean = false, // last 0.5 s of a break: dots swell and fade out
        /** True once the line has been sung and is no longer lit: the UI keeps these white, like Apple Music. */
        val isPast: Boolean = false
    )

    @Immutable
    data class WordRenderState(
        val word: SyncedWord,
        val fillProgress: Float,       // --f: 0..1 gradient sweep progress
        val isShortPop: Boolean,       // true if word duration < 1.1s
        val popProgress: Float,        // 0..1 through the pop curve
        val isLongZoom: Boolean,       // true if word duration >= 1.1s and <= 16 graphemes
        val zoomProgress: Float,       // 0..1 through the zoom swell
        val letterProgresses: List<Float>?, // per-letter fill for long words, null otherwise
        val isActive: Boolean,
        // web-exact motion values (see amlyrics.js `_paintWord`)
        val popAmp: Float = 0f,                 // 0..1: lift + scale of a short word
        val zoomAmp: Float = 0f,                // 0..1: swell + glow of a long word
        val rise: Float = 0f,                   // 0..1 spring of the normal word rise (2 px up)
        val preWipe: Float = -1f,               // 0..1 early soft-edge entry before the word starts; -1 = none
        val charMotion: List<CharMotion>? = null // held words: per-character motion (null = normal word)
    )

    /**
     * Compute the full rendering state for all lines at the given time.
     */
    fun computeState(lyrics: SyncedLyrics, timeSec: Float, previous: List<LineRenderState>? = null): List<LineRenderState> {
        val lines = lyrics.lines
        if (lines.isEmpty()) return emptyList()

        // Distance (for the depth-of-field blur) is measured from the web's "current" line
        val activeIndex = currentIndex(lines, timeSec)
        val prev = previous?.takeIf { it.size == lines.size }

        return List(lines.size) { i ->
            val line = lines[i]
            // Overlapping duet lines are highlighted together, like Apple Music.
            val isActive = isLineActive(line, timeSec) || isHeldLit(lines, i, timeSec)
            val distance = kotlin.math.abs(i - activeIndex)
            // Already sung (and not lit any more). Lines before the very first one never count.
            // The current line counts as sung once it has finished and nothing holds it lit (the LAST line of a song has no
            // next line to hand over to, and used to fall back to the dim idle colour instead of staying white).
            val isPast = !isActive && activeIndex >= 0 &&
                (i < activeIndex || (i == activeIndex && timeSec >= line.e))

            // A line that is idle now and was idle (same distance, no active background vocals) looks identical: reuse it.
            val hasLiveBg = line.bg?.any { bg ->
                timeSec >= bg.t - 0.35f && timeSec < bg.e + 0.7f
            } == true
            val before = prev?.get(i)
            if (!isActive && !hasLiveBg && !isMotionLive(line, timeSec) && before != null && !before.isActive && !before.bgActive &&
                before.distanceFromActive == distance && before.isPast == isPast
            ) {
                if (line.kind != "break") return@List before
                // an idle break is either "not reached" (0) or "over" (1): only reuse while that has not changed
                val settled = if (timeSec >= line.e) 1f else 0f
                if (before.breakProgress == settled) return@List before
            }

            if (line.kind == "break") {
                computeBreakState(line, i, timeSec, isActive, distance, isPast)
            } else {
                computeLineState(line, i, timeSec, isActive, hasLiveBg, distance, isPast)
            }
        }
    }

    /**
     * Returns the index of the currently active line, or -1 if none.
     */
    fun findActiveLine(lines: List<SyncedLine>, timeSec: Float): Int {
        for (i in lines.indices.reversed()) {
            val line = lines[i]
            if (line.kind == "break") {
                if (timeSec >= line.t && timeSec < line.e) return i
                continue
            }
            if (timeSec >= line.t - LOOKAHEAD_MS && timeSec < line.e + LINGER_MS) {
                return i
            }
        }
        return -1
    }

    /**
     * Apple Music keeps the line that was just sung lit until the next one starts. Without this every line went dim
     * the moment its last word ended (the linger is only 250 ms), so the whole pane pulsed between lines.
     * The hold is capped (HOLD_MAX_S) so a long instrumental gap still lets the line relax.
     */
    private fun isHeldLit(lines: List<SyncedLine>, i: Int, timeSec: Float): Boolean {
        val line = lines[i]
        if (line.kind == "break" || timeSec < line.e) return false
        val next = lines.getOrNull(i + 1) ?: return false
        if (next.kind == "break") return false
        return timeSec < next.t - LOOKAHEAD_MS && timeSec < line.e + HOLD_MAX_S
    }

    /** A held word's springs run on after its line stopped being lit, so the line keeps its motion state until they settle. */
    private fun isMotionLive(line: SyncedLine, timeSec: Float): Boolean =
        line.kind != "break" && timeSec >= line.t && timeSec <= line.e + HELD_TAIL_CAP_S && timeSec < heldMotionEnd(line)

    private fun isLineActive(line: SyncedLine, timeSec: Float): Boolean =
        if (line.kind == "break") timeSec >= line.t && timeSec < line.e
        else timeSec >= line.t - LOOKAHEAD_MS && timeSec < line.e + LINGER_MS

    private fun computeLineState(
        line: SyncedLine,
        index: Int,
        timeSec: Float,
        isActive: Boolean,
        hasLiveBg: Boolean,
        distance: Int,
        isPast: Boolean = false
    ): LineRenderState {
        // Background vocal expansion: can start slightly before main vocal (Apple Music pre-vocal cue)
        val bgActive = hasLiveBg && (isActive || (timeSec >= lineTriggerStart(line) - 0.35f && timeSec < line.e + LINGER_MS))
        // Per-word animation state is needed while main line OR background vocal is singing.
        val motionLive = isMotionLive(line, timeSec)
        val wordStates = if (isActive || bgActive || motionLive) {
            applyMotion(line.words, liftWordsAsUnits(line.words, line.words.map { computeWordState(it, timeSec) }, timeSec), timeSec, false)
        } else emptyList()
        val bgWordStates = if (isActive || bgActive) {
            line.bg.orEmpty().map { bg -> applyMotion(bg.words, liftWordsAsUnits(bg.words, bg.words.map { computeWordState(it, timeSec) }, timeSec), timeSec, true) }
        } else emptyList()
        val bgProgress = if (bgActive) {
            line.bg?.firstOrNull()?.let { bg ->
                val elapsed = timeSec - (bg.t - LOOKAHEAD_MS)
                (elapsed / (BG_EXPAND_MS / 1000f)).coerceIn(0f, 1f)
            } ?: 0f
        } else 0f

        return LineRenderState(
            line = line,
            index = index,
            isActive = isActive,
            distanceFromActive = distance,
            wordStates = wordStates,
            bgActive = bgActive,
            bgProgress = bgProgress,
            bgWordStates = bgWordStates,
            isPast = isPast
        )
    }

    /**
     * A multi-syllable word ("Hel-lo", "beau-ti-ful") should rise and settle as ONE word, driven by the word's own
     * start and length, not pop once per syllable (which jitters). The fill sweep stays per syllable; only the
     * pop / lift of the short syllables is shared across the word. Held notes keep their own per-letter motion.
     */
    private fun liftWordsAsUnits(
        words: List<SyncedWord>,
        states: List<WordRenderState>,
        timeSec: Float
    ): List<WordRenderState> {
        if (words.size < 2 || states.size != words.size) return states
        val out = states.toMutableList()
        for (group in WordGroups.groups(words)) {
            if (group.size < 2) continue
            val start = words[group.first()].t
            val end = words[group.last()].e
            // live window of the whole word, like a single word: 30 ms before it starts .. 500 ms after it ends
            val live = timeSec >= start - 0.03f && timeSec <= end + 0.9f
            // longer words take proportionally longer to rise and settle (up to 2x)
            val stretch = ((end - start) / 0.6f).coerceIn(1f, 2f)
            val amp = if (live) popAt((timeSec - start) / stretch) else 0f
            for (i in group) {
                val st = out[i]
                if (!st.isLongZoom) out[i] = st.copy(popAmp = amp)
            }
        }
        return out
    }

    private fun computeWordState(word: SyncedWord, timeSec: Float): WordRenderState {
        val wordDuration = word.e - word.t
        val isActive = timeSec >= word.t && timeSec < word.e

        // Gradient fill progress (--f: 0..1)
        val fillProgress = if (timeSec < word.t) {
            0f
        } else if (timeSec >= word.e) {
            1f
        } else {
            ((timeSec - word.t) / wordDuration).coerceIn(0f, 1f)
        }

        val isShort = wordDuration < LONG_WORD_THRESHOLD

        // Short word pop: 0..1 across POP_DURATION_MS from the word start (rise, then settle).
        val sinceStartMs = (timeSec - word.t) * 1000f
        val popProgress = if (isShort && sinceStartMs >= 0f) {
            (sinceStartMs / POP_DURATION_MS).coerceIn(0f, 1f)
        } else 0f

        // ---- a word is "live" from 30 ms before it starts until 900 ms after it ends ----
        val mode = when {
            timeSec < word.t - 0.03f -> 0
            timeSec > word.e + 0.9f -> 2
            else -> 1
        }
        var webFill = if (mode == 2) 1f else 0f
        var webPop = 0f
        if (mode == 1) {
            webFill = ((timeSec - word.t) / (word.e - word.t).coerceAtLeast(0.08f)).coerceIn(0f, 1f)
            webPop = popAt(timeSec - word.t)
        }

        return WordRenderState(
            word = word,
            fillProgress = webFill,
            isShortPop = isShort,
            popProgress = popProgress,
            isLongZoom = false,
            zoomProgress = 0f,
            letterProgresses = null,
            isActive = isActive,
            popAmp = webPop
        )
    }

    private fun computeBreakState(
        line: SyncedLine,
        index: Int,
        timeSec: Float,
        isActive: Boolean,
        distance: Int,
        isPast: Boolean = false
    ): LineRenderState {
        val breakDuration = line.e - line.t
        val progress = if (isActive && breakDuration > 0f) {
            ((timeSec - line.t) / breakDuration).coerceIn(0f, 1f)
        } else if (timeSec >= line.e) 1f else 0f

        return LineRenderState(
            line = line,
            index = index,
            isActive = isActive,
            distanceFromActive = distance,
            wordStates = emptyList(),
            breakProgress = progress,
            breakEnding = isActive && (line.e - timeSec) < BREAK_FADE_LEAD,
            isPast = isPast
        )
    }

}
