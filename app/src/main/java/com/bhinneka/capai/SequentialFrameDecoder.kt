package com.bhinneka.capai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock

/**
 * Membaca frame video secara berurutan dengan decoder perangkat keras, lalu mengecilkannya menjadi bitmap
 * ukuran [outWidth] x [outHeight]. Jauh lebih cepat daripada mencari tiap frame satu per satu, tetapi
 * hanya bisa maju: [frameAt] harus dipanggil dengan waktu yang tidak mundur. Warna dihitung sebagai SDR BT.709.
 */
class SequentialFrameDecoder(
    context: Context,
    uri: Uri,
    startMs: Long,
    private val outWidth: Int,
    private val outHeight: Int,
) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val reader: ImageReader
    private val info = MediaCodec.BufferInfo()
    private val rotation: Int
    private var inputDone = false
    private var outputDone = false
    private var pendingIndex = -1
    private var pendingUs = 0L
    private var last: Bitmap? = null
    private val pixels = IntArray(outWidth * outHeight)

    init {
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: throw IllegalStateException("Tidak ada trek video")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            reader = ImageReader.newInstance(
                format.getInteger(MediaFormat.KEY_WIDTH),
                format.getInteger(MediaFormat.KEY_HEIGHT),
                ImageFormat.YUV_420_888,
                3,
            )
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, reader.surface, null, 0)
            codec.start()
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun feedInput() {
        if (inputDone) return
        val index = codec.dequeueInputBuffer(0)
        if (index < 0) return
        val buffer = codec.getInputBuffer(index) ?: return
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    /** Frame terakhir yang waktunya tidak melewati [targetMs] (waktu di video sumber); null kalau belum ada. */
    fun frameAt(targetMs: Long): Bitmap? {
        val targetUs = targetMs * 1000
        var candidate = -1
        var guard = 0
        while (guard++ < MAX_STEPS) {
            if (pendingIndex >= 0) {
                if (pendingUs <= targetUs) {
                    if (candidate >= 0) codec.releaseOutputBuffer(candidate, false)
                    candidate = pendingIndex
                    pendingIndex = -1
                } else {
                    break
                }
            }
            if (outputDone) break
            feedInput()
            val index = codec.dequeueOutputBuffer(info, 10_000)
            if (index < 0) continue
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            if (info.size == 0) {
                codec.releaseOutputBuffer(index, false)
                continue
            }
            pendingIndex = index
            pendingUs = info.presentationTimeUs
        }
        if (candidate >= 0) {
            codec.releaseOutputBuffer(candidate, true)
            readImage()?.let { image ->
                try {
                    last = convert(image)
                } finally {
                    image.close()
                }
            }
        }
        return last
    }

    private fun readImage(): Image? {
        val deadline = SystemClock.elapsedRealtime() + 1500
        while (SystemClock.elapsedRealtime() < deadline) {
            reader.acquireLatestImage()?.let { return it }
            Thread.sleep(2)
        }
        return null
    }

    private fun convert(image: Image): Bitmap {
        val sw = image.width
        val sh = image.height
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        val yBuf = y.buffer
        val uBuf = u.buffer
        val vBuf = v.buffer
        for (oy in 0 until outHeight) {
            val dv = (oy + 0.5f) / outHeight
            for (ox in 0 until outWidth) {
                val du = (ox + 0.5f) / outWidth
                // Dari koordinat layar ke koordinat video sumber, menurut putaran video.
                val fx: Float
                val fy: Float
                when (rotation) {
                    90 -> { fx = dv; fy = 1f - du }
                    180 -> { fx = 1f - du; fy = 1f - dv }
                    270 -> { fx = 1f - dv; fy = du }
                    else -> { fx = du; fy = dv }
                }
                val sx = (fx * sw).toInt().coerceIn(0, sw - 1)
                val sy = (fy * sh).toInt().coerceIn(0, sh - 1)
                val yy = (yBuf.get(sy * y.rowStride + sx * y.pixelStride).toInt() and 0xFF) - 16
                val uu = (uBuf.get((sy / 2) * u.rowStride + (sx / 2) * u.pixelStride).toInt() and 0xFF) - 128
                val vv = (vBuf.get((sy / 2) * v.rowStride + (sx / 2) * v.pixelStride).toInt() and 0xFF) - 128
                val c = 1192 * yy.coerceAtLeast(0)
                val r = ((c + 1836 * vv) shr 10).coerceIn(0, 255)
                val g = ((c - 218 * uu - 546 * vv) shr 10).coerceIn(0, 255)
                val b = ((c + 2163 * uu) shr 10).coerceIn(0, 255)
                pixels[oy * outWidth + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { reader.close() }
        runCatching { extractor.release() }
    }

    private companion object {
        const val MAX_STEPS = 20_000
    }
}
