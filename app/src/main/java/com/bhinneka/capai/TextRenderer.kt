package com.bhinneka.capai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Satu-satunya tempat teks digambar. Pratinjau dan ekspor memakai fungsi yang sama,
 * jadi hasilnya sama persis dengan yang terlihat di layar.
 */
object TextRenderer {
    private fun paint(item: TextItem, width: Int, height: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = item.size * minOf(width, height)
        color = item.color
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        // Bayangan gelap (atau terang untuk teks hitam) supaya tetap terbaca.
        val shadow = if (item.color == android.graphics.Color.BLACK) 0x99FFFFFF.toInt() else 0xCC000000.toInt()
        setShadowLayer(textSize * 0.12f, 0f, textSize * 0.04f, shadow)
    }

    /** Kotak yang ditempati teks, dipakai untuk mendeteksi sentuhan. */
    fun bounds(item: TextItem, width: Int, height: Int): RectF {
        val paint = paint(item, width, height)
        val lines = item.content.split("\n")
        val halfWidth = lines.maxOf { paint.measureText(it) } / 2
        val halfHeight = lines.size * paint.fontSpacing / 2
        val x = item.x * width
        val y = item.y * height
        return RectF(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
    }

    fun render(texts: List<TextItem>, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        texts.forEach { item ->
            val paint = paint(item, width, height)
            var baseline = bounds(item, width, height).top - paint.ascent()
            item.content.split("\n").forEach { line ->
                canvas.drawText(line, item.x * width, baseline, paint)
                baseline += paint.fontSpacing
            }
        }
        return bitmap
    }
}
