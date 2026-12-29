package com.example.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class UserSettings(
    // User Identity & Onboarding
    val userName: String = "",
    val hasCompletedOnboarding: Boolean = false,
    /** Explicit persisted Guest / No-Login session mode. Never pretends the user is authenticated. */
    val isGuestMode: Boolean = false,
    /** Prevents repeated login prompts across restarts after user chooses Guest or "Do not show again". */
    val suppressLoginPrompt: Boolean = false,
    /** Last chosen SimpMusic entry mode ("animated_artwork" or "canvas_login"). */
    val preferredEntryExperience: String = ENTRY_EXPERIENCE_ANIMATED_ARTWORK,

    // Appearance & Visuals
    val uiTheme: String = "Glass UI", // "Glass UI", "Material 3 Expressive"
    val liquidGlassEnabled: Boolean = true,
    val iosTranslucentMaterial: Boolean = true,
    /** Forces solid surfaces, disables live Haze/RenderEffect blur & AGSL shaders for locked 60/120fps on any SoC. */
    val lightweightEffects: Boolean = false,
    val themeMode: String = "AMOLED", // "System", "Light", "Dark", "AMOLED"
    val dynamicWallpaperEnabled: Boolean = true,
    /** Rounded card + AppleMusicMesh gradient post-processing on lock screen & notification media artwork. */
    val selectedPalette: String = "Midnight Blue",
    val albumArtExtractionEnabled: Boolean = true,
    val tactileHapticsEnabled: Boolean = true,
    val useBoldFonts: Boolean = true,
    val hideNavigationTabs: Boolean = false,
    val floatingDockNavigation: Boolean = true,
    val playerLayoutPreset: String = "Full-Bleed Art", // "Full-Bleed Art", "Classic Album Card", "Kinetic Lyrics Focus"
    val miniPlayerSwipeSkip: Boolean = true,
    val miniPlayerCoverOpensLyrics: Boolean = false,
    /** Basic / Advanced: off hides expert screens (Experimental features, AutoEq, custom EQ, diagnostics). Nothing saved is changed. */
    val showAdvancedSettings: Boolean = false,
    /** True once the app has asked this listener for their name (or they skipped), so it never asks twice. */
    val hasAskedForName: Boolean = false,
    /** The output the listener chose to play through (see OutputSelection.keyOf); blank = automatic, the system decides. */
    val preferredOutputKey: String = "",

    // Audio & Playback
    /** Dolby Atmos: ask the Atmos addon for a genuine Atmos version of each track (see data/atmos). Off by default. */
    val atmosEnabled: Boolean = false,
    /** Base URL of the Atmos addon service, e.g. https://host/path. Blank = the feature stays inactive. */
    val atmosAddonUrl: String = "",
    val streamingQuality: String = "CD Lossless 16-bit/44.1kHz",
    val autoStreamingQuality: Boolean = true,
    val wifiQuality: String = "Max 24-bit/192kHz",
    val mobileQuality: String = "Standard 320kbps",
    val autoUpgradeHiRes: Boolean = true,
    val bitPerfectDac: Boolean = false,
    /** Experimental: stream PCM straight to a USB DAC (usbdevfs), bypassing Android's mixer and the DSP chain. */
    val usbDirectOutput: Boolean = false,
    /** Direct USB isochronous buffer in ms (40..480, steps of 40). Bigger = fewer dropouts, more latency. */
    val usbDirectBufferMs: Int = 80,
    /** Direct USB: send full-scale audio and leave volume to the DAC instead of following the system volume. */
    val usbDirectFixedVolume: Boolean = false,
    /**
     * Sound engine (native DSP): preamp in dB (-12..+12), applied before the output. New installs start at 0 dB so the
     * headroom warning does not show with the equalizer off; a value the user has saved is never changed (the default
     * only applies while nothing is stored).
     */
    val soundPreampDb: Float = 0f,
    /** Pure Direct: bypass EQ, preamp, normalisation and software volume. */
    val soundPureDirect: Boolean = false,
    /** Studio Clarity tone on top of the EQ. */
    val soundStudioClarity: Boolean = false,
    /** 0.5 gentle, 1 standard, 1.6 strong. */
    val soundClarityStrength: Float = 1f,
    /** Ask JioSaavn (up to 320 kbps AAC) before YouTube. Off: JioSaavn only when YouTube fails. */
    val soundPreferJioSaavn: Boolean = true,
    /** A [com.example.audio.eq.BassPunch] name. */
    val soundBassPunch: String = "OFF",
    /** Original Quality: temporary non-destructive bypass of processing without altering saved profiles or preferences. */
    val soundOriginalQuality: Boolean = false,
    /** Route audio to a connected USB DAC / USB headset automatically. */
    val soundPreferUsbDac: Boolean = true,
    /** 32-bit float PCM output (applies the next time the player starts). */
    val soundHiResOutput: Boolean = false,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: String = "Acoustic Neutral",
    /** AutoEq headphone correction on top of the EQ preset. Needs a profile in [autoEqProfile]. */
    val autoEqEnabled: Boolean = false,
    /** Label of the installed AutoEq profile ("Sennheiser HD 650 · oratory1990"); empty = none. */
    val autoEqName: String = "",
    /** The installed profile as ParametricEQ.txt text (about 1 KB), so it keeps working offline; empty = none. */
    val autoEqProfile: String = "",
    /** AutoEq correction strength, 0..100 %. Only the filter gains are scaled (see AutoEqProfile.withStrength). */
    val autoEqStrength: Int = 100,
    /** Catalogue path of the installed AutoEq profile (finds its measurement for the graph); empty for imports. */
    val autoEqPath: String = "",
    /** The user's own parametric bands (ParametricEQ.txt text) and whether they are applied. */
    val customEqEnabled: Boolean = false,
    val customEq: String = "",
    /** Per-output EQ profiles (speaker / wired / Bluetooth / USB DAC), encoded; empty = every output uses the shared one. */
    val eqDeviceProfiles: String = "",
    /**
     * Per-output profiles the user removed with "Use shared settings". They are moved here, not deleted, so the removal
     * can be undone (right away or later) and customised settings are never lost to a single tap.
     */
    val eqDeviceArchive: String = "",
    /** True: switch profile automatically when the output changes. False: always use [eqManualOutput]. */
    val eqAutoSwitch: Boolean = true,
    /** OutputKind key used when [eqAutoSwitch] is off. */
    val eqManualOutput: String = "speaker",
    /** Per-song sound: videoId -> EQ preset name. A song listed here always plays with that preset (EQ forced on). */
    val trackEqPresets: Map<String, String> = emptyMap(),
    val audioNormalization: Boolean = false,
    /** Loudness target in LUFS (-14, -16, or -18) when audioNormalization is enabled. */
    val loudnessTargetLufs: Int = -14,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val inAppGlassVolume: Float = 1.0f,
    val skipSilence: Boolean = false,
    /** Skip non-musical YouTube music video intros/outros via SponsorBlock chapters. */
    val skipIntrosOutros: Boolean = false,
    /** Minutes until playback stops; 0 = off; [SLEEP_TIMER_END_OF_TRACK] (-1) = stop when the current song ends. */
    val sleepTimerMinutes: Int = 0,
    val autoRetryOnNetwork: Boolean = true,
    /** How much is loaded ahead on a metered (mobile data) network: "Always", "Smaller lookahead" or "Wi-Fi only". */
    val prefetchOnMobileData: String = "Smaller lookahead",
    /** Offline-first: play only on-device, downloaded and fully cached songs and never use the network. */
    val offlineMode: Boolean = false,
    /** Settings > Library: start new downloads only on an unmetered (Wi-Fi) network. */
    val downloadWifiOnly: Boolean = false,

    // Playback Behavior & Queue
    val crossfadeSeconds: Int = 0,
    /** Overlap curve when crossfadeSeconds > 0: "Smooth S-Curve", "DJ EQ Cut", or "Quick Fade". */
    val crossfadeCurve: String = "Smooth S-Curve",
    /** DJ-style crossfade: outgoing low-pass closes, incoming high-pass opens. Only matters while crossfade > 0. */
    val djTransition: Boolean = true,
    val automixEnabled: Boolean = false,
    val backgroundPlayback: Boolean = true,
    val shuffleUnplayedFirst: Boolean = true,
    val autoplaySimilarSongs: Boolean = true,
    val autoClearPlayedTracks: Boolean = true,
    val playbackStartDelayMs: Int = 0,

    // Lyrics
    val lyricsFontScale: Float = 1.0f,
    val lyricsOffsetMs: Int = 0,
    val romanizationEnabled: Boolean = false,
    val lyricsTranslationEnabled: Boolean = false,
    val lyricsAnimationStyle: String = "Apple Fluid",
    val lyricsFlowColorMode: String = "White", // "White", "Song Color", or preset color name
    /** Launcher icon: "Mixtape", "Static", "Mercury", "Prism" or "Nitrous" (see ui/settings/AppLogos.kt). */
    val appLogo: String = "Mixtape",
    val lyricsTextStyle: String = "SF Pro Bold", // "SF Pro Bold", "Clean Minimal", "Editorial Serif"
    val lyricsBackdropStyle: String = "Fluid", // "Fluid", "Cover", "Colour", "AMOLED"
    val animatedFluidLyricsArtwork: Boolean = true,
    /** Preferred lyrics provider: Auto, LyricsPlus, LRCLIB, SimpMusic, BetterLyrics or NetEase. */
    val lyricsSource: String = "Auto",

    // Library & Content
    val localSongsEnabled: Boolean = false,
    val downloadQuality: String = "Lossless ALAC",
    val customDownloadFolder: String = "Music/Mixtape",
    val cacheLimitGb: Float = 1.0f,
    /** Keep whole liked songs in the audio cache (Wi-Fi / unmetered only) so they play without a connection. */
    val cacheLikedSongs: Boolean = true,
    /** Also keep Top 25 most played + liked songs cached on Wi-Fi / unmetered networks. */
    val cacheTopPlayedSongs: Boolean = true,
    /** With a signed-in YouTube account: likes and listens go to it, and its liked songs are added here. Off until chosen. */
    val syncYouTube: Boolean = false,

    // Integrations
    val lastFmScrobbler: Boolean = false,
    val spotifyCanvas: Boolean = true,
    /** Spotify's own line-synced lyrics as one more source. Only works while logged in to Spotify. */
    val spotifyLyrics: Boolean = true,
    val discordRichPresence: Boolean = false,
    val globalTelemetry: Boolean = false,

    // Experimental
    val experimentalLyricsV2: Boolean = true,
    val experimental: ExperimentalSettings = ExperimentalSettings(),

    // Player artwork & Canvas
    /** Artwork decode resolution preset (keeps full original 2048px quality by default). */
    val artworkResolution: String = "Original (2048px)",
    /** Edge-to-edge cover that fills the Now Playing screen. */
    val fullScreenArtwork: Boolean = true,
    /** Classic artwork only: a true black (AMOLED) Now Playing background. */
    val classicAmoledBackground: Boolean = false,
    /** Slow drift / zoom / shimmer on the cover while a song plays. */
    val animatedArtwork: Boolean = false,
    /** Looping video artwork (Apple Music / Tidal / Spotify Canvas) behind the Now Playing screen. */
    val motionArtwork: Boolean = true,
    /** Album screen: Apple Music layout (square edge-to-edge cover melting into the cover colour). Off = the classic hero. */
    val albumAppleLayout: Boolean = true,
    /** Album screen colour source: "Artwork", "Vivid", "Dark" or "Black" (see AlbumColorModes). */
    val albumColorMode: String = "Artwork",
    /** Album screen: how strongly the colour fills the page (0.2..1). */
    val albumColorStrength: Float = 0.85f,
    /** Album screen: how much of the cover's lower part melts into the colour (0.2..0.8). */
    val albumArtFade: Float = 0.45f,
    /** Album screen track rows: "Numbers" or "Covers". */
    val albumTrackStyle: String = "Numbers",
    /** Gradient blur to seamlessly blend canvas bottom into ambient background gradients. */
    val gradientBlurCanvas: Boolean = true,
    /** Stream motion artwork loops from Apple Music, Tidal, and community. */
    val streamMotionArtwork: Boolean = true,
    /** Audio-reactive ambient visualizer behind Now Playing & Lyrics when no Canvas video is active. */
    /** User-chosen local video URI (content://) used as a fallback/offline Now Playing loop background. */
    val customCanvasVideoUri: String = "",
    /** Square (3 dp) mini player artwork. Off = circle, the default. */
    val miniPlayerSquircle: Boolean = false,
    /** Mini player cover fills the end of the bar; off = it sits inside with a margin. */
    val miniPlayerEdgeArt: Boolean = true,
    /** A [MiniSeekStyle] name: how song progress is drawn on the mini player. */
    val miniSeekStyle: String = MiniSeekStyle.OFF.name,
    /** Reopen the last queue + song at the spot where it was left (shown paused; Play continues from there). */
    val resumeLastSession: Boolean = true,
    /** Continue by itself when a phone call, alarm or another app's prompt ends. */
    val resumeAfterInterruption: Boolean = true
)

