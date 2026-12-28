package com.drawpaint.app.notes

import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TablesTest {
    private val black = 0xFF000000.toInt()
    private fun words(s: String, bold: Boolean = false) = TextSpec(RichText.plain(s, style = CharStyle(bold = bold)), 20f, black, wrap = 1f)
    private fun table(rows: Int = 3, cols: Int = 2, head: Boolean = false) = PageObject(200f, 90f, shape = ShapeSpec(ShapeKind.TABLE, black, 2f, rows = rows, cols = cols, head = head))
    private fun filled(o: PageObject) = (0 until Tables.count(o)).fold(o) { t, i -> Tables.put(t, i, words("s$i")) }
    private fun texts(o: PageObject) = (0 until Tables.count(o)).map { Tables.text(o, it)?.body?.text }

    @Test fun cellsAreFoundWhereTheyAreDrawn() {
        val o = table().let { it.copy(shape = it.shape!!.copy(wide = listOf(1f, 3f), tall = listOf(1f, 1f, 4f))) }
        assertArrayEquals(floatArrayOf(50f, 30f, 200f, 90f), Tables.rect(o, 5), 0.01f)
        for (i in 0 until 6) { val r = Tables.rect(o, i); assertEquals(i, Tables.at(o, (r[0] + r[2]) / 2, (r[1] + r[3]) / 2)) }
        assertEquals(0, Tables.at(o, -50f, -50f)); assertEquals(5, Tables.at(o, 900f, 900f))
        // Perbandingan yang rusak tidak membuat tabelnya hilang.
        assertArrayEquals(floatArrayOf(0f, 100f, 200f), Tables.edges(listOf(1f, -2f), 2, 200f), 0.01f)
    }

    @Test fun rowsAndColumnsKeepTheOtherCells() {
        val o = filled(table())
        assertEquals(listOf("s0", "s1", null, null, "s2", "s3", "s4", "s5"), texts(Tables.insertRow(o, 1)))
        assertEquals(120f, Tables.insertRow(o, 1).height, 0.01f)
        assertEquals(listOf("s0", null, "s1", "s2", null, "s3", "s4", null, "s5"), texts(Tables.insertCol(o, 1)))
        assertEquals(200f, Tables.insertCol(o, 1).width, 0.01f)
        assertEquals(o, Tables.removeRow(Tables.insertRow(o, 3), 3).let { it.copy(height = o.height) })
        assertEquals(listOf("s1", "s3", "s5"), texts(Tables.removeCol(o, 0)))
        assertEquals(listOf("s0", "s1", "s4", "s5"), texts(Tables.removeRow(o, 1)))
        val one = table(1, 1)
        assertEquals(one, Tables.removeRow(one, 0)); assertEquals(one, Tables.removeCol(one, 0))
        assertEquals(Tables.MAX, Tables.insertRow(table(Tables.MAX, 2), 0).shape!!.rows)
    }

    @Test fun headerStaysOnTopAndBold() {
        val o = Tables.headed(filled(table()), true)
        fun bold(t: PageObject, i: Int) = Tables.text(t, i)!!.body.styleAt(0).bold
        assertTrue(bold(o, 0) && bold(o, 1)); assertFalse(bold(o, 2))
        assertEquals("s0", Tables.text(Tables.insertRow(o, 0), 0)!!.body.text)
        assertTrue(bold(Tables.removeRow(o, 0), 0))
        assertEquals(filled(table()), Tables.headed(o, false))
    }

    @Test fun rowsGrowForTheirWordsAndNeverShrink() {
        val o = table()
        assertTrue(o === Tables.fitted(o) { 10f })
        val f = Tables.fitted(o) { if (it == 2) 75f else 10f }
        assertEquals(135f, f.height, 0.01f)
        assertArrayEquals(floatArrayOf(0f, 30f, 105f, 135f), Tables.ys(f), 0.01f)
        assertTrue(f === Tables.fitted(f) { 5f })
    }

    @Test fun changingTheShapeKeepsTheWords() {
        val o = filled(table())
        val s = o.shape!!
        assertEquals(listOf("s0", "s1", "s2", "s3", "s4", "s5", null, null), texts(Tables.reshaped(o, s.copy(rows = 4))))
        assertEquals(90f, Tables.reshaped(table(), s.copy(rows = 4)).height, 0.01f)
        val away = Tables.reshaped(o, s.copy(kind = ShapeKind.ELLIPSE))
        assertTrue(Tables.words(away).isEmpty())
        assertEquals(o, Tables.reshaped(away, s))
        val box = PageObject(200f, 90f, text = words("isi"), shape = s.copy(kind = ShapeKind.RECT))
        val t = Tables.reshaped(box, s)
        assertEquals("isi", Tables.text(t, 0)!!.body.text); assertEquals(null, t.text)
    }

    @Test fun linesInsideCanBeDragged() {
        val o = table()
        assertEquals(Tables.COL + 1, Tables.divider(o, 102f, 15f, 8f, 8f))
        assertEquals(Tables.ROW + 2, Tables.divider(o, 40f, 58f, 8f, 8f))
        assertEquals(FrameMath.NONE, Tables.divider(o, 40f, 45f, 80f, 80f))
        val c = Tables.moved(o, Tables.COL + 1, 150f, 0f, 10f)
        assertArrayEquals(floatArrayOf(0f, 150f, 200f), Tables.xs(c), 0.01f)
        assertArrayEquals(floatArrayOf(0f, 190f, 200f), Tables.xs(Tables.moved(o, Tables.COL + 1, 999f, 0f, 10f)), 0.01f)
        val r = Tables.moved(o, Tables.ROW + 1, 0f, 50f, 10f)
        assertArrayEquals(floatArrayOf(0f, 50f, 80f, 110f), Tables.ys(r), 0.01f)
    }

    @Test fun jsonKeepsCellsAndOldTablesStillOpen() {
        val o = Tables.insertCol(Tables.put(Tables.put(table(head = true), 1, words("Harga", bold = true)), 4, words("Rp 10")), 2).let { Tables.moved(it, Tables.COL + 1, 30f, 0f, 5f) }
        assertEquals(o, ObjectCodec.fromJson(JSONObject(ObjectCodec.toJson(o).toString())))
        // Tabel dari versi lama: tulisannya di tengah tabel, sekarang di sel pertama.
        val old = ObjectCodec.fromJson(JSONObject("""{"w":200,"h":90,"t":{"s":"lama","z":20,"c":-1,"w":100},"q":{"k":"TABLE","c":-1,"l":2,"y":2,"x":2}}"""))
        assertEquals("lama", Tables.text(old, 0)!!.body.text)
        // Sel di luar tabel dan ukuran yang rusak diabaikan.
        val odd = ObjectCodec.fromJson(JSONObject("""{"w":200,"h":90,"k":[[99,{"s":"x"}],[-1,{"s":"y"}],"z"],"q":{"k":"TABLE","y":2,"x":2,"W":[1],"H":[0,1]}}"""))
        assertTrue(odd.cells.isEmpty() && odd.shape!!.wide.isEmpty() && odd.shape!!.tall.isEmpty())
    }

    @Test fun aFullTableFitsInOneRecord() {
        val style = { i: Int -> CharStyle(bold = i % 2 == 0, italic = true, color = black + i, marker = -i) }
        var o = table(Tables.MAX, Tables.MAX)
        for (i in 0 until 400) o = Tables.put(o, i, TextSpec((0 until 15).fold(RichText.plain("")) { t, k -> t.splice(k, 0, "\u6F22", style(k)) }, 20f, black, "google:Noto Sans", wrap = 1f))
        assertEquals(15, Tables.roomIn(o, 0))
        val line = ObjectCodec.line(VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(0f, 0f, 200f, 90f)), 7, obj = o))
        assertTrue("${line.toByteArray().size}", line.toByteArray().size <= 65_000)
        assertEquals(texts(o), texts(ObjectCodec.obj(JSONObject(line))!!))
    }

    @Test fun tappingInsideATableHitsIt() {
        val s = VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(10f, 10f, 200f, 90f)), 7, obj = table())
        assertTrue(s.hit(60f, 25f, 2f)); assertFalse(s.hit(300f, 25f, 2f))
        // Penghapus tetap hanya mengenai garisnya.
        assertFalse(s.onShape(60f, 25f, 2f, inside = false))
    }
}
