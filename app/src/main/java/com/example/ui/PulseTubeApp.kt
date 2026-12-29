package com.example.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.model.BrowseItemType
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.ui.components.GlassNavItem
import androidx.compose.foundation.layout.Arrangement
import com.example.ui.components.LiquidNavBarReservedHeight
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.LiquidGlassMiniPlayer
import com.example.ui.components.LiquidGlassDock
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.example.ui.components.LiquidMiniPlayerReservedHeight
import com.example.ui.screens.CreatePlaylistScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.DiscoverScreen
import com.example.ui.components.ProvideNavScope
import com.example.ui.components.rememberNavBarScrollState
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StatsScreen
import com.example.ui.settings.AboutSettingsScreen
import com.example.ui.settings.AppearanceSettingsScreen
import com.example.ui.settings.ExperimentalSettingsScreen
import com.example.ui.settings.IntegrationsSettingsScreen
import com.example.ui.settings.LibrarySettingsScreen
import com.example.ui.settings.LyricsSettingsScreen
import com.example.ui.settings.PlaybackSettingsScreen
import com.example.ui.settings.SoundEqSettingsScreen
import com.example.ui.settings.SettingsRoute
import com.example.ui.settings.UpdatesSettingsScreen
import com.example.viewmodel.PulseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
object DiscoverRoute

@Serializable
object CreateRoute

@Serializable
object SearchRoute

@Serializable
object LibraryRoute

@Serializable
data class CollectionDetailRoute(
    val browseId: String,
    val typeName: String
)

private data class TopNavItem(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val route: Any,
    val testTag: String
)

