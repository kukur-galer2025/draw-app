package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.alike
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.CompoundEdit
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.Edit
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PaperEdit
import com.drawpaint.app.engine.UndoManager
import com.drawpaint.app.engine.VectorEdit
import com.drawpaint.app.engine.grownTile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.YearMonth

class PagePaperTest {
    @get:Rule val tmp = TemporaryFolder()
    private val lined = PagePaper.Used(PaperSpec(pattern = PaperPattern.LINED), YearMonth.of(2026, 11))
    private val dots = PagePaper.Used(PaperSpec(pattern = PaperPattern.DOT, color = PaperColor.BLACK), YearMonth.of(2026, 12))
    private val own = PagePaper.Used(PaperSpec(), YearMonth.of(2026, 12), "tpl_1")

    @Test fun earlierPapersAreRememberedForUndo() {
        val dir = tmp.newFolder()
        assertTrue("halaman lama belum mencatat apa pun", PagePaper.noted(dir).isEmpty())
        PagePaper.note(dir, lined); PagePaper.note(dir, dots); PagePaper.note(dir, own)
        assertEquals(listOf(own, dots, lined), PagePaper.noted(dir))
        // Diurungkan: yang dipakai lagi pindah ke depan, tidak tercatat dua kali.
        PagePaper.note(dir, lined)
        assertEquals(listOf(lined, own, dots), PagePaper.noted(dir))
        repeat(20) { PagePaper.note(dir, lined.copy(paper = lined.paper.copy(gap = 5f + it))) }
        assertEquals("catatannya tidak tumbuh terus", 7, PagePaper.noted(dir).size)
    }

    @Test fun aDamagedNoteIsJustMissing() {
        val dir = tmp.newFolder()
        dir.resolve(PagePaper.FILE).writeText("{\"paper\":")
        assertTrue(PagePaper.noted(dir).isEmpty())
        PagePaper.note(dir, dots)
        assertEquals(listOf(dots), PagePaper.noted(dir))
    }

    @Test fun onlyTinyDifferencesCountAsTheSamePaper() {
        val a = IntArray(1000) { if (it % 100 < 4) 0xFFB0C4DE.toInt() else 0 }
        assertTrue(alike(a, a.copyOf()))
        assertTrue("pembulatan warna", alike(a, a.map { if (it == 0) 0x05000000 else 0xF0B8C8DA.toInt() }.toIntArray()))
        assertTrue("warna piksel yang nyaris bening tidak berarti", alike(intArrayOf(0x30FF0000), intArrayOf(0x300000FF)))
        val scribble = a.copyOf().also { for (i in 500 until 530) it[i] = 0xFF202020.toInt() }
        assertFalse("coretan kecil sudah cukup", alike(a, scribble))
        assertFalse(alike(a, IntArray(999)))
    }

    @Test fun theHighlighterIsDimmerOnDarkPaperAndOldPagesFollowOnce() {
        val dark = NotebookStore.looksOn(PaperColor.BLACK).getValue(NotebookStore.HIGHLIGHT_LAYER)
        val light = NotebookStore.looksOn(PaperColor.WHITE).getValue(NotebookStore.HIGHLIGHT_LAYER)
        assertEquals(BlendMode.SCREEN, dark.blend); assertEquals(BlendMode.MULTIPLY, light.blend)
        assertTrue("tinta putih di atasnya harus terbaca", dark.opacity <= light.opacity / 2)

        fun read(version: Int, blend: BlendMode, name: String = NotebookStore.HIGHLIGHT_LAYER): Float {
            val layer = LayerMeta("a", name, true, 0.85f, false, LayerType.VECTOR, blend)
            val page = ArtworkStore.metaJson(DocMeta("Halaman", 10, 10, -1, 0, 0, listOf(layer), null)).put("version", version)
            return ArtworkStore.parseMeta(page.toString()).layers.single().opacity
        }
        assertEquals("halaman gelap dari versi lama", dark.opacity, read(2, BlendMode.SCREEN))
        assertEquals("kepekatan pilihan sendiri di versi baru", 0.85f, read(3, BlendMode.SCREEN))
        assertEquals(0.85f, read(2, BlendMode.MULTIPLY)); assertEquals(0.85f, read(2, BlendMode.SCREEN, "Cahaya"))
    }

