package com.example.ui.components

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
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

    val staticHeights = remember { floatArrayOf(0.45f, 0.8f, 0.45f) }
    // Optical alignment: the bars grow from the middle, so their visual weight stays on the centre line at every
    // frame (bottom-anchored bars looked low), and the 14x16 footprint is centred even inside a bigger box.
    androidx.compose.foundation.Canvas(
        modifier = modifier
            .wrapContentSize(Alignment.Center)
            .size(width = 14.dp, height = 16.dp)
    ) {
        val barWidth = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        for (i in 0..2) {
            // read in the draw phase only: animating never recomposes the row that hosts the bars
            val fraction = barStates?.get(i)?.value ?: staticHeights[i]
            val reach = if (i == 1) 1f else 0.78f
            val barHeight = size.height * reach * (0.4f + 0.6f * fraction)
            drawRoundRect(
                color = barColor,
                topLeft = androidx.compose.ui.geometry.Offset(i * (barWidth + gap), (size.height - barHeight) / 2f),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f)
            )
        }
    }
}

@Composable
fun ExplicitBadge(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
    @Suppress("UNUSED_PARAMETER") borderColor: Color = Color.Unspecified,
    size: Dp = 13.dp,
    @Suppress("UNUSED_PARAMETER") fontSize: TextUnit = 8.sp
) {
    // One flat colour with the E punched out, so the row or player behind shows through the letter.
    androidx.compose.foundation.Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .semantics { contentDescription = "Explicit" }
    ) {
        val s = this.size.minDimension
        drawRoundRect(color = contentColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.22f))
        val stroke = s * 0.125f
        fun bar(x: Float, y: Float, width: Float, height: Float) = drawRoundRect(
            color = Color.Black,
            topLeft = androidx.compose.ui.geometry.Offset(x * s, y * s),
            size = androidx.compose.ui.geometry.Size(width, height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke * 0.2f),
            blendMode = androidx.compose.ui.graphics.BlendMode.Clear
        )
        bar(0.31f, 0.23f, stroke, s * 0.54f)
        bar(0.31f, 0.23f, s * 0.40f, stroke)
        bar(0.31f, 0.4375f, s * 0.35f, stroke)
        bar(0.31f, 0.645f, s * 0.40f, stroke)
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
    badgeContentColor: Color = color.copy(alpha = 0.65f),
    textAlign: TextAlign? = null,
    badgeSpace: Dp = 5.dp,
    /** Big titles: a name too long for one line slides sideways instead of being cut off. */
    marquee: Boolean = false
) {
    val slide = if (marquee || maxLines == 1) Modifier.mxMarquee() else Modifier
    if (!isExplicit) {
        Text(
            text = title,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign,
            modifier = modifier.then(slide)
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
            modifier = slide.then(Modifier.weight(1f, fill = false))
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
    modifier: Modifier = Modifier,
    /** Result type shown before the artist, e.g. "Song" in search. */
    kind: String? = null
) {
    val coverShape = com.example.ui.theme.MxShape.cover
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(pressedScale = 0.985f, onLongClick = onLongClick ?: onMoreClick, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("track_row_${track.videoId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(coverShape)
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
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            SongTitleWithExplicit(
                title = track.title,
                isExplicit = track.isExplicit,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp),
                color = if (isCurrentTrack) Mx.accentText else Mx.ink
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = listOfNotNull(kind, displayArtists(track.artist).takeIf { it.isNotBlank() }, trailingBadge).joinToString(" \u2022 "),
                style = MaterialTheme.typography.bodyMedium,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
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
    val coverShape = com.example.ui.theme.MxShape.cover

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
            Box(modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 0.dp).size(58.dp)) {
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
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).mxMarquee()
                    )
                    if (track.durationSeconds > 0) {
                        Text(
                            text = TrackMetadataFormatter.formatDurationSeconds(track.durationSeconds),
                            style = MaterialTheme.typography.bodySmall,
                            color = Mx.fog,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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
                                .padding(horizontal = 8.dp, vertical = 2.dp), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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
            maxLines = 1,
            marquee = true,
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
                textAlign = if (isArtist) TextAlign.Center else TextAlign.Start, modifier = androidx.compose.ui.Modifier.mxMarquee()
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
                    shape = if (com.example.ui.theme.LocalSquircleMiniPlayer.current) com.example.ui.theme.MxShape.cover else CircleShape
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
                        text = err ?: displayArtists(shownTrack.artist),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (err != null) MaterialTheme.colorScheme.error else Color(0xFFAAAAAA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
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
