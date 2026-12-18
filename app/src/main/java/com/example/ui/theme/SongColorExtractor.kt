package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Authoritative album colour palette extracted once per unique artwork:
 * - [accent]: vivid readable tint for controls, highlights, and MaterialTheme primary
 * - [c1]: primary atmospheric glow colour
 * - [c2]: secondary harmonic tint
 * - [c3]: deep dark canvas/scrim base
 */
@Immutable
data class AlbumColorPalette(
    val accent: Color,
    val c1: Color,
    val c2: Color,
    val c3: Color
) {
    companion object {
        val Default = AlbumColorPalette(
            accent = MixtapeCobalt,
            c1 = Color(0xFF3A4A5E),
            c2 = Color(0xFF2A3548),
            c3 = Color(0xFF030303)
        )
    }
}

/**
 * Shared live colour state provided once near the root of the UI tree and consumed by
 * Home, Mini-Player, and Now Playing without triggering duplicate extractions or root recompositions.
 *
 * Read `.value` on the animated [State] properties inside `drawBehind` / `graphicsLayer` or leaf
 * composables so colour transitions animate at 60fps without recomposing screens.
 */
@Stable
class AlbumColorState(
    initialPalette: AlbumColorPalette = AlbumColorPalette.Default,
    val animatedAccent: State<Color>,
    val animatedC1: State<Color>,
    val animatedC2: State<Color>,
    val animatedC3: State<Color>,
    targetPaletteState: State<AlbumColorPalette>
) {
    val targetPalette: AlbumColorPalette by targetPaletteState
}

val LocalAlbumColorState = compositionLocalOf<AlbumColorState?> { null }

/**
 * Single authoritative album-colour extraction pipeline for the entire application.
 *
 * Guarantees:
 * - Canonicalises CDN artwork URLs (Google `=w...-h...`, `=s...`, Apple `NxNbb`, YouTube `vi/<id>`)
 *   so thumbnail and full-res variants of the same cover share ONE cache entry and ONE decode.
 * - Strictly downsamples any decoded or memory-cached drawable to <= 64x64 non-hardware bitmap
 *   on [Dispatchers.Default] before pixel scanning (max 4,096 pixels / 16 KB buffer).
 * - Deduplicates simultaneous in-flight requests via [CompletableDeferred].
 * - Caches extracted palettes in a bounded [LruCache] (128 entries) keyed by canonical URL and track ID.
 */
object SongColorExtractor {

    private const val MAX_CACHE_ENTRIES = 128
    private const val MAX_KEY_CACHE_ENTRIES = 256
    private const val DECODE_SIZE_PX = 64
    private const val HUE_BUCKETS = 24
    private const val PALETTE_BINS = 12

    private val paletteCache = LruCache<String, AlbumColorPalette>(MAX_CACHE_ENTRIES)
    private val trackKeyCache = LruCache<String, String>(MAX_CACHE_ENTRIES)
    private val canonicalKeyCache = LruCache<String, String>(MAX_KEY_CACHE_ENTRIES)
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<AlbumColorPalette>>()
    private val extractionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val googleSizeRegex = Regex("=[ws]\\d+[^/?#]*")
    private val appleSizeRegex = Regex("""\d+x\d+bb(?:-\d+)?\.\w+""")
    private val ytThumbRegex = Regex("""https?://i\d?\.ytimg\.com/vi(?:_webp)?/([^/]+)/[a-z0-9]+\.(?:jpg|webp)""")

    private val curatedVibrants = listOf(
        Color(0xFF3E5BFF), Color(0xFF0A84FF), Color(0xFF30D158), Color(0xFFFF9F0A),
        Color(0xFFBF5AF2), Color(0xFFFF375F), Color(0xFF5E5CE6), Color(0xFF64D2FF)
    )

