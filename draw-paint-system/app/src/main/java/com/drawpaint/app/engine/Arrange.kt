package com.drawpaint.app.engine

import com.drawpaint.app.data.DiagramLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Cara meratakan beberapa benda. [ACROSS] dan [DOWN] membagi jaraknya sama rata, mendatar dan tegak. */
enum class Align(val least: Int = 2) { LEFT, CENTER, RIGHT, TOP, MIDDLE, BOTTOM, ACROSS(3), DOWN(3) }

/** Hitungan letak benda; semua kotak = kiri, atas, kanan, bawah. Tanpa Android supaya bisa dites. */
object Arrange {
    /**
     * Geseran (x, y) tiap kotak di [boxes] menurut [how]. Saat membagi jarak, yang paling awal dan paling akhir tetap di
     * tempatnya; bila tidak muat dan [grow], semuanya melebar dari tengahnya dengan sela [gap].
     */
    fun shifts(boxes: List<FloatArray>, how: Align, gap: Float = 0f, grow: Boolean = false): List<FloatArray> {
        if (boxes.size < how.least) return boxes.map { floatArrayOf(0f, 0f) }
        val l = boxes.minOf { it[0] }; val t = boxes.minOf { it[1] }; val r = boxes.maxOf { it[2] }; val b = boxes.maxOf { it[3] }
        return when (how) {
            Align.LEFT -> boxes.map { floatArrayOf(l - it[0], 0f) }
            Align.CENTER -> boxes.map { floatArrayOf((l + r - it[0] - it[2]) / 2, 0f) }
            Align.RIGHT -> boxes.map { floatArrayOf(r - it[2], 0f) }
            Align.TOP -> boxes.map { floatArrayOf(0f, t - it[1]) }
            Align.MIDDLE -> boxes.map { floatArrayOf(0f, (t + b - it[1] - it[3]) / 2) }
            Align.BOTTOM -> boxes.map { floatArrayOf(0f, b - it[3]) }
            Align.ACROSS -> spread(boxes.map { it[0] to it[2] }, gap, grow).map { floatArrayOf(it, 0f) }
            Align.DOWN -> spread(boxes.map { it[1] to it[3] }, gap, grow).map { floatArrayOf(0f, it) }
        }
    }

    private fun spread(spans: List<Pair<Float, Float>>, gap: Float, grow: Boolean): FloatArray {
        val order = spans.indices.sortedBy { spans[it].first + spans[it].second }
        val from = spans.minOf { it.first }; val to = spans.maxOf { it.second }
        val used = spans.sumOf { (it.second - it.first).toDouble() }.toFloat()
        val free = (to - from - used) / (spans.size - 1)
        val step = if (grow) max(free, gap) else free
        var at = from - (step - free) * (spans.size - 1) / 2
        val out = FloatArray(spans.size)
        for (i in order) { out[i] = at - spans[i].first; at += spans[i].second - spans[i].first + step }
        return out
    }
}

/**
 * Menata ulang kotak-kotak yang dihubungkan garis. Ukuran kotaknya tidak diubah: yang berpanah ditata berbaris mengikuti
 * panahnya, yang garisnya tanpa panah ditata sebagai peta pikiran, dan yang tidak tersambung menjadi kisi-kisi.
 */
object GraphTidy {
    /** Kotak terbanyak yang ditata sekaligus. */
    const val MOST = 400

    /**
     * Garis dari kotak [a] ke [b]. [turn] = 1 bila panahnya ke [b], -1 ke [a], 0 tanpa arah. [out] dan [into] = sisi yang
     * ditempeli sekarang (lihat [Elbow]). [label] = lebar dan tinggi tulisannya; [plate] = tulisannya beralas, jadi boleh di atas garis.
     */
    class Edge(val a: Int, val b: Int, val turn: Int = 1, val out: Int = Elbow.DOWN, val into: Int = Elbow.UP, val label: FloatArray? = null, val plate: Boolean = false)

