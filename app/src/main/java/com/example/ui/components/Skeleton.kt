package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape

/** One shared 0..1 sweep for every placeholder on screen. Read it only while drawing (never in composition). */
@Composable
fun rememberSkeletonSweep(): State<Float> {
    val transition = rememberInfiniteTransition(label = "skeleton")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "skeleton_sweep"
    )
}

/** A placeholder block with a soft highlight sweeping across it. */
@Composable
fun Modifier.bone(sweep: State<Float>, shape: Shape): Modifier = this
    .clip(shape)
    .background(Mx.slabHigh.copy(alpha = 0.55f))
    .drawWithContent {
        drawContent()
        val w = size.width.coerceAtLeast(1f)
        val x = (sweep.value * 3f - 1f) * w
        drawRect(
            Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent),
                startX = x,
                endX = x + w
            )
        )
    }

/** Layout-shaped placeholder for an album / playlist / artist page while it loads (no spinner, no blank screen). */
@Composable
fun DetailSkeleton(modifier: Modifier = Modifier) {
    val sweep = rememberSkeletonSweep()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))
        Box(Modifier.size(224.dp).bone(sweep, MxShape.coverLarge))
        Spacer(Modifier.height(22.dp))
        Box(Modifier.width(210.dp).height(24.dp).bone(sweep, RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.width(140.dp).height(14.dp).bone(sweep, RoundedCornerShape(6.dp)))
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(130.dp).height(46.dp).bone(sweep, RoundedCornerShape(23.dp)))
            Box(Modifier.width(130.dp).height(46.dp).bone(sweep, RoundedCornerShape(23.dp)))
        }
        Spacer(Modifier.height(26.dp))
        repeat(7) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.size(50.dp).bone(sweep, MxShape.cover))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(190.dp).height(14.dp).bone(sweep, RoundedCornerShape(6.dp)))
                    Box(Modifier.width(110.dp).height(12.dp).bone(sweep, RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}
