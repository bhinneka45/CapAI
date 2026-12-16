package com.bhinneka.capai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** Semua stiker adalah bentuk buatan sendiri, digambar dari path di kotak 1x1. */
object StickerRenderer {
    private fun star(points: Int, inner: Float): Path = Path().apply {
        for (i in 0 until points * 2) {
            val angle = Math.PI * i / points - Math.PI / 2
            val radius = if (i % 2 == 0) 0.5f else inner
            val x = 0.5f + (radius * cos(angle)).toFloat()
            val y = 0.52f + (radius * sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun polygon(vararg points: Float): Path = Path().apply {
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        close()
    }

    private fun unitPath(shape: StickerShape): Path = when (shape) {
        StickerShape.STAR -> star(5, 0.2f)
        StickerShape.SPARKLE -> star(4, 0.1f)
        StickerShape.HEART -> Path().apply {
            moveTo(0.5f, 0.9f)
            cubicTo(0.0f, 0.55f, 0.05f, 0.12f, 0.3f, 0.12f)
            cubicTo(0.42f, 0.12f, 0.5f, 0.2f, 0.5f, 0.3f)
            cubicTo(0.5f, 0.2f, 0.58f, 0.12f, 0.7f, 0.12f)
            cubicTo(0.95f, 0.12f, 1.0f, 0.55f, 0.5f, 0.9f)
            close()
        }
        StickerShape.ARROW -> polygon(0.05f, 0.38f, 0.55f, 0.38f, 0.55f, 0.15f, 0.95f, 0.5f, 0.55f, 0.85f, 0.55f, 0.62f, 0.05f, 0.62f)
        StickerShape.BUBBLE -> Path().apply {
            addRoundRect(RectF(0.05f, 0.1f, 0.95f, 0.7f), 0.15f, 0.15f, Path.Direction.CW)
            moveTo(0.25f, 0.66f)
            lineTo(0.18f, 0.92f)
            lineTo(0.5f, 0.66f)
            close()
        }
        StickerShape.RING -> Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addCircle(0.5f, 0.5f, 0.5f, Path.Direction.CW)
            addCircle(0.5f, 0.5f, 0.3f, Path.Direction.CW)
        }
    }

    fun side(item: StickerItem, width: Int, height: Int): Float = item.size * minOf(width, height)

    /** Kotak yang ditempati stiker, dipakai untuk mendeteksi sentuhan. */
    fun bounds(item: StickerItem, width: Int, height: Int): RectF {
        val half = side(item, width, height) / 2
        val x = item.x * width
        val y = item.y * height
        return RectF(x - half, y - half, x + half, y + half)
    }

    fun draw(canvas: Canvas, item: StickerItem, width: Int, height: Int) {
        val side = side(item, width, height)
        val box = bounds(item, width, height)
        val path = Path()
        unitPath(item.shape).transform(Matrix().apply { setScale(side, side); postTranslate(box.left, box.top) }, path)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = item.color; style = Paint.Style.FILL })
        canvas.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x55000000
                style = Paint.Style.STROKE
                strokeWidth = side * 0.03f
            },
        )
    }
}

/** Satu bitmap berisi stiker lalu teks, dipakai pratinjau dan ekspor supaya hasilnya sama. */
object LayerRenderer {
    fun render(texts: List<TextItem>, stickers: List<StickerItem>, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        stickers.forEach { StickerRenderer.draw(canvas, it, width, height) }
        if (texts.isNotEmpty()) canvas.drawBitmap(TextRenderer.render(texts, width, height), 0f, 0f, null)
        return bitmap
    }
}
