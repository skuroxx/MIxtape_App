package com.example.ui.screens

import com.example.ui.components.rubberBand
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import com.example.ui.settings.SettingRow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.MxIconBadge
import com.example.ui.components.GlassWeight
import com.example.ui.components.glassControl
import com.example.ui.components.glassCard
import com.example.ui.components.fadeSlideInOnce
import com.example.ui.components.pressScale
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import com.example.ui.settings.SettingsRoute

private data class SettingCategoryItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: SettingsRoute
)

/** A titled group of category cards, like "Services & Add-ons" / "Playback & UI". */
private data class SettingSection(val title: String, val items: List<SettingCategoryItem>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateToSubscreen: (SettingsRoute) -> Unit,
    onBack: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
    userName: String = "",
    onRenameUser: (String) -> Unit = {},
    updateSnapshot: com.example.update.UpdateUiSnapshot = com.example.update.UpdateUiSnapshot(
        currentVersion = com.example.BuildConfig.VERSION_NAME
    ),
    onCheckForUpdates: () -> Unit = {}
) {
    var showRename by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val searchResults = remember(query) { com.example.ui.settings.SettingsSearch.search(query) }
    val sections = remember {
        listOf(
            SettingSection(
                "Insights",
                listOf(
                    SettingCategoryItem(
                        "Listening Stats", "Top songs, favorite artists, listening time",
                        Icons.AutoMirrored.Filled.TrendingUp, SettingsRoute.Stats
                    )
                )
            ),
            SettingSection(
                "Playback & UI",
                listOf(
                    SettingCategoryItem(
                        "Appearance & Visuals", "Themes, colors, artwork, lyrics",
                        Icons.Default.Palette, SettingsRoute.Appearance
                    ),
                    SettingCategoryItem(
                        "Audio & Playback", "Streaming quality, audio engine, queue, crossfade",
                        Icons.Default.Tune, SettingsRoute.Playback
                    ),
                    SettingCategoryItem(
                        "Sound & EQ", "Equalizer, AutoEq headphone correction, per-output profiles, response graph, diagnostics",
                        Icons.Default.Equalizer, SettingsRoute.SoundEq
                    ),
                    SettingCategoryItem(
                        "Lyrics", "Font size, time offset, romanization, translations",
                        Icons.Default.Lyrics, SettingsRoute.Lyrics
                    ),
                    SettingCategoryItem(
                        "Library & Content", "Download quality, storage limits, local folders",
                        Icons.Default.Folder, SettingsRoute.Library
                    )
                )
            ),
            SettingSection(
                "Services & Add-ons",
                listOf(
                    SettingCategoryItem(
                        "Integrations", "Last.fm scrobbler, Discord Rich Presence, Spotify Canvas",
                        Icons.Default.Extension, SettingsRoute.Integrations
                    )
                )
            ),
            SettingSection(
                "Labs & About",
                listOf(
                    SettingCategoryItem(
                        "Experimental Features", "Fluid Stereo, 3D Spatial Audio, bass boosters",
                        Icons.Default.Science, SettingsRoute.Experimental
                    ),
                    SettingCategoryItem(
                        "App Updates", "Stable releases, automatic checks, APK verification",
                        Icons.Default.SystemUpdate, SettingsRoute.Updates
                    ),
                    SettingCategoryItem(
                        "About", "Mixtape version, engine specs, legal",
                        Icons.Default.Info, SettingsRoute.About
                    )
                )
            )
        )
    }
    // cards that already slid in stay put when the list is scrolled back
    val seenCards = remember { mutableSetOf<String>() }

    if (showRename) {
        RenameDialog(
            current = userName,
            onDismiss = { showRename = false },
            onSave = { onRenameUser(it); showRename = false }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Mx.ink
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Mx.ink
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        modifier = Modifier.testTag("settings_screen")
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .rubberBand()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomContentPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "search") {
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search settings") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear search") }
                        }
                    },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                        focusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f),
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("settings_search")
                )
            }
            if (query.isNotBlank()) {
                if (searchResults.isEmpty()) {
                    item(key = "search_empty") {
                        Text(
                            "No settings match \"${query.trim()}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Mx.mist,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    items(searchResults.size, key = { "sr_$it" }, contentType = { "SettingsScreen_239" }) { index ->
                        val hit = searchResults[index]
                        SettingRow(
                            title = hit.title,
                            description = hit.pageName + " · " + hit.section,
                            leadingIcon = Icons.Default.Search,
                            onClick = { onNavigateToSubscreen(hit.route) }
                        )
                    }
                }
            } else {
                item(key = "profile") {
                    ProfileCard(
                        name = userName.ifBlank { "Listener" },
                        onClick = { showRename = true }
                    )
                }
                item(key = "accounts") {
                    com.example.ui.settings.AccountsSection(
                        onOpenIntegrations = { onNavigateToSubscreen(SettingsRoute.Integrations) }
                    )
                }
                item(key = "updates_summary") {
                    com.example.ui.settings.SettingCategoryHeader(
                        title = "Updates",
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                item(key = "updates_card") {
                    val isChecking = updateSnapshot.state is com.example.update.UpdateState.Checking
                    val statusLine = com.example.ui.settings.describeUpdateState(updateSnapshot.state)
                    val autoLabel = if (updateSnapshot.autoCheckEnabled) "Enabled" else "Off"
                    val lastChecked = com.example.ui.settings.formatCheckedTimestamp(updateSnapshot.lastCheckedAtMs)
                    val latest = updateSnapshot.latestKnownVersion ?: "Not checked yet"
                    com.example.ui.settings.SettingGlassGroup {
                        com.example.ui.settings.SettingGlassRow(
                            title = "Mixtape ${updateSnapshot.currentVersion} (${updateSnapshot.channel})",
                            description = "Latest: $latest · Auto: $autoLabel · Last checked: $lastChecked\n$statusLine",
                            icon = Icons.Default.SystemUpdate,
                            onClick = { onNavigateToSubscreen(SettingsRoute.Updates) }
                        )
                        com.example.ui.settings.SettingGlassDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.Button(
                                onClick = onCheckForUpdates,
                                enabled = !isChecking,
                                modifier = Modifier.weight(1f).testTag("settings_check_updates")
                            ) {
                                Text(if (isChecking) "Checking…" else "Check for updates")
                            }
                            androidx.compose.material3.OutlinedButton(
                                onClick = { onNavigateToSubscreen(SettingsRoute.Updates) }
                            ) {
                                Text("Details")
                            }
                        }
                    }
                }
                var cardIndex = 0
                sections.forEach { section ->
                    item(key = "header_${section.title}") {
                        com.example.ui.settings.SettingCategoryHeader(
                            title = section.title,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    item(key = "group_${section.title}") {
                        val order = cardIndex++
                        com.example.ui.settings.SettingGlassGroup(
                            modifier = Modifier.fadeSlideInOnce(
                                seen = seenCards, key = section.title, index = order, offsetY = 14.dp
                            )
                        ) {
                            section.items.forEachIndexed { i, category ->
                                if (i > 0) com.example.ui.settings.SettingGlassDivider()
                                com.example.ui.settings.SettingGlassRow(
                                    title = category.title,
                                    description = category.subtitle,
                                    icon = category.icon,
                                    onClick = { onNavigateToSubscreen(category.route) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(
    name: String,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(30.dp), GlassWeight.Regular)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp)
            .testTag("settings_profile"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(accent),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.first().uppercase(),
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleLarge,
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text("Tap here to rename", style = MaterialTheme.typography.bodySmall, color = Mx.mist)
        }
        Icon(Icons.Default.Edit, contentDescription = "Rename", tint = Mx.mist, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RenameDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Mx.slab,
        shape = MxShape.hero,
        titleContentColor = Mx.ink,
        title = { Text("Edit profile", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 30) text = it },
                    label = { Text("Name") },
                    singleLine = true,
                    shape = MxShape.control,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Mx.ink,
                        unfocusedTextColor = Mx.ink,
                        unfocusedBorderColor = Mx.fog,
                        unfocusedLabelColor = Mx.mist
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("rename_field")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("Save", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mx.mist) } }
    )
}

@Composable
private fun CategoryCardRow(
    item: SettingCategoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Mx.slab)
            .pressScale(pressedScale = 0.975f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // square icon tile, tinted with the accent
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = Mx.accentText,
                modifier = Modifier.size(28.dp)
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Mx.mist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Mx.ink,
            modifier = Modifier.size(24.dp)
        )
    }
}
