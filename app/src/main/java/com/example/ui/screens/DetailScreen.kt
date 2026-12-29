package com.example.ui.screens

import com.example.ui.components.m3MediaButton
import com.example.ui.components.mxMarquee
import androidx.compose.ui.graphics.luminance
import com.example.ui.theme.albumInk
import com.example.ui.components.swipeBack
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import com.example.ui.components.rememberRubberBand
import com.example.ui.components.rubberBand
import com.example.ui.components.rubberBandHeroStretch
import com.example.ui.components.rubberBandNestedScroll
import com.example.ui.components.rubberBandOffset
import com.example.ui.components.MxPillButton
import androidx.compose.foundation.border
import com.example.ui.theme.MxShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
    motionArtwork: Boolean = false,
    /** Settings > Appearance > Album Screen. */
    albumStyle: AlbumScreenStyle = AlbumScreenStyle(),
    /** "+" on an album: saves it as a playlist (title, songs). Null hides the saved state change. */
    onSaveToLibrary: ((String, List<TrackItem>) -> Unit)? = null
) {
    val detail = (detailState as? UiState.Success)?.data
    val artUrl = detail?.thumbnailUrl.orEmpty()
    val palette = rememberArtPalette(artUrl, detail?.id)
    val accent by rememberSongAccentColor(artUrl, detail?.id)

    // Material 3 album-color-based deep background & elevated surface
    // The hero melts into the cover's colour: a deep tint in dark themes, a pale one in light.
    val lightPage = MaterialTheme.colorScheme.background.luminance() > 0.5f
    androidx.compose.runtime.SideEffect {
        com.example.ui.theme.ArtworkPageInk.album =
            if (lightPage) com.example.ui.theme.ArtworkPageInk.Dark else Color.White
    }
    val deepTintBg = if (lightPage) lerp(Color.White, palette.c1, 0.10f) else lerp(Color(0xFF07080C), palette.c1, 0.18f)
    val heroTintMid = if (lightPage) lerp(Color.White, palette.c1, 0.20f) else lerp(Color(0xFF12141B), palette.c1, 0.32f)

    // Apple Music style page: albums only (playlists, mixes and artists keep their own headers)
    val appleAlbum = albumStyle.apple && detail?.type == BrowseItemType.ALBUM
    val albumBackdrop = albumBackdropColor(palette.c1, albumStyle)
        .let { if (lightPage) lerp(it, Color.White, 0.86f) else it }
    var savedToLibrary by remember(detail?.id) { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    var searchOpen by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var showAllPopular by remember { mutableStateOf(false) }
    var showArtistVideo by remember(detail?.id) { mutableStateOf(true) }
    var artistHasVideo by remember(detail?.id) { mutableStateOf(false) }
    var sheetTrack by remember { mutableStateOf<TrackItem?>(null) }
    val rubber = rememberRubberBand()

    Box(
        modifier = modifier
            .fillMaxSize()
            .swipeBack(onBack)
            .background(if (appleAlbum) albumBackdrop else deepTintBg)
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
                val localMatches = remember(detail.tracks, filterQuery) {
                    if (filterQuery.isBlank()) detail.tracks
                    else detail.tracks.filter {
                        it.title.contains(filterQuery, ignoreCase = true) ||
                            it.artist.contains(filterQuery, ignoreCase = true)
                    }
                }
                // An artist page holds only a few songs, so a search there also asks the catalogue
                val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application
                val remoteMatches by androidx.compose.runtime.produceState(emptyList<TrackItem>(), detail.title, filterQuery) {
                    value = emptyList()
                    val query = filterQuery.trim()
                    if (!isArtist || query.length < 2) return@produceState
                    kotlinx.coroutines.delay(350)
                    value = com.example.player.PulseServices.repository(app)
                        .search("${detail.title} $query", songsOnly = true).getOrNull()?.songs.orEmpty()
                        .filter { it.artist.contains(detail.title, ignoreCase = true) }
                }
                val filteredTracks = remember(localMatches, remoteMatches) {
                    (localMatches + remoteMatches).distinctBy { it.videoId }
                }
                val displayedTracks = if (isArtist && !showAllPopular && filterQuery.isBlank()) {
                    filteredTracks.take(5)
                } else {
                    filteredTracks
                }

                if (isArtist) {
                    com.example.canvas.CanvasServices.animatedEnabled = motionArtwork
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
                        showArtistVideo = showArtistVideo,
                        onArtistHasVideoChange = { artistHasVideo = it },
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
                    val searchBarItem: LazyListScope.() -> Unit = {
                        // 2. Inline Search Bar (toggled from top glass pill)
                        item(key = "detail_search_bar") {
                            AnimatedVisibility(visible = searchOpen) {
                                OutlinedTextField(
                                    value = filterQuery,
                                    onValueChange = { filterQuery = it },
                                    placeholder = { Text("Filter tracks in ${detail.title}...", color = albumInk.copy(alpha = 0.5f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = albumInk.copy(alpha = 0.7f)) },
                                    trailingIcon = {
                                        IconButton(onClick = { filterQuery = ""; searchOpen = false }) {
                                            Icon(Icons.Filled.Close, "Close search", tint = albumInk.copy(alpha = 0.7f))
                                        }
                                    },
                                    singleLine = true,
                                    shape = MxShape.control,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = albumInk,
                                        unfocusedTextColor = albumInk,
                                        focusedBorderColor = accent,
                                        unfocusedBorderColor = albumInk.copy(alpha = 0.16f),
                                        focusedContainerColor = albumInk.copy(alpha = 0.06f),
                                        unfocusedContainerColor = albumInk.copy(alpha = 0.04f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    if (appleAlbum) {
                        appleAlbumItems(
                            detail = detail,
                            displayedTracks = displayedTracks,
                            allTracks = filteredTracks,
                            style = albumStyle,
                            backdrop = albumBackdrop,
                            glassTint = palette.c1,
                            motionArtwork = motionArtwork,
                            rubber = rubber,
                            playbackState = playbackState,
                            savedToLibrary = savedToLibrary,
                            onPlayQueue = onPlayQueue,
                            onSaveToLibrary = {
                                onSaveToLibrary?.invoke(detail.title, detail.tracks)
                                savedToLibrary = true
                            },
                            onOpenTrackSheet = { sheetTrack = it },
                            betweenActionsAndTracks = searchBarItem
                        )
                    } else {
                    // 1. Full-bleed Hero Header with Album-Color Gradient Melt
                    item(key = "detail_hero") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isArtist) 370.dp else 480.dp)
                        ) {
                            // Full-bleed hero artwork (animated when the first song has motion artwork)
                            com.example.ui.components.HeroArtwork(
                                track = detail.tracks.firstOrNull(),
                                url = detail.thumbnailUrl,
                                motion = motionArtwork,
                                blendColor = deepTintBg,
                                // the cover runs edge to edge, up behind the status bar, for playlists as for artists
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
                                    color = albumInk,
                                    maxLines = 1,
                                    modifier = Modifier.mxMarquee()
                                )
                                if (detail.subtitle.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = detail.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = albumInk.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                                    )
                                }

                                Spacer(Modifier.height(18.dp))

                                if (detail.tracks.isNotEmpty()) {
                                    // Play (the one main action) | Shuffle | Radio
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isArtist) MxPillButton(
                                            label = "Play",
                                            icon = Icons.Filled.PlayArrow,
                                            height = 48.dp,
                                            onClick = { onPlayQueue(detail.tracks, 0, false) },
                                            modifier = Modifier.testTag("detail_play_all_btn")
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .m3MediaButton(CircleShape)
                                                .clickable { onPlayQueue(detail.tracks, 0, true) }
                                                .testTag("detail_shuffle_btn"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Filled.Shuffle, stringResource(R.string.action_shuffle), tint = albumInk, modifier = Modifier.size(22.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .m3MediaButton(CircleShape)
                                                .clickable {
                                                    if (isArtist) onArtistRadio(detail.tracks.first())
                                                    else onStartRadio(detail.tracks.first())
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Filled.Radio, if (isArtist) "Artist Radio" else "Start Radio", tint = albumInk, modifier = Modifier.size(22.dp))
                                        }
                                        if (!isArtist) {
                                            Spacer(Modifier.weight(1f))
                                            Box(
                                                Modifier.size(56.dp).clip(CircleShape).background(accent)
                                                    .clickable { onPlayQueue(detail.tracks, 0, false) }
                                                    .testTag("detail_play_all_btn"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Filled.PlayArrow, "Play", tint = if (accent.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(32.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    searchBarItem()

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
                                    color = albumInk.copy(alpha = 0.72f),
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
                                    color = if (isArtist) albumInk else albumInk.copy(alpha = 0.70f)
                                )
                                if (isArtist && filteredTracks.size > 5) {
                                    TextButton(onClick = { showAllPopular = !showAllPopular }) {
                                        Text(
                                            text = if (showAllPopular) "Show less" else "More",
                                            color = lerp(accent, albumInk, 0.4f),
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
                                    color = albumInk.copy(alpha = 0.65f)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(displayedTracks, key = { idx, t -> "${t.videoId}_$idx" }, contentType = { _, _ -> "DetailScreen_392" }) { index, track ->
                            val isCurrent = playbackState.currentTrack?.videoId == track.videoId
                            // flat rows like the queue: no card, no border. Soft highlight while pressed; the playing row is tinted.
                            val rowInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            val rowPressed by rowInteraction.collectIsPressedAsState()
                            val rowColor by androidx.compose.animation.animateColorAsState(
                                targetValue = when {
                                    rowPressed -> albumInk.copy(alpha = 0.08f)
                                    isCurrent -> accent.copy(alpha = 0.16f)
                                    else -> Color.Transparent
                                },
                                animationSpec = androidx.compose.animation.core.tween(140),
                                label = "detail_row_bg"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(rowColor)
                                    .combinedClickable(
                                        interactionSource = rowInteraction,
                                        indication = null,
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
                                        color = if (isCurrent) lerp(accent, albumInk, 0.4f) else albumInk,
                                        badgeContainerColor = albumInk.copy(alpha = 0.22f),
                                        badgeContentColor = albumInk
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = displayArtists(track.artist),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = albumInk.copy(alpha = 0.68f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                                    )
                                }
                                IconButton(
                                    onClick = { sheetTrack = track },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "Track options",
                                        tint = albumInk.copy(alpha = 0.88f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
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
                                        color = albumInk,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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

        if (appleAlbum) {
            // deeper colour toward the bottom like Apple Music; above the list so the cover melt stays seamless
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = if (lightPage) 0f else 0.34f))
                )
            )
        }

        com.example.ui.components.SwipeBackPill(Modifier.align(Alignment.CenterStart).padding(start = 4.dp))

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
                    .m3MediaButton(CircleShape)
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

            if (appleAlbum && detail != null && detail.tracks.isNotEmpty()) {
                // Apple Music: Share and More (...) in one clear glass pill
                Row(
                    modifier = Modifier
                        .m3MediaButton(CircleShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { shareAlbumLink(context, detail) },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Filled.IosShare, "Share album", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Box {
                        IconButton(onClick = { moreMenuOpen = true }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Filled.MoreHoriz, "More options", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        androidx.compose.material3.DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Search in album") },
                                onClick = { moreMenuOpen = false; searchOpen = true }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Start radio") },
                                onClick = { moreMenuOpen = false; onStartRadio(detail.tracks.first()) }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Add all to queue") },
                                onClick = { moreMenuOpen = false; detail.tracks.forEach(onAddToQueue) }
                            )
                        }
                    }
                }
            } else if (detail != null && detail.tracks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .m3MediaButton(CircleShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (detail.type == BrowseItemType.ARTIST && artistHasVideo) {
                        IconButton(
                            onClick = { showArtistVideo = !showArtistVideo },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = if (showArtistVideo) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                                contentDescription = if (showArtistVideo) "Hide artist video" else "Show artist video",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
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
    showArtistVideo: Boolean,
    onArtistHasVideoChange: (Boolean) -> Unit,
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

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // the search field sits under the tall header: bring it into view when it is opened
    val topGapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.roundToPx() }
    androidx.compose.runtime.LaunchedEffect(searchOpen) {
        if (searchOpen) listState.animateScrollToItem(1, -topGapPx)
    }

    LazyColumn(
        state = listState,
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
                val spotifyContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val spotify by androidx.compose.runtime.produceState<com.example.canvas.SpotifyArtistInfo?>(null, detail.title) {
                    value = com.example.canvas.CanvasServices.spotifyArtist(spotifyContext, detail.title)
                }
                val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val motionOn = com.example.canvas.CanvasServices.animatedEnabled
                // Apple Music's own animated artist editorial video (NOT a top song's Canvas/motion artwork).
                // Matches SimpMusic's ArtistViewModel + ArtistScreen architecture.
                val artistEditorial by androidx.compose.runtime.produceState<com.example.canvas.ArtistEditorial?>(null, detail.title, motionOn) {
                    value = if (motionOn) com.example.canvas.CanvasServices.artistEditorial(appContext, detail.title) else null
                }
                androidx.compose.runtime.LaunchedEffect(artistEditorial?.hasVideo) {
                    onArtistHasVideoChange(artistEditorial?.hasVideo == true)
                }
                val isPortrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val artistHeroVideo = if (motionOn && showArtistVideo) {
                    artistEditorial?.toCanvasArtwork(preferPortrait = isPortrait)
                } else null
                AsyncImage(
                    model = artistEditorial?.heroImageUrl?.ifBlank { null }
                        ?: spotify?.imageUrl?.ifBlank { null }
                        ?: sharpArtworkUrl(detail.thumbnailUrl).ifBlank { null },
                    contentDescription = detail.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().sharedCover(SharedCover.armedKey ?: "cover/none")
                )
                artistHeroVideo?.let {
                    com.example.canvas.CanvasArtworkPlayer(
                        artwork = it, isMusicPlaying = true, active = true, onReadyChange = {}, onError = {},
                        blendColor = sheetBg, gradientBlur = true, modifier = Modifier.fillMaxSize()
                    )
                }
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
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 38.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    spotify?.let { info ->
                        val line = listOfNotNull(
                            info.followers.takeIf { it > 0 }?.let { "%,d followers".format(it) },
                            info.genres.take(3).joinToString(", ").ifBlank { null }
                        ).joinToString(" • ")
                        if (line.isNotBlank()) Text("Spotify: $line", color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelLarge)
                    }
                    val logoUrl = artistEditorial?.logoUrl
                    var logoLoaded by androidx.compose.runtime.saveable.rememberSaveable(logoUrl) { mutableStateOf(false) }
                    val logoAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (!logoUrl.isNullOrBlank() && logoLoaded) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.tween(500),
                        label = "artistNameLogo"
                    )
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (logoAlpha < 1f) {
                            Text(
                                text = detail.title,
                                color = Color.White,
                                fontSize = 38.sp,
                                lineHeight = 42.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.8).sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier
                                    .graphicsLayer { alpha = 1f - logoAlpha }
                                    .mxMarquee()
                            )
                        }
                        if (!logoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = logoUrl,
                                contentDescription = detail.title,
                                contentScale = ContentScale.Fit,
                                onSuccess = { logoLoaded = true },
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .heightIn(max = 84.dp)
                                    .graphicsLayer { alpha = logoAlpha }
                            )
                        }
                    }
                    if (detail.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = detail.subtitle,
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(sheetBg)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = onFilterQueryChange,
                        placeholder = { Text("Filter songs by ${detail.title}...", color = Color.White.copy(alpha = 0.52f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.72f)) },
                        trailingIcon = {
                            IconButton(onClick = onCloseSearch) {
                                Icon(Icons.Filled.Close, "Close search", tint = Color.White.copy(alpha = 0.72f))
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White.copy(alpha = 0.28f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                            focusedContainerColor = Color.White.copy(alpha = 0.09f),
                            unfocusedContainerColor = Color.White.copy(alpha = 0.06f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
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
                    color = albumInk,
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
                            color = albumInk.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = albumInk.copy(alpha = 0.85f),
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
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(3.dp))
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
                        color = if (isCurrent) lerp(accent, albumInk, 0.4f) else albumInk,
                        badgeContainerColor = albumInk.copy(alpha = 0.22f),
                        badgeContentColor = albumInk
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = displayArtists(track.artist),
                        color = albumInk.copy(alpha = 0.55f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                }
                IconButton(
                    onClick = { onOpenTrackSheet(track) },
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options",
                        tint = albumInk.copy(alpha = 0.88f),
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
                        color = albumInk,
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
                        color = albumInk,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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

/** Opens the system share sheet with the album's YouTube Music link. */
private fun shareAlbumLink(context: android.content.Context, detail: BrowseCollectionDetail) {
    val artist = albumArtistLine(detail)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, detail.title)
        putExtra(
            android.content.Intent.EXTRA_TEXT,
            (if (artist.isBlank()) detail.title else "${detail.title} \u2022 $artist") +
                "\nhttps://music.youtube.com/browse/${detail.id}"
        )
    }
    runCatching {
        context.startActivity(
            android.content.Intent.createChooser(send, "Share album")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
