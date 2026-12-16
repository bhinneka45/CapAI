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
    fun kecepatanMengubahDurasiDanPosisiSumber() {
        val cepat = clip.copy(speed = 2f)
        assertEquals(5_000, cepat.durationMs)
        assertEquals(20_000, clip.copy(endMs = 10_000, speed = 0.5f).durationMs)
        assertEquals(4_000, cepat.sourceTime(2_000))
        // Pisah di detik ke-2 timeline = detik ke-4 sumber.
        val hasil = Timeline(listOf(cepat)).split(2_000, 9)
        assertEquals(4_000, hasil.clips[0].endMs)
        assertEquals(2_000, hasil.clips[0].durationMs)
        assertEquals(3_000, hasil.clips[1].durationMs)
        assertEquals(2f, hasil.clips[1].speed)
    }

    @Test
    fun ubahKecepatanMerapikanTeks() {
        val awal = Timeline(listOf(clip), listOf(TextItem(1, "a", 6_000, 9_000), TextItem(2, "b", 1_000, 8_000)))
        val hasil = awal.setSpeed(0, 2f)
        assertEquals(5_000, hasil.durationMs)
        assertEquals(listOf(2L), hasil.texts.map { it.id })
        assertEquals(5_000, hasil.texts[0].endMs)
        assertEquals(awal, awal.setSpeed(0, 1f))
        assertEquals(Timeline.MAX_SPEED, awal.setSpeed(0, 99f).clips[0].speed)
    }

    @Test
    fun kecepatanTersimpanDanMematikanSalinan() {
        val cepat = Timeline(listOf(clip.copy(speed = 1.5f)))
        assertEquals(cepat, ProjectCodec.decode(ProjectCodec.encode(cepat)))
        assertFalse(ExportSettings(quality = ExportQuality.ORIGINAL).allowsCopy(cepat))
    }

    private val dua = Timeline(listOf(clip.copy(id = 1, endMs = 4_000), clip.copy(id = 2, endMs = 4_000)))

    @Test
    fun transisiHanyaDiSambunganDanMemudar() {
        val dengan = dua.setTransition(0, TransitionType.FADE_BLACK)
        assertEquals(dua, dua.setTransition(1, TransitionType.FADE_BLACK))
        assertEquals(500, dengan.transitionLengthMs(0))
        assertNull(dengan.fadeAt(0, 3_000))
        assertEquals(0.5f, dengan.fadeAt(0, 3_750)!!.alpha, 0.001f)
        assertEquals(1f, dengan.fadeAt(0, 4_000)!!.alpha, 0.001f)
        assertEquals(0.5f, dengan.fadeAt(1, 250)!!.alpha, 0.001f)
        assertNull(dengan.fadeAt(1, 600))
        assertNull(dua.fadeAt(0, 3_900))
    }

    @Test
    fun transisiDibatasiSeparuhKlipPendek() {
        val pendek = Timeline(listOf(clip.copy(id = 1, endMs = 600), clip.copy(id = 2, endMs = 4_000)))
            .setTransition(0, TransitionType.FADE_WHITE)
        assertEquals(300, pendek.transitionLengthMs(0))
    }

    @Test
    fun stikerDanTransisiTersimpan() {
        val lengkap = dua.setTransition(0, TransitionType.FADE_WHITE).copy(
            stickers = listOf(StickerItem(5, StickerShape.HEART, 100, 2_000, 0.3f, 0.6f, 0.25f, -16711936)),
        )
        assertEquals(lengkap, ProjectCodec.decode(ProjectCodec.encode(lengkap)))
        val asing = ProjectCodec.encode(lengkap).replace("HEART", "TIDAK_ADA")
        assertTrue(ProjectCodec.decode(asing)!!.stickers.isEmpty())
        assertFalse(ExportSettings(quality = ExportQuality.ORIGINAL).allowsCopy(lengkap.copy(clips = listOf(clip))))
    }

    @Test
    fun stikerIkutDirapikanSaatKecepatanBerubah() {
        val awal = Timeline(listOf(clip), stickers = listOf(StickerItem(1, StickerShape.STAR, 6_000, 9_000)))
        assertTrue(awal.setSpeed(0, 2f).stickers.isEmpty())
        assertEquals(1, awal.updateSticker(1) { it.copy(x = 0.1f) }.stickers.size)
        assertTrue(awal.removeSticker(1).stickers.isEmpty())
    }

    @Test
    fun videoLapisDitaruhDanDibatasi() {
        val sumber = clip.copy(id = 9, endMs = 3_000)
        val satu = dua.addOverlay(sumber, 10, 1_000)!!
        assertEquals(1_000L to 4_000L, satu.overlays[0].startMs to satu.overlays[0].endMs)
        // Menaruh lagi di tempat terisi: dimulai sesudah lapis pertama.
        val dua2 = satu.addOverlay(sumber, 11, 2_000)!!
        assertEquals(4_000L, dua2.overlays[1].startMs)
        assertEquals(7_000L, dua2.overlays[1].endMs)
        // Sisa ruangnya dipotong di akhir timeline; sesudah itu tidak ada tempat lagi.
        val tiga = dua2.addOverlay(sumber, 12, 6_000)!!
        assertEquals(7_000L to 8_000L, tiga.overlays[2].startMs to tiga.overlays[2].endMs)
        assertNull(tiga.addOverlay(sumber, 13, 7_500))
        assertEquals(dua2, ProjectCodec.decode(ProjectCodec.encode(dua2)))
        assertFalse(ExportSettings(quality = ExportQuality.ORIGINAL).allowsCopy(satu.copy(clips = listOf(clip))))
        assertEquals(satu.overlays[0].sourceStartMs + 500, satu.overlays[0].sourceTime(1_500))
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
