package com.example.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.ImageRequest
import com.example.ui.theme.SongColorExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * SimpMusic `AppleMusicMeshBackdrop` port for Android/Compose:
 * - Averages artwork pixels into a 6x6 grid (bottom-up so row 0 matches the artwork bottom seam)
 * - Shifts & conditionally mirrors lower rows with a deterministic seed
 * - Resamples via cubic smoothstep to a 32x32 mesh texture + separate 32x1 topEdge strip
 * - Blurs at 44dp and crossfades smoothly over 900ms on track changes
 */
@Immutable
class AppleMusicMesh(
    val image: ImageBitmap,
    val topLuminance: Float,
    val topEdge: ImageBitmap
)

@Immutable
internal data class AppleMusicMeshData(
    val imagePixels: IntArray,
    val topEdgePixels: IntArray,
    val topLuminance: Float
)

internal const val APPLE_MESH_GRID = 6
internal const val APPLE_MESH_TEX = 32
internal const val APPLE_MESH_SOURCE_PX = 120
private const val APPLE_MESH_VIBRANCE = 1.04f
private const val APPLE_MESH_FLOOR = 0.035f
private const val APPLE_MESH_FADE_MS = 900
private val APPLE_MESH_BLUR = 18.dp
private val AppleMeshFallback = Color(0xFF0A0B0F)

const val APPLE_ARTWORK_FADE_FRACTION = 0.42f
private const val TOP_WASH_STEPS = 24
const val APPLE_TOP_WASH_MIN_ALPHA = 0.16f
const val APPLE_TOP_WASH_MAX_ALPHA = 0.65f
private const val FADE_EDGE_STEPS = 24

internal fun appleMeshSmoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

internal fun smoothScrimBrush(
    from: Color,
    to: Color,
    startFraction: Float = 0f,
    endFraction: Float = 1f,
    steps: Int = 24
): Brush = Brush.verticalGradient(
    colorStops = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val position = startFraction + (endFraction - startFraction) * t
        position to lerp(from, to, appleMeshSmoothstep(t))
    }
)

internal fun appleTopWashBrush(alpha: Float): Brush = Brush.verticalGradient(
    colorStops = Array(TOP_WASH_STEPS + 1) { i ->
        val p = i / TOP_WASH_STEPS.toFloat()
        p to Color.Black.copy(alpha = alpha * (1f - p).pow(1.5f))
    }
)

internal fun fadeEdgeStops(
    topStop: Float,
    bottomStop: Float
): Array<Pair<Float, Color>> = buildList {
    if (topStop > 0f) {
        for (i in 0..FADE_EDGE_STEPS) {
            val t = i / FADE_EDGE_STEPS.toFloat()
            add(topStop * t to Color.Black.copy(alpha = appleMeshSmoothstep(t)))
        }
    } else {
        add(0f to Color.Black)
    }
    if (bottomStop < 1f) {
        for (i in 0..FADE_EDGE_STEPS) {
            val t = i / FADE_EDGE_STEPS.toFloat()
            add(bottomStop + (1f - bottomStop) * t to Color.Black.copy(alpha = 1f - appleMeshSmoothstep(t)))
        }
    } else {
        add(1f to Color.Black)
    }
}.toTypedArray()

/** Smoothstep alpha mask at top/bottom bounds so artwork melts directly into [AppleMusicMeshBackdrop]. */
fun Modifier.appleMusicVerticalFadeEdges(
    topFade: Dp,
    bottomFade: Dp
): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val topPx = topFade.toPx().coerceAtMost(size.height / 2f)
        val bottomPx = bottomFade.toPx().coerceAtMost(size.height / 2f)
        val topStop = if (size.height > 0f) topPx / size.height else 0f
        val bottomStop = if (size.height > 0f) 1f - bottomPx / size.height else 1f
        drawRect(
            brush = Brush.verticalGradient(colorStops = fadeEdgeStops(topStop, bottomStop)),
            blendMode = BlendMode.DstIn
        )
    }

/** Smoothstep fade mask between any two explicit Y coordinates (used over Android SurfaceView motion artwork). */
fun Modifier.appleMusicFadeBetween(
    transparentAt: Dp,
    opaqueAt: Dp
): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = fadeEdgeStops(1f, 1f),
                startY = transparentAt.toPx(),
                endY = opaqueAt.toPx()
            ),
            blendMode = BlendMode.DstIn
        )
    }

private val meshLruCache = android.util.LruCache<String, AppleMusicMesh>(8)

