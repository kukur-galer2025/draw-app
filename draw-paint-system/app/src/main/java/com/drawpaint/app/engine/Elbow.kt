package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Jalur garis penghubung yang berbelok siku. Di halaman jalurnya selalu mendatar dan tegak; di [ShapeSpec.elbow] sudut-sudutnya
 * disimpan relatif terhadap garis lurus antara kedua ujungnya, supaya ikut benar saat digeser, diputar, dan diperbesar.
 */
object Elbow {
    const val AUTO = -1
    const val UP = 0
    const val RIGHT = 1
    const val DOWN = 2
    const val LEFT = 3

    fun opposite(side: Int) = (side + 2) % 4

    /** Arah mendatar atau tegak yang paling dekat dengan ([dx], [dy]). */
    fun side(dx: Float, dy: Float) = if (abs(dx) >= abs(dy)) (if (dx >= 0f) RIGHT else LEFT) else if (dy >= 0f) DOWN else UP

    /**
     * Sudut-sudut dari ([ax], [ay]) ke ([bx], [by]), tanpa kedua ujungnya. [out] dan [into] = arah menjauh dari benda di ujung
     * itu ([AUTO] = ujungnya bebas), [gap] = jarak lurus sebelum berbelok, [shift] = geseran ruas tengahnya.
     */
    fun route(ax: Float, ay: Float, bx: Float, by: Float, out: Int = AUTO, into: Int = AUTO, gap: Float = 0f, shift: Float = 0f): FloatArray {
        val dx = bx - ax; val dy = by - ay
        val o: Int; val i: Int
        when {
            out != AUTO -> { o = out; i = if (into != AUTO) into else partner(out, dx, dy) }
            into != AUTO -> { i = into; o = partner(into, -dx, -dy) }
            else -> { o = side(dx, dy); i = opposite(o) }
        }
        // Semua kasus dihitung seolah berangkat ke kanan.
        val upright = o == UP || o == DOWN
        val d = if (o == RIGHT || o == DOWN) 1f else -1f
        val x0 = (if (upright) ay else ax) * d; val y0 = if (upright) ax else ay
        val x1 = (if (upright) by else bx) * d; val y1 = if (upright) bx else by
        val end = if (upright) when (i) { UP -> LEFT; LEFT -> UP; DOWN -> RIGHT; else -> DOWN } else i
        val aim = if (d < 0f && (end == LEFT || end == RIGHT)) opposite(end) else end
        val p = rightward(x0, y0, x1, y1, aim, gap, shift, d)
        return FloatArray(p.size) { k -> val x = p[k / 2 * 2] * d; val y = p[k / 2 * 2 + 1]; if ((k % 2 == 0) != upright) x else y }.let { tidy(ax, ay, it, bx, by) }
    }

    /** Arah ujung bebas di ([dx], [dy]) dari ujung yang berangkat ke [side]. */
    private fun partner(side: Int, dx: Float, dy: Float): Int = when (side) {
        RIGHT -> if (dx > 0f) LEFT else if (dy > 0f) UP else DOWN
        LEFT -> if (dx < 0f) RIGHT else if (dy > 0f) UP else DOWN
        DOWN -> if (dy > 0f) UP else if (dx > 0f) LEFT else RIGHT
        else -> if (dy < 0f) DOWN else if (dx > 0f) LEFT else RIGHT
    }

    private fun rightward(ax: Float, ay: Float, bx: Float, by: Float, into: Int, gap: Float, shift: Float, d: Float): FloatArray {
        val far = ax + gap
        return when (into) {
            LEFT -> if (bx - ax >= gap * 1.2f) {
                val m = (ax + bx) / 2 + shift * d
                floatArrayOf(m, ay, m, by)
            } else {
                // Tujuannya ada di belakang: memutar lewat sela di antaranya, atau lewat atasnya bila sejajar.
                val m = (if (abs(by - ay) < gap * 2) min(ay, by) - gap * 3 else (ay + by) / 2) + shift
                floatArrayOf(far, ay, far, m, bx - gap, m, bx - gap, by)
            }
            RIGHT -> {
                val edge = max(ax, bx)
                val m = max(edge + gap + shift * d, edge + gap * 0.5f)
                floatArrayOf(m, ay, m, by)
            }
            else -> {
                val s = if (into == UP) -1f else 1f
                val ahead = bx - ax > gap * 0.5f; val clear = (ay - by) * s > gap * 0.5f
                val over = if (s < 0f) min(ay, by) - gap else max(ay, by) + gap
                when {
                    ahead && clear -> floatArrayOf(bx, ay)
                    ahead -> ((ax + bx) / 2).let { floatArrayOf(it, ay, it, by + s * gap, bx, by + s * gap) }
                    clear -> ((ay + by) / 2).let { floatArrayOf(far, ay, far, it, bx, it) }
                    else -> floatArrayOf(far, ay, far, over, bx, over)
                }
            }
        }
    }

