package com.drawpaint.app.notes

import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.PdfOutline
import com.drawpaint.app.data.Tape
import com.drawpaint.app.data.Tapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PdfOutlineTest {
    /** PDF sederhana: objek ditulis apa adanya, dengan tabel xref dan trailer. */
    private fun pdf(objects: Map<Int, String>, root: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        objects.toSortedMap().forEach { (n, body) -> out.write("$n 0 obj\n$body\nendobj\n".toByteArray(Charsets.ISO_8859_1)) }
        out.write("xref\n0 1\n0000000000 65535 f \ntrailer\n<< /Size ${objects.size + 1} /Root $root 0 R >>\nstartxref\n0\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        return out.toByteArray()
    }

    /** Tiga halaman di dua cabang pohon halaman (urutan: 10, 11, 12). */
    private val pagesTree = mapOf(
        2 to "<< /Type /Pages /Kids [3 0 R 12 0 R] /Count 3 >>",
        3 to "<< /Type /Pages /Parent 2 0 R /Kids [10 0 R 11 0 R] /Count 2 >>",
        10 to "<< /Type /Page /Parent 3 0 R /MediaBox [0 0 595 842] >>",
        11 to "<< /Type /Page /Parent 3 0 R /MediaBox [0 0 595 842] >>",
        12 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >>",
    )

    @Test fun readsNestedBookmarksWithDirectActionAndNamedDestinations() {
        val utf16 = "FEFF" + "Bab 2 – Turunan".map { "%04X".format(it.code) }.joinToString("")
        val bytes = pdf(pagesTree + mapOf(
            1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 20 0 R /Names << /Dests 30 0 R >> >>",
            20 to "<< /Type /Outlines /First 21 0 R /Last 23 0 R /Count 3 >>",
            21 to "<< /Title (Bab 1 \\(Limit\\)) /Parent 20 0 R /Next 23 0 R /First 22 0 R /Dest [10 0 R /XYZ 0 842 0] >>",
            22 to "<< /Title (1.1 Definisi) /Parent 21 0 R /A << /S /GoTo /D [11 0 R /Fit] >> >>",
            23 to "<< /Title <$utf16> /Parent 20 0 R /Prev 21 0 R /Dest (bab2) >>",
            30 to "<< /Kids [31 0 R] >>",
            31 to "<< /Names [(bab1) [10 0 R /Fit] (bab2) 32 0 R] /Limits [(bab1) (bab2)] >>",
            32 to "<< /D [12 0 R /Fit] >>",
        ))
        val items = PdfOutline.read(bytes)
        assertEquals(listOf(
            PdfOutline.Item("Bab 1 (Limit)", 0, 0),
            PdfOutline.Item("1.1 Definisi", 1, 1),
            PdfOutline.Item("Bab 2 – Turunan", 2, 0),
        ), items)
        assertEquals(
            listOf(OutlineEntry("p0", "Bab 1 (Limit)", 0), OutlineEntry("p1", "1.1 Definisi", 1), OutlineEntry("p2", "Bab 2 – Turunan", 0)),
            PdfOutline.toOutline(items, listOf("p0", "p1", "p2")),
        )
    }

    @Test fun readsObjectsInsideCompressedObjectStreams() {
        // Objek outline disimpan di object stream FlateDecode, seperti PDF dari Word/LibreOffice modern.
        val inner = listOf(
            20 to "<< /Type /Outlines /First 21 0 R >>",
            21 to "<< /Title (Pendahuluan) /Next 22 0 R /Dest [10 0 R /Fit] >>",
            22 to "<< /Title (Penutup) /Dest [12 0 R /Fit] >>",
        )
        val bodies = StringBuilder(); val header = StringBuilder()
        inner.forEach { (n, b) -> header.append("$n ${bodies.length} "); bodies.append(b).append('\n') }
        val raw = (header.toString() + bodies).toByteArray(Charsets.ISO_8859_1)
        val first = header.length
        val deflater = Deflater().apply { setInput(raw); finish() }
        val buf = ByteArray(4096); val n = deflater.deflate(buf)
        val compressed = String(buf, 0, n, Charsets.ISO_8859_1)
        val bytes = pdf(pagesTree + mapOf(
            1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 20 0 R >>",
            40 to "<< /Type /ObjStm /N 3 /First $first /Filter /FlateDecode /Length $n >>\nstream\n$compressed\nendstream",
        ))
        assertEquals(listOf(PdfOutline.Item("Pendahuluan", 0, 0), PdfOutline.Item("Penutup", 2, 0)), PdfOutline.read(bytes))
    }

    @Test fun laterRevisionWinsAndLoopsAndBrokenFilesAreSafe() {
        val base = pdf(pagesTree + mapOf(
            1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 20 0 R >>",
            20 to "<< /First 21 0 R >>",
            // Tautan /Next menunjuk diri sendiri: tidak boleh berputar selamanya.
            21 to "<< /Title (Lama) /Next 21 0 R /Dest [10 0 R /Fit] >>",
        ))
        val update = "21 0 obj\n<< /Title (Baru) /Dest [11 0 R /Fit] >>\nendobj\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals(listOf(PdfOutline.Item("Lama", 0, 0)), PdfOutline.read(base))
        assertEquals(listOf(PdfOutline.Item("Baru", 1, 0)), PdfOutline.read(base + update))

        assertEquals(emptyList<PdfOutline.Item>(), PdfOutline.read("bukan pdf".toByteArray()))
        assertEquals(emptyList<PdfOutline.Item>(), PdfOutline.read(base.copyOf(base.size / 2)))
        val encrypted = pdf(pagesTree + mapOf(1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 20 0 R >>", 20 to "<< /First 21 0 R >>",
            21 to "<< /Title (x) /Dest [10 0 R /Fit] >>")).let { String(it, Charsets.ISO_8859_1).replace("/Root 1 0 R", "/Root 1 0 R /Encrypt 99 0 R") }
        assertEquals(emptyList<PdfOutline.Item>(), PdfOutline.read(encrypted.toByteArray(Charsets.ISO_8859_1)))
    }

    @Test fun onePageKeepsOnlyItsFirstBookmarkAndOutOfRangeIsDropped() {
        val items = listOf(PdfOutline.Item("A", 0, 0), PdfOutline.Item("A.1", 0, 1), PdfOutline.Item("Jauh", 9, 0), PdfOutline.Item("Dalam", 1, 5))
        assertEquals(listOf(OutlineEntry("p0", "A", 0), OutlineEntry("p1", "Dalam", 1)), PdfOutline.toOutline(items, listOf("p0", "p1")))
    }

    @Test fun tapesRoundTripHitTopmostAndDropInvalid() {
        val a = Tapes.create("p1", floatArrayOf(100f, 80f, 10f, 20f), Tapes.COLORS[1])
        assertEquals(10f, a.l); assertEquals(20f, a.t); assertEquals(100f, a.r); assertEquals(80f, a.b)
        val b = Tapes.create("p1", floatArrayOf(50f, 50f, 150f, 150f), Tapes.COLORS[2])
        val c = Tapes.create("p2", floatArrayOf(0f, 0f, 500f, 500f), Tapes.COLORS[0])
        val all = listOf(a, b, c)
        assertEquals(all, Tapes.fromJson(Tapes.toJson(all)))
        assertEquals(b, Tapes.hit(all, "p1", 60f, 60f)) // tumpang tindih: yang terakhir dibuat
        assertEquals(a, Tapes.hit(all, "p1", 20f, 30f))
        assertNull(Tapes.hit(all, "p1", 400f, 400f))
        assertEquals(listOf(a, b), Tapes.on(all, "p1"))
        val junk = """[{"id":"x","page":"p","l":5,"t":5,"r":1,"b":9},{"page":"p","l":0,"t":0,"r":1,"b":1},"teks",
            {"id":"ok","page":"p","l":0,"t":0,"r":1,"b":1}]"""
        assertEquals(listOf(Tape("ok", "p", 0f, 0f, 1f, 1f, Tapes.COLORS[0])), Tapes.fromJson(junk))
        assertTrue(Tapes.fromJson("rusak").isEmpty())
    }
}
