package com.example.lyrics.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay

/** Songs already introduced this run, per place, so reopening the lyrics does not repeat it. */
private val introduced = mutableSetOf<String>()

private fun providerName(source: String): String = when {
    source.startsWith("InnerTube", ignoreCase = true) -> "YouTube Music"
    else -> source
}

/**
 * At the start of a song, shows who the lyrics come from, then fades into the lyrics. It lasts at most 1.8 s and
 * ends sooner when the first line is about to be sung. Skipped when the song is already well under way.
 */
@Composable
internal fun ProviderIntro(
    source: String,
    songKey: String,
    positionMs: Long,
    firstLineSec: Float,
    ink: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    alignment: Alignment = Alignment.Center,
    content: @Composable () -> Unit
) {
    val key = "$songKey|$source"
    var showing by remember(key) {
        mutableStateOf(source.isNotBlank() && positionMs < 15_000L && key !in introduced)
    }
    LaunchedEffect(key) {
        if (!showing) return@LaunchedEffect
        val untilFirstLine = (firstLineSec * 1000f).toLong() - positionMs
        delay(untilFirstLine.coerceIn(700L, 1_800L))
        // marked only after it has been seen in full
        introduced.add(key)
        showing = false
    }
    val contentAlpha by animateFloatAsState(
        targetValue = if (showing) 0f else 1f,
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "lyrics_after_provider"
    )
    Box(modifier, contentAlignment = alignment) {
        Box(Modifier.graphicsLayer { alpha = contentAlpha }) { content() }
        AnimatedVisibility(
            visible = showing,
            enter = fadeIn(tween(300)) + scaleIn(tween(450, easing = FastOutSlowInEasing), initialScale = 0.85f),
            exit = fadeOut(tween(350)) + slideOutVertically(tween(350)) { -it / 2 }
        ) {
            Text(
                text = "Lyrics from ${providerName(source)}",
                style = style.copy(fontWeight = FontWeight.Bold),
                color = ink.copy(alpha = 0.85f),
                maxLines = 1
            )
        }
    }
}
