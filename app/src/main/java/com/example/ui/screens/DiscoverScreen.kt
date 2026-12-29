package com.example.ui.screens

import kotlinx.coroutines.launch
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Sensors
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import com.example.ui.components.screenHeaderPanel
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.CachedTrackEntity
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import com.example.data.model.MoodFilter
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.data.model.toTrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.ArtworkImage
import com.example.ui.components.BrowseShelfCard
import com.example.ui.components.RubberEdges
import com.example.ui.components.glassControl
import com.example.ui.components.rememberRubberBand
import com.example.ui.components.rubberBandNestedScroll
import com.example.ui.components.rubberBandOffset
import com.example.ui.components.scrollParallaxHeader
import com.example.ui.components.scrollReveal
import com.example.ui.components.MxPillButton
import com.example.ui.components.ShimmerLoadingShelf
import com.example.ui.components.SongTitleWithExplicit
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.lightPressScale
import com.example.ui.components.pressScale
import com.example.ui.components.rememberCanonicalArtUrl
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.LocalTactileHaptics
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import com.example.ui.theme.MxSpace
import com.example.ui.theme.MxType
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import java.util.Calendar

private val ShelfGap = 8.dp
/** Home stays short: at most this many extra shelves under Quick picks / Daily mixes. */
private const val MAX_HOME_SHELVES = 3

/** Shelves matching these (in this order) win the few slots: the personal, useful ones first. */
private val UsefulShelfKeywords = listOf("top pick", "for you", "mixed", "listen again", "forgotten", "favorite", "new release", "trending")