    /**
     * Maps any CDN resolution variant of the same cover art to one canonical cache key.
     * Prevents re-decoding and re-extracting when switching between list thumbnails (120-544px)
     * and player hero artwork (1080-2048px) of the exact same cover.
     */
    fun canonicalArtworkKey(url: String?, trackId: String? = null): String {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) {
            return trackId?.takeIf { it.isNotBlank() }?.let { "track:$it" }.orEmpty()
        }
        canonicalKeyCache.get(clean)?.let { return it }
        val resolved = when {
            ytThumbRegex.find(clean) != null -> "yt:${ytThumbRegex.find(clean)!!.groupValues[1]}"
            clean.contains("googleusercontent.com") || clean.contains("ggpht.com") ->
                "g:${googleSizeRegex.replace(clean, "")}"
            clean.contains("mzstatic.com") ->
                "apple:${appleSizeRegex.replace(clean, "bb.jpg")}"
            else -> clean
        }
        canonicalKeyCache.put(clean, resolved)
        return resolved
    }

    /** Cached accent colour for [url] / [trackId], or null on cache miss. */
    fun cached(url: String?, trackId: String? = null): Color? =
        cachedPalette(url, trackId)?.accent

    /** Cached full [AlbumColorPalette] for [url] / [trackId], or null on cache miss. */
    fun cachedPalette(url: String?, trackId: String? = null): AlbumColorPalette? {
        val canon = canonicalArtworkKey(url, trackId)
        if (canon.isNotEmpty()) {
            paletteCache.get(canon)?.let { return it }
        }
        val cleanTrack = trackId?.takeIf { it.isNotBlank() } ?: return null
        val mappedCanon = trackKeyCache.get(cleanTrack)
        if (mappedCanon != null && (canon.isEmpty() || mappedCanon == canon || mappedCanon.startsWith("yt:"))) {
            paletteCache.get(mappedCanon)?.let { return it }
        }
        return paletteCache.get("track:$cleanTrack")
    }

    /** Only used when a cover cannot be loaded at all (offline, broken URL). */
    fun getDeterministicAccent(key: String): Color {
        if (key.isBlank()) return curatedVibrants.first()
        return curatedVibrants[abs(key.hashCode()) % curatedVibrants.size]
    }

    /**
     * Returns true when [a] and [b] differ enough visually to warrant animating or updating theme tokens.
     * Suppresses jitter when consecutive tracks share nearly identical hues/shades.
     */
    fun isColorNoticeablyDifferent(a: Color?, b: Color?, threshold: Float = 0.055f): Boolean {
        if (a == null && b == null) return false
        if (a == null || b == null) return true
        val dr = abs(a.red - b.red)
        val dg = abs(a.green - b.green)
        val db = abs(a.blue - b.blue)
        return (dr + dg + db) / 3f >= threshold
    }

    suspend fun extractVibrantColor(context: Context, url: String?, trackId: String? = null): Color =
        extractPalette(context, url, trackId).accent

    /**
     * Extracts (or reuses cached) [AlbumColorPalette] off the main thread with request deduplication.
     * Never throws; returns a deterministic fallback if artwork is missing or unreadable.
     */
    suspend fun extractPalette(
        context: Context,
        url: String?,
        trackId: String? = null
    ): AlbumColorPalette {
        if (url.isNullOrBlank()) {
            val fallback = getDeterministicAccent(trackId.orEmpty())
            return AlbumColorPalette.Default.copy(accent = fallback)
        }
        cachedPalette(url, trackId)?.let { return it }

        val canon = canonicalArtworkKey(url, trackId)
        val appContext = context.applicationContext

        val mine = CompletableDeferred<AlbumColorPalette>()
        val existing = inflight.putIfAbsent(canon, mine)
        if (existing != null && !existing.isCompleted) {
            return try {
                existing.await()
            } catch (_: CancellationException) {
                throw CancellationException("Colour extraction cancelled")
            } catch (_: Throwable) {
                AlbumColorPalette.Default.copy(accent = getDeterministicAccent(canon))
            }
        }

        if (existing != null) {
            inflight[canon] = mine
        }

        extractionScope.launch {
            try {
                cachedPalette(url, trackId)?.let { hit ->
                    mine.complete(hit)
                    return@launch
                }
                val request = ImageRequest.Builder(appContext)
                    .data(url)
                    .allowHardware(false)
                    .allowRgb565(false)
                    .size(DECODE_SIZE_PX, DECODE_SIZE_PX)
                    .scale(Scale.FILL)
                    .precision(Precision.EXACT)
                    .build()

                val result = runCatching { appContext.imageLoader.execute(request) }.getOrNull()
                val palette = if (result is SuccessResult) {
                    withContext(Dispatchers.Default) {
                        val sampledBmp = toDownsampled64Bitmap(result.drawable)
                        paletteFromBitmap(sampledBmp)
                    }.also { extracted ->
                        paletteCache.put(canon, extracted)
                        if (!trackId.isNullOrBlank()) {
                            trackKeyCache.put(trackId, canon)
                            paletteCache.put("track:$trackId", extracted)
                        }
                    }
                } else {
                    AlbumColorPalette.Default.copy(accent = getDeterministicAccent(canon))
                }
                mine.complete(palette)
            } catch (_: Throwable) {
                mine.complete(AlbumColorPalette.Default.copy(accent = getDeterministicAccent(canon)))
            } finally {
                inflight.remove(canon, mine)
            }
        }

        return mine.await()
    }

    /** Guarantees a software ARGB_8888 bitmap at most 64x64 even if Coil returned a larger memory-cached drawable. */
    private fun toDownsampled64Bitmap(drawable: Drawable): Bitmap {
        val raw = (drawable as? BitmapDrawable)?.bitmap
        if (raw != null && !raw.isRecycled) {
            val isHardware = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                raw.config == Bitmap.Config.HARDWARE
            val soft = if (isHardware) {
                raw.copy(Bitmap.Config.ARGB_8888, false) ?: raw
            } else {
                raw
            }
            if (soft.width <= DECODE_SIZE_PX && soft.height <= DECODE_SIZE_PX) {
                return soft
            }
            val scaled = Bitmap.createScaledBitmap(soft, DECODE_SIZE_PX, DECODE_SIZE_PX, true)
            if (soft !== raw && scaled !== soft) soft.recycle()
            return scaled
        }
        return drawable.toBitmap(DECODE_SIZE_PX, DECODE_SIZE_PX, Bitmap.Config.ARGB_8888)
    }

    /** Single-pass colour extraction producing both the vivid UI accent and 3-stop backdrop palette. */
    internal fun paletteFromBitmap(bitmap: Bitmap): AlbumColorPalette {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 1 || h < 1) return AlbumColorPalette.Default

        val x0 = (w * 0.06f).toInt()
        val x1 = (w * 0.94f).toInt().coerceAtLeast(x0 + 1)
        val y0 = (h * 0.14f).toInt()
        val y1 = (h * 0.86f).toInt().coerceAtLeast(y0 + 1)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val hueWeight = FloatArray(HUE_BUCKETS)
        val hueSumS = FloatArray(HUE_BUCKETS)
        val hueSumV = FloatArray(HUE_BUCKETS)
        val hueSumH = FloatArray(HUE_BUCKETS)

        val palW = FloatArray(PALETTE_BINS)
        val palHs = FloatArray(PALETTE_BINS)
        val palSs = FloatArray(PALETTE_BINS)
        val palVs = FloatArray(PALETTE_BINS)

        var sampled = 0
        var chromatic = 0
        var gray = 0f
        var grayN = 0
        var totalSat = 0f
        val hsv = FloatArray(3)

        for (y in y0 until y1) {
            val rowOff = y * w
            for (x in x0 until x1) {
                val px = pixels[rowOff + x]
                if ((px ushr 24) < 200) continue
                sampled++
                android.graphics.Color.colorToHSV(px, hsv)
                val hue = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                totalSat += s

                val pBin = (hue / 30f).toInt().coerceIn(0, PALETTE_BINS - 1)
                val pWeight = s * v + 0.02f
                palW[pBin] += pWeight
                palHs[pBin] += hue * pWeight
                palSs[pBin] += s * pWeight
                palVs[pBin] += v * pWeight

                if (v > 0.18f) {
                    gray += v
                    grayN++
                }
                if (s < 0.16f || v < 0.16f) continue
                chromatic++
                val b = ((hue / 360f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
                val wgt = (0.2f + s) * (0.25f + v)
                hueWeight[b] += wgt
                hueSumS[b] += s * wgt
                hueSumV[b] += v * wgt
                hueSumH[b] += hue * wgt
            }
        }
        if (sampled == 0) return AlbumColorPalette.Default

        val accent: Color = if (chromatic < sampled * 0.05f) {
            val bright = if (grayN > 0) gray / grayN else 0.8f
            val v = (0.62f + bright * 0.3f).coerceIn(0.7f, 0.92f)
            Color.hsv(220f, 0.06f, v)
        } else {
            var best = 0
            var bestScore = -1f
            for (i in 0 until HUE_BUCKETS) {
                val score = hueWeight[i] +
                    0.5f * (hueWeight[(i + 1) % HUE_BUCKETS] + hueWeight[(i + HUE_BUCKETS - 1) % HUE_BUCKETS])
                if (score > bestScore) {
                    bestScore = score
                    best = i
                }
            }
            val wt = hueWeight[best].coerceAtLeast(0.0001f)
            val hue = (hueSumH[best] / wt).coerceIn(0f, 359.9f)
            val outS = (hueSumS[best] / wt).coerceIn(0.45f, 0.92f)
            val outV = (hueSumV[best] / wt).coerceIn(0.66f, 0.96f)
            Color.hsv(hue, outS, outV)
        }

        val avgS = totalSat / sampled
        if (avgS < 0.12f) {
            return AlbumColorPalette(
                accent = accent,
                c1 = Color.hsv(0f, 0f, 0.46f),
                c2 = Color.hsv(0f, 0f, 0.30f),
                c3 = Color.hsv(0f, 0f, 0.07f)
            )
        }

        var topA = 0
        var topB = 1
        for (i in 0 until PALETTE_BINS) {
            if (palW[i] > palW[topA]) {
                topB = topA
                topA = i
            } else if (i != topA && palW[i] > palW[topB]) {
                topB = i
            }
        }
        val wA = palW[topA].coerceAtLeast(0.0001f)
        val hueA = (palHs[topA] / wA).coerceIn(0f, 359.9f)
        val c1 = Color.hsv(
            hueA,
            (palSs[topA] / wA).coerceIn(0.45f, 0.92f),
            (palVs[topA] / wA).coerceIn(0.55f, 0.95f)
        )
        val wB = palW[topB]
        val c2 = if (wB > wA * 0.25f) {
            Color.hsv(
                (palHs[topB] / wB).coerceIn(0f, 359.9f),
                (palSs[topB] / wB).coerceIn(0.40f, 0.85f),
                (palVs[topB] / wB).coerceIn(0.40f, 0.75f)
            )
        } else {
            Color.hsv((hueA + 28f) % 360f, 0.6f, 0.55f)
        }
        val c3 = Color.hsv(hueA, 0.55f, 0.10f)
        return AlbumColorPalette(accent = accent, c1 = c1, c2 = c2, c3 = c3)
    }

    internal fun accentFromBitmap(bitmap: Bitmap): Color = paletteFromBitmap(bitmap).accent
}

