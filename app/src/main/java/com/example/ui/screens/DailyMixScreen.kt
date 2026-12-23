package com.example.ui.screens

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import com.example.ui.components.rememberRubberBand
import com.example.ui.components.rubberBandHeroStretch
import com.example.ui.components.rubberBandNestedScroll
import com.example.ui.components.rubberBandOffset
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.ui.components.HeroArtwork
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.TrackMetadataFormatter
import com.example.data.model.TrackItem
import com.example.data.recommend.DailyMix
import com.example.ui.components.ArtworkImage
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.SongTitleWithExplicit
import com.example.ui.components.formatQueueLength
import com.example.ui.components.glassControl
import com.example.ui.components.rememberCanonicalArtUrl
import com.example.ui.theme.Mx

/**
 * A Daily Mix opened like a playlist: cover, title, Play / Shuffle and the full song list.
 *  - tap a song  -> plays the mix starting from that song
 *  - long-press  -> the song options (Play next, Add to queue, Add to playlist, ...)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DailyMixScreen(
    mix: DailyMix,
    currentVideoId: String?,
    isPlaying: Boolean,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlay: (TrackItem, List<TrackItem>) -> Unit,
    onSongOptions: (TrackItem) -> Unit,
    modifier: Modifier = Modifier,
    motionArtwork: Boolean = false
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val rubber = rememberRubberBand()
    val total = remember(mix) { formatQueueLength(mix.tracks.sumOf { it.durationSeconds }) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberBandNestedScroll(rubber).rubberBandOffset(rubber),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
        ) {
            item(key = "mix_header") {
                val bg = MaterialTheme.colorScheme.background
                Column(Modifier.fillMaxWidth()) {
                // Edge-to-edge square hero (runs under the status bar); animated artwork when the song has one
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    HeroArtwork(
                        track = mix.tracks.first(),
                        url = rememberCanonicalArtUrl(mix.tracks.first()),
                        motion = motionArtwork,
                        blendColor = bg,
                        modifier = Modifier.fillMaxSize().rubberBandHeroStretch(rubber)
                    )
                    Box(
                        Modifier.fillMaxSize().rubberBandHeroStretch(rubber).background(
                            Brush.verticalGradient(0.62f to Color.Transparent, 1f to bg)
                        )
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = mix.title,
                        color = Mx.ink,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = mix.subtitle,
                        color = Mx.mist,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(mix.tracks.size).append(if (mix.tracks.size == 1) " song" else " songs")
                            if (total.isNotBlank()) append(" \u2022 ").append(total)
                        },
                        color = Mx.mist,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MixButton(
                            label = "Play",
                            icon = Icons.Filled.PlayArrow,
                            filled = true,
                            modifier = Modifier.weight(1f),
                            onClick = { onPlay(mix.tracks.first(), mix.tracks) }
                        )
                        MixButton(
                            label = "Shuffle",
                            icon = Icons.Filled.Shuffle,
                            filled = false,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val shuffled = mix.tracks.shuffled()
                                onPlay(shuffled.first(), shuffled)
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                }
            }

            itemsIndexed(mix.tracks, key = { i, t -> "${t.videoId}_$i" }, contentType = { _, _ -> "mix_row" }) { _, track ->
                val isCurrent = track.videoId == currentVideoId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onPlay(track, mix.tracks) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSongOptions(track)
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(54.dp)) {
                        ArtworkImage(
                            url = rememberCanonicalArtUrl(track),
                            contentDescription = track.title,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isCurrent) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.40f))
                            )
                            Box(Modifier.align(Alignment.Center).size(20.dp)) {
                                AnimatedEqualizerBars(isPlaying = isPlaying, barColor = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        SongTitleWithExplicit(
                            title = track.title,
                            isExplicit = track.isExplicit,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else Mx.ink,
                            badgeContainerColor = Color.White.copy(alpha = 0.16f),
                            badgeContentColor = Mx.ink
                        )
                        val duration = if (track.durationSeconds > 0) TrackMetadataFormatter.formatDurationSeconds(track.durationSeconds) else ""
                        Text(
                            text = if (duration.isEmpty()) track.artist else "${displayArtists(track.artist)} \u2022 $duration",
                            color = Mx.mist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.5.sp, modifier = androidx.compose.ui.Modifier.mxMarquee()
                        )
                    }
                    IconButton(onClick = { onSongOptions(track) }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Song options", tint = Mx.mist)
                    }
                }
            }
        }

        // glass back button (floats above the list)
        Box(
            modifier = Modifier
                .statusBarsPadding()
                .padding(start = 16.dp, top = 8.dp)
                .size(44.dp)
                .glassControl(CircleShape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Mx.ink)
        }
    }
}

@Composable
private fun MixButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = modifier
            .height(52.dp)
            .then(
                if (filled) Modifier.clip(shape).background(MaterialTheme.colorScheme.primary)
                else Modifier.glassControl(shape)
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (filled) MaterialTheme.colorScheme.onPrimary else Mx.ink
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}
