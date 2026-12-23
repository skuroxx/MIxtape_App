package com.example.ui.screens

import com.example.ui.theme.playerInk
import com.example.data.model.displayArtists
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TrackItem
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.model.UserSettings
import com.example.ui.components.pressScale
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LikeHeartButton

/** What fills the screen behind the lyrics. */
internal enum class LyricsBackdropStyle(val label: String) {
    /** Cover colours drifting slowly (the default). */
    FLUID("Fluid"),

    /** The blurred cover, standing still. */
    COVER("Cover"),

    /** A flat wash of the song colour. */
    COLOUR("Colour"),

    /** Pure pitch-black AMOLED background (#000000). */
    AMOLED("AMOLED");

    companion object {
        fun fromLabel(label: String): LyricsBackdropStyle =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: FLUID
    }
}

/**
 * Top of the lyrics page: small cover, title and artist on the left, like / share / more on the right.
 * Share opens the Select lines panel (the share sheet there also carries the song link).
 */
@Composable
internal fun LyricsPageHeader(
    track: TrackItem,
    artworkUrl: String,
    isLiked: Boolean,
    accentColor: Color,
    onToggleLike: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
    onArtworkClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().height(64.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onArtworkClick)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                url = artworkUrl,
                contentDescription = track.title,
                decodeSizePx = 200,
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(10.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    com.example.ui.components.MarqueeText(
                        text = track.title,
                        color = playerInk,
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium.copy(
                            fontFamily = com.example.ui.theme.MontserratFamily,
                            fontSize = 18.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.isExplicit) {
                        com.example.ui.components.ExplicitBadge(
                            size = 13.dp,
                            fontSize = 8.sp,
                            containerColor = playerInk.copy(alpha = 0.10f),
                            contentColor = playerInk.copy(alpha = 0.80f)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                com.example.ui.components.MarqueeText(
                    text = displayArtists(track.artist),
                    color = playerInk.copy(alpha = 0.72f),
                    fontSize = 14.5.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        LikeHeartButton(
            isLiked = isLiked,
            likedTint = accentColor,
            unlikedTint = playerInk,
            contentDescription = "Like",
            burstKey = track.videoId,
            onClick = onToggleLike,
            iconSize = 26.dp
        )
        IconButton(onClick = onMore) {
            Icon(Icons.Filled.MoreHoriz, "More", tint = playerInk, modifier = Modifier.size(26.dp))
        }
    }
}

/**
 * Quick-action button floating over the lyrics, bottom right: one tap opens [LyricsQuickSettingsSheet].
 * Frosted look with a spring press, so it reads as a control and not as decoration.
 */
@Composable
internal fun LyricsStyleButton(accentColor: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f))
            .background(accentColor.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape)
            .pressScale(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Tune, "Lyrics quick settings", tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

private val QuickAnimationStyles = listOf("Apple Fluid", "Static Clean")

/**
 * Lyrics quick settings: everything people actually reach for while a song is playing (look, size, sync, language,
 * animation), applied immediately and saved, with a shortcut to the full Settings > Lyrics page.
 * The scrim is nearly clear so the lyrics stay visible behind the sheet while you adjust them.
 */
@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun LyricsQuickSettingsSheet(
    settings: UserSettings,
    backdrop: LyricsBackdropStyle,
    onBackdrop: (LyricsBackdropStyle) -> Unit,
    onUpdate: ((UserSettings) -> UserSettings) -> Unit,
    accentColor: Color,
    onOpenAll: () -> Unit,
    onDismiss: () -> Unit
) {
    // Text size is dragged continuously: keep it local and save immediately on release or 150ms settle.
    var scale by remember(settings.lyricsFontScale) { mutableFloatStateOf(settings.lyricsFontScale) }
    LaunchedEffect(Unit) {
        snapshotFlow { scale }
            .drop(1)
            .debounce(150)
            .collect { v -> onUpdate { it.copy(lyricsFontScale = v) } }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xE6151416),
        contentColor = Color.White,
        scrimColor = Color.Black.copy(alpha = 0.12f),
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Lyrics", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenAll) {
                    Text("All settings", color = accentColor, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = accentColor, modifier = Modifier.size(20.dp))
                }
            }

            QuickLabel("Background")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LyricsBackdropStyle.values().forEach { option ->
                    QuickChip(option.label, option == backdrop) { onBackdrop(option) }
                }
            }

            QuickLabel("Text size", trailing = "${(scale * 100).toInt()}%")
            Slider(
                value = scale,
                onValueChange = { scale = it },
                onValueChangeFinished = { onUpdate { it.copy(lyricsFontScale = scale) } },
                valueRange = 0.8f..1.6f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                )
            )

            // lyric time = player position + offset: a positive offset makes lines appear EARLIER
            QuickLabel(
                "Sync",
                trailing = when {
                    settings.lyricsOffsetMs == 0 -> "In sync"
                    settings.lyricsOffsetMs > 0 -> "${settings.lyricsOffsetMs} ms earlier"
                    else -> "${-settings.lyricsOffsetMs} ms later"
                }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickStepper(Icons.Filled.Remove, "Later") {
                    onUpdate { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs - 50).coerceAtLeast(-3000)) }
                }
                QuickStepper(Icons.Filled.Add, "Earlier") {
                    onUpdate { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs + 50).coerceAtMost(3000)) }
                }
                Spacer(Modifier.weight(1f))
                if (settings.lyricsOffsetMs != 0) {
                    TextButton(onClick = { onUpdate { it.copy(lyricsOffsetMs = 0) } }) {
                        Text("Reset", color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }

            QuickLabel("Animation")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAnimationStyles.forEach { style ->
                    val on = if (style == "Apple Fluid") {
                        !settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)
                    } else {
                        settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)
                    }
                    QuickChip(style, on) { onUpdate { it.copy(lyricsAnimationStyle = style) } }
                }
            }

            QuickLabel("Lyrics color")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                com.example.ui.theme.LyricsFlowColorOptions.forEach { mode ->
                    val on = settings.lyricsFlowColorMode.equals(mode, ignoreCase = true)
                    val swatch = when {
                        mode.equals("Song Color", ignoreCase = true) -> accentColor
                        mode.equals("White", ignoreCase = true) -> Color.White
                        else -> com.example.ui.theme.PresetPalettes[mode] ?: accentColor
                    }
                    QuickColorChip(label = mode, swatchColor = swatch, selected = on) {
                        onUpdate { it.copy(lyricsFlowColorMode = mode) }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            QuickToggle("Bold text", settings.useBoldFonts, accentColor) { v -> onUpdate { it.copy(useBoldFonts = v) } }
            QuickToggle("Moving background", settings.animatedFluidLyricsArtwork, accentColor) { v ->
                onUpdate { it.copy(animatedFluidLyricsArtwork = v) }
            }
            QuickToggle("Romanization", settings.romanizationEnabled, accentColor) { v ->
                onUpdate { it.copy(romanizationEnabled = v) }
            }
            QuickToggle("Translation", settings.lyricsTranslationEnabled, accentColor) { v ->
                onUpdate { it.copy(lyricsTranslationEnabled = v) }
            }
        }
    }
}

@Composable
private fun QuickLabel(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 14.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, fontSize = 14.sp, color = Color.White.copy(alpha = 0.65f))
    }
}

@Composable
private fun QuickColorChip(label: String, swatchColor: Color, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
            .pressScale(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(1.dp, if (selected) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.35f), CircleShape)
        )
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun QuickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
            .pressScale(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun QuickStepper(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.10f))
            .pressScale(pressedScale = 0.92f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.9f))
    }
}

@Composable
private fun QuickToggle(label: String, checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .pressScale(pressedScale = 0.985f, onClick = { onChange(!checked) })
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 16.sp, color = Color.White, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accent,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

/** Small "song info" dialog behind the (i) button of the lyrics page. */
@Composable
internal fun TrackInfoDialog(track: TrackItem, formatLine: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1B1A1D),
        title = { Text(track.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(displayArtists(track.artist), color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (formatLine.isNotBlank()) Text(formatLine, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
