package com.drawpaint.app.notes

import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.ClassSlot
import com.drawpaint.app.data.LoggedStroke
import com.drawpaint.app.data.MathInk
import com.drawpaint.app.ui.Tabs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MathInkTest {
    private val labels = HashMap<LoggedStroke, String>()

    /** Goresan garis lurus dari (x0, y0) ke (x1, y1); [label] = teks simbol (dipasang di goresan pertama simbol). */
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, label: String? = null): LoggedStroke {
        val pts = FloatArray(5 * 5)
        for (i in 0 until 5) {
            val t = i / 4f
            pts[i * 5] = x0 + (x1 - x0) * t; pts[i * 5 + 1] = y0 + (y1 - y0) * t; pts[i * 5 + 2] = 1f; pts[i * 5 + 4] = i * 10f
        }
        return LoggedStroke("Tinta", "pen", 0xFF000000.toInt(), 2f, false, pts).also { s -> label?.let { labels[s] = it } }
    }

    /** Simbol tinggi seukuran kotak: diagonal (tidak mendatar). */
    private fun glyph(l: Float, t: Float, r: Float, b: Float, label: String) = listOf(line(l, b, r, t, label))
    private fun cross(l: Float, t: Float, r: Float, b: Float, label: String) = listOf(line(l, t, r, b, label), line(l, b, r, t))
    private fun plus(l: Float, t: Float, r: Float, b: Float) = listOf(line(l, (t + b) / 2, r, (t + b) / 2, "+"), line((l + r) / 2, t, (l + r) / 2, b))

    /** Pengenal palsu: label simbol diurutkan dari kiri ke kanan. */
    private val fake: suspend (List<LoggedStroke>) -> String = { s -> s.sortedBy { it.bounds[0] }.mapNotNull { labels[it] }.joinToString("") }

    private fun run(strokes: List<LoggedStroke>) = runBlocking { MathInk.recognize(strokes, fake) }

    @Test fun superscriptAfterBaseSymbol() {
        val r = run(cross(0f, 10f, 10f, 30f, "x") + glyph(12f, 2f, 17f, 12f, "2") + plus(22f, 15f, 32f, 25f) + glyph(36f, 10f, 38f, 30f, "1"))
        assertEquals("x^2+1", r.latex)
        assertEquals("x²+1", r.plain)
        assertEquals(listOf(0f, 2f, 38f, 30f), r.bounds!!.toList())
    }

    @Test fun fractionBarSplitsNumeratorAndDenominator() {
        val strokes = glyph(5f, 0f, 15f, 10f, "a") + line(0f, 15f, 20f, 15.5f) + glyph(5f, 20f, 15f, 30f, "b") +
            listOf(line(25f, 12f, 35f, 12f, "="), line(25f, 18f, 35f, 18f)) + glyph(40f, 10f, 50f, 20f, "c")
        val r = run(strokes)
        assertEquals("\\frac{a}{b}=c", r.latex)
        assertEquals("a/b=c", r.plain)
    }

    @Test fun nestedScriptInsideFractionAndSubscript() {
        // (x² + 1) / 2
        val num = cross(2f, 10f, 12f, 30f, "x") + glyph(14f, 2f, 19f, 12f, "2") + plus(22f, 15f, 32f, 25f) + glyph(36f, 10f, 38f, 30f, "1")
        val r = run(num + line(0f, 36f, 40f, 36.5f) + glyph(15f, 42f, 25f, 62f, "2"))
        assertEquals("\\frac{x^2+1}{2}", r.latex)
        assertEquals("(x²+1)/2", r.plain)

        val sub = run(cross(0f, 10f, 10f, 30f, "x") + glyph(12f, 24f, 14f, 34f, "1"))
        assertEquals("x_1", sub.latex)
        assertEquals("x₁", sub.plain)
    }

    @Test fun minusAloneIsNotAFractionAndEmptyInputIsEmpty() {
        val r = run(glyph(0f, 0f, 10f, 20f, "5") + listOf(line(14f, 10f, 24f, 10f, "-")) + glyph(28f, 0f, 38f, 20f, "3"))
        assertEquals("5-3", r.latex)
        val empty = run(emptyList())
        assertEquals("", empty.latex)
        assertNull(empty.bounds)
    }

    @Test fun symbolsBecomeLatexCommands() {
        assertEquals("\\sqrt{x+1} \\times \\pi", MathInk.runLatex("√(x+1) × π"))
        assertEquals("\\sqrt{2} \\le \\alpha", MathInk.runLatex("√2 ≤ α"))
        assertEquals("a \\neq b", MathInk.runLatex("a  ≠ b"))
    }

    @Test fun tabsKeepOrderCapAndPickNeighbourOnClose() {
        var t = emptyList<String>()
        (1..10).forEach { t = Tabs.opened(t, "b$it") }
        assertEquals(Tabs.MAX, t.size)
        assertEquals("b3", t.first())
        assertEquals(t, Tabs.opened(t, "b5"))
        val (rest, next) = Tabs.closed(listOf("a", "b", "c"), "b", current = "b")
        assertEquals(listOf("a", "c"), rest); assertEquals("c", next)
        assertEquals(listOf("a", "b") to "b", Tabs.closed(listOf("a", "b", "c"), "c", current = "c"))
        assertEquals(listOf("b", "c") to null, Tabs.closed(listOf("a", "b", "c"), "a", current = "c"))
        assertEquals(emptyList<String>() to null, Tabs.closed(listOf("a"), "a", current = "a"))
    }

    @Test fun agendaListsTodaysUpcomingClassesInOrder() {
        val wed = ZonedDateTime.of(2026, 12, 23, 11, 0, 0, 0, ZoneId.of("Asia/Jakarta"))
        val books = listOf(
            "kalkulus" to listOf(ClassSlot(3, 13 * 60), ClassSlot(1, 8 * 60)),
            "fisika" to listOf(ClassSlot(3, 8 * 60), ClassSlot(3, 10 * 60)), // 08.00 sudah selesai, 10.00 baru mulai
        )
        assertEquals(listOf("fisika" to ClassSlot(3, 600), "kalkulus" to ClassSlot(3, 780)), ClassSchedule.agenda(books, wed))
        assertEquals(emptyList<Pair<String, ClassSlot>>(), ClassSchedule.agenda(books, wed.plusDays(1)))
    }
}
