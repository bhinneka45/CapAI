package com.bhinneka.capai

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri

/** Membaca durasi, ukuran tampil, dan jenis warna sebuah video. Null kalau tidak bisa dibaca. */
fun loadClip(context: Context, uri: Uri, id: Long): Clip? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        fun number(key: Int) = retriever.extractMetadata(key)?.toLongOrNull() ?: 0L
        val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
        var width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        var height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val rotation = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
        if (rotation == 90 || rotation == 270) width = height.also { height = width }
        if (duration < Timeline.MIN_CLIP_MS || width <= 0 || height <= 0) {
            null
        } else {
            Clip(id, uri.toString(), duration, width, height, isHdrVideo(context, uri))
        }
    } catch (e: Exception) {
        null
    } finally {
        retriever.release()
    }
}

/** True kalau trek video memakai transfer HDR (PQ untuk HDR10/HDR10+, atau HLG). */
private fun isHdrVideo(context: Context, uri: Uri): Boolean {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        (0 until extractor.trackCount).any { index ->
            val format = extractor.getTrackFormat(index)
            format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") &&
                format.containsKey(MediaFormat.KEY_COLOR_TRANSFER) &&
                format.getInteger(MediaFormat.KEY_COLOR_TRANSFER).let {
                    it == MediaFormat.COLOR_TRANSFER_ST2084 || it == MediaFormat.COLOR_TRANSFER_HLG
                }
        }
    } catch (e: Exception) {
        false // Hanya untuk keterangan di layar.
    } finally {
        extractor.release()
    }
}
