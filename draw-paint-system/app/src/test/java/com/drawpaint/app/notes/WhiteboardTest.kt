package com.drawpaint.app.notes

import com.drawpaint.app.data.BrushCodec
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PaperTemplates
import com.drawpaint.app.engine.BoardFrame
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.PageFit
import com.drawpaint.app.engine.SheetLook
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.finePx
import com.drawpaint.app.ui.mapArea
import com.drawpaint.app.ui.pageRun
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteboardTest {
    private val board = PaperSpec.board()

    @Test fun ukuranPapanCocokDenganYangDikenaliKanvas() {
        assertEquals(BoardFrame.SIDE, board.widthPx); assertEquals(BoardFrame.SIDE, board.heightPx)
        assertTrue(board.size.open); assertEquals(0f, board.margin)
        assertEquals(board, PaperSpec.fromJson(JSONObject(board.toJson().toString())))
    }

    @Test fun satuBukuBisaBerisiHalamanDanPapan() {
        val book = PaperSpec(PaperSize.A5, landscape = true, pattern = PaperPattern.CORNELL, color = PaperColor.CREAM, dpi = 300)
        assertEquals(book, book.forPage(false))
        val b = book.forPage(true)
        // Tata letak siap isi tidak masuk akal di ruang 2,5 meter; warnanya tetap ikut bukunya.
        assertEquals(PaperSpec.board(PaperColor.CREAM, PaperPattern.DOT), b)
        assertEquals(PaperPattern.GRID, book.copy(pattern = PaperPattern.GRID).forPage(true).pattern)
        assertEquals(b, b.forPage(true))
        val page = b.forPage(false)
        assertEquals(PaperSize.A4, page.size); assertEquals(200, page.dpi); assertEquals(PaperColor.CREAM, page.color)
        assertEquals(1654, page.widthPx); assertEquals(2339, page.heightPx)
    }

    @Test fun papanMemutusHalamanBersambung() {
        val kinds = listOf(false, false, true, false, true, true)
        assertEquals(0..1, pageRun(kinds, 0)); assertEquals(0..1, pageRun(kinds, 1))
        assertEquals(2..2, pageRun(kinds, 2)); assertEquals(3..3, pageRun(kinds, 3)); assertEquals(5..5, pageRun(kinds, 5))
        assertEquals(0..3, pageRun(List(4) { false }, 2))
    }

    @Test fun bagianTerisiMemuatIsinyaDiManaPun() {
        val side = BoardFrame.SIDE
        val empty = BoardFrame.of(null)
        assertEquals(side / 2f, (empty[0] + empty[2]) / 2f, 1.5f); assertEquals(side / 2f, (empty[1] + empty[3]) / 2f, 1.5f)
        val contents = listOf(
            floatArrayOf(1600f, 1600f, 1601f, 1601f), floatArrayOf(0f, 0f, 40f, 20f), floatArrayOf(3190f, 3100f, 3200f, 3200f),
            floatArrayOf(100f, 1500f, 3100f, 1520f), floatArrayOf(1500f, 10f, 1510f, 3190f), floatArrayOf(0f, 0f, 3200f, 3200f), floatArrayOf(-50f, -50f, 3300f, 3300f),
            floatArrayOf(-61000f, -20f, -60000f, 300f), floatArrayOf(-60000f, -60000f, 60000f, 60000f),
        )
        for (c in contents) {
            val f = BoardFrame.of(c)
            assertTrue(f[0] <= c[0] && f[1] <= c[1] && f[2] >= c[2] && f[3] >= c[3])
            val ratio = (f[2] - f[0]) / (f[3] - f[1]).toFloat()
            assertTrue("$ratio", ratio in 0.68f..2.05f)
        }
        assertArrayEquals(floatArrayOf(1f, 2f, 9f, 8f), BoardFrame.join(floatArrayOf(3f, 2f, 9f, 4f), floatArrayOf(1f, 5f, 6f, 8f)), 0f)
    }

    @Test fun tepiPapanTidakPernahTerlihat() {
        assertEquals(-5f, PageFit.cover(5f, 200f, 0f, 100f)); assertEquals(20f, PageFit.cover(-200f, 80f, 0f, 100f))
        assertEquals(0f, PageFit.cover(-10f, 110f, 0f, 100f)); assertEquals(20f, PageFit.cover(0f, 60f, 0f, 100f))
    }

    @Test fun polaEksporTidakPernahTerlaluRapat() {
        assertEquals(10f, PaperTemplates.spread(10f, 1200f))
        for (side in listOf(4_500f, 30_000f, 130_000f)) {
            val g = PaperTemplates.spread(10f, side)
            assertTrue("$side: $g", side / g <= 240f && side / g > 100f)
            assertEquals(0f, (g / 10f) % 2f)
        }
        assertEquals(0f, PaperTemplates.spread(0f, 5000f))
    }

    @Test fun polaPapanDiLayarHanyaUntukKertasYangBisaDiulang() {
        assertEquals(SheetLook.Kind.DOT, board.look!!.kind)
        assertEquals(board.gapMm * board.pxPerMm, board.look!!.gap); assertEquals(0f, board.look!!.phase)
        assertEquals(PaperTemplates.FIRST_LINE * board.pxPerMm, PaperSpec.board(PaperColor.WHITE, PaperPattern.LINED).look!!.phase)
        assertNull(PaperSpec().look)
    }

    @Test fun petaMemuatLayarDanIsinya() {
        val a = mapArea(floatArrayOf(1000f, 1000f, 1400f, 1250f), floatArrayOf(1200f, 900f, 2000f, 1100f))
        assertTrue(a[0] <= 1000f && a[1] <= 900f && a[2] >= 2000f && a[3] >= 1250f)
        val far = mapArea(floatArrayOf(-9000f, -40f, -8000f, 600f), floatArrayOf(0f, 0f, 3200f, 3200f))
        assertTrue(far[0] <= -9000f && far[1] <= -40f && far[2] >= 3200f && far[3] >= 3200f)
    }

    @Test fun kuasPapanSebandingDenganHalamanBiasa() {
        assertEquals(1f, finePx(PaperSpec().pxPerMm)); assertEquals(1f, finePx(150f / 25.4f)); assertEquals(1f, finePx(0f))
        assertEquals(0.16f, finePx(board.pxPerMm), 0.001f)
        for (p in BrushPresets.all) {
            val size = 0.5f * PaperSpec().pxPerMm
            val page = p.copy(size = size)
            val open = page.movedTo(board.pxPerMm, 1f / OpenBoard.FINE)
            assertEquals(p.id, 0.16f, open.px, 0.001f)
            // Tebal dalam milimeter sama di keduanya, dan kembali seperti semula di halaman biasa.
            assertEquals(p.id, page.radiusFor(1f) / PaperSpec().pxPerMm, open.radiusFor(1f) / board.pxPerMm, 0.01f)
            val back = open.movedTo(PaperSpec().pxPerMm, OpenBoard.FINE)
            assertEquals(p.id, 1f, back.px); assertEquals(p.id, page.size, back.size, 0.01f); assertEquals(p.id, page.grainScale, back.grainScale, 0.001f)
            assertEquals(p.id, open.px, BrushCodec.fromJson(JSONObject(BrushCodec.toJson(open).toString())).px, 0.0001f)
        }
        assertFalse(BrushCodec.toJson(BrushPresets.notePen).has("px"))
    }

    @Test fun goresanPapanKeluarSepertiDiHalamanBiasa() {
        val pen = BrushPresets.notePen.copy(size = 0.5f * PaperSpec().pxPerMm).movedTo(board.pxPerMm, 1f / OpenBoard.FINE)
        val s = VectorStroke(pen, floatArrayOf(110f, 60f, 1f, 0f, 0f, 120f, 70f, 1f, 0f, 0f), 7)
        val out = OpenBoard.fine(s, 100f, 50f)
        assertEquals(10f * OpenBoard.FINE, out.points[0], 0.01f); assertEquals(10f * OpenBoard.FINE, out.points[1], 0.01f)
        assertEquals(1f, out.brush.px); assertEquals(0.5f * PaperSpec().pxPerMm, out.brush.size, 0.02f)
        assertNull(out.obj)
    }
}
