package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Benda di halaman yang bukan goresan: foto, stiker, teks ketikan, atau bentuk. Disimpan di layer [LayerType.OBJECT] sebagai
 * [VectorStroke] yang titik-titiknya adalah empat sudut benda itu, jadi dipilih, dipindah, disalin, dan dibatalkan dengan
 * cara yang sama seperti tulisan, tanpa pernah menjadi buram.
 */
data class PageObject(
    /** Ukuran asli sebelum diperbesar atau diputar (px dokumen). */
    val width: Float,
    val height: Float,
    /** Id gambar di [Pictures]; null = teks atau bentuk. */
    val image: String? = null,
    val crop: Crop = Crop.WHOLE,
    val text: TextSpec? = null,
    val shape: ShapeSpec? = null,
    val opacity: Float = 1f,
    val locked: Boolean = false,
    /** Benda dengan angka yang sama terpilih bersama; 0 = berdiri sendiri. */
    val group: Long = 0L,
    /** Isi sel tabel per baris, lihat [Tables]; kosong = belum ada yang ditulis. */
    val cells: List<TextSpec?> = emptyList(),
) {
    /** Sejauh apa gambarnya melewati kotaknya: tebal garis dan ujung panah. */
    val outset get() = shape?.let { ShapeLines.outset(it, width) } ?: 0f
}

/** Bagian gambar yang tampil, 0..1 dari lebar dan tinggi berkasnya. */
data class Crop(val l: Float, val t: Float, val r: Float, val b: Float) {
    val width get() = r - l
    val height get() = b - t

    companion object { val WHOLE = Crop(0f, 0f, 1f, 1f) }
}

/** Isi dan gaya satu kotak teks. Semua ukuran dalam px dokumen, sebelum kotaknya diperbesar. */
data class TextSpec(
    val body: RichText,
    val size: Float,
    val color: Int,
    /** Lihat [TextArt.fonts]; kosong = huruf bawaan. */
    val font: String = "",
    /** Lebar baris. */
    val wrap: Float,
    /** Lebar terbesar bila lebar kotaknya mengikuti isinya; 0 = lebarnya diatur pengguna. */
    val room: Float = 0f,
    /** Jarak antarbaris, kali jarak bawaan hurufnya. */
    val spacing: Float = 1f,
    /** Warna kotaknya; 0 = tanpa latar. */
    val fill: Int = 0,
    val pad: Float = 0f,
) {
    val auto get() = room > 0f
}

/** Gaya huruf; null dan false = mengikuti gaya kotaknya. */
data class CharStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val color: Int? = null,
    /** Warna stabilo di belakang huruf. */
    val marker: Int? = null,
    val size: Float? = null,
    val font: String? = null,
)

data class TextRun(val length: Int, val style: CharStyle)

enum class TextSide { START, CENTER, END }

enum class ListKind { NONE, BULLET, NUMBER, CHECK, DONE;
    val checkable get() = this == CHECK || this == DONE
}

data class Para(val side: TextSide = TextSide.START, val list: ListKind = ListKind.NONE, val level: Int = 0)

/**
 * Teks dengan gaya per huruf ([runs]; jumlah panjangnya sama dengan panjang teksnya) dan per paragraf ([paras]; satu untuk
 * tiap potongan yang dipisah enter). Tidak pernah berubah: setiap suntingan menghasilkan teks baru.
 */
data class RichText(val text: String, val runs: List<TextRun>, val paras: List<Para>) {

    val length get() = text.length

    /** Letak huruf pertama paragraf ke-[index]. */
    fun paraStart(index: Int): Int {
        var at = 0
        repeat(index) { at = text.indexOf('\n', at) + 1 }
        return at
    }

    fun paraEnd(index: Int): Int = text.indexOf('\n', paraStart(index)).let { if (it < 0) text.length else it }

