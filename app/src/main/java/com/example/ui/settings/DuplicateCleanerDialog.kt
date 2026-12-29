package com.example.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.library.DuplicateFinder
import com.example.data.model.TrackItem
import com.example.data.playlist.SavedPlaylist

private data class DuplicateGroup(val playlistId: String?, val place: String, val tracks: List<TrackItem>)

/** Lists songs saved twice in Liked or in one playlist. Nothing is removed until "Keep selected" is tapped. */
@Composable
fun DuplicateCleanerDialog(
    liked: List<TrackItem>,
    playlists: List<SavedPlaylist>,
    onRemove: (playlistId: String?, tracks: List<TrackItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val groups = remember(liked, playlists) {
        DuplicateFinder.find(liked).map { DuplicateGroup(null, "Liked songs", it) } +
            playlists.filter { it.id != com.example.data.local.LocalMusic.PLAYLIST_ID }.flatMap { p ->
                DuplicateFinder.find(p.tracks.map { it.toTrackItem() }).map { DuplicateGroup(p.id, p.title, it) }
            }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Duplicate songs") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            if (groups.isEmpty()) {
                Text("No duplicates found.")
            } else {
                LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(groups, key = { g -> g.playlistId.orEmpty() + g.tracks.joinToString { it.videoId } }) { group ->
                        var keep by remember { mutableStateOf(group.tracks.first().videoId) }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(group.place, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                group.tracks.forEach { track ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { keep = track.videoId },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(selected = keep == track.videoId, onClick = { keep = track.videoId })
                                        Column(Modifier.weight(1f)) {
                                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val length = if (track.durationSeconds > 0)
                                                " \u2022 %d:%02d".format(track.durationSeconds / 60, track.durationSeconds % 60) else ""
                                            Text(
                                                listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" \u2022 ") + length,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Button(
                                    onClick = { onRemove(group.playlistId, group.tracks.filter { it.videoId != keep }) },
                                    modifier = Modifier.align(Alignment.End)
                                ) { Text("Keep selected") }
                            }
                        }
                    }
                }
            }
        }
    )
}
