package com.example.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.example.player.MusicPlaybackService
import com.example.player.PlaybackSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Optional Android Live Wallpaper mirroring Mixtape's `AppleMusicMeshBackdrop`:
 * - Samples the playing (or last played) song's artwork into a 32x32 smoothstep mesh off-thread
 * - Animates smoothly during playback AND inside Android's live wallpaper preview
 * - Suspends frame loop immediately when hidden (`onVisibilityChanged(false)`) for near-zero battery drain
 */
class MixtapeLiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = MeshWallpaperEngine()

    inner class MeshWallpaperEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var observerJob: Job? = null
        private var renderJob: Job? = null

        @Volatile private var currentMesh: Bitmap? = null
        @Volatile private var previousMesh: Bitmap? = null
        @Volatile private var fadeStartMs: Long = 0L
        @Volatile private var isPlayingNow: Boolean = false
        @Volatile private var lastArtUri: String? = null
        private var visible: Boolean = false

        private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val destRect = RectF()
        private var phase = 0f

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            startObservers()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            startObservers()
            drawSingleFrame()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            drawSingleFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawSingleFrame()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                startObservers()
                drawSingleFrame()
                startRenderLoop()
            } else {
                renderJob?.cancel()
                renderJob = null
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            renderJob?.cancel()
            renderJob = null
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            renderJob?.cancel()
            observerJob?.cancel()
            scope.cancel()
            super.onDestroy()
        }

        private fun startObservers() {
            if (observerJob?.isActive == true) return
            observerJob = scope.launch {
                MusicPlaybackService.servicePlaybackState.collectLatest { snap ->
                    isPlayingNow = snap.isPlaying
                    val fallbackSaved = if (snap.artworkUri.isNullOrBlank()) {
                        runCatching { PlaybackSessionStore(applicationContext).load()?.current }.getOrNull()
                    } else null
                    val art = snap.artworkUri?.takeIf { it.isNotBlank() } ?: fallbackSaved?.artworkUrl
                    val seed = (snap.currentMediaId ?: fallbackSaved?.trackId).orEmpty().hashCode()

                    if (art != lastArtUri) {
                        lastArtUri = art
                        if (art.isNullOrBlank()) {
                            previousMesh = currentMesh
                            currentMesh = null
                            fadeStartMs = android.os.SystemClock.uptimeMillis()
                        } else {
                            val built = WallpaperHelper.loadMeshTextureBitmap(applicationContext, art, seed)
                            if (built != null) {
                                previousMesh = currentMesh
                                currentMesh = built
                                fadeStartMs = android.os.SystemClock.uptimeMillis()
                            }
                        }
                    }
                    if (visible) drawSingleFrame()
                }
            }
        }

        private fun startRenderLoop() {
            if (renderJob?.isActive == true) return
            renderJob = scope.launch {
                while (isActive && visible) {
                    drawSingleFrame()
                    val shouldAnimate = isPlayingNow || isPreview
                    delay(if (shouldAnimate) 33L else 250L)
                }
            }
        }

        private fun drawSingleFrame() {
            val holder = surfaceHolder
            if (holder.surface?.isValid != true) return
            var canvas: Canvas? = null
            try {
                canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                if (w <= 0f || h <= 0f) return

                if (isPlayingNow || isPreview) {
                    phase = (phase + 0.020f) % (Math.PI.toFloat() * 2f)
                }
                val dx = w * 0.08f * cos(phase)
                val dy = h * 0.06f * sin(phase)
                val padX = w * 0.14f
                val padY = h * 0.14f
                destRect.set(-padX + dx, -padY + dy, w + padX + dx, h + padY + dy)

                canvas.drawColor(Color.rgb(12, 13, 18))

                val now = android.os.SystemClock.uptimeMillis()
                val fadeAlpha = if (fadeStartMs > 0L) {
                    ((now - fadeStartMs) / 900f).coerceIn(0f, 1f)
                } else 1f

                val prev = previousMesh
                val cur = currentMesh
                if (prev != null && fadeAlpha < 1f) {
                    meshPaint.alpha = 255
                    canvas.drawBitmap(prev, null, destRect, meshPaint)
                }
                if (cur != null) {
                    meshPaint.alpha = (255 * fadeAlpha).toInt().coerceIn(0, 255)
                    canvas.drawBitmap(cur, null, destRect, meshPaint)
                } else {
                    WallpaperHelper.drawAmbientMeshFallback(
                        canvas = canvas,
                        w = w,
                        h = h,
                        seed = (phase * 40f).toInt()
                    )
                }

                scrimPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(
                        Color.argb(46, 0, 0, 0),
                        Color.argb(16, 0, 0, 0),
                        Color.argb(92, 0, 0, 0)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, scrimPaint)
                scrimPaint.shader = null
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }
    }
}
