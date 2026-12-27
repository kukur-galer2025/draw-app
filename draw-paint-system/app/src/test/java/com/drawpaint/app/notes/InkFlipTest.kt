package com.drawpaint.app.notes

import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.InkFlip
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InkFlipTest {
    private val toDark = PaperColor.WHITE.flipTo(PaperColor.BLACK)!!
    private val toLight = PaperColor.BLACK.flipTo(PaperColor.WHITE)!!
    private fun rgb(v: Int) = v or (0xFF shl 24)
    private fun contrast(ink: Int, paper: PaperColor) = InkFlip.contrast(ink, paper.argb)

    @Test fun onlyNeededBetweenLightAndDarkPaper() {
        assertNull(PaperColor.WHITE.flipTo(PaperColor.CREAM))
        assertNull(PaperColor.BLACK.flipTo(PaperColor.BLACK))
        assertNull(PaperColor.BLACK.flipTo(PaperColor.custom(rgb(0x102030))))
    }

    @Test fun defaultInkBecomesTheDefaultInkOfTheNewPaperAndBack() {
        assertEquals(PaperColor.BLACK.ink, toDark.color(PaperColor.WHITE.ink))
        assertEquals(PaperColor.WHITE.ink, toLight.color(PaperColor.BLACK.ink))
        assertEquals("tetap setransparan semula", (0x80 shl 24) or (PaperColor.BLACK.ink and 0xFFFFFF), toDark.color((0x80 shl 24) or (PaperColor.WHITE.ink and 0xFFFFFF)))
    }

    @Test fun inkThatIsStillReadableStaysTheSame() {
        for (c in listOf(0x1E88E5, 0xE53935, 0x43A047, 0xFB8C00)) {
            assertEquals(Integer.toHexString(c), rgb(c), toDark.color(rgb(c)))
            assertEquals(Integer.toHexString(c), rgb(c), toLight.color(rgb(c)))
        }
        assertEquals(0, toDark.color(0))
    }

    @Test fun inkThatWouldDisappearKeepsItsHue() {
        for (c in listOf(0x000000, 0x1A237E, 0x8E24AA, 0x4E342E, 0x5856D6)) {
            val next = toDark.color(rgb(c))
            assertNotEquals(rgb(c), next)
            assertTrue("${Integer.toHexString(c)} → ${Integer.toHexString(next)}", contrast(next, PaperColor.BLACK) >= 3.9f)
        }
        val navy = toDark.color(rgb(0x1A237E))
        assertTrue("tetap biru", (navy and 255) > (navy shr 16 and 255) && (navy and 255) > (navy shr 8 and 255))
        val yellow = toLight.color(rgb(0xFFEB3B))
        assertTrue(contrast(yellow, PaperColor.WHITE) >= 3.9f)
        assertTrue("tetap kuning tua", (yellow shr 16 and 255) > 2 * (yellow and 255) && (yellow shr 8 and 255) > 2 * (yellow and 255))
    }

    @Test fun inkThatWasMeantToBeFaintIsLeftAlone() {
        assertEquals("abu nyaris hitam di kertas gelap", rgb(0x202024), toLight.color(rgb(0x202024)))
        assertEquals("putih di kertas putih memang tidak terlihat", rgb(0xFEFEFE), toDark.color(rgb(0xFEFEFE)))
    }

    /** Benda disimpan sebagai empat titik sudutnya. */
    private val corners = floatArrayOf(0f, 0f, 9f, 0f, 9f, 9f, 0f, 9f).let { c -> FloatArray(20) { if (it % 5 < 2) c[it / 5 * 2 + it % 5] else 1f } }
    private fun stroke(color: Int, obj: PageObject? = null) = VectorStroke(BrushPresets.notePen.copy(color = color), corners, 1L, false, obj)

    @Test fun strokesKeepEverythingButTheirColor() {
        val s = stroke(PaperColor.WHITE.ink)
        val next = toDark.stroke(s)
        assertEquals(PaperColor.BLACK.ink, next.brush.color)
        assertSame(s.points, next.points)
        assertEquals(s.seed, next.seed)
        val red = stroke(rgb(0xE53935))
        assertSame("tidak berubah = goresan yang sama", red, toDark.stroke(red))
    }

    private fun words(fill: Int, vararg runs: TextRun) = PageObject(100f, 40f, text = TextSpec(RichText("halo dunia", runs.toList(), listOf(Para())), size = 20f, color = PaperColor.WHITE.ink, wrap = 100f, fill = fill))

    @Test fun textIsReadAgainstItsOwnBackground() {
        val plain = toDark.stroke(stroke(0, words(0, TextRun(4, CharStyle(color = rgb(0x1A237E))), TextRun(6, CharStyle(marker = rgb(0xFFEB3B)))))).obj!!.text!!
        assertEquals(PaperColor.BLACK.ink, plain.color)
        assertEquals(toDark.color(rgb(0x1A237E)), plain.body.runs[0].style.color)
        assertEquals("huruf di atas stabilo tetap gelap", PaperColor.WHITE.ink, plain.body.runs[1].style.color)
        val boxed = stroke(0, words(rgb(0xFFF59D)))
        assertSame("tulisan di kotak kuning tetap terbaca", boxed, toDark.stroke(boxed))
    }

    @Test fun shapesFollowUnlessTheyAreFilled() {
        fun shape(fill: Int) = stroke(0, PageObject(50f, 50f, shape = ShapeSpec(ShapeKind.RECT, PaperColor.WHITE.ink, 3f, fill)))
        assertEquals(PaperColor.BLACK.ink, toDark.stroke(shape(0)).obj!!.shape!!.color)
        val filled = shape(rgb(0xFFFFFF))
        assertSame(filled, toDark.stroke(filled))
    }

    @Test fun savedPixelsChangeWithoutLosingTheirSoftEdges() {
        val a = 128; val ink = PaperColor.WHITE.ink
        fun px(c: Int, alpha: Int) = byteArrayOf(((c shr 16 and 255) * alpha / 255).toByte(), ((c shr 8 and 255) * alpha / 255).toByte(), ((c and 255) * alpha / 255).toByte(), alpha.toByte())
        val tile = px(ink, 255) + px(ink, a) + px(0xE53935, 255) + byteArrayOf(0, 0, 0, 0)
        assertTrue(toDark.pixels(tile))
        val white = PaperColor.BLACK.ink
        fun at(i: Int) = IntArray(4) { tile[i * 4 + it].toInt() and 255 }
        assertEquals(255, at(0)[3]); assertTrue(at(0).take(3).all { it >= 235 })
        assertEquals("tepi halus tetap halus", a, at(1)[3])
        assertTrue(at(1).take(3).zip(listOf(white shr 16 and 255, white shr 8 and 255, white and 255)).all { (v, w) -> kotlin.math.abs(v - w * a / 255) <= 8 })
        assertArrayEquals(intArrayOf(0xE5, 0x39, 0x35, 255), at(2))
        assertArrayEquals(IntArray(4), at(3))
        assertFalse("tidak ada lagi yang perlu diganti", toDark.pixels(px(0xE53935, 255)))
    }

    @Test fun photosPaintingsAndHighlighterAreNotInk() {
        assertTrue(NotebookStore.holdsInk(NotebookStore.INK_LAYER, LayerType.VECTOR))
        assertTrue(NotebookStore.holdsInk("Objek", LayerType.OBJECT))
        assertTrue("halaman lama", NotebookStore.holdsInk(NotebookStore.INK_LAYER, LayerType.RASTER))
        assertFalse(NotebookStore.holdsInk(NotebookStore.HIGHLIGHT_LAYER, LayerType.VECTOR))
        assertFalse(NotebookStore.holdsInk(NotebookStore.PAPER_LAYER, LayerType.RASTER))
        assertFalse(NotebookStore.holdsInk("Lukisan", LayerType.RASTER))
        assertFalse(NotebookStore.holdsInk("Gambar", LayerType.IMAGE))
    }
}
