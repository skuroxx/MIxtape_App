package com.example.ui.screens

import android.content.Intent
import android.media.AudioDeviceInfo
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.UserSettings
import com.example.data.playlist.SavedPlaylist
import com.example.ui.components.mxMarquee
import com.example.ui.theme.playerInk

@Composable
internal fun QuickAddToPlaylistDialog(
    track: TrackItem,
    savedPlaylists: List<SavedPlaylist>,
    onAddToPlaylist: ((String, TrackItem) -> Unit)?,
    onCreatePlaylistWithTrack: ((String, TrackItem) -> Unit)?,
    onDismiss: () -> Unit
) {
    var showNewPlaylist by remember { mutableStateOf(false) }
    if (showNewPlaylist) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylist = false },
            containerColor = com.example.ui.theme.Mx.slab,
            title = { Text("New playlist", color = com.example.ui.theme.Mx.ink, style = MaterialTheme.typography.headlineSmall) },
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
                    showNewPlaylist = false
                    onDismiss()
                }) { Text("Create & Add") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylist = false }) { Text("Cancel") }
            }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = com.example.ui.theme.Mx.slab,
        title = { Text("Add to playlist", color = com.example.ui.theme.Mx.ink, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onCreatePlaylistWithTrack != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                            .clickable { showNewPlaylist = true }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Add, null, tint = com.example.ui.theme.Mx.accentText)
                        Text("New playlist", color = com.example.ui.theme.Mx.ink, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (savedPlaylists.isEmpty()) {
                    Text(
                        text = "No playlists yet. Create one above to save this song.",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.example.ui.theme.Mx.mist,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    savedPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(com.example.ui.theme.Mx.slabHigh)
                                .clickable {
                                    onAddToPlaylist?.invoke(pl.id, track)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.LibraryMusic, null, tint = com.example.ui.theme.Mx.mist)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.title, color = com.example.ui.theme.Mx.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                                Text("${pl.tracks.size} songs", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickAudioSheet(
    track: TrackItem,
    playbackState: PlaybackState,
    userSettings: UserSettings,
    accentColor: Color,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onOpenSoundEq: () -> Unit,
    onShowSongInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val audioSpec = formatPlayerAudioSpec(
        bitrateKbps = playbackState.audioBitrateKbps,
        sampleRateHz = playbackState.audioSampleRateHz,
        badge = playbackState.activeFormatBadge
    ).ifBlank { "Standard stream" }
    val presets = com.example.player.SoundEngine.presetNames
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.example.ui.components.frostedSlab(com.example.ui.theme.Mx.slab),
        contentColor = com.example.ui.theme.Mx.ink,
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        com.example.ui.components.FrostedWindowBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Audio", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = com.example.ui.theme.Mx.ink)
                    Text("${track.title} \u2022 $audioSpec", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                }
                TextButton(onClick = onShowSongInfo) { Text("Song info") }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(soundOriginalQuality = !it.soundOriginalQuality) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Original Quality", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text("Temporarily bypass EQ, preamp & normalization", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.soundOriginalQuality,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(soundOriginalQuality = v) } }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(equalizerEnabled = !it.equalizerEnabled) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Equalizer", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text(if (userSettings.equalizerEnabled) userSettings.equalizerPreset else "Off", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.equalizerEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(equalizerEnabled = v) } }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    val active = userSettings.equalizerPreset == preset && userSettings.equalizerEnabled
                    Surface(
                        onClick = { onUpdateSettings { it.copy(equalizerEnabled = true, equalizerPreset = preset) } },
                        shape = CircleShape,
                        color = if (active) accentColor.copy(alpha = 0.24f) else com.example.ui.theme.Mx.slabHigh,
                        border = BorderStroke(1.dp, if (active) accentColor else playerInk.copy(alpha = 0.10f))
                    ) {
                        Text(
                            text = preset,
                            color = if (active) accentColor else com.example.ui.theme.Mx.ink,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Button(
                onClick = onOpenSoundEq,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                shape = CircleShape
            ) {
                Text("Open Sound & EQ settings")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickDevicesSheet(
    userSettings: UserSettings,
    accentColor: Color,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val route by com.example.player.dsp.OutputRouter.route.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.example.ui.components.frostedSlab(com.example.ui.theme.Mx.slab),
        contentColor = com.example.ui.theme.Mx.ink,
        shape = com.example.ui.theme.MxShape.sheet,
        dragHandle = { com.example.ui.theme.MxSheetHandle() }
    ) {
        com.example.ui.components.FrostedWindowBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Devices", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = com.example.ui.theme.Mx.ink)
            Text(
                text = buildString {
                    append("Active output: ")
                    append(route.activeDeviceName ?: route.kind.label)
                    append(" \u2022 ")
                    append(
                        when (route.source) {
                            com.example.audio.eq.RouteDecision.Source.ANDROID_SELECTED -> "Android selected"
                            com.example.audio.eq.RouteDecision.Source.INFERRED -> "Detected output"
                            com.example.audio.eq.RouteDecision.Source.ASSUMED -> "Default speaker"
                        }
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = com.example.ui.theme.Mx.mist
            )

            val uniqueDevices = remember(route.connected) {
                route.connected.distinctBy { "${it.name}_${it.type}" }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uniqueDevices.forEach { dev ->
                    val isSelected = (route.activeDeviceName != null && dev.name == route.activeDeviceName) ||
                        (route.activeDeviceName == null && dev.kind == route.kind)
                    val icon = when {
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Icons.Rounded.BluetoothAudio
                        dev.type == AudioDeviceInfo.TYPE_USB_DEVICE || dev.type == 22 -> Icons.Rounded.Usb
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> Icons.Rounded.Headphones
                        else -> Icons.Rounded.Speaker
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) accentColor.copy(alpha = 0.16f) else com.example.ui.theme.Mx.slabHigh)
                            .border(1.dp, if (isSelected) accentColor.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = if (isSelected) accentColor else com.example.ui.theme.Mx.ink)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.name, color = com.example.ui.theme.Mx.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee())
                            Text(dev.kind?.label ?: "Audio output", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                        }
                        if (isSelected) {
                            Icon(Icons.Filled.Check, contentDescription = "Active", tint = accentColor)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.example.ui.theme.Mx.slabHigh)
                    .clickable { onUpdateSettings { it.copy(eqAutoSwitch = !it.eqAutoSwitch) } }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-switch EQ per device", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = com.example.ui.theme.Mx.ink)
                    Text("Apply each output's saved EQ profile automatically", style = MaterialTheme.typography.bodySmall, color = com.example.ui.theme.Mx.mist)
                }
                Switch(
                    checked = userSettings.eqAutoSwitch,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(eqAutoSwitch = v) } }
                )
            }

            Button(
                onClick = {
                    val opened = runCatching {
                        context.startActivity(
                            Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess || runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess
                    if (opened) onDismiss()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                shape = CircleShape
            ) {
                Text("Switch output device")
            }
        }
    }
}
