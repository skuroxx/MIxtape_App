package com.example.lyrics.ui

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
import com.example.lyrics.card.LyricsCardRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    var bgStyle by remember { mutableStateOf(CardBgStyle.COVER_BLUR) }
    var cardFont by remember { mutableStateOf(CardFont.CLASSIC) }
    var cardAlign by remember { mutableStateOf(CardAlign.LEFT) }
    var uppercase by remember { mutableStateOf(false) }
    var sticker by remember { mutableStateOf(CardSticker.NONE) }
    var headerOnTop by remember { mutableStateOf(true) }
    var sizeIndex by remember { mutableIntStateOf(1) }
    var cardFormat by remember { mutableStateOf(CardFormat.POST) }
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
    val card by produceState<Bitmap?>(
        null, artwork, artDone, customBgBitmap, cardMode, swatchIndex, effectiveBgStyle,
        cardFont, cardAlign, uppercase, sticker, headerOnTop, sizeIndex, cardFormat
    ) {
        if (!artDone) return@produceState
        val text = selectedText
        value = withContext(Dispatchers.Default) {
            if (cardMode == CardMode.LYRICS && text.isEmpty()) null
            else LyricsCardRenderer.render(
                context = context,
                lyricLines = text,
                title = trackTitle,
                artist = trackArtist,
                art = artwork,
                accentColor = accentColor.toArgb(),
                style = CardStyle.CLASSIC,
                format = cardFormat,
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
                sticker = sticker
            )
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

            // Live preview of the share card
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (cardFormat == CardFormat.STORY) 0.58f else 0.86f)
                    .animateContentSize(tween(240))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Crossfade(targetState = card, animationSpec = tween(180), label = "card_preview") { preview ->
                    if (preview != null) {
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = "Share card preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                        }
                    }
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

            Spacer(Modifier.height(16.dp))

            // 4 Spotify-style Customization Tools: Colour | Images | Text | Stickers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                ToolTile("Colour", Icons.Filled.ColorLens, activeTool == 0) {
                    activeTool = if (activeTool == 0) -1 else 0
                }
                ToolTile("Images", Icons.Filled.Image, activeTool == 1) {
                    activeTool = if (activeTool == 1) -1 else 1
                }
                ToolTile("Text", Icons.Filled.TextFields, activeTool == 2) {
                    activeTool = if (activeTool == 2) -1 else 2
                }
                ToolTile("Stickers", Icons.Filled.AutoAwesome, activeTool == 3) {
                    activeTool = if (activeTool == 3) -1 else 3
                }
            }

            // Expandable tool drawer
            AnimatedVisibility(visible = activeTool != -1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTool) {
                        0 -> {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CardSwatches.forEachIndexed { i, sw ->
                                    val on = i == swatchIndex && effectiveBgStyle == (if (sw.color == null) bgStyle else CardBgStyle.SOLID)
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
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
                        }
                        1 -> {
                            val imageStyles = listOf(CardBgStyle.COVER_BLUR, CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.WARM)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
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
                                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                                            )
                                        } else {
                                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.DarkGray))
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
                                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.AddPhotoAlternate, "Gallery", tint = Color.White, modifier = Modifier.size(22.dp))
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("Gallery", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        2 -> {
                            // Multiple font styles: Classic, Wide, Narrow, Slanted, Classy, Fun, Music, Retro
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CardFont.values().forEach { fontOpt ->
                                    val on = cardFont == fontOpt
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (on) Color.White else Color.White.copy(alpha = 0.12f))
                                            .clickable { cardFont = fontOpt }
                                            .padding(horizontal = 16.dp, vertical = 9.dp),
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
                                                else -> FontFamily.SansSerif
                                            },
                                            fontStyle = if (fontOpt == CardFont.SLANTED) FontStyle.Italic else FontStyle.Normal,
                                            fontWeight = FontWeight.Bold,
                                            color = if (on) Color(0xFF0B0B0D) else Color.White
                                        )
                                    }
                                }
                            }
                            // Alignment + Case ("Aa"/"AA") + Card Format
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AlignIconButton(Icons.AutoMirrored.Filled.FormatAlignLeft, cardAlign == CardAlign.LEFT) { cardAlign = CardAlign.LEFT }
                                AlignIconButton(Icons.Filled.FormatAlignCenter, cardAlign == CardAlign.CENTER) { cardAlign = CardAlign.CENTER }
                                AlignIconButton(Icons.AutoMirrored.Filled.FormatAlignRight, cardAlign == CardAlign.RIGHT) { cardAlign = CardAlign.RIGHT }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (uppercase) Color.White else Color.White.copy(alpha = 0.12f))
                                        .clickable { uppercase = !uppercase }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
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
                                OptionRow("Text", listOf("S", "M", "L"), sizeIndex) { sizeIndex = it }
                                OptionRow("Layout", listOf("Top", "Bar"), if (headerOnTop) 0 else 1) { headerOnTop = it == 0 }
                            }
                            OptionRow("Size", CardFormat.values().map { it.label }, cardFormat.ordinal) { cardFormat = CardFormat.values()[it] }
                        }
                        3 -> {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CardSticker.values().forEach { st ->
                                    val on = sticker == st
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (on) Color.White else Color.White.copy(alpha = 0.12f))
                                            .clickable { sticker = st }
                                            .padding(horizontal = 16.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = if (st == CardSticker.NONE) st.label else "${st.badgeText} ${st.label}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (on) Color(0xFF0B0B0D) else Color.White
                                        )
                                    }
                                }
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
            val canExport = card != null
            Row(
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
                    val bitmap = card ?: return@ShareActionCircle
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { saveToGallery(context, bitmap) }
                        Toast.makeText(
                            context,
                            if (saved) "Saved to Pictures/Mixtape" else "Couldn't save the image",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                ShareStoriesExpressiveButton(
                    enabled = canExport
                ) {
                    scope.launch {
                        val storyBitmap = withContext(Dispatchers.Default) {
                            LyricsCardRenderer.render(
                                context = context,
                                lyricLines = selectedText,
                                title = trackTitle,
                                artist = trackArtist,
                                art = artwork,
                                accentColor = accentColor.toArgb(),
                                style = CardStyle.CLASSIC,
                                format = CardFormat.STORY,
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
                                sticker = sticker
                            )
                        }
                        val ok = withContext(Dispatchers.IO) { shareToInstagramStory(context, storyBitmap) }
                        if (ok) onDismiss()
                    }
                }
                ShareActionCircle(
                    icon = Icons.Filled.Share,
                    label = "Share",
                    enabled = canExport,
                    containerColor = Color.White,
                    iconColor = Color(0xFF0B0B0D)
                ) {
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
                }
            }
        }
    }
}

@Composable
private fun ToolTile(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, label, tint = if (selected) Color(0xFF0B0B0D) else Color.White, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (selected) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.85f))
    }
}

@Composable
private fun AlignIconButton(icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = if (selected) Color(0xFF0B0B0D) else Color.White, modifier = Modifier.size(20.dp))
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

/** A labelled row of pills where exactly one is selected (white pill = selected, like the reference). */
@Composable
private fun OptionRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.width(72.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { i, text ->
                val on = i == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                        .clickable { onSelect(i) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = text,
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) Color(0xFF0B0B0D) else Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

/**
 * Opens Instagram's story editor with [bitmap] as the background. Falls back to the normal share sheet when
 * Instagram isn't installed or refuses the intent. Returns true when something was launched.
 */
private fun shareToInstagramStory(context: Context, bitmap: Bitmap): Boolean {
    val uri = runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "mixtape-lyrics-story.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return false

    val instagram = "com.instagram.android"
    val story = Intent("com.instagram.share.ADD_TO_STORY").apply {
        setDataAndType(uri, "image/png")
        setPackage(instagram)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.grantUriPermission(instagram, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    if (runCatching { context.startActivity(story) }.isSuccess) return true

    val fallback = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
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
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)
}
