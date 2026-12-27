package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Tinta untuk kertas yang berganti dari terang ke gelap, atau sebaliknya. Warna yang tenggelam di kertas baru dibalik
 * terang-gelapnya dengan rona yang sama; yang masih terbaca tidak disentuh. [fromInk] dan [toInk] = tinta bawaan kedua kertasnya.
 */
data class InkFlip(val fromPaper: Int, val fromInk: Int, val toPaper: Int, val toInk: Int) {
    private val dark = luminance(toPaper) < 0.18f
    /** Di kertas gelap, garis tipis sudah tenggelam pada kontras yang di kertas putih masih enak dibaca (oranye, hijau muda). */
    private val readable = if (dark) 3.5f else 2.2f

    fun color(argb: Int): Int {
        if (argb ushr 24 == 0) return argb
        val next = when {
            near(argb, fromInk) -> toInk
            // Yang sejak awal nyaris tidak terlihat memang dimaksudkan begitu.
            contrast(argb, toPaper) >= readable || contrast(argb, fromPaper) < FAINT -> return argb
            else -> flipped(argb)
        }
        return (argb and (0xFF shl 24)) or (next and 0xFFFFFF)
    }

    /** Goresan atau benda dengan warna yang disesuaikan; yang tidak berubah dikembalikan apa adanya. */
    fun stroke(s: VectorStroke): VectorStroke {
        val o = s.obj
        if (o != null) return thing(o).let { if (it == o) s else s.with(it) }
        val c = color(s.brush.color)
        return if (s.erase || c == s.brush.color) s else s.copy(brush = s.brush.copy(color = c))
    }

    private fun thing(o: PageObject): PageObject {
        // Tulisan di kotak berwarna dibaca terhadap warna kotaknya, bukan terhadap kertasnya.
        if (o.image != null || solid(o.text?.fill ?: 0) || o.shape?.filled == true && solid(o.shape.fill)) return o
        return o.copy(text = o.text?.let(::text), shape = o.shape?.let { it.copy(color = color(it.color)) })
    }

    private fun text(t: TextSpec): TextSpec {
        val runs = t.body.runs.map { r ->
            val s = r.style
            when {
                // Begitu juga huruf yang distabilo.
                s.marker != null -> if (s.color == null) r.copy(style = s.copy(color = t.color)) else r
                s.color != null -> r.copy(style = s.copy(color = color(s.color)))
                else -> r
            }
        }
        return t.copy(color = color(t.color), body = t.body.copy(runs = runs))
    }

    /** Sesuaikan [px] (RGBA premultiplied) di tempatnya. False = tidak ada yang berubah. */
    fun pixels(px: ByteArray): Boolean {
        // Warna yang mirip dihitung sekali: 0 = belum, 1 = tetap, selainnya warna penggantinya.
        val table = IntArray(1 shl 15)
        var any = false
        for (i in px.indices step 4) {
            val a = px[i + 3].toInt() and 255
            if (a == 0) continue
            fun full(at: Int) = min(255, (px[at].toInt() and 255) * 255 / a)
            val r = full(i); val g = full(i + 1); val b = full(i + 2)
            val key = (r shr 3 shl 10) or (g shr 3 shl 5) or (b shr 3)
            if (table[key] == 0) { val c = (0xFF shl 24) or (r shl 16) or (g shl 8) or b; table[key] = color(c).let { if (it == c) 1 else it } }
            val to = table[key]
            if (to == 1) continue
            for (k in 0..2) px[i + k] = ((to shr (16 - 8 * k) and 255) * a / 255).toByte()
            any = true
        }
        return any
    }

    private fun flipped(c: Int): Int {
        val rgb = List(3) { c shr (16 - 8 * it) and 255 }
        // Di HSL, membalik terang-gelap berarti menggeser ketiga warnanya sama jauh. Warna sedang bisa malah menjauh dari tujuannya.
        val shift = (255 - rgb.max() - rgb.min()).let { if (it > 0 == dark) it else 0 }
        val far = if (dark) 255 else 0
        for (step in 0..10) {
            val out = rgb.fold(0) { all, v -> (all shl 8) or (v + shift).let { it + (far - it) * step / 10f }.roundToInt().coerceIn(0, 255) }
            if (contrast(out, toPaper) >= CLEAR) return out
        }
        return toInk
    }

    companion object {
        /** Kontras yang dituju untuk warna yang diganti. */
        private const val CLEAR = 4f
        private const val FAINT = 1.25f

        private fun solid(argb: Int) = argb ushr 24 > 128
        private fun near(a: Int, b: Int) = (0..16 step 8).all { abs((a shr it and 255) - (b shr it and 255)) <= 3 }

        internal fun luminance(argb: Int): Float {
            fun part(shift: Int) = ((argb shr shift and 255) / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) }
            return 0.2126f * part(16) + 0.7152f * part(8) + 0.0722f * part(0)
        }

        internal fun contrast(a: Int, b: Int): Float { val x = luminance(a); val y = luminance(b); return (max(x, y) + 0.05f) / (min(x, y) + 0.05f) }
    }
}
