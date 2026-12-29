package com.example.ui.screens

import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.Color
import com.example.ui.components.rubberBand
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import com.example.ui.settings.SettingRow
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
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.GlassWeight
import com.example.ui.components.glassCard
import com.example.ui.components.fadeSlideInOnce
import com.example.ui.theme.Mx
import com.example.ui.settings.SettingsRoute

private data class SettingCategoryItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: SettingsRoute,
    /** Plain-language wording for Basic mode (no codec, DSP or EQ jargon); null keeps [title] / [subtitle]. */
    val basicTitle: String? = null,
    val basicSubtitle: String? = null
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
    onCheckForUpdates: () -> Unit = {},
    /** Needed for the presets and the Basic / Advanced switch; without them those two blocks are not shown. */
    settings: com.example.data.model.UserSettings? = null,
    onUpdateSettings: ((com.example.data.model.UserSettings) -> Unit)? = null
) {
    var showRename by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val searchResults = remember(query) { com.example.ui.settings.SettingsSearch.search(query) }
    val sections = remember {
        listOf(
            SettingSection(
                "Sound & Playback",
                listOf(
                    SettingCategoryItem(
                        "Audio & Playback", "Streaming quality, Dolby Atmos, crossfade, queue, volume",
                        Icons.Outlined.PlayCircle, SettingsRoute.Playback,
                        basicTitle = "Playback", basicSubtitle = "Audio quality, crossfade, queue and volume"
                    ),
                    SettingCategoryItem(
                        "Sound & EQ", "Equalizer, AutoEq headphone correction, output profiles, diagnostics",
                        Icons.Outlined.GraphicEq, SettingsRoute.SoundEq,
                        basicTitle = "Sound", basicSubtitle = "Equalizer and presets to shape how music sounds"
                    ),
                    SettingCategoryItem(
                        "Lyrics", "Font size, time offset, romanization, translations",
                        Icons.Outlined.Lyrics, SettingsRoute.Lyrics,
                        basicSubtitle = "Text size, timing and translations"
                    )
                )
            ),
            SettingSection(
                "Look & Library",
                listOf(
                    SettingCategoryItem(
                        "Appearance & Visuals", "Themes, app logo, colors, artwork",
                        Icons.Outlined.Palette, SettingsRoute.Appearance,
                        basicTitle = "Appearance", basicSubtitle = "Theme, colours and artwork"
                    ),
                    SettingCategoryItem(
                        "Library & Content", "Downloads, storage limits, local folders, backup",
                        Icons.Outlined.LibraryMusic, SettingsRoute.Library,
                        basicTitle = "Library", basicSubtitle = "Downloads, storage and backup"
                    )
                )
            ),
            SettingSection(
                "Services & Insights",
                listOf(
                    SettingCategoryItem(
                        "Integrations", "Last.fm scrobbler, Discord Rich Presence, Spotify Canvas",
                        Icons.Outlined.Extension, SettingsRoute.Integrations,
                        basicSubtitle = "Connect Last.fm and other services"
                    ),
                    SettingCategoryItem(
                        "Listening Stats", "Top songs, favorite artists, listening time",
                        Icons.AutoMirrored.Outlined.TrendingUp, SettingsRoute.Stats
                    )
                )
            ),
            SettingSection(
                "Labs & About",
                listOf(
                    SettingCategoryItem(
                        "Experimental Features", "Fluid Stereo, 3D Spatial Audio, bass boosters",
                        Icons.Outlined.Science, SettingsRoute.Experimental
                    ),
                    SettingCategoryItem(
                        "About", "Mixtape version, engine specs, legal",
                        Icons.Outlined.Info, SettingsRoute.About,
                        basicSubtitle = "Version and legal"
                    )
                )
            )
        )
    }
    // cards that already slid in stay put when the list is scrolled back
    val seenCards = remember { mutableSetOf<String>() }

    // Always composed so it can animate out as well as in (it draws nothing while closed)
    if (showRename) {
        EditNameDialog(
            initialName = userName,
            onSave = { onRenameUser(it); showRename = false },
            onDismiss = { showRename = false }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            com.example.ui.components.LargeScreenHeader(
                title = "Settings",
                enableAuraGlow = false,
                glassPanel = false,
                leading = {
                    com.example.ui.components.HeaderIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        onClick = onBack
                    )
                }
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
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Transparent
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
                            onClick = {
                                com.example.ui.settings.SettingsFocus.request(hit.focus)
                                onNavigateToSubscreen(hit.route)
                            }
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
                    com.example.ui.settings.SettingCategoryHeader(
                        title = "Account & Connections"
                    )
                }
                item(key = "connections_card") {
                    com.example.ui.settings.SettingGlassGroup {
                        com.example.ui.settings.SettingGlassRow(
                            title = "Connections",
                            description = "YouTube Music & Spotify sign-in, Canvas, lyrics & automatic sync",
                            icon = Icons.Outlined.Hub,
                            onClick = { onNavigateToSubscreen(SettingsRoute.Connections) }
                        )
                    }
                }
                if (settings != null && onUpdateSettings != null) {
                    item(key = "presets_header") {
                        com.example.ui.settings.SettingCategoryHeader(
                            title = "Quick presets"
                        )
                    }
                    item(key = "presets_group") {
                        val active = com.example.ui.settings.SettingsPresets.current(settings)
                        com.example.ui.settings.SettingGlassGroup {
                            com.example.ui.settings.SettingsPreset.values().forEachIndexed { i, preset ->
                                if (i > 0) com.example.ui.settings.SettingGlassDivider()
                                com.example.ui.settings.SettingGlassRow(
                                    title = preset.label,
                                    description = preset.blurb,
                                    icon = when (preset) {
                                        com.example.ui.settings.SettingsPreset.BATTERY_SAVER -> Icons.Default.BatterySaver
                                        com.example.ui.settings.SettingsPreset.BALANCED -> Icons.Default.Tune
                                        com.example.ui.settings.SettingsPreset.MAX_QUALITY -> Icons.Default.HighQuality
                                    },
                                    onClick = { onUpdateSettings(com.example.ui.settings.SettingsPresets.apply(settings, preset)) },
                                    trailing = {
                                        if (active == preset) {
                                            Text("Active", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                )
                            }
                        }
                    }
                    item(key = "presets_note") {
                        Text(
                            "Presets change artwork, effects and prefetch only. Your EQ, audio mode and account are never touched.",
                            style = MaterialTheme.typography.bodySmall,
                            color = com.example.ui.theme.Mx.mist,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
                val showAdvanced = settings?.showAdvancedSettings ?: true
                var cardIndex = 0
                sections.forEach { section ->
                    item(key = "header_${section.title}") {
                        com.example.ui.settings.SettingCategoryHeader(
                            title = section.title
                        )
                    }
                    item(key = "group_${section.title}") {
                        val order = cardIndex++
                        com.example.ui.settings.SettingGlassGroup(
                            modifier = Modifier.fadeSlideInOnce(
                                seen = seenCards, key = section.title, index = order, offsetY = 14.dp
                            )
                        ) {
                            section.items.filter { showAdvanced || it.route != SettingsRoute.Experimental }.forEachIndexed { i, category ->
                                if (i > 0) com.example.ui.settings.SettingGlassDivider()
                                com.example.ui.settings.SettingGlassRow(
                                    title = if (showAdvanced) category.title else category.basicTitle ?: category.title,
                                    description = if (showAdvanced) category.subtitle else category.basicSubtitle ?: category.subtitle,
                                    icon = category.icon,
                                    onClick = { onNavigateToSubscreen(category.route) }
                                )
                            }
                        }
                    }
                }
                if (settings != null && onUpdateSettings != null) {
                    item(key = "advanced_switch") {
                        com.example.ui.settings.SettingSwitchRow(
                            title = "Show advanced settings",
                            description = "Off keeps the everyday options. On adds Experimental features, AutoEq, custom EQ and diagnostics. Nothing you saved is changed.",
                            leadingIcon = Icons.Default.Science,
                            checked = settings.showAdvancedSettings,
                            onCheckedChange = { onUpdateSettings(settings.copy(showAdvancedSettings = it)) }
                        )
                    }
                }
                // Moved Updates below the main setting categories for a cleaner top-down hierarchy.
                item(key = "updates_summary") {
                    com.example.ui.settings.SettingCategoryHeader(
                        title = "Updates"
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
            }
        }
    }
}

/** The profile: a solid Material 3 card with the photo, the name and what can be changed about them. */
@Composable
private fun ProfileCard(
    name: String,
    onClick: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { com.example.ui.components.AvatarPreferences.ensureLoaded(context) }
    val selectedAvatarId by com.example.ui.components.AvatarPreferences.selectedAvatarId.collectAsState()
    val selectedBorderId by com.example.ui.components.AvatarPreferences.selectedBorderId.collectAsState()
    var showAvatarPicker by remember { mutableStateOf(false) }
    val avatarFile = remember { java.io.File(context.filesDir, "profile_avatar.jpg") }
    var avatarStamp by remember { mutableStateOf(if (avatarFile.exists()) avatarFile.lastModified() else 0L) }
    val pfpPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    avatarFile.outputStream().use { output -> input.copyTo(output) }
                }
                // Clear any custom Mixtape avatar so the chosen gallery photo shows immediately
                com.example.ui.components.AvatarPreferences.selectAvatar(context, null)
                avatarStamp = System.currentTimeMillis()
            }
        }
    }
    val pickPhoto = {
        pfpPicker.launch(
            androidx.activity.result.PickVisualMediaRequest(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
            )
        )
    }
    val scheme = MaterialTheme.colorScheme
    val circle = androidx.compose.foundation.shape.CircleShape
    val hasPhoto = avatarStamp > 0L && avatarFile.exists()
    val hasCustomAvatar = !selectedAvatarId.isNullOrBlank()
    val pop = remember { androidx.compose.animation.core.Animatable(0.6f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        pop.animateTo(
            1f,
            androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy)
        )
    }
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().testTag("settings_profile")
    ) {
        Box {
        FallingProfileIcons(Modifier.matchParentSize())
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.example.ui.components.MixtapeBorderFrame(
                    borderId = selectedBorderId,
                    shape = circle,
                    borderWidth = 3.5.dp,
                    modifier = Modifier.graphicsLayer {
                        // the photo pops in once, then sits still so it is easy to tap
                        scaleX = pop.value
                        scaleY = pop.value
                    }.size(80.dp).clickable { showAvatarPicker = true }
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(scheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        val chosen = selectedAvatarId
                        if (!chosen.isNullOrBlank()) {
                            com.example.ui.components.MixtapeAvatarView(
                                avatarId = chosen,
                                animated = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (hasPhoto) {
                            coil.compose.AsyncImage(
                                model = coil.request.ImageRequest.Builder(context)
                                    .data(avatarFile)
                                    .memoryCacheKey("pfp_$avatarStamp")
                                    .diskCacheKey("pfp_$avatarStamp")
                                    .build(),
                                contentDescription = "Profile photo",
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = name.firstOrNull()?.uppercase() ?: "L",
                                color = scheme.onPrimary,
                                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("Saved on this device", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = onClick, modifier = Modifier.weight(1f)) { Text("Edit name") }
                androidx.compose.material3.FilledTonalButton(onClick = { showAvatarPicker = true }, modifier = Modifier.weight(1f)) {
                    Text(if (hasCustomAvatar) "Change avatar" else "Avatars")
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.TextButton(onClick = { pickPhoto() }) {
                    Text(if (hasPhoto && !hasCustomAvatar) "Change photo" else "Use gallery photo")
                }
                if (hasPhoto || hasCustomAvatar) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            if (hasCustomAvatar) com.example.ui.components.AvatarPreferences.selectAvatar(context, null)
                            if (avatarFile.exists() && avatarFile.delete()) avatarStamp = 0L
                        }
                    ) { Text("Reset") }
                }
            }
        }
        }
    }

    if (showAvatarPicker) {
        com.example.ui.components.AvatarUpdateDialog(
            currentAvatarId = selectedAvatarId,
            currentBorderId = selectedBorderId,
            isPromo = false,
            onSelectAvatar = { id ->
                com.example.ui.components.AvatarPreferences.selectAvatar(context, id)
                showAvatarPicker = false
            },
            onSelectBorder = { borderId ->
                com.example.ui.components.AvatarPreferences.selectBorder(context, borderId)
            },
            onDismiss = { showAvatarPicker = false }
        )
    }
}

/** Music icons drifting down behind the profile. Decoration only: not read out, and it takes no touches. */
@Composable
private fun FallingProfileIcons(modifier: Modifier = Modifier) {
    val icons = listOf(
        Icons.Filled.MusicNote, Icons.Filled.Favorite, Icons.Filled.Headphones,
        Icons.Filled.Star, Icons.Filled.Album, Icons.Filled.GraphicEq
    )
    var area by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val phase = androidx.compose.animation.core.rememberInfiniteTransition(label = "profile_fall").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(10_000, easing = androidx.compose.animation.core.LinearEasing)
        ),
        label = "profile_fall_phase"
    )
    val scheme = MaterialTheme.colorScheme
    Box(modifier.onSizeChanged { area = it }) {
        repeat(10) { i ->
            androidx.compose.material3.Icon(
                imageVector = icons[i % icons.size],
                contentDescription = null,
                tint = (if (i % 2 == 0) scheme.primary else scheme.tertiary).copy(alpha = 0.22f),
                modifier = Modifier
                    .size((14 + (i * 5) % 9).dp)
                    // position and spin are read while drawing only, so nothing recomposes per frame
                    .graphicsLayer {
                        val progress = ((i * 0.382f) + phase.value * (1 + i % 2)) % 1f
                        translationX = ((i * 0.618f + 0.05f) % 1f) * (area.width - size.width)
                        translationY = progress * (area.height + 2 * size.height) - size.height
                        rotationZ = (if (i % 2 == 0) 1 else -1) * 360f * phase.value + i * 29f
                    }
            )
        }
    }
}

@Composable
private fun EditNameDialog(initialName: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Edit profile") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("rename_field")
            )
        },
        confirmButton = {
            androidx.compose.material3.Button(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
