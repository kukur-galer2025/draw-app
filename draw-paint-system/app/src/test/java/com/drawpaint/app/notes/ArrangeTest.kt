package com.drawpaint.app.notes

import com.drawpaint.app.engine.Align
import com.drawpaint.app.engine.Arrange
import com.drawpaint.app.engine.Elbow
import com.drawpaint.app.engine.GraphTidy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArrangeTest {
    private fun box(x: Int, y: Int, w: Int = 100, h: Int = 50) = floatArrayOf(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
    private fun moved(b: List<FloatArray>, how: Align, grow: Boolean = false) =
        Arrange.shifts(b, how, 10f, grow).mapIndexed { i, d -> floatArrayOf(b[i][0] + d[0], b[i][1] + d[1], b[i][2] + d[0], b[i][3] + d[1]) }
    private fun hits(a: FloatArray, b: FloatArray) = a[0] < b[2] - 0.5f && b[0] < a[2] - 0.5f && a[1] < b[3] - 0.5f && b[1] < a[3] - 0.5f
    private fun cx(b: FloatArray) = (b[0] + b[2]) / 2
    private fun cy(b: FloatArray) = (b[1] + b[3]) / 2

    @Test fun meratakanKeTepiDanTengah() {
        val b = listOf(box(0, 0), box(40, 200, 60, 30), box(300, 90, 200, 80))
        assertTrue(moved(b, Align.LEFT).all { it[0] == 0f })
        assertTrue(moved(b, Align.RIGHT).all { it[2] == 500f })
        assertTrue(moved(b, Align.CENTER).all { cx(it) == 250f })
        assertTrue(moved(b, Align.TOP).all { it[1] == 0f })
        assertTrue(moved(b, Align.BOTTOM).all { it[3] == 230f })
        assertTrue(moved(b, Align.MIDDLE).all { cy(it) == 115f })
        // Sumbu lainnya tidak berubah.
        moved(b, Align.LEFT).forEachIndexed { i, m -> assertEquals(b[i][1], m[1], 0f) }
    }

    @Test fun membagiJarakSamaRataTanpaMemindahkanUjungnya() {
        val b = listOf(box(500, 0), box(0, 0), box(130, 40, 60), box(300, 10))
        val m = moved(b, Align.ACROSS)
        assertEquals(500f, m[0][0], 0.01f); assertEquals(0f, m[1][0], 0.01f)
        val s = m.sortedBy { it[0] }
        val gaps = s.zipWithNext { a, c -> c[0] - a[2] }
        gaps.forEach { assertEquals(gaps[0], it, 0.01f) }
        // Dua benda tidak punya jarak yang bisa dibagi.
        assertTrue(Arrange.shifts(b.take(2), Align.DOWN).all { it[0] == 0f && it[1] == 0f })
    }

    @Test fun yangBertumpukanMelebarHanyaBilaBoleh() {
        val b = listOf(box(0, 0), box(20, 0), box(40, 0))
        val wide = moved(b, Align.ACROSS, grow = true).sortedBy { it[0] }
        wide.zipWithNext { a, c -> assertEquals(10f, c[0] - a[2], 0.01f) }
        assertEquals(70f, (wide.first()[0] + wide.last()[2]) / 2, 0.01f)
        assertEquals(0f, moved(b, Align.ACROSS).minOf { it[0] }, 0.01f)
    }

    private fun clean(p: GraphTidy.Plan) {
        for (i in p.boxes.indices) for (j in 0 until i) assertTrue("$i menimpa $j", !hits(p.boxes[i], p.boxes[j]))
        assertTrue(p.boxes.all { b -> b.all { it.isFinite() } })
    }

    @Test fun alurBerantakanMenjadiBarisMengikutiPanah() {
        val b = listOf(box(300, 400), box(0, 0), box(500, 90), box(120, 60), box(20, 500))
        // 1 -> 3 -> (0, 2) -> 4
        val e = listOf(GraphTidy.Edge(1, 3), GraphTidy.Edge(3, 0), GraphTidy.Edge(3, 2), GraphTidy.Edge(0, 4), GraphTidy.Edge(2, 4))
        val p = GraphTidy.arrange(b, e, 40f)
        clean(p)
        for (l in e) { assertTrue(p.boxes[l.a][3] < p.boxes[l.b][1]) }
        assertTrue(p.ways.all { it!!.out == Elbow.DOWN && it.into == Elbow.UP && it.lane == null })
        assertEquals(cy(p.boxes[0]), cy(p.boxes[2]), 0.01f)
        assertEquals(cx(p.boxes[1]), cx(p.boxes[3]), 0.5f)
        assertEquals(cx(p.boxes[3]), (cx(p.boxes[0]) + cx(p.boxes[2])) / 2, 0.5f)
        // Tetap di tempatnya semula, dan ukurannya tidak berubah.
        assertEquals(300f, (p.boxes.minOf { it[0] } + p.boxes.maxOf { it[2] }) / 2, 1f)
        p.boxes.forEach { assertEquals(100f, it[2] - it[0], 0.01f) }
        // Dirapikan sekali lagi tidak mengubah apa-apa.
        val again = GraphTidy.arrange(p.boxes, e, 40f)
        again.boxes.forEachIndexed { i, s -> assertEquals(p.boxes[i][0], s[0], 1f); assertEquals(p.boxes[i][1], s[1], 1f) }
    }

    @Test fun panahKembaliLewatJalurDiPinggir() {
        val b = listOf(box(0, 0), box(10, 100), box(0, 200))
        val p = GraphTidy.arrange(b, listOf(GraphTidy.Edge(0, 1), GraphTidy.Edge(1, 2), GraphTidy.Edge(2, 0), GraphTidy.Edge(0, 2)), 40f)
        clean(p)
        val right = p.boxes.maxOf { it[2] }
        val lanes = p.ways.mapNotNull { it!!.lane }
        assertEquals(2, lanes.distinct().size)
        assertTrue(lanes.all { it > right })
        assertNull(p.ways[0]!!.lane)
    }

    @Test fun garisDariSampingMengalirKeKananDanPanahTerbalikDihormati() {
        val b = listOf(box(0, 0), box(50, 300), box(400, 100))
        val side = { x: Int, y: Int, t: Int -> GraphTidy.Edge(x, y, t, Elbow.RIGHT, Elbow.LEFT) }
        val p = GraphTidy.arrange(b, listOf(side(0, 1, 1), side(2, 1, -1)), 40f)
        clean(p)
        assertTrue(p.boxes[0][2] < p.boxes[1][0] && p.boxes[1][2] < p.boxes[2][0])
        assertEquals(Elbow.RIGHT, p.ways[0]!!.out); assertEquals(Elbow.LEFT, p.ways[0]!!.into)
        // Garisnya digambar dari ujung panahnya, jadi sisinya terbalik.
        assertEquals(Elbow.LEFT, p.ways[1]!!.out); assertEquals(Elbow.RIGHT, p.ways[1]!!.into)
    }

    @Test fun garisTanpaPanahMenjadiPetaPikiranDiSisiSemula() {
        val b = listOf(box(500, 300, 160, 80), box(900, 0), box(860, 700), box(0, 310), box(1200, 20), box(1100, 90))
        val e = listOf(1, 2, 3).map { GraphTidy.Edge(0, it, 0, if (it == 3) Elbow.LEFT else Elbow.RIGHT, if (it == 3) Elbow.RIGHT else Elbow.LEFT) } +
            listOf(GraphTidy.Edge(4, 1, 0, Elbow.LEFT, Elbow.RIGHT), GraphTidy.Edge(1, 5, 0, Elbow.RIGHT, Elbow.LEFT))
        val p = GraphTidy.arrange(b, e, 40f)
        clean(p)
        val root = p.boxes[0]
        assertTrue(p.boxes[1][0] > root[2] && p.boxes[2][0] > root[2] && p.boxes[3][2] < root[0])
        assertTrue(p.boxes[4][0] > p.boxes[1][2] && p.boxes[4][1] < p.boxes[5][1])
        assertEquals(cy(p.boxes[1]), (cy(p.boxes[4]) + cy(p.boxes[5])) / 2, 0.5f)
        assertEquals(Elbow.LEFT, p.ways[3]!!.out); assertEquals(Elbow.RIGHT, p.ways[3]!!.into)
    }

    @Test fun baganTanpaPanahMengalirKeBawah() {
        val b = listOf(box(400, 0), box(0, 200), box(700, 260), box(650, 500), box(900, 480), box(300, 520))
        val e = listOf(GraphTidy.Edge(0, 1, 0), GraphTidy.Edge(0, 2, 0), GraphTidy.Edge(2, 3, 0), GraphTidy.Edge(2, 4, 0), GraphTidy.Edge(2, 5, 0))
        val p = GraphTidy.arrange(b, e, 40f)
        clean(p)
        for (l in e) assertTrue(p.boxes[l.a][3] < p.boxes[l.b][1])
    }

    @Test fun yangTidakTersambungMenjadiKisiDalamUrutanMembaca() {
        val r = Random(4)
        val b = List(9) { box(it % 3 * 160 + r.nextInt(-20, 20), it / 3 * 170 + r.nextInt(-20, 20), 120, 120) }
        val p = GraphTidy.arrange(b, emptyList(), 40f)
        clean(p)
        val order = GraphTidy.reading(p.boxes.indices.toList(), 30f) { p.boxes[it] }
        assertEquals((0..8).toList(), order)
        assertTrue(p.boxes.map { it[0] }.distinct().size <= 4)
    }

    @Test fun duaDiagramTidakBertumpukan() {
        val b = listOf(box(0, 0), box(30, 20), box(60, 10), box(90, 40), box(20, 30))
        val p = GraphTidy.arrange(b, listOf(GraphTidy.Edge(0, 1), GraphTidy.Edge(2, 3)), 40f)
        clean(p)
        assertNotNull(p.ways[0]); assertNotNull(p.ways[1])
    }

    @Test fun diagramAcakSelaluBersihDanCepat() {
        val r = Random(11)
        repeat(60) { t ->
            val n = 2 + r.nextInt(if (t == 0) 300 else 30)
            val b = List(n) { box(r.nextInt(3000), r.nextInt(3000), 40 + r.nextInt(200), 30 + r.nextInt(150)) }
            val e = List(r.nextInt(n * 2)) {
                GraphTidy.Edge(r.nextInt(n), r.nextInt(n), r.nextInt(-1, 2), r.nextInt(4), r.nextInt(4), if (r.nextInt(4) == 0) floatArrayOf(60f, 20f) else null, r.nextBoolean())
            }
            val p = GraphTidy.arrange(b, e, 40f)
            clean(p)
            e.forEachIndexed { i, l -> if (l.a != l.b) assertNotNull(p.ways[i]) else assertNull(p.ways[i]) }
        }
    }
}
