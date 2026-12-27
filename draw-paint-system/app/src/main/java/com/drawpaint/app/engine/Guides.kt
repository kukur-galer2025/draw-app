package com.drawpaint.app.engine

import com.drawpaint.app.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ================================================================ stabilizer (IN-06)

enum class StabilizerMode(val label: String) { OFF(tr("Mati")), SMOOTH(tr("Halus")), ROPE(tr("Tali tarik")) }

/** Penghalus titik input. SMOOTH = rata-rata eksponensial, ROPE = titik ikut hanya bila tali tegang. */
class Stabilizer(var mode: StabilizerMode = StabilizerMode.OFF, var strength: Float = 0.5f) {
    private var x = 0f
    private var y = 0f
    private var p = 0f

    fun reset(x0: Float, y0: Float, p0: Float) { x = x0; y = y0; p = p0 }

    /** Kembalikan titik hasil ke [out] (x, y, p); false bila belum bergerak (mode tali). */
    fun feed(nx: Float, ny: Float, np: Float, docPerPx: Float, out: FloatArray): Boolean {
        when (mode) {
            StabilizerMode.OFF -> { x = nx; y = ny; p = np }
            StabilizerMode.SMOOTH -> {
                val k = (1f - strength.coerceIn(0f, 0.95f)).coerceAtLeast(0.05f)
                x += (nx - x) * k; y += (ny - y) * k; p += (np - p) * k
            }
            StabilizerMode.ROPE -> {
                val rope = 4f + strength * 60f
                val len = rope * docPerPx
                val dx = nx - x; val dy = ny - y
                val d = hypot(dx, dy)
                if (d <= len) { p = np; return false }
                val t = (d - len) / d
                x += dx * t; y += dy * t; p = np
            }
        }
        out[0] = x; out[1] = y; out[2] = p
        return true
    }
}

/** IN-06: koreksi setelah goresan, rata-rata bergerak pada x/y dengan ujung tetap. */
object PostCorrection {
    fun smooth(points: FloatArray, strength: Float): FloatArray {
        val n = points.size / Stroke.POINT_STRIDE
        if (n < 5 || strength <= 0f) return points
        val radius = (2 + strength * 10).toInt()
        val passes = 2
        var src = points.copyOf()
        repeat(passes) {
            val dst = src.copyOf()
            for (i in 1 until n - 1) {
                var sx = 0f; var sy = 0f; var c = 0
                for (k in max(0, i - radius)..min(n - 1, i + radius)) {
                    sx += src[k * Stroke.POINT_STRIDE]; sy += src[k * Stroke.POINT_STRIDE + 1]; c++
                }
                dst[i * Stroke.POINT_STRIDE] = sx / c
                dst[i * Stroke.POINT_STRIDE + 1] = sy / c
            }
            src = dst
        }
        return src
    }
}

// ================================================================ simetri (TL-03) dan pola (TL-05)

enum class SymmetryMode(val label: String) {
    OFF(tr("Mati")), VERTICAL(tr("Cermin vertikal")), HORIZONTAL(tr("Cermin horizontal")), QUAD(tr("Empat arah")),
    RADIAL("Radial"), MANDALA("Mandala"),
}

class Symmetry(val mode: SymmetryMode, val cx: Float, val cy: Float, val segments: Int) {
    /** Matriks 2x3 (a, b, c, d, e, f): x' = a x + b y + c, y' = d x + e y + f. Tanpa identitas. */
    val transforms: List<FloatArray> = buildList {
        fun about(a: Float, b: Float, d: Float, e: Float) =
            floatArrayOf(a, b, cx - a * cx - b * cy, d, e, cy - d * cx - e * cy)
        when (mode) {
            SymmetryMode.OFF -> Unit
            SymmetryMode.VERTICAL -> add(about(-1f, 0f, 0f, 1f))
            SymmetryMode.HORIZONTAL -> add(about(1f, 0f, 0f, -1f))
            SymmetryMode.QUAD -> { add(about(-1f, 0f, 0f, 1f)); add(about(1f, 0f, 0f, -1f)); add(about(-1f, 0f, 0f, -1f)) }
            SymmetryMode.RADIAL, SymmetryMode.MANDALA -> {
                val n = segments.coerceIn(2, 32)
                for (k in 0 until n) {
                    val t = (2 * PI * k / n).toFloat()
                    val c = cos(t); val s = sin(t)
                    if (k > 0) add(about(c, -s, s, c))
                    if (mode == SymmetryMode.MANDALA) {
                        // Cermin terhadap sumbu bersudut t/2: [cos t, sin t; sin t, -cos t]
                        add(about(c, s, s, -c))
                    }
                }
            }
        }
    }

