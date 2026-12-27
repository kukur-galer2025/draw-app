package com.drawpaint.app.notes

import com.drawpaint.app.engine.SnapLines
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Garis perataan saat benda digeser di halaman 1000 × 1400. */
class SnapLinesTest {
    private val photo = floatArrayOf(100f, 200f, 400f, 500f)
    private fun snap(l: Float, t: Float, r: Float, b: Float, vararg others: FloatArray) = SnapLines.of(floatArrayOf(l, t, r, b), others.toList(), 1000f, 1400f, 8f)
    private fun lines(r: SnapLines.Result) = r.lines.toList().chunked(4)

    @Test fun nothingNearbyLeavesItWhereThePenIs() {
        val r = snap(600f, 900f, 700f, 1000f, photo)
        assertEquals(0f, r.dx); assertEquals(0f, r.dy); assertTrue(r.lines.isEmpty())
        assertTrue(r.atX.isNaN() && r.atY.isNaN())
    }

    @Test fun leftEdgesLineUp() {
        val r = snap(105f, 700f, 255f, 800f, photo)
        assertEquals(-5f, r.dx); assertEquals(0f, r.dy)
        assertEquals("satu garis dari atas foto sampai bawah benda", listOf(listOf(100f, 200f, 100f, 800f)), lines(r))
        assertEquals(100f, r.atX)
    }

    @Test fun bothAxesSnapAtOnce() {
        // Tengahnya sejajar dengan tengah halaman, tepi atasnya dengan tepi atas foto.
        val r = snap(453f, 206f, 553f, 260f, photo)
        assertEquals(-3f, r.dx); assertEquals(-6f, r.dy)
        assertEquals(listOf(listOf(500f, 0f, 500f, 1400f), listOf(100f, 200f, 550f, 200f)), lines(r))
    }

    @Test fun theSameEdgeWinsOverTheOppositeOne() {
        // Tepi kiri 6 px dari tepi kiri foto; tepi kanannya 5 px dari tepi kiri benda lain.
        val r = snap(106f, 700f, 295f, 800f, photo, floatArrayOf(300f, 900f, 360f, 950f))
        assertEquals(-6f, r.dx)
    }

    @Test fun edgesThatTouchLineUpToo() {
        val r = snap(404f, 900f, 604f, 1000f, photo)
        assertEquals("tepi kiri menempel ke tepi kanan foto, bukan ke tengah halaman yang sama jauhnya", -4f, r.dx)
    }

    @Test fun equalSizesShowAllThreeLines() {
        val r = snap(102f, 700f, 402f, 1000f, photo)
        assertEquals(listOf(100f, 250f, 400f), lines(r).map { it[0] })
        assertArrayEquals(floatArrayOf(100f, 200f, 100f, 1000f), r.lines.copyOf(4), 0f)
    }

    @Test fun aligningNeverMovesFartherThanItsReach() {
        for (x in 0..900 step 3) for (y in 0..1200 step 37) {
            val r = snap(x.toFloat(), y.toFloat(), x + 90f, y + 70f, photo, floatArrayOf(520f, 640f, 910f, 1010f))
            assertTrue(kotlin.math.abs(r.dx) <= 8f && kotlin.math.abs(r.dy) <= 8f)
            val again = SnapLines.of(floatArrayOf(x + r.dx, y + r.dy, x + 90f + r.dx, y + 70f + r.dy), listOf(photo, floatArrayOf(520f, 640f, 910f, 1010f)), 1000f, 1400f, 8f)
            assertEquals("yang sudah rata tidak bergeser lagi", 0f, again.dx, 0.01f); assertEquals(0f, again.dy, 0.01f)
        }
    }
}
