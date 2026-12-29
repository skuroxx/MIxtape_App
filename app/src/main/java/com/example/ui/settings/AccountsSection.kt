package com.example.ui.settings

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.account.YouTubeAccountSession
import com.example.canvas.CanvasServices
import com.example.canvas.SpotifyAuthState
import com.example.canvas.SpotifyLoginActivity
import com.example.ui.screens.YouTubeLoginDialog
import kotlinx.coroutines.launch

/**
 * Material 3 "Connections" block under the profile card:
 * YouTube Music (Google sign-in) and Spotify (Canvas, lyrics, playlists & liked songs sync).
 */
@Composable
fun AccountsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ytSession = remember { YouTubeAccountSession.get(context) }
    val yt by ytSession.state.collectAsStateWithLifecycle()
    val spotifySession = remember { CanvasServices.session(context) }
    val spotifyState by spotifySession.state.collectAsStateWithLifecycle()
    val spotifyConnected = spotifyState != SpotifyAuthState.LOGGED_OUT

    var showYtLogin by remember { mutableStateOf(false) }
    var confirmYtSignOut by remember { mutableStateOf(false) }
    var confirmSpotifySignOut by remember { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingCategoryHeader(title = "Connections")

        SettingGlassGroup {
            // YouTube Music connection row
            ConnectionRow(
                title = if (yt.signedIn) (yt.name ?: "YouTube Music") else "YouTube Music",
                subtitle = when {
                    yt.signedIn -> listOfNotNull(yt.email, yt.handle).joinToString(" · ").ifBlank { "Connected · Google account" }
                    else -> "Sign in for personalised mixes & library"
                },
                connected = yt.signedIn,
                actionLabel = if (yt.signedIn) "Sign out" else "Sign in",
                logo = { YouTubeMusicLogoBadge() },
                onClick = { if (yt.signedIn) confirmYtSignOut = true else showYtLogin = true }
            )

            SettingGlassDivider()

            // Spotify connection row
            ConnectionRow(
                title = "Spotify",
                subtitle = when (spotifyState) {
                    SpotifyAuthState.ACTIVE -> "Connected · Canvas, lyrics & playlist sync"
                    SpotifyAuthState.DEGRADED -> "Connected · Temporarily retrying"
                    SpotifyAuthState.EXPIRED -> "Session expired · Tap to reconnect"
                    SpotifyAuthState.LOGGED_OUT -> "Sign in for Canvas, lyrics & liked songs sync"
                },
                connected = spotifyConnected && spotifyState != SpotifyAuthState.EXPIRED,
                actionLabel = when (spotifyState) {
                    SpotifyAuthState.LOGGED_OUT -> "Sign in"
                    SpotifyAuthState.EXPIRED -> "Reconnect"
                    else -> "Sign out"
                },
                logo = { SpotifyLogoBadge() },
                onClick = {
                    if (spotifyState == SpotifyAuthState.LOGGED_OUT || spotifyState == SpotifyAuthState.EXPIRED) {
                        context.startActivity(Intent(context, SpotifyLoginActivity::class.java))
                    } else {
                        confirmSpotifySignOut = true
                    }
                }
            )
        }
    }

    if (showYtLogin) {
        YouTubeLoginDialog(
            onDismiss = { showYtLogin = false },
            onSignedIn = { cookie -> if (ytSession.signIn(cookie)) showYtLogin = false }
        )
    }
    if (confirmYtSignOut) {
        AlertDialog(
            onDismissRequest = { confirmYtSignOut = false },
            title = { Text("Sign out of YouTube Music?") },
            text = { Text("Mixtape stops using your account. You can sign in again at any time.") },
            confirmButton = {
                TextButton(onClick = {
                    ytSession.signOut()
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    confirmYtSignOut = false
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmYtSignOut = false }) { Text("Cancel") } }
        )
    }
    if (confirmSpotifySignOut) {
        AlertDialog(
            onDismissRequest = { confirmSpotifySignOut = false },
            title = { Text("Sign out of Spotify?") },
            text = { Text("Canvas videos will fall back to animated artwork and Spotify sync will stop until you sign in again.") },
            confirmButton = {
                TextButton(onClick = {
                    spotifySession.clear()
                    scope.launch { CanvasServices.onSpotifyLoggedOut(context) }
                    confirmSpotifySignOut = false
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSpotifySignOut = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ConnectionRow(
    title: String,
    subtitle: String,
    connected: Boolean,
    actionLabel: String,
    logo: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        logo()
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = if (connected) MaterialTheme.colorScheme.surfaceContainerHighest
            else MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (connected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun YouTubeMusicLogoBadge() {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(Color(0xFFFF0033)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = Color.White,
                radius = w * 0.44f,
                style = Stroke(width = w * 0.09f)
            )
            val tri = Path().apply {
                moveTo(w * 0.40f, h * 0.30f)
                lineTo(w * 0.72f, h * 0.50f)
                lineTo(w * 0.40f, h * 0.70f)
                close()
            }
            drawPath(tri, color = Color.White)
        }
    }
}

@Composable
private fun SpotifyLogoBadge() {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(Color(0xFF1DB954)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val w = size.width
            val h = size.height
            val strokeW = w * 0.11f
            // Three signature curved arcs
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -140f,
                sweepAngle = 92f,
                useCenter = false,
                topLeft = Offset(w * 0.06f, h * 0.18f),
                size = Size(w * 0.88f, h * 0.75f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -138f,
                sweepAngle = 88f,
                useCenter = false,
                topLeft = Offset(w * 0.14f, h * 0.36f),
                size = Size(w * 0.72f, h * 0.62f),
                style = Stroke(width = strokeW * 0.88f, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -136f,
                sweepAngle = 82f,
                useCenter = false,
                topLeft = Offset(w * 0.22f, h * 0.54f),
                size = Size(w * 0.56f, h * 0.48f),
                style = Stroke(width = strokeW * 0.76f, cap = StrokeCap.Round)
            )
        }
    }
}
