package com.drawpaint.app.notes

import com.drawpaint.app.engine.AreaMath
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.CardTrim
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardAreaTest {
    private val brush = BrushSettings(id = "uji", name = "Uji", size = 2f)
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
        VectorStroke(brush, FloatArray(11 * 5) { i -> val t = i / 5 / 10f; when (i % 5) { 0 -> x0 + (x1 - x0) * t; 1 -> y0 + (y1 - y0) * t; 2 -> 0.5f; else -> 0f } }, 1)
    private fun box(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, t, r, b, l, b)

    @Test fun insideFollowsTheOutlineNotItsBox() {
        val triangle = floatArrayOf(0f, 0f, 100f, 0f, 0f, 100f)
        assertTrue(AreaMath.inside(triangle, 20f, 20f))
        assertFalse(AreaMath.inside(triangle, 80f, 80f))
    }

    @Test fun circledWritingGivesATightBoxWithoutTheNextLine() {
        val word = listOf(line(120f, 110f, 180f, 110f), line(120f, 110f, 180f, 150f))
        val nextLine = line(100f, 190f, 400f, 190f)
        val b = AreaMath.box(box(110f, 90f, 200f, 200f), word + nextLine)
        assertTrue(b[0] in 115f..120f); assertTrue(b[3] in 150f..155f)
    }

    @Test fun smallMarkOnAPrintedPageKeepsTheWholeCircle() {
        // Garis bawah di halaman PDF: yang dimaksud paragrafnya, bukan garisnya.
        val underline = line(120f, 140f, 280f, 140f)
        assertArrayEquals(floatArrayOf(100f, 100f, 300f, 260f), AreaMath.box(box(100f, 100f, 300f, 260f), listOf(underline)), 0f)
        assertArrayEquals(floatArrayOf(100f, 100f, 300f, 260f), AreaMath.box(box(100f, 100f, 300f, 260f), emptyList()), 0f)
    }

    @Test fun circledPrintedWordsGiveTheirOwnBox() {
        val words = listOf(floatArrayOf(110f, 110f, 180f, 130f), floatArrayOf(190f, 110f, 260f, 130f))
        assertArrayEquals(floatArrayOf(110f, 110f, 260f, 130f), AreaMath.box(box(100f, 100f, 290f, 150f), emptyList(), words), 0f)
        // Dua kata di dalam lingkaran besar di sekeliling gambar: yang dimaksud seluruh isinya.
        assertArrayEquals(floatArrayOf(100f, 0f, 290f, 400f), AreaMath.box(box(100f, 0f, 290f, 400f), emptyList(), words), 0f)
    }

    @Test fun trimDropsEmptyMargins() {
        val w = 60; val h = 40
        val px = IntArray(w * h) { -1 }
        for (y in 18..21) for (x in 10..40) px[y * w + x] = 0xFF000000.toInt()
        assertArrayEquals(intArrayOf(6, 14, 45, 26), CardTrim.content(px, w, h))
        assertNull(CardTrim.content(IntArray(100) { -1 }, 10, 10))
    }
}
