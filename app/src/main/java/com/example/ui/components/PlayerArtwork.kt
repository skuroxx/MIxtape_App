package com.example.ui.components

import coil.imageLoader
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.theme.AlbumColorPalette
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.SongColorExtractor
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/** Three colours pulled from the cover: two vivid ones for glow/tint and a very dark one for the base. */
@Immutable
data class ArtPalette(val c1: Color, val c2: Color, val c3: Color)

val DefaultArtPalette = ArtPalette(
    AlbumColorPalette.Default.c1,
    AlbumColorPalette.Default.c2,
    AlbumColorPalette.Default.c3
)

/**
 * Returns a cross-fading [ArtPalette] backed by the single authoritative [SongColorExtractor]
 * pipeline (zero duplicate bitmap decodes or secondary caches).
 */
@Composable
fun rememberArtPalette(url: String, trackId: String? = null): ArtPalette {
    val c1State: State<Color>
    val c2State: State<Color>
    val c3State: State<Color>
    val (s1, s2, s3) = rememberArtPaletteStates(url, trackId)
    c1State = s1
    c2State = s2
    c3State = s3
    return ArtPalette(c1State.value, c2State.value, c3State.value)
}

/**
 * State-backed palette triple so draw-phase callers (`drawBehind`) can animate smoothly
 * without recomposing their surrounding UI tree on every animation frame.
 */
@Composable
fun rememberArtPaletteStates(
    url: String,
    trackId: String? = null
): Triple<State<Color>, State<Color>, State<Color>> {
    val context = LocalContext.current
    val canonKey = remember(url, trackId) { SongColorExtractor.canonicalArtworkKey(url, trackId) }
    val initial = remember(canonKey) {
        SongColorExtractor.cachedPalette(url, trackId)?.let { ArtPalette(it.c1, it.c2, it.c3) }
            ?: DefaultArtPalette
    }
    var target by remember(canonKey) { mutableStateOf(initial) }

    LaunchedEffect(canonKey) {
        if (url.isBlank()) return@LaunchedEffect
        val hit = SongColorExtractor.cachedPalette(url, trackId)
        if (hit != null) {
            target = ArtPalette(hit.c1, hit.c2, hit.c3)
            return@LaunchedEffect
        }
        delay(110L)
        val extracted = SongColorExtractor.extractPalette(context, url, trackId)
        target = ArtPalette(extracted.c1, extracted.c2, extracted.c3)
    }

    val spec = remember { tween<Color>(520) }
    val c1 = animateColorAsState(target.c1, spec, label = "pal1")
    val c2 = animateColorAsState(target.c2, spec, label = "pal2")
    val c3 = animateColorAsState(target.c3, spec, label = "pal3")
    return Triple(c1, c2, c3)
}

/** True unless the user turned system animations off (Developer options / battery saver / accessibility). */
@Composable
fun rememberMotionAllowed(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
}

/**
 * A clock in seconds that only advances while [running]. The artwork reads it inside graphicsLayer / draw
 * lambdas, so it moves every frame without recomposing anything, and it resumes exactly where it paused.
 */
@Composable
private fun rememberArtClock(running: Boolean): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val deltaNs = now - last
            if (deltaNs >= 48_000_000L) {
                phase.floatValue += (deltaNs / 1_000_000_000f).coerceAtMost(0.1f)
                last = now
            }
        }
    }
    return phase
}

/**
 * Edge-to-edge player background.
 *
 * Colour transitions and ambient motion are read inside `drawBehind` / `graphicsLayer` so the
 * backdrop never triggers recompositions while animating.
 */
