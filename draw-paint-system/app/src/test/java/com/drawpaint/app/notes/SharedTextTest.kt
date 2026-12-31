package com.drawpaint.app.notes

import com.drawpaint.app.data.PrintedText
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.TextPour
import com.drawpaint.app.engine.RichText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedTextTest {
    @Test fun titleStandsAboveTheLinkInBold() {
        val s = SharedText.of("https://contoh.id/a", "  Judul\n halaman ")!!
        assertEquals("Judul halaman", s.title)
        val b = s.body()
        assertEquals("Judul halaman\nhttps://contoh.id/a", b.text)
        assertTrue(b.styleAt(0).bold); assertFalse(b.styleAt(20).bold)
        assertEquals(2, b.paras.size); assertEquals(b.length, b.runs.sumOf { it.length })
    }

    @Test fun titleAlreadyInTheTextIsNotRepeated() {
        assertNull(SharedText.of("Resep sop\nhttps://contoh.id", "resep SOP")!!.title)
        assertNull(SharedText.of("  \n ", " "))
        assertEquals("cuma judul", SharedText.of(null, "cuma judul")!!.body().text)
    }

    @Test fun veryLongTextIsCutAndSaysSo() {
        val s = SharedText.of("a".repeat(SharedText.MAX + 5), null)!!
        assertTrue(s.cut); assertEquals(SharedText.MAX, s.text.length)
        assertFalse(SharedText.of("a\r\nb\u0000c", null)!!.cut); assertEquals("a\nbc", SharedText.of("a\r\nb\u0000c", null)!!.text)
    }

    @Test fun textFilesInOtherEncodingsAreRead() {
        assertEquals("héllo", SharedText.decode("héllo".toByteArray()))
        assertEquals("héllo", SharedText.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "héllo".toByteArray()))
        assertEquals("héllo", SharedText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "héllo".toByteArray(Charsets.UTF_16LE)))
        assertEquals("héllo", SharedText.decode("héllo".toByteArray(charset("windows-1252"))))
        // Terpotong di tengah satu huruf.
        assertEquals("hell", SharedText.decode("hellé".toByteArray().copyOf(5)))
        assertEquals("", SharedText.decode(ByteArray(0)))
    }

    /** Penata tiruan: sepuluh huruf per baris, tingginya sepuluh; enter mengakhiri baris. */
    private fun rows(b: RichText): List<TextPour.Row> {
        val out = ArrayList<TextPour.Row>(); var at = 0
        while (at < b.length || out.isEmpty()) {
            val nl = b.text.indexOf('\n', at)
            at = if (nl in at..at + 10) nl + 1 else minOf(b.length, at + 10)
            out += TextPour.Row(at, (out.size + 1) * 10f)
            if (at >= b.length) break
        }
        return out
    }

    @Test fun longTextFlowsOverSeveralPagesWithoutLosingWords() {
        val body = RichText.plain((0 until 40).joinToString("") { "baris %03d\n".format(it) })
        val parts = TextPour.split(body, { if (it == 0) 35f else 100f }, ::rows)
        assertEquals(3, parts[0].paras.size)
        assertEquals(body.text.split('\n').filter { it.isNotEmpty() }, parts.flatMap { it.text.split('\n') }.filter { it.isNotEmpty() })
        assertTrue(parts.all { it.paras.size == it.text.count { c -> c == '\n' } + 1 && it.runs.sumOf { r -> r.length } == it.length })
    }

    @Test fun noRoomHereMeansAnEmptyFirstPart() {
        val parts = TextPour.split(RichText.plain("halo dunia"), { if (it == 0) 0f else 100f }, ::rows)
        assertEquals(listOf("", "halo dunia"), parts.map { it.text })
        // Tempat yang terlalu sempit di halaman berikutnya tidak boleh berputar tanpa akhir.
        assertEquals("halo duniaraya", TextPour.split(RichText.plain("halo duniaraya"), { 1f }, ::rows).joinToString("") { it.text })
    }

    @Test fun oneBoxNeverHoldsMoreThanItsLimit() {
        val body = RichText.plain("x".repeat(RichText.MAX_LENGTH * 2 + 7))
        val parts = TextPour.split(body, { Float.MAX_VALUE }, ::rows)
        assertTrue(parts.all { it.length <= RichText.MAX_LENGTH }); assertEquals(body.length, parts.sumOf { it.length })
    }

    // ---------------------------------------------------------------- teks dari gambar

    private fun line(text: String, l: Float, t: Float, r: Float) = TextLine(listOf(text), floatArrayOf(l, t, r, t + 20f))

    @Test fun wrappedLinesBecomeOneParagraph() {
        val got = PrintedText.join(listOf(line("Fotosintesis adalah proses", 0f, 0f, 260f), line("tumbuhan membuat makanan", 0f, 28f, 250f), line("sendiri.", 0f, 56f, 80f)))
        assertEquals("Fotosintesis adalah proses tumbuhan membuat makanan sendiri.", got)
    }

    @Test fun shortLinesAndListsKeepTheirOwnLine() {
        val got = PrintedText.join(listOf(line("Pilih jawaban yang benar ya", 0f, 0f, 270f), line("A. kucing hitam yang lompat", 0f, 28f, 270f), line("B. anjing", 0f, 56f, 90f), line("Selesai", 0f, 84f, 70f)))
        assertEquals("Pilih jawaban yang benar ya\nA. kucing hitam yang lompat\nB. anjing\nSelesai", got)
    }

    @Test fun farApartBlocksAreSeparatedByABlankLine() {
        assertEquals("JUDUL\n\nisi", PrintedText.join(listOf(line("JUDUL", 0f, 0f, 50f), line("isi", 0f, 80f, 30f))))
        assertEquals("", PrintedText.join(emptyList()))
    }

    @Test fun hyphenAtTheEndOfALine() {
        assertEquals("Dia sedang membaca", PrintedText.join(listOf(line("Dia sedang mem-", 0f, 0f, 150f), line("baca", 0f, 28f, 40f))))
        assertEquals("Ada banyak buku-buku", PrintedText.join(listOf(line("Ada banyak buku-", 0f, 0f, 160f), line("buku", 0f, 28f, 40f))))
    }
}