    /** Paragraf tempat huruf ke-[at] berada. */
    fun paraAt(at: Int): Int {
        var n = 0
        for (i in 0 until at.coerceIn(0, text.length)) if (text[i] == '\n') n++
        return n
    }

    fun styleAt(at: Int): CharStyle {
        var end = 0
        for (r in runs) { end += r.length; if (at < end) return r.style }
        return runs.lastOrNull()?.style ?: CharStyle()
    }

    /** Gaya huruf yang diketik di [at]: seperti huruf sebelumnya, atau huruf sesudahnya di awal paragraf. */
    fun typingStyle(at: Int): CharStyle = when {
        text.isEmpty() -> CharStyle()
        at > 0 && text[at - 1] != '\n' -> styleAt(at - 1)
        at < text.length && text[at] != '\n' -> styleAt(at)
        else -> styleAt(max(0, at - 1))
    }

    /** Ganti [removed] huruf mulai [start] dengan [added]. Huruf yang sama di ujung-ujungnya tidak disentuh, jadi gayanya tetap. */
    fun splice(start: Int, removed: Int, added: String, style: CharStyle? = null): RichText {
        val old = text.substring(start, start + removed)
        val head = old.commonPrefixWith(added).length
        val tail = old.substring(head).commonSuffixWith(added.substring(head)).length
        val at = start + head
        val gone = removed - head - tail
        val fresh = added.substring(head, added.length - tail)
        if (gone == 0 && fresh.isEmpty()) return this
        val with = style ?: typingStyle(at)

        val p0 = paraAt(at); val p1 = paraAt(at + gone)
        val first = paras[p0]
        // Enter di depan tulisannya: barisnya turun dengan tanda centangnya, yang kosong di atasnya belum dicentang.
        val before = fresh == "\n" && gone == 0 && at == paraStart(p0) && at < paraEnd(p0)
        val next = if (first.list == ListKind.DONE) first.copy(list = ListKind.CHECK) else first
        val breaks = fresh.count { it == '\n' }
        val middle = when {
            breaks == 0 -> listOf(first)
            before -> listOf(next, first)
            else -> listOf(first) + List(breaks) { next }
        }
        return RichText(
            text.substring(0, at) + fresh + text.substring(at + gone),
            tidy(cut(0, at) + TextRun(fresh.length, with) + cut(at + gone, text.length)),
            paras.subList(0, p0) + middle + paras.subList(p1 + 1, paras.size),
        )
    }

    /** Ubah gaya huruf [start] sampai sebelum [end]. */
    fun restyle(start: Int, end: Int, change: (CharStyle) -> CharStyle): RichText =
        copy(runs = tidy(cut(0, start) + cut(start, end).map { it.copy(style = change(it.style)) } + cut(end, text.length)))

    /** Ubah paragraf yang tersentuh pilihan [start] sampai [end]. */
    fun repara(start: Int, end: Int, change: (Para) -> Para): RichText {
        val touched = paraAt(start)..paraAt(max(start, end))
        return copy(paras = paras.mapIndexed { i, p -> if (i in touched) change(p) else p })
    }

    /** Semua huruf [start] sampai sebelum [end] memenuhi [test]; pilihan kosong memakai gaya ketikan di situ. */
    fun all(start: Int, end: Int, test: (CharStyle) -> Boolean): Boolean =
        if (end <= start) test(typingStyle(start)) else cut(start, end).all { test(it.style) }

    /** Nomor tiap paragraf di daftar bernomor; 0 = bukan. Daftar yang lebih menjorok tidak memutus hitungan di atasnya. */
    fun numbers(): List<Int> {
        val counts = IntArray(MAX_LEVEL + 1)
        return paras.map { p ->
            val level = p.level.coerceIn(0, MAX_LEVEL)
            for (i in level + 1..MAX_LEVEL) counts[i] = 0
            if (p.list == ListKind.NUMBER) ++counts[level] else { counts[level] = 0; 0 }
        }
    }

