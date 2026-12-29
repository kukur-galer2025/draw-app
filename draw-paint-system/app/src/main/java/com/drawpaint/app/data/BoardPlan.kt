package com.drawpaint.app.data

import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.Elbow
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeLines
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Sprouts
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.Tip
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.finePx
import com.drawpaint.app.tr
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Susunan bentuk, teks, dan garis penghubung untuk papan tulis, dalam milimeter. Dipakai template papan dan diagram buatan AI;
 * hasilnya benda biasa yang semuanya bisa digeser dan diubah.
 */
class BoardPlan(val boxes: List<Box>, val links: List<Link> = emptyList()) {
    /** Satu bentuk bertulisan, atau hanya tulisannya ([kind] null). ([x], [y]) = pojok kiri atasnya. */
    class Box(
        val x: Float, val y: Float, val w: Float, val h: Float, val text: String = "", val kind: ShapeKind? = ShapeKind.RECT,
        /** Warna isinya; 0 = kosong. */
        val fill: Int = 0,
        val size: Float = BODY, val bold: Boolean = false, val side: TextSide = TextSide.CENTER, val corner: Float = 0.16f,
        /** Alas yang tidak ikut tergeser saat kertas di atasnya dipindah. */
        val locked: Boolean = false,
        /** Tulisannya diberi latar warna kertas, supaya terbaca di atas garis. */
        val plate: Boolean = false,
        /** Tulisannya selalu gelap: alasnya terang di papan gelap sekalipun. */
        val dark: Boolean = false,
    )

    /** Garis dari sisi [out] kotak ke-[from] ke sisi [into] kotak ke-[to] (lihat [Elbow]). [lane] = letak ruas tengahnya. */
    class Link(val from: Int, val out: Int, val to: Int, val into: Int, val tip: Boolean = true, val lane: Float? = null)

    /** Kiri, atas, kanan, bawah semua kotaknya. */
    val bounds: FloatArray by lazy {
        floatArrayOf(boxes.minOf { it.x }, boxes.minOf { it.y }, boxes.maxOf { it.x + it.w }, boxes.maxOf { it.y + it.h })
    }

    /**
     * Benda-bendanya dengan titik tengah susunan di ([cx], [cy]) px. [mm] = px per milimeter, [ink] dan [paper] = warna tinta dan
     * kertasnya, [px] = lihat [ShapeSpec.px], [seed] = pembuat tanda unik.
     */
    fun things(cx: Float, cy: Float, mm: Float, ink: Int, paper: Int, font: String = "", px: Float = finePx(mm), seed: () -> Long): List<VectorStroke> {
        val b = bounds
        val ox = cx - (b[0] + b[2]) / 2 * mm; val oy = cy - (b[1] + b[3]) / 2 * mm
        val made = boxes.map { box ->
            val spec = if (box.text.isEmpty()) null else TextSpec(rich(box), box.size * mm, if (box.fill != 0 || box.dark) INK else ink, font, wrap = box.w * mm)
            val x = ox + box.x * mm; val y = oy + box.y * mm
            val o = if (box.kind == null) {
                val t = TextArt.fit((spec ?: TextSpec(RichText.plain(""), box.size * mm, ink, font, wrap = box.w * mm)).let { if (box.plate) it.copy(room = box.w * mm, fill = paper, pad = box.size * mm * 0.25f) else it })
                t.copy(locked = box.locked)
            } else PageObject(box.w * mm, box.h * mm, text = spec, locked = box.locked, shape = ShapeSpec(
                box.kind, if (box.fill != 0) shade(box.fill) else ink, mm * (if (box.fill != 0) 0.3f else 0.5f), fill = box.fill, corner = box.corner, px = px,
            )).let { it.copy(height = TextArt.roomFor(it)) }
            // Label di atas garis berpusat di kotaknya; lebarnya mengikuti tulisannya.
            val left = if (box.plate) x + (box.w * mm - o.width) / 2 else x
            VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(left, y, o.width, o.height)), seed(), obj = o)
        }
        val lines = links.map { l ->
            val a = made[l.from].anchors(); val z = made[l.to].anchors()
            val ax = a[l.out * 2]; val ay = a[l.out * 2 + 1]; val bx = z[l.into * 2]; val by = z[l.into * 2 + 1]
            val spec = ShapeSpec(ShapeKind.ARROW, ink, mm * 0.5f, end = if (l.tip) Tip.SOLID else Tip.NONE, px = px, elbow = emptyList())
            val bar = ShapeLines.relined(Sprouts.line(ax, ay, bx, by, spec, seed(), ObjectCodec.holder), ax, ay, bx, by, 0f, l.out, l.into)
            if (l.lane == null) bar else {
                // Ruas tengahnya dipindah ke jalurnya sendiri supaya tidak menembus kotak lain.
                val e = ShapeLines.ends(bar.obj!!.shape!!, bar.quad)
                val across = l.out == Elbow.LEFT || l.out == Elbow.RIGHT
                val shift = ShapeLines.shiftTo(bar.obj.shape!!, bar.quad, if (across) ox + l.lane * mm else e[4], if (across) e[5] else oy + l.lane * mm, FAR)
                ShapeLines.relined(bar, ax, ay, bx, by, shift, l.out, l.into)
            }
        }
        // Alas paling bawah, lalu garisnya, lalu kotak dan labelnya.
        val (base, rest) = made.zip(boxes).partition { it.second.locked && it.second.kind != null }
        return base.map { it.first } + lines + rest.map { it.first }
    }

    companion object {
        const val BODY = 4.9f
        const val HEAD = 6.6f
        const val TITLE = 10f
        const val INK = 0xFF1B1B1F.toInt()
        private const val FAR = 40f

        val YELLOW = 0xFFFFF1A6.toInt(); val ORANGE = 0xFFFFD9B0.toInt(); val PINK = 0xFFFFCBD6.toInt()
        val GREEN = 0xFFD3EFC4.toInt(); val BLUE = 0xFFC6E2FF.toInt(); val VIOLET = 0xFFDDD3FF.toInt()
        val COLORS = listOf(BLUE, GREEN, YELLOW, PINK, VIOLET, ORANGE)

        private fun shade(fill: Int): Int {
            fun part(s: Int) = ((fill shr s and 255) * 0.88f).roundToInt() shl s
            return (0xFF shl 24) or part(16) or part(8) or part(0)
        }

        private fun rich(b: Box): RichText = RichText(b.text, listOf(TextRun(b.text.length, CharStyle(bold = b.bold))), List(b.text.count { it == '\n' } + 1) { Para(side = b.side) })
    }
}

