package com.example.lyrics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.engine.WordGroups
import com.example.lyrics.model.SyncedWord
import kotlinx.coroutines.launch

/**
 * One lyric line, a 100% port of the web app's AMLyrics word renderer (amlyrics.js / amlyrics.css):
 *
 * - inactive lines keep the exact same node tree as active lines (zero layout jump / flicker on activation)
 * - all per-word motion uses RenderThread-only `Modifier.graphicsLayer` and `drawWithContent` gradient sweeps
 *   with pre-computed gradient stops and reused `Paint` objects (zero per-frame heap allocations)
 * - syllables of one word (sp = false) stay glued in a non-wrapping Row (except CJK/Thai/Khmer NOSP scripts)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimatedWordLine(
    words: List<SyncedWord>,
    wordStates: List<LyricsEngine.WordRenderState>,
    isDuetRight: Boolean,
    fontSize: TextUnit,
    onColor: Color,
    offColor: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    tracking: Float = LYRICS_DISPLAY_TRACKING_EM,
    /** 0 = Apple Fluid (pop, swell, per-letter wave, sweep), 1 = Karaoke Pulse (sweep only), 2 = Static Clean. */
    animation: Int = 0,
    singleLine: Boolean = false,
    /** Backing vocals never get the held-letter motion (like the web). */
    background: Boolean = false
) {
    val fullText = remember(words) { words.joinToString(" ") { it.text } }
    if (needsComplexShaping(fullText)) {
        ComplexScriptLine(words, wordStates, isDuetRight, fontSize, onColor, offColor, modifier, fontWeight, animation, singleLine)
        return
    }
    val style = remember(fullText, fontSize, fontWeight, tracking) {
        lyricTextStyle(fullText, fontSize, fontWeight, tracking)
    }
    val density = LocalDensity.current
    val gap = (fontSize.value * 0.28f).dp
    val arrangement = if (isDuetRight) Arrangement.spacedBy(gap, Alignment.End) else Arrangement.spacedBy(gap)
    val active = animation != 2 && wordStates.size == words.size && wordStates.isNotEmpty()
    val motionOn = animation == 0

    // Pre-compute syllable groups, held words and the measured geometry once per line rather than per frame.
    val groups = remember(words) { WordGroups.groups(words) }
    val held = remember(words, groups, background) {
        BooleanArray(groups.size) { LyricsEngine.isHeldGroup(words, groups[it], background) }
    }
    val charStyle = remember(style) { style.copy(letterSpacing = 0.sp) }
    val measurer = rememberTextMeasurer()
    val fontPx = with(density) { fontSize.toPx() }
    val geo = remember(words, groups, held, style, charStyle) {
        Array(groups.size) { g -> groupGeometry(words, groups[g], held[g], measurer, style, charStyle) }
    }
    val featherPx = remember(words, groups, fontPx) {
        FloatArray(groups.size) { g -> wipeFeatherEm(words, groups[g]) * fontPx }
    }
    val padPx = fontPx * WIPE_PAD_EM

    // The sung words rise 2 px and stay there while the line is lit; when it goes idle they ease back down (0.7 s).
    val lastRise = remember(words) { FloatArray(groups.size) }
    val settle = remember(active) { Animatable(1f) }
    LaunchedEffect(active) { if (!active) settle.animateTo(0f, tween(700, easing = FastOutSlowInEasing)) }

    val wordNodes: @Composable () -> Unit = {
        groups.forEachIndexed { gIdx, group ->
            val g = geo[gIdx]
            val feather = featherPx[gIdx]
            val isHeld = held[gIdx]

            // ONE soft edge for the whole word, shared by its syllables (the web's shared word wipe).
            var edge = 0f
            var riseNow = 0f
            if (active) {
                var p = 0f
                group.forEachIndexed { k, i -> p += g.sylW[k] * wordStates[i].fillProgress }
                val pre = wordStates[group.first()].preWipe
                val lead = feather + padPx
                edge = when {
                    pre >= 0f -> if (p <= 0f) -lead * (1f - pre) else p
                    g.total > 0f -> p - lead * (1f - p / g.total)
                    else -> p
                }
                lastRise[gIdx] = wordStates[group.first()].rise
                riseNow = lastRise[gIdx]
            } else {
                riseNow = lastRise[gIdx] * settle.value
            }
            if (!motionOn) riseNow = 0f

            Row(
                modifier = if (isHeld) Modifier else Modifier.graphicsLayer {
                    translationY = LyricsEngine.NORMAL_RISE_DP * riseNow * this.density
                },
                verticalAlignment = Alignment.Bottom
            ) {
                group.forEachIndexed { k, i ->
                    val state = if (active) wordStates[i] else null
                    if (isHeld) {
                        HeldSyllable(
                            chars = remember(words[i].text) { LyricsEngine.splitGraphemes(words[i].text) },
                            widths = g.fragW[k],
                            offsets = g.fragO[k],
                            state = state,
                            edge = edge,
                            featherPx = feather,
                            restRise = riseNow,
                            motionOn = motionOn,
                            style = charStyle,
                            onColor = onColor,
                            offColor = offColor
                        )
                    } else {
                        Syllable(
                            text = words[i].text,
                            state = state,
                            style = style,
                            onColor = onColor,
                            offColor = offColor,
                            fill = fragmentFill(edge, g.sylO[k], g.sylW[k], feather),
                            featherPx = feather
                        )
                    }
                }
            }
        }
    }
    if (singleLine) {
        Row(
            modifier = modifier,
            horizontalArrangement = arrangement,
            verticalAlignment = Alignment.Bottom
        ) {
            wordNodes()
        }
    } else {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = arrangement,
            verticalArrangement = Arrangement.spacedBy((fontSize.value * 0.06f).dp)
        ) {
            wordNodes()
        }
    }
}

