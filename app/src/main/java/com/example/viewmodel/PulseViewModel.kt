package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioQualityProfile
import com.example.net.hasUsableNetwork
import com.example.player.runCatchingCancellable
import com.example.data.innertube.InnerTubeRepository
import com.example.data.local.CachedTrackEntity
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import com.example.data.model.MoodFilter
import com.example.data.model.PlaybackState
import com.example.data.model.SearchResultsBundle
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.data.model.UserSettings
import com.example.audio.eq.eqRouting
import com.example.data.model.toTrackItem
import com.example.data.stats.toPlayedTracks
import com.example.data.sync.YtLibrarySync
import com.example.data.sync.YtSyncQueue
import com.example.data.recommend.firstArtistOf
import com.example.data.playlist.PlaylistStore
import com.example.data.playlist.SavedPlaylist
import com.example.queue.toQueueItem
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

class PulseViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = com.example.player.PulseServices.preferences(application)
    private val repository = com.example.player.PulseServices.repository(application)
    // App-wide: keeps playing / advancing / answering the notification after the screen is closed.
    private val playerController = com.example.player.PulseServices.playerController(application)

    val playlistImportService = com.example.data.playlist.PlaylistImportService(repository).apply {
        signedInTracks = { id ->
            val app = getApplication<android.app.Application>()
            if (id == "liked") com.example.canvas.CanvasServices.spotifyLikedTracks(app)
            else com.example.canvas.CanvasServices.spotifyPlaylistTracks(app, id)
        }
    }
    private val playlistStore = PlaylistStore(application)

    /** Spotify imports run one after another so they never trip the rate limit together. */
    private val spotifyImportLock = kotlinx.coroutines.sync.Mutex()
    private var spotifySyncJob: kotlinx.coroutines.Job? = null

    init {
        playlistImportService.knownMatch = { title, artist ->
            playlistStore.playlists.value.asSequence()
                .filter { it.source == "Spotify" }
                .flatMap { it.tracks.asSequence() }
                .firstOrNull { it.title == title && it.artist == artist }
                ?.toTrackItem()
        }
    }

    private val spotifySyncPrefs
        get() = getApplication<android.app.Application>()
            .getSharedPreferences("spotify_sync", android.content.Context.MODE_PRIVATE)

    /** Runs by itself once signed in: silent, and at most once every [SPOTIFY_AUTO_SYNC_MS] after a full success. */
    fun autoSyncSpotifyLibrary() {
        val since = System.currentTimeMillis() - spotifySyncPrefs.getLong("last_success", 0L)
        if (since in 0 until SPOTIFY_AUTO_SYNC_MS) return
        syncSpotifyLibrary(quiet = true)
    }

    /** After signing out, the next sign-in syncs straight away. */
    fun resetSpotifySync() = spotifySyncPrefs.edit().remove("last_success").apply()

    /**
     * Liked Songs, then every playlist, one at a time. A second call while one runs does nothing. [quiet] shows no
     * messages at all; otherwise there is a single summary at the end, not one per playlist.
     */
    fun syncSpotifyLibrary(quiet: Boolean = false) {
        if (spotifySyncJob?.isActive == true) {
            if (!quiet) showSnackbar("Spotify sync is already running")
            return
        }
        spotifySyncJob = viewModelScope.launch {
            val app = getApplication<android.app.Application>()
            var saved = 0
            var failed = 0
            suspend fun sync(url: String) {
                importPlaylist(url, quiet = true) { if (it.isSuccess) saved++ else failed++ }?.join()
            }
            if (!quiet) showSnackbar("Syncing your Spotify library")
            // finish Liked Songs before listing playlists, so the two requests don't get each other throttled
            sync("https://open.spotify.com/collection/tracks")
            val playlists = com.example.canvas.CanvasServices.spotifyPlaylists(app)
            if (playlists == null) {
                val why = com.example.canvas.CanvasServices.spotifyLibraryError() ?: "try again in a few minutes"
                SafeLog.i("SpotifySync", "Couldn't list playlists: $why")
                if (!quiet) showSnackbar("Couldn't list your Spotify playlists: $why")
                return@launch
            }
            SafeLog.i("SpotifySync", "Found ${playlists.size} Spotify playlists")
            for ((_, id) in playlists) sync("https://open.spotify.com/playlist/$id")
            if (failed == 0) spotifySyncPrefs.edit().putLong("last_success", System.currentTimeMillis()).apply()
            if (!quiet) showSnackbar(
                if (failed == 0) "Spotify sync done: $saved playlists updated"
                else "Spotify sync: $saved updated, $failed couldn't be read"
            )
        }
    }

    /** Imported playlists, shown in Library > Playlists. */
    val savedPlaylists: StateFlow<List<SavedPlaylist>> = playlistStore.playlists

    val queueRepository = com.example.queue.QueueRepository(application)
    val queueManager = com.example.queue.QueueManager(queueRepository, playerController)
    val queueViewModel = com.example.queue.QueueViewModel(queueRepository, queueManager)

    val playbackState: StateFlow<PlaybackState> = playerController.playbackState

    val likedTracks: StateFlow<List<TrackItem>> = repository.observeLikedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentlyPlayed: StateFlow<List<CachedTrackEntity>> = repository.observeRecentlyPlayed()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playedTracks: StateFlow<List<CachedTrackEntity>> = repository.observePlayedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _statsPeriod = MutableStateFlow(com.example.data.stats.StatsPeriod.ALL)
    val statsPeriod: StateFlow<com.example.data.stats.StatsPeriod> = _statsPeriod.asStateFlow()
    fun setStatsPeriod(period: com.example.data.stats.StatsPeriod) { _statsPeriod.value = period }

    /** Days, streaks, sessions and the 12-week grid, from the whole listening history. Null before the first listen. */
    val listeningInsights: StateFlow<com.example.data.stats.ListeningInsights?> by lazy {
        repository.observeListensSince(0L)
            .map { listens ->
                com.example.data.stats.ListeningInsights.from(
                    listens.map {
                        com.example.data.stats.ListenPoint(it.videoId, it.title, it.artist, it.thumbnailUrl, it.listenedMs, it.listenedAt)
                    },
                    System.currentTimeMillis()
                )
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /** Playlists that fill themselves from play history and likes. */
    val smartPlaylists: StateFlow<List<com.example.data.playlist.SavedPlaylist>> =
        kotlinx.coroutines.flow.combine(playedTracks, repository.observeLikedEntities()) { played, liked ->
            com.example.data.playlist.SmartPlaylists.build(played, liked, System.currentTimeMillis())
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** What the Stats screen shows: lifetime play counts for All time, otherwise the listens inside the period. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val statsTracks: StateFlow<List<CachedTrackEntity>> = _statsPeriod.flatMapLatest { period ->
        if (period == com.example.data.stats.StatsPeriod.ALL) playedTracks
        else repository.observeListensSince(period.sinceMs(System.currentTimeMillis()))
            .map { it.toPlayedTracks() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Taps on the heart show at once; the database catches up behind it (and the override is dropped afterwards). */
    private val likeOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    val likedIds: StateFlow<Set<String>> = combine(repository.observeLikedIds(), likeOverrides) { stored, overrides ->
        if (overrides.isEmpty()) stored
        else {
            val merged = stored.toMutableSet()
            overrides.forEach { (id, liked) -> if (liked) merged.add(id) else merged.remove(id) }
            merged
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val searchHistory: StateFlow<List<String>> = repository.observeSearchHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val audioQuality: StateFlow<AudioQualityProfile> = repository.audioQuality
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioQualityProfile.HIGH)

    /**
     * [playbackState] without the 100 ms position tick. The app shell, lists and theme observe this one, so they only
     * recompose when something real changes (song, play/pause, queue...). Only the mini player and the Now Playing
     * sheet observe the live [playbackState].
     */
    val stablePlaybackState: StateFlow<com.example.data.model.PlaybackState> = playbackState
        .map { it.copy(positionMs = 0L) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.example.data.model.PlaybackState())

    /** null until DataStore has really answered, so the UI never acts on the *default* settings. */
    private val loadedSettings: StateFlow<UserSettings?> = preferences.userSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val userSettings: StateFlow<UserSettings> = loadedSettings
        .map { it ?: UserSettings() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    /** True once the saved settings were read from disk (used to hold the first frame instead of flashing defaults). */
    val settingsLoaded: StateFlow<Boolean> = loadedSettings
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * Show the SimpMusic Dual Entry Experience only on first launch before the user picks either
     * Spotify Canvas Login or No-Login Animated Artwork (Guest Mode), and never repeat once persisted.
     */
    val onboardingNeeded: StateFlow<Boolean> = loadedSettings
        .map { s ->
            s != null && !s.hasCompletedOnboarding && !s.isGuestMode && s.userName.isBlank()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _homeState = MutableStateFlow<UiState<List<HomeShelf>>>(UiState.Loading)
    val homeState: StateFlow<UiState<List<HomeShelf>>> = _homeState.asStateFlow()

    private val _isLoadingMoreHome = MutableStateFlow(false)
    val isLoadingMoreHome: StateFlow<Boolean> = _isLoadingMoreHome.asStateFlow()

    private val _hasMoreHome = MutableStateFlow(false)
    val hasMoreHome: StateFlow<Boolean> = _hasMoreHome.asStateFlow()

    /** YouTube Music style mood chips. "All" is the hidden "nothing selected" state. */
    val moodFilters: List<MoodFilter> = listOf(
        MoodFilter("All", ""),
        MoodFilter("Relax", "relaxing calm songs"),
        MoodFilter("Energize", "energetic upbeat songs"),
        MoodFilter("Workout", "workout gym songs"),
        MoodFilter("Commute", "driving commute songs"),
        MoodFilter("Focus", "focus study music"),
        MoodFilter("Party", "party hits songs"),
        MoodFilter("Romance", "romantic love songs"),
        MoodFilter("Sad", "sad emotional songs"),
        MoodFilter("Sleep", "sleep calm music")
    )

    private val _selectedMood = MutableStateFlow(moodFilters.first())
    val selectedMood: StateFlow<MoodFilter> = _selectedMood.asStateFlow()

    private val _moodTracksState = MutableStateFlow<UiState<List<TrackItem>>?>(null)
    val moodTracksState: StateFlow<UiState<List<TrackItem>>?> = _moodTracksState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions: StateFlow<List<String>> = _searchSuggestions.asStateFlow()
    /** Songs matching the half-typed query, shown under the suggestions (like YouTube Music) before the user submits. */
    private val _liveSongResults = MutableStateFlow<List<com.example.data.model.TrackItem>>(emptyList())
    val liveSongResults: StateFlow<List<com.example.data.model.TrackItem>> = _liveSongResults.asStateFlow()

    private val _selectedSearchCategory = MutableStateFlow(com.example.data.constants.SearchCategory.ALL)
    val selectedSearchCategory: StateFlow<com.example.data.constants.SearchCategory> = _selectedSearchCategory.asStateFlow()

    private val _searchState = MutableStateFlow<UiState<SearchResultsBundle>?>(null)
    val searchState: StateFlow<UiState<SearchResultsBundle>?> = _searchState.asStateFlow()

    private val _lyricsSearchMode = MutableStateFlow(false)
    val lyricsSearchMode: StateFlow<Boolean> = _lyricsSearchMode.asStateFlow()

    private val _lyricsSearchState =
        MutableStateFlow<UiState<List<com.example.lyrics.provider.LyricsLineSearchHit>>?>(null)
    val lyricsSearchState: StateFlow<UiState<List<com.example.lyrics.provider.LyricsLineSearchHit>>?> =
        _lyricsSearchState.asStateFlow()

    private val _detailState = MutableStateFlow<UiState<BrowseCollectionDetail>?>(null)
    val detailState: StateFlow<UiState<BrowseCollectionDetail>?> = _detailState.asStateFlow()

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _openPlayerToLyrics = MutableStateFlow(false)
    val openPlayerToLyrics: StateFlow<Boolean> = _openPlayerToLyrics.asStateFlow()

    private val _playingSourceLabel = MutableStateFlow<String?>(null)
    val playingSourceLabel: StateFlow<String?> = _playingSourceLabel.asStateFlow()

    private val _playingFromAlbum = MutableStateFlow(false)
    val playingFromAlbum: StateFlow<Boolean> = _playingFromAlbum.asStateFlow()

    private val _selectedVibe = MutableStateFlow("Balanced")
    val selectedVibe: StateFlow<String> = _selectedVibe.asStateFlow()
    val vibeOptions: List<String> = listOf("Balanced", "High Energy", "Late Night", "Acoustic", "Deep Focus")

    private val _isNetworkOffline = MutableStateFlow(false)
    val isNetworkOffline: StateFlow<Boolean> = _isNetworkOffline.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var lyricsSourceInitialised = false
    private var sessionRestoreRequested = false
    private var lastAppliedSettings: UserSettings? = null
    private var networkStatusCallback: android.net.ConnectivityManager.NetworkCallback? = null
    @Volatile private var offlineNoticeJob: Job? = null
    @Volatile private var slowLinkNow = false
    @Volatile private var lastSlowNoticeAt = 0L
    private var lastHomeRefreshAt = 0L
    private var homeHadTaste = false
    private var homeFeedCursor: InnerTubeRepository.HomeFeedCursor? = null
    private var loadMoreHomeJob: Job? = null
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private val searchCache by lazy { com.example.data.search.SearchResultCache(java.io.File(application.cacheDir, "search_results.json")) }
    private var lyricsSearchJob: Job? = null
    private var lyricsHitPlayJob: Job? = null
    private var moodJob: Job? = null
    private var detailJob: Job? = null

    /** "Sync with YouTube" is on AND an account is signed in. Switching accounts restarts the loops below (the account key is part of the flow). */
    private val ytSyncReady = combine(
        preferences.userSettings.map { it.syncYouTube }.distinctUntilChanged(),
        com.example.account.YouTubeAccountSession.get(application).state.map { if (it.signedIn) (it.email ?: it.handle ?: it.name ?: "") else null }.distinctUntilChanged()
    ) { on, account -> on && account != null }.distinctUntilChanged()

    /** Bumped by "Sync now": reads the YouTube liked songs again. */
    private val ytManualSync = MutableStateFlow(0)

    fun syncYouTubeNow() {
        ytManualSync.value++
        YtSyncQueue.wake()
        com.example.data.sync.YtPlaylistSync.wake()
        showSnackbar("Syncing with YouTube")
    }

    init {
        // Restore saved YouTube sign-in off the main thread so AndroidKeyStore decryption never delays frame 1.
        viewModelScope.launch(Dispatchers.IO) {
            com.example.account.YouTubeAccountSession.get(application)
        }
        // "Sync with YouTube": once it is on and an account is signed in, YouTube's liked songs are added to Liked.
        // A failed or partial read is retried with a growing pause and reported once (offline is not worth a message).
        viewModelScope.launch(Dispatchers.IO) {
            combine(ytSyncReady, ytManualSync) { ready, _ -> ready }.collectLatest { ready ->
                if (!ready) return@collectLatest
                val dao = com.example.data.local.PulseDatabase.getInstance(application).musicDao()
                var pause = 30_000L
                var told = false
                while (true) {
                    val r = YtLibrarySync.pullLikes(dao, YtSyncQueue.pendingLikes(application))
                    if (r.error is kotlinx.coroutines.CancellationException) throw r.error
                    if (r.added > 0) showSnackbar("Added ${r.added} liked songs from YouTube")
                    if (r.error == null) {
                        if (!r.complete) showSnackbar("Only part of your YouTube liked songs could be read")
                        break
                    }
                    if (!told && !YtSyncQueue.isTransient(r.error)) { told = true; showSnackbar("Couldn't read your YouTube liked songs") }
                    delay(pause); pause = (pause * 2).coerceAtMost(900_000L)
                }
            }
        }
        // Hearts and listens waiting to reach YouTube: survives restarts, retried after the network returns.
        viewModelScope.launch(Dispatchers.IO) { ytSyncReady.collectLatest { if (it) YtSyncQueue.run(application) } }
        // Playlists made here are mirrored to private YouTube Music playlists (debounced; a pass that changes nothing ends the loop).
        viewModelScope.launch(Dispatchers.IO) {
            var lastTold: String? = null
            var pause = 30_000L
            var retryJob: kotlinx.coroutines.Job? = null
            ytSyncReady.flatMapLatest { ready ->
                // Playlist edits, network recovery and the retry timer below all trigger a pass.
                if (ready) kotlinx.coroutines.flow.merge(playlistStore.playlists.debounce(2_000).map { }, com.example.data.sync.YtPlaylistSync.retry)
                else kotlinx.coroutines.flow.emptyFlow()
            }.collect {
                val r = try { com.example.data.sync.YtPlaylistSync.sync(application, playlistStore) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    com.example.data.sync.YtPlaylistSync.Report(0, 1, "YouTube playlist sync failed: ${e.message ?: e.javaClass.simpleName}")
                }
                if (r.error != null && r.error != lastTold) showSnackbar(r.error)
                lastTold = r.error
                retryJob?.cancel()
                if (r.failed > 0) {
                    retryJob = launch { delay(pause); com.example.data.sync.YtPlaylistSync.wake() }
                    pause = (pause * 2).coerceAtMost(900_000L)
                } else pause = 30_000L
            }
        }
        loadHomeFeed()
        observeNetworkStatus(application)
        observeSlowBuffering()
        // Turning "Cache liked songs" or "Cache top played" on caches liked + Top 25 most played songs (unmetered Wi-Fi).
        viewModelScope.launch {
            combine(
                preferences.userSettings.map { it.cacheLikedSongs }.distinctUntilChanged(),
                preferences.userSettings.map { it.cacheTopPlayedSongs }.distinctUntilChanged()
            ) { cacheLiked, cacheTop -> cacheLiked to cacheTop }.collect { (cacheLiked, cacheTop) ->
                if (!cacheLiked && !cacheTop) return@collect
                launch(Dispatchers.IO) {
                    if (cacheLiked) {
                        likedTracks.value.take(OFFLINE_LIKED_BATCH).forEach { runCatchingCancellable { playerController.cacheForOffline(it) } }
                    }
                    if (cacheTop) {
                        recentlyPlayed.value
                            .sortedByDescending { it.playCount }
                            .take(25)
                            .map { it.toTrackItem() }
                            .forEach { runCatchingCancellable { playerController.cacheForOffline(it) } }
                    }
                }
            }
        }
        // Per-song sound: swap the EQ preset whenever the playing song changes.
        viewModelScope.launch {
            combine(
                preferences.userSettings,
                playerController.playbackState.map { it.currentTrack?.videoId }.distinctUntilChanged()
            ) { settings, id -> settings to id }.collect { (settings, id) ->
                if (settings.trackEqPresets.isNotEmpty() || id != null) {
                    com.example.player.SoundEngine.update(soundConfigFor(settings, id))
                }
            }
        }
        // "Include local audio files": (re)scan MediaStore into the "On this device" playlist, or remove it
        viewModelScope.launch {
            var lastLocal: Boolean? = null
            preferences.userSettings.collect { s ->
                if (s.localSongsEnabled != lastLocal) {
                    lastLocal = s.localSongsEnabled
                    if (s.localSongsEnabled) {
                        playlistStore.upsertLocal(com.example.data.local.LocalMusic.scan(getApplication<Application>()))
                    } else if (playlistStore.get(com.example.data.local.LocalMusic.PLAYLIST_ID) != null) {
                        playlistStore.delete(com.example.data.local.LocalMusic.PLAYLIST_ID)
                    }
                }
            }
        }
        viewModelScope.launch {
            preferences.userSettings.collect { settings ->
                val prev = lastAppliedSettings
                lastAppliedSettings = settings

                if (playerController.preferredLyricsSource != settings.lyricsSource) {
                    val first = playerController.preferredLyricsSource
                    playerController.preferredLyricsSource = settings.lyricsSource
                    // Skip the very first emission (initial load); reload only on a real change.
                    if (lyricsSourceInitialised && first != settings.lyricsSource) playerController.reloadLyrics()
                }
                lyricsSourceInitialised = true
                playerController.autoplayEnabled = settings.autoplaySimilarSongs
                com.example.ui.components.AutoplaySwitch.enabled = settings.autoplaySimilarSongs
                com.example.ui.components.AutoplaySwitch.toggle = {
                    updateSettings { it.copy(autoplaySimilarSongs = !it.autoplaySimilarSongs) }
                }
                playerController.backgroundPlaybackEnabled = settings.backgroundPlayback
                // No longer user settings: always on (the old stored values are ignored).
                playerController.autoRetryOnNetwork = true
                playerController.resumeLastSession = settings.resumeLastSession
                if (!com.example.player.PlaybackTuning.resumeAfterInterruption) {
                    com.example.player.PlaybackTuning.persistResumeAfterInterruption(getApplication<Application>(), true)
                }
                // First settings emission: only now is it known whether "resume last song" is on
                if (!sessionRestoreRequested) {
                    sessionRestoreRequested = true
                    playerController.restoreLastSession()
                }
                playerController.shuffleUnplayedFirst = settings.shuffleUnplayedFirst
                playerController.autoClearPlayed = settings.autoClearPlayedTracks

                if (prev == null ||
                    prev.cacheLimitGb != settings.cacheLimitGb ||
                    prev.backgroundPlayback != settings.backgroundPlayback ||
                    prev.soundHiResOutput != settings.soundHiResOutput ||
                    prev.soundOriginalQuality != settings.soundOriginalQuality
                ) {
                    // Mirror what the service needs synchronously at its next start (cache size, background, float output)
                    com.example.player.PlaybackTuning.persist(
                        getApplication<Application>(),
                        settings.cacheLimitGb,
                        settings.backgroundPlayback,
                        settings.soundHiResOutput || settings.soundOriginalQuality
                    )
                }
                com.example.player.usb.UsbDirectConfig.apply {
                    enabled = settings.usbDirectOutput
                    bufferMs = normalizeBufferMs(settings.usbDirectBufferMs)
                    fixedVolume = settings.usbDirectFixedVolume
                    if (!enabled) report("Off")
                }
                if (prev == null ||
                    prev.equalizerEnabled != settings.equalizerEnabled ||
                    prev.equalizerPreset != settings.equalizerPreset ||
                    prev.autoEqEnabled != settings.autoEqEnabled ||
                    prev.autoEqProfile != settings.autoEqProfile ||
                    prev.autoEqStrength != settings.autoEqStrength ||
                    prev.customEqEnabled != settings.customEqEnabled ||
                    prev.customEq != settings.customEq ||
                    prev.eqDeviceProfiles != settings.eqDeviceProfiles ||
                    prev.eqAutoSwitch != settings.eqAutoSwitch ||
                    prev.eqManualOutput != settings.eqManualOutput ||
                    prev.soundPreampDb != settings.soundPreampDb ||
                    prev.soundPureDirect != settings.soundPureDirect ||
                    prev.soundStudioClarity != settings.soundStudioClarity ||
                    prev.soundClarityStrength != settings.soundClarityStrength ||
                    prev.soundBassPunch != settings.soundBassPunch ||
                    prev.soundOriginalQuality != settings.soundOriginalQuality ||
                    prev.soundPreferUsbDac != settings.soundPreferUsbDac ||
                    prev.bitPerfectDac != settings.bitPerfectDac ||
                    prev.skipSilence != settings.skipSilence ||
                    prev.trackEqPresets != settings.trackEqPresets
                ) {
                    // Sound engine: EQ / preamp / Pure Direct / Original quality / USB DAC / skip silence
                    com.example.player.SoundEngine.update(
                        soundConfigFor(settings, playbackState.value.currentTrack?.videoId)
                    )
                }
                val directMode = settings.soundOriginalQuality || settings.soundPureDirect || settings.bitPerfectDac
                val prevDirectMode = prev != null && (prev.soundOriginalQuality || prev.soundPureDirect || prev.bitPerfectDac)
                if (prev == null ||
                    prev.experimental != settings.experimental ||
                    prevDirectMode != directMode
                ) {
                    com.example.player.ExperimentalAudioEngine.update(
                        if (directMode) settings.experimental.copy(masterEnabled = false)
                        else settings.experimental
                    )
                }
                if (prev == null || prev.discordRichPresence != settings.discordRichPresence) {
                    com.example.integrations.discord.DiscordPresence.setEnabled(settings.discordRichPresence)
                }
                com.example.canvas.CanvasServices.spotifyLyricsEnabled = settings.spotifyLyrics
                if (prev == null ||
                    prev.playbackSpeed != settings.playbackSpeed ||
                    prev.playbackPitch != settings.playbackPitch
                ) {
                    playerController.setPlaybackSpeedAndPitch(settings.playbackSpeed, settings.playbackPitch)
                }
                if (prev == null ||
                    prevDirectMode != directMode ||
                    prev.crossfadeSeconds != settings.crossfadeSeconds ||
                    prev.audioNormalization != settings.audioNormalization ||
                    prev.inAppGlassVolume != settings.inAppGlassVolume ||
                    prev.djTransition != settings.djTransition ||
                    prev.loudnessTargetLufs != settings.loudnessTargetLufs ||
                    prev.crossfadeCurve != settings.crossfadeCurve ||
                    prev.skipIntrosOutros != settings.skipIntrosOutros
                ) {
                    playerController.applyTuning(
                        crossfadeSeconds = if (directMode) 0 else settings.crossfadeSeconds,
                        normalization = if (directMode) false else settings.audioNormalization,
                        masterVolume = if (directMode) 1f else settings.inAppGlassVolume,
                        startBufferMs = 0, // always start as soon as the first audio is ready (cached songs: instantly)
                        djTransition = settings.djTransition,
                        loudnessTargetLufs = settings.loudnessTargetLufs,
                        crossfadeCurve = settings.crossfadeCurve,
                        skipIntrosOutros = settings.skipIntrosOutros
                    )
                }
                if (prev == null || prev.offlineMode != settings.offlineMode) {
                    com.example.net.OfflineMode.set(settings.offlineMode)
                    com.example.net.NetworkResilience.onNetworkChanged()   // drop pooled sockets so nothing lingers
                    playerController.onOfflineModeChanged(settings.offlineMode)
                }
                if (prev == null || prev.prefetchOnMobileData != settings.prefetchOnMobileData) {
                    playerController.prefetchDataPolicy = com.example.player.PrefetchDataPolicy.fromLabel(settings.prefetchOnMobileData)
                }
                if (prev == null || prev.sleepTimerMinutes != settings.sleepTimerMinutes) {
                    if (settings.sleepTimerMinutes != 0) {
                        playerController.setSleepTimer(settings.sleepTimerMinutes) {
                            updateSettings { it.copy(sleepTimerMinutes = 0) }
                        }
                    } else {
                        playerController.cancelSleepTimer()
                    }
                }
            }
        }
        viewModelScope.launch {
            com.example.player.ExperimentalAudioEngine.events.collect { event ->
                when (event) {
                    is com.example.player.ExperimentalAudioEngine.Event.SpatialAutoDisabled -> {
                        updateSettings { s ->
                            s.copy(experimental = s.experimental.copy(spatialAudioEnabled = false))
                        }
                    }
                }
            }
        }
    }

    // ---- offline downloads
    val downloads: StateFlow<Map<String, com.example.download.DownloadedTrack>> = com.example.download.TrackDownloads.downloads
    val downloadProgress: StateFlow<Map<String, Float>> = com.example.download.TrackDownloads.progress

    fun downloadTrack(track: TrackItem) {
        val app = getApplication<Application>()
        val metered = runCatching {
            (app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        }.getOrDefault(false)
        com.example.download.DownloadPolicy.blockReason(
            offlineMode = userSettings.value.offlineMode,
            wifiOnly = userSettings.value.downloadWifiOnly,
            onMeteredNetwork = metered
        )?.let { reason ->
            _snackbarMessage.value = app.getString(
                if (reason == com.example.download.DownloadPolicy.BlockReason.OFFLINE_MODE) com.example.R.string.snackbar_offline_mode_on
                else com.example.R.string.snackbar_download_wifi_only
            )
            return
        }
        viewModelScope.launch {
            _snackbarMessage.value = "Downloading \u201c${track.title}\u201d\u2026"
            com.example.download.TrackDownloads.download(app, repository, track)
                .onSuccess { _snackbarMessage.value = "Downloaded \u201c${track.title}\u201d" }
                .onFailure { err ->
                    SafeLog.w("PulseViewModel", "Download failed for ${track.videoId}", err)
                    _snackbarMessage.value = "Couldn't download \u201c${track.title}\u201d. Please try again."
                }
        }
    }

    fun removeDownload(track: TrackItem) {
        com.example.download.TrackDownloads.remove(getApplication<Application>(), track.videoId)
        _snackbarMessage.value = "Removed download"
    }

    /** The sound engine config for [videoId]: a song with its own preset plays with it (EQ forced on), others use the global one. */
    private fun soundConfigFor(settings: UserSettings, videoId: String?): com.example.player.SoundEngine.Config {
        val songPreset = videoId?.let { settings.trackEqPresets[it] }
        return com.example.player.SoundEngine.Config(
            eqEnabled = settings.equalizerEnabled || songPreset != null,
            eqPreset = songPreset ?: settings.equalizerPreset,
            preampDb = settings.soundPreampDb,
            pureDirect = settings.soundPureDirect,
            preferUsbDac = settings.soundPreferUsbDac,
            preferredOutputKey = settings.preferredOutputKey,
            bitPerfect = settings.bitPerfectDac,
            skipSilence = settings.skipSilence,
            originalQuality = settings.soundOriginalQuality,
            routing = settings.eqRouting(songPreset),
            studioClarity = settings.soundStudioClarity,
            clarityStrength = settings.soundClarityStrength,
            bassPunch = com.example.audio.eq.BassPunch.from(settings.soundBassPunch)
        )
    }

    /** Remembers (or, with null, forgets) the EQ preset for one song. */
    fun setTrackEqPreset(videoId: String, preset: String?) {
        updateSettings { s ->
            s.copy(trackEqPresets = if (preset == null) s.trackEqPresets - videoId else s.trackEqPresets + (videoId to preset))
        }
        showSnackbar(if (preset == null) "This song now uses your default sound" else "Saved \"$preset\" for this song")
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch {
            preferences.updateSettings(transform)
        }
    }

    fun updateSettings(settings: UserSettings) {
        updateSettings { settings }
    }

    fun loadHomeFeed(forceNetwork: Boolean = false) {
        loadMoreHomeJob?.cancel()
        _isLoadingMoreHome.value = false
        viewModelScope.launch {
            // Instant start: show the last feed from disk while the fresh one loads; the skeleton only appears
            // the very first time (or after the cache expired).
            val cached = if (_homeState.value !is UiState.Success) {
                withContext(Dispatchers.IO) {
                    com.example.data.local.HomeFeedCache.loadWithTimestamp(getApplication<Application>())
                }
            } else null
            _homeState.value = if (cached != null) UiState.Success(cached.shelves) else UiState.Loading
            val hasTaste = withContext(Dispatchers.IO) {
                repository.loadTaste().seedTracks.isNotEmpty()
            }
            homeHadTaste = hasTaste
            if (cached != null && !forceNetwork) {
                val cacheAgeMs = (System.currentTimeMillis() - cached.savedAtMs).coerceAtLeast(0L)
                lastHomeRefreshAt = cached.savedAtMs
                if (cacheAgeMs < HOME_REFRESH_MS) {
                    if (cached.shelves.size <= 10) {
                        homeFeedCursor = repository.resumeHomeCursor(cached.shelves)
                        _hasMoreHome.value = true
                    } else {
                        homeFeedCursor = null
                        _hasMoreHome.value = false
                    }
                    return@launch
                }
                // Let frame 1 and initial above-the-fold artwork settle before rebuilding a stale Home feed.
                kotlinx.coroutines.delay(450L)
            }
            lastHomeRefreshAt = System.currentTimeMillis()
            // Stage 0 loads only the initial above-the-fold shelves; deeper batches load lazily on scroll.
            repository.fetchHomeInitialPage()
                .onSuccess { page ->
                    if (page.shelves.isEmpty()) {
                        _homeState.value = UiState.Error("No music available right now. Pull down to refresh.")
                        homeFeedCursor = null
                        _hasMoreHome.value = false
                    } else {
                        _homeState.value = UiState.Success(page.shelves)
                        homeFeedCursor = page.cursor
                        _hasMoreHome.value = page.cursor != null
                        saveHomeCache(page.shelves)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Home feed failed", error)
                    // Offline with a cached feed on screen: keep showing it instead of an error page
                    if (_homeState.value !is UiState.Success) {
                        _homeState.value = UiState.Error(
                            "Couldn't load music right now. Check your connection and try again."
                        )
                    }
                }
        }
    }

    /** Lazily loads the next batch of Home shelves when the user scrolls near the bottom. */
    fun loadMoreHomeFeed() {
        if (_isLoadingMoreHome.value) return
        val cursor = homeFeedCursor ?: run {
            _hasMoreHome.value = false
            return
        }
        loadMoreHomeJob = viewModelScope.launch {
            _isLoadingMoreHome.value = true
            try {
                repository.fetchHomeNextPage(cursor)
                    .onSuccess { page ->
                        homeFeedCursor = page.cursor
                        _hasMoreHome.value = page.cursor != null
                        if (page.shelves.isNotEmpty()) {
                            _homeState.value = UiState.Success(page.shelves)
                            saveHomeCache(page.shelves)
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException || !isActive) return@onFailure
                        SafeLog.w("PulseViewModel", "Home next page failed", error)
                    }
            } finally {
                _isLoadingMoreHome.value = false
            }
        }
    }

    private fun saveHomeCache(shelves: List<HomeShelf>) {
        viewModelScope.launch(Dispatchers.IO) {
            com.example.data.local.HomeFeedCache.save(getApplication<Application>(), shelves)
        }
    }

    /** Pull-to-refresh: rebuilds the initial feed in place (content stays on screen, no skeleton), then calls [onDone]. */
    fun pullRefreshHome(onDone: () -> Unit) {
        loadMoreHomeJob?.cancel()
        _isLoadingMoreHome.value = false
        viewModelScope.launch {
            try {
                homeHadTaste = repository.loadTaste().seedTracks.isNotEmpty()
                lastHomeRefreshAt = System.currentTimeMillis()
                repository.fetchHomeInitialPage().onSuccess { page ->
                    if (page.shelves.isNotEmpty()) {
                        _homeState.value = UiState.Success(page.shelves)
                        homeFeedCursor = page.cursor
                        _hasMoreHome.value = page.cursor != null
                        saveHomeCache(page.shelves)
                    }
                }
            } finally {
                onDone()
            }
        }
    }

    /**
     * Called when the home tab comes back into view: rebuilds the feed (without the loading skeleton) when it is
     * older than ten minutes, or when the listener just got a history and the feed is still the generic one.
     */
    fun refreshHomeIfStale() {
        if (_homeState.value is UiState.Loading) return
        viewModelScope.launch {
            val hasTaste = repository.loadTaste().seedTracks.isNotEmpty()
            val stale = System.currentTimeMillis() - lastHomeRefreshAt > HOME_REFRESH_MS
            if (!stale && !(hasTaste && !homeHadTaste)) return@launch
            loadMoreHomeJob?.cancel()
            _isLoadingMoreHome.value = false
            lastHomeRefreshAt = System.currentTimeMillis()
            homeHadTaste = hasTaste
            repository.fetchHomeInitialPage().onSuccess { page ->
                if (page.shelves.isNotEmpty()) {
                    _homeState.value = UiState.Success(page.shelves)
                    homeFeedCursor = page.cursor
                    _hasMoreHome.value = page.cursor != null
                    saveHomeCache(page.shelves)
                }
            }
        }
    }

    fun selectMood(filter: MoodFilter) {
        _selectedMood.value = filter
        moodJob?.cancel()
        if (filter.query.isBlank()) {
            _moodTracksState.value = null
            return
        }
        moodJob = viewModelScope.launch {
            _moodTracksState.value = UiState.Loading
            repository.fetchMoodTracks(filter.query)
                .onSuccess { tracks ->
                    _moodTracksState.value = UiState.Success(tracks)
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Mood tracks failed (${filter.label})", error)
                    _moodTracksState.value = UiState.Error(
                        "Couldn't load ${filter.label} tracks. Please try again."
                    )
                }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        suggestionJob?.cancel()
        if (query.isBlank()) {
            _searchSuggestions.value = emptyList()
            _liveSongResults.value = emptyList()
            _searchState.value = null
            _lyricsSearchState.value = null
            return
        }
        if (_lyricsSearchMode.value) {
            _searchSuggestions.value = emptyList()
            _liveSongResults.value = emptyList()
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(250L)
            val fetched = repository.getSearchSuggestions(query)
            if (isActive && _searchQuery.value == query && !_lyricsSearchMode.value) {
                _searchSuggestions.value = fetched
            }
            // live song matches under the suggestions; a failure just leaves the list empty
            val songs = repository.searchSongs(query).getOrNull().orEmpty().take(6).map { it.toTrackItem() }
            if (isActive && _searchQuery.value == query && !_lyricsSearchMode.value) {
                _liveSongResults.value = songs
            }
        }
    }

    fun setLyricsSearchMode(enabled: Boolean) {
        _lyricsSearchMode.value = enabled
        val query = _searchQuery.value.trim()
        if (enabled) {
            _searchSuggestions.value = emptyList()
            if (query.isNotEmpty() && _lyricsSearchState.value == null) {
                submitLyricsSearch(query)
            }
        } else if (query.isNotEmpty() && _searchState.value == null) {
            submitSearch(query, _selectedSearchCategory.value)
        }
    }

    fun submitLyricsSearch(query: String = _searchQuery.value) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        _lyricsSearchMode.value = true
        _searchQuery.value = clean
        _searchSuggestions.value = emptyList()
        lyricsSearchJob?.cancel()
        lyricsSearchJob = viewModelScope.launch {
            _lyricsSearchState.value = UiState.Loading
            repository.saveSearchQuery(clean)
            repository.searchLyricsByLine(clean)
                .onSuccess { hits ->
                    _lyricsSearchState.value = UiState.Success(hits)
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Lyrics search failed", error)
                    _lyricsSearchState.value = UiState.Error(
                        "Couldn't search lyrics right now. Check your connection and try again."
                    )
                }
        }
    }

    fun playFromLyricsHit(hit: com.example.lyrics.provider.LyricsLineSearchHit) {
        showSnackbar("Finding \"${hit.trackName}\"…")
        lyricsHitPlayJob?.cancel()
        lyricsHitPlayJob = viewModelScope.launch {
            val candidates = repository.searchSongs("${hit.trackName} ${hit.artistName}").getOrNull().orEmpty()
            if (!isActive) return@launch
            val best = candidates.minByOrNull { item ->
                val durDiff = if (hit.durationSeconds > 0 && item.duration > 0) {
                    kotlin.math.abs(item.duration - hit.durationSeconds.toLong())
                } else 10L
                val titlePenalty = if (item.title.equals(hit.trackName, ignoreCase = true)) 0L else 5L
                durDiff + titlePenalty
            }
            if (best != null) {
                playFromSearch(best.toTrackItem())
            } else {
                showSnackbar("Couldn't play \"${hit.trackName}\" right now.")
            }
        }
    }

    fun submitSearch(
        query: String = _searchQuery.value,
        category: com.example.data.constants.SearchCategory = _selectedSearchCategory.value
    ) {
        val clean = com.example.data.search.SearchQueryRefiner.refineQuery(query)
        if (clean.isEmpty()) return
        _lyricsSearchMode.value = false
        suggestionJob?.cancel()
        _searchQuery.value = clean
        _selectedSearchCategory.value = category
        _searchSuggestions.value = emptyList()
        _liveSongResults.value = emptyList()
        searchJob?.cancel()
        // A search made before shows at once while the fresh answer loads; otherwise the skeleton.
        val cachedAnswer = runCatching { searchCache.get(clean, category.name) }.getOrNull()
        _searchState.value = if (cachedAnswer != null) UiState.Success(cachedAnswer.bundle) else UiState.Loading
        searchJob = viewModelScope.launch {
            repository.saveSearchQuery(clean)
            searchForCategory(clean, category)
                .onSuccess { items ->
                    // Also populate legacy bundle for compatibility
                    val songs = items.filter { it.type == com.example.data.model.BrowseItemType.SONG }.map { it.toTrackItem() }
                    val albums = items.filter { it.type == com.example.data.model.BrowseItemType.ALBUM }.map { it.toBrowseCard() }
                    val artists = items.filter { it.type == com.example.data.model.BrowseItemType.ARTIST }.map { it.toBrowseCard() }
                    val playlists = items.filter { it.type == com.example.data.model.BrowseItemType.PLAYLIST }.map { it.toBrowseCard() }
                    val fresh = SearchResultsBundle(
                        songs = songs,
                        albums = albums,
                        artists = artists,
                        playlists = playlists
                    )
                    _searchState.value = UiState.Success(fresh)
                    withContext(Dispatchers.IO) { runCatching { searchCache.put(clean, category.name, fresh) } }
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Search failed", error)
                    val offlineMode = com.example.net.OfflineMode.enabled
                    // a server error or timeout is not "offline": ask the system whether there is a connection
                    val cm = getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                        as? android.net.ConnectivityManager
                    val offline = offlineMode || cm?.hasUsableNetwork() == false
                    if (cachedAnswer != null) {
                        // keep the saved answer on screen and say why it may be out of date
                        showSnackbar(if (offline) "Offline: showing your saved results" else "Couldn't refresh: showing your saved results")
                    } else {
                        _searchState.value = UiState.Error(
                            if (offlineMode) "Offline mode is on. Turn it off to search."
                            else if (offline) "You're offline. Connect to the internet to search."
                            else "Search couldn't complete. Try again in a moment."
                        )
                    }
                }
        }
    }

    /**
     * "All" runs songs, artists, albums and playlists at the same time and merges them, so the person sees every kind
     * of result at once. It only fails when ALL four fail.
     */
    private suspend fun searchForCategory(
        query: String,
        category: com.example.data.constants.SearchCategory
    ): Result<List<com.example.data.model.SearchResultItem>> {
        if (category != com.example.data.constants.SearchCategory.ALL) return repository.searchCategory(query, category)
        val kinds = listOf(
            com.example.data.constants.SearchCategory.SONGS,
            com.example.data.constants.SearchCategory.ARTISTS,
            com.example.data.constants.SearchCategory.ALBUMS,
            com.example.data.constants.SearchCategory.PLAYLISTS
        )
        val results = coroutineScope {
            kinds.map { kind -> async { repository.searchCategory(query, kind) } }.awaitAll()
        }
        val ok = results.mapNotNull { it.getOrNull() }
        return if (ok.isEmpty()) results.first() else Result.success(ok.flatten())
    }

    fun onSearchCategorySelected(category: com.example.data.constants.SearchCategory) {
        _lyricsSearchMode.value = false
        _selectedSearchCategory.value = category
        val query = _searchQuery.value.trim()
        if (query.isNotEmpty()) {
            submitSearch(query, category)
        }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchSuggestions.value = emptyList()
        _liveSongResults.value = emptyList()
        _searchState.value = null
        _lyricsSearchState.value = null
    }

    fun deleteSearchHistoryItem(query: String) {
        viewModelScope.launch { repository.deleteSearchQuery(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { repository.clearSearchHistory() }
    }

    fun openCollectionDetail(card: BrowseCard) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            _detailState.value = UiState.Loading
            repository.fetchCollectionDetail(card.id, card.type)
                .onSuccess { detail ->
                    _detailState.value = UiState.Success(detail)
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Open collection failed (${card.id})", error)
                    _detailState.value = UiState.Error(
                        "Couldn't load ${card.title}. Please try again."
                    )
                }
        }
    }

    /** The page of a playlist saved on this device (used when it opens and after it is edited). */
    private fun localPlaylistDetail(browseId: String, saved: SavedPlaylist) = BrowseCollectionDetail(
        id = browseId,
        title = saved.title,
        subtitle = "Playlist \u2022 ${saved.tracks.size} songs" +
            if (saved.source.isNotBlank()) " \u2022 ${saved.source}" else "",
        description = saved.description,
        thumbnailUrl = saved.thumbnailUrl,
        type = BrowseItemType.PLAYLIST,
        tracks = saved.tracks.map { it.toTrackItem() }
    )

    /** Playlists saved on this device can be edited, except the auto-built "On this device" one. */
    fun isEditablePlaylist(browseId: String): Boolean =
        browseId.startsWith(LOCAL_PLAYLIST_PREFIX) &&
            browseId.removePrefix(LOCAL_PLAYLIST_PREFIX) != com.example.data.local.LocalMusic.PLAYLIST_ID &&
            !browseId.removePrefix(LOCAL_PLAYLIST_PREFIX).startsWith(com.example.data.playlist.SmartPlaylists.ID_PREFIX)

    fun removeFromSavedPlaylist(browseId: String, track: TrackItem) {
        if (!isEditablePlaylist(browseId)) return
        val playlistId = browseId.removePrefix(LOCAL_PLAYLIST_PREFIX)
        viewModelScope.launch {
            val title = playlistStore.get(playlistId)?.title ?: "playlist"
            if (!playlistStore.removeTrack(playlistId, track.videoId)) return@launch
            // The open playlist page is a snapshot: rebuild it in place (no loading flash) so the row disappears
            val open = (_detailState.value as? UiState.Success)?.data
            if (open?.id == browseId) {
                playlistStore.get(playlistId)?.let { _detailState.value = UiState.Success(localPlaylistDetail(browseId, it)) }
            }
            showSnackbar("Removed \"${track.title}\" from $title")
        }
    }

    fun openCollectionById(browseId: String, type: BrowseItemType) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            _detailState.value = UiState.Loading
            if (browseId.startsWith(LOCAL_PLAYLIST_PREFIX)) {
                // A playlist the user imported and saved on this device
                val localId = browseId.removePrefix(LOCAL_PLAYLIST_PREFIX)
                val saved = smartPlaylists.value.firstOrNull { it.id == localId } ?: playlistStore.get(localId)
                _detailState.value = if (saved == null) {
                    UiState.Error("This playlist is no longer saved.")
                } else {
                    UiState.Success(localPlaylistDetail(browseId, saved))
                }
                return@launch
            }
            repository.fetchCollectionDetail(browseId, type)
                .onSuccess { detail ->
                    _detailState.value = UiState.Success(detail)
                }
                .onFailure { error ->
                    if (error is CancellationException || !isActive) return@onFailure
                    SafeLog.w("PulseViewModel", "Open collection by id failed ($browseId)", error)
                    _detailState.value = UiState.Error(
                        "Couldn't load this collection. Please try again."
                    )
                }
        }
    }

    fun savedResumePositionMs(videoId: String): Long =
        playerController.savedResumePositionMs(videoId)

    fun continueListening(track: TrackItem, contextQueue: List<TrackItem> = listOf(track)) {
        val active = playbackState.value
        if (active.currentTrack?.videoId == track.videoId) {
            playerController.continueListeningOrPlay(track, contextQueue)
            return
        }
        val effectiveQueue = if (contextQueue.any { it.videoId == track.videoId }) {
            contextQueue
        } else {
            listOf(track) + contextQueue
        }
        val qItems = effectiveQueue.map { it.toQueueItem() }
        val startIdx = effectiveQueue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
        viewModelScope.launch {
            queueRepository.setQueue(qItems, startIdx)
        }
        playerController.continueListeningOrPlay(track, effectiveQueue)
    }

    fun playTrack(
        track: TrackItem,
        contextQueue: List<TrackItem> = listOf(track),
        sourceLabel: String? = null,
        fromAlbum: Boolean = false
    ) {
        _playingSourceLabel.value = sourceLabel?.trim()?.takeIf { it.isNotEmpty() }
        _playingFromAlbum.value = fromAlbum
        val active = playbackState.value
        if (active.currentTrack?.videoId == track.videoId) {
            playerController.continueListeningOrPlay(track, contextQueue)
            return
        }
        val qItems = contextQueue.map { it.toQueueItem() }
        val startIdx = contextQueue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
        viewModelScope.launch {
            queueRepository.setQueue(qItems, startIdx)
        }
        playerController.playTrack(track, contextQueue)
    }

    /**
     * Plays a song tapped from Search: starts playback immediately, then populates
     * Up Next with same-genre / similar-vibe radio tracks instead of other search
     * results that share the same title (e.g. remixes/covers).
     */
    fun playFromSearch(track: TrackItem) {
        playTrack(track, listOf(track), sourceLabel = "Search")
        viewModelScope.launch {
            val similar = repository.fetchSimilarTracks(track, limit = 25, exclude = setOf(track.videoId))
            if (similar.isNotEmpty() && playbackState.value.currentTrack?.videoId == track.videoId) {
                playerController.replaceUpcoming(similar)
                val after = playbackState.value
                queueRepository.setQueue(after.queue.map { it.toQueueItem() }, after.currentIndex.coerceAtLeast(0))
            }
        }
    }

    fun playQueue(
        tracks: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        sourceLabel: String? = null,
        fromAlbum: Boolean = false
    ) {
        _playingSourceLabel.value = sourceLabel?.trim()?.takeIf { it.isNotEmpty() }
        _playingFromAlbum.value = fromAlbum
        val qItems = tracks.map { it.toQueueItem() }
        viewModelScope.launch {
            queueRepository.setQueue(qItems, startIndex)
            if (shuffle) queueRepository.toggleShuffle()
        }
        playerController.playQueue(tracks, startIndex, shuffle)
    }

    /**
     * Radio never cuts in over what is playing: with a song on, [tracks] go to the END of the queue and the current
     * song (and Previous history) stay as they are. With nothing playing, the radio starts right away.
     */
    private suspend fun queueRadio(tracks: List<TrackItem>, startNow: TrackItem? = null, label: String) {
        if (playbackState.value.currentTrack == null) {
            if (startNow != null) playTrack(startNow, listOf(startNow) + tracks) else playQueue(tracks, startIndex = 0)
            return
        }
        playerController.appendToQueue(tracks)
        val after = playbackState.value
        queueRepository.setQueue(after.queue.map { it.toQueueItem() }, after.currentIndex.coerceAtLeast(0))
        showSnackbar("Added ${tracks.size} $label songs to your queue")
    }

    private fun queuedIds(): Set<String> = playbackState.value.queue.map { it.videoId }.toSet()

    /** "Start radio": songs like [track], added to the queue (or played if nothing is playing). */
    fun startSongRadio(track: TrackItem) {
        showSnackbar("Starting radio from \"${track.title}\"")
        viewModelScope.launch {
            val similar = repository.fetchSimilarTracks(track, limit = 30, exclude = queuedIds())
            if (similar.isEmpty()) {
                showSnackbar("Couldn't find similar songs right now")
                return@launch
            }
            queueRadio(similar, startNow = track, label = "radio")
        }
    }

    /** "More like this artist": their songs plus similar ones in the genre of the song playing now. */
    fun startArtistRadio(artist: String) {
        val name = firstArtistOf(artist).ifBlank { artist }
        showSnackbar("Starting $name radio")
        viewModelScope.launch {
            val mix = repository.fetchArtistMix(name, context = playbackState.value.currentTrack, exclude = queuedIds())
            if (mix.isEmpty()) {
                showSnackbar("Couldn't find songs for $name right now")
                return@launch
            }
            queueRadio(mix, label = name)
        }
    }

    /** Resolves the YouTube Music artist page for [name] (exact name preferred) and hands its browse id to [onResolved]. */
    fun openArtistByName(name: String, knownBrowseId: String? = null, onResolved: (String) -> Unit) {
        if (!knownBrowseId.isNullOrBlank()) { onResolved(knownBrowseId); return }
        val clean = firstArtistOf(name).ifBlank { name }.trim()
        viewModelScope.launch {
            val cards = repository.searchArtists(clean).getOrNull().orEmpty().filter { it.type == BrowseItemType.ARTIST }
            val hit = cards.firstOrNull { it.title.trim().equals(clean, ignoreCase = true) } ?: cards.firstOrNull()
            if (hit == null) showSnackbar("Couldn't find the page for $clean") else onResolved(hit.id)
        }
    }

    /** The album the song is from: its browse id when known, else the best album search match. */
    fun openAlbumOf(track: TrackItem, onResolved: (String) -> Unit) {
        if (!track.albumBrowseId.isNullOrBlank()) { onResolved(track.albumBrowseId); return }
        viewModelScope.launch {
            repository.albumBrowseIdOf(track)?.let { onResolved(it); return@launch }
            if (track.album.isBlank()) { showSnackbar("No album info for this song"); return@launch }
            val albums = repository.searchAlbums("${track.album} ${firstArtistOf(track.artist)}").getOrNull().orEmpty()
                .filter { it.type == BrowseItemType.ALBUM }
            val hit = albums.firstOrNull { it.title.equals(track.album, ignoreCase = true) } ?: albums.firstOrNull()
            if (hit == null) showSnackbar("Couldn't find the album \"${track.album}\"") else onResolved(hit.id)
        }
    }

    /** Now Playing: keep the current song going and refill Up Next with similar songs. */
    fun moreLikeCurrent() {
        val current = playbackState.value.currentTrack ?: return
        showSnackbar("Finding songs like \"${current.title}\"")
        viewModelScope.launch {
            val before = playbackState.value
            val alreadyPlayed = before.queue.take(before.currentIndex + 1).map { it.videoId }.toSet()
            val similar = repository.fetchSimilarTracks(current, limit = 25, exclude = alreadyPlayed)
            if (similar.isEmpty()) {
                showSnackbar("Couldn't find similar songs right now")
                return@launch
            }
            playerController.replaceUpcoming(similar)
            val after = playbackState.value
            queueRepository.setQueue(after.queue.map { it.toQueueItem() }, after.currentIndex.coerceAtLeast(0))
            showSnackbar("Up Next updated with similar songs")
        }
    }

    private val artistPhotos = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val artistPhotoGate = kotlinx.coroutines.sync.Semaphore(4)

    /** The artist's own picture for the Library grid. Exact name match only, so a wrong face is never shown. */
    suspend fun artistPhoto(name: String): String? {
        artistPhotos[name]?.let { return it.ifEmpty { null } }
        artistPhotoGate.acquire()
        try {
            // a failed request (offline) is not remembered, so it is tried again next time
            val results = repository.searchArtists(name).getOrNull() ?: return null
            val url = results.firstOrNull {
                it.type == com.example.data.model.BrowseItemType.ARTIST && it.title.equals(name, ignoreCase = true)
            }?.thumbnail.orEmpty()
            val large = if (url.isEmpty()) "" else com.example.audio.TrackMetadataFormatter.upscaleArtworkUrl(url, 480) ?: url
            artistPhotos[name] = large
            return large.ifEmpty { null }
        } finally {
            artistPhotoGate.release()
        }
    }

    private var personalRadioJob: kotlinx.coroutines.Job? = null

    /**
     * The Home radio button: one station built from the listener's own history (favourite artists and recent / liked
     * seeds) and, when a song is on, from that song too. The current song keeps playing and Up Next is replaced;
     * with nothing on, the station starts at once. (It used to append to the end of the queue, so nothing seemed
     * to happen.)
     */
    fun startTopGenreRadio() {
        if (personalRadioJob?.isActive == true) return
        personalRadioJob = viewModelScope.launch {
            showSnackbar("Building your radio...")
            val taste = repository.loadTaste()
            val now = playbackState.value.currentTrack
            val seed = now ?: taste.seedTracks.randomOrNull()
            val similar = seed?.let { repository.fetchSimilarTracks(it, limit = 25) }.orEmpty()
            // two of the five favourites, picked at random, so the station is not identical every time
            val favourites = taste.topArtists.take(5).shuffled().take(2)
                .flatMap { repository.fetchArtistMix(it, limit = 12) }
                .shuffled()
            // two songs close to the seed, then one from a favourite
            val near = similar.iterator()
            val fav = favourites.iterator()
            val station = buildList {
                while (near.hasNext() || fav.hasNext()) {
                    repeat(2) { if (near.hasNext()) add(near.next()) }
                    if (fav.hasNext()) add(fav.next())
                }
            }.distinctBy { it.videoId }.filter { it.videoId != now?.videoId }.take(35)

            if (station.isEmpty()) {
                if (now == null) shuffleHomeSongs() else showSnackbar("Couldn't build your radio right now")
                return@launch
            }
            if (playbackState.value.currentTrack == null) {
                playQueue(station, sourceLabel = "Your radio")
            } else {
                playerController.replaceUpcoming(station)
                val after = playbackState.value
                queueRepository.setQueue(after.queue.map { it.toQueueItem() }, after.currentIndex.coerceAtLeast(0))
                showSnackbar("Your radio is up next")
            }
        }
    }

    fun shuffleHomeSongs() {
        val moodTracks = (_moodTracksState.value as? UiState.Success)?.data
        if (!moodTracks.isNullOrEmpty()) {
            playQueue(moodTracks, shuffle = true)
            return
        }
        val shelves = (_homeState.value as? UiState.Success)?.data.orEmpty()
        val songs = shelves.flatMap { it.items }
            .filter { it.type == BrowseItemType.SONG }
            .map { it.toTrackItem() }
            .distinctBy { it.videoId }
        if (songs.isNotEmpty()) {
            playQueue(songs, shuffle = true)
        } else {
            showSnackbar("Loading music…")
        }
    }

    fun addNext(track: TrackItem) {
        // The queue the player really follows (the repository copy is only the saved backup)
        if (!playerController.playNext(track)) {
            showSnackbar("\"${track.title}\" is playing right now")
            return
        }
        viewModelScope.launch {
            queueRepository.addNext(track.toQueueItem())
        }
        showSnackbar("Playing \"${track.title}\" next")
    }

    fun addToQueue(track: TrackItem) {
        if (!playerController.addToQueue(track)) {
            showSnackbar("\"${track.title}\" is playing right now")
            return
        }
        viewModelScope.launch {
            queueRepository.addToEnd(track.toQueueItem())
        }
        showSnackbar("Added \"${track.title}\" to the end of the queue")
    }

    /** A song just swiped out of the queue, kept briefly so the snackbar can offer Undo. */
    data class QueueUndo(val index: Int, val track: TrackItem)
    private val _queueUndo = MutableStateFlow<QueueUndo?>(null)
    val queueUndo: StateFlow<QueueUndo?> = _queueUndo.asStateFlow()
    fun consumeQueueUndo() { _queueUndo.value = null }

    fun removeFromQueue(index: Int) {
        val state = playerController.playbackState.value
        val removed = state.queue.getOrNull(index)?.takeIf { index != state.currentIndex }
        viewModelScope.launch {
            queueRepository.removeAt(index)
        }
        playerController.removeFromQueue(index)
        if (removed != null) _queueUndo.value = QueueUndo(index, removed)
    }

    /** Puts a removed song back where it was, using the same two operations as "Add to queue" then drag-to-reorder. */
    fun undoQueueRemoval(undo: QueueUndo) {
        if (!playerController.addToQueue(undo.track)) return
        val last = playerController.playbackState.value.queue.lastIndex
        val target = undo.index.coerceIn(0, last)
        if (target != last) playerController.moveInQueue(last, target)
        viewModelScope.launch {
            queueRepository.addToEnd(undo.track.toQueueItem())
            if (target != last) queueRepository.move(last, target)
        }
    }

    fun clearUpNext() {
        playerController.clearUpNext()
    }

    fun moveInQueue(from: Int, to: Int) {
        playerController.moveInQueue(from, to)
        viewModelScope.launch {
            queueRepository.move(from, to)
        }
    }
    fun skipToQueueIndex(index: Int) = playerController.skipToQueueIndex(index)
    fun togglePlayPause() = playerController.togglePlayPause()
    fun seekTo(positionMs: Long) = playerController.seekTo(positionMs)
    fun skipNext() = playerController.skipNext()
    fun skipPrevious() = playerController.skipPrevious()
    fun toggleShuffle() = playerController.toggleShuffle()
    fun cycleRepeatMode() = playerController.cycleRepeatMode()
    fun retryCurrentTrack() = playerController.retryCurrentTrack()

    /** Removes the copies the duplicate cleaner was told to drop: from one playlist, or from Liked when null. */
    fun removeDuplicates(playlistId: String?, tracks: List<TrackItem>) {
        if (playlistId == null) {
            tracks.filter { it.videoId in likedIds.value }.forEach { toggleLike(it) }
        } else {
            viewModelScope.launch { tracks.forEach { playlistStore.removeTrack(playlistId, it.videoId) } }
        }
    }

    fun toggleLike(track: TrackItem) {
        val wasLiked = track.videoId in likedIds.value
        // Optimistic: the heart flips this very frame, the write happens behind it.
        likeOverrides.update { it + (track.videoId to !wasLiked) }
        showSnackbar(if (wasLiked) "Removed from Liked" else "Saved to Liked")
        viewModelScope.launch {
            val ok = com.example.likes.LikeTrack.toggle(getApplication(), track) {
                showSnackbar("Couldn't queue the like for YouTube")
            }
            if (!wasLiked) com.example.player.SmartCache.finish(getApplication(), track.videoId)
            // give the database flow a moment to emit the new state, then drop the override
            delay(400)
            likeOverrides.update { it - track.videoId }
            if (!ok) showSnackbar("Couldn't update Liked, try again")
        }
    }

    /** "Don't recommend": hides the song from Home and autoplay for good, and from the Home shelves on screen right away. */
    fun dontRecommend(track: TrackItem) {
        val key = com.example.data.recommend.trackContentKey(track.title, track.artist)
        val home = _homeState.value
        if (home is UiState.Success) {
            _homeState.value = UiState.Success(home.data.map { shelf ->
                shelf.copy(items = shelf.items.filterNot {
                    it.id == track.videoId ||
                        (it.type == BrowseItemType.SONG && com.example.data.recommend.trackContentKey(it.title, it.subtitle) == key)
                })
            }.filter { it.items.isNotEmpty() })
        }
        viewModelScope.launch {
            runCatching { repository.excludeFromRecommendations(track) }
            showSnackbar("Won't recommend this song again")
        }
    }

    /** Links being imported right now, so a second tap on Import does not start a second copy of the same work. */
    private val importsInFlight = mutableSetOf<String>()

    fun importPlaylist(url: String, quiet: Boolean = false, onComplete: ((Result<com.example.data.playlist.ImportedPlaylistResult>) -> Unit)? = null): kotlinx.coroutines.Job? {
        val key = url.trim().lowercase()
        if (!importsInFlight.add(key)) {
            if (!quiet) showSnackbar("Already importing this playlist")
            return null
        }
        return viewModelScope.launch {
            val result = try {
                if (key.contains("spotify")) spotifyImportLock.withLock { playlistImportService.importPlaylist(url) }
                else playlistImportService.importPlaylist(url)
            } finally {
                importsInFlight.remove(key)
            }
            result.onSuccess { imported ->
                if (imported.tracks.isEmpty()) {
                    if (!quiet) showSnackbar("That playlist has no playable songs")
                } else {
                    // Save it so it shows up in Library > Playlists. The same playlist imported again is updated, not copied.
                    val outcome = playlistStore.saveImport(imported)
                    val count = outcome.playlist.tracks.size
                    if (!quiet) showSnackbar(
                        if (outcome.refreshed) "Updated \"${imported.title}\" ($count songs) in Library > Playlists"
                        else "Saved \"${imported.title}\" ($count songs) to Library > Playlists"
                    )
                }
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                SafeLog.w("PulseViewModel", "Playlist import failed", error)
                val friendly = if (error is IllegalArgumentException || error is IllegalStateException) {
                    error.message ?: "Couldn't import this playlist. Check the link and try again."
                } else {
                    "Couldn't import this playlist. Check the link and try again."
                }
                if (!quiet) showSnackbar(friendly)
            }
            onComplete?.invoke(result)
        }
    }

    fun createPlaylist(title: String, description: String = "", initialTracks: List<TrackItem> = emptyList()) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        viewModelScope.launch {
            val saved = playlistStore.create(cleanTitle, description, initialTracks)
            val countNote = if (saved.tracks.isNotEmpty()) " (${saved.tracks.size} songs)" else ""
            showSnackbar("Created playlist \"${saved.title}\"$countNote")
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: TrackItem) {
        viewModelScope.launch {
            val playlistTitle = playlistStore.get(playlistId)?.title ?: "playlist"
            val added = playlistStore.addTrack(playlistId, track)
            showSnackbar(
                if (added) "Added \"${track.title}\" to $playlistTitle"
                else "\"${track.title}\" is already in $playlistTitle"
            )
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        updateSettings { it.copy(sleepTimerMinutes = minutes.coerceAtLeast(com.example.data.model.SLEEP_TIMER_END_OF_TRACK)) }
        showSnackbar(
            when {
                minutes == com.example.data.model.SLEEP_TIMER_END_OF_TRACK -> "Sleep timer: stopping at the end of this track"
                minutes > 0 -> "Sleep timer set for $minutes min"
                else -> "Sleep timer turned off"
            }
        )
    }

    fun deleteSavedPlaylist(id: String) {
        viewModelScope.launch {
            playlistStore.delete(id)
            showSnackbar("Playlist removed")
        }
    }

    fun setAudioQuality(profile: AudioQualityProfile) {
        viewModelScope.launch {
            repository.setAudioQuality(profile)
            showSnackbar("Audio quality set to ${profile.displayName}")
        }
    }

    fun setPlayerExpanded(expanded: Boolean, openLyrics: Boolean = false) {
        if (expanded && openLyrics) {
            _openPlayerToLyrics.value = true
        } else if (!expanded) {
            _openPlayerToLyrics.value = false
        }
        _isPlayerExpanded.value = expanded
    }

    fun consumeOpenPlayerToLyrics() {
        _openPlayerToLyrics.value = false
    }

    fun pauseIfPlaying() {
        if (playbackState.value.isPlaying) {
            playerController.togglePlayPause()
        }
    }

    fun selectVibeAndPlay(vibe: String) {
        _selectedVibe.value = vibe
        if (vibe == "Balanced") return
        viewModelScope.launch {
            val taste = repository.loadTaste()
            val seedArtist = taste.topArtists.firstOrNull().orEmpty()
            val moodHint = when (vibe) {
                "High Energy" -> "high energy upbeat hits"
                "Late Night" -> "late night chill rnb lofi ambient"
                "Acoustic" -> "acoustic unplugged stripped sessions"
                "Deep Focus" -> "deep focus instrumental study flow"
                else -> "personalized music mix"
            }
            val query = if (seedArtist.isNotBlank()) "$seedArtist $moodHint" else moodHint
            showSnackbar("Tuning $vibe vibe mix...")
            val tracks = repository.fetchMoodTracks(query).getOrDefault(emptyList())
            if (tracks.isNotEmpty()) {
                playQueue(tracks, startIndex = 0, shuffle = true)
            } else {
                showSnackbar("No $vibe tracks available offline")
            }
        }
    }

    suspend fun exportBackupJson(): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val dao = com.example.data.local.PulseDatabase.getInstance(getApplication()).musicDao()
        val allTracks = (dao.getMostPlayedOnce(500) + dao.getLikedOnce(500)).distinctBy { it.videoId }
        val snap = com.example.data.local.MixtapeBackupManager.buildSnapshot(
            playlists = savedPlaylists.value,
            tracks = allTracks,
            settings = userSettings.value
        )
        com.example.data.local.MixtapeBackupManager.encodeSnapshot(snap)
    }

    suspend fun importBackupJson(rawJson: String): Result<String> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val decoded = com.example.data.local.MixtapeBackupManager.decodeSnapshot(rawJson)
        decoded.map { snap ->
            val dao = com.example.data.local.PulseDatabase.getInstance(getApplication()).musicDao()
            val summary = com.example.data.local.MixtapeBackupManager.restoreIntoApp(
                snapshot = snap,
                dao = dao,
                playlistStore = playlistStore,
                preferences = preferences
            )
            "Restored ${summary.playlistsRestored} playlists and ${summary.tracksMerged} tracks"
        }
    }

    private fun observeNetworkStatus(app: Application) {
        val cm = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        fun isOnlineNow(lost: android.net.Network? = null): Boolean = cm.hasUsableNetwork(lost)
        _isNetworkOffline.value = !isOnlineNow()
        if (_isNetworkOffline.value) announceOfflineSoon()
        runCatching {
            val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    _isNetworkOffline.value = false
                    YtSyncQueue.wake()
                    com.example.data.sync.YtPlaylistSync.wake()
                    offlineNoticeJob?.cancel()
                }
                override fun onLost(network: android.net.Network) {
                    val offline = !isOnlineNow(network)
                    _isNetworkOffline.value = offline
                    if (offline) announceOfflineSoon()
                }
                override fun onCapabilitiesChanged(
                    network: android.net.Network,
                    caps: android.net.NetworkCapabilities
                ) {
                    // a network reporting its capabilities is a connection: clear a stale offline flag
                    if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        _isNetworkOffline.value = false
                        offlineNoticeJob?.cancel()
                    }
                    onLinkSpeedChanged(caps)
                }
            }
            networkStatusCallback = cb
            cm.registerDefaultNetworkCallback(cb)
        }
    }

    /**
     * Tells the user the device is offline. Waits [NETWORK_NOTICE_DEBOUNCE_MS] first so a brief gap while
     * switching between Wi-Fi and mobile data does not trigger a message.
     */
    private fun announceOfflineSoon() {
        offlineNoticeJob?.cancel()
        offlineNoticeJob = viewModelScope.launch {
            delay(NETWORK_NOTICE_DEBOUNCE_MS)
            if (_isNetworkOffline.value) showSnackbar("No internet connection. Turn on mobile data or Wi-Fi.")
        }
    }

    /**
     * The OS-reported downstream link estimate (not a measured speed). 0 means "unknown" and is never treated as slow.
     * Announces once when the link drops below [SLOW_LINK_KBPS].
     */
    private fun onLinkSpeedChanged(caps: android.net.NetworkCapabilities) {
        val kbps = caps.linkDownstreamBandwidthKbps
        val slow = kbps in 1 until SLOW_LINK_KBPS
        if (slow && !slowLinkNow) announceSlowConnection()
        slowLinkNow = slow
    }

    /** Playback that stays on "buffering" while online is the real-world sign of a slow connection. */
    private fun observeSlowBuffering() {
        viewModelScope.launch {
            playbackState.map { it.isBuffering }.distinctUntilChanged().collectLatest { buffering ->
                if (buffering) {
                    delay(SLOW_BUFFERING_MS)   // cancelled by collectLatest as soon as buffering ends
                    announceSlowConnection()
                }
            }
        }
    }

    private fun announceSlowConnection() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (_isNetworkOffline.value || now - lastSlowNoticeAt < SLOW_NOTICE_MIN_INTERVAL_MS) return
        lastSlowNoticeAt = now
        showSnackbar("Slow connection. Songs may take longer to load.")
    }

    /** Persist Guest / No-Login mode without faking authentication and enter the main app. */
    fun enterAsGuest(displayName: String = "", suppressPrompt: Boolean = true) {
        updateSettings { current ->
            val resolvedName = displayName.trim().ifEmpty { current.userName.ifBlank { "Guest" } }
            current.copy(
                userName = resolvedName,
                hasCompletedOnboarding = true,
                isGuestMode = true,
                suppressLoginPrompt = suppressPrompt,
                preferredEntryExperience = com.example.data.model.ENTRY_EXPERIENCE_ANIMATED_ARTWORK
            )
        }
    }

    /** Complete entry after genuine Spotify Canvas authentication succeeds. */
    fun completeAuthenticatedEntry(displayName: String = "") {
        updateSettings { current ->
            val resolvedName = displayName.trim().ifEmpty { current.userName.ifBlank { "Listener" } }
            current.copy(
                userName = resolvedName,
                hasCompletedOnboarding = true,
                isGuestMode = false,
                suppressLoginPrompt = true,
                spotifyCanvas = true,
                spotifyLyrics = true,
                preferredEntryExperience = com.example.data.model.ENTRY_EXPERIENCE_CANVAS_LOGIN
            )
        }
    }

    /** Log out of real Spotify session and transition cleanly back into persisted Guest mode. */
    fun switchToGuestMode(context: android.content.Context) {
        com.example.canvas.CanvasServices.session(context).clear()
        viewModelScope.launch {
            com.example.canvas.CanvasServices.onSpotifyLoggedOut(context)
        }
        updateSettings { current ->
            val resolvedName = current.userName.ifBlank { "Guest" }
            current.copy(
                userName = resolvedName,
                hasCompletedOnboarding = true,
                isGuestMode = true,
                suppressLoginPrompt = true,
                preferredEntryExperience = com.example.data.model.ENTRY_EXPERIENCE_ANIMATED_ARTWORK
            )
        }
        showSnackbar("Switched to Guest Mode (No Login)")
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    private fun showSnackbar(message: String) {
        _snackbarMessage.value = message
    }

    private companion object {
        const val HOME_REFRESH_MS = 10 * 60_000L
        const val SPOTIFY_AUTO_SYNC_MS = 6 * 60 * 60_000L
        const val LOCAL_PLAYLIST_PREFIX = "local:"
        const val NETWORK_NOTICE_DEBOUNCE_MS = 2_000L
        const val SLOW_LINK_KBPS = 1_000          // chosen threshold, tune as needed
        const val SLOW_BUFFERING_MS = 8_000L
        const val SLOW_NOTICE_MIN_INTERVAL_MS = 60_000L
    }

    override fun onCleared() {
        super.onCleared()
        networkStatusCallback?.let { cb ->
            runCatching {
                val cm = getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
            networkStatusCallback = null
        }
        // The player controller is app-wide and is intentionally NOT released with the screen.
    }
}

/** How many of the newest liked songs are cached when "Cache liked songs" is switched on. */
private const val OFFLINE_LIKED_BATCH = 30
