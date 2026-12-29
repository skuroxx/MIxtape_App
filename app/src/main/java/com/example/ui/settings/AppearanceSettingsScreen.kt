package com.example.ui.settings

import androidx.compose.foundation.background
import com.example.ui.screens.AlbumColorModes
import com.example.ui.screens.AlbumTrackStyles
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dock
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Square
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.UserSettings
import com.example.ui.theme.ArtworkResolutionOptions
import com.example.ui.theme.LyricsTextStyleOptions
import com.example.ui.theme.PresetPalettes
import com.example.ui.theme.UiThemeOptions

@Composable
fun AppearanceSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "Appearance & Visuals",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                SettingCategoryHeader(title = "Theme & Typography")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingDropdownRow(
                    title = "Theme mode",
                    description = "System follows your phone. AMOLED uses pure black.",
                    leadingIcon = Icons.Default.DarkMode,
                    options = listOf("System", "Light", "Dark", "AMOLED"),
                    selected = settings.themeMode.takeIf { it in listOf("System", "Light", "Dark", "AMOLED") } ?: "AMOLED",
                    optionLabel = { it },
                    onSelect = { onUpdateSettings(settings.copy(themeMode = it)) }
                )
            }
                    SettingSlot {
                val activeUiTheme = com.example.ui.theme.normalizeUiTheme(settings.uiTheme)
                SettingDropdownRow(
                    title = "UI Theme",
                    description = "Glass UI uses Liquid Glass and floating pills. Material 3 uses expressive tonal Material 3 surfaces everywhere.",
                    leadingIcon = Icons.Default.Palette,
                    options = UiThemeOptions,
                    selected = activeUiTheme,
                    optionLabel = { it },
                    optionSubtitle = { option ->
                        if (com.example.ui.theme.isMaterial3UiTheme(option)) "Material 3 Expressive tonal surfaces, wavy loaders & squircle shapes"
                        else "Frosted Glass UI with liquid refraction"
                    },
                    onSelect = { onUpdateSettings(settings.copy(uiTheme = it)) }
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Lyrics text style",
                    description = "Choose typography personality for synced and static lyrics",
                    leadingIcon = Icons.Default.FormatBold,
                    options = LyricsTextStyleOptions,
                    selected = settings.lyricsTextStyle.takeIf { it in LyricsTextStyleOptions } ?: LyricsTextStyleOptions.first(),
                    optionLabel = { it },
                    onSelect = { onUpdateSettings(settings.copy(lyricsTextStyle = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Bold Fonts & Rich Typography",
                    description = "Makes all headings, body text and synchronized lyrics thicker and bolder",
                    leadingIcon = Icons.Default.FormatBold,
                    checked = settings.useBoldFonts,
                    onCheckedChange = { onUpdateSettings(settings.copy(useBoldFonts = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Adapt to song colours",
                    description = "On: the app takes the colour of the cover that is playing. Off: your accent palette is used everywhere.",
                    leadingIcon = Icons.Default.ColorLens,
                    checked = settings.albumArtExtractionEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(albumArtExtractionEnabled = it)) }
                )
            }
                    SettingSlot {
                val paletteNames = PresetPalettes.keys.toList()
                SettingDropdownRow(
                    title = "Accent palette",
                    description = if (settings.albumArtExtractionEnabled) "Choosing a palette turns off song colours so it can show" else "Used for buttons, sliders and highlights",
                    leadingIcon = Icons.Default.Palette,
                    options = paletteNames,
                    selected = settings.selectedPalette.takeIf { it in paletteNames } ?: paletteNames.first(),
                    optionLabel = { it },
                    optionLeading = { name ->
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(PresetPalettes[name] ?: Color.Gray)
                        )
                    },
                    onSelect = { onUpdateSettings(settings.copy(selectedPalette = it, albumArtExtractionEnabled = false)) }
                )
            }
                    SettingSlot {
                val isMaterial3 = com.example.ui.theme.isMaterial3UiTheme(settings.uiTheme)
                SettingSwitchRow(
                    title = "iOS-Style Translucent Material",
                    description = if (isMaterial3) "Managed by Glass UI. Material 3 Expressive uses tonal surfaces." else "On: frosted Glass UI & fluid translucency. Off: static solid surfaces everywhere.",
                    leadingIcon = Icons.Default.BlurOn,
                    checked = settings.iosTranslucentMaterial,
                    enabled = !isMaterial3 && !settings.lightweightEffects,
                    disabledReason = if (isMaterial3) "Not available with the Material 3 UI theme. Switch UI Theme to Glass UI first." else "Turn off Lightweight effects first.",
                    onCheckedChange = { onUpdateSettings(settings.copy(iosTranslucentMaterial = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Lightweight / Classic Effects",
                    description = "Turn off live Haze blur, Liquid Glass refraction, and GPU swirl shaders for locked 60/120fps and lower battery use",
                    leadingIcon = Icons.Default.Speed,
                    checked = settings.lightweightEffects,
                    onCheckedChange = { onUpdateSettings(settings.copy(lightweightEffects = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Dynamic Song Wallpaper",
                    description = "Tint background atmosphere, seekbars, and glows with current song colors",
                    leadingIcon = Icons.Default.ColorLens,
                    checked = settings.dynamicWallpaperEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(dynamicWallpaperEnabled = it)) }
                )
            }
                }
            }

            item {
                AppLogoPickerRow(
                    selectedName = settings.appLogo,
                    onSelect = { onUpdateSettings(settings.copy(appLogo = it)) }
                )
            }

            item {
                SettingCategoryHeader(title = "Navigation & Dock")
            }

            item {
                SettingGroup {
                    SettingSlot {
                val isMaterial3 = com.example.ui.theme.isMaterial3UiTheme(settings.uiTheme)
                SettingSwitchRow(
                    title = "Modern Floating Docks Navigation",
                    description = if (isMaterial3) "Material 3 Expressive uses a floating Material 3 navigation bar." else "Floating pill dock that hovers above the bottom navigation margin",
                    leadingIcon = Icons.Default.Dock,
                    checked = settings.floatingDockNavigation,
                    enabled = !isMaterial3,
                    disabledReason = "Not available with the Material 3 UI theme. Switch UI Theme to Glass UI first.",
                    onCheckedChange = { onUpdateSettings(settings.copy(floatingDockNavigation = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Hide Navigation Tabs",
                    description = "Hide bottom tabs for an edge-to-edge, distraction-free viewing experience",
                    leadingIcon = Icons.Default.VisibilityOff,
                    checked = settings.hideNavigationTabs,
                    onCheckedChange = { onUpdateSettings(settings.copy(hideNavigationTabs = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Edge to Edge Mini Player Artwork",
                    description = "Let the cover fill the end of the mini player. Off puts it inside with a margin",
                    leadingIcon = Icons.Default.Animation,
                    checked = settings.miniPlayerEdgeArt,
                    onCheckedChange = { onUpdateSettings(settings.copy(miniPlayerEdgeArt = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Square Mini Player Artwork",
                    enabled = !settings.miniPlayerEdgeArt,
                    disabledReason = "Turn off Edge to Edge Mini Player Artwork first.",
                    description = "Use a square cover in the mini player instead of a circle",
                    leadingIcon = Icons.Default.Square,
                    checked = settings.miniPlayerSquircle,
                    onCheckedChange = { onUpdateSettings(settings.copy(miniPlayerSquircle = it)) }
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Mini Player Seekbar",
                    description = "Show song progress as a ring around the cover, a half ring, a bottom line, or not at all",
                    leadingIcon = Icons.Default.Animation,
                    options = com.example.data.model.MiniSeekStyle.entries,
                    selected = com.example.data.model.MiniSeekStyle.from(settings.miniSeekStyle),
                    optionLabel = { it.label },
                    optionSubtitle = { it.blurb },
                    onSelect = { onUpdateSettings(settings.copy(miniSeekStyle = it.name)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Swipe Mini Player to Skip",
                    description = "Swipe left/right on the mini player to change tracks, or swipe down to pause",
                    leadingIcon = Icons.Default.Animation,
                    checked = settings.miniPlayerSwipeSkip,
                    onCheckedChange = { onUpdateSettings(settings.copy(miniPlayerSwipeSkip = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Tap Mini Player Cover for Lyrics",
                    description = "Tapping the mini player cover opens Now Playing straight to live lyrics",
                    leadingIcon = Icons.Default.Image,
                    checked = settings.miniPlayerCoverOpensLyrics,
                    onCheckedChange = { onUpdateSettings(settings.copy(miniPlayerCoverOpensLyrics = it)) }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Artwork & Dynamic Canvas")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingDropdownRow(
                    title = "Artwork Resolution",
                    description = "Choose cover art sharpness. Lower resolutions reduce RAM and GPU usage.",
                    leadingIcon = Icons.Default.Image,
                    options = ArtworkResolutionOptions,
                    selected = settings.artworkResolution.takeIf { it in ArtworkResolutionOptions } ?: ArtworkResolutionOptions.first(),
                    optionLabel = { it },
                    onSelect = {
                        coil.Coil.imageLoader(context).memoryCache?.clear()
                        com.example.data.model.ArtworkRegistry.version.intValue =
                            com.example.data.model.ArtworkRegistry.version.intValue + 1
                        onUpdateSettings(settings.copy(artworkResolution = it))
                    }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Full-Screen Edge-to-Edge Artwork",
                    description = "Bleed static and animated cover art edge-to-edge behind the player controls",
                    leadingIcon = Icons.Default.Image,
                    checked = settings.fullScreenArtwork,
                    onCheckedChange = { onUpdateSettings(settings.copy(fullScreenArtwork = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "AMOLED Black (Classic Artwork)",
                    description = "Pure black Now Playing background when edge-to-edge artwork is off",
                    leadingIcon = Icons.Default.Image,
                    checked = settings.classicAmoledBackground,
                    onCheckedChange = { onUpdateSettings(settings.copy(classicAmoledBackground = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Gradient Blur on Artwork",
                    description = "Soften the lower part of the cover while no video is playing",
                    leadingIcon = Icons.Default.Gradient,
                    checked = settings.gradientBlurCanvas,
                    onCheckedChange = { onUpdateSettings(settings.copy(gradientBlurCanvas = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Tactile Haptics",
                    description = "Subtle tactile click feedback for scrubbing seekbars and tapping buttons",
                    leadingIcon = Icons.Default.Vibration,
                    checked = settings.tactileHapticsEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(tactileHapticsEnabled = it)) }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Album Screen")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSwitchRow(
                    title = "Album Layout",
                    description = "Square edge-to-edge cover that melts into the cover colour, centred title, Shuffle / Play / Add buttons. Off = the classic album header",
                    leadingIcon = Icons.Default.Album,
                    checked = settings.albumAppleLayout,
                    onCheckedChange = { onUpdateSettings(settings.copy(albumAppleLayout = it)) }
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Album Colour",
                    description = "Where the album page colour comes from: the cover as it is, a more vivid version, a dark tint of it, or plain black",
                    leadingIcon = Icons.Default.ColorLens,
                    options = AlbumColorModes,
                    selected = settings.albumColorMode.takeIf { it in AlbumColorModes } ?: AlbumColorModes.first(),
                    optionLabel = { it },
                    enabled = settings.albumAppleLayout,
                    disabledReason = "Turn on Album Layout first.",
                    onSelect = { onUpdateSettings(settings.copy(albumColorMode = it)) }
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Album Track Rows",
                    description = "Show a track number or a small cover at the start of each song",
                    leadingIcon = Icons.Default.FormatListNumbered,
                    options = AlbumTrackStyles,
                    selected = settings.albumTrackStyle.takeIf { it in AlbumTrackStyles } ?: AlbumTrackStyles.first(),
                    optionLabel = { it },
                    enabled = settings.albumAppleLayout,
                    disabledReason = "Turn on Album Layout first.",
                    onSelect = { onUpdateSettings(settings.copy(albumTrackStyle = it)) }
                )
            }
                }
            }
        }
    }
}
