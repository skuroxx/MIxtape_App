package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.ReleasePatchNotesPanel
import com.example.ui.components.formatUpdateBytes
import com.example.update.UpdateRelease
import com.example.update.UpdateState
import com.example.update.UpdateUiSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UpdatesSettingsScreen(
    snapshot: UpdateUiSnapshot,
    onCheckForUpdates: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onDownload: (UpdateRelease) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onBack: () -> Unit
) {
    val isChecking = snapshot.state is UpdateState.Checking
    val isBusy = isChecking || snapshot.state is UpdateState.Downloading || snapshot.state is UpdateState.Verifying

    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "App Updates",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp)
                .testTag("updates_settings_screen"),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingCategoryHeader(title = "Version & Channel")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingRow(
                    title = "Current installed version",
                    description = snapshot.currentVersion,
                    leadingIcon = Icons.Default.Info
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Latest available stable version",
                    description = snapshot.latestKnownVersion ?: "Not checked yet",
                    leadingIcon = Icons.Default.SystemUpdate
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Update channel",
                    description = snapshot.channel,
                    leadingIcon = Icons.Default.Security
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Update Checks")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSwitchRow(
                    title = "Automatic update checks",
                    description = if (snapshot.autoCheckEnabled) {
                        "Enabled — checks periodically on Wi-Fi/mobile data when battery is not low"
                    } else {
                        "Disabled — check manually below when you want to look for updates"
                    },
                    checked = snapshot.autoCheckEnabled,
                    onCheckedChange = onToggleAutoCheck,
                    leadingIcon = Icons.Default.Notifications
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Last checked",
                    description = formatCheckedTimestamp(snapshot.lastCheckedAtMs),
                    leadingIcon = Icons.Default.Refresh
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Update status",
                    description = describeUpdateState(snapshot.state),
                    leadingIcon = Icons.Default.CheckCircle
                )
            }
                }
            }

            item {
                Button(
                    onClick = onCheckForUpdates,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingAnchor("Check for updates")
                        .testTag("check_updates_button")
                ) {
                    if (isChecking) {
                        com.example.ui.components.WavyLoadingIndicator(size = 18.dp, contained = false, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.size(10.dp))
                        Text("Checking for updates…")
                    } else {
                        Text("Check for updates")
                    }
                }
            }

            val activeRelease = releaseFromState(snapshot.state)
            if (activeRelease != null) {
                item {
                    UpdateActionCard(
                        release = activeRelease,
                        state = snapshot.state,
                        onDownload = onDownload,
                        onCancelDownload = onCancelDownload,
                        onInstall = onInstall
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateActionCard(
    release: UpdateRelease,
    state: UpdateState,
    onDownload: (UpdateRelease) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.Default.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Mixtape ${release.versionName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (release.apkSizeBytes > 0L) {
                        Text(
                            text = "APK size: ${formatUpdateBytes(release.apkSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            ReleasePatchNotesPanel(release = release)

            when (state) {
                is UpdateState.Downloading -> {
                    val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 100)
                    if (state.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { state.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("$pct%", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = if (state.totalBytes > 0L) {
                                "${formatUpdateBytes(state.bytesDownloaded)} / ${formatUpdateBytes(state.totalBytes)}"
                            } else {
                                formatUpdateBytes(state.bytesDownloaded)
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    OutlinedButton(onClick = onCancelDownload, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel")
                    }
                }

                is UpdateState.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Verifying APK integrity and signing identity…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is UpdateState.ReadyToInstall -> {
                    Text(
                        text = "Verified SHA-256: ${state.sha256Hex.take(16)}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Text("Install Update")
                    }
                }

                is UpdateState.InstallPermissionRequired -> {
                    Text(
                        text = "APK verified. Grant permission to install updates from Mixtape.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow & Install")
                    }
                }

                is UpdateState.Error -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Button(onClick = { onDownload(release) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Retry Download")
                    }
                }

                else -> {
                    Spacer(Modifier.height(2.dp))
                    Button(onClick = { onDownload(release) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Download Update")
                    }
                }
            }
        }
    }
}

internal fun describeUpdateState(state: UpdateState): String = when (state) {
    UpdateState.Idle -> "Ready to check"
    UpdateState.Checking -> "Checking for updates…"
    is UpdateState.UpToDate -> "You are up to date (${state.currentVersion})"
    is UpdateState.UpdateAvailable -> "Update available: ${state.release.versionName}"
    is UpdateState.Downloading -> {
        val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 100)
        if (state.totalBytes > 0L) "Downloading ${state.release.versionName} ($pct%)" else "Downloading ${state.release.versionName}…"
    }
    is UpdateState.Verifying -> "Verifying ${state.release.versionName}…"
    is UpdateState.ReadyToInstall -> "Verified & ready to install (${state.release.versionName})"
    is UpdateState.InstallPermissionRequired -> "Install permission required for ${state.release.versionName}"
    is UpdateState.Error -> "Error: ${state.message}"
}

internal fun formatCheckedTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Never"
    val fmt = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
    return fmt.format(Date(epochMs))
}

private fun releaseFromState(state: UpdateState): UpdateRelease? = when (state) {
    is UpdateState.UpdateAvailable -> state.release
    is UpdateState.Downloading -> state.release
    is UpdateState.Verifying -> state.release
    is UpdateState.ReadyToInstall -> state.release
    is UpdateState.InstallPermissionRequired -> state.release
    is UpdateState.Error -> state.release
    else -> null
}