    fun apply(stamps: StampList): StampList {
        if (transforms.isEmpty()) return stamps
        val out = StampList(stamps.size * (transforms.size + 1))
        out.addAll(stamps)
        for (m in transforms) for (i in 0 until stamps.size) {
            val x = stamps.x(i); val y = stamps.y(i)
            val a = stamps.angle(i)
            val ca = cos(a); val sa = sin(a)
            val na = atan2(m[3] * ca + m[4] * sa, m[0] * ca + m[1] * sa)
            out.addFrom(stamps, i, m[0] * x + m[1] * y + m[2], m[3] * x + m[4] * y + m[5], na)
        }
        return out
    }

    fun mapPoints(points: FloatArray): List<FloatArray> = transforms.map { m ->
        val c = points.copyOf()
        var i = 0
        while (i < c.size) {
            val x = c[i]; val y = c[i + 1]
            c[i] = m[0] * x + m[1] * y + m[2]; c[i + 1] = m[3] * x + m[4] * y + m[5]
            i += Stroke.POINT_STRIDE
        }
        c
    }

    fun guideLines(w: Int, h: Int): FloatArray {
        val big = (w + h).toFloat()
        val out = ArrayList<Float>()
        fun line(angle: Float) {
            val dx = cos(angle) * big; val dy = sin(angle) * big
            out.addAll(listOf(cx - dx, cy - dy, cx + dx, cy + dy))
        }
        when (mode) {
            SymmetryMode.OFF -> Unit
            SymmetryMode.VERTICAL -> line((PI / 2).toFloat())
            SymmetryMode.HORIZONTAL -> line(0f)
            SymmetryMode.QUAD -> { line(0f); line((PI / 2).toFloat()) }
            SymmetryMode.RADIAL, SymmetryMode.MANDALA -> {
                val n = segments.coerceIn(2, 32)
                for (k in 0 until n) {
                    val t = (2 * PI * k / n).toFloat()
                    out.addAll(listOf(cx, cy, cx + cos(t) * big, cy + sin(t) * big))
                }
            }
        }
        return out.toFloatArray()
    }
}

object Pattern {
    /** TL-05: stamp di dekat tepi digandakan di sisi seberang supaya pola menyambung. */
    fun wrap(stamps: StampList, w: Int, h: Int): StampList {
        val out = StampList(stamps.size * 2)
        out.addAll(stamps)
        for (i in 0 until stamps.size) {
            val x = stamps.x(i); val y = stamps.y(i); val r = stamps.r(i)
            val xs = buildList { add(0f); if (x - r < 0) add(w.toFloat()); if (x + r > w) add(-w.toFloat()) }
            val ys = buildList { add(0f); if (y - r < 0) add(h.toFloat()); if (y + r > h) add(-h.toFloat()) }
            for (ox in xs) for (oy in ys) {
                if (ox == 0f && oy == 0f) continue
                out.addFrom(stamps, i, x + ox, y + oy, stamps.angle(i))
            }
        }
        return out
    }
}

// ================================================================ penggaris perspektif (TL-06)

