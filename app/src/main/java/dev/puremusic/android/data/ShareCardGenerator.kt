package dev.puremusic.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Renders a square 1080×1080 JPEG card for sharing: artwork or placeholder,
 * track title, artist, album and (when available) BPM/key chips.
 */
class ShareCardGenerator(private val context: Context) {
    fun generate(track: TrackEntity, analysis: AnalysisEntity?): File {
        val size = 1080
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#121212"))

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#33FFD60A") }
        canvas.drawCircle(size * 0.84f, size * 0.16f, size * 0.34f, glow)
        canvas.drawCircle(size * 0.10f, size * 0.92f, size * 0.24f, glow)

        val coverSize = 520f
        val coverLeft = (size - coverSize) / 2f
        val coverTop = 92f
        val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
        val clip = Path().apply { addRoundRect(coverRect, 46f, 46f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        val artwork = track.artworkPath?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
        if (artwork != null) {
            val scale = max(coverSize / artwork.width, coverSize / artwork.height)
            val drawWidth = artwork.width * scale
            val drawHeight = artwork.height * scale
            val left = coverRect.left + (coverSize - drawWidth) / 2f
            val top = coverRect.top + (coverSize - drawHeight) / 2f
            canvas.drawBitmap(artwork, null, RectF(left, top, left + drawWidth, top + drawHeight), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawColor(Color.parseColor("#252525"))
            val note = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFD60A")
                textSize = 220f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText("♪", coverRect.centerX(), coverRect.centerY() + 78f, note)
        }
        canvas.restore()

        val titlePaint = textPaint(Color.WHITE, 68f, Typeface.BOLD)
        drawFittedCentered(canvas, track.title.ifBlank { "Без названия" }, 716f, 950f, titlePaint, 40f)
        val artistPaint = textPaint(Color.parseColor("#D0D0D0"), 46f, Typeface.NORMAL)
        drawFittedCentered(canvas, track.artist, 792f, 950f, artistPaint, 28f)
        if (track.album.isNotBlank() && track.album != "Локальная библиотека") {
            val albumPaint = textPaint(Color.parseColor("#9A9A9A"), 34f, Typeface.NORMAL)
            drawFittedCentered(canvas, track.album, 854f, 950f, albumPaint, 22f)
        }

        val badges = buildList {
            analysis?.bpm?.let { add("$it BPM") }
            analysis?.keyName?.let { key ->
                add(key + (analysis.camelot?.let { " · $it" } ?: ""))
            }
            if (track.isPodcast) add("Подкаст")
        }
        if (badges.isNotEmpty()) {
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFD60A")
                textSize = 34f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            drawFittedCentered(canvas, badges.joinToString("   •   "), 930f, 920f, badgePaint, 22f)
        }

        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8A8A")
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("PureMusic • локальная библиотека", size / 2f, 1032f, footer)

        val dir = File(context.filesDir, "share_cards").apply { mkdirs() }
        val file = File(dir, fileNameFor(track))
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        return file
    }

    fun generateCollection(title: String, tracks: List<TrackEntity>, playlistsCount: Int): File {
        val size = 1080
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#121212"))
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#33FFD60A") }
        canvas.drawCircle(size * 0.15f, size * 0.12f, size * 0.32f, glow)
        canvas.drawCircle(size * 0.88f, size * 0.88f, size * 0.28f, glow)

        val brand = textPaint(Color.parseColor("#FFD60A"), 34f, Typeface.BOLD)
        canvas.drawText("PUREMUSIC", size / 2f, 110f, brand)
        val titlePaint = textPaint(Color.WHITE, 76f, Typeface.BOLD)
        drawFittedCentered(canvas, title, 225f, 900f, titlePaint, 44f)

        val liked = tracks.count { it.liked }
        val totalMinutes = tracks.sumOf { it.durationMs } / 60_000L
        val durationText = if (totalMinutes >= 60) "${totalMinutes / 60} ч ${totalMinutes % 60} мин" else "$totalMinutes мин"
        val stats = textPaint(Color.parseColor("#D0D0D0"), 42f, Typeface.NORMAL)
        drawFittedCentered(
            canvas,
            "Треков: ${tracks.size} · В избранном: $liked · Плейлистов: $playlistsCount",
            310f,
            920f,
            stats,
            24f,
        )
        drawFittedCentered(canvas, "Общая длительность: $durationText", 372f, 920f, textPaint(Color.parseColor("#9A9A9A"), 34f, Typeface.NORMAL), 22f)

        val topArtists = tracks.groupingBy { it.artist.ifBlank { "Неизвестный исполнитель" } }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
            .take(5)
        val heading = textPaint(Color.parseColor("#FFD60A"), 38f, Typeface.BOLD)
        canvas.drawText("Топ исполнителей", size / 2f, 490f, heading)
        val linePaint = textPaint(Color.WHITE, 40f, Typeface.NORMAL)
        var baseline = 560f
        if (topArtists.isEmpty()) {
            drawFittedCentered(canvas, "Добавьте треки в библиотеку", baseline, 900f, linePaint, 24f)
        } else {
            topArtists.forEachIndexed { index, entry ->
                drawFittedCentered(canvas, "${index + 1}. ${entry.key} — ${entry.value}", baseline, 900f, linePaint, 24f)
                baseline += 64f
            }
        }
        val footer = textPaint(Color.parseColor("#8A8A8A"), 28f, Typeface.NORMAL)
        canvas.drawText("PureMusic • локальная библиотека", size / 2f, 1032f, footer)

        val dir = File(context.filesDir, "share_cards").apply { mkdirs() }
        val file = File(dir, "library_card.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        return file
    }

    private fun textPaint(color: Int, size: Float, style: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, style)
    }

    private fun drawFittedCentered(canvas: Canvas, text: String, baseline: Float, maxWidth: Float, paint: Paint, minSize: Float) {
        var current = text
        var size = paint.textSize
        while (size > minSize && paint.measureText(current) > maxWidth) {
            size -= 2f
            paint.textSize = size
        }
        if (paint.measureText(current) > maxWidth) {
            while (current.length > 1 && paint.measureText("$current…") > maxWidth) {
                current = current.dropLast(1)
            }
            current = "$current…"
        }
        canvas.drawText(current, canvas.width / 2f, baseline, paint)
    }

    companion object {
        fun fileNameFor(track: TrackEntity): String =
            "track_${Integer.toHexString(track.uri.hashCode())}.jpg"
    }
}
