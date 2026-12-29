package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.playerInk
import dev.chrisbanes.haze.HazeState

internal data class PlayerPillTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val selected: Boolean,
    val testTag: String,
    val onClick: () -> Unit
)

/**
 * Bottom 4-tab pill bar (Queue, Lyrics, Audio, Devices):
 * - Glass UI variant: Haze Liquid Glass translucent capsule with hairline dividers matching the reference layout.
 * - Material 3 Expressive variant: floating tonal M3 pill container with spring-animated secondaryContainer selection.
 */
@Composable
internal fun PlayerBottomPillBar(
    hazeState: HazeState,
    queueOpen: Boolean,
    lyricsOpen: Boolean,
    audioOpen: Boolean,
    devicesOpen: Boolean,
    onSelectQueue: () -> Unit,
    onSelectLyrics: () -> Unit,
    onSelectAudio: () -> Unit,
    onSelectDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val tabs = listOf(
        PlayerPillTab("Queue", Icons.AutoMirrored.Filled.QueueMusic, queueOpen, "player_pill_queue", onSelectQueue),
        PlayerPillTab("Lyrics", Icons.Outlined.Lyrics, lyricsOpen, "player_pill_lyrics", onSelectLyrics),
        PlayerPillTab("Audio", Icons.Rounded.GraphicEq, audioOpen, "player_pill_audio", onSelectAudio),
        PlayerPillTab("Devices", Icons.Rounded.Devices, devicesOpen, "player_pill_devices", onSelectDevices)
    )
    if (material3Ui) {
        // Material 3 Expressive capsule bar
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), CircleShape)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val bg by animateColorAsState(
                    targetValue = if (tab.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    animationSpec = spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    ),
                    label = "m3PlayerTabBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (tab.selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(200),
                    label = "m3PlayerTabFg"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (tab.selected) 1.06f else 1f,
                    animationSpec = spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                    ),
                    label = "m3PlayerTabScale"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(bg, CircleShape)
                        .clickable(role = Role.Tab, onClick = tab.onClick)
                        .testTag(tab.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = fg,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = fg,
                        fontSize = 11.sp,
                        fontWeight = if (tab.selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        // Glass UI (v65, reference layout): Devices on the left, a LYRICS pill in the middle, Queue on the right.
        // The Audio shortcut beside Queue was removed; Sound & EQ lives in Settings.
        // No glass panel and no ring behind these: they float straight on the player backdrop.
        val queueTab = tabs[0]
        val lyricsTab = tabs[1]
        val devicesTab = tabs[3]
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.Start) {
                PlayerGlassIconTab(devicesTab)
            }
            PlayerLyricsPill(lyricsTab)
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                PlayerGlassIconTab(queueTab)
            }
        }
    }
}

@Composable
internal fun PlayerGlassIconTab(tab: PlayerPillTab) {
    val fg by animateColorAsState(
        targetValue = if (tab.selected) playerInk else playerInk.copy(alpha = 0.55f),
        animationSpec = tween(180),
        label = "player_icon_tab_fg"
    )
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = tab.onClick)
            .testTag(tab.testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = fg,
            modifier = Modifier.size(25.dp)
        )
    }
}

@Composable
internal fun PlayerLyricsPill(tab: PlayerPillTab) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // One spring drives everything (fill, text, chevron, size) so the pill morphs as a single smooth motion.
    val sel by animateFloatAsState(
        targetValue = if (tab.selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "player_lyrics_sel"
    )
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
        label = "player_lyrics_press"
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                val pop = press * (1f + 0.04f * sel)
                scaleX = pop
                scaleY = pop
            }
            .height(38.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(playerInk.copy(alpha = 0.07f + 0.11f * sel)) }
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = tab.onClick)
            .padding(start = 12.dp + (2 * sel).dp, end = 16.dp + (2 * sel).dp)
            .testTag(tab.testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = null,
            tint = playerInk.copy(alpha = 0.7f + 0.2f * sel),
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { rotationZ = 180f * sel }
        )
        Text(
            text = "LYRICS",
            color = playerInk.copy(alpha = 0.78f + 0.22f * sel),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (1.4f + 0.5f * sel).sp,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}
