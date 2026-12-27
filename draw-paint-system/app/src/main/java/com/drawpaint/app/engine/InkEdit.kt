package com.drawpaint.app.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Perhitungan murni untuk menyunting tinta vektor: penghapus, gestur pen, dan perubahan yang dikirim ke kolaborator.
 * Tidak menyentuh GL, jadi bisa diuji tanpa perangkat.
 */

/**
 * Penanda goresan yang sama di semua perangkat: benih, titik pertama, dan jumlah titik.
 * Koordinat goresan dikirim dibulatkan 0,1 px, jadi titik pertamanya dibandingkan dengan sedikit kelonggaran.
 */
class StrokeKey(val seed: Long, val x: Float, val y: Float, val points: Int) {
    fun matches(s: VectorStroke): Boolean =
        points > 0 && s.seed == seed && s.points.size / Stroke.POINT_STRIDE == points &&
            abs(s.points[0] - x) <= TOLERANCE && abs(s.points[1] - y) <= TOLERANCE

    companion object {
        private const val TOLERANCE = 0.6f

        fun of(s: VectorStroke): StrokeKey? =
            if (s.points.size < Stroke.POINT_STRIDE) null else StrokeKey(s.seed, s.points[0], s.points[1], s.points.size / Stroke.POINT_STRIDE)
    }
}

/** Perubahan isi satu layer vektor: goresan yang hilang dan goresan yang menggantikannya. */
class InkChange(val layerId: String, val layerName: String, val removed: List<VectorStroke>, val added: List<VectorStroke>)

/** Jarak dan irisan goresan dengan ujung penghapus. */
object InkHit {
    /** Jarak titik ([px], [py]) ke ruas garis a-b. */
    fun pointSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-9f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + dx * t), py - (ay + dy * t))
    }

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    /** Jarak terdekat dua ruas garis; 0 bila berpotongan. */
    fun segments(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float): Float {
        val d1 = cross(ax, ay, bx, by, cx, cy); val d2 = cross(ax, ay, bx, by, dx, dy)
        val d3 = cross(cx, cy, dx, dy, ax, ay); val d4 = cross(cx, cy, dx, dy, bx, by)
        if (((d1 > 0f) != (d2 > 0f)) && ((d3 > 0f) != (d4 > 0f)) && d1 != 0f && d2 != 0f && d3 != 0f && d4 != 0f) return 0f
        return min(
            min(pointSegment(ax, ay, cx, cy, dx, dy), pointSegment(bx, by, cx, cy, dx, dy)),
            min(pointSegment(cx, cy, ax, ay, bx, by), pointSegment(dx, dy, ax, ay, bx, by)),
        )
    }

    /**
     * Goresan [s] tersentuh ujung penghapus berjari-jari [radius] yang bergerak dari a ke b. Yang diukur ruas garisnya,
     * bukan hanya titiknya: garis lurus hanya punya dua titik.
     */
    fun touches(s: VectorStroke, ax: Float, ay: Float, bx: Float, by: Float, radius: Float): Boolean {
        val reach = radius + s.brush.size * 0.5f
        val box = s.box ?: return false
        if (max(ax, bx) + radius < box[0] || min(ax, bx) - radius > box[2] || max(ay, by) + radius < box[1] || min(ay, by) - radius > box[3]) return false
        val p = s.points
        val st = Stroke.POINT_STRIDE
        if (p.size < 2 * st) return pointSegment(p[0], p[1], ax, ay, bx, by) <= reach
        var i = 0
        while (i + st < p.size) {
            if (segments(p[i], p[i + 1], p[i + st], p[i + st + 1], ax, ay, bx, by) <= reach) return true
            i += st
        }
        return false
    }

    /**
     * Bagian goresan yang memenuhi [test], diukur sepanjang garisnya (0..1). Titik goresan lebih rapat di bagian yang
     * ditulis pelan, jadi menghitung titik saja tidak adil.
     */
    fun fraction(points: FloatArray, step: Float, test: (Float, Float) -> Boolean): Float {
        val st = Stroke.POINT_STRIDE
        if (points.size < st) return 0f
        var total = 1; var hit = if (test(points[0], points[1])) 1 else 0
        var i = 0
        var carry = 0f
        while (i + st < points.size) {
            val x0 = points[i]; val y0 = points[i + 1]; val dx = points[i + st] - x0; val dy = points[i + st + 1] - y0
            val len = hypot(dx, dy)
            var d = step - carry
            while (d <= len && len > 0f) {
                total++
                if (test(x0 + dx * d / len, y0 + dy * d / len)) hit++
                d += step
            }
            carry = (carry + len) % step
            i += st
        }
        return hit.toFloat() / total
    }

    fun length(points: FloatArray, stride: Int = Stroke.POINT_STRIDE): Float {
        var len = 0f
        var i = 0
        while (i + stride < points.size) { len += hypot(points[i + stride] - points[i], points[i + stride + 1] - points[i + 1]); i += stride }
        return len
    }
}

