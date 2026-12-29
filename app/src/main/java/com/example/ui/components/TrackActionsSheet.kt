package com.example.ui.components

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Tune
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import com.example.data.model.TrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.data.recommend.firstArtistOf

/**
 * The "..." / song options sheet: Add to playlist, Play next, Add to queue, Like,
 * Sleep timer, Start radio / More like artist, Download, and Share lyrics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsSheet(
    track: TrackItem,
    isLiked: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onStartRadio: () -> Unit,
    onArtistRadio: () -> Unit,
    radioTitle: String = "Start radio",
    radioSubtitle: String = "More songs like this one",
    showQueueActions: Boolean = true,
    /** The Like pill. The main player hides it (it has its own heart). */
    showLike: Boolean = true,
    /** The "Start radio / More like this song" row. The player hides it. */
    showRadioAction: Boolean = true,
    /** Playlists the user can add [track] to. */
    savedPlaylists: List<SavedPlaylist> = emptyList(),
    onAddToPlaylist: ((playlistId: String, track: TrackItem) -> Unit)? = null,
    onCreatePlaylistWithTrack: ((title: String, track: TrackItem) -> Unit)? = null,
    /** Sleep timer in minutes (0 = off). */
    sleepTimerMinutes: Int = 0,
    onSetSleepTimer: ((Int) -> Unit)? = null,
    /** Per-song sound: the preset saved for [track] (null = uses the default) and the setter (null clears it). Row shows only when set. */
    trackEqPreset: String? = null,
    onSetTrackEqPreset: ((String?) -> Unit)? = null,
    /** When set, "Share music" also offers the lyrics card (the player passes it only while lyrics are loaded). */
    onShareLyrics: (() -> Unit)? = null,
    /** Offline download: shown when [onDownload] is set; a downloaded song offers "Remove download" instead. */
    downloaded: Boolean = false,
    onDownload: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null,
    /** Shown only on a playlist the user can edit: removes [track] from that playlist. */
    onRemoveFromPlaylist: (() -> Unit)? = null,
    /** Shown from the queue: takes [track] out of it. */
    onRemoveFromQueue: (() -> Unit)? = null,
    /** Landscape Theater Mode with liquid glass disc cover & synced karaoke lyrics. */
    /** Toggles silent synced Music Video mode inside the player. */
    isVideoMode: Boolean = false,
    onToggleVideoMode: (() -> Unit)? = null,
    /** Shown on recommendation surfaces: the song stops coming back in Home and autoplay. */
    onDontRecommend: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val artistName = firstArtistOf(track.artist).ifBlank { track.artist }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var showSleepTimerPicker by remember { mutableStateOf(false) }
    var showTrackEqPicker by remember { mutableStateOf(false) }
    var showShareChoice by remember { mutableStateOf(false) }
    var showTagEditor by remember { mutableStateOf(false) }
    val tagScope = rememberCoroutineScope()
    val shareContext = androidx.compose.ui.platform.LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Mx.slab,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        contentColor = Mx.ink,
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            // Header: flat, like the "Up Next" title block
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(
                    url = com.example.ui.components.rememberCanonicalArtUrl(track),
                    contentDescription = track.title,
                    modifier = Modifier.size(64.dp),
                    shape = RoundedCornerShape(3.dp)
                )
                Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                    SongTitleWithExplicit(
                        title = track.title,
                        isExplicit = track.isExplicit,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Mx.ink
                    )
                    Text(
                        text = displayArtists(track.artist),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Mx.mist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                }
            }

            // Quick actions as tonal pills (same look as Shuffle / Repeat / Similar / Clear)
            if (showLike || showQueueActions) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showLike) ActionChip(
                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    label = if (isLiked) "Liked" else "Like",
                    active = isLiked
                ) { onDismiss(); onToggleLike() }
                if (showQueueActions) {
                    ActionChip(Icons.Filled.SkipNext, "Play next") { onDismiss(); onPlayNext() }
                    ActionChip(Icons.AutoMirrored.Outlined.QueueMusic, "Add to queue") { onDismiss(); onAddToQueue() }
                }
            }

            Spacer(Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp)
            ) {
            if (onToggleVideoMode != null) {
                ActionRow(
                    icon = Icons.Filled.Videocam,
                    title = if (isVideoMode) "Switch to album art" else "Music video mode",
                    subtitle = if (isVideoMode) "Return to the cover view" else "Watch the music video synced to this song"
                ) {
                    onDismiss()
                    onToggleVideoMode()
                }
            }

            if (onRemoveFromQueue != null) {
                ActionRow(
                    icon = Icons.Filled.Delete,
                    title = "Remove from queue",
                    destructive = true
                ) {
                    onDismiss()
                    onRemoveFromQueue()
                }
            }

            if (onAddToPlaylist != null || onCreatePlaylistWithTrack != null) {
                ActionRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    title = "Add to playlist",
                    subtitle = if (savedPlaylists.isEmpty()) "Create a new playlist" else "${savedPlaylists.size} playlists"
                ) {
                    showPlaylistPicker = true
                }
            }

            if (onSetSleepTimer != null) {
                ActionRow(
                    icon = Icons.Filled.Bedtime,
                    title = "Sleep timer",
                    subtitle = when {
                        sleepTimerMinutes == com.example.data.model.SLEEP_TIMER_END_OF_TRACK -> "Active, end of track"
                        sleepTimerMinutes > 0 -> "Active, $sleepTimerMinutes min"
                        else -> "Off"
                    }
                ) {
                    showSleepTimerPicker = true
                }
            }

            if (onSetTrackEqPreset != null) {
                ActionRow(
                    icon = Icons.Filled.Tune,
                    title = "Sound for this song",
                    subtitle = trackEqPreset ?: "Uses your default sound"
                ) {
                    showTrackEqPicker = true
                }
            }

            if (showRadioAction) {
                ActionRow(Icons.Filled.AutoAwesome, radioTitle, radioSubtitle) {
                    onDismiss(); onStartRadio()
                }
            }
            if (artistName.isNotBlank()) {
                ActionRow(Icons.Filled.Person, "More like $artistName", "Their songs and similar artists") {
                    onDismiss(); onArtistRadio()
                }
            }
            if (onDontRecommend != null) {
                ActionRow(Icons.Filled.Block, "Don't recommend", "Hide this song from Home and autoplay") {
                    onDismiss(); onDontRecommend()
                }
            }

            // One "Share music" row: the song link and (when lyrics are loaded) the lyrics card
            val canShareLink = com.example.data.model.ArtworkRegistry.isVideoId(track.videoId)
            if (canShareLink || onShareLyrics != null) {
                ActionRow(
                    icon = Icons.Filled.Share,
                    title = "Share music",
                    subtitle = if (canShareLink && onShareLyrics != null) "Song link or lyrics card"
                    else if (canShareLink) "Send a link to this song" else "Pick the lines you want on a card"
                ) {
                    if (canShareLink && onShareLyrics != null) showShareChoice = true
                    else if (canShareLink) { onDismiss(); shareSongLink(shareContext, track) }
                    else { onDismiss(); onShareLyrics?.invoke() }
                }
            }
            if (onRemoveFromPlaylist != null) {
                ActionRow(Icons.Filled.Delete, "Remove from this playlist", "The song stays in your library", destructive = true) {
                    onDismiss(); onRemoveFromPlaylist()
                }
            }
            if (downloaded && onRemoveDownload != null) {
                ActionRow(Icons.Filled.Edit, "Edit tags", "Fix the title, artist or album saved in the file") {
                    showTagEditor = true
                }
                ActionRow(Icons.Filled.Delete, "Remove download", "Free the space; the song streams again", destructive = true) {
                    onDismiss(); onRemoveDownload()
                }
            } else if (onDownload != null) {
                ActionRow(Icons.Filled.Download, "Download", "Save for offline listening") {
                    onDismiss(); onDownload()
                }
            }
            }
        }
    }

    if (showShareChoice) {
        AlertDialog(
            onDismissRequest = { showShareChoice = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Share music", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareChoiceRow(Icons.Filled.Link, "Song link", "Send a link to ${track.title}") {
                        showShareChoice = false; onDismiss(); shareSongLink(shareContext, track)
                    }
                    ShareChoiceRow(Icons.Filled.Share, "Song / Lyrics card", "Pick Song cover or Lyrics with fonts, alignment & background") {
                        showShareChoice = false; onDismiss(); onShareLyrics?.invoke()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showShareChoice = false }) { Text("Close") } }
        )
    }

    if (showPlaylistPicker) {
        AlertDialog(
            onDismissRequest = { showPlaylistPicker = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Add to playlist", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onCreatePlaylistWithTrack != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .clickable {
                                    showPlaylistPicker = false
                                    showNewPlaylistDialog = true
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.Add, null, tint = Mx.accentText)
                            Text("New playlist", color = Mx.ink, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (savedPlaylists.isEmpty()) {
                        Text(
                            text = "No playlists yet. Create one above to save this song.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Mx.mist,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        savedPlaylists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Mx.slabHigh)
                                    .clickable {
                                        onAddToPlaylist?.invoke(pl.id, track)
                                        showPlaylistPicker = false
                                        onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Filled.LibraryMusic, null, tint = Mx.mist)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.title, color = Mx.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                                    Text("${pl.tracks.size} songs", style = MaterialTheme.typography.bodySmall, color = Mx.mist)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistPicker = false }) { Text("Close") }
            }
        )
    }

    if (showTagEditor) {
        var title by remember { mutableStateOf(track.title) }
        var artist by remember { mutableStateOf(track.artist) }
        var album by remember { mutableStateOf(track.album) }
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) showTagEditor = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Edit tags", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = album, onValueChange = { album = it }, label = { Text("Album") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = if (failed) "Could not write the tags. The file was left as it was." else "Changes the downloaded file and how it shows in your library.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (failed) MaterialTheme.colorScheme.error else Mx.mist
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !saving && title.isNotBlank(),
                    onClick = {
                        saving = true
                        failed = false
                        tagScope.launch {
                            val ok = com.example.download.TrackDownloads.editTags(shareContext, track.videoId, title, artist, album)
                            saving = false
                            if (ok) { showTagEditor = false; onDismiss() } else failed = true
                        }
                    }
                ) { Text(if (saving) "Saving…" else "Save") }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { showTagEditor = false }) { Text("Cancel") }
            }
        )
    }

    if (showNewPlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("New playlist", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    placeholder = { Text("Late Night Mix") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreatePlaylistWithTrack?.invoke(name.ifBlank { "My Playlist" }, track)
                    showNewPlaylistDialog = false
                    onDismiss()
                }) { Text("Create & Add") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }


    if (showTrackEqPicker) {
        val presets = com.example.player.SoundEngine.presetNames
        AlertDialog(
            onDismissRequest = { showTrackEqPicker = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Sound for this song", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (listOf<String?>(null) + presets).forEach { preset ->
                        val active = trackEqPreset == preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Mx.slabHigh)
                                .clickable {
                                    onSetTrackEqPreset?.invoke(preset)
                                    showTrackEqPicker = false
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset ?: "Use my default",
                                color = if (active) Mx.accentText else Mx.ink,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTrackEqPicker = false }) { Text("Cancel") }
            }
        )
    }

    if (showSleepTimerPicker) {
        val options = listOf(0 to "Off", com.example.data.model.SLEEP_TIMER_END_OF_TRACK to "End of track", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour")
        AlertDialog(
            onDismissRequest = { showSleepTimerPicker = false },
            containerColor = Mx.slab,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Sleep timer", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { (mins, label) ->
                        val active = sleepTimerMinutes == mins
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Mx.slabHigh)
                                .clickable {
                                    onSetSleepTimer?.invoke(mins)
                                    showSleepTimerPicker = false
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = if (active) Mx.accentText else Mx.ink,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerPicker = false }) { Text("Cancel") }
            }
        )
    }
}

