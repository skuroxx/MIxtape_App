package com.example.ui.applemusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAU = 6.2831855f

/** Every knob of the background. The defaults are the values from the design brief. */
@Immutable
data class FluidMeshSpec(
    /** Colour boost applied to the blended artwork inside the shader (1 = unchanged). */
    val saturation: Float = 1.6f,
    /** Extra colour-matrix lift applied after the blur, which averages colours and so dulls them (1 = none). */
    val postBlurSaturation: Float = 1.2f,
    /** RenderEffect blur radius in px, applied on top of the swirled layers (90..115 looks right). */
    val blurRadiusPx: Float = 100f,
    /** Black scrim over the mesh so white text and controls stay crisp. */
    val scrimAlpha: Float = 0.28f,
    /** One full rotation / breath / drift cycle. */
    val loopMillis: Int = 25_000,
    /** Cross-fade between two covers when the song changes. */
    val crossfadeMillis: Int = 900,
    /** The cover is shrunk to this many px before it is handed to the GPU; the blur makes more detail pointless. */
    val sampleSizePx: Int = 128
)

/**
 * Apple-Music-style fluid mesh behind the Now Playing screen.
 *
 *  - Android 13+ (API 33): an AGSL [RuntimeShader] samples the cover four times (zoomed 1.7x-2.4x, each aimed at a
 *    different corner, rotated and twisted by a radial swirl), blends them with colour-weighted sine masks into a
 *    liquid gradient, boosts the saturation 1.6x, and the layer is then blurred with [RenderEffect.createBlurEffect]
 *    followed by a small colour-matrix lift. Rotation, breathing and drift run on three 25 s infinite transitions and
 *    loop seamlessly.
 *  - Android 12 and older, Studio previews, or a device whose GPU driver rejects the shader: colours extracted with
 *    [Palette] are drawn as drifting radial gradients. It never throws.
 *  - A dark scrim ([FluidMeshSpec.scrimAlpha]) is laid on top in both cases.
 *
 * @param artwork the cover; when it changes the old mesh cross-fades into the new one.
 */
@Composable
fun FluidMeshBackground(
    artwork: ImageBitmap?,
    modifier: Modifier = Modifier,
    spec: FluidMeshSpec = FluidMeshSpec(),
    /** false = the mesh holds its exact current shape (song paused, app in the background) and costs nothing. */
    animate: Boolean = true
) {
    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    val isResumed = com.example.ui.components.rememberIsResumed()
    // One clock for the whole background, shared by the cross-fading old and new mesh so they never drift apart.
    val clock = rememberMeshClock(animate && isResumed)
    // Studio's layout preview and low-RAM / pre-Android 13 devices use the lightweight Palette radial gradient tier.
    val inPreview = LocalInspectionMode.current
    val useAgsl = caps.canUseAgsl && !inPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    Box(modifier.background(MeshBaseColor)) {
        Crossfade(
            targetState = artwork,
            animationSpec = tween(spec.crossfadeMillis),
            modifier = Modifier.fillMaxSize(),
            label = "fluid_mesh_crossfade"
        ) { art ->
            when {
                art == null -> Box(Modifier.fillMaxSize())
                useAgsl ->
                    AgslMeshOrFallback(art, spec, clock, Modifier.fillMaxSize())
                else -> PaletteMesh(art, spec, clock, Modifier.fillMaxSize())
            }
        }
        // Legibility scrim: a touch lighter at the top, a touch heavier behind the controls at the bottom.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = (spec.scrimAlpha * 0.55f).coerceIn(0f, 1f)),
                            Color.Black.copy(alpha = spec.scrimAlpha.coerceIn(0f, 1f)),
                            Color.Black.copy(alpha = (spec.scrimAlpha * 1.5f).coerceIn(0f, 1f))
                        )
                    )
                )
        )
    }
}

private val MeshBaseColor = Color(0xFF101014)

/* ------------------------------------------------------------------------------------------------------------ AGSL */