/**
 * Provides one authoritative [AlbumColorState] for the currently active track and exposes
 * [settledThemeAccent] for root `MaterialTheme` (which updates at most once per track, never per animation frame).
 */
@Composable
fun rememberActiveAlbumColorCoordinator(
    artworkUrl: String?,
    trackId: String?,
    enabled: Boolean,
    fallbackColor: Color = MixtapeCobalt
): Pair<AlbumColorState, Color?> {
    val context = LocalContext.current
    val initial = remember {
        if (!enabled || artworkUrl.isNullOrBlank()) {
            AlbumColorPalette.Default.copy(accent = fallbackColor)
        } else {
            SongColorExtractor.cachedPalette(artworkUrl, trackId)
                ?: AlbumColorPalette.Default.copy(accent = fallbackColor)
        }
    }
    val targetPalette = remember { mutableStateOf(initial) }
    val settledThemeAccent = remember {
        mutableStateOf<Color?>(
            if (enabled && !artworkUrl.isNullOrBlank()) {
                SongColorExtractor.cachedPalette(artworkUrl, trackId)?.accent
            } else null
        )
    }

    val canonKey = remember(artworkUrl, trackId) {
        SongColorExtractor.canonicalArtworkKey(artworkUrl, trackId)
    }

    LaunchedEffect(canonKey, enabled, fallbackColor) {
        if (!enabled || artworkUrl.isNullOrBlank()) {
            val reset = AlbumColorPalette.Default.copy(accent = fallbackColor)
            if (SongColorExtractor.isColorNoticeablyDifferent(targetPalette.value.accent, reset.accent)) {
                targetPalette.value = reset
            }
            settledThemeAccent.value = null
            return@LaunchedEffect
        }

        val hit = SongColorExtractor.cachedPalette(artworkUrl, trackId)
        if (hit != null) {
            if (SongColorExtractor.isColorNoticeablyDifferent(targetPalette.value.accent, hit.accent) ||
                SongColorExtractor.isColorNoticeablyDifferent(targetPalette.value.c1, hit.c1)
            ) {
                targetPalette.value = hit
            }
            if (SongColorExtractor.isColorNoticeablyDifferent(settledThemeAccent.value, hit.accent)) {
                settledThemeAccent.value = hit.accent
            }
            return@LaunchedEffect
        }

        // Debounce uncached extractions so rapid track skips never start useless artwork decodes
        // or MaterialTheme rebuilds during the first 220ms of playback start.
        delay(220L)
        val extracted = SongColorExtractor.extractPalette(context, artworkUrl, trackId)
        if (SongColorExtractor.isColorNoticeablyDifferent(targetPalette.value.accent, extracted.accent) ||
            SongColorExtractor.isColorNoticeablyDifferent(targetPalette.value.c1, extracted.c1)
        ) {
            targetPalette.value = extracted
        }
        if (SongColorExtractor.isColorNoticeablyDifferent(settledThemeAccent.value, extracted.accent)) {
            settledThemeAccent.value = extracted.accent
        }
    }

    val animSpec = remember { tween<Color>(durationMillis = 520) }
    val animAccent = animateColorAsState(targetPalette.value.accent, animSpec, label = "album_accent")
    val animC1 = animateColorAsState(targetPalette.value.c1, animSpec, label = "album_c1")
    val animC2 = animateColorAsState(targetPalette.value.c2, animSpec, label = "album_c2")
    val animC3 = animateColorAsState(targetPalette.value.c3, animSpec, label = "album_c3")

    val state = remember {
        AlbumColorState(
            initialPalette = initial,
            animatedAccent = animAccent,
            animatedC1 = animC1,
            animatedC2 = animC2,
            animatedC3 = animC3,
            targetPaletteState = targetPalette
        )
    }
    return state to settledThemeAccent.value
}

