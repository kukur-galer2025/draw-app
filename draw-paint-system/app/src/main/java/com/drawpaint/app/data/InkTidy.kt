package com.drawpaint.app.data

import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Merapikan letak tulisan tangan tanpa mengubah bentuk hurufnya: baris yang miring diluruskan, awal baris disejajarkan, dan
 * jarak antar baris disamakan. Gambar dan coretan besar dibiarkan di tempatnya.
 */
object InkTidy {
    /** Garis kertas (px halaman): garis pertama dan jaraknya. */
    class Rules(val first: Float, val gap: Float)

    /** Kotak titik-titiknya saja, tanpa tebal pena. */
    private class Item(val stroke: VectorStroke) {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        init {
            var i = 0
            while (i < stroke.points.size) {
                val x = stroke.points[i]; val y = stroke.points[i + 1]
                l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
                i += Stroke.POINT_STRIDE
            }
        }
        val h get() = b - t
        val w get() = r - l
        val cx get() = (l + r) / 2f
        val cy get() = (t + b) / 2f

        /**
         * Titik-titik terendah di sepanjang goresan (x, y berurutan), yaitu tempat pena berbalik naik setelah turun sedikitnya
         * [depth]. Di tulisan sambung hampir semuanya duduk di garis dasar, sedangkan ekor g dan y hanya sebagian kecil.
         */
        fun feet(depth: Float): List<FloatArray> {
            val p = stroke.points
            val out = ArrayList<FloatArray>()
            var low = 0; var high = 0; var falling = true
            var i = 0
            while (i < p.size) {
                val y = p[i + 1]
                if (falling) {
                    if (y >= p[low + 1]) low = i
                    else if (p[low + 1] - y > depth) { out.add(floatArrayOf(p[low], p[low + 1])); falling = false; high = i }
                } else {
                    if (y <= p[high + 1]) high = i
                    else if (y - p[high + 1] > depth) { falling = true; low = i }
                }
                i += Stroke.POINT_STRIDE
            }
            if (falling) out.add(floatArrayOf(p[low], p[low + 1]))
            return out
        }
    }

    private class Line(first: Item, depth: Float) {
        /** Huruf, dan coretan kecil (titik, tanda baca, garis bawah) yang hanya ikut barisnya. */
        val body = ArrayList<Item>()
        val small = ArrayList<Item>()
        val feet = IdentityHashMap<Item, List<FloatArray>>()
        private val base0 = ArrayList<FloatArray>()
        /** Kata yang agak melenceng dari barisnya, dengan geseran tambahannya. */
        val lift = IdentityHashMap<Item, Float>()
        var l = first.l; var t = first.t; var r = first.r; var b = first.b
        var angle = 0f; var cx = 0f; var cy = 0f; var dx = 0f; var dy = 0f
        /** Garis dasar setelah diluruskan. */
        var base = 0f
        val all get() = body + small
        var height = first.h
        /** Cukup panjang untuk disebut tulisan. */
        val real get() = r - l > height * 2.5f && base0.size >= 3

        init { add(first, depth) }

        fun add(i: Item, depth: Float) {
            body.add(i)
            l = min(l, i.l); t = min(t, i.t); r = max(r, i.r); b = max(b, i.b)
            height = median(body.map { it.h })
            feet[i] = i.feet(depth).also(base0::addAll)
        }

        /** Tinggi garis dasar di sekitar [x], mengikuti baris yang miring. */
        fun baseAt(x: Float): Float {
            val near = base0.sortedBy { abs(it[0] - x) }.take(NEAR)
            val slopes = ArrayList<Float>()
            if (near.size >= 4) for (a in near.indices) for (b in a + 1 until near.size) {
                val dx = near[b][0] - near[a][0]
                if (abs(dx) > height * 0.8f) slopes.add((near[b][1] - near[a][1]) / dx)
            }
            val slope = if (slopes.size < 4) 0f else median(slopes)
            return median(near.map { it[1] + slope * (x - it[0]) })
        }
        fun distance(i: Item): Float = body.minOf { max(0f, max(it.l - i.r, i.l - it.r)) }
        /** Jauh dari [i], supaya jaraknya tidak perlu dihitung huruf demi huruf. */
        fun far(i: Item, size: Float) = i.cy < t - size * 4f || i.cy > b + size * 4f || i.l > r + size * 5f || i.r < l - size * 5f