/** Penghapus sebagian: goresan dipotong tepat di tepi ujung penghapus. */
object InkCut {
    /** Tepi goresan tebal ikut terpotong: garis tengahnya dianggap tersentuh sedikit lebih awal. */
    private const val EDGE = 0.35f
    /** Sisa potongan sependek ini (kali tebal garis) dibuang supaya tidak tertinggal bintik. */
    private const val CRUMB = 0.25f

    /**
     * Buang bagian [s] yang dilewati ujung penghapus berjari-jari [radius] dari a ke b.
     * null = tidak tersentuh, daftar kosong = habis terhapus.
     */
    fun cut(s: VectorStroke, ax: Float, ay: Float, bx: Float, by: Float, radius: Float): List<VectorStroke>? {
        val r = radius + s.brush.size * EDGE
        val box = s.box ?: return null
        if (max(ax, bx) + r < box[0] || min(ax, bx) - r > box[2] || max(ay, by) + r < box[1] || min(ay, by) - r > box[3]) return null
        val p = s.points
        val st = Stroke.POINT_STRIDE
        val n = p.size / st
        if (n == 1) return if (InkHit.pointSegment(p[0], p[1], ax, ay, bx, by) <= r) emptyList() else null

        val out = ArrayList<VectorStroke>()
        var cur = PointList()
        var count = 0
        var touched = false
        fun add(i: Int, t: Float) {
            val a = i * st; val b = min(i + 1, n - 1) * st
            fun mix(k: Int) = p[a + k] + (p[b + k] - p[a + k]) * t
            cur.add(mix(0), mix(1), mix(2), mix(3), mix(4)); count++
        }
        fun flush() {
            if (count >= 2) {
                val pts = cur.toArray()
                if (InkHit.length(pts) >= max(1f, s.brush.size * CRUMB)) out.add(s.copy(points = pts))
            }
            cur = PointList(); count = 0
        }
        val iv = FloatArray(2)
        for (i in 0 until n - 1) {
            if (!inside(p[i * st], p[i * st + 1], p[(i + 1) * st], p[(i + 1) * st + 1], ax, ay, bx, by, r, iv)) {
                if (count == 0) add(i, 0f)
                add(i, 1f)
                continue
            }
            touched = true
            if (iv[0] > 0f) {
                if (count == 0) add(i, 0f)
                add(i, iv[0])
            }
            flush()
            if (iv[1] < 1f) { add(i, iv[1]); add(i, 1f) }
        }
        flush()
        return if (touched) out else null
    }