class PerspectiveGuide(
    /** 0 = mati, 1, 2, atau 3 titik hilang. */
    val points: Int,
    /** x, y untuk tiap titik hilang (6 float). */
    val vps: FloatArray,
) {
    fun active() = points in 1..3

    fun handles(): FloatArray = vps.copyOf(points * 2)

    fun guideLines(w: Int, h: Int): FloatArray {
        val out = ArrayList<Float>()
        val big = (w + h) * 2f
        for (k in 0 until points) {
            val vx = vps[k * 2]; val vy = vps[k * 2 + 1]
            for (i in 0 until 24) {
                val t = (2 * PI * i / 24).toFloat()
                out.addAll(listOf(vx, vy, vx + cos(t) * big, vy + sin(t) * big))
            }
        }
        if (points >= 2) out.addAll(listOf(-big, vps[1], big, vps[3]))
        return out.toFloatArray()
    }

    /** Arah terbaik (unit) dari titik awal [x0, y0] untuk gerakan (dx, dy). */
    fun direction(x0: Float, y0: Float, dx: Float, dy: Float): FloatArray {
        val cands = ArrayList<FloatArray>()
        for (k in 0 until points) {
            val vx = vps[k * 2] - x0; val vy = vps[k * 2 + 1] - y0
            val l = hypot(vx, vy)
            if (l > 0.001f) cands.add(floatArrayOf(vx / l, vy / l))
        }
        if (points <= 2) cands.add(floatArrayOf(0f, 1f))
        if (points == 1) cands.add(floatArrayOf(1f, 0f))
        val ml = hypot(dx, dy).coerceAtLeast(0.001f)
        return cands.maxByOrNull { abs(it[0] * dx / ml + it[1] * dy / ml) } ?: floatArrayOf(1f, 0f)
    }
}

// ================================================================ QuickShape (BR-12) dan alat bentuk (TL-04)

enum class ShapeKind(val label: String) {
    LINE(tr("Garis lurus")), ARROW(tr("Panah")), RECT(tr("Persegi panjang")), ELLIPSE(tr("Elips")), TRIANGLE(tr("Segitiga")),
    DIAMOND(tr("Belah ketupat")), HEXAGON(tr("Segi enam")), STAR(tr("Bintang")),
    RIGHT_TRIANGLE(tr("Segitiga siku-siku")), PENTAGON(tr("Segi lima")), OCTAGON(tr("Segi delapan")), PARALLELOGRAM(tr("Jajaran genjang")),
    TRAPEZOID(tr("Trapesium")), PILL(tr("Kapsul")), PLUS(tr("Tambah")), BLOCK_ARROW(tr("Panah tebal")), HEART(tr("Hati")),
    SPEECH(tr("Balon kata")), CLOUD(tr("Awan")), DOCUMENT(tr("Dokumen")), CYLINDER(tr("Tabung")), CUBE(tr("Kubus")), TABLE(tr("Tabel")), AXES(tr("Sumbu grafik"));

    /** Tepinya tertutup, jadi bisa diisi warna. */
    val closed get() = this != LINE && this != ARROW && this != AXES
    /** Cukup satu tarikan garis, jadi bisa digambar dengan kuas lukis. */
    val single get() = this != CYLINDER && this != CUBE && this != TABLE && this != AXES
    /** Bisa ditulisi di dalamnya. */
    val roomy get() = closed && this != TABLE
    /** Sudutnya bisa dibulatkan. */
    val cornered get() = closed && this != ELLIPSE && this != PILL && this != HEART && this != CLOUD && this != DOCUMENT && this != CYLINDER && this != CUBE
}

