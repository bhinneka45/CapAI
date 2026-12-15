package com.bhinneka.capai

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay

/** Teks untuk satu klip saat ekspor. [clipStartMs] posisi klip itu di timeline. */
@OptIn(UnstableApi::class)
class TimelineTextOverlay(
    private val clipStartMs: Long,
    private val texts: List<TextItem>,
    private val width: Int,
    private val height: Int,
) : BitmapOverlay() {
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var firstUs: Long? = null
    private var shown: List<TextItem> = emptyList()
    private var bitmap = blank

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        // Dihitung dari frame pertama klip, apa pun titik nol stempel waktunya.
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        val position = clipStartMs + (presentationTimeUs - first) / 1000
        val active = texts.filter { it.isVisibleAt(position) }
        if (active != shown) {
            shown = active
            bitmap = if (active.isEmpty()) blank else TextRenderer.render(active, width, height)
        }
        return bitmap
    }
}
