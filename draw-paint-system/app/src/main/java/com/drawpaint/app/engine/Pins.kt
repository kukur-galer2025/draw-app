package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.hypot

/** Penanda komentar atau pengingat ([clock]) di halaman. Ujung kiri bawah gelembungnya menunjuk ([x], [y]) dalam koordinat dokumen. */
data class PagePin(val x: Float, val y: Float, val done: Boolean = false, val clock: Boolean = false)

/**
 * Letak gelembung komentar. Ukurannya tetap di layar dan selalu tegak, walau halamannya diperbesar, diputar, atau dicermin.
 * Matriksnya [a, b, c, d]: geser (x, y) di dokumen = (a·x + c·y, b·x + d·y) di layar.
 */
object PinMath {
    /** Titik dokumen yang terletak ([ox], [oy]) px layar dari titik dokumen ([x], [y]). Null bila tampilannya gepeng. */
    fun away(m: FloatArray, x: Float, y: Float, ox: Float, oy: Float): FloatArray? {
        val det = m[0] * m[3] - m[1] * m[2]
        if (abs(det) < 1e-9f) return null
        return floatArrayOf(x + (m[3] * ox - m[2] * oy) / det, y + (m[0] * oy - m[1] * ox) / det)
    }

    /** Urutan penanda yang gelembungnya ada di titik dokumen (x, y), atau -1. [size] = sisi gelembung, [reach] = jangkauan jari (px layar). */
    fun hit(m: FloatArray, pins: List<PagePin>, x: Float, y: Float, size: Float, reach: Float): Int {
        var best = -1; var near = reach
        pins.forEachIndexed { i, p ->
            val dx = x - p.x; val dy = y - p.y
            val sx = m[0] * dx + m[2] * dy - size / 2f
            val sy = m[1] * dx + m[3] * dy + size / 2f
            val d = hypot(sx, sy)
            if (d <= near) { near = d; best = i }
        }
        return best
    }
}
