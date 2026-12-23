package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreTime
import androidx.compose.material.icons.filled.Source
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.UserSettings

@Composable
fun LyricsSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit
) {
    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "Lyrics",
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
                SettingCategoryHeader(title = "Display & 60 FPS Engine")
            }

            item {
                val scales = listOf(0.85f, 1.0f, 1.15f, 1.30f)
                val nextScale = scales[(scales.indexOf(settings.lyricsFontScale) + 1).coerceAtLeast(0) % scales.size]
                SettingRow(
                    title = "Font Size Scale",
                    description = "${(settings.lyricsFontScale * 100).toInt()}% scale factor",
                    leadingIcon = Icons.Default.FormatSize,
                    onClick = { onUpdateSettings(settings.copy(lyricsFontScale = nextScale)) },
                    trailing = {
                        Text(
                            text = "${(settings.lyricsFontScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                SettingSwitchRow(
                    title = "Bold Lyrics Typography",
                    description = "Make active and background lyric words bolder and more legible",
                    leadingIcon = Icons.Default.FormatBold,
                    checked = settings.useBoldFonts,
                    onCheckedChange = { onUpdateSettings(settings.copy(useBoldFonts = it)) }
                )
            }

            item {
                SettingSwitchRow(
                    title = "Animated Fluid Rotating Artwork in Lyrics",
                    description = "Show rotating album artwork floating in lyrics view with ambient fluid gradient backdrop",
                    leadingIcon = Icons.Default.Animation,
                    checked = settings.animatedFluidLyricsArtwork,
                    onCheckedChange = { onUpdateSettings(settings.copy(animatedFluidLyricsArtwork = it)) }
                )
            }

            item {
                val animations = listOf("Apple Fluid (60 FPS)", "Static Clean")
                val currentAnim = animations.indexOfFirst { settings.lyricsAnimationStyle.startsWith(it.substringBefore(" (")) }
                    .let { if (it < 0) 0 else it }
                val nextAnim = animations[(currentAnim + 1) % animations.size]
                SettingRow(
                    title = "Animation & Syllable Engine",
                    description = if (settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)) {
                        "Static Clean"
                    } else {
                        "Apple Fluid (60 FPS)"
                    },
                    leadingIcon = Icons.Default.Speed,
                    onClick = { onUpdateSettings(settings.copy(lyricsAnimationStyle = nextAnim)) },
                    trailing = {
                        Text(
                            text = if (settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)) "Static" else "Apple",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                val colorOptions = com.example.ui.theme.LyricsFlowColorOptions
                val selectedColor = colorOptions.firstOrNull {
                    it.equals(settings.lyricsFlowColorMode, ignoreCase = true)
                } ?: colorOptions.first()
                SettingDropdownRow(
                    title = "Lyrics Color",
                    description = "Choose Song Color, White, or any App Theme color for active lyrics",
                    leadingIcon = Icons.Default.ColorLens,
                    options = colorOptions,
                    selected = selectedColor,
                    optionLabel = { it },
                    optionLeading = { name ->
                        val dotColor = when {
                            name.equals("Song Color", ignoreCase = true) -> MaterialTheme.colorScheme.primary
                            name.equals("White", ignoreCase = true) -> Color.White
                            else -> com.example.ui.theme.PresetPalettes[name] ?: Color.Gray
                        }
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    },
                    onSelect = { onUpdateSettings(settings.copy(lyricsFlowColorMode = it)) }
                )
            }

            item {
                SettingCategoryHeader(title = "Sync & Timing")
            }

            item {
                val offsets = listOf(-500, -250, 0, 250, 500)
                val nextOffset = offsets[(offsets.indexOf(settings.lyricsOffsetMs) + 1).coerceAtLeast(0) % offsets.size]
                SettingRow(
                    title = "Time Sync Offset",
                    description = if (settings.lyricsOffsetMs == 0) "Synchronized" else "${settings.lyricsOffsetMs} ms shift",
                    leadingIcon = Icons.Default.MoreTime,
                    onClick = { onUpdateSettings(settings.copy(lyricsOffsetMs = nextOffset)) },
                    trailing = {
                        Text(
                            text = "${settings.lyricsOffsetMs}ms",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                SettingCategoryHeader(title = "Language & Multi-Lingual")
            }

            item {
                SettingSwitchRow(
                    title = "Romanization",
                    description = "Convert Romaji, Pinyin, Hangul, and Cyrillic to phonetic Latin script",
                    leadingIcon = Icons.Default.Language,
                    checked = settings.romanizationEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(romanizationEnabled = it)) }
                )
            }

            item {
                SettingSwitchRow(
                    title = "Translations",
                    description = "Render translated lines underneath synchronized lyrics when available",
                    leadingIcon = Icons.Default.Translate,
                    checked = settings.lyricsTranslationEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(lyricsTranslationEnabled = it)) }
                )
            }

            item {
                SettingCategoryHeader(title = "Provider Pipeline & Fallback")
            }

            item {
                val sources = listOf("Auto", "LyricsPlus", "LRCLIB", "SimpMusic", "BetterLyrics", "NetEase", "Spotify")
                val nextSource = sources[(sources.indexOf(settings.lyricsSource) + 1).coerceAtLeast(0) % sources.size]
                SettingRow(
                    title = "Preferred Provider / Fallback",
                    description = "Prioritize provider for synced TTML / LRC timestamps with robust LRCLIB fallback",
                    leadingIcon = Icons.Default.Source,
                    onClick = { onUpdateSettings(settings.copy(lyricsSource = nextSource)) },
                    trailing = {
                        Text(
                            text = settings.lyricsSource,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
        }
    }
}
