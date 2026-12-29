package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.LyricsState
import com.example.ui.components.lightPressScale
import com.example.ui.theme.playerInk

/** The one-line lyrics under the title, sliding in when they arrive, with a button that opens the full lyrics. */
@Composable
internal fun QuickLyricsPanel(lyricsState: LyricsState, onOpenLyrics: () -> Unit, line: @Composable () -> Unit) {
    var appeared by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(lyricsState is LyricsState.Loaded) {
        appeared = lyricsState is LyricsState.Loaded
    }
    AnimatedVisibility(visible = appeared, enter = fadeIn(tween(350)) + expandVertically(tween(350))) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { line() }
            val bob by rememberInfiniteTransition(label = "quick_lyrics").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                label = "quick_lyrics_bob"
            )
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(playerInk.copy(alpha = 0.12f))
                    .lightPressScale(pressedScale = 0.85f, onClick = onOpenLyrics)
                    .testTag("quick_lyrics_open"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Open full lyrics",
                    tint = playerInk,
                    modifier = Modifier.size(20.dp).graphicsLayer { translationY = -2.dp.toPx() * bob }
                )
            }
        }
    }
}
