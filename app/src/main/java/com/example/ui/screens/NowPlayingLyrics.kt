package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.LyricsNormalizer
import com.example.lyrics.engine.LyricsRomanizer
import com.example.lyrics.engine.SyncClock
import com.example.lyrics.ui.AnimatedWordLine
import com.example.lyrics.ui.LyricsLoadingSkeleton
import com.example.ui.theme.playerInk
import com.example.ui.theme.playerPaper
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive

@Composable
internal fun LyricsPane(
    lyricsState: LyricsState,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    isPlaying: Boolean = false,
    fontScale: Float = 1f,
    timeOffsetMs: Long = 0L,
    playbackRate: Float = 1f,
    useBoldFonts: Boolean = true,
    accentColor: Color = Color(0xFFFF0000),
    flowColor: Color = playerInk,
    track: TrackItem,
    showRotatingArtwork: Boolean = true,
    animationStyle: Int = 0,
    romanize: Boolean = false,
    translationsEnabled: Boolean = false,
    onSeek: ((Long) -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedIndices: Set<Int> = emptySet(),
    onToggleLine: (Int) -> Unit = {},
    onCancelSelection: () -> Unit = {},
    onConfirmSelection: () -> Unit = {},
    maxSelectable: Int = 6,
    /** Long press on a line: (index, fromSyncedPane). Synced lines index into paneLyrics(), plain ones into the raw text. */
    onLongPressLine: (Int, Boolean) -> Unit = { _, _ -> },
    /** Called when the finger scrolls the lyrics. */
    onUserScroll: () -> Unit = {},
    onUserScrollDelta: (Float) -> Unit = {},
    livePlayback: StateFlow<PlaybackState>? = null,
    active: Boolean = true
) {
    Box(
        // The page around it has a 20 dp side margin; the lyrics ignore it and use the full screen width, so the
        // text sits close to the screen edge instead of floating ~45 dp in.
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, c ->
                val extra = 40.dp.roundToPx()
                val w = c.maxWidth + extra
                val placeable = measurable.measure(c.copy(minWidth = w, maxWidth = w))
                layout(c.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
            },
        contentAlignment = Alignment.Center
    ) {
        // The fluid backdrop is drawn full-screen by the player root (see NowPlayingSheet), not inside this padded box.

        when (lyricsState) {
            is LyricsState.Idle, is LyricsState.Loading -> {
                LyricsLoadingSkeleton(accentColor = accentColor)
            }
            is LyricsState.Unavailable -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = null,
                        tint = Color(0xFFAAAAAA),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Lyrics not available for this track",
                        style = MaterialTheme.typography.titleMedium,
                        color = playerInk,
                        textAlign = TextAlign.Center
                    )
                }
            }
            is LyricsState.Loaded -> {
                val synced = lyricsState.synced
                // Lyrics whose timings cannot be followed at all stay plain, still text (no animation). Lyrics that can only
                // be followed line by line switch to the smooth Static animation inside SyncedLyricsPane.
                if (synced != null && synced.lines.isNotEmpty() &&
                    com.example.lyrics.engine.LyricsSyncQuality.modeOf(synced) != com.example.lyrics.engine.LyricsSyncMode.NONE
                ) {
                    // Translation into the phone's language (only when the setting is on); null until it arrives.
                    val translations by produceState<List<String>?>(null, track.videoId, synced, translationsEnabled) {
                        value = null
                        if (translationsEnabled && synced.isTimeSynced) {
                            value = com.example.lyrics.engine.LyricsTranslator.translate(
                                cacheKey = track.videoId,
                                lyrics = synced,
                                targetLang = java.util.Locale.getDefault().language.ifBlank { "en" }
                            )
                        }
                    }
                    com.example.lyrics.ui.ProviderIntro(
                        source = lyricsState.source,
                        songKey = "pane:" + track.videoId,
                        positionMs = livePlayback?.value?.positionMs ?: positionMs,
                        firstLineSec = synced.lines.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.t ?: 0f,
                        ink = playerInk,
                        modifier = Modifier.fillMaxSize()
                    ) {
                    com.example.lyrics.ui.SyncedLyricsPane(
                        animationStyle = animationStyle,
                        romanize = romanize,
                        translations = translations,
                        lyrics = synced,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        isPlaying = isPlaying,
                        source = lyricsState.source,
                        fontScale = fontScale,
                        timeOffsetMs = timeOffsetMs,
                        playbackRate = playbackRate,
                        useBoldFonts = useBoldFonts,
                        accentColor = accentColor,
                        flowColor = flowColor,
                        onSeek = onSeek,
                        selectionMode = selectionMode,
                        selectedIndices = selectedIndices,
                        onToggleLine = onToggleLine,
                        onLongPressLine = { onLongPressLine(it, true) },
                        // Apple Music / SimpMusic look: lines further from the sung one blur and fade more
                        depthBlurPerLine = 1.4f,   // reference blur is flat (~2.5px) for every line but the sung one
                        maxBlurLines = 1,
                        minFontDp = 29.7f,
                        anchorDp = 6f,
                        keepPrevLine = true,
                        inactiveAlpha = 0.38f,
                        fadeWithDistance = false,
                        onUserScroll = onUserScroll,
                        onUserScrollDelta = onUserScrollDelta,
                        livePlayback = livePlayback,
                        active = active,
                        modifier = Modifier.fillMaxSize()
                    )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 50.dp),
                        verticalArrangement = Arrangement.spacedBy(if (selectionMode) 6.dp else 14.dp)
                    ) {
                        // Unsynced lyrics: one row per line so lines can be picked for the share card
                        // (same source and indices as the share card: synced lines when there are any, else `text.lines()`).
                        (synced?.lines?.map { it.text }?.takeIf { it.isNotEmpty() } ?: lyricsState.text.lines())
                            .forEachIndexed { i, lineText ->
                            val picked = i in selectedIndices
                            val plainHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                            Text(
                                text = lineText,
                                style = com.example.lyrics.ui.lyricTextStyle(
                                    text = lineText,
                                    fontSize = 24.sp,
                                    weight = if (useBoldFonts) FontWeight.ExtraBold else FontWeight.Bold
                                ),
                                color = if (selectionMode && !picked) playerInk.copy(alpha = 0.78f) else playerInk,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (lineText.isNotBlank()) {
                                            Modifier
                                                .clip(RoundedCornerShape(16.dp))
                                                .combinedClickable(
                                                    onClick = { if (selectionMode) onToggleLine(i) },
                                                    onLongClick = if (selectionMode) null else {
                                                        {
                                                            plainHaptics.performHapticFeedback(
                                                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                                                            )
                                                            onLongPressLine(i, false)
                                                        }
                                                    }
                                                )
                                                .background(
                                                    when {
                                                        picked -> playerInk.copy(alpha = 0.22f)
                                                        selectionMode -> playerInk.copy(alpha = 0.07f)
                                                        else -> Color.Transparent
                                                    }
                                                )
                                                .padding(horizontal = if (selectionMode) 14.dp else 0.dp, vertical = 4.dp)
                                        } else Modifier
                                    )
                            )
                        }
                    }
                }
            }
        }

        // Share-lyrics selection bar (started from the "..." menu). Replaces the old always-visible share button.
        androidx.compose.animation.AnimatedVisibility(
            visible = selectionMode,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier.padding(bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onCancelSelection,
                    shape = RoundedCornerShape(50),
                    color = (if (playerInk == Color.White) Color(0xFF2A2C31) else Color.White).copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, playerInk.copy(alpha = 0.12f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = playerInk, modifier = Modifier.size(18.dp))
                        Text("Cancel", color = playerInk, fontWeight = FontWeight.SemiBold)
                    }
                }
                val canShare = selectedIndices.isNotEmpty()
                Surface(
                    onClick = onConfirmSelection,
                    enabled = canShare,
                    shape = RoundedCornerShape(50),
                    color = playerInk.copy(alpha = if (canShare) 1f else 0.28f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 30.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = com.example.ui.theme.playerPaper, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (selectedIndices.size > 1) "Share (${selectedIndices.size}/$maxSelectable)" else "Share",
                            color = com.example.ui.theme.playerPaper,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Frosted-glass look for the queue panel: a strong blur of the cover behind it, a soft specular edge and only a
 * gentle refraction (the panel is tall, so a big refraction would smear the cover).
 */
internal fun queueFrostStyle() = GlassStyle.regular.then {
    shape(com.example.ui.theme.MxShape.sheet)
    backgroundColor(Color(0xFF0A0A0E))
    tint(playerInk.copy(alpha = 0.08f))
    specularIntensity(0.55f)
    ambientResponse(0.30f)
    edgeSoftness(1.5.dp)
    edgeShadow(Color.Black.copy(alpha = 0.14f))
    optics(
        GlassOptics.regular.copy(
            refractionStrength = 0.25f,
            refractionHeightFraction = 0.08f,
            refractionDisplacement = 10.dp,
            blurRadius = OpticalSizeValue.Fixed(12.dp)
        )
    )
}

/**
 * Compact, non-collapsing inline karaoke lyric line shown directly above the seek bar on the main
 * player view. Reserves a consistent vertical slot whenever synced lyrics exist so the seek bar and
 * transport controls never jump or collapse as lines change.
 */
@Composable
internal fun InlineKaraokeLyricBar(
    lyricsState: LyricsState,
    positionMs: Long,
    isPlaying: Boolean,
    timeOffsetMs: Long,
    playbackRate: Float,
    romanize: Boolean,
    livePlayback: StateFlow<PlaybackState>? = null,
    onOpenLyrics: () -> Unit,
    ink: Color = playerInk
) {
    val loaded = lyricsState as? LyricsState.Loaded ?: return
    val rawSynced = loaded.synced
    val fallbackPlainText = remember(loaded.text) {
        loaded.text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("[") }
            .orEmpty()
    }

    val hasSyncedLines = rawSynced != null &&
        rawSynced.isTimeSynced &&
        rawSynced.lines.any { it.kind != "break" && it.text.isNotBlank() }

    if (!hasSyncedLines) {
        val plainPreview = rawSynced?.lines?.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.text
            ?: fallbackPlainText
        if (plainPreview.isBlank()) return
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenLyrics
                )
                .clipToBounds()
                .testTag("player_inline_karaoke_lyrics"),
            contentAlignment = Alignment.CenterStart
        ) {
            com.example.ui.components.MarqueeText(
                text = plainPreview,
                style = com.example.lyrics.ui.lyricTextStyle(
                    text = plainPreview,
                    fontSize = 14.5.sp,
                    weight = FontWeight.Bold,
                    tracking = -0.020f
                ),
                color = ink.copy(alpha = 0.86f),
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    val nonNullSynced = rawSynced!!
    val synced = remember(nonNullSynced, romanize) {
        val base = if (romanize) LyricsRomanizer.apply(nonNullSynced) else nonNullSynced
        if (base.lines.any { it.kind != "break" && it.words.isEmpty() && it.text.isNotBlank() }) {
            LyricsNormalizer.normalize(base)
        } else {
            base
        }
    }

    val syncClock = remember(synced) { SyncClock() }
    val engine = remember(synced) { LyricsEngine() }
    var currentTimeSec by remember(synced) { mutableFloatStateOf(0f) }

    LaunchedEffect(synced, livePlayback, timeOffsetMs, isPlaying, playbackRate) {
        if (livePlayback != null) {
            livePlayback.collect { state ->
                syncClock.update(((state.positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
                if (!isPlaying) {
                    currentTimeSec = syncClock.currentTime()
                }
            }
        } else {
            syncClock.update(((positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) {
                currentTimeSec = syncClock.currentTime()
            }
        }
    }

    if (livePlayback == null) {
        LaunchedEffect(synced, positionMs) {
            syncClock.update(((positionMs + timeOffsetMs).coerceAtLeast(0L)) / 1000f, isPlaying, playbackRate)
            if (!isPlaying) {
                currentTimeSec = syncClock.currentTime()
            }
        }
    }

    LaunchedEffect(synced, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        // every display frame: a 30 fps word sweep looked choppy
        while (isActive) {
            withFrameNanos { nanos -> currentTimeSec = syncClock.currentTime(nanos) }
        }
    }

    // derived, so this composable only recomposes on a new line; the words are read by the line that draws them
    val activeIndex by remember(synced) {
        androidx.compose.runtime.derivedStateOf { engine.findActiveLine(synced.lines, currentTimeSec) }
    }
    val renderStates by remember(synced) {
        androidx.compose.runtime.derivedStateOf {
            if (activeIndex >= 0) engine.computeState(synced, currentTimeSec) else emptyList()
        }
    }

    com.example.lyrics.ui.ProviderIntro(
        source = loaded.source,
        songKey = "quick:" + loaded.text.hashCode(),
        positionMs = livePlayback?.value?.positionMs ?: positionMs,
        firstLineSec = synced.lines.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.t ?: 0f,
        ink = ink,
        style = MaterialTheme.typography.labelLarge,
        alignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenLyrics
                )
                .clipToBounds()
                .testTag("player_inline_karaoke_lyrics"),
            contentAlignment = Alignment.CenterStart
        ) {
            AnimatedContent(
                targetState = activeIndex,
                transitionSpec = {
                    val ease = FastOutSlowInEasing
                    val forward = targetState >= initialState
                    val glide = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                    val enter = fadeIn(tween(360, easing = ease)) +
                        slideInVertically(tween(440, easing = glide)) { h -> if (forward) h / 2 else -h / 2 }
                    val exit = fadeOut(tween(220, easing = ease)) +
                        slideOutVertically(tween(360, easing = glide)) { h -> if (forward) -h / 2 else h / 2 }
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                },
                label = "inline_karaoke_line"
            ) { idx ->
                val lineState = renderStates.getOrNull(idx)
                // Long single-line lyrics glide smoothly horizontally in sync with the vocalist's flow.
                val lineFlowProgress = if (lineState != null && lineState.line.kind != "break") {
                    val words = lineState.line.words
                    val ws = lineState.wordStates
                    if (words.isNotEmpty() && ws.size == words.size) {
                        val activeWordIdx = ws.indexOfLast { it.fillProgress > 0f }.coerceAtLeast(0)
                        val activeFrac = ws[activeWordIdx].fillProgress.coerceIn(0f, 1f)
                        ((activeWordIdx + activeFrac) / words.size.toFloat()).coerceIn(0f, 1f)
                    } else {
                        val l = lineState.line
                        val span = (l.e - l.t).coerceAtLeast(0.4f)
                        ((currentTimeSec - l.t) / span).coerceIn(0f, 1f)
                    }
                } else 0f
                // The fill under the title is static (no word-by-word colour), but a line wider than the box still glides.
                val scrollFraction = ((lineFlowProgress - 0.14f) / 0.74f).coerceIn(0f, 1f)
                val lineHScroll = rememberScrollState()
                val latestScrollFraction by androidx.compose.runtime.rememberUpdatedState(scrollFraction)
                LaunchedEffect(idx) {
                    lineHScroll.scrollTo(0)
                    androidx.compose.runtime.snapshotFlow { latestScrollFraction to lineHScroll.maxValue }
                        .collect { (fraction, max) ->
                            // maxValue is Int.MAX_VALUE until the row has been measured
                            if (max in 1 until Int.MAX_VALUE) lineHScroll.scrollTo((max * fraction).roundToInt())
                        }
                }
                val firstLyricStartSec = remember(synced) {
                    synced.lines.firstOrNull { it.kind != "break" && it.text.isNotBlank() }?.t ?: 0f
                }
                val dotProgress = when {
                    lineState?.line?.kind == "break" -> lineState.breakProgress
                    firstLyricStartSec > 0.25f -> (currentTimeSec / firstLyricStartSec).coerceIn(0f, 1f)
                    else -> 0f
                }
                val showLeftFade = lineHScroll.value > 2
                val showRightFade = lineHScroll.maxValue > 0 && lineHScroll.value < lineHScroll.maxValue - 2
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .then(
                            if (showLeftFade || showRightFade) {
                                Modifier
                                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                    .drawWithContent {
                                        drawContent()
                                        val w = size.width
                                        val fadeW = 16.dp.toPx().coerceAtMost(w * 0.18f)
                                        if (w > 1f && fadeW > 0f) {
                                            val leftFrac = (fadeW / w).coerceIn(0f, 0.45f)
                                            val rightFrac = (1f - fadeW / w).coerceIn(0.55f, 1f)
                                            val startColor = if (showLeftFade) Color.Transparent else Color.Black
                                            val endColor = if (showRightFade) Color.Transparent else Color.Black
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    colorStops = arrayOf(
                                                        0f to startColor,
                                                        leftFrac to Color.Black,
                                                        rightFrac to Color.Black,
                                                        1f to endColor
                                                    ),
                                                    startX = 0f,
                                                    endX = w
                                                ),
                                                blendMode = BlendMode.DstIn
                                            )
                                        }
                                    }
                            } else Modifier
                        ),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(lineHScroll, enabled = false),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (lineState == null || lineState.line.kind == "break" || lineState.line.text.isBlank()) {
                            InlineBreakDots(
                                progress = dotProgress,
                                isPlaying = isPlaying
                            )
                        } else if (lineState.line.words.isNotEmpty() && lineState.wordStates.size == lineState.line.words.size) {
                            AnimatedWordLine(
                                words = lineState.line.words,
                                wordStates = lineState.wordStates,
                                isDuetRight = false,
                                fontSize = 14.5.sp,
                                onColor = ink,
                                offColor = ink,
                                fontWeight = FontWeight.Bold,
                                tracking = -0.020f,
                                animation = 2,
                                singleLine = true
                            )
                        } else {
                            Text(
                                text = lineState.line.text,
                                style = com.example.lyrics.ui.lyricTextStyle(
                                    text = lineState.line.text,
                                    fontSize = 14.5.sp,
                                    weight = FontWeight.Bold,
                                    tracking = -0.020f
                                ),
                                color = ink,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InlineBreakDots(
    progress: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(26.dp)
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { idx ->
            val fillFactor = if (isPlaying || progress > 0f) (progress * 3f - idx).coerceIn(0f, 1f) else 0f
            val dotAlpha = (0.28f + 0.72f * fillFactor).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .background(playerInk, CircleShape)
            )
        }
    }
}