/**
 * Editorial, low-clutter Home discovery screen:
 *  - Clean greeting header with minimal radio & settings actions
 *  - Single-row mood filter rail
 *  - Prominent Featured / Continue Listening card with 1:1 artwork and single primary action
 *  - Quick Access: Recently Played strip & swipeable Quick Picks
 *  - Discovery: Daily Mixes, Vibe tuner, and personalised / category shelves
 *
 * Colour transitions are isolated to `drawBehind` via [LocalAlbumColorState] so scrolling and
 * track changes never trigger full-screen recompositions.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DiscoverScreen(
    homeState: UiState<List<HomeShelf>>,
    moodFilters: List<MoodFilter>,
    selectedMood: MoodFilter,
    moodTracksState: UiState<List<TrackItem>>?,
    recentlyPlayed: List<CachedTrackEntity>,
    playbackState: PlaybackState,
    likedIds: Set<String>,
    /** Liked songs (newest first): with the play history they feed the Daily Mixes row. */
    likedTracks: List<TrackItem> = emptyList(),
    userName: String = "",
    motionArtwork: Boolean = false,
    onSelectMood: (MoodFilter) -> Unit,
    onRefresh: () -> Unit,
    onPullRefresh: ((onDone: () -> Unit) -> Unit) = { it() },
    onShuffleAll: () -> Unit,
    onStartTopGenreRadio: () -> Unit = onShuffleAll,
    onOpenSettings: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onOpenCollection: (BrowseCard) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    bottomContentPadding: Dp,
    onDontRecommend: ((TrackItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onPlayNext: (TrackItem) -> Unit = {},
    onStartRadio: (TrackItem) -> Unit = {},
    onArtistRadio: (TrackItem) -> Unit = {},
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onAddToPlaylist: ((String, TrackItem) -> Unit)? = null,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)? = null,
    sleepTimerMinutes: Int = 0,
    onSetSleepTimer: ((Int) -> Unit)? = null,
    selectedVibe: String = "Balanced",
    vibeOptions: List<String> = listOf("Balanced", "High Energy", "Late Night", "Acoustic", "Deep Focus"),
    onSelectVibe: (String) -> Unit = {},
    isNetworkOffline: Boolean = false,
    onOpenOfflineLibrary: () -> Unit = {},
    savedResumePositionMs: (String) -> Long = { 0L },
    onContinueListening: (TrackItem, List<TrackItem>) -> Unit = onPlayTrack,
    /** Opens an artist's page from just a name (artists taken from the listening history have no browse id). */
    onOpenArtistByName: (String) -> Unit = {},
    onOpenLiked: () -> Unit = {}
) {
    var sheetTrack by remember { mutableStateOf<TrackItem?>(null) }
    val appContextForHome = androidx.compose.ui.platform.LocalContext.current.applicationContext
    // Daily Mix opened like a playlist (tap a mix card)
    var openMixTitle by remember { mutableStateOf<String?>(null) }
    val currentId = playbackState.currentTrack?.videoId
    val hasActive = playbackState.currentTrack != null

    val recents = remember(recentlyPlayed) {
        recentlyPlayed.filter { it.lastPlayedAt > 0L }.take(8).map { it.toTrackItem() }
    }

    // Built on a background thread: sorting / grouping the play history used to run inside composition, on the UI
    // thread, every time the liked songs or the history changed (a dropped frame right when Home appears or updates).
    val dailyMixes by androidx.compose.runtime.produceState(
        initialValue = emptyList<com.example.data.recommend.DailyMix>(),
        likedTracks,
        recentlyPlayed
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.example.data.recommend.buildDailyMixes(
                liked = likedTracks,
                recent = recentlyPlayed.filter { it.lastPlayedAt > 0L }.map { it.toTrackItem() },
                dayKey = System.currentTimeMillis() / 86_400_000L
            )
        }
    }

    // "Because you played X": for each of the last two artists played, the songs YouTube Music's radio and this
    // listener's own taste rank closest to that song (the same engine autoplay uses). Fetched off the main thread;
    // a row appears only when it has enough songs to be worth showing.
    val becauseSeeds = remember(recents) {
        recents.distinctBy { it.artist.substringBefore(',').trim().lowercase() }.take(2)
    }
    val becauseRows by androidx.compose.runtime.produceState(
        initialValue = emptyList<Pair<TrackItem, HomeShelf>>(),
        becauseSeeds.map { it.videoId }
    ) {
        val app = appContextForHome as? android.app.Application
        if (app == null || becauseSeeds.isEmpty()) {
            value = emptyList()
        } else {
            val repository = com.example.player.PulseServices.repository(app)
            val seen = recents.map { it.videoId }.toSet()
            value = becauseSeeds.mapNotNull { seed ->
                val songs = runCatching {
                    repository.fetchSimilarTracks(seed, limit = 14, exclude = seen)
                }.getOrDefault(emptyList()).filter { it.videoId != seed.videoId }
                if (songs.size < 4) null else seed to HomeShelf(
                    title = "Because you played",
                    subtitle = seed.title,
                    items = songs.map {
                        BrowseCard(
                            id = it.videoId, title = it.title, subtitle = it.artist, thumbnailUrl = it.thumbnailUrl,
                            type = BrowseItemType.SONG, durationSeconds = it.durationSeconds, isExplicit = it.isExplicit
                        )
                    }
                )
            }
        }
    }

    val feedShelves = (homeState as? UiState.Success)?.data
    val quickShelf = remember(feedShelves) {
        feedShelves?.firstOrNull { shelf -> shelf.items.count { it.type == BrowseItemType.SONG } >= 8 }
    }
    val quickSongs = remember(quickShelf) {
        quickShelf?.items?.filter { it.type == BrowseItemType.SONG }?.map { it.toTrackItem() }.orEmpty()
    }
    // The feed's "Trending" shelf is shown as big poster cards instead of a small cover row.
    val trendingShelf = remember(feedShelves, quickShelf) {
        feedShelves?.firstOrNull { it !== quickShelf && it.items.size >= 3 && it.title.contains("trending", ignoreCase = true) }
    }
    // "New releases" / "New albums & singles": shown as its own shelf in the editorial order
    val newReleasesShelf = remember(feedShelves, quickShelf, trendingShelf) {
        feedShelves?.firstOrNull { shelf ->
            shelf !== quickShelf && shelf !== trendingShelf && shelf.items.size >= 3 &&
                shelf.title.contains("new", ignoreCase = true) &&
                (shelf.title.contains("release", ignoreCase = true) || shelf.title.contains("album", ignoreCase = true))
        }
    }
    val homeArtists = remember(feedShelves, recentlyPlayed, likedTracks) {
        buildHomeArtists(feedShelves.orEmpty(), recentlyPlayed, likedTracks)
    }
    val otherShelves = remember(feedShelves, quickShelf, trendingShelf, newReleasesShelf) {
        feedShelves?.filter { it !== quickShelf && it !== trendingShelf && it !== newReleasesShelf && it.items.isNotEmpty() }?.distinctBy { it.title }
            ?.sortedBy { shelf ->
                UsefulShelfKeywords.indexOfFirst { shelf.title.contains(it, ignoreCase = true) }.takeIf { it >= 0 } ?: Int.MAX_VALUE
            }
            ?.take(MAX_HOME_SHELVES).orEmpty()
    }

    val discoverListState = rememberLazyListState()
    var renderStage by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        renderStage = 1
    }

    // Consume the single centralized album colour state inside drawBehind (zero recomposition on animation frames).
    val albumColors = LocalAlbumColorState.current
    val fallbackPrimary = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.background

    var isPullRefreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()
    val pullHaptics = LocalHapticFeedback.current
    val chipTactile = LocalTactileHaptics.current
    // Rubber band at BOTH edges. Pulling down from the top stretches the page like iOS; letting go past the
    // threshold refreshes (the rubber band takes over the pull gesture that pull-to-refresh used to own).
    val rubber = rememberRubberBand(RubberEdges.Both)
    val refreshPullPx = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    val currentOnPullRefresh by androidx.compose.runtime.rememberUpdatedState(onPullRefresh)
    androidx.compose.runtime.SideEffect {
        rubber.onRelease = { pulled ->
            if (pulled > refreshPullPx && !isPullRefreshing) {
                isPullRefreshing = true
                pullHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                currentOnPullRefresh { isPullRefreshing = false }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    PullToRefreshBox(
        isRefreshing = isPullRefreshing,
        onRefresh = {
            isPullRefreshing = true
            pullHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onPullRefresh { isPullRefreshing = false }
        },
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullState,
                isRefreshing = isPullRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp)
            )
        }
    ) {
        LazyColumn(
            state = discoverListState,
            modifier = Modifier
                .fillMaxSize()
                .rubberBandNestedScroll(rubber)
                .rubberBandOffset(rubber)
                .background(bgColor)
                .testTag("discover_screen"),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp)
        ) {
            item(key = "header", contentType = "header") {
                FeedHeader(
                    userName = userName,
                    onStartRadio = onStartTopGenreRadio,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.scrollParallaxHeader(discoverListState)
                )
            }

            item(key = "chips", contentType = "chips") {
                // computed once per list, not on every recomposition of the chip row
                val chipFilters = moodFilters
                MoodChips(
                    filters = chipFilters,
                    selected = selectedMood,
                    onSelect = { filter ->
                        if (chipTactile) pullHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectMood(if (filter.label == selectedMood.label) moodFilters.first() else filter)
                    }
                )
            }

            if (isNetworkOffline) {
                item(key = "ready_offline", contentType = "ready_offline") {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val ready by androidx.compose.runtime.produceState(emptyList<TrackItem>(), recents) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            recents.filter { t ->
                                com.example.download.TrackDownloads.fileFor(t.videoId) != null ||
                                    com.example.player.AudioCache.getPersistedStream(context, t.videoId)?.let {
                                        com.example.player.AudioCache.isFullyCached(context, it.cacheKey, it.contentLengthBytes)
                                    } == true
                            }
                        }
                    }
                    if (ready.isNotEmpty()) {
                        Column {
                            DiscoverSectionHeader(title = "Ready offline")
                            RecentStrip(ready, currentId, { onPlayTrack(it, ready) }, { sheetTrack = it })
                            Spacer(Modifier.height(ShelfGap))
                        }
                    }
                }
            }
            if (isNetworkOffline) {
                item(key = "offline_auto_banner", contentType = "banner") {
                    Surface(
                        color = Mx.slabHigh,
                        shape = MxShape.control,
                        onClick = onOpenOfflineLibrary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MxSpace.gutter, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = Mx.accentText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Offline mode · View playable downloads",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = Mx.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (moodTracksState != null) {
                moodSection(
                    state = moodTracksState,
                    mood = selectedMood,
                    currentId = currentId,
                    isPlaying = playbackState.isPlaying,
                    onRetry = { onSelectMood(selectedMood) },
                    onShuffle = onShuffleAll,
                    onPlayTrack = onPlayTrack,
                    onAddToQueue = { track -> sheetTrack = track }
                )
                return@LazyColumn
            }

            when (homeState) {
                is UiState.Loading -> items(3, key = { "shimmer_$it" }, contentType = { "shimmer" }) {
                    Spacer(Modifier.height(14.dp))
                    ShimmerLoadingShelf()
                    Spacer(Modifier.height(14.dp))
                }

                is UiState.Error -> item(key = "home_error", contentType = "error") {
                    FeedErrorCard(message = homeState.message, onRetry = onRefresh)
                }

                is UiState.Success -> {
                    // Featured Listening Card (Continue Listening)
                    val heroTrack = playbackState.currentTrack ?: recents.firstOrNull()
                    if (heroTrack != null) {
                        val heroQueue = if (playbackState.currentTrack?.videoId == heroTrack.videoId && playbackState.queue.isNotEmpty()) {
                            playbackState.queue
                        } else {
                            recents
                        }
                        val heroSavedPos = if (heroTrack.videoId == currentId) {
                            playbackState.positionMs
                        } else {
                            savedResumePositionMs(heroTrack.videoId)
                        }
                        item(key = "continue_hero", contentType = "featured_hero") {
                            Column(Modifier.scrollReveal(discoverListState, "continue_hero", enter = false)) {
                                Spacer(Modifier.height(10.dp))
                                FeaturedContinueCard(
                                    track = heroTrack,
                                    isCurrent = heroTrack.videoId == currentId,
                                    isPlaying = playbackState.isPlaying,
                                    isResumable = (heroTrack.videoId == currentId) || heroSavedPos > 0L,
                                    onPlay = { onContinueListening(heroTrack, heroQueue) },
                                    recents = recents.drop(1),
                                    currentId = currentId,
                                    onPlayRecent = { onPlayTrack(it, recents) },
                                    onLongPressRecent = { sheetTrack = it },
                                    onOpenLiked = onOpenLiked,
                                    onDiscover = onStartTopGenreRadio,
                                    onDailyMix = {
                                        // mixes need some history; until then this shuffles the Home picks
                                        dailyMixes.firstOrNull()?.let { openMixTitle = it.title } ?: onShuffleAll()
                                    }
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    // Discovery: Daily Mixes (attached on frame 2+ so above-the-fold renders cleanly in frame 1)
                    if (renderStage >= 1 && dailyMixes.isNotEmpty()) {
                        item(key = "daily_mixes", contentType = "daily_mixes") {
                          Column(Modifier.scrollReveal(discoverListState, "daily_mixes").homePanel()) {
                            DiscoverSectionHeader(
                                title = "Made for you",
                                subtitle = "Mixes built from what you play and like"
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = MxSpace.gutter),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(dailyMixes, key = { idx, mix -> "${mix.title}_$idx" }, contentType = { _, _ -> "daily_mix_card" }) { _, mix ->
                                    DailyMixCard(
                                        mix = mix,
                                        onPlay = { openMixTitle = mix.title }
                                    )
                                }
                            }
                            Spacer(Modifier.height(ShelfGap))
                          }
                        }
                    }

                    // Because you played X: personal rows built from the last songs played
                    if (renderStage >= 1) {
                        becauseRows.forEachIndexed { index, (seed, shelf) ->
                            item(key = "because_${index}_${seed.videoId}", contentType = "shelf") {
                                Column(Modifier.scrollReveal(discoverListState, "because_$index").homePanel()) {
                                    DiscoverSectionHeader(title = shelf.title, subtitle = shelf.subtitle)
                                    CoverShelf(
                                        shelf = shelf,
                                        currentId = currentId,
                                        isPlaying = playbackState.isPlaying,
                                        onCardClick = { card ->
                                            val queue = shelf.items.map { it.toTrackItem() }
                                            onPlayTrack(card.toTrackItem(), queue)
                                        },
                                        onSongLongPress = { card -> sheetTrack = card.toTrackItem() }
                                    )
                                    Spacer(Modifier.height(ShelfGap))
                                }
                            }
                        }
                    }

                    // New releases: album artwork is the whole point, so it is a plain cover shelf
                    if (renderStage >= 1 && newReleasesShelf != null) {
                        item(key = "new_releases", contentType = "shelf") {
                            Column(Modifier.scrollReveal(discoverListState, "new_releases").homePanel()) {
                                DiscoverSectionHeader(title = "New releases", subtitle = newReleasesShelf.subtitle)
                                CoverShelf(
                                    shelf = newReleasesShelf,
                                    currentId = currentId,
                                    isPlaying = playbackState.isPlaying,
                                    onCardClick = { card ->
                                        if (card.type == BrowseItemType.SONG) {
                                            val queue = newReleasesShelf.items.filter { it.type == BrowseItemType.SONG }.map { it.toTrackItem() }
                                            onPlayTrack(card.toTrackItem(), queue)
                                        } else {
                                            onOpenCollection(card)
                                        }
                                    },
                                    onSongLongPress = { card -> sheetTrack = card.toTrackItem() }
                                )
                                Spacer(Modifier.height(ShelfGap))
                            }
                        }
                    }

                    // Artists: round portraits of the artists you listen to, plus artists the feed suggests
                    if (renderStage >= 1 && homeArtists.size >= 3) {
                        item(key = "home_artists", contentType = "home_artists") {
                            Column(Modifier.scrollReveal(discoverListState, "home_artists").homePanel()) {
                                DiscoverSectionHeader(title = "Your favourite artists")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = MxSpace.gutter),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    itemsIndexed(
                                        homeArtists,
                                        key = { idx, a -> "artist_${a.name}_$idx" },
                                        contentType = { _, _ -> "home_artist" }
                                    ) { _, artist ->
                                        HomeArtistItem(
                                            artist = artist,
                                            onClick = {
                                                val card = artist.card
                                                if (card != null) onOpenCollection(card) else onOpenArtistByName(artist.name)
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(ShelfGap))
                            }
                        }
                    }

                    // Quick Access: Quick Picks
                    if (quickShelf != null && quickSongs.isNotEmpty()) {
                        val songs = quickSongs
                        item(key = "quick_picks", contentType = "quick_picks") {
                            Column(Modifier.scrollReveal(discoverListState, "quick_picks").homePanel()) {
                                DiscoverSectionHeader(
                                    title = "Recommended tracks",
                                    subtitle = "Picked from your listening",
                                    onPlayAll = { onPlayTrack(songs.first(), songs) }
                                )
                                QuickPicks(
                                    tracks = songs.take(20),
                                    currentId = currentId,
                                    isPlaying = playbackState.isPlaying,
                                    onPlay = { onPlayTrack(it, songs) },
                                    onAddToQueue = { track -> sheetTrack = track }
                                )
                                Spacer(Modifier.height(ShelfGap))
                            }
                        }
                    }

                    // Trending: big poster cards with the artwork filling the card
                    if (trendingShelf != null) {
                        item(key = "trending_posters", contentType = "trending_posters") {
                            Column(Modifier.scrollReveal(discoverListState, "trending_posters").homePanel()) {
                                DiscoverSectionHeader(title = trendingShelf.title.ifBlank { "Trending now" }, subtitle = trendingShelf.subtitle)
                                val posterQueue = remember(trendingShelf) {
                                    trendingShelf.items.filter { it.type == BrowseItemType.SONG }.map { it.toTrackItem() }
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = MxSpace.gutter),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        trendingShelf.items.take(12),
                                        key = { idx, card -> "trend_${card.id}_$idx" },
                                        contentType = { _, _ -> "trending_poster" }
                                    ) { idx, card ->
                                        TrendingPosterCard(
                                            card = card,
                                            rank = idx + 1,
                                            isPlayingThis = card.type == BrowseItemType.SONG && currentId == card.id && playbackState.isPlaying,
                                            onClick = {
                                                if (card.type == BrowseItemType.SONG) onPlayTrack(card.toTrackItem(), posterQueue)
                                                else onOpenCollection(card)
                                            },
                                            onLongClick = if (card.type == BrowseItemType.SONG) ({ sheetTrack = card.toTrackItem() }) else null
                                        )
                                    }
                                }
                                Spacer(Modifier.height(ShelfGap))
                            }
                        }
                    }

                    // Discovery: Vibe Tuner (organized below quick access so above-the-fold stays serene)
                    if (renderStage >= 1) {
                        item(key = "vibe_builder", contentType = "vibe_builder") {
                            VibeTunerRow(
                                vibeOptions = vibeOptions,
                                selectedVibe = selectedVibe,
                                onSelectVibe = onSelectVibe
                            )
                        }
                    }

                    // Discovery: a few personal shelves only (see MAX_HOME_SHELVES), no endless scroll
                    otherShelves.forEach { shelf ->
                        item(key = "shelf_${shelf.title}", contentType = "shelf") {
                          Column(Modifier.scrollReveal(discoverListState, "shelf_${shelf.title}").homePanel()) {
                            val songShelf = shelf.items.isNotEmpty() && shelf.items.all { it.type == BrowseItemType.SONG }
                            DiscoverSectionHeader(
                                title = shelf.title,
                                subtitle = shelf.subtitle,
                                onPlayAll = if (songShelf) {
                                    {
                                        val tracks = shelf.items.map { it.toTrackItem() }
                                        onPlayTrack(tracks.first(), tracks)
                                    }
                                } else null
                            )
                            CoverShelf(
                                shelf = shelf,
                                currentId = currentId,
                                isPlaying = playbackState.isPlaying,
                                onCardClick = { card ->
                                    if (card.type == BrowseItemType.SONG) {
                                        val queue = shelf.items.filter { it.type == BrowseItemType.SONG }.map { it.toTrackItem() }
                                        onPlayTrack(card.toTrackItem(), queue)
                                    } else {
                                        onOpenCollection(card)
                                    }
                                },
                                onSongLongPress = { card -> sheetTrack = card.toTrackItem() }
                            )
                            Spacer(Modifier.height(ShelfGap))
                          }
                        }
                    }
                }
            }
        }
    }

    // The opened Daily Mix: slides over Home like a playlist page
    val openMix = dailyMixes.firstOrNull { it.title == openMixTitle }
    val lastMix = remember { mutableStateOf<com.example.data.recommend.DailyMix?>(null) }
    if (openMix != null) lastMix.value = openMix
    androidx.compose.animation.AnimatedVisibility(
        visible = openMix != null,
        enter = androidx.compose.animation.slideInHorizontally(
            animationSpec = androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f))
        ) { it / 5 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)),
        exit = androidx.compose.animation.slideOutHorizontally(
            animationSpec = androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f))
        ) { it / 5 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))
    ) {
        // keep the last mix on screen while the exit animation runs
        val shown = lastMix.value
        if (shown != null) {
            DailyMixScreen(
                mix = shown,
                currentVideoId = currentId,
                isPlaying = playbackState.isPlaying,
                bottomContentPadding = bottomContentPadding,
                onBack = { openMixTitle = null },
                onPlay = onPlayTrack,
                onSongOptions = { sheetTrack = it },
                motionArtwork = motionArtwork
            )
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
            onDontRecommend = onDontRecommend?.let { f -> { f(t) } }
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Header + Mood & Vibe filters
// ---------------------------------------------------------------------------------------------

@Composable
private fun FeedHeader(
    userName: String = "",
    onStartRadio: () -> Unit = {},
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night"
        }
    }
    val trimmedName = userName.trim()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .screenHeaderPanel()
            .statusBarsPadding()
            .padding(start = MxSpace.gutter, end = MxSpace.md, top = MxSpace.md, bottom = MxSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // Starts at 28 sp and shrinks in 8 % steps (down to 20 sp) until it fits beside the two buttons, so it is never cut.
            var greetingSp by remember { mutableStateOf(30f) }
            Text(
                text = greeting,
                style = MxType.screenTitle.copy(
                    fontSize = greetingSp.sp,
                    lineHeight = (greetingSp * 1.2f).sp
                ),
                color = Mx.ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout ->
                    if (layout.hasVisualOverflow && greetingSp > 20f) greetingSp = (greetingSp * 0.92f).coerceAtLeast(20f)
                }
            )
            val sub = if (trimmedName.isNotEmpty()) trimmedName else "Discover music for your moment"
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.bodyMedium,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Surface(
                onClick = onStartRadio,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(46.dp).testTag("start_genre_radio")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Sensors, "Genre Radio", tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            com.example.ui.components.UserInitialButton(
                name = userName,
                onClick = onOpenSettings,
                modifier = Modifier.testTag("open_settings")
            )
        }
    }
}

