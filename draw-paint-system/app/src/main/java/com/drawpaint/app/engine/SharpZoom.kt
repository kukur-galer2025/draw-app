package com.drawpaint.app.engine

import kotlin.math.abs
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

    fun intersects(b: FloatArray, r: FloatArray) = b[2] >= r[0] && b[0] <= r[2] && b[3] >= r[1] && b[1] <= r[3]
}