    /** Jalur baru satu garis: sisi yang ditempeli ujung awal dan akhirnya, letak ruas tengahnya, dan titik tengah tulisannya. */
    class Way(val out: Int, val into: Int, val lane: Float?, val label: FloatArray)

    class Plan(val boxes: List<FloatArray>, val ways: List<Way?>)

    /** Bagian yang ditata bersama. [box] = kotaknya termasuk jalur garis di pinggirnya. */
    private class Block(val spots: Map<Int, FloatArray>, val ways: Map<Int, Way>, val box: FloatArray) {
        fun moved(dx: Float, dy: Float) = Block(
            spots.mapValues { (_, b) -> floatArrayOf(b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy) },
            ways.mapValues { (_, w) -> Way(w.out, w.into, w.lane?.let { it + if (upright(w.out)) dy else dx }, floatArrayOf(w.label[0] + dx, w.label[1] + dy)) },
            floatArrayOf(box[0] + dx, box[1] + dy, box[2] + dx, box[3] + dy),
        )
    }

    private fun upright(side: Int) = side == Elbow.UP || side == Elbow.DOWN
    private fun w(b: FloatArray) = b[2] - b[0]
    private fun h(b: FloatArray) = b[3] - b[1]
    private fun cx(b: FloatArray) = (b[0] + b[2]) / 2
    private fun cy(b: FloatArray) = (b[1] + b[3]) / 2

    /** [least] = ruang terpendek untuk satu garis berpanah; [tight] mengecilkan semua sela. */
    fun arrange(boxes: List<FloatArray>, edges: List<Edge>, least: Float, tight: Float = 1f): Plan {
        val part = IntArray(boxes.size) { it }
        fun top(i: Int): Int { var p = i; while (part[p] != p) { part[p] = part[part[p]]; p = part[p] }; return p }
        for (e in edges) part[top(e.a)] = top(e.b)
        val groups = boxes.indices.groupBy(::top).values
        val loose = groups.filter { it.size == 1 }.flatten()
        val unit = boxes.map { min(w(it), h(it)) }.sorted().let { if (it.isEmpty()) least else it[it.size / 2] }
        val main = max(least, unit) * tight; val side = max(least * 0.4f, unit * 0.55f) * tight
        val blocks = groups.filter { it.size > 1 }.map { g ->
            val own = edges.indices.filter { edges[it].a != edges[it].b && top(edges[it].a) == top(g[0]) }
            joined(boxes, g, edges, own, main, side, least * 0.5f)
        } + if (loose.isEmpty()) emptyList() else listOf(grid(boxes, loose, side))
        // Tiap bagian tetap di sekitar tempatnya semula, lalu digeser secukupnya supaya tidak bertumpukan.
        val placed = ArrayList<Block>()
        for (b in blocks.map { b ->
            val was = around(b.spots.keys.map { boxes[it] }); val now = around(b.spots.values)
            b.moved(cx(was) - cx(now), cy(was) - cy(now))
        }.sortedBy { it.box[0] + it.box[1] }) {
            var at = b; var tries = 0
            while (tries++ < 200) {
                val hit = placed.firstOrNull { p -> at.box[0] < p.box[2] + main && p.box[0] < at.box[2] + main && at.box[1] < p.box[3] + main && p.box[1] < at.box[3] + main } ?: break
                val right = hit.box[2] + main - at.box[0]; val down = hit.box[3] + main - at.box[1]
                at = if (right < down) at.moved(right + 0.01f, 0f) else at.moved(0f, down + 0.01f)
            }
            placed.add(at)
        }
        val spots = boxes.toMutableList(); val ways = arrayOfNulls<Way>(edges.size)
        for (b in placed) { b.spots.forEach { (i, s) -> spots[i] = s }; b.ways.forEach { (i, s) -> ways[i] = s } }
        return Plan(spots, ways.asList())
    }

    private fun around(list: Collection<FloatArray>) = floatArrayOf(list.minOf { it[0] }, list.minOf { it[1] }, list.maxOf { it[2] }, list.maxOf { it[3] })

