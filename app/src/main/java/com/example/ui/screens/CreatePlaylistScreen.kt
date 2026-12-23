package com.example.ui.screens

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TrackItem
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LargeScreenHeader
import com.example.ui.components.MxButtonStyle
import com.example.ui.components.MxEmptyState
import com.example.ui.components.MxPillButton
import com.example.ui.components.MxSectionHeader
import com.example.ui.theme.MixtapeAuraViolet
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CreatePlaylistScreen(
    savedPlaylists: List<SavedPlaylist>,
    currentTrack: TrackItem?,
    onCreatePlaylist: (title: String, description: String, initialTracks: List<TrackItem>) -> Unit,
    onImportPlaylist: (String) -> Unit,
    onOpenPlaylist: (SavedPlaylist) -> Unit,
    onDeletePlaylist: (SavedPlaylist) -> Unit,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SavedPlaylist?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("create_playlist_screen"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 0.dp,
            bottom = bottomContentPadding + 20.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "create_header") {
            // The header block brings its own 20 dp gutter, so it bleeds out of the grid's 16 dp margin.
            Column(modifier = Modifier.fillMaxWidth().bleedHorizontally(16.dp)) {
                LargeScreenHeader(
                    title = "Create",
                    subtitle = "Build a playlist or import one from Spotify or YouTube Music",
                    enableAuraGlow = false,
                    glassPanel = false
                )
                Spacer(Modifier.height(12.dp))

                // One main action (filled), one secondary (slab)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MxPillButton(
                        label = "New playlist",
                        icon = Icons.Filled.Add,
                        height = 48.dp,
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_new_playlist_btn")
                    )
                    MxPillButton(
                        label = "Import link",
                        icon = Icons.Filled.AddLink,
                        style = MxButtonStyle.Tonal,
                        height = 48.dp,
                        onClick = { showImportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_playlist_btn")
                    )
                }

                MxSectionHeader(
                    title = "Your playlists",
                    action = {
                        Text(
                            text = if (savedPlaylists.size == 1) "1 playlist" else "${savedPlaylists.size} playlists",
                            style = MaterialTheme.typography.labelMedium,
                            color = Mx.mist
                        )
                    }
                )
            }
        }

        if (savedPlaylists.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty_playlists") {
                MxEmptyState(
                    icon = Icons.Filled.LibraryMusic,
                    title = "No playlists yet",
                    body = "Tap New playlist to start your first collection.",
                    modifier = Modifier
                        .clip(MxShape.slab)
                        .background(Mx.slab)
                        .combinedClickable(onClick = { showCreateDialog = true })
                )
            }
        } else {
            items(savedPlaylists, key = { it.id }, contentType = { "CreatePlaylistScreen_164" }) { playlist ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MxShape.slab)
                        .background(Mx.slab)
                        .combinedClickable(
                            onClick = { onOpenPlaylist(playlist) },
                            onLongClick = { pendingDelete = playlist }
                        )
                        .padding(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(MxShape.coverLarge)
                            .background(
                                Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.primary, MixtapeAuraViolet)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playlist.thumbnailUrl.isNotBlank()) {
                            ArtworkImage(
                                url = playlist.thumbnailUrl,
                                contentDescription = playlist.title,
                                modifier = Modifier.fillMaxSize(),
                                shape = MxShape.coverLarge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        IconButton(
                            onClick = { pendingDelete = playlist },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete playlist",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Mx.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp).mxMarquee()
                    )
                    Text(
                        text = "${playlist.tracks.size} songs" +
                            if (playlist.source.isNotBlank()) ", ${playlist.source}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = Mx.mist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 2.dp)
                    )
                }
            }
        }
    }

    // Create Playlist Dialog
    if (showCreateDialog) {
        var playlistName by rememberSaveable { mutableStateOf("") }
        var playlistDesc by rememberSaveable { mutableStateOf("") }
        var includeCurrent by rememberSaveable { mutableStateOf(currentTrack != null) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            shape = MxShape.hero,
            containerColor = Mx.slab,
            icon = {
                Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = Mx.accentText)
            },
            title = { Text("New playlist", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = playlistName,
                        onValueChange = { playlistName = it },
                        label = { Text("Playlist name") },
                        placeholder = { Text("Late Night Mix") },
                        singleLine = true,
                        shape = MxShape.control,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = playlistDesc,
                        onValueChange = { playlistDesc = it },
                        label = { Text("Description (optional)") },
                        placeholder = { Text("Vibes and favourites") },
                        maxLines = 2,
                        shape = MxShape.control,
                        modifier = Modifier.fillMaxWidth()
                    )
                    currentTrack?.let { current ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MxShape.control)
                                .background(
                                    if (includeCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else Mx.slabHigh
                                )
                                .combinedClickable(onClick = { includeCurrent = !includeCurrent })
                        ) {
                            Text(
                                text = if (includeCurrent) {
                                    "\u2713 Including \"${current.title}\""
                                } else {
                                    "+ Tap to include \"${current.title}\""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Mx.ink,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tracks = if (includeCurrent && currentTrack != null) listOf(currentTrack) else emptyList()
                        onCreatePlaylist(playlistName.ifBlank { "My Playlist" }, playlistDesc, tracks)
                        showCreateDialog = false
                    },
                    shape = MxShape.pill,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel", color = Mx.mist) }
            }
        )
    }

    // Import Playlist Dialog
    if (showImportDialog) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = Mx.slab,
            shape = MxShape.hero,
            title = { Text("Import playlist", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    Text(
                        "Paste a Spotify or YouTube Music playlist link.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = { Text("https://open.spotify.com/playlist/...", fontSize = 12.sp) },
                        singleLine = true,
                        shape = MxShape.control,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Mx.fog,
                            focusedTextColor = Mx.ink,
                            unfocusedTextColor = Mx.ink
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (url.isNotBlank()) {
                            onImportPlaylist(url.trim())
                            showImportDialog = false
                        }
                    },
                    shape = MxShape.pill,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel", color = Mx.mist) }
            }
        )
    }

    // Confirm Delete Dialog
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = Mx.slab,
            shape = MxShape.hero,
            icon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = Mx.danger) },
            title = { Text("Remove playlist?", color = Mx.ink, style = MaterialTheme.typography.headlineSmall) },
            text = { Text("\"${target.title}\" will be removed from your playlists.", color = Mx.mist) },
            confirmButton = {
                TextButton(onClick = { onDeletePlaylist(target); pendingDelete = null }) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = Mx.danger, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove", color = Mx.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel", color = Mx.mist) }
            }
        )
    }
}

/** Lets a child draw [amount] wider on each side than the parent's constraints (to cancel a parent's content padding). */
internal fun Modifier.bleedHorizontally(amount: Dp): Modifier = this.layout { measurable, constraints ->
    val bleed = amount.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + bleed * 2,
            maxWidth = constraints.maxWidth + bleed * 2
        )
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
}
