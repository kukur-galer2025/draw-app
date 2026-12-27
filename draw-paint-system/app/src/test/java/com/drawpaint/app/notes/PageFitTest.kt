package com.drawpaint.app.notes

import com.drawpaint.app.engine.PageFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Letak halaman di layar: tidak tertutup bar, dan tidak bisa hilang dari layar. */
class PageFitTest {
    private val w = 1654f
    private val h = 2339f
    /** HP tegak: bar atas 230 px, bar alat bawah 380 px. */
    private val area = PageFit.Area(0f, 230f, 1080f, 1960f)
    private val margin = 24f

    @Test fun wholePageStaysBetweenTheBars() {
        val p = PageFit.whole(w, h, area, margin)!!
        assertTrue(p.x >= margin && p.x + w * p.scale <= area.r - margin + 0.01f)
        assertTrue(p.y >= area.t + margin - 0.01f && p.y + h * p.scale <= area.b - margin + 0.01f)
        assertEquals("di tengah", p.x, area.r - (p.x + w * p.scale), 0.01f)
        assertEquals("di tengah", p.y - area.t, area.b - (p.y + h * p.scale), 0.01f)
    }

    @Test fun fullWidthKeepsTheLineBeingReadAtTheTop() {
        // Tablet mendatar: halaman tegak lebih tinggi dari layarnya.
        val wide = PageFit.Area(0f, 220f, 2560f, 1600f)
        val p = PageFit.width(w, h, wide, margin, top = 600f)!!
        assertEquals(wide.w - 2 * margin, w * p.scale, 0.01f)
        assertEquals("titik 600 di tepi atas", wide.t + margin, p.y + 600f * p.scale, 0.01f)
        val end = PageFit.width(w, h, wide, margin, top = 99_999f)!!
        assertEquals("tidak melewati akhir halaman", wide.b - margin, end.y + h * end.scale, 0.01f)
    }

    @Test fun aPageShorterThanTheScreenSitsInTheMiddle() {
        for (p in listOf(PageFit.width(1600f, 400f, area, margin, top = 200f)!!, PageFit.column(1600f, 400f, area, 1000f, margin, top = 200f)!!))
            assertEquals(p.y - area.t, area.b - (p.y + 400f * p.scale), 0.01f)
    }

    @Test fun aPageCannotBeLostOffScreen() {
        val keep = 120f
        // Terseret keluar ke kiri, ke kanan, dan masih terlihat.
        assertEquals(130f, PageFit.leash(-900f, -10f, 0f, 1080f, keep), 0.01f)
        assertEquals(-170f, PageFit.leash(1130f, 2000f, 0f, 1080f, keep), 0.01f)
        assertEquals(0f, PageFit.leash(-700f, 300f, 0f, 1080f, keep), 0.01f)
        // Halaman yang lebih kecil dari jarak itu tetap terlihat utuh, tidak lebih.
        assertEquals(60f, PageFit.leash(-60f, -20f, 0f, 1080f, keep), 0.01f)
    }

    @Test fun thereIsNoPlaceWithoutPageOrArea() {
        assertNull(PageFit.whole(0f, h, area, margin))
        assertNull(PageFit.width(w, h, PageFit.Area(0f, 500f, 1080f, 400f), margin))
        assertNull(PageFit.column(w, h, PageFit.Area(5f, 0f, 5f, 400f), 100f, margin))
    }
}