/**
 * Extracts and animates the accent colour for an arbitrary artwork URL (e.g., DetailScreen, WelcomeStartScreen).
 * Backed by the single authoritative [SongColorExtractor] cache & deduplicator.
 */
@Composable
fun rememberSongAccentColor(
    artworkUrl: String?,
    trackId: String?,
    defaultColor: Color = MixtapeCobalt
): State<Color> {
    val context = LocalContext.current
    val canonKey = remember(artworkUrl, trackId) {
        SongColorExtractor.canonicalArtworkKey(artworkUrl, trackId)
    }
    val targetColor = remember {
        mutableStateOf(SongColorExtractor.cached(artworkUrl, trackId) ?: defaultColor)
    }

    LaunchedEffect(canonKey, defaultColor) {
        if (artworkUrl.isNullOrBlank()) {
            if (SongColorExtractor.isColorNoticeablyDifferent(targetColor.value, defaultColor)) {
                targetColor.value = defaultColor
            }
        } else {
            val hit = SongColorExtractor.cached(artworkUrl, trackId)
            if (hit != null) {
                if (SongColorExtractor.isColorNoticeablyDifferent(targetColor.value, hit)) {
                    targetColor.value = hit
                }
            } else {
                delay(140L)
                val extracted = SongColorExtractor.extractVibrantColor(context, artworkUrl, trackId)
                if (SongColorExtractor.isColorNoticeablyDifferent(targetColor.value, extracted)) {
                    targetColor.value = extracted
                }
            }
        }
    }

    return animateColorAsState(
        targetValue = targetColor.value,
        animationSpec = tween(420),
        label = "song_accent_color"
    )
}
