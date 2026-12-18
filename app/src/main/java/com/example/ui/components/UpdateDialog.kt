package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.update.PatchCategory
import com.example.update.PatchNotesParser
import com.example.update.UpdateRelease
import com.example.update.UpdateState
import java.util.Locale

@Composable
fun UpdateDialog(
    currentVersion: String,
    release: UpdateRelease,
    state: UpdateState,
    onDownload: (UpdateRelease) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {
            if (state !is UpdateState.Downloading && state !is UpdateState.Verifying) {
                onDismiss()
            }
        },
        title = {
            Text(
                text = "Mixtape Update Available",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "A new version of Mixtape is ready.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Current version: $currentVersion",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "New version: ${release.versionName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (release.apkSizeBytes > 0L) {
                            Text(
                                text = "Download size: ${formatUpdateBytes(release.apkSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                ReleasePatchNotesPanel(release = release)

                when (state) {
                    is UpdateState.Downloading -> {
                        val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 100)
                        Spacer(Modifier.height(2.dp))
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
                            Text(
                                text = if (state.totalBytes > 0L) "$pct%" else "Downloading…",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (state.totalBytes > 0L) {
                                    "${formatUpdateBytes(state.bytesDownloaded)} / ${formatUpdateBytes(state.totalBytes)}"
                                } else {
                                    formatUpdateBytes(state.bytesDownloaded)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is UpdateState.Verifying -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Verifying APK integrity and signing certificate…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is UpdateState.ReadyToInstall -> {
                        Text(
                            text = "Verified signing certificate and SHA-256 (${state.sha256Hex.take(12)}…).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is UpdateState.InstallPermissionRequired -> {
                        Text(
                            text = "APK verified. Allow Mixtape to install apps from unknown sources in system settings to install.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is UpdateState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Downloading -> {
                    TextButton(onClick = onCancelDownload) {
                        Text("Cancel")
                    }
                }
                is UpdateState.Verifying -> Unit
                is UpdateState.ReadyToInstall -> {
                    Button(onClick = onInstall) {
                        Text("Install Update")
                    }
                }
                is UpdateState.InstallPermissionRequired -> {
                    Button(onClick = onInstall) {
                        Text("Allow & Install")
                    }
                }
                is UpdateState.Error -> {
                    Button(onClick = { onDownload(release) }) {
                        Text("Retry")
                    }
                }
                else -> {
                    Button(onClick = { onDownload(release) }) {
                        Text("Download Update")
                    }
                }
            }
        },
        dismissButton = {
            if (state !is UpdateState.Downloading && state !is UpdateState.Verifying) {
                TextButton(onClick = onDismiss) {
                    Text("Later")
                }
            }
        }
    )
}

/** Structured "What's New — Features & Fixes" patch notes view shown before downloading or installing an update. */
@Composable
fun ReleasePatchNotesPanel(
    release: UpdateRelease,
    modifier: Modifier = Modifier
) {
    val sections = remember(release.releaseNotes) { PatchNotesParser.parse(release.releaseNotes) }
    val publishedDate = remember(release.publishedAt) { PatchNotesParser.formatPublishedDate(release.publishedAt) }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "What's New in ${release.versionName}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                if (publishedDate.isNotBlank()) {
                    Text(
                        text = publishedDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (sections.isEmpty()) {
                Text(
                    text = "Includes stability improvements, bug fixes, and audio playback refinements.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                sections.forEach { section ->
                    val badgeColor = when (section.category) {
                        PatchCategory.FEATURES -> MaterialTheme.colorScheme.primaryContainer
                        PatchCategory.FIXES -> MaterialTheme.colorScheme.tertiaryContainer
                        PatchCategory.CHANGES -> MaterialTheme.colorScheme.secondaryContainer
                    }
                    val badgeTextColor = when (section.category) {
                        PatchCategory.FEATURES -> MaterialTheme.colorScheme.onPrimaryContainer
                        PatchCategory.FIXES -> MaterialTheme.colorScheme.onTertiaryContainer
                        PatchCategory.CHANGES -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    val icon = when (section.category) {
                        PatchCategory.FEATURES -> Icons.Default.AutoAwesome
                        PatchCategory.FIXES -> Icons.Default.Build
                        PatchCategory.CHANGES -> Icons.Default.Update
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = badgeColor
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = badgeTextColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeTextColor
                            )
                        }
                    }
                    section.items.forEach { item ->
                        Text(
                            text = "• $item",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

internal fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
    else String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}