        fun turned(x: Float, y: Float, out: FloatArray) {
            val c = cos(angle); val s = sin(angle)
            out[0] = cx + (x - cx) * c - (y - cy) * s
            out[1] = cy + (x - cx) * s + (y - cy) * c
        }
    }

    /**
     * Goresan yang perlu digeser dan penggantinya. [marks] = stabilo di belakang tulisan, ikut baris yang ditandainya.
     * [width] = lebar halaman; baris tidak digeser keluar dari situ.
     */
    fun plan(ink: List<VectorStroke>, marks: List<VectorStroke> = emptyList(), rules: Rules? = null, width: Float = Float.MAX_VALUE): Map<VectorStroke, VectorStroke> {
        // Potongan pendek (angka, label) hanya ikut dirapikan kalau menjadi bagian dari tulisan yang lebih panjang.
        val texts = blocks(lines(ink.filter(::written).map(::Item)).filter(::straighten)).filter { block -> block.any { it.real } }
        texts.forEach { block -> alignLeft(block, width); space(block, rules) }
        val lines = texts.flatten()
        val out = IdentityHashMap<VectorStroke, VectorStroke>()
        for (line in lines) for (i in line.all) move(line, i)?.let { out[i.stroke] = it }
        for (m in marks.filter(::written).map(::Item)) {
            fun off(l: Line) = abs(l.baseAt(m.cx) - l.height * 0.5f - m.cy)
            val line = lines.filter { l -> l.r > m.l && l.l < m.r && l.body.any { it.r > m.l && it.l < m.r } }.minByOrNull(::off) ?: continue
            if (off(line) < line.height * 1.2f) move(line, m)?.let { out[m.stroke] = it }
        }
        return out
    }

    private fun written(s: VectorStroke) = !s.erase && s.obj == null && s.points.size >= Stroke.POINT_STRIDE

    private fun lines(items: List<Item>): List<Line> {
        val sizes = items.map { it.h }.filter { it > 2f }
        if (sizes.isEmpty()) return emptyList()
        val h = median(sizes).coerceAtLeast(8f)
        val lines = ArrayList<Line>()
        val small = ArrayList<Item>()
        for (i in items) {
            if (i.h < h * SMALL) { small.add(i); continue }
            // Jauh lebih besar dari hurufnya: gambar, kotak, atau panah.
            if (i.h > h * HUGE || i.w > h * 14f && i.h > h * 2.5f) continue
            val feet = i.feet(h * DEPTH)
            var best: Line? = null; var least = Float.MAX_VALUE
            for (l in lines) {
                val size = max(h, l.height)
                if (l.far(i, size)) continue
                val gap = l.distance(i)
                if (gap >= size * 5f) continue
                // Duduk di garis dasarnya, atau hanya ekornya yang turun (goresan kedua huruf y).
                val foot = feet.minOf { abs(it[1] - l.baseAt(it[0])) }
                val middle = i.cy - l.baseAt(i.cx)
                if (foot >= size * 0.8f && (middle < -size * 1.3f || middle > size * 0.5f)) continue
                val cost = min(foot, abs(middle + size * 0.4f)) + gap * 0.15f
                if (cost < least) { least = cost; best = l }
            }
            if (best != null) best.add(i, h * DEPTH) else lines.add(Line(i, h * DEPTH))
        }
        // Tanda petik, aksen, atau pangkat yang berdiri sendiri bukan baris; ikut tulisan di dekatnya.
        for (s in lines.filter { it.body.size <= 2 && it.r - it.l < h * 2.5f }) {
            val home = lines.filter { l ->
                l.body.size >= 4 && l !== s && s.body.all { i -> (i.cy - l.baseAt(i.cx)) / max(h, l.height) in -2.2f..1.2f && l.distance(i) < h * 1.5f }
            }.minByOrNull { l -> s.body.sumOf { abs(it.cy - l.baseAt(it.cx)).toDouble() } } ?: continue
            lines.remove(s); home.small.addAll(s.body)
        }
        for (i in small) {
            fun off(l: Line) = abs(l.baseAt(i.cx) - max(h, l.height) * 0.5f - i.cy)
            lines.filter { l -> !l.far(i, max(h, l.height)) && l.distance(i) < h * 4f && off(l) < max(h, l.height) * 1.2f }
                .minByOrNull { off(it) + it.distance(i) * 0.3f }?.small?.add(i)
        }
        return lines.sortedBy { l -> median(l.body.map { it.cy }) }
    }

