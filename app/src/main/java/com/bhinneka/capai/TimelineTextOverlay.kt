package com.bhinneka.capai

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay

/** Teks dan stiker untuk satu klip saat ekspor. [clipStartMs] posisi klip itu di timeline. */
@OptIn(UnstableApi::class)
class TimelineTextOverlay(
    private val clipStartMs: Long,
    private val texts: List<TextItem>,
    private val stickers: List<StickerItem>,
    private val width: Int,
    private val height: Int,
) : BitmapOverlay() {
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var firstUs: Long? = null
    private var shownTexts: List<TextItem> = emptyList()
    private var shownStickers: List<StickerItem> = emptyList()
    private var bitmap = blank

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        // Dihitung dari frame pertama klip, apa pun titik nol stempel waktunya.
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        val position = clipStartMs + (presentationTimeUs - first) / 1000
        val activeTexts = texts.filter { it.isVisibleAt(position) }
        val activeStickers = stickers.filter { it.isVisibleAt(position) }
        if (activeTexts != shownTexts || activeStickers != shownStickers) {
            shownTexts = activeTexts
            shownStickers = activeStickers
            bitmap = if (activeTexts.isEmpty() && activeStickers.isEmpty()) {
                blank
            } else {
                LayerRenderer.render(activeTexts, activeStickers, width, height)
            }
        }
        return bitmap
    }
}
