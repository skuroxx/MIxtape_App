package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The small pill that says "this can be swiped". Decorative: it takes no touches and is silent for screen readers. */
@Composable
fun SwipeHintPill(modifier: Modifier = Modifier, color: Color = Color.White.copy(alpha = 0.45f), width: Int = 36) {
    Box(modifier.size(width = width.dp, height = 4.dp).clip(CircleShape).background(color))
}