/**
 * Caps horizontal/uniform scale so wide words ("everything", "forget") never expand past the
 * available half-gap into adjacent words when glowing or popping.
 */
internal fun clampScaleToGap(targetScale: Float, widthPx: Float, maxSideExpandPx: Float): Float {
    if (widthPx <= 1f || targetScale <= 1f || maxSideExpandPx <= 0f) return targetScale
    val maxScale = 1f + (2f * maxSideExpandPx) / widthPx
    return minOf(targetScale, maxScale)
}

/** Measured widths/offsets of one sung word (px): per syllable, and per letter for held words. */
private class GroupGeometry(
    val total: Float,
    val sylW: FloatArray,
    val sylO: FloatArray,
    val fragW: Array<FloatArray>,
    val fragO: Array<FloatArray>
)

private fun groupGeometry(
    words: List<SyncedWord>,
    group: List<Int>,
    held: Boolean,
    measurer: androidx.compose.ui.text.TextMeasurer,
    style: TextStyle,
    charStyle: TextStyle
): GroupGeometry {
    val sylW = FloatArray(group.size)
    val sylO = FloatArray(group.size)
    var offset = 0f
    val fragW = Array(group.size) { k ->
        val text = words[group[k]].text
        if (held) {
            val chars = LyricsEngine.splitGraphemes(text)
            FloatArray(chars.size) { measurer.measure(text = chars[it], style = charStyle).size.width.toFloat() }
        } else floatArrayOf(measurer.measure(text = text, style = style).size.width.toFloat())
    }
    val fragO = Array(group.size) { k ->
        sylO[k] = offset
        val o = FloatArray(fragW[k].size)
        for (j in o.indices) { o[j] = offset; offset += fragW[k][j] }
        sylW[k] = offset - sylO[k]
        o
    }
    return GroupGeometry(offset, sylW, sylO, fragW, fragO)
}