/** Segmented mood bar: one pill slides between chips, stretching and squashing on the way. */
@Composable
private fun MoodChips(
    filters: List<MoodFilter>,
    selected: MoodFilter,
    onSelect: (MoodFilter) -> Unit
) {
    // chip label -> (left, right) inside the row, filled in at placement
    val bounds = remember { androidx.compose.runtime.mutableStateMapOf<String, Pair<Float, Float>>() }
    val left = remember { androidx.compose.animation.core.Animatable(0f) }
    val right = remember { androidx.compose.animation.core.Animatable(0f) }
    val target = bounds[selected.label]
    androidx.compose.runtime.LaunchedEffect(target) {
        val (l, r) = target ?: return@LaunchedEffect
        if (right.value == 0f) {
            left.snapTo(l)
            right.snapTo(r)
        } else {
            // the leading edge is stiffer than the trailing one, which gives the stretch
            val forward = l > left.value
            fun edge(leading: Boolean) = androidx.compose.animation.core.spring<Float>(
                dampingRatio = if (leading) 0.72f else 0.82f,
                stiffness = if (leading) 650f else 220f
            )
            kotlinx.coroutines.coroutineScope {
                launch { left.animateTo(l, edge(!forward)) }
                launch { right.animateTo(r, edge(forward)) }
            }
        }
    }
    val pill = MaterialTheme.colorScheme.primaryContainer
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp)
    ) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .drawBehind {
                    val width = right.value - left.value
                    val (l, r) = target ?: return@drawBehind
                    // wider than its chip = flatter (squash)
                    val stretch = (width / (r - l) - 1f).coerceIn(0f, 1f)
                    val height = size.height * (1f - 0.28f * stretch)
                    drawRoundRect(
                        color = pill,
                        topLeft = androidx.compose.ui.geometry.Offset(left.value, (size.height - height) / 2f),
                        size = androidx.compose.ui.geometry.Size(width, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(height / 2f)
                    )
                }
        ) {
            filters.forEach { filter ->
                val isSelected = filter.label == selected.label
                Box(
                    Modifier
                        .onPlaced { c ->
                            val x = c.positionInParent().x
                            bounds[filter.label] = x to x + c.size.width
                        }
                        .testTag("mood_chip_${filter.label.lowercase()}")
                        .height(34.dp)
                        .clip(RoundedCornerShape(50))
                        .semantics { this.selected = isSelected }
                        .clickable { onSelect(filter) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun VibeTunerRow(
    vibeOptions: List<String>,
    selectedVibe: String,
    onSelectVibe: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MxSpace.gutter, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = Mx.accentText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Tune your vibe",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Mx.mist
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = MxSpace.gutter, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(vibeOptions, key = { idx, vibe -> "vibe_${vibe}_$idx" }, contentType = { _, _ -> "DiscoverScreen_661" }) { _, vibe ->
                val active = vibe == selectedVibe
                Box(
                    modifier = Modifier
                        .clip(MxShape.pill)
                        .background(if (active) MaterialTheme.colorScheme.primary else Mx.slabHigh)
                        .clickable { onSelectVibe(vibe) }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = vibe,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) MaterialTheme.colorScheme.onPrimary else Mx.mist,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Mood song list (real search results)
// ---------------------------------------------------------------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.moodSection(
    state: UiState<List<TrackItem>>,
    mood: MoodFilter,
    currentId: String?,
    isPlaying: Boolean,
    onRetry: () -> Unit,
    onShuffle: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onAddToQueue: (TrackItem) -> Unit
) {
    when (state) {
        is UiState.Loading -> item(key = "mood_loading") { ShimmerLoadingShelf() }
        is UiState.Error -> item(key = "mood_error") { FeedErrorCard(message = state.message, onRetry = onRetry) }
        is UiState.Success -> {
            item(key = "mood_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MxSpace.gutter, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = mood.label,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Mx.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.data.isNotEmpty()) {
                        MxPillButton(
                            label = stringResource(R.string.action_play_all),
                            icon = Icons.Filled.PlayArrow,
                            height = 38.dp,
                            onClick = { onPlayTrack(state.data.first(), state.data) }
                        )
                        Surface(
                            onClick = onShuffle,
                            shape = CircleShape,
                            color = Mx.slabHigh,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Shuffle,
                                    contentDescription = stringResource(R.string.action_shuffle),
                                    tint = Mx.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
            itemsIndexed(state.data, key = { idx, track -> "mood_${track.videoId}_$idx" }, contentType = { _, _ -> "mood_song" }) { _, track ->
                SongRow(
                    track = track,
                    isCurrent = currentId == track.videoId,
                    isPlaying = isPlaying,
                    onPlay = { onPlayTrack(track, state.data) },
                    onMore = { onAddToQueue(track) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------------------------

/** Edge-to-edge panel behind one Home section. */
@Composable
// Home shelves sit directly on the active theme background (pure AMOLED black / Dark / Light) with no grey box.
private fun Modifier.homePanel(): Modifier = this
    .padding(vertical = 2.dp)

@Composable
private fun DiscoverSectionHeader(
    title: String,
    subtitle: String = "",
    onPlayAll: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = MxSpace.gutter, end = MxSpace.gutter, top = MxSpace.section, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MxType.section,
                color = Mx.ink,
                maxLines = 1,
                modifier = Modifier.mxMarquee()
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
            }
        }
        if (onPlayAll != null) {
            Spacer(Modifier.width(12.dp))
            GlassPlayAllPill(onClick = onPlayAll)
        }
    }
}

/** "Play All": solid Material 3 pill button. */
@Composable
private fun GlassPlayAllPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.action_play_all),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/** Rounded-square glass icon button (the Genre Radio button in the reference). */
@Composable
private fun GlassSquareButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(50.dp)
            .glassControl(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Mx.ink,
            modifier = Modifier.size(26.dp)
        )
    }
}

/** "Dilbar (From "Satyameva Jayate")" -> "Dilbar" + "From "Satyameva Jayate"" (the reference puts them on two lines). */
private fun splitParenthetical(title: String): Pair<String, String?> {
    val t = title.trim()
    val open = t.indexOf(" (")
    if (open > 0 && t.endsWith(")")) {
        val inner = t.substring(open + 2, t.length - 1).trim()
        if (inner.isNotEmpty()) return t.substring(0, open).trim() to inner
    }
    return t to null
}

/**
 * Featured Listening Card: clean 1:1 album artwork on the left, concise metadata in the center,
 * and one clear play/equalizer action on the right, over a restrained tonal wash.
 */
@Composable
private fun FeaturedContinueCard(
    track: TrackItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isResumable: Boolean = isCurrent,
    onPlay: () -> Unit,
    recents: List<TrackItem>,
    currentId: String?,
    onPlayRecent: (TrackItem) -> Unit,
    onLongPressRecent: (TrackItem) -> Unit,
    onOpenLiked: () -> Unit,
    onDiscover: () -> Unit,
    onDailyMix: () -> Unit
) {
    val (mainTitle, subTitle) = remember(track.title) { splitParenthetical(track.title) }
    val artUrl = rememberCanonicalArtUrl(track)
    val context = androidx.compose.ui.platform.LocalContext.current
    // Ask for the large cover; if the host does not have that size, fall back to the listed one.
    var heroUrl by remember(artUrl) { mutableStateOf(com.example.data.model.ArtworkRegistry.hdFromUrl(artUrl, 1200)) }
    // theme surface, not a fixed dark grey: the header below the art uses theme text, unreadable on dark in light mode
    val panel = Mx.slab
    val ink = MaterialTheme.colorScheme.onBackground
    val soft = ink.copy(alpha = 0.68f)

    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(panel)) {
    // The cover fills the whole box.
    coil.compose.AsyncImage(
        model = remember(heroUrl) {
            coil.request.ImageRequest.Builder(context).data(heroUrl).size(1200).allowHardware(false).build()
        },
        onError = { if (heroUrl != artUrl) heroUrl = artUrl },
        contentDescription = track.title,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        // lifted so the middle of the cover shows behind the title; the blurred layer below fills the gap at the bottom
        modifier = Modifier.matchParentSize().graphicsLayer { translationY = -size.width * 0.16f }
    )
    // Behind the lower half it turns soft (a tiny decode blurs on every Android version, plus a real blur on 12+) ...
    coil.compose.AsyncImage(
        model = remember(heroUrl) { coil.request.ImageRequest.Builder(context).data(heroUrl).size(48).build() },
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = Modifier.matchParentSize()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(0.22f to Color.Transparent, 0.42f to Color.Black),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                )
            }
            .blur(28.dp)
    )
    // ... smoothly melting all the way into the pure active background (AMOLED / Dark / Light) at the bottom.
    Box(
        Modifier.matchParentSize().background(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0.22f to Color.Transparent,
                0.44f to panel.copy(alpha = 0.56f),
                0.76f to bg.copy(alpha = 0.72f),
                0.92f to bg.copy(alpha = 0.96f),
                1f to bg
            )
        )
    )
    // The top edge melts into the page too, the same way the bottom does.
    Box(
        Modifier.matchParentSize().background(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to bg,
                0.08f to bg.copy(alpha = 0.72f),
                0.24f to Color.Transparent
            )
        )
    )
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(240.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.4f)).pressScale(pressedScale = 0.98f, onClick = onPlay)) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 14.dp, end = 92.dp)) {
                Text(
                    text = when {
                        isCurrent && isPlaying -> "NOW PLAYING"
                        isResumable -> "CONTINUE LISTENING"
                        else -> "LISTEN AGAIN"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, letterSpacing = 1.sp),
                    color = soft,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                listOfNotNull(mainTitle, subTitle).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp),
                        color = ink,
                        maxLines = 1,
                        modifier = Modifier.mxMarquee()
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (track.isExplicit) {
                        com.example.ui.components.ExplicitBadge(size = 16.dp, fontSize = 10.sp, contentColor = ink.copy(alpha = 0.7f))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(displayArtists(track.artist), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp), color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                }
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 18.dp, end = 14.dp)
                    .size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isCurrent && isPlaying) {
                        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            AnimatedEqualizerBars(isPlaying = true, barColor = MaterialTheme.colorScheme.onPrimary)
                        }
                    } else {
                        Icon(
                            Icons.Filled.PlayArrow,
                            "Play ${track.title}",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(28.dp).graphicsLayer { translationX = 1.5.dp.toPx() }
                        )
                    }
                }
            }
        }
        RecentQuickSwap(
            hasRecents = recents.isNotEmpty(),
            onOpenLiked = onOpenLiked,
            onDiscover = onDiscover,
            onDailyMix = onDailyMix,
            nowPlayingQuery = (recents + track).firstOrNull { it.videoId == currentId }?.let { "${it.artist} ${it.title}" }
        ) {
            RecentStrip(recents, currentId, onPlayRecent, onLongPressRecent)
        }
    }
    }
}