@Composable
fun rememberAppleMusicMesh(
    artworkUrl: String?,
    seed: Int,
    enabled: Boolean = true
): AppleMusicMesh? {
    val context = LocalContext.current
    val cacheKey = remember(artworkUrl, seed) {
        if (artworkUrl.isNullOrBlank()) "" else "${SongColorExtractor.canonicalArtworkKey(artworkUrl)}#$seed"
    }
    var mesh by remember(cacheKey, enabled) {
        mutableStateOf(
            if (enabled && cacheKey.isNotEmpty()) meshLruCache.get(cacheKey) else null
        )
    }

    LaunchedEffect(cacheKey, enabled) {
        if (!enabled || artworkUrl.isNullOrBlank() || cacheKey.isEmpty()) {
            if (!enabled) mesh = null
            return@LaunchedEffect
        }
        meshLruCache.get(cacheKey)?.let { cached ->
            mesh = cached
            return@LaunchedEffect
        }
        val loader = Coil.imageLoader(context)
        val request = ImageRequest.Builder(context)
            .data(artworkUrl)
            .size(APPLE_MESH_SOURCE_PX)
            .allowHardware(false)
            .build()
        val drawable = withContext(Dispatchers.IO) {
            runCatching { (loader.execute(request) as? coil.request.SuccessResult)?.drawable }.getOrNull()
        } ?: return@LaunchedEffect

        val built = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = drawable.toBitmap(
                    width = APPLE_MESH_SOURCE_PX,
                    height = (APPLE_MESH_SOURCE_PX.toLong() *
                        drawable.intrinsicHeight.coerceAtLeast(1) /
                        drawable.intrinsicWidth.coerceAtLeast(1))
                        .toInt()
                        .coerceIn(1, APPLE_MESH_SOURCE_PX * 2),
                    config = Bitmap.Config.ARGB_8888
                )
                meshFromBitmap(bmp, seed)
            }.getOrNull()
        }
        if (built != null) {
            meshLruCache.put(cacheKey, built)
            mesh = built
        }
    }
    return mesh
}