    /**
     * Bagian ruas p-q (0..1) yang berada di dalam kapsul a-b berjari-jari [r]. Kapsul cembung, jadi irisannya selalu satu
     * selang: gabungan irisan dengan dua lingkaran ujung dan persegi di antaranya.
     */
    private fun inside(px: Float, py: Float, qx: Float, qy: Float, ax: Float, ay: Float, bx: Float, by: Float, r: Float, out: FloatArray): Boolean {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        fun join(a: Float, b: Float) { if (b >= a) { lo = min(lo, a); hi = max(hi, b) } }
        val dx = qx - px; val dy = qy - py
        val dd = dx * dx + dy * dy
        fun circle(cx: Float, cy: Float) {
            val fx = px - cx; val fy = py - cy
            if (dd < 1e-9f) { if (hypot(fx, fy) <= r) join(0f, 1f); return }
            val b = fx * dx + fy * dy
            val disc = b * b - dd * (fx * fx + fy * fy - r * r)
            if (disc < 0f) return
            val q = sqrt(disc)
            join((-b - q) / dd, (-b + q) / dd)
        }
        circle(ax, ay)
        circle(bx, by)
        val ex = bx - ax; val ey = by - ay
        val len = hypot(ex, ey)
        if (len > 1e-4f) {
            val ux = ex / len; val uy = ey / len
            // Sepanjang kapsul: 0..len; tegak lurus: -r..r.
            var t0 = -Float.MAX_VALUE; var t1 = Float.MAX_VALUE
            fun clip(at: Float, v: Float, min: Float, max: Float) {
                if (abs(v) < 1e-9f) { if (at < min || at > max) { t0 = 1f; t1 = 0f }; return }
                val a = (min - at) / v; val b = (max - at) / v
                t0 = max(t0, min(a, b)); t1 = min(t1, max(a, b))
            }
            clip((px - ax) * ux + (py - ay) * uy, dx * ux + dy * uy, 0f, len)
            clip((px - ax) * -uy + (py - ay) * ux, dx * -uy + dy * ux, -r, r)
            join(t0, t1)
        }
        lo = max(0f, lo); hi = min(1f, hi)
        if (hi <= lo) return false
        out[0] = lo; out[1] = hi
        return true
    }
}

/**
 * Gestur dengan pen: coret bolak-balik di atas tulisan untuk menghapusnya, atau lingkari tulisan lalu ketuk untuk memilihnya.
 * Semua ambang dalam milimeter kertas ([mm] = piksel per milimeter), jadi sama di semua ukuran dan resolusi halaman.
 */
object PenGestures {
    /** Satu lintasan coretan yang digoreskan cepat paling lama segini (ms); menggambar gelombang atau mengarsir lebih pelan. */
    private const val FAST_MS = 160f

    /**
     * Coretan bolak-balik: garisnya ([line], x-y) dan selubung luarnya ([hull]). [along] = panjang lintasannya, [across] =
     * lebar yang disapunya, [passMs] = lama satu lintasan.
     */
    class Scribble(val line: FloatArray, val hull: FloatArray, val along: Float, val across: Float, passes: Int, val passMs: Float, mm: Float) {
        private val advance = across / passes
        /** Lintasannya rapat, bukan zigzag renggang yang mirip tulisan sambung. */
        val dense = advance <= 0.2f * along
        private val reach = (1.3f * advance).coerceIn(1.2f * mm, 4f * mm)
        private val margin = min(0.6f * mm, 0.12f * min(along, across))
        private val box = boxOf(line)

        fun covers(x: Float, y: Float): Boolean {
            if (x < box[0] || x > box[2] || y < box[1] || y > box[3]) return false
            // Harus benar-benar di dalam coretan: bingkai yang sedang diarsir berada di tepinya dan tidak ikut terhapus.
            if (insideBy(hull, x, y) < margin) return false
            var i = 0
            while (i + 3 < line.size) {
                if (InkHit.pointSegment(x, y, line[i], line[i + 1], line[i + 2], line[i + 3]) <= reach) return true
                i += 2
            }
            return false
        }

        fun touchesBox(b: FloatArray) = b[2] >= box[0] && b[0] <= box[2] && b[3] >= box[1] && b[1] <= box[3]
    }

