package com.example.ui.settings

import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.data.model.UserSettings
import com.example.ui.screens.YouTubeLoginDialog
import kotlinx.coroutines.launch

/**
 * Dedicated Material 3 Expressive "Connections" Settings subscreen holding YouTube Music & Spotify sign-in.
 */
@Composable
fun ConnectionsSettingsScreen(
    onBack: () -> Unit,
    onSpotifySyncNow: (() -> Unit)? = null,
    settings: UserSettings = UserSettings(),
    onUpdateSettings: (UserSettings) -> Unit = {},
    onYouTubeSyncNow: () -> Unit = {}
) {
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

    SettingSubscreenScaffold(
        title = "Connections",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingCategoryHeader(title = "Music Accounts")
            }
            item {
                ConnectionCard(tint = Color(0xFFFF0033)) {
                    ConnectionDetailRow(
                        title = if (yt.signedIn) (yt.name ?: "YouTube Music") else "YouTube Music",
                        subtitle = when {
                            yt.signedIn -> listOfNotNull(yt.email, yt.handle).joinToString(" · ").ifBlank { "Connected · Google account" }
                            else -> "Sign in for personalised mixes, history & library"
                        },
                        connected = yt.signedIn,
                        actionLabel = if (yt.signedIn) "Sign out" else "Sign in",
                        logo = { YouTubeMusicBadge() },
                        onClick = { if (yt.signedIn) confirmYtSignOut = true else showYtLogin = true }
                    )
                    if (yt.signedIn) {
                        val sync by com.example.data.sync.YtSyncQueue.status.collectAsStateWithLifecycle()
                        val status = if (!settings.syncYouTube) "Off"
                        else sync.error ?: if (sync.pending > 0) "${sync.pending} change(s) waiting to reach YouTube"
                        else "Likes, listens and playlists stay in step"
                        SyncStrip(
                            title = "Auto sync",
                            status = status,
                            isError = settings.syncYouTube && sync.error != null,
                            onSyncNow = if (settings.syncYouTube) onYouTubeSyncNow else null
                        ) {
                            Switch(
                                checked = settings.syncYouTube,
                                onCheckedChange = { onUpdateSettings(settings.copy(syncYouTube = it)) }
                            )
                        }
                    }
                }
            }
            item {
                ConnectionCard(tint = Color(0xFF1DB954)) {
                    ConnectionDetailRow(
                        title = "Spotify",
                        subtitle = when (spotifyState) {
                            SpotifyAuthState.ACTIVE -> "Connected · Canvas, lyrics & library"
                            SpotifyAuthState.DEGRADED -> "Connected · Temporarily retrying"
                            SpotifyAuthState.EXPIRED -> "Session expired · Tap to reconnect"
                            SpotifyAuthState.LOGGED_OUT -> "Sign in for Canvas videos, lyrics, liked songs & playlists"
                        },
                        connected = spotifyConnected && spotifyState != SpotifyAuthState.EXPIRED,
                        actionLabel = when (spotifyState) {
                            SpotifyAuthState.LOGGED_OUT -> "Sign in"
                            SpotifyAuthState.EXPIRED -> "Reconnect"
                            else -> "Sign out"
                        },
                        logo = { SpotifyBadge() },
                        onClick = {
                            if (spotifyState == SpotifyAuthState.LOGGED_OUT || spotifyState == SpotifyAuthState.EXPIRED) {
                                context.startActivity(Intent(context, SpotifyLoginActivity::class.java))
                            } else {
                                confirmSpotifySignOut = true
                            }
                        }
                    )
                    if (spotifyState == SpotifyAuthState.ACTIVE && onSpotifySyncNow != null) {
                        SyncStrip(
                            title = "Auto sync",
                            status = "Liked Songs and playlists sync when you open Mixtape",
                            isError = false,
                            onSyncNow = onSpotifySyncNow
                        )
                    }
                }
            }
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

private class FallingPiece(val x: Float, val start: Float, val laps: Int, val turns: Int, val size: Float, val kind: Int)

/** Fixed positions, so the pieces do not jump when the card is redrawn. Whole laps and turns make the loop seamless. */
private val fallingPieces = List(11) { i ->
    FallingPiece(
        x = (i * 0.618034f + 0.07f) % 1f,
        start = (i * 0.381966f) % 1f,
        laps = 1 + i % 2,
        turns = if (i % 2 == 0) 1 else -1,
        size = 7f + (i * 5) % 7,
        kind = i % 4
    )
}

/** One service's card: Material shapes drift down behind its sign-in and sync controls. */
@Composable
private fun ConnectionCard(tint: Color, content: @Composable ColumnScope.() -> Unit) {
    // read only while drawing, so the animation never recomposes the card; it stops when animations are turned off
    val phase = rememberInfiniteTransition(label = "falling").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart),
        label = "fall"
    )
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(24.dp),
        // the service's own colour, mixed into the theme surface so text stays readable in light and dark
        color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainerHigh, tint, 0.18f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.drawBehind {
                fallingPieces.forEachIndexed { i, piece ->
                    val s = piece.size.dp.toPx()
                    val progress = (piece.start + phase.value * piece.laps) % 1f
                    // starts above the card and leaves below it
                    val center = Offset(piece.x * size.width, progress * (size.height + 2 * s) - s)
                    val color = (if (i % 3 == 0) accent else tint).copy(alpha = 0.26f)
                    val topLeft = Offset(center.x - s / 2, center.y - s / 2)
                    rotate(degrees = phase.value * 360f * piece.turns + i * 37f, pivot = center) {
                        when (piece.kind) {
                            0 -> drawCircle(color, s / 2, center)
                            1 -> drawRoundRect(color, topLeft, Size(s, s), CornerRadius(s * 0.3f))
                            2 -> drawRoundRect(color, Offset(center.x - s / 4, center.y - s * 0.7f), Size(s / 2, s * 1.4f), CornerRadius(s / 4))
                            else -> drawPath(Path().apply {
                                moveTo(center.x, topLeft.y)
                                lineTo(topLeft.x + s, topLeft.y + s)
                                lineTo(topLeft.x, topLeft.y + s)
                                close()
                            }, color)
                        }
                    }
                }
            },
            content = content
        )
    }
}

