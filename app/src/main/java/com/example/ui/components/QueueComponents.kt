package com.example.ui.components

import androidx.compose.material.icons.filled.AllInclusive
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.TrackMetadataFormatter
import com.example.data.model.ArtworkRegistry
import com.example.data.model.RepeatModeState
import com.example.data.model.TrackItem

/** "3 songs - 12 min" style length of what is still queued. */
fun formatQueueLength(totalSeconds: Int): String {
    if (totalSeconds <= 0) return ""
    val minutes = (totalSeconds + 30) / 60
    return when {
        minutes < 1 -> "1 min"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} hr ${minutes % 60} min"
    }
}

/**
 * Shuffle / repeat / similar / clear as one row of pills under the "Up Next" title.
 * [expansion] is read inside graphicsLayer only, so dragging the panel never recomposes this row.
 */
@Composable
fun QueueActionRow(
    expansion: () -> Float,
    shuffleOn: Boolean,
    repeatMode: RepeatModeState,
    accent: Color,
    canClear: Boolean,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onRefill: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .graphicsLayer {
                val p = ((expansion() - 0.45f) / 0.4f).coerceIn(0f, 1f)
                alpha = p
                translationY = (1f - p) * 10.dp.toPx()
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QueueChip(label = "Shuffle", icon = Icons.Filled.Shuffle, active = shuffleOn, accent = accent, onClick = onShuffle)
        QueueChip(
            label = when (repeatMode) {
                RepeatModeState.ONE -> "Repeat 1"
                RepeatModeState.ALL -> "Repeat all"
                RepeatModeState.OFF -> "Repeat"
            },
            icon = if (repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
            active = repeatMode != RepeatModeState.OFF,
            accent = accent,
            onClick = onRepeat
        )
        QueueChip(label = "Autoplay", icon = Icons.Filled.AllInclusive, active = AutoplaySwitch.enabled, accent = accent, onClick = { AutoplaySwitch.toggle() })
        Spacer(Modifier.weight(1f))
        QueueChip(label = "Clear", icon = Icons.Filled.Delete, active = false, accent = accent, enabled = canClear, onClick = onClear)
    }
}

@Composable
private fun QueueChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (active) accent else Color.White.copy(alpha = if (pressed) 0.22f else 0.12f),
        animationSpec = tween(220),
        label = "queue_chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (active) (if (accent.luminance() > 0.55f) Color.Black else Color.White) else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(220),
        label = "queue_chip_fg"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium),
        label = "queue_chip_scale"
    )
    Row(
        modifier = Modifier
            .height(38.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.38f
            }
            // M3 tonal pill in every theme (Glass UI included): a filled accent when on, a plain tonal fill when off
            .clip(CircleShape)
            .background(if (active) bg else MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            maxLines = 1,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/** The song that is playing: one highlighted card in the colour of its own cover, pinned above "Next up". */
@Composable
fun QueueNowPlayingCard(
    item: TrackItem,
    isPlaying: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(56.dp)) {
            ArtworkImage(
                url = rememberCanonicalArtUrl(item),
                contentDescription = item.title,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.34f))
            )
            Box(Modifier.align(Alignment.Center).size(22.dp)) {
                AnimatedEqualizerBars(isPlaying = isPlaying, barColor = Color.White)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            SongTitleWithExplicit(
                title = item.title,
                isExplicit = item.isExplicit,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = ink,
                badgeContainerColor = ink.copy(alpha = 0.22f),
                badgeContentColor = ink
            )
            Text(
                text = displayArtists(item.artist),
                color = ink.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
        }
    }
}

@Composable
fun QueueSectionLabel(text: String, trailing: String = "", modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = ink.copy(alpha = 0.92f),
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            modifier = Modifier.weight(1f)
        )
        if (trailing.isNotBlank()) {
            Text(
                text = trailing,
                color = ink.copy(alpha = 0.55f),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp)
            )
        }
    }
}

/** One upcoming song: rounded card row, cover, title, "artist - m:ss" and the reorder handle on the right. */
@Composable
fun QueueTrackRow(
    item: TrackItem,
    dragging: Boolean,
    handleModifier: Modifier,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** "Because you played ..." for songs autoplay added. */
    reason: String? = null,
    /** Colour of the playing cover; tints the card. */
    accent: Color = Color(0xFF2DD4BF),
    onRemove: () -> Unit = {}
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(14.dp)
    var menuOpen by remember { mutableStateOf(false) }
    val lightQueue = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val cardBase = androidx.compose.ui.graphics.lerp(if (lightQueue) Color.White else Color(0xFF101314), accent, if (lightQueue) 0.10f else 0.16f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // one soft card per song, a shade lighter while pressed or being dragged
    val rowColor by animateColorAsState(
        targetValue = when {
            dragging -> androidx.compose.ui.graphics.lerp(cardBase, ink, 0.12f)
            pressed -> androidx.compose.ui.graphics.lerp(cardBase, ink, 0.08f)
            else -> cardBase
        },
        animationSpec = tween(140),
        label = "queue_row_bg"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(rowColor)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            // after clickable, so a long-press drag consumes the release and does not also play the song
            .then(handleModifier)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            url = rememberCanonicalArtUrl(item),
            contentDescription = item.title,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            SongTitleWithExplicit(
                title = item.title,
                isExplicit = item.isExplicit,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = ink,
                badgeContainerColor = ink.copy(alpha = 0.22f),
                badgeContentColor = ink
            )
            val duration = if (item.durationSeconds > 0) TrackMetadataFormatter.formatDurationSeconds(item.durationSeconds) else ""
            Text(
                text = listOf(displayArtists(item.artist), item.album.ifBlank { duration })
                    .filter { it.isNotBlank() }.joinToString(" \u2022 "),
                color = ink.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp), modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
            if (!reason.isNullOrBlank()) {
                Text(
                    text = reason,
                    color = ink.copy(alpha = 0.42f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
                )
            }
        }
        Box {
            androidx.compose.material3.IconButton(onClick = { menuOpen = true }) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "Song options",
                    tint = ink.copy(alpha = 0.7f),
                    modifier = Modifier.size(22.dp)
                )
            }
            androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Play now") },
                    onClick = { menuOpen = false; onClick() }
                )
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Remove from queue") },
                    onClick = { menuOpen = false; onRemove() }
                )
            }
        }
    }
}

