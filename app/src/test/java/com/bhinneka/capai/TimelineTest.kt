package com.bhinneka.capai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private fun clip(id: Long, duration: Long = 10_000) = Clip(id, "video$id", duration, 1080, 1920)
    private val two = Timeline(listOf(clip(1), clip(2, 5_000)))

    @Test
    fun durasiGabunganDanPosisi() {
        assertEquals(15_000, two.durationMs)
        assertEquals(Cursor(0, 9_999), two.locate(9_999))
        assertEquals(Cursor(1, 0), two.locate(10_000))
        assertEquals(Cursor(1, 5_000), two.locate(99_000))
        assertNull(Timeline().locate(0))
    }

    @Test
    fun pisahMenghasilkanDuaKlipBersambung() {
        val result = two.split(4_000, newId = 3)
        assertEquals(listOf(1L, 3L, 2L), result.clips.map { it.id })
        assertEquals(4_000, result.clips[0].endMs)
        assertEquals(4_000, result.clips[1].startMs)
        assertEquals(two.durationMs, result.durationMs)
    }

    @Test
    fun pisahDiKlipYangSudahDipotongMemakaiWaktuSumber() {
        val result = two.trimStart(2_000).split(3_000, newId = 3)
        assertEquals(5_000, result.clips[0].endMs)
        assertEquals(5_000, result.clips[1].startMs)
    }

    @Test
    fun potongAwalDanAkhir() {
        assertEquals(12_000, two.trimStart(3_000).durationMs)
        assertEquals(8_000, two.trimEnd(3_000).durationMs)
    }

    @Test
    fun terlaluDekatTepiTidakBerubah() {
        assertSame(two, two.split(0, 3))
        assertSame(two, two.split(10_000, 3))
        assertSame(two, two.trimEnd(9_950))
    }

    @Test
    fun hapusDanPindah() {
        assertEquals(listOf(2L), two.delete(0).clips.map { it.id })
        assertEquals(listOf(2L, 1L), two.move(0, 1).clips.map { it.id })
        assertSame(two, two.move(0, -1))
    }

    @Test
    fun tarikUjungKlipDijagaDalamBatas() {
        assertEquals(2_000, two.trimClip(0, 2_000, 10_000).clips[0].startMs)
        assertEquals(10_000, two.trimClip(0, 0, 99_000).clips[0].endMs)
        assertEquals(100, two.trimClip(0, 0, -5).clips[0].durationMs)
        assertEquals(100, two.trimClip(0, 99_000, 10_000).clips[0].durationMs)
    }

    @Test
    fun letakSaatKlipDipindah() {
        assertEquals(1, two.dropIndex(0, 14_000))
        assertEquals(0, two.dropIndex(0, 1_000))
        assertEquals(0, two.dropIndex(1, 1_000))
    }

    @Test
    fun teksTidakHilangSaatKlipDiedit() {
        val withText = two.copy(texts = listOf(TextItem(9, "a", 0, 1_000)))
        assertEquals(1, withText.split(4_000, 3).texts.size)
        assertEquals(1, withText.delete(0).texts.size)
        assertEquals(1, withText.move(0, 1).texts.size)
        assertTrue(withText.removeText(9).texts.isEmpty())
    }

    @Test
    fun urungkanDanUlangi() {
        val edited = History().push(two).push(two.delete(0))
        assertTrue(edited.canUndo)
        assertEquals(two, edited.undo().present)
        assertEquals(two.delete(0), edited.undo().redo().present)
        assertFalse(edited.undo().push(two.delete(1)).canRedo)
        assertSame(edited, edited.push(edited.present))
    }

    @Test
    fun ukuranHasilMengikutiSisiPendek() {
        assertEquals(1080 to 1920, outputSize(2160, 3840, 1080))
        assertEquals(1280 to 720, outputSize(1920, 1080, 720))
        assertEquals(1440 to 1080, outputSize(640, 480, 1080))
        assertEquals(720 to 1280, outputSize(721, 1281, 720))
        assertEquals(722 to 1282, outputSize(721, 1281, null))
    }
}