/** Papan yang sudah berisi susunan awal. */
enum class BoardTemplate(val label: String, val note: String) {
    MIND(tr("Peta pikiran"), tr("Satu ide dengan cabang-cabangnya")),
    FLOW(tr("Alur kerja"), tr("Langkah dan keputusan")),
    KANBAN(tr("Papan tugas"), tr("Rencana, dikerjakan, selesai")),
    BRAINSTORM(tr("Curah ide"), tr("Satu pertanyaan, banyak kertas tempel")),
    TIMELINE(tr("Garis waktu"), tr("Kejadian berurutan")),
    SWOT(tr("Analisis SWOT"), tr("Kekuatan, kelemahan, peluang, ancaman")),
    WEEK(tr("Rencana minggu"), tr("Satu kolom untuk tiap hari")),
    MEETING(tr("Rapat"), tr("Agenda, catatan, keputusan, tindak lanjut"));

    fun plan(): BoardPlan = when (this) {
        MIND -> mind()
        FLOW -> flow()
        KANBAN -> kanban()
        BRAINSTORM -> brainstorm()
        TIMELINE -> timeline()
        SWOT -> panels(listOf(tr("Kekuatan") to BoardPlan.GREEN, tr("Kelemahan") to BoardPlan.PINK, tr("Peluang") to BoardPlan.BLUE, tr("Ancaman") to BoardPlan.ORANGE), 2, 210f, 140f)
        WEEK -> panels(PaperTemplates.DAYS.mapIndexed { i, d -> d to if (i < 5) BoardPlan.BLUE else BoardPlan.VIOLET }, 7, 82f, 250f)
        MEETING -> panels(listOf(tr("Agenda") to BoardPlan.YELLOW, tr("Catatan") to BoardPlan.BLUE, tr("Keputusan") to BoardPlan.GREEN, tr("Tindak lanjut") to BoardPlan.PINK), 4, 130f, 200f)
    }