object Shapes {
    /** Titik (x, y) polyline untuk bentuk dari [x0, y0] ke [x1, y1]. */
    fun outline(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float): FloatArray = when (kind) {
        ShapeKind.LINE -> floatArrayOf(x0, y0, x1, y1)
        ShapeKind.RECT -> floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1, x0, y0)
        ShapeKind.ELLIPSE -> ellipse((x0 + x1) / 2, (y0 + y1) / 2, abs(x1 - x0) / 2, abs(y1 - y0) / 2, 0f)
        ShapeKind.TRIANGLE -> floatArrayOf((x0 + x1) / 2, y0, x1, y1, x0, y1, (x0 + x1) / 2, y0)
        ShapeKind.DIAMOND -> {
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            floatArrayOf(cx, y0, x1, cy, cx, y1, x0, cy, cx, y0)
        }
        ShapeKind.HEXAGON -> polygon(x0, y0, x1, y1, 6, 1f, 0f)
        ShapeKind.STAR -> polygon(x0, y0, x1, y1, 10, 0.4f, (-PI / 2).toFloat())
        ShapeKind.ARROW -> {
            val ang = atan2(y1 - y0, x1 - x0)
            val head = (hypot(x1 - x0, y1 - y0) * 0.25f).coerceIn(8f, 160f)
            val a1 = ang + (PI * 0.82).toFloat(); val a2 = ang - (PI * 0.82).toFloat()
            floatArrayOf(x0, y0, x1, y1, x1 + cos(a1) * head, y1 + sin(a1) * head, x1, y1, x1 + cos(a2) * head, y1 + sin(a2) * head)
        }
        else -> {
            val l = min(x0, x1); val t = min(y0, y1)
            ShapeLines.of(ShapeSpec(kind, 0, 1f), max(1f, abs(x1 - x0)), max(1f, abs(y1 - y0)))[0].let { p -> FloatArray(p.size) { p[it] + if (it % 2 == 0) l else t } }
        }
    }

    /** Poligon beraturan dalam kotak; [inner] < 1 membuat titik selang-seling (bintang). */
    private fun polygon(x0: Float, y0: Float, x1: Float, y1: Float, n: Int, inner: Float, start: Float): FloatArray {
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val rx = abs(x1 - x0) / 2; val ry = abs(y1 - y0) / 2
        val out = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val t = start + (2 * PI * (i % n) / n).toFloat()
            val k = if (inner < 1f && i % 2 == 1) inner else 1f
            out[i * 2] = cx + cos(t) * rx * k
            out[i * 2 + 1] = cy + sin(t) * ry * k
        }
        return out
    }

    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, rot: Float, n: Int = 120): FloatArray {
        val out = FloatArray((n + 1) * 2)
        val c = cos(rot); val s = sin(rot)
        for (i in 0..n) {
            val t = (2 * PI * i / n).toFloat()
            val ex = cos(t) * rx; val ey = sin(t) * ry
            out[i * 2] = cx + ex * c - ey * s
            out[i * 2 + 1] = cy + ex * s + ey * c
        }
        return out
    }

    /**
     * Kenali goresan (x, y, p, tilt, t per titik) sebagai garis atau elips.
     * Kembalikan polyline (x, y) atau null bila tidak cocok.
     */
    fun detect(points: FloatArray): FloatArray? {
        val st = Stroke.POINT_STRIDE
        val n = points.size / st
        if (n < 4) return null
        val x0 = points[0]; val y0 = points[1]
        val x1 = points[(n - 1) * st]; val y1 = points[(n - 1) * st + 1]
        var length = 0f
        for (i in 1 until n) length += hypot(points[i * st] - points[(i - 1) * st], points[i * st + 1] - points[(i - 1) * st + 1])
        if (length < 20f) return null
        val chord = hypot(x1 - x0, y1 - y0)
        // Garis: penyimpangan maksimum kecil dibanding panjang.
        if (chord > 0.85f * length) {
            var dev = 0f
            for (i in 0 until n) {
                val px = points[i * st]; val py = points[i * st + 1]
                dev = max(dev, abs((x1 - x0) * (y0 - py) - (x0 - px) * (y1 - y0)) / chord)
            }
            if (dev < max(4f, chord * 0.08f)) return floatArrayOf(x0, y0, x1, y1)
        }
        // Elips: goresan tertutup, sumbu dari PCA.
        if (chord < length * 0.2f) {
            var mx = 0f; var my = 0f
            for (i in 0 until n) { mx += points[i * st]; my += points[i * st + 1] }
            mx /= n; my /= n
            var sxx = 0f; var syy = 0f; var sxy = 0f
            for (i in 0 until n) {
                val dx = points[i * st] - mx; val dy = points[i * st + 1] - my
                sxx += dx * dx; syy += dy * dy; sxy += dx * dy
            }
            val rot = 0.5f * atan2(2 * sxy, sxx - syy)
            val c = cos(rot); val s = sin(rot)
            var ra = 0f; var rb = 0f
            for (i in 0 until n) {
                val dx = points[i * st] - mx; val dy = points[i * st + 1] - my
                ra = max(ra, abs(dx * c + dy * s)); rb = max(rb, abs(-dx * s + dy * c))
            }
            if (ra < 4f || rb < 4f) return null
            // Hampir bulat: jadikan lingkaran.
            if (abs(ra - rb) / max(ra, rb) < 0.12f) { val r = sqrt(ra * rb); ra = r; rb = r }
            return ellipse(mx, my, ra, rb, rot)
        }
        return null
    }
}
