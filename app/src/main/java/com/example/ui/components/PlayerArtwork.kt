package com.example.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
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
    var lastBlurCacheKey by remember { mutableStateOf<coil.memory.MemoryCache.Key?>(null) }

    val heroModel = remember(heroUrl, artworkResPx, caps.isLowRam) {
        ImageRequest.Builder(context)
            .data(heroUrl.ifBlank { null })
            .size(artworkResPx.coerceAtMost(1080))
            .allowRgb565(caps.isLowRam)
            .apply { if (heroUrl.isNotBlank() && lastHeroCacheKey != null && lastHeroTrackUrl == url) placeholderMemoryCacheKey(lastHeroCacheKey) }
            .crossfade(MxMotion.ARTWORK_MS)
            .build()
    }
    val blurModel = remember(url) {
        ImageRequest.Builder(context)
            .data(url.ifBlank { null })
            .size(160)
            .allowRgb565(true)
            .apply { if (url.isNotBlank() && lastBlurCacheKey != null) placeholderMemoryCacheKey(lastBlurCacheKey) }
            .crossfade(360)
            .build()
    }
    val softModel = remember(heroUrl, artworkResPx, softBlur, showHero) {
        if (!softBlur || !showHero) null
        else ImageRequest.Builder(context)
            .data(heroUrl.ifBlank { null })
            .size(artworkResPx.coerceAtMost(384))
            .allowRgb565(true)
            .build()
    }
    val heroFade = remember(softBlur) { Brush.verticalGradient(*smoothStops(if (softBlur) 0.74f else 0.70f, 1f, rising = false)) }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(c3State.value)
            }
    ) {
        val coverW = maxWidth
        val cover = edgeArtHeightDp(maxWidth.value, maxHeight.value).dp

        // 2. fluid colour blobs (static gradient wash when static mode is on)
        Box(
            Modifier.fillMaxSize().drawBehind {
                val c1 = c1State.value
                val c2 = c2State.value
                val c3 = c3State.value
                if (staticMode) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to c1.copy(alpha = 0.38f),
                            0.55f to c2.copy(alpha = 0.22f),
                            1.0f to c3
                        )
                    )
                    return@drawBehind
                }
                val t = phase.value
                val r = size.maxDimension * 0.78f
                fun blob(color: Color, cx: Float, cy: Float, a: Float) {
                    val c = Offset(cx, cy)
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color.copy(alpha = a), Color.Transparent), center = c, radius = r),
                        radius = r, center = c
                    )
                }
                blob(c1, size.width * (0.05f + 0.26f * sin(t * 0.11f)), size.height * (0.12f + 0.12f * cos(t * 0.09f)), 0.80f)
                blob(c2, size.width * (0.95f + 0.24f * cos(t * 0.08f)), size.height * (0.45f + 0.14f * sin(t * 0.10f)), 0.70f)
                blob(c1, size.width * (0.35f + 0.28f * sin(t * 0.07f + 2f)), size.height * (1.0f + 0.10f * cos(t * 0.12f)), 0.60f)
            }
        )

        // 3. the soft glowing layer behind the cover (RenderEffect blur needs Android 12+ and a capable GPU/RAM; omitted
        //    on low-RAM & solid mode). Ratios live in AmbientBackdropSpec: 1.5x enlarged, blurred by 16 % of the
        //    screen's shorter side, saturation 1.25, then a 30 % black scrim so text on top stays readable.
        if (!staticMode && caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val ambientBlur = remember(configuration.screenWidthDp, configuration.screenHeightDp) {
                AmbientBackdropSpec.blurRadiusDp(minOf(configuration.screenWidthDp, configuration.screenHeightDp).toFloat()).dp
            }
            AsyncImage(
                model = blurModel,
                onSuccess = { state -> lastBlurCacheKey = state.result.memoryCacheKey },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = remember {
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(AmbientBackdropSpec.SATURATION) })
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = AmbientBackdropSpec.SCALE; scaleY = AmbientBackdropSpec.SCALE }
                    .blur(ambientBlur)
                    .alpha(AmbientBackdropSpec.LAYER_ALPHA)
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = AmbientBackdropSpec.SCRIM_ALPHA)))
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
                AsyncImage(
                    model = heroModel,
                    onSuccess = { state ->
                        lastHeroCacheKey = state.result.memoryCacheKey
                        lastHeroTrackUrl = url
                    },
                    onError = { if (heroIndex < chain.lastIndex) heroIndex++ },
                    placeholder = if (lastHeroCacheKey == null || heroUrl.isBlank()) painterResource(R.drawable.img_disc_placeholder) else null,
                    error = painterResource(R.drawable.img_disc_placeholder),
                    fallback = painterResource(R.drawable.img_disc_placeholder),
                    contentDescription = null,
                    alignment = Alignment.Center,
                    contentScale = ContentScale.Crop,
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
                )
                if (softModel != null) {
                    SoftBand(softModel, 4.dp, 0.78f, 0.98f)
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

        // 5. scrims drawn in drawBehind so c3State animations never trigger recomposition
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val c3 = c3State.value
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.50f),
                            0.08f to Color.Black.copy(alpha = 0.22f),
                            0.16f to Color.Transparent,
                            0.52f to Color.Transparent,
                            0.62f to c3.copy(alpha = 0.06f),
                            0.72f to c3.copy(alpha = 0.22f),
                            0.80f to c3.copy(alpha = 0.42f),
                            0.88f to c3.copy(alpha = 0.64f),
                            0.95f to c3.copy(alpha = 0.80f),
                            1f to c3.copy(alpha = 0.88f)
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
