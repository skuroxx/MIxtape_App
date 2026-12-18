package com.example.lyrics.ui

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Select lines" panel: a tall dark sheet with every lyric line. Unpicked lines are grey, picked lines turn into a
 * white pill with dark text. "Continue" hands the picked line indices (in song order) to the share sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsLineSelectSheet(
    lines: List<String>,
    /** The line being sung; it and the one after it start out selected, and the list opens scrolled to it. */
    initialLineIndex: Int,
    accentColor: Color,
    onDismiss: () -> Unit,
    onContinue: (List<Int>) -> Unit,
    maxLines: Int = 6
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val selected = remember {
        mutableStateListOf<Int>().apply {
            if (lines.isNotEmpty()) {
                var start = initialLineIndex.coerceIn(0, lines.lastIndex)
                while (start < lines.lastIndex && lines[start].isBlank()) start++
                if (lines[start].isNotBlank()) add(start)
                var next = start + 1
                while (next <= lines.lastIndex && lines[next].isBlank()) next++
                if (next <= lines.lastIndex && lines[next].isNotBlank()) add(next)
            }
        }
    }
    LaunchedEffect(Unit) {
        val first = selected.minOrNull() ?: 0
        listState.scrollToItem((first - 2).coerceAtLeast(0))
    }

    // dark panel with a hint of the song colour, like the reference
    val panel = lerp(Color(0xFF0B0B0D), accentColor, 0.16f)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = null
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Brush.verticalGradient(listOf(panel, Color(0xFF080808))))
        ) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight().navigationBarsPadding()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Close", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Select lines", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            text = if (selected.size == 1) "1 line selected" else "${selected.size} lines selected",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 12.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(lines, contentType = { _, _ -> "LyricsLineSelectSheet_125" }) { index, line ->
                        if (line.isBlank()) {
                            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                        } else {
                            val isSelected = index in selected
                            val pill by animateColorAsState(
                                targetValue = if (isSelected) Color.White else Color.Transparent,
                                animationSpec = tween(180),
                                label = "line_pill"
                            )
                            val ink by animateColorAsState(
                                targetValue = if (isSelected) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.58f),
                                animationSpec = tween(180),
                                label = "line_ink"
                            )
                            Text(
                                text = line,
                                color = ink,
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Start,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(pill)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        when {
                                            isSelected -> selected.remove(index)
                                            selected.size >= maxLines ->
                                                Toast.makeText(context, "Up to $maxLines lines", Toast.LENGTH_SHORT).show()
                                            else -> selected.add(index)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }

            // Continue pill, floating over a soft fade
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2080808))))
                    .navigationBarsPadding()
                    .padding(top = 28.dp, bottom = 22.dp),
                contentAlignment = Alignment.Center
            ) {
                val enabled = selected.isNotEmpty()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (enabled) Color.White else Color.White.copy(alpha = 0.28f))
                        .clickable(enabled = enabled) { onContinue(selected.sorted()) }
                        .padding(horizontal = 56.dp, vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Continue", color = Color(0xFF0B0B0D), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