    /** Luruskan [line]. False = bukan baris tulisan, atau memang sengaja miring: dibiarkan seluruhnya. */
    private fun straighten(line: Line): Boolean {
        val h = line.height
        line.cx = (line.l + line.r) / 2f
        line.cy = median(line.body.map { it.cy })
        val all = line.feet.values.flatten()
        // Kemiringan baris = nilai tengah kemiringan antar titik dasarnya, jadi sedikit ekor huruf tidak ikut menariknya.
        val sorted = all.sortedBy { it[0] }
        val some = if (sorted.size <= MAX_FEET) sorted else List(MAX_FEET) { sorted[it * sorted.size / MAX_FEET] }
        val slopes = ArrayList<Float>()
        for (a in some.indices) for (b in a + 1 until some.size) {
            val dx = some[b][0] - some[a][0]
            if (abs(dx) >= h * 2f) slopes.add((some[b][1] - some[a][1]) / dx)
        }
        val slope = if (slopes.size < 6) 0f else median(slopes)
        // Terlalu miring untuk tidak disengaja, misalnya tulisan di samping diagram.
        if (abs(slope) > MAX_SLOPE) return false
        line.angle = -atan(slope)
        val at = FloatArray(2)
        fun level(p: FloatArray): Float { line.turned(p[0], p[1], at); return at[1] }
        val levels = all.map(::level)
        line.base = median(levels)
        // Tulisan duduk di garis dasarnya. Yang bertebaran atau bertumpuk-tumpuk adalah gambar dari coretan kecil.
        if (all.size >= 5 && median(levels.map { abs(it - line.base) }) > h * 0.22f) return false
        if (line.body.size >= 5 && line.body.sumOf { it.w.toDouble() } > (line.r - line.l) * 2.5) return false
        // Huruf ditulis berurutan ke kanan; coretan gambar bolak-balik.
        if (line.body.size >= 6 && line.body.zipWithNext().count { (a, b) -> b.cx > a.cx } < (line.body.size - 1) * 0.6f) return false
        for (word in words(line.body, h)) {
            val own = word.flatMap { line.feet.getValue(it) }.map(::level)
            if (own.size < 3) continue
            val off = median(own) - line.base
            if (abs(off) > h * 0.06f && abs(off) < h * 0.7f) word.forEach { line.lift[it] = -off }
        }
        // Titik dan tanda baca ikut kata yang paling dekat.
        if (line.lift.isNotEmpty()) for (i in line.small) {
            val near = line.body.minByOrNull { max(0f, max(it.l - i.r, i.l - it.r)) + abs(it.cx - i.cx) * 0.1f }
            line.lift[near]?.let { line.lift[i] = it }
        }
        return true
    }

    private fun words(body: List<Item>, h: Float): List<List<Item>> {
        val row = body.sortedBy { it.l }
        // Jarak ke huruf sebelumnya; spasi antar kata jauh lebih lebar dari jarak antar huruf penulisnya.
        val gaps = FloatArray(row.size)
        var right = row.first().r
        for (i in 1 until row.size) { gaps[i] = row[i].l - right; right = max(right, row[i].r) }
        val space = max(h * 0.7f, median(gaps.filter { it > 0f }) * 2.2f)
        val out = arrayListOf(arrayListOf(row.first()))
        for (i in 1 until row.size) if (gaps[i] > space) out.add(arrayListOf(row[i])) else out.last().add(row[i])
        return out
    }

    /** Baris-baris yang bertumpuk menjadi satu paragraf atau satu kolom. */
    private fun blocks(lines: List<Line>): List<List<Line>> {
        val blocks = ArrayList<ArrayList<Line>>()
        for (l in lines) {
            val home = blocks.lastOrNull { b ->
                val p = b.last()
                min(l.r, p.r) - max(l.l, p.l) > min(l.r - l.l, p.r - p.l) * 0.3f && l.cy - p.cy < max(l.height, p.height) * 6f
            }
            if (home != null) home.add(l) else blocks.add(arrayListOf(l))
        }
        return blocks
    }

