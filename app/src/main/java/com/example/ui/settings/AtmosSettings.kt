package com.example.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.atmos.AtmosConfig
import com.example.data.model.UserSettings
import com.example.player.atmos.AtmosPlaybackEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings > Audio & Playback > Dolby Atmos: the switch, the addon URL, and an honest status line for this device
 * and output (see [AtmosPlaybackEngine]). Used inside one LazyColumn item.
 */
@Composable
fun AtmosSettingsSection(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit
) {
    val context = LocalContext.current
    val engineState by AtmosPlaybackEngine.state.collectAsState()
    var showUrlDialog by remember { mutableStateOf(false) }

    // The probe walks the codec list the first time: keep it off the main thread.
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { AtmosPlaybackEngine.refresh(context) } }

    val compat = engineState.compatibility
    val urlOk = AtmosConfig.from(true, settings.atmosAddonUrl) != null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingSwitchRow(
            title = "Dolby Atmos",
            description = when {
                !compat.canPlay && !settings.atmosEnabled -> "Not available on this device or output."
                else -> "Play a genuine Dolby Atmos version of a track when the addon has one. Other tracks play as usual."
            },
            leadingIcon = Icons.Default.SurroundSound,
            // Turning it off is always possible; turning it on needs a device that can play it.
            enabled = compat.canPlay || settings.atmosEnabled,
            checked = settings.atmosEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(atmosEnabled = it)) }
        )
        SettingRow(
            title = "Atmos addon URL",
            description = when {
                settings.atmosAddonUrl.isBlank() -> "Not set. Atmos stays off until you add the https address of your addon."
                !urlOk -> "Not a valid https address. Atmos is inactive."
                else -> settings.atmosAddonUrl
            },
            leadingIcon = Icons.Default.Link,
            onClick = { showUrlDialog = true }
        )
        SettingRow(
            title = "This device",
            description = compat.headline + ". " + compat.detail +
                (AtmosPlaybackEngine.pipelineLabel(engineState)?.let { "\nNow playing: $it" } ?: ""),
            leadingIcon = Icons.Default.SurroundSound
        )
    }

    if (showUrlDialog) {
        var text by remember { mutableStateOf(settings.atmosAddonUrl) }
        val valid = text.isBlank() || AtmosConfig.from(true, text) != null
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Atmos addon URL") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = !valid,
                    label = { Text("https://") },
                    supportingText = { if (!valid) Text("Enter a full https address") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        onUpdateSettings(settings.copy(atmosAddonUrl = text.trim()))
                        showUrlDialog = false
                    }
                ) { Text("Save", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") } }
        )
    }
}