    /** Kenali coretan bolak-balik; null bila goresan ini tulisan biasa. */
    fun scribble(points: FloatArray, mm: Float): Scribble? {
        val line = thin(points, 0.25f * mm)
        val n = line.size / 2
        if (n < 8) return null
        val length = InkHit.length(line, 2)
        if (length < 15f * mm) return null
        // Arah utama garis bolak-balik: rata-rata arah ruas dengan sudut digandakan (maju dan mundur dianggap searah).
        var c2 = 0f; var s2 = 0f
        for (i in 0 until n - 1) {
            val dx = line[i * 2 + 2] - line[i * 2]; val dy = line[i * 2 + 3] - line[i * 2 + 1]
            val len = hypot(dx, dy); val a = 2f * atan2(dy, dx)
            c2 += len * cos(a); s2 += len * sin(a)
        }
        if (hypot(c2, s2) < 0.4f * length) return null
        val axis = atan2(s2, c2) / 2f
        val ux = cos(axis); val uy = sin(axis)
        var aMin = Float.MAX_VALUE; var aMax = -Float.MAX_VALUE; var bMin = Float.MAX_VALUE; var bMax = -Float.MAX_VALUE
        for (i in 0 until n) {
            val a = line[i * 2] * ux + line[i * 2 + 1] * uy; val b = line[i * 2 + 1] * ux - line[i * 2] * uy
            aMin = min(aMin, a); aMax = max(aMax, a); bMin = min(bMin, b); bMax = max(bMax, b)
        }
        val along = aMax - aMin; val across = bMax - bMin
        if (along < 2.5f * mm) return null
        // Jumlah lintasan: arah berbalik bila mundur lebih dari sepertiga lebar coretan.
        val back = max(0.3f * along, 0.8f * mm)
        var passes = 1; var dir = 0; var extreme = line[0] * ux + line[1] * uy
        for (i in 1 until n) {
            val a = line[i * 2] * ux + line[i * 2 + 1] * uy
            when {
                dir == 0 -> if (abs(a - extreme) > back) { dir = if (a > extreme) 1 else -1; extreme = a }
                dir > 0 -> if (a > extreme) extreme = a else if (extreme - a > back) { passes++; dir = -1; extreme = a }
                else -> if (a < extreme) extreme = a else if (a - extreme > back) { passes++; dir = 1; extreme = a }
            }
        }
        val s = Scribble(line, hull(line), along, across, passes, points[points.size - 1] / passes, mm)
        // Rapat: cukup lima lintasan, atau delapan bila sependek huruf (huruf m yang ditimpakan bukan coretan). Renggang mirip
        // tulisan sambung atau gelombang: harus lebih tinggi dari huruf dan digoreskan cepat.
        val ok = if (s.dense) passes >= if (along >= 4.5f * mm) 5 else 8
        else passes >= 7 && across / passes <= 0.35f * along && along >= 4.5f * mm && s.passMs <= FAST_MS
        return s.takeIf { ok }
    }

    /** Goresan di [strokes] yang dicoret [points]; kosong bila tidak ada, atau bila menimpanya jelas bukan untuk menghapus. */
    fun scribbled(points: FloatArray, strokes: List<VectorStroke>, mm: Float): List<VectorStroke> {
        if (strokes.isEmpty()) return emptyList()
        val s = scribble(points, mm) ?: return emptyList()
        val step = max(1f, 0.4f * mm)
        val hit = strokes.filter { v ->
            val b = v.box
            // Stabilo: coretannya harus selebar stabilonya, supaya menulis di atasnya tidak menghapusnya.
            b != null && !v.erase && s.along >= v.brush.size && s.touchesBox(b) && InkHit.fraction(v.points, step) { x, y -> s.covers(x, y) } >= 0.55f
        }
        val drawing = hit.isEmpty() ||
            // Mengarsir dua kali di tempat yang sama.
            hit.all { scribble(it.points, mm)?.dense == true } ||
            // Gelombang yang digambar pelan di atas sumbu grafik atau garis tabel.
            (s.passMs > FAST_MS && hit.any { straight(it, 0.5f * s.across) }) ||
            // Menebalkan tulisan: hampir seluruh garisnya menempel di goresan lama.
            traces(s.line, hit, 0.6f * mm)
        return if (drawing) emptyList() else hit
    }

