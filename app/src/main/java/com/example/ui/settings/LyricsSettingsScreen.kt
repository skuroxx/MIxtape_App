package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreTime
import androidx.compose.material.icons.filled.Source
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.UserSettings
import kotlin.math.roundToInt

/**
 * Material 3 Expressive Lyrics customization panel (aligned with LastWave-Native DESIGN.md):
 * - Live typography preview card reflecting scale, weight, and active highlight colour
 * - Smooth M3 sliders for font scale and timing offset instead of tap-to-cycle rows
 * - Tonal rounded-24dp grouped surfaces with pill chip selectors
 */
@Composable
fun LyricsSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit
) {
    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)

    val colorOptions = com.example.ui.theme.LyricsFlowColorOptions
    val selectedColorName = colorOptions.firstOrNull {
        it.equals(settings.lyricsFlowColorMode, ignoreCase = true)
    } ?: colorOptions.first()
    val previewAccent = when {
        selectedColorName.equals("Song Color", ignoreCase = true) -> MaterialTheme.colorScheme.primary
        selectedColorName.equals("White", ignoreCase = true) -> Color.White
        else -> com.example.ui.theme.PresetPalettes[selectedColorName] ?: MaterialTheme.colorScheme.primary
    }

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Live M3 Expressive Lyrics Preview Card
            item {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "LIVE PREVIEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            letterSpacing = 1.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        val scaledSp = (22f * settings.lyricsFontScale).sp
                        val weight = if (settings.useBoldFonts) FontWeight.ExtraBold else FontWeight.SemiBold
                        Text(
                            text = "Feel the music come alive",
                            fontSize = scaledSp,
                            lineHeight = (27f * settings.lyricsFontScale).sp,
                            fontWeight = weight,
                            color = previewAccent
                        )
                        Text(
                            text = "Every word in perfect rhythm",
                            fontSize = (18f * settings.lyricsFontScale).sp,
                            lineHeight = (23f * settings.lyricsFontScale).sp,
                            fontWeight = if (settings.useBoldFonts) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                        )
                        if (settings.lyricsTranslationEnabled) {
                            Text(
                                text = "Translation line preview",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Display & Typography")
            }

            item {
                SettingGroup {
                    SettingSlot {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Icon(
                                        Icons.Default.FormatSize,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "Font Size Scale",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "${(settings.lyricsFontScale * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Slider(
                                value = settings.lyricsFontScale.coerceIn(0.85f, 1.35f),
                                onValueChange = { raw ->
                                    val snapped = (raw * 20f).roundToInt() / 20f
                                    onUpdateSettings(settings.copy(lyricsFontScale = snapped))
                                },
                                valueRange = 0.85f..1.35f,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                            )
                        }
                    }

                    SettingSlot {
                        SettingSwitchRow(
                            title = "Bold Lyrics Typography",
                            description = "Make active and background lyric words bolder and more legible",
                            leadingIcon = Icons.Default.FormatBold,
                            checked = settings.useBoldFonts,
                            onCheckedChange = { onUpdateSettings(settings.copy(useBoldFonts = it)) }
                        )
                    }

                    SettingSlot {
                        SettingSwitchRow(
                            title = "Animated Fluid Rotating Artwork in Lyrics",
                            description = "Show rotating album artwork floating in lyrics view with ambient fluid gradient backdrop",
                            leadingIcon = Icons.Default.Animation,
                            checked = settings.animatedFluidLyricsArtwork,
                            onCheckedChange = { onUpdateSettings(settings.copy(animatedFluidLyricsArtwork = it)) }
                        )
                    }

                    SettingSlot {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Icon(
                                    Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "Animation & Syllable Engine",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            val options = listOf("Apple Fluid (60 FPS)" to "Apple Fluid", "Static Clean" to "Static Clean")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                options.forEach { (value, label) ->
                                    val selected = if (value.startsWith("Static")) {
                                        settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)
                                    } else {
                                        !settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)
                                    }
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onUpdateSettings(settings.copy(lyricsAnimationStyle = value)) },
                                        label = { Text(label) },
                                        shape = RoundedCornerShape(50),
                                        leadingIcon = if (selected) {
                                            { androidx.compose.material3.Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }
                                        } else null,
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    SettingSlot {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Icon(
                                    Icons.Default.ColorLens,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        "Lyrics Color",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        selectedColorName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                colorOptions.forEach { name ->
                                    val dotColor = when {
                                        name.equals("Song Color", ignoreCase = true) -> MaterialTheme.colorScheme.primary
                                        name.equals("White", ignoreCase = true) -> Color.White
                                        else -> com.example.ui.theme.PresetPalettes[name] ?: Color.Gray
                                    }
                                    val isSelected = name.equals(selectedColorName, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                            .border(
                                                width = if (isSelected) 3.dp else 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                                shape = CircleShape
                                            )
                                            .clickable { onUpdateSettings(settings.copy(lyricsFlowColorMode = name)) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            androidx.compose.material3.Icon(
                                                Icons.Default.Check,
                                                contentDescription = name,
                                                tint = if (name.equals("White", ignoreCase = true)) Color.Black else Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Sync & Timing")
            }

            item {
                SettingGroup {
                    SettingSlot {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Icon(
                                        Icons.Default.MoreTime,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "Time Sync Offset",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    val label = when {
                                        settings.lyricsOffsetMs > 0 -> "+${settings.lyricsOffsetMs} ms"
                                        else -> "${settings.lyricsOffsetMs} ms"
                                    }
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Slider(
                                value = settings.lyricsOffsetMs.coerceIn(-1000, 1000).toFloat(),
                                onValueChange = { raw ->
                                    val snapped = (raw / 50f).roundToInt() * 50
                                    onUpdateSettings(settings.copy(lyricsOffsetMs = snapped))
                                },
                                valueRange = -1000f..1000f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = {
                                    onUpdateSettings(settings.copy(lyricsOffsetMs = (settings.lyricsOffsetMs - 50).coerceAtLeast(-2000)))
                                }) { Text("-50 ms") }
                                TextButton(onClick = {
                                    onUpdateSettings(settings.copy(lyricsOffsetMs = 0))
                                }) { Text("Reset") }
                                TextButton(onClick = {
                                    onUpdateSettings(settings.copy(lyricsOffsetMs = (settings.lyricsOffsetMs + 50).coerceAtMost(2000)))
                                }) { Text("+50 ms") }
                            }
                        }
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Language & Multi-Lingual")
            }

            item {
                SettingGroup {
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Romanization",
                            description = "Convert Romaji, Pinyin, Hangul, and Cyrillic to phonetic Latin script",
                            leadingIcon = Icons.Default.Language,
                            checked = settings.romanizationEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(romanizationEnabled = it)) }
                        )
                    }
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Translations",
                            description = "Render translated lines underneath synchronized lyrics when available",
                            leadingIcon = Icons.Default.Translate,
                            checked = settings.lyricsTranslationEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(lyricsTranslationEnabled = it)) }
                        )
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Provider Pipeline & Fallback")
            }

            item {
                SettingGroup {
                    SettingSlot {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Icon(
                                    Icons.Default.Source,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "Preferred Provider / Fallback",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            val sources = listOf("Auto", "LyricsPlus", "LRCLIB", "SimpMusic", "BetterLyrics", "NetEase", "Spotify")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                sources.forEach { src ->
                                    val selected = settings.lyricsSource.equals(src, ignoreCase = true)
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onUpdateSettings(settings.copy(lyricsSource = src)) },
                                        label = { Text(src) },
                                        shape = RoundedCornerShape(50),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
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