    @Test fun edgeTilesGrowToTheRightAndDown() {
        // Papan 3×2 menjadi 5×4: satu tile, isinya tetap di kiri atas. Baris disimpan dari bawah.
        val px = ByteArray(3 * 2 * 4) { (it / 4 + 1).toByte() }
        val next = grownTile(px, 0, 0, 3, 2, 5, 4)
        fun cell(b: ByteArray, w: Int, h: Int, x: Int, y: Int) = b[((h - 1 - y) * w + x) * 4].toInt()
        assertEquals(5 * 4 * 4, next.size)
        for (y in 0 until 2) for (x in 0 until 3) assertEquals(cell(px, 3, 2, x, y), cell(next, 5, 4, x, y))
        assertEquals(0, cell(next, 5, 4, 4, 0)); assertEquals(0, cell(next, 5, 4, 0, 3))
        assertEquals("topeng: bagian baru tetap terlihat", -1, cell(grownTile(px, 0, 0, 3, 2, 5, 4, -1), 5, 4, 4, 3))
        assertSame("tile di tengah tidak berubah", px, grownTile(px, 0, 0, 3, 2, 3, 2))
    }

    @Test fun undoStepsFollowAGrowingBoard() {
        val undo = UndoManager(releaseLayer = {})
        undo.push(VectorEdit("a", emptyList()))
        undo.push(CompoundEdit(listOf(PaperEdit(1, emptyMap()), VectorEdit("b", emptyList()))))
        undo.pushRedo(undo.popUndo()!!)
        assertTrue("juga yang sudah diurungkan, juga yang di dalam gabungan", undo.any { it is VectorEdit && it.layerId == "b" })
        assertFalse(undo.any { it is VectorEdit && it.layerId == "c" })
        val seen = ArrayList<Edit>()
        undo.rewrite { e -> seen.add(e); if (e is VectorEdit) VectorEdit("c", emptyList()) else e }
        assertEquals(2, seen.size)
        assertTrue(undo.any { it is VectorEdit && it.layerId == "c" })
        assertEquals("c", (undo.popUndo() as VectorEdit).layerId)
        assertTrue(undo.canRedo)
    }

    @Test fun usedPaperSurvivesTheFile() {
        for (u in listOf(lined, dots, own)) assertEquals(u, PagePaper.Used.fromJson(u.toJson()))
        assertArrayEquals(arrayOf("month", "paper"), lined.toJson().keys().asSequence().toList().sorted().toTypedArray())
    }

    @Test fun aReplacedPictureIsRecognisedUntilItIsUndone() {
        val store = ArtworkStore(tmp.newFolder())
        val dir = store.dir("p").apply { mkdirs() }
        val meta = DocMeta("Halaman", 1654, 2339, -1, 0, 0, listOf(LayerMeta("k", NotebookStore.PAPER_LAYER, true, 1f, true, LayerType.RASTER)), null)
        dir.resolve(ArtworkStore.META).writeText(ArtworkStore.metaJson(meta).toString())
        val tile = dir.resolve("layers/k/0_0.bin").apply { parentFile!!.mkdirs(); writeText("gambar") }
        dir.resolve(PdfText.FILE).writeText(PdfText.encode(listOf(TextLine(listOf("Teks PDF"), floatArrayOf(0f, 0f, 9f, 9f)))))
        PagePaper.noteReplaced(store, "p", dots)
        assertEquals("belum tersimpan: teksnya masih ada", 1, PdfText.load(dir).size)
        tile.writeText("titik")
        assertTrue("isi PDF-nya sudah tidak ada", PdfText.load(dir).isEmpty())
        // Diganti sekali lagi: yang diingat tetap isi aslinya.
        PagePaper.noteReplaced(store, "p", lined); PagePaper.note(dir, own)
        assertEquals(listOf(own, lined, dots), PagePaper.noted(dir))
        assertTrue(PdfText.load(dir).isEmpty())
        tile.writeText("gambar")
        assertEquals("diurungkan", 1, PdfText.load(dir).size)
    }

    @Test fun plainPaperTakesTheShapeOfThePageItCovers() {
        val book = PaperSpec.board().forPage(false)
        val a4 = book.covering(1654, 2339)
        assertEquals(PaperSize.A4, a4.size); assertEquals(200, a4.dpi)
        val lying = book.covering(2339, 1654)
        assertEquals(PaperSize.A4, lying.size); assertTrue(lying.landscape)
        for ((w, h) in listOf(2667 to 1500, 1700 to 2200, 4096 to 900, 640 to 480)) {
            val p = book.covering(w, h)
            assertEquals("$w x $h", w.toFloat() / h, p.widthMm / p.heightMm, 0.02f)
            assertEquals("$w x $h", w.toFloat(), p.widthPx.toFloat(), 2f)
        }
        assertEquals(PaperSize.LETTER, book.covering(1700, 2200).size)
    }
}
