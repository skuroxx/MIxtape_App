package com.example.ui.screens

import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.State
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import kotlinx.coroutines.delay
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.BorderStroke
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
                // same 3 dp as the cover: a rounder row used to shave the cover's left corners only
                .clip(RoundedCornerShape(3.dp))
                .clickable(onClick = onArtworkClick)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                url = artworkUrl,
                contentDescription = track.title,
                decodeSizePx = 200,
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(3.dp)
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
 * Lyrics quick settings: a glass sheet that springs up from the bottom.
 * Everything applies live; the lyrics stay visible above it.
 */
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
    // Kept local while dragging; saved after a short settle and again on release.
    var scale by remember(settings.lyricsFontScale) { mutableFloatStateOf(settings.lyricsFontScale) }
    LaunchedEffect(scale) {
        delay(150)
        if (scale != settings.lyricsFontScale) onUpdate { it.copy(lyricsFontScale = scale) }
    }
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    // the song colour, lifted towards the ink so dark covers still read on the glass
    val accent = lerp(accentColor, ink, 0.28f)
    val onAccent = if (accent.luminance() > 0.45f) Color.Black else Color.White
    val static = settings.lyricsAnimationStyle.startsWith("Static", ignoreCase = true)
    val offset = settings.lyricsOffsetMs
    val enter = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 380f)) }
    fun close(then: () -> Unit) {
        scope.launch {
            enter.animateTo(0f, tween(170))
            then()
        }
    }
    val shape = RoundedCornerShape(32.dp)

    Dialog(onDismissRequest = { close(onDismiss) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { close(onDismiss) } }
                .padding(horizontal = 10.dp)
                .padding(top = 24.dp, bottom = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .graphicsLayer {
                        val p = enter.value
                        translationY = (1f - p) * size.height * 0.6f
                        val s = 0.92f + 0.08f * p
                        scaleX = s
                        scaleY = s
                        alpha = p.coerceIn(0f, 1f)
                    }
                    .clip(shape)
                    .background(lerp(colors.surface, accentColor, 0.14f).copy(alpha = 0.94f))
                    // taps on the card must not reach the dismiss layer behind it
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Lyrics style",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = ink,
                        modifier = Modifier.weight(1f).padding(start = 6.dp)
                    )
                    PanelPill("All settings", ink) { close(onOpenAll) }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(ink.copy(alpha = 0.10f))
                            .pressScale(pressedScale = 0.86f, onClick = { close(onDismiss) }),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.Close, "Close", tint = ink, modifier = Modifier.size(20.dp)) }
                }

                PanelSection("Background", ink) {
                    val options = LyricsBackdropStyle.values()
                    PanelSegments(options.map { it.label }, options.indexOf(backdrop), accent, onAccent, ink) {
                        onBackdrop(options[it])
                    }
                }
                PanelSection("Animation", ink) {
                    PanelSegments(QuickAnimationStyles, if (static) 1 else 0, accent, onAccent, ink) { picked ->
                        onUpdate { it.copy(lyricsAnimationStyle = QuickAnimationStyles[picked]) }
                    }
                }

                PanelSection("Text size", ink, "${(scale * 100).toInt()}%") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("A", color = ink.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = scale,
                            onValueChange = { scale = it },
                            onValueChangeFinished = { onUpdate { it.copy(lyricsFontScale = scale) } },
                            valueRange = 0.8f..1.6f,
                            colors = SliderDefaults.colors(
                                thumbColor = accent, activeTrackColor = accent,
                                inactiveTrackColor = ink.copy(alpha = 0.16f)
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                        )
                        Text("A", color = ink, style = MaterialTheme.typography.titleLarge)
                    }
                }

                PanelSection(
                    "Sync offset", ink,
                    when {
                        offset == 0 -> "In sync"
                        offset > 0 -> "+$offset ms earlier"
                        else -> "$offset ms later"
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PanelPill("− Later", ink, Modifier.weight(1f)) {
                            onUpdate { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs - 50).coerceAtLeast(-3000)) }
                        }
                        PanelPill("Reset", ink) { onUpdate { it.copy(lyricsOffsetMs = 0) } }
                        PanelPill("Earlier +", ink, Modifier.weight(1f)) {
                            onUpdate { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs + 50).coerceAtMost(3000)) }
                        }
                    }
                }

                PanelSection("Lyrics color", ink, settings.lyricsFlowColorMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        com.example.ui.theme.LyricsFlowColorOptions.forEach { mode ->
                            val on = settings.lyricsFlowColorMode.equals(mode, ignoreCase = true)
                            val swatch = when {
                                mode.equals("Song Color", ignoreCase = true) -> accentColor
                                mode.equals("White", ignoreCase = true) -> Color.White
                                else -> com.example.ui.theme.PresetPalettes[mode] ?: accentColor
                            }
                            val dot by animateDpAsState(if (on) 26.dp else 30.dp, spring(dampingRatio = 0.6f), label = "swatch")
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .border(if (on) 2.5.dp else 0.dp, if (on) ink else Color.Transparent, CircleShape)
                                    .clickable { onUpdate { it.copy(lyricsFlowColorMode = mode) } }
                                    .semantics { contentDescription = mode; selected = on },
                                contentAlignment = Alignment.Center
                            ) { Box(Modifier.size(dot).clip(CircleShape).background(swatch)) }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelToggle("Bold text", settings.useBoldFonts, accent, onAccent, ink, Modifier.weight(1f)) {
                        onUpdate { it.copy(useBoldFonts = !it.useBoldFonts) }
                    }
                    PanelToggle("Moving background", settings.animatedFluidLyricsArtwork, accent, onAccent, ink, Modifier.weight(1f)) {
                        onUpdate { it.copy(animatedFluidLyricsArtwork = !it.animatedFluidLyricsArtwork) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelToggle("Romanization", settings.romanizationEnabled, accent, onAccent, ink, Modifier.weight(1f)) {
                        onUpdate { it.copy(romanizationEnabled = !it.romanizationEnabled) }
                    }
                    PanelToggle("Translation", settings.lyricsTranslationEnabled, accent, onAccent, ink, Modifier.weight(1f)) {
                        onUpdate { it.copy(lyricsTranslationEnabled = !it.lyricsTranslationEnabled) }
                    }
                }
            }
        }
    }
}

