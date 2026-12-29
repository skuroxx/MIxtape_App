package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val REPO_URL = "https://github.com/skuroxx/MIxtape_App"

/** Once per app run at most, and not again the same day. */
private var shownThisRun = false

/**
 * A small card asking for a GitHub star. The "Close" and "Don't show again" choices appear after five seconds.
 * It never blocks the screen behind it. [allowed] is false while something else has the person's attention.
 */
@Composable
fun StarRepoPrompt(allowed: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("star_prompt", Context.MODE_PRIVATE) }
    var visible by rememberSaveable { mutableStateOf(false) }
    var choices by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(allowed) {
        if (!allowed || shownThisRun || prefs.getBoolean("never", false)) return@LaunchedEffect
        val today = System.currentTimeMillis() / 86_400_000L
        if (prefs.getLong("day", -1L) == today) return@LaunchedEffect
        delay(6_000L) // let the app settle first
        shownThisRun = true
        prefs.edit().putLong("day", today).apply()
        visible = true
    }
    LaunchedEffect(visible, allowed) {
        if (visible && allowed && !choices) {
            delay(5_000L)
            choices = true
        }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible && allowed,
            enter = slideInVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .widthIn(max = 420.dp)
                    .testTag("star_repo_prompt")
            ) {
                Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TwinklingStar()
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("Enjoying Mixtape?", style = MaterialTheme.typography.titleSmall)
                            Text("A star on GitHub helps a lot", style = MaterialTheme.typography.bodySmall)
                        }
                        FilledTonalButton(onClick = {
                            val opened = runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.isSuccess
                            if (opened) {
                                prefs.edit().putBoolean("never", true).apply()
                                visible = false
                            }
                        }) { Text("Star") }
                    }
                    AnimatedVisibility(visible = choices, enter = expandVertically() + fadeIn()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                prefs.edit().putBoolean("never", true).apply()
                                visible = false
                            }) { Text("Don’t show again") }
                            TextButton(onClick = { visible = false }) { Text("Close") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TwinklingStar() {
    val beat = rememberInfiniteTransition(label = "star").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "twinkle"
    )
    Icon(
        Icons.Filled.Star,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp).graphicsLayer {
            val t = beat.value
            scaleX = 0.85f + 0.3f * t
            scaleY = 0.85f + 0.3f * t
            rotationZ = -12f + 24f * t
        }
    )
}
