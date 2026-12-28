package com.drawpaint.app.notes

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.BookExport
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.data.PageSpan
import com.drawpaint.app.data.PageWords
import com.drawpaint.app.data.PdfExport
import com.drawpaint.app.data.PrintSize
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.WordExport
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSpec
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExportTest {
    @Test fun pageRangesAreRead() {
        assertEquals(listOf(0, 1, 2, 4), PageSpan.parse("1-3, 5", 10))
        assertEquals(listOf(0, 1, 2, 4), PageSpan.parse("5;1 – 3", 10))
        assertEquals(listOf(7, 8, 9), PageSpan.parse("8-", 10))
        assertEquals(listOf(1, 2), PageSpan.parse("2 3 2", 3))
        listOf("", " ", ",", "0", "11", "3-1", "1-11", "a", "1-2-3", "-3", "99999999999").forEach { assertNull(it, PageSpan.parse(it, 10)) }
    }

    @Test fun pageRangesAreWritten() {
        assertEquals("1-3, 5", PageSpan.format(listOf(4, 0, 2, 1)))
        assertEquals("7", PageSpan.format(listOf(6)))
        assertEquals("", PageSpan.format(emptyList()))
        for (p in listOf(listOf(0), listOf(0, 2, 4), (0..9).toList())) assertEquals(p, PageSpan.parse(PageSpan.format(p), 10))
    }

    @Test fun imageNamesSortInPageOrder() {
        assertEquals("Buku - 03", BookExport.numbered("Buku", 2, 12))
        assertEquals("Buku - 3", BookExport.numbered("Buku", 2, 9))
    }

    @Test fun fileNamesKeepEveryLanguage() {
        assertEquals("Résumé 日本語 (2)", Exporter.safe("Résumé 日本語 (2)"))
        assertEquals("a_b_c_d", Exporter.safe("a/b:c*d"))
        assertEquals("Prima-Notes", Exporter.safe("..."))
        assertFalse(Exporter.safe("../../rahasia").startsWith("."))
        assertEquals(100, Exporter.safe("x".repeat(400)).length)
    }

    @Test fun originalSizeKeepsThePhysicalPaper() {
        val a4 = PdfExport.place(1654, 2339, 200, PrintSize.ORIGINAL)
        assertEquals(595, a4.w); assertEquals(842, a4.h)
        assertEquals(0f, a4.dx, 0f)
    }

    @Test fun otherSizesFitTheWholePageInTheMiddle() {
        val p = PdfExport.place(1000, 1000, 200, PrintSize.A4)
        assertEquals(595, p.w); assertEquals(842, p.h)
        assertEquals(p.kx, p.ky, 0f)
        assertEquals(595f, 1000 * p.kx, 0.01f)
        assertEquals((842 - 595) / 2f, p.dy, 0.01f)
        // Halaman mendatar mendapat lembar mendatar.
        val wide = PdfExport.place(2339, 1654, 200, PrintSize.A4)
        assertEquals(842, wide.w); assertEquals(595, wide.h)
    }

    // ---------------------------------------------------------------- Word

    private fun body(vararg lines: Pair<String, Para>) = RichText.plain(lines.joinToString("\n") { it.first }).copy(paras = lines.map { it.second })

    private fun docx(build: WordExport.() -> Unit): Map<String, Document> {
        val out = ByteArrayOutputStream()
        WordExport(out).apply(build).finish()
        val parts = HashMap<String, Document>()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            while (true) { val e = z.nextEntry ?: break; parts[e.name] = factory.newDocumentBuilder().parse(ByteArrayInputStream(z.readBytes())) }
        }
        return parts
    }

    private fun Document.all(tag: String): List<Element> = getElementsByTagNameNS("*", tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.w(name: String) = getAttributeNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main", name)

    @Test fun wordFileHasEveryPartItMentions() {
        val d = docx { heading("Halaman 1", false); paragraph("a < b & \"c\"\u0007") }
        assertTrue(d.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml", "word/numbering.xml", "word/_rels/document.xml.rels")))
        assertEquals(listOf("Halaman 1", "a < b & \"c\" "), d.getValue("word/document.xml").all("t").map { it.textContent })
        d.getValue("word/_rels/document.xml.rels").all("Relationship").forEach { assertTrue(it.getAttribute("Target"), "word/" + it.getAttribute("Target") in d.keys) }
    }

    @Test fun tablesBecomeWordTables() {
        fun cell(t: String) = TextSpec(RichText.plain(t), 40f, 0xFF000000.toInt(), wrap = 1f)
        val o = com.drawpaint.app.engine.PageObject(300f, 100f, shape = com.drawpaint.app.engine.ShapeSpec(com.drawpaint.app.engine.ShapeKind.TABLE, 0xFF000000.toInt(), 3f, rows = 2, cols = 2, wide = listOf(1f, 2f), head = true))
            .let { com.drawpaint.app.engine.Tables.put(it, 0, cell("Barang")) }.let { com.drawpaint.app.engine.Tables.put(it, 3, cell("dua\nbaris")) }
        val d = docx { table(o, 0.36f) }.getValue("word/document.xml")
        assertEquals(2, d.all("tr").size); assertEquals(4, d.all("tc").size)
        assertEquals(listOf(3213, 6425), d.all("gridCol").map { it.w("w").toInt() })
        // Word menolak sel tanpa paragraf.
        d.all("tc").forEach { c -> assertTrue(c.getElementsByTagNameNS("*", "p").length > 0) }
        assertEquals(listOf("Barang", "dua", "baris"), d.all("t").map { it.textContent })
        assertEquals("Barang\t\n\tdua baris", com.drawpaint.app.data.PageWords(listOf(com.drawpaint.app.data.PageWords.Grid(0f, o, 1f))).plain())
    }

    @Test fun eachNumberedListStartsAgainAtOne() {
        val n = Para(list = ListKind.NUMBER); val deep = n.copy(level = 1); val plain = Para()
        val spec = TextSpec(body("satu" to n, "satu a" to deep, "dua" to n, "jeda" to plain, "satu lagi" to n), 40f, 0xFF000000.toInt(), wrap = 500f)
        val d = docx { rich(spec, 0.36f); rich(spec, 0.36f) }
        val ids = d.getValue("word/document.xml").all("numId").map { it.w("val").toInt() }
        assertEquals(listOf(2, 2, 2, 3, 4, 4, 4, 5), ids)
        val known = d.getValue("word/numbering.xml").all("num").map { it.w("numId").toInt() }
        assertTrue(known.containsAll(ids))
    }

    @Test fun lettersKeepTheirStyleInWord() {
        val red = 0xFFFF0000.toInt()
        val t = RichText("tebal biasa", listOf(TextRun(5, CharStyle(bold = true, color = red)), TextRun(6, CharStyle())), listOf(Para()))
        val d = docx { rich(TextSpec(t, 50f, 0xFFFFFFFF.toInt(), font = "google:Tinos", wrap = 500f), 0.36f) }.getValue("word/document.xml")
        assertEquals(listOf("tebal", " biasa"), d.all("t").map { it.textContent })
        assertEquals(1, d.all("b").size)
        // Huruf putih dari kertas gelap ikut warna bawaan supaya terbaca di halaman putih.
        assertEquals(listOf("FF0000"), d.all("color").map { it.w("val") })
        assertEquals("36", d.all("sz")[0].w("val"))
        assertEquals("Times New Roman", d.all("rFonts")[0].w("ascii"))
    }

    @Test fun listsStayReadableAsPlainText() {
        val n = Para(list = ListKind.NUMBER)
        val t = body("satu" to n, "dua" to n, "butir" to Para(list = ListKind.BULLET, level = 1), "beli" to Para(list = ListKind.CHECK), "sudah" to Para(list = ListKind.DONE))
        assertEquals("1. satu\n2. dua\n  \u2022 butir\n\u2610 beli\n\u2611 sudah", PageWords.listed(t))
    }

    @Test fun drawnBracketsAndArrowsAreNotExportedAsWords() {
        val dir = Files.createTempDirectory("kata").toFile()
        try {
            val store = ArtworkStore(dir)
            val page = store.create("Halaman", 100, 200)
            fun line(text: String, top: Float) = TextLine(listOf(text), floatArrayOf(0f, top, 10f, top + 10f))
            assertEquals("cek pakai jari\n3 kali", PageWords.of(store, page, listOf(line("):", 10f), line("3 kali", 60f), line("\\", 30f), line("cek pakai jari", 20f), line("..", 90f))).plain())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- berkas buku

    @Test fun sharedBooksCarryNoPersonalNotes() {
        val o = JSONObject(Backup.impersonal("""{"name":"Resep","folder":"Pribadi","tags":["x"],"locked":true,"favorite":true,"schedule":[1],"exams":[2],"pages":["a"]}"""))
        assertEquals(setOf("name", "pages"), o.keys().asSequence().toSet())
    }

    @Test fun copiedBooksPointToTheirOwnPages() {
        val old = "11111111-2222-3333-4444-555555555555"; val fresh = "99999999-2222-3333-4444-555555555555"; val other = "77777777-2222-3333-4444-555555555555"
        val dir = Files.createTempDirectory("buku").toFile()
        try {
            dir.resolve("notebook.json").writeText("""{"pages":["$old","$other"]}""")
            dir.resolve("page.txt").writeText("nb_$old")
            dir.resolve("cloud.json").writeText("{}")
            dir.resolve("audio").mkdirs(); dir.resolve("audio/r.marks").writeText("1,$old,2\n")
            Backup.relink(dir, mapOf(old to fresh, "nb_$old" to "nb_$other"), copy = true)
            assertEquals("""{"pages":["$fresh","$other"]}""", dir.resolve("notebook.json").readText())
            assertEquals("nb_$other", dir.resolve("page.txt").readText())
            assertEquals("1,$fresh,2\n", dir.resolve("audio/r.marks").readText())
            assertFalse(dir.resolve("cloud.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun newIdsKeepTheirKind() {
        assertTrue(Backup.freshId("nb_11111111-2222-3333-4444-555555555555").matches(Regex("nb_[0-9a-f-]{36}")))
        assertTrue(Backup.freshId("11111111-2222-3333-4444-555555555555").matches(Regex("[0-9a-f-]{36}")))
    }

    @Test fun emptyPictureHasNoBounds() {
        val px = ByteArray(4 * 5 * 6)
        assertNull(PdfExport.bounds(px, 5, 6))
        px[(2 * 5 + 1) * 4 + 3] = 1; px[(4 * 5 + 3) * 4 + 3] = -1
        assertArrayEquals(intArrayOf(1, 2, 4, 5), PdfExport.bounds(px, 5, 6))
    }

    @Test fun aRotatedOrCroppedPdfPageLandsUprightAtItsCorner() {
        // Bidang tampil 400 x 500 mulai dari (30, 20); kotak 60 x 40 di 100 dari kirinya dan 50 dari bawahnya.
        fun at(rotation: Int) = PdfExport.moved(PdfExport.upright(30f, 20f, 400f, 500f, rotation), 130f, 70f, 190f, 110f)
        assertArrayEquals(floatArrayOf(100f, 50f, 160f, 90f), at(0), 1e-3f)
        assertArrayEquals("tepi kirinya jadi tepi atas", floatArrayOf(50f, 240f, 90f, 300f), at(90), 1e-3f)
        assertArrayEquals(floatArrayOf(240f, 410f, 300f, 450f), at(180), 1e-3f)
        assertArrayEquals("tepi kirinya jadi tepi bawah", floatArrayOf(410f, 100f, 450f, 160f), at(270), 1e-3f)
        for (r in listOf(0, 90, 180, 270)) {
            val whole = PdfExport.moved(PdfExport.upright(30f, 20f, 400f, 500f, r), 30f, 20f, 430f, 520f)
            assertArrayEquals("seluruh bidang mulai dari 0", if (r % 180 == 0) floatArrayOf(0f, 0f, 400f, 500f) else floatArrayOf(0f, 0f, 500f, 400f), whole, 1e-3f)
        }
    }
}
