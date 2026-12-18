package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.canvas.CanvasServices
import com.example.canvas.SpotifyAuthState
import com.example.canvas.SpotifyLoginContract
import com.example.data.model.AppAuthMode
import com.example.data.model.ENTRY_EXPERIENCE_ANIMATED_ARTWORK
import com.example.data.model.ENTRY_EXPERIENCE_CANVAS_LOGIN
import com.example.ui.components.APPLE_ARTWORK_FADE_FRACTION
import com.example.ui.components.APPLE_TOP_WASH_MAX_ALPHA
import com.example.ui.components.APPLE_TOP_WASH_MIN_ALPHA
import com.example.ui.components.AppleMusicMeshBackdrop
import com.example.ui.components.appleMusicVerticalFadeEdges
import com.example.ui.components.appleTopWashBrush
import com.example.ui.components.rememberAppleMusicMesh
import com.example.ui.components.sharpArtworkUrl
import com.example.ui.components.smoothScrimBrush
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

private val CanvasEmerald = Color(0xFF40D96A)

/**
 * Recreates BOTH SimpMusic entry & visual experiences without merging them:
 * 1. Spotify Canvas Login Experience (vertical Canvas presentation, real WebView + sp_dc authentication)
 * 2. No-Login Animated Artwork Experience (Apple Music smoothstep dissolving artwork + sampled color mesh,
 *    continuous motion, and persisted Guest entry into Mixtape without authentication prompts)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpMusicEntryExperience(
    initialMode: String = ENTRY_EXPERIENCE_ANIMATED_ARTWORK,
    favoriteArtist: FavoriteArtistHeroUi?,
    currentUserName: String,
    isDismissible: Boolean = false,
    onDismiss: () -> Unit = {},
    onEnterGuest: (displayName: String, suppressPrompt: Boolean) -> Unit,
    onAuthenticatedComplete: (displayName: String) -> Unit,
    onSwitchToGuestLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { CanvasServices.session(context) }
    val authState by session.state.collectAsStateWithLifecycle()
    val loggedIn = authState == SpotifyAuthState.ACTIVE || authState == SpotifyAuthState.DEGRADED
    val initialPage = if (initialMode == ENTRY_EXPERIENCE_CANVAS_LOGIN) 0 else 1
    val pagerState = rememberPagerState(initialPage = initialPage) { 2 }

    var launchingSpotifyWebView by remember { mutableStateOf(false) }
    var authErrorBanner by remember { mutableStateOf<String?>(null) }
    var showDevCookieSheet by remember { mutableStateOf(false) }

    val spotifyLoginLauncher = rememberLauncherForActivityResult(SpotifyLoginContract()) { connected ->
        launchingSpotifyWebView = false
        if (connected) {
            authErrorBanner = null
            scope.launch { CanvasServices.onSourcesChanged(context) }
            onAuthenticatedComplete(currentUserName.ifBlank { "Listener" })
        } else {
            val currentAuth = session.state.value
            if (currentAuth == SpotifyAuthState.LOGGED_OUT) {
                authErrorBanner = "Sign-in was canceled before Spotify issued an sp_dc session."
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> CanvasLoginExperiencePage(
                    favoriteArtist = favoriteArtist,
                    authState = authState,
                    isLaunchingAuth = launchingSpotifyWebView,
                    authErrorMessage = authErrorBanner,
                    onSignInSpotify = {
                        authErrorBanner = null
                        launchingSpotifyWebView = true
                        spotifyLoginLauncher.launch(Unit)
                    },
                    onOpenDevCookieSheet = {
                        authErrorBanner = null
                        showDevCookieSheet = true
                    },
                    onContinueAuthenticated = {
                        onAuthenticatedComplete(currentUserName.ifBlank { "Listener" })
                    },
                    onLogOutToGuest = {
                        onSwitchToGuestLogout()
                    },
                    onSwitchToAnimatedArtwork = {
                        scope.launch { pagerState.animateScrollToPage(1) }
                    }
                )

                else -> NoLoginAnimatedArtworkPage(
                    favoriteArtist = favoriteArtist,
                    authMode = when {
                        loggedIn -> AppAuthMode.AUTHENTICATED
                        else -> AppAuthMode.GUEST
                    },
                    defaultName = currentUserName,
                    onEnterGuest = onEnterGuest,
                    onSwitchToCanvasLogin = {
                        scope.launch { pagerState.animateScrollToPage(0) }
                    }
                )
            }
        }

        // Top floating dual-experience switcher (keeps BOTH experiences distinctly selectable)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.34f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Row(
                    modifier = Modifier.padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExperienceTabChip(
                        label = "Canvas Login",
                        selected = pagerState.currentPage == 0,
                        accent = CanvasEmerald,
                        onClick = { scope.launch { pagerState.animateScrollToPage(0) } }
                    )
                    ExperienceTabChip(
                        label = "Animated Artwork",
                        selected = pagerState.currentPage == 1,
                        accent = ArtworkLavender,
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = { scope.launch { pagerState.animateScrollToPage(1) } }
                    )
                }
            }
            if (isDismissible) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White
                    )
                }
            }
        }
    }

    if (showDevCookieSheet) {
        val clipboard = LocalClipboardManager.current
        var spDcInput by remember { mutableStateOf("") }
        var manualError by remember { mutableStateOf<String?>(null) }
        ModalBottomSheet(
            onDismissRequest = { showDevCookieSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF14181F),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Paste Spotify sp_dc Cookie",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "SimpMusic Developer Mode: enter your `sp_dc` token or cookie header to authenticate Spotify Canvas directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
                OutlinedTextField(
                    value = spDcInput,
                    onValueChange = { spDcInput = it; manualError = null },
                    label = { Text("sp_dc") },
                    placeholder = { Text("AQ...") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) {
                                    spDcInput = pasted
                                    manualError = null
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.ContentPaste, "Paste", tint = CanvasEmerald)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CanvasEmerald,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = CanvasEmerald,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (manualError != null) {
                    Text(
                        text = manualError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showDevCookieSheet = false }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.72f))
                    }
                    Button(
                        onClick = {
                            if (session.save(spDcInput)) {
                                showDevCookieSheet = false
                                scope.launch { CanvasServices.onSourcesChanged(context) }
                                Toast.makeText(context, "Spotify connected", Toast.LENGTH_SHORT).show()
                                onAuthenticatedComplete(currentUserName.ifBlank { "Listener" })
                            } else {
                                manualError = "Invalid sp_dc cookie format (must be at least 40 valid characters)."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CanvasEmerald,
                            contentColor = Color.Black
                        ),
                        shape = CircleShape
                    ) {
                        Text("Connect", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

private val CanvasEdgeGreen = Color(0xFF1B9E45)
private val ArtworkLavender = Color(0xFF8E7DFF)
private val ArtworkButtonLavender = Color(0xFFE8E2FF)
private val ArtworkInk = Color(0xFF181A38)

@Composable
private fun ExperienceTabChip(
    label: String,
    selected: Boolean,
    accent: Color,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) accent else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected && icon != null) {
                Icon(icon, null, tint = Color(0xFF0B0F14), modifier = Modifier.size(18.dp))
            }
            Text(
                text = label,
                color = if (selected) Color(0xFF0B0F14) else Color.White.copy(alpha = 0.70f),
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/** Rounded-top translucent panel that holds the copy and actions on both entry pages. */
@Composable
private fun EntryGlassSheet(
    tint: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.66f), tint)))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), shape)
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}

