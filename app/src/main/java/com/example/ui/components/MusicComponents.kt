package com.example.ui.components

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import com.example.audio.TrackMetadataFormatter
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem

/**
 * YouTube Music / Google thumbnails come as tiny renditions (`=w60-h60`, `=s120`) that look blurry once drawn on a
 * phone screen. Ask the image server for a 544 px square instead; other URLs are left alone.
 */
private val GOOGLE_WH_REGEX = Regex("=w(\\d+)-h\\d+")
private val GOOGLE_S_REGEX = Regex("=s(\\d+)")

fun sharpArtworkUrl(url: String, targetPx: Int = 544): String {
    if (url.isBlank()) return url
    val google = url.contains("googleusercontent.com") || url.contains("ggpht.com")
    if (!google) return url
    val safeTarget = targetPx.coerceAtLeast(544)
    // a Google cover URL without any size parameter is served at a tiny default size: ask for a real one
    if (!url.contains("=w") && !url.contains("=s") && !url.contains('?')) return "$url=w$safeTarget-h$safeTarget-l95-rj"
    val existingWh = GOOGLE_WH_REGEX.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (existingWh != null && existingWh >= safeTarget) return url
    val existingS = GOOGLE_S_REGEX.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (existingS != null && existingS >= safeTarget) return url
    return url
        .replace(GOOGLE_WH_REGEX, "=w$safeTarget-h$safeTarget")
        .replace(GOOGLE_S_REGEX, "=s$safeTarget")
}

/**
 * The one cover every screen must show for [track]: the registry's canonical URL (square catalogue art beats a
 * video frame), refreshed when a better cover is learned. Read-only, so it is safe while composing. Screens that
 * pass the raw `track.thumbnailUrl` can show a different picture than the mini player and the full player.
 */
@Composable
fun rememberCanonicalArtUrl(track: com.example.data.model.TrackItem): String {
    val version = com.example.data.model.ArtworkRegistry.version.intValue
    return androidx.compose.runtime.remember(track.videoId, track.thumbnailUrl, version) {
        com.example.data.model.ArtworkRegistry.peekUrl(track)
    }
}

@Composable
fun ArtworkImage(
    url: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    decodeSizePx: Int = 300,
    retainPreviousOnLoad: Boolean = false
) {
    val context = LocalContext.current
    val artworkPrefPx = com.example.ui.theme.LocalArtworkResolutionPx.current
    val effectiveDecodePx = minOf(decodeSizePx, artworkPrefPx)
    val lastCacheKey = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<coil.memory.MemoryCache.Key?>(null) }
    val resolvedUrl = androidx.compose.runtime.remember(url, effectiveDecodePx) {
        sharpArtworkUrl(url, effectiveDecodePx).ifBlank { null }
    }
    val request = androidx.compose.runtime.remember(resolvedUrl, effectiveDecodePx, artworkPrefPx, retainPreviousOnLoad) {
        ImageRequest.Builder(context)
            .data(resolvedUrl)
            .size(effectiveDecodePx.coerceAtMost(2048))
            .allowRgb565(effectiveDecodePx < 1024)
            .apply {
                if (retainPreviousOnLoad && resolvedUrl != null && lastCacheKey.value != null) {
                    placeholderMemoryCacheKey(lastCacheKey.value)
                }
            }
            .crossfade(180)
            .build()
    }
    // one lookup per image instead of three (placeholder, error and fallback are the same drawable)
    val discPlaceholder = painterResource(R.drawable.img_disc_placeholder)
    AsyncImage(
        model = request,
        onSuccess = { state -> if (retainPreviousOnLoad) lastCacheKey.value = state.result.memoryCacheKey },
        placeholder = if (!retainPreviousOnLoad || lastCacheKey.value == null || resolvedUrl == null) {
            discPlaceholder
        } else null,
        error = discPlaceholder,
        fallback = discPlaceholder,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(shape)
    )
}

