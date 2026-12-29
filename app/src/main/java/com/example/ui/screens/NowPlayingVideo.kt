package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaybackState
import kotlinx.coroutines.flow.StateFlow

/** The music video card. Its state stays with the player screen, so it survives the pane being redrawn. */
@Composable
internal fun MusicVideoPane(
    videoState: Result<com.example.data.innertube.InnerTubeRepository.MusicVideoSource>?,
    playbackState: PlaybackState,
    livePlayback: StateFlow<PlaybackState>?,
    dynamicAccent: Color,
    videoSyncOffsetMs: Long,
    videoQualityState: MutableState<String>,
    videoReadyState: MutableState<Boolean>,
    videoFailedState: MutableState<Boolean>,
    videoFullscreenState: MutableState<Boolean>,
    videoAspectState: MutableFloatState,
    onShowArtwork: () -> Unit
) {
    var videoQuality by videoQualityState
    var videoReady by videoReadyState
    var videoFailed by videoFailedState
    var videoFullscreen by videoFullscreenState
    var videoAspect by videoAspectState

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val resolved = videoState
        val source = resolved?.getOrNull()
        // one solid Material 3 card: the picture on top, its controls underneath
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .weight(1f, fill = false)
                    .aspectRatio(videoAspect.coerceIn(0.45f, 2.4f))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                when {
                    resolved == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            com.example.ui.components.WavyLoadingIndicator(
                                size = 44.dp,
                                contained = true,
                                alwaysWavy = true
                            )
                            Text(
                                text = "Loading music video…",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                    source == null || videoFailed -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 20.dp)
                        ) {
                            Text(
                                text = "No music video available for this track",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center
                            )
                            TextButton(onClick = { onShowArtwork() }) {
                                Text("Show album art", color = dynamicAccent)
                            }
                        }
                    }
                    else -> {
                        if (videoFullscreen) {
                            androidx.compose.ui.window.Dialog(
                                onDismissRequest = { videoFullscreen = false },
                                properties = androidx.compose.ui.window.DialogProperties(
                                    usePlatformDefaultWidth = false,
                                    decorFitsSystemWindows = false
                                )
                            ) {
                                Box(Modifier.fillMaxSize().background(Color.Black)) {
                                    com.example.ui.components.MusicVideoStage(
                                        videoUrl = source.url,
                                        isMusicPlaying = playbackState.isPlaying,
                                        positionMs = playbackState.positionMs,
                                        livePlayback = livePlayback,
                                        fullscreen = true,
                                        onToggleFullscreen = { videoFullscreen = false },
                                        onReadyChange = { videoReady = it },
                                        onError = { videoFailed = true },
                                        onVideoAspectChanged = { videoAspect = it },
                                        quality = videoQuality,
                                        onQualityChange = { videoQuality = it },
                                        syncOffsetMs = videoSyncOffsetMs
                                    )
                                }
                            }
                        } else {
                            com.example.ui.components.MusicVideoStage(
                                videoUrl = source.url,
                                isMusicPlaying = playbackState.isPlaying,
                                positionMs = playbackState.positionMs,
                                livePlayback = livePlayback,
                                fullscreen = false,
                                onToggleFullscreen = { videoFullscreen = true },
                                onReadyChange = { videoReady = it },
                                onError = { videoFailed = true },
                                onVideoAspectChanged = { videoAspect = it },
                                quality = videoQuality,
                                onQualityChange = { videoQuality = it },
                                syncOffsetMs = videoSyncOffsetMs
                            )
                        }
                        if (!videoReady) {
                            com.example.ui.components.WavyLoadingIndicator(
                                size = 44.dp,
                                contained = true,
                                alwaysWavy = true
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Music video",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (source != null && !videoFailed) {
                    com.example.ui.components.MusicVideoControls(
                        quality = videoQuality,
                        onQualityChange = { videoQuality = it },
                        fullscreen = false,
                        onToggleFullscreen = { videoFullscreen = true }
                    )
                }
            }
        }
        }
    }
}
