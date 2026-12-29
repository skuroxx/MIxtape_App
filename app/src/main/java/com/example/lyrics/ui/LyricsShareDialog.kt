package com.example.lyrics.ui

import androidx.compose.foundation.layout.aspectRatio
import kotlinx.coroutines.flow.first
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.lyrics.card.CardAlign
import com.example.lyrics.card.CardBgStyle
import com.example.lyrics.card.CardFont
import com.example.lyrics.card.CardFormat
import com.example.lyrics.card.CardMode
import com.example.lyrics.card.CardSticker
import com.example.lyrics.card.CardStyle
import com.example.lyrics.card.KaraokeFrame
import com.example.lyrics.card.KaraokeTimeline
import com.example.lyrics.card.KaraokeVideoExporter
import com.example.lyrics.card.LyricsClipAudio
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.card.LyricsCardRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What gets shared: the still card, a karaoke video of the selected lines, or the song clip for those lines. */
private enum class ShareOutput(val label: String) {
    CARD("Image"),
    VIDEO("Karaoke video"),
    AUDIO("Audio")
}

/** One background choice of the share card: null = built from the cover, non-null = tinted gradient. */
private data class CardSwatch(val name: String, val color: Int?)

private val CardSwatches = listOf(
    CardSwatch("Cover", null),
    CardSwatch("AMOLED", 0xFF000000.toInt()),
    CardSwatch("Cocoa", 0xFF3A2A2B.toInt()),
    CardSwatch("Obsidian", 0xFF141519.toInt()),
    CardSwatch("Charcoal", 0xFF202123.toInt()),
    CardSwatch("Forest", 0xFF2F5E4E.toInt()),
    CardSwatch("Wine", 0xFF7B3A3D.toInt()),
    CardSwatch("Cobalt", 0xFF2A3E7A.toInt()),
    CardSwatch("Rose", 0xFF8C2D4E.toInt()),
    CardSwatch("Amber", 0xFF6B441C.toInt()),
    CardSwatch("Sand", 0xFFE9E3D6.toInt())
)

/** Lyrics text colour presets: null = template default (white on dark, dark on Paper/Sand). */
private val TextColorPresets = listOf(
    CardSwatch("Auto", null),
    CardSwatch("White", 0xFFFFFFFF.toInt()),
    CardSwatch("Cream", 0xFFF7EEDB.toInt()),
    CardSwatch("Obsidian", 0xFF141519.toInt()),
    CardSwatch("Sky", 0xFF7DD3FC.toInt()),
    CardSwatch("Mint", 0xFF86EFAC.toInt()),
    CardSwatch("Gold", 0xFFFDE047.toInt()),
    CardSwatch("Coral", 0xFFFCA5A5.toInt()),
    CardSwatch("Lavender", 0xFFD8B4FE.toInt()),
    CardSwatch("Rose", 0xFFF9A8D4.toInt())
)

