package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Goresan pena sebagai bidang bertepi tajam, untuk ekspor yang tidak bergantung resolusi. Ujung pipih dihitung sebagai
 * lingkaran di ruang yang dimiringkan: [Shape.angle] dan [Shape.aspect] mengembalikannya ke halaman.
 */
object InkOutline {
    /** Tinta padat bertepi keras. Kuas bertekstur, lembut, atau bertumpuk tidak bisa jadi satu bidang rata. */
    fun solid(b: BrushSettings) = b.flow >= 0.99f && b.hardness >= 0.88f && !b.pressureOpacity && b.grain == 0f && b.grainPressure == 0f &&
        b.dual == 0f && b.wet == 0f && b.scatter == 0f && b.sizeJitter == 0f && b.opacityJitter == 0f && b.angleJitter == 0f && b.tilt == 0f && b.tipId == null

    /** [path] = x, y, jari-jari tiap titik, sudah disederhanakan. [even] = tebalnya sama dari ujung ke ujung. */
    class Shape(val path: FloatArray, val angle: Float, val aspect: Float, val even: Boolean) { val count get() = path.size / 3 }

    fun of(s: VectorStroke): Shape? {
        val stamps = StampList(s.points.size)
        val b = StrokeBuilder(s.brush, s.seed)
        for (i in s.points.indices step Stroke.POINT_STRIDE) b.addPoint(s.points[i], s.points[i + 1], s.points[i + 2], stamps, s.points[i + 3])
        b.finish(stamps)
        if (stamps.size == 0) return null
        val angle = s.brush.angle; val aspect = s.brush.aspect.coerceIn(0.05f, 1f)
        val rad = Math.toRadians(angle.toDouble()); val c = kotlin.math.cos(rad).toFloat(); val n = kotlin.math.sin(rad).toFloat()
        // Tepi yang tampak ada di tengah bagian yang memudar.
        val edge = (1f + s.brush.hardness.coerceIn(0f, 1f)) / 2f
        val raw = FloatArray(stamps.size * 3)
        for (i in 0 until stamps.size) {
            val x = stamps.x(i); val y = stamps.y(i)
            raw[i * 3] = x * c + y * n; raw[i * 3 + 1] = (-x * n + y * c) / aspect; raw[i * 3 + 2] = stamps.r(i) * edge
        }
        val path = thin(raw, TOLERANCE)
        var lo = Float.MAX_VALUE; var hi = 0f
        for (i in 2 until path.size step 3) { lo = minOf(lo, path[i]); hi = max(hi, path[i]) }
        return Shape(path, angle, aspect, hi - lo < max(0.06f, hi * 0.03f))
    }

    /** Buang titik yang bisa ditebak dari tetangganya (Douglas-Peucker di x, y, dan jari-jari). */
    internal fun thin(p: FloatArray, tolerance: Float): FloatArray {
        val n = p.size / 3
        if (n <= 2) return p
        val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true
        val stack = ArrayDeque<IntArray>().apply { add(intArrayOf(0, n - 1)) }
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            if (b - a < 2) continue
            val dx = p[b * 3] - p[a * 3]; val dy = p[b * 3 + 1] - p[a * 3 + 1]; val dr = p[b * 3 + 2] - p[a * 3 + 2]
            val len = dx * dx + dy * dy
            var worst = tolerance; var at = -1
            for (i in a + 1 until b) {
                val ex = p[i * 3] - p[a * 3]; val ey = p[i * 3 + 1] - p[a * 3 + 1]
                val t = if (len > 0f) ((ex * dx + ey * dy) / len).coerceIn(0f, 1f) else 0f
                val d = hypot(ex - dx * t, ey - dy * t) + abs(p[i * 3 + 2] - p[a * 3 + 2] - dr * t)
                if (d > worst) { worst = d; at = i }
            }
            if (at >= 0) { keep[at] = true; stack.add(intArrayOf(a, at)); stack.add(intArrayOf(at, b)) }
        }
        val out = FloatArray(keep.count { it } * 3); var k = 0
        for (i in 0 until n) if (keep[i]) { p.copyInto(out, k, i * 3, i * 3 + 3); k += 3 }
        return out
    }

    /** Sisi-sisi dua lingkaran yang dihubungkan garis singgungnya: 4 titik searah jarum jam, atau null bila yang satu menelan lainnya. */
    fun link(x0: Float, y0: Float, r0: Float, x1: Float, y1: Float, r1: Float): FloatArray? {
        val dx = x1 - x0; val dy = y1 - y0; val d = sqrt(dx * dx + dy * dy)
        if (d <= abs(r1 - r0) + 1e-4f) return null
        val ux = dx / d; val uy = dy / d
        val c = (r0 - r1) / d; val s = sqrt(max(0f, 1f - c * c))
        // Normal garis singgung kiri dan kanan.
        val lx = ux * c + uy * s; val ly = uy * c - ux * s
        val rx = ux * c - uy * s; val ry = uy * c + ux * s
        return floatArrayOf(x0 + lx * r0, y0 + ly * r0, x1 + lx * r1, y1 + ly * r1, x1 + rx * r1, y1 + ry * r1, x0 + rx * r0, y0 + ry * r0)
    }

    /** Titik [i] perlu ditutup lingkaran: ujung goresan, atau belokan yang celahnya terlihat. */
    fun joint(p: FloatArray, i: Int): Boolean {
        val n = p.size / 3
        if (i == 0 || i == n - 1) return true
        val ax = p[i * 3] - p[i * 3 - 3]; val ay = p[i * 3 + 1] - p[i * 3 - 2]; val bx = p[i * 3 + 3] - p[i * 3]; val by = p[i * 3 + 4] - p[i * 3 + 1]
        val la = hypot(ax, ay); val lb = hypot(bx, by); val r = p[i * 3 + 2]
        // Ruas yang lebih pendek dari selisih tebalnya tidak punya sisi, jadi lingkarannya sendiri yang mengisi.
        if (la <= abs(r - p[i * 3 - 1]) + 1e-4f || lb <= abs(p[i * 3 + 5] - r) + 1e-4f) return true
        val turn = acos(((ax * bx + ay * by) / (la * lb)).coerceIn(-1f, 1f))
        return r * (1f - kotlin.math.cos(turn / 2f)) > GAP
    }

    /** Piksel dokumen; 0,1 px di halaman 200 dpi = 0,013 mm. */
    private const val TOLERANCE = 0.1f
    private const val GAP = 0.04f
}
