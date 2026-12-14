package com.bhinneka.capai

/** Memilih frame mana yang dipertahankan supaya fps tidak melebihi batas. */
class FrameLimiter(fps: Int) {
    private val intervalUs = 1_000_000.0 / fps
    private var nextUs = Double.NaN
    private var lastUs = Long.MIN_VALUE

    fun keep(timeUs: Long): Boolean {
        // Waktu mundur berarti klip atau aliran baru dimulai.
        if (timeUs < lastUs) reset()
        lastUs = timeUs
        if (nextUs.isNaN()) nextUs = timeUs.toDouble()
        // Toleransi seperempat interval menahan goyangan stempel waktu kamera.
        if (timeUs < nextUs - intervalUs / 4) return false
        nextUs += intervalUs
        if (nextUs <= timeUs) nextUs = timeUs + intervalUs
        return true
    }

    fun reset() {
        nextUs = Double.NaN
        lastUs = Long.MIN_VALUE
    }
}
