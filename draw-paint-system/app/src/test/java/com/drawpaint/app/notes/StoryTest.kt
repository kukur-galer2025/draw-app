package com.drawpaint.app.notes

import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Story
import com.drawpaint.app.data.StoryMaker
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rekaman 60 detik; jam tablet menunjuk 1.000.000 ms saat rekamannya dimulai. */
class StoryTest {
    private val brush = BrushPresets.all.first().copy(size = 4f)
    private val clock = 1_000_000L

    /** Garis mendatar yang mulai ditulis di detik [at] rekaman selama setengah detik. */
    private fun line(at: Double, x: Float, y: Float) =
        VectorStroke(brush, floatArrayOf(x, y, 1f, 0f, 0f, x + 20, y, 1f, 0f, 250f, x + 40, y, 1f, 0f, 500f), clock + (at * 1000).toLong())
    private fun mark(s: VectorStroke, page: String = "p1", clock: Long = this.clock) =
        AudioMark("r", s.seed + 500 - clock, page, s.points[0] - 2, s.points[1] - 2, s.points[10] + 2, s.points[1] + 2)
    private fun VectorStroke.moved(dx: Float, dy: Float) = VectorStroke(brush, FloatArray(points.size) { points[it] + if (it % 5 == 0) dx else if (it % 5 == 1) dy else 0f }, seed)

    @Test fun strokesInPlaceAreFoundByTheirBox() {
        val a = line(2.0, 10f, 10f); val b = line(5.0, 10f, 40f); val old = line(-900.0, 200f, 200f)
        val t = Story.times(listOf(old, b, a), listOf(mark(a), mark(b)), 60_000)
        assertEquals(2500L, t[a]); assertEquals(5500L, t[b]); assertNull("Ditulis jauh sebelum merekam", t[old])
    }

    @Test fun movedAndCutStrokesAreFoundByTheirClock() {
        val a = line(2.0, 10f, 10f); val b = line(5.0, 10f, 40f); val c = line(9.0, 10f, 80f)
        val moved = b.moved(300f, 120f)
        val piece = VectorStroke(brush, c.points.copyOfRange(0, 10), c.seed)
        val t = Story.times(listOf(a, moved, piece), listOf(a, b, c).map { mark(it) }, 60_000)
        assertEquals(5500L, t[moved]); assertEquals("Potongannya berhenti lebih awal", 9250L, t[piece])
    }

    @Test fun aPauseShiftsTheClockOnlyForWhatCameAfter() {
        // Dijeda 20 detik antara a dan b, jadi b ditandai 20 detik lebih awal daripada jam tablet.
        val a = line(2.0, 10f, 10f); val b = line(40.0, 10f, 40f); val near = line(41.0, 10f, 60f)
        val t = Story.times(listOf(a, b, near.moved(5f, 90f)), listOf(mark(a), mark(b, clock = clock + 20_000)), 60_000)
        assertEquals(listOf(2500L, 20_500L, 21_500L), t.values.sorted())
    }

    @Test fun wholeRecordingShowsPagesInTheOrderTheyWereWritten() {
        val a = line(3.0, 10f, 10f); val b = line(10.0, 10f, 10f); val c = line(20.0, 10f, 40f)
        val pages = mapOf("p1" to listOf(a, c), "p2" to listOf(b), "p3" to emptyList())
        val marks = listOf(mark(b, "p2"), mark(c), mark(a))
        val p = Story.spoken(marks, 60_000, null, listOf("p1", "p2", "p3"), pages::getValue)!!
        assertEquals(listOf("p1", "p2"), p.pages); assertEquals(60_000L, p.length); assertEquals(0L, p.from)
        assertEquals(listOf(3000L to 3500L, 10_000L to 10_500L, 20_000L to 20_500L), p.steps.map { it.start to it.end })
        assertEquals("Halaman dibalik sedikit sebelum goresannya", listOf(0L to 0, 9100L to 1, 19_100L to 0), p.show)
        // Halaman yang sudah dihapus dari buku tidak ikut.
        assertEquals(listOf("p1"), Story.spoken(marks, 60_000, null, listOf("p1"), pages::getValue)!!.pages)
        assertNull(Story.spoken(marks, 60_000, null, listOf("p3"), pages::getValue))
    }

    @Test fun onePageTakesOnlyItsPartOfTheVoice() {
        val a = line(3.0, 10f, 10f); val b = line(10.0, 10f, 10f); val c = line(12.0, 10f, 40f); val d = line(30.0, 10f, 40f)
        val pages = mapOf("p1" to listOf(a, d), "p2" to listOf(b, c))
        val marks = listOf(mark(a), mark(b, "p2"), mark(c, "p2"), mark(d))
        val p = Story.spoken(marks, 60_000, "p2", listOf("p1", "p2"), pages::getValue)!!
        assertEquals(8500L, p.from); assertEquals("Sampai penulisnya pindah halaman", 30_500L - 1500 - 8500, p.length)
        assertEquals(listOf(1500L to 2000L, 3500L to 4000L), p.steps.map { it.start to it.end }); assertEquals(listOf(0L to 0), p.show)
        // Halaman pertama dan terakhir ikut pembukaan dan penutup rekamannya.
        val whole = Story.spoken(marks, 60_000, "p1", listOf("p1", "p2"), pages::getValue)!!
        assertEquals(0L, whole.from); assertEquals(60_000L, whole.length)
    }

    @Test fun silentStoriesRunInWritingOrderAndStayShort() {
        val many = List(4000) { line(it.toDouble(), 10f + it % 30 * 50, 10f + it / 30 * 12) }
        val p = Story.silent(listOf("kosong", "p1", "p2")) { if (it == "p1") many else if (it == "p2") many.take(3) else emptyList() }!!
        assertEquals("Halaman tanpa tulisan dilewati", listOf("p1", "p2"), p.pages)
        assertEquals(4003, p.steps.size); assertTrue(p.steps.zipWithNext().all { (a, b) -> a.end <= b.start })
        assertTrue("${p.length}", p.length in 60_000..90_000); assertEquals(2, p.show.size)
        assertNull(Story.silent(listOf("kosong")) { emptyList() })
    }

    @Test fun numbersAreShort() = assertEquals(listOf("0", "12", "-0.3", "12.3", "-4"), listOf(0.04f, 12f, -0.31f, 12.26f, -4.02f).map(StoryMaker::tenth))

    @Test fun highlighterKeepsThePaperLinesUnderIt() {
        val white = 0xFFFFFFFF.toInt(); val yellow = 0xFFFFF0A0.toInt()
        assertEquals(0xFFFFF0A0.toInt() to true, StoryMaker.mix(listOf(intArrayOf(white, yellow), intArrayOf(white, yellow), intArrayOf(0xFFCCCCCC.toInt(), 0xFFCCC080.toInt()))))
        // Di kertas gelap warnanya menjadi lebih terang, jadi tidak bisa dikalikan.
        assertEquals(0xFF605020.toInt() to false, StoryMaker.mix(listOf(intArrayOf(0xFF101114.toInt(), 0xFF605020.toInt()))))
    }
}
