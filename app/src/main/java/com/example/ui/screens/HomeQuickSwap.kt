package com.example.ui.screens

import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.MoodBad
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.SentimentDissatisfied
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Mic
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.example.ui.components.pressScale
import com.example.ui.theme.Mx
import com.example.ui.theme.MxSpace
import com.example.ui.theme.MxType
import kotlin.math.abs

/**
 * "Recently played" and "Quick access" share one spot on Home and swap with a slide.
 * Gestures: swipe the header, swipe across Quick access, or pull the recent strip past either end.
 * The swap button does the same for anyone who does not discover the swipe.
 */
@Composable
internal fun RecentQuickSwap(
    hasRecents: Boolean,
    onOpenLiked: () -> Unit,
    onDiscover: () -> Unit,
    onDailyMix: () -> Unit,
    nowPlayingQuery: String?,
    recents: @Composable () -> Unit
) {
    var saved by rememberSaveable { mutableStateOf(false) }
    val quick = saved || !hasRecents
    // which way the content slides: follows the finger
    var direction by remember { mutableStateOf(1) }
    val swap by rememberUpdatedState { dir: Int ->
        if (hasRecents) {
            direction = dir
            saved = !saved
        }
    }

    fun Modifier.swipeToSwap() = pointerInput(Unit) {
        var dragged = 0f
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onDragEnd = { if (abs(dragged) > 56.dp.toPx()) swap(if (dragged < 0f) 1 else -1) },
            onHorizontalDrag = { change, amount ->
                change.consume()
                dragged += amount
            }
        )
    }

    val thresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
    // The strip keeps its own scrolling; only the leftover drag at either end counts towards a swap.
    val pullPastEnd = remember(thresholdPx) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if (consumed.x != 0f) pulled = 0f
                    pulled += available.x
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (abs(pulled) > thresholdPx) swap(if (pulled < 0f) 1 else -1)
                pulled = 0f
                return Velocity.Zero
            }
        }
    }

    Column(Modifier.fillMaxWidth().testTag("home_recent_quick_swap")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .swipeToSwap()
                .padding(start = MxSpace.gutter, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (quick) "Quick access" else "Recently played",
                style = MxType.section,
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hasRecents) {
                IconButton(onClick = { swap(1) }) {
                    Icon(
                        Icons.Rounded.SwapHoriz,
                        contentDescription = if (quick) "Show recently played" else "Show quick access",
                        tint = Mx.mist
                    )
                }
            }
        }
        AnimatedContent(
            targetState = quick,
            transitionSpec = {
                val spec = tween<androidx.compose.ui.unit.IntOffset>(360, easing = FastOutSlowInEasing)
                (slideInHorizontally(spec) { direction * it / 3 } + fadeIn(tween(260, delayMillis = 60))) togetherWith
                    (slideOutHorizontally(spec) { -direction * it / 3 } + fadeOut(tween(160))) using
                    SizeTransform(clip = false)
            },
            label = "recent_quick_swap"
        ) { showQuick ->
            if (showQuick) {
                val genreIcon = rememberGenreIcon(nowPlayingQuery)
                val tintA by androidx.compose.animation.animateColorAsState(MaterialTheme.colorScheme.primary, tween(600), label = "tintA")
                val tintB by androidx.compose.animation.animateColorAsState(MaterialTheme.colorScheme.tertiary, tween(600), label = "tintB")
                val tintC by androidx.compose.animation.animateColorAsState(MaterialTheme.colorScheme.secondary, tween(600), label = "tintC")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .swipeToSwap()
                        .padding(horizontal = MxSpace.gutter),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QuickCard("Liked songs", "Your collection", Icons.Rounded.Favorite, tintA, onOpenLiked, Modifier.weight(1f))
                    QuickCard("Discover", "Your radio", genreIcon ?: Icons.Rounded.Explore, tintB, onDiscover, Modifier.weight(1f))
                    QuickCard("Daily mix", "Made for you", moodIcon(genreIcon) ?: Icons.Rounded.AutoAwesome, tintC, onDailyMix, Modifier.weight(1f))
                }
            } else {
                Box(Modifier.fillMaxWidth().nestedScroll(pullPastEnd)) { recents() }
            }
        }
        if (hasRecents) {
            // two-page pill: the long one is the page on screen
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally).swipeToSwap().padding(top = 10.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                com.example.ui.components.SwipeHintPill(color = Mx.ink.copy(alpha = if (quick) 0.25f else 0.7f), width = if (quick) 8 else 24)
                com.example.ui.components.SwipeHintPill(color = Mx.ink.copy(alpha = if (quick) 0.7f else 0.25f), width = if (quick) 24 else 8)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun QuickCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val base = Mx.slabHigh
    Column(
        modifier = modifier
            .pressScale(onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(lerp(base, tint, 0.22f))
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(lerp(tint, Color.White, 0.55f), tint))),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = { (androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.45f)) + fadeIn()) togetherWith fadeOut() },
                label = "mood_icon"
            ) { Icon(it, contentDescription = null, tint = Color(0xFF14161C), modifier = Modifier.size(30.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = Mx.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = Mx.mist,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
        )
    }
}

/** Genre of the playing song from the iTunes Search API; null (default icons) when unknown or offline. */
@Composable
private fun rememberGenreIcon(query: String?): ImageVector? {
    val genre by androidx.compose.runtime.produceState("", query) {
        value = if (query == null) "" else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val url = "https://itunes.apple.com/search?entity=song&limit=1&term=" + java.net.URLEncoder.encode(query, "UTF-8")
                val conn = java.net.URL(url).openConnection().apply { connectTimeout = 5000; readTimeout = 5000 }
                org.json.JSONObject(conn.getInputStream().bufferedReader().use { it.readText() })
                    .getJSONArray("results").getJSONObject(0).getString("primaryGenreName")
            }.getOrDefault("")
        }
    }
    return when {
        genre.isEmpty() -> null
        "Hip" in genre || "Rap" in genre -> Icons.Rounded.Mic
        "R&B" in genre || "Soul" in genre -> Icons.Rounded.NightsStay
        "Rock" in genre || "Metal" in genre -> Icons.Rounded.Bolt
        "Electronic" in genre || "Dance" in genre -> Icons.Rounded.GraphicEq
        "Pop" in genre -> Icons.Rounded.Star
        else -> Icons.Rounded.MusicNote
    }
}

/** Daily mix face for the playing genre's usual mood (the genre icon stands in for the genre). */
private fun moodIcon(genre: ImageVector?): ImageVector? = when (genre) {
    Icons.Rounded.Star, Icons.Rounded.GraphicEq -> Icons.Rounded.SentimentVerySatisfied // pop, dance: happy
    Icons.Rounded.NightsStay -> Icons.Rounded.SentimentDissatisfied // R&B, soul: sad
    Icons.Rounded.Mic -> Icons.Rounded.LocalFireDepartment // hip-hop: hyped
    Icons.Rounded.Bolt -> Icons.Rounded.MoodBad // rock, metal: intense
    Icons.Rounded.MusicNote -> Icons.Rounded.SentimentSatisfied // anything else: content
    else -> null
}
