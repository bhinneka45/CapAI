package com.bhinneka.capai

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun durasiPendek() = assertEquals("8,4 dtk", formatElapsed(8_400))

    @Test
    fun durasiPanjang() = assertEquals("2 mnt 05 dtk", formatElapsed(125_000))

    @Test
    fun durasiNegatifDianggapNol() = assertEquals("0,0 dtk", formatElapsed(-5))

    @Test
    fun ukuranBerkas() = assertEquals("1,5 MB", formatSize(1_572_864))
}
