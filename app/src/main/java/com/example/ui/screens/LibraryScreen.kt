package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import com.example.ui.components.MxButtonStyle
import com.example.ui.components.MxEmptyState
import com.example.ui.components.MxPillButton
import com.example.ui.components.rubberBand
import com.example.ui.components.rubberBandNestedScroll
import com.example.ui.components.rubberBandOffset
import com.example.ui.theme.MixtapeAuraViolet
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import com.example.ui.components.GlassWeight
import com.example.ui.components.HeaderIconButton
import com.example.ui.components.glassCard
import com.example.ui.components.glassControl
import com.example.ui.components.songGlow
import com.example.ui.components.LargeScreenHeader
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.CachedTrackEntity
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.toTrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.ArtworkImage
import com.example.ui.components.TrackRowItem

@Composable
fun LibraryScreen(
    likedTracks: List<TrackItem>,
    recentlyPlayed: List<CachedTrackEntity>,
    likedIds: Set<String>,
    playbackState: PlaybackState,
    onPlayQueue: (List<TrackItem>, Int, Boolean) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    /** Library rows / long-press put the song right after the one playing (the old wiring appended it to the END). */
    onPlayNext: (TrackItem) -> Unit = onAddToQueue,
    bottomContentPadding: Dp,
    onOpenSettings: () -> Unit = {},
    userName: String = "",
    onOpenStats: (() -> Unit)? = null,
    onImportPlaylist: ((String) -> Unit)? = null,
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onOpenPlaylist: (SavedPlaylist) -> Unit = {},
    onDeletePlaylist: (SavedPlaylist) -> Unit = {},
    downloadedTracks: List<TrackItem> = emptyList(),
    onRemoveDownload: (TrackItem) -> Unit = {},
    isNetworkOffline: Boolean = false,
    openOfflineCategory: Boolean = false,
    onConsumedOpenOffline: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // 0 Playlists, 1 Liked, 2 Recent, 3 Albums, 4 Artists, 5 Downloaded
    var selectedCategory by rememberSaveable { mutableIntStateOf(if (openOfflineCategory) 5 else 1) }
    androidx.compose.runtime.LaunchedEffect(openOfflineCategory) {
        if (openOfflineCategory) {
            selectedCategory = 5
            onConsumedOpenOffline()
        }
    }
    var showImportDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var importInputUrl by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var selectedAlbumName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var albumSheetTrack by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<TrackItem?>(null) }

    val recentTracks = remember(recentlyPlayed) { recentlyPlayed.map { it.toTrackItem() } }
    val allTracks = remember(likedTracks, recentlyPlayed) {
        (likedTracks + recentlyPlayed.map { it.toTrackItem() }).distinctBy { it.videoId }
    }
    val albums = remember(allTracks) { albumTiles(allTracks) }
    val artists = remember(allTracks) { artistTiles(allTracks) }

    // Tracks shown by a category. Taking the category as a parameter (not reading `selectedCategory`) lets the outgoing
    // page of the swipe transition keep showing ITS OWN songs while it fades out.
    fun tracksFor(category: Int): List<TrackItem> = when (category) {
        1 -> likedTracks
        2 -> recentTracks
        5 -> downloadedTracks
        else -> emptyList()
    }
    val accent = MaterialTheme.colorScheme.primary
    // One scroll state for the chip row, shared by the page that leaves and the page that arrives, so the chips do not
    // jump back to the start when the page changes.
    val chipScroll = rememberScrollState()

    val collections = remember(likedTracks.size, recentTracks.size, savedPlaylists.size, albums.size, artists.size, downloadedTracks.size) {
        listOf(
            LibraryCollection(0, "Playlists", savedPlaylists.size, Icons.AutoMirrored.Filled.QueueMusic),
            LibraryCollection(1, "Liked", likedTracks.size, Icons.Filled.Favorite),
            LibraryCollection(2, "Recent", recentTracks.size, Icons.Filled.History),
            LibraryCollection(3, "Albums", albums.size, Icons.Filled.Album),
            LibraryCollection(4, "Artists", artists.size, Icons.Filled.Person),
            LibraryCollection(5, "Downloads", downloadedTracks.size, Icons.Filled.ArrowDownward)
        )
    }

    // One header for every category: it scrolls away together with the content (a single smooth scroll).
    val header: @Composable (Int) -> Unit = { category ->
        val current = collections[category]
        val activeTracks = tracksFor(category)
        Column(modifier = Modifier.fillMaxWidth()) {
            LargeScreenHeader(
                title = "Library",
                subtitle = "${likedTracks.size} liked, ${savedPlaylists.size} playlists, ${downloadedTracks.size} offline",
                enableAuraGlow = false,
                actions = {
                    if (onOpenStats != null) {
                        HeaderIconButton(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Listening stats",
                            onClick = onOpenStats
                        )
                    }
                    HeaderIconButton(
                        icon = Icons.Filled.Add,
                        contentDescription = "Import playlist",
                        onClick = { showImportDialog = true }
                    )
                    com.example.ui.components.UserInitialButton(
                        name = userName,
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("library_settings_button")
                    )
                }
            )

            if (isNetworkOffline && selectedCategory != 5) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = { selectedCategory = 5 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Offline — Tap to jump to ${downloadedTracks.size} playable offline tracks",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }

            // Compact filter chips (icon, name, count). The old 124 x 88 dp cards were wider than a third of the screen, so
            // the third one was always cut off at the edge and the row looked broken.
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .horizontalScroll(chipScroll)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                collections.forEach { c ->
                    CollectionChip(
                        collection = c,
                        selected = c.id == selectedCategory,
                        onClick = { selectedCategory = c.id }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = current.label,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Mx.ink
                    )
                    Text(
                        text = if (category == 0) {
                            // the Liked Songs tile is always shown first, so it counts here too
                            "${current.count + 1} playlists"
                        } else if (current.count == 1) "1 item" else "${current.count} items",
                        style = MaterialTheme.typography.bodySmall,
                        color = Mx.mist
                    )
                }
                if (activeTracks.isNotEmpty()) {
                    LibraryPillButton(
                        label = "Play",
                        icon = Icons.Filled.PlayArrow,
                        filled = true,
                        accent = accent,
                        onClick = { onPlayQueue(activeTracks, 0, false) }
                    )
                    Spacer(Modifier.width(8.dp))
                    LibraryPillButton(
                        label = "Shuffle",
                        icon = Icons.Filled.Shuffle,
                        filled = false,
                        accent = accent,
                        onClick = { onPlayQueue(activeTracks, 0, true) },
                        modifier = Modifier.testTag("library_shuffle_btn")
                    )
                }
            }
        }
    }

    val latestCategory by androidx.compose.runtime.rememberUpdatedState(selectedCategory)
    val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // the wash the glass panels sit on (drawn once, no blur): follows the playing song's colour
            .songGlow(MaterialTheme.colorScheme.primary, if (playbackState.currentTrack != null) 1f else 0.45f)
            .testTag("library_screen")
            // Swipe sideways to move to the next / previous collection (the chips follow).
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragCancel = { total = 0f },
                    onDragEnd = {
                        if (kotlin.math.abs(total) > swipeThresholdPx) {
                            val next = (latestCategory + if (total < 0f) 1 else -1).coerceIn(0, 5)
                            if (next != latestCategory) selectedCategory = next
                        }
                        total = 0f
                    },
                    onHorizontalDrag = { _, dx -> total += dx }
                )
            }
    ) {
        AnimatedContent(
            targetState = selectedCategory,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                // Fade-through with a short directional slide: the old page leaves quickly, the new one settles in.
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(tween(260, delayMillis = 80, easing = LinearOutSlowInEasing)) +
                    slideInHorizontally(tween(360, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) { dir * (it / 9) }) togetherWith
                    (fadeOut(tween(110, easing = FastOutLinearInEasing)) +
                        slideOutHorizontally(tween(260, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) { -dir * (it / 14) })
            },
            label = "library_category"
        ) { category ->
        val pageTracks = tracksFor(category)
        val pageHeader: @Composable () -> Unit = { header(category) }
        when (category) {
            0 -> PlaylistsSection(
                likedCount = likedTracks.size,
                onOpenLiked = { selectedCategory = 1 },
                playlists = savedPlaylists,
                onOpenPlaylist = onOpenPlaylist,
                onDeletePlaylist = onDeletePlaylist,
                bottomPadding = bottomContentPadding,
                header = pageHeader
            )
            1, 2 -> SongsSection(
                songsSubTab = if (category == 2) 1 else 0,
                likedTracks = likedTracks,
                recentlyPlayed = recentlyPlayed,
                likedIds = likedIds,
                playbackState = playbackState,
                activeTracks = pageTracks,
                onPlayQueue = onPlayQueue,
                onToggleLike = onToggleLike,
                onAddToQueue = onPlayNext,
                onTrackMenu = { albumSheetTrack = it },
                bottomContentPadding = bottomContentPadding,
                header = pageHeader
            )
            3 -> if (albums.isEmpty()) {
                EmptyWithHeader(pageHeader, "No albums yet", "Albums from songs you like or play will show up here.")
            } else {
                CatalogGridSection(
                    items = albums,
                    bottomPadding = bottomContentPadding,
                    header = pageHeader,
                    onTileClick = { tile -> selectedAlbumName = tile.name }
                )
            }
            4 -> if (artists.isEmpty()) {
                EmptyWithHeader(pageHeader, "No artists yet", "Artists from songs you like or play will show up here.")
            } else {
                CatalogGridSection(
                    items = artists,
                    isCircle = true,
                    bottomPadding = bottomContentPadding,
                    header = pageHeader,
                    onTileClick = { tile -> onOpenArtist(tile.name) }
                )
            }
            else -> {
                if (downloadedTracks.isEmpty()) {
                    EmptyWithHeader(
                        pageHeader, "Nothing downloaded",
                        "Tap the download button in the player to save a song for offline listening."
                    )
                } else {
                    val rubber = com.example.ui.components.rememberRubberBand()
                    androidx.compose.foundation.lazy.LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .rubberBandNestedScroll(rubber)
                            .rubberBandOffset(rubber),
                        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = bottomContentPadding)
                    ) {
                        item(key = "lib_header", contentType = "lib_header") { pageHeader() }
                        itemsIndexed(
                            items = downloadedTracks,
                            key = { idx, t -> "dl_${t.videoId}_$idx" },
                            contentType = { _, _ -> "track_row" }
                        ) { idx, track ->
                            com.example.ui.components.FlatSongRow(
                                track = track,
                                isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                                isPlaying = playbackState.isPlaying,
                                onClick = { onPlayQueue(downloadedTracks, idx, false) },
                                onLongClick = { albumSheetTrack = track },
                                onMoreClick = { albumSheetTrack = track },
                                trailingBadge = "Offline"
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (showImportDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = {
                Text("Import playlist", style = MaterialTheme.typography.headlineSmall, color = Mx.ink)
            },
            text = {
                Column {
                    Text(
                        "Paste a link to a Spotify or YouTube Music playlist to resolve and play all tracks in Mixtape.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = importInputUrl,
                        onValueChange = { importInputUrl = it },
                        placeholder = { Text("https://open.spotify.com/playlist/... or https://music.youtube.com/playlist?list=...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MxShape.control,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Mx.fog,
                            focusedTextColor = Mx.ink,
                            unfocusedTextColor = Mx.ink
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (importInputUrl.isNotBlank()) {
                            onImportPlaylist?.invoke(importInputUrl.trim())
                            selectedCategory = 0 // the imported playlist appears under Playlists
                            showImportDialog = false
                            importInputUrl = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = MxShape.pill
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = Mx.mist)
                }
            },
            containerColor = Mx.slab,
            shape = MxShape.hero
        )
    }

    selectedAlbumName?.let { albumName ->
        val albumTracks = remember(allTracks, albumName) {
            allTracks.filter { it.album.equals(albumName, ignoreCase = true) }
        }
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { selectedAlbumName = null },
            containerColor = com.example.ui.components.frostedSlab(com.example.ui.theme.Mx.slab),
            contentColor = com.example.ui.theme.Mx.ink,
            shape = com.example.ui.theme.MxShape.sheet,
            dragHandle = { com.example.ui.theme.MxSheetHandle() }
        ) {
            com.example.ui.components.FrostedWindowBackdrop()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = albumName,
                    style = MaterialTheme.typography.titleLarge,
                    color = Mx.ink,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                albumTracks.forEachIndexed { idx, track ->
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                        isPlaying = playbackState.isPlaying,
                        isLiked = track.videoId in likedIds,
                        onPlayClick = {
                            selectedAlbumName = null
                            onPlayQueue(albumTracks, idx, false)
                        },
                        onLikeClick = { onToggleLike(track) },
                        onMoreClick = { albumSheetTrack = track }
                    )
                }
            }
        }
    }

    albumSheetTrack?.let { t ->
        com.example.ui.components.TrackActionsSheet(
            track = t,
            isLiked = t.videoId in likedIds,
            onDismiss = { albumSheetTrack = null },
            onPlayNext = { onPlayNext(t) },
            onAddToQueue = { onAddToQueue(t) },
            onToggleLike = { onToggleLike(t) },
            onStartRadio = {},
            onArtistRadio = {},
            showRadioAction = false,
            savedPlaylists = savedPlaylists
        )
    }
}

private data class LibraryCollection(
    val id: Int,
    val label: String,
    val count: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

/** One filter chip: icon, name and count. Selected = filled with the brand colour, idle = a slab. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionChip(collection: LibraryCollection, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "collection_scale"
    )
    val scheme = MaterialTheme.colorScheme
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) scheme.primary else Mx.slabHigh,
        animationSpec = tween(220),
        label = "collection_bg"
    )
    val fg = if (selected) scheme.onPrimary else Mx.ink
    val sub = if (selected) scheme.onPrimary.copy(alpha = 0.78f) else Mx.mist
    val requester = remember { BringIntoViewRequester() }
    // Selecting a chip (also by swiping the page) scrolls it into view.
    androidx.compose.runtime.LaunchedEffect(selected) {
        if (selected) requester.bringIntoView()
    }
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .bringIntoViewRequester(requester)
            .height(42.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (selected) Modifier.clip(MxShape.pill).background(bg)
                else Modifier.glassControl(MxShape.pill)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = collection.icon,
            contentDescription = null,
            tint = if (selected) scheme.onPrimary else Mx.accentText,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = collection.label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
            color = fg,
            maxLines = 1
        )
        Text(
            text = "${collection.count}",
            style = MaterialTheme.typography.labelMedium,
            color = sub,
            maxLines = 1
        )
    }
}

@Composable
private fun LibraryPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    filled: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    MxPillButton(
        label = label,
        icon = icon,
        style = if (filled) MxButtonStyle.Primary else MxButtonStyle.Tonal,
        height = 38.dp,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
private fun EmptyWithHeader(header: @Composable () -> Unit, title: String, subtitle: String) {
    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "lib_header") { header() }
        item(key = "lib_empty") {
            Box(modifier = Modifier.fillMaxWidth().height(380.dp)) {
                LibraryEmptyState(title = title, subtitle = subtitle)
            }
        }
    }
}

@Composable
private fun SongsSection(
    songsSubTab: Int,
    likedTracks: List<TrackItem>,
    recentlyPlayed: List<CachedTrackEntity>,
    likedIds: Set<String>,
    playbackState: PlaybackState,
    activeTracks: List<TrackItem>,
    onPlayQueue: (List<TrackItem>, Int, Boolean) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onTrackMenu: (TrackItem) -> Unit,
    bottomContentPadding: Dp,
    header: @Composable () -> Unit
) {
    if (activeTracks.isEmpty()) {
        EmptyWithHeader(
            header,
            title = if (songsSubTab == 0) "No Liked Songs Yet" else "No Recent Plays",
            subtitle = if (songsSubTab == 0) "Favorite songs by tapping the heart icon while listening." else "Songs you listen to will appear here."
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberBand(),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = bottomContentPadding)
        ) {
            item(key = "lib_header", contentType = "lib_header") { header() }
            if (songsSubTab == 0) {
                itemsIndexed(
                    items = likedTracks,
                    key = { idx, t -> "liked_${t.videoId}_$idx" },
                    contentType = { _, _ -> "track_row" }
                ) { idx, track ->
                    com.example.ui.components.FlatSongRow(
                        track = track,
                        isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                        isPlaying = playbackState.isPlaying,
                        onClick = { onPlayQueue(likedTracks, idx, false) },
                        onLongClick = { onTrackMenu(track) },
                        onMoreClick = { onTrackMenu(track) }
                    )
                }
            } else {
                itemsIndexed(
                    items = recentlyPlayed,
                    key = { idx, e -> "rec_${e.videoId}_$idx" },
                    contentType = { _, _ -> "track_row" }
                ) { idx, entity ->
                    val track = entity.toTrackItem()
                    com.example.ui.components.FlatSongRow(
                        track = track,
                        isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                        isPlaying = playbackState.isPlaying,
                        onClick = { onPlayQueue(activeTracks, idx, false) },
                        onLongClick = { onTrackMenu(track) },
                        onMoreClick = { onTrackMenu(track) },
                        trailingBadge = if (entity.playCount > 1) "${entity.playCount}x" else null
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlaylistsSection(
    likedCount: Int,
    onOpenLiked: () -> Unit,
    playlists: List<SavedPlaylist>,
    onOpenPlaylist: (SavedPlaylist) -> Unit,
    onDeletePlaylist: (SavedPlaylist) -> Unit,
    bottomPadding: Dp,
    header: @Composable () -> Unit
) {
    var pendingDelete by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<SavedPlaylist?>(null)
    }
    pendingDelete?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = {
                Icon(
                    androidx.compose.material.icons.Icons.Filled.Delete,
                    contentDescription = null,
                    tint = Mx.danger
                )
            },
            title = { Text("Remove playlist?", color = Mx.ink) },
            text = { Text("\"${target.title}\" will be removed from your library.", color = Mx.mist) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { onDeletePlaylist(target); pendingDelete = null }) {
                    Text("Remove", color = Mx.danger)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel", color = Mx.mist)
                }
            },
            containerColor = Mx.slab,
            shape = MxShape.hero
        )
    }
    run {
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberBand(),
            contentPadding = PaddingValues(bottom = bottomPadding + 20.dp)
        ) {
            item(key = "lib_header", contentType = "lib_header") { header() }
            item(key = "liked_songs_row") {
                PlaylistRow(
                    title = "Liked Songs",
                    subtitle = "$likedCount tracks",
                    onClick = onOpenLiked,
                    cover = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MixtapeAuraViolet))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                )
            }
            itemsIndexed(
                items = playlists,
                key = { idx, playlist -> "${playlist.id}_$idx" },
                contentType = { _, _ -> "playlist_row" }
            ) { _, playlist ->
                PlaylistRow(
                    title = playlist.title,
                    subtitle = "${playlist.tracks.size} songs" +
                        if (playlist.source.isNotBlank()) " \u2022 ${playlist.source}" else "",
                    onClick = { onOpenPlaylist(playlist) },
                    onLongClick = { pendingDelete = playlist },
                    cover = {
                        ArtworkImage(
                            url = playlist.thumbnailUrl,
                            contentDescription = playlist.title,
                            modifier = Modifier.fillMaxSize(),
                            shape = RoundedCornerShape(0.dp),
                            decodeSizePx = 200
                        )
                    }
                )
            }
            if (playlists.isEmpty()) {
                item(key = "playlists_hint") {
                    Text(
                        text = "Import a Spotify or YouTube Music playlist and it will show up here. Long-press a playlist to remove it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

/** Compact playlist row for the list layout: 60 dp cover, title and subtitle, long-press to remove. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    cover: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    androidx.compose.foundation.layout.Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            // liquid-glass card per playlist; the clip lives in glassCard, so the ripple-free tap stays inside it
            .glassCard(RoundedCornerShape(22.dp), GlassWeight.Thin)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(MxShape.cover)
                .background(Mx.slabHigh)
        ) { cover() }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Apple-Music style tile: a big square cover (rounded, or a circle for artists) with the title and subtitle
 * underneath, no card chrome. The currently playing item gets a dimmed cover with an equalizer glyph.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CoverTile(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isCircle: Boolean = false,
    highlight: Boolean = false,
    isExplicit: Boolean = false,
    cover: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val coverShape = if (isCircle) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = if (isCircle) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(coverShape)
                .background(Mx.slabHigh)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), coverShape)
        ) {
            cover()
            if (highlight) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.40f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        com.example.ui.components.SongTitleWithExplicit(
            title = title,
            isExplicit = isExplicit,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = if (highlight) Mx.accentText else Mx.ink,
            badgeSize = 13.dp,
            badgeFontSize = 8.5.sp,
            textAlign = if (isCircle) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = Mx.mist,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (isCircle) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

private data class LibraryTile(val name: String, val description: String, val thumbnailUrl: String)

/** Grid of covers (square) or avatars (circle) built from the user's own songs. */
@Composable
private fun CatalogGridSection(
    items: List<LibraryTile>,
    isCircle: Boolean = false,
    bottomPadding: Dp,
    header: @Composable () -> Unit,
    onTileClick: (LibraryTile) -> Unit = {}
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = Modifier.fillMaxSize().rubberBand(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 0.dp, bottom = bottomPadding + 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "lib_header", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "lib_header") {
            Box(Modifier.fillMaxWidth().bleedHorizontally(20.dp)) { header() }
        }
        items(
            items = items,
            key = { "tile_${it.name}" },
            contentType = { "catalog_tile" }
        ) { tile ->
            CoverTile(
                title = tile.name,
                subtitle = tile.description,
                isCircle = isCircle,
                onClick = { onTileClick(tile) },
                cover = {
                    ArtworkImage(
                        url = tile.thumbnailUrl,
                        contentDescription = tile.name,
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(0.dp),
                        decodeSizePx = 300
                    )
                }
            )
        }
    }
}

private fun albumTiles(tracks: List<TrackItem>): List<LibraryTile> =
    tracks.filter { it.album.isNotBlank() }
        .groupBy { it.album }
        .map { (album, list) ->
            LibraryTile(album, list.first().artist.substringBefore(',').trim(), list.first().thumbnailUrl)
        }

private fun artistTiles(tracks: List<TrackItem>): List<LibraryTile> =
    tracks.filter { it.artist.isNotBlank() }
        .groupBy { it.artist.substringBefore(',').substringBefore('&').trim() }
        .map { (artist, list) ->
            LibraryTile(artist, if (list.size == 1) "1 song" else "${list.size} songs", list.first().thumbnailUrl)
        }
        .sortedByDescending { it.description.substringBefore(' ').toIntOrNull() ?: 0 }

@Composable
private fun LibraryEmptyState(
    title: String,
    subtitle: String
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MxEmptyState(
            icon = Icons.Filled.Album,
            title = title,
            body = subtitle
        )
    }
}