    private fun mind(): BoardPlan {
        val boxes = arrayListOf(BoardPlan.Box(-40f, -16f, 80f, 32f, tr("Ide utama"), ShapeKind.PILL, BoardPlan.VIOLET, BoardPlan.HEAD, bold = true))
        val links = ArrayList<BoardPlan.Link>()
        for (i in 0 until 6) {
            val right = i < 3
            boxes.add(BoardPlan.Box(if (right) 78f else -78f - 62f, (i % 3 - 1) * 48f - 13f, 62f, 26f, tr("Cabang %1\$s", i + 1), fill = BoardPlan.COLORS[i], corner = 0.4f))
            links.add(BoardPlan.Link(0, if (right) Elbow.RIGHT else Elbow.LEFT, i + 1, if (right) Elbow.LEFT else Elbow.RIGHT, tip = false))
        }
        return BoardPlan(boxes, links)
    }

    private fun flow() = BoardPlan(
        listOf(
            BoardPlan.Box(-28f, 0f, 56f, 20f, tr("Mulai"), ShapeKind.PILL, BoardPlan.GREEN),
            BoardPlan.Box(-32f, 42f, 64f, 26f, tr("Langkah 1"), fill = BoardPlan.BLUE),
            BoardPlan.Box(-38f, 92f, 76f, 46f, tr("Sudah sesuai?"), ShapeKind.DIAMOND, BoardPlan.YELLOW, corner = 0f),
            BoardPlan.Box(-32f, 166f, 64f, 26f, tr("Langkah 2"), fill = BoardPlan.BLUE),
            BoardPlan.Box(-28f, 214f, 56f, 20f, tr("Selesai"), ShapeKind.PILL, BoardPlan.GREEN),
            BoardPlan.Box(80f, 102f, 64f, 26f, tr("Perbaiki"), fill = BoardPlan.PINK),
            BoardPlan.Box(-12f, 146f, 24f, 8f, tr("Ya"), null, plate = true),
            BoardPlan.Box(47f, 111f, 24f, 8f, tr("Tidak"), null, plate = true),
        ),
        listOf(
            BoardPlan.Link(0, Elbow.DOWN, 1, Elbow.UP), BoardPlan.Link(1, Elbow.DOWN, 2, Elbow.UP), BoardPlan.Link(2, Elbow.DOWN, 3, Elbow.UP),
            BoardPlan.Link(3, Elbow.DOWN, 4, Elbow.UP), BoardPlan.Link(2, Elbow.RIGHT, 5, Elbow.LEFT), BoardPlan.Link(5, Elbow.UP, 1, Elbow.RIGHT),
        ),
    )

    private fun kanban(): BoardPlan {
        val base = panels(listOf(tr("Rencana") to BoardPlan.VIOLET, tr("Dikerjakan") to BoardPlan.YELLOW, tr("Selesai") to BoardPlan.GREEN), 3, 120f, 220f)
        fun note(col: Int, row: Int, text: String) = BoardPlan.Box(col * 128f + 10f, 26f + row * 42f, 100f, 34f, text, fill = 0xFFFFFFFF.toInt())
        return BoardPlan(base.boxes + listOf(note(0, 0, tr("Tugas pertama")), note(0, 1, tr("Tugas kedua")), note(1, 0, tr("Sedang dikerjakan"))))
    }

    private fun brainstorm() = BoardPlan(
        listOf(BoardPlan.Box(0f, 0f, 236f, 34f, tr("Tulis pertanyaannya di sini"), fill = BoardPlan.VIOLET, size = BoardPlan.HEAD, bold = true, corner = 0.4f)) +
            List(8) { i -> BoardPlan.Box(i % 4 * 62f, 50f + i / 4 * 62f, 50f, 50f, fill = BoardPlan.COLORS[(i + i / 4 * 2 + 2) % 6], corner = 0.12f) },
    )

    private fun timeline(): BoardPlan = DiagramLayout.timeline(List(5) { i -> DiagramNode("$i", tr("Kejadian %1\$s", i + 1), time = tr("Waktu %1\$s", i + 1)) }) { _, _, _ -> 20f }

    /** Alas berjudul dalam [cols] kolom, masing-masing [w] x [h]. */
    private fun panels(list: List<Pair<String, Int>>, cols: Int, w: Float, h: Float): BoardPlan = BoardPlan(list.flatMapIndexed { i, (name, fill) ->
        val x = i % cols * (w + 8f); val y = i / cols * (h + 8f)
        listOf(
            BoardPlan.Box(x, y, w, h, fill = soft(fill), corner = 0.08f, locked = true),
            BoardPlan.Box(x + 8f, y + 7f, w - 16f, BoardPlan.HEAD * 1.4f, name, null, size = BoardPlan.HEAD, bold = true, side = TextSide.START, dark = true),
        )
    })

