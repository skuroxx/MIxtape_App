package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.AudioQualityProfile
import com.example.data.model.ExperimentalSettings
import com.example.data.model.FluidStereoIntensity
import com.example.data.model.FluidStereoMode
import com.example.data.model.SkullCrusherIntensity
import com.example.data.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pulseDataStore by preferencesDataStore(name = "pulsetube_prefs")

class PreferencesRepository(private val context: Context) {

    private val qualityKey = stringPreferencesKey("audio_quality_profile")

    // User Onboarding
    private val userNameKey = stringPreferencesKey("user_name")
    private val hasCompletedOnboardingKey = booleanPreferencesKey("has_completed_onboarding")
    private val isGuestModeKey = booleanPreferencesKey("is_guest_mode")
    private val suppressLoginPromptKey = booleanPreferencesKey("suppress_login_prompt")
    private val preferredEntryExperienceKey = stringPreferencesKey("preferred_entry_experience")

    // Keys for UserSettings - Appearance & Visuals
    private val uiThemeKey = stringPreferencesKey("ui_theme")
    private val liquidGlassKey = booleanPreferencesKey("liquid_glass_enabled")
    private val iosTranslucentMaterialKey = booleanPreferencesKey("ios_translucent_material")
    private val lightweightEffectsKey = booleanPreferencesKey("lightweight_effects")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val dynamicWallpaperKey = booleanPreferencesKey("dynamic_wallpaper_enabled")
    private val paletteKey = stringPreferencesKey("selected_palette")
    private val albumArtExtractionKey = booleanPreferencesKey("album_art_extraction_enabled")
    private val tactileHapticsKey = booleanPreferencesKey("tactile_haptics_enabled")
    private val useBoldFontsKey = booleanPreferencesKey("use_bold_fonts")
    private val hideNavigationTabsKey = booleanPreferencesKey("hide_navigation_tabs")
    private val floatingDockNavigationKey = booleanPreferencesKey("floating_dock_navigation")
    private val playerLayoutPresetKey = stringPreferencesKey("player_layout_preset")
    private val miniPlayerSwipeSkipKey = booleanPreferencesKey("mini_player_swipe_skip")
    private val miniPlayerCoverOpensLyricsKey = booleanPreferencesKey("mini_player_cover_opens_lyrics")
    private val showAdvancedSettingsKey = booleanPreferencesKey("show_advanced_settings")
    private val hasAskedForNameKey = booleanPreferencesKey("has_asked_for_name")
    private val preferredOutputKeyKey = stringPreferencesKey("preferred_output_key")

    // Audio & Playback
    private val atmosEnabledKey = booleanPreferencesKey("atmos_enabled")
    private val atmosAddonUrlKey = stringPreferencesKey("atmos_addon_url")
    private val streamingQualityKey = stringPreferencesKey("streaming_quality_str")
    private val autoStreamingKey = booleanPreferencesKey("auto_streaming_quality")
    private val wifiQualityKey = stringPreferencesKey("wifi_quality")
    private val mobileQualityKey = stringPreferencesKey("mobile_quality")
    private val autoUpgradeHiResKey = booleanPreferencesKey("auto_upgrade_hi_res")
    private val bitPerfectDacKey = booleanPreferencesKey("bit_perfect_dac")
    private val usbDirectOutputKey = booleanPreferencesKey("usb_direct_output")
    private val usbDirectBufferMsKey = intPreferencesKey("usb_direct_buffer_ms")
    private val usbDirectFixedVolumeKey = booleanPreferencesKey("usb_direct_fixed_volume")
    private val soundPreampKey = floatPreferencesKey("sound_preamp_db")
    private val soundPureDirectKey = booleanPreferencesKey("sound_pure_direct")
    private val soundStudioClarityKey = booleanPreferencesKey("sound_studio_clarity")
    private val soundClarityStrengthKey = androidx.datastore.preferences.core.floatPreferencesKey("sound_clarity_strength")
    private val soundPreferJioSaavnKey = booleanPreferencesKey("sound_high_stream")
    private val soundBassPunchKey = stringPreferencesKey("sound_bass_punch_v2")
    private val soundOriginalQualityKey = booleanPreferencesKey("sound_original_quality")
    private val soundPreferUsbKey = booleanPreferencesKey("sound_prefer_usb_dac")
    private val soundHiResKey = booleanPreferencesKey("sound_hires_output")
    private val equalizerKey = booleanPreferencesKey("equalizer_enabled")
    private val equalizerPresetKey = stringPreferencesKey("equalizer_preset")
    private val autoEqEnabledKey = booleanPreferencesKey("auto_eq_enabled")
    private val autoEqNameKey = stringPreferencesKey("auto_eq_name")
    private val autoEqProfileKey = stringPreferencesKey("auto_eq_profile")
    private val autoEqStrengthKey = intPreferencesKey("auto_eq_strength")
    private val autoEqPathKey = stringPreferencesKey("auto_eq_path")
    private val customEqEnabledKey = booleanPreferencesKey("custom_eq_enabled")
    private val customEqKey = stringPreferencesKey("custom_eq")
    private val eqDeviceProfilesKey = stringPreferencesKey("eq_device_profiles")
    private val eqDeviceArchiveKey = stringPreferencesKey("eq_device_archive")
    private val eqAutoSwitchKey = booleanPreferencesKey("eq_auto_switch")
    private val eqManualOutputKey = stringPreferencesKey("eq_manual_output")
    private val trackEqPresetsKey = stringPreferencesKey("track_eq_presets")
    private val audioNormalizationKey = booleanPreferencesKey("audio_normalization")
    private val loudnessTargetLufsKey = intPreferencesKey("loudness_target_lufs")
    private val playbackSpeedKey = floatPreferencesKey("playback_speed")
    private val playbackPitchKey = floatPreferencesKey("playback_pitch")
    private val inAppGlassVolumeKey = floatPreferencesKey("in_app_glass_volume")
    private val skipSilenceKey = booleanPreferencesKey("skip_silence")
    private val skipIntrosOutrosKey = booleanPreferencesKey("skip_intros_outros")
    private val sleepTimerKey = intPreferencesKey("sleep_timer_minutes")
    private val autoRetryOnNetworkKey = booleanPreferencesKey("auto_retry_on_network")
    private val prefetchOnMobileDataKey = stringPreferencesKey("prefetch_on_mobile_data")
    private val offlineModeKey = booleanPreferencesKey("offline_mode")
    private val downloadWifiOnlyKey = booleanPreferencesKey("download_wifi_only")

