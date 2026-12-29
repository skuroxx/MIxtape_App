package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.account.YouTubeAccountSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EntryMidnight = Color(0xFF5E5CE6)
internal val EntryButton = Color(0xFFE2D6FF)
internal val EntryButtonInk = Color(0xFF1A1040)

/** First-run screen: YouTube Music sign-in, guest mode, backup restore and offline downloads. */
@Composable
fun EntryScreen(
    onSignedIn: () -> Unit,
    onGuest: () -> Unit,
    onImportBackupJson: suspend (String) -> Result<String>,
    onRestored: () -> Unit,
    onOpenDownloads: () -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showLogin by remember { mutableStateOf(false) }
    if (onDismiss != null) BackHandler(onBack = onDismiss)

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                } ?: error("Cannot read selected file")
                onImportBackupJson(raw).getOrThrow()
            }
            Toast.makeText(context, result.getOrElse { "Import failed: ${it.message}" }, Toast.LENGTH_LONG).show()
            if (result.isSuccess) onRestored()
        }
    }

    val bg = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        EntryMidnight.copy(alpha = 0.22f),
                        bg,
                        bg
                    )
                )
            )
            // swallow taps so nothing behind the screen reacts
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(16.dp))

            // Brand hero
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(EntryMidnight, Color(0xFF7B79FF))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_mixtape_mark_white),
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = Color.White
                    )
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    "Mixtape",
                    color = ink,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp
                    )
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Your music, your way.\nHigh-resolution playback & synchronized lyrics.",
                    color = muted,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            // Action stack (M3 Expressive pills, zero scrobble/Last.fm text)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = { showLogin = true },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = onPrimary)
                ) {
                    ButtonContent(Icons.Rounded.PlayArrow, "Login with YouTube Music")
                }

                FilledTonalButton(
                    onClick = onGuest,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = ink
                    )
                ) {
                    ButtonContent(Icons.Rounded.PersonOutline, "Continue as Guest")
                }

                Spacer(Modifier.height(4.dp))

                OutlinedButton(
                    onClick = { pickBackup.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink)
                ) {
                    ButtonContent(Icons.Rounded.CloudDownload, "Restore backup")
                }

                TextButton(
                    onClick = onOpenDownloads,
                    shape = CircleShape,
                    colors = ButtonDefaults.textButtonColors(contentColor = primary)
                ) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Offline Downloads", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }

    if (showLogin) {
        val session = remember { YouTubeAccountSession.get(context) }
        YouTubeLoginDialog(
            onDismiss = { showLogin = false },
            onSignedIn = { cookie -> if (session.signIn(cookie)) { showLogin = false; onSignedIn() } }
        )
    }
}

@Composable
private fun ButtonContent(icon: ImageVector, label: String) {
    Icon(icon, null, Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
    Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
}
