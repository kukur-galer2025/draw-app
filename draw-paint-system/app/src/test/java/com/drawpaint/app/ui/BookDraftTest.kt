package com.drawpaint.app.ui

import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.CoverPattern
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pilihan di lembar "Buku baru": yang ditandai harus sama dengan yang dipratinjau dan yang dibuat. */
class BookDraftTest {
    private val draft = BookDraft("Catatan")

    @Test fun choosingAPatternDropsTheTemplateAndTheOldSpacing() {
        val own = PageTemplate("tpl_1", "Punyaku", PaperSpec(size = PaperSize.A5, pattern = PaperPattern.BLANK), 1)
        val picked = draft.copy(paper = draft.paper.copy(gap = 9f)).template(own)
        assertEquals(own.paper, picked.paper)
        val dots = picked.pattern(PaperPattern.DOT)
        assertNull(dots.template)
        assertEquals(PaperPattern.DOT, dots.paper.pattern)
        assertEquals("ukuran tetap", PaperSize.A5, dots.paper.size)
        assertEquals("jarak kembali ke bawaan polanya", 0f, draft.copy(paper = draft.paper.copy(gap = 9f)).pattern(PaperPattern.DOT).paper.gap, 0f)
    }

    @Test fun orientationSurvivesUnlessTheSizeHasNone() {
        val wide = draft.copy(paper = draft.paper.copy(landscape = true))
        assertTrue(wide.size(PaperSize.A5, 1600, 2560).paper.landscape)
        for (s in listOf(PaperSize.SQUARE, PaperSize.BOARD)) wide.size(s, 1600, 2560).let {
            assertFalse(s.name, it.paper.landscape); assertFalse(s.name, it.hasOrientation)
        }
    }

    @Test fun theBoardHasItsOwnResolutionAndA3IsNeverTooLarge() {
        val sharp = draft.copy(paper = draft.paper.copy(dpi = 300))
        assertEquals(PaperSize.BOARD_DPI, sharp.size(PaperSize.BOARD, 1600, 2560).paper.dpi)
        assertEquals("kembali dari papan", 200, sharp.size(PaperSize.BOARD, 1600, 2560).size(PaperSize.A4, 1600, 2560).paper.dpi)
        assertEquals(300, sharp.size(PaperSize.A5, 1600, 2560).paper.dpi)
        val a3 = sharp.size(PaperSize.A3, 1600, 2560)
        assertEquals(200, a3.paper.dpi); assertFalse(a3.canBeSharper)
        for (s in PaperSize.entries) draft.size(s, 1600, 2560).paper.let { assertTrue(s.name, maxOf(it.widthPx, it.heightPx) <= MAX_CANVAS) }
    }

    @Test fun ownSizeStartsFromThePaperThatWasChosen() {
        val own = draft.size(PaperSize.A5, 1600, 2560).size(PaperSize.CUSTOM, 1600, 2560).paper
        assertEquals(148f, own.widthMm, 0.01f); assertEquals(210f, own.heightMm, 0.01f)
        val screen = draft.size(PaperSize.TABLET, 1600, 2560).paper
        assertEquals("sebentuk layarnya", 2560f / 1600, screen.heightMm / screen.widthMm, 0.02f)
    }

    @Test fun theCoverFollowsTheNameUntilOneIsChosen() {
        assertEquals(Covers.auto("Catatan"), draft.shownCover)
        assertNotEquals(draft.shownCover, draft.copy(name = "Resep rumah").shownCover)
        val mine = Cover(0xFF123456.toInt(), CoverPattern.PLAIN)
        assertEquals(mine, draft.copy(cover = mine).copy(name = "Resep rumah").shownCover)
    }
}
