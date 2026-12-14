package com.bhinneka.capai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectTest {
    private val clip = Clip(7, "content://media/video/1", 10_000, 1080, 1920, isHdr = true, fps = 60)
    private val timeline = Timeline(listOf(clip, clip.copy(id = 8, startMs = 1_000, endMs = 4_000)))

    @Test
    fun simpanLaluBukaHasilnyaSama() {
        assertEquals(timeline, ProjectCodec.decode(ProjectCodec.encode(timeline)))
        assertEquals(Timeline(), ProjectCodec.decode(ProjectCodec.encode(Timeline())))
    }

    @Test
    fun berkasRusakDitolak() {
        assertNull(ProjectCodec.decode(""))
        assertNull(ProjectCodec.decode("{\"version\":1"))
        assertNull(ProjectCodec.decode("{\"version\":99,\"clips\":[]}"))
        val terbalik = Timeline(listOf(clip.copy(startMs = 5_000, endMs = 2_000)))
        assertNull(ProjectCodec.decode(ProjectCodec.encode(terbalik)))
    }

    @Test
    fun salinTanpaEncodeHanyaUntukSatuKlipUtuh() {
        val asli = ExportSettings(quality = ExportQuality.ORIGINAL)
        assertTrue(asli.allowsCopy(listOf(clip)))
        assertFalse(asli.allowsCopy(timeline.clips))
        assertFalse(asli.allowsCopy(listOf(clip.copy(endMs = 5_000))))
        assertFalse(asli.copy(fps = ExportFps.F30).allowsCopy(listOf(clip)))
        assertFalse(asli.copy(bitrate = ExportBitrate.SMALL).allowsCopy(listOf(clip)))
    }

    @Test
    fun bitrateMengikutiResolusiDanFps() {
        val sedang = ExportSettings(bitrate = ExportBitrate.MEDIUM)
        assertNull(ExportSettings().videoBitrate(listOf(clip)))
        assertEquals(16_174_080, sedang.videoBitrate(listOf(clip)))
        assertEquals(8_087_040, sedang.copy(fps = ExportFps.F30).videoBitrate(listOf(clip)))
        assertNull(sedang.videoBitrate(emptyList()))
    }

    @Test
    fun catatanTerbaruDipertahankan() {
        assertEquals("barula", keepNewest("baru", "lama", 6))
    }
}
