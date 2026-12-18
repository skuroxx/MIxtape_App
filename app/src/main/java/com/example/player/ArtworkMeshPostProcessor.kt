package com.example.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.ui.components.APPLE_MESH_SOURCE_PX
import com.example.ui.components.APPLE_MESH_TEX
import com.example.ui.components.buildAppleMusicMeshData

/**
 * Post-processes MediaSession artwork for Android lock-screen media controls & notifications:
 * paints an `AppleMusicMesh` color-mesh ambient background derived from the cover behind a crisp
 * rounded album sleeve (`cornerRadius = 11%`, soft bevel border & drop shadow).
 */
internal object ArtworkMeshPostProcessor {

    fun applyAppleMeshCard(squareArt: Bitmap): Bitmap {
        val side = squareArt.width.coerceAtLeast(1)
        val mesh = buildMeshTexture(squareArt) ?: return squareArt
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 1. Stretched 32x32 AppleMusicMesh backdrop + protective atmospheric gradient tint
        val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(mesh, null, RectF(0f, 0f, side.toFloat(), side.toFloat()), meshPaint)
        mesh.recycle()

        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, side.toFloat(),
                intArrayOf(Color.argb(38, 0, 0, 0), Color.argb(110, 0, 0, 0)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), scrimPaint)

        // 2. Inset rounded album sleeve card + soft drop shadow + subtle translucent rim
        val inset = side * 0.135f
        val cardRect = RectF(inset, inset, side - inset, side - inset)
        val radius = side * 0.105f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 0, 0, 0)
            setShadowLayer(side * 0.055f, 0f, side * 0.022f, Color.argb(140, 0, 0, 0))
        }
        canvas.drawRoundRect(cardRect, radius, radius, shadowPaint)

        canvas.save()
        val clipPath = Path().apply { addRoundRect(cardRect, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clipPath)
        canvas.drawBitmap(squareArt, null, cardRect, meshPaint)
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (side * 0.0045f).coerceAtLeast(1.5f)
            color = Color.argb(72, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint)

        if (out !== squareArt && !squareArt.isRecycled) {
            squareArt.recycle()
        }
        return out
    }

    private fun buildMeshTexture(src: Bitmap): Bitmap? {
        val sampleSize = APPLE_MESH_SOURCE_PX.coerceAtMost(src.width.coerceAtLeast(1))
        val scaled = if (src.width == sampleSize && src.height == sampleSize) {
            src
        } else {
            Bitmap.createScaledBitmap(src, sampleSize, sampleSize, true)
        }
        val pixels = IntArray(sampleSize * sampleSize)
        scaled.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)
        if (scaled !== src) scaled.recycle()
        val data = buildAppleMusicMeshData(pixels, sampleSize, sampleSize, seed = 31) ?: return null
        return Bitmap.createBitmap(data.imagePixels, APPLE_MESH_TEX, APPLE_MESH_TEX, Bitmap.Config.ARGB_8888)
    }
}
