package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Games
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.account.YouTubeAccountSession
import com.example.integrations.discord.DiscordLinkState
import com.example.integrations.discord.DiscordPresence
import com.example.ui.screens.YouTubeLoginDialog
import com.example.ui.components.glassControl

/**
 * "Accounts" block under the profile card: YouTube / Google sign-in and the Discord Rich Presence status.
 */
@Composable
fun AccountsSection(onOpenIntegrations: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session = remember { YouTubeAccountSession.get(context) }
    val yt by session.state.collectAsStateWithLifecycle()
    var showLogin by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingCategoryHeader(title = "Accounts")

        SettingGlassGroup {
        SettingGlassRow(
            title = if (yt.signedIn) (yt.name ?: "YouTube Music account") else "YouTube Music",
            description = when {
                yt.signedIn -> listOfNotNull(yt.email, yt.handle).joinToString(" · ").ifBlank { "Signed in with Google" }
                else -> "Sign in with your Google / YouTube account"
            },
            icon = Icons.Default.AccountCircle,
            onClick = { if (yt.signedIn) confirmSignOut = true else showLogin = true },
            trailing = {
                Text(
                    text = if (yt.signedIn) "Sign out" else "Sign in",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    color = Color.White
                )
            }
        )
        SettingGlassDivider()

        val linkState by DiscordPresence.state.collectAsStateWithLifecycle()
        SettingGlassRow(
            title = "Discord Rich Presence",
            description = when {
                !DiscordPresence.isAvailable -> "Needs the official Discord SDK and an Application ID, not in this build yet"
                DiscordPresence.isLoginFree && linkState == DiscordLinkState.CONNECTED ->
                    "Connected via Discord app (no sign-in required)"
                linkState == DiscordLinkState.CONNECTED -> "Connected. Your song shows on your Discord profile"
                DiscordPresence.isLoginFree -> "Ready via Discord app (no sign-in required). Enable in Integrations"
                else -> "Show what you are listening to on Discord. Set up in Integrations"
            },
            icon = Icons.Default.Games,
            onClick = onOpenIntegrations,
            trailing = {
                Text(
                    text = when {
                        !DiscordPresence.isAvailable -> "Soon"
                        linkState == DiscordLinkState.CONNECTED -> "Live"
                        DiscordPresence.isLoginFree -> "Enable"
                        else -> "Set up"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .glassControl(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        )
        }
    }

    if (showLogin) {
        YouTubeLoginDialog(
            onDismiss = { showLogin = false },
            onSignedIn = { cookie -> if (session.signIn(cookie)) showLogin = false }
        )
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of YouTube Music?") },
            text = { Text("Mixtape stops using your account. You can sign in again at any time.") },
            confirmButton = {
                TextButton(onClick = {
                    session.signOut()
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    confirmSignOut = false
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } }
        )
    }
}
