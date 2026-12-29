package com.drawpaint.app.engine

import kotlin.math.hypot
import kotlin.math.max

/** Letak bentuk baru yang tumbuh dari sisi bentuk lain; tanpa Android supaya bisa dites. */
object Sprouts {
    /** Sebanyak ini tempat di kiri dan kanannya dicoba sebelum menyerah. */
    private const val TRIES = 12

    /**
     * Sudut-sudut kembaran [q] (selebar [w], setinggi [h]) sejauh [gap] dari sisi [side]-nya. Bila tempatnya sudah berisi salah
     * satu dari [taken] (kotak kiri, atas, kanan, bawah), dicari yang terdekat di sampingnya. Null = tidak muat di halaman, dari
     * [low] sampai [docW] dan [docH].
     */
    fun place(q: FloatArray, side: Int, w: Float, h: Float, gap: Float, taken: List<FloatArray>, docW: Float, docH: Float, low: Float = 0f): FloatArray? {
        val ux = (q[2] - q[0]) / max(1e-3f, w); val uy = (q[3] - q[1]) / max(1e-3f, w)
        val vx = (q[6] - q[0]) / max(1e-3f, h); val vy = (q[7] - q[1]) / max(1e-3f, h)
        val across = side == Elbow.RIGHT || side == Elbow.LEFT
        val out = (if (across) w else h) + gap
        val sign = if (side == Elbow.RIGHT || side == Elbow.DOWN) 1f else -1f
        val ox = (if (across) ux else vx) * out * sign; val oy = (if (across) uy else vy) * out * sign
        val step = (if (across) h else w) + gap * 0.5f
        val px = (if (across) vx else ux) * step; val py = (if (across) vy else uy) * step
        var spare: FloatArray? = null
        for (k in 0..TRIES * 2) {
            val n = if (k % 2 == 1) (k + 1) / 2 else -k / 2
            val at = FloatArray(8) { q[it] + if (it % 2 == 0) ox + px * n else oy + py * n }
            val b = FrameMath.boundsOf(at)
            if (b[0] < low || b[1] < low || b[2] > docW || b[3] > docH) continue
            val room = gap * 0.2f
            if (taken.none { it[0] < b[2] + room && it[2] > b[0] - room && it[1] < b[3] + room && it[3] > b[1] - room }) return at
            if (spare == null) spare = at
        }
        return spare
    }

    /** Panjang garis lurus dari ([ax], [ay]) ke ([bx], [by]) sebagai benda; tidak pernah nol. */
    fun line(ax: Float, ay: Float, bx: Float, by: Float, spec: ShapeSpec, seed: Long, holder: BrushSettings) =
        VectorStroke(holder, ObjectMath.points(ShapeLines.lineQuad(ax, ay, bx, by)), seed, obj = PageObject(max(1f, hypot(bx - ax, by - ay)), 1f, shape = spec))
}