@Composable
fun PlayerBackdrop(
    url: String,
    isPlaying: Boolean,
    showHero: Boolean,
    animated: Boolean,
    modifier: Modifier = Modifier,
    /** Blur the lower part of the cover progressively (Android 12+), so the controls sit on a soft floor. */
    gradientBlur: Boolean = true,
    /** Used after [url] and its smaller siblings if the best cover cannot be loaded. */
    fallbackUrl: String = "",
    trackId: String? = null,
    useActiveAlbumColors: Boolean = false
) {
    val sharedColors = if (useActiveAlbumColors) LocalAlbumColorState.current else null
    val (c1State, c2State, c3State) = if (sharedColors != null) {
        Triple(sharedColors.animatedC1, sharedColors.animatedC2, sharedColors.animatedC3)
    } else {
        rememberArtPaletteStates(url, trackId)
    }

    val motion = animated && rememberMotionAllowed()
    val phase = rememberArtClock(running = isPlaying && motion)
    val context = LocalContext.current

    val amp by animateFloatAsState(if (isPlaying && motion) 1f else 0f, tween(900), label = "art_amp")
    val heroAlpha by animateFloatAsState(if (showHero) 1f else 0f, tween(450), label = "hero_alpha")
    val baseZoom by animateFloatAsState(
        if (isPlaying && motion) 1.08f else 1.0f,
        spring(dampingRatio = 0.8f, stiffness = 40f),
        label = "hero_zoom"
    )

    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    val chainResPx = minOf(com.example.ui.theme.LocalArtworkResolutionPx.current, caps.recommendedHeroArtworkPx)
    val chain = remember(url, fallbackUrl, chainResPx) {
        com.example.data.model.ArtworkRegistry.heroChain(url, fallbackUrl, chainResPx)
    }
    var heroIndex by remember(chain) { androidx.compose.runtime.mutableIntStateOf(0) }
    val heroUrl = chain[heroIndex.coerceIn(0, chain.lastIndex)]
    val softBlur = gradientBlur && caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !com.example.ui.theme.LocalSolidMaterial.current
    val staticMode = com.example.ui.theme.LocalSolidMaterial.current
    val artworkResPx = chainResPx
    var lastHeroCacheKey by remember { mutableStateOf<coil.memory.MemoryCache.Key?>(null) }
    var lastHeroTrackUrl by remember { mutableStateOf(url) }

    val heroModel = remember(heroUrl, artworkResPx, caps.isLowRam) {
        ImageRequest.Builder(context)
            .data(heroUrl.ifBlank { null })
            .size(artworkResPx.coerceAtMost(1080))
            .allowRgb565(caps.isLowRam)
            .apply { if (heroUrl.isNotBlank() && lastHeroCacheKey != null && lastHeroTrackUrl == url) placeholderMemoryCacheKey(lastHeroCacheKey) }
            .crossfade(MxMotion.ARTWORK_MS)
            .build()
    }
    val heroFade = remember(softBlur) { Brush.verticalGradient(*smoothStops(if (softBlur) 0.78f else 0.64f, 1f, rising = false)) }

    // The old cover stays on screen until the new one is decoded, then they cross-dissolve: no blank frame.
    var shownCover by remember { mutableStateOf<Pair<String, coil.memory.MemoryCache.Key?>>("" to null) }
    androidx.compose.runtime.LaunchedEffect(heroModel) {
        val result = context.imageLoader.execute(heroModel)
        if (result is coil.request.SuccessResult) {
            shownCover = heroUrl to result.memoryCacheKey
            lastHeroCacheKey = result.memoryCacheKey
        } else if (heroIndex < chain.lastIndex) {
            heroIndex++
        } else {
            shownCover = "" to null
        }
    }

    val softModel = remember(shownCover.first, artworkResPx, softBlur, showHero) {
        if (!softBlur || !showHero) null
        else ImageRequest.Builder(context)
            .data(shownCover.first.ifBlank { null })
            .size(artworkResPx.coerceAtMost(384))
            .allowRgb565(true)
            .build()
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(c3State.value)
            }
    ) {
        val coverW = maxWidth
        // Portrait: the cover is cropped to fill the top 68% and melts into a dark tint of its own color.
        val cover = if (maxHeight > maxWidth) maxHeight * 0.68f else edgeArtHeightDp(maxWidth.value, maxHeight.value).dp

        // 2. the floor under the controls: the cover itself, heavily blurred. A tiny decode already reads as a blur
        //    on every Android version; RenderEffect smooths it further where the device can.
        if (!staticMode) {
            AsyncImage(
                model = remember(url) {
                    ImageRequest.Builder(context).data(url.ifBlank { null }).size(32).allowRgb565(true).crossfade(360).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (caps.canUseRenderEffectBlur) Modifier.blur(48.dp) else Modifier)
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)))
        }

        // 4. the cover itself
        if (heroAlpha > 0.01f) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .width(coverW)
                    .height(cover)
                    .graphicsLayer {
                        this.alpha = heroAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = heroFade, blendMode = BlendMode.DstIn)
                    }
                    .clipToBounds()
            ) {
                androidx.compose.animation.AnimatedContent(
                    targetState = shownCover,
                    transitionSpec = {
                        val time = tween<Float>(520, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                        (androidx.compose.animation.fadeIn(time) + androidx.compose.animation.scaleIn(time, initialScale = 1.07f))
                            .togetherWith(androidx.compose.animation.fadeOut(time))
                    },
                    label = "cover_switch",
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (motion && amp > 0.001f) {
                                val t = phase.value
                                val k = amp
                                val z = baseZoom + k * 0.03f * sin(t * 0.33f)
                                scaleX = z; scaleY = z
                                translationX = k * size.width * 0.014f * sin(t * 0.21f + 1f)
                                translationY = k * size.height * 0.010f * sin(t * 0.17f)
                                rotationZ = k * 0.45f * sin(t * 0.13f)
                            } else {
                                scaleX = 1f
                                scaleY = 1f
                                translationX = 0f
                                translationY = 0f
                                rotationZ = 0f
                            }
                        }
                ) { (cover, key) ->
                    AsyncImage(
                        model = remember(cover, key) {
                            ImageRequest.Builder(context).data(cover.ifBlank { null }).size(artworkResPx.coerceAtMost(1080))
                                .placeholderMemoryCacheKey(key).build()
                        },
                        fallback = painterResource(R.drawable.img_disc_placeholder),
                        error = painterResource(R.drawable.img_disc_placeholder),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (softModel != null) {
                    SoftBand(softModel, 16.dp, 0.68f, 0.84f)
                    SoftBand(softModel, 44.dp, 0.80f, 0.95f)
                }
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        if (amp < 0.02f) return@drawBehind
                        val cycle = 11f
                        val p = (phase.value % cycle) / cycle
                        val x = -size.width * 0.6f + p * size.width * 2.4f
                        drawRect(
                            brush = Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.11f * amp), Color.Transparent),
                                start = Offset(x, 0f),
                                end = Offset(x + size.width * 0.55f, size.height * 0.6f)
                            )
                        )
                    }
                )
            }
        }

        // 5. neutral shading only (no colour wash): keeps the status bar and the controls readable
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f),
                            0.14f to Color.Transparent,
                            0.55f to Color.Transparent,
                            0.70f to Color.Black.copy(alpha = 0.25f),
                            1f to Color.Black.copy(alpha = 0.40f)
                        )
                    )
                }
        )
    }
}

