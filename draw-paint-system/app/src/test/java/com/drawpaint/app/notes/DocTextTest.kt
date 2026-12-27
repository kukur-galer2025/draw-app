package com.drawpaint.app.notes

import com.drawpaint.app.data.DocText
import com.drawpaint.app.data.PdfRow
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.TextLine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Teks dokumen dengan huruf selebar 10 dan baris setinggi 20. */
class DocTextTest {
    private fun line(text: String, x: Float, y: Float) =
        TextLine(listOf(text), floatArrayOf(x, y, x + text.length * 10f, y + 20f), FloatArray(text.length + 1) { x + it * 10f })

    private val two = DocText(listOf(line("Letakkan pot dekat jen-", 100f, 100f), line("dela yang terang.", 100f, 125f), line("Siram tiap pagi.", 100f, 190f)))

    @Test fun tapPicksTheWholeWord() {
        val w = two.word(100f + 10 * 10 + 2, 110f, 5f)!!
        assertEquals("pot", two.text(w.first, w.last + 1))
        assertNull(two.word(100f, 400f, 5f))
    }

    @Test fun caretLandsOnTheNearestGap() {
        assertEquals(3, two.caret(131f, 110f))
        assertEquals(4, two.caret(138f, 110f))
        // Di kanan baris kedua: ujung baris itu.
        assertEquals(24 + 17, two.caret(900f, 135f))
    }

    @Test fun brokenWordsAndLinesAreJoined() {
        assertEquals("Letakkan pot dekat jendela yang terang.\nSiram tiap pagi.", two.text(0, two.length))
    }

    @Test fun selectionHasOneBoxPerLine() {
        val b = two.boxes(9, 24 + 4)
        assertEquals(2, b.size)
        assertArrayEquals(floatArrayOf(190f, 100f, 330f, 120f), b[0], 0.01f)
        assertArrayEquals(floatArrayOf(100f, 125f, 140f, 145f), b[1], 0.01f)
    }

    @Test fun circledWordsAreTheOnesWithTheirMiddleInside() {
        val b = two.words { x, y -> x in 185f..290f && y in 95f..125f }
        assertEquals(2, b.size)
        assertArrayEquals(floatArrayOf(190f, 100f, 220f, 120f), b[0], 0.01f)
        assertArrayEquals(floatArrayOf(230f, 100f, 280f, 120f), b[1], 0.01f)
    }

    @Test fun straightMarkerCoversWholeWords() {
        // Mulai di tengah "Letakkan" (lebih dari separuh) sampai awal "dekat" (kurang dari separuh).
        assertArrayEquals(floatArrayOf(100f, 100f, 220f, 120f), two.along(120f, 112f, 245f, 109f), 0.01f)
        assertNull("jauh di bawah teks", two.along(120f, 300f, 245f, 300f))
        assertNull("menyilang dua baris", two.along(120f, 100f, 245f, 150f))
    }

    @Test fun lettersCollectedFromThePdfKeepTheirEdges() {
        val out = ArrayList<TextLine>(); val r = PdfRow()
        r.add("fi", 10f, 20f, 100f, 12f, false, out)      // ligatur: dua huruf, satu gambar
        r.add("n", 20f, 26f, 100f, 12f, false, out)
        r.add("a", 32f, 38f, 100f, 12f, true, out)
        r.add("B", 120f, 128f, 100f, 12f, true, out)      // kolom sebelah
        r.flush(out)
        assertEquals(listOf("fin a", "B"), out.map { it.text })
        assertArrayEquals(floatArrayOf(10f, 15f, 20f, 26f, 32f, 38f), out[0].edges, 0.01f)
    }

    @Test fun aTurnedLineLandsWhereItIsShown() {
        // Halaman 300 x 200; barisnya 10..60 ke arah baca, 20..30 ke bawah.
        val b = floatArrayOf(10f, 20f, 60f, 30f)
        assertArrayEquals(floatArrayOf(20f, 140f, 30f, 190f), PdfRow.turned(b, 90, 300f, 200f), 0f)
        assertArrayEquals(floatArrayOf(240f, 170f, 290f, 180f), PdfRow.turned(b, 180, 300f, 200f), 0f)
        assertArrayEquals(floatArrayOf(270f, 10f, 280f, 60f), PdfRow.turned(b, 270, 300f, 200f), 0f)
        assertArrayEquals(b, PdfRow.turned(b, 0, 300f, 200f), 0f)
    }

    @Test fun aStandingLineIsPickedWhole() {
        val text = DocText(listOf(TextLine(listOf("Tabel 1"), floatArrayOf(270f, 10f, 280f, 60f), turn = 270), TextLine(listOf("Judul"), floatArrayOf(0f, 0f, 50f, 10f), FloatArray(6) { it * 10f })), { error("tidak diukur") })
        val w = text.word(275f, 40f, 4f)!!
        assertEquals("Tabel 1", text.text(w.first, w.last + 1))
        assertArrayEquals(floatArrayOf(270f, 10f, 280f, 60f), text.boxes(w.first, w.last + 1).single(), 0f)
        assertEquals(0, text.caret(271f, 12f)); assertEquals(7, text.caret(279f, 58f))
        assertEquals(270, text.turn(w.first, w.last + 1))
        assertEquals("Judul", text.word(25f, 5f, 4f)!!.let { text.text(it.first, it.last + 1) })
        assertNull("stabilo mendatar tidak menempel ke baris yang berdiri", text.along(260f, 35f, 290f, 35f))
    }

    @Test fun storedTextComesBackTheSame() {
        val back = PdfText.decode(PdfText.encode(two.rows.map { TextLine(listOf(it.text), it.box, it.edges) }))
        assertEquals(two.rows.map { it.text }, back.map { it.text })
        back.zip(two.rows).forEach { (a, b) -> assertNotNull(a.edges); assertArrayEquals(b.edges, a.edges, 0.6f) }
        assertEquals(listOf(270, 0), PdfText.decode(PdfText.encode(listOf(TextLine(listOf("a"), FloatArray(4), turn = 270), TextLine(listOf("b"), FloatArray(4))))).map { it.turn })
    }
}
