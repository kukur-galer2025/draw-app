package com.drawpaint.app.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Papan tulis jauh lebih luas daripada isinya, jadi di luar kanvas yang ditampilkan hanya bagian yang terisi. */
object BoardFrame {
    /** Sisi papan tulis (piksel halaman), 2540 mm. */
    const val SIDE = 3200
    /** Isi papan boleh sejauh ini (piksel halaman) di luar [SIDE]: kira-kira 100 × 100 meter, sejauh hitungan pecahannya masih teliti. */
    const val REACH = 62_500f
    private const val MM = SIDE / 2540f
    private const val MARGIN = 10f * MM
    /** Lebih jauh dari zoom ini (1 = ukuran nyata), alat tidak lagi mengecil bersama papannya. */
    private const val FAR = 0.6f
    /** Paling kecil selembar A4 mendatar, supaya satu kata tidak memenuhi seluruh gambar. */
    private const val LEAST_W = 297f * MM
    private const val LEAST_H = 210f * MM
    /** Lebar dibanding tinggi, supaya isinya yang memanjang tetap enak dilihat. */
    private val SHAPE = 0.7f..2f

    /** Bagian (kiri, atas, kanan, bawah) papan yang memuat [content], di mana pun letaknya; papan kosong = tengahnya. */
    fun of(content: FloatArray?): IntArray {
        val c = content ?: floatArrayOf(SIDE / 2f, SIDE / 2f, SIDE / 2f, SIDE / 2f)
        var wide = max(LEAST_W, c[2] - c[0] + 2 * MARGIN); var tall = max(LEAST_H, c[3] - c[1] + 2 * MARGIN)
        wide = max(wide, tall * SHAPE.start); tall = max(tall, wide / SHAPE.endInclusive)
        val l = (c[0] + c[2] - wide) / 2f; val t = (c[1] + c[3] - tall) / 2f
        return intArrayOf(floor(l).toInt(), floor(t).toInt(), ceil(l + wide).toInt(), ceil(t + tall).toInt())
    }

    /**
     * Berapa kali alat dan benda baru dibesarkan di papan yang dilihat dari jauh pada [zoom]. Tanpa ini, pena 1 mm di papan yang
     * tampil 8% hanya setebal 0,08 mm di layar, dan penghapusnya hampir tidak mengenai apa pun.
     */
    fun far(zoom: Float): Float = if (zoom > 0f && zoom < FAR) FAR / zoom else 1f

    /** Kotak yang memuat [a] dan [b]. */
    fun join(a: FloatArray?, b: FloatArray): FloatArray =
        if (a == null) b.copyOf(4) else floatArrayOf(min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3]))
}