/** Soft-edge width of the word wipe in em: 0.75, growing to 1.2 for long words; 0.3 for CJK (`applyWipeShape`). */
private fun wipeFeatherEm(words: List<SyncedWord>, group: List<Int>): Float {
    val text = group.joinToString("") { words[it].text }
    if (text.any { it.code in 0x3040..0x30FF || it.code in 0x3400..0x9FFF || it.code in 0xAC00..0xD7AF }) return WIPE_FEATHER_CJK_EM
    val chars = LyricsEngine.countGraphemes(text.replace(" ", ""))
    return WIPE_FEATHER_EM + ((chars - 6) / 10f).coerceIn(0f, 1f) * WIPE_FEATHER_LONG_EXTRA_EM
}

/** How lit one fragment is, given the word's shared edge: the soft edge spans [edge, edge + feather]. */
private fun fragmentFill(edge: Float, offset: Float, width: Float, feather: Float): Float =
    ((edge - offset + feather) / (width + feather)).coerceIn(0f, 1f)

@Composable
private fun Syllable(
    text: String,
    state: LyricsEngine.WordRenderState?,
    style: TextStyle,
    onColor: Color,
    offColor: Color,
    fill: Float,
    featherPx: Float
) {
    if (state == null) {
        Text(text = text, style = style.copy(color = onColor), modifier = Modifier.graphicsLayer { })
        return
    }
    SweptText(text = text, style = style, fillTarget = fill, onColor = onColor, offColor = offColor, featherPx = featherPx)
}

/** transform-origin of a held letter: 50% 80% (`.char.native-motion`) */
private val CharOrigin = TransformOrigin(0.5f, 0.8f)

/**
 * A held syllable, letter by letter: each letter springs up, swells to 1.14x, spreads away from the word centre and
 * glows, staggered along the word (`getCharacterFrames` / `createWordGlowFrames`). The values come from the engine,
 * which samples them from the vocal clock, so the motion follows the actual vocal timing.
 */
@Composable
private fun HeldSyllable(
    chars: List<String>,
    widths: FloatArray,
    offsets: FloatArray,
    state: LyricsEngine.WordRenderState?,
    edge: Float,
    featherPx: Float,
    restRise: Float,
    motionOn: Boolean,
    style: TextStyle,
    onColor: Color,
    offColor: Color
) {
    val fontPx = with(LocalDensity.current) { style.fontSize.toPx() }
    Row {
        chars.forEachIndexed { idx, ch ->
            val m = if (motionOn) state?.charMotion?.getOrNull(idx) else null
            val dx = m?.dxEm ?: 0f
            val dy = m?.dyDp ?: (0.92f * LyricsEngine.NORMAL_RISE_DP * restRise)
            val sc = m?.scale ?: 1f
            val letterMod = Modifier.graphicsLayer {
                transformOrigin = CharOrigin
                translationX = dx * fontPx
                translationY = dy * this.density
                scaleX = sc
                scaleY = sc
            }
            if (state == null) {
                Text(text = ch, style = style.copy(color = onColor), modifier = letterMod)
            } else {
                SweptText(
                    text = ch,
                    style = style,
                    fillTarget = fragmentFill(edge, offsets[idx], widths[idx], featherPx),
                    onColor = onColor,
                    offColor = offColor,
                    featherPx = featherPx,
                    modifier = letterMod,
                    glow = m?.glow ?: 0f
                )
            }
        }
    }
}

