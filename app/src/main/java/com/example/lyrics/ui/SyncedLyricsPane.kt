package com.example.lyrics.ui

import com.example.ui.theme.playerInk
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import android.os.Build
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.data.model.PlaybackState
import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsSyncMode
import com.example.lyrics.engine.LyricsSyncQuality
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.engine.LyricsRomanizer
import com.example.lyrics.engine.SyncClock
import com.example.lyrics.engine.asLineLevel
import com.example.lyrics.model.SyncedLyrics
import com.example.player.runCatchingCancellable
import com.example.ui.components.rememberIsResumed
import com.example.ui.theme.rememberDeviceCapabilities
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Synced lyrics matched to Apple Music / AMLyrics:
 * - Per-frame clock from [SyncClock] (paused on `ON_STOP` or when [active] is false).
 * - Optional [livePlayback] StateFlow feeds position updates inside a [LaunchedEffect] so
 *   parent screens (`NowPlayingSheet`, `TheaterModeScreen`) never recompose on 100ms ticks.
 * - Depth-of-field `RenderEffect` blur is automatically gated by [rememberDeviceCapabilities] so
 *   low-RAM / pre-Android 12 devices use zero-cost alpha falloff instead of per-line blurs.
 * - Auto-scrolling uses critically-damped spring physics and yields immediately on pointer-down
 *   without ever fighting manual touch gestures.
 */
/**
 * The lines exactly as [SyncedLyricsPane] lays them out (same list, same indices): romanised, normalised / reduced to
 * line level, with instrumental breaks as blank-text lines. Selections made in the pane index into THIS list, so the
 * share card is built from it too (the raw provider lines have different indices after normalisation).
 */
fun paneLyrics(lyrics: SyncedLyrics, romanize: Boolean, animationStyle: Int): SyncedLyrics {
    // Line-synced lyrics have no real word timings, so they light up per line; the chosen style still drives the motion.
    val lineOnly = animationStyle == 2 || LyricsSyncQuality.modeOf(lyrics) != LyricsSyncMode.WORD
    val base = if (romanize) LyricsRomanizer.apply(lyrics) else lyrics
    return when {
        lineOnly -> base.asLineLevel()
        base.lines.any { it.kind != "break" && it.words.isEmpty() && it.text.isNotBlank() } ->
            // A file with real word timings can still have a few lines that carry only a line stamp. The normalizer
            // guesses words for those (so line ends / breaks stay right), but guessed words are never animated as if
            // they were sung: such lines are shown line-level (whole line lights up), the rest keep the word fill.
            LyricsNormalizer.normalize(base).let { n ->
                n.copy(lines = n.lines.map { if (it.wordsEstimated) it.asLineLevel() else it })
            }
        else -> base
    }
}