    /** Lebih pucat dari kertas tempel, supaya kertas di atasnya tetap menonjol. */
    private fun soft(c: Int): Int {
        fun part(s: Int) = (255 - (255 - (c shr s and 255)) * 0.55f).roundToInt() shl s
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }
}

/** Satu kotak diagram. [step] = jenisnya di alur kerja; [time] = keterangan waktunya di garis waktu. */
class DiagramNode(val id: String, val text: String, val step: Step = Step.STEP, val time: String = "") {
    enum class Step { START, STEP, DECISION, END }
}
class DiagramLink(val from: String, val to: String, val label: String = "")
enum class DiagramKind { FLOW, MIND, TIMELINE }
class Diagram(val kind: DiagramKind, val title: String, val nodes: List<DiagramNode>, val links: List<DiagramLink>)

/** Menata [Diagram] menjadi [BoardPlan]. [Tall] = tinggi (mm) yang dibutuhkan tulisan di bentuk selebar itu. */
object DiagramLayout {
    fun interface Tall { fun of(text: String, width: Float, kind: ShapeKind): Float }

    fun of(d: Diagram, tall: Tall): BoardPlan {
        val body = when (d.kind) { DiagramKind.FLOW -> flow(d.nodes, d.links, tall); DiagramKind.MIND -> mind(d.nodes, d.links, tall); DiagramKind.TIMELINE -> timeline(d.nodes, tall) }
        if (d.title.isBlank()) return body
        val b = body.bounds; val w = max(b[2] - b[0], 160f)
        return BoardPlan(body.boxes + BoardPlan.Box((b[0] + b[2] - w) / 2, b[1] - 26f, w, 14f, d.title, null, size = BoardPlan.TITLE, bold = true), body.links)
    }

    /** Tinggi menurut mesin teks Android. */
    val measured = Tall { text, width, kind ->
        TextArt.roomFor(PageObject(width * 10f, 10f, shape = ShapeSpec(kind, 0, 3f), text = TextSpec(RichText.plain(text), BoardPlan.BODY * 10f, 0, wrap = width * 10f))) / 10f
    }

    // ---------------------------------------------------------------- alur kerja

    private const val STEP_W = 64f
    private const val DOWN_GAP = 26f
    private const val SIDE_GAP = 20f

