package com.drawpaint.app.data

import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Teks dokumen satu halaman sebagai satu rangkaian huruf, untuk dipilih seperti di pembaca PDF. Letak huruf dihitung dari 0;
 * tiap baris diikuti satu huruf semu (pindah baris). Baris yang tidak mendatar selalu dipilih utuh.
 */
class DocText(lines: List<TextLine>, measure: (TextLine) -> FloatArray = ::spread) {
    class Row(val text: String, val box: FloatArray, val edges: FloatArray, val start: Int, val turn: Int = 0) {
        val end get() = start + text.length
        val height get() = box[3] - box[1]
    }

    val rows: List<Row>
    val length: Int

    init {
        var at = 0
        rows = lines.filter { it.text.isNotBlank() && it.bounds[2] > it.bounds[0] && it.bounds[3] > it.bounds[1] }
            .map { l -> Row(l.text, l.bounds, if (l.turn != 0) whole(l) else l.edges ?: measure(l), at, l.turn).also { at += l.text.length + 1 } }
        length = max(0, at - 1)
    }

    val isEmpty get() = rows.isEmpty()

    private fun rowAt(i: Int): Row = rows.last { it.start <= i }

    private val rights by lazy { rows.map(::columnRight) }

    /**
     * Baris yang paling dekat dengan titik ini, dan jaraknya. Di kanan baris yang pendek, jarak mendatarnya dihitung dari tepi
     * kolomnya: pilihan yang ditarik melewati ujung baris tetap di baris itu.
     */
    private fun nearest(x: Float, y: Float): Pair<Row, Float>? = rows.mapIndexed { i, r ->
        val dx = max(0f, max(r.box[0] - x, x - rights[i])); val dy = max(0f, max(r.box[1] - y, y - r.box[3]))
        r to dx * 0.5f + dy
    }.minByOrNull { it.second }

    /** Ada teks di titik ini, dengan kelonggaran [reach] piksel. */
    fun over(x: Float, y: Float, reach: Float): Boolean = rows.any { x >= it.box[0] - reach && x <= it.box[2] + reach && y >= it.box[1] - reach && y <= it.box[3] + reach }

    /** Sela huruf yang paling dekat dengan titik ini. */
    fun caret(x: Float, y: Float): Int {
        val (r, _) = nearest(x, y) ?: return 0
        val i = r.edges.indices.minBy { abs(r.edges[it] - x) }
        return r.start + i
    }

    /** Kata di titik ini, atau null bila tidak ada teks di dekatnya. */
    fun word(x: Float, y: Float, reach: Float): IntRange? {
        val (r, d) = nearest(x, y) ?: return null
        if (d > reach || x < r.box[0] - reach || x > r.box[2] + reach) return null
        if (r.turn != 0) return r.start..r.end - 1
        val i = (0 until r.text.length).firstOrNull { x < r.edges[it + 1] } ?: (r.text.length - 1)
        return wordIn(r, i).let { it.first + r.start..it.last + r.start }
    }