@Composable
fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary
) {
    val occluded = com.example.ui.theme.LocalSheetOccluded.current
    val resumed = rememberIsResumed()
    val animateBars = isPlaying && !occluded && resumed
    val barStates: List<androidx.compose.runtime.State<Float>>? = if (animateBars) {
        val transition = rememberInfiniteTransition(label = "eq_bars")
        val bar1 = transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq1"
        )
        val bar2 = transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(360, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq2"
        )
        val bar3 = transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq3"
        )
        listOf(bar1, bar2, bar3)
    } else null

    val staticHeights = remember { floatArrayOf(0.35f, 0.6f, 0.35f) }
    Row(
        modifier = modifier.height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for (i in 0..2) {
            val state = barStates?.get(i)
            val fallback = staticHeights[i]
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        scaleY = state?.value ?: fallback
                    }
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
fun ExplicitBadge(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = contentColor.copy(alpha = 0.34f),
    size: Dp = 13.dp,
    fontSize: TextUnit = 8.sp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(3.dp))
            .background(containerColor)
            .border(0.75.dp, borderColor, RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "E",
            color = contentColor,
            fontSize = fontSize,
            lineHeight = fontSize,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = fontSize,
                lineHeight = fontSize,
                letterSpacing = 0.sp,
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}

@Composable
fun SongTitleWithExplicit(
    title: String,
    isExplicit: Boolean,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    badgeSize: Dp = Dp.Unspecified,
    badgeFontSize: TextUnit = TextUnit.Unspecified,
    badgeContainerColor: Color = color.copy(alpha = 0.08f),
    badgeContentColor: Color = color.copy(alpha = 0.78f),
    textAlign: TextAlign? = null,
    badgeSpace: Dp = 5.dp
) {
    if (!isExplicit) {
        Text(
            text = title,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign,
            modifier = modifier
        )
        return
    }
    val titleSp = style.fontSize.takeIf { it != TextUnit.Unspecified }?.value ?: 15f
    val resolvedSize = if (badgeSize != Dp.Unspecified) {
        badgeSize.coerceAtMost(15.5.dp)
    } else {
        (titleSp * 0.76f).coerceIn(11f, 15f).dp
    }
    val resolvedFontSize = if (badgeFontSize != TextUnit.Unspecified) {
        badgeFontSize.value.coerceAtMost(9.5f).sp
    } else {
        (resolvedSize.value * 0.62f).coerceIn(6.8f, 9.2f).sp
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(badgeSpace)
    ) {
        Text(
            text = title,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign,
            modifier = Modifier.weight(1f, fill = false)
        )
        ExplicitBadge(
            size = resolvedSize,
            fontSize = resolvedFontSize,
            containerColor = badgeContainerColor,
            contentColor = badgeContentColor,
            borderColor = badgeContentColor.copy(alpha = 0.34f)
        )
    }
}

/**
 * Flat, compact song row (search results, library list): rounded cover with a hairline border, title, artist.
 * Tap plays, long-press opens the song menu (play next, add to queue, ...), the dots do the same.
 */
@Composable
fun FlatSongRow(
    track: TrackItem,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    trailingBadge: String? = null,
    modifier: Modifier = Modifier
) {
    val coverShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(pressedScale = 0.985f, onLongClick = onLongClick ?: onMoreClick, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            .testTag("track_row_${track.videoId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(coverShape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), coverShape)
        ) {
            ArtworkImage(
                url = rememberCanonicalArtUrl(track),
                contentDescription = stringResource(R.string.cd_album_art),
                modifier = Modifier.fillMaxSize(),
                shape = coverShape,
                decodeSizePx = 200
            )
            if (isCurrentTrack) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) { AnimatedEqualizerBars(isPlaying = isPlaying) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            SongTitleWithExplicit(
                title = track.title,
                isExplicit = track.isExplicit,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp),
                color = if (isCurrentTrack) Mx.accentText else Mx.ink
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = listOfNotNull(track.artist.takeIf { it.isNotBlank() }, trailingBadge).joinToString(" \u2022 "),
                style = MaterialTheme.typography.bodyMedium,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onMoreClick != null) {
            IconButton(onClick = onMoreClick, modifier = Modifier.testTag("more_btn_${track.videoId}")) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Track options", tint = Mx.mist)
            }
        }
    }
}

