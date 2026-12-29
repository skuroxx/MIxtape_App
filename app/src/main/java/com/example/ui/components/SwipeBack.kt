package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp

/**
 * Swipe right anywhere on the page to go back; the page follows the finger. Horizontal lists inside the page keep
 * their own scrolling, because a child takes the drag before this does.
 */
fun Modifier.swipeBack(onBack: () -> Unit): Modifier = composed {
    val offset = remember { mutableFloatStateOf(0f) }
    val width = remember { mutableFloatStateOf(1f) }
    val state = rememberDraggableState { dx ->
        offset.floatValue = (offset.floatValue + dx).coerceAtLeast(0f)
    }
    onSizeChanged { width.floatValue = it.width.toFloat().coerceAtLeast(1f) }
        .draggable(
            state = state,
            orientation = Orientation.Horizontal,
            onDragStopped = { velocity ->
                val x = offset.floatValue
                if (x > width.floatValue * 0.14f || (velocity > 350f && x > 24f)) {
                    onBack()
                } else {
                    Animatable(x).animateTo(0f) { offset.floatValue = value }
                }
            }
        )
        // read in the draw phase only, so dragging never recomposes the page
        .graphicsLayer { translationX = offset.floatValue }
}

/** The upright pill on the left edge of a page that can be swiped back. */
@Composable
fun SwipeBackPill(modifier: Modifier = Modifier) {
    Box(modifier.size(width = 4.dp, height = 36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.4f)))
}