@Composable
private fun ComplexScriptLine(
    words: List<SyncedWord>,
    wordStates: List<LyricsEngine.WordRenderState>,
    isDuetRight: Boolean,
    fontSize: TextUnit,
    onColor: Color,
    offColor: Color,
    modifier: Modifier,
    fontWeight: FontWeight,
    animation: Int,
    singleLine: Boolean = false
) {
    val active = animation != 2 && wordStates.size == words.size && wordStates.isNotEmpty()
    val fullText = remember(words) { fullTextOf(words) }
    val baseStyle = remember(fullText, fontSize, fontWeight) {
        lyricTextStyle(fullText, fontSize, fontWeight)
    }
    // Hindi / Arabic / Thai ... must be shaped as ONE paragraph (a per-word Row would break conjuncts and matras), so the
    // flow is a sweep over that single paragraph: an "off" text under an "on" text, the on text revealed word by word
    // with a soft edge. Word rectangles come from the text layout, so wrapping lines are handled too.
    val ranges = remember(words) {
        var pos = 0
        words.mapIndexed { i, w ->
            if (i > 0 && w.sp) pos += 1
            val start = pos
            pos += w.text.length
            start to pos
        }
    }
    fun fillOf(i: Int): Float = if (active) wordStates[i].fillProgress.coerceIn(0f, 1f) else 1f

    val textAlign = if (isDuetRight) TextAlign.End else TextAlign.Start
    // One paragraph (so conjuncts / matras / bidi are shaped by the text engine). The sweep is a per-word gradient brush
    // over that single run: no stacked layers, so no gaps, seams or clipped matras at the soft edge.
    val layoutHolder = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    var layoutSize by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val rects = remember(layoutSize, ranges) {
        layoutHolder[0]?.let { l ->
            ranges.map { (s0, e0) ->
                if (e0 > s0 && e0 <= l.layoutInput.text.length) l.getPathForRange(s0, e0).getBounds() else null
            }
        }
    }
    val fontPx = with(LocalDensity.current) { fontSize.toPx() }
    val groups = remember(words) { WordGroups.groups(words) }
    // One soft edge per sung word, shared by its syllables (the web's shared word wipe, 0.75 em wide, with the same
    // early pre-wipe hand-off). edgeLocal[i] is that edge measured from syllable i's leading side; NaN = not laid out.
    val edgeLocal = FloatArray(words.size) { Float.NaN }
    val featherOf = FloatArray(words.size)
    if (active && rects != null) for (g in groups) {
        val feather = wipeFeatherEm(words, g) * fontPx
        var total = 0f
        val ws = FloatArray(g.size) { k -> (rects[g[k]]?.width ?: 0f).also { total += it } }
        var p = 0f
        g.forEachIndexed { k, i -> p += ws[k] * wordStates[i].fillProgress.coerceIn(0f, 1f) }
        val pre = wordStates[g.first()].preWipe
        val lead = feather + fontPx * WIPE_PAD_EM
        val e = when {
            pre >= 0f -> if (p <= 0f) -lead * (1f - pre) else p
            total > 0f -> p - lead * (1f - p / total)
            else -> p
        }
        var o = 0f
        g.forEachIndexed { k, i -> edgeLocal[i] = e - o; featherOf[i] = feather; o += ws[k] }
    }
    val annotated = buildAnnotatedString {
        words.forEachIndexed { i, w ->
            if (i > 0 && w.sp) append(' ')
            val r = rects?.getOrNull(i)
            val e = edgeLocal[i]
            val style = when {
                !active -> SpanStyle(color = onColor)
                e.isNaN() || r == null || r.width <= 0f -> SpanStyle(color = if (fillOf(i) > 0.5f) onColor else offColor)
                e >= r.width -> SpanStyle(color = onColor)
                e + featherOf[i] <= 0f -> SpanStyle(color = offColor)
                else -> {
                    val rtl = layoutHolder[0]?.getBidiRunDirection(ranges[i].first) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
                    val lit = (e / r.width).coerceIn(0f, 1f)             // fully lit up to here
                    val endRaw = (e + featherOf[i]) / r.width               // fully dim from here (may lie past the word)
                    val end = endRaw.coerceIn(lit, 1f)
                    val endColor = if (endRaw > 1f) mixColor(onColor, offColor, ((1f - lit) / (endRaw - lit)).coerceIn(0f, 1f)) else offColor
                    SpanStyle(
                        brush = Brush.horizontalGradient(
                            0f to onColor, lit to onColor, end to endColor, 1f to endColor,
                            startX = if (rtl) r.right else r.left, endX = if (rtl) r.left else r.right
                        )
                    )
                }
            }
            withStyle(style) { append(w.text) }
        }
    }
    Text(
        text = annotated,
        style = baseStyle,
        textAlign = textAlign,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        softWrap = !singleLine,
        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        onTextLayout = {
            layoutHolder[0] = it
            if (it.size != layoutSize) layoutSize = it.size
        },
        modifier = modifier
    )
}

