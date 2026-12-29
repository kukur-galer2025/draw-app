package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Matematika detail tajam (matriks 4x4 kolom mayor, transformasi 2D afin). */
object SharpZoom {
    /** Layer yang bisa digambar langsung ke layar di atas komposit (detail tajam) tanpa mengubah hasil. */
    fun screenBlendable(type: LayerType, blend: BlendMode, clip: Boolean, masked: Boolean): Boolean =
        type != LayerType.ADJUST && !clip && !masked &&
            (blend == BlendMode.NORMAL || blend == BlendMode.MULTIPLY || blend == BlendMode.SCREEN)

    /**
     * Piksel layar (y ke bawah) -> NDC untuk buffer GLFrontBufferedRenderer. Buffer itu menampilkan baris 0 di tepi ATAS
     * layar, jadi y = 0 harus jatuh di NDC -1, kebalikan dari framebuffer GL biasa. Ditulis sendiri (tanpa
     * android.opengl.Matrix) supaya bisa dites di JVM.
     */
    fun screenProjection(out: FloatArray, width: Int, height: Int) {
        out.fill(0f)
        out[0] = 2f / width; out[5] = 2f / height; out[10] = -1f
        out[12] = -1f; out[13] = -1f; out[15] = 1f
    }

    /** Piksel tujuan per piksel dokumen (rata-rata kedua sumbu). */
    fun scale(m: FloatArray): Float = sqrt(abs(m[0] * m[5] - m[1] * m[4]))

    /**
     * Persegi dokumen yang terlihat untuk [mvp] dokumen -> NDC (-1..1). Hasil (l, t, r, b) di [out].
     * False kalau matriks tidak bisa dibalik.
     */
    fun visibleRect(mvp: FloatArray, out: FloatArray): Boolean {
        val a = mvp[0]; val b = mvp[4]; val c = mvp[1]; val d = mvp[5]
        val tx = mvp[12]; val ty = mvp[13]
        val det = a * d - b * c
        if (abs(det) < 1e-12f) return false
        out[0] = Float.MAX_VALUE; out[1] = Float.MAX_VALUE; out[2] = -Float.MAX_VALUE; out[3] = -Float.MAX_VALUE
        for (k in 0 until 4) {
            val nx = (if (k == 1 || k == 2) 1f else -1f) - tx
            val ny = (if (k >= 2) 1f else -1f) - ty
            val x = (d * nx - b * ny) / det
            val y = (-c * nx + a * ny) / det
            out[0] = min(out[0], x); out[1] = min(out[1], y); out[2] = max(out[2], x); out[3] = max(out[3], y)
        }
        return true
    }

    /**
     * Bagian halaman [w]×[h] yang digambar ulang untuk [seen] (kiri, atas, kanan, bawah) pada [scale]: diperluas ke samping
     * dulu, lalu ke atas dan bawah, selama hasilnya tidak lebih dari [budget] piksel dan [side] per sisi. Geseran kecil jadi
     * tidak perlu digambar ulang.
     */
    fun spread(seen: FloatArray, w: Float, h: Float, scale: Float, budget: Float, side: Float): FloatArray {
        val sw = (seen[2] - seen[0]) * scale; val sh = (seen[3] - seen[1]) * scale
        val tw = min(min(w * scale, side), max(sw, budget / sh)) / scale
        val th = min(min(h * scale, side), max(sh, budget / (tw * scale))) / scale
        val l = ((seen[0] + seen[2] - tw) / 2f).coerceIn(0f, max(0f, w - tw))
        val t = ((seen[1] + seen[3] - th) / 2f).coerceIn(0f, max(0f, h - th))
        return floatArrayOf(l, t, l + tw, t + th)
    }

    /**
     * Geseran (px dokumen) supaya titik ([x], [y]) jatuh tepat di piksel layar pada [m]; null kalau halamannya miring.
     * Gambar yang dibuat seukuran layar jadi tidak dikaburkan pembulatan posisi.
     */
    fun toPixel(m: FloatArray, x: Float, y: Float): FloatArray? {
        val a = m[0]; val b = m[1]; val c = m[4]; val d = m[5]
        val det = a * d - b * c
        if (abs(det) < 1e-12f) return null
        if (abs(b) + abs(c) > 1e-4f && abs(a) + abs(d) > 1e-4f) return null
        val px = a * x + c * y + m[12]; val py = b * x + d * y + m[13]
        val ex = floor(px + 0.5f) - px; val ey = floor(py + 0.5f) - py
        return floatArrayOf((d * ex - c * ey) / det, (a * ey - b * ex) / det)
    }

    /** Persegi dokumen yang memuat kotak piksel [part] (x, y dari baris 0, lebar, tinggi) di sasaran [w] x [h] dengan [mvp], dilebihkan satu piksel. */
    fun docBox(mvp: FloatArray, part: IntArray, w: Int, h: Int, out: FloatArray) {
        val sub = mvp.copyOf()
        // Kotaknya dijadikan seluruh layar, lalu dibaca seperti biasa.
        val kx = w / (part[2] + 2f); val ky = h / (part[3] + 2f)
        val mx = (part[0] + part[2] / 2f) / w * 2f - 1f; val my = (part[1] + part[3] / 2f) / h * 2f - 1f
        for (k in intArrayOf(0, 4)) { sub[k] = mvp[k] * kx; sub[k + 1] = mvp[k + 1] * ky }
        sub[12] = (mvp[12] - mx) * kx; sub[13] = (mvp[13] - my) * ky
        if (!visibleRect(sub, out)) out.fill(0f)
    }

    fun intersects(b: FloatArray, r: FloatArray) = b[2] >= r[0] && b[0] <= r[2] && b[3] >= r[1] && b[1] <= r[3]

    /** Kotak dokumen (l, t, r, b) -> piksel tujuan seukuran [w] x [h] untuk glScissor: x, y (dari baris 0), lebar, tinggi. */
    fun pixelBox(rect: FloatArray, mvp: FloatArray, w: Int, h: Int): IntArray {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (k in 0 until 4) {
            val x = if (k % 2 == 0) rect[0] else rect[2]
            val y = if (k < 2) rect[1] else rect[3]
            val px = (mvp[0] * x + mvp[4] * y + mvp[12] + 1f) / 2f * w
            val py = (mvp[1] * x + mvp[5] * y + mvp[13] + 1f) / 2f * h
            x0 = min(x0, px); x1 = max(x1, px); y0 = min(y0, py); y1 = max(y1, py)
        }
        val l = floor(x0).toInt().coerceIn(0, w); val t = floor(y0).toInt().coerceIn(0, h)
        return intArrayOf(l, t, ceil(x1).toInt().coerceIn(l, w) - l, ceil(y1).toInt().coerceIn(t, h) - t)
    }
}
