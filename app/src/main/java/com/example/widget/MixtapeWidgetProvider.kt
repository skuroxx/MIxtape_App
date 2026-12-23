package com.example.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.R
import com.example.player.MusicPlaybackService
import com.example.player.PulseServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Classic RemoteViews home-screen player widget.
 * Reads playback snapshots from [MusicPlaybackService.servicePlaybackState] (with
 * [PulseServices.playerController] fallback) and dispatches transport actions without
 * modifying core player logic.
 */
class MixtapeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_PREV, ACTION_TOGGLE_LIKE -> {
                val app = context.applicationContext as? Application
                val controller = app?.let { PulseServices.playerController(it) }
                val currentTrack = controller?.playbackState?.value?.currentTrack
                if (currentTrack == null) {
                    val launch = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { context.startActivity(launch) }
                    return
                }
                when (intent.action) {
                    ACTION_PLAY_PAUSE -> controller.togglePlayPause()
                    ACTION_NEXT -> controller.skipNext()
                    ACTION_PREV -> controller.skipPrevious()
                    ACTION_TOGGLE_LIKE -> {
                        widgetScope.launch {
                            com.example.likes.LikeTrack.toggle(app, currentTrack)
                        }
                        return
                    }
                }
                updateAll(context)
            }
        }
    }

    companion object {
        private const val ACTION_PLAY_PAUSE = "com.example.widget.ACTION_PLAY_PAUSE"
        private const val ACTION_NEXT = "com.example.widget.ACTION_NEXT"
        private const val ACTION_PREV = "com.example.widget.ACTION_PREV"
        private const val ACTION_TOGGLE_LIKE = "com.example.widget.ACTION_TOGGLE_LIKE"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val artLock = Any()
        private var artJob: Job? = null
        @Volatile private var loadingArtUrl: String? = null
        @Volatile private var cachedArtUrl: String? = null
        @Volatile private var cachedArtBitmap: Bitmap? = null
        @Volatile private var cachedTintColor: Int? = null
        @Volatile private var cachedLikedKey: Pair<String, Boolean>? = null

        fun updateAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val component = ComponentName(appContext, MixtapeWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            updateWidgets(appContext, manager, ids)
        }

        private data class WidgetState(
            val videoId: String,
            val title: String,
            val artist: String,
            val isPlaying: Boolean,
            val isLiked: Boolean,
            val artworkUrl: String?
        )

        private fun readState(context: Context): WidgetState {
            val snap = MusicPlaybackService.servicePlaybackState.value
            val app = context.applicationContext as? Application
            val ctrlTrack = app?.let { runCatching { PulseServices.playerController(it).playbackState.value }.getOrNull() }
            val videoId = ctrlTrack?.currentTrack?.videoId.orEmpty()
            val title = snap.currentTitle.ifBlank { ctrlTrack?.currentTrack?.title.orEmpty() }
            val artist = snap.currentArtist.ifBlank { ctrlTrack?.currentTrack?.artist.orEmpty() }
            val isPlaying = snap.isPlaying || (ctrlTrack?.isPlaying == true)
            val artUrl = snap.artworkUri?.takeIf { it.isNotBlank() }
                ?: ctrlTrack?.currentTrack?.thumbnailUrl?.takeIf { it.isNotBlank() }
            val liked = cachedLikedKey?.takeIf { it.first == videoId }?.second == true
            return WidgetState(
                videoId = videoId,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isLiked = liked,
                artworkUrl = artUrl
            )
        }

        private fun computeCardTint(bitmap: Bitmap): Int {
            val scaled = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
            var rSum = 0L; var gSum = 0L; var bSum = 0L; var n = 0
            for (y in 1 until 7) {
                for (x in 1 until 7) {
                    val c = scaled.getPixel(x, y)
                    rSum += android.graphics.Color.red(c)
                    gSum += android.graphics.Color.green(c)
                    bSum += android.graphics.Color.blue(c)
                    n++
                }
            }
            if (scaled !== bitmap) scaled.recycle()
            if (n == 0) return 0xEE14161D.toInt()
            val baseR = 20; val baseG = 22; val baseB = 29
            val artR = (rSum / n).toInt()
            val artG = (gSum / n).toInt()
            val artB = (bSum / n).toInt()
            val outR = (baseR + (artR - baseR) * 0.28f).toInt().coerceIn(12, 96)
            val outG = (baseG + (artG - baseG) * 0.28f).toInt().coerceIn(14, 96)
            val outB = (baseB + (artB - baseB) * 0.28f).toInt().coerceIn(18, 108)
            return android.graphics.Color.argb(242, outR, outG, outB)
        }

        private fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val state = readState(context)
            val (cached, tintColor) = synchronized(artLock) {
                val bmp = if (!state.artworkUrl.isNullOrBlank() && state.artworkUrl == cachedArtUrl) cachedArtBitmap else null
                val tint = if (bmp != null) cachedTintColor else null
                bmp to tint
            }
            val views = buildBaseViews(context, state, tintColor)
            if (cached != null && !cached.isRecycled) {
                views.setImageViewBitmap(R.id.widget_artwork, cached)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_app_logo)
            }
            manager.updateAppWidget(appWidgetIds, views)

            if (state.videoId.isNotBlank()) {
                widgetScope.launch {
                    val likedNow = runCatching {
                        com.example.data.local.PulseDatabase.getInstance(context).musicDao()
                            .getTrackById(state.videoId)?.isLiked == true
                    }.getOrDefault(false)
                    val prev = cachedLikedKey
                    cachedLikedKey = state.videoId to likedNow
                    if (prev?.first != state.videoId || prev.second != likedNow) {
                        val updatedState = readState(context)
                        val refreshedTint = synchronized(artLock) { if (updatedState.artworkUrl == cachedArtUrl) cachedTintColor else null }
                        val updatedViews = buildBaseViews(context, updatedState, refreshedTint).apply {
                            val bmp = synchronized(artLock) { cachedArtBitmap }
                            if (bmp != null && !bmp.isRecycled && updatedState.artworkUrl == cachedArtUrl) {
                                setImageViewBitmap(R.id.widget_artwork, bmp)
                            }
                        }
                        manager.updateAppWidget(appWidgetIds, updatedViews)
                    }
                }
            }

            val artUrl = state.artworkUrl
            if (!artUrl.isNullOrBlank() && artUrl != cachedArtUrl) {
                val jobToLaunch = synchronized(artLock) {
                    if (artUrl == loadingArtUrl && artJob?.isActive == true) {
                        false
                    } else {
                        artJob?.cancel()
                        loadingArtUrl = artUrl
                        true
                    }
                }
                if (jobToLaunch) {
                    val launched = widgetScope.launch {
                        val bitmap = withTimeoutOrNull(4_000L) {
                            loadSoftwareBitmap(context, artUrl)
                        } ?: run {
                            synchronized(artLock) {
                                if (loadingArtUrl == artUrl) loadingArtUrl = null
                            }
                            return@launch
                        }
                        val tint = computeCardTint(bitmap)
                        synchronized(artLock) {
                            if (loadingArtUrl != artUrl) return@launch
                            cachedArtUrl = artUrl
                            cachedArtBitmap = bitmap
                            cachedTintColor = tint
                            loadingArtUrl = null
                        }
                        val latestState = readState(context)
                        if (latestState.artworkUrl != artUrl) return@launch
                        val updated = buildBaseViews(context, latestState, tint).apply {
                            setImageViewBitmap(R.id.widget_artwork, bitmap)
                        }
                        manager.updateAppWidget(appWidgetIds, updated)
                    }
                    synchronized(artLock) {
                        if (loadingArtUrl == artUrl) artJob = launched
                    }
                }
            } else if (artUrl.isNullOrBlank()) {
                synchronized(artLock) {
                    artJob?.cancel()
                    artJob = null
                    loadingArtUrl = null
                    cachedArtUrl = null
                    cachedArtBitmap = null
                    cachedTintColor = null
                }
            }
        }

        private fun buildBaseViews(context: Context, state: WidgetState, tintColor: Int? = null): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_now_playing).apply {
                val hasTrack = state.title.isNotBlank()
                setTextViewText(
                    R.id.widget_title,
                    if (hasTrack) state.title else context.getString(R.string.widget_idle_title)
                )
                setTextViewText(
                    R.id.widget_artist,
                    if (hasTrack) com.example.data.model.displayArtists(state.artist).ifBlank { context.getString(R.string.app_name) }
                    else context.getString(R.string.widget_idle_subtitle)
                )
                setImageViewResource(
                    R.id.widget_play_pause,
                    if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                )
                setImageViewResource(
                    R.id.widget_like,
                    if (state.isLiked) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart_outline
                )
                setInt(
                    R.id.widget_bg_tint,
                    "setColorFilter",
                    tintColor ?: 0xEE14161D.toInt()
                )

                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openAppPending = PendingIntent.getActivity(
                    context,
                    0,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.widget_root, openAppPending)
                setOnClickPendingIntent(R.id.widget_like, actionPendingIntent(context, ACTION_TOGGLE_LIKE, 4))
                setOnClickPendingIntent(R.id.widget_prev, actionPendingIntent(context, ACTION_PREV, 1))
                setOnClickPendingIntent(R.id.widget_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, 2))
                setOnClickPendingIntent(R.id.widget_next, actionPendingIntent(context, ACTION_NEXT, 3))
            }
        }

        private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, MixtapeWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private suspend fun loadSoftwareBitmap(context: Context, url: String): Bitmap? {
            return runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(192, 192)
                    .allowHardware(false)
                    .build()
                val result = Coil.imageLoader(context).execute(request) as? SuccessResult
                (result?.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
    }
}