private fun fullTextOf(words: List<SyncedWord>) = words.joinToString(" ") { it.text }

val LyricsDisplayFontFamily: FontFamily = FontFamily(
    Font(com.example.R.font.inter_semibold, FontWeight.SemiBold),
    Font(com.example.R.font.inter_bold, FontWeight.Bold),
    Font(com.example.R.font.inter_extrabold, FontWeight.ExtraBold)
)

@Volatile
internal var activeLyricsStylePreset: String = "SF Pro Bold"

internal const val LYRICS_DISPLAY_TRACKING_EM = -0.025f

fun lyricTextStyle(
    text: String,
    fontSize: TextUnit,
    weight: FontWeight,
    tracking: Float = LYRICS_DISPLAY_TRACKING_EM
): TextStyle {
    val preset = activeLyricsStylePreset
    val family = if (preset == "Editorial Serif") FontFamily.Serif else LyricsDisplayFontFamily
    val tunedWeight = when {
        needsComplexShaping(text) -> if (weight.weight > FontWeight.Bold.weight) FontWeight.Bold else weight
        preset == "Clean Minimal" -> if (weight.weight >= FontWeight.Bold.weight) FontWeight.SemiBold else weight
        preset == "Editorial Serif" -> if (weight.weight > FontWeight.Bold.weight) FontWeight.Bold else weight
        else -> weight
    }
    return if (needsComplexShaping(text)) {
        TextStyle(
            fontFamily = family,
            fontSize = fontSize,
            lineHeight = fontSize * 1.38f,
            fontWeight = tunedWeight,
            letterSpacing = 0.sp
        )
    } else {
        val effectiveTracking = when (preset) {
            "Clean Minimal" -> -0.008f
            "Editorial Serif" -> -0.005f
            else -> tracking
        }
        TextStyle(
            fontFamily = family,
            fontSize = fontSize,
            lineHeight = fontSize * 1.18f,
            fontWeight = tunedWeight,
            letterSpacing = (fontSize.value * effectiveTracking).sp
        )
    }
}

fun needsComplexShaping(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (cp in 0x0590..0x08FF ||
            cp in 0x0900..0x0DFF ||
            cp in 0x0E00..0x0EFF ||
            cp in 0x0F00..0x109F ||
            cp in 0x1780..0x18AF ||
            cp in 0xFB1D..0xFDFF || cp in 0xFE70..0xFEFF) return true
        i += Character.charCount(cp)
    }
    return false
}

internal fun mixColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t
)

// am-lyrics word wipe: soft edge width, long-word extra, and the padding the edge enters/leaves by
private const val WIPE_FEATHER_EM = 0.75f
private const val WIPE_FEATHER_LONG_EXTRA_EM = 0.45f
private const val WIPE_FEATHER_CJK_EM = 0.3f
private const val WIPE_PAD_EM = 0.04f
private const val GLOW_BLUR_EM = 0.3f    // text-shadow: 0 0 0.3em
/** The wipe mask is a plain linear fade (`mask-image: linear-gradient(#000, transparent)`), not a smoothstep. */
private val SMOOTH_SWEEP_STOPS: Array<Pair<Float, Color>> = arrayOf(0f to Color.Black, 1f to Color.Transparent)

/**
 * Follows the clock exactly going forward, but when the fill jumps BACK (seek, replay, tap an earlier line) it glides
 * down instead of snapping, so a syllable un-lights smoothly.
 */
