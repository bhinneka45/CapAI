package com.bhinneka.capai

import androidx.media3.common.C
import androidx.media3.common.audio.SpeedProvider

/** Kecepatan tetap untuk seluruh klip. */
class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed

    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}
