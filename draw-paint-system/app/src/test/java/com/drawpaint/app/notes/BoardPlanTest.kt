package com.drawpaint.app.notes

import com.drawpaint.app.data.BoardPlan
import com.drawpaint.app.data.BoardTemplate
import com.drawpaint.app.data.BookBoard
import com.drawpaint.app.data.Diagram
import com.drawpaint.app.data.DiagramKind
import com.drawpaint.app.data.DiagramLayout
import com.drawpaint.app.data.DiagramLink
import com.drawpaint.app.data.DiagramNode
import com.drawpaint.app.data.cloud.NoteAi
import com.drawpaint.app.engine.PlanSpot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardPlanTest {
    /** Tanpa mesin teks Android: 18 huruf per baris. */
    private val tall = DiagramLayout.Tall { text, _, _ -> 10f + 7f * ((text.length + 17) / 18) }

    private fun overlap(a: BoardPlan.Box, b: BoardPlan.Box) = a.x < b.x + b.w - 0.01f && b.x < a.x + a.w - 0.01f && a.y < b.y + b.h - 0.01f && b.y < a.y + a.h - 0.01f

    /** Kotak yang terlihat tidak saling menutupi; alas dan label di atas garis tidak dihitung. */
    private fun check(name: String, p: BoardPlan) {
        val solid = p.boxes.filter { it.kind != null && !it.locked }
        for (i in solid.indices) for (j in 0 until i) assertTrue("$name: \"${solid[i].text}\" menutupi \"${solid[j].text}\"", !overlap(solid[i], solid[j]))
        for (l in p.links) assertTrue("$name: garis", l.from in p.boxes.indices && l.to in p.boxes.indices && l.from != l.to)
        val b = p.bounds
        assertTrue("$name: ${b[2] - b[0]} x ${b[3] - b[1]} mm", b[2] - b[0] < 2540f && b[3] - b[1] < 2540f)
    }

    private fun nodes(n: Int, step: (Int) -> DiagramNode.Step = { DiagramNode.Step.STEP }) = List(n) { DiagramNode("n$it", "Kotak nomor $it dengan tulisan", step(it)) }

    @Test
    fun everyTemplateIsTidy() = BoardTemplate.entries.forEach { check(it.name, it.plan()) }

    @Test
    fun flowchartsKeepTheirOrderAndLoopsGoAround() {
        val nodes = nodes(6) { if (it == 2) DiagramNode.Step.DECISION else DiagramNode.Step.STEP }
        val links = listOf(DiagramLink("n0", "n1"), DiagramLink("n1", "n2"), DiagramLink("n2", "n3", "Ya"), DiagramLink("n2", "n4", "Tidak"), DiagramLink("n4", "n1"), DiagramLink("n3", "n5"), DiagramLink("n5", "hilang"))
        val p = DiagramLayout.of(Diagram(DiagramKind.FLOW, "Judul", nodes, links), tall)
        check("alur", p)
        assertTrue(p.boxes[0].y < p.boxes[1].y && p.boxes[1].y < p.boxes[2].y && p.boxes[2].y < p.boxes[3].y)
        assertEquals("dua cabang sejajar", p.boxes[3].y + p.boxes[3].h / 2, p.boxes[4].y + p.boxes[4].h / 2, 0.01f)
        assertEquals("garis ke kotak yang tidak ada dibuang", 6, p.links.size)
        val back = p.links.single { it.from == 4 && it.to == 1 }
        assertTrue("garis balik lewat luar", back.lane!! > p.boxes.take(6).maxOf { it.x + it.w })
        assertEquals(listOf("Ya", "Tidak", "Judul"), p.boxes.drop(6).map { it.text })
    }

    @Test
    fun anyGraphCanBeLaidOut() {
        val r = java.util.Random(7)
        repeat(300) { round ->
            val n = 1 + r.nextInt(24)
            val links = List(r.nextInt(40)) { DiagramLink("n${r.nextInt(n)}", "n${r.nextInt(n)}", if (r.nextBoolean()) "Ya" else "") }
            for (kind in DiagramKind.entries) {
                val p = DiagramLayout.of(Diagram(kind, if (r.nextBoolean()) "Judul" else "", nodes(n), links), tall)
                check("$kind ke-$round", p)
                assertTrue(p.boxes.count { it.kind != null && it.text.isNotEmpty() } == n)
            }
        }
    }

    @Test
    fun plansOnAPageUseTheRoomThatIsLeft() {
        fun at(content: FloatArray?) = PlanSpot.onPage(500f, 400f, content, 50f, 1000f, 1400f)?.toList()
        assertEquals("kosong: dari atas", listOf(500f, 250f, 1f), at(null))
        assertEquals("menyambung tulisan", listOf(500f, 550f, 1f), at(floatArrayOf(100f, 60f, 900f, 300f)))
        assertEquals("di atasnya", listOf(500f, 400f, 1f), at(floatArrayOf(100f, 800f, 900f, 1350f)))
        assertEquals("dikecilkan seperlunya", 0.75f, at(floatArrayOf(100f, 60f, 900f, 1000f))!![2], 1e-3f)
        assertEquals("penuh", null, at(floatArrayOf(60f, 60f, 940f, 1300f)))
    }

    @Test
    fun newPlansAvoidWhatIsAlreadyThere() {
        assertEquals(listOf(500f, 500f), PlanSpot.of(200f, 100f, 500f, 500f, null, 20f, 1000f, 1000f).toList())
        assertEquals("ke kanan", listOf(720f, 500f), PlanSpot.of(200f, 100f, 500f, 500f, floatArrayOf(400f, 400f, 600f, 600f), 20f, 1000f, 1000f).toList())
        assertEquals("ke bawah", listOf(500f, 670f), PlanSpot.of(200f, 100f, 500f, 500f, floatArrayOf(100f, 400f, 900f, 600f), 20f, 1000f, 1000f).toList())
        assertEquals("penuh: tetap di tengah", listOf(500f, 500f), PlanSpot.of(200f, 100f, 500f, 500f, floatArrayOf(0f, 0f, 1000f, 1000f), 20f, 1000f, 1000f).toList())
        assertEquals("di dalam halaman", listOf(100f, 950f), PlanSpot.of(200f, 100f, 0f, 2000f, null, 20f, 1000f, 1000f).toList())
    }

    @Test
    fun pagesOfABookNeverOverlapOnTheBoard() {
        for (n in 1..BookBoard.PER_BOARD) {
            val sizes = List(n) { if (it % 5 == 4) floatArrayOf(297f, 210f) else floatArrayOf(210f, 297f) }
            val (cells, k) = BookBoard.cells(sizes, 2540f)
            assertEquals(1f, k, 0f)
            assertEquals(n, cells.size)
            for (i in cells.indices) {
                val a = cells[i]
                assertTrue(a.x >= 0f && a.y >= 0f && a.x + a.w <= 2540f && a.y + a.h <= 2540f)
                for (j in 0 until i) { val b = cells[j]; assertTrue(a.x >= b.x + b.w || b.x >= a.x + a.w || a.y >= b.y + b.h || b.y >= a.y + a.h) }
            }
        }
        // Kertas raksasa dikecilkan sampai muat.
        val (big, k) = BookBoard.cells(List(6) { floatArrayOf(1500f, 1500f) }, 2540f)
        assertTrue(k < 1f && big.all { it.x >= 0f && it.y >= 0f && it.x + it.w <= 2540f && it.y + it.h <= 2540f })
    }

    @Test
    fun diagramAnswersAreRead() {
        val d = NoteAi.diagramOf(JSONObject("""{"kind":"mind","title":" Liburan ","nodes":[{"id":"1","text":"Jogja","step":"start","time":""},{"id":"2","text":"Pantai","step":"aneh"},{"id":"2","text":"kembar"},{"id":"3","text":" "}],"links":[{"from":"1","to":"2","label":""}],"by":"X"}"""))
        assertEquals(DiagramKind.MIND, d.kind)
        assertEquals("Liburan", d.title)
        assertEquals(listOf("Jogja", "Pantai"), d.nodes.map { it.text })
        assertEquals(DiagramNode.Step.START, d.nodes[0].step)
        assertEquals(DiagramNode.Step.STEP, d.nodes[1].step)
        assertEquals("1" to "2", d.links.single().let { it.from to it.to })
    }
}
