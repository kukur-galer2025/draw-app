package com.drawpaint.app.notes

import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.TaskRow
import com.drawpaint.app.data.Tasks
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TasksTest {
    private fun body(vararg lines: Pair<String, ListKind>) = lines.joinToString("\n") { it.first }.let { t -> RichText(t, listOf(TextRun(t.length, CharStyle())), lines.map { Para(list = it.second) }) }
    private fun spec(b: RichText) = TextSpec(b, 30f, 0xFF000000.toInt(), wrap = 400f)
    private fun thing(o: PageObject, y: Float, seed: Long) = VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(0f, y, o.width, o.height)), seed, obj = o)

    private val list = PageObject(400f, 200f, text = spec(body("Belanja" to ListKind.NONE, "beli susu" to ListKind.CHECK, "${RichText.MARK}" to ListKind.CHECK, "bayar listrik" to ListKind.DONE)))

    @Test fun onlyWrittenCheckboxesAreCollectedFromTopToBottom() {
        val low = PageObject(400f, 50f, text = spec(body("paling bawah" to ListKind.CHECK)))
        val photo = PageObject(10f, 10f, image = "x")
        val rows = Tasks.rows("objek", listOf(thing(low, 900f, 2), thing(photo, 0f, 3), thing(list, 10f, 1)))
        assertEquals(listOf(TaskRow("objek", 1, -1, 1, "beli susu", false), TaskRow("objek", 1, -1, 3, "bayar listrik", true), TaskRow("objek", 2, -1, 0, "paling bawah", false)), rows)
    }

    @Test fun markingChangesOnlyThatLine() {
        val row = Tasks.rows("objek", listOf(thing(list, 0f, 1)))[0]
        val next = Tasks.marked(list, row, true)!!
        assertEquals(listOf(ListKind.NONE, ListKind.DONE, ListKind.CHECK, ListKind.DONE), next.text!!.body.paras.map { it.list })
        assertEquals(list.text!!.body.text, next.text!!.body.text)
        assertEquals(list, Tasks.marked(next, row, false))
    }

    @Test fun aLineEditedElsewhereIsLeftAlone() {
        val row = Tasks.rows("objek", listOf(thing(list, 0f, 1)))[0]
        assertNull(Tasks.marked(list, row.copy(text = "beli roti"), true))
        assertNull(Tasks.marked(list, row.copy(para = 0, text = "Belanja"), true))
        assertNull(Tasks.marked(list, row.copy(para = 9), true))
        assertNull(Tasks.marked(PageObject(5f, 5f, image = "x"), row, true))
    }

    @Test fun checkboxesInTablesCountToo() {
        val cells = listOf(null, spec(body("telepon bengkel" to ListKind.CHECK)), null, null)
        val table = PageObject(400f, 200f, shape = ShapeSpec(ShapeKind.TABLE, 0xFF000000.toInt(), 2f, rows = 2, cols = 2), cells = cells)
        val row = Tasks.rows("objek", listOf(thing(table, 0f, 7))).single()
        assertEquals(TaskRow("objek", 7, 1, 0, "telepon bengkel", false), row)
        assertEquals(ListKind.DONE, Tasks.marked(table, row, true)!!.cells[1]!!.body.paras[0].list)
    }

    @Test fun lockedBooksAreNotRead() {
        val a = Notebook("a", "A", PaperSpec(), listOf("p"), createdAt = 1, updatedAt = 1); val b = a.copy(id = "b", locked = true)
        assertEquals(listOf("a"), Tasks.open(listOf(a, b), emptyMap()).map { it.id })
    }
}