    // Playback Behavior & Queue
    private val crossfadeKey = intPreferencesKey("crossfade_seconds")
    private val crossfadeCurveKey = stringPreferencesKey("crossfade_curve")
    private val djTransitionKey = booleanPreferencesKey("dj_transition")
    private val automixKey = booleanPreferencesKey("automix_enabled")
    private val backgroundPlaybackKey = booleanPreferencesKey("background_playback")
    private val shuffleUnplayedKey = booleanPreferencesKey("shuffle_unplayed_first")
    private val autoplaySimilarSongsKey = booleanPreferencesKey("autoplay_similar_songs")
    private val autoClearPlayedTracksKey = booleanPreferencesKey("auto_clear_played_tracks")
    private val playbackStartDelayMsKey = intPreferencesKey("playback_start_delay_ms")

    // Lyrics
    private val lyricsFontScaleKey = floatPreferencesKey("lyrics_font_scale")
    private val lyricsOffsetKey = intPreferencesKey("lyrics_offset_ms")
    private val romanizationKey = booleanPreferencesKey("romanization_enabled")
    private val lyricsTranslationKey = booleanPreferencesKey("lyrics_translation_enabled")
    private val lyricsStyleKey = stringPreferencesKey("lyrics_animation_style")
    private val lyricsFlowColorModeKey = stringPreferencesKey("lyrics_flow_color_mode")
    private val appLogoKey = stringPreferencesKey("app_logo")
    private val lyricsTextStyleKey = stringPreferencesKey("lyrics_text_style")
    private val lyricsBackdropStyleKey = stringPreferencesKey("lyrics_backdrop_style")
    private val animatedFluidLyricsArtworkKey = booleanPreferencesKey("animated_fluid_lyrics_artwork")
    private val lyricsSourceKey = stringPreferencesKey("lyrics_source")

    // Library & Content
    private val localSongsKey = booleanPreferencesKey("local_songs_enabled")
    private val downloadQualityKey = stringPreferencesKey("download_quality")
    private val customDownloadFolderKey = stringPreferencesKey("custom_download_folder")
    private val cacheLimitKey = floatPreferencesKey("cache_limit_gb")
    private val cacheLikedKey = booleanPreferencesKey("cache_liked_songs")
    private val cacheTopPlayedKey = booleanPreferencesKey("cache_top_played_songs")
    private val syncYouTubeKey = booleanPreferencesKey("sync_youtube")

    // Integrations
    private val lastFmKey = booleanPreferencesKey("last_fm_scrobbler")
    private val spotifyCanvasKey = booleanPreferencesKey("spotify_canvas")
    private val spotifyLyricsKey = booleanPreferencesKey("spotify_lyrics")
    private val discordRpcKey = booleanPreferencesKey("discord_rich_presence")
    private val globalTelemetryKey = booleanPreferencesKey("global_telemetry")

