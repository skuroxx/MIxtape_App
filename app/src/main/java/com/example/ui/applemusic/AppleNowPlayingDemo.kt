package com.example.ui.applemusic

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay

/** A colourful stand-in cover (no network, no resources) so the screens can be previewed and demoed. */
@Composable
fun rememberDemoArtwork(): ImageBitmap = remember {
    val side = 512
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(
        0f, 0f, side.toFloat(), side.toFloat(),
        intArrayOf(0xFF1B4965.toInt(), 0xFF5FA8D3.toInt(), 0xFFF4A261.toInt()), null, Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), paint)
    fun blob(cx: Float, cy: Float, r: Float, color: Int) {
        paint.shader = RadialGradient(cx, cy, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)
    }
    blob(120f, 140f, 190f, 0xFFE63946.toInt())
    blob(400f, 380f, 210f, 0xFF2A9D8F.toInt())
    blob(380f, 90f, 150f, 0xFFFFD166.toInt())
    blob(110f, 430f, 170f, 0xFF7B2CBF.toInt())
    bitmap.asImageBitmap()
}

/**
 * Drop-in demo: a fake player that ticks, seeks, pauses and changes volume, with a switch between the two layouts.
 * Replace the state and actions with your real player to use the screens for real.
 */
@Composable
fun AppleNowPlayingDemo(modifier: Modifier = Modifier, startEdgeToEdge: Boolean = true) {
    val artwork = rememberDemoArtwork()
    var edgeToEdge by remember { mutableStateOf(startEdgeToEdge) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableStateOf(46_000L) }
    var volume by remember { mutableStateOf(0.5f) }
    var favorite by remember { mutableStateOf(false) }
    val duration = 232_000L

    LaunchedEffect(playing) {
        while (playing) {
            delay(250)
            position = (position + 250).coerceAtMost(duration)
        }
    }

    val state = AppleNowPlayingState(
        title = "Deeper Well",
        artist = "Kacey Musgraves",
        album = "Deeper Well",
        artwork = artwork,
        isPlaying = playing,
        positionMs = position,
        durationMs = duration,
        volume = volume,
        isFavorite = favorite
    )
    val actions = AppleNowPlayingActions(
        onTogglePlay = { playing = !playing },
        onPrevious = { position = 0L },
        onNext = { position = 0L },
        onSeek = { position = it },
        onVolumeChange = { volume = it },
        onToggleFavorite = { favorite = !favorite }
    )

    Box(modifier.fillMaxSize()) {
        if (edgeToEdge) AppleNowPlayingEdgeToEdge(state, actions) else AppleNowPlayingClassic(state, actions)
        TextButton(
            onClick = { edgeToEdge = !edgeToEdge },
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 8.dp)
        ) {
            Text(if (edgeToEdge) "Classic card" else "Edge to edge", color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/** The mini player floating over a fluid mesh, with a few cards behind it for the glass to blur. */
@Composable
fun AppleGlassMiniPlayerDemo(modifier: Modifier = Modifier) {
    val artwork = rememberDemoArtwork()
    val hazeState = remember { HazeState() }
    var playing by remember { mutableStateOf(true) }
    val state = AppleNowPlayingState(
        title = "Cruel World",
        artist = "Holly Humberstone",
        artwork = artwork,
        isPlaying = playing,
        positionMs = 81_000L,
        durationMs = 207_000L
    )
    Box(modifier.fillMaxSize()) {
        // Everything the glass should blur is marked as a Haze source.
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            FluidMeshBackground(artwork, Modifier.fillMaxSize())
            Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(6) { i ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .background(Color.White.copy(alpha = 0.10f + 0.03f * i), RoundedCornerShape(20.dp))
                    )
                }
            }
        }
        AppleGlassMiniPlayer(
            state = state,
            hazeState = hazeState,
            onClick = {},
            onTogglePlay = { playing = !playing },
            onNext = {},
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        )
    }
}

/* ------------------------------------------------------------------------------------------------------ previews */

@Preview(name = "Classic album card", showSystemUi = true, device = "spec:width=411dp,height=891dp")
@Composable
private fun ClassicPreview() = AppleNowPlayingDemo(startEdgeToEdge = false)

@Preview(name = "Edge to edge", showSystemUi = true, device = "spec:width=411dp,height=891dp")
@Composable
private fun EdgeToEdgePreview() = AppleNowPlayingDemo(startEdgeToEdge = true)

@Preview(name = "Glass mini player", showSystemUi = true, device = "spec:width=411dp,height=891dp")
@Composable
private fun MiniPlayerPreview() = AppleGlassMiniPlayerDemo()
