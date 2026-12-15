package com.bhinneka.capai

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter

/** Efek video untuk sebuah filter. Dipakai oleh pratinjau dan ekspor supaya hasilnya sama. */
@OptIn(UnstableApi::class)
fun FilterType.effects(): List<Effect> = when (this) {
    FilterType.NONE -> emptyList()
    FilterType.BRIGHT -> listOf(Brightness(0.12f), Contrast(0.1f))
    FilterType.CONTRAST -> listOf(Contrast(0.3f))
    FilterType.WARM -> listOf(RgbAdjustment.Builder().setRedScale(1.12f).setBlueScale(0.88f).build())
    FilterType.COOL -> listOf(RgbAdjustment.Builder().setRedScale(0.88f).setBlueScale(1.12f).build())
    FilterType.FADED -> listOf(
        HslAdjustment.Builder().adjustSaturation(-35f).build(),
        Contrast(-0.15f),
        Brightness(0.05f),
    )
    FilterType.MONO -> listOf(RgbFilter.createGrayscaleFilter())
}
