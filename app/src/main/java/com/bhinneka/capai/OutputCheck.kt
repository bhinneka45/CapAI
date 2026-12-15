package com.bhinneka.capai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri

/** True kalau hasil hitam padahal sumbernya tidak. Nilai kecerahan 0 sampai 255. */
fun isUnexpectedBlack(outputLuma: Double, sourceLuma: Double): Boolean =
    outputLuma < 4.0 && sourceLuma > 24.0

/**
 * Mencocokkan beberapa frame hasil ekspor dengan sumbernya. Sebagian encoder bisa
 * "berhasil" tetapi menulis gambar hitam, jadi hasilnya perlu dilihat.
 */
fun hasBlackFrames(context: Context, output: String, timeline: Timeline): Boolean =
    listOf(0.15, 0.4, 0.65, 0.9).any { fraction ->
        val position = (timeline.durationMs * fraction).toLong()
        val cursor = timeline.locate(position) ?: return@any false
        val clip = timeline.clips[cursor.index]
        val result = luma(context, Uri.fromFile(java.io.File(output)), position) ?: return@any false
        if (result >= 4.0) return@any false
        val source = luma(context, Uri.parse(clip.uri), clip.sourceTime(cursor.offsetMs)) ?: return@any false
        isUnexpectedBlack(result, source)
    }

/** Kecerahan rata-rata satu frame, atau null kalau tidak bisa dibaca. */
private fun luma(context: Context, uri: Uri, timeMs: Long): Double? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val frame = retriever.getScaledFrameAtTime(
            timeMs * 1000,
            MediaMetadataRetriever.OPTION_CLOSEST,
            64,
            64,
        ) ?: return null
        val bitmap = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        pixels.sumOf {
            0.299 * (it shr 16 and 255) + 0.587 * (it shr 8 and 255) + 0.114 * (it and 255)
        } / pixels.size
    } catch (e: Exception) {
        null // Tidak bisa diperiksa bukan berarti rusak.
    } finally {
        retriever.release()
    }
}
