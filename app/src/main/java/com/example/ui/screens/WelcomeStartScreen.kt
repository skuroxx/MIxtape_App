package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.components.sharpArtworkUrl
import com.example.ui.theme.rememberSongAccentColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class FavoriteArtistHeroUi(
    val artistName: String,
    val imageUrl: String?,
    val fallbackAccent: Color = Color(0xFF2B55F6)
)

@Composable
fun WelcomeStartScreen(
    favoriteArtist: FavoriteArtistHeroUi?,
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artUrl = remember(favoriteArtist?.imageUrl) {
        sharpArtworkUrl(favoriteArtist?.imageUrl.orEmpty()).ifBlank { null }
    }
    val extractedAccent by rememberSongAccentColor(
        artworkUrl = artUrl.orEmpty(),
        trackId = favoriteArtist?.artistName
    )
    val accent = if (artUrl != null && extractedAccent != Color.Unspecified) {
        extractedAccent
    } else {
        favoriteArtist?.fallbackAccent ?: Color(0xFF2B55F6)
    }

    // staged entrance: picture, then words, then the slider
    val intro = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        intro.animateTo(1f, androidx.compose.animation.core.tween(1_100, easing = androidx.compose.animation.core.LinearEasing))
    }
    fun stage(from: Float, to: Float) =
        androidx.compose.animation.core.FastOutSlowInEasing.transform(((intro.value - from) / (to - from)).coerceIn(0f, 1f))
    val drift by androidx.compose.animation.core.rememberInfiniteTransition(label = "intro").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(3_200), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "drift"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.74f)
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    val t = stage(0f, 0.6f)
                    alpha = t
                    scaleX = 0.9f + 0.1f * t
                    scaleY = 0.9f + 0.1f * t
                    translationY = drift * 6.dp.toPx()
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.width * 0.44f
                // two fine rings breathing around the disc
                listOf(1.14f to 0.35f, 1.30f to 0.16f).forEach { (grow, fade) ->
                    drawCircle(
                        color = accent.copy(alpha = fade),
                        radius = radius * (grow + 0.02f * drift),
                        center = Offset(size.width * 0.56f, size.height * 0.54f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                    )
                }
                drawCircle(
                    color = accent,
                    radius = radius,
                    center = Offset(size.width * 0.56f, size.height * 0.54f)
                )
            }

            if (!artUrl.isNullOrBlank()) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = favoriteArtist?.artistName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .fillMaxHeight(0.82f)
                        .clip(CircleShape)
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val slashPath = Path().apply {
                    moveTo(0f, size.height * 0.52f)
                    lineTo(size.width, size.height * 0.94f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(path = slashPath, color = Color.Black)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp)
                .graphicsLayer {
                    val t = stage(0.35f, 1f)
                    alpha = t
                    translationY = (1f - t) * 40.dp.toPx()
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Mixtape",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (!favoriteArtist?.artistName.isNullOrBlank()) {
                    Text(
                        text = "•  ${favoriteArtist?.artistName}",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "The Best Music\nCollection To\nKeep Your Mood",
                color = Color.White,
                fontSize = 33.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )

            Spacer(modifier = Modifier.height(30.dp))

            SwipeToStartSlider(
                accentColor = accent,
                label = "Swipe to Get Started",
                onUnlocked = onGetStarted
            )
        }
    }
}

@Composable
private fun SwipeToStartSlider(
    accentColor: Color,
    label: String,
    onUnlocked: () -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val trackHeight = 64.dp
    val thumbSize = 52.dp
    val paddingPx = with(density) { 6.dp.toPx() }
    val thumbSizePx = with(density) { thumbSize.toPx() }

    var trackWidthPx by remember { mutableIntStateOf(0) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var triggered by remember { mutableStateOf(false) }

    val maxOffsetPx = (trackWidthPx - thumbSizePx - paddingPx * 2).coerceAtLeast(1f)
    val progress = (offsetX / maxOffsetPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(RoundedCornerShape(32.dp))
            .background(Color(0xFF15161A))
            .onSizeChanged { trackWidthPx = it.width }
            .padding(6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .align(Alignment.Center)
                .alpha((1f - progress * 1.4f).coerceIn(0f, 1f))
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .size(thumbSize)
                .clip(CircleShape)
                .background(accentColor)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        if (!triggered) {
                            offsetX = (offsetX + delta).coerceIn(0f, maxOffsetPx)
                        }
                    },
                    onDragStopped = {
                        if (progress >= 0.70f && !triggered) {
                            triggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch {
                                animate(
                                    initialValue = offsetX,
                                    targetValue = maxOffsetPx,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                ) { value, _ -> offsetX = value }
                                onUnlocked()
                            }
                        } else if (!triggered) {
                            scope.launch {
                                animate(
                                    initialValue = offsetX,
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                ) { value, _ -> offsetX = value }
                            }
                        }
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardDoubleArrowRight,
                contentDescription = "Swipe to start",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