@Composable
fun TrackRowItem(
    track: TrackItem,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    onPlayClick: () -> Unit,
    onLikeClick: () -> Unit,
    onAddToQueueClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    trailingBadge: String? = null,
    /** Long-press on the row: opens the song menu (play next, add to queue, ...). */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // v65: glass row, cover flush against the left edge (reference Library look)
    val rowShape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
    val coverShape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .pressScale(onLongClick = onLongClick ?: onMoreClick, onClick = onPlayClick)
            .glassCard(rowShape, GlassWeight.Regular)
            .then(
                if (isCurrentTrack) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) else Modifier
            )
            .testTag("track_row_${track.videoId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(72.dp)) {
                ArtworkImage(
                    url = rememberCanonicalArtUrl(track),
                    contentDescription = stringResource(R.string.cd_album_art),
                    modifier = Modifier.fillMaxSize(),
                    shape = coverShape
                )
                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(coverShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedEqualizerBars(isPlaying = isPlaying)
                    }
                }
            }

            Spacer(modifier = Modifier.width(18.dp))

            Column(modifier = Modifier.weight(1f)) {
                SongTitleWithExplicit(
                    title = track.title,
                    isExplicit = track.isExplicit,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
                    color = if (isCurrentTrack) Mx.accentText else Mx.ink
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.durationSeconds > 0) {
                        Text(
                            text = TrackMetadataFormatter.formatDurationSeconds(track.durationSeconds),
                            style = MaterialTheme.typography.bodySmall,
                            color = Mx.fog,
                            maxLines = 1
                        )
                    }
                    if (!trailingBadge.isNullOrBlank()) {
                        Text(
                            text = trailingBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = Mx.accentText,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(MxShape.pill)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (onAddToQueueClick != null) {
                IconButton(
                    onClick = onAddToQueueClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("queue_btn_${track.videoId}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                        contentDescription = stringResource(R.string.cd_add_to_queue),
                        tint = Mx.mist
                    )
                }
            }

            LikeHeartButton(
                isLiked = isLiked,
                likedTint = MaterialTheme.colorScheme.primary,
                unlikedTint = Mx.mist,
                contentDescription = stringResource(R.string.cd_like_track),
                burstKey = track.videoId,
                onClick = onLikeClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("like_btn_${track.videoId}")
            )

            if (onMoreClick != null) {
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("more_btn_${track.videoId}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options",
                        tint = Mx.mist
                    )
                }
            }
        }
    }
}