/** Sleep timer value meaning "stop when the current track ends". */
const val SLEEP_TIMER_END_OF_TRACK = -1

const val ENTRY_EXPERIENCE_CANVAS_LOGIN = "canvas_login"
const val ENTRY_EXPERIENCE_ANIMATED_ARTWORK = "animated_artwork"

/** Authentic session state derived strictly from real credentials and persisted guest preference. */
enum class MiniSeekStyle(val label: String, val blurb: String) {
    OFF("Off", "No progress on the mini player"),
    RING("Wavy ring", "A wave all the way around the cover"),
    HALF_RING("Half ring", "A wave down the outer side of the cover"),
    LINE("Bottom line", "A straight bar along the bottom that you can drag");

    companion object {
        fun from(name: String): MiniSeekStyle = entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class AppAuthMode {
    /** User has not yet picked Canvas Login or No-Login Guest mode on first launch. */
    UNDECIDED,
    /** User explicitly entered Guest mode (or dismissed login prompts) with no account. */
    GUEST,
    /** User holds a real stored Spotify sp_dc session (ACTIVE or temporary DEGRADED cool-down). */
    AUTHENTICATED
}

fun resolveAppAuthMode(
    hasCompletedOnboarding: Boolean,
    isGuestMode: Boolean,
    spotifyLoggedIn: Boolean
): AppAuthMode = when {
    spotifyLoggedIn -> AppAuthMode.AUTHENTICATED
    isGuestMode || hasCompletedOnboarding -> AppAuthMode.GUEST
    else -> AppAuthMode.UNDECIDED
}
