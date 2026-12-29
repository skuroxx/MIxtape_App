package com.example.ui.settings

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.UserSettings

@Composable
fun LibrarySettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onImportPlaylist: ((String) -> Unit)? = null,
    onExportBackupJson: (suspend () -> String)? = null,
    onImportBackupJson: (suspend (String) -> Result<String>)? = null,
    likedTracks: List<com.example.data.model.TrackItem> = emptyList(),
    playlists: List<com.example.data.playlist.SavedPlaylist> = emptyList(),
    onRemoveDuplicates: (String?, List<com.example.data.model.TrackItem>) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    var showDuplicates by remember { mutableStateOf(false) }
    if (showDuplicates) DuplicateCleanerDialog(likedTracks, playlists, onRemoveDuplicates) { showDuplicates = false }
    var showImportDialog by remember { mutableStateOf(false) }
    var inputUrl by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var cacheBytes by remember { mutableStateOf(0L) }
    var cacheSizes by remember { mutableStateOf(emptyMap<com.example.cache.AppCaches.Category, Long>()) }
    val refreshCacheSizes: suspend () -> Unit = {
        cacheSizes = com.example.cache.AppCaches.Category.values().associateWith { com.example.cache.AppCaches.sizeBytes(context, it) }
        cacheBytes = cacheSizes[com.example.cache.AppCaches.Category.PLAYER] ?: 0L
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { refreshCacheSizes() }
    // Which cache the person asked to clear; null = no dialog. TEMP stands for "everything" (clearAll).
    var pendingCacheClear by remember { mutableStateOf<com.example.cache.AppCaches.Category?>(null) }
    val backupExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && onExportBackupJson != null) {
            scope.launch {
                val result = runCatching {
                    val payload = onExportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open destination file")
                }
                val msg = if (result.isSuccess) "Mixtape backup exported" else "Export failed: ${result.exceptionOrNull()?.message}"
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val backupImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && onImportBackupJson != null) {
            scope.launch {
                val res = runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Cannot read selected file")
                    onImportBackupJson(raw).getOrThrow()
                }
                val msg = res.getOrElse { "Import failed: ${it.message}" }
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val storagePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onUpdateSettings(settings.copy(localSongsEnabled = true))
        } else {
            android.widget.Toast.makeText(context, "Allow access to audio files to include songs from this device", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "Library & Content",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                SettingCategoryHeader(title = "Downloads")
            }

            item {
                SettingGroup {
                    SettingSlot {
                val treePicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null && com.example.download.SafTreeFiles.takePersistedAccess(context, uri)) {
                        com.example.download.TrackDownloads.setSafTree(context, uri)
                    }
                }
                SettingRow(
                    title = "Save copies to a folder",
                    description = com.example.download.SafTreeFiles.describeLocation(context, com.example.download.TrackDownloads.safTree(context))
                        ?: "Choose a folder; finished downloads are also copied there",
                    leadingIcon = Icons.Default.Folder,
                    onClick = { treePicker.launch(null) }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Downloads & Offline")
            }

            item {
                SettingGroup {
                    SettingSlot {
                val downloaded = com.example.download.TrackDownloads.downloads.collectAsState().value.values
                val downloadedMb = downloaded.sumOf { it.sizeBytes } / 1048576.0
                SettingRow(
                    title = "Downloads",
                    description = "Songs are saved in the app's Music folder for offline listening. Use the download button in the player. Using ${"%.0f".format(downloadedMb)} MB for ${downloaded.size} songs (not part of the cache; delete songs to free it).",
                    leadingIcon = Icons.Default.Download
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Download over Wi-Fi only",
                    description = "New downloads wait for an unmetered network instead of using mobile data",
                    leadingIcon = Icons.Default.Download,
                    checked = settings.downloadWifiOnly,
                    onCheckedChange = { onUpdateSettings(settings.copy(downloadWifiOnly = it)) }
                )
            }
                    SettingSlot {
                val limits = listOf(0.5f, 1.0f, 2.0f, 5.0f, 10.0f)
                val nextLimit = limits[(limits.indexOf(settings.cacheLimitGb) + 1).coerceAtLeast(0) % limits.size]
                SettingRow(
                    title = "Offline Cache Limit",
                    description = "Storage reserved for pre-buffered audio. Used: ${"%.0f".format(cacheBytes / 1048576.0)} MB. A new limit applies the next time the app starts.",
                    leadingIcon = Icons.Default.Storage,
                    onClick = { onUpdateSettings(settings.copy(cacheLimitGb = nextLimit)) },
                    trailing = {
                        Text(
                            text = if (settings.cacheLimitGb < 1f) "512 MB" else "${settings.cacheLimitGb.toInt()} GB",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Cache liked songs",
                    description = "Keeps your newest liked songs saved in the offline cache so they keep playing on a bad connection. Only on Wi-Fi / unmetered networks; uses the cache limit above.",
                    leadingIcon = Icons.Default.Favorite,
                    checked = settings.cacheLikedSongs,
                    onCheckedChange = { onUpdateSettings(settings.copy(cacheLikedSongs = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Cache Top 25 Most Played + Liked on Wi-Fi",
                    description = "Smart rule: keep your 25 most played songs & favorites pre-cached automatically over Wi-Fi",
                    leadingIcon = Icons.Default.Download,
                    checked = settings.cacheTopPlayedSongs,
                    onCheckedChange = { onUpdateSettings(settings.copy(cacheTopPlayedSongs = it)) }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Local Files & Storage")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSwitchRow(
                    title = "Include Local Audio Files",
                    description = "Adds an \"On this device\" playlist with the songs stored on your phone: FLAC, WAV, ALAC, MP3, AAC, OGG (Library > Playlists)",
                    leadingIcon = Icons.Default.SdStorage,
                    checked = settings.localSongsEnabled && com.example.data.local.LocalMusic.hasPermission(context),
                    onCheckedChange = { on ->
                        when {
                            !on -> onUpdateSettings(settings.copy(localSongsEnabled = false))
                            com.example.data.local.LocalMusic.hasPermission(context) ->
                                onUpdateSettings(settings.copy(localSongsEnabled = true))
                            else -> storagePermissionLauncher.launch(com.example.data.local.LocalMusic.requiredPermission())
                        }
                    }
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Custom Download Folder",
                    description = "Android/data/<app>/files/Music/Mixtape",
                    leadingIcon = Icons.Default.Folder,
                    trailing = {
                        Text(
                            text = "Mixtape",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Playlist Import")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingRow(
                    title = "Import Spotify & YT Music Playlist",
                    description = "Paste a Spotify or YouTube Music playlist link to import all tracks into your queue",
                    leadingIcon = Icons.Default.AddLink,
                    onClick = { showImportDialog = true },
                    trailing = {
                        Text(
                            text = "Import",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                }
            }

            item { SettingCategoryHeader(title = "New music & cleanup") }

            item {
                var alerts by remember { mutableStateOf(com.example.update.ReleaseAlerts.isEnabled(context)) }
                val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
                ) { }
                fun ask() {
                    if (android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("New release alerts", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "At most one notification a week, about artists you play often",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = alerts,
                                onCheckedChange = {
                                    alerts = it
                                    com.example.update.ReleaseAlerts.setEnabled(context, it)
                                    if (it) ask()
                                }
                            )
                        }
                        androidx.compose.material3.TextButton(
                            onClick = { showDuplicates = true },
                            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
                        ) { Text("Find duplicate songs") }
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Backup & Restore")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingRow(
                    title = "Export Backup (.mixtape.json)",
                    description = "Save Playlists, Liked Songs, Listening Stats, Per-Song EQ, and Settings to a portable file (never includes account cookies)",
                    leadingIcon = Icons.Default.Download,
                    onClick = { backupExportLauncher.launch("mixtape_backup.mixtape.json") },
                    trailing = {
                        Text(
                            text = "Export",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Restore from Backup",
                    description = "Import and merge playlists, likes, play counts, and visual/audio preferences from a .mixtape JSON file",
                    leadingIcon = Icons.Default.Folder,
                    onClick = { backupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    trailing = {
                        Text(
                            text = "Import",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                }
            }

            item { SettingCategoryHeader(title = "Clear cache") }

            // One row per cache, each with its size and a confirmation. The last row clears all of them.
            val cacheRows = listOf(
                Triple(com.example.cache.AppCaches.Category.PLAYER, "Player cache", "Pre-buffered audio. The song playing and the next one are kept."),
                Triple(com.example.cache.AppCaches.Category.CANVAS, "Canvas cache", "Canvas and animated-artwork videos, and remembered canvas lookups."),
                Triple(com.example.cache.AppCaches.Category.THUMBNAILS, "Thumbnail cache", "Cached album artwork."),
                Triple(com.example.cache.AppCaches.Category.TEMP, "Everything above and temporary files", "Downloads and playlists are kept.")
            )
            cacheRows.forEach { (category, label, blurb) ->
                item(key = "clear_cache_${category.name}") {
                    val isAll = category == com.example.cache.AppCaches.Category.TEMP
                    val size = if (isAll) cacheSizes.values.sum() else (cacheSizes[category] ?: 0L)
                    SettingRow(
                        title = "Clear $label",
                        description = "$blurb Used: ${com.example.cache.AppCaches.formatMb(size)}.",
                        leadingIcon = Icons.Default.CleaningServices,
                        onClick = { pendingCacheClear = category },
                        trailing = {
                            Text(
                                text = com.example.cache.AppCaches.formatMb(size),
                                style = MaterialTheme.typography.labelLarge.copy(color = Color(0xFFFF453A))
                            )
                        }
                    )
                }
            }
        }
    }

    pendingCacheClear?.let { category ->
        val isAll = category == com.example.cache.AppCaches.Category.TEMP
        val name = when (category) {
            com.example.cache.AppCaches.Category.PLAYER -> "the player cache"
            com.example.cache.AppCaches.Category.CANVAS -> "the canvas cache"
            com.example.cache.AppCaches.Category.THUMBNAILS -> "the thumbnail cache"
            com.example.cache.AppCaches.Category.TEMP -> "all caches and temporary files"
        }
        val size = if (isAll) cacheSizes.values.sum() else (cacheSizes[category] ?: 0L)
        AlertDialog(
            onDismissRequest = { pendingCacheClear = null },
            title = { Text("Clear $name?") },
            text = {
                Text(
                    "This frees about ${com.example.cache.AppCaches.formatMb(size)}. " +
                        "Downloads, playlists and settings are not touched; cleared items are fetched again when needed."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCacheClear = null
                    scope.launch {
                        if (isAll) com.example.cache.AppCaches.clearAll(context) else com.example.cache.AppCaches.clear(context, category)
                        refreshCacheSizes()
                        android.widget.Toast.makeText(context, "Cleared", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Clear", color = Color(0xFFFF453A)) }
            },
            dismissButton = { TextButton(onClick = { pendingCacheClear = null }) { Text("Cancel") } }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = {
                Text("Import Playlist via Link", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            },
            text = {
                Column {
                    Text(
                        "Paste a link to a Spotify or YouTube Music playlist below. Mixtape will resolve all tracks and add them to your queue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        placeholder = { Text("https://open.spotify.com/playlist/... or https://music.youtube.com/playlist?list=...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (inputUrl.isNotBlank()) {
                            onImportPlaylist?.invoke(inputUrl.trim())
                            showImportDialog = false
                            inputUrl = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Import Tracks")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(20.dp)
        )
    }
}