    private fun joined(boxes: List<FloatArray>, group: List<Int>, edges: List<Edge>, own: List<Int>, main: Float, side: Float, lane: Float): Block {
        val list = own.map { edges[it] }
        val pairs = list.map { min(it.a, it.b) to max(it.a, it.b) }.toSet()
        val tree = pairs.size == group.size - 1 && list.all { it.turn == 0 }
        // Sisi yang ditempeli garisnya menunjukkan arah yang dimaksud; bila seri, letaknya sekarang yang menentukan.
        val votes = list.sumOf { e -> listOf(e.out, e.into).sumOf { if (upright(it)) 1.toInt() else -1 } }
        val down = if (votes != 0) votes > 0 else list.sumOf { (abs(cy(boxes[it.a]) - cy(boxes[it.b])) - abs(cx(boxes[it.a]) - cx(boxes[it.b]))).toDouble() } >= 0.0
        if (tree && !down) return mind(boxes, group, edges, own, main, side)
        val flow: List<Pair<Int, Int>> = if (tree) {
            // Bagan tanpa panah: mulai dari kotak yang garisnya hanya keluar dari bawahnya.
            val under = group.filter { n -> list.none { it.a == n && it.out == Elbow.UP || it.b == n && it.into == Elbow.UP } }
            val far = depths(group, list, (under.ifEmpty { group }).minBy { cy(boxes[it]) })
            list.map { if (far.getValue(it.a) < far.getValue(it.b)) it.a to it.b else it.b to it.a }
        } else list.map { if (it.turn >= 0) it.a to it.b else it.b to it.a }
        return layered(boxes, group, edges, own, flow, down, main, side, lane)
    }

    private fun depths(group: List<Int>, list: List<Edge>, root: Int): Map<Int, Int> {
        val near = HashMap<Int, ArrayList<Int>>()
        for (e in list) { near.getOrPut(e.a) { ArrayList() }.add(e.b); near.getOrPut(e.b) { ArrayList() }.add(e.a) }
        val far = LinkedHashMap<Int, Int>(); far[root] = 0
        val todo = ArrayDeque(listOf(root))
        while (todo.isNotEmpty()) { val n = todo.removeFirst(); for (m in near[n].orEmpty()) if (m !in far) { far[m] = far.getValue(n) + 1; todo.add(m) } }
        for (n in group) far.getOrPut(n) { 0 }
        return far
    }

    // ---------------------------------------------------------------- berbaris menurut panahnya