/** Opens the system share sheet with the song's YouTube Music link. */
private fun shareSongLink(context: android.content.Context, track: TrackItem) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, track.title)
        putExtra(
            android.content.Intent.EXTRA_TEXT,
            "${track.title} \u2022 ${track.artist}\nhttps://music.youtube.com/watch?v=${track.videoId}"
        )
    }
    runCatching {
        context.startActivity(
            android.content.Intent.createChooser(send, "Share song")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
private fun ShareChoiceRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Mx.slabHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, null, tint = Mx.accentText)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Mx.ink, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mx.mist, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
        }
    }
}

/** Tonal pill, same recipe as the queue's Shuffle / Repeat chips. [active] fills it with the accent. */
@Composable
private fun ActionChip(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.86f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "actionChipPress"
    )
    val scheme = MaterialTheme.colorScheme
    val bg = if (active) scheme.primary else Mx.slabHigh
    val fg = if (active) scheme.onPrimary else Mx.ink
    Row(
        modifier = Modifier
            .height(40.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = fg,
            maxLines = 1,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/**

 * supporting text, and a hairline divider that starts at the text.
 */
@Composable
private fun ActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val titleColor = if (destructive) Mx.danger else Mx.ink
    val iconColor = if (destructive) Mx.danger else Mx.accentText
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Mx.slabHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(24.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(start = 20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
            }
        }
    }
}