/**
 * Layer maths: screen position -> aspect-correct centred coordinates -> offset -> rotate -> radial swirl (strongest in
 * the middle, zero at radius 0.75) -> zoom -> sample the cover. Four layers with different zoom / angle / twist are
 * mixed with slowly moving sine weights, which gives soft colour blobs instead of a recognisable picture.
 * `rotation`, `breath` and `drift` run 0..2pi once per loop, so every sin()/cos() lines up again at the seam.
 */
private const val FLUID_MESH_AGSL = """
uniform shader artwork;
uniform float2 resolution;
uniform float2 imageSize;
uniform float rotation;
uniform float breath;
uniform float drift;
uniform float saturation;

float2 rot(float2 p, float a) {
    float c = cos(a);
    float s = sin(a);
    return float2(c * p.x - s * p.y, s * p.x + c * p.y);
}

float3 sampleLayer(float2 q, float scale, float angle, float2 offset, float twist) {
    float2 p = rot(q - offset, angle);
    float k = 1.0 - smoothstep(0.0, 0.75, length(p));
    p = rot(p, twist * k * k);
    // The bitmap shader mirrors outside 0..1, so layers pushed towards a corner never smear the edge pixels.
    return artwork.eval((p / scale + 0.5) * imageSize).rgb;
}

// Colourful samples count more than grey / black ones; otherwise a cover with dark hair and a white dress averages
// into mud. 0.10 keeps a neutral cover from collapsing to nothing.
float vibrance(float3 c) {
    float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    return pow(0.10 + chroma, 1.5);
}

half4 main(float2 fragCoord) {
    float2 q = (fragCoord - 0.5 * resolution) / max(resolution.x, resolution.y);

    float s = 1.0 + 0.10 * sin(breath);
    float2 d0 = 0.06 * float2(cos(drift), sin(drift));
    float2 d1 = 0.07 * float2(sin(drift + 2.1), cos(drift + 2.1));
    float2 d2 = 0.05 * float2(cos(drift + 4.2), sin(drift + 4.2));
    float2 d3 = 0.06 * float2(sin(drift + 5.5), cos(drift + 5.5));

    // Each layer looks at a different corner of the cover (zoomed 1.7x-2.4x), so the mesh carries the cover's edge
    // colours too and not just whatever sits in the middle (a face, a dress...).
    float3 c0 = sampleLayer(q, 2.4 * s, rotation,       d0 + float2( 0.22, -0.22),  2.6);
    float3 c1 = sampleLayer(q, 2.0 / s, 2.1 - rotation, d1 + float2(-0.22,  0.22), -3.2);
    float3 c2 = sampleLayer(q, 2.2 * s, 4.2 + rotation, d2 + float2( 0.22,  0.22),  3.4);
    float3 c3 = sampleLayer(q, 1.7 / s, 5.3 - rotation, d3 + float2(-0.22, -0.22), -2.4);

    float w0 = 0.55 + 0.45 * sin(q.x *  3.1 + q.y *  2.3 + rotation);
    float w1 = 0.55 + 0.45 * sin(q.x * -2.7 + q.y *  3.4 - rotation + 1.7);
    float w2 = 0.55 + 0.45 * sin(q.x *  2.2 - q.y *  3.0 + drift + 3.1);
    float w3 = 0.55 + 0.45 * sin(q.x * -3.3 - q.y *  2.1 - drift + 4.6);
    w0 *= w0 * vibrance(c0);
    w1 *= w1 * vibrance(c1);
    w2 *= w2 * vibrance(c2);
    w3 *= w3 * vibrance(c3);
    float3 col = (c0 * w0 + c1 * w1 + c2 * w2 + c3 * w3) / (w0 + w1 + w2 + w3);

    float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(float3(luma), col, saturation), 0.0, 1.0);
    return half4(half3(col), 1.0);
}
"""