/** Shown under the playing song when nothing else is queued. */
@Composable
fun QueueEmptyState(onRefill: () -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
            contentDescription = null,
            tint = ink.copy(alpha = 0.5f),
            modifier = Modifier.size(40.dp)
        )
        Text(
            text = "Nothing queued after this",
            color = ink,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        )
        Text(
            text = "Add songs from anywhere with \"Play next\", or let Mixtape fill the queue with similar songs.",
            color = ink.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp)
        )
        Spacer(Modifier.height(4.dp))
        QueueChip(
            label = "Fill with similar songs",
            icon = Icons.Filled.AutoAwesome,
            active = true,
            accent = ink,
            onClick = onRefill
        )
    }
}


/**
 * Swipe a row sideways to remove it from the queue.
 *
 * Replaces the Material SwipeToDismissBox + AnimatedVisibility combo, which stacked three animations per row and
 * recomposed on every drag frame. Here everything is driven by two Animatables that are only read in graphicsLayer /
 * drawBehind / layout blocks, so the row follows the finger with no recomposition at all:
 *   drag  -> row follows the finger, red bin fades in behind it, a haptic tick marks the "release to remove" point
 *   fling / past the threshold -> row flies off with the finger's velocity, then folds its height away, then removes
 *   otherwise -> springs back
 */
@Composable
fun SwipeToRemoveRow(
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val offset = remember { Animatable(0f) }      // px, finger / fly-off position
    val fold = remember { Animatable(1f) }        // 1 = full height, 0 = gone
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val currentOnRemove by rememberUpdatedState(onRemove)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var armed by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val binColor = remember { Color(0xFFFF453A) }

    LaunchedEffect(removing) {
        if (removing) {
            // the row is gone visually; if the song is still listed a moment later (removal refused), put it back
            delay(900)
            removing = false
            armed = false
            launch { fold.animateTo(1f, tween(220)) }
            offset.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val h = (p.height * fold.value).roundToInt()
                layout(p.width, h) { p.place(0, 0) }
            }
            .clipToBounds()
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .drawBehind {
                // red bin background, only visible while the row is displaced
                val a = (abs(offset.value) / (size.width * 0.28f)).coerceIn(0f, 1f)
                if (a > 0f) {
                    val inX = 12.dp.toPx()
                    val inY = 3.dp.toPx()
                    drawRoundRect(
                        color = binColor.copy(alpha = 0.9f * a),
                        topLeft = Offset(inX, inY),
                        size = Size(size.width - inX * 2, size.height - inY * 2),
                        cornerRadius = CornerRadius(16.dp.toPx())
                    )
                }
            }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = !removing,
                state = rememberDraggableState { delta ->
                    val next = offset.value + delta
                    // UNDISPATCHED: applied before this returns, so the row never lags behind the finger
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(next) }
                    val nowArmed = abs(next) > widthPx * 0.35f
                    if (nowArmed != armed) {
                        armed = nowArmed
                        if (nowArmed) view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                },
                onDragStopped = { velocity ->
                    val w = widthPx
                    val dir = if (offset.value >= 0f) 1f else -1f
                    val flung = abs(velocity) > 1_400f && (velocity > 0f) == (dir > 0f) && abs(offset.value) > w * 0.08f
                    if (abs(offset.value) > w * 0.35f || flung) {
                        removing = true
                        scope.launch {
                            offset.animateTo(
                                targetValue = dir * w * 1.05f,
                                animationSpec = tween(190, easing = FastOutLinearInEasing),
                                initialVelocity = velocity
                            )
                            fold.animateTo(0f, tween(180))
                            currentOnRemove()
                        }
                    } else {
                        armed = false
                        scope.launch {
                            offset.animateTo(
                                0f,
                                spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium),
                                initialVelocity = velocity
                            )
                        }
                    }
                }
            )
    ) {
        // bin icons: left one while dragging right, right one while dragging left
        Icon(
            imageVector = Icons.Filled.Delete,
            contentDescription = "Remove from queue",
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 32.dp)
                .size(26.dp)
                .graphicsLayer {
                    val a = (offset.value / (widthPx * 0.20f)).coerceIn(0f, 1f)
                    alpha = a
                    val sc = 0.6f + 0.4f * a
                    scaleX = sc
                    scaleY = sc
                }
        )
        Icon(
            imageVector = Icons.Filled.Delete,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 32.dp)
                .size(26.dp)
                .graphicsLayer {
                    val a = (-offset.value / (widthPx * 0.20f)).coerceIn(0f, 1f)
                    alpha = a
                    val sc = 0.6f + 0.4f * a
                    scaleX = sc
                    scaleY = sc
                }
        )
        Box(
            Modifier.graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / widthPx * 0.7f).coerceIn(0f, 0.7f)
            }
        ) { content() }
    }
}

/** Mirrors the "Autoplay similar songs" setting so player buttons can show and flip it. */
object AutoplaySwitch {
    var enabled by androidx.compose.runtime.mutableStateOf(true)
    var toggle: () -> Unit = {}
}
