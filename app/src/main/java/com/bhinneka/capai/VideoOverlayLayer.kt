package com.bhinneka.capai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings

/**
 * Video lapis untuk satu klip saat ekspor, digambar sebagai bitmap per frame (sekitar 30 frame per detik)
 * di posisi dan ukurannya. Lebih lambat dari decoder biasa, tetapi tidak bergantung pada compositor Media3.
 */
@OptIn(UnstableApi::class)
class VideoOverlayLayer(
    context: Context,
    private val clipStartMs: Long,
    private val overlays: List<OverlayClip>,
    private val outputWidth: Int,
    private val outputHeight: Int,
) : BitmapOverlay() {
    private val appContext = context.applicationContext
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var firstUs: Long? = null
    private var current: OverlayClip? = null
    private var bitmap = blank
    private var shownKey: Pair<Long, Long>? = null
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverUri: String? = null
    private val decoders = HashMap<Long, SequentialFrameDecoder>()
    private val failed = HashSet<Long>()

    private fun update(presentationTimeUs: Long) {
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        val position = clipStartMs + (presentationTimeUs - first) / 1000
        val item = overlays.firstOrNull { position >= it.startMs && position < it.endMs }
        current = item
        // Decoder lapis yang sudah lewat dilepas supaya tidak menumpuk.
        decoders.keys.filter { it != item?.id }.forEach { decoders.remove(it)?.close() }
        if (item == null) {
            bitmap = blank
            shownKey = null
            return
        }
        val step = item.sourceTime(position) / STEP_MS
        val key = item.id to step
        if (key == shownKey) return
        shownKey = key
        // Kalau satu frame gagal dibaca, frame sebelumnya dipakai lagi.
        frameAt(item, step * STEP_MS)?.let { bitmap = it }
    }

    private fun frameAt(item: OverlayClip, sourceMs: Long): Bitmap? {
        val width = (item.size * outputWidth).toInt().coerceAtLeast(2)
        val height = (width.toLong() * item.height / item.width).toInt().coerceAtLeast(2)
        if (item.id !in failed) {
            try {
                val decoder = decoders.getOrPut(item.id) {
                    SequentialFrameDecoder(appContext, Uri.parse(item.uri), sourceMs, width, height)
                }
                decoder.frameAt(sourceMs)?.let { return it }
            } catch (e: Exception) {
                // Decoder berurutan gagal di perangkat ini; pakai cara lambat yang pasti jalan.
                CrashLog.record(appContext, "Video lapis", "Decoder berurutan gagal, pakai cara lambat: ${e.stackTraceToString()}")
                failed += item.id
                decoders.remove(item.id)?.close()
            }
        }
        return try {
            if (retrieverUri != item.uri) {
                retriever?.release()
                retriever = MediaMetadataRetriever().also { it.setDataSource(appContext, Uri.parse(item.uri)) }
                retrieverUri = item.uri
            }
            retriever?.getScaledFrameAtTime(
                sourceMs.coerceIn(0, item.sourceDurationMs) * 1000,
                MediaMetadataRetriever.OPTION_CLOSEST,
                width,
                height,
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun release() {
        decoders.values.forEach { it.close() }
        decoders.clear()
        retriever?.release()
        retriever = null
        super.release()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        update(presentationTimeUs)
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        update(presentationTimeUs)
        val item = current ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        // Bitmap ditampilkan seukuran pikselnya, jadi cukup diletakkan di titik pusatnya.
        return StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(item.x * 2f - 1f, 1f - item.y * 2f)
            .build()
    }

    private companion object {
        const val STEP_MS = 33L
    }
}