    private fun straight(v: VectorStroke, atLeast: Float): Boolean {
        val p = v.points; val n = p.size
        val chord = hypot(p[n - Stroke.POINT_STRIDE] - p[0], p[n - Stroke.POINT_STRIDE + 1] - p[1])
        return chord >= atLeast && chord >= 0.96f * InkHit.length(p)
    }

    private fun traces(line: FloatArray, over: List<VectorStroke>, gap: Float): Boolean {
        val st = Stroke.POINT_STRIDE
        var near = 0
        for (i in 0 until line.size / 2) {
            val x = line[i * 2]; val y = line[i * 2 + 1]
            if (over.any { v ->
                    val reach = gap + v.brush.size * 0.5f
                    val b = v.box!!
                    if (x < b[0] - reach || x > b[2] + reach || y < b[1] - reach || y > b[3] + reach) return@any false
                    val p = v.points
                    var k = 0
                    while (k + st < p.size) { if (InkHit.pointSegment(x, y, p[k], p[k + 1], p[k + st], p[k + st + 1]) <= reach) return@any true; k += st }
                    false
                }) near++
        }
        return near >= 0.85f * (line.size / 2)
    }

    /** Goresan yang menutup diri, sebagai poligon (x-y); null bila bukan lingkaran bebas. */
    fun loop(points: FloatArray, mm: Float): FloatArray? {
        val line = thin(points, 0.4f * mm)
        val n = line.size / 2
        if (n < 8) return null
        val at = FloatArray(n)
        for (i in 1 until n) at[i] = at[i - 1] + hypot(line[i * 2] - line[i * 2 - 2], line[i * 2 + 1] - line[i * 2 - 1])
        val length = at[n - 1]
        if (length < 15f * mm) return null
        // Ujungnya sering bertumpuk atau kurang sedikit: cari pasangan titik terdekat di awal dan akhir.
        var best = Float.MAX_VALUE; var from = 0; var to = n - 1
        for (i in 0 until n) {
            if (at[i] > 0.2f * length) break
            for (j in n - 1 downTo 0) {
                if (at[j] < 0.7f * length) break
                val d = hypot(line[i * 2] - line[j * 2], line[i * 2 + 1] - line[j * 2 + 1])
                if (d < best) { best = d; from = i; to = j }
            }
        }
        if (best > max(2.5f * mm, 0.12f * length)) return null
        val poly = line.copyOfRange(from * 2, (to + 1) * 2)
        val area = abs(area(poly))
        if (area < 25f * mm * mm) return null
        // Cukup membulat: melingkari satu baris panjang masih boleh, garis yang bolak-balik tidak.
        val round = at[to] - at[from] + best
        if (round * round / (4f * PI.toFloat() * area) > 9f) return null
        if (abs(turning(poly, 1.5f * mm)) !in 1.5f * PI.toFloat()..2.7f * PI.toFloat()) return null
        return poly
    }

    /** Goresan di dalam poligon [poly] (sebagian besar panjangnya di dalam), kecuali [except]. */
    fun enclosed(poly: FloatArray, strokes: List<VectorStroke>, mm: Float, except: (VectorStroke) -> Boolean = { false }): List<VectorStroke> {
        val box = boxOf(poly)
        return strokes.filter { v ->
            val b = v.box
            b != null && !v.erase && b[2] >= box[0] && b[0] <= box[2] && b[3] >= box[1] && b[1] <= box[3] && !except(v) &&
                InkHit.fraction(v.points, max(1f, 0.4f * mm)) { x, y -> contains(poly, x, y) } >= 0.6f
        }
    }

