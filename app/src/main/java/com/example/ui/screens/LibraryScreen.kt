package com.example.ui.screens

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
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
import com.example.ui.theme.MxType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.example.ui.components.GlassWeight
import com.example.ui.components.HeaderIconButton
import com.example.ui.components.glassCard
import com.example.ui.components.LargeScreenHeader
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CachedTrackEntity
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.toTrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.ArtworkImage
import com.example.ui.components.TrackRowItem

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    openLikedCategory: Boolean = false,
    onConsumedOpenLiked: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    artistPhoto: suspend (String) -> String? = { null },
    onNewPlaylist: () -> Unit = {},
    smartPlaylists: List<SavedPlaylist> = emptyList(),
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
    androidx.compose.runtime.LaunchedEffect(openLikedCategory) {
        if (openLikedCategory) {
            selectedCategory = 1
            onConsumedOpenLiked()
        }
    }
    var showImportDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var importInputUrl by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var selectedAlbumName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var albumSheetTrack by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<TrackItem?>(null) }
    // Sort / filter / layout choices. They are per visit to a collection: changing collection starts from the defaults.
    var sortKey by rememberSaveable { mutableIntStateOf(LibraryOrdering.DEFAULT) }
    var downloadedOnly by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var gridView by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(selectedCategory) {
        sortKey = LibraryOrdering.DEFAULT
        downloadedOnly = false
    }
    val downloadedIds = remember(downloadedTracks) { downloadedTracks.map { it.videoId }.toSet() }

    val recentTracks = remember(recentlyPlayed) { recentlyPlayed.map { it.toTrackItem() } }
    val allTracks = remember(likedTracks, recentlyPlayed) {
        (likedTracks + recentlyPlayed.map { it.toTrackItem() }).distinctBy { it.videoId }
    }
    val albums = remember(allTracks) { albumTiles(allTracks) }
    val artists = remember(allTracks) { artistTiles(allTracks) }

    // Tracks shown by a category. Taking the category as a parameter (not reading `selectedCategory`) lets the outgoing
    // page of the swipe transition keep showing ITS OWN songs while it fades out.
    // Sorted and filtered once per change of the list or of the choice, not on every recomposition.
    val likedPrepared = remember(likedTracks, downloadedIds, downloadedOnly, sortKey) {
        LibraryOrdering.sortTracks(LibraryOrdering.downloadedOnly(likedTracks, downloadedIds, downloadedOnly), sortKey)
    }
    val recentPrepared = remember(recentTracks, downloadedIds, downloadedOnly, sortKey) {
        LibraryOrdering.sortTracks(LibraryOrdering.downloadedOnly(recentTracks, downloadedIds, downloadedOnly), sortKey)
    }
    val downloadsPrepared = remember(downloadedTracks, sortKey) { LibraryOrdering.sortTracks(downloadedTracks, sortKey) }
    fun tracksFor(category: Int): List<TrackItem> = when (category) {
        1 -> likedPrepared
        2 -> recentPrepared
        5 -> downloadsPrepared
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
    // The title and the chips are drawn once, above the pages: switching collection must not look like a new screen.
    val topBar: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            LargeScreenHeader(
                title = "Library",
                subtitle = "${likedTracks.size} liked, ${savedPlaylists.size} playlists, ${downloadedTracks.size} offline",
                enableAuraGlow = false,
                glassPanel = false,
                leading = {
                    com.example.ui.components.UserInitialButton(
                        name = userName,
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("library_settings_button")
                    )
                },
                actions = {
                    if (onOpenStats != null) {
                        HeaderIconButton(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Listening stats",
                            onClick = onOpenStats
                        )
                    }
                    var addMenuOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    Box {
                        HeaderIconButton(
                            icon = Icons.Filled.Add,
                            contentDescription = "Add playlist",
                            onClick = { addMenuOpen = true }
                        )
                        androidx.compose.material3.DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("New playlist") },
                                onClick = { addMenuOpen = false; onNewPlaylist() }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Import playlist") },
                                onClick = { addMenuOpen = false; showImportDialog = true }
                            )
                        }
                    }
                }
            )

            if (isNetworkOffline && selectedCategory != 5) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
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

            // Segmented M3 pill chip row (icon, name, count).
            val chipBounds = remember { androidx.compose.runtime.mutableStateMapOf<Any, Pair<Float, Float>>() }
            val pill = chipBounds[selectedCategory]
            val pillX by androidx.compose.animation.core.animateFloatAsState(pill?.first ?: 0f, label = "pill_x")
            val pillW by androidx.compose.animation.core.animateFloatAsState(pill?.second ?: 0f, label = "pill_w")
            val pillColor = MaterialTheme.colorScheme.primaryContainer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 4.dp)
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(chipScroll)
                        .drawBehind {
                            val h = 36.dp.toPx()
                            drawRoundRect(pillColor, Offset(pillX, (size.height - h) / 2f), Size(pillW, h), CornerRadius(h / 2f))
                        },
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    collections.forEach { c ->
                        CollectionChip(
                            collection = c,
                            selected = c.id == selectedCategory,
                            onClick = { selectedCategory = c.id },
                            modifier = Modifier.onGloballyPositioned {
                                chipBounds[c.id] = it.positionInParent().x to it.size.width.toFloat()
                            }
                        )
                    }
                }
            }
        }
    }

    // Count, play buttons and sorting belong to one collection, so they move with its page.
    val header: @Composable (Int) -> Unit = { category ->
        val current = collections[category]
        val activeTracks = tracksFor(category)
        Column(modifier = Modifier.fillMaxWidth()) {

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

            // Sort, "downloaded only" and grid / list: the controls that decide what the list below shows.
            val sortOptions = LibraryOrdering.optionsFor(category)
            var sortMenuOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // The same compact dropdown as Settings, opening right under the chip
                com.example.ui.settings.PremiumDropdown(
                    expanded = sortMenuOpen,
                    onDismissRequest = { sortMenuOpen = false },
                    options = sortOptions.map { it.first },
                    selected = sortKey,
                    optionLabel = { LibraryOrdering.label(category, it) },
                    onSelect = { sortKey = it },
                    alignEnd = false
                ) {
                    androidx.compose.material3.AssistChip(
                        onClick = { if (!sortMenuOpen) sortMenuOpen = true },
                        label = { Text(LibraryOrdering.label(category, sortKey)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort", modifier = Modifier.size(18.dp)) }
                    )
                }
                if (category == 1 || category == 2) {
                    androidx.compose.material3.FilterChip(
                        selected = downloadedOnly,
                        onClick = { downloadedOnly = !downloadedOnly },
                        label = { Text("Downloaded only") }
                    )
                }
                Spacer(Modifier.weight(1f))
                if (category == 1 || category == 2 || category == 5) {
                    IconButton(onClick = { gridView = !gridView }) {
                        Icon(
                            imageVector = if (gridView) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                            contentDescription = if (gridView) "List view" else "Grid view"
                        )
                    }
                }
            }
        }
    }

    val latestCategory by androidx.compose.runtime.rememberUpdatedState(selectedCategory)
    val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }

    // AMOLED: pure black in the dark themes, with no wash of the playing song's colour (light theme keeps its own background)
    val themeBackground = MaterialTheme.colorScheme.background
    val libraryBackground = if ((themeBackground.red + themeBackground.green + themeBackground.blue) / 3f < 0.5f) Color.Black else themeBackground
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(libraryBackground)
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
        Column(Modifier.fillMaxSize()) {
        topBar()
        AnimatedContent(
            targetState = selectedCategory,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // a plain cross-fade in place
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "library_category"
        ) { category ->
        val pageTracks = tracksFor(category)
        val pageHeader: @Composable () -> Unit = { header(category) }
        when (category) {
            0 -> PlaylistsSection(
                likedCount = likedTracks.size,
                onOpenLiked = { selectedCategory = 1 },
                playlists = LibraryOrdering.sortPlaylists(savedPlaylists, sortKey, { it.title }, { it.createdAt }, { it.tracks.size }),
                onOpenPlaylist = onOpenPlaylist,
                onDeletePlaylist = onDeletePlaylist,
                smartPlaylists = smartPlaylists,
                bottomPadding = bottomContentPadding,
                header = pageHeader
            )
            1, 2 -> if (pageTracks.isEmpty() && downloadedOnly && (if (category == 1) likedTracks else recentTracks).isNotEmpty()) {
                EmptyWithHeader(pageHeader, "No downloaded songs here", "None of these songs is downloaded yet. Turn off \u201cDownloaded only\u201d to see them all.")
            } else if (gridView && pageTracks.isNotEmpty()) {
                CatalogGridSection(
                    items = remember(pageTracks) { pageTracks.map { LibraryTile(it.title, it.artist, it.thumbnailUrl, it.videoId) } },
                    bottomPadding = bottomContentPadding,
                    header = pageHeader,
                    onTileClick = { tile ->
                        val idx = pageTracks.indexOfFirst { it.videoId == tile.id }
                        if (idx >= 0) onPlayQueue(pageTracks, idx, false)
                    }
                )
            } else SongsSection(
                songsSubTab = if (category == 2) 1 else 0,
                likedTracks = if (category == 1) pageTracks else likedTracks,
                recentlyPlayed = if (category == 2) {
                    val byId = recentlyPlayed.associateBy { it.videoId }
                    pageTracks.mapNotNull { byId[it.videoId] }
                } else recentlyPlayed,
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
                    items = remember(albums, sortKey) { if (sortKey == LibraryOrdering.TITLE) albums.sortedBy { it.name.lowercase() } else albums },
                    bottomPadding = bottomContentPadding,
                    header = pageHeader,
                    onTileClick = { tile -> selectedAlbumName = tile.name }
                )
            }
            4 -> if (artists.isEmpty()) {
                EmptyWithHeader(pageHeader, "No artists yet", "Artists from songs you like or play will show up here.")
            } else {
                CatalogGridSection(
                    items = remember(artists, sortKey) { if (sortKey == LibraryOrdering.TITLE) artists.sortedBy { it.name.lowercase() } else artists },
                    isCircle = true,
                    artistPhoto = artistPhoto,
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
                } else if (gridView) {
                    CatalogGridSection(
                        items = remember(pageTracks) { pageTracks.map { LibraryTile(it.title, it.artist, it.thumbnailUrl, it.videoId) } },
                        bottomPadding = bottomContentPadding,
                        header = pageHeader,
                        onTileClick = { tile ->
                            val idx = pageTracks.indexOfFirst { it.videoId == tile.id }
                            if (idx >= 0) onPlayQueue(pageTracks, idx, false)
                        }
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
                            items = pageTracks,
                            key = { idx, t -> "dl_${t.videoId}_$idx" },
                            contentType = { _, _ -> "track_row" }
                        ) { idx, track ->
                            com.example.ui.components.FlatSongRow(
                                track = track,
                                isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                                isPlaying = playbackState.isPlaying,
                                onClick = { onPlayQueue(pageTracks, idx, false) },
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
    }

    if (showImportDialog) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { com.example.ui.theme.MxSheetHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Import playlist",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Spotify or YouTube Music links",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Supported source badges
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF1DB954).copy(alpha = 0.16f)
                    ) {
                        Text(
                            "Spotify",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF1DB954),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                    androidx.compose.material3.Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFFF0033).copy(alpha = 0.16f)
                    ) {
                        Text(
                            "YouTube Music",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFFF4D6D),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                androidx.compose.material3.OutlinedTextField(
                    value = importInputUrl,
                    onValueChange = { importInputUrl = it },
                    placeholder = {
                        Text(
                            "Paste playlist URL...",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )

                val spotifyContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val mine by androidx.compose.runtime.produceState<List<Pair<String, String>>?>(null) {
                    value = com.example.canvas.CanvasServices.spotifyPlaylists(spotifyContext)
                }

                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            if (mine == null) "Sign in to Spotify in Settings → Connections to sync your playlists."
                            else "Your Spotify library",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (mine != null) {
                            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                                androidx.compose.material3.TextButton(onClick = {
                                    onImportPlaylist?.invoke("https://open.spotify.com/collection/tracks")
                                    selectedCategory = 0
                                    showImportDialog = false
                                }) { Text("Sync Liked Songs (Spotify)", fontWeight = FontWeight.SemiBold) }
                                if (mine!!.isNotEmpty()) {
                                    androidx.compose.material3.TextButton(onClick = {
                                        mine?.forEach { (_, id) ->
                                            onImportPlaylist?.invoke("https://open.spotify.com/playlist/$id")
                                        }
                                        selectedCategory = 0
                                        showImportDialog = false
                                    }) { Text("Sync all Spotify playlists (${mine!!.size})", fontWeight = FontWeight.SemiBold) }
                                }
                                mine?.forEach { (name, id) ->
                                    androidx.compose.material3.TextButton(onClick = {
                                        onImportPlaylist?.invoke("https://open.spotify.com/playlist/$id")
                                        selectedCategory = 0
                                        showImportDialog = false
                                    }) { Text(name) }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { showImportDialog = false },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) { Text("Cancel") }
                    Button(
                        onClick = {
                            if (importInputUrl.isNotBlank()) {
                                onImportPlaylist?.invoke(importInputUrl.trim())
                                selectedCategory = 0
                                showImportDialog = false
                                importInputUrl = ""
                            }
                        },
                        enabled = importInputUrl.isNotBlank(),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) { Text("Import", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    selectedAlbumName?.let { albumName ->
        val albumTracks = remember(allTracks, albumName) {
            allTracks.filter { it.album.equals(albumName, ignoreCase = true) }
        }
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { selectedAlbumName = null },
            // one stop only: no half-open position to drag through on the way up
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = com.example.ui.theme.Mx.slab,
            contentColor = com.example.ui.theme.Mx.ink,
            shape = com.example.ui.theme.MxShape.sheet,
            dragHandle = { com.example.ui.theme.MxSheetHandle() }
        ) {
            androidx.compose.runtime.CompositionLocalProvider(com.example.ui.theme.LocalMaterial3Ui provides true) {
            // lazy: only the rows on screen are built while the sheet slides
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
            ) {
                item {
                Text(
                    text = albumName,
                    style = MaterialTheme.typography.titleLarge,
                    color = Mx.ink,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
                Spacer(Modifier.height(10.dp))
                }
                items(albumTracks.size) { idx ->
                    val track = albumTracks[idx]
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
private fun CollectionChip(collection: LibraryCollection, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = com.example.ui.components.MxMotion.press(),
        label = "collection_scale"
    )
    // One accent-free rule: the active filter is a solid light pill, the others are plain text on the canvas.
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = Color.Transparent,
        animationSpec = com.example.ui.components.MxMotion.small(),
        label = "collection_bg"
    )
    val fg by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = com.example.ui.components.MxMotion.small(),
        label = "collection_fg"
    )
    val requester = remember { BringIntoViewRequester() }
    // Selecting a chip (also by swiping the page) scrolls it into view.
    androidx.compose.runtime.LaunchedEffect(selected) {
        if (selected) requester.bringIntoView()
    }
    // 48 dp touch target around a 36 dp pill
    Box(
        modifier = modifier
            .bringIntoViewRequester(requester)
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Tab,
                onClick = onClick
            )
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .height(36.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(MxShape.pill)
                .background(bg)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = collection.label,
                style = MxType.secondary.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = fg,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (collection.count > 0) {
                Text(
                    text = "${collection.count}",
                    style = MxType.meta,
                    color = fg.copy(alpha = 0.65f),
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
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
    smartPlaylists: List<SavedPlaylist>,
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
                    cover = { PlaylistCover(playlist) }
                )
            }
            if (smartPlaylists.isNotEmpty()) {
                item(key = "smart_title") {
                    Text(
                        "Smart playlists",
                        style = MaterialTheme.typography.titleMedium,
                        color = Mx.ink,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp)
                    )
                }
                items(smartPlaylists.size, key = { smartPlaylists[it].id }) { i ->
                    val smart = smartPlaylists[i]
                    PlaylistRow(
                        title = smart.title,
                        subtitle = "${smart.tracks.size} songs \u2022 ${smart.description}",
                        onClick = { onOpenPlaylist(smart) },
                        cover = { PlaylistCover(smart) }
                    )
                }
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

/** A 2 x 2 mosaic of the playlist's own covers when it has four different ones, otherwise its single cover. */
@Composable
private fun PlaylistCover(playlist: SavedPlaylist) {
    val covers = remember(playlist.id, playlist.tracks.size, playlist.thumbnailUrl) {
        LibraryOrdering.mosaicCovers(playlist.thumbnailUrl, playlist.tracks.map { it.thumbnailUrl })
    }
    if (covers.size >= 4) {
        Column(Modifier.fillMaxSize()) {
            for (row in 0..1) {
                androidx.compose.foundation.layout.Row(Modifier.weight(1f).fillMaxWidth()) {
                    for (col in 0..1) {
                        ArtworkImage(
                            url = covers[row * 2 + col],
                            contentDescription = "",
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            shape = RoundedCornerShape(0.dp),
                            decodeSizePx = 120
                        )
                    }
                }
            }
        }
    } else {
        ArtworkImage(
            url = covers.firstOrNull().orEmpty(),
            contentDescription = playlist.title,
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(0.dp),
            decodeSizePx = 200
        )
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
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Mx.slabHigh)
        ) { cover() }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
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
    val coverShape = if (isCircle) CircleShape else MxShape.cover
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
            modifier = Modifier.fillMaxWidth().mxMarquee()
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

private data class LibraryTile(val name: String, val description: String, val thumbnailUrl: String, val id: String = "")

/** Grid of covers (square) or avatars (circle) built from the user's own songs. */
@Composable
private fun CatalogGridSection(
    items: List<LibraryTile>,
    isCircle: Boolean = false,
    artistPhoto: (suspend (String) -> String?)? = null,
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
        itemsIndexed(
            items = items,
            key = { idx, tile -> "tile_${idx}_${tile.id.ifBlank { tile.name }}" },
            contentType = { _, _ -> "catalog_tile" }
        ) { _, tile ->
            CoverTile(
                title = tile.name,
                subtitle = tile.description,
                isCircle = isCircle,
                onClick = { onTileClick(tile) },
                cover = {
                    val photo = if (artistPhoto == null) null else {
                        androidx.compose.runtime.produceState<String?>(null, tile.name) { value = artistPhoto(tile.name) }.value
                    }
                    if (artistPhoto != null && photo == null) {
                        // while loading, or when no photo exists: the initial, never a song cover
                        Box(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                tile.name.take(1).uppercase(),
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        ArtworkImage(
                            url = photo ?: tile.thumbnailUrl,
                            contentDescription = tile.name,
                            modifier = Modifier.fillMaxSize(),
                            shape = RoundedCornerShape(0.dp),
                            decodeSizePx = 300
                        )
                    }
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
        .groupBy { com.example.data.model.displayArtists(it.artist).substringBefore(" \u2022 ").trim() }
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