@Composable
fun PulseTubeApp(
    viewModel: PulseViewModel = viewModel(),
    openUpdateEvent: Int = 0
) {
    val navController = rememberNavController()
    // Automatic Spotify Liked Songs & Playlists sync when signed in (no toggle needed).
    // Imports run one at a time (see PulseViewModel.syncSpotifyLibrary) so they do not trip Spotify throttling.
    val spotifyAppCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val spotifyAuthForSync by com.example.canvas.CanvasServices.session(spotifyAppCtx).state.collectAsStateWithLifecycle()
    LaunchedEffect(spotifyAuthForSync) {
        when (spotifyAuthForSync) {
            com.example.canvas.SpotifyAuthState.ACTIVE -> {
                kotlinx.coroutines.delay(2_000L)
                viewModel.autoSyncSpotifyLibrary()
            }
            com.example.canvas.SpotifyAuthState.LOGGED_OUT -> viewModel.resetSpotifySync()
            else -> Unit
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    // Screen-specific StateFlows (Home, Search, Detail) are collected inside their own NavHost
    // destinations below so typing in Search or refreshing Home never recomposes the root shell.
    val likedTracks by viewModel.likedTracks.collectAsStateWithLifecycle()
    val downloadsMap by viewModel.downloads.collectAsStateWithLifecycle()
    val downloadProgressMap by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val savedPlaylists by viewModel.savedPlaylists.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val audioQuality by viewModel.audioQuality.collectAsStateWithLifecycle()
    val userSettings by viewModel.userSettings.collectAsStateWithLifecycle()
    // Shell + lists + mini player use the state WITHOUT the 100 ms position tick so nothing recomposes 10x/sec.
    // Only NowPlayingSheet collects the live 100 ms playbackState when expanded.
    val playbackState by viewModel.stablePlaybackState.collectAsStateWithLifecycle()
    val isPlayerExpanded by viewModel.isPlayerExpanded.collectAsStateWithLifecycle()
    val openPlayerToLyrics by viewModel.openPlayerToLyrics.collectAsStateWithLifecycle()
    val isNetworkOffline by viewModel.isNetworkOffline.collectAsStateWithLifecycle()
    val selectedVibe by viewModel.selectedVibe.collectAsStateWithLifecycle()
    var openOfflineLibrary by rememberSaveable { mutableStateOf(false) }
    var openLikedLibrary by rememberSaveable { mutableStateOf(false) }
    val rootFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val rootKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(isPlayerExpanded) {
        if (isPlayerExpanded) {
            rootKeyboard?.hide()
            rootFocusManager.clearFocus(force = true)
        }
    }
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val onboardingNeeded by viewModel.onboardingNeeded.collectAsStateWithLifecycle()
    var previewEntryExperienceMode by rememberSaveable { mutableStateOf<String?>(null) }
    val artistImageContext = androidx.compose.ui.platform.LocalContext.current
    val favoriteArtistHero by produceState<com.example.ui.screens.FavoriteArtistHeroUi?>(
        initialValue = null,
        recentlyPlayed,
        likedTracks
    ) {
        value = withContext(Dispatchers.Default) {
            val allTracks: List<TrackItem> = recentlyPlayed.map {
                TrackItem(
                    videoId = it.videoId, title = it.title, artist = it.artist, album = it.album,
                    thumbnailUrl = it.thumbnailUrl, durationSeconds = it.durationSeconds
                )
            } + likedTracks
            val topEntry = allTracks
                .filter { it.artist.isNotBlank() && it.thumbnailUrl.isNotBlank() }
                .groupBy { com.example.data.recommend.firstArtistOf(it.artist) }
                .maxByOrNull { it.value.size }
            topEntry?.let { (artistName, tracks) ->
                com.example.ui.screens.FavoriteArtistHeroUi(
                    artistName = artistName,
                    imageUrl = tracks.firstOrNull()?.thumbnailUrl
                )
            }
        }
        // the cover shows at once; the artist's real picture replaces it when found
        value?.let { hero ->
            com.example.data.music.ArtistImages.find(artistImageContext, hero.artistName)?.let {
                value = hero.copy(imageUrl = it)
            }
        }
    }

    // Without notification permission the "now playing" notification is not shown and Android treats the app as idle,
    // so background playback gets cut. Ask again every app launch (not just once ever) until it is granted.
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val updateManager = remember(appContext) { com.example.update.UpdateManager.get(appContext) }
    val updateSnapshot by updateManager.snapshot.collectAsStateWithLifecycle()
    var lastHandledUpdateEvent by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(openUpdateEvent) {
        if (openUpdateEvent > lastHandledUpdateEvent) {
            lastHandledUpdateEvent = openUpdateEvent
            viewModel.setPlayerExpanded(false)
            navController.navigate(SettingsRoute.Updates) { launchSingleTop = true }
            updateManager.presentAvailablePopup()
        }
    }
    var notificationPromptShown by remember { mutableStateOf(false) }
    var showNotificationRationale by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            // denied (possibly "don't ask again"): send the person to the app's notification settings
            runCatching {
                appContext.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, appContext.packageName)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    // First run, right after the entry screen: ask for audio-file access and notifications together so music can
    // be found on the device and keep playing (with its notification) while the app is in the background.
    val entryFinished = !onboardingNeeded && previewEntryExperienceMode == null &&
        (userSettings.hasCompletedOnboarding || userSettings.isGuestMode || userSettings.userName.isNotBlank())
    var startupPermissionsAsked by rememberSaveable { mutableStateOf(false) }
    val startupPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        // Granting audio access during first-run is the "yes, include my local files" answer: switch the
        // "On this device" playlist on so the permission is not granted for nothing (Settings > Library can undo it).
        if (result[com.example.data.local.LocalMusic.requiredPermission()] == true) {
            viewModel.updateSettings { it.copy(localSongsEnabled = true) }
        }
    }
    var showStartupRationale by rememberSaveable { mutableStateOf(false) }
    fun startupPermissionsWanted(): List<String> = buildList {
        add(com.example.data.local.LocalMusic.requiredPermission())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filter {
        androidx.core.content.ContextCompat.checkSelfPermission(appContext, it) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(entryFinished) {
        if (!entryFinished || startupPermissionsAsked) return@LaunchedEffect
        startupPermissionsAsked = true
        // Explain first; the system dialogs only appear after the person taps Allow.
        if (startupPermissionsWanted().isNotEmpty()) showStartupRationale = true
    }

    if (showStartupRationale) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showStartupRationale = false },
            title = { Text("Allow access to music and notifications") },
            text = {
                Text(
                    "Mixtape needs access to the audio files on this device so it can find your downloaded and local " +
                        "music (allowing it adds an \"On this device\" playlist to your Library), and permission to show " +
                        "notifications so the playback controls stay visible and the music keeps playing in the " +
                        "background. You can change this any time in Settings > Library or in system settings."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showStartupRationale = false
                    val wanted = startupPermissionsWanted()
                    if (wanted.isNotEmpty()) startupPermissionLauncher.launch(wanted.toTypedArray())
                }) { Text("Continue") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showStartupRationale = false }) { Text("Not now") }
            }
        )
    }

    LaunchedEffect(playbackState.currentTrack?.videoId) {
        if (playbackState.currentTrack != null &&
            !notificationPromptShown &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPromptShown = true
            showNotificationRationale = true
        }
    }

    if (showNotificationRationale) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showNotificationRationale = false },
            title = { Text("Keep music playing in the background") },
            text = {
                Text(
                    "Allow notifications so Mixtape can show the playback controls while the app is in the " +
                        "background. Without it, Android may stop the music after a few seconds."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showNotificationRationale = false
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Allow") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showNotificationRationale = false }) { Text("Not now") }
            }
        )
    }

    // Battery optimisation exemption: the real fix for "music stops after a while in the background".
    var showBatteryRationale by remember { mutableStateOf(false) }
    LaunchedEffect(playbackState.currentTrack?.videoId, showNotificationRationale) {
        if (playbackState.currentTrack != null && !showNotificationRationale && !showBatteryRationale &&
            !com.example.player.BatteryOptimization.alreadyPrompted(appContext) &&
            !com.example.player.BatteryOptimization.isIgnoring(appContext)
        ) {
            kotlinx.coroutines.delay(2_500L)
            showBatteryRationale = true
        }
    }
    if (showBatteryRationale) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                showBatteryRationale = false
                com.example.player.BatteryOptimization.markPrompted(appContext)
            },
            title = { Text("Never interrupt my music") },
            text = {
                Text(
                    "Android can freeze apps that run in the background to save battery, which stops the music " +
                        "after a while. Allow Mixtape to run unrestricted so playback keeps going with the screen " +
                        "off. You can change this any time in Settings."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showBatteryRationale = false
                    com.example.player.BatteryOptimization.markPrompted(appContext)
                    com.example.player.BatteryOptimization.request(appContext)
                }) { Text("Allow") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showBatteryRationale = false
                    com.example.player.BatteryOptimization.markPrompted(appContext)
                }) { Text("Not now") }
            }
        )
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    // "Removed from the queue" with Undo
    val queueUndo by viewModel.queueUndo.collectAsStateWithLifecycle()
    LaunchedEffect(queueUndo) {
        queueUndo?.let { undo ->
            val result = snackbarHostState.showSnackbar(
                message = appContext.getString(R.string.snackbar_removed_from_queue, undo.track.title),
                actionLabel = appContext.getString(R.string.action_undo),
                duration = androidx.compose.material3.SnackbarDuration.Short
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) viewModel.undoQueueRemoval(undo)
            viewModel.consumeQueueUndo()
        }
    }

    val navItems = remember {
        listOf(
            TopNavItem(
                labelRes = R.string.nav_discover,
                selectedIcon = Icons.Filled.Home,
                unselectedIcon = Icons.Outlined.Home,
                route = DiscoverRoute,
                testTag = "nav_discover"
            ),
            TopNavItem(
                labelRes = R.string.nav_search,
                selectedIcon = Icons.Filled.Search,
                unselectedIcon = Icons.Outlined.Search,
                route = SearchRoute,
                testTag = "nav_search"
            ),
            TopNavItem(
                labelRes = R.string.nav_library,
                selectedIcon = Icons.Filled.LibraryMusic,
                unselectedIcon = Icons.Outlined.LibraryMusic,
                route = LibraryRoute,
                testTag = "nav_library"
            )
        )
    }

    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }

    val navigateTopLevel: (Any) -> Unit = { route ->
        if (currentDestination?.hasRoute<SearchRoute>() == true &&
            (viewModel.searchQuery.value.isNotEmpty() || viewModel.searchState.value != null || viewModel.lyricsSearchState.value != null)
        ) {
            rootKeyboard?.hide()
            rootFocusManager.clearFocus(force = true)
            viewModel.clearSearch()
        }
        // "New playlist" sits on top of Library rather than being a tab. Drop it first, or the tab's saved state
        // keeps it and tapping Library would bring the page straight back.
        if (currentDestination?.hasRoute<CreateRoute>() == true) navController.popBackStack()
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // The mini player stays hidden at startup until the song has loaded (4 s at most), then pops in.
    val hasTrack = playbackState.currentTrack != null
    var miniReady by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(hasTrack) {
        if (!hasTrack) { miniReady = false; return@LaunchedEffect }
        if (miniReady) return@LaunchedEffect
        withTimeoutOrNull(4_000L) { viewModel.playbackState.first { !it.isBuffering && it.currentTrack != null } }
        delay(150)
        miniReady = true
    }
    val hasActiveTrack = hasTrack && miniReady
    val isPlayerActuallyVisible = isPlayerExpanded && hasActiveTrack
    val inSettings = currentDestination?.route?.contains("SettingsRoute") == true

    val hazeState = remember { HazeState() }
    // Every heart tap: a light haptic tick, then the optimistic like (the heart already flipped this frame)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val tactileEnabled = userSettings.tactileHapticsEnabled
    // Opens an album / artist page from anywhere (Now Playing, Library); the full player folds away first.
    val openBrowsePage: (String, BrowseItemType) -> Unit = { id, type ->
        viewModel.setPlayerExpanded(false)
        viewModel.openCollectionById(id, type)
        navController.navigate(CollectionDetailRoute(id, type.name)) { launchSingleTop = true }
    }
    val likeWithHaptic: (TrackItem) -> Unit = remember(viewModel, haptics, tactileEnabled) {
        { track ->
            if (tactileEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
            viewModel.toggleLike(track)
        }
    }
    // Adding to the queue: a soft confirming tick as well
    val queueWithHaptic: (TrackItem) -> Unit = remember(viewModel, haptics, tactileEnabled) {
        { track ->
            if (tactileEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
            viewModel.addToQueue(track)
        }
    }
    val navBarScrollState = rememberNavBarScrollState()
    var showCinematicMode by remember { mutableStateOf(false) }
    LaunchedEffect(currentDestination?.route) {
        navBarScrollState.show()
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.example.ui.components.LocalOnOpenCinematicMode provides { showCinematicMode = true }
    ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Box(modifier = Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.example.ui.theme.LocalSheetOccluded provides isPlayerActuallyVisible
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(hazeState)
                    .nestedScroll(navBarScrollState.nestedScrollConnection)
            ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    // Scaffold already lifts the snackbar above whatever the bottomBar reserves, so only add room for
                    // the things it does not know about (the floating mini player in Settings and on wide screens).
                    val bottomBarReservesSpace = !useNavigationRail && !userSettings.hideNavigationTabs && !inSettings
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = if (bottomBarReservesSpace) Modifier.offset(
                            y = if (hasActiveTrack && !navBarScrollState.isVisible) 64.dp else 0.dp) else Modifier
                            .navigationBarsPadding()
                            .padding(bottom = if (hasActiveTrack) 80.dp else 0.dp)
                    )
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        val m3NavExtra = if (com.example.ui.theme.LocalMaterial3Ui.current) 8.dp else 0.dp
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // The glass dock (mini player + tab bar) floats in the glass scene (below); keep room for it
                            AnimatedVisibility(
                                visible = hasActiveTrack && !userSettings.hideNavigationTabs && !inSettings,
                                enter = androidx.compose.animation.expandVertically(tween(320)) + fadeIn(tween(320)),
                                exit = androidx.compose.animation.shrinkVertically(tween(260)) + fadeOut(tween(200))
                            ) {
                                Spacer(Modifier.height(LiquidMiniPlayerReservedHeight))
                            }
                            // The tab bar itself lives in the glass scene (below); keep the mini player above it
                            AnimatedVisibility(
                                visible = !userSettings.hideNavigationTabs && !inSettings,
                                enter = androidx.compose.animation.expandVertically(tween(320)) + fadeIn(tween(320)),
                                exit = androidx.compose.animation.shrinkVertically(tween(260)) + fadeOut(tween(200))
                            ) {
                                Spacer(Modifier.navigationBarsPadding().height(LiquidNavBarReservedHeight + m3NavExtra))
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        // Phones: the glass bar floats over the content, so don't reserve space for it
                        .then(if (useNavigationRail) Modifier.padding(innerPadding) else Modifier)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                        ) {
                            navItems.forEach { item ->
                                val selected = when (item.route) {
                                    DiscoverRoute -> currentDestination?.hasRoute<DiscoverRoute>() == true
                                    CreateRoute -> currentDestination?.hasRoute<CreateRoute>() == true
                                    SearchRoute -> currentDestination?.hasRoute<SearchRoute>() == true
                                    LibraryRoute -> currentDestination?.hasRoute<LibraryRoute>() == true
                                    else -> false
                                }
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(item.labelRes)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val m3NavExtra = if (com.example.ui.theme.LocalMaterial3Ui.current) 8.dp else 0.dp
                        // phones: room for the floating glass bar (72 + margins) and the mini player above it
                        val listBottomPad = if (useNavigationRail) {
                            if (hasActiveTrack) 96.dp else 28.dp
                        } else {
                            navInset + 100.dp + m3NavExtra + (if (hasActiveTrack) 76.dp else 0.dp)
                        }

                        com.example.ui.components.SharedCoverHost(Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = DiscoverRoute,
                            modifier = Modifier.fillMaxSize(),
                            enterTransition = {
                                val from = tabRank(initialState.destination)
                                val to = tabRank(targetState.destination)
                                if (from < 0 || to < 0 || from == to) NavTransitions.enter.invoke(this)
                                else slideIntoContainer(
                                    if (to > from) AnimatedContentTransitionScope.SlideDirection.Left
                                    else AnimatedContentTransitionScope.SlideDirection.Right, tween(320))
                            },
                            exitTransition = {
                                val from = tabRank(initialState.destination)
                                val to = tabRank(targetState.destination)
                                if (from < 0 || to < 0 || from == to) NavTransitions.exit.invoke(this)
                                else slideOutOfContainer(
                                    if (to > from) AnimatedContentTransitionScope.SlideDirection.Left
                                    else AnimatedContentTransitionScope.SlideDirection.Right, tween(320))
                            },
                            popEnterTransition = {
                                val from = tabRank(initialState.destination)
                                val to = tabRank(targetState.destination)
                                if (from < 0 || to < 0 || from == to) NavTransitions.popEnter.invoke(this)
                                else slideIntoContainer(
                                    if (to > from) AnimatedContentTransitionScope.SlideDirection.Left
                                    else AnimatedContentTransitionScope.SlideDirection.Right, tween(320))
                            },
                            popExitTransition = {
                                val from = tabRank(initialState.destination)
                                val to = tabRank(targetState.destination)
                                if (from < 0 || to < 0 || from == to) NavTransitions.popExit.invoke(this)
                                else slideOutOfContainer(
                                    if (to > from) AnimatedContentTransitionScope.SlideDirection.Left
                                    else AnimatedContentTransitionScope.SlideDirection.Right, tween(320))
                            }
                        ) {
                            composable<DiscoverRoute> {
                                ProvideNavScope {
                                val homeState by viewModel.homeState.collectAsStateWithLifecycle()
                                val selectedMood by viewModel.selectedMood.collectAsStateWithLifecycle()
                                val moodTracksState by viewModel.moodTracksState.collectAsStateWithLifecycle()
                                // Coming back to Home: pick up what was listened to meanwhile
                                LaunchedEffect(Unit) { viewModel.refreshHomeIfStale() }
                                // Only forward playback fields Home actually displays so buffering/lyrics/format updates never recompose Home.
                                val discoverPlayback = remember(
                                    playbackState.currentTrack,
                                    playbackState.isPlaying,
                                    playbackState.queue,
                                    playbackState.positionMs
                                ) {
                                    com.example.data.model.PlaybackState(
                                        currentTrack = playbackState.currentTrack,
                                        isPlaying = playbackState.isPlaying,
                                        queue = playbackState.queue,
                                        positionMs = playbackState.positionMs
                                    )
                                }
                                DiscoverScreen(
                                    homeState = homeState,
                                    moodFilters = viewModel.moodFilters,
                                    selectedMood = selectedMood,
                                    moodTracksState = moodTracksState,
                                    recentlyPlayed = recentlyPlayed,
                                    playbackState = discoverPlayback,
                                    likedIds = likedIds,
                                    likedTracks = likedTracks,
                                    userName = userSettings.userName,
                                    motionArtwork = userSettings.motionArtwork,
                                    onSelectMood = viewModel::selectMood,
                                    onRefresh = { viewModel.loadHomeFeed(forceNetwork = true) },
                                    onPullRefresh = viewModel::pullRefreshHome,
                                    onShuffleAll = viewModel::shuffleHomeSongs,
                                    onStartTopGenreRadio = viewModel::startTopGenreRadio,
                                    onOpenArtistByName = { name -> viewModel.openArtistByName(name) { id -> openBrowsePage(id, BrowseItemType.ARTIST) } },
                                    onOpenSettings = { navController.navigate(SettingsRoute.Main) },
                                    onPlayTrack = { track, queue ->
                                        viewModel.playTrack(track, queue)
                                    },
                                    onOpenCollection = { card ->
                                        viewModel.openCollectionDetail(card)
                                        navController.navigate(
                                            CollectionDetailRoute(card.id, card.type.name)
                                        ) { launchSingleTop = true }
                                    },
                                    onToggleLike = likeWithHaptic,
                                    onAddToQueue = queueWithHaptic,
                                    onPlayNext = viewModel::addNext,
                                    onStartRadio = viewModel::startSongRadio,
                                    onArtistRadio = { track -> viewModel.startArtistRadio(track.artist) },
                                    savedPlaylists = savedPlaylists,
                                    onAddToPlaylist = viewModel::addTrackToPlaylist,
                                    onCreatePlaylistWithTrack = { title, track -> viewModel.createPlaylist(title, initialTracks = listOf(track)) },
                                    sleepTimerMinutes = userSettings.sleepTimerMinutes,
                                    onSetSleepTimer = viewModel::setSleepTimerMinutes,
                                    bottomContentPadding = listBottomPad,
                                    onDontRecommend = viewModel::dontRecommend,
                                    selectedVibe = selectedVibe,
                                    vibeOptions = viewModel.vibeOptions,
                                    onSelectVibe = viewModel::selectVibeAndPlay,
                                    isNetworkOffline = isNetworkOffline,
                                    onOpenOfflineLibrary = {
                                        openOfflineLibrary = true
                                        navigateTopLevel(LibraryRoute)
                                    },
                                    savedResumePositionMs = viewModel::savedResumePositionMs,
                                    onContinueListening = viewModel::continueListening,
                                    onOpenLiked = {
                                        openLikedLibrary = true
                                        navigateTopLevel(LibraryRoute)
                                    }
                                )
                                                            }
                            }

                            composable<CreateRoute> {
                                CreatePlaylistScreen(
                                    savedPlaylists = savedPlaylists,
                                    currentTrack = playbackState.currentTrack,
                                    onCreatePlaylist = viewModel::createPlaylist,
                                    onImportPlaylist = viewModel::importPlaylist,
                                    onOpenPlaylist = { playlist ->
                                        val id = "local:" + playlist.id
                                        viewModel.openCollectionById(id, BrowseItemType.PLAYLIST)
                                        navController.navigate(CollectionDetailRoute(id, BrowseItemType.PLAYLIST.name)) { launchSingleTop = true }
                                    },
                                    onDeletePlaylist = { playlist -> viewModel.deleteSavedPlaylist(playlist.id) },
                                    bottomContentPadding = listBottomPad
                                )
                            }

                            composable<SearchRoute> {
                                ProvideNavScope {
                                val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
                                val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
                                val liveSongResults by viewModel.liveSongResults.collectAsStateWithLifecycle()
                                val selectedSearchCategory by viewModel.selectedSearchCategory.collectAsStateWithLifecycle()
                                val searchState by viewModel.searchState.collectAsStateWithLifecycle()
                                val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
                                val homeState by viewModel.homeState.collectAsStateWithLifecycle()
                                SearchScreen(
                                    query = searchQuery,
                                    suggestions = searchSuggestions,
                                    liveSongs = liveSongResults,
                                    searchState = searchState,
                                    searchHistory = searchHistory,
                                    playbackState = playbackState,
                                    likedIds = likedIds,
                                    selectedCategory = selectedSearchCategory,
                                    onCategoryChange = viewModel::onSearchCategorySelected,
                                    onQueryChange = viewModel::onSearchQueryChange,
                                    onSubmitSearch = viewModel::submitSearch,
                                    onClearSearch = viewModel::clearSearch,
                                    onDeleteHistory = viewModel::deleteSearchHistoryItem,
                                    onClearHistory = viewModel::clearSearchHistory,
                                    onPlayTrack = { track, _ ->
                                        viewModel.playFromSearch(track)
                                    },
                                    onOpenCollection = { card ->
                                        viewModel.openCollectionDetail(card)
                                        navController.navigate(
                                            CollectionDetailRoute(card.id, card.type.name)
                                        ) { launchSingleTop = true }
                                    },
                                    onToggleLike = likeWithHaptic,
                                    onAddToQueue = queueWithHaptic,
                                    onPlayNext = viewModel::addNext,
                                    onStartRadio = viewModel::startSongRadio,
                                    onArtistRadio = { track -> viewModel.startArtistRadio(track.artist) },
                                    savedPlaylists = savedPlaylists,
                                    onAddToPlaylist = viewModel::addTrackToPlaylist,
                                    onCreatePlaylistWithTrack = { title, track -> viewModel.createPlaylist(title, initialTracks = listOf(track)) },
                                    sleepTimerMinutes = userSettings.sleepTimerMinutes,
                                    onSetSleepTimer = viewModel::setSleepTimerMinutes,
                                    bottomContentPadding = listBottomPad,
                                    browseCoverUrls = remember(homeState, recentlyPlayed, likedTracks) {
                                        buildList {
                                            (homeState as? UiState.Success)?.data
                                                ?.flatMap { it.items }
                                                ?.mapNotNull { it.thumbnailUrl.takeIf(String::isNotBlank) }
                                                ?.forEach { add(it) }
                                            recentlyPlayed.mapNotNull { it.thumbnailUrl.takeIf(String::isNotBlank) }.forEach { add(it) }
                                            likedTracks.mapNotNull { it.thumbnailUrl.takeIf(String::isNotBlank) }.forEach { add(it) }
                                        }.distinct()
                                    },
                                    featuredVisualCards = remember(homeState) {
                                        (homeState as? UiState.Success)?.data
                                            ?.flatMap { it.items }
                                            ?.filter { it.thumbnailUrl.isNotBlank() }
                                            ?.distinctBy { it.id }
                                            ?.take(10)
                                            .orEmpty()
                                    },
                                    isPlayerExpanded = isPlayerExpanded,
                                    userName = userSettings.userName,
                                    onOpenSettings = { navController.navigate(SettingsRoute.Main) },
                                )
                                                            }
                            }

                            composable<LibraryRoute> {
                                ProvideNavScope {
                                LibraryScreen(
                                    likedTracks = likedTracks,
                                    recentlyPlayed = recentlyPlayed,
                                    likedIds = likedIds,
                                    playbackState = playbackState,
                                    onPlayQueue = { tracks, startIdx, shuffle ->
                                        viewModel.playQueue(tracks, startIdx, shuffle)
                                    },
                                    onToggleLike = likeWithHaptic,
                                    onAddToQueue = queueWithHaptic,
                                    onPlayNext = viewModel::addNext,
                                    bottomContentPadding = listBottomPad,
                                    userName = userSettings.userName,
                                    onOpenSettings = { navController.navigate(SettingsRoute.Main) },
                                    onOpenStats = { navController.navigate(SettingsRoute.Stats) },
                                    onImportPlaylist = viewModel::importPlaylist,
                                    savedPlaylists = savedPlaylists,
                                    onOpenPlaylist = { playlist ->
                                        val id = "local:" + playlist.id
                                        viewModel.openCollectionById(id, BrowseItemType.PLAYLIST)
                                        navController.navigate(CollectionDetailRoute(id, BrowseItemType.PLAYLIST.name)) { launchSingleTop = true }
                                    },
                                    onDeletePlaylist = { playlist -> viewModel.deleteSavedPlaylist(playlist.id) },
                                    downloadedTracks = downloadsMap.values.map { it.toTrackItem() },
                                    onRemoveDownload = viewModel::removeDownload,
                                    isNetworkOffline = isNetworkOffline,
                                    openOfflineCategory = openOfflineLibrary,
                                    onConsumedOpenOffline = { openOfflineLibrary = false },
                                    artistPhoto = viewModel::artistPhoto,
                                    onNewPlaylist = { navController.navigate(CreateRoute) },
                                    smartPlaylists = viewModel.smartPlaylists.collectAsStateWithLifecycle().value,
                                    openLikedCategory = openLikedLibrary,
                                    onConsumedOpenLiked = { openLikedLibrary = false },
                                    onOpenArtist = { name ->
                                        viewModel.openArtistByName(name) { id -> openBrowsePage(id, BrowseItemType.ARTIST) }
                                    }
                                )
                                                            }
                            }

                            composable<SettingsRoute.Main> {
                                SettingsScreen(
                                    userName = userSettings.userName,
                                    onRenameUser = { newName ->
                                        viewModel.updateSettings {
                                            it.copy(userName = newName.trim().ifEmpty { "Listener" }, hasCompletedOnboarding = true)
                                        }
                                    },
                                    updateSnapshot = updateSnapshot,
                                    onCheckForUpdates = { updateManager.checkForUpdatesAsync(manual = true) },
                                    onNavigateToSubscreen = { route -> navController.navigate(route) },
                                    onBack = { navController.popBackStack() },
                                    bottomContentPadding = listBottomPad,
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings
                                )
                            }

                            composable<SettingsRoute.Connections> {
                                com.example.ui.settings.ConnectionsSettingsScreen(
                                    onBack = { navController.popBackStack() },
                                    onSpotifySyncNow = { viewModel.syncSpotifyLibrary() },
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onYouTubeSyncNow = { viewModel.syncYouTubeNow() }
                                )
                            }

                            composable<SettingsRoute.Appearance> {
                                AppearanceSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Playback> {
                                PlaybackSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    audioQuality = audioQuality,
                                    onSelectAudioQuality = viewModel::setAudioQuality,
                                    activeFormat = playbackState.activeFormatBadge,
                                    onOpenSoundEq = { navController.navigate(SettingsRoute.SoundEq) },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.SoundEq> {
                                SoundEqSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Lyrics> {
                                LyricsSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Library> {
                                LibrarySettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onImportPlaylist = viewModel::importPlaylist,
                                    onExportBackupJson = viewModel::exportBackupJson,
                                    onImportBackupJson = viewModel::importBackupJson,
                                    likedTracks = viewModel.likedTracks.collectAsStateWithLifecycle().value,
                                    playlists = viewModel.savedPlaylists.collectAsStateWithLifecycle().value,
                                    onRemoveDuplicates = viewModel::removeDuplicates,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Integrations> {
                                IntegrationsSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onOpenEntryExperiences = { mode -> previewEntryExperienceMode = mode },
                                    onSwitchToGuestLogout = { viewModel.switchToGuestMode(appContext) },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Experimental> {
                                ExperimentalSettingsScreen(
                                    settings = userSettings,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.About> {
                                AboutSettingsScreen(
                                    playbackState = playbackState,
                                    settings = userSettings,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Updates> {
                                UpdatesSettingsScreen(
                                    snapshot = updateSnapshot,
                                    onCheckForUpdates = { updateManager.checkForUpdatesAsync(manual = true) },
                                    onToggleAutoCheck = { enabled -> updateManager.setAutoCheckEnabled(enabled) },
                                    onDownload = { rel -> updateManager.startDownload(rel) },
                                    onCancelDownload = { updateManager.cancelDownload() },
                                    onInstall = { updateManager.installVerifiedUpdate() },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SettingsRoute.Stats> {
                                val playedTracks by viewModel.statsTracks.collectAsStateWithLifecycle()
                                val statsPeriod by viewModel.statsPeriod.collectAsStateWithLifecycle()
                                val insights by viewModel.listeningInsights.collectAsStateWithLifecycle()
                                StatsScreen(
                                    insights = insights,
                                    playedTracks = playedTracks,
                                    period = statsPeriod,
                                    onPeriodChange = viewModel::setStatsPeriod,
                                    likedCount = likedTracks.size,
                                    playlistCount = savedPlaylists.size,
                                    downloadCount = downloadsMap.size,
                                    onPlayTrack = { track, queue ->
                                        val idx = queue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
                                        viewModel.playQueue(queue, idx)
                                    },
                                    onPlayArtist = viewModel::startArtistRadio,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<CollectionDetailRoute> { entry ->
                                ProvideNavScope {
                                val detailState by viewModel.detailState.collectAsStateWithLifecycle()
                                val route = entry.toRoute<CollectionDetailRoute>()
                                val type = runCatching {
                                    BrowseItemType.valueOf(route.typeName)
                                }.getOrDefault(BrowseItemType.PLAYLIST)

                                DetailScreen(
                                    motionArtwork = userSettings.motionArtwork,
                                    albumStyle = com.example.ui.screens.AlbumScreenStyle.from(userSettings),
                                    onSaveToLibrary = { title, tracks -> viewModel.createPlaylist(title, initialTracks = tracks) },
                                    detailState = detailState,
                                    playbackState = playbackState,
                                    likedIds = likedIds,
                                    onBack = {
                                        if (navController.currentBackStackEntry == entry) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onRetry = { viewModel.openCollectionById(route.browseId, type) },
                                    onRemoveFromPlaylist = if (viewModel.isEditablePlaylist(route.browseId)) {
                                        { track -> viewModel.removeFromSavedPlaylist(route.browseId, track) }
                                    } else null,
                                    onPlayQueue = { tracks, startIdx, shuffle ->
                                        val detail = (detailState as? UiState.Success)?.data
                                        val isAlbum = detail?.type == BrowseItemType.ALBUM
                                        val label = detail?.title?.takeIf { it.isNotBlank() }
                                            ?: tracks.getOrNull(startIdx)?.album?.takeIf { it.isNotBlank() }
                                        viewModel.playQueue(
                                            tracks,
                                            startIdx,
                                            shuffle,
                                            sourceLabel = label,
                                            fromAlbum = isAlbum
                                        )
                                    },
                                    onToggleLike = likeWithHaptic,
                                    onAddToQueue = queueWithHaptic,
                                    onPlayNext = viewModel::addNext,
                                    onStartRadio = viewModel::startSongRadio,
                                    onArtistRadio = { track -> viewModel.startArtistRadio(track.artist) },
                                    onOpenCollection = { card ->
                                        viewModel.openCollectionDetail(card)
                                        navController.navigate(
                                            CollectionDetailRoute(card.id, card.type.name)
                                        ) { launchSingleTop = true }
                                    },
                                    savedPlaylists = savedPlaylists,
                                    onAddToPlaylist = viewModel::addTrackToPlaylist,
                                    onCreatePlaylistWithTrack = { title, track -> viewModel.createPlaylist(title, initialTracks = listOf(track)) },
                                    sleepTimerMinutes = userSettings.sleepTimerMinutes,
                                    onSetSleepTimer = viewModel::setSleepTimerMinutes,
                                    bottomContentPadding = listBottomPad
                                )
                                                            }
                            }
                        }
                        }
                        // content scrolling up fades out under the clock and battery instead of running through them
                        if (currentDestination?.route?.contains("CollectionDetailRoute") != true) {
                            val pageColor = MaterialTheme.colorScheme.background
                            Box(
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp)
                                    .background(
                                        androidx.compose.ui.graphics.Brush.verticalGradient(
                                            0f to pageColor, 0.7f to pageColor.copy(alpha = 0.85f), 1f to pageColor.copy(alpha = 0f)
                                        )
                                    )
                            )
                        }

                        if (useNavigationRail && hasActiveTrack) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onExpand = { viewModel.setPlayerExpanded(true) },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                            )
                        }
                    }
                }
            }
            }
            // Glass dock: the mini player and the tab bar in ONE translucent container (phones only).
            // Sits in the glass scene (above the screen) so the glass can refract the content behind it.
            AnimatedVisibility(
                visible = !useNavigationRail && !userSettings.hideNavigationTabs && !inSettings,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(animationSpec = tween(320)) { it } + fadeIn(tween(320)),
                exit = slideOutVertically(animationSpec = tween(260)) { it } + fadeOut(tween(200))
            ) {
                val tabItems = remember(navItems) {
                    listOf<Any>(DiscoverRoute, LibraryRoute, SearchRoute)
                        .mapNotNull { route -> navItems.firstOrNull { it.route == route } }
                }
                val glassItems = tabItems.map { item ->
                    GlassNavItem(
                        label = stringResource(item.labelRes),
                        icon = item.unselectedIcon,
                        selectedIcon = item.selectedIcon,
                        testTag = item.testTag
                    )
                }
                val selectedNav = tabItems.indexOfFirst { item ->
                    when (item.route) {
                        DiscoverRoute -> currentDestination?.hasRoute<DiscoverRoute>() == true
                        LibraryRoute -> currentDestination?.hasRoute<LibraryRoute>() == true ||
                            currentDestination?.hasRoute<CreateRoute>() == true
                        CreateRoute -> currentDestination?.hasRoute<CreateRoute>() == true
                        SearchRoute -> currentDestination?.hasRoute<SearchRoute>() == true
                        else -> false
                    }
                }
                // The navbar dock (tabs + mini player) keeps the system-font type scale it was designed with,
                // so the screens can move to Plus Jakarta Sans without changing the navbar.
                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme,
                    typography = com.example.ui.theme.getLegacyTypography(userSettings.useBoldFonts),
                    shapes = MaterialTheme.shapes
                ) {
                  com.example.ui.components.GlassFreezeProvider(navBarScrollState) {
                    LiquidGlassDock(
                        items = glassItems,
                        selectedIndex = selectedNav,
                        onSelect = { index -> navigateTopLevel(tabItems[index].route) },
                        showMiniPlayer = hasActiveTrack,
                        hazeState = hazeState,
                        isNavBarVisible = navBarScrollState.isVisible,
                        onSwipeUp = { if (hasActiveTrack) viewModel.setPlayerExpanded(true) }
                    ) { compact ->
                        // Pop-up entrance: springs up from the bottom edge with a little overshoot
                        val pop by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = if (miniReady) 1f else 0f,
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                            label = "miniPlayerPop"
                        )
                        Box(
                            Modifier.graphicsLayer {
                                scaleX = 0.82f + 0.18f * pop
                                scaleY = 0.82f + 0.18f * pop
                                alpha = pop.coerceIn(0f, 1f)
                                translationY = (1f - pop) * 28.dp.toPx()
                            }
                        ) {
                        LiquidGlassMiniPlayer(
                            playbackState = playbackState,
                            hazeState = hazeState,
                            onExpand = { viewModel.setPlayerExpanded(true) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSkipNext = viewModel::skipNext,
                            onSkipPrevious = viewModel::skipPrevious,
                            onOpenLyrics = { viewModel.setPlayerExpanded(true, openLyrics = true) },
                            onSwipeDown = viewModel::pauseIfPlaying,
                            livePlayback = viewModel.playbackState,
                            onSeek = viewModel::seekTo,
                            compact = compact
                        )
                        }
                    }
                  }
                }
            }

            // Settings hides the tab bar, but the mini player stays: it floats on its own above the system bar so the
            // current song can still be paused, skipped or expanded while changing settings.
            AnimatedVisibility(
                visible = !useNavigationRail && !userSettings.hideNavigationTabs && inSettings && hasActiveTrack,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(animationSpec = tween(320)) { it } + fadeIn(tween(320)),
                exit = slideOutVertically(animationSpec = tween(260)) { it } + fadeOut(tween(200))
            ) {
                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme,
                    typography = com.example.ui.theme.getLegacyTypography(userSettings.useBoldFonts),
                    shapes = MaterialTheme.shapes
                ) {
                    com.example.ui.components.GlassFreezeProvider(navBarScrollState) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)
                        ) {
                            LiquidGlassMiniPlayer(
                                playbackState = playbackState,
                                hazeState = hazeState,
                                onExpand = { viewModel.setPlayerExpanded(true) },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                onSkipPrevious = viewModel::skipPrevious,
                                onOpenLyrics = { viewModel.setPlayerExpanded(true, openLyrics = true) },
                                onSwipeDown = viewModel::pauseIfPlaying,
                                livePlayback = viewModel.playbackState,
                                onSeek = viewModel::seekTo,
                                compact = { 0f }
                            )
                        }
                    }
                }
            }

            // Material 3 Create Playlist Modal (triggered from Navbar "+ Create")
            if (showCreatePlaylistDialog) {
                var playlistName by rememberSaveable { mutableStateOf("") }
                var playlistDesc by rememberSaveable { mutableStateOf("") }
                var includeCurrentTrack by rememberSaveable { mutableStateOf(playbackState.currentTrack != null) }

                AlertDialog(
                    onDismissRequest = { showCreatePlaylistDialog = false },
                    shape = RoundedCornerShape(28.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    title = {
                        Text(
                            text = "Create Playlist",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = playlistName,
                                onValueChange = { playlistName = it },
                                label = { Text("Playlist name") },
                                placeholder = { Text("Late Night Mix") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = playlistDesc,
                                onValueChange = { playlistDesc = it },
                                label = { Text("Description (optional)") },
                                placeholder = { Text("Vibes & favourites") },
                                maxLines = 2,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            playbackState.currentTrack?.let { current ->
                                Surface(
                                    onClick = { includeCurrentTrack = !includeCurrentTrack },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (includeCurrentTrack) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (includeCurrentTrack) {
                                            "✓ Including \"${current.title}\""
                                        } else {
                                            "+ Tap to include \"${current.title}\""
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val tracks = if (includeCurrentTrack && playbackState.currentTrack != null) {
                                    playbackState.currentTrack?.let { listOf(it) } ?: emptyList()
                                } else {
                                    emptyList()
                                }
                                viewModel.createPlaylist(
                                    title = playlistName.ifBlank { "My Playlist" },
                                    description = playlistDesc,
                                    initialTracks = tracks
                                )
                                showCreatePlaylistDialog = false
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text("Create")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCreatePlaylistDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            // Full-screen expandable Studio Now Playing Sheet
            } // end LocalSheetOccluded provider for background content & mini player
            AnimatedVisibility(
                visible = isPlayerExpanded && hasActiveTrack,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = spring(stiffness = Spring.StiffnessMedium)
                ) + fadeOut()
            ) {
                val liveTrack = playbackState.currentTrack
                val playingSourceLabel by viewModel.playingSourceLabel.collectAsStateWithLifecycle()
                val playingFromAlbum by viewModel.playingFromAlbum.collectAsStateWithLifecycle()
                androidx.compose.runtime.CompositionLocalProvider(
                    com.example.ui.components.LocalTrackNavigation provides com.example.ui.components.TrackNavigation(
                        openAlbum = { t ->
                            viewModel.openAlbumOf(t) { id -> openBrowsePage(id, BrowseItemType.ALBUM) }
                        },
                        openArtist = { t ->
                            viewModel.openArtistByName(t.artist, t.artistBrowseId) { id -> openBrowsePage(id, BrowseItemType.ARTIST) }
                        }
                    )
                ) {
                NowPlayingSheet(
                    playbackState = playbackState,
                    livePlayback = viewModel.playbackState,
                    playingSourceLabel = playingSourceLabel,
                    isPlayingFromAlbum = playingFromAlbum,
                    isLiked = liveTrack != null && liveTrack.videoId in likedIds,
                    onCollapse = { viewModel.setPlayerExpanded(false) },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSeekTo = viewModel::seekTo,
                    onSkipNext = viewModel::skipNext,
                    onSkipPrevious = viewModel::skipPrevious,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleLike = likeWithHaptic,
                    onMoreLikeThis = viewModel::moreLikeCurrent,
                    onArtistRadio = { track -> viewModel.startArtistRadio(track.artist) },
                    onSelectQueueIndex = viewModel::skipToQueueIndex,
                    onRemoveQueueIndex = viewModel::removeFromQueue,
                    onMoveQueueItem = viewModel::moveInQueue,
                    onClearQueue = viewModel::clearUpNext,
                    downloaded = downloadsMap.containsKey(liveTrack?.videoId),
                    downloadProgress = downloadProgressMap[liveTrack?.videoId],
                    onDownload = { liveTrack?.let(viewModel::downloadTrack) },
                    onRemoveDownload = { liveTrack?.let(viewModel::removeDownload) },
                    savedPlaylists = savedPlaylists,
                    onAddToPlaylist = viewModel::addTrackToPlaylist,
                    onCreatePlaylistWithTrack = { title, track -> viewModel.createPlaylist(title, initialTracks = listOf(track)) },
                    onSetSleepTimer = viewModel::setSleepTimerMinutes,
                    onSetTrackEqPreset = viewModel::setTrackEqPreset,
                    onSaveQueueAsPlaylist = { title, tracks ->
                        viewModel.createPlaylist(title, initialTracks = tracks)
                    },
                    onRetryStream = viewModel::retryCurrentTrack,
                    userSettings = userSettings,
                    openToLyrics = openPlayerToLyrics,
                    onConsumedOpenToLyrics = viewModel::consumeOpenPlayerToLyrics,
                    onUpdateSettings = viewModel::updateSettings,
                    onOpenLyricsSettings = {
                        viewModel.setPlayerExpanded(false)
                        navController.navigate(SettingsRoute.Lyrics)
                    },
                    onOpenSoundEq = {
                        viewModel.setPlayerExpanded(false)
                        navController.navigate(SettingsRoute.SoundEq)
                    }
                )
                }
            }

            // Cinematic Mode (Beta) overlay triggered by double-tapping the profile icon
            AnimatedVisibility(
                visible = showCinematicMode,
                enter = fadeIn(tween(240)) + androidx.compose.animation.scaleIn(initialScale = 0.94f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + androidx.compose.animation.scaleOut(targetScale = 0.96f),
                modifier = Modifier.zIndex(90f)
            ) {
                com.example.ui.screens.CinematicModeScreen(
                    likedTracks = likedTracks,
                    playbackState = playbackState,
                    livePlayback = viewModel.playbackState,
                    onClose = { showCinematicMode = false },
                    onPlayTrackFromLiked = { idx, shuffle ->
                        viewModel.playQueue(likedTracks, idx, shuffle)
                    },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSeekTo = viewModel::seekTo,
                    onToggleLike = likeWithHaptic,
                    motionArtworkEnabled = userSettings.motionArtwork,
                    spotifyCanvasEnabled = userSettings.spotifyCanvas
                )
            }

            // Clean normal Material 3 launch intro using the app's SVG vector logo.
            var showIntroSplash by remember { mutableStateOf(true) }
            val introScale = remember { androidx.compose.animation.core.Animatable(0.90f) }
            val introAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(Unit) {
                launch {
                    introAlpha.animateTo(1f, androidx.compose.animation.core.tween(260))
                }
                introScale.animateTo(
                    1f,
                    androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    )
                )
                kotlinx.coroutines.delay(380L)
                introAlpha.animateTo(0f, androidx.compose.animation.core.tween(260))
                showIntroSplash = false
            }
            if (showIntroSplash) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = introAlpha.value))
                        .zIndex(99f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.graphicsLayer {
                            alpha = introAlpha.value
                            scaleX = introScale.value
                            scaleY = introScale.value
                        }
                    ) {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(88.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                androidx.compose.material3.Icon(
                                    painter = androidx.compose.ui.res.painterResource(com.example.R.drawable.ic_mixtape_mark_white),
                                    contentDescription = "Mixtape",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(48.dp)
                                )
                            }
                        }
                        androidx.compose.material3.Text(
                            text = "Mixtape",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            // never over the intro, sign-up, the full player or cinematic mode
            com.example.ui.components.StarRepoPrompt(
                allowed = !showIntroSplash && previewEntryExperienceMode == null && !onboardingNeeded &&
                    !isPlayerActuallyVisible && !showCinematicMode,
                modifier = Modifier.zIndex(80f)
            )

            if (previewEntryExperienceMode != null || onboardingNeeded) {
                fun finish(guest: Boolean) {
                    previewEntryExperienceMode = null
                    viewModel.updateSettings {
                        it.copy(
                            userName = it.userName.ifBlank { if (guest) "Guest" else "Listener" },
                            hasCompletedOnboarding = true,
                            isGuestMode = guest,
                            suppressLoginPrompt = true
                        )
                    }
                }
                com.example.ui.screens.EntryScreen(
                    onSignedIn = { finish(guest = false) },
                    onGuest = { finish(guest = true) },
                    onImportBackupJson = viewModel::importBackupJson,
                    onRestored = { finish(guest = true) },
                    onOpenDownloads = {
                        finish(guest = true)
                        openOfflineLibrary = true
                        navigateTopLevel(LibraryRoute)
                    },
                    onDismiss = if (previewEntryExperienceMode != null) ({ previewEntryExperienceMode = null }) else null
                )
            }
            val entryModeToShow = previewEntryExperienceMode ?: if (onboardingNeeded) "entry" else null
            val activePopupRelease = updateSnapshot.popupRelease
            // New listener: ask for their name once the entry screen is done (animated in and out; not over an update popup)
            val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()
            com.example.ui.components.NamePopup(
                visible = shouldAskForName(
                    settingsLoaded = settingsLoaded,
                    entryFinished = entryFinished && entryModeToShow == null,
                    hasAskedForName = userSettings.hasAskedForName,
                    userName = userSettings.userName
                ) && activePopupRelease == null,
                title = "What should we call you?",
                message = "Your name shows up in your greeting on Home. You can change it any time in Settings.",
                initialName = "",
                confirmLabel = "Continue",
                dismissLabel = "Skip",
                onConfirm = { name ->
                    viewModel.updateSettings { it.copy(userName = name, hasAskedForName = true) }
                },
                onDismiss = { viewModel.updateSettings { it.copy(hasAskedForName = true) } },
                fieldTag = "name_prompt_field"
            )
            // YouTube Music sign-in popup: once per launch until signed in or "Don't show again"
            val ytSession = remember { com.example.account.YouTubeAccountSession.get(appContext) }
            val ytState by ytSession.state.collectAsStateWithLifecycle()
            val promptPrefs = remember { appContext.getSharedPreferences("home_prefs", android.content.Context.MODE_PRIVATE) }
            var ytPromptDone by rememberSaveable { mutableStateOf(promptPrefs.getBoolean("yt_signin_dismissed_forever", false)) }
            var showYtLogin by remember { mutableStateOf(false) }
            fun closeYtPrompt(forever: Boolean) {
                ytPromptDone = true
                if (forever) promptPrefs.edit().putBoolean("yt_signin_dismissed_forever", true).apply()
            }
            if (!ytPromptDone && !ytState.signedIn && settingsLoaded && entryFinished && entryModeToShow == null &&
                userSettings.hasAskedForName && !showStartupRationale && activePopupRelease == null
            ) {
                com.example.ui.components.YtLoginPrompt(
                    onLogin = { closeYtPrompt(it); showYtLogin = true },
                    onDismiss = { closeYtPrompt(it) }
                )
            }
            if (showYtLogin) {
                com.example.ui.screens.YouTubeLoginDialog(
                    onDismiss = { showYtLogin = false },
                    onSignedIn = { cookie -> if (ytSession.signIn(cookie)) showYtLogin = false }
                )
            }
            if (activePopupRelease != null && entryModeToShow == null) {
                com.example.ui.components.UpdateDialog(
                    currentVersion = updateSnapshot.currentVersion,
                    release = activePopupRelease,
                    state = updateSnapshot.state,
                    onDownload = { rel -> updateManager.startDownload(rel) },
                    onCancelDownload = { updateManager.cancelDownload() },
                    onInstall = { updateManager.installVerifiedUpdate() },
                    onDismiss = { updateManager.dismissPopup(activePopupRelease.versionName) }
                )
            }

            // One-time M3 animated & static JP/CN avatar update pop-up
            val avatarCtx = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(Unit) { com.example.ui.components.AvatarPreferences.ensureLoaded(avatarCtx) }
            val currentAvatarId by com.example.ui.components.AvatarPreferences.selectedAvatarId.collectAsStateWithLifecycle()
            val currentBorderId by com.example.ui.components.AvatarPreferences.selectedBorderId.collectAsStateWithLifecycle()
            var showAvatarPromo by remember {
                mutableStateOf(!com.example.ui.components.AvatarPreferences.hasSeenPromo(avatarCtx))
            }
            if (showAvatarPromo && entryModeToShow == null && activePopupRelease == null && !showStartupRationale && userSettings.hasAskedForName) {
                com.example.ui.components.AvatarUpdateDialog(
                    currentAvatarId = currentAvatarId,
                    currentBorderId = currentBorderId,
                    isPromo = true,
                    onSelectAvatar = { id ->
                        com.example.ui.components.AvatarPreferences.selectAvatar(avatarCtx, id)
                        com.example.ui.components.AvatarPreferences.markPromoSeen(avatarCtx)
                        showAvatarPromo = false
                    },
                    onSelectBorder = { borderId ->
                        com.example.ui.components.AvatarPreferences.selectBorder(avatarCtx, borderId)
                    },
                    onDismiss = {
                        com.example.ui.components.AvatarPreferences.markPromoSeen(avatarCtx)
                        showAvatarPromo = false
                    }
                )
            }
        }
    }
    } // end LocalOnOpenCinematicMode
}

private fun tabRank(d: androidx.navigation.NavDestination): Int = when {
    d.hasRoute<DiscoverRoute>() -> 0
    d.hasRoute<LibraryRoute>() -> 1
    d.hasRoute<SearchRoute>() -> 2
    else -> -1
}