/** One blurred copy of the cover that fades in between [from] and [to] (fractions of the cover's height). */
@Composable
private fun SoftBand(model: ImageRequest, radius: Dp, from: Float, to: Float) {
    val mask = remember(from, to) { Brush.verticalGradient(*smoothStops(from, to, rising = true)) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(brush = mask, blendMode = BlendMode.DstIn)
            }
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().blur(radius)
        )
    }
}

/**
 * Colour stops of a smoothstep mask between [from] and [to] (0..1 of the height). [rising] = transparent to opaque,
 * otherwise opaque to transparent. Smoothstep has zero slope at both ends, which is what hides the start and end.
 */
private fun smoothStops(from: Float, to: Float, rising: Boolean, steps: Int = 14): Array<Pair<Float, Color>> {
    val out = ArrayList<Pair<Float, Color>>(steps + 3)
    out += 0f to Color.Black.copy(alpha = if (rising) 0f else 1f)
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val s = t * t * (3f - 2f * t)
        out += (from + (to - from) * t) to Color.Black.copy(alpha = if (rising) s else 1f - s)
    }
    out += 1f to Color.Black.copy(alpha = if (rising) 1f else 0f)
    return out.toTypedArray()
}


/**
 * Progressive blur for the bottom of a video canvas. A video surface can't be blurred in place or duplicated, so a
 * blurred copy of the cover fades in over the lower part of the frame (between [from] and [to] of its height) and the
 * video seems to melt into the player background. Needs Android 12+ (RenderEffect); draws nothing otherwise.
 */
@Composable
fun CanvasBottomBlur(
    url: String,
    modifier: Modifier = Modifier,
    from: Float = 0.76f,
    to: Float = 0.97f,
    radius: Dp = 26.dp
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || url.isBlank()) return
    val context = LocalContext.current
    val model = remember(url) {
        ImageRequest.Builder(context).data(url).size(384).allowRgb565(true).build()
    }
    Box(modifier) { SoftBand(model, radius, from, to) }
}