    // Experimental & Player Artwork
    private val experimentalLyricsV2Key = booleanPreferencesKey("experimental_lyrics_v2")
    private val expMasterKey = booleanPreferencesKey("exp_master_enabled")
    private val expFluidStereoKey = booleanPreferencesKey("exp_fluid_stereo_enabled")
    private val expFluidStereoIntensityKey = stringPreferencesKey("exp_fluid_stereo_intensity")
    private val expFluidStereoModeKey = stringPreferencesKey("exp_fluid_stereo_mode")
    private val expFluidFlowSpeedKey = floatPreferencesKey("exp_fluid_flow_speed")
    private val expFluidStereoAckKey = booleanPreferencesKey("exp_fluid_stereo_warning_ack")
    private val expSpatialKey = booleanPreferencesKey("exp_spatial_audio_enabled")
    private val expSpatialWidthKey = floatPreferencesKey("exp_spatial_width")
    private val expSpatialAckKey = booleanPreferencesKey("exp_spatial_audio_warning_ack")
    private val expSkullCrusherKey = booleanPreferencesKey("exp_skull_crusher_enabled")
    private val expSkullCrusherIntensityKey = stringPreferencesKey("exp_skull_crusher_intensity")
    private val expSkullCrusherBassLevelKey = floatPreferencesKey("exp_skull_crusher_bass_level")
    private val expSkullCrusherAckKey = booleanPreferencesKey("exp_skull_crusher_warning_ack")
    private val artworkResolutionKey = stringPreferencesKey("artwork_resolution")
    private val fullScreenArtworkKey = booleanPreferencesKey("full_screen_artwork")
    private val animatedArtworkKey = booleanPreferencesKey("animated_artwork")
    private val motionArtworkKey = booleanPreferencesKey("motion_artwork")
    private val albumAppleLayoutKey = booleanPreferencesKey("album_apple_layout")
    private val albumColorModeKey = stringPreferencesKey("album_color_mode")
    private val albumColorStrengthKey = floatPreferencesKey("album_color_strength")
    private val albumArtFadeKey = floatPreferencesKey("album_art_fade")
    private val albumTrackStyleKey = stringPreferencesKey("album_track_style")
    private val classicAmoledKey = booleanPreferencesKey("classic_amoled_background")
    private val gradientBlurCanvasKey = booleanPreferencesKey("gradient_blur_canvas")
    private val streamMotionArtworkKey = booleanPreferencesKey("stream_motion_artwork")
    private val customCanvasVideoUriKey = stringPreferencesKey("custom_canvas_video_uri")
    private val miniPlayerSquircleKey = booleanPreferencesKey("mini_player_squircle_v2")
    private val miniSeekStyleKey = stringPreferencesKey("mini_seek_style")
    private val miniPlayerEdgeArtKey = booleanPreferencesKey("mini_player_edge_art")
    private val resumeLastSessionKey = booleanPreferencesKey("resume_last_session")
    private val resumeAfterInterruptionKey = booleanPreferencesKey("resume_after_interruption")

    val audioQuality: Flow<AudioQualityProfile> = context.pulseDataStore.data.map { prefs ->
        AudioQualityProfile.fromId(prefs[qualityKey])
    }

    suspend fun setAudioQuality(profile: AudioQualityProfile) {
        context.pulseDataStore.edit { prefs ->
            prefs[qualityKey] = profile.id
        }
    }

    private val defaults = UserSettings()