    /** Tanpa huruf bantu [MARK], tanpa baris kosong di ujungnya. */
    fun clean(): RichText {
        var out = this
        while (true) {
            val at = out.text.indexOf(MARK)
            if (at < 0) break
            out = out.splice(at, 1, "")
        }
        val end = out.text.trimEnd().length
        return if (end == out.text.length) out else out.splice(end, out.text.length - end, "")
    }

    private fun cut(from: Int, to: Int): List<TextRun> {
        val out = ArrayList<TextRun>()
        var at = 0
        for (r in runs) {
            val a = max(from, at); val b = minOf(to, at + r.length)
            if (b > a) out.add(TextRun(b - a, r.style))
            at += r.length
        }
        return out
    }

    companion object {
        const val MAX_LEVEL = 4
        /** Panjang teks satu kotak; satu kotak harus muat dalam satu catatan di berkas halamannya. */
        const val MAX_LENGTH = 10_000
        /** Huruf tak terlihat di butir daftar yang masih kosong, supaya tandanya tetap tampil saat disunting. */
        const val MARK = '\u200B'

        fun plain(text: String, para: Para = Para(), style: CharStyle = CharStyle()) =
            RichText(text, tidy(listOf(TextRun(text.length, style))), List(text.count { it == '\n' } + 1) { para })

        private fun tidy(runs: List<TextRun>): List<TextRun> {
            val out = ArrayList<TextRun>()
            for (r in runs) {
                if (r.length <= 0) continue
                val last = out.lastOrNull()
                if (last != null && last.style == r.style) out[out.lastIndex] = TextRun(last.length + r.length, r.style) else out.add(r)
            }
            return out
        }
    }
}

/** Letak dan ukuran benda halaman dari empat sudutnya: kiri atas, kanan atas, kanan bawah, kiri bawah. */
object ObjectMath {
    fun points(quad: FloatArray): FloatArray {
        val out = FloatArray(4 * Stroke.POINT_STRIDE)
        for (i in 0 until 4) { out[i * Stroke.POINT_STRIDE] = quad[i * 2]; out[i * Stroke.POINT_STRIDE + 1] = quad[i * 2 + 1] }
        return out
    }

    fun quad(points: FloatArray) = FloatArray(8) { points[it / 2 * Stroke.POINT_STRIDE + it % 2] }

    /** Benda berukuran [w] x [h] yang pojok kiri atasnya di ([x], [y]), tegak. */
    fun upright(x: Float, y: Float, w: Float, h: Float) = floatArrayOf(x, y, x + w, y, x + w, y + h, x, y + h)

    /** Px dokumen per px ukuran asli, sepanjang lebar dan tingginya. */
    fun scaleX(quad: FloatArray, width: Float) = hypot(quad[2] - quad[0], quad[3] - quad[1]) / max(0.001f, width)
    fun scaleY(quad: FloatArray, height: Float) = hypot(quad[6] - quad[0], quad[7] - quad[1]) / max(0.001f, height)

    /** Matriks afin (a, b, c, d, tx, ty) dari ukuran asli ke dokumen: x' = a*x + c*y + tx, y' = b*x + d*y + ty. */
    fun matrix(quad: FloatArray, width: Float, height: Float): FloatArray {
        val w = max(0.001f, width); val h = max(0.001f, height)
        return floatArrayOf((quad[2] - quad[0]) / w, (quad[3] - quad[1]) / w, (quad[6] - quad[0]) / h, (quad[7] - quad[1]) / h, quad[0], quad[1])
    }

    /** Titik dokumen ([x], [y]) dalam ukuran asli bendanya; null bila bendanya pipih. */
    fun inside(quad: FloatArray, width: Float, height: Float, x: Float, y: Float): FloatArray? {
        val m = matrix(quad, width, height)
        val det = m[0] * m[3] - m[1] * m[2]
        if (abs(det) < 1e-9f) return null
        val dx = x - m[4]; val dy = y - m[5]
        return floatArrayOf((m[3] * dx - m[2] * dy) / det, (m[0] * dy - m[1] * dx) / det)
    }