/** Pill button with a darker lip underneath, as in the Canvas Login mockup. */
@Composable
private fun RaisedPillButton(
    onClick: () -> Unit,
    container: Color,
    edge: Color,
    content: Color,
    enabled: Boolean = true,
    rowContent: @Composable RowScope.() -> Unit
) {
    val lip = 4.dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val l = lip.toPx()
                val h = size.height - l
                drawRoundRect(
                    color = edge,
                    topLeft = Offset(0f, l),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f)
                )
            }
            .padding(bottom = lip)
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = container,
                contentColor = content,
                disabledContainerColor = container.copy(alpha = 0.6f),
                disabledContentColor = content.copy(alpha = 0.7f)
            ),
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 16.dp),
            modifier = Modifier.fillMaxWidth(),
            content = rowContent
        )
    }
}

@Composable
private fun OutlinePill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rowContent: @Composable RowScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.30f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = rowContent
        )
    }
}

/** Procedural green aurora used when no artist artwork is available yet. */
@Composable
private fun CanvasAuroraBackdrop(phase: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val p = phase()
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF03110C), Color(0xFF062A1E), Color(0xFF04170F))
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF2FE0A0).copy(alpha = 0.34f), Color.Transparent),
                center = Offset(size.width * (0.28f + 0.05f * cos(p)), size.height * (0.42f + 0.03f * sin(p))),
                radius = size.minDimension * 0.30f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1DB954).copy(alpha = 0.30f), Color.Transparent),
                center = Offset(size.width * (0.82f + 0.04f * sin(p)), size.height * 0.30f),
                radius = size.maxDimension * 0.42f
            )
        )
        val pi = Math.PI.toFloat()
        val steps = 48
        for (i in 0 until 6) {
            val path = Path()
            val baseY = size.height * (0.10f + 0.13f * i)
            val amp = size.height * (0.045f + 0.010f * i)
            for (s in 0..steps) {
                val t = s / steps.toFloat()
                val y = baseY +
                    amp * sin(t * (2.0f + 0.4f * i) * pi + p + i * 1.3f) +
                    amp * 0.45f * sin(t * 5.0f * pi - p * 2f + i)
                if (s == 0) path.moveTo(0f, y) else path.lineTo(size.width * t, y)
            }
            val tone = if (i % 2 == 0) Color(0xFF3DDC97) else Color(0xFF1FA67A)
            drawPath(path, tone.copy(alpha = 0.10f), style = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, tone.copy(alpha = 0.22f), style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, Color(0xFFB8FFE0).copy(alpha = 0.50f), style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

private class GlowDot(val x: Float, val y: Float, val r: Float, val tone: Int, val offset: Float)

/** Procedural purple/blue wave mesh with drifting particles for the no-login page. */
@Composable
private fun ArtworkWaveBackdrop(phase: () -> Float, modifier: Modifier = Modifier) {
    val dots = remember {
        val rnd = kotlin.random.Random(7)
        List(30) {
            GlowDot(rnd.nextFloat(), rnd.nextFloat() * 0.6f, 1.5f + rnd.nextFloat() * 3.5f, rnd.nextInt(3), rnd.nextFloat() * 6.28f)
        }
    }
    Canvas(modifier = modifier) {
        val p = phase()
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF1A1650), Color(0xFF5A1F7E), Color(0xFF2A2A78), Color(0xFF181A38))
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFB44BD8).copy(alpha = 0.40f), Color.Transparent),
                center = Offset(size.width * (0.85f + 0.04f * cos(p)), size.height * 0.20f),
                radius = size.maxDimension * 0.40f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF3EC9F0).copy(alpha = 0.34f), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * (0.42f + 0.03f * sin(p))),
                radius = size.maxDimension * 0.32f
            )
        )
        val pi = Math.PI.toFloat()
        val steps = 48
        for (i in 0 until 4) {
            val upper = i < 2
            val path = Path()
            val baseY = size.height * (if (upper) 0.17f + 0.07f * i else 0.40f + 0.07f * (i - 2))
            val amp = size.height * 0.05f
            for (s in 0..steps) {
                val t = s / steps.toFloat()
                val dir = if (upper) 1f else -1f
                val y = baseY + dir * amp * sin(t * 1.5f * pi + p + i) - dir * amp * 0.9f * t
                if (s == 0) path.moveTo(0f, y) else path.lineTo(size.width * t, y)
            }
            val tone = if (upper) Color(0xFFC77DFF) else Color(0xFF6FE3FF)
            drawPath(path, tone.copy(alpha = 0.12f), style = Stroke(width = 34.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, tone.copy(alpha = 0.26f), style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, Color.White.copy(alpha = 0.55f), style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
        }
        dots.forEach { d ->
            val tw = 0.55f + 0.45f * sin(p * 2f + d.offset)
            val c = when (d.tone) {
                0 -> Color(0xFFD58BFF)
                1 -> Color(0xFF7FD8FF)
                else -> Color(0xFFA9A3FF)
            }
            drawCircle(c.copy(alpha = 0.22f * tw), radius = d.r.dp.toPx() * 2.4f, center = Offset(d.x * size.width, d.y * size.height))
            drawCircle(c.copy(alpha = 0.85f * tw), radius = d.r.dp.toPx(), center = Offset(d.x * size.width, d.y * size.height))
        }
    }
}

