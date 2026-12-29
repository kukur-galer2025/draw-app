package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Urutan gambar di halaman, terhadap gambar lain dan tulisan. */
enum class Stacking {
    TOP, UP, DOWN, BOTTOM;

    /**
     * Tempat baru benda di urutan [at]. Satu langkah = melewati lapisan berikutnya yang terlihat bedanya ([counts]);
     * [floor] = tempat terendah, tepat di atas kertas.
     */
    fun target(counts: List<Boolean>, at: Int, floor: Int): Int = when (this) {
        TOP -> counts.lastIndex
        BOTTOM -> floor
        UP -> (at + 1..counts.lastIndex).firstOrNull { counts[it] } ?: counts.lastIndex
        DOWN -> (at - 1 downTo floor).firstOrNull { counts[it] } ?: floor
    }
}

/** Yang sedang terpilih di buku catatan. */
enum class PickKind {
    /** Tulisan atau bentuk: goresannya bisa digeser dan diubah. */
    INK,
    /** Gambar, teks, atau stiker di layernya sendiri. */
    OBJECT,
    /** Seperti [OBJECT], tapi dikunci. */
    LOCKED,
    /** Area tanpa tulisan. */
    AREA,
}

/**
 * Bingkai di atas kanvas untuk yang terpilih (koordinat dokumen). [path] = garis laso yang sedang ditarik atau area tanpa
 * tulisan; [box] = empat sudut kotak isinya, searah jarum jam dari kiri atas; [knob] = tombol putar: titik pangkal di
 * tepi kotak lalu titik tombolnya. [dots] = pegangan lain: tengah sisi sebuah bentuk, atau kedua ujung garis dan titik
 * lengkungnya. [ports] = titik sambungan bentuk lain di dekat ujung garis yang sedang ditarik. [guides] = garis perataan
 * selama digeser (x1, y1, x2, y2 per garis).
 */
class SelectionFrame(
    val path: FloatArray, val closed: Boolean, val box: FloatArray? = null, val knob: FloatArray? = null, val handles: Boolean = true,
    val dots: FloatArray? = null, val ports: FloatArray? = null,
    /** Isinya sendiri sudah berbentuk kotak: garis bingkainya tidak digambar, supaya garis tepinya tetap terlihat. */
    val bare: Boolean = false,
    val guides: FloatArray? = null,
)

/** Hitungan kotak yang bisa digeser, diperbesar, dan diputar; tanpa Android supaya bisa dites. */
object FrameMath {
    /** Bagian bingkai: 0..3 = sudut, [KNOB] = tombol putar, [INSIDE] = isinya. */
    const val NONE = -1
    const val KNOB = 4
    const val INSIDE = 5

