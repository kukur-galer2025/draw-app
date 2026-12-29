package com.drawpaint.app.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

enum class LineStyle { SOLID, DASHED, DOTTED }

/** Ujung garis. */
enum class Tip { NONE, ARROW, SOLID, DOT, BAR }

/** Gaya satu bentuk di halaman ([PageObject.shape]). Semua ukuran dalam px dokumen; semuanya bisa diubah lagi kapan saja. */
data class ShapeSpec(
    val kind: ShapeKind,
    val color: Int,
    val line: Float,
    /** Warna isinya; 0 = kosong. */
    val fill: Int = 0,
    val style: LineStyle = LineStyle.SOLID,
    val start: Tip = Tip.NONE,
    val end: Tip = Tip.NONE,
    /** Kebulatan sudut: 0 = lancip, 1 = sebulat mungkin. */
    val corner: Float = 0f,
    /** Lengkungan garis: jarak titik tengahnya dari garis lurus, kali panjangnya. */
    val bend: Float = 0f,
    val rows: Int = 3,
    val cols: Int = 3,
    /** Perbandingan lebar kolom dan tinggi baris tabel; kosong = semuanya sama. */
    val wide: List<Float> = emptyList(),
    val tall: List<Float> = emptyList(),
    /** Baris pertama tabel adalah judulnya. */
    val head: Boolean = false,
    /** Lihat [BrushSettings.px]: ujung panah dan putus-putusnya sama besarnya di papan tulis. */
    val px: Float = 1f,
    /**
     * Garis siku: sudut-sudutnya (lihat [Elbow]); null = lurus atau melengkung. [bend]-nya menjadi geseran ruas tengahnya, kali
     * panjang garisnya.
     */
    val elbow: List<Float>? = null,
    /** Bingkai: persegi panjang bernama yang menandai satu bagian papan tulis. Isinya ikut saat bingkainya digeser. */
    val frame: Boolean = false,
) {
    /** Garis dan panah: diatur dari kedua ujungnya, bukan dari kotaknya. */
    val straight get() = kind == ShapeKind.LINE || kind == ShapeKind.ARROW
    val filled get() = kind.closed && fill != 0
    /** Garis penghubung bisa menempel di tepinya. */
    val joins get() = kind.closed && !frame
}

/** Garis-garis pembentuk sebuah bentuk; tanpa Android supaya bisa dites. */
object ShapeLines {
    private const val ROUND = 240

    /**
     * Garis (titik x, y berurutan) bentuk [s] di dalam kotak [w] x [h]. Yang pertama garis tepinya: tertutup dan bisa diisi bila
     * [ShapeKind.closed]; sisanya garis dalam (rusuk kubus, sekat tabel).
     */
    fun of(s: ShapeSpec, w: Float, h: Float): List<FloatArray> = when (s.kind) {
        ShapeKind.LINE, ShapeKind.ARROW -> listOf(
            if (s.elbow.isNullOrEmpty()) line(w, h / 2, if (s.elbow == null) s.bend * w else 0f)
            else Elbow.smooth(floatArrayOf(0f, h / 2) + FloatArray(s.elbow.size) { if (it % 2 == 0) s.elbow[it] * w else h / 2 + s.elbow[it] * w } + floatArrayOf(w, h / 2), s.line * 2f + 9f * s.px),
        )
        ShapeKind.AXES -> listOf(floatArrayOf(0f, h / 2, w, h / 2), floatArrayOf(w / 2, h, w / 2, 0f))
        ShapeKind.CYLINDER -> {
            val r = min(h * 0.16f, w * 0.22f)
            val top = arc(w / 2, r, w / 2, r, 0f, PI.toFloat())
            val under = arc(w / 2, h - r, w / 2, r, 0f, PI.toFloat())
            val over = arc(w / 2, r, w / 2, r, PI.toFloat(), 2 * PI.toFloat())
            listOf(shut(under + over), top)
        }
        ShapeKind.CUBE -> {
            val d = min(w, h) * 0.26f
            listOf(shut(floatArrayOf(0f, d, d, 0f, w, 0f, w, h - d, w - d, h, 0f, h)), floatArrayOf(0f, d, w - d, d, w - d, h), floatArrayOf(w - d, d, w, 0f))
        }
        ShapeKind.TABLE -> {
            val x = Tables.edges(s.wide, s.cols, w); val y = Tables.edges(s.tall, s.rows, h)
            listOf(body(s, w, h)) + (1 until s.rows).map { floatArrayOf(0f, y[it], w, y[it]) } + (1 until s.cols).map { floatArrayOf(x[it], 0f, x[it], h) }
        }
        else -> listOf(body(s, w, h))
    }

