package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.ui.QuickPen
import com.drawpaint.app.ui.ToolIcons
import com.drawpaint.app.ui.ToolLayout
import com.drawpaint.app.ui.colorName
import com.drawpaint.app.ui.formatMm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorChromeTest {
    private val all = ToolLayout.groups().flatMap { it.second }.distinct() + listOf("undo", "redo")
    private val toolbar = listOf("pen", "pencil", "brushpen", "highlighter", "eraser", "color", "select", "shape", "text", "image")

    /** Apa pun lebar layarnya, setiap tombol yang tersedia muncul tepat satu kali. */
    @Test fun noToolIsLostOrShownTwice() {
        for (wide in listOf(true, false)) for (slots in 1..14) for (active in listOf(null, "pen", "select", "liquify")) {
            val s = ToolLayout.split(toolbar, all, wide, slots, active)
            val shown = s.top + s.tools + s.more.flatMap { it.second }
            assertEquals("wide=$wide slots=$slots active=$active", all.toSet(), shown.toSet())
            assertEquals("dobel: wide=$wide slots=$slots active=$active", shown.size, shown.toSet().size)
            assertTrue(s.tools.size <= slots)
        }
    }

    @Test fun activeToolIsVisibleAndNeverPushesOutTheEraser() {
        val s = ToolLayout.split(toolbar, all, wide = false, slots = 5, active = "select")
        assertEquals(listOf("pen", "pencil", "brushpen", "eraser", "select"), s.tools)
        // Alat sekali tekan (bukan alat gambar) tidak perlu tampil di rail.
        assertEquals(toolbar.take(5), ToolLayout.split(toolbar, all, false, 5, "text").tools)
    }

    @Test fun eraserIsVisibleOnTheSmallestPhone() {
        for (slots in 2..4) for (active in listOf("pen", "highlighter", "select"))
            assertTrue("$slots $active", "eraser" in ToolLayout.split(toolbar, all, false, slots, active).tools)
    }

    @Test fun moveSkipsHiddenButtonsAndStopsAtTheEnds() {
        val t = listOf("a", "x", "b", "c")
        assertEquals(listOf("x", "b", "a", "c"), ToolLayout.move(t, "a", 1, setOf("x")))
        assertEquals(t, ToolLayout.move(t, "a", -1, setOf("x")))
        assertEquals(t, ToolLayout.move(t, "c", 1, emptySet()))
        assertEquals(t, ToolLayout.move(t, "tidak ada", 1, emptySet()))
    }

    @Test fun everyToolHasAnIcon() {
        assertEquals(emptyList<String>(), (all + "gallery" + "pages" + "more").filter { it !in ToolIcons.ids })
    }

    @Test fun quickPenOffersWidthsAndColorsForEachNotePen() {
        for (b in BrushPresets.notePens + BrushPresets.highlighter) {
            assertTrue(QuickPen.isQuick(b.id))
            val w = QuickPen.widths(b.id)
            assertEquals(3, w.size); assertEquals(w.sorted(), w)
            w.forEachIndexed { i, mm -> assertEquals(i, QuickPen.selectedWidth(w, mm)) }
        }
        assertFalse(QuickPen.isQuick(BrushPresets.all.first().id))
        assertEquals(-1, QuickPen.selectedWidth(listOf(0.3f, 0.6f, 1f), 5f))
        // Warna tinta kertas selalu ada, tidak dobel; palet pengguna didahulukan.
        assertEquals(0xFFFFFFFF.toInt(), QuickPen.colors("notepen", 0xFFFFFFFF.toInt(), emptyList()).first())
        assertEquals(listOf(1, 2), QuickPen.colors("notepen", 0, listOf(1, 2)))
    }

    @Test fun colorsAndSizesAreReadable() {
        assertEquals(listOf("Hitam", "Biru", "Merah", "Hijau", "Oranye", "Ungu"),
            listOf(0xFF1B1B1F, 0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA).map { colorName(it.toInt()) })
        assertEquals("Putih", colorName(-1)); assertEquals("Abu-abu", colorName(0xFF808080.toInt()))
        assertEquals("0,6", formatMm(0.6f)); assertEquals("10", formatMm(10f))
    }

    @Test fun shelfToolsAppearOnlyWhenUseful() {
        fun books(n: Int, fav: Boolean = false) = List(n) { Notebook("$it", "B$it", PaperSpec(), listOf("p$it"), 1, 1, favorite = fav && it == 0) }
        assertFalse(Shelf.needsBar(books(2), ShelfFilter.All, ""))
        assertTrue(Shelf.needsBar(books(5), ShelfFilter.All, ""))
        assertTrue(Shelf.needsBar(books(1, fav = true), ShelfFilter.All, ""))
        assertTrue(Shelf.needsBar(books(1), ShelfFilter.All, "kal"))
    }
}