/** The lower half of a card: what sync is doing, its switch if it has one, and a "Sync now" button. */
@Composable
private fun SyncStrip(
    title: String,
    status: String,
    isError: Boolean,
    onSyncNow: (() -> Unit)?,
    control: @Composable () -> Unit = {}
) {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onSyncNow != null) TextButton(onClick = onSyncNow) { Text("Sync now") }
        control()
    }
}

@Composable
private fun ConnectionDetailRow(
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
                maxLines = 2,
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
private fun YouTubeMusicBadge() {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color(0xFFFF0033)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val w = size.width
            val h = size.height
            drawCircle(color = Color.White, radius = w * 0.44f, style = Stroke(width = w * 0.09f))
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
private fun SpotifyBadge() {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color(0xFF1DB954)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val w = size.width
            val h = size.height
            val strokeW = w * 0.11f
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -140f, sweepAngle = 92f, useCenter = false,
                topLeft = Offset(w * 0.06f, h * 0.18f), size = Size(w * 0.88f, h * 0.75f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -138f, sweepAngle = 88f, useCenter = false,
                topLeft = Offset(w * 0.14f, h * 0.36f), size = Size(w * 0.72f, h * 0.62f),
                style = Stroke(width = strokeW * 0.88f, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color(0xFF0B0B0D),
                startAngle = -136f, sweepAngle = 82f, useCenter = false,
                topLeft = Offset(w * 0.22f, h * 0.54f), size = Size(w * 0.56f, h * 0.48f),
                style = Stroke(width = strokeW * 0.76f, cap = StrokeCap.Round)
            )
        }
    }
}
