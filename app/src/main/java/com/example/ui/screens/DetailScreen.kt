package com.example.ui.screens

import com.example.ui.components.rememberRubberBand
import com.example.ui.components.rubberBand
import com.example.ui.components.rubberBandHeroStretch
import com.example.ui.components.rubberBandNestedScroll
import com.example.ui.components.rubberBandOffset
import com.example.ui.components.MxPillButton
import androidx.compose.foundation.border
import com.example.ui.theme.MxShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.BrowseItemType
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.ArtworkImage
import com.example.ui.components.SharedCover
import com.example.ui.components.sharedCover
import com.example.ui.components.BrowseShelfCard
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.glassSurface
import com.example.ui.components.rememberArtPalette
import com.example.ui.components.sharpArtworkUrl
import com.example.ui.theme.rememberSongAccentColor

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    detailState: UiState<BrowseCollectionDetail>?,
    playbackState: PlaybackState,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayQueue: (List<TrackItem>, Int, Boolean) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    bottomContentPadding: Dp,
    onPlayNext: (TrackItem) -> Unit = {},
    onStartRadio: (TrackItem) -> Unit = {},
    onArtistRadio: (TrackItem) -> Unit = {},
    onOpenCollection: (BrowseCard) -> Unit = {},
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onAddToPlaylist: ((String, TrackItem) -> Unit)? = null,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)? = null,
    sleepTimerMinutes: Int = 0,
    onSetSleepTimer: ((Int) -> Unit)? = null,
    /** Set only for a playlist the user can edit; adds "Remove from this playlist" to the song menu. */
    onRemoveFromPlaylist: ((TrackItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
    motionArtwork: Boolean = false
) {
    val detail = (detailState as? UiState.Success)?.data
    val artUrl = detail?.thumbnailUrl.orEmpty()
    val palette = rememberArtPalette(artUrl, detail?.id)
    val accent by rememberSongAccentColor(artUrl, detail?.id)

    // Material 3 album-color-based deep background & elevated surface
    // This page is always dark: the hero melts into the cover's colour, so text on it stays white.
    val deepTintBg = lerp(Color(0xFF07080C), palette.c1, 0.18f)
    val heroTintMid = lerp(Color(0xFF12141B), palette.c1, 0.32f)

    var searchOpen by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var showAllPopular by remember { mutableStateOf(false) }
    var sheetTrack by remember { mutableStateOf<TrackItem?>(null) }
    val rubber = rememberRubberBand()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(deepTintBg)
            .testTag("detail_screen")
    ) {
        when (detailState) {
            null, is UiState.Loading -> {
                com.example.ui.components.DetailSkeleton()
            }
            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(top = 56.dp)
                ) {
                    FeedErrorCard(message = detailState.message, onRetry = onRetry)
                }
            }
            is UiState.Success -> {
                val isArtist = detail!!.type == BrowseItemType.ARTIST
                val filteredTracks = remember(detail.tracks, filterQuery) {
                    if (filterQuery.isBlank()) detail.tracks
                    else detail.tracks.filter {
                        it.title.contains(filterQuery, ignoreCase = true) ||
                            it.artist.contains(filterQuery, ignoreCase = true)
                    }
                }
                val displayedTracks = if (isArtist && !showAllPopular && filterQuery.isBlank()) {
                    filteredTracks.take(5)
                } else {
                    filteredTracks
                }

                if (isArtist) {
                    ArtistDetailSheetLayout(
                        detail = detail,
                        filteredTracks = filteredTracks,
                        displayedTracks = displayedTracks,
                        showAllPopular = showAllPopular,
                        onToggleShowAll = { showAllPopular = !showAllPopular },
                        searchOpen = searchOpen,
                        filterQuery = filterQuery,
                        onFilterQueryChange = { filterQuery = it },
                        onCloseSearch = { filterQuery = ""; searchOpen = false },
                        accent = accent,
                        playbackState = playbackState,
                        onPlayQueue = onPlayQueue,
                        onOpenTrackSheet = { sheetTrack = it },
                        onOpenCollection = onOpenCollection,
                        bottomContentPadding = bottomContentPadding
                    )
                } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().rubberBandNestedScroll(rubber).rubberBandOffset(rubber),
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp)
                ) {
                    // 1. Full-bleed Hero Header with Album-Color Gradient Melt
                    item(key = "detail_hero") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isArtist) 370.dp else 380.dp)
                        ) {
                            // Full-bleed hero artwork (animated when the first song has motion artwork)
                            com.example.ui.components.HeroArtwork(
                                track = detail.tracks.firstOrNull(),
                                url = detail.thumbnailUrl,
                                motion = motionArtwork,
                                blendColor = deepTintBg,
                                modifier = Modifier.fillMaxSize().rubberBandHeroStretch(rubber).sharedCover(SharedCover.armedKey ?: "cover/none")
                            )

                            // Smooth album-color vertical scrim melting into the M3 tinted canvas
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .rubberBandHeroStretch(rubber)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Black.copy(alpha = 0.35f),
                                            0.35f to heroTintMid.copy(alpha = 0.25f),
                                            0.68f to deepTintBg.copy(alpha = 0.84f),
                                            1f to deepTintBg
                                        )
                                    )
                            )

                            // Title, subtitle and actions, left-aligned at the bottom of the hero
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Text(
                                    text = detail.title,
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = if (isArtist) 36.sp else 30.sp,
                                        lineHeight = if (isArtist) 40.sp else 34.sp
                                    ),
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (detail.subtitle.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = detail.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(18.dp))

                                if (detail.tracks.isNotEmpty()) {
                                    // Play (the one main action) | Shuffle | Radio
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MxPillButton(
                                            label = "Play",
                                            icon = Icons.Filled.PlayArrow,
                                            height = 48.dp,
                                            onClick = { onPlayQueue(detail.tracks, 0, false) },
                                            modifier = Modifier.testTag("detail_play_all_btn")
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .glassSurface(CircleShape, tint = palette.c1, tintAlpha = 0.26f)
                                                .clickable { onPlayQueue(detail.tracks, 0, true) }
                                                .testTag("detail_shuffle_btn"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Filled.Shuffle, stringResource(R.string.action_shuffle), tint = Color.White, modifier = Modifier.size(22.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .glassSurface(CircleShape, tint = palette.c1, tintAlpha = 0.26f)
                                                .clickable {
                                                    if (isArtist) onArtistRadio(detail.tracks.first())
                                                    else onStartRadio(detail.tracks.first())
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Filled.Radio, if (isArtist) "Artist Radio" else "Start Radio", tint = Color.White, modifier = Modifier.size(22.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Inline Search Bar (toggled from top glass pill)
                    item(key = "detail_search_bar") {
                        AnimatedVisibility(visible = searchOpen) {
                            OutlinedTextField(
                                value = filterQuery,
                                onValueChange = { filterQuery = it },
                                placeholder = { Text("Filter tracks in ${detail.title}...", color = Color.White.copy(alpha = 0.5f)) },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.7f)) },
                                trailingIcon = {
                                    IconButton(onClick = { filterQuery = ""; searchOpen = false }) {
                                        Icon(Icons.Filled.Close, "Close search", tint = Color.White.copy(alpha = 0.7f))
                                    }
                                },
                                singleLine = true,
                                shape = MxShape.control,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = accent,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                                    focusedContainerColor = Color.White.copy(alpha = 0.06f),
                                    unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // 3. Description + Track count / Popular header
                    item(key = "detail_meta") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 6.dp)
                        ) {
                            if (detail.description.isNotBlank() && !isArtist) {
                                Text(
                                    text = detail.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isArtist) "Popular" else "${filteredTracks.size} tracks",
                                    style = if (isArtist) {
                                        MaterialTheme.typography.headlineSmall
                                    } else {
                                        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    },
                                    color = if (isArtist) Color.White else Color.White.copy(alpha = 0.70f)
                                )
                                if (isArtist && filteredTracks.size > 5) {
                                    TextButton(onClick = { showAllPopular = !showAllPopular }) {
                                        Text(
                                            text = if (showAllPopular) "Show less" else "More",
                                            color = lerp(accent, Color.White, 0.4f),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Tracks List
                    if (displayedTracks.isEmpty()) {
                        item(key = "detail_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No playable tracks found.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(displayedTracks, key = { idx, t -> "${t.videoId}_$idx" }, contentType = { _, _ -> "DetailScreen_392" }) { index, track ->
                            val isCurrent = playbackState.currentTrack?.videoId == track.videoId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 3.dp)
                                    .clip(MxShape.slab)
                                    // liquid glass: top-lit white veil + hairline (accent-tinted for the playing row)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                (if (isCurrent) accent else Color.White).copy(alpha = if (isCurrent) 0.26f else 0.10f),
                                                (if (isCurrent) accent else Color.White).copy(alpha = if (isCurrent) 0.14f else 0.045f)
                                            )
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        Brush.verticalGradient(
                                            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                                        ),
                                        MxShape.slab
                                    )
                                    .combinedClickable(
                                        onClick = { onPlayQueue(filteredTracks, index, false) },
                                        onLongClick = { sheetTrack = track }
                                    )
                                    .padding(start = 8.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(50.dp)) {
                                    ArtworkImage(
                                        url = com.example.ui.components.rememberCanonicalArtUrl(track),
                                        contentDescription = track.title,
                                        shape = MxShape.cover,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(MxShape.cover)
                                                .background(Color.Black.copy(alpha = 0.5f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AnimatedEqualizerBars(isPlaying = playbackState.isPlaying, barColor = Color.White)
                                        }
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    com.example.ui.components.SongTitleWithExplicit(
                                        title = track.title,
                                        isExplicit = track.isExplicit,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isCurrent) lerp(accent, Color.White, 0.4f) else Color.White,
                                        badgeContainerColor = Color.White.copy(alpha = 0.22f),
                                        badgeContentColor = Color.White
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.68f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { sheetTrack = track },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "Track options",
                                        tint = Color.White.copy(alpha = 0.88f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 5. Artist Albums, Singles, Featured On & Related Shelves
                    if (detail.relatedShelves.isNotEmpty()) {
                        detail.relatedShelves.forEachIndexed { shelfIdx, shelf ->
                            item(key = "rel_shelf_${shelf.title}_$shelfIdx") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 20.dp)
                                ) {
                                    Text(
                                        text = shelf.title,
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        itemsIndexed(shelf.items, key = { idx, card -> "${shelf.title}_${card.id}_$idx" }, contentType = { _, _ -> "DetailScreen_479" }) { _, card ->
                                            BrowseShelfCard(
                                                card = card,
                                                isPlayingThis = card.type == BrowseItemType.SONG &&
                                                    playbackState.currentTrack?.videoId == card.id &&
                                                    playbackState.isPlaying,
                                                onClick = {
                                                    if (card.type == BrowseItemType.SONG) {
                                                        val songQueue = shelf.items
                                                            .filter { it.type == BrowseItemType.SONG }
                                                            .map { it.toTrackItem() }
                                                        val idx = songQueue.indexOfFirst { it.videoId == card.id }.coerceAtLeast(0)
                                                        onPlayQueue(songQueue, idx, false)
                                                    } else {
                                                        onOpenCollection(card)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }

        // Floating Liquid Glass Top Bar (Back Circle + Right Action Pill)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .glassSurface(CircleShape, tint = palette.c1, tintAlpha = 0.28f)
                    .clickable(onClick = onBack)
                    .testTag("detail_back_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (detail != null && detail.tracks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .glassSurface(CircleShape, tint = palette.c1, tintAlpha = 0.28f)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { searchOpen = !searchOpen },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search in playlist",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { sheetTrack = detail.tracks.first() },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    sheetTrack?.let { t ->
        TrackActionsSheet(
            track = t,
            isLiked = t.videoId in likedIds,
            onDismiss = { sheetTrack = null },
            onPlayNext = { onPlayNext(t) },
            onAddToQueue = { onAddToQueue(t) },
            onToggleLike = { onToggleLike(t) },
            onStartRadio = { onStartRadio(t) },
            onArtistRadio = { onArtistRadio(t) },
            savedPlaylists = savedPlaylists,
            onAddToPlaylist = onAddToPlaylist,
            onCreatePlaylistWithTrack = onCreatePlaylistWithTrack,
            sleepTimerMinutes = sleepTimerMinutes,
            onSetSleepTimer = onSetSleepTimer,
            onRemoveFromPlaylist = onRemoveFromPlaylist?.let { remove -> { remove(t) } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistDetailSheetLayout(
    detail: BrowseCollectionDetail,
    filteredTracks: List<TrackItem>,
    displayedTracks: List<TrackItem>,
    showAllPopular: Boolean,
    onToggleShowAll: () -> Unit,
    searchOpen: Boolean,
    filterQuery: String,
    onFilterQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    accent: Color,
    playbackState: PlaybackState,
    onPlayQueue: (List<TrackItem>, Int, Boolean) -> Unit,
    onOpenTrackSheet: (TrackItem) -> Unit,
    onOpenCollection: (BrowseCard) -> Unit,
    bottomContentPadding: Dp
) {
    val sheetBg = Color(0xFF181A1F)
    val playlistShelf = detail.relatedShelves.firstOrNull {
        it.title.contains("playlist", ignoreCase = true) ||
            it.title.contains("featured", ignoreCase = true)
    }
    val otherShelves = detail.relatedShelves.filter { it != playlistShelf }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .rubberBand()
            .background(sheetBg),
        contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp)
    ) {
        item(key = "artist_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(350.dp)
            ) {
                AsyncImage(
                    model = sharpArtworkUrl(detail.thumbnailUrl).ifBlank { null },
                    contentDescription = detail.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().sharedCover(SharedCover.armedKey ?: "cover/none")
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.25f),
                                0.45f to Color.Transparent,
                                0.85f to Color.Black.copy(alpha = 0.72f),
                                1.0f to Color.Black.copy(alpha = 0.85f)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 20.dp, end = 20.dp, bottom = 38.dp)
                ) {
                    Text(
                        text = detail.title,
                        color = Color.White,
                        fontSize = 38.sp,
                        lineHeight = 42.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detail.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = detail.subtitle,
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(sheetBg)
                )
            }
        }

        item(key = "artist_search_bar") {
            AnimatedVisibility(visible = searchOpen) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = onFilterQueryChange,
                    placeholder = { Text("Filter songs by ${detail.title}...", color = Color.White.copy(alpha = 0.5f)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.7f)) },
                    trailingIcon = {
                        IconButton(onClick = onCloseSearch) {
                            Icon(Icons.Filled.Close, "Close search", tint = Color.White.copy(alpha = 0.7f))
                        }
                    },
                    singleLine = true,
                    shape = MxShape.control,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedContainerColor = Color.White.copy(alpha = 0.06f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        item(key = "artist_popular_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetBg)
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Popular songs",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (filteredTracks.size > 5) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF262930))
                            .clickable(onClick = onToggleShowAll)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showAllPopular) "Show less" else "All songs",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        itemsIndexed(displayedTracks, key = { idx, t -> "artist_${t.videoId}_$idx" }, contentType = { _, _ -> "DetailScreen_754" }) { index, track ->
            val isCurrent = playbackState.currentTrack?.videoId == track.videoId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isCurrent) accent.copy(alpha = 0.16f) else sheetBg)
                    .combinedClickable(
                        onClick = { onPlayQueue(filteredTracks, index, false) },
                        onLongClick = { onOpenTrackSheet(track) }
                    )
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(50.dp)) {
                    ArtworkImage(
                        url = com.example.ui.components.rememberCanonicalArtUrl(track),
                        contentDescription = track.title,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedEqualizerBars(isPlaying = playbackState.isPlaying, barColor = Color.White)
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    com.example.ui.components.SongTitleWithExplicit(
                        title = track.title,
                        isExplicit = track.isExplicit,
                        style = androidx.compose.ui.text.TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (isCurrent) lerp(accent, Color.White, 0.4f) else Color.White,
                        badgeContainerColor = Color.White.copy(alpha = 0.22f),
                        badgeContentColor = Color.White
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.artist,
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { onOpenTrackSheet(track) },
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        val inPlaylistsItems = playlistShelf?.items.orEmpty()
        if (inPlaylistsItems.isNotEmpty()) {
            item(key = "artist_in_playlists") {
                val palettes = remember {
                    listOf(
                        listOf(Color(0xFFE66B70), Color(0xFFD98784)),
                        listOf(Color(0xFFE9C46A), Color(0xFFD6A852)),
                        listOf(Color(0xFF5C7CFA), Color(0xFF3B5BDB)),
                        listOf(Color(0xFF4ECDC4), Color(0xFF2B9A94))
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp)
                ) {
                    Text(
                        text = "In playlists",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(inPlaylistsItems, key = { idx, c -> "inpl_${c.id}_$idx" }, contentType = { _, _ -> "DetailScreen_850" }) { idx, card ->
                            val colors = palettes[idx % palettes.size]
                            Box(
                                modifier = Modifier
                                    .size(168.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Brush.linearGradient(colors))
                                    .clickable { onOpenCollection(card) }
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.14f),
                                        radius = size.width * 0.48f,
                                        center = Offset(size.width * 0.52f, size.height * 0.72f)
                                    )
                                    drawCircle(
                                        color = colors.first().copy(alpha = 0.35f),
                                        radius = size.width * 0.24f,
                                        center = Offset(size.width * 0.52f, size.height * 0.72f)
                                    )
                                }
                                Text(
                                    text = card.title,
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        otherShelves.forEachIndexed { shelfIdx, shelf ->
            item(key = "artist_rel_${shelf.title}_$shelfIdx") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp)
                ) {
                    Text(
                        text = shelf.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(shelf.items, key = { idx, card -> "${shelf.title}_${card.id}_$idx" }, contentType = { _, _ -> "DetailScreen_908" }) { _, card ->
                            BrowseShelfCard(
                                card = card,
                                isPlayingThis = card.type == BrowseItemType.SONG &&
                                    playbackState.currentTrack?.videoId == card.id &&
                                    playbackState.isPlaying,
                                onClick = {
                                    if (card.type == BrowseItemType.SONG) {
                                        val songQueue = shelf.items
                                            .filter { it.type == BrowseItemType.SONG }
                                            .map { it.toTrackItem() }
                                        val idx = songQueue.indexOfFirst { it.videoId == card.id }.coerceAtLeast(0)
                                        onPlayQueue(songQueue, idx, false)
                                    } else {
                                        onOpenCollection(card)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