    /** Sudut-sudut benda setelah ukuran aslinya berubah dari [w0] x [h0] menjadi [w] x [h]; pojok kiri atas, skala, dan putarannya tetap. */
    fun resized(quad: FloatArray, w0: Float, h0: Float, w: Float, h: Float): FloatArray {
        val m = matrix(quad, w0, h0)
        fun at(x: Float, y: Float) = floatArrayOf(m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5])
        return at(0f, 0f) + at(w, 0f) + at(w, h) + at(0f, h)
    }

    /** Benda foto [o] bersudut [quad] setelah bagian yang tampil diganti menjadi [crop]; yang tetap tampil tidak bergeser. */
    fun cropped(o: PageObject, quad: FloatArray, crop: Crop): Pair<PageObject, FloatArray> {
        val m = matrix(quad, 1f, 1f)
        val l = (crop.l - o.crop.l) / o.crop.width; val r = (crop.r - o.crop.l) / o.crop.width
        val t = (crop.t - o.crop.t) / o.crop.height; val b = (crop.b - o.crop.t) / o.crop.height
        fun at(u: Float, v: Float) = floatArrayOf(m[0] * u + m[2] * v + m[4], m[1] * u + m[3] * v + m[5])
        return o.copy(width = o.width * (r - l), height = o.height * (b - t), crop = crop) to at(l, t) + at(r, t) + at(r, b) + at(l, b)
    }

    /** Benda berukuran [w] x [h] menggantikan yang bersudut [quad]: pusat, putaran, dan cerminannya tetap, dan muat di tempat yang sama. */
    fun swapped(quad: FloatArray, w: Float, h: Float): FloatArray {
        val wide = scaleX(quad, 1f); val high = scaleY(quad, 1f)
        val s = minOf(wide / w, high / h)
        val m = matrix(quad, 1f, 1f)
        val cx = (quad[0] + quad[4]) / 2; val cy = (quad[1] + quad[5]) / 2
        val u = w * s / wide / 2; val v = h * s / high / 2
        fun at(a: Float, b: Float) = floatArrayOf(cx + m[0] * a + m[2] * b, cy + m[1] * a + m[3] * b)
        return at(-u, -v) + at(u, -v) + at(u, v) + at(-u, v)
    }

    /**
     * [quad] yang tegak digeser ke tempat kosong terdekat di bawah atau di atas benda [taken], berjarak [gap]. Kalau halamannya
     * penuh, digeser miring secukupnya supaya tidak menutupi benda lain tepat di tempat yang sama. [low] = tepi kiri dan atasnya.
     */
    fun clearOf(quad: FloatArray, taken: List<FloatArray>, gap: Float, docW: Float, docH: Float, low: Float = 0f): FloatArray {
        val l = quad[0]; val t = quad[1]; val w = quad[2] - quad[0]; val h = quad[5] - quad[1]
        class Box(q: FloatArray) {
            val l = minOf(q[0], q[2], minOf(q[4], q[6])); val r = maxOf(q[0], q[2], maxOf(q[4], q[6]))
            val t = minOf(q[1], q[3], minOf(q[5], q[7])); val b = maxOf(q[1], q[3], maxOf(q[5], q[7]))
        }
        val boxes = taken.map { Box(it) }.filter { it.l < l + w && it.r > l }
        fun free(y: Float) = boxes.none { it.t < y + h && it.b > y }
        if (free(t)) return quad
        val y = boxes.flatMap { listOf(it.b + gap, it.t - gap - h) }.filter { it >= low && it + h <= docH && free(it) }.minByOrNull { kotlin.math.abs(it - t) }
        if (y != null) return upright(l, y, w, h)
        var n = 0
        while (n < 20 && taken.any { kotlin.math.abs(it[0] - l - n * gap) < gap / 2 && kotlin.math.abs(it[1] - t - n * gap) < gap / 2 }) n++
        return upright((l + n * gap).coerceIn(low, max(low, docW - w)), (t + n * gap).coerceIn(low, max(low, docH - h)), w, h)
    }

    /**
     * Letak awal benda berukuran [sizes] (lebar, tinggi) di halaman [docW] x [docH]: satu benda di [topLeft] atau berpusat di
     * [middle]; beberapa benda dalam petak-petak di sekitar [middle]. Semuanya muat di halaman.
     */
    fun arrange(sizes: List<FloatArray>, topLeft: FloatArray?, middle: FloatArray, docW: Float, docH: Float): List<FloatArray> {
        if (sizes.size == 1) {
            val (w0, h0) = sizes[0]
            val s = minOf(1f, docW * 0.9f / w0, docH * 0.9f / h0)
            val w = w0 * s; val h = h0 * s
            val x = topLeft?.get(0) ?: (middle[0] - w / 2); val y = topLeft?.get(1) ?: (middle[1] - h / 2)
            return listOf(upright(x.coerceIn(0f, max(0f, docW - w)), y.coerceIn(0f, max(0f, docH - h)), w, h))
        }
        val n = sizes.size
        val gap = docW * 0.02f
        val wide = docW * 0.92f
        fun rows(cols: Int) = (n + cols - 1) / cols
        fun wide(cols: Int) = (wide - gap * (cols - 1)) / cols
        fun high(cols: Int) = minOf(wide(cols), (docH * 0.92f - gap * (rows(cols) - 1)) / rows(cols))
        // Tambah kolom selama fotonya jadi lebih besar: di layar mendatar yang habis lebih dulu adalah tingginya.
        val few = if (n <= 4) 2 else if (n <= 9) 3 else 4
        val cols = (few..maxOf(few, n)).maxBy(::high)
        val rows = rows(cols); val cw = wide(cols); val ch = high(cols)
        val high = ch * rows + gap * (rows - 1)
        val left = (docW - wide) / 2
        val top = (middle[1] - high / 2).coerceIn(docH * 0.04f, max(docH * 0.04f, docH * 0.96f - high))
        return sizes.mapIndexed { i, (w0, h0) ->
            val s = minOf(cw / w0, ch / h0)
            val w = w0 * s; val h = h0 * s
            // Baris terakhir yang tidak penuh diletakkan di tengah.
            val inRow = if (i / cols == rows - 1) n - cols * (rows - 1) else cols
            val shift = (cols - inRow) * (cw + gap) / 2
            upright(left + shift + (i % cols) * (cw + gap) + (cw - w) / 2, top + (i / cols) * (ch + gap) + (ch - h) / 2, w, h)
        }
    }

    /** Bagian luas benda ([quad]) yang memenuhi [test], 0..1. */
    fun share(quad: FloatArray, test: (Float, Float) -> Boolean): Float {
        val m = matrix(quad, 1f, 1f)
        var hit = 0
        for (j in 0 until GRID) for (i in 0 until GRID) {
            val u = (i + 0.5f) / GRID; val v = (j + 0.5f) / GRID
            if (test(m[0] * u + m[2] * v + m[4], m[1] * u + m[3] * v + m[5])) hit++
        }
        return hit.toFloat() / (GRID * GRID)
    }

    /** Titik ([x], [y]) mengenai benda itu, dengan kelonggaran [reach]. */
    fun hit(quad: FloatArray, x: Float, y: Float, reach: Float): Boolean {
        if (FrameMath.inside(x, y, quad)) return true
        return (0 until 4).any { i ->
            val j = (i + 1) % 4
            InkHit.pointSegment(x, y, quad[i * 2], quad[i * 2 + 1], quad[j * 2], quad[j * 2 + 1]) <= reach
        }
    }

    private const val GRID = 14
}
