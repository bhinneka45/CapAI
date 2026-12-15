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
        val satu = Timeline(listOf(clip))
        assertTrue(asli.allowsCopy(satu))
        assertFalse(asli.allowsCopy(timeline))
        assertFalse(asli.allowsCopy(Timeline(listOf(clip.copy(endMs = 5_000)))))
        assertFalse(asli.copy(fps = ExportFps.F30).allowsCopy(satu))
        assertFalse(asli.copy(bitrate = ExportBitrate.SMALL).allowsCopy(satu))
        assertFalse(asli.allowsCopy(satu.copy(texts = listOf(TextItem(1, "a", 0, 1_000)))))
        assertFalse(asli.allowsCopy(satu.copy(music = MusicTrack("m", "lagu", 5_000))))
        assertFalse(asli.allowsCopy(satu.copy(videoVolume = 0f)))
    }

    @Test
    fun teksDanMusikIkutTersimpan() {
        val lengkap = timeline.copy(
            texts = listOf(TextItem(3, "Halo\n\"dunia\"", 500, 3_500, 0.25f, 0.5f, 0.1f, -256)),
            music = MusicTrack("content://audio/9", "lagu.mp3", 90_000, 0.5f),
            videoVolume = 0.25f,
        )
        assertEquals(lengkap, ProjectCodec.decode(ProjectCodec.encode(lengkap)))
    }

    @Test
    fun filterTersimpanDanTidakDikenalDiabaikan() {
        val dengan = Timeline(listOf(clip.copy(filter = FilterType.WARM)))
        assertEquals(dengan, ProjectCodec.decode(ProjectCodec.encode(dengan)))
        val asing = ProjectCodec.encode(dengan).replace("WARM", "TIDAK_ADA")
        assertEquals(FilterType.NONE, ProjectCodec.decode(asing)!!.clips[0].filter)
        assertFalse(ExportSettings(quality = ExportQuality.ORIGINAL).allowsCopy(dengan))
    }

    @Test
    fun filterBisaPerKlipAtauSemua() {
        assertEquals(FilterType.MONO, timeline.setFilter(1, FilterType.MONO).clips[1].filter)
        assertEquals(FilterType.NONE, timeline.setFilter(1, FilterType.MONO).clips[0].filter)
        assertTrue(timeline.setFilterForAll(FilterType.COOL).clips.all { it.filter == FilterType.COOL })
        assertEquals(FilterType.COOL, timeline.setFilterForAll(FilterType.COOL).split(500, 99).clips[1].filter)
    }

    @Test
    fun proyekVersiLamaTetapBisaDibuka() {
        val lama = "{\"version\":1,\"clips\":[{\"id\":1,\"uri\":\"u\",\"sourceDurationMs\":900," +
            "\"width\":10,\"height\":20,\"startMs\":0,\"endMs\":900}]}"
        assertEquals(Timeline(listOf(Clip(1, "u", 900, 10, 20))), ProjectCodec.decode(lama))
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