    private fun layered(
        boxes: List<FloatArray>, group: List<Int>, edges: List<Edge>, own: List<Int>, flow: List<Pair<Int, Int>>, down: Boolean,
        main: Float, side: Float, laneStep: Float,
    ): Block {
        // Dihitung seolah mengalir ke bawah; yang mengalir ke kanan ditukar sumbunya di akhir.
        fun flip(b: FloatArray) = if (down) b else floatArrayOf(b[1], b[0], b[3], b[2])
        val nodes = group.sortedWith(compareBy({ flip(boxes[it])[1] }, { flip(boxes[it])[0] }))
        val at = nodes.withIndex().associate { (i, n) -> n to i }
        val box = nodes.map { flip(boxes[it]) }
        val n = nodes.size
        val links = flow.map { at.getValue(it.first) to at.getValue(it.second) }
        val pairs = links.distinct()
        val back = DiagramLayout.loops(n, pairs)
        val ahead = pairs.filterIndexed { i, _ -> i !in back }
        val row = IntArray(n)
        var going = true; var rounds = 0
        while (going && rounds++ <= n) { going = false; for ((a, b) in ahead) if (row[b] <= row[a]) { row[b] = row[a] + 1; going = true } }
        // Awal yang baru dipakai jauh di bawah didekatkan ke yang dituju.
        for (i in 0 until n) if (ahead.none { it.second == i }) ahead.filter { it.first == i }.minOfOrNull { row[it.second] }?.let { row[i] = it - 1 }
        val used = row.distinct().sorted()
        for (i in 0 until n) row[i] = used.indexOf(row[i])
        val next = ahead.filter { row[it.second] == row[it.first] + 1 }
        val above = List(n) { i -> next.filter { it.second == i }.map { it.first } }
        val below = List(n) { i -> next.filter { it.first == i }.map { it.second } }

        var rows = List(used.size) { r -> (0 until n).filter { row[it] == r }.sortedBy { cx(box[it]) } }
        // Urutan sekarang dipertahankan kecuali ada yang lebih sedikit persilangannya.
        var best = rows; var fewest = crossings(rows, next)
        repeat(SWEEPS) { pass ->
            if (fewest == 0) return@repeat
            val place = FloatArray(n); rows.forEach { l -> l.forEachIndexed { i, m -> place[m] = i - (l.size - 1) / 2f } }
            val out = rows.toMutableList()
            for (r in if (pass % 2 == 0) rows.indices else rows.indices.reversed()) {
                val near = if (pass % 2 == 0) above else below
                out[r] = out[r].sortedBy { m -> near[m].let { l -> if (l.isEmpty()) place[m] else l.map { place[it] }.average().toFloat() } }
                out[r].forEachIndexed { i, m -> place[m] = i - (out[r].size - 1) / 2f }
            }
            rows = out
            val c = crossings(rows, next)
            if (c < fewest) { fewest = c; best = rows }
        }
        rows = best

        val x = FloatArray(n)
        for (l in rows) { var p = 0f; l.forEachIndexed { i, m -> if (i > 0) p += (w(box[l[i - 1]]) + w(box[m])) / 2 + side; x[m] = p }; val half = (x[l.first()] + x[l.last()]) / 2; l.forEach { x[it] -= half } }
        repeat(STRAIGHTEN) {
            for (r in rows.indices.reversed()) settle(rows[r], below, x, box, side)
            for (r in rows.indices) settle(rows[r], above, x, box, side)
        }

        val spots = arrayOfNulls<FloatArray>(n)
        val gaps = FloatArray(rows.size) { main }
        for ((k, i) in own.withIndex()) edges[i].label?.let { l ->
            val (a, b) = links[k]
            if (row[b] == row[a] + 1) gaps[row[a]] = max(gaps[row[a]], (if (down) l[1] else l[0]) * 1.3f + main * 0.6f)
        }
        var y = 0f
        for ((r, l) in rows.withIndex()) {
            val high = l.maxOf { h(box[it]) }
            for (m in l) spots[m] = floatArrayOf(x[m] - w(box[m]) / 2, y + (high - h(box[m])) / 2, x[m] + w(box[m]) / 2, y + (high + h(box[m])) / 2)
            y += high + gaps[r]
        }
        val made = spots.map { it!! }
        val all = around(made)
        var lane = all[2] + laneStep * 1.6f
        val ways = HashMap<Int, Way>()
        // Yang melompati baris atau kembali ke atas lewat jalurnya sendiri di pinggir; yang pendek paling dalam.
        for (k in own.indices.sortedBy { abs(row[links[it].first] - row[links[it].second]) }) {
            val e = edges[own[k]]; val (a, b) = links[k]
            val along = nodes[a] == e.a
            val from = made[a]; val to = made[b]; val gap = gaps[row[a]]
            val label: FloatArray
            // Di samping garisnya, kecuali tulisannya beralas.
            val off = e.label?.let { if (e.plate) 0f else (if (down) it[0] else it[1]) / 2 + laneStep * 0.3f } ?: 0f
            val way = if (row[b] == row[a] + 1) {
                val near = below[a].size > 1 || above[b].size <= 1
                label = if (near) floatArrayOf(cx(to) + off, to[1] - gap * 0.42f) else floatArrayOf(cx(from) + off, from[3] + gap * 0.42f)
                Way(if (along) Elbow.DOWN else Elbow.UP, if (along) Elbow.UP else Elbow.DOWN, null, label)
            } else {
                label = floatArrayOf(lane + off, (cy(from) + cy(to)) / 2)
                Way(Elbow.RIGHT, Elbow.RIGHT, lane, label).also { lane += laneStep + (e.label?.let { if (down) it[0] else it[1] } ?: 0f) }
            }
            ways[own[k]] = if (down) way else Way(turned(way.out), turned(way.into), way.lane, floatArrayOf(label[1], label[0]))
            all[2] = max(all[2], way.lane ?: all[2])
        }
        return Block(nodes.indices.associate { nodes[it] to flip(made[it]) }, ways, flip(all))
    }

