package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Interactive crop & scale dialog for user-uploaded profile avatars. Supports pinch-to-zoom,
 * drag-to-pan, and a zoom slider inside a circular crop aperture, exporting a crisp 512x512 JPEG.
 */
@Composable
fun AvatarCropDialog(
    sourceUri: Uri,
    onDismiss: () -> Unit,
    onCropped: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decoded by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(sourceUri) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(sourceUri) {
        decoded = null
        loadFailed = false
        val bmp = decodeCropBitmap(context, sourceUri)
        if (bmp != null) decoded = bmp else loadFailed = true
    }

    var scale by remember(sourceUri) { mutableFloatStateOf(1f) }
    var offset by remember(sourceUri) { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val cropDiameterPx = remember(density) { with(density) { 260.dp.toPx() } * 0.86f }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Crop & Scale Photo",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Drag to reposition • Pinch or slide to zoom",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))

                val bmp = decoded
                if (loadFailed) {
                    Box(
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Couldn't open that image", color = MaterialTheme.colorScheme.error)
                    }
                } else if (bmp == null) {
                    Box(
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center
                    ) {
                        WavyLoadingIndicator(size = 48.dp, contained = true, alwaysWavy = true)
                    }
                } else {
                    val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                    val baseCoverScale = remember(bmp.width, bmp.height, cropDiameterPx) {
                        val minDim = minOf(bmp.width, bmp.height).coerceAtLeast(1).toFloat()
                        cropDiameterPx / minDim
                    }

                    fun clampOffset(candidate: Offset, targetScale: Float): Offset {
                        val renderedW = bmp.width * baseCoverScale * targetScale
                        val renderedH = bmp.height * baseCoverScale * targetScale
                        val maxDx = ((renderedW - cropDiameterPx) / 2f).coerceAtLeast(0f)
                        val maxDy = ((renderedH - cropDiameterPx) / 2f).coerceAtLeast(0f)
                        return Offset(
                            x = candidate.x.coerceIn(-maxDx, maxDx),
                            y = candidate.y.coerceIn(-maxDy, maxDy)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black)
                            .clipToBounds()
                            .pointerInput(bmp) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                    val nextOffset = clampOffset(offset + pan, nextScale)
                                    scale = nextScale
                                    offset = nextOffset
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val baseWidthDp = with(density) { (bmp.width * baseCoverScale).toDp() }
                        val baseHeightDp = with(density) { (bmp.height * baseCoverScale).toDp() }
                        Image(
                            bitmap = imgBitmap,
                            contentDescription = "Profile photo preview",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .size(baseWidthDp, baseHeightDp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        )
                        // Circular crop scrim & border
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        ) {
                            drawRect(Color.Black.copy(alpha = 0.58f))
                            val radius = (size.minDimension * 0.86f) / 2f
                            drawCircle(
                                color = Color.Transparent,
                                radius = radius,
                                blendMode = BlendMode.Clear
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.85f),
                                radius = radius,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Zoom",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = scale,
                            onValueChange = { next ->
                                val clamped = next.coerceIn(1f, 4f)
                                scale = clamped
                                offset = clampOffset(offset, clamped)
                            },
                            valueRange = 1f..4f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss, enabled = !saving) {
                        Text("Cancel")
                    }
                    Button(
                        enabled = decoded != null && !saving,
                        onClick = {
                            val bmp = decoded ?: return@Button
                            saving = true
                            scope.launch {
                                val result = renderCroppedAvatar(bmp, scale, offset, cropDiameterPx)
                                saving = false
                                onCropped(result)
                            }
                        }
                    ) {
                        Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private suspend fun decodeCropBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = max(info.size.width, info.size.height)
                if (maxSide > 1440) {
                    val ratio = 1440f / maxSide
                    decoder.setTargetSize(
                        (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                        (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth / sample, bounds.outHeight / sample) > 1440) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
    }.getOrNull()
}

private suspend fun renderCroppedAvatar(
    source: Bitmap,
    scale: Float,
    offsetPx: Offset,
    cropDiameterPx: Float
): Bitmap = withContext(Dispatchers.Default) {
    val outSize = 512
    val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val minBmpDim = minOf(source.width, source.height).coerceAtLeast(1).toFloat()
    val effectiveScale = (outSize / minBmpDim) * scale
    val ratio = outSize / cropDiameterPx.coerceAtLeast(1f)
    val halfCrop = outSize / 2f
    val centerX = halfCrop + offsetPx.x * ratio
    val centerY = halfCrop + offsetPx.y * ratio
    val drawW = source.width * effectiveScale
    val drawH = source.height * effectiveScale
    val destRect = RectF(
        centerX - drawW / 2f,
        centerY - drawH / 2f,
        centerX + drawW / 2f,
        centerY + drawH / 2f
    )
    canvas.drawBitmap(source, null, destRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    out
}
