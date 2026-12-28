package com.drawpaint.app.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Papan tulis jauh lebih luas daripada isinya, jadi di luar kanvas yang ditampilkan hanya bagian yang terisi. */
object BoardFrame {
    /** Sisi papan tulis (piksel halaman), 2540 mm. */
    const val SIDE = 3200
    private const val MM = SIDE / 2540f
    private const val MARGIN = 10f * MM
    /** Paling kecil selembar A4 mendatar, supaya satu kata tidak memenuhi seluruh gambar. */
    private const val LEAST_W = 297f * MM
    private const val LEAST_H = 210f * MM
    /** Lebar dibanding tinggi, supaya isinya yang memanjang tetap enak dilihat. */
    private val SHAPE = 0.7f..2f

    /** Bagian (kiri, atas, kanan, bawah) papan [w] x [h] yang memuat [content]; papan kosong = tengahnya. */
    fun of(content: FloatArray?, w: Int = SIDE, h: Int = SIDE): IntArray {
        val c = content ?: floatArrayOf(w / 2f, h / 2f, w / 2f, h / 2f)
        var wide = max(LEAST_W, c[2] - c[0] + 2 * MARGIN); var tall = max(LEAST_H, c[3] - c[1] + 2 * MARGIN)
        wide = max(wide, tall * SHAPE.start); tall = max(tall, wide / SHAPE.endInclusive)
        wide = min(wide, w.toFloat()); tall = min(tall, h.toFloat())
        val l = ((c[0] + c[2] - wide) / 2f).coerceIn(0f, w - wide); val t = ((c[1] + c[3] - tall) / 2f).coerceIn(0f, h - tall)
        return intArrayOf(floor(l).toInt(), floor(t).toInt(), min(w, ceil(l + wide).toInt()), min(h, ceil(t + tall).toInt()))
    }

    /** Kotak yang memuat [a] dan [b]. */
    fun join(a: FloatArray?, b: FloatArray): FloatArray =
        if (a == null) b.copyOf(4) else floatArrayOf(min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3]))
}
