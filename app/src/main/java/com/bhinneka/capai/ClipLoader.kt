package com.bhinneka.capai

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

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
            val video = readVideoTrack(context, uri)
            Clip(id, uri.toString(), duration, width, height, video.isHdr, video.fps)
        }
    } catch (e: Exception) {
        null
    } finally {
        retriever.release()
    }
}

private data class VideoTrack(val isHdr: Boolean = false, val fps: Int = 30)

/** HDR berarti transfer PQ (HDR10/HDR10+) atau HLG. */
private fun readVideoTrack(context: Context, uri: Uri): VideoTrack {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        val format = (0 until extractor.trackCount)
            .map { extractor.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }
            ?: return VideoTrack()
        val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
            format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
        } else {
            0
        }
        // Tipe nilai fps berbeda antar perangkat (Int atau Float).
        val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }
                .getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }
        } else {
            30
        }
        VideoTrack(
            isHdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG,
            fps = fps.coerceIn(1, 240),
        )
    } catch (e: Exception) {
        VideoTrack() // Hanya keterangan tambahan; video tetap bisa dipakai.
    } finally {
        extractor.release()
    }
}

/** Membaca nama dan durasi berkas musik. Null kalau tidak bisa diputar. */
fun loadMusic(context: Context, uri: Uri): MusicTrack? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val name = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (duration == null || duration < Timeline.MIN_CLIP_MS) {
            null
        } else {
            MusicTrack(uri.toString(), name ?: "Musik", duration)
        }
    } catch (e: Exception) {
        null
    } finally {
        retriever.release()
    }
}
