package com.drawpaint.app.notes

import com.drawpaint.app.data.PdfText
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextTest {
    @Test
    fun oneBoxPerLineKeepsEachBox() {
        val lines = PdfText.lines("Bab 1\r\nPengantar", listOf(floatArrayOf(10f, 10f, 100f, 30f), floatArrayOf(10f, 40f, 200f, 60f)))
        assertEquals(listOf("Bab 1", "Pengantar"), lines.map { it.text })
        assertArrayEquals(floatArrayOf(10f, 40f, 200f, 60f), lines[1].bounds, 0f)
    }

    @Test
    fun mismatchedBoxesSplitTheUnionEvenly() {
        val lines = PdfText.lines("satu\n\ndua\n", listOf(floatArrayOf(0f, 0f, 50f, 10f), floatArrayOf(20f, 10f, 80f, 20f), floatArrayOf(0f, 20f, 40f, 40f)))
        assertEquals(listOf("satu", "dua"), lines.map { it.text })
        assertArrayEquals(floatArrayOf(0f, 0f, 80f, 20f), lines[0].bounds, 0f)
        assertArrayEquals(floatArrayOf(0f, 20f, 80f, 40f), lines[1].bounds, 0f)
    }

    @Test
    fun noTextGivesNoLines() {
        assertEquals(0, PdfText.lines("  \n ", listOf(floatArrayOf(0f, 0f, 1f, 1f))).size)
        assertEquals(0, PdfText.lines("teks", emptyList()).size)
    }
}