@Composable
fun SyncedLyricsPane(
    lyrics: SyncedLyrics,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    source: String,
    fontScale: Float = 1f,
    timeOffsetMs: Long = 0L,
    playbackRate: Float = 1f,
    useBoldFonts: Boolean = true,
    accentColor: Color = Color(0xFFFF0000),
    flowColor: Color = playerInk,
    onSeek: ((Long) -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedIndices: Set<Int> = emptySet(),
    onToggleLine: (Int) -> Unit = {},
    /** Long press on a line (not while selecting): index into [paneLyrics]. Null disables the gesture. */
    onLongPressLine: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    animationStyle: Int = 0,
    romanize: Boolean = false,
    translations: List<String>? = null,
    minFontDp: Float = 27.2f,
    maxFontDp: Float = 43.2f,
    sidePaddingDp: Float = 20f,
    anchorFraction: Float = 0.22f,
    /** > 0: the active line sits this many dp below the top instead of [anchorFraction] of the height. */
    anchorDp: Float = 0f,
    /** Keeps the line that was just sung visible (dim, blurred) right above the sung line instead of scrolling it off. */
    keepPrevLine: Boolean = false,
    bottomPaddingFraction: Float = 0.55f,
    depthBlurPerLine: Float = 0.55f,
    maxBlurLines: Int = 6,
    inactiveAlpha: Float = 0.40f,
    fadeWithDistance: Boolean = false,
    onUserScroll: () -> Unit = {},
    /** Vertical drag delta of every user scroll (> 0 = finger moving down, towards earlier lines). */
    onUserScrollDelta: (Float) -> Unit = {},
    livePlayback: StateFlow<PlaybackState>? = null,
    active: Boolean = true
) {
    activeLyricsStylePreset = com.example.ui.theme.LocalLyricsTextStyle.current
    val caps = rememberDeviceCapabilities()
    val anchorScale = androidx.compose.ui.platform.LocalDensity.current.density
    fun anchorOf(viewport: Number): Float = if (anchorDp > 0f) anchorDp * anchorScale else viewport.toFloat() * anchorFraction
    val isResumed = rememberIsResumed()
    val effectiveBlurSupported = caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val syncMode = remember(lyrics) { LyricsSyncQuality.modeOf(lyrics) }
    @Suppress("NAME_SHADOWING")
    val lyrics = remember(lyrics, romanize, animationStyle) { paneLyrics(lyrics, romanize, animationStyle) }
    val syncClock = remember { SyncClock() }
    val engine = remember { LyricsEngine() }
    // Apple Music style cascade: when the sung line changes the list jumps there at once and every line springs into
    // place with a small delay that grows with its distance below the sung line (see LyricsFlow).
    val flow = remember(lyrics) { LyricsFlow(lyrics.lines.size) }
    val listState = rememberLazyListState()
    val config = LocalConfiguration.current

    var currentTimeSec by remember { mutableFloatStateOf(0f) }
    var userScrollHoldUntil by remember { mutableLongStateOf(0L) }
    var isUserTouching by remember { mutableStateOf(false) }
    var userTouchEpoch by remember { mutableIntStateOf(0) }
    // True from the first touch / scroll until the hold after it runs out. While true the depth-of-field blur is off
    // (Apple Music shows every line sharp while you scroll) and fades back in once the lyrics follow the song again.
    var browsing by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val initialPosMs = livePlayback?.value?.positionMs ?: positionMs
    var lastObservedPosMs by remember(lyrics) { mutableLongStateOf(initialPosMs) }
    var smoothSeekSnapPending by remember(lyrics) { mutableStateOf(false) }
    // The frame loop below restarts on every touch. Without this it forgot the list was already positioned and,
    // when the 3 s hold after a manual scroll ran out, SNAPPED to the sung line instead of gliding back to it.
    val placedBefore = remember(lyrics) { BooleanArray(1) }

    val fontDp = (config.screenWidthDp * 0.054f).coerceIn(minFontDp, maxFontDp) * fontScale
    val sidePad = sidePaddingDp
    val bottomPad = config.screenHeightDp * bottomPaddingFraction
    // height of the line above the sung one, remembered so the anchor stays right when that line is not laid out (far seek)
    val prevLineH = remember(lyrics) { floatArrayOf(0f) }
    fun anchorFor(info: androidx.compose.foundation.lazy.LazyListLayoutInfo, cur: Int): Float {
        info.visibleItemsInfo.firstOrNull { it.index == cur - 1 }?.let { prevLineH[0] = it.size.toFloat() }
        val fallback = fontDp * anchorScale * 2.4f
        return anchorWithPrev(anchorOf(info.viewportSize.height), if (prevLineH[0] > 0f) prevLineH[0] else fallback, fontDp * 0.1f * anchorScale, cur, keepPrevLine)
    }

    if (syncMode == LyricsSyncMode.NONE) {
        PlainLyricsList(
            lines = remember(lyrics) { lyrics.lines.map { it.text } },
            fontDp = fontDp,
            useBoldFonts = useBoldFonts,
            sidePadDp = sidePad,
            accentColor = accentColor,
            selectionMode = selectionMode,
            selectedIndices = selectedIndices,
            onToggleLine = onToggleLine,
            onUserScroll = onUserScroll,
            onUserScrollDelta = onUserScrollDelta,
            modifier = modifier
        )
        return
    }

    val latestPositionMs by rememberUpdatedState(livePlayback?.value?.positionMs ?: positionMs)
    val latestOffsetMs by rememberUpdatedState(timeOffsetMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestRate by rememberUpdatedState(playbackRate)
    var resumeEpoch by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        syncClock.reset()
        syncClock.update(
            ((latestPositionMs + latestOffsetMs).coerceAtLeast(0L)) / 1000f, latestPlaying, latestRate
        )
        userScrollHoldUntil = 0L
        smoothSeekSnapPending = false
        placedBefore[0] = false // coming back to the screen: place the sung line directly, no long glide
        currentTimeSec = syncClock.currentTime()
        resumeEpoch++
    }

    // Feed position ticks directly from livePlayback (or fallback positionMs prop) without recomposing parents.
    LaunchedEffect(lyrics, livePlayback, timeOffsetMs, isPlaying, playbackRate) {
        fun onPos(posMs: Long) {
            if (abs(posMs - lastObservedPosMs) > 900L) {
                userScrollHoldUntil = 0L
                smoothSeekSnapPending = true
            }
            lastObservedPosMs = posMs
            syncClock.update(((posMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) currentTimeSec = syncClock.currentTime()
        }
        if (livePlayback != null) {
            livePlayback.collect { state -> onPos(state.positionMs) }
        } else {
            onPos(positionMs)
        }
    }

    if (livePlayback == null) {
        LaunchedEffect(positionMs) {
            if (abs(positionMs - lastObservedPosMs) > 900L) {
                userScrollHoldUntil = 0L
                smoothSeekSnapPending = true
            }
            lastObservedPosMs = positionMs
            syncClock.update(((positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) currentTimeSec = syncClock.currentTime()
        }
    }

    /** Brings line [cur] to the anchor: instant pre-jump when far away, smooth spring glide when near. */
    suspend fun glideTo(cur: Int, snapIfFar: Boolean = true) {
        if (isUserTouching || listState.isScrollInProgress || System.currentTimeMillis() < userScrollHoldUntil) return
        val info = listState.layoutInfo
        val viewport = info.viewportSize.height
        if (viewport <= 0 || cur < 0) return
        val anchor = anchorFor(info, cur).toInt()
        val firstVis = info.visibleItemsInfo.firstOrNull()?.index ?: cur
        if (snapIfFar && abs(cur - firstVis) > 22) {
            val preAnchor = if (cur > firstVis) (cur - 4).coerceAtLeast(0) else (cur + 4).coerceAtMost(lyrics.lines.lastIndex)
            runCatchingCancellable { listState.scrollToItem(preAnchor, -anchor) }
        }
        if (!isUserTouching && System.currentTimeMillis() >= userScrollHoldUntil) {
            runCatchingCancellable { listState.animateScrollToItem(cur, -anchor) }
        }
    }

    LaunchedEffect(browsing) {
        if (!browsing) return@LaunchedEffect
        while (isUserTouching || listState.isScrollInProgress || System.currentTimeMillis() < userScrollHoldUntil) {
            delay(80)
        }
        browsing = false
    }

    // PAUSED: follow active line on seek/offset change without ticking CPU.
    LaunchedEffect(lyrics, isPlaying, selectionMode, userTouchEpoch) {
        if (isPlaying || lyrics.lines.isEmpty()) return@LaunchedEffect
        snapshotFlow { engine.currentIndex(lyrics.lines, currentTimeSec) }
            .collectLatest { cur ->
                if (cur < 0 || selectionMode || isUserTouching || System.currentTimeMillis() < userScrollHoldUntil) {
                    return@collectLatest
                }
                glideTo(cur)
                smoothSeekSnapPending = false
            }
    }

    // PLAYING: frame loop pauses cleanly on ON_STOP / occlusion and cancels auto-scroll the instant user touches.
    val frameRunning = isPlaying && active && isResumed
    LaunchedEffect(lyrics, frameRunning, resumeEpoch, animationStyle, userTouchEpoch) {
        if (lyrics.lines.isEmpty()) return@LaunchedEffect
        currentTimeSec = syncClock.currentTime()
        if (!frameRunning) {
            flow.reset()
            return@LaunchedEffect
        }
        var lastNanos = 0L
        var lastTickNanos = 0L
        var placed = placedBefore[0]
        var scrollVel = 0f
        var lastCur = -1
        // The glide (animateScrollToItem) runs in its own child job. Awaiting it inline stopped this loop, so
        // currentTimeSec, the word sweep and the cascade froze for the whole glide after every tap-to-seek.
        var glideJob: Job? = null
        fun launchGlide(target: Int) {
            glideJob?.cancel()
            glideJob = launch { glideTo(target) }
        }
        val tickNanos = when {
            // only low-memory phones are throttled; the Static style used to run at 30 fps and looked choppy
            caps.isLowRam -> 24_000_000L
            else -> 0L // Every Choreographer VSync frame (60/90/120fps wall-clock via SyncClock)
        }
        while (true) {
            var dt = 0f
            var nowTime = currentTimeSec
            var shouldTick = false
            withFrameNanos { nanos ->
                dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastNanos = nanos
                nowTime = syncClock.currentTime(nanos)
                flow.step(dt)
                if (lastTickNanos == 0L || nanos - lastTickNanos >= tickNanos) {
                    lastTickNanos = nanos
                    shouldTick = true
                }
            }
            // Commit currentTimeSec together with scrollBy + flow.kick in the same dispatcher pass to avoid 1-frame split flicker.
            if (shouldTick) currentTimeSec = nowTime
            val cur = engine.currentIndex(lyrics.lines, nowTime)
            if (selectionMode || cur < 0) continue
            val prevCur = lastCur
            if (cur != lastCur) lastCur = cur
            if (smoothSeekSnapPending) {
                smoothSeekSnapPending = false
                userScrollHoldUntil = 0L
                scrollVel = 0f
                launchGlide(cur)
                placed = true
                placedBefore[0] = true
                continue
            }
            if (glideJob?.isActive == true) {
                // a glide owns the scroll position; scrollBy here would cancel it half way
                scrollVel = 0f
                continue
            }
            if (isUserTouching || System.currentTimeMillis() < userScrollHoldUntil || listState.isScrollInProgress) {
                scrollVel = 0f
                continue
            }
            val info = listState.layoutInfo
            val viewport = info.viewportSize.height
            if (viewport <= 0) continue
            val anchor = anchorFor(info, cur)
            val item = info.visibleItemsInfo.firstOrNull { it.index == cur }
            if (item == null) {
                if (!placed) {
                    runCatchingCancellable { listState.scrollToItem(cur, -anchor.toInt()) }
                    placed = true
                    placedBefore[0] = true
                } else {
                    launchGlide(cur)
                }
            } else {
                val diff = item.offset - anchor
                if (!placed) {
                    runCatchingCancellable { listState.scrollToItem(cur, -anchor.toInt()) }
                    placed = true
                    placedBefore[0] = true
                } else if (abs(diff) > viewport * 1.6f) {
                    launchGlide(cur)
                } else if (prevCur >= 0 && cur - prevCur in 1..FLOW_MAX_STEP &&
                    abs(diff) > 2f && abs(diff) < viewport * 0.8f
                ) {
                    // Next line(s) became active: move the list there in ONE step and let every line spring into
                    // place, the lines below the sung one trailing a little behind (Apple Music's cascade).
                    val consumed = runCatchingCancellable { listState.scrollBy(diff) }.getOrNull() ?: 0f
                    if (consumed != 0f) flow.kick(consumed, cur)
                    scrollVel = 0f
                } else if (abs(diff) > 0.5f) {
                    // Critically damped spring physics for smooth, zero-overshoot active-line tracking.
                    val omega = if (animationStyle == 2) STATIC_SCROLL_OMEGA else WORD_SCROLL_OMEGA
                    // Apple-style spring (dampingRatio 0.82, stiffness 180); the static style keeps its calmer critical damping
                    // integrated in small slices: one big slice after a dropped frame made the spring overshoot and jerk
                    var remaining = dt
                    var step = 0f
                    while (remaining > 0f) {
                        val h = minOf(remaining, 1f / 240f)
                        val gap = diff - step
                        val acc = if (animationStyle == 2) omega * omega * gap - 2f * omega * scrollVel
                        else SPRING_STIFFNESS * gap - SPRING_DAMPING * scrollVel
                        scrollVel += acc * h
                        step += scrollVel * h
                        remaining -= h
                    }
                    val consumed = runCatchingCancellable { listState.scrollBy(step) }.getOrNull() ?: 0f
                    if (consumed == 0f) scrollVel = 0f
                } else {
                    scrollVel = 0f
                }
            }
        }
    }

    val lastStates = remember(lyrics) { arrayOfNulls<List<LyricsEngine.LineRenderState>>(1) }
    // Nothing in this pane's own composition reads the clock: each line watches its own entry below, so a frame only
    // recomposes the line(s) being sung instead of the whole list.
    val renderStates = remember(lyrics) {
        derivedStateOf {
            engine.computeState(lyrics, currentTimeSec, lastStates[0]).also { lastStates[0] = it }
        }
    }

    val latestOnUserScroll by rememberUpdatedState(onUserScroll)
    val latestOnDelta by rememberUpdatedState(onUserScrollDelta)
    val holdScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    userScrollHoldUntil = System.currentTimeMillis() + 3000L
                    if (!browsing) browsing = true
                    latestOnDelta(available.y)
                    latestOnUserScroll()
                }
                return Offset.Zero
            }
        }
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val topFadePx = with(density) { TOP_FADE_DP.dp.toPx() }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            // Lines used to be sliced in half by the top edge of the pane (a 2 % fade). Fade them out over ~64 dp
            // instead, like Apple Music, and keep a long soft fade at the bottom for the controls.
            .drawWithCache {
                val h = size.height.coerceAtLeast(1f)
                val top = (topFadePx / h).coerceIn(0.02f, 0.3f)
                val brush = Brush.verticalGradient(
                    0f to Color.Transparent, top to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = brush, blendMode = BlendMode.DstIn)
                }
            }
            // Yield immediately when the user touches the list so auto-scroll never fights the gesture.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    isUserTouching = true
                    userScrollHoldUntil = System.currentTimeMillis() + 3000L
                    userTouchEpoch++
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.none { it.pressed }) break
                    }
                    isUserTouching = false
                    userScrollHoldUntil = System.currentTimeMillis() + 3000L
                }
            }
            .nestedScroll(holdScroll),
        contentPadding = PaddingValues(
            start = sidePad.dp, end = sidePad.dp,
            top = TOP_FADE_DP.dp, bottom = bottomPad.dp
        ),
        verticalArrangement = Arrangement.spacedBy((fontDp * 0.1f).dp)
    ) {
        itemsIndexed(
            items = lyrics.lines,
            key = { i, line -> "${i}_${line.t}_${line.kind}" },
            contentType = { _, line -> if (line.kind == "break") "break" else "lyric" }
        ) { lineIndex, line ->
            // idle lines get the same instance back from the engine, so they are skipped
            val lineState by remember(renderStates, lineIndex) {
                derivedStateOf { renderStates.value[lineIndex.coerceAtMost(renderStates.value.lastIndex)] }
            }
            val startShare: () -> Unit = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                userScrollHoldUntil = 0L
                onLongPressLine?.invoke(lineIndex)
            }
            val longPress: (() -> Unit)? =
                if (!selectionMode && onLongPressLine != null && line.kind != "break" &&
                    line.text.isNotBlank()
                ) startShare else null
            val seekTo: () -> Unit = {
                if (selectionMode) {
                    onToggleLine(lineIndex)
                } else {
                    userScrollHoldUntil = 0L
                    // Move the clock and the list now instead of waiting for the player's position round trip.
                    syncClock.seekTo(line.t)
                    currentTimeSec = syncClock.currentTime()
                    lastObservedPosMs = ((line.t * 1000f).toLong() - timeOffsetMs).coerceAtLeast(0L)
                    smoothSeekSnapPending = true
                    onSeek?.invoke((line.t * 1000f).toLong().coerceAtLeast(0L))
                }
            }
            val flowSlot = flow.slot(lineIndex)
            if (line.kind == "break") {
                InstrumentalBreakDots(
                    progress = lineState.breakProgress,
                    isActive = lineState.isActive,
                    isEnding = lineState.breakEnding,
                    fontSize = fontDp.dp,
                    modifier = Modifier.graphicsLayer { translationY = flowSlot.offset.floatValue }
                )
            } else {
                LyricLine(
                    lineState = lineState,
                    hasDuet = lyrics.hasDuet,
                    fontDp = fontDp,
                    useBoldFonts = useBoldFonts,
                    onClick = seekTo,
                    onLongClick = longPress,
                    browsing = browsing,
                    selectionMode = selectionMode,
                    selected = lineIndex in selectedIndices,
                    accentColor = accentColor,
                    flowColor = flowColor,
                    animation = animationStyle,
                    translation = translations?.getOrNull(lineIndex).orEmpty(),
                    blurPerLine = depthBlurPerLine,
                    maxBlurLines = maxBlurLines,
                    inactiveAlpha = inactiveAlpha,
                    pastAlpha = if (keepPrevLine) inactiveAlpha else PAST_ALPHA,
                    fadeWithDistance = fadeWithDistance,
                    blurSupported = effectiveBlurSupported,
                    flowSlot = flowSlot,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private class BlurCache {
    private var radius = 0
    private var cached: androidx.compose.ui.graphics.RenderEffect? = null

    fun effect(px: Float): androidx.compose.ui.graphics.RenderEffect? {
        // 2 px steps: half as many blur effects rebuilt while a line eases in or out of focus
        val next = (px / 2f).roundToInt() * 2
        if (next != radius) {
            radius = next
            cached = if (next > 0) BlurEffect(next.toFloat(), next.toFloat(), TileMode.Decal) else null
        }
        return cached
    }
}

@Composable
private fun LyricLine(
    lineState: LyricsEngine.LineRenderState,
    hasDuet: Boolean,
    fontDp: Float,
    useBoldFonts: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    browsing: Boolean = false,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    accentColor: Color = Color(0xFFFF0000),
    flowColor: Color = playerInk,
    animation: Int = 0,
    translation: String = "",
    blurPerLine: Float = 0.55f,
    maxBlurLines: Int = 6,
    inactiveAlpha: Float = 0.40f,
    pastAlpha: Float = PAST_ALPHA,
    fadeWithDistance: Boolean = false,
    blurSupported: Boolean = true,
    flowSlot: FlowSlot? = null,
    modifier: Modifier = Modifier
) {
    val line = lineState.line
    val right = hasDuet && line.agent != 0
    val active = lineState.isActive
    val static = animation == 2
    val clampedDist = lineState.distanceFromActive.coerceIn(0, maxBlurLines)

    val scale by animateFloatAsState(
        targetValue = if (active || lineState.bgActive || selectionMode) 1f else 0.95f,
        animationSpec = if (static) tween(520, easing = StaticGlideEasing)
        else tween(600, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)), // no overshoot: a bounce on every new line read as jitter
        label = "line_scale"
    )
    // A line that has already been sung stays white and sharp; only the lines still to come are softened by distance.
    val past = lineState.isPast && !active && !lineState.bgActive
    val targetBlur = if (!blurSupported || active || lineState.bgActive || selectionMode || browsing) 0.dp
    else (clampedDist * blurPerLine).dp
    val blurDp by animateDpAsState(
        targetValue = targetBlur,
        // sharpen quickly when the finger lands, soften back slowly once the lyrics follow the song again
        animationSpec = if (targetBlur == 0.dp) tween(220, easing = FastOutSlowInEasing)
        else tween(if (static) 560 else 650, easing = StaticGlideEasing),
        label = "line_depth_blur"
    )
    val depthAlpha by animateFloatAsState(
        targetValue = if (blurSupported || active || lineState.bgActive || selectionMode || browsing) {
            1f
        } else {
            (1f - clampedDist * 0.07f).coerceAtLeast(0.58f)
        },
        animationSpec = tween(500),
        label = "line_depth_alpha"
    )

    val colorDur = if (static) 420 else 500
    val idleAlpha = if (fadeWithDistance && !browsing) {
        (inactiveAlpha - (clampedDist - 1).coerceAtLeast(0) * 0.045f).coerceAtLeast(0.14f)
    } else inactiveAlpha
    // sung lines stay white (~81% in the reference), only the lines still to come are grey
    val restAlpha = if (past) pastAlpha else idleAlpha
    val onAlpha by animateFloatAsState(
        targetValue = when {
            selectionMode -> if (selected) 1f else 0.78f
            active -> 1f
            else -> restAlpha
        },
        animationSpec = if (static) tween(420, easing = StaticGlideEasing) else tween(if (active) 140 else colorDur),
        label = "line_on"
    )
    val offAlpha by animateFloatAsState(
        targetValue = when {
            selectionMode -> if (selected) 1f else 0.78f
            else -> if (active || lineState.bgActive) 0.44f else restAlpha
        },
        animationSpec = tween(colorDur),
        label = "line_off"
    )
    // Only the currently active flowing line takes the chosen lyrics color; past, future, and unsung words stay crisp white.
    val activeTint by animateColorAsState(
        targetValue = if (active && !selectionMode) flowColor else playerInk,
        animationSpec = tween(if (active) 160 else colorDur),
        label = "line_flow_tint"
    )
    val on = activeTint.copy(alpha = onAlpha)
    val off = playerInk.copy(alpha = offAlpha)

    // While picking lines every line becomes a soft card; the picked ones light up (like the reference video).
    val highlight by animateColorAsState(
        targetValue = when {
            selected -> playerInk.copy(alpha = 0.22f)
            selectionMode -> playerInk.copy(alpha = 0.07f)
            else -> Color.Transparent
        },
        animationSpec = tween(220),
        label = "line_selected"
    )
    val weight = if (useBoldFonts) FontWeight.ExtraBold else FontWeight.Bold
    val fontSize = fontDp.sp
    val bgSize = (fontDp * 0.62f).sp

    // A new BlurEffect object makes the GPU blur the line again. The layer block below re-runs on every frame of the
    // scroll cascade, so keep one effect per whole-pixel radius and hand the same instance back.
    val blurCache = remember { BlurCache() }

    Box(
        modifier = modifier,
        contentAlignment = if (right) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (hasDuet) 0.82f else 0.92f)
                // Apply blur via renderEffect inside ONE permanent graphicsLayer so toggling blur never recreates a RenderNode.
                .graphicsLayer {
                    val blurPx = if (blurSupported) blurDp.value * density else 0f
                    renderEffect = blurCache.effect(blurPx)
                    clip = false
                    scaleX = scale
                    scaleY = scale
                    alpha = depthAlpha
                    transformOrigin = TransformOrigin(if (right) 1f else 0f, 0.6f)
                    translationY = flowSlot?.offset?.floatValue ?: 0f
                }
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .background(highlight, RoundedCornerShape(18.dp))
                .padding(horizontal = if (selectionMode) 14.dp else 0.dp, vertical = (fontDp * 0.3f).dp),
            horizontalAlignment = if (right) Alignment.End else Alignment.Start
        ) {
            if (line.words.isNotEmpty()) {
                AnimatedWordLine(
                    words = line.words,
                    wordStates = lineState.wordStates,
                    isDuetRight = right,
                    fontSize = fontSize,
                    onColor = on,
                    offColor = off,
                    fontWeight = weight,
                    animation = animation
                )
            } else {
                Text(
                    text = line.text,
                    style = lyricTextStyle(line.text, fontSize, weight),
                    color = on,
                    textAlign = if (right) TextAlign.End else TextAlign.Start
                )
            }

            if (translation.isNotBlank()) {
                Text(
                    text = translation,
                    style = lyricTextStyle(translation, (fontDp * 0.5f).sp, FontWeight.SemiBold, tracking = 0f),
                    color = playerInk.copy(alpha = if (active) 0.78f else 0.5f),
                    textAlign = if (right) TextAlign.End else TextAlign.Start,
                    modifier = Modifier.padding(top = (fontDp * 0.06f).dp)
                )
            }

            line.bg?.takeIf { it.isNotEmpty() }?.let { bgLines ->
                // Background vocals (the small "(ooh)" line): the row opens with a soft spring, and the text itself
                // fades up and settles from a slightly smaller size, like Apple Music. On exit it tucks away again.
                val bgReveal by animateFloatAsState(
                    targetValue = if (lineState.bgActive) 1f else 0f,
                    animationSpec = tween(if (lineState.bgActive) 560 else 340, easing = StaticGlideEasing),
                    label = "bg_reveal"
                )
                AnimatedVisibility(
                    visible = lineState.bgActive,
                    enter = expandVertically(
                        animationSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.9f, stiffness = 260f,
                            visibilityThreshold = androidx.compose.ui.unit.IntSize.VisibilityThreshold
                        ),
                        expandFrom = Alignment.Top
                    ) + fadeIn(tween(300)),
                    exit = shrinkVertically(
                        animationSpec = tween(380, easing = StaticGlideEasing),
                        shrinkTowards = Alignment.Top
                    ) + fadeOut(tween(220))
                ) {
                    Column(
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = bgReveal
                                val s = 0.9f + 0.1f * bgReveal
                                scaleX = s
                                scaleY = s
                                translationY = (1f - bgReveal) * -6f * density
                                transformOrigin = TransformOrigin(if (right) 1f else 0f, 0f)
                            }
                            .padding(top = (fontDp * 0.6f * 0.1f).dp),
                        horizontalAlignment = if (right) Alignment.End else Alignment.Start
                    ) {
                        bgLines.forEachIndexed { i, bg ->
                            if (bg.words.isNotEmpty()) {
                                AnimatedWordLine(
                                    words = bg.words,
                                    wordStates = lineState.bgWordStates.getOrElse(i) { emptyList() },
                                    isDuetRight = right,
                                    fontSize = bgSize,
                                    onColor = playerInk.copy(alpha = 0.92f),
                                    offColor = playerInk.copy(alpha = 0.42f),
                                    fontWeight = FontWeight.SemiBold,
                                    tracking = 0f,
                                    animation = animation,
                                    background = true
                                )
                            } else if (bg.text.isNotBlank()) {
                                Text(
                                    text = bg.text,
                                    style = lyricTextStyle(bg.text, bgSize, FontWeight.SemiBold, tracking = 0f),
                                    color = playerInk.copy(alpha = 0.72f),
                                    textAlign = if (right) TextAlign.End else TextAlign.Start
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val StaticGlideEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val TOP_FADE_DP = 24
/** Where the sung line sits: [base], plus room for the line above it (and the gap between them) when that line is kept on screen. */
internal fun anchorWithPrev(base: Float, prevH: Float, gap: Float, cur: Int, keepPrev: Boolean): Float =
    if (keepPrev && cur > 0) base + prevH + gap else base

private const val PAST_ALPHA = 0.81f
private const val FLOW_MAX_STEP = 3
private const val SPRING_STIFFNESS = 180f
private const val SPRING_DAMPING = 24.7f // 2 * 0.92 * sqrt(180): settles with almost no bounce
private const val STATIC_SCROLL_OMEGA = 9f
private const val WORD_SCROLL_OMEGA = 7.5f

@Composable
private fun PlainLyricsList(
    lines: List<String>,
    fontDp: Float,
    useBoldFonts: Boolean,
    sidePadDp: Float,
    accentColor: Color,
    selectionMode: Boolean,
    selectedIndices: Set<Int>,
    onToggleLine: (Int) -> Unit,
    onUserScroll: () -> Unit,
    onUserScrollDelta: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val latestOnUserScroll by rememberUpdatedState(onUserScroll)
    val latestOnDelta by rememberUpdatedState(onUserScrollDelta)
    val tellScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    latestOnDelta(available.y)
                    latestOnUserScroll()
                }
                return Offset.Zero
            }
        }
    }
    val weight = if (useBoldFonts) FontWeight.ExtraBold else FontWeight.Bold
    LazyColumn(
        modifier = modifier.fillMaxSize().nestedScroll(tellScroll),
        contentPadding = PaddingValues(start = sidePadDp.dp, end = sidePadDp.dp, top = 50.dp, bottom = 50.dp),
        verticalArrangement = Arrangement.spacedBy((fontDp * 0.35f).dp)
    ) {
        itemsIndexed(
            items = lines,
            key = { i, _ -> i },
            contentType = { _, _ -> "plain_lyric" }
        ) { i, text ->
            val picked = i in selectedIndices
            Text(
                text = text,
                style = lyricTextStyle(text, fontDp.sp, weight),
                color = if (selectionMode && !picked) playerInk.copy(alpha = 0.78f) else playerInk,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (selectionMode && text.isNotBlank()) {
                            Modifier
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onToggleLine(i) }
                                .background(
                                    if (picked) accentColor.copy(alpha = 0.30f) else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        } else Modifier
                    )
            )
        }
    }
}


/** Per line animation state of the cascade: how many px the line is still displaced from its final position. */
internal class FlowSlot {
    val offset = androidx.compose.runtime.mutableFloatStateOf(0f)
    var velocity = 0f
    var delayLeft = 0f
}

/**
 * Apple Music's lyric scroll is not one block gliding up: the list jumps to the new line and every line springs into
 * place, the lines below the sung one starting a few tens of ms later each, so the page "pours" upward.
 * [kick] is called right after the list was scrolled by [delta] px in one step; each line then starts [delta] px away
 * from its final spot (so nothing visibly jumps) and [step] springs it back to 0 once its delay has run out.
 */
internal class LyricsFlow(lineCount: Int = 0) {
    private val slots = HashMap<Int, FlowSlot>(lineCount.coerceAtLeast(16)).apply {
        for (i in 0 until lineCount) put(i, FlowSlot())
    }

    fun slot(index: Int): FlowSlot = slots.getOrPut(index) { FlowSlot() }

    fun kick(delta: Float, cur: Int) {
        val maxKnown = slots.keys.maxOrNull() ?: cur
        val endIdx = maxOf(maxKnown, cur + MAX_RANK + 8)
        for (index in 0..endIdx) {
            val s = slots.getOrPut(index) { FlowSlot() }
            val rank = (index - cur).coerceIn(0, MAX_RANK)
            // Lines the sung one has already left (rank 0) move first; the rest trail by STEP_S per line.
            s.offset.floatValue = s.offset.floatValue + delta
            s.delayLeft = rank * STEP_S
            // keep the speed a line already has: back-to-back lines stay fluid instead of restarting from rest
        }
    }

    fun step(dt: Float) {
        for (s in slots.values) {
            var x = s.offset.floatValue
            var v = s.velocity
            if (x == 0f && v == 0f) continue
            if (s.delayLeft > 0f) {
                s.delayLeft -= dt
                continue
            }
            var rem = dt.coerceAtMost(0.1f)
            while (rem > 0f) {
                val h = if (rem < SUBSTEP) rem else SUBSTEP
                v += (-SPRING_K * x - SPRING_C * v) * h
                x += v * h
                rem -= h
            }
            if (kotlin.math.abs(x) < 0.4f && kotlin.math.abs(v) < 8f) {
                x = 0f
                v = 0f
            }
            s.velocity = v
            s.offset.floatValue = x
        }
    }

    fun reset() {
        for (s in slots.values) {
            if (s.offset.floatValue != 0f) s.offset.floatValue = 0f
            s.velocity = 0f
            s.delayLeft = 0f
        }
    }

    private companion object {
        const val MAX_RANK = 4
        const val STEP_S = 0.05f      // delay per line below the sung one (am-lyrics staggerStep)
        const val SUBSTEP = 0.004f
        const val SPRING_K = 100f     // am-lyrics default line spring: omega 10 rad/s, damping ratio 0.9
        const val SPRING_C = 18f
    }
}