    /** Tanpa sudut yang sebenarnya lurus atau bertumpuk. */
    private fun tidy(ax: Float, ay: Float, p: FloatArray, bx: Float, by: Float): FloatArray {
        val out = ArrayList<Float>()
        var px = ax; var py = ay
        for (k in 0 until p.size / 2) {
            val x = p[k * 2]; val y = p[k * 2 + 1]
            val nx = if (k * 2 + 2 < p.size) p[k * 2 + 2] else bx; val ny = if (k * 2 + 3 < p.size) p[k * 2 + 3] else by
            val straight = abs((x - px) * (ny - y) - (y - py) * (nx - x)) < 0.01f * max(1f, hypot(nx - px, ny - py)) && (x - px) * (nx - x) + (y - py) * (ny - y) >= 0f
            if (straight || hypot(x - px, y - py) < 0.05f) continue
            out.add(x); out.add(y); px = x; py = y
        }
        return out.toFloatArray()
    }

    /** Titik-titik [p] di halaman menjadi bagian dari garis lurus ([ax], [ay])-([bx], [by]). */
    fun toLine(p: FloatArray, ax: Float, ay: Float, bx: Float, by: Float): List<Float> {
        val len = max(1f, hypot(bx - ax, by - ay)); val ux = (bx - ax) / len; val uy = (by - ay) / len
        return List(p.size) { i ->
            val x = p[i / 2 * 2] - ax; val y = p[i / 2 * 2 + 1] - ay
            if (i % 2 == 0) (x * ux + y * uy) / len else (y * ux - x * uy) / len
        }
    }

    /** Kebalikan [toLine] untuk garis yang sisi bawahnya searah ([nx], [ny]). */
    fun toPage(p: List<Float>, ax: Float, ay: Float, bx: Float, by: Float, nx: Float, ny: Float): FloatArray {
        val len = hypot(bx - ax, by - ay)
        return FloatArray(p.size) { i ->
            val x = p[i / 2 * 2]; val y = p[i / 2 * 2 + 1]
            if (i % 2 == 0) ax + (bx - ax) * x + nx * len * y else ay + (by - ay) * x + ny * len * y
        }
    }

    /** Ruas yang bisa digeser: yang tengah, bila jumlah sudutnya genap. Nomor sudut pertamanya, atau -1. */
    fun middle(corners: Int) = if (corners >= 2 && corners % 2 == 0) corners / 2 - 1 else -1

    /** Garis lewat titik-titik [p] dengan belokan sehalus [radius]. */
    fun smooth(p: FloatArray, radius: Float): FloatArray {
        if (p.size <= 4) return p
        val out = arrayListOf(p[0], p[1])
        for (i in 1 until p.size / 2 - 1) {
            val x = p[i * 2]; val y = p[i * 2 + 1]
            val ax = p[i * 2 - 2] - x; val ay = p[i * 2 - 1] - y; val bx = p[i * 2 + 2] - x; val by = p[i * 2 + 3] - y
            val la = hypot(ax, ay); val lb = hypot(bx, by)
            val r = min(radius, min(la, lb) / 2)
            if (r < 0.05f) { out.add(x); out.add(y); continue }
            for (k in 0..CURVE) {
                val t = k / CURVE.toFloat(); val u = (1 - t) * (1 - t) * r / la; val v = t * t * r / lb
                out.add(x + ax * u + bx * v); out.add(y + ay * u + by * v)
            }
        }
        out.add(p[p.size - 2]); out.add(p[p.size - 1])
        return out.toFloatArray()
    }

    private const val CURVE = 10
}