    private fun turned(side: Int) = when (side) { Elbow.DOWN -> Elbow.RIGHT; Elbow.UP -> Elbow.LEFT; Elbow.RIGHT -> Elbow.DOWN; else -> Elbow.UP }

    private fun crossings(rows: List<List<Int>>, next: List<Pair<Int, Int>>): Int {
        val place = HashMap<Int, Int>(); val row = HashMap<Int, Int>()
        rows.forEachIndexed { r, l -> l.forEachIndexed { i, m -> place[m] = i; row[m] = r } }
        var out = 0
        for (l in next.groupBy { row[it.first] }.values) for (i in l.indices) for (j in i + 1 until l.size) {
            val a = place.getValue(l[i].first) - place.getValue(l[j].first); val b = place.getValue(l[i].second) - place.getValue(l[j].second)
            if (a.toLong() * b < 0) out++
        }
        return out
    }

    /** Dekatkan tiap kotak di [row] ke tengah tetangganya tanpa mengubah urutan dan tanpa bertumpukan. */
    private fun settle(row: List<Int>, near: List<List<Int>>, x: FloatArray, box: List<FloatArray>, side: Float) {
        val offs = FloatArray(row.size)
        for (i in 1 until row.size) offs[i] = offs[i - 1] + (w(box[row[i - 1]]) + w(box[row[i]])) / 2 + side
        // Rata-rata kelompok yang berdesakan (pool adjacent violators).
        val sum = FloatArray(row.size); val count = IntArray(row.size); var top = -1
        for (i in row.indices) {
            val m = row[i]
            val want = near[m].let { l -> if (l.isEmpty()) x[m] else l.map { x[it] }.average().toFloat() }
            top++; sum[top] = want - offs[i]; count[top] = 1
            while (top > 0 && sum[top - 1] / count[top - 1] > sum[top] / count[top]) { sum[top - 1] += sum[top]; count[top - 1] += count[top]; top-- }
        }
        var i = 0
        for (g in 0..top) repeat(count[g]) { x[row[i]] = sum[g] / count[g] + offs[i]; i++ }
    }

    // ---------------------------------------------------------------- peta pikiran

