package com.example.wallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.player.MusicPlaybackService
import com.example.player.PlaybackSessionStore
import com.example.ui.components.APPLE_MESH_SOURCE_PX
import com.example.ui.components.APPLE_MESH_TEX
import com.example.ui.components.buildAppleMusicMeshData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class StaticWallpaperTarget(val flags: Int, val label: String) {
    HOME(WallpaperManager.FLAG_SYSTEM, "Home screen"),
    LOCK(WallpaperManager.FLAG_LOCK, "Lock screen"),
    BOTH(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, "Home & Lock screens")
}

sealed interface LiveWallpaperLaunchResult {
    data object LaunchedDirect : LiveWallpaperLaunchResult
    data object LaunchedChooser : LiveWallpaperLaunchResult
    data object UnsupportedOrBlocked : LiveWallpaperLaunchResult
}

data class ResolvedWallpaperArt(
    val artworkUrl: String?,
    val trackTitle: String?,
    val seed: Int
)

object WallpaperHelper {

    fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    fun resolveCurrentOrSavedArtwork(context: Context): ResolvedWallpaperArt {
        val snap = MusicPlaybackService.servicePlaybackState.value
        val activeUrl = snap.artworkUri?.takeIf { it.isNotBlank() }
        if (activeUrl != null) {
            return ResolvedWallpaperArt(
                artworkUrl = activeUrl,
                trackTitle = snap.currentTitle.takeIf { it.isNotBlank() },
                seed = snap.currentMediaId.orEmpty().hashCode()
            )
        }
        val saved = runCatching { PlaybackSessionStore(context.applicationContext).load()?.current }.getOrNull()
        val savedUrl = saved?.artworkUrl?.takeIf { it.isNotBlank() }
        return ResolvedWallpaperArt(
            artworkUrl = savedUrl,
            trackTitle = saved?.title?.takeIf { it.isNotBlank() } ?: snap.currentTitle.takeIf { it.isNotBlank() },
            seed = (saved?.trackId ?: snap.currentMediaId).orEmpty().hashCode()
        )
    }

    fun launchLiveWallpaperPicker(context: Context): LiveWallpaperLaunchResult {
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) {
                return LiveWallpaperLaunchResult.UnsupportedOrBlocked
            }
        }

        val activity = context.findActivity()
        val launcherContext: Context = activity ?: context
        val needsNewTask = activity == null
        val component = ComponentName(context, MixtapeLiveWallpaperService::class.java)

        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
            if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(launcherContext, directIntent)) {
            return LiveWallpaperLaunchResult.LaunchedDirect
        }

        val chooserIntent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
            if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(launcherContext, chooserIntent)) {
            return LiveWallpaperLaunchResult.LaunchedChooser
        }

        return LiveWallpaperLaunchResult.UnsupportedOrBlocked
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        val resolved = runCatching { context.packageManager.resolveActivity(intent, 0) }.getOrNull()
        if (resolved == null) return false
        return runCatching {
            context.startActivity(intent)
        }.isSuccess
    }

    suspend fun loadMeshTextureBitmap(
        context: Context,
        artworkUrl: String?,
        seed: Int
    ): Bitmap? {
        val url = artworkUrl?.takeIf { it.isNotBlank() } ?: return null
        val appContext = context.applicationContext
        val loader = Coil.imageLoader(appContext)
        val request = ImageRequest.Builder(appContext)
            .data(url)
            .size(APPLE_MESH_SOURCE_PX)
            .allowHardware(false)
            .build()
        val drawable = withContext(Dispatchers.IO) {
            runCatching { (loader.execute(request) as? SuccessResult)?.drawable }.getOrNull()
        } ?: return null

        return withContext(Dispatchers.Default) {
            runCatching {
                val w = APPLE_MESH_SOURCE_PX
                val h = (APPLE_MESH_SOURCE_PX.toLong() *
                    drawable.intrinsicHeight.coerceAtLeast(1) /
                    drawable.intrinsicWidth.coerceAtLeast(1))
                    .toInt()
                    .coerceIn(1, APPLE_MESH_SOURCE_PX * 2)
                val bmp = drawable.toBitmap(width = w, height = h, config = Bitmap.Config.ARGB_8888)
                val pixels = IntArray(w * h)
                bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                if ((drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap !== bmp) {
                    bmp.recycle()
                }
                val data = buildAppleMusicMeshData(pixels, w, h, seed) ?: return@runCatching null
                Bitmap.createBitmap(
                    data.imagePixels,
                    APPLE_MESH_TEX,
                    APPLE_MESH_TEX,
                    Bitmap.Config.ARGB_8888
                )
            }.getOrNull()
        }
    }

    suspend fun renderWallpaperBitmap(
        context: Context,
        artworkUrl: String?,
        seed: Int,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap {
        val width = targetWidth.coerceIn(360, 1440)
        val height = targetHeight.coerceIn(640, 3200)
        val meshTex = loadMeshTextureBitmap(context, artworkUrl, seed)

        return withContext(Dispatchers.Default) {
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.rgb(12, 13, 18))

            if (meshTex != null) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val padX = width * 0.08f
                val padY = height * 0.08f
                canvas.drawBitmap(
                    meshTex,
                    null,
                    RectF(-padX, -padY, width + padX, height + padY),
                    paint
                )
                meshTex.recycle()
            } else {
                drawAmbientMeshFallback(canvas, width.toFloat(), height.toFloat(), seed)
            }

            // Protective top/bottom scrim keeping lock-screen clock and launcher labels readable.
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        Color.argb(64, 0, 0, 0),
                        Color.argb(18, 0, 0, 0),
                        Color.argb(96, 0, 0, 0)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
            out
        }
    }

    internal fun drawAmbientMeshFallback(
        canvas: Canvas,
        w: Float,
        h: Float,
        seed: Int = 0
    ) {
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(Color.rgb(22, 18, 42), Color.rgb(14, 18, 32), Color.rgb(10, 11, 16)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, basePaint)

        val orb1Shift = ((seed and 0xFF) / 255f - 0.5f) * 0.16f
        val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * (0.28f + orb1Shift),
                h * 0.28f,
                maxOf(w, h) * 0.65f,
                intArrayOf(Color.argb(210, 96, 66, 178), Color.argb(80, 48, 36, 98), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, orb1)

        val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * (0.76f - orb1Shift),
                h * 0.66f,
                maxOf(w, h) * 0.62f,
                intArrayOf(Color.argb(190, 38, 124, 168), Color.argb(60, 24, 58, 92), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, orb2)
    }

    suspend fun applyStaticMeshWallpaper(
        context: Context,
        artworkUrl: String?,
        seed: Int,
        target: StaticWallpaperTarget
    ): Boolean {
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull() ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) return false
        }

        val dm = context.resources.displayMetrics
        val targetWidth = dm.widthPixels.coerceIn(720, 1440)
        val targetHeight = dm.heightPixels.coerceIn(1280, 3200)
        val bitmap = renderWallpaperBitmap(
            context = context,
            artworkUrl = artworkUrl,
            seed = seed,
            targetWidth = targetWidth,
            targetHeight = targetHeight
        )
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    wm.setBitmap(bitmap, null, true, target.flags)
                }.isSuccess
            }
        } finally {
            bitmap.recycle()
        }
    }
}
