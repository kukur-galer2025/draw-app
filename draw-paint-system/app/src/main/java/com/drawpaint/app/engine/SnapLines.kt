package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Perataan benda yang sedang digeser: tepi atau tengahnya menempel ke tepi atau tengah benda lain, dan ke tengah halaman.
 * Tanpa Android supaya bisa dites.
 */
object SnapLines {
    /**
     * Geseran tambahan [dx], [dy] supaya rata, dan garis yang menunjukkannya (x1, y1, x2, y2 per garis). [atX], [atY] = garis
     * yang ditempeli tepi kiri dan atasnya; NaN = sumbu itu bebas.
     */
    class Result(val dx: Float, val dy: Float, val lines: FloatArray, val atX: Float, val atY: Float)

    /** Selisih yang masih dianggap rata (px dokumen). */
    private const val SAME = 0.6f

    /**
     * [b] = kotak yang digeser (kiri, atas, kanan, bawah), [others] = kotak benda lain, [reach] = jarak terjauh untuk menempel.
     * [width] dan [height] NaN = tanpa halaman, jadi tidak ada tengahnya.
     */
    fun of(b: FloatArray, others: List<FloatArray>, width: Float, height: Float, reach: Float): Result {
        val dx = shift(b, others, width, 0, reach); val dy = shift(b, others, height, 1, reach)
        val at = floatArrayOf(b[0] + (dx ?: 0f), b[1] + (dy ?: 0f), b[2] + (dx ?: 0f), b[3] + (dy ?: 0f))
        val lines = ArrayList<Float>()
        if (dx != null) mark(at, others, width, height, 0, lines)
        if (dy != null) mark(at, others, height, width, 1, lines)
        return Result(dx ?: 0f, dy ?: 0f, lines.toFloatArray(), if (dx != null) at[0] else Float.NaN, if (dy != null) at[1] else Float.NaN)
    }

    /** Awal, tengah, atau akhir kotak di sumbu [axis]: 0 = mendatar, 1 = tegak. */
    private fun edge(b: FloatArray, axis: Int, k: Int) = when (k) { 0 -> b[axis]; 1 -> (b[axis] + b[axis + 2]) / 2f; else -> b[axis + 2] }

    /** Bagian benda lain yang bisa rata dengan bagian [k]: tengah hanya dengan tengah, tepi dengan kedua tepinya. */
    private fun mates(k: Int) = if (k == 1) CENTER else EDGES
    private val CENTER = intArrayOf(1)
    private val EDGES = intArrayOf(0, 2)

    /** Geseran terkecil yang membuatnya rata; null = tidak ada yang cukup dekat. */
    private fun shift(b: FloatArray, others: List<FloatArray>, size: Float, axis: Int, reach: Float): Float? {
        var best: Float? = null; var least = Float.MAX_VALUE
        fun look(target: Float, k: Int, extra: Float) {
            val d = target - edge(b, axis, k)
            if (abs(d) <= reach && abs(d) + extra < least) { least = abs(d) + extra; best = d }
        }
        look(size / 2f, 1, 0f)
        // Tepi yang sama (kiri dengan kiri) didahulukan daripada tepi yang berseberangan.
        for (o in others) for (k in 0..2) for (j in mates(k)) look(edge(o, axis, j), k, if (j == k) 0f else reach / 4f)
        return best
    }

    /** Garis di setiap tepi [b] yang rata, sepanjang semua benda yang sebaris dengannya. */
    private fun mark(b: FloatArray, others: List<FloatArray>, size: Float, across: Float, axis: Int, out: MutableList<Float>) {
        val side = 1 - axis
        for (k in 0..2) {
            val at = edge(b, axis, k)
            var from = Float.MAX_VALUE; var to = -Float.MAX_VALUE
            if (k == 1 && abs(at - size / 2f) < SAME) { from = 0f; to = across }
            for (o in others) if (mates(k).any { abs(edge(o, axis, it) - at) < SAME }) { from = min(from, o[side]); to = max(to, o[side + 2]) }
            if (from > to) continue
            from = min(from, b[side]); to = max(to, b[side + 2])
            if (axis == 0) { out.add(at); out.add(from); out.add(at); out.add(to) } else { out.add(from); out.add(at); out.add(to); out.add(at) }
        }
    }
}