    fun contains(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = poly.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = poly[i * 2 + 1]; val yj = poly[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (poly[j * 2] - poly[i * 2]) * (y - yi) / (yj - yi) + poly[i * 2]) inside = !inside
            j = i
        }
        return inside
    }

    // ---------------------------------------------------------------- alat bantu

    /** Titik x-y tanpa yang jaraknya kurang dari [gap]; titik terakhir selalu ikut. */
    private fun thin(points: FloatArray, gap: Float): FloatArray {
        val st = Stroke.POINT_STRIDE
        val n = points.size / st
        if (n == 0) return FloatArray(0)
        val out = ArrayList<Float>(n * 2)
        out.add(points[0]); out.add(points[1])
        for (i in 1 until n) {
            val x = points[i * st]; val y = points[i * st + 1]
            val d = hypot(x - out[out.size - 2], y - out[out.size - 1])
            if (d >= gap || (i == n - 1 && d > 0f)) { out.add(x); out.add(y) }
        }
        return out.toFloatArray()
    }

    private fun boxOf(xy: FloatArray): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in 0 until xy.size / 2) {
            b[0] = min(b[0], xy[i * 2]); b[1] = min(b[1], xy[i * 2 + 1]); b[2] = max(b[2], xy[i * 2]); b[3] = max(b[3], xy[i * 2 + 1])
        }
        return b
    }

    private fun area(poly: FloatArray): Float {
        // Relatif ke titik pertama: koordinat halaman ribuan piksel, kuadratnya menghabiskan ketelitian Float.
        val ox = poly[0]; val oy = poly[1]
        var a = 0f
        val n = poly.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            a += (poly[i * 2] - ox) * (poly[j * 2 + 1] - oy) - (poly[j * 2] - ox) * (poly[i * 2 + 1] - oy)
        }
        return a / 2f
    }

    /** Jumlah belokan (radian, bertanda) mengelilingi poligon; satu putaran penuh = 2 pi. */
    private fun turning(poly: FloatArray, step: Float): Float {
        val pts = ArrayList<Float>()
        pts.add(poly[0]); pts.add(poly[1])
        for (i in 1 until poly.size / 2) {
            if (hypot(poly[i * 2] - pts[pts.size - 2], poly[i * 2 + 1] - pts[pts.size - 1]) >= step) { pts.add(poly[i * 2]); pts.add(poly[i * 2 + 1]) }
        }
        val n = pts.size / 2
        if (n < 4) return 0f
        var sum = 0f
        for (i in 0 until n) {
            val a = i * 2; val b = (i + 1) % n * 2; val c = (i + 2) % n * 2
            var d = atan2(pts[c + 1] - pts[b + 1], pts[c] - pts[b]) - atan2(pts[b + 1] - pts[a + 1], pts[b] - pts[a])
            while (d > PI) d -= 2f * PI.toFloat()
            while (d < -PI) d += 2f * PI.toFloat()
            sum += d
        }
        return sum
    }

    /** Selubung cembung (berlawanan arah jarum jam di koordinat matematika). */
    private fun hull(xy: FloatArray): FloatArray {
        val pts = (0 until xy.size / 2).map { xy[it * 2] to xy[it * 2 + 1] }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (pts.size < 3) return xy.copyOf()
        fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>) =
            (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val h = ArrayList<Pair<Float, Float>>()
        for (pass in 0..1) {
            val start = h.size
            for (p in if (pass == 0) pts else pts.asReversed()) {
                while (h.size >= start + 2 && cross(h[h.size - 2], h[h.size - 1], p) <= 0f) h.removeAt(h.size - 1)
                h.add(p)
            }
            h.removeAt(h.size - 1)
        }
        return FloatArray(h.size * 2) { if (it % 2 == 0) h[it / 2].first else h[it / 2].second }
    }

    /** Jarak titik ke tepi selubung cembung; negatif bila di luar. */
    private fun insideBy(hull: FloatArray, x: Float, y: Float): Float {
        val n = hull.size / 2
        if (n < 3) return -1f
        var d = Float.MAX_VALUE
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ex = hull[j * 2] - hull[i * 2]; val ey = hull[j * 2 + 1] - hull[i * 2 + 1]
            val len = hypot(ex, ey)
            if (len < 1e-6f) continue
            d = min(d, (ex * (y - hull[i * 2 + 1]) - ey * (x - hull[i * 2])) / len)
        }
        return d
    }
}