@Composable
fun BrowseShelfCard(
    card: BrowseCard,
    isPlayingThis: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 148.dp,
    onLongClick: (() -> Unit)? = null
) {
    val isArtist = card.type == BrowseItemType.ARTIST
    val artShape = if (isArtist) CircleShape else MxShape.coverLarge
    // Shared-cover transition: only the tapped card carries the shared modifier (see SharedCover)
    val coverKey = remember(card.id) { SharedCover.newKey(card.id) }
    val coverArmed = SharedCover.armedKey == coverKey

    Column(
        modifier = modifier
            .width(cardWidth)
            // No clip here: a big rounded clip on the whole card shaved the first letters off the
            // bottom-left subtitle (artist name). The artwork clips itself.
            .lightPressScale(pressedScale = 0.95f, onLongClick = onLongClick, onClick = {
                if (card.type != BrowseItemType.SONG) SharedCover.armedKey = coverKey
                onClick()
            })
            .testTag("browse_card_${card.id}"),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box(modifier = Modifier.size(cardWidth).then(if (coverArmed) Modifier.sharedCover(coverKey) else Modifier)) {
            ArtworkImage(
                url = card.thumbnailUrl,
                contentDescription = card.title,
                modifier = Modifier.fillMaxSize(),
                shape = artShape
            )
            if (isPlayingThis) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedEqualizerBars(isPlaying = true, barColor = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        SongTitleWithExplicit(
            title = card.title,
            isExplicit = card.type == BrowseItemType.SONG && card.isExplicit,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (isPlayingThis) Mx.accentText else Mx.ink,
            maxLines = 2,
            badgeSize = 14.dp,
            badgeFontSize = 9.sp,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start
        )
        val sub = card.subtitle.ifBlank {
            when (card.type) {
                BrowseItemType.ALBUM -> "Album"
                BrowseItemType.PLAYLIST -> "Playlist"
                BrowseItemType.ARTIST -> "Artist"
                BrowseItemType.SONG -> ""
            }
        }
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isArtist) TextAlign.Center else TextAlign.Start
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = playbackState.currentTrack ?: return
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val sharedAlbumColors = com.example.ui.theme.LocalAlbumColorState.current
    val fallbackAccentColor by com.example.ui.theme.rememberSongAccentColor(
        artworkUrl = if (sharedAlbumColors == null) track.thumbnailUrl else null,
        trackId = if (sharedAlbumColors == null) track.videoId else null
    )
    val accentColor = sharedAlbumColors?.targetPalette?.accent ?: fallbackAccentColor
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(if (material3Ui) 20.dp else 26.dp))
            .pressScale(pressedScale = 0.98f, onClick = onExpand)
            .testTag("mini_player_bar"),
        shape = RoundedCornerShape(if (material3Ui) 20.dp else 26.dp),
        color = if (material3Ui) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.lerp(Color(0xFF111115), accentColor, 0.24f).copy(alpha = 0.86f),
        border = if (material3Ui) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) else BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.22f)))),
        tonalElevation = if (material3Ui) 4.dp else 0.dp,
        shadowElevation = if (material3Ui) 6.dp else 14.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Hairline progress bar on top tinted to current song accent
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    accentColor,
                                    accentColor.copy(alpha = 0.65f)
                                )
                            )
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Squircle shape artwork with NO rotation or spinning animation
                ArtworkImage(
                    url = rememberCanonicalArtUrl(track),
                    contentDescription = stringResource(R.string.cd_album_art),
                    modifier = Modifier.size(46.dp),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.width(12.dp))

                // Title / artist cross-fade when the song changes instead of snapping
                androidx.compose.animation.Crossfade(
                    targetState = track,
                    animationSpec = tween(280),
                    modifier = Modifier.weight(1f),
                    label = "mini_player_text"
                ) { shownTrack ->
                val err = playbackState.errorMessage?.takeIf { shownTrack.videoId == track.videoId }
                Column {
                    SongTitleWithExplicit(
                        title = shownTrack.title,
                        isExplicit = shownTrack.isExplicit,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        badgeContainerColor = Color.White.copy(alpha = 0.22f),
                        badgeContentColor = Color.White
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        // No "Resolving audio stream…" text any more: the spinner on the right already says it
                        text = err ?: shownTrack.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (err != null) MaterialTheme.colorScheme.error else Color(0xFFAAAAAA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                }

                if (rememberDebouncedFlag(playbackState.isBuffering)) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        WavyLoadingIndicator(
                            size = 22.dp,
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = Color.Transparent,
                        modifier = Modifier
                            .size(42.dp)
                            .testTag("mini_player_play_pause")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when {
                                    playbackState.errorMessage != null -> Icons.Filled.Refresh
                                    playbackState.isPlaying -> Icons.Filled.Pause
                                    else -> Icons.Filled.PlayArrow
                                },
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_next")
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_track),
                        tint = Color(0xFFAAAAAA),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ShimmerLoadingShelf(modifier: Modifier = Modifier) {
    val sweep = rememberSkeletonSweep()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.width(180.dp).height(24.dp).bone(sweep, RoundedCornerShape(8.dp)))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(148.dp).bone(sweep, MxShape.coverLarge))
                    Box(Modifier.width(112.dp).height(14.dp).bone(sweep, RoundedCornerShape(6.dp)))
                    Box(Modifier.width(78.dp).height(12.dp).bone(sweep, RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}
