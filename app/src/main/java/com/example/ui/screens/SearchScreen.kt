package com.example.ui.screens

import com.example.ui.components.rubberBand
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.lerp
import com.example.ui.components.MxChip
import com.example.ui.components.MxSectionHeader
import com.example.ui.components.HeaderIconButton
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.filled.Delete
import com.example.ui.components.pressScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import com.example.ui.components.LargeScreenHeader
import com.example.ui.components.songGlow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Mic
import java.util.Locale
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.constants.SearchCategory
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.PlaybackState
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.data.playlist.SavedPlaylist
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ui.components.ArtworkImage
import com.example.ui.components.BrowseShelfCard
import com.example.ui.components.ShimmerLoadingShelf
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.TrackRowItem

private data class GenreTileSpec(
    val name: String,
    val query: String,
    val color: Color,
    val fallbackDrawable: Int
)

/**
 * Fallback "Trending searches". This is a curated seed, not live data: pass [trendingQueries] to SearchScreen
 * (e.g. built from a charts / home feed) to replace it with something real.
 */
private val DEFAULT_TRENDING_QUERIES = listOf(
    "Top songs this week",
    "Viral hits India",
    "New Bollywood songs",
    "Global Top 50",
    "Punjabi hits",
    "Lo-fi beats",
    "Arijit Singh",
    "Taylor Swift"
)

private sealed interface TopResultItem {
    data class Song(val track: TrackItem, val queue: List<TrackItem>) : TopResultItem
    data class Collection(val card: BrowseCard, val badge: String) : TopResultItem
}

/**
 * Search screen:
 * - aura-glow title and a rounded search field that lights up in the brand colour while typing
 * - 2-column grid of mood / genre tiles in one harmonised palette, with tilted cover art bleeding off the corner
 * - "Mixes & playlists" carousel
 * - a flat Top Result slab when results are loaded
 */
