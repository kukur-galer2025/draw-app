package com.drawpaint.app.notes

import com.drawpaint.app.data.PenTweak
import com.drawpaint.app.data.PenWidths
import com.drawpaint.app.data.QuickPen
import com.drawpaint.app.data.Tools
import com.drawpaint.app.data.pressureInfluence
import com.drawpaint.app.data.withPressure
import com.drawpaint.app.engine.BrushPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setelan alat yang tersimpan: susunan bar, tiga tebal per pena, dan sifat pena yang diubah pengguna. */
class ToolSettingsTest {
    // ---------------------------------------------------------------- susunan bar dari versi lama

    private val oldNote = listOf(
        "gallery", "pen", "pencil", "brushpen", "highlighter", "eraser", "color", "select", "shape", "text", "image", "stickers",
        "zoombox", "split", "tape", "cards", "record", "pages", "comments", "search", "totext", "export", "undo", "redo", "settings",
    )

    @Test fun untouchedOldToolbarGetsTheNewArrangement() {
        assertEquals(Tools.NOTE_DEFAULT, Tools.fromOld(oldNote, true))
        assertEquals(Tools.NOTE_DEFAULT, Tools.fromOld(null, true))
        assertEquals(Tools.DRAW_DEFAULT, Tools.fromOld(emptyList(), false))
        // Tombol yang dulu disisipkan aplikasi sendiri bukan pilihan pengguna.
        assertEquals(Tools.NOTE_DEFAULT, Tools.fromOld(oldNote - "comments" - "tape", true))
    }

    @Test fun ownArrangementKeepsItsOrderAndGainsTheNewTools() {
        val mine = listOf("gallery", "eraser", "pen", "select", "undo", "redo", "tidak-ada", "pen")
        assertEquals(listOf("eraser", "pen", "select", "insert", "laser", "hand"), Tools.fromOld(mine, true))
        assertEquals("impor menjadi sisipkan, bukan dobel", listOf("insert", "brush"), Tools.fromOld(listOf("import", "brush"), false))
        assertEquals("tanpa alat yang dikenal", Tools.DRAW_DEFAULT, Tools.fromOld(listOf("gallery", "settings"), false))
    }

    // ---------------------------------------------------------------- tiga tebal

    @Test fun everyNotePenHasThreeUsableWidths() {
        for (id in (BrushPresets.notePens + BrushPresets.highlighter).map { it.id } + QuickPen.ERASER) {
            val w = QuickPen.widths(id)
            assertEquals(id, QuickPen.SLOTS, w.size)
            assertEquals(id, w.sorted().distinct(), w)
            assertTrue(id, w.all { it in PenWidths.MIN..PenWidths.MAX })
        }
        assertTrue(QuickPen.isQuick(BrushPresets.highlighter.id))
        assertFalse(QuickPen.isQuick(BrushPresets.all.first().id))
    }

    @Test fun widthsSurviveSavingAndRejectNonsense() {
        val w = PenWidths(listOf(0.3f, 0.6f, 1f), 1)
        assertEquals(w, PenWidths.parse(w.toString()))
        assertEquals(PenWidths(listOf(0.3f, 0.6f, 1f), 2), w.use(9))
        assertEquals("hanya yang dipakai berubah", listOf(0.3f, 2.5f, 1f), w.set(2.5f).mm)
        assertEquals(PenWidths.MAX, w.set(500f).current)
        for (bad in listOf(null, "", "0.3,0.6|0", "0.3,0.6,1|3", "0.3,0.6,x|1", "0.3,0.6,99|1", "0.3,0.6,1")) assertNull("$bad", PenWidths.parse(bad))
    }

    /** Tebal yang dipilih pengguna di versi lama tetap dipakai setelah pembaruan. */
    @Test fun oldThicknessBecomesOneOfTheThree() {
        val d = listOf(0.3f, 0.6f, 1f)
        assertEquals("hampir sama dengan bawaan", PenWidths(d, 1), PenWidths.adopt(d, 0.62f))
        for (mm in listOf(0.1f, 0.45f, 0.8f, 2f, 10f)) {
            val w = PenWidths.adopt(d, mm)
            assertEquals(mm, w.current, 0.0001f)
            assertEquals(w.mm.sorted(), w.mm); assertEquals(3, w.mm.size)
        }
    }

    // ---------------------------------------------------------------- sifat pena

    @Test fun tweaksSurviveSavingAndOnlyChangeWhatWasSet() {
        for (t in listOf(PenTweak(), PenTweak(pressure = 0.4f), PenTweak(opacity = 0.7f), PenTweak(0f, 1f))) assertEquals(t, PenTweak.parse(t.toString()))
        assertEquals(PenTweak(), PenTweak.parse("9|-3")); assertEquals(PenTweak(), PenTweak.parse(null))
        val pen = BrushPresets.notePen
        assertEquals(pen, PenTweak().apply(pen))
        assertEquals(pen.copy(opacity = 0.5f), PenTweak(opacity = 0.5f).apply(pen))
    }

    @Test fun pressureStrengthReadsBackWhatWasSet() {
        for (b in BrushPresets.notePens) for (v in listOf(0f, 0.25f, 0.8f, 1f)) assertEquals("${b.id} $v", v, b.withPressure(v).pressureInfluence, 0.001f)
        assertFalse("nol = tebal tetap", BrushPresets.notePen.withPressure(0f).sizePressure)
    }

    // ---------------------------------------------------------------- warna cepat

    @Test fun quickColorsFollowThePaperAndThePalette() {
        val white = 0xFFFFFFFF.toInt()
        val pen = BrushPresets.notePen.id
        assertEquals("tinta mengikuti kertas gelap", white, QuickPen.colors(pen, white, emptyList()).first())
        assertEquals("palet pengguna didahulukan", listOf(1, 2), QuickPen.colors(pen, 0, listOf(1, 2)))
        val red = 0xFFE53935.toInt()
        assertEquals("tanpa warna dobel", 1, QuickPen.colors(pen, red, emptyList()).count { it == red })
        assertEquals("stabilo punya warnanya sendiri", BrushPresets.highlightColors, QuickPen.colors(BrushPresets.highlighter.id, white, listOf(1, 2)))
    }
}