/** Centered glowing waveform glyph: five rounded bars between two pairs of arcs. */
@Composable
private fun WaveformGlyph(phase: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val p = phase()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val barW = 7.dp.toPx()
        val gap = 15.dp.toPx()
        val maxH = size.height * 0.92f
        val base = floatArrayOf(0.22f, 0.70f, 1.0f, 0.60f, 0.22f)
        for (pass in 0..1) {
            val glow = pass == 0
            base.forEachIndexed { i, f ->
                val h = maxH * f * (0.88f + 0.12f * sin(p * 3f + i))
                val x = cx + (i - 2) * gap
                val w = if (glow) barW * 2.6f else barW
                drawRoundRect(
                    color = if (glow) Color(0xFFCFC4FF).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.95f),
                    topLeft = Offset(x - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(w / 2f, w / 2f)
                )
            }
        }
        val radii = floatArrayOf(size.width * 0.34f, size.width * 0.46f)
        val sweeps = floatArrayOf(80f, 70f)
        radii.forEachIndexed { k, r ->
            val a = if (k == 0) 0.95f else 0.55f
            val stroke = Stroke(width = (if (k == 0) 7 else 6).dp.toPx(), cap = StrokeCap.Round)
            val topLeft = Offset(cx - r, cy - r)
            val arcSize = Size(r * 2f, r * 2f)
            drawArc(Color(0xFFBBA9FF).copy(alpha = a), 180f - sweeps[k] / 2f, sweeps[k], false, topLeft, arcSize, style = stroke)
            drawArc(Color(0xFF7FE8FF).copy(alpha = a), -sweeps[k] / 2f, sweeps[k], false, topLeft, arcSize, style = stroke)
        }
    }
}

