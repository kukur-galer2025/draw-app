package com.drawpaint.app.notes

import com.drawpaint.app.data.PrintedText
import com.drawpaint.app.data.TextLine
import org.junit.Assert.assertEquals
import org.junit.Test

class PrintedTextTest {
    /** Baris setinggi 20, tiap hurufnya selebar 10. */
    private fun page(vararg rows: String) = rows.mapIndexed { i, t -> TextLine(listOf(t), floatArrayOf(0f, i * 26f, t.length * 10f, i * 26f + 20f)) }

    @Test fun slidePointsWithoutMarksStayOnTheirOwnLines() {
        val points = arrayOf("Poin 1 di slide 7: contoh isi", "Poin 2 di slide 7: contoh isi", "Poin 3 di slide 7: contoh isi")
        assertEquals(points.joinToString("\n"), PrintedText.join(page(*points)))
    }

    @Test fun namesAtTheStartOfALineDoNotSplitTheParagraph() {
        val rows = arrayOf("Surat ini ditulis oleh kakak", "Raka untuk semua temannya di", "kota lain yang ingin datang", "ke pesta kecil di rumahnya")
        assertEquals(rows.joinToString(" "), PrintedText.join(page(*rows)))
    }
}