@Composable
fun AppleMusicMeshBackdrop(
    mesh: AppleMusicMesh?,
    seam: Dp,
    modifier: Modifier = Modifier,
    topHold: Dp = 0.dp
) {
    var shown by remember { mutableStateOf(mesh) }
    var incoming by remember { mutableStateOf<AppleMusicMesh?>(null) }
    val fade = remember { Animatable(0f) }

    LaunchedEffect(mesh) {
        val next = mesh ?: return@LaunchedEffect
        incoming?.let { shown = it }
        incoming = null
        val current = shown
        if (next === current) return@LaunchedEffect
        if (current == null) {
            shown = next
            return@LaunchedEffect
        }
        incoming = next
        fade.snapTo(0f)
        fade.animateTo(1f, tween(APPLE_MESH_FADE_MS, easing = FastOutSlowInEasing))
        shown = next
        incoming = null
    }

    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    val blurModifier = if (caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(APPLE_MESH_BLUR)
    } else {
        Modifier
    }
    val bottomScrim = remember {
        smoothScrimBrush(
            from = Color.Black.copy(alpha = 0.24f),
            to = Color.Black.copy(alpha = 0.64f)
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(AppleMeshFallback)
            .then(blurModifier)
    ) {
        val seamY = seam.toPx().coerceIn(0f, size.height)
        val topHoldY = topHold.toPx().coerceIn(0f, seamY)

        fun drawOne(m: AppleMusicMesh, alpha: Float) {
            if (alpha <= 0.001f) return
            val w = size.width.roundToInt().coerceAtLeast(1)
            val s = seamY.roundToInt()
            val th = topHoldY.roundToInt().coerceIn(0, s)
            if (th > 0) {
                drawImage(
                    image = m.topEdge,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(APPLE_MESH_TEX, 1),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(w, th),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low
                )
            }
            if (s > th) {
                drawImage(
                    image = m.image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(APPLE_MESH_TEX, 1),
                    dstOffset = IntOffset(0, th),
                    dstSize = IntSize(w, s - th),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low
                )
            }
            drawImage(
                image = m.image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(APPLE_MESH_TEX, APPLE_MESH_TEX),
                dstOffset = IntOffset(0, s),
                dstSize = IntSize(w, (size.height.roundToInt() - s).coerceAtLeast(1)),
                alpha = alpha,
                filterQuality = FilterQuality.Low
            )
        }

        shown?.let { drawOne(it, 1f) }
        incoming?.let { drawOne(it, fade.value) }
        drawRect(brush = bottomScrim)
    }
}

internal fun meshFromBitmap(artwork: Bitmap, seed: Int): AppleMusicMesh? {
    if (artwork.width < 1 || artwork.height < 1) return null
    val w = artwork.width
    val h = artwork.height
    val pixels = IntArray(w * h)
    artwork.getPixels(pixels, 0, w, 0, 0, w, h)
    val data = buildAppleMusicMeshData(pixels, w, h, seed) ?: return null
    val imageBmp = Bitmap.createBitmap(
        data.imagePixels,
        APPLE_MESH_TEX,
        APPLE_MESH_TEX,
        Bitmap.Config.ARGB_8888
    ).asImageBitmap()
    val topBmp = Bitmap.createBitmap(
        data.topEdgePixels,
        APPLE_MESH_TEX,
        1,
        Bitmap.Config.ARGB_8888
    ).asImageBitmap()
    return AppleMusicMesh(imageBmp, data.topLuminance, topBmp)
}

internal fun buildAppleMusicMeshData(
    pixels: IntArray,
    width: Int,
    height: Int,
    seed: Int
): AppleMusicMeshData? {
    if (width < 1 || height < 1 || pixels.size < width * height) return null
    val cols = APPLE_MESH_GRID
    val rows = APPLE_MESH_GRID
    val cells = cols * rows
    val red = LongArray(cells)
    val green = LongArray(cells)
    val blue = LongArray(cells)
    val count = IntArray(cells)
    for (y in 0 until height) {
        val rowBase = ((height - 1 - y) * rows / height) * cols
        for (x in 0 until width) {
            val cell = rowBase + x * cols / width
            val pixel = pixels[y * width + x]
            red[cell] += ((pixel ushr 16) and 0xFF).toLong()
            green[cell] += ((pixel ushr 8) and 0xFF).toLong()
            blue[cell] += (pixel and 0xFF).toLong()
            count[cell]++
        }
    }
    val grid = IntArray(cells) { cell ->
        val n = count[cell].coerceAtLeast(1)
        liftedArgb(argb((red[cell] / n).toInt(), (green[cell] / n).toInt(), (blue[cell] / n).toInt()))
    }
    val topRow = (rows - 1) * cols until rows * cols
    val topPixels = topRow.sumOf { count[it].toLong() }.coerceAtLeast(1L)
    val topLuminance = (
        topRow.sumOf { 0.2126 * red[it] + 0.7152 * green[it] + 0.0722 * blue[it] } /
            topPixels / 255.0
        ).toFloat().coerceIn(0f, 1f)
    val texels = rotatedBelowSeam(grid, cols, rows, seed).resampled(cols, rows, APPLE_MESH_TEX)
    val topTexels = grid.copyOfRange((rows - 1) * cols, rows * cols)
        .resampled(cols, 1, APPLE_MESH_TEX)
        .copyOfRange(0, APPLE_MESH_TEX)
    return AppleMusicMeshData(texels, topTexels, topLuminance)
}

internal fun rotatedBelowSeam(
    grid: IntArray,
    cols: Int,
    rows: Int,
    seed: Int
): IntArray {
    if (rows <= 1) return grid
    val random = Random(seed)
    val mirror = random.nextBoolean()
    val shift = random.nextInt(cols)
    val out = grid.copyOf()
    for (row in 1 until rows) {
        val base = row * cols
        for (x in 0 until cols) {
            val src = if (mirror) cols - 1 - x else x
            out[base + x] = grid[base + (src + shift) % cols]
        }
    }
    return out
}

internal fun IntArray.resampled(
    cols: Int,
    rows: Int,
    size: Int
): IntArray {
    val out = IntArray(size * size)
    for (ty in 0 until size) {
        val fy = (ty + 0.5f) / size * rows - 0.5f
        val y0 = floor(fy).toInt().coerceIn(0, rows - 1)
        val y1 = (y0 + 1).coerceAtMost(rows - 1)
        val wy = appleMeshSmoothstep(fy - y0)
        for (tx in 0 until size) {
            val fx = (tx + 0.5f) / size * cols - 0.5f
            val x0 = floor(fx).toInt().coerceIn(0, cols - 1)
            val x1 = (x0 + 1).coerceAtMost(cols - 1)
            val wx = appleMeshSmoothstep(fx - x0)
            val top = lerpArgb(this[y0 * cols + x0], this[y0 * cols + x1], wx)
            val bottom = lerpArgb(this[y1 * cols + x0], this[y1 * cols + x1], wx)
            out[ty * size + tx] = lerpArgb(top, bottom, wy)
        }
    }
    return out
}

private fun lerpArgb(from: Int, to: Int, t: Float): Int {
    if (t <= 0f) return from
    if (t >= 1f) return to
    fun ch(shift: Int): Int {
        val a = (from ushr shift) and 0xFF
        val b = (to ushr shift) and 0xFF
        return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
    }
    return argb(ch(16), ch(8), ch(0))
}

private fun argb(red: Int, green: Int, blue: Int): Int =
    (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

internal fun liftedArgb(pixel: Int): Int {
    val r = ((pixel ushr 16) and 0xFF) / 255f
    val g = ((pixel ushr 8) and 0xFF) / 255f
    val b = (pixel and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val lightness = (maxC + minC) / 2f
    val delta = maxC - minC
    if (delta == 0f) {
        val grey = (lightness.coerceAtLeast(APPLE_MESH_FLOOR) * 255f).roundToInt()
        return argb(grey, grey, grey)
    }
    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val hue = when (maxC) {
        r -> ((g - b) / delta).mod(6f)
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    } * 60f
    val color = Color.hsl(
        hue = hue.mod(360f),
        saturation = (saturation * APPLE_MESH_VIBRANCE).coerceIn(0f, 1f),
        lightness = lightness.coerceIn(APPLE_MESH_FLOOR, 1f)
    )
    return argb(
        (color.red * 255f).roundToInt(),
        (color.green * 255f).roundToInt(),
        (color.blue * 255f).roundToInt()
    )
}