    fun corners(b: FloatArray) = floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3])

    /** Kotak tegak di sekeliling titik-titik [p]. */
    fun boundsOf(p: FloatArray): FloatArray {
        val out = floatArrayOf(p[0], p[1], p[0], p[1])
        for (i in 0 until p.size / 2) {
            out[0] = min(out[0], p[i * 2]); out[1] = min(out[1], p[i * 2 + 1])
            out[2] = max(out[2], p[i * 2]); out[3] = max(out[3], p[i * 2 + 1])
        }
        return out
    }

    /** Tombol putar sejauh [arm] dari tengah tepi atas kotak [q], atau dari tepi bawah bila [below]. */
    fun knob(q: FloatArray, arm: Float, below: Boolean): FloatArray {
        val tx = (q[0] + q[2]) / 2f; val ty = (q[1] + q[3]) / 2f
        val bx = (q[4] + q[6]) / 2f; val by = (q[5] + q[7]) / 2f
        var ux = tx - bx; var uy = ty - by
        val len = hypot(ux, uy)
        if (len < 0.001f) { ux = 0f; uy = -1f } else { ux /= len; uy /= len }
        return if (below) floatArrayOf(bx, by, bx - ux * arm, by - uy * arm) else floatArrayOf(tx, ty, tx + ux * arm, ty + uy * arm)
    }

    /** Jangkauan pegangan di titik ini: di dalam [q] paling jauh sepertiga sisi terpendeknya, supaya tengahnya selalu untuk memindahkan. */
    fun gripReach(x: Float, y: Float, q: FloatArray, reach: Float): Float =
        if (inside(x, y, q)) min(reach, min(hypot(q[2] - q[0], q[3] - q[1]), hypot(q[6] - q[0], q[7] - q[1])) / 3f) else reach

    /** Bagian bingkai [q] yang dipegang di ([x], [y]). Di dalam kotak kecil hampir selalu berarti memindahkan, bukan memperbesar. */
    fun grip(x: Float, y: Float, q: FloatArray, knob: FloatArray?, reach: Float): Int {
        val inside = inside(x, y, q)
        val near = nearest(x, y, q, gripReach(x, y, q, reach))
        if (knob != null) {
            val k = hypot(knob[2] - x, knob[3] - y)
            if (k < reach && (near < 0 || k < hypot(q[near * 2] - x, q[near * 2 + 1] - y))) return KNOB
        }
        return if (near >= 0) near else if (inside) INSIDE else NONE
    }

    /** Titik terdekat dari ([x], [y]) di daftar [p] yang jaraknya kurang dari [reach]; [NONE] = tidak ada. */
    fun nearest(x: Float, y: Float, p: FloatArray, reach: Float): Int {
        var best = NONE; var bestD = reach
        for (i in 0 until p.size / 2) {
            val d = hypot(p[i * 2] - x, p[i * 2 + 1] - y)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** ([x], [y]) di dalam segi empat [q], yang boleh berputar atau tercermin. */
    fun inside(x: Float, y: Float, q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val cross = (q[j * 2] - q[i * 2]) * (y - q[i * 2 + 1]) - (q[j * 2 + 1] - q[i * 2 + 1]) * (x - q[i * 2])
            val s = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
            if (s != 0) { if (sign != 0 && s != sign) return false; sign = s }
        }
        return true
    }

    fun center(q: FloatArray) = floatArrayOf((q[0] + q[4]) / 2f, (q[1] + q[5]) / 2f)

    /**
     * Skala terhadap sudut seberang bila sudut [corner] ditarik dari ([sx], [sy]) ke ([x], [y]). Sisi terpanjangnya dijaga di
     * antara [least] dan [most], jadi tidak bisa terbalik atau menghilang.
     */
    fun scale(q: FloatArray, corner: Int, sx: Float, sy: Float, x: Float, y: Float, least: Float, most: Float): Float {
        val o = (corner + 2) % 4
        val vx = sx - q[o * 2]; val vy = sy - q[o * 2 + 1]
        val len2 = vx * vx + vy * vy
        val side = max(hypot(q[2] - q[0], q[3] - q[1]), hypot(q[6] - q[0], q[7] - q[1]))
        if (len2 < 0.0001f || side < 0.0001f) return 1f
        val s = ((x - q[o * 2]) * vx + (y - q[o * 2 + 1]) * vy) / len2
        // Yang sudah lebih kecil atau lebih besar dari batasnya boleh tetap seukuran itu.
        return s.coerceIn(min(1f, least / side), max(1f, most / side))
    }

    /** Putaran (derajat) bila tombol putar [q] ditarik dari ([sx], [sy]) ke ([x], [y]); tepi atasnya melekat ke kelipatan 45 derajat. */
    fun turn(q: FloatArray, sx: Float, sy: Float, x: Float, y: Float): Float {
        val c = center(q)
        val by = degrees(y - c[1], x - c[0]) - degrees(sy - c[1], sx - c[0])
        val edge = degrees(q[3] - q[1], q[2] - q[0])
        return snapAngle(edge + by) - edge
    }

    private fun degrees(y: Float, x: Float) = Math.toDegrees(atan2(y.toDouble(), x.toDouble())).toFloat()

    /** [deg] melekat ke kelipatan 45 derajat bila kurang dari [reach] derajat darinya. */
    fun snapAngle(deg: Float, reach: Float = 3f): Float {
        val near = (deg / 45f).roundToInt() * 45f
        return if (abs(deg - near) <= reach) near else deg
    }

    /** Geseran supaya titik tengah kotak [q] tetap di halaman [w] x [h]: yang dipindah tidak bisa hilang keluar kertas. */
    fun keepInside(q: FloatArray, w: Float, h: Float, low: Float = 0f): FloatArray {
        val c = center(q)
        return floatArrayOf(c[0].coerceIn(low, w) - c[0], c[1].coerceIn(low, h) - c[1])
    }
}

/** Area yang dilingkari di halaman untuk dijadikan kartu hafalan. */
object AreaMath {
    /** Tulisan harus mengisi paling sedikit sebagian ini dari lebar dan tinggi lingkarannya untuk dianggap isi utamanya. */
    private const val FILLS_WIDTH = 0.5f
    private const val FILLS_HEIGHT = 0.3f

    /** Titik ([x], [y]) ada di dalam garis tertutup [p] (titik x, y). */
    fun inside(p: FloatArray, x: Float, y: Float): Boolean {
        var hit = false
        val n = p.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = p[i * 2 + 1]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (p[j * 2] - p[i * 2]) * (y - yi) / (yj - yi) + p[i * 2]) hit = !hit
            j = i
        }
        return hit
    }

    /**
     * Kotak (kiri, atas, kanan, bawah) isi area [outline]: rapat di sekeliling tulisannya, supaya baris di atas dan di bawahnya
     * tidak ikut terpotong. Kalau tulisannya hanya sebagian kecil (mis. garis bawah di halaman PDF), kotaknya sebesar lingkarannya.
     * [words] = kotak kata teks dokumen yang dilingkari.
     */
    fun box(outline: FloatArray, ink: List<VectorStroke>, words: List<FloatArray> = emptyList()): FloatArray {
        val drawn = FrameMath.boundsOf(outline)
        val step = max(1f, max(drawn[2] - drawn[0], drawn[3] - drawn[1]) / 60f)
        var out: FloatArray? = null
        fun add(b: FloatArray) {
            val o = out
            if (o == null) out = b.copyOf()
            else { o[0] = min(o[0], b[0]); o[1] = min(o[1], b[1]); o[2] = max(o[2], b[2]); o[3] = max(o[3], b[3]) }
        }
        words.forEach(::add)
        for (s in ink) {
            val b = s.box ?: continue
            if (b[2] < drawn[0] || b[0] > drawn[2] || b[3] < drawn[1] || b[1] > drawn[3]) continue
            if (s.share(step) { x, y -> inside(outline, x, y) } >= 0.5f) add(b)
        }
        val o = out ?: return drawn
        val main = o[2] - o[0] >= (drawn[2] - drawn[0]) * FILLS_WIDTH && o[3] - o[1] >= (drawn[3] - drawn[1]) * FILLS_HEIGHT
        return if (main) o else drawn
    }
}