/** Builds the shader; null when this device's GPU driver rejects it, so the caller can use the Palette mesh instead. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createMeshShader(bitmap: Bitmap, saturation: Float): RuntimeShader? = runCatching {
    RuntimeShader(FLUID_MESH_AGSL).apply {
        setInputShader("artwork", BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR))
        setFloatUniform("imageSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        setFloatUniform("saturation", saturation)
        // Dry-run uniforms so a bad shader fails here, not in the middle of a frame.
        setFloatUniform("resolution", 1f, 1f)
        setFloatUniform("rotation", 0f)
        setFloatUniform("breath", 0f)
        setFloatUniform("drift", 0f)
    }
}.getOrNull()

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslMeshOrFallback(artwork: ImageBitmap, spec: FluidMeshSpec, clock: State<Float>, modifier: Modifier) {
    val bitmap = remember(artwork, spec.sampleSizePx) { artwork.asAndroidBitmap().toSoftwareSample(spec.sampleSizePx) }
    val shader = remember(bitmap, spec.saturation) { createMeshShader(bitmap, spec.saturation) }
    if (shader == null) {
        PaletteMesh(artwork, spec, clock, modifier)
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    val blur = remember(spec.blurRadiusPx, spec.postBlurSaturation) {
        val blurEffect = RenderEffect.createBlurEffect(spec.blurRadiusPx, spec.blurRadiusPx, Shader.TileMode.MIRROR)
        val lift = ColorMatrix().apply { setSaturation(spec.postBlurSaturation) }
        // createChainEffect(outer, inner): the blur runs first, then the colour lift is applied to its result.
        RenderEffect.createChainEffect(
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(lift)),
            blurEffect
        ).asComposeRenderEffect()
    }
    // Three phases of the same loop, offset by a third each, for rotation, scale and UV offset (read in draw only).

    Box(
        modifier
            .graphicsLayer { renderEffect = blur }
            .drawBehind {
                // Only the draw phase reads the animated values: the composable itself never recomposes per frame.
                val cycle = clock.value / (spec.loopMillis / 1000f)
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("rotation", phaseOf(cycle, 0f))
                shader.setFloatUniform("breath", phaseOf(cycle, 1f / 3f))
                shader.setFloatUniform("drift", phaseOf(cycle, 2f / 3f))
                drawRect(brush)
            }
    )
}

/** 0 -> 2pi once per cycle, shifted by [offset] cycles. Whole cycles wrap, so the loop is seamless. */
private fun phaseOf(cycles: Float, offset: Float): Float {
    val f = (cycles + offset) % 1f
    return (if (f < 0f) f + 1f else f) * TAU
}

/**
 * Seconds of animation time. It advances only while [running] and continues from the exact same value when it is
 * switched back on, so pausing the music / leaving the app freezes the mesh without a jump on resume (an
 * infinite transition would restart from zero). Ticks at ~30 Hz: a 25 s loop under a 140 px blur looks identical,
 * and it halves the GPU work on 60-120 Hz screens.
 */
@Composable
private fun rememberMeshClock(running: Boolean): State<Float> {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { n ->
                if (last == 0L) {
                    last = n
                } else if (n - last >= 32_000_000L) {
                    seconds.floatValue += ((n - last) / 1_000_000_000f).coerceAtMost(0.1f)
                    last = n
                }
            }
        }
    }
    return seconds
}

/* ------------------------------------------------------------------------------------------------ Palette fallback */

@Immutable
private class MeshPalette(val base: Color, val blobs: List<Color>)