    /** videoId -> preset name, stored as one small JSON object. */
    private fun encodeTrackEq(map: Map<String, String>): String =
        org.json.JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }.toString()

    private fun decodeTrackEq(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = org.json.JSONObject(raw)
            buildMap { o.keys().forEach { k -> put(k, o.getString(k)) } }
        }.getOrDefault(emptyMap())
    }

    private fun Preferences.toUserSettings(): UserSettings = UserSettings(
        userName = this[userNameKey] ?: defaults.userName,
        hasCompletedOnboarding = this[hasCompletedOnboardingKey] ?: defaults.hasCompletedOnboarding,
        isGuestMode = this[isGuestModeKey] ?: defaults.isGuestMode,
        suppressLoginPrompt = this[suppressLoginPromptKey] ?: defaults.suppressLoginPrompt,
        preferredEntryExperience = this[preferredEntryExperienceKey] ?: defaults.preferredEntryExperience,

        uiTheme = this[uiThemeKey] ?: defaults.uiTheme,
        liquidGlassEnabled = this[liquidGlassKey] ?: defaults.liquidGlassEnabled,
        iosTranslucentMaterial = this[iosTranslucentMaterialKey] ?: defaults.iosTranslucentMaterial,
        lightweightEffects = this[lightweightEffectsKey] ?: defaults.lightweightEffects,
        themeMode = this[themeModeKey] ?: defaults.themeMode,
        dynamicWallpaperEnabled = this[dynamicWallpaperKey] ?: defaults.dynamicWallpaperEnabled,
        selectedPalette = this[paletteKey] ?: defaults.selectedPalette,
        albumArtExtractionEnabled = this[albumArtExtractionKey] ?: defaults.albumArtExtractionEnabled,
        tactileHapticsEnabled = this[tactileHapticsKey] ?: defaults.tactileHapticsEnabled,
        useBoldFonts = this[useBoldFontsKey] ?: defaults.useBoldFonts,
        hideNavigationTabs = this[hideNavigationTabsKey] ?: defaults.hideNavigationTabs,
        floatingDockNavigation = this[floatingDockNavigationKey] ?: defaults.floatingDockNavigation,
        playerLayoutPreset = this[playerLayoutPresetKey] ?: defaults.playerLayoutPreset,
        miniPlayerSwipeSkip = this[miniPlayerSwipeSkipKey] ?: defaults.miniPlayerSwipeSkip,
        miniPlayerCoverOpensLyrics = this[miniPlayerCoverOpensLyricsKey] ?: defaults.miniPlayerCoverOpensLyrics,
        showAdvancedSettings = this[showAdvancedSettingsKey] ?: defaults.showAdvancedSettings,
        hasAskedForName = this[hasAskedForNameKey] ?: defaults.hasAskedForName,
        preferredOutputKey = this[preferredOutputKeyKey] ?: defaults.preferredOutputKey,

        atmosEnabled = this[atmosEnabledKey] ?: defaults.atmosEnabled,
        atmosAddonUrl = this[atmosAddonUrlKey] ?: defaults.atmosAddonUrl,
        streamingQuality = this[streamingQualityKey] ?: defaults.streamingQuality,
        autoStreamingQuality = this[autoStreamingKey] ?: defaults.autoStreamingQuality,
        wifiQuality = this[wifiQualityKey] ?: defaults.wifiQuality,
        mobileQuality = this[mobileQualityKey] ?: defaults.mobileQuality,
        autoUpgradeHiRes = this[autoUpgradeHiResKey] ?: defaults.autoUpgradeHiRes,
        bitPerfectDac = this[bitPerfectDacKey] ?: defaults.bitPerfectDac,
        usbDirectOutput = this[usbDirectOutputKey] ?: defaults.usbDirectOutput,
        usbDirectBufferMs = this[usbDirectBufferMsKey] ?: defaults.usbDirectBufferMs,
        usbDirectFixedVolume = this[usbDirectFixedVolumeKey] ?: defaults.usbDirectFixedVolume,
        soundPreampDb = this[soundPreampKey] ?: defaults.soundPreampDb,
        soundPureDirect = this[soundPureDirectKey] ?: defaults.soundPureDirect,
        soundStudioClarity = this[soundStudioClarityKey] ?: defaults.soundStudioClarity,
        soundClarityStrength = this[soundClarityStrengthKey] ?: defaults.soundClarityStrength,
        soundPreferJioSaavn = this[soundPreferJioSaavnKey] ?: defaults.soundPreferJioSaavn,
        soundBassPunch = this[soundBassPunchKey] ?: defaults.soundBassPunch,
        soundOriginalQuality = this[soundOriginalQualityKey] ?: defaults.soundOriginalQuality,
        soundPreferUsbDac = this[soundPreferUsbKey] ?: defaults.soundPreferUsbDac,
        soundHiResOutput = this[soundHiResKey] ?: defaults.soundHiResOutput,
        equalizerEnabled = this[equalizerKey] ?: defaults.equalizerEnabled,
        equalizerPreset = this[equalizerPresetKey] ?: defaults.equalizerPreset,
        autoEqEnabled = this[autoEqEnabledKey] ?: defaults.autoEqEnabled,
        autoEqName = this[autoEqNameKey] ?: defaults.autoEqName,
        autoEqProfile = this[autoEqProfileKey] ?: defaults.autoEqProfile,
        autoEqStrength = (this[autoEqStrengthKey] ?: defaults.autoEqStrength).coerceIn(0, 100),
        autoEqPath = this[autoEqPathKey] ?: defaults.autoEqPath,
        customEqEnabled = this[customEqEnabledKey] ?: defaults.customEqEnabled,
        customEq = this[customEqKey] ?: defaults.customEq,
        eqDeviceProfiles = this[eqDeviceProfilesKey] ?: defaults.eqDeviceProfiles,
        eqDeviceArchive = this[eqDeviceArchiveKey] ?: defaults.eqDeviceArchive,
        eqAutoSwitch = this[eqAutoSwitchKey] ?: defaults.eqAutoSwitch,
        eqManualOutput = this[eqManualOutputKey] ?: defaults.eqManualOutput,
        trackEqPresets = decodeTrackEq(this[trackEqPresetsKey]),
        audioNormalization = this[audioNormalizationKey] ?: defaults.audioNormalization,
        loudnessTargetLufs = this[loudnessTargetLufsKey] ?: defaults.loudnessTargetLufs,
        playbackSpeed = this[playbackSpeedKey] ?: defaults.playbackSpeed,
        playbackPitch = this[playbackPitchKey] ?: defaults.playbackPitch,
        inAppGlassVolume = this[inAppGlassVolumeKey] ?: defaults.inAppGlassVolume,
        skipSilence = this[skipSilenceKey] ?: defaults.skipSilence,
        skipIntrosOutros = this[skipIntrosOutrosKey] ?: defaults.skipIntrosOutros,
        sleepTimerMinutes = this[sleepTimerKey] ?: defaults.sleepTimerMinutes,
        autoRetryOnNetwork = this[autoRetryOnNetworkKey] ?: defaults.autoRetryOnNetwork,
        prefetchOnMobileData = this[prefetchOnMobileDataKey] ?: defaults.prefetchOnMobileData,
        offlineMode = this[offlineModeKey] ?: defaults.offlineMode,
        downloadWifiOnly = this[downloadWifiOnlyKey] ?: defaults.downloadWifiOnly,

        crossfadeSeconds = this[crossfadeKey] ?: defaults.crossfadeSeconds,
        crossfadeCurve = this[crossfadeCurveKey] ?: defaults.crossfadeCurve,
        djTransition = this[djTransitionKey] ?: defaults.djTransition,
        automixEnabled = this[automixKey] ?: defaults.automixEnabled,
        backgroundPlayback = this[backgroundPlaybackKey] ?: defaults.backgroundPlayback,
        shuffleUnplayedFirst = this[shuffleUnplayedKey] ?: defaults.shuffleUnplayedFirst,
        autoplaySimilarSongs = this[autoplaySimilarSongsKey] ?: defaults.autoplaySimilarSongs,
        autoClearPlayedTracks = this[autoClearPlayedTracksKey] ?: defaults.autoClearPlayedTracks,
        playbackStartDelayMs = this[playbackStartDelayMsKey] ?: defaults.playbackStartDelayMs,

        lyricsFontScale = this[lyricsFontScaleKey] ?: defaults.lyricsFontScale,
        lyricsOffsetMs = this[lyricsOffsetKey] ?: defaults.lyricsOffsetMs,
        romanizationEnabled = this[romanizationKey] ?: defaults.romanizationEnabled,
        lyricsTranslationEnabled = this[lyricsTranslationKey] ?: defaults.lyricsTranslationEnabled,
        lyricsAnimationStyle = this[lyricsStyleKey] ?: defaults.lyricsAnimationStyle,
        lyricsFlowColorMode = this[lyricsFlowColorModeKey] ?: defaults.lyricsFlowColorMode,
        appLogo = this[appLogoKey] ?: defaults.appLogo,
        lyricsTextStyle = this[lyricsTextStyleKey] ?: defaults.lyricsTextStyle,
        lyricsBackdropStyle = this[lyricsBackdropStyleKey] ?: defaults.lyricsBackdropStyle,
        animatedFluidLyricsArtwork = this[animatedFluidLyricsArtworkKey] ?: defaults.animatedFluidLyricsArtwork,
        lyricsSource = this[lyricsSourceKey] ?: defaults.lyricsSource,

        localSongsEnabled = this[localSongsKey] ?: defaults.localSongsEnabled,
        downloadQuality = this[downloadQualityKey] ?: defaults.downloadQuality,
        customDownloadFolder = this[customDownloadFolderKey] ?: defaults.customDownloadFolder,
        cacheLimitGb = this[cacheLimitKey] ?: defaults.cacheLimitGb,
        cacheLikedSongs = this[cacheLikedKey] ?: defaults.cacheLikedSongs,
        cacheTopPlayedSongs = this[cacheTopPlayedKey] ?: defaults.cacheTopPlayedSongs,
        syncYouTube = this[syncYouTubeKey] ?: defaults.syncYouTube,

        lastFmScrobbler = this[lastFmKey] ?: defaults.lastFmScrobbler,
        spotifyCanvas = this[spotifyCanvasKey] ?: defaults.spotifyCanvas,
        spotifyLyrics = this[spotifyLyricsKey] ?: defaults.spotifyLyrics,
        discordRichPresence = this[discordRpcKey] ?: defaults.discordRichPresence,
        globalTelemetry = this[globalTelemetryKey] ?: defaults.globalTelemetry,

        experimentalLyricsV2 = this[experimentalLyricsV2Key] ?: defaults.experimentalLyricsV2,
        experimental = ExperimentalSettings(
            masterEnabled = this[expMasterKey] ?: defaults.experimental.masterEnabled,
            fluidStereoEnabled = this[expFluidStereoKey] ?: defaults.experimental.fluidStereoEnabled,
            fluidStereoIntensity = FluidStereoIntensity.fromName(this[expFluidStereoIntensityKey]),
            fluidStereoMode = FluidStereoMode.fromName(this[expFluidStereoModeKey]),
            fluidFlowSpeed = (this[expFluidFlowSpeedKey] ?: defaults.experimental.fluidFlowSpeed).coerceIn(0f, 1f),
            fluidStereoWarningAck = this[expFluidStereoAckKey] ?: defaults.experimental.fluidStereoWarningAck,
            spatialAudioEnabled = this[expSpatialKey] ?: defaults.experimental.spatialAudioEnabled,
            spatialWidth = (this[expSpatialWidthKey] ?: defaults.experimental.spatialWidth).coerceIn(0f, 1f),
            spatialAudioWarningAck = this[expSpatialAckKey] ?: defaults.experimental.spatialAudioWarningAck,
            skullCrusherEnabled = this[expSkullCrusherKey] ?: defaults.experimental.skullCrusherEnabled,
            skullCrusherIntensity = SkullCrusherIntensity.fromName(this[expSkullCrusherIntensityKey]),
            skullCrusherBassLevel = (this[expSkullCrusherBassLevelKey] ?: defaults.experimental.skullCrusherBassLevel).coerceIn(0f, 1f),
            skullCrusherWarningAck = this[expSkullCrusherAckKey] ?: defaults.experimental.skullCrusherWarningAck
        ),
        artworkResolution = this[artworkResolutionKey] ?: defaults.artworkResolution,
        fullScreenArtwork = this[fullScreenArtworkKey] ?: defaults.fullScreenArtwork,
        animatedArtwork = this[animatedArtworkKey] ?: defaults.animatedArtwork,
        motionArtwork = this[motionArtworkKey] ?: defaults.motionArtwork,
        albumAppleLayout = this[albumAppleLayoutKey] ?: defaults.albumAppleLayout,
        albumColorMode = this[albumColorModeKey] ?: defaults.albumColorMode,
        albumColorStrength = (this[albumColorStrengthKey] ?: defaults.albumColorStrength).coerceIn(0.2f, 1f),
        albumArtFade = (this[albumArtFadeKey] ?: defaults.albumArtFade).coerceIn(0.2f, 0.8f),
        albumTrackStyle = this[albumTrackStyleKey] ?: defaults.albumTrackStyle,
        classicAmoledBackground = this[classicAmoledKey] ?: defaults.classicAmoledBackground,
        gradientBlurCanvas = this[gradientBlurCanvasKey] ?: defaults.gradientBlurCanvas,
        streamMotionArtwork = this[streamMotionArtworkKey] ?: defaults.streamMotionArtwork,
        customCanvasVideoUri = this[customCanvasVideoUriKey] ?: defaults.customCanvasVideoUri,
        miniPlayerSquircle = this[miniPlayerSquircleKey] ?: defaults.miniPlayerSquircle,
        miniSeekStyle = this[miniSeekStyleKey] ?: defaults.miniSeekStyle,
        miniPlayerEdgeArt = this[miniPlayerEdgeArtKey] ?: defaults.miniPlayerEdgeArt,
        resumeLastSession = this[resumeLastSessionKey] ?: defaults.resumeLastSession,
        resumeAfterInterruption = this[resumeAfterInterruptionKey] ?: defaults.resumeAfterInterruption
    )

    val userSettings: Flow<UserSettings> = context.pulseDataStore.data.map { it.toUserSettings() }

    suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        context.pulseDataStore.edit { prefs ->
            val current = prefs.toUserSettings()
            val updated = transform(current)

            prefs[userNameKey] = updated.userName
            prefs[hasCompletedOnboardingKey] = updated.hasCompletedOnboarding
            prefs[isGuestModeKey] = updated.isGuestMode
            prefs[suppressLoginPromptKey] = updated.suppressLoginPrompt
            prefs[preferredEntryExperienceKey] = updated.preferredEntryExperience

            prefs[uiThemeKey] = updated.uiTheme
            prefs[liquidGlassKey] = updated.liquidGlassEnabled
            prefs[iosTranslucentMaterialKey] = updated.iosTranslucentMaterial
            prefs[lightweightEffectsKey] = updated.lightweightEffects
            prefs[themeModeKey] = updated.themeMode
            prefs[dynamicWallpaperKey] = updated.dynamicWallpaperEnabled
            prefs[paletteKey] = updated.selectedPalette
            prefs[albumArtExtractionKey] = updated.albumArtExtractionEnabled
            prefs[tactileHapticsKey] = updated.tactileHapticsEnabled
            prefs[useBoldFontsKey] = updated.useBoldFonts
            prefs[hideNavigationTabsKey] = updated.hideNavigationTabs
            prefs[floatingDockNavigationKey] = updated.floatingDockNavigation
            prefs[playerLayoutPresetKey] = updated.playerLayoutPreset
            prefs[miniPlayerSwipeSkipKey] = updated.miniPlayerSwipeSkip
            prefs[miniPlayerCoverOpensLyricsKey] = updated.miniPlayerCoverOpensLyrics
            prefs[showAdvancedSettingsKey] = updated.showAdvancedSettings
            prefs[hasAskedForNameKey] = updated.hasAskedForName
            prefs[preferredOutputKeyKey] = updated.preferredOutputKey

            prefs[atmosEnabledKey] = updated.atmosEnabled
            prefs[atmosAddonUrlKey] = updated.atmosAddonUrl.trim()
            prefs[streamingQualityKey] = updated.streamingQuality
            prefs[autoStreamingKey] = updated.autoStreamingQuality
            prefs[wifiQualityKey] = updated.wifiQuality
            prefs[mobileQualityKey] = updated.mobileQuality
            prefs[autoUpgradeHiResKey] = updated.autoUpgradeHiRes
            prefs[bitPerfectDacKey] = updated.bitPerfectDac
            prefs[usbDirectOutputKey] = updated.usbDirectOutput
            prefs[usbDirectBufferMsKey] = updated.usbDirectBufferMs
            prefs[usbDirectFixedVolumeKey] = updated.usbDirectFixedVolume
            prefs[soundPreampKey] = updated.soundPreampDb
            prefs[soundPureDirectKey] = updated.soundPureDirect
            prefs[soundStudioClarityKey] = updated.soundStudioClarity
            prefs[soundClarityStrengthKey] = updated.soundClarityStrength
            prefs[soundPreferJioSaavnKey] = updated.soundPreferJioSaavn
            prefs[soundBassPunchKey] = updated.soundBassPunch
            prefs[soundOriginalQualityKey] = updated.soundOriginalQuality
            prefs[soundPreferUsbKey] = updated.soundPreferUsbDac
            prefs[soundHiResKey] = updated.soundHiResOutput
            prefs[equalizerKey] = updated.equalizerEnabled
            prefs[equalizerPresetKey] = updated.equalizerPreset
            prefs[autoEqEnabledKey] = updated.autoEqEnabled
            prefs[autoEqNameKey] = updated.autoEqName
            prefs[autoEqProfileKey] = updated.autoEqProfile
            prefs[autoEqStrengthKey] = updated.autoEqStrength
            prefs[autoEqPathKey] = updated.autoEqPath
            prefs[customEqEnabledKey] = updated.customEqEnabled
            prefs[customEqKey] = updated.customEq
            prefs[eqDeviceProfilesKey] = updated.eqDeviceProfiles
            prefs[eqDeviceArchiveKey] = updated.eqDeviceArchive
            prefs[eqAutoSwitchKey] = updated.eqAutoSwitch
            prefs[eqManualOutputKey] = updated.eqManualOutput
            prefs[trackEqPresetsKey] = encodeTrackEq(updated.trackEqPresets)
            prefs[audioNormalizationKey] = updated.audioNormalization
            prefs[loudnessTargetLufsKey] = updated.loudnessTargetLufs
            prefs[playbackSpeedKey] = updated.playbackSpeed
            prefs[playbackPitchKey] = updated.playbackPitch
            prefs[inAppGlassVolumeKey] = updated.inAppGlassVolume
            prefs[skipSilenceKey] = updated.skipSilence
            prefs[skipIntrosOutrosKey] = updated.skipIntrosOutros
            prefs[sleepTimerKey] = updated.sleepTimerMinutes
            prefs[autoRetryOnNetworkKey] = updated.autoRetryOnNetwork
            prefs[prefetchOnMobileDataKey] = updated.prefetchOnMobileData
            prefs[offlineModeKey] = updated.offlineMode
            prefs[downloadWifiOnlyKey] = updated.downloadWifiOnly

            prefs[crossfadeKey] = updated.crossfadeSeconds
            prefs[crossfadeCurveKey] = updated.crossfadeCurve
            prefs[djTransitionKey] = updated.djTransition
            prefs[automixKey] = updated.automixEnabled
            prefs[backgroundPlaybackKey] = updated.backgroundPlayback
            prefs[shuffleUnplayedKey] = updated.shuffleUnplayedFirst
            prefs[autoplaySimilarSongsKey] = updated.autoplaySimilarSongs
            prefs[autoClearPlayedTracksKey] = updated.autoClearPlayedTracks
            prefs[playbackStartDelayMsKey] = updated.playbackStartDelayMs

            prefs[lyricsFontScaleKey] = updated.lyricsFontScale
            prefs[lyricsOffsetKey] = updated.lyricsOffsetMs
            prefs[romanizationKey] = updated.romanizationEnabled
            prefs[lyricsTranslationKey] = updated.lyricsTranslationEnabled
            prefs[lyricsStyleKey] = updated.lyricsAnimationStyle
            prefs[lyricsFlowColorModeKey] = updated.lyricsFlowColorMode
            prefs[appLogoKey] = updated.appLogo
            prefs[lyricsTextStyleKey] = updated.lyricsTextStyle
            prefs[lyricsBackdropStyleKey] = updated.lyricsBackdropStyle
            prefs[animatedFluidLyricsArtworkKey] = updated.animatedFluidLyricsArtwork
            prefs[lyricsSourceKey] = updated.lyricsSource

            prefs[localSongsKey] = updated.localSongsEnabled
            prefs[downloadQualityKey] = updated.downloadQuality
            prefs[customDownloadFolderKey] = updated.customDownloadFolder
            prefs[cacheLimitKey] = updated.cacheLimitGb
            prefs[cacheLikedKey] = updated.cacheLikedSongs
            prefs[cacheTopPlayedKey] = updated.cacheTopPlayedSongs
            prefs[syncYouTubeKey] = updated.syncYouTube

            prefs[lastFmKey] = updated.lastFmScrobbler
            prefs[spotifyCanvasKey] = updated.spotifyCanvas
            prefs[spotifyLyricsKey] = updated.spotifyLyrics
            prefs[discordRpcKey] = updated.discordRichPresence
            prefs[globalTelemetryKey] = updated.globalTelemetry

            prefs[experimentalLyricsV2Key] = updated.experimentalLyricsV2
            prefs[expMasterKey] = updated.experimental.masterEnabled
            prefs[expFluidStereoKey] = updated.experimental.fluidStereoEnabled
            prefs[expFluidStereoIntensityKey] = updated.experimental.fluidStereoIntensity.name
            prefs[expFluidStereoModeKey] = updated.experimental.fluidStereoMode.name
            prefs[expFluidFlowSpeedKey] = updated.experimental.fluidFlowSpeed.coerceIn(0f, 1f)
            prefs[expFluidStereoAckKey] = updated.experimental.fluidStereoWarningAck
            prefs[expSpatialKey] = updated.experimental.spatialAudioEnabled
            prefs[expSpatialWidthKey] = updated.experimental.spatialWidth.coerceIn(0f, 1f)
            prefs[expSpatialAckKey] = updated.experimental.spatialAudioWarningAck
            prefs[expSkullCrusherKey] = updated.experimental.skullCrusherEnabled
            prefs[expSkullCrusherIntensityKey] = updated.experimental.skullCrusherIntensity.name
            prefs[expSkullCrusherBassLevelKey] = updated.experimental.skullCrusherBassLevel.coerceIn(0f, 1f)
            prefs[expSkullCrusherAckKey] = updated.experimental.skullCrusherWarningAck
            prefs[artworkResolutionKey] = updated.artworkResolution
            prefs[fullScreenArtworkKey] = updated.fullScreenArtwork
            prefs[animatedArtworkKey] = updated.animatedArtwork
            prefs[motionArtworkKey] = updated.motionArtwork
            prefs[albumAppleLayoutKey] = updated.albumAppleLayout
            prefs[albumColorModeKey] = updated.albumColorMode
            prefs[albumColorStrengthKey] = updated.albumColorStrength.coerceIn(0.2f, 1f)
            prefs[albumArtFadeKey] = updated.albumArtFade.coerceIn(0.2f, 0.8f)
            prefs[albumTrackStyleKey] = updated.albumTrackStyle
            prefs[classicAmoledKey] = updated.classicAmoledBackground
            prefs[gradientBlurCanvasKey] = updated.gradientBlurCanvas
            prefs[streamMotionArtworkKey] = updated.streamMotionArtwork
            prefs[customCanvasVideoUriKey] = updated.customCanvasVideoUri
            prefs[miniPlayerSquircleKey] = updated.miniPlayerSquircle
            prefs[miniSeekStyleKey] = updated.miniSeekStyle
            prefs[miniPlayerEdgeArtKey] = updated.miniPlayerEdgeArt
            prefs[resumeLastSessionKey] = updated.resumeLastSession
            prefs[resumeAfterInterruptionKey] = updated.resumeAfterInterruption
        }
    }
}
