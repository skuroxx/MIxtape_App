package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.data.model.LyricsState

/** The one-line lyrics under the title, sliding in when they arrive. Tapping the line opens the full lyrics. */
@Composable
internal fun QuickLyricsPanel(lyricsState: LyricsState, line: @Composable () -> Unit) {
    var appeared by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(lyricsState is LyricsState.Loaded) {
        appeared = lyricsState is LyricsState.Loaded
    }
    AnimatedVisibility(visible = appeared, enter = fadeIn(tween(350)) + expandVertically(tween(350))) {
        Box(Modifier.fillMaxWidth()) { line() }
    }
}
