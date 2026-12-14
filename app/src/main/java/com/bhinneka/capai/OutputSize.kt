package com.bhinneka.capai

import kotlin.math.roundToInt

/** Ukuran hasil ekspor. Rasio mengikuti klip pertama; sisi selalu genap karena syarat encoder. */
fun outputSize(width: Int, height: Int, shortSide: Int?): Pair<Int, Int> {
    val scale = if (shortSide == null) 1.0 else shortSide.toDouble() / minOf(width, height)
    fun even(value: Double) = ((value / 2).roundToInt() * 2).coerceAtLeast(2)
    return even(width * scale) to even(height * scale)
}
