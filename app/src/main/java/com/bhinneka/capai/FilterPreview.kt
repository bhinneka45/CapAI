package com.bhinneka.capai

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

/** Perkiraan warna filter untuk pratinjau; angkanya disamakan dengan [effects] di FilterEffects.kt. */
fun FilterType.previewMatrix(): ColorMatrix {
    fun scaleAndShift(scale: Float, shift: Float) = ColorMatrix(
        floatArrayOf(
            scale, 0f, 0f, 0f, shift,
            0f, scale, 0f, 0f, shift,
            0f, 0f, scale, 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    /** Kontras berporos di abu-abu tengah (128), kecerahan menggeser semua warna. */
    fun contrast(amount: Float) = scaleAndShift(1f + amount, 128f * (1f - (1f + amount)))
    fun brightness(amount: Float) = scaleAndShift(1f, amount * 255f)
    fun channels(red: Float, blue: Float) = ColorMatrix(
        floatArrayOf(
            red, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, blue, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val matrix = ColorMatrix()
    when (this) {
        FilterType.NONE -> Unit
        FilterType.BRIGHT -> {
            matrix.postConcat(contrast(0.1f))
            matrix.postConcat(brightness(0.12f))
        }
        FilterType.CONTRAST -> matrix.postConcat(contrast(0.3f))
        FilterType.WARM -> matrix.postConcat(channels(1.12f, 0.88f))
        FilterType.COOL -> matrix.postConcat(channels(0.88f, 1.12f))
        FilterType.FADED -> {
            matrix.setSaturation(0.65f)
            matrix.postConcat(contrast(-0.15f))
            matrix.postConcat(brightness(0.05f))
        }
        FilterType.MONO -> matrix.setSaturation(0f)
    }
    return matrix
}

/** Paint untuk lapisan perangkat keras sebuah view, atau null kalau tanpa filter. */
fun FilterType.previewPaint(): Paint? = if (this == FilterType.NONE) {
    null
} else {
    Paint().apply { colorFilter = ColorMatrixColorFilter(previewMatrix()) }
}
