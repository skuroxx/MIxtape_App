package com.example.lyrics.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Share card content mode: full lyric quote or song-only showcase (no video card). */
enum class CardMode(val label: String) {
    SONG("Song"),
    LYRICS("Lyrics")
}

/** Font personalities for share cards: classic, wide, narrow, slanted, classy editorial, playful, music poster, and cassette retro. */
enum class CardFont(val label: String) {
    CLASSIC("Classic"),
    WIDE("Wide"),
    NARROW("Narrow"),
    SLANTED("Slanted"),
    CLASSY("Classy"),
    FUN("Fun"),
    MUSIC("Music"),
    RETRO("Retro")
}

/** Horizontal text alignment for card lyrics & song metadata. */
enum class CardAlign(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

/** Background treatment behind the card. */
enum class CardBgStyle(val label: String) {
    COVER_BLUR("Blur"),
    COVER_ART("Cover"),
    MONO("Mono"),
    WARM("Vinyl"),
    CUSTOM_PHOTO("Photo"),
    SOLID("Color")
}

/** Subtle decorative badge accent on the card. */
enum class CardSticker(val label: String, val badgeText: String) {
    NONE("None", ""),
    NOTE("Note", "♪"),
    WAVES("Bars", "ılılı"),
    VINYL("Disc", "◎"),
    SPARKLE("Spark", "✦")
}

/** Visual templates for the lyrics card. */
enum class CardStyle(val label: String) {
    /** Blurred artwork backdrop, white lyrics (the original look). */
    CLASSIC("Classic"),
    /** Deep dark colour wash from the cover, no blurred artwork. */
    MIDNIGHT("Midnight"),
    /** Light paper-like card with dark lyrics. */
    PAPER("Paper")
}

/** Output size of the lyrics card. [STORY] is 9:16 with extra safe space for Instagram's top and bottom UI. */
enum class CardFormat(val label: String, val width: Int, val height: Int) {
    POST("Post", 1080, 1350),
    STORY("Story", 1080, 1920)
}

object LyricsCardRenderer {

    const val WIDTH = 1080
    const val HEIGHT = 1350

    /**
     * @param bgColor      flat colour for the backdrop (vertical gradient of that colour); null = built from the cover
     * @param headerOnTop  true: cover + title + artist at the top and the Mixtape tag at the bottom (default);
     *                     false: the frosted bar at the bottom
     * @param centered     centre the lyric lines instead of left aligning them
     * @param textScale    scales the biggest lyric size (0.75 small, 1 medium, 1.15 large)
     */
    fun render(
        context: Context,
        lyricLines: List<String>,
        title: String,
        artist: String,
        art: Bitmap?,
        accentColor: Int,
        style: CardStyle = CardStyle.CLASSIC,
        format: CardFormat = CardFormat.POST,
        bgColor: Int? = null,
        headerOnTop: Boolean = true,
        centered: Boolean = false,
        textScale: Float = 1f,
        mode: CardMode = CardMode.LYRICS,
        font: CardFont = CardFont.CLASSIC,
        align: CardAlign = if (centered) CardAlign.CENTER else CardAlign.LEFT,
        bgStyle: CardBgStyle = if (bgColor != null) CardBgStyle.SOLID else CardBgStyle.COVER_BLUR,
        customBgBitmap: Bitmap? = null,
        uppercase: Boolean = false,
        sticker: CardSticker = CardSticker.NONE
    ): Bitmap {
        val w = format.width.toFloat()
        val h = format.height.toFloat()
        val story = format == CardFormat.STORY
        val bitmap = Bitmap.createBitmap(format.width, format.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val boldFace = typefaceForCard(context, font, bold = true)
        val semiFace = typefaceForCard(context, font, bold = false)
        val mediumFace = typeface(context, 500)

        // 1. Backdrop -------------------------------------------------------------------------------------
        val flat = bgStyle == CardBgStyle.SOLID && bgColor != null
        val (p1, p2, p3) = palette(art, accentColor)
        val (c1, c2, c3) = when {
            flat -> Triple(bgColor!!, darken(bgColor, 0.88f), darken(bgColor, 0.72f))
            bgStyle == CardBgStyle.WARM -> Triple(Color.rgb(66, 44, 30), Color.rgb(38, 25, 18), Color.rgb(16, 11, 8))
            style == CardStyle.CLASSIC -> Triple(p1, p2, p3)
            style == CardStyle.MIDNIGHT -> Triple(darken(p2, 0.55f), darken(p2, 0.3f), Color.rgb(6, 7, 10))
            else -> Triple(blend(p1, Color.WHITE, 0.9f), blend(p2, Color.WHITE, 0.82f), blend(p3.takeIf { it != Color.BLACK } ?: p2, Color.WHITE, 0.74f))
        }
        val paper = if (flat) isLight(bgColor!!) else style == CardStyle.PAPER
        val lyricColor = if (paper) Color.rgb(20, 20, 24) else Color.WHITE
        val metaColor = lyricColor
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(c1, c2, c3),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val sourcePhoto = if (bgStyle == CardBgStyle.CUSTOM_PHOTO && customBgBitmap != null) customBgBitmap else art
        if (sourcePhoto != null && !flat) {
            val side = max(w, h) * 1.18f
            val dst = RectF((w - side) / 2f, (h - side) / 2f - 40f, (w + side) / 2f, (h + side) / 2f - 40f)
            when (bgStyle) {
                CardBgStyle.COVER_BLUR, CardBgStyle.WARM -> {
                    val blurred = blurredCopy(sourcePhoto)
                    val cm = ColorMatrix().apply { setSaturation(if (bgStyle == CardBgStyle.WARM) 0.9f else 1.45f) }
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * if (bgStyle == CardBgStyle.WARM) 0.58f else 0.76f).toInt()
                        colorFilter = ColorMatrixColorFilter(cm)
                    }
                    canvas.drawBitmap(blurred, null, dst, artPaint)
                    blurred.recycle()
                }
                CardBgStyle.COVER_ART, CardBgStyle.CUSTOM_PHOTO -> {
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * 0.82f).toInt()
                    }
                    canvas.drawBitmap(sourcePhoto, centerCrop(sourcePhoto), dst, artPaint)
                }
                CardBgStyle.MONO -> {
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * 0.78f).toInt()
                        colorFilter = ColorMatrixColorFilter(cm)
                    }
                    canvas.drawBitmap(sourcePhoto, centerCrop(sourcePhoto), dst, artPaint)
                }
                CardBgStyle.SOLID -> Unit
            }
        }

        val shadeAlphaTop = when (bgStyle) {
            CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.CUSTOM_PHOTO -> 72
            else -> 28
        }
        val shadeAlphaMid = when (bgStyle) {
            CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.CUSTOM_PHOTO -> 125
            else -> 78
        }
        val shadePaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.argb(shadeAlphaTop, 0, 0, 0), Color.argb(shadeAlphaMid, 0, 0, 0), Color.argb(232, 0, 0, 0)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        if (!paper && !flat) canvas.drawRect(0f, 0f, w, h, shadePaint)

        // 2. Layout regions & fonts -----------------------------------------------------------------------
        val padX = 80f
        val maxTextW = w - padX * 2f
        val topPad = if (story) 280f else 150f             // story: stay clear of Instagram's profile header
        val artSize = if (headerOnTop) 132f else 144f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = semiFace
            textSize = if (headerOnTop) 44f else 46f
            color = metaColor
            applyFontStylings(font)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = semiFace
            textSize = if (headerOnTop) 36f else 34f
            color = if (paper) Color.argb(165, 20, 20, 24) else Color.argb(175, 255, 255, 255)
        }
        val artistName = firstArtist(artist).ifBlank { "Unknown Artist" }

        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = mediumFace
            textSize = if (headerOnTop) 40f else 38f
            color = if (paper) Color.argb(200, 20, 20, 24) else Color.argb(235, 255, 255, 255)
        }

        if (mode == CardMode.SONG) {
            // Song-only card showcase: big square album artwork, title + artist below, Mixtape footer.
            val songCoverSize = min(w * 0.74f, h * (if (story) 0.42f else 0.54f))
            val coverLeft = (w - songCoverSize) / 2f
            val coverTop = if (story) h * 0.20f else h * 0.14f
            val coverRect = RectF(coverLeft, coverTop, coverLeft + songCoverSize, coverTop + songCoverSize)
            drawCover(canvas, art, coverRect, 34f)

            val metaPaintAlign = when (align) {
                CardAlign.LEFT -> Paint.Align.LEFT
                CardAlign.CENTER -> Paint.Align.CENTER
                CardAlign.RIGHT -> Paint.Align.RIGHT
            }
            val metaAnchorX = when (align) {
                CardAlign.LEFT -> coverLeft
                CardAlign.CENTER -> w / 2f
                CardAlign.RIGHT -> coverLeft + songCoverSize
            }
            titlePaint.textSize = 54f
            titlePaint.textAlign = metaPaintAlign
            artistPaint.textSize = 38f
            artistPaint.textAlign = metaPaintAlign
            val displayTitle = if (uppercase) title.uppercase(Locale.getDefault()) else title
            val titleBaseline = coverRect.bottom + 92f
            canvas.drawText(fit(displayTitle.ifBlank { "Unknown Title" }, titlePaint, songCoverSize), metaAnchorX, titleBaseline, titlePaint)
            val subText = if (sticker != CardSticker.NONE) "${sticker.badgeText}  $artistName" else artistName
            canvas.drawText(fit(subText, artistPaint, songCoverSize), metaAnchorX, titleBaseline + 56f, artistPaint)

            val logo = runCatching {
                android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_app_logo)
            }.getOrNull()
            val logoSize = 62f
            val footY = h - (if (story) 300f else 110f)
            if (logo != null) {
                val r = RectF(coverLeft, footY - logoSize / 2f, coverLeft + logoSize, footY + logoSize / 2f)
                canvas.drawBitmap(logo, null, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                logo.recycle()
            }
            canvas.drawText(TAG, coverLeft + logoSize + 20f, footY + 14f, tagPaint)
            return bitmap
        }

        val topLimit: Float
        val bottomLimit: Float
        val barH = 190f
        val barY = h - barH - (if (story) 260f else 70f)   // story: stay clear of Instagram's reply bar
        if (headerOnTop) {
            topLimit = topPad + artSize + 80f
            bottomLimit = h - (if (story) 330f else 190f)
        } else {
            topLimit = topPad
            bottomLimit = barY - 70f
        }
        val availH = bottomLimit - topLimit

        // 3. Lyrics ---------------------------------------------------------------------------------------
        val lyricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lyricColor
            typeface = boldFace
            applyFontStylings(font)
            textAlign = when (align) {
                CardAlign.LEFT -> Paint.Align.LEFT
                CardAlign.CENTER -> Paint.Align.CENTER
                CardAlign.RIGHT -> Paint.Align.RIGHT
            }
            if (!paper) setShadowLayer(18f, 0f, 0f, Color.argb(72, 0, 0, 0))
        }
        val text = lyricLines.map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (uppercase) it.uppercase(Locale.getDefault()) else it }
        var size = 94f * textScale
        var groups: List<List<String>> = emptyList()
        while (size >= 36f) {
            lyricPaint.textSize = size
            // one group per lyric line, so a wrapped line stays tight and separate lines get a visible gap
            groups = text.map { wrap(it, lyricPaint, maxTextW) }
            if (blockHeight(groups, size) <= availH) break
            size -= 2f
        }
        lyricPaint.textSize = max(size, 36f)
        val lineH = lyricPaint.textSize * LINE_HEIGHT
        val gap = lyricPaint.textSize * LINE_GAP
        val totalH = blockHeight(groups, lyricPaint.textSize)
        var y = topLimit + max(0f, (availH - totalH) / 2f)
        val ascent = -lyricPaint.fontMetrics.ascent
        val leading = (lineH - (lyricPaint.fontMetrics.descent - lyricPaint.fontMetrics.ascent)) / 2f
        val textX = when (align) {
            CardAlign.LEFT -> padX
            CardAlign.CENTER -> w / 2f
            CardAlign.RIGHT -> w - padX
        }
        groups.forEachIndexed { index, lines ->
            if (index > 0) y += gap
            lines.forEach { line ->
                canvas.drawText(line, textX, y + leading + ascent, lyricPaint)
                y += lineH
            }
        }

        if (headerOnTop) {
            // 4a. Header: cover, title, artist
            val artRect = RectF(padX, topPad, padX + artSize, topPad + artSize)
            drawCover(canvas, art, artRect, 26f)
            val metaX = artRect.right + 30f
            val maxMetaW = w - padX - metaX
            val midY = artRect.centerY()
            val metaSub = if (sticker != CardSticker.NONE) "${sticker.badgeText}  $artistName" else artistName
            canvas.drawText(fit(title.ifBlank { "Unknown Title" }, titlePaint, maxMetaW), metaX, midY - 6f, titlePaint)
            canvas.drawText(fit(metaSub, artistPaint, maxMetaW), metaX, midY + 48f, artistPaint)

            // 4b. Footer: app logo + name
            val logo = runCatching {
                android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_app_logo)
            }.getOrNull()
            val logoSize = 64f
            val footY = h - (if (story) 300f else 110f)
            if (logo != null) {
                val r = RectF(padX, footY - logoSize / 2f, padX + logoSize, footY + logoSize / 2f)
                canvas.drawBitmap(logo, null, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                logo.recycle()
            }
            canvas.drawText(TAG, padX + logoSize + 22f, footY + 14f, tagPaint)
        } else {
            // 4. Frosted bar at the bottom
            val barX = padX - 16f
            val barW = w - barX * 2f
            val barRect = RectF(barX, barY, barX + barW, barY + barH)
            canvas.drawRoundRect(barRect, 54f, 54f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (paper) Color.argb(26, 0, 0, 0) else Color.argb(38, 255, 255, 255)
            })
            canvas.drawRoundRect(barRect, 54f, 54f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = if (paper) Color.argb(60, 0, 0, 0) else Color.argb(87, 255, 255, 255)
            })

            val artX = barX + 36f
            val artY = barY + (barH - artSize) / 2f
            drawCover(canvas, art, RectF(artX, artY, artX + artSize, artY + artSize), 24f)

            tagPaint.textAlign = Paint.Align.RIGHT
            val tagW = tagPaint.measureText(TAG)
            val metaX = artX + artSize + 34f
            val maxMetaW = barX + barW - 40f - tagW - 30f - metaX
            val midY = barY + barH / 2f
            val metaSub = if (sticker != CardSticker.NONE) {
                "${sticker.badgeText}  ${artistName.uppercase(Locale.getDefault())}"
            } else {
                artistName.uppercase(Locale.getDefault())
            }
            canvas.drawText(fit(title.ifBlank { "Unknown Title" }, titlePaint, maxMetaW), metaX, midY - 8f, titlePaint)
            canvas.drawText(fit(metaSub, artistPaint, maxMetaW), metaX, midY + 46f, artistPaint)
            canvas.drawText(TAG, barX + barW - 40f, midY + 12f, tagPaint)
        }

        return bitmap
    }

    private fun Paint.applyFontStylings(font: CardFont) {
        when (font) {
            CardFont.CLASSIC -> {
                letterSpacing = -0.02f
                textScaleX = 1f
                textSkewX = 0f
            }
            CardFont.WIDE -> {
                letterSpacing = 0.06f
                textScaleX = 1.08f
                textSkewX = 0f
            }
            CardFont.NARROW -> {
                letterSpacing = -0.04f
                textScaleX = 0.78f
                textSkewX = 0f
            }
            CardFont.SLANTED -> {
                letterSpacing = -0.01f
                textScaleX = 1f
                textSkewX = -0.22f
            }
            CardFont.CLASSY -> {
                letterSpacing = 0.01f
                textScaleX = 1f
                textSkewX = 0f
            }
            CardFont.FUN -> {
                letterSpacing = 0.02f
                textScaleX = 1.03f
                textSkewX = -0.05f
            }
            CardFont.MUSIC -> {
                letterSpacing = -0.03f
                textScaleX = 1.04f
                textSkewX = 0f
            }
            CardFont.RETRO -> {
                letterSpacing = 0.0f
                textScaleX = 0.94f
                textSkewX = 0f
            }
        }
    }

    private fun typefaceForCard(context: Context, font: CardFont, bold: Boolean): Typeface {
        val loaded = runCatching {
            when (font) {
                CardFont.WIDE, CardFont.MUSIC ->
                    ResourcesCompat.getFont(context, if (bold) R.font.montserrat_extrabold else R.font.montserrat_bold)
                CardFont.FUN ->
                    ResourcesCompat.getFont(context, if (bold) R.font.plus_jakarta_sans_extrabold else R.font.plus_jakarta_sans_semibold)
                else -> null
            }
        }.getOrNull()
        if (loaded != null) return loaded
        val base = when (font) {
            CardFont.CLASSY -> Typeface.SERIF
            CardFont.RETRO -> Typeface.MONOSPACE
            else -> Typeface.SANS_SERIF
        }
        val weight = if (bold) 800 else 600
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(base, weight, font == CardFont.SLANTED)
        } else {
            Typeface.create(
                base,
                when {
                    font == CardFont.SLANTED && bold -> Typeface.BOLD_ITALIC
                    bold -> Typeface.BOLD
                    else -> Typeface.NORMAL
                }
            )
        }
    }

    private fun drawCover(canvas: Canvas, art: Bitmap?, rect: RectF, radius: Float) {
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })
        if (art != null) {
            canvas.drawBitmap(art, centerCrop(art), rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawRect(rect, Paint().apply { color = Color.argb(31, 255, 255, 255) })
        }
        canvas.restore()
    }

    /** Perceived brightness above ~70%: the card then uses dark text. */
    fun isLight(color: Int): Boolean =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f > 0.7f

    // ---------------------------------------------------------------------------------------------------------

    private const val TAG = "Mixtape"
    /** Line height inside one (wrapped) lyric line. */
    private const val LINE_HEIGHT = 1.24f

    /** Extra space between two different lyric lines, as a fraction of the font size. */
    private const val LINE_GAP = 0.5f

    private fun blockHeight(groups: List<List<String>>, size: Float): Float {
        val lines = groups.sumOf { it.size }
        return lines * size * LINE_HEIGHT + (groups.size - 1).coerceAtLeast(0) * size * LINE_GAP
    }

    private fun firstArtist(raw: String): String =
        raw.split(Regex(",|&| feat\\.?| ft\\.?| x ", RegexOption.IGNORE_CASE)).firstOrNull()?.trim().orEmpty()

    private fun typeface(context: Context, weight: Int): Typeface {
        val base = Typeface.SANS_SERIF
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(base, weight, false)
        } else {
            Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Greedy word wrap, like the web card. */
    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val out = ArrayList<String>()
        var line = ""
        text.split(" ").filter { it.isNotEmpty() }.forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                out += line
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun fit(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var t = text
        while (t.length > 1 && paint.measureText("$t…") > maxWidth) t = t.dropLast(1)
        return "$t…"
    }

    private fun centerCrop(src: Bitmap): Rect {
        val side = min(src.width, src.height)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    /** Top / middle / bottom colours of the backdrop, taken from the artwork (or from the accent colour). */
    private fun palette(art: Bitmap?, accent: Int): Triple<Int, Int, Int> {
        if (art == null) {
            return Triple(darken(accent, 0.55f), darken(accent, 0.32f), Color.rgb(11, 14, 20))
        }
        val small = Bitmap.createScaledBitmap(art, 3, 3, true)
        val top = averageOf(small.getPixel(0, 0), small.getPixel(1, 0), small.getPixel(2, 0))
        val mid = small.getPixel(1, 1)
        val bottom = averageOf(small.getPixel(0, 2), small.getPixel(1, 2), small.getPixel(2, 2))
        if (small !== art) small.recycle()
        return Triple(darken(top, 0.85f), darken(mid, 0.5f), darken(bottom, 0.12f))
    }

    private fun averageOf(vararg colors: Int): Int {
        var r = 0
        var g = 0
        var b = 0
        colors.forEach {
            r += Color.red(it)
            g += Color.green(it)
            b += Color.blue(it)
        }
        val n = colors.size
        return Color.rgb(r / n, g / n, b / n)
    }

    /** [color] mixed towards [other] by [t] (0 = color, 1 = other). */
    private fun blend(color: Int, other: Int, t: Float): Int = Color.rgb(
        (Color.red(color) + (Color.red(other) - Color.red(color)) * t).toInt().coerceIn(0, 255),
        (Color.green(color) + (Color.green(other) - Color.green(color)) * t).toInt().coerceIn(0, 255),
        (Color.blue(color) + (Color.blue(other) - Color.blue(color)) * t).toInt().coerceIn(0, 255)
    )

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    /** Cheap, smooth blur: shrink to 48 px, box blur it a few times and let the caller scale it back up. */
    private fun blurredCopy(src: Bitmap): Bitmap {
        val n = 48
        val small = Bitmap.createScaledBitmap(src, n, n, true)
        val px = IntArray(n * n)
        small.getPixels(px, 0, n, 0, 0, n, n)
        if (small !== src) small.recycle()
        val tmp = IntArray(px.size)
        repeat(3) {
            boxBlurPass(px, tmp, n, n, 4, horizontal = true)
            boxBlurPass(tmp, px, n, n, 4, horizontal = false)
        }
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, n, 0, 0, n, n)
        return out
    }

    private fun boxBlurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (l in 0 until lines) {
            for (i in 0 until len) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (k in -radius..radius) {
                    val j = (i + k).coerceIn(0, len - 1)
                    val p = src[if (horizontal) l * w + j else j * w + l]
                    a += p ushr 24
                    r += (p shr 16) and 0xFF
                    g += (p shr 8) and 0xFF
                    b += p and 0xFF
                    count++
                }
                dst[if (horizontal) l * w + i else i * w + l] =
                    ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            }
        }
    }
}
