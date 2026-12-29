package com.drawpaint.app.engine

/** Jarak susunan baru dari tepi halaman dan dari tulisan yang sudah ada. */
const val PLAN_EDGE_MM = 8f

/** Mencari tempat untuk susunan baru di halaman yang mungkin sudah berisi. */
object PlanSpot {
    /**
     * Titik tengah untuk kotak [w] x [h]: di ([x], [y]) kalau tidak menimpa [content], kalau tidak di sampingnya dengan jarak [gap].
     * Selalu di dalam halaman, dari [low] sampai [docW] dan [docH]; bila semuanya penuh, tetap di sekitar ([x], [y]).
     */
    fun of(w: Float, h: Float, x: Float, y: Float, content: FloatArray?, gap: Float, docW: Float, docH: Float, low: Float = 0f): FloatArray {
        fun inX(v: Float) = if (w >= docW - low) (low + docW) / 2 else v.coerceIn(low + w / 2, docW - w / 2)
        fun inY(v: Float) = if (h >= docH - low) (low + docH) / 2 else v.coerceIn(low + h / 2, docH - h / 2)
        val home = floatArrayOf(inX(x), inY(y))
        val c = content ?: return home
        val spots = listOf(
            home,
            floatArrayOf(c[2] + gap + w / 2, inY(y)), floatArrayOf(inX(x), c[3] + gap + h / 2),
            floatArrayOf(c[0] - gap - w / 2, inY(y)), floatArrayOf(inX(x), c[1] - gap - h / 2),
        )
        return spots.firstOrNull { (a, b) ->
            val free = a + w / 2 <= c[0] || a - w / 2 >= c[2] || b + h / 2 <= c[1] || b - h / 2 >= c[3]
            free && a - w / 2 >= low - 1f && a + w / 2 <= docW + 1f && b - h / 2 >= low - 1f && b + h / 2 <= docH + 1f
        } ?: home
    }

    /**
     * Di halaman berukuran tetap: titik tengah dan perkecilan (paling besar 1) untuk kotak [w] x [h] di ruang kosong terluas di
     * sekitar [content], sejauh [edge] dari tepi halaman dan dari isinya. Null = harus lebih kecil dari [least] kali ukurannya di
     * halaman kosong, jadi lebih baik di halaman lain. Di halaman kosong, susunannya mulai dari atas.
     */
    fun onPage(w: Float, h: Float, content: FloatArray?, edge: Float, docW: Float, docH: Float, least: Float = 0.6f): FloatArray? {
        val r = docW - edge; val b = docH - edge
        fun scale(room: FloatArray) = minOf(1f, (room[2] - room[0]) / w, (room[3] - room[1]) / h)
        val whole = scale(floatArrayOf(edge, edge, r, b))
        val c = content ?: return floatArrayOf(docW / 2, edge + h * whole / 2, whole)
        val below = floatArrayOf(edge, maxOf(edge, c[3] + edge), r, b)
        val rooms = listOf(below, floatArrayOf(edge, edge, r, minOf(b, c[1] - edge)), floatArrayOf(maxOf(edge, c[2] + edge), edge, r, b), floatArrayOf(edge, edge, minOf(r, c[0] - edge), b))
        val room = rooms.maxBy(::scale); val k = scale(room)
        if (k < whole * least) return null
        // Di bawah tulisan, susunannya menyambung tulisannya.
        return floatArrayOf((room[0] + room[2]) / 2, if (room === below) room[1] + h * k / 2 else (room[1] + room[3]) / 2, k)
    }
}