/** Four vivid colours (saturation x1.6, lightness kept out of the muddy extremes) and a dark base from the cover. */
private fun extractMeshPalette(cover: Bitmap, saturation: Float): MeshPalette {
    val palette = Palette.from(cover.toSoftwareSample(112)).maximumColorCount(24).generate()
    val dominant = palette.getDominantColor(0xFF2A2A30.toInt())
    fun vivid(argb: Int): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = (hsl[1] * saturation).coerceIn(0f, 1f)
        hsl[2] = hsl[2].coerceIn(0.22f, 0.62f)
        return Color(ColorUtils.HSLToColor(hsl))
    }
    val blobs = listOf(
        vivid(palette.getVibrantColor(dominant)),
        vivid(palette.getLightVibrantColor(palette.getMutedColor(dominant))),
        vivid(palette.getDarkVibrantColor(dominant)),
        vivid(palette.getMutedColor(dominant))
    )
    val base = Color(ColorUtils.blendARGB(palette.getDarkMutedColor(dominant), Color.Black.toArgb(), 0.45f))
    return MeshPalette(base, blobs)
}

/** API < 33 (and previews): drifting radial gradients from the cover's [Palette]. No RuntimeShader, no RenderEffect. */
@Composable
private fun PaletteMesh(artwork: ImageBitmap, spec: FluidMeshSpec, clock: State<Float>, modifier: Modifier) {
    val palette by produceState<MeshPalette?>(initialValue = null, artwork, spec.saturation) {
        value = withContext(Dispatchers.Default) {
            runCatching { extractMeshPalette(artwork.asAndroidBitmap(), spec.saturation) }.getOrNull()
        }
    }
    val colors = palette
    Box(
        modifier.drawBehind {
            if (colors == null) return@drawBehind
            val phase = phaseOf(clock.value / (spec.loopMillis / 1000f), 0f)
            drawRect(colors.base)
            val longSide = max(size.width, size.height)
            // Whole-number multiples of the phase keep the 25 s loop seamless; neighbours move in opposite directions.
            val spin = floatArrayOf(1f, -1f, 1f, -1f)
            val start = floatArrayOf(0f, 1.6f, 3.1f, 4.7f)
            colors.blobs.forEachIndexed { i, color ->
                val angle = phase * spin[i] + start[i]
                val center = Offset(
                    x = size.width * (0.5f + 0.38f * cos(angle)),
                    y = size.height * (0.5f + 0.34f * sin(angle * 1f + i))
                )
                val radius = longSide * (0.78f + 0.08f * sin(phase + i * 1.3f))
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0f)),
                        center = center,
                        radius = radius
                    )
                )
            }
        }
    )
}

/* ------------------------------------------------------------------------------------------------------- helpers */

/** A software ARGB_8888 copy no larger than [maxSide] px (Palette and BitmapShader sampling want that, not HARDWARE). */
private fun Bitmap.toSoftwareSample(maxSide: Int): Bitmap {
    val isHardware = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
        config == Bitmap.Config.HARDWARE
    val soft = if (isHardware) copy(Bitmap.Config.ARGB_8888, false) ?: this else this
    val longest = max(soft.width, soft.height)
    if (longest <= 0 || maxSide <= 0) return soft
    val scale = maxSide.toFloat() / longest
    if (scale >= 1f) return soft
    return Bitmap.createScaledBitmap(
        soft,
        (soft.width * scale).roundToInt().coerceAtLeast(1),
        (soft.height * scale).roundToInt().coerceAtLeast(1),
        true
    )
}

/** Loads a cover through Coil as a software bitmap (never HARDWARE), small because it is only used blurred. */
suspend fun Context.loadArtworkBitmap(data: Any?, sizePx: Int = 256): ImageBitmap? {
    if (data == null) return null
    val request = ImageRequest.Builder(this).data(data).size(sizePx).allowHardware(false).build()
    val result = imageLoader.execute(request) as? SuccessResult ?: return null
    return result.drawable.toBitmap().asImageBitmap()
}

/**
 * The cover for [data] (a URL, Uri, File...). Keeps showing the previous cover while the next one loads, so the mesh
 * never flashes to empty between songs.
 */
@Composable
fun rememberArtworkBitmap(data: Any?, sizePx: Int = 256): ImageBitmap? {
    val context = LocalContext.current
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(data, sizePx) {
        context.loadArtworkBitmap(data, sizePx)?.let { current = it }
    }
    return current
}