/**
 * Share Card studio supporting both **Song** (cover showcase) and **Lyrics** modes (no video card),
 * matching Spotify's Share Card editor with fonts (`Classic`, `Wide`, `Narrow`, `Slanted`, `Classy`, `Fun`, `Music`, `Retro`),
 * Left/Center/Right alignment, text case toggle, colour swatches, cover/photo image backgrounds, and stickers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsShareDialog(
    trackTitle: String,
    trackArtist: String,
    trackThumbnailUrl: String,
    videoId: String,
    lines: List<String>,
    initialLineIndex: Int = 0,
    /** Lines chosen in the Select lines panel (indices into [lines]). */
    preselected: List<Int>? = null,
    accentColor: Color = Color(0xFFFF0000),
    startInSongMode: Boolean = false,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    /** Timing for [lines] (same indices); needed for the karaoke video, the audio clip and the real timestamp. */
    synced: List<SyncedLine>? = null,
    /** The user's lyrics offset: a line is sung when `audioPosition + offset >= line.t`. */
    lyricsOffsetMs: Long = 0L,
    isLiked: Boolean = false,
    isExplicit: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val selectedIndices = remember {
        val picked = preselected?.filter { it in lines.indices && lines[it].isNotBlank() }?.take(MAX_SELECTED_LINES).orEmpty()
        if (picked.isNotEmpty()) picked
        else listOfNotNull(
            lines.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 }
        )
    }
    val selectedText = selectedIndices.sorted().mapNotNull { lines.getOrNull(it) }

    var cardMode by remember {
        mutableStateOf(if (startInSongMode || selectedText.isEmpty()) CardMode.SONG else CardMode.LYRICS)
    }
    var activeTool by remember { mutableIntStateOf(-1) } // -1 = overview/share, 0 = colour, 1 = images, 2 = text, 3 = stickers
    var swatchIndex by remember { mutableIntStateOf(0) }
    var lyricTextColor by remember { mutableStateOf<Int?>(null) }
    var bgStyle by remember { mutableStateOf(CardBgStyle.COVER_BLUR) }
    var cardFont by remember { mutableStateOf(CardFont.CLASSIC) }
    var cardAlign by remember { mutableStateOf(CardAlign.LEFT) }
    var uppercase by remember { mutableStateOf(false) }
    var sticker by remember { mutableStateOf(CardSticker.NONE) }
    var headerOnTop by remember { mutableStateOf(true) }
    var sizeIndex by remember { mutableIntStateOf(1) }
    var cardFormat by remember { mutableStateOf(CardFormat.POST) }
    var cardStyle by remember { mutableStateOf(CardStyle.GLASS) }

    // Timing of the selected lines. With it the card shows the real timestamp of the lyric (not "now"), and the karaoke
    // video / audio clip can be cut from the song for exactly that stretch.
    val clip = remember(synced, selectedIndices, lyricsOffsetMs, durationMs) {
        KaraokeTimeline.build(lines, synced, selectedIndices, lyricsOffsetMs, durationMs)
    }
    var output by remember { mutableStateOf(ShareOutput.CARD) }
    val effOutput = if (clip != null && cardMode == CardMode.LYRICS) output else ShareOutput.CARD
    // video and audio cards are always story shaped
    val previewFormat = if (effOutput == ShareOutput.CARD) cardFormat else CardFormat.STORY
    // frozen when the sheet opens: the start of the first selected line, else where playback was
    val sharedAtMs = remember(clip) { clip?.firstLineMs ?: positionMs }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var customBgUri by remember { mutableStateOf<Uri?>(null) }

    val customPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            customBgUri = uri
            bgStyle = CardBgStyle.CUSTOM_PHOTO
        }
    }

    val shareUrl = if (videoId.isNotBlank() && com.example.data.model.ArtworkRegistry.isVideoId(videoId)) {
        "https://music.youtube.com/watch?v=$videoId"
    } else ""
    var includeLink by remember { mutableStateOf(true) }
    val swatch = CardSwatches[swatchIndex]
    val textScale = floatArrayOf(0.78f, 1f, 1.15f)[sizeIndex]

    // Artwork & optional user photo are decoded off-main once.
    var artDone by remember(trackThumbnailUrl) { mutableStateOf(trackThumbnailUrl.isBlank()) }
    val artwork by produceState<Bitmap?>(null, trackThumbnailUrl) {
        value = runCatching { loadArtworkBitmap(context, trackThumbnailUrl) }.getOrNull()
        artDone = true
    }
    val customBgBitmap by produceState<Bitmap?>(null, customBgUri) {
        value = customBgUri?.let { runCatching { loadArtworkBitmap(context, it.toString()) }.getOrNull() }
    }

    val effectiveBgStyle = if (swatch.color != null) CardBgStyle.SOLID else bgStyle
    fun renderWith(format: CardFormat, karaoke: KaraokeFrame?, scale: Float = 1f, reuse: Bitmap? = null): Bitmap =
        LyricsCardRenderer.render(
            context = context,
            lyricLines = selectedText,
            title = trackTitle,
            artist = trackArtist,
            art = artwork,
            accentColor = accentColor.toArgb(),
            style = cardStyle,
            positionMs = sharedAtMs,
            durationMs = durationMs,
            format = format,
            bgColor = swatch.color,
            headerOnTop = headerOnTop,
            centered = cardAlign == CardAlign.CENTER,
            textScale = textScale,
            mode = cardMode,
            font = cardFont,
            align = cardAlign,
            bgStyle = effectiveBgStyle,
            customBgBitmap = customBgBitmap,
            uppercase = uppercase,
            sticker = sticker,
            karaoke = karaoke,
            outScale = scale,
            reuse = reuse,
            textColor = lyricTextColor,
            liked = isLiked,
            explicit = isExplicit
        )

    val card by produceState<Bitmap?>(
        null, artwork, artDone, customBgBitmap, cardMode, swatchIndex, effectiveBgStyle,
        cardFont, cardAlign, uppercase, sticker, headerOnTop, sizeIndex, previewFormat, cardStyle, sharedAtMs, lyricTextColor, isLiked
    ) {
        if (!artDone) return@produceState
        val text = selectedText
        value = withContext(Dispatchers.Default) {
            if (cardMode == CardMode.LYRICS && text.isEmpty()) null else renderWith(previewFormat, null)
        }
    }

    // Animated karaoke preview: loops the clip with the same fill the exported video will have (silent, small, ~15 fps).
    val livePreview by produceState<Bitmap?>(
        null, effOutput, clip, artwork, artDone, customBgBitmap, swatchIndex, effectiveBgStyle,
        cardFont, cardAlign, uppercase, sticker, headerOnTop, sizeIndex, cardStyle, lyricTextColor, isLiked
    ) {
        val k = clip
        if (effOutput != ShareOutput.VIDEO || k == null || !artDone) {
            value = null
            return@produceState
        }
        val buffers = arrayOfNulls<Bitmap>(2)
        var n = 0
        val t0 = System.nanoTime()
        while (isActive) {
            val loop = k.durationMs + 1_200L
            val t = k.startMs + ((System.nanoTime() - t0) / 1_000_000L % loop).coerceAtMost(k.durationMs)
            val bmp = withContext(Dispatchers.Default) {
                renderWith(CardFormat.STORY, KaraokeFrame(k, t), 0.42f, buffers[n % 2])
            }
            buffers[n % 2] = bmp
            n++
            value = bmp
            delay(66)
        }
    }

    val panel = lerp(Color(0xFF0B0B0D), accentColor, 0.16f)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Brush.verticalGradient(listOf(panel, Color(0xFF0A0A0A))))
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Close", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Text(
                    text = if (cardMode == CardMode.SONG) "Share song" else "Share lyrics",
                    fontFamily = com.example.ui.theme.MontserratFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            // Live preview of the share card. The frame has the card's own shape and nothing here animates, so changing a
            // colour or style swaps the picture in place without any resize.
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (previewFormat == CardFormat.STORY) 0.58f else 0.86f)
                    .aspectRatio(previewFormat.width.toFloat() / previewFormat.height)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                val preview = livePreview ?: card
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "Share card preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    com.example.ui.components.WavyLoadingIndicator(size = 28.dp, contained = false, color = Color.White)
                }
            }

            Spacer(Modifier.height(16.dp))

            // Mode Switcher: Song | Lyrics (Music video omitted as requested)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val modes = if (selectedText.isNotEmpty()) listOf(CardMode.SONG, CardMode.LYRICS) else listOf(CardMode.SONG)
                modes.forEach { m ->
                    val on = cardMode == m
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) Color.White else Color.Transparent)
                            .clickable { cardMode = m }
                            .padding(horizontal = 24.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = m.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (on) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            if (clip != null && cardMode == CardMode.LYRICS) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ShareOutput.values().forEach { o ->
                        val on = output == o
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) accentColor.copy(alpha = 0.95f) else Color.Transparent)
                                .clickable(enabled = busyLabel == null) { output = o }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = o.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (on) Color.White else Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
                val seconds = ((clip.durationMs + 500L) / 1000L).coerceAtLeast(1L)
                val hint = when (effOutput) {
                    ShareOutput.CARD -> "Shows the time of the lyric in the song, ${clock(clip.firstLineMs)}"
                    ShareOutput.VIDEO -> "Words light up as they are sung, with the song's own music · ${seconds}s"
                    ShareOutput.AUDIO -> "The card with the song's music for the same lyrics · ${seconds}s"
                }
                Spacer(Modifier.height(6.dp))
                Text(hint, fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
            }

            Spacer(Modifier.height(16.dp))

            // Customisation tools, three equal tiles: Colour | Images | Style
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ToolTile("Colour", Icons.Filled.ColorLens, activeTool == 0, Modifier.weight(1f)) {
                    activeTool = if (activeTool == 0) -1 else 0
                }
                ToolTile("Images", Icons.Filled.Image, activeTool == 1, Modifier.weight(1f)) {
                    activeTool = if (activeTool == 1) -1 else 1
                }
                ToolTile("Style", Icons.Filled.AutoAwesome, activeTool == 2, Modifier.weight(1f)) {
                    activeTool = if (activeTool == 2) -1 else 2
                }
            }

            // Expandable tool drawer
            AnimatedVisibility(visible = activeTool != -1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (activeTool) {
                        0 -> {
                            val content: @Composable () -> Unit = {
                                CardSwatches.forEachIndexed { i, sw ->
                                    val on = i == swatchIndex && effectiveBgStyle == (if (sw.color == null) bgStyle else CardBgStyle.SOLID)
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(sw.color?.let { Color(it) } ?: lerp(accentColor, Color.Black, 0.35f))
                                            .border(if (on) 3.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.22f), CircleShape)
                                            .clickable {
                                                swatchIndex = i
                                                if (sw.color == null && bgStyle == CardBgStyle.SOLID) bgStyle = CardBgStyle.COVER_BLUR
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (sw.color == null) {
                                            Text("Art", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        } else if (on) {
                                            Icon(Icons.Filled.Check, null, tint = if (isLightColor(sw.color)) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            if (cardMode == CardMode.LYRICS) {
                                LabelledRow("Back", content)
                                val songAccentArgb = accentColor.toArgb()
                                val textChoices = remember(songAccentArgb) {
                                    listOf(TextColorPresets.first(), CardSwatch("Accent", songAccentArgb)) + TextColorPresets.drop(1)
                                }
                                LabelledRow("Text") {
                                    textChoices.forEach { sw ->
                                        val on = lyricTextColor == sw.color
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    sw.color?.let { Color(it) } ?: Color.White.copy(alpha = 0.14f)
                                                )
                                                .border(
                                                    if (on) 3.dp else 1.dp,
                                                    if (on) Color.White else Color.White.copy(alpha = 0.24f),
                                                    CircleShape
                                                )
                                                .clickable { lyricTextColor = sw.color },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (sw.color == null) {
                                                Text("Auto", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                            } else if (on) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    sw.name,
                                                    tint = if (isLightColor(sw.color)) Color(0xFF0B0B0D) else Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                ScrollHintRow(spacing = 12.dp) { content() }
                            }
                        }
                        1 -> {
                            val imageStyles = listOf(CardBgStyle.COVER_BLUR, CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.WARM)
                            ScrollHintRow(spacing = 10.dp) {
                                imageStyles.forEach { st ->
                                    val on = swatchIndex == 0 && bgStyle == st
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (on) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                                            .border(if (on) 2.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                            .clickable {
                                                swatchIndex = 0
                                                bgStyle = st
                                            }
                                            .padding(8.dp)
                                    ) {
                                        if (artwork != null) {
                                            Image(
                                                bitmap = artwork!!.asImageBitmap(),
                                                contentDescription = st.label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(3.dp))
                                            )
                                        } else {
                                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(3.dp)).background(Color.DarkGray))
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(st.label, fontSize = 11.sp, color = Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (bgStyle == CardBgStyle.CUSTOM_PHOTO && swatchIndex == 0) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            swatchIndex = 0
                                            customPhotoPicker.launch("image/*")
                                        }
                                        .padding(8.dp)
                                ) {
                                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.AddPhotoAlternate, "Gallery", tint = Color.White, modifier = Modifier.size(22.dp))
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("Gallery", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        2 -> {
                            // Multiple font styles: Classic, Wide, Narrow, Slanted, Classy, Fun, Music, Retro
                            LabelledRow("Font") {
                                CardFont.values().forEach { fontOpt ->
                                    val on = cardFont == fontOpt
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                                            .clickable { cardFont = fontOpt }
                                            .heightIn(min = 36.dp)
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = fontOpt.label,
                                            fontSize = 13.sp,
                                            fontFamily = when (fontOpt) {
                                                CardFont.CLASSY -> FontFamily.Serif
                                                CardFont.RETRO -> FontFamily.Monospace
                                                CardFont.WIDE, CardFont.MUSIC -> com.example.ui.theme.MontserratFamily
                                                CardFont.FUN -> com.example.ui.theme.PlusJakartaSansFamily
                                                else -> com.example.ui.theme.OutfitFamily
                                            },
                                            fontStyle = if (fontOpt == CardFont.SLANTED) FontStyle.Italic else FontStyle.Normal,
                                            fontWeight = FontWeight.Bold,
                                            color = if (on) Color(0xFF0B0B0D) else Color.White
                                        )
                                    }
                                }
                            }
                            LabelledRow("Align") {
                                AlignIconButton(Icons.AutoMirrored.Filled.FormatAlignLeft, cardAlign == CardAlign.LEFT) { cardAlign = CardAlign.LEFT }
                                AlignIconButton(Icons.Filled.FormatAlignCenter, cardAlign == CardAlign.CENTER) { cardAlign = CardAlign.CENTER }
                                AlignIconButton(Icons.AutoMirrored.Filled.FormatAlignRight, cardAlign == CardAlign.RIGHT) { cardAlign = CardAlign.RIGHT }
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (uppercase) Color.White else Color.White.copy(alpha = 0.10f))
                                        .clickable { uppercase = !uppercase },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (uppercase) "AA" else "Aa",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = if (uppercase) Color(0xFF0B0B0D) else Color.White
                                    )
                                }
                            }
                            if (cardMode == CardMode.LYRICS) {
                                OptionRow("Size", listOf("S", "M", "L"), sizeIndex) { sizeIndex = it }
                                OptionRow("Layout", listOf("Top", "Bar"), if (headerOnTop) 0 else 1) { headerOnTop = it == 0 }
                            }
                            if (cardMode == CardMode.LYRICS) {
                                // every card design, including the original Classic / Midnight / Paper cards
                                val styles = listOf(CardStyle.GLASS, CardStyle.FLUID, CardStyle.STORY_CARD, CardStyle.QUOTE, CardStyle.CLASSIC, CardStyle.MIDNIGHT, CardStyle.PAPER)
                                OptionRow("Card", styles.map { it.label }, styles.indexOf(cardStyle)) { cardStyle = styles[it] }
                            }
                            if (effOutput == ShareOutput.CARD) {
                                OptionRow("Format", CardFormat.values().map { it.label }, cardFormat.ordinal) { cardFormat = CardFormat.values()[it] }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White)
                            .clickable { activeTool = -1 }
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                    ) {
                        Text("Done", color = Color(0xFF0B0B0D), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (shareUrl.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { includeLink = !includeLink }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Include song link", fontSize = 14.sp, color = Color.White, modifier = Modifier.weight(1f))
                    Switch(
                        checked = includeLink,
                        onCheckedChange = { includeLink = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Color.White, checkedThumbColor = Color(0xFF0B0B0D))
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            val canExport = card != null && busyLabel == null

            // Builds the karaoke video / audio card / audio clip file for the selection. Null on failure (already toasted).
            suspend fun makeClipFile(kind: ShareOutput, forStory: Boolean): Pair<File, String>? {
                val k = clip ?: return null
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                busyLabel = "Cutting the song…"
                progress = 0f
                val audio = withContext(Dispatchers.IO) { LyricsClipAudio.cut(context, videoId, k.startMs, k.endMs) }
                if (kind == ShareOutput.AUDIO && !forStory) {
                    if (audio == null) {
                        Toast.makeText(context, "Couldn't read this song's audio. Play or download it first.", Toast.LENGTH_LONG).show()
                        return null
                    }
                    val file = File(dir, "mixtape-clip.m4a")
                    val ok = withContext(Dispatchers.IO) { LyricsClipAudio.writeM4a(audio, file) }
                    return if (ok) file to "audio/mp4" else null
                }
                if (audio == null) {
                    if (kind == ShareOutput.AUDIO) {
                        Toast.makeText(context, "Couldn't read this song's audio. Play or download it first.", Toast.LENGTH_LONG).show()
                        return null
                    }
                    Toast.makeText(context, "Couldn't read the song's audio, so the video has no music", Toast.LENGTH_LONG).show()
                }
                busyLabel = "Rendering video…"
                val file = File(dir, if (kind == ShareOutput.VIDEO) "mixtape-karaoke.mp4" else "mixtape-audio-card.mp4")
                val still = kind == ShareOutput.AUDIO
                val ok = withContext(Dispatchers.Default) {
                    KaraokeVideoExporter.export(
                        k, audio, file, still,
                        KaraokeVideoExporter.FrameSource { t, sc, reuse ->
                            renderWith(CardFormat.STORY, if (still) null else KaraokeFrame(k, t), sc, reuse)
                        }
                    ) { progress = it }
                }
                return if (ok) file to "video/mp4" else null
            }

            fun launchExport(block: suspend () -> Unit) {
                if (busyLabel != null) return
                exportJob = scope.launch {
                    busyLabel = "Preparing…"
                    progress = 0f
                    try {
                        block()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Toast.makeText(context, "Couldn't create the file", Toast.LENGTH_SHORT).show()
                    } finally {
                        busyLabel = null
                        exportJob = null
                    }
                }
            }

            val busy = busyLabel
            if (busy != null) {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (busy.startsWith("Rendering")) "$busy ${(progress * 100).toInt()}%" else busy,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(10.dp))
                    if (busy.startsWith("Rendering")) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Cancel",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { exportJob?.cancel() }.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            } else Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShareActionCircle(
                    icon = Icons.Filled.ContentCopy,
                    label = "Copy link",
                    enabled = shareUrl.isNotBlank(),
                    containerColor = Color.White.copy(alpha = 0.14f),
                    iconColor = Color.White
                ) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText(trackTitle, shareUrl))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }
                ShareActionCircle(
                    icon = Icons.Filled.Download,
                    label = "Save",
                    enabled = canExport,
                    containerColor = Color.White.copy(alpha = 0.14f),
                    iconColor = Color.White
                ) {
                    if (effOutput == ShareOutput.CARD) {
                        val bitmap = card ?: return@ShareActionCircle
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { saveToGallery(context, bitmap) }
                            Toast.makeText(
                                context,
                                if (saved) "Saved to Pictures/Mixtape"
                                else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) "Saving needs Android 10 or newer. Use Share instead."
                                else "Couldn't save the image",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        val kind = effOutput
                        launchExport {
                            val made = makeClipFile(kind, forStory = false)
                            val saved = made != null && withContext(Dispatchers.IO) { saveFileToMedia(context, made.first, made.second) }
                            if (made != null) {
                                Toast.makeText(
                                    context,
                                    when {
                                        !saved && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> "Saving needs Android 10 or newer. Use Share instead."
                                        !saved -> "Couldn't save the file"
                                        kind == ShareOutput.AUDIO -> "Saved to Music/Mixtape"
                                        else -> "Saved to Movies/Mixtape"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                Toast.makeText(context, "Couldn't create the file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                ShareStoriesExpressiveButton(
                    enabled = canExport
                ) {
                    if (effOutput == ShareOutput.CARD) {
                        scope.launch {
                            val storyBitmap = withContext(Dispatchers.Default) { renderWith(CardFormat.STORY, null) }
                            val ok = withContext(Dispatchers.IO) { shareToInstagramStory(context, storyBitmap) }
                            if (ok) onDismiss() else Toast.makeText(context, "Couldn't share the story", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val kind = effOutput
                        launchExport {
                            // Instagram takes a video as the story background; for "Audio" that is the card with the music
                            val made = makeClipFile(kind, forStory = true)
                            if (made == null) {
                                Toast.makeText(context, "Couldn't create the story", Toast.LENGTH_SHORT).show()
                            } else {
                                val ok = withContext(Dispatchers.IO) { shareFileToInstagramStory(context, made.first, made.second) }
                                if (ok) onDismiss()
                            }
                        }
                    }
                }
                ShareActionCircle(
                    icon = Icons.Filled.Share,
                    label = "Share",
                    enabled = canExport,
                    containerColor = Color.White,
                    iconColor = Color(0xFF0B0B0D)
                ) {
                    if (effOutput == ShareOutput.CARD) {
                        val bitmap = card ?: return@ShareActionCircle
                        scope.launch {
                            val intent = withContext(Dispatchers.IO) {
                                buildShareIntent(context, bitmap, trackTitle, trackArtist, if (includeLink) shareUrl else "")
                            }
                            if (intent != null) {
                                val chooser = Intent.createChooser(intent, "Share music").apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                val started = runCatching { context.startActivity(chooser) }.isSuccess
                                if (started) onDismiss() else Toast.makeText(context, "No app can share this", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Couldn't create the image", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        val kind = effOutput
                        launchExport {
                            val made = makeClipFile(kind, forStory = false)
                            val intent = made?.let {
                                withContext(Dispatchers.IO) {
                                    buildFileShareIntent(context, it.first, it.second, trackTitle, trackArtist, if (includeLink) shareUrl else "")
                                }
                            }
                            if (intent != null) {
                                val chooser = Intent.createChooser(intent, "Share music").apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                val started = runCatching { context.startActivity(chooser) }.isSuccess
                                if (started) onDismiss() else Toast.makeText(context, "No app can share this", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Couldn't create the file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun clock(ms: Long): String = String.format(java.util.Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

@Composable
private fun ToolTile(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val container = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
    else androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(container)
            .border(
                width = 1.dp,
                color = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, label, tint = content, modifier = Modifier.size(22.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content
        )
    }
}

@Composable
private fun AlignIconButton(icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val container = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
    else androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ShareStoriesExpressiveButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val scallopPath = remember { androidx.compose.ui.graphics.Path() }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val minDim = size.minDimension
                val meanR = minDim * 0.45f
                val amp = 0.085f
                val lobes = 10f
                val steps = 120
                scallopPath.reset()
                for (i in 0 until steps) {
                    val theta = (i.toFloat() / steps) * (2.0 * Math.PI).toFloat()
                    val r = meanR * (1f + amp * kotlin.math.cos(lobes * theta))
                    val x = center.x + r * kotlin.math.cos(theta)
                    val y = center.y + r * kotlin.math.sin(theta)
                    if (i == 0) scallopPath.moveTo(x, y) else scallopPath.lineTo(x, y)
                }
                scallopPath.close()
                drawPath(
                    path = scallopPath,
                    brush = Brush.linearGradient(
                        listOf(
                            Color(0xFF833AB4),
                            Color(0xFFFD1D1D),
                            Color(0xFFFCB045)
                        )
                    ),
                    alpha = if (enabled) 1f else 0.32f
                )

                // Crisp Instagram rounded-camera icon inside M3 Expressive scalloped container
                val boxSize = minDim * 0.44f
                val strokeW = 2.dp.toPx()
                val topLeft = androidx.compose.ui.geometry.Offset(center.x - boxSize / 2f, center.y - boxSize / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = if (enabled) 1f else 0.45f),
                    topLeft = topLeft,
                    size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(boxSize * 0.28f, boxSize * 0.28f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW)
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (enabled) 1f else 0.45f),
                    radius = boxSize * 0.24f,
                    center = center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW)
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (enabled) 1f else 0.45f),
                    radius = boxSize * 0.065f,
                    center = androidx.compose.ui.geometry.Offset(center.x + boxSize * 0.27f, center.y - boxSize * 0.27f)
                )
            }
        }
        Text("Stories", fontSize = 12.sp, color = Color.White.copy(alpha = if (enabled) 0.85f else 0.4f))
    }
}

@Composable
private fun ShareActionCircle(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    containerColor: Color,
    iconColor: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (enabled) containerColor else containerColor.copy(alpha = 0.3f))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = iconColor, modifier = Modifier.size(22.dp))
        }
        Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = if (enabled) 0.85f else 0.4f))
    }
}

private const val MAX_SELECTED_LINES = 6

private fun isLightColor(color: Int): Boolean = LyricsCardRenderer.isLight(color)

/**
 * A sideways-scrolling row that says so: it peeks to the side once when it appears, fades the cut-off edge and keeps a
 * nudging arrow there while more choices are hidden. Tapping the arrow scrolls on.
 */
@Composable
private fun ScrollHintRow(modifier: Modifier = Modifier, spacing: Dp, content: @Composable () -> Unit) {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    val peekPx = with(LocalDensity.current) { 72.dp.toPx() }.toInt()
    LaunchedEffect(Unit) {
        // maxValue is Int.MAX_VALUE until measured; a row that fits stays at 0 and never peeks
        val max = snapshotFlow { state.maxValue }.first { it in 1 until Int.MAX_VALUE }
        delay(350)
        state.animateScrollTo(minOf(max, peekPx), tween(450))
        delay(200)
        state.animateScrollTo(0, tween(450))
    }
    Box(modifier) {
        Row(
            modifier = Modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val fade = 48.dp.toPx().coerceAtMost(size.width / 3f)
                    if (state.canScrollForward) drawRect(
                        Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - fade, size.width - fade / 4f),
                        topLeft = Offset(size.width - fade, 0f),
                        blendMode = BlendMode.DstIn
                    )
                    if (state.canScrollBackward) drawRect(
                        Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, fade / 2f),
                        size = Size(fade / 2f, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
                .horizontalScroll(state),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically
        ) { content() }
        if (state.canScrollForward) {
            val nudge by rememberInfiniteTransition(label = "more_hint").animateFloat(
                initialValue = -3f,
                targetValue = 2f,
                animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
                label = "more_hint_x"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer { translationX = nudge.dp.toPx() }
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable { scope.launch { state.animateScrollTo(state.value + state.viewportSize * 2 / 3) } },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "More options", tint = Color(0xFF0B0B0D), modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** One setting per line: the label on the left and its choices beside it, scrolling sideways when they do not fit. */
@Composable
private fun LabelledRow(label: String, content: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, maxLines = 1, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(60.dp), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        ScrollHintRow(modifier = Modifier.weight(1f), spacing = 8.dp) { content() }
    }
}

/** A labelled row of pills where exactly one is selected (white pill = selected, like the reference). */
@Composable
private fun OptionRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    LabelledRow(label) {
        options.forEachIndexed { i, text ->
            val on = i == selected
            Box(
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                    .clickable { onSelect(i) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    maxLines = 1,
                    softWrap = false,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * Opens Instagram's story editor with [bitmap] as the background. Falls back to the normal share sheet when
 * Instagram isn't installed or refuses the intent. Returns true when something was launched.
 */
private fun shareToInstagramStory(context: Context, bitmap: Bitmap): Boolean {
    val file = runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        File(dir, "mixtape-lyrics-story.png").also { f ->
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }.getOrNull() ?: return false
    return shareFileToInstagramStory(context, file, "image/png")
}

/** Same as above for a ready file: a PNG card or an MP4 (karaoke video / audio card) as the story background. */
private fun shareFileToInstagramStory(context: Context, file: File, mime: String): Boolean {
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return false

    val instagram = "com.instagram.android"
    val story = Intent("com.instagram.share.ADD_TO_STORY").apply {
        setDataAndType(uri, mime)
        setPackage(instagram)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.grantUriPermission(instagram, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    if (runCatching { context.startActivity(story) }.isSuccess) return true

    val fallback = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = android.content.ClipData.newRawUri("Lyrics card", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        context.startActivity(Intent.createChooser(fallback, "Share story").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** Downloads the cover as a software bitmap (the card renderer needs to read its pixels). */
private suspend fun loadArtworkBitmap(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
    if (url.isBlank()) return@withContext null
    runCatching {
        val request = ImageRequest.Builder(context)
            .data(url)
            .allowHardware(false)
            .size(600, 600)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
        val drawable = result.drawable
        val source = (drawable as? BitmapDrawable)?.bitmap
            ?: drawable.toBitmap(
                width = drawable.intrinsicWidth.coerceAtLeast(1),
                height = drawable.intrinsicHeight.coerceAtLeast(1),
                config = Bitmap.Config.ARGB_8888
            )
        source.copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull()
}

/** Writes the card to the cache dir and returns an ACTION_SEND intent for it (via FileProvider). */
private fun buildShareIntent(
    context: Context,
    bitmap: Bitmap,
    title: String,
    artist: String,
    shareUrl: String
): Intent? = runCatching {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, "mixtape-lyrics.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(
            Intent.EXTRA_TEXT,
            buildString {
                append("$title • $artist")
                if (shareUrl.isNotBlank()) append("\n$shareUrl")
            }
        )
        clipData = android.content.ClipData.newRawUri("Lyrics card", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}.getOrNull()

/** Saves the card into Pictures/Mixtape (Android 10+; older versions would need a storage permission). */
private fun saveToGallery(context: Context, bitmap: Bitmap): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "mixtape-lyrics-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Mixtape")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        }.getOrDefault(false)
        if (!written) {
            resolver.delete(uri, null, null)
            return@runCatching false
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)
}

/** ACTION_SEND for a video / audio file in the cache dir (via FileProvider). */
private fun buildFileShareIntent(
    context: Context,
    file: File,
    mime: String,
    title: String,
    artist: String,
    shareUrl: String
): Intent? = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(
            Intent.EXTRA_TEXT,
            buildString {
                append("$title • $artist")
                if (shareUrl.isNotBlank()) append("\n$shareUrl")
            }
        )
        clipData = android.content.ClipData.newRawUri("Lyrics clip", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}.getOrNull()

/** Copies an exported video to Movies/Mixtape or audio clip to Music/Mixtape (Android 10+). */
private fun saveFileToMedia(context: Context, file: File, mime: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    return runCatching {
        val video = mime.startsWith("video/")
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val stamp = System.currentTimeMillis()
        val values = ContentValues().apply {
            if (video) {
                put(MediaStore.Video.Media.DISPLAY_NAME, "mixtape-lyrics-$stamp.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Mixtape")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "mixtape-lyrics-$stamp.m4a")
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Mixtape")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return@runCatching false
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        }.getOrDefault(false)
        if (!written) {
            resolver.delete(uri, null, null)
            return@runCatching false
        }
        values.clear()
        values.put(if (video) MediaStore.Video.Media.IS_PENDING else MediaStore.Audio.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)
}