    private fun alignLeft(block: List<Line>, width: Float) {
        val at = FloatArray(2)
        class Edge(val line: Line) {
            val x = line.all.minOf { line.turned(it.l, it.cy, at); at[0] }
            val right = line.all.maxOf { line.turned(it.r, it.cy, at); at[0] }
            val mid get() = (x + right) / 2f
        }
        var rest = block.map(::Edge)
        // Awal baris yang berdekatan disejajarkan; baris yang menjorok punya sejajarnya sendiri.
        while (rest.size > 1) {
            val group = rest.map { e -> rest.filter { abs(it.x - e.x) < max(e.line.height, it.line.height) * 0.9f } }.maxBy { it.size }
            if (group.size < 2) return
            // Yang rata tengah (judul, label di dalam kotak) memang tidak sejajar di kiri.
            val centered = spread(group.map { it.mid }) < spread(group.map { it.x }) * 0.5f
            if (!centered) {
                val x = median(group.map { it.x })
                group.forEach { e -> e.line.dx = min(x - e.x, max(0f, width - e.right)) }
            }
            rest = rest.filter { it !in group }
        }
    }

    private fun space(block: List<Line>, rules: Rules?) {
        if (rules != null && rules.gap > 4f && onRules(block, rules)) return
        if (block.size < 3) return
        val gaps = block.zipWithNext { a, b -> b.base - a.base }
        val m = median(gaps)
        if (m <= 0f) return
        // Baris kosong di antaranya tetap ada. Jarak yang memang berbeda (pecahan, judul) memutus bagian yang diratakan.
        var from = 0
        val steps = IntArray(block.size)
        fun settle(to: Int) {
            if (to - from >= 2) {
                val a = block[from]; val b = block[to]
                val n = (steps[to] - steps[from]).toFloat()
                for (i in from + 1 until to) block[i].dy = a.base + (b.base - a.base) * (steps[i] - steps[from]) / n - block[i].base
            }
            from = to + 1
        }
        gaps.forEachIndexed { i, g ->
            val n = (g / m).roundToInt().coerceAtLeast(1)
            if (abs(g - n * m) > m * 0.35f) settle(i)
            steps[i + 1] = steps[i] + n
        }
        settle(block.lastIndex)
    }

    /** Dudukkan garis dasar di garis kertas. False = tulisannya tidak mengikuti garis kertas, misalnya jauh lebih rapat. */
    private fun onRules(block: List<Line>, rules: Rules): Boolean {
        val rows = block.map { ((it.base - rules.first) / rules.gap).roundToInt() }
        if (rows.zipWithNext().any { (a, b) -> b <= a } || block.any { it.height > rules.gap * 1.6f }) return false
        block.forEachIndexed { i, l -> l.dy = rules.first + rows[i] * rules.gap - l.base }
        return true
    }

    private fun move(line: Line, i: Item): VectorStroke? {
        val dy = line.dy + (line.lift[i] ?: 0f)
        val p = i.stroke.points.copyOf()
        val at = FloatArray(2)
        var far = 0f
        var k = 0
        while (k < p.size) {
            line.turned(p[k], p[k + 1], at)
            val x = at[0] + line.dx; val y = at[1] + dy
            far = max(far, max(abs(x - p[k]), abs(y - p[k + 1])))
            p[k] = x; p[k + 1] = y
            k += Stroke.POINT_STRIDE
        }
        return if (far < 0.75f) null else i.stroke.copy(points = p)
    }

    private fun median(v: List<Float>): Float = if (v.isEmpty()) 0f else v.sorted()[v.size / 2]
    private fun spread(v: List<Float>): Float = v.max() - v.min()

    private const val NEAR = 8
    /** Naik sejauh ini (bagian dari tinggi huruf) baru dianggap berbalik. */
    private const val DEPTH = 0.3f
    private const val SMALL = 0.35f
    private const val HUGE = 4f
    private const val MAX_SLOPE = 0.45f
    private const val MAX_FEET = 120
}