/** Compact horizontal strip of recently played tracks with consistent 1:1 covers. */
@Composable
private fun RecentStrip(
    tracks: List<TrackItem>,
    currentId: String?,
    onPlay: (TrackItem) -> Unit,
    onLongPress: (TrackItem) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = MxSpace.gutter),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(tracks, key = { idx, track -> "recent_${track.videoId}_$idx" }, contentType = { _, _ -> "recent" }) { _, track ->
            val isCurrent = track.videoId == currentId
            Column(
                modifier = Modifier
                    .width(110.dp)
                    .lightPressScale(onLongClick = { onLongPress(track) }, onClick = { onPlay(track) })
            ) {
                ArtworkImage(
                    url = rememberCanonicalArtUrl(track),
                    contentDescription = track.title,
                    modifier = Modifier.size(110.dp),
                    shape = RoundedCornerShape(3.dp),
                    decodeSizePx = 320
                )
                Spacer(Modifier.height(10.dp))
                SongTitleWithExplicit(
                    title = track.title,
                    isExplicit = track.isExplicit,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                    color = if (isCurrent) Mx.accentText else Mx.ink,
                    badgeSize = 13.dp,
                    badgeFontSize = 8.5.sp
                )
                Text(
                    text = displayArtists(track.artist),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
                Spacer(Modifier.height(3.dp))
            }
        }
    }
}

