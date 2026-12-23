package com.example.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Games
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.integrations.discord.DiscordLinkState
import com.example.integrations.discord.DiscordPresence
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.canvas.CanvasServices
import com.example.canvas.SpotifyAuthState
import com.example.canvas.SpotifyLoginContract
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.example.data.model.UserSettings
import kotlinx.coroutines.launch

@Composable
fun IntegrationsSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit,
    onOpenEntryExperiences: (String) -> Unit = {},
    onSwitchToGuestLogout: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { CanvasServices.session(context) }
    val authState by session.state.collectAsStateWithLifecycle()
    val loggedIn = authState != SpotifyAuthState.LOGGED_OUT
    var showAccountDialog by remember { mutableStateOf(false) }
    var showManualCookieDialog by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var cookieError by remember { mutableStateOf<String?>(null) }
    val spotifyLogin = rememberLauncherForActivityResult(SpotifyLoginContract()) { connected ->
        if (connected) {
            // connecting turns Canvas and lyrics on; Spotify is tried first, Apple Music / the other sources stay as fallback
            onUpdateSettings(settings.copy(spotifyCanvas = true, spotifyLyrics = true))
            scope.launch { CanvasServices.onSourcesChanged(context) }
        }
    }

    if (showManualCookieDialog) {
        AlertDialog(
            onDismissRequest = {
                showManualCookieDialog = false
                cookieError = null
            },
            title = { Text("Paste Spotify sp_dc cookie") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Useful if Spotify's WebView blocks Google sign-in or captcha. Paste either the bare `sp_dc` value or a cookie header from open.spotify.com.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = cookieInput,
                        onValueChange = { cookieInput = it; cookieError = null },
                        placeholder = { Text("AQ...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (cookieError != null) {
                        Text(
                            text = cookieError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (session.save(cookieInput)) {
                            cookieInput = ""
                            cookieError = null
                            showManualCookieDialog = false
                            onUpdateSettings(settings.copy(spotifyCanvas = true, spotifyLyrics = true))
                            scope.launch { CanvasServices.onSourcesChanged(context) }
                        } else {
                            cookieError = "Invalid sp_dc cookie format (must be at least 40 valid characters)."
                        }
                    }
                ) { Text("Connect") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showManualCookieDialog = false
                        cookieError = null
                    }
                ) { Text("Cancel") }
            }
        )
    }

    if (showAccountDialog) {
        SpotifyAccountDialog(
            onLogInAgain = {
                showAccountDialog = false
                spotifyLogin.launch(Unit)
            },
            onPasteCookie = {
                showAccountDialog = false
                showManualCookieDialog = true
            },
            onLogOut = {
                if (onSwitchToGuestLogout != null) {
                    onSwitchToGuestLogout()
                } else {
                    CanvasServices.session(context).clear()
                    scope.launch { CanvasServices.onSpotifyLoggedOut(context) }
                    onUpdateSettings(
                        settings.copy(
                            isGuestMode = true,
                            suppressLoginPrompt = true,
                            preferredEntryExperience = com.example.data.model.ENTRY_EXPERIENCE_ANIMATED_ARTWORK
                        )
                    )
                }
                showAccountDialog = false
            },
            onDismiss = { showAccountDialog = false }
        )
    }

    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "Integrations",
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
                SettingCategoryHeader(title = "Home screen")
            }
            item {
                // The now-playing widget already ships with the app; this is the way to find and add it.
                val widgetManager = android.appwidget.AppWidgetManager.getInstance(context)
                val canPin = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                    widgetManager.isRequestPinAppWidgetSupported
                SettingRow(
                    title = "Now Playing widget",
                    description = if (canPin) "Play, pause, skip and like from your home screen. Tap to add it."
                    else "Play, pause, skip and like from your home screen. Long-press the home screen, then pick Widgets > Mixtape.",
                    leadingIcon = Icons.Default.MusicNote,
                    onClick = if (canPin) ({
                        val provider = android.content.ComponentName(context, com.example.widget.MixtapeWidgetProvider::class.java)
                        runCatching { widgetManager.requestPinAppWidget(provider, null, null) }
                    }) else null,
                    trailing = if (canPin) ({
                        Text("Add", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }) else null
                )
            }

            item {
                SettingCategoryHeader(title = "Social & Scrobbling")
            }

            item {
                SettingRow(
                    title = "Last.fm Scrobbler",
                    description = "Needs a Last.fm sign-in. Not available in this beta.",
                    leadingIcon = Icons.Default.Radio,
                    trailing = {
                        Text(
                            text = "Soon",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF8E8E93)
                        )
                    }
                )
            }

            item {
                if (!DiscordPresence.isAvailable) {
                    // No SDK / Application ID in this build: say so, never pretend to be connected.
                    SettingRow(
                        title = "Discord Rich Presence",
                        description = "Needs the official Discord SDK, which is not included in this build.",
                        leadingIcon = Icons.Default.Games,
                        trailing = {
                            Text(
                                text = "Soon",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFF8E8E93)
                            )
                        }
                    )
                } else if (DiscordPresence.isLoginFree) {
                    val linkState by DiscordPresence.state.collectAsStateWithLifecycle()
                    val status by DiscordPresence.statusMessage.collectAsStateWithLifecycle()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingSwitchRow(
                            title = "Discord Rich Presence",
                            description = "Show what you are listening to via the installed Discord app (no sign-in required).",
                            leadingIcon = Icons.Default.Games,
                            checked = settings.discordRichPresence,
                            onCheckedChange = { enabled ->
                                onUpdateSettings(settings.copy(discordRichPresence = enabled))
                                DiscordPresence.setEnabled(enabled)
                                if (enabled) {
                                    DiscordPresence.backend.connect()
                                }
                            }
                        )
                        if (settings.discordRichPresence) {
                            SettingRow(
                                title = when (linkState) {
                                    DiscordLinkState.CONNECTED -> "Discord app RPC active"
                                    DiscordLinkState.CONNECTING -> "Connecting to Discord app…"
                                    else -> "Reconnect Discord app RPC"
                                },
                                description = status ?: "Local RPC active via Discord app (no login needed).",
                                leadingIcon = Icons.Default.Games,
                                onClick = {
                                    if (linkState != DiscordLinkState.CONNECTED && linkState != DiscordLinkState.CONNECTING) {
                                        DiscordPresence.backend.connect()
                                    }
                                },
                                trailing = {
                                    Text(
                                        text = when (linkState) {
                                            DiscordLinkState.CONNECTED -> "Live"
                                            DiscordLinkState.CONNECTING -> "…"
                                            DiscordLinkState.ERROR -> "Retry"
                                            else -> "Ready"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = when (linkState) {
                                            DiscordLinkState.CONNECTED -> Color(0xFF40D96A)
                                            DiscordLinkState.ERROR -> MaterialTheme.colorScheme.error
                                            else -> Color(0xFF5865F2)
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }

            item {
                SettingCategoryHeader(title = "Motion & Video Loops")
            }

            item {
                SettingSwitchRow(
                    title = "Animated artwork",
                    description = "Looping cover videos from Apple Music. No account needed",
                    leadingIcon = Icons.Default.Videocam,
                    checked = settings.motionArtwork,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(motionArtwork = it))
                        scope.launch { CanvasServices.onSourcesChanged(context) }
                    }
                )
            }

            item {
                SettingSwitchRow(
                    title = "Enable Canvas",
                    description = when (authState) {
                        SpotifyAuthState.LOGGED_OUT -> "Log in to Spotify below to use Canvas"
                        SpotifyAuthState.EXPIRED -> "Spotify session expired. Using Apple Music until you log in again"
                        else -> "Spotify Canvas first (sharper, more accurate), Apple Music when a song has none"
                    },
                    leadingIcon = Icons.Default.Videocam,
                    enabled = loggedIn,
                    disabledReason = "Log in to Spotify below first.",
                    checked = loggedIn && settings.spotifyCanvas,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(spotifyCanvas = it))
                        scope.launch { CanvasServices.onSourcesChanged(context) }
                    }
                )
            }

            item {
                SettingRow(
                    title = if (loggedIn) "Spotify connected" else "Log in to Spotify",
                    description = when (authState) {
                        SpotifyAuthState.LOGGED_OUT -> "Sign in with Spotify for Canvas videos and synced Spotify lyrics. Encrypted locally on this device."
                        SpotifyAuthState.ACTIVE -> "Signed in and active. Tap to switch account, paste sp_dc, or log out"
                        SpotifyAuthState.DEGRADED -> "Spotify temporarily throttled or rejected a hop; falling back to Apple Music and retrying automatically"
                        SpotifyAuthState.EXPIRED -> "Spotify session expired. Tap to log in again or paste a fresh sp_dc cookie"
                    },
                    leadingIcon = Icons.Default.Key,
                    onClick = { if (loggedIn) showAccountDialog = true else spotifyLogin.launch(Unit) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!loggedIn) {
                                TextButton(onClick = { showManualCookieDialog = true }) {
                                    Text("sp_dc")
                                }
                            }
                            Text(
                                text = when (authState) {
                                    SpotifyAuthState.ACTIVE -> "On"
                                    SpotifyAuthState.DEGRADED -> "Cooldown"
                                    SpotifyAuthState.EXPIRED -> "Expired"
                                    SpotifyAuthState.LOGGED_OUT -> "Off"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = when (authState) {
                                    SpotifyAuthState.ACTIVE -> Color(0xFF34C759)
                                    SpotifyAuthState.EXPIRED -> MaterialTheme.colorScheme.error
                                    else -> Color(0xFF8E8E93)
                                }
                            )
                        }
                    }
                )
            }

            item {
                SettingSwitchRow(
                    title = "Spotify lyrics",
                    description = if (loggedIn) {
                        "Line-synced lyrics straight from Spotify, used alongside LyricsPlus, LRCLIB and the other sources"
                    } else {
                        "Log in to Spotify above to use its lyrics"
                    },
                    leadingIcon = Icons.Default.MusicNote,
                    enabled = loggedIn,
                    disabledReason = "Log in to Spotify below first.",
                    checked = loggedIn && settings.spotifyLyrics,
                    onCheckedChange = { onUpdateSettings(settings.copy(spotifyLyrics = it)) }
                )
            }

        }
    }
}

/** Shown when Spotify is already connected: sign in again (new account / expired), paste sp_dc, or log out. */
@Composable
private fun SpotifyAccountDialog(
    onLogInAgain: () -> Unit,
    onPasteCookie: () -> Unit,
    onLogOut: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spotify") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Mixtape is signed in to Spotify. Log out to remove the saved session from this phone, paste an sp_dc cookie, or log in again to switch account.",
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = onPasteCookie) { Text("Paste sp_dc cookie manually") }
            }
        },
        confirmButton = { TextButton(onClick = onLogInAgain) { Text("Log in again") } },
        dismissButton = {
            Row {
                TextButton(onClick = onLogOut) { Text("Log out") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
