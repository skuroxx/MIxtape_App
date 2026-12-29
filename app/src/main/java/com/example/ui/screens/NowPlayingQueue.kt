package com.example.ui.screens

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.QueueDragState
import com.example.ui.components.QueueEmptyState
import com.example.ui.components.QueueTopBar
import com.example.ui.components.QueueTrackRow
import com.example.ui.components.TrackActionsSheet
import com.example.ui.components.formatQueueLength
import kotlinx.coroutines.isActive

@androidx.compose.runtime.Immutable
internal data class QueueRowEntry(val index: Int, val value: TrackItem)

internal val QueueRowShape = RoundedCornerShape(16.dp)

/**
 * The pull-up "Up next" panel with its save dialog and per-song options. [expansionState] stays with the player
 * screen, which also opens the panel from the bottom bar.
 */
@Composable
internal fun BoxScope.QueuePanel(
    playbackState: PlaybackState,
    track: TrackItem,
    expansionState: MutableFloatState,
    travel: Float,
    heightPx: Float,
    expandedTopPx: Float,
    peekPx: Float,
    bottomInsetDp: Dp,
    density: Density,
    dynamicAccent: Color,
    playingSourceLabel: String?,
    savedPlaylists: List<SavedPlaylist>,
    onSettle: (Float, Float) -> Unit,
    onCancelSettle: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onMoreLikeThis: () -> Unit,
    onArtistRadio: (TrackItem) -> Unit,
    onMoveQueueItem: (from: Int, to: Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueueAsPlaylist: ((String, List<TrackItem>) -> Unit)?,
    onAddToPlaylist: ((String, TrackItem) -> Unit)?,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)?
) {
    var expansion by expansionState
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var saveQueueTitle by remember { mutableStateOf("") }
    fun settle(target: Float, velocity: Float = 0f) = onSettle(target, velocity)

    // ---------------------------------------------------------------- queue panel
    val entries = remember(
        playbackState.queue, playbackState.currentIndex, playbackState.shuffleEnabled, playbackState.playedQueueIds
    ) { playbackState.upNext.map { QueueRowEntry(it.index, it.value) } }
    // stable per-row keys (a song can appear twice), so a row keeps its identity while it is dragged
    val keys = remember(entries) {
        val seen = HashMap<String, Int>()
        entries.map { e ->
            val n = (seen[e.value.videoId] ?: 0) + 1
            seen[e.value.videoId] = n
            if (n == 1) e.value.videoId else "${e.value.videoId}#$n"
        }
    }
    val latestEntries by rememberUpdatedState(entries)
    val latestCurrentIndex by rememberUpdatedState(playbackState.currentIndex)
    val latestMove by rememberUpdatedState(onMoveQueueItem)
    val listState = rememberLazyListState()
    val latestKeys by rememberUpdatedState(keys)
    val drag = remember(listState) {
        QueueDragState(
            listState = listState,
            onMove = { from, to ->
                val list = latestEntries
                if (from in list.indices && to in list.indices) latestMove(list[from].index, list[to].index)
            },
            canTarget = { i -> latestEntries.getOrNull(i)?.index.let { it != null && it != latestCurrentIndex } },
            indexOfKey = { latestKeys.indexOf(it) }
        )
    }
    LaunchedEffect(drag.draggingKey) {
        if (drag.draggingKey != null) {
            var last = androidx.compose.runtime.withFrameNanos { it }
            while (isActive) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                drag.autoScrollStep((now - last) / 1_000_000_000f)
                last = now
            }
        }
    }

    val nested = remember(travel) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (drag.draggingKey != null) return Offset.Zero
                val dy = available.y
                if (dy < 0f && expansion < 1f) {          // finger moving up: pull the panel up first
                    val next = (expansion - dy / travel).coerceIn(0f, 1f)
                    val used = (expansion - next) * travel
                    onCancelSettle()
                    expansion = next
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (drag.draggingKey != null) return Offset.Zero
                val dy = available.y
                if (dy > 0f && expansion > 0f) {          // list already at its top: push the panel down
                    val next = (expansion - dy / travel).coerceIn(0f, 1f)
                    val used = (expansion - next) * travel
                    onCancelSettle()
                    expansion = next
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag.draggingKey != null) return Velocity.Zero
                val e = expansion
                if (e > 0f && e < 1f) {
                    val v = available.y
                    val target = when {
                        v < -600f -> 1f
                        v > 600f -> 0f
                        e > 0.5f -> 1f
                        else -> 0f
                    }
                    settle(target, -v / travel)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val e = expansion
                if (available.y > 600f && e > 0f) {
                    settle(0f, -available.y / travel)
                    return available
                }
                if (e > 0f && e < 1f) settle(if (e > 0.5f) 1f else 0f)
                return Velocity.Zero
            }
        }
    }

    // lock: nothing can be dragged, swiped away or cleared by accident
    var queueLocked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // the song whose options sheet is open, with its place in the queue
    // held by row key, not by position: the queue can move while the sheet is open
    var queueOptions by remember { mutableStateOf<String?>(null) }
    // a new song moves the list smoothly back to it
    LaunchedEffect(playbackState.currentIndex) {
        val at = latestEntries.indexOfFirst { it.index == latestCurrentIndex }
        if (at >= 0 && drag.draggingKey == null && !listState.isScrollInProgress) listState.animateScrollToItem(at)
    }

    val panelShape = androidx.compose.ui.graphics.RectangleShape
    val expandedHeightDp = with(density) { (heightPx - expandedTopPx).coerceAtLeast(peekPx).toDp() }
    if (expansion > 0.002f) {
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(expandedHeightDp)
            // GPU-only translation: zero relayout/remeasure while dragging or flinging the queue
            .graphicsLayer {
                translationY = (1f - expansion) * travel
            }
            .clip(panelShape)
            .background(MaterialTheme.colorScheme.background)
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            // swallow taps so nothing behind the panel reacts
            .pointerInput(Unit) { detectTapGestures { } }
            .nestedScroll(nested)
            .testTag("queue_panel")
    ) {
        // header: handle + "<song> mix" + add. Dragging it, or tapping it, moves the panel.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .draggable(
                    state = rememberDraggableState { dy ->
                        onCancelSettle()
                        expansion = (expansion - dy / travel).coerceIn(0f, 1f)
                    },
                    orientation = Orientation.Vertical,
                    onDragStopped = { v ->
                        val target = when {
                            v < -700f -> 1f
                            v > 700f -> 0f
                            expansion > 0.5f -> 1f
                            else -> 0f
                        }
                        settle(target, -v / travel)
                    }
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { settle(if (expansion < 0.5f) 1f else 0f) }
        ) {
            QueueTopBar(
                source = playingSourceLabel?.takeIf { it.isNotBlank() } ?: track.album.ifBlank { track.title },
                shuffleOn = playbackState.shuffleEnabled,
                repeatLabel = playbackState.repeatMode.name.lowercase().replaceFirstChar { it.uppercase() },
                autoplayOn = com.example.ui.components.AutoplaySwitch.enabled,
                onBack = { settle(0f) },
                onShuffle = onToggleShuffle,
                onRepeat = onCycleRepeat,
                onAutoplay = { com.example.ui.components.AutoplaySwitch.toggle() },
                onAddSimilar = onMoreLikeThis
            )
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                // expanded: big left-aligned title with remaining count, save-as-playlist & close button
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 22.dp, end = 12.dp)
                        .graphicsLayer {
                            val p = ((expansion - 0.15f) / 0.85f).coerceIn(0f, 1f)
                            alpha = p
                            translationY = (1f - p) * 8.dp.toPx()
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Up next",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val upcoming = entries.count { it.index != playbackState.currentIndex }
                        val remaining = formatQueueLength(
                            entries.filter { it.index != playbackState.currentIndex }.sumOf { it.value.durationSeconds }
                        )
                        Text(
                            text = when {
                                upcoming == 0 -> "Nothing queued after this"
                                remaining.isBlank() -> if (upcoming == 1) "1 song" else "$upcoming songs"
                                else -> (if (upcoming == 1) "1 song" else "$upcoming songs") + " \u2022 " + remaining
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val ink = MaterialTheme.colorScheme.onSurface
                        IconButton(
                            enabled = onSaveQueueAsPlaylist != null && entries.isNotEmpty(),
                            onClick = {
                                if (expansion > 0.5f) {
                                    saveQueueTitle = "${track.title.take(24)} Mix"
                                    showSaveQueueDialog = true
                                }
                            }
                        ) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Save queue as playlist", tint = ink) }
                        IconButton(
                            enabled = entries.size > 1 && !queueLocked,
                            onClick = { if (expansion > 0.5f) onClearQueue() }
                        ) {
                            Icon(Icons.Filled.DeleteOutline, "Clear queue",
                                tint = ink.copy(alpha = if (entries.size > 1 && !queueLocked) 1f else 0.35f))
                        }
                        IconButton(onClick = { if (expansion > 0.5f) queueLocked = !queueLocked }) {
                            Icon(
                                imageVector = if (queueLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = if (queueLocked) "Unlock queue" else "Lock queue",
                                tint = if (queueLocked) dynamicAccent else ink
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // plain values (not the whole playbackState, which changes every tick) so the list isn't rebuilt on each
        // position update
        val queueCurrentIndex = playbackState.currentIndex
        val queueIsPlaying = playbackState.isPlaying
        val queueReasons = playbackState.queueReasons
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer { alpha = ((expansion - 0.05f) / 0.25f).coerceIn(0f, 1f) },
            contentPadding = PaddingValues(top = 4.dp, bottom = bottomInsetDp + 24.dp)
        ) {
            itemsIndexed(
                entries,
                key = { i, _ -> keys[i] },
                contentType = { _, e -> if (e.index == queueCurrentIndex) "now" else "row" }
            ) { lazyIndex, entry ->
                val key = keys[lazyIndex]
                val item = entry.value
                val isCurrent = entry.index == queueCurrentIndex
                val dragging = drag.draggingKey == key
                // keep the dragged row alive when auto-scroll carries it off screen, or the gesture is dropped
                val pinnable = androidx.compose.ui.layout.LocalPinnableContainer.current
                androidx.compose.runtime.DisposableEffect(dragging) {
                    val pin = if (dragging) pinnable?.pin() else null
                    onDispose { pin?.release() }
                }
                // the dragged row eases up (scale + shadow) and settles back with a soft spring
                val lift by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (dragging) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
                    label = "queue_row_lift"
                )

                val rowModifier = Modifier
                    .then(if (dragging) Modifier.zIndex(1f) else Modifier)
                    // no fade-out (a removed row must vanish at once, not leave a ghost) and no placement
                    // animation on the row under the finger (it is positioned by the drag itself)
                    .animateItem(placementSpec = if (dragging) null else androidx.compose.animation.core.spring(
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                        visibilityThreshold = IntOffset.VisibilityThreshold
                    ), fadeOutSpec = null)
                    .graphicsLayer {
                        // rows rise into place one after another while the panel is pulled up (state read in the
                        // draw phase only: no recomposition while the panel moves)
                        val reveal = ((expansion - 0.04f - minOf(lazyIndex, 8) * 0.03f) / 0.30f).coerceIn(0f, 1f)
                        translationY = drag.translationFor(key) + (1f - reveal) * 26.dp.toPx()
                        alpha = reveal
                        val sc = 1f + 0.03f * lift
                        scaleX = sc
                        scaleY = sc
                        shadowElevation = 8.dp.toPx() * lift
                        shape = QueueRowShape
                        clip = false
                    }

                val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                val gripModifier = if (isCurrent || queueLocked) Modifier else Modifier.pointerInput(key) {
                    try {
                        detectDragGestures(
                            onDragStart = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                drag.start(key)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.dragBy(amount.y)
                            },
                            onDragEnd = { drag.end() },
                            onDragCancel = { drag.end() }
                        )
                    } finally {
                        drag.end()
                    }
                }
                val handleModifier = if (isCurrent || queueLocked) Modifier else Modifier.pointerInput(key) {
                    try {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                drag.start(key)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.dragBy(amount.y)
                            },
                            onDragEnd = {
                                drag.end()
                                // never leave the panel parked half-way after a reorder
                                if (expansion in 0.01f..0.99f) settle(if (expansion > 0.5f) 1f else 0f)
                            },
                            onDragCancel = { drag.end() }
                        )
                    } finally {
                        // the gesture coroutine was cancelled (recomposition, item left the list): release the row
                        drag.end()
                    }
                }

                val segment = RoundedCornerShape(
                    topStart = if (lazyIndex == 0) 26.dp else 6.dp, topEnd = if (lazyIndex == 0) 26.dp else 6.dp,
                    bottomStart = if (lazyIndex == entries.lastIndex) 26.dp else 6.dp,
                    bottomEnd = if (lazyIndex == entries.lastIndex) 26.dp else 6.dp
                )
                if (isCurrent) {
                    QueueTrackRow(
                        item = item,
                        dragging = false,
                        rowDragModifier = Modifier,
                        handleModifier = Modifier,
                        locked = queueLocked,
                        onClick = { onSelectQueueIndex(entry.index) },
                        onOptions = { queueOptions = key },
                        modifier = rowModifier,
                        current = true,
                        shape = segment
                    )
                } else {
                    val removeIndex by rememberUpdatedState(entry.index)
                    val row: @Composable (Modifier) -> Unit = { outer ->
                        QueueTrackRow(
                            item = item,
                            dragging = dragging,
                            rowDragModifier = handleModifier,
                            handleModifier = gripModifier,
                            locked = queueLocked,
                            onClick = { onSelectQueueIndex(entry.index) },
                            onOptions = { queueOptions = key },
                            reason = queueReasons[item.videoId],
                            modifier = outer,
                            shape = segment
                        )
                    }
                    if (queueLocked) {
                        row(rowModifier)
                    } else {
                        com.example.ui.components.SwipeToRemoveRow(
                            modifier = rowModifier,
                            onRemove = { onRemoveQueueIndex(removeIndex) }
                        ) { row(Modifier) }
                    }
                }
            }

            if (entries.size <= 1) {
                item(key = "queue_empty", contentType = "queue_empty") {
                    QueueEmptyState(onRefill = { if (expansion > 0.5f) onMoreLikeThis() })
                }
            }
        }
    }
    }
    }

    if (showSaveQueueDialog && onSaveQueueAsPlaylist != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSaveQueueDialog = false },
            title = { Text("Save Queue as Playlist") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = saveQueueTitle,
                    onValueChange = { saveQueueTitle = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveQueueAsPlaylist(
                            saveQueueTitle.trim().ifBlank { "${track.title} Mix" },
                            entries.map { it.value }
                        )
                        showSaveQueueDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveQueueDialog = false }) { Text("Cancel") }
            }
        )
    }

    queueOptions?.let { openKey ->
        val entry = entries.getOrNull(keys.indexOf(openKey))
        if (entry == null) {
            // the song left the queue while its sheet was open
            LaunchedEffect(openKey) { queueOptions = null }
            return@let
        }
        val at = entry.index
        val song = entry.value
        val current = playbackState.currentIndex
        TrackActionsSheet(
            track = song,
            isLiked = false,
            onDismiss = { queueOptions = null },
            onPlayNext = { onMoveQueueItem(at, if (at < current) current else current + 1) },
            onAddToQueue = { entries.lastOrNull()?.let { onMoveQueueItem(at, it.index) } },
            onToggleLike = {},
            onStartRadio = {},
            onArtistRadio = { onArtistRadio(song) },
            showRadioAction = false,
            showLike = false,
            // under shuffle the queue position does not decide what plays next
            showQueueActions = !playbackState.shuffleEnabled && at != current,
            savedPlaylists = savedPlaylists,
            onAddToPlaylist = onAddToPlaylist,
            onCreatePlaylistWithTrack = onCreatePlaylistWithTrack,
            onRemoveFromQueue = if (at == current) null else { { onRemoveQueueIndex(at) } }
        )
    }
}