@Composable
private fun rewindSmoothed(target: Float): Float {
    val glide = remember { Animatable(target) }
    val latestTarget by rememberUpdatedState(target)
    var prev by remember { mutableFloatStateOf(target) }
    LaunchedEffect(glide) {
        snapshotFlow { latestTarget }.collect { current ->
            if (current < prev - 0.04f) {
                glide.snapTo(prev)
                glide.animateTo(current, tween(280, easing = FastOutSlowInEasing))
            }
            prev = current
        }
    }
    return if (glide.isRunning) glide.value else target
}

/**
 * The glow of a held letter, the way am-lyrics does it (`.char-motion[data-glow]::after`): the blurred shadow is painted
 * ONCE with a style that never changes, and only the layer's opacity moves. Re-building the text style with a new shadow
 * every frame re-laid-out every letter and made the line shake.
 */
@Composable
private fun GlowLayer(text: String, style: TextStyle, color: Color, fontPx: Float, opacity: Float) {
    val glowStyle = remember(style, color, fontPx) {
        // glyph at ~0 alpha so only the shadow shows (the web paints `color: transparent` + text-shadow)
        style.copy(color = color.copy(alpha = 0.01f), shadow = Shadow(color, Offset.Zero, GLOW_BLUR_EM * fontPx))
    }
    Text(
        text = text,
        style = glowStyle,
        // ModulateAlpha: the default offscreen layer clips the blur to the letter's box, which showed as a rectangle
        modifier = Modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = opacity.coerceIn(0f, 1f)
        }
    )
}

@Composable
private fun SweptText(
    text: String,
    style: TextStyle,
    fillTarget: Float,
    onColor: Color,
    offColor: Color,
    featherPx: Float,
    modifier: Modifier = Modifier,
    /** null = this text never glows; otherwise the glow layer's opacity (0..0.4), see [GlowLayer]. */
    glow: Float? = null
) {
    // Keep one stable Box tree across fill 0 -> 1 so Compose never tears down and remounts nodes mid-word (zero flicker).
    val fill = rewindSmoothed(fillTarget)
    val fontPx = with(LocalDensity.current) { style.fontSize.toPx() }
    val padX = fontPx * 0.9f
    val padY = fontPx * 0.9f
    val layerPaint = remember { Paint() }
    Box(modifier = modifier) {
        if (glow != null) GlowLayer(text, style, onColor, fontPx, glow)
        Text(
            text = text,
            style = style.copy(color = offColor, shadow = null),
            modifier = Modifier.drawWithContent {
                if (fill < 1f) drawContent()
            }
        )
        Text(
            text = text,
            style = style.copy(color = onColor, shadow = null),
            modifier = Modifier.drawWithContent {
                when {
                    fill <= 0f -> Unit
                    fill >= 1f -> drawContent()
                    else -> {
                        val bounds = Rect(-padX, -padY, size.width + padX, size.height + padY)
                        val f = featherPx.coerceAtLeast(1f)
                        val p1 = fill * (size.width + f)
                        val p0 = p1 - f
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(bounds, layerPaint)
                            drawContent()
                            drawRect(
                                brush = Brush.horizontalGradient(*SMOOTH_SWEEP_STOPS, startX = p0, endX = p1),
                                topLeft = Offset(bounds.left, bounds.top),
                                size = Size(bounds.width, bounds.height),
                                blendMode = BlendMode.DstIn
                            )
                            canvas.restore()
                        }
                    }
                }
            }
        )
    }
}

private fun splitGraphemes(text: String): List<String> = try {
    val bi = java.text.BreakIterator.getCharacterInstance()
    bi.setText(text)
    val out = mutableListOf<String>()
    var start = 0
    var end = bi.next()
    while (end != java.text.BreakIterator.DONE) {
        out += text.substring(start, end)
        start = end
        end = bi.next()
    }
    out
} catch (_: Exception) {
    text.map { it.toString() }
}