    /** Garis tepi bentuk berbadan satu, tertutup. */
    private fun body(s: ShapeSpec, w: Float, h: Float): FloatArray = when (s.kind) {
        ShapeKind.ELLIPSE -> arc(w / 2, h / 2, w / 2, h / 2, 0f, 2 * PI.toFloat())
        ShapeKind.PILL -> rounded(rect(w, h), min(w, h) / 2)
        ShapeKind.HEART -> shut(fitted(FloatArray(ROUND * 2) { i ->
            val t = 2 * PI * (i / 2) / ROUND
            if (i % 2 == 0) (16 * sin(t).pow(3)).toFloat() else -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)).toFloat()
        }, w, h))
        ShapeKind.CLOUD -> shut(fitted(cloud(), w, h))
        ShapeKind.DOCUMENT -> {
            val a = min(h * 0.09f, w * 0.12f)
            val n = ROUND / 2
            shut(floatArrayOf(0f, 0f, w, 0f) + FloatArray((n + 1) * 2) { i ->
                val t = (i / 2).toFloat() / n
                if (i % 2 == 0) w * (1 - t) else h - a - a * sin(2 * PI * t).toFloat()
            })
        }
        ShapeKind.SPEECH -> {
            val b = h * 0.78f
            rounded(floatArrayOf(0f, 0f, w, 0f, w, b, w * 0.46f, b, w * 0.24f, h, w * 0.24f, b, 0f, b), max(s.corner, 0.3f) * min(w, b) / 2, sharp = setOf(3, 4, 5))
        }
        else -> rounded(polygon(s.kind, w, h), s.corner * min(w, h) / 2)
    }

    private fun rect(w: Float, h: Float) = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)

    private fun polygon(kind: ShapeKind, w: Float, h: Float): FloatArray = when (kind) {
        ShapeKind.TRIANGLE -> floatArrayOf(w / 2, 0f, w, h, 0f, h)
        ShapeKind.RIGHT_TRIANGLE -> floatArrayOf(0f, 0f, w, h, 0f, h)
        ShapeKind.DIAMOND -> floatArrayOf(w / 2, 0f, w, h / 2, w / 2, h, 0f, h / 2)
        ShapeKind.PARALLELOGRAM -> min(w * 0.25f, h * 0.5f).let { floatArrayOf(it, 0f, w, 0f, w - it, h, 0f, h) }
        ShapeKind.TRAPEZOID -> min(w * 0.22f, h * 0.5f).let { floatArrayOf(it, 0f, w - it, 0f, w, h, 0f, h) }
        ShapeKind.PENTAGON -> regular(5, 1f, w, h)
        ShapeKind.HEXAGON -> floatArrayOf(w * 0.25f, 0f, w * 0.75f, 0f, w, h / 2, w * 0.75f, h, w * 0.25f, h, 0f, h / 2)
        ShapeKind.OCTAGON -> (min(w, h) * 0.293f).let { c -> floatArrayOf(c, 0f, w - c, 0f, w, c, w, h - c, w - c, h, c, h, 0f, h - c, 0f, c) }
        ShapeKind.STAR -> regular(5, 0.42f, w, h)
        ShapeKind.PLUS -> {
            val a = min(w, h) / 3; val l = (w - a) / 2; val r = l + a; val t = (h - a) / 2; val b = t + a
            floatArrayOf(l, 0f, r, 0f, r, t, w, t, w, b, r, b, r, h, l, h, l, b, 0f, b, 0f, t, l, t)
        }
        ShapeKind.BLOCK_ARROW -> {
            val x = w - min(w * 0.5f, h * 0.6f); val a = h * 0.27f
            floatArrayOf(0f, a, x, a, x, 0f, w, h / 2, x, h, x, h - a, 0f, h - a)
        }
        else -> rect(w, h)
    }

    /** Segi-[n] beraturan dengan satu sudut di atas; [inner] < 1 = bintang. Selalu mengisi penuh kotaknya. */
    private fun regular(n: Int, inner: Float, w: Float, h: Float): FloatArray {
        val m = if (inner < 1f) n * 2 else n
        return fitted(FloatArray(m * 2) { i ->
            val t = -PI / 2 + 2 * PI * (i / 2) / m
            val r = if (inner < 1f && i / 2 % 2 == 1) inner else 1f
            ((if (i % 2 == 0) cos(t) else sin(t)) * r).toFloat()
        }, w, h)
    }

    /** Awan: busur-busur di sekeliling elips. */
    private fun cloud(): FloatArray {
        val puffs = floatArrayOf(-90f, -38f, 8f, 52f, 100f, 145f, 185f, 222f)
        val out = ArrayList<Float>()
        for (i in puffs.indices) {
            val a = Math.toRadians(puffs[i].toDouble()); val b = Math.toRadians((if (i == puffs.lastIndex) puffs[0] + 360f else puffs[i + 1]).toDouble())
            val x0 = cos(a); val y0 = sin(a) * 0.62; val x1 = cos(b); val y1 = sin(b) * 0.62
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            val r = hypot(x1 - x0, y1 - y0) / 2
            val from = kotlin.math.atan2(y0 - cy, x0 - cx)
            for (k in 0 until 24) { val t = from + PI * k / 24; out.add((cx + cos(t) * r).toFloat()); out.add((cy + sin(t) * r).toFloat()) }
        }
        return out.toFloatArray()
    }

    private fun fitted(p: FloatArray, w: Float, h: Float): FloatArray {
        val b = FrameMath.boundsOf(p)
        val sx = w / max(1e-6f, b[2] - b[0]); val sy = h / max(1e-6f, b[3] - b[1])
        return FloatArray(p.size) { if (it % 2 == 0) (p[it] - b[0]) * sx else (p[it] - b[1]) * sy }
    }

    private fun arc(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float): FloatArray {
        val n = max(8, (ROUND * abs(to - from) / (2 * PI)).toInt())
        return FloatArray((n + 1) * 2) { i ->
            val t = from + (to - from) * (i / 2) / n
            if (i % 2 == 0) cx + cos(t) * rx else cy + sin(t) * ry
        }
    }

    private fun shut(p: FloatArray) = p + floatArrayOf(p[0], p[1])

    /** Segi banyak [p] dengan sudut dibulatkan sejauh [radius] (kecuali [sharp]); tertutup. */
    private fun rounded(p: FloatArray, radius: Float, sharp: Set<Int> = emptySet()): FloatArray {
        if (radius < 0.5f) return shut(p)
        val n = p.size / 2
        val out = ArrayList<Float>()
        for (i in 0 until n) {
            val x = p[i * 2]; val y = p[i * 2 + 1]
            if (i in sharp) { out.add(x); out.add(y); continue }
            val a = (i + n - 1) % n; val b = (i + 1) % n
            val ax = p[a * 2] - x; val ay = p[a * 2 + 1] - y; val bx = p[b * 2] - x; val by = p[b * 2 + 1] - y
            val la = hypot(ax, ay); val lb = hypot(bx, by)
            if (la < 1e-4f || lb < 1e-4f) continue
            // Sudut yang lebih runcing dipotong lebih jauh, supaya jari-jarinya sama di semua sudut.
            val half = kotlin.math.acos(((ax * bx + ay * by) / (la * lb)).coerceIn(-0.9999f, 0.9999f)) / 2
            val cut = min(radius / kotlin.math.tan(half), min(la, lb) / 2)
            val sx = x + ax / la * cut; val sy = y + ay / la * cut; val ex = x + bx / lb * cut; val ey = y + by / lb * cut
            // Busur lingkaran sebagai kurva kubik.
            val k = (4f / 3f * kotlin.math.tan((PI.toFloat() - 2 * half) / 4) * kotlin.math.tan(half)).coerceIn(0f, 1f)
            val c1x = sx + (x - sx) * k; val c1y = sy + (y - sy) * k; val c2x = ex + (x - ex) * k; val c2y = ey + (y - ey) * k
            for (j in 0..24) {
                val t = j / 24f; val u = 1 - t
                out.add(u * u * u * sx + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * ex)
                out.add(u * u * u * sy + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * ey)
            }
        }
        return shut(out.toFloatArray())
    }

    /** Garis sepanjang [w] di ketinggian [y]; titik tengahnya bergeser [off]. */
    private fun line(w: Float, y: Float, off: Float): FloatArray {
        if (abs(off) < 0.01f) return floatArrayOf(0f, y, w, y)
        return FloatArray(97 * 2) { i ->
            val t = (i / 2) / 96f
            if (i % 2 == 0) w * t else y + 4 * off * t * (1 - t)
        }
    }

    /** Tempat tulisan di dalam bentuk [kind]: lebar, tinggi, lalu titik tengahnya, semuanya bagian dari kotaknya. */
    fun room(kind: ShapeKind): FloatArray = when (kind) {
        ShapeKind.ELLIPSE -> floatArrayOf(0.76f, 0.76f, 0.5f, 0.5f)
        ShapeKind.DIAMOND -> floatArrayOf(0.58f, 0.55f, 0.5f, 0.5f)
        ShapeKind.TRIANGLE -> floatArrayOf(0.52f, 0.5f, 0.5f, 0.7f)
        ShapeKind.RIGHT_TRIANGLE -> floatArrayOf(0.5f, 0.5f, 0.3f, 0.7f)
        ShapeKind.PENTAGON -> floatArrayOf(0.7f, 0.66f, 0.5f, 0.56f)
        ShapeKind.HEXAGON, ShapeKind.TRAPEZOID, ShapeKind.PARALLELOGRAM -> floatArrayOf(0.74f, 0.9f, 0.5f, 0.5f)
        ShapeKind.OCTAGON, ShapeKind.PILL -> floatArrayOf(0.86f, 0.86f, 0.5f, 0.5f)
        ShapeKind.STAR -> floatArrayOf(0.46f, 0.36f, 0.5f, 0.54f)
        ShapeKind.HEART -> floatArrayOf(0.66f, 0.5f, 0.5f, 0.42f)
        ShapeKind.CLOUD -> floatArrayOf(0.72f, 0.62f, 0.5f, 0.52f)
        ShapeKind.PLUS -> floatArrayOf(0.9f, 0.34f, 0.5f, 0.5f)
        ShapeKind.BLOCK_ARROW -> floatArrayOf(0.8f, 0.46f, 0.45f, 0.5f)
        ShapeKind.CYLINDER -> floatArrayOf(1f, 0.62f, 0.5f, 0.6f)
        ShapeKind.DOCUMENT -> floatArrayOf(1f, 0.76f, 0.5f, 0.42f)
        ShapeKind.SPEECH -> floatArrayOf(1f, 0.74f, 0.5f, 0.39f)
        ShapeKind.CUBE -> floatArrayOf(0.7f, 0.7f, 0.37f, 0.63f)
        else -> floatArrayOf(1f, 0.94f, 0.5f, 0.5f)
    }

    // ---------------------------------------------------------------- ujung garis

    /** Panjang ujung panah untuk garis setebal [line] sepanjang [length]. */
    fun tip(line: Float, length: Float, px: Float = 1f) = min(line * 4f + 13f * px, max(line, length * 0.45f))

    /** Tebal garis dan ujung panahnya di sekeliling jalur garisnya. */
    fun margin(s: ShapeSpec, w: Float): Float {
        val tips = s.start != Tip.NONE || s.end != Tip.NONE || s.kind == ShapeKind.AXES
        return s.line / 2 + 1.5f + if (tips) tip(s.line, w, s.px) * 0.6f else 0f
    }

    /** Sejauh apa gambarnya melewati kotak [w] x [h]. */
    fun outset(s: ShapeSpec, w: Float): Float {
        return margin(s, w) + (if (!s.straight) 0f else w * (s.elbow?.let { p -> p.indices.maxOfOrNull { if (it % 2 == 0) max(-p[it], p[it] - 1f) else abs(p[it]) }?.coerceAtLeast(0f) ?: 0f } ?: abs(s.bend)))
    }

    // ---------------------------------------------------------------- garis dari dua ujungnya

    /** Sudut-sudut garis dari ([ax], [ay]) ke ([bx], [by]): kotak setebal [thick], searah garisnya. */
    fun lineQuad(ax: Float, ay: Float, bx: Float, by: Float, thick: Float = 1f): FloatArray {
        val len = max(1e-3f, hypot(bx - ax, by - ay))
        val nx = -(by - ay) / len * thick / 2; val ny = (bx - ax) / len * thick / 2
        return floatArrayOf(ax - nx, ay - ny, bx - nx, by - ny, bx + nx, by + ny, ax + nx, ay + ny)
    }

    /** Awal, akhir, dan titik tengah garis bersudut [q]; tengahnya NaN bila garis sikunya tidak punya ruas yang bisa digeser. */
    fun ends(s: ShapeSpec, q: FloatArray): FloatArray {
        val ax = (q[0] + q[6]) / 2; val ay = (q[1] + q[7]) / 2; val bx = (q[2] + q[4]) / 2; val by = (q[3] + q[5]) / 2
        val len = hypot(bx - ax, by - ay)
        val hx = q[6] - q[0]; val hy = q[7] - q[1]
        val h = max(1e-6f, hypot(hx, hy))
        s.elbow?.let { p ->
            val c = Elbow.toPage(p, ax, ay, bx, by, hx / h, hy / h)
            val m = Elbow.middle(c.size / 2) * 2
            return if (m < 0) floatArrayOf(ax, ay, bx, by, Float.NaN, Float.NaN) else floatArrayOf(ax, ay, bx, by, (c[m] + c[m + 2]) / 2, (c[m + 1] + c[m + 3]) / 2)
        }
        return floatArrayOf(ax, ay, bx, by, (ax + bx) / 2 + hx / h * s.bend * len, (ay + by) / 2 + hy / h * s.bend * len)
    }

    /** Garis [s] dengan kedua ujung baru; lengkungannya tetap ke sisi yang sama. [out], [into] = lihat [Elbow.route]. */
    fun relined(s: VectorStroke, ax: Float, ay: Float, bx: Float, by: Float, bend: Float? = null, out: Int = Elbow.AUTO, into: Int = Elbow.AUTO): VectorStroke {
        val o = s.obj!!; val q = s.quad
        val scale = max(1e-4f, ObjectMath.scaleY(q, o.height))
        val mirrored = (q[2] - q[0]) * (q[7] - q[1]) - (q[3] - q[1]) * (q[6] - q[0]) < 0f
        val spec = o.shape!!
        val len = max(1f, hypot(bx - ax, by - ay))
        if (spec.elbow != null) {
            val shift = bend ?: spec.bend
            val gap = (spec.line * 5f + 18f * spec.px) * scale
            val p = Elbow.toLine(Elbow.route(ax, ay, bx, by, out, into, gap, shift * len), ax, ay, bx, by)
            return s.with(o.copy(width = len / scale, shape = spec.copy(bend = shift, elbow = p)), lineQuad(ax, ay, bx, by, o.height * scale))
        }
        return s.with(o.copy(width = len / scale, shape = spec.copy(bend = bend ?: if (mirrored) -spec.bend else spec.bend)), lineQuad(ax, ay, bx, by, o.height * scale))
    }

    /** Lengkungan garis [ends] bila titik tengahnya ditarik ke ([x], [y]); hampir lurus dianggap lurus. */
    fun bendTo(ends: FloatArray, x: Float, y: Float, most: Float): Float {
        val dx = ends[2] - ends[0]; val dy = ends[3] - ends[1]
        val len = max(1f, hypot(dx, dy))
        val off = ((x - (ends[0] + ends[2]) / 2) * -dy + (y - (ends[1] + ends[3]) / 2) * dx) / len / len
        return if (abs(off) < 0.03f) 0f else off.coerceIn(-most, most)
    }

    /** Geseran ruas tengah garis siku [s] bila ditarik dari tengahnya sekarang ke ([x], [y]). */
    fun shiftTo(s: ShapeSpec, q: FloatArray, x: Float, y: Float, most: Float): Float {
        val e = ends(s, q); val p = s.elbow ?: return s.bend
        val h = max(1e-6f, hypot(q[6] - q[0], q[7] - q[1]))
        val c = Elbow.toPage(p, e[0], e[1], e[2], e[3], (q[6] - q[0]) / h, (q[7] - q[1]) / h)
        val m = Elbow.middle(c.size / 2) * 2
        if (m < 0) return s.bend
        val by = if (abs(c[m + 2] - c[m]) < abs(c[m + 3] - c[m + 1])) x - e[4] else y - e[5]
        val off = s.bend + by / max(1f, hypot(e[2] - e[0], e[3] - e[1]))
        return if (abs(off) < 0.03f) 0f else off.coerceIn(-most, most)
    }

    /** Titik sambungan di tepi bentuk tertutup: atas, kanan, bawah, kiri dari titik tengahnya. */
    fun anchors(s: ShapeSpec, w: Float, h: Float): FloatArray {
        val p = of(s, w, h)[0]
        val cx = w / 2; val cy = h / 2
        var t = cy; var b = cy; var l = cx; var r = cx
        for (i in 0 until p.size / 2 - 1) {
            val x0 = p[i * 2]; val y0 = p[i * 2 + 1]; val x1 = p[i * 2 + 2]; val y1 = p[i * 2 + 3]
            if (min(x0, x1) <= cx && max(x0, x1) >= cx) {
                val y = if (abs(x1 - x0) < 1e-4f) (y0 + y1) / 2 else y0 + (y1 - y0) * (cx - x0) / (x1 - x0)
                t = min(t, y); b = max(b, y)
            }
            if (min(y0, y1) <= cy && max(y0, y1) >= cy) {
                val x = if (abs(y1 - y0) < 1e-4f) (x0 + x1) / 2 else x0 + (x1 - x0) * (cy - y0) / (y1 - y0)
                l = min(l, x); r = max(r, x)
            }
        }
        return floatArrayOf(cx, t, r, cy, cx, b, l, cy)
    }

    // ---------------------------------------------------------------- mengubah ukuran

    /** Pegangan garis: awal, akhir, dan tengahnya. */
    const val LINE = 10

    /** Pegangan di tengah sisi: atas, kanan, bawah, kiri. */
    const val SIDES = 6

    /** Sudut-sudut lalu tengah tiap sisi [q]. */
    fun handles(q: FloatArray): FloatArray = q + FloatArray(8) { i ->
        val a = i / 2; val b = (a + 1) % 4
        (q[a * 2 + i % 2] + q[b * 2 + i % 2]) / 2
    }

    /** Kotak [q] setelah pegangan [grip] (0..3 = sudut, [SIDES].. = sisi) ditarik ke ([x], [y]); sisi seberangnya diam. */
    fun stretched(q: FloatArray, grip: Int, x: Float, y: Float, least: Float): FloatArray {
        val w = hypot(q[2] - q[0], q[3] - q[1]); val h = hypot(q[6] - q[0], q[7] - q[1])
        val ux = (q[2] - q[0]) / max(1e-6f, w); val uy = (q[3] - q[1]) / max(1e-6f, w)
        val vx = (q[6] - q[0]) / max(1e-6f, h); val vy = (q[7] - q[1]) / max(1e-6f, h)
        // Titik pena dalam sumbu kotaknya, dari pojok kiri atas.
        val det = ux * vy - uy * vx
        val dx = x - q[0]; val dy = y - q[1]
        val a = (vy * dx - vx * dy) / det; val b = (ux * dy - uy * dx) / det
        var l = 0f; var t = 0f; var r = w; var d = h
        val side = grip - SIDES
        if (grip == 0 || grip == 3 || side == 3) l = min(a, w - least)
        if (grip == 1 || grip == 2 || side == 1) r = max(a, least)
        if (grip == 0 || grip == 1 || side == 0) t = min(b, h - least)
        if (grip == 2 || grip == 3 || side == 2) d = max(b, least)
        if (grip in 0..3) {
            // Hampir persegi atau lingkaran: dibuat pas.
            val e = max(r - l, d - t)
            if (abs((r - l) - (d - t)) < e * 0.045f) { if (l != 0f) l = r - e else r = l + e; if (t != 0f) t = d - e else d = t + e }
        }
        fun at(p: Float, s: Float) = floatArrayOf(q[0] + ux * p + vx * s, q[1] + uy * p + vy * s)
        return at(l, t) + at(r, t) + at(r, d) + at(l, d)
    }

    /** [q] yang tepi atas dan bawahnya masing-masing menjauh sejauh [by]. */
    fun taller(q: FloatArray, by: Float): FloatArray {
        val h = max(1e-4f, hypot(q[6] - q[0], q[7] - q[1]))
        val dx = (q[6] - q[0]) / h * by; val dy = (q[7] - q[1]) / h * by
        return floatArrayOf(q[0] - dx, q[1] - dy, q[2] - dx, q[3] - dy, q[4] + dx, q[5] + dy, q[6] + dx, q[7] + dy)
    }

    // ---------------------------------------------------------------- kena sentuh

    /** Jarak terdekat ([x], [y]) ke garis-garis [lines]. */
    fun distance(lines: List<FloatArray>, x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        for (p in lines) for (i in 0 until p.size / 2 - 1) best = min(best, InkHit.pointSegment(x, y, p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3]))
        return best
    }

    /**
     * Titik ([x], [y]) di dekat jalur [was] saat jalurnya menjadi [now]: tetap di bagian panjang yang sama, sejauh yang sama dari
     * garisnya. Label garis memakainya supaya ikut garisnya.
     */
    fun carried(was: FloatArray, now: FloatArray, x: Float, y: Float): FloatArray {
        var best = Float.MAX_VALUE; var at = 0f; var run = 0f; var px = x; var py = y
        for (i in 0 until was.size / 2 - 1) {
            val ax = was[i * 2]; val ay = was[i * 2 + 1]; val dx = was[i * 2 + 2] - ax; val dy = was[i * 2 + 3] - ay
            val len = hypot(dx, dy)
            val t = if (len < 1e-4f) 0f else (((x - ax) * dx + (y - ay) * dy) / (len * len)).coerceIn(0f, 1f)
            val d = hypot(ax + dx * t - x, ay + dy * t - y)
            if (d < best) { best = d; at = run + len * t; px = ax + dx * t; py = ay + dy * t }
            run += len
        }
        var left = if (run < 1e-4f) 0f else at / run
        val steps = List(max(0, now.size / 2 - 1)) { hypot(now[it * 2 + 2] - now[it * 2], now[it * 2 + 3] - now[it * 2 + 1]) }
        left *= steps.sum()
        for ((i, len) in steps.withIndex()) {
            if (left > len && i < steps.lastIndex) { left -= len; continue }
            val t = if (len < 1e-4f) 0f else (left / len).coerceIn(0f, 1f)
            return floatArrayOf(now[i * 2] + (now[i * 2 + 2] - now[i * 2]) * t + x - px, now[i * 2 + 1] + (now[i * 2 + 3] - now[i * 2 + 1]) * t + y - py)
        }
        return floatArrayOf(x, y)
    }

    /** Bagian panjang [lines] yang memenuhi [test], 0..1. */
    fun share(lines: List<FloatArray>, step: Float, test: (Float, Float) -> Boolean): Float {
        var hit = 0; var all = 0
        for (p in lines) for (i in 0 until p.size / 2 - 1) {
            val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]
            val n = max(1, (hypot(dx, dy) / max(0.5f, step)).toInt())
            for (k in 0 until n) { all++; val t = (k + 0.5f) / n; if (test(p[i * 2] + dx * t, p[i * 2 + 1] + dy * t)) hit++ }
        }
        return if (all == 0) 0f else hit.toFloat() / all
    }
}
