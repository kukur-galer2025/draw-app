package com.drawpaint.app.engine

import com.drawpaint.app.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Seberapa kuat getaran pen dihaluskan. [minHz] = batas frekuensi saat pen hampir diam, [slope] = tambahan Hz per mm/detik:
 * makin cepat pen bergerak makin sedikit yang disaring, jadi tulisan cepat tidak tertinggal dan sudutnya tetap tajam.
 */
enum class Smoothing(val label: String, val minHz: Float, val slope: Float) {
    OFF(tr("Mati"), 0f, 0f),
    LOW(tr("Ringan"), 10f, 0.45f),
    MEDIUM(tr("Sedang"), 5f, 0.22f),
    HIGH(tr("Kuat"), 2f, 0.08f),
}

/**
 * Penghalus titik pen (filter One Euro) di koordinat layar, karena getaran berasal dari sensor layar dan bukan dari ukuran
 * kertasnya. Tekanan dihaluskan terpisah supaya ketebalan tidak bergerigi. Tidak menyentuh kelas Android, jadi bisa diuji.
 */
class InkFilter {
    var level = Smoothing.LOW
    /** Piksel layar per milimeter. */
    var pxPerMm = 10f

    var x = 0f; private set
    var y = 0f; private set
    var p = 0f; private set
    private var rawX = 0f
    private var rawY = 0f
    /** Kecepatan yang sudah disaring, mm/detik per sumbu: getaran bolak-balik saling meniadakan, jadi tidak dikira gerakan cepat. */
    private var vx = 0f
    private var vy = 0f
    private var at = 0L

    fun reset(x0: Float, y0: Float, p0: Float, time: Long) {
        x = x0; y = y0; p = p0
        rawX = x0; rawY = y0
        vx = 0f; vy = 0f
        at = time
    }

    /** Masukkan titik mentah; hasilnya di [x], [y], [p]. */
    fun feed(nx: Float, ny: Float, np: Float, time: Long) {
        val dt = max(1L, time - at) / 1000f
        at = time
        p += (np - p) * alpha(PRESSURE_HZ, dt)
        if (level == Smoothing.OFF) { x = nx; y = ny; return }
        val s = alpha(SPEED_HZ, dt)
        vx += ((nx - rawX) / pxPerMm / dt - vx) * s
        vy += ((ny - rawY) / pxPerMm / dt - vy) * s
        rawX = nx; rawY = ny
        val k = alpha(level.minHz + level.slope * hypot(vx, vy), dt)
        x += (nx - x) * k
        y += (ny - y) * k
    }

    private fun alpha(hz: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * hz)
        return dt / (dt + tau)
    }

    private companion object {
        const val PRESSURE_HZ = 14f
        const val SPEED_HZ = 20f
    }
}

/**
 * Apakah pen ini benar-benar melaporkan tekanan. Ada pen dan layar yang selalu mengirim angka yang sama; untuk itu garisnya
 * dibuat setebal pilihan pengguna, bukan mengikuti angka yang tidak berarti.
 */
class PressureSense(
    /** Hasil pengamatan sebelumnya di perangkat ini: null = belum diketahui. */
    known: Boolean? = null,
) {
    var lowest = Float.MAX_VALUE; private set
    var highest = -Float.MAX_VALUE; private set
    private var samples = 0
    /** null = belum cukup data. */
    var varies: Boolean? = known
        private set

    /** Dianggap bekerja sampai terbukti angkanya tidak pernah berubah. */
    val live: Boolean get() = varies != false

    /** Catat satu tekanan mentah. True bila kesimpulannya baru saja berubah. */
    fun observe(raw: Float): Boolean {
        lowest = min(lowest, raw); highest = max(highest, raw)
        samples++
        val now = when {
            highest - lowest > MIN_RANGE -> true
            samples >= ENOUGH -> false
            else -> varies
        }
        if (now == varies) return false
        varies = now
        return true
    }

    fun reset() { lowest = Float.MAX_VALUE; highest = -Float.MAX_VALUE; samples = 0 }

    companion object {
        /** Tekanan untuk jari dan pen tanpa sensor tekanan. */
        const val FIXED = 0.6f
        private const val MIN_RANGE = 0.02f
        private const val ENOUGH = 240
    }
}

/** Kurva Catmull-Rom sentripetal di antara dua titik goresan; melewati semua titik dan tidak membentuk simpul. */
internal object InkCurve {
    /** Titik kendali Bezier untuk ruas p1 -> p2: hasil di [out] = x1, y1, x2, y2. */
    fun controls(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, out: FloatArray) {
        val d2 = hypot(x2 - x1, y2 - y1)
        val first = handle(x0, y0, x1, y1, x2, y2, d2, out, 0)
        val last = handle(x3, y3, x2, y2, x1, y1, d2, out, 2)
        if (!first && last) follow(x1, y1, x2, y2, out, from = 2, to = 0)
        if (!last && first) follow(x2, y2, x1, y1, out, from = 0, to = 2)
    }

    /** Ujung goresan dan sudut tajam tidak punya arah sendiri: ruasnya dijadikan parabola, mengikuti pegangan di (tx, ty). */
    private fun follow(x: Float, y: Float, tx: Float, ty: Float, out: FloatArray, from: Int, to: Int) {
        val qx = tx + 1.5f * (out[from] - tx); val qy = ty + 1.5f * (out[from + 1] - ty)
        out[to] = x + (qx - x) * 2f / 3f; out[to + 1] = y + (qy - y) * 2f / 3f
    }

    /** Pegangan di titik (x, y) ke arah (tx, ty), dengan (px, py) tetangga di sisi lainnya. False = arahnya tidak diketahui. */
    private fun handle(px: Float, py: Float, x: Float, y: Float, tx: Float, ty: Float, d: Float, out: FloatArray, at: Int): Boolean {
        val b = hypot(x - px, y - py)
        if (b < 1e-3f || d < 1e-3f || corner(px, py, x, y, tx, ty, b, d)) {
            out[at] = x + (tx - x) / 3f; out[at + 1] = y + (ty - y) / 3f
            return false
        }
        val sb = kotlin.math.sqrt(b); val sd = kotlin.math.sqrt(d)
        val w = 3f * sb * (sb + sd)
        val k = 2f * b + 3f * sb * sd + d
        out[at] = (b * tx - d * px + k * x) / w
        out[at + 1] = (b * ty - d * py + k * y) / w
        return true
    }

    private fun corner(px: Float, py: Float, x: Float, y: Float, tx: Float, ty: Float, b: Float, d: Float) =
        ((x - px) * (tx - x) + (y - py) * (ty - y)) / (b * d) < CORNER_COS

    /** Banyak potongan lurus yang cukup untuk ruas ini. [px] = [BrushSettings.px]. */
    fun pieces(x1: Float, y1: Float, x2: Float, y2: Float, c: FloatArray, px: Float = 1f): Int {
        val d = hypot(x2 - x1, y2 - y1)
        if (d < 1e-3f * px) return 1
        // Jarak pegangan dari garis lurusnya = seberapa melengkung ruasnya.
        val bend = max(abs((c[0] - x1) * (y2 - y1) - (c[1] - y1) * (x2 - x1)), abs((c[2] - x1) * (y2 - y1) - (c[3] - y1) * (x2 - x1))) / d
        return if (bend < 0.05f * px) 1 else (2f + kotlin.math.sqrt(bend / px) * 3f + d / px / 24f).toInt().coerceIn(2, 24)
    }

    /** Belokan lebih dari 100 derajat adalah sudut yang disengaja, bukan lengkungan. */
    private const val CORNER_COS = -0.17f
}