@Composable
fun SearchScreen(
    query: String,
    suggestions: List<String>,
    liveSongs: List<TrackItem> = emptyList(),
    searchState: UiState<SearchResultsBundle>?,
    searchHistory: List<String>,
    playbackState: PlaybackState,
    likedIds: Set<String>,
    selectedCategory: SearchCategory = SearchCategory.ALL,
    onCategoryChange: (SearchCategory) -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onOpenCollection: (BrowseCard) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit = {},
    onStartRadio: (TrackItem) -> Unit = {},
    onArtistRadio: (TrackItem) -> Unit = {},
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onAddToPlaylist: ((String, TrackItem) -> Unit)? = null,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)? = null,
    sleepTimerMinutes: Int = 0,
    onSetSleepTimer: ((Int) -> Unit)? = null,
    bottomContentPadding: Dp,
    browseCoverUrls: List<String> = emptyList(),
    featuredVisualCards: List<BrowseCard> = emptyList(),
    trendingQueries: List<String> = emptyList(),
    isPlayerExpanded: Boolean = false,
    onOpenSettings: () -> Unit = {},
    userName: String = "",
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var isFieldFocused by remember { mutableStateOf(false) }

    // Hiding the keyboard alone leaves the text field focused: the caret and its teardrop handle then stay on screen
    // under the query after the search is done or when the player sheet expands. Release focus forcefully.
    val dismissInput: () -> Unit = {
        keyboard?.hide()
        focusManager.clearFocus(force = true)
    }
    LaunchedEffect(searchState, isPlayerExpanded) {
        if (searchState != null || isPlayerExpanded) dismissInput()
    }
    DisposableEffect(Unit) {
        onDispose { dismissInput() }
    }
    BackHandler(enabled = query.isNotEmpty() || searchState != null) {
        dismissInput()
        onClearSearch()
    }
    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                dismissInput()
                onQueryChange(spoken)
                onSubmitSearch(spoken)
            }
        }
    }
    val launchVoiceSearch: () -> Unit = {
        dismissInput()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a song, artist, or lyrics")
        }
        val launched = runCatching { voiceLauncher.launch(intent) }.isSuccess
        if (!launched) {
            Toast.makeText(context, "Voice search unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }
    var sheetTrack by remember { mutableStateOf<TrackItem?>(null) }

    val genres = remember {
        listOf(
            GenreTileSpec("Music", "Top Music Hits", Color(0xFF3E5BFF), R.drawable.img_disc_placeholder),
            GenreTileSpec("Hip-Hop", "Hip-Hop Rap Hits", Color(0xFF0F766E), R.drawable.img_disc_placeholder),
            GenreTileSpec("Pop", "Pop Top Charts", Color(0xFFB13BA8), R.drawable.img_disc_placeholder),
            GenreTileSpec("Electronic", "Electronic Dance Mix", Color(0xFF7443E0), R.drawable.img_disc_placeholder),
            GenreTileSpec("Home of I-Pop", "Indian Pop Bollywood", Color(0xFFC2410C), R.drawable.img_disc_placeholder),
            GenreTileSpec("Made For You", "Chill Night Drive Mix", Color(0xFF475AA0), R.drawable.img_disc_placeholder),
            GenreTileSpec("Upcoming releases", "New Music Releases", Color(0xFF0B6BB5), R.drawable.img_disc_placeholder),
            GenreTileSpec("New Releases", "Latest New Songs", Color(0xFF1F7A33), R.drawable.img_disc_placeholder),
            GenreTileSpec("Rock", "Rock Classics", Color(0xFF9B2C4D), R.drawable.img_disc_placeholder),
            GenreTileSpec("R&B", "R&B Soul Vibes", Color(0xFFB45309), R.drawable.img_disc_placeholder),
            GenreTileSpec("Indie", "Indie Alternative", Color(0xFF0F766E), R.drawable.img_disc_placeholder),
            GenreTileSpec("K-Pop", "K-Pop Top Hits", Color(0xFFD6336C), R.drawable.img_disc_placeholder)
        )
    }

    val moods = remember {
        listOf(
            GenreTileSpec("Chill", "Chill Vibes Mix", Color(0xFF0F766E), R.drawable.img_disc_placeholder),
            GenreTileSpec("Workout", "Workout Gym Motivation", Color(0xFFC2410C), R.drawable.img_disc_placeholder),
            GenreTileSpec("Focus", "Deep Focus Study Music", Color(0xFF3E5BFF), R.drawable.img_disc_placeholder),
            GenreTileSpec("Party", "Party Dance Hits", Color(0xFFD6336C), R.drawable.img_disc_placeholder),
            GenreTileSpec("Sad", "Sad Songs Heartbreak", Color(0xFF475AA0), R.drawable.img_disc_placeholder),
            GenreTileSpec("Romance", "Romantic Love Songs", Color(0xFF9B2C4D), R.drawable.img_disc_placeholder),
            GenreTileSpec("Sleep", "Sleep Calm Music", Color(0xFF7443E0), R.drawable.img_disc_placeholder),
            GenreTileSpec("Road Trip", "Road Trip Driving Songs", Color(0xFF1F7A33), R.drawable.img_disc_placeholder),
            GenreTileSpec("Feel Good", "Feel Good Happy Songs", Color(0xFFB45309), R.drawable.img_disc_placeholder),
            GenreTileSpec("Late Night", "Late Night Lo-fi", Color(0xFF2A3560), R.drawable.img_disc_placeholder),
            GenreTileSpec("Throwback", "90s 2000s Throwback Hits", Color(0xFFB13BA8), R.drawable.img_disc_placeholder),
            GenreTileSpec("Rainy Day", "Rainy Day Songs", Color(0xFF0B6BB5), R.drawable.img_disc_placeholder)
        )
    }
    // 0 = Moods, 1 = Genres
    var browseTab by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    val trending = remember(trendingQueries) { trendingQueries.ifEmpty { DEFAULT_TRENDING_QUERIES } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .songGlow(MaterialTheme.colorScheme.primary, if (playbackState.currentTrack != null) 1f else 0.45f)
            .testTag("search_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SearchPillBar(
                query = query,
                placeholder = "Songs, artists, albums, or lyrics",
                isFocused = isFieldFocused,
                hideCursor = isPlayerExpanded,
                onFocusChange = { isFieldFocused = it },
                onQueryChange = onQueryChange,
                onClear = onClearSearch,
                onSubmit = {
                    dismissInput()
                    if (query.isNotBlank()) onSubmitSearch(query)
                },
                onVoice = launchVoiceSearch,
                modifier = Modifier.weight(1f)
            )
            com.example.ui.components.UserInitialButton(
                name = userName,
                onClick = onOpenSettings,
                modifier = Modifier.testTag("search_profile_button")
            )
        }

        val activeResultsShown = searchState != null

        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberBand(),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 16.dp)
        ) {
            // Autocomplete suggestions
            if (suggestions.isNotEmpty() && !activeResultsShown) {
                itemsIndexed(
                    items = suggestions,
                    key = { idx, s -> "sug_${s}_$idx" },
                    contentType = { _, _ -> "suggestion" }
                ) { _, suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                dismissInput()
                                onSubmitSearch(suggestion)
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("search_suggestion_$suggestion"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = Mx.fog,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Mx.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Filled.NorthWest,
                            contentDescription = null,
                            tint = Mx.fog,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (liveSongs.isNotEmpty() && suggestions.isNotEmpty() && !activeResultsShown) {
                item(key = "live_divider") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))
                    )
                }
                itemsIndexed(
                    items = liveSongs,
                    key = { idx, t -> "live_${t.videoId}_$idx" },
                    contentType = { _, _ -> "song_row" }
                ) { _, track ->
                    com.example.ui.components.FlatSongRow(
                        track = track,
                        isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                        isPlaying = playbackState.isPlaying,
                        onClick = { dismissInput(); onPlayTrack(track, liveSongs) },
                        onLongClick = { sheetTrack = track }
                    )
                }
            }

            when (searchState) {
                null -> {
                    if (suggestions.isEmpty()) {
                        // 0. Featured editorial banners + Popular Today + Playlist shelf
                        val bannerTints = listOf(Color(0xFFF3F4F6), Color(0xFFBBDDFD), Color(0xFFFDE2D8))
                        val bannerCards = featuredVisualCards.take(4)
                        if (bannerCards.isNotEmpty()) {
                            item(key = "search_featured_banners", contentType = "banner_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = bannerCards,
                                        key = { idx, card -> "banner_${card.id}_$idx" },
                                        contentType = { _, _ -> "featured_banner" }
                                    ) { idx, card ->
                                        val bg = bannerTints[idx % bannerTints.size]
                                        Box(
                                            modifier = Modifier
                                                .width(282.dp)
                                                .height(126.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(bg)
                                                .clickable {
                                                    if (card.type == BrowseItemType.SONG) {
                                                        onPlayTrack(card.toTrackItem(), listOf(card.toTrackItem()))
                                                    } else {
                                                        onOpenCollection(card)
                                                    }
                                                }
                                        ) {
                                            ArtworkImage(
                                                url = card.thumbnailUrl,
                                                contentDescription = card.title,
                                                decodeSizePx = 300,
                                                shape = RoundedCornerShape(0.dp),
                                                modifier = Modifier
                                                    .width(140.dp)
                                                    .fillMaxHeight()
                                                    .align(Alignment.CenterEnd)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(150.dp)
                                                    .fillMaxHeight()
                                                    .align(Alignment.CenterEnd)
                                                    .background(Brush.horizontalGradient(listOf(bg, Color.Transparent)))
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .width(168.dp)
                                                    .padding(horizontal = 18.dp, vertical = 16.dp),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = card.title.uppercase(),
                                                    color = Color(0xFF0E1015),
                                                    fontSize = 18.sp,
                                                    lineHeight = 22.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = card.subtitle.ifBlank { "Discover songs" },
                                                    color = Color(0xFF0E1015).copy(alpha = 0.62f),
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val popularCards = featuredVisualCards.drop(2).ifEmpty { featuredVisualCards }
                        if (popularCards.isNotEmpty()) {
                            item(key = "search_popular_today") {
                                Column(modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Popular Today",
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = Mx.ink
                                        )
                                        Text(
                                            text = "See all >",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 13.sp,
                                            modifier = Modifier.clickable {
                                                dismissInput()
                                                onSubmitSearch("Top songs today")
                                            }
                                        )
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            items = popularCards,
                                            key = { idx, card -> "pop_${card.id}_$idx" },
                                            contentType = { _, _ -> "popular_card" }
                                        ) { _, card ->
                                            Column(
                                                modifier = Modifier
                                                    .width(140.dp)
                                                    .clickable {
                                                        if (card.type == BrowseItemType.SONG) {
                                                            onPlayTrack(card.toTrackItem(), listOf(card.toTrackItem()))
                                                        } else {
                                                            onOpenCollection(card)
                                                        }
                                                    }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(140.dp)
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .background(Color(0xFF181A20))
                                                ) {
                                                    ArtworkImage(
                                                        url = card.thumbnailUrl,
                                                        contentDescription = card.title,
                                                        decodeSizePx = 300,
                                                        shape = RoundedCornerShape(16.dp),
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(10.dp)
                                                            .size(28.dp)
                                                            .align(Alignment.BottomStart)
                                                            .clip(CircleShape)
                                                            .background(Color.Black.copy(alpha = 0.52f)),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.PlayArrow,
                                                            contentDescription = "Play",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    text = card.title,
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = card.subtitle,
                                                    color = Color.White.copy(alpha = 0.52f),
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 1. Recent searches: a tidy list, each row with its own bin
                        if (searchHistory.isNotEmpty()) {
                            item(key = "recent_header", contentType = "section_header") {
                                MxSectionHeader(
                                    title = stringResource(R.string.search_recent_title),
                                    modifier = Modifier.padding(top = 0.dp),
                                    action = {
                                        TextButton(
                                            onClick = onClearHistory,
                                            modifier = Modifier.testTag("clear_search_history_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = Mx.accentText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                stringResource(R.string.search_clear_history),
                                                color = Mx.accentText,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                )
                            }
                            val recentSlice = searchHistory.take(6)
                            itemsIndexed(
                                items = recentSlice,
                                key = { idx, q -> "hist_${q}_$idx" },
                                contentType = { _, _ -> "history_row" }
                            ) { _, historyQuery ->
                                Row(
                                    modifier = Modifier
                                        .animateItem()
                                        .fillMaxWidth()
                                        .clickable {
                                            dismissInput()
                                            onSubmitSearch(historyQuery)
                                        }
                                        .padding(start = 20.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Mx.slabHigh),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.History,
                                            contentDescription = null,
                                            tint = Mx.mist,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        text = historyQuery,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Mx.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onDeleteHistory(historyQuery) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Remove search history item",
                                            tint = Mx.fog,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Trending searches: ranked list
                        item(key = "trending_header", contentType = "section_header") {
                            MxSectionHeader(title = "Trending searches")
                        }
                        val trendingSlice = trending.take(6)
                        itemsIndexed(
                            items = trendingSlice,
                            key = { idx, q -> "trend_${q}_$idx" },
                            contentType = { _, _ -> "trending_row" }
                        ) { rank, trendQuery ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        dismissInput()
                                        onSubmitSearch(trendQuery)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 11.dp)
                                    .testTag("search_trending_$rank"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${rank + 1}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (rank < 3) Mx.accentText else Mx.fog,
                                    modifier = Modifier.width(28.dp)
                                )
                                Text(
                                    text = trendQuery,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Mx.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Filled.NorthWest,
                                    contentDescription = null,
                                    tint = Mx.fog,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // 3. Browse all: Moods / Genres grid of colour tiles with tilted cover art
                        item(key = "browse_header", contentType = "section_header") {
                            MxSectionHeader(
                                title = "Browse all",
                                action = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Moods", "Genres").forEachIndexed { i, label ->
                                            MxChip(
                                                label = label,
                                                selected = browseTab == i,
                                                onClick = { browseTab = i },
                                                modifier = Modifier.testTag("search_browse_tab_$i")
                                            )
                                        }
                                    }
                                }
                            )
                        }
                        val browseTiles = if (browseTab == 0) moods else genres
                        val browseRows = browseTiles.withIndex().toList().chunked(2)
                        items(
                            count = browseRows.size,
                            key = { "browse_${browseTab}_$it" },
                            contentType = { "browse_row" }
                        ) { r ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                browseRows[r].forEach { (index, tile) ->
                                    BrowseTile(
                                        spec = tile,
                                        coverUrl = browseCoverUrls.takeIf { it.isNotEmpty() }
                                            ?.let { it[(index + browseTab * 5) % it.size] },
                                        onClick = {
                                            dismissInput()
                                            onSubmitSearch(tile.query)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (browseRows[r].size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        // 4. Wide playlist / mix cards
                        if (featuredVisualCards.isNotEmpty()) {
                            item(key = "visual_playlists_header", contentType = "section_header") {
                                MxSectionHeader(title = "Mixes & playlists")
                            }
                            item(key = "visual_playlists_row", contentType = "visual_row") {
                                val visualSlice = remember(featuredVisualCards) { featuredVisualCards.take(8) }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(
                                        items = visualSlice,
                                        key = { idx, card -> "vis_${card.id}_$idx" },
                                        contentType = { _, _ -> "visual_card" }
                                    ) { _, card ->
                                        Box(
                                            modifier = Modifier
                                                .width(232.dp)
                                                .height(130.dp)
                                                .clip(MxShape.slab)
                                                .background(Mx.slabHigh)
                                                .pressScale {
                                                    if (card.type == BrowseItemType.SONG) {
                                                        onPlayTrack(card.toTrackItem(), listOf(card.toTrackItem()))
                                                    } else {
                                                        onOpenCollection(card)
                                                    }
                                                }
                                        ) {
                                            ArtworkImage(
                                                url = card.thumbnailUrl,
                                                contentDescription = card.title,
                                                decodeSizePx = 300,
                                                shape = MxShape.slab,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.verticalGradient(
                                                            0f to Color.Transparent,
                                                            0.45f to Color.Black.copy(alpha = 0.10f),
                                                            1f to Color.Black.copy(alpha = 0.82f)
                                                        )
                                                    )
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(14.dp)
                                            ) {
                                                Text(
                                                    text = card.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (card.subtitle.isNotBlank()) {
                                                    Text(
                                                        text = card.subtitle,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = Color.White.copy(alpha = 0.68f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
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

                is UiState.Loading -> {
                    item(key = "search_loading") {
                        Spacer(modifier = Modifier.height(12.dp))
                        com.example.ui.components.WavySearchLoading()
                    }
                }

                is UiState.Error -> {
                    item(key = "search_error") {
                        FeedErrorCard(
                            message = searchState.message,
                            onRetry = { onSubmitSearch(query) }
                        )
                    }
                }

                is UiState.Success -> {
                    val bundle = searchState.data
                    if (bundle.isEmpty) {
                        item(key = "no_matches") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No results found for \"$query\". Try another artist, track, or album.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Mx.mist,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        // Category tabs: Songs | Albums | Artists | Playlists
                        item(key = "search_tabs") {
                            SearchResultsTabRow(
                                selectedCategory = selectedCategory,
                                onSelectCategory = onCategoryChange
                            )
                        }

                        // Material 3 Top Result Card
                        val topResult: TopResultItem? = when (selectedCategory) {
                            SearchCategory.ALL -> null // falls through to the best match of any kind
                            SearchCategory.SONGS -> bundle.songs.firstOrNull()?.let { TopResultItem.Song(it, bundle.songs) }
                            SearchCategory.ALBUMS -> bundle.albums.firstOrNull()?.let { TopResultItem.Collection(it, "Album") }
                            SearchCategory.ARTISTS -> bundle.artists.firstOrNull()?.let { TopResultItem.Collection(it, "Artist") }
                            SearchCategory.PLAYLISTS -> bundle.playlists.firstOrNull()?.let { TopResultItem.Collection(it, "Playlist") }
                        } ?: bundle.songs.firstOrNull()?.let { TopResultItem.Song(it, bundle.songs) }
                            ?: bundle.artists.firstOrNull()?.let { TopResultItem.Collection(it, "Artist") }
                            ?: bundle.albums.firstOrNull()?.let { TopResultItem.Collection(it, "Album") }
                            ?: bundle.playlists.firstOrNull()?.let { TopResultItem.Collection(it, "Playlist") }

                        if (topResult != null) {
                            item(key = "top_result_section") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "Top result",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = Mx.ink,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                                    )
                                    Material3TopResultCard(
                                        result = topResult,
                                        onPlayTrack = onPlayTrack,
                                        onOpenCollection = onOpenCollection
                                    )
                                }
                            }
                        }

                        // "All": every kind of result on one page, with big Apple-Music-style artwork cards
                        if (selectedCategory == SearchCategory.ALL) {
                            if (bundle.artists.isNotEmpty()) {
                                item(key = "all_artists", contentType = "shelf_artists") {
                                    SectionHeader("Artists", "${bundle.artists.size}")
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            items = bundle.artists.take(12),
                                            key = { idx, a -> "all_art_${a.id}_$idx" },
                                            contentType = { _, _ -> "big_card" }
                                        ) { _, artist ->
                                            BrowseShelfCard(
                                                card = artist,
                                                isPlayingThis = false,
                                                cardWidth = BigCardWidth,
                                                onClick = { onOpenCollection(artist) }
                                            )
                                        }
                                    }
                                }
                            }
                            if (bundle.albums.isNotEmpty()) {
                                item(key = "all_albums", contentType = "shelf_albums") {
                                    SectionHeader("Albums", "${bundle.albums.size}")
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            items = bundle.albums.take(12),
                                            key = { idx, a -> "all_alb_${a.id}_$idx" },
                                            contentType = { _, _ -> "big_card" }
                                        ) { _, album ->
                                            BrowseShelfCard(
                                                card = album,
                                                isPlayingThis = false,
                                                cardWidth = BigCardWidth,
                                                onClick = { onOpenCollection(album) }
                                            )
                                        }
                                    }
                                }
                            }
                            if (bundle.songs.isNotEmpty()) {
                                item(key = "all_trending_songs", contentType = "shelf_songs") {
                                    SectionHeader("Trending songs", "${bundle.songs.size}")
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            items = bundle.songs.take(10),
                                            key = { idx, t -> "all_trend_${t.videoId}_$idx" },
                                            contentType = { _, _ -> "big_card" }
                                        ) { _, track ->
                                            BrowseShelfCard(
                                                card = com.example.data.model.BrowseCard(
                                                    id = track.videoId,
                                                    title = track.title,
                                                    subtitle = track.artist,
                                                    thumbnailUrl = track.thumbnailUrl,
                                                    type = com.example.data.model.BrowseItemType.SONG,
                                                    isExplicit = track.isExplicit
                                                ),
                                                isPlayingThis = playbackState.currentTrack?.videoId == track.videoId,
                                                cardWidth = BigCardWidth,
                                                onClick = { onPlayTrack(track, bundle.songs) },
                                                onLongClick = { sheetTrack = track }
                                            )
                                        }
                                    }
                                }
                                item(key = "all_songs_header", contentType = "section_header") {
                                    SectionHeader("Songs", "${bundle.songs.size} tracks")
                                }
                                itemsIndexed(
                                    items = bundle.songs.take(8),
                                    key = { idx, track -> "all_song_${track.videoId}_$idx" },
                                    contentType = { _, _ -> "song_row" }
                                ) { _, track ->
                                    com.example.ui.components.FlatSongRow(
                                        track = track,
                                        isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                                        isPlaying = playbackState.isPlaying,
                                        onClick = { onPlayTrack(track, bundle.songs) },
                                        onLongClick = { sheetTrack = track },
                                        onMoreClick = { sheetTrack = track }
                                    )
                                }
                            }
                            if (bundle.playlists.isNotEmpty()) {
                                item(key = "all_playlists", contentType = "shelf_playlists") {
                                    SectionHeader("Playlists", "${bundle.playlists.size}")
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            items = bundle.playlists.take(10),
                                            key = { idx, p -> "all_pl_${p.id}_$idx" },
                                            contentType = { _, _ -> "big_card" }
                                        ) { _, playlist ->
                                            BrowseShelfCard(
                                                card = playlist,
                                                isPlayingThis = false,
                                                cardWidth = BigCardWidth,
                                                onClick = { onOpenCollection(playlist) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Tracks / Songs
                        if (selectedCategory == SearchCategory.SONGS && bundle.songs.isNotEmpty()) {
                            item(key = "sec_songs", contentType = "section_header") {
                                SectionHeader("Songs", "${bundle.songs.size} tracks")
                            }
                            itemsIndexed(
                                items = bundle.songs,
                                key = { idx, track -> "song_${track.videoId}_$idx" },
                                contentType = { _, _ -> "song_row" }
                            ) { _, track ->
                                com.example.ui.components.FlatSongRow(
                                    track = track,
                                    isCurrentTrack = playbackState.currentTrack?.videoId == track.videoId,
                                    isPlaying = playbackState.isPlaying,
                                    onClick = { onPlayTrack(track, bundle.songs) },
                                    onLongClick = { sheetTrack = track },
                                    onMoreClick = { sheetTrack = track }
                                )
                            }
                        }

                        // Albums
                        if (selectedCategory == SearchCategory.ALBUMS && bundle.albums.isNotEmpty()) {
                            item(key = "sec_albums", contentType = "shelf_albums") {
                                SectionHeader("Albums", "${bundle.albums.size} releases")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        items = bundle.albums,
                                        key = { idx, album -> "alb_${album.id}_$idx" },
                                        contentType = { _, _ -> "browse_card" }
                                    ) { _, album ->
                                        BrowseShelfCard(
                                            card = album,
                                            isPlayingThis = false,
                                            cardWidth = BigCardWidth,
                                            onClick = { onOpenCollection(album) }
                                        )
                                    }
                                }
                            }
                        }

                        // Artists
                        if (selectedCategory == SearchCategory.ARTISTS && bundle.artists.isNotEmpty()) {
                            item(key = "sec_artists", contentType = "shelf_artists") {
                                SectionHeader("Artists", "${bundle.artists.size} channels")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        items = bundle.artists,
                                        key = { idx, artist -> "art_${artist.id}_$idx" },
                                        contentType = { _, _ -> "browse_card" }
                                    ) { _, artist ->
                                        BrowseShelfCard(
                                            card = artist,
                                            isPlayingThis = false,
                                            cardWidth = BigCardWidth,
                                            onClick = { onOpenCollection(artist) }
                                        )
                                    }
                                }
                            }
                        }

                        // Playlists (Public curated playlists)
                        if (selectedCategory == SearchCategory.PLAYLISTS && bundle.playlists.isNotEmpty()) {
                            item(key = "sec_playlists", contentType = "shelf_playlists") {
                                SectionHeader("Public Playlists", "${bundle.playlists.size} curated")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        items = bundle.playlists,
                                        key = { idx, playlist -> "pl_${playlist.id}_$idx" },
                                        contentType = { _, _ -> "browse_card" }
                                    ) { _, playlist ->
                                        BrowseShelfCard(
                                            card = playlist,
                                            isPlayingThis = false,
                                            onClick = { onOpenCollection(playlist) }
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
            onSetSleepTimer = onSetSleepTimer
        )
    }
}

/** Browse tile: colour block, title top-left, tilted cover art bleeding off the bottom-right corner. */
@Composable
private fun BrowseTile(
    spec: GenreTileSpec,
    coverUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(96.dp)
            .clip(MxShape.control)
            .background(Brush.linearGradient(listOf(spec.color, lerp(spec.color, Color.Black, 0.35f))))
            .pressScale(onClick = onClick)
    ) {
        // tile colours are all chosen to carry white text, in every theme
        Text(
            text = spec.name,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.62f)
                .padding(start = 14.dp, top = 14.dp)
        )
        AsyncImage(
            model = coverUrl?.ifBlank { null },
            placeholder = painterResource(spec.fallbackDrawable),
            error = painterResource(spec.fallbackDrawable),
            fallback = painterResource(spec.fallbackDrawable),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 14.dp, y = 12.dp)
                .size(70.dp)
                .graphicsLayer { rotationZ = 22f }
                .clip(RoundedCornerShape(12.dp))
        )
    }
}

@Composable
private fun Material3TopResultCard(
    result: TopResultItem,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onOpenCollection: (BrowseCard) -> Unit
) {
    val title: String
    val subtitle: String
    val artworkUrl: String
    val badge: String
    val isArtist: Boolean
    val isExplicit: Boolean
    val onCardClick: () -> Unit

    when (result) {
        is TopResultItem.Song -> {
            title = result.track.title
            subtitle = result.track.artist
            artworkUrl = result.track.thumbnailUrl
            badge = "Song"
            isArtist = false
            isExplicit = result.track.isExplicit
            onCardClick = { onPlayTrack(result.track, result.queue) }
        }
        is TopResultItem.Collection -> {
            title = result.card.title
            subtitle = result.card.subtitle.ifBlank { result.badge }
            artworkUrl = result.card.thumbnailUrl
            badge = result.badge
            isArtist = result.card.type == BrowseItemType.ARTIST
            isExplicit = result.card.isExplicit
            onCardClick = { onOpenCollection(result.card) }
        }
    }

    ElevatedCard(
        onClick = onCardClick,
        shape = MxShape.slab,
        colors = CardDefaults.elevatedCardColors(containerColor = Mx.slab),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_top_result_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                url = artworkUrl,
                contentDescription = title,
                shape = if (isArtist) CircleShape else MxShape.cover,
                modifier = Modifier.size(76.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = Mx.accentText
                )
                Spacer(modifier = Modifier.height(4.dp))
                com.example.ui.components.SongTitleWithExplicit(
                    title = title,
                    isExplicit = isExplicit,
                    style = MaterialTheme.typography.titleLarge,
                    color = Mx.ink,
                    badgeSize = 16.dp,
                    badgeFontSize = 10.sp
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            FilledIconButton(
                onClick = onCardClick,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play $title",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

/** Apple-Music-sized artwork: roughly two cards across a phone, the next one peeking in. */
private val BigCardWidth = 176.dp

@Composable
private fun SectionHeader(title: String, countLabel: String) {
    MxSectionHeader(
        title = title,
        action = {
            Text(
                text = countLabel,
                style = MaterialTheme.typography.labelMedium,
                color = Mx.accentText
            )
        }
    )
}

@Composable
private fun SearchResultsTabRow(
    selectedCategory: SearchCategory,
    onSelectCategory: (SearchCategory) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        items(
            items = SearchCategory.entries,
            key = { it.name },
            contentType = { "search_tab_chip" }
        ) { category ->
            SearchTabChip(
                label = category.label,
                isSelected = selectedCategory == category,
                onClick = { onSelectCategory(category) }
            )
        }
    }
}

@Composable
private fun SearchTabChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) Mx.ink else Mx.mist,
        animationSpec = tween(180),
        label = "search_tab_label"
    )
    val lineColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(180),
        label = "search_tab_line"
    )
    Column(
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = labelColor
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .height(3.dp)
                .width(22.dp)
                .clip(CircleShape)
                .background(lineColor)
        )
    }
}

@Composable
private fun SearchPillBar(
    query: String,
    placeholder: String,
    isFocused: Boolean,
    hideCursor: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    onVoice: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val shape = MxShape.control
    val focused = isFocused && !hideCursor
    val borderColor by animateColorAsState(
        targetValue = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(200),
        label = "search_border"
    )
    val goInteraction = remember { MutableInteractionSource() }
    val goPressed by goInteraction.collectIsPressedAsState()
    val goScale by animateFloatAsState(
        targetValue = if (goPressed) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "search_go_scale"
    )

    // A quiet slab with a leading magnifier; the border lights up in the brand colour while typing.
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(Mx.slabHigh)
            .border(1.5.dp, borderColor, shape)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (focused) Mx.accentText else Mx.mist,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                    color = Mx.fog,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                enabled = !hideCursor,
                readOnly = hideCursor,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Mx.ink
                ),
                cursorBrush = SolidColor(if (focused) MaterialTheme.colorScheme.primary else Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
                    .testTag("search_input_field")
            )
        }

        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.8f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f)
        ) {
            IconButton(
                onClick = onClear,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("search_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_clear_search),
                    tint = Mx.mist,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = query.isEmpty(),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120))
        ) {
            IconButton(onClick = onVoice, modifier = Modifier.size(40.dp).testTag("search_mic_button")) {
                Icon(Icons.Rounded.Mic, contentDescription = "Voice search", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
        }

        // go button appears once there is something to search for
        AnimatedVisibility(
            visible = query.isNotBlank(),
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.7f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.7f)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = goScale
                        scaleY = goScale
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(interactionSource = goInteraction, indication = null, onClick = onSubmit),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.nav_search),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
