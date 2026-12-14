package com.bhinneka.capai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportChecksTest {
    private fun kept(sourceFps: Int, limit: Int, seconds: Int): Int {
        val limiter = FrameLimiter(limit)
        return (0 until sourceFps * seconds).count { limiter.keep(it * 1_000_000L / sourceFps) }
    }

    @Test
    fun jumlahFrameSesuaiBatas() {
        assertEquals(90, kept(sourceFps = 60, limit = 30, seconds = 3))
        assertEquals(72, kept(sourceFps = 30, limit = 24, seconds = 3))
        assertEquals(90, kept(sourceFps = 30, limit = 30, seconds = 3))
    }

    @Test
    fun aliranBaruMulaiDariAwal() {
        val limiter = FrameLimiter(30)
        assertTrue(limiter.keep(5_000_000))
        assertTrue(limiter.keep(0))
        assertFalse(limiter.keep(16_666))
    }

    @Test
    fun hitamHanyaDianggapRusakKalauSumberTerang() {
        assertTrue(isUnexpectedBlack(outputLuma = 0.0, sourceLuma = 120.0))
        assertFalse(isUnexpectedBlack(outputLuma = 0.0, sourceLuma = 3.0))
        assertFalse(isUnexpectedBlack(outputLuma = 90.0, sourceLuma = 120.0))
    }
}
