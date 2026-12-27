package com.drawpaint.app.notes

import com.drawpaint.app.data.BuiltInPalettes
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.StrokeSample
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.ui.DocMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contoh goresan di kartu pena, palet bawaan, dan tanda di teks PDF. */
class PenSampleTest {
    private val w = 240
    private val h = 80
    private fun ink(b: BrushSettings, path: StrokeSample.Path = StrokeSample.Path.LOOPS) = StrokeSample.render(b, w, h, 2f, path)
    private fun FloatArray.area() = sum()

    @Test fun everyNotePenLeavesAVisibleSampleInsideItsCard() {
        for (b in BrushPresets.all.filter { it.id.startsWith("note_") } + BrushPresets.highlighter) {
            val a = ink(b, if (b.size > 15f) StrokeSample.Path.WAVE else StrokeSample.Path.LOOPS)
            assertTrue("${b.id} kosong", a.count { it > 0.3f } > 60)
            assertTrue("${b.id} di luar 0..1", a.all { it in 0f..1.0001f })
            val edge = (0 until w).flatMap { listOf(a[it], a[(h - 1) * w + it]) } + (0 until h).flatMap { listOf(a[it * w], a[it * w + w - 1]) }
            assertTrue("${b.id} terpotong tepi kartu", edge.all { it < 0.05f })
        }
    }

    @Test fun aThickerPenCoversMoreAndAFlatOneNeverGetsDarkerWhereItOverlaps() {
        val thin = ink(BrushPresets.notePen).area(); val thick = ink(BrushPresets.notePen.copy(size = BrushPresets.notePen.size * 2)).area()
        assertTrue(thick > thin * 1.5f)
        val marker = ink(BrushPresets.noteMarker.copy(size = 8f))
        assertEquals(BrushPresets.noteMarker.opacity, marker.max(), 0.01f)
    }

    @Test fun palettesAreCompleteAndOpaque() {
        val all = BuiltInPalettes.all
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        for (p in all) { assertEquals(p.name, 8, p.colors.toSet().size); assertTrue(p.name, p.colors.all { it ushr 24 == 0xFF }); assertEquals(p, BuiltInPalettes.byId(p.id)) }
    }

    // ---------------------------------------------------------------- tanda di teks PDF

    private val line = floatArrayOf(100f, 200f, 500f, 230f)
    private fun mark(x0: Float, x1: Float, y0: Float, y1: Float = y0, obj: PageObject? = null) =
        VectorStroke(BrushPresets.highlighter, FloatArray(Stroke.POINT_STRIDE * 2).also { it[0] = x0; it[1] = y0; it[Stroke.POINT_STRIDE] = x1; it[Stroke.POINT_STRIDE + 1] = y1 }, 1L, obj = obj)

    @Test fun underlineSitsBelowTheLettersAndStrikeThroughThem() {
        val under = DocMarks.lines(listOf(line), across = false, pxPerMm = 7.87f).single()
        val strike = DocMarks.lines(listOf(line), across = true, pxPerMm = 7.87f).single()
        assertEquals(100f, under[0], 0f); assertEquals(500f, under[2], 0f)
        assertTrue(under[1] > 222f && under[1] <= 230f)
        assertTrue(strike[1] in 212f..220f)
        assertTrue("tetap terlihat pada huruf kecil", DocMarks.lines(listOf(floatArrayOf(0f, 0f, 90f, 12f)), false, 7.87f).single()[4] >= 0.35f * 7.87f)
    }

    @Test fun marksFollowTextThatIsNotLevel() {
        val standing = listOf(floatArrayOf(200f, 100f, 230f, 500f))
        fun x(turn: Int, across: Boolean) = DocMarks.lines(standing, across, 7.87f, turn).single().also { assertEquals(it[0], it[2], 0f); assertEquals(400f, kotlin.math.abs(it[3] - it[1]), 0f) }[0]
        assertTrue("dibaca ke bawah: garis bawahnya di kiri", x(270, false) in 200f..206f)
        assertTrue("dibaca ke atas: garis bawahnya di kanan", x(90, false) in 224f..230f)
        assertTrue(x(270, true) in 210f..220f && x(90, true) in 210f..220f)
        val down = mark(215f, 215f, 120f, 480f)
        assertEquals(listOf(down), DocMarks.under(listOf(down, mark(260f, 260f, 120f, 480f)), standing))
    }

    @Test fun onlyMarksOnTheChosenTextAreRemoved() {
        val inside = mark(120f, 400f, 215f)
        val others = listOf(mark(120f, 400f, 260f), mark(400f, 1200f, 215f), mark(120f, 400f, 205f, 228f))
        assertEquals(listOf(inside), DocMarks.under(others + inside, listOf(line)))
    }
}
