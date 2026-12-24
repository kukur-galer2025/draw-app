package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.ui.FitRect
import com.drawpaint.app.ui.LASER_FADE_MS
import com.drawpaint.app.ui.SideRef
import com.drawpaint.app.ui.SplitView
import com.drawpaint.app.ui.laserAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SplitAndProjectorTest {
    private fun book(pages: Int) = Notebook("b", "Kalkulus", PaperSpec(), (1..pages).map { "p$it" }, 0L, 0L)

    @Test fun sidePageStartsAtThePreviousPage() {
        assertEquals(SideRef("b", 2), SplitView.initial(book(5), 3))
        assertEquals(SideRef("b", 1), SplitView.initial(book(5), 0))
        assertEquals(SideRef("b", 0), SplitView.initial(book(1), 0))
    }

    @Test fun swappingOpensTheSidePageAndKeepsTheOldOneAside() {
        assertEquals(2 to SideRef("b", 5), SplitView.swap(SideRef("b", 2), "b", 5))
        assertNull(SplitView.swap(SideRef("lain", 2), "b", 5)) // buku lain tidak bisa ditukar
        assertNull(SplitView.swap(SideRef("b", 5), "b", 5))
    }

    @Test fun sidePageIsRenderedAtMostTwiceThePaneAndNeverUpscaled() {
        assertEquals(0.5f, SplitView.renderScale(2000, 2800, 500, 1400), 0.001f) // pas lebar: 0,25 × 2
        assertEquals(1f, SplitView.renderScale(800, 1000, 1200, 1600), 0.001f)
        assertEquals(1f, SplitView.renderScale(0, 0, 100, 100), 0.001f)
    }

    @Test fun laserUsesPageCoordinatesSoBothScreensMatch() {
        // Halaman A4 (1000×1414) di tablet 2000×1200 dan proyektor 1920×1080: titik yang sama di halaman.
        val tablet = FitRect.of(1000, 1414, 2000f, 1200f)
        val projector = FitRect.of(1000, 1414, 1920f, 1080f)
        assertEquals(0f, tablet.top, 0.01f)
        assertEquals((2000f - tablet.width) / 2f, tablet.left, 0.01f)
        val p = tablet.toPage(tablet.left + tablet.width * 0.25f, tablet.height * 0.75f)
        assertEquals(0.25f, p[0], 0.001f); assertEquals(0.75f, p[1], 0.001f)
        val q = projector.fromPage(p[0], p[1])
        assertEquals(projector.left + projector.width * 0.25f, q[0], 0.01f)
        assertEquals(projector.height * 0.75f, q[1], 0.01f)
    }

    @Test fun laserFades() {
        assertEquals(1f, laserAlpha(1000L, 1000L), 0.001f)
        assertEquals(0.5f, laserAlpha(1000L + LASER_FADE_MS / 2, 1000L), 0.01f)
        assertEquals(0f, laserAlpha(1000L + LASER_FADE_MS * 2, 1000L), 0.001f)
    }
}
