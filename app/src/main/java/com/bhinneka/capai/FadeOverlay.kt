package com.bhinneka.capai

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.StaticOverlaySettings

/** Penutup layar satu warna untuk transisi pada klip [index]; kepekatannya diatur lewat alpha. */
@OptIn(UnstableApi::class)
class FadeOverlay(
    private val timeline: Timeline,
    private val index: Int,
    private val width: Int,
    private val height: Int,
) : BitmapOverlay() {
    // Media3 menampilkan overlay seukuran pikselnya, jadi harus sebesar video agar menutup seluruh layar.
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val solids = HashMap<Int, Bitmap>()
    private var firstUs: Long? = null
    private var fade: Fade? = null

    private fun update(presentationTimeUs: Long) {
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        fade = timeline.fadeAt(index, (presentationTimeUs - first) / 1000)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        update(presentationTimeUs)
        val current = fade ?: return blank
        return solids.getOrPut(current.color) {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(current.color) }
        }
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        update(presentationTimeUs)
        return StaticOverlaySettings.Builder().setAlphaScale(fade?.alpha ?: 0f).build()
    }
}