    private fun wordIn(r: Row, i: Int): IntRange {
        fun part(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '\u2019' || c == '-'
        if (!part(r.text[i])) return i until i + 1
        var a = i; var b = i
        while (a > 0 && part(r.text[a - 1])) a--
        while (b < r.text.length - 1 && part(r.text[b + 1])) b++
        return a until b + 1
    }

    /** Kotak tiap baris yang tercakup huruf [from] sampai sebelum [to]. */
    fun boxes(from: Int, to: Int): List<FloatArray> = rows.mapNotNull { r ->
        val a = max(from, r.start) - r.start; val b = min(to, r.end) - r.start
        if (b <= a) null else floatArrayOf(r.edges[a], r.box[1], r.edges[b], r.box[3])
    }

    /** Arah baca baris pertama yang tercakup, seperti [TextLine.turn]. */
    fun turn(from: Int, to: Int): Int = rows.firstOrNull { it.end > from && it.start < to }?.turn ?: 0

    /** Kotak kata-kata yang titik tengahnya memenuhi [inside], mis. yang dilingkari. */
    fun words(inside: (Float, Float) -> Boolean): List<FloatArray> = rows.flatMap { r ->
        WORD.findAll(r.text).map { floatArrayOf(r.edges[it.range.first], r.box[1], r.edges[it.range.last + 1], r.box[3]) }
            .filter { inside((it[0] + it[2]) / 2, (it[1] + it[3]) / 2) }.toList()
    }

    /** Ujung pilihan di sela huruf [i]: x, atas, bawah. [end] = ujung akhir, menempel ke huruf sebelumnya. */
    fun edge(i: Int, end: Boolean): FloatArray? {
        if (isEmpty) return null
        val r = if (end) rows.last { it.start < i || it === rows.first() } else rowAt(i)
        return floatArrayOf(r.edges[(i - r.start).coerceIn(0, r.text.length)], r.box[1], r.box[3])
    }

    /** Teks terpilih. Baris yang masih satu paragraf disambung dengan spasi, dan kata yang terpenggal dirangkai lagi. */
    fun text(from: Int, to: Int): String {
        val out = StringBuilder()
        var last: Row? = null
        for (r in rows) {
            val a = max(from, r.start) - r.start; val b = min(to, r.end) - r.start
            if (b <= a) continue
            val part = r.text.substring(a, b)
            val p = last
            if (p != null) when {
                !joined(p, r) -> out.append('\n')
                out.length > 1 && out.last() == '-' && out[out.length - 2].isLetter() && part.first().isLowerCase() -> out.setLength(out.length - 1)
                !out.last().isWhitespace() -> out.append(' ')
            }
            out.append(part)
            last = r
        }
        return out.toString().trim()
    }

    /** [b] lanjutan paragraf [a]: persis di bawahnya, sama besar, dan [a] terisi hampir sampai tepi kanannya. */
    private fun joined(a: Row, b: Row): Boolean {
        val h = max(a.height, b.height)
        if (min(a.height, b.height) < h * 0.8f || b.box[1] < a.box[1] + a.height * 0.4f || b.box[1] - a.box[3] > h * 0.75f) return false
        if (b.box[0] > a.box[2] || b.box[2] < a.box[0] || abs(b.box[0] - a.box[0]) > h * 4) return false
        if (BULLETS.any { b.text.startsWith(it) } || NUMBER.containsMatchIn(b.text)) return false
        // Kata pertama baris berikutnya tidak muat lagi di baris ini.
        val word = b.text.indexOf(' ').let { if (it < 0) b.text.length else it }
        val room = columnRight(a) - a.box[2]
        return room < b.edges[word] - b.edges[0] + h * 0.6f
    }

    /** Tepi kanan kolom: baris terlebar di sekitar [a] yang mulai dari tepi kiri yang sama. */
    private fun columnRight(a: Row): Float {
        val i = rows.indexOf(a); val h = a.height
        return (max(0, i - 6)..min(rows.size - 1, i + 6)).map { rows[it] }.filter { abs(it.box[0] - a.box[0]) < h * 4 && it.box[0] < a.box[2] }.maxOf { it.box[2] }
    }

    /**
     * Goresan lurus dari ([x0], [y0]) ke ([x1], [y1]) yang menyusuri satu baris teks: kotak kata-kata yang dilewatinya, atau
     * null bila goresannya tidak di atas teks.
     */
    fun along(x0: Float, y0: Float, x1: Float, y1: Float): FloatArray? {
        val a = min(x0, x1); val b = max(x0, x1); val y = (y0 + y1) / 2
        val r = rows.filter { it.turn == 0 && y >= it.box[1] - it.height * 0.25f && y <= it.box[3] + it.height * 0.25f && b > it.box[0] && a < it.box[2] }
            .minByOrNull { abs((it.box[1] + it.box[3]) / 2 - y) } ?: return null
        if (abs(y1 - y0) > r.height * 1.2f || b - a < r.height * 0.6f) return null
        // Selalu kata utuh: kata di ujung ikut kalau setidaknya separuhnya tersapu.
        val words = WORD.findAll(r.text).map { it.range }.toList()
        fun part(w: IntRange): Float { val l = r.edges[w.first]; val e = r.edges[w.last + 1]; return (min(b, e) - max(a, l)) / max(1e-3f, e - l) }
        val on = words.filter { part(it) >= 0.5f }.ifEmpty { listOfNotNull(words.maxByOrNull(::part)?.takeIf { part(it) > 0.15f }) }
        if (on.isEmpty()) return null
        return floatArrayOf(r.edges[on.first().first], r.box[1], r.edges[on.last().last + 1], r.box[3])
    }

    companion object {
        private val BULLETS = listOf("\u2022", "\u25cf", "\u25aa", "\u25e6", "\u2013 ", "- ", "* ")
        private val WORD = Regex("\\S+")
        private val NUMBER = Regex("^\\(?[0-9a-zA-Z]{1,3}[.)] ")

        /** Baris yang tidak mendatar: semua hurufnya di tepi kiri kotaknya, kecuali akhirnya. */
        private fun whole(l: TextLine) = FloatArray(l.text.length + 1) { if (it < l.text.length) l.bounds[0] else l.bounds[2] }

        /** Teks tanpa batas huruf (impor lama): dibagi menurut lebar huruf yang lazim. */
        fun spread(l: TextLine): FloatArray {
            val w = FloatArray(l.text.length)
            Paint().apply { textSize = 100f }.getTextWidths(l.text, w)
            return share(l, w)
        }

        internal fun share(l: TextLine, widths: FloatArray): FloatArray {
            val sum = widths.sum().takeIf { it > 0f } ?: return FloatArray(l.text.length + 1) { l.bounds[0] + (l.bounds[2] - l.bounds[0]) * it / l.text.length }
            var at = 0f
            return FloatArray(l.text.length + 1) { i -> if (i > 0) at += widths[i - 1]; l.bounds[0] + (l.bounds[2] - l.bounds[0]) * at / sum }
        }
    }
}