/** "Quick picks": swipeable 4-row pages with clean, balanced spacing. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickPicks(
    tracks: List<TrackItem>,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit
) {
    val pageWidth = (LocalConfiguration.current.screenWidthDp * 0.86f).dp
    val pages = remember(tracks) { tracks.chunked(4) }
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
        contentPadding = PaddingValues(horizontal = MxSpace.gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(pages.size, key = { "qp_$it" }, contentType = { "quick_pick_page" }) { page ->
            Column(
                modifier = Modifier
                    .width(pageWidth)
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                val rows = pages[page]
                rows.forEachIndexed { rowIndex, track ->
                    SongRow(
                        track = track,
                        isCurrent = currentId == track.videoId,
                        isPlaying = isPlaying,
                        onPlay = { onPlay(track) },
                        onMore = { onAddToQueue(track) }
                    )
                    if (rowIndex < rows.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 68.dp, end = 4.dp)
                                .height(1.dp)
                                .background(Mx.hairline)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SongRow(
    track: TrackItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MxShape.cover)
            .lightPressScale(pressedScale = 0.98f, onLongClick = onMore, onClick = onPlay)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(56.dp)) {
            ArtworkImage(
                url = rememberCanonicalArtUrl(track),
                contentDescription = track.title,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(3.dp),
                decodeSizePx = 220
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.Black.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedEqualizerBars(isPlaying = isPlaying, barColor = Color.White)
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            SongTitleWithExplicit(
                title = track.title,
                isExplicit = track.isExplicit,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp),
                color = if (isCurrent) Mx.accentText else Mx.ink
            )
            Text(
                text = displayArtists(track.artist),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
        IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.cd_add_to_queue),
                tint = Mx.mist,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CoverShelf(
    shelf: HomeShelf,
    currentId: String?,
    isPlaying: Boolean,
    onCardClick: (BrowseCard) -> Unit,
    onSongLongPress: (BrowseCard) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = MxSpace.gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(shelf.items, key = { idx, card -> "${shelf.title}_${card.id}_$idx" }, contentType = { _, _ -> "browse_card" }) { _, card ->
            BrowseShelfCard(
                card = card,
                isPlayingThis = card.type == BrowseItemType.SONG && currentId == card.id && isPlaying,
                cardWidth = 162.dp,
                onClick = { onCardClick(card) },
                onLongClick = if (card.type == BrowseItemType.SONG) ({ onSongLongPress(card) }) else null
            )
        }
    }
}

@Composable
fun FeedErrorCard(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(MxSpace.gutter)
            .clip(MxShape.slab)
            .background(Mx.slab)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.WifiOff,
            contentDescription = null,
            tint = Mx.mist,
            modifier = Modifier.size(36.dp)
        )
        Text(
            text = stringResource(R.string.error_network_title),
            style = MaterialTheme.typography.titleLarge,
            color = Mx.ink
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Mx.mist,
            textAlign = TextAlign.Center
        )
        MxPillButton(
            label = stringResource(R.string.action_retry),
            onClick = onRetry,
            modifier = Modifier.testTag("retry_feed_button")
        )
    }
}

/** Daily Mix tile: 1:1 cover with clean bottom scrim and restrained typography. */
@Composable
private fun DailyMixCard(mix: com.example.data.recommend.DailyMix, onPlay: () -> Unit) {
    Box(
        modifier = Modifier
            .size(152.dp)
            .clip(MxShape.coverLarge)
            .lightPressScale(pressedScale = 0.96f, onClick = onPlay)
    ) {
        ArtworkImage(
            url = rememberCanonicalArtUrl(mix.tracks.first()),
            contentDescription = mix.title,
            modifier = Modifier.fillMaxSize(),
            shape = MxShape.coverLarge,
            decodeSizePx = 384
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.80f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                text = mix.title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
            Text(
                text = mix.subtitle,
                color = Color.White.copy(alpha = 0.74f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
    }
}

/** One artist on Home: [card] is set for artists the feed gave us (opens by browse id), null for history-based ones. */
private class HomeArtist(val name: String, val imageUrl: String, val card: BrowseCard?)

/**
 * Artists for the Home row: the ones you play and like most first (their image is the cover of their most played
 * song, since the history stores no artist photo), then artists the feed suggests. At most 14, one per name.
 */
private fun buildHomeArtists(
    feed: List<HomeShelf>,
    history: List<CachedTrackEntity>,
    liked: List<TrackItem>
): List<HomeArtist> {
    class Acc(var weight: Int, var bestWeight: Int, var image: String, var name: String)
    val byName = LinkedHashMap<String, Acc>()
    fun add(artist: String, image: String, weight: Int) {
        val name = com.example.data.recommend.firstArtistOf(artist)
        if (name.isBlank()) return
        val acc = byName.getOrPut(name.lowercase()) { Acc(0, -1, "", name) }
        acc.weight += weight
        if (image.isNotBlank() && weight > acc.bestWeight) { acc.bestWeight = weight; acc.image = image }
    }
    history.forEach { if (it.lastPlayedAt > 0L || it.playCount > 0) add(it.artist, it.thumbnailUrl, it.playCount.coerceAtLeast(1)) }
    liked.forEach { add(it.artist, it.thumbnailUrl, 3) }
    val personal = byName.values.filter { it.image.isNotBlank() }.sortedByDescending { it.weight }
        .map { HomeArtist(it.name, it.image, null) }
    val suggested = feed.flatMap { it.items }.filter { it.type == BrowseItemType.ARTIST && it.thumbnailUrl.isNotBlank() }
        .map { HomeArtist(it.title, it.thumbnailUrl, it) }
    return (personal.take(10) + suggested).distinctBy { it.name.lowercase() }.take(14)
}

@Composable
private fun HomeArtistItem(artist: HomeArtist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(96.dp)
            .lightPressScale(pressedScale = 0.95f, onClick = onClick)
            .testTag("home_artist_${artist.name}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // History artists have no card, so their real picture is looked up; initials show until (or unless) it is found.
        val context = androidx.compose.ui.platform.LocalContext.current
        val photo by androidx.compose.runtime.produceState(artist.card?.let { artist.imageUrl }, artist.name, artist.card) {
            if (artist.card == null) value = com.example.data.music.ArtistImages.find(context, artist.name)
        }
        val picture = photo
        if (picture != null) {
            ArtworkImage(
                url = picture,
                contentDescription = artist.name,
                modifier = Modifier.size(96.dp),
                shape = CircleShape,
                decodeSizePx = 288
            )
        } else {
            // No artist photo found. A circular crop of an album
            // cover cuts its lettering ("JOHN FOGE..."). A centred initials badge in a per-artist colour reads cleanly.
            val initials = remember(artist.name) {
                artist.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
                    .joinToString("") { it.first().uppercaseChar().toString() }.ifEmpty { "?" }
            }
            val hue = remember(artist.name) { (artist.name.lowercase().hashCode().toLong().and(0xFFFF) % 360).toFloat() }
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                androidx.compose.ui.graphics.Color.hsv(hue, 0.45f, 0.55f),
                                androidx.compose.ui.graphics.Color.hsv((hue + 40f) % 360f, 0.55f, 0.32f)
                            )
                        )
                    )
                    .semantics { contentDescription = artist.name },
                contentAlignment = Alignment.Center
            ) {
                Text(text = initials, color = androidx.compose.ui.graphics.Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = artist.name,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = androidx.compose.ui.Modifier.mxMarquee()
        )
    }
}

/** Trending poster: tall card, artwork fills it, rank badge top-left, title and artist over a bottom scrim. */
@Composable
private fun TrendingPosterCard(
    card: BrowseCard,
    rank: Int,
    isPlayingThis: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val shape = RoundedCornerShape(3.dp)
    val art = remember(card.thumbnailUrl) {
        com.example.audio.TrackMetadataFormatter.upscaleArtworkUrl(card.thumbnailUrl, 720) ?: card.thumbnailUrl
    }
    Box(
        modifier = Modifier
            .width(232.dp)
            .height(310.dp)
            .clip(shape)
            .lightPressScale(pressedScale = 0.97f, onLongClick = onLongClick, onClick = onClick)
            .testTag("trending_card_${card.id}")
    ) {
        ArtworkImage(
            url = art,
            contentDescription = card.title,
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            decodeSizePx = 720
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.85f)
                    )
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.40f)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = rank.toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
        ) {
            Text(
                text = card.title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                maxLines = 1,
                modifier = Modifier.mxMarquee()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isPlayingThis) "Playing now" else card.subtitle,
                color = Color.White.copy(alpha = 0.76f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
    }
}
