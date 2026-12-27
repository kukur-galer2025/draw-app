package com.drawpaint.app.notes

import com.drawpaint.app.engine.PageFit
import com.drawpaint.app.engine.PageFlow
import com.drawpaint.app.engine.PageStrip
import com.drawpaint.app.engine.StripPage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageStripTest {
    private fun pages(n: Int, w: Float = 100f, h: Float = 150f) = List(n) { StripPage("p$it", w, h) }
    private fun strip(flow: PageFlow, n: Int = 5) = PageStrip(pages(n), flow, 10f)
    private fun box(vararg v: Float) = floatArrayOf(*v)

    @Test
    fun pagesFollowEachOtherDownwards() {
        val s = strip(PageFlow.DOWN)
        assertArrayEquals(box(0f, 0f, 100f, 150f), s.box(2, 2), 0.01f)
        assertArrayEquals(box(0f, 160f, 100f, 310f), s.box(3, 2), 0.01f)
        assertArrayEquals(box(0f, -160f, 100f, -10f), s.box(1, 2), 0.01f)
        assertArrayEquals(box(0f, -320f, 100f, 470f), s.bounds(2), 0.01f)
    }

    @Test
    fun pagesOfDifferentWidthShareTheirMiddle() {
        val s = PageStrip(listOf(StripPage("a", 100f, 150f), StripPage("b", 200f, 100f)), PageFlow.DOWN, 10f)
        assertArrayEquals(box(-50f, 160f, 150f, 260f), s.box(1, 0), 0.01f)
        assertArrayEquals(box(50f, -160f, 150f, -10f), s.box(0, 1), 0.01f)
    }

    @Test
    fun spreadPairsPagesLikeAnOpenBook() {
        val s = strip(PageFlow.SPREAD)
        assertEquals(0..1, s.unit(1))
        assertEquals(2..3, s.unit(2))
        assertEquals(4..4, s.unit(4))
        val fold = s.box(1, 0)[0] - 100f
        val between = s.box(2, 0)[0] - s.box(1, 0)[2]
        assertEquals(0.8f, fold, 0.01f)
        assertEquals(20f, between, 0.01f)
        assertArrayEquals(box(0f, 0f, 200.8f, 150f), s.unitBox(1, 0), 0.01f)
    }

    @Test
    fun touchesAreFoundOnTheRightPage() {
        val s = strip(PageFlow.DOWN)
        assertEquals(1, s.at(50f, 75f, 1))
        assertEquals(2, s.at(50f, 170f, 1))
        assertEquals(-1, s.at(50f, 155f, 1))
        assertEquals(-1, s.at(-5f, 75f, 1))
    }

    @Test
    fun onlyPagesInViewCount() {
        val s = strip(PageFlow.DOWN)
        assertEquals(1..2, s.visible(box(0f, 100f, 100f, 200f), 1))
        assertNull(s.visible(box(300f, 0f, 400f, 100f), 1))
    }

    @Test
    fun openPageStaysUntilAnotherClearlyTakesOver() {
        val s = strip(PageFlow.DOWN)
        // Sama banyak: tidak berganti.
        assertEquals(1, s.center(box(0f, 85f, 100f, 225f), 1))
        assertEquals(2, s.center(box(0f, 120f, 100f, 260f), 1))
        // Jauh dari halaman terbuka.
        assertEquals(4, s.center(box(0f, 480f, 100f, 600f), 1))
        // Di luar semua halaman: yang terdekat.
        assertEquals(4, s.center(box(0f, 5000f, 100f, 5100f), 1))
    }

    @Test
    fun bothPagesOfASpreadCanStayOpen() {
        val s = strip(PageFlow.SPREAD)
        val both = box(0f, 0f, 200.8f, 150f)
        assertEquals(0, s.center(both, 0))
        assertEquals(1, s.center(s.unitBox(0, 1), 1))
        assertEquals(2, s.center(s.unitBox(2, 0), 0))
    }

    @Test
    fun sidewaysTheMiddlePageIsOpen() {
        val s = strip(PageFlow.SIDE)
        // Dua halaman terlihat utuh, tetapi halaman 2 yang di tengah layar.
        assertEquals(2, s.center(box(0f, 0f, 320f, 150f), 1))
        assertEquals(1, s.center(box(-110f, 0f, 210f, 150f), 1))
    }

    @Test
    fun restCentersSmallAndHoldsLarge() {
        // Muat: di tengah.
        assertEquals(20f, PageStrip.rest(0f, 60f, 0f, 100f, 10f), 0.01f)
        // Tidak muat: tepinya tidak boleh masuk lebih jauh dari jaraknya.
        assertEquals(-20f, PageStrip.rest(30f, 230f, 0f, 100f, 10f), 0.01f)
        assertEquals(40f, PageStrip.rest(-150f, 50f, 0f, 100f, 10f), 0.01f)
        assertEquals(0f, PageStrip.rest(-50f, 150f, 0f, 100f, 10f), 0.01f)
    }

    @Test
    fun columnFitsWidthAndStartsAtTheTop() {
        val a = PageFit.Area(0f, 50f, 400f, 650f)
        val p = PageFit.column(100f, 300f, a, 380f, 12f)!!
        assertEquals(3.8f, p.scale, 0.001f)
        assertEquals(10f, p.x, 0.01f)
        assertEquals(62f, p.y, 0.01f)
        // Halaman mendatar yang muat seluruhnya berada di tengah.
        val slide = PageFit.column(100f, 56f, a, 380f, 12f)!!
        assertEquals(350f, slide.y + 56f * 3.8f / 2f, 0.01f)
    }

    @Test
    fun aPageThatGrowsPushesTheOnesBelowIt() {
        val s = strip(PageFlow.DOWN)
        val next = s.resized(1, 200f, 300f)
        assertArrayEquals(box(0f, -310f, 100f, -160f), next.box(0, 2).let { floatArrayOf(it[0], it[1] + 160f, it[2], it[3] + 160f) }, 0.01f)
        assertArrayEquals(box(-50f, -310f, 150f, -10f), next.box(1, 2), 0.01f)
        assertArrayEquals(s.box(3, 2), next.box(3, 2), 0.01f)
        assertEquals("tidak berubah = susunan yang sama", s, s.resized(1, 100f, 150f))
        assertEquals(s, s.resized(9, 1f, 1f))
    }
}