/**
 * EXPERIENCE 1 — Spotify Canvas Login: aurora/Canvas stage on top, glass sheet with the
 * real WebView sign-in and sp_dc actions on the bottom. Tap the stage to hide the sheet.
 */
@Composable
private fun CanvasLoginExperiencePage(
    favoriteArtist: FavoriteArtistHeroUi?,
    authState: SpotifyAuthState,
    isLaunchingAuth: Boolean,
    authErrorMessage: String?,
    onSignInSpotify: () -> Unit,
    onOpenDevCookieSheet: () -> Unit,
    onContinueAuthenticated: () -> Unit,
    onLogOutToGuest: () -> Unit,
    onSwitchToAnimatedArtwork: () -> Unit
) {
    val artUrl = remember(favoriteArtist?.imageUrl) {
        sharpArtworkUrl(favoriteArtist?.imageUrl.orEmpty()).ifBlank { null }
    }
    var controlsFocused by remember { mutableStateOf(true) }
    val controlsAlpha by animateFloatAsState(
        targetValue = if (controlsFocused) 1f else 0f,
        animationSpec = tween(320),
        label = "canvasFocusAlpha"
    )
    val motion = rememberInfiniteTransition(label = "canvasStageMotion")
    val drift by motion.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "canvasDrift"
    )
    val scalePulse = 1.12f + 0.06f * sin(drift)
    val translateX = 24f * cos(drift * 0.8f)
    val translateY = 30f * sin(drift)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF03100B))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlsFocused = !controlsFocused }
    ) {
        if (artUrl != null) {
            AsyncImage(
                model = artUrl,
                contentDescription = favoriteArtist?.artistName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scalePulse
                        scaleY = scalePulse
                        translationX = translateX
                        translationY = translateY
                    }
                    .alpha(0.76f)
            )
        } else {
            CanvasAuroraBackdrop(phase = { drift }, modifier = Modifier.fillMaxSize())
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.24f)
                .background(smoothScrimBrush(from = Color.Black.copy(alpha = 0.60f), to = Color.Transparent))
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(if (controlsFocused) 0.50f else 0.30f)
                .background(
                    smoothScrimBrush(
                        from = Color.Transparent,
                        to = Color.Black.copy(alpha = if (controlsFocused) 0.55f else 0.80f)
                    )
                )
        )

        // Mode hint, under the tab switcher
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.30f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 70.dp, start = 16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Visibility, null, tint = CanvasEmerald, modifier = Modifier.size(18.dp))
                Text(
                    text = if (controlsFocused) "Canvas Mode • Tap stage to preview" else "Clean Canvas • Tap to restore",
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Center hint
        if (controlsAlpha > 0.01f) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { alpha = controlsAlpha }
            ) {
                Text(
                    text = "Tap stage to preview",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Glass sheet with the real Spotify Canvas login controls
        if (controlsAlpha > 0.01f) {
            val isActive = authState == SpotifyAuthState.ACTIVE || authState == SpotifyAuthState.DEGRADED
            EntryGlassSheet(
                tint = Color(0xFF0B1A14).copy(alpha = 0.90f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = controlsAlpha }
            ) {
                Surface(
                    shape = CircleShape,
                    color = when (authState) {
                        SpotifyAuthState.ACTIVE -> CanvasEmerald.copy(alpha = 0.18f)
                        SpotifyAuthState.EXPIRED -> Color(0xFFFF6B6B).copy(alpha = 0.20f)
                        else -> Color.White.copy(alpha = 0.08f)
                    },
                    border = BorderStroke(
                        1.dp,
                        when (authState) {
                            SpotifyAuthState.ACTIVE -> CanvasEmerald.copy(alpha = 0.6f)
                            SpotifyAuthState.EXPIRED -> Color(0xFFFF6B6B).copy(alpha = 0.6f)
                            else -> Color.White.copy(alpha = 0.24f)
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Key,
                            contentDescription = null,
                            tint = if (isActive) CanvasEmerald else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = when (authState) {
                                SpotifyAuthState.ACTIVE -> "Authenticated • Spotify Canvas Ready"
                                SpotifyAuthState.DEGRADED -> "Spotify Active • Cooldown fallback"
                                SpotifyAuthState.EXPIRED -> "Spotify Session Expired"
                                SpotifyAuthState.LOGGED_OUT -> "Spotify Canvas Account"
                            },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Text(
                    text = if (isActive) "Spotify Canvas\nConnected" else "Canvas Login\nExperience",
                    color = Color.White,
                    fontSize = 40.sp,
                    lineHeight = 44.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1).sp
                )

                Text(
                    text = "Full-bleed 9:16 looping Spotify Canvas videos and line-synced Spotify lyrics via encrypted local session.",
                    color = Color.White.copy(alpha = 0.70f),
                    fontSize = 15.sp,
                    lineHeight = 21.sp
                )

                if (!authErrorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0x33FF5252),
                        border = BorderStroke(1.dp, Color(0x66FF5252))
                    ) {
                        Text(
                            text = authErrorMessage,
                            color = Color(0xFFFFB4B4),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (isActive) {
                    RaisedPillButton(
                        onClick = onContinueAuthenticated,
                        container = CanvasEmerald,
                        edge = CanvasEdgeGreen,
                        content = Color.Black
                    ) {
                        Text("Enter with Spotify Account", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, modifier = Modifier.size(18.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinePill(onClick = onSignInSpotify, modifier = Modifier.weight(1f)) {
                            Text("Switch Account", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinePill(onClick = onLogOutToGuest, modifier = Modifier.weight(1f)) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Log out", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    RaisedPillButton(
                        onClick = onSignInSpotify,
                        enabled = !isLaunchingAuth,
                        container = CanvasEmerald,
                        edge = CanvasEdgeGreen,
                        content = Color.Black
                    ) {
                        if (isLaunchingAuth) {
                            com.example.ui.components.WavyLoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                size = 18.dp,
                                color = Color.Black,
                                strokeWidth = 2.dp,
                                alwaysWavy = true
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Opening Spotify Sign-In…", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        } else {
                            Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign in with Spotify", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinePill(onClick = onOpenDevCookieSheet) {
                            Icon(Icons.Rounded.Code, null, tint = CanvasEmerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Paste sp_dc Cookie", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinePill(onClick = onSwitchToAnimatedArtwork) {
                            Text("No Login / Guest →", color = Color.White.copy(alpha = 0.88f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * EXPERIENCE 2 — No-Login Animated Artwork & Guest Mode. Artist artwork + sampled mesh when
 * available, otherwise the procedural purple wave backdrop with the waveform glyph.
 * Persists Guest mode through [onEnterGuest].
 */
@Composable
private fun NoLoginAnimatedArtworkPage(
    favoriteArtist: FavoriteArtistHeroUi?,
    authMode: AppAuthMode,
    defaultName: String,
    onEnterGuest: (displayName: String, suppressPrompt: Boolean) -> Unit,
    onSwitchToCanvasLogin: () -> Unit
) {
    val density = LocalDensity.current
    val artUrl = remember(favoriteArtist?.imageUrl) {
        sharpArtworkUrl(favoriteArtist?.imageUrl.orEmpty()).ifBlank { null }
    }
    val mesh = rememberAppleMusicMesh(
        artworkUrl = artUrl,
        seed = (artUrl ?: favoriteArtist?.artistName ?: "MixtapeGuest").hashCode()
    )

    var dontPromptAgain by remember { mutableStateOf(true) }
    val motion = rememberInfiniteTransition(label = "appleArtworkMotion")
    val phase by motion.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "applePhase"
    )
    val breathScale = 1.045f + 0.035f * sin(phase)
    val panX = 14f * cos(phase * 0.75f)
    val panY = 16f * sin(phase)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
        val topInset = statusBarHeight
        val artworkHeight = (maxWidth / (3f / 4f)).coerceAtMost(maxHeight * 0.62f)
        val artworkFade = artworkHeight * APPLE_ARTWORK_FADE_FRACTION
        val meshSeam = topInset + artworkHeight
        val topHold = topInset + topInset + ((artworkHeight - topInset - artworkFade) / 2).coerceAtLeast(0.dp)

        AppleMusicMeshBackdrop(
            mesh = mesh,
            seam = meshSeam,
            topHold = topHold,
            modifier = Modifier.fillMaxSize()
        )

        if (artUrl == null) {
            ArtworkWaveBackdrop(phase = { phase }, modifier = Modifier.fillMaxSize())
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset)
                .fillMaxWidth()
                .height(artworkHeight)
                .appleMusicVerticalFadeEdges(
                    topFade = topInset.coerceAtLeast(24.dp),
                    bottomFade = artworkFade
                )
        ) {
            if (artUrl != null) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = favoriteArtist?.artistName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = breathScale
                            scaleY = breathScale
                            translationX = panX
                            translationY = panY
                        }
                )
            } else {
                WaveformGlyph(
                    phase = { phase },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 130.dp, height = 100.dp)
                )
            }
        }

        val topWashAlpha by animateFloatAsState(
            targetValue = APPLE_TOP_WASH_MIN_ALPHA +
                (APPLE_TOP_WASH_MAX_ALPHA - APPLE_TOP_WASH_MIN_ALPHA) * (mesh?.topLuminance ?: 0.5f),
            animationSpec = tween(700),
            label = "appleTopWash"
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusBarHeight + 32.dp)
                .background(appleTopWashBrush(topWashAlpha))
        )

        EntryGlassSheet(
            tint = ArtworkInk.copy(alpha = 0.90f),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (authMode == AppAuthMode.AUTHENTICATED) {
                            "Animated Artwork • Spotify Also Connected"
                        } else {
                            "Guest Mode • No Account Needed"
                        },
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Text(
                text = "Animated Artwork\nWithout Login",
                color = Color.White,
                fontSize = 40.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp
            )

            Text(
                text = "Continuous 3:4 motion artwork and smooth color mesh backdrops powered locally — enter freely as a guest with full library & EQ support.",
                color = Color.White.copy(alpha = 0.76f),
                fontSize = 15.sp,
                lineHeight = 21.sp
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .toggleable(
                        value = dontPromptAgain,
                        role = Role.Checkbox,
                        onValueChange = { dontPromptAgain = it }
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val boxShape = RoundedCornerShape(7.dp)
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(boxShape)
                        .background(if (dontPromptAgain) Color(0xFFF1EEFF) else Color.Transparent)
                        .border(
                            2.dp,
                            if (dontPromptAgain) Color.Transparent else Color.White.copy(alpha = 0.60f),
                            boxShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (dontPromptAgain) {
                        Icon(Icons.Rounded.Check, null, tint = ArtworkInk, modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    text = "Remember Guest Mode (do not prompt for login again)",
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.sp
                )
            }

            Button(
                onClick = { onEnterGuest(defaultName.ifBlank { "Guest" }, dontPromptAgain) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ArtworkButtonLavender,
                    contentColor = ArtworkInk
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(vertical = 18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Continue as Guest", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, modifier = Modifier.size(20.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onSwitchToCanvasLogin) {
                    Text(
                        text = "Have Spotify? Use Canvas Login →",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
