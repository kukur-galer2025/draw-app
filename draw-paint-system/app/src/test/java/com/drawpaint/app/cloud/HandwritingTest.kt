package com.drawpaint.app.cloud

import com.drawpaint.app.data.InkLines
import com.drawpaint.app.data.LoggedStroke
import com.drawpaint.app.data.PageText
import com.drawpaint.app.data.StrokeLogReader
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.data.TextMatch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File

class HandwritingTest {

    /** Format sama dengan ArtworkStore.appendStrokes. */
    private fun writeLog(f: File, strokes: List<LoggedStroke>) {
        DataOutputStream(f.outputStream().buffered()).use { out ->
            for (s in strokes) {
                out.writeInt(0x44505354); out.writeUTF(s.layerId); out.writeUTF(s.brushId); out.writeInt(s.color)
                out.writeFloat(s.size); out.writeFloat(1f); out.writeBoolean(s.erase); out.writeInt(s.count)
                for (v in s.points) out.writeFloat(v)
            }
        }
    }

    /** Goresan lurus dari (x0,y0) ke (x1,y1). */
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 10, layer: String = "ink", erase: Boolean = false): LoggedStroke {
        val p = FloatArray(n * 5)
        for (i in 0 until n) {
            val t = i / (n - 1f)
            p[i * 5] = x0 + (x1 - x0) * t; p[i * 5 + 1] = y0 + (y1 - y0) * t; p[i * 5 + 2] = 0.5f; p[i * 5 + 4] = i * 10f
        }
        return LoggedStroke(layer, "note_pen", 0xFF000000.toInt(), 4f, erase, p)
    }

    /** "Huruf" setinggi 30 px di baris berpusat [cy], mulai x. */
    private fun letter(x: Float, cy: Float) = stroke(x, cy - 15f, x + 12f, cy + 15f)
    private fun dot(x: Float, cy: Float) = stroke(x + 6f, cy - 32f, x + 7f, cy - 31f, n = 2)

    @Test fun readsStrokeLog() {
        val f = File.createTempFile("strokes", ".bin")
        val a = stroke(0f, 0f, 10f, 10f); val b = stroke(5f, 5f, 50f, 60f, layer = "hl", erase = true)
        writeLog(f, listOf(a, b))
        val r = StrokeLogReader.read(f)
        assertEquals(2, r.size)
        assertEquals("ink", r[0].layerId); assertEquals(10, r[0].count); assertFalse(r[0].erase)
        assertEquals("hl", r[1].layerId); assertTrue(r[1].erase)
        assertEquals(50f, r[1].bounds[2], 0.001f)
        // File terpotong di tengah goresan: goresan utuh sebelumnya tetap terbaca.
        val bytes = f.readBytes()
        f.writeBytes(bytes.copyOf(bytes.size - 7))
        assertEquals(1, StrokeLogReader.read(f).size)
        f.delete()
        assertTrue(StrokeLogReader.read(File("tidak-ada.bin")).isEmpty())
    }

    @Test fun groupsLinesTopToBottom() {
        val strokes = ArrayList<LoggedStroke>()
        // Baris 2 ditulis dulu, lalu baris 1 (sisipan), lalu baris 3. Ada titik huruf i dan spasi antar kata.
        listOf(200f, 100f, 300f).forEach { cy ->
            var x = 50f
            repeat(2) { // dua kata
                repeat(5) { k -> strokes.add(letter(x, cy)); if (k == 2) strokes.add(dot(x, cy)); x += 16f }
                x += 60f
            }
        }
        val lines = InkLines.group(strokes)
        assertEquals(3, lines.size)
        // Urut atas ke bawah; pusat tiap baris dekat garis tulisnya (titik huruf i sedikit menarik ke atas).
        val centers = lines.map { (it.bounds[1] + it.bounds[3]) / 2f }
        listOf(100f, 200f, 300f).forEachIndexed { i, cy -> assertEquals(cy, centers[i], 12f) }
        lines.forEach { assertEquals(12, it.strokes.size) } // 10 huruf + 2 titik
    }

    @Test fun separatesFarColumns() {
        val left = (0 until 4).map { letter(50f + it * 16f, 100f) }
        val right = (0 until 4).map { letter(900f + it * 16f, 100f) }
        assertEquals(2, InkLines.group(left + right).size)
        assertTrue(InkLines.group(emptyList()).isEmpty())
    }

    @Test fun keepsWritingOrderInsideLine() {
        val a = letter(200f, 100f); val b = letter(50f, 100f) // ditulis kanan dulu (mis. koreksi)
        val l = InkLines.group(listOf(a, b)).single()
        assertTrue(l.strokes[0] === a && l.strokes[1] === b)
    }

    @Test fun matching() {
        assertEquals("turunan parsial", TextMatch.normalize("  Turunan   PARSIAL "))
        assertEquals("rumus energi", TextMatch.normalize("rumus énergi"))
        assertTrue(TextMatch.contains("integral lipat dua", "integral"))
        assertTrue(TextMatch.contains("integrai lipat dua", "integral")) // salah satu huruf
        assertTrue(TextMatch.contains("hasil turunan parsiaI", TextMatch.normalize("turunan parsial")))
        assertTrue(TextMatch.contains("termodinamika dasar", "termodinamka")) // kurang satu huruf
        assertFalse(TextMatch.contains("abd", "abc")) // kata pendek harus persis
        assertFalse(TextMatch.contains("biologi sel", "kimia"))
        assertFalse(TextMatch.contains("apa saja", ""))
    }

    @Test fun matchingUsesAllCandidates() {
        val page = PageText("s", listOf(
            TextLine(listOf("catatan kuliah"), floatArrayOf(0f, 0f, 10f, 10f)),
            TextLine(listOf("Hukum Ohm V = IR", "Hukum Ohm V=IR"), floatArrayOf(0f, 20f, 10f, 30f)),
            TextLine(listOf("rnatriks", "matriks"), floatArrayOf(0f, 40f, 10f, 50f)),
        ))
        fun found(q: String) = page.lines.indices.filter { TextMatch.matches(page.lines[it], q) }
        assertEquals(listOf(1), found("hukum ohm"))
        assertEquals(listOf(2), found("matriks"))
        assertEquals(emptyList<Int>(), found("vektor"))
    }

    @Test fun aSimilarWordIsToldApartFromTheSameWord() {
        fun line(vararg read: String) = TextLine(read.toList(), floatArrayOf(0f, 0f, 10f, 10f))
        val plant = line("monstero-ku", "monstera-ku")
        assertTrue(TextMatch.matches(plant, "stek"))
        assertFalse(TextMatch.exact(plant, "stek"))
        assertTrue("bacaan lainnya juga dihitung", TextMatch.exact(plant, "monstera"))
        assertTrue("urutan katanya bebas", TextMatch.exact(line("Memperbanyak dengan Stek"), "stek memperbanyak"))
    }

    @Test fun pageTextJsonRoundTrip() {
        val p = PageText("id:120:99", listOf(TextLine(listOf("halo", "hal0"), floatArrayOf(1f, 2f, 3f, 4f))))
        val back = PageText.fromJson(JSONObject(p.toJson().toString()))!!
        assertEquals("id:120:99", back.signature)
        assertEquals(listOf("halo", "hal0"), back.lines[0].candidates)
        assertEquals(4f, back.lines[0].bounds[3], 0f)
        assertEquals("halo", back.text)
        assertNull(PageText.fromJson(JSONObject().put("v", 2)))
    }
}