    internal fun flow(nodes: List<DiagramNode>, links: List<DiagramLink>, tall: Tall): BoardPlan {
        val at = nodes.withIndex().associate { (i, n) -> n.id to i }
        val edges = links.mapNotNull { l -> val a = at[l.from]; val b = at[l.to]; if (a == null || b == null || a == b) null else Triple(a, b, l.label) }.distinctBy { it.first to it.second }
        val back = loops(nodes.size, edges.map { it.first to it.second })
        val ahead = edges.filterIndexed { i, _ -> i !in back }
        // Baris tiap kotak = jalur terpanjang dari awal.
        val row = IntArray(nodes.size)
        repeat(nodes.size) { for ((a, b) in ahead.map { it.first to it.second }) if (row[b] <= row[a]) row[b] = row[a] + 1 }
        val rows = List((row.maxOrNull() ?: 0) + 1) { r -> nodes.indices.filter { row[it] == r }.toMutableList() }
        // Beberapa sapuan: tiap kotak mendekati rata-rata letak tetangganya, supaya garisnya jarang bersilangan.
        val place = FloatArray(nodes.size)
        fun number() = rows.forEach { list -> list.forEachIndexed { i, n -> place[n] = i - (list.size - 1) / 2f } }
        number()
        repeat(6) { pass ->
            for (list in if (pass % 2 == 0) rows else rows.asReversed()) {
                val want = list.associateWith { n ->
                    val near = if (pass % 2 == 0) ahead.filter { it.second == n }.map { place[it.first] } else ahead.filter { it.first == n }.map { place[it.second] }
                    if (near.isEmpty()) place[n] else near.average().toFloat()
                }
                list.sortBy { want.getValue(it) }
                list.forEachIndexed { i, n -> place[n] = i - (list.size - 1) / 2f }
            }
        }
        val kinds = nodes.map { when (it.step) { DiagramNode.Step.START, DiagramNode.Step.END -> ShapeKind.PILL; DiagramNode.Step.DECISION -> ShapeKind.DIAMOND; else -> ShapeKind.RECT } }
        val wide = kinds.map { if (it == ShapeKind.DIAMOND) STEP_W + 20f else STEP_W }
        val high = nodes.mapIndexed { i, n -> max(if (kinds[i] == ShapeKind.DIAMOND) 44f else 22f, tall.of(n.text, wide[i], kinds[i])) }
        val boxes = arrayOfNulls<BoardPlan.Box>(nodes.size)
        var y = 0f
        for (list in rows) {
            val h = list.maxOfOrNull { high[it] } ?: 0f
            var x = -(list.sumOf { wide[it].toDouble() }.toFloat() + SIDE_GAP * (list.size - 1)) / 2
            for (n in list) {
                val fill = when (nodes[n].step) { DiagramNode.Step.START, DiagramNode.Step.END -> BoardPlan.GREEN; DiagramNode.Step.DECISION -> BoardPlan.YELLOW; else -> BoardPlan.BLUE }
                boxes[n] = BoardPlan.Box(x, y + (h - high[n]) / 2, wide[n], high[n], nodes[n].text, kinds[n], fill, corner = if (kinds[n] == ShapeKind.DIAMOND) 0f else 0.2f)
                x += wide[n] + SIDE_GAP
            }
            y += h + DOWN_GAP
        }
        val made = boxes.map { it!! }
        val labels = ArrayList<BoardPlan.Box>(); val lines = ArrayList<BoardPlan.Link>()
        val edge = made.maxOf { it.x + it.w }
        var lane = edge + 12f
        for ((a, b, label) in edges) {
            val from = made[a]; val to = made[b]
            val lx: Float; val ly: Float
            if (row[b] == row[a] + 1) {
                lines.add(BoardPlan.Link(a, Elbow.DOWN, b, Elbow.UP))
                lx = to.x + to.w / 2; ly = to.y - DOWN_GAP * 0.42f
            } else {
                // Melompati baris atau kembali ke atas: lewat jalur sendiri di kanan semua kotak.
                lines.add(BoardPlan.Link(a, Elbow.RIGHT, b, Elbow.RIGHT, lane = lane))
                lx = lane; ly = (from.y + from.h / 2 + to.y + to.h / 2) / 2
                lane += 10f
            }
            if (label.isNotBlank()) labels.add(BoardPlan.Box(lx - 20f, ly - 4.5f, 40f, 9f, label, null, size = 4.2f, plate = true))
        }
        return BoardPlan(made + labels, lines)
    }

    /** Nomor garis yang kembali ke kotak yang sedang dilalui: tanpa garis-garis itu tidak ada putaran. */
    internal fun loops(n: Int, edges: List<Pair<Int, Int>>): Set<Int> {
        val out = HashSet<Int>(); val mark = IntArray(n)
        val next = List(n) { a -> edges.indices.filter { edges[it].first == a } }
        fun visit(a: Int) {
            mark[a] = 1
            for (e in next[a]) { val b = edges[e].second; if (mark[b] == 1) out.add(e) else if (mark[b] == 0) visit(b) }
            mark[a] = 2
        }
        // Yang tidak dituju siapa pun adalah awalnya.
        val first = edges.map { it.second }.toSet()
        for (a in (0 until n).sortedBy { if (it in first) 1 else 0 }) if (mark[a] == 0) visit(a)
        return out
    }

    // ---------------------------------------------------------------- peta pikiran

    private const val LEAF_GAP = 8f
    private const val BRANCH_GAP = 30f