    private fun mind(boxes: List<FloatArray>, group: List<Int>, edges: List<Edge>, own: List<Int>, main: Float, side: Float): Block {
        val near = HashMap<Int, LinkedHashSet<Int>>()
        for (i in own) { val e = edges[i]; near.getOrPut(e.a) { LinkedHashSet() }.add(e.b); near.getOrPut(e.b) { LinkedHashSet() }.add(e.a) }
        val root = group.maxWith(compareBy({ near[it]?.size ?: 0 }, { w(boxes[it]) * h(boxes[it]) }))
        val up = HashMap<Int, Int>(); val kids = HashMap<Int, List<Int>>()
        val todo = ArrayDeque(listOf(root)); val order = ArrayList<Int>()
        while (todo.isNotEmpty()) {
            val n = todo.removeFirst(); order.add(n)
            kids[n] = near[n].orEmpty().filter { it != up[n] }.sortedBy { cy(boxes[it]) }.onEach { up[it] = n; todo.add(it) }
        }
        val span = HashMap<Int, Float>()
        for (n in order.asReversed()) span[n] = max(h(boxes[n]), kids.getValue(n).sumOf { span.getValue(it).toDouble() }.toFloat() + side * 0.7f * max(0, kids.getValue(n).size - 1))
        val spots = HashMap<Int, FloatArray>(); val right = HashMap<Int, Boolean>()
        spots[root] = floatArrayOf(-w(boxes[root]) / 2, -h(boxes[root]) / 2, w(boxes[root]) / 2, h(boxes[root]) / 2)
        val apart = main * 1.3f
        fun lay(parent: Int, list: List<Int>, toRight: Boolean, gap: Float) {
            val p = spots.getValue(parent)
            var y = cy(p) - (list.sumOf { span.getValue(it).toDouble() }.toFloat() + gap * max(0, list.size - 1)) / 2
            for (k in list) {
                val s = span.getValue(k); val wide = w(boxes[k]); val high = h(boxes[k])
                val x = if (toRight) p[2] + apart else p[0] - apart - wide
                spots[k] = floatArrayOf(x, y + (s - high) / 2, x + wide, y + (s + high) / 2)
                right[k] = toRight; y += s + gap
            }
        }
        val (east, west) = kids.getValue(root).partition { cx(boxes[it]) >= cx(boxes[root]) }
        lay(root, east, true, side); lay(root, west, false, side)
        for (n in order) if (n != root) lay(n, kids.getValue(n), right.getValue(n), side * 0.7f)
        val ways = own.associateWith { i ->
            val e = edges[i]; val child = if (up[e.b] == e.a) e.b else e.a
            val r = right.getValue(child); val c = spots.getValue(child)
            val near1 = if (r) Elbow.RIGHT else Elbow.LEFT
            val lift = e.label?.let { if (e.plate) 0f else -it[1] / 2 - side * 0.1f } ?: 0f
            Way(if (child == e.b) near1 else Elbow.opposite(near1), if (child == e.b) Elbow.opposite(near1) else near1, null, floatArrayOf(if (r) c[0] - apart * 0.4f else c[2] + apart * 0.4f, cy(c) + lift))
        }
        return Block(spots, ways, around(spots.values))
    }

    // ---------------------------------------------------------------- kisi-kisi

    /** Urutan membacanya tetap: baris demi baris dari kiri ke kanan. */
    private fun grid(boxes: List<FloatArray>, loose: List<Int>, gap: Float): Block {
        val high = loose.map { h(boxes[it]) }.sorted()[loose.size / 2]; val wide = loose.map { w(boxes[it]) }.sorted()[loose.size / 2]
        val sorted = reading(loose, high * 0.6f) { boxes[it] }
        val cols = sqrt(loose.size * (high + gap) / (wide + gap) * 1.6f).roundToInt().coerceIn(1, loose.size)
        val wides = FloatArray(cols) { c -> sorted.filterIndexed { i, _ -> i % cols == c }.maxOf { w(boxes[it]) } }
        val spots = LinkedHashMap<Int, FloatArray>()
        var y = 0f
        for (list in sorted.chunked(cols)) {
            var x = 0f
            list.forEachIndexed { c, n -> spots[n] = floatArrayOf(x, y, x + w(boxes[n]), y + h(boxes[n])); x += wides[c] + gap }
            y += list.maxOf { h(boxes[it]) } + gap
        }
        return Block(spots, emptyMap(), around(spots.values))
    }

    /** [list] dalam urutan membaca: yang tingginya hampir sejajar ([slack]) dianggap satu baris. */
    fun <T> reading(list: List<T>, slack: Float, box: (T) -> FloatArray): List<T> {
        val out = ArrayList<T>(); var line = ArrayList<T>(); var top = 0f
        for (t in list.sortedBy { cy(box(it)) }) {
            if (line.isNotEmpty() && cy(box(t)) > top + slack) { out.addAll(line.sortedBy { cx(box(it)) }); line = ArrayList() }
            if (line.isEmpty()) top = cy(box(t))
            line.add(t)
        }
        return out + line.sortedBy { cx(box(it)) }
    }

    private const val SWEEPS = 8
    private const val STRAIGHTEN = 6
}
