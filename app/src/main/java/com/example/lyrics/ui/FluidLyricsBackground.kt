package com.example.lyrics.ui

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.sqrt

/**
 * The lyrics backdrop of the website (`.l-bg` in style.css):
 *
 *  - a dark tint of the cover's hue underneath (`hsl(hue 45% 8%)`)
 *  - the cover, blurred 70, saturated 1.8x, dimmed to 45% brightness, 85% opacity
 *  - turning slowly: one full revolution every 46 seconds, linear
 *
 * The image is blurred on its own layer and only that layer is rotated, so the blur is not recomputed per frame.
 * `showRotatingArtwork` is the "fluid" switch: off = still backdrop.
 */
@Composable
fun FluidLyricsBackground(
    accentColor: Color,
    /** Optional [c1, c2, c3] taken from the cover that is on screen; when given, the blobs use the cover's real colours. */
    paletteColors: List<Color>? = null,
    artworkUrl: String?,
    showRotatingArtwork: Boolean = true,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isResumed = com.example.ui.components.rememberIsResumed()
    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    val lightweight = com.example.ui.theme.LocalLightweightEffects.current || com.example.ui.theme.LocalSolidMaterial.current
    val animateNow = showRotatingArtwork && isPlaying && isResumed && !lightweight
    val angleState: androidx.compose.runtime.State<Float>? = if (animateNow) {
        val transition = rememberInfiniteTransition(label = "fluid_lyrics")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(46_000, easing = LinearEasing), RepeatMode.Restart),
            label = "fluid_rotation"
        )
    } else null

    // --c3: hsl(h 45% 8%), where h is the hue of the cover's dominant colour
    val base = remember(accentColor, paletteColors) {
        if (paletteColors != null && paletteColors.size >= 3) return@remember paletteColors[2]
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accentColor.toArgb(), hsv)
        Color.hsl(hsv[0], 0.45f, 0.08f)
    }
    val filter = remember { fluidColorFilter(saturation = 1.8f, brightness = 0.45f) }
    val context = LocalContext.current
    val blurSupported = caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Real fluid motion: soft colour blobs drifting on slow, never-repeating-looking paths (Apple Music style).
    // `phase` is read only inside the Canvas draw block, so animating them never recomposes anything.
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animateNow, caps.targetShaderFrameIntervalNs) {
        if (!animateNow) return@LaunchedEffect
        var last = 0L
        val intervalNs = caps.targetShaderFrameIntervalNs
        while (true) {
            withFrameNanos { n ->
                if (last == 0L) {
                    last = n
                } else if (n - last >= intervalNs) {
                    phase += ((n - last) / 1_000_000_000f).coerceAtMost(0.1f)
                    last = n
                }
            }
        }
    }
    val blobParams = remember {
        arrayOf(
            floatArrayOf(0.17f, 0.13f, 0.0f, 1.2f, 0.80f),
            floatArrayOf(0.11f, 0.19f, 2.1f, 0.4f, 0.70f),
            floatArrayOf(0.14f, 0.09f, 4.0f, 2.8f, 0.75f),
            floatArrayOf(0.08f, 0.15f, 1.0f, 3.9f, 0.60f),
            floatArrayOf(0.21f, 0.12f, 5.2f, 0.9f, 0.55f)
        )
    }
    val readabilityScrim = remember {
        Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.10f),
            1f to Color.Black.copy(alpha = 0.45f)
        )
    }
    val blobColors = remember(accentColor, paletteColors) {
        if (paletteColors != null && paletteColors.size >= 3) {
            val (c1, c2, c3) = paletteColors
            return@remember listOf(
                c1,
                c2,
                androidx.compose.ui.graphics.lerp(c1, c2, 0.5f),
                androidx.compose.ui.graphics.lerp(c2, c3, 0.5f),
                c1
            )
        }
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accentColor.toArgb(), hsv)
        fun shifted(dh: Float, s: Float, v: Float) =
            Color.hsv(((hsv[0] + dh) % 360f + 360f) % 360f, (hsv[1] * s).coerceIn(0.35f, 1f), v)
        listOf(
            shifted(0f, 1.0f, 0.95f),
            shifted(38f, 0.95f, 0.85f),
            shifted(-38f, 0.95f, 0.80f),
            shifted(180f, 0.70f, 0.55f),
            shifted(12f, 1.0f, 0.55f)
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(base)
            .clipToBounds()
    ) {
        if (!artworkUrl.isNullOrBlank()) {
            // A square as big as the screen's diagonal always covers the screen while it turns.
            val w = maxWidth.value
            val h = maxHeight.value
            val side = (sqrt(w * w + h * h) * 1.02f).dp
            val request = remember(artworkUrl, blurSupported) {
                ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .crossfade(600)
                    // Heavily blurred 70.dp backdrop: 256px RGB_565 looks identical after blur with far less VRAM & GPU load
                    .size(if (blurSupported) 256 else 48, if (blurSupported) 256 else 48)
                    .allowRgb565(true)
                    .build()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .requiredSize(side)
                    .graphicsLayer {
                        rotationZ = if (showRotatingArtwork) (angleState?.value ?: 0f) else 0f
                        alpha = 0.55f
                    }
            ) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = filter,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (blurSupported) Modifier.blur(46.dp, BlurredEdgeTreatment.Unbounded) else Modifier)
                )
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val big = max(w, h)
            val t = phase
            blobColors.forEachIndexed { i, color ->
                val p = blobParams[i]
                val cx = w * (0.5f + 0.42f * sin(t * p[0] + p[2]))
                val cy = h * (0.5f + 0.42f * cos(t * p[1] + p[3]))
                val r = big * p[4] * (1f + 0.08f * sin(t * 0.3f + i))
                val baseAlpha = if (i == 3) 0.45f else 0.70f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = baseAlpha),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = r
                    ),
                    radius = r,
                    center = Offset(cx, cy)
                )
            }
            // keep white lyrics readable: darker towards the bottom
            drawRect(brush = readabilityScrim)
        }
    }
}

/** CSS `saturate(s) brightness(b)` as a colour matrix (same luminance weights as the CSS spec). */
private fun fluidColorFilter(saturation: Float, brightness: Float): ColorFilter {
    val s = saturation
    val b = brightness
    val m = floatArrayOf(
        (0.213f + 0.787f * s) * b, (0.715f - 0.715f * s) * b, (0.072f - 0.072f * s) * b, 0f, 0f,
        (0.213f - 0.213f * s) * b, (0.715f + 0.285f * s) * b, (0.072f - 0.072f * s) * b, 0f, 0f,
        (0.213f - 0.213f * s) * b, (0.715f - 0.715f * s) * b, (0.072f + 0.928f * s) * b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    return ColorFilter.colorMatrix(ColorMatrix(m))
}