    internal fun mind(nodes: List<DiagramNode>, links: List<DiagramLink>, tall: Tall): BoardPlan {
        val at = nodes.withIndex().associate { (i, n) -> n.id to i }
        val parent = IntArray(nodes.size) { -1 }
        for (l in links) { val a = at[l.from] ?: continue; val b = at[l.to] ?: continue; if (a != b && b != 0 && parent[b] < 0) parent[b] = a }
        val root = parent.indices.firstOrNull { parent[it] < 0 && links.any { l -> at[l.from] == it } } ?: 0
        parent[root] = -1
        // Yang tidak tersambung ke ide utama digantungkan langsung padanya.
        for (i in nodes.indices) if (i != root) {
            var p = i; val seen = HashSet<Int>()
            while (p >= 0 && p != root && seen.add(p)) p = parent[p]
            if (p != root) parent[i] = root
        }
        val kids = List(nodes.size) { a -> nodes.indices.filter { parent[it] == a } }
        val rootW = 80f
        fun width(n: Int) = if (n == root) rootW else 58f
        val high = nodes.mapIndexed { i, n -> max(if (i == root) 30f else 18f, tall.of(n.text, width(i), if (i == root) ShapeKind.PILL else ShapeKind.RECT)) }
        fun span(n: Int): Float = max(high[n], kids[n].sumOf { span(it).toDouble() }.toFloat() + LEAF_GAP * max(0, kids[n].size - 1))
        val boxes = arrayOfNulls<BoardPlan.Box>(nodes.size); val lines = ArrayList<BoardPlan.Link>()
        boxes[root] = BoardPlan.Box(-rootW / 2, -high[root] / 2, rootW, high[root], nodes[root].text, ShapeKind.PILL, BoardPlan.VIOLET, BoardPlan.BODY, bold = true)
        fun lay(n: Int, x: Float, middle: Float, right: Boolean, color: Int) {
            boxes[n] = BoardPlan.Box(if (right) x else x - width(n), middle - high[n] / 2, width(n), high[n], nodes[n].text, ShapeKind.RECT, color, corner = 0.4f)
            lines.add(BoardPlan.Link(parent[n], if (right) Elbow.RIGHT else Elbow.LEFT, n, if (right) Elbow.LEFT else Elbow.RIGHT, tip = false))
            var y = middle - (kids[n].sumOf { span(it).toDouble() }.toFloat() + LEAF_GAP * (kids[n].size - 1)) / 2
            for (k in kids[n]) { val s = span(k); lay(k, x + (width(n) + BRANCH_GAP) * if (right) 1 else -1, y + s / 2, right, color); y += s + LEAF_GAP }
        }
        // Cabang utamanya dibagi supaya kiri dan kanan sama tinggi, tanpa mengubah urutannya.
        val main = kids[root]; val total = main.sumOf { span(it).toDouble() }.toFloat()
        var used = 0f; var cut = 0
        while (cut < main.size && (used + span(main[cut]) / 2 <= total / 2 || cut == 0)) used += span(main[cut++])
        listOf(true to main.take(cut), false to main.drop(cut)).forEach { (right, list) ->
            var y = -(list.sumOf { span(it).toDouble() }.toFloat() + LEAF_GAP * 1.5f * max(0, list.size - 1)) / 2
            for (k in list) { val s = span(k); lay(k, (rootW / 2 + BRANCH_GAP * 1.3f) * if (right) 1 else -1, y + s / 2, right, BoardPlan.COLORS[main.indexOf(k) % BoardPlan.COLORS.size]); y += s + LEAF_GAP * 1.5f }
        }
        return BoardPlan(boxes.map { it!! }, lines)
    }

    // ---------------------------------------------------------------- garis waktu

    internal fun timeline(nodes: List<DiagramNode>, tall: Tall): BoardPlan {
        val step = 48f; val w = 78f
        val boxes = ArrayList<BoardPlan.Box>(); val links = ArrayList<BoardPlan.Link>()
        val length = step * (nodes.size - 1)
        boxes.add(BoardPlan.Box(-24f, -1.2f, length + 48f, 2.4f, fill = BoardPlan.VIOLET, corner = 1f, locked = true))
        nodes.forEachIndexed { i, n ->
            val x = i * step; val up = i % 2 == 0
            val h = max(24f, tall.of(n.text, w, ShapeKind.RECT))
            boxes.add(BoardPlan.Box(x - 4f, -4f, 8f, 8f, kind = ShapeKind.ELLIPSE, fill = BoardPlan.COLORS[i % 6]))
            boxes.add(BoardPlan.Box(x - w / 2, if (up) -26f - h else 26f, w, h, n.text, fill = BoardPlan.COLORS[i % 6]))
            links.add(BoardPlan.Link(boxes.size - 2, if (up) Elbow.UP else Elbow.DOWN, boxes.size - 1, if (up) Elbow.DOWN else Elbow.UP, tip = false))
            // Waktunya di sisi garis yang kosong.
            if (n.time.isNotBlank()) boxes.add(BoardPlan.Box(x - step * 0.46f, if (up) 7f else -15f, step * 0.92f, 8f, n.time, null, size = 4.4f, bold = true))
        }
        return BoardPlan(boxes, links)
    }
}