/** One titled glass tile of the panel. */
@Composable
private fun PanelSection(title: String, ink: Color, value: String? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(ink.copy(alpha = 0.06f))
            .border(1.dp, ink.copy(alpha = 0.08f), shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row {
            val style = MaterialTheme.typography.labelLarge
            Text(title, style = style, color = ink.copy(alpha = 0.66f), modifier = Modifier.weight(1f))
            if (value != null) Text(value, style = style, color = ink)
        }
        content()
    }
}

/** A segmented control whose filled thumb slides to the chosen option. */
@Composable
private fun PanelSegments(
    labels: List<String>,
    selectedIndex: Int,
    accent: Color,
    onAccent: Color,
    ink: Color,
    onSelect: (Int) -> Unit
) {
    val position by animateFloatAsState(
        targetValue = selectedIndex.coerceAtLeast(0).toFloat(),
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
        label = "segment_thumb"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.08f))
            .drawBehind {
                val w = size.width / labels.size
                val inset = 3.dp.toPx()
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(position * w + inset, inset),
                    size = androidx.compose.ui.geometry.Size(w - inset * 2, size.height - inset * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                )
            }
    ) {
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                val on = index == selectedIndex
                Box(
                    Modifier.weight(1f).fillMaxSize().clip(CircleShape)
                        .clickable { onSelect(index) }
                        .semantics { selected = on },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (on) onAccent else ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelPill(label: String, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(36.dp).clip(CircleShape).background(ink.copy(alpha = 0.10f))
            .pressScale(pressedScale = 0.92f, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = ink, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

/** An on / off tile: fills with the song colour and rounds off further when on. */
@Composable
private fun PanelToggle(
    label: String,
    on: Boolean,
    accent: Color,
    onAccent: Color,
    ink: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val fill by animateColorAsState(if (on) accent else ink.copy(alpha = 0.08f), tween(220), label = "toggle_fill")
    val corner by animateDpAsState(if (on) 26.dp else 16.dp, spring(dampingRatio = 0.6f), label = "toggle_corner")
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(corner)).background(fill)
            .pressScale(pressedScale = 0.93f, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (on) onAccent else ink,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}

/** Material 3 Expressive Song Info sheet inspired by LastWave (respects AMOLED / Dark / Light base colors). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackInfoDialog(track: TrackItem, formatLine: String, onDismiss: () -> Unit) {
    val durText = if (track.durationSeconds > 0) {
        val m = track.durationSeconds / 60
        val s = track.durationSeconds % 60
        "%d:%02d".format(m, s)
    } else "—"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header: large rounded artwork + title + artist + format pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ArtworkImage(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    decodeSizePx = 320,
                    modifier = Modifier.size(80.dp),
                    shape = RoundedCornerShape(3.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (formatLine.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = formatLine.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // 2-column quick stat tiles (Album & Duration)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Album", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            track.album.ifBlank { "Single" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Duration", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            durText,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Stream & Audio Specs card
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Stream & Audio Specs",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    InfoSpecRow("Stream", formatLine.ifBlank { "Adaptive" })
                    InfoSpecRow("Explicit", if (track.isExplicit) "Yes" else "No")
                    InfoSpecRow("Source ID", track.videoId)
                }
            }

            androidx.compose.material3.Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Close", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun InfoSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
