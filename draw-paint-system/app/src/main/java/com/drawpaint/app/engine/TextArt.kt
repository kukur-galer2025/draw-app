package com.drawpaint.app.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.UpdateAppearance
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Menata dan menggambar teks ketikan ([TextSpec]) dengan mesin teks Android. */
object TextArt {
    /** Huruf untuk satu gaya; diisi saat aplikasi mulai. Null = belum ada di perangkat ini, sementara memakai huruf bawaan. */
    @Volatile var fonts: (id: String, bold: Boolean, italic: Boolean) -> Typeface? = { _, _, _ -> null }

    fun typeface(id: String, bold: Boolean = false, italic: Boolean = false): Typeface = fonts(id, bold, italic)
        ?: Typeface.create(Typeface.DEFAULT, style(bold, italic))

    fun style(bold: Boolean, italic: Boolean) = when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }

    /** Tanpa penyesuaian ke piksel layar: susunan hurufnya sama di semua zoom. */
    fun paint(spec: TextSpec) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        textSize = spec.size
        color = spec.color
        typeface = typeface(spec.font)
        hinting = Paint.HINTING_OFF
        isElegantTextHeight = false
    }

    // ---------------------------------------------------------------- tata letak

    fun layout(spec: TextSpec, width: Float = spec.wrap): StaticLayout {
        val text = SpannableString(spec.body.text).also { dress(it, spec) }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint(spec), ceil(width).toInt().coerceAtLeast(1))
            .setIncludePad(false)
            .setUseLineSpacingFromFallbacks(true)
            .setLineSpacing(0f, spec.spacing)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    /**
     * Kotak untuk [spec]: tingginya mengikuti isi, dan lebarnya juga bila [TextSpec.auto]. [typing] = spasi di ujung baris
     * ikut dihitung, supaya kursornya terlihat maju.
     */
    fun fit(spec: TextSpec, typing: Boolean = false): PageObject {
        var s = spec
        var l = layout(spec, if (spec.auto) spec.room else spec.wrap)
        if (spec.auto) {
            val widest = (0 until l.lineCount).maxOfOrNull { if (typing) max(l.getLineMax(it), l.getLineWidth(it)) else l.getLineMax(it) } ?: 0f
            // Pemenggalan barisnya tidak berubah: tiap baris tetap muat, dan kata berikutnya tetap tidak muat.
            s = spec.copy(wrap = (ceil(widest) + 1f).coerceIn(ceil(spec.size * 0.5f), max(ceil(spec.size * 0.5f), spec.room)))
            l = layout(s)
        }
        return PageObject(ceil(s.wrap) + s.pad * 2, l.height + s.pad * 2, text = s)
    }

    /** Tulisan sebuah benda: kotak teksnya dan pojok kiri atasnya di dalam benda itu. */
    class Words(val box: PageObject, val x: Float, val y: Float)

    /** Letak tulisan [spec] di [o]. Di dalam bentuk, barisnya terlipat selebar tempatnya dan tulisannya di tengah. */
    fun words(o: PageObject, spec: TextSpec? = o.text, typing: Boolean = false): Words? {
        if (spec == null) return null
        val s = o.shape ?: return Words(o, 0f, 0f)
        // Tulisan tabel ada di selnya.
        if (s.kind == ShapeKind.TABLE) return null
        val r = ShapeLines.room(s.kind)
        val inner = max(spec.size, o.width * r[0] - s.line - spec.size * 0.7f)
        val b = fit(spec.copy(wrap = inner, room = 0f, pad = 0f, fill = 0), typing)
        // Nama bingkai di pojok kiri atasnya, supaya tidak menimpa isinya.
        if (s.frame) return Words(b, s.line + spec.size * 0.4f, s.line + spec.size * 0.25f)
        return Words(b, o.width * r[2] - b.width / 2, o.height * r[3] - b.height / 2)
    }

    /** Tulisan di [s] sebagai kotak teks tersendiri di tempatnya di halaman. */
    fun words(s: VectorStroke, spec: TextSpec? = s.obj?.text, typing: Boolean = false): VectorStroke? {
        val o = s.obj ?: return null
        val w = words(o, spec, typing) ?: return null
        return placed(s, w)
    }

    /** Tulisan [spec] di sel ke-[cell] tabel [o]: selebar kolomnya, di tengah tinggi barisnya. */
    fun cell(o: PageObject, cell: Int, spec: TextSpec? = Tables.text(o, cell), typing: Boolean = false): Words? {
        if (spec == null) return null
        val r = Tables.rect(o, cell); val edge = o.shape!!.line / 2
        val px = edge + spec.size * CELL_X; val py = edge + spec.size * CELL_Y
        val b = fit(spec.copy(wrap = max(spec.size, r[2] - r[0] - px * 2), room = 0f, pad = 0f, fill = 0), typing)
        val room = r[3] - r[1] - py * 2
        // Huruf di perangkat ini bisa lebih besar daripada di perangkat penulisnya: dikecilkan supaya tidak menimpa baris di bawahnya.
        if (!typing && b.height > room * 1.02f && room > 0f) return Words(b.copy(height = room), r[0] + px, r[1] + py)
        return Words(b, r[0] + px, max(r[1] + py, (r[1] + r[3] - b.height) / 2))
    }

    /** Sel ke-[cell] tabel [s] sebagai kotak teks tersendiri di tempatnya di halaman. */
    fun cell(s: VectorStroke, cell: Int, spec: TextSpec? = Tables.text(s.obj!!, cell), typing: Boolean = false): VectorStroke? =
        cell(s.obj!!, cell, spec, typing)?.let { placed(s, it) }

    /** Semua tulisan benda [o]: tiap sel yang berisi, atau satu tulisannya. */
    fun all(o: PageObject): List<Words> = if (Tables.of(o)) (0 until Tables.count(o)).mapNotNull { cell(o, it) } else listOfNotNull(words(o))
    fun all(s: VectorStroke): List<VectorStroke> = s.obj?.let(::all).orEmpty().map { placed(s, it) }

    /** Tabel [o] yang barisnya cukup tinggi untuk semua isinya. */
    fun fitted(o: PageObject): PageObject = if (!Tables.of(o) || o.cells.isEmpty()) o else Tables.fitted(o) { i ->
        Tables.text(o, i)?.let { t -> val w = cell(o, i, t, typing = true)!!; w.box.height + o.shape!!.line + t.size * CELL_Y * 2 } ?: 0f
    }

    private fun placed(s: VectorStroke, w: Words): VectorStroke {
        val o = s.obj!!
        if (w.box === o) return s
        val m = ObjectMath.matrix(s.quad, o.width, o.height)
        fun at(x: Float, y: Float) = floatArrayOf(m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5])
        return s.with(w.box, at(w.x, w.y) + at(w.x + w.box.width, w.y) + at(w.x + w.box.width, w.y + w.box.height) + at(w.x, w.y + w.box.height))
    }

    /** Bentuk [o] setinggi yang dibutuhkan tulisannya; tidak pernah mengecil. */
    fun roomFor(o: PageObject): Float {
        val s = o.shape ?: return o.height
        val w = words(o) ?: return o.height
        return max(o.height, (w.box.height + s.line + w.box.text!!.size * 0.3f) / ShapeLines.room(s.kind)[1])
    }

    /** Jarak tulisan ke garis selnya, kali ukuran huruf. */
    private const val CELL_X = 0.35f
    private const val CELL_Y = 0.2f

    fun draw(c: Canvas, o: PageObject) = Drawing(o).draw(c)

    /** Kotak teks [o] yang sudah ditata; bisa digambar berulang kali, pojok kiri atasnya di titik nol kanvasnya. */
    class Drawing(private val o: PageObject) {
        private val spec = o.text ?: error("bukan teks")
        private val laid = if (spec.body.length > 0) layout(spec) else null

        fun draw(c: Canvas) {
            background(c, spec, o.width, o.height)
            val l = laid ?: return
            c.save()
            c.translate(spec.pad, spec.pad)
            // Huruf di perangkat ini bisa lebih besar daripada di perangkat penulisnya: dikecilkan supaya tetap di dalam kotaknya.
            val space = o.height - spec.pad * 2
            if (l.height > space * 1.02f && space > 0f) (space / l.height).let { c.scale(it, it) }
            l.draw(c)
            c.restore()
        }
    }

    /** Warna latar kotak teks berukuran [w] x [h]. */
    fun background(c: Canvas, spec: TextSpec, w: Float, h: Float) {
        if (Color.alpha(spec.fill) == 0) return
        val r = min(min(w, h) * 0.5f, spec.pad * 0.6f)
        c.drawRoundRect(0f, 0f, w, h, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.fill })
    }

    /** Semua huruf kotak teks [o] menjadi berwarna [color]. */
    fun recolored(o: PageObject, color: Int): PageObject {
        val t = o.text ?: return o
        return o.copy(text = t.copy(color = color, body = t.body.restyle(0, t.body.length) { it.copy(color = null) }))
    }

    /** Paragraf yang kotak centangnya ada di ([x], [y]) pada kotak teks [o] (dalam ukuran aslinya); -1 = tidak ada. */
    fun checkAt(o: PageObject, x: Float, y: Float, reach: Float): Int {
        val spec = o.text ?: return -1
        if (spec.body.paras.none { it.list.checkable }) return -1
        val l = layout(spec)
        val ty = y - spec.pad
        if (ty < -reach || ty > l.height + reach) return -1
        val line = l.getLineForVertical(ty.roundToInt().coerceIn(0, max(0, l.height - 1)))
        val start = l.getLineStart(line)
        val para = spec.body.paraAt(start)
        if (spec.body.paras.getOrNull(para)?.list?.checkable != true || spec.body.paraStart(para) != start) return -1
        val center = l.getPrimaryHorizontal(start) - l.getParagraphDirection(line) * (GAP + BOX / 2) * spec.size
        return if (abs(x - spec.pad - center) <= spec.size * 0.7f + reach) para else -1
    }

    // ---------------------------------------------------------------- alamat web

    /** Alamat web di titik ([x], [y]) pada kotak teks [o] (dalam ukuran aslinya); null = tidak ada. */
    fun linkAt(o: PageObject, x: Float, y: Float, reach: Float): String? = o.text?.let { spec ->
        linkAreas(spec).firstOrNull { (_, r) -> x >= r[0] - reach && x <= r[2] + reach && y >= r[1] - reach / 2 && y <= r[3] + reach / 2 }?.first
    }

    /** Setiap alamat web di benda [s] dan kotak luarnya di halaman; alamat yang terlipat punya satu kotak per baris. */
    fun links(s: VectorStroke): List<Pair<String, FloatArray>> {
        if (texts(s.obj ?: return emptyList()).none { WebLinks.find(it.body.text).isNotEmpty() }) return emptyList()
        return all(s).flatMap { w ->
            val o = w.obj!!
            val m = ObjectMath.matrix(w.quad, o.width, o.height)
            linkAreas(o.text!!).map { (url, r) ->
                val xs = FloatArray(4); val ys = FloatArray(4)
                for (i in 0 until 4) {
                    val x = if (i == 0 || i == 3) r[0] else r[2]; val y = if (i < 2) r[1] else r[3]
                    xs[i] = m[0] * x + m[2] * y + m[4]; ys[i] = m[1] * x + m[3] * y + m[5]
                }
                url to floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            }
        }
    }

    /** Alamat web di semua tulisan [o], tanpa yang berulang. */
    fun addresses(o: PageObject): List<String> = texts(o).flatMap { t -> WebLinks.find(t.body.text).map { it.url } }.distinct()

    private fun texts(o: PageObject): List<TextSpec> = if (Tables.of(o)) (0 until Tables.count(o)).mapNotNull { Tables.text(o, it) } else listOfNotNull(o.text)

    private fun linkAreas(spec: TextSpec): List<Pair<String, FloatArray>> {
        val found = WebLinks.find(spec.body.text)
        if (found.isEmpty()) return emptyList()
        val l = layout(spec)
        return found.flatMap { f ->
            (l.getLineForOffset(f.from)..l.getLineForOffset(f.to - 1)).map { line ->
                val a = max(f.from, l.getLineStart(line))
                val x0 = l.getPrimaryHorizontal(a)
                val x1 = if (f.to >= l.getLineVisibleEnd(line)) (if (l.getParagraphDirection(line) > 0) l.getLineRight(line) else l.getLineLeft(line)) else l.getPrimaryHorizontal(f.to)
                f.url to floatArrayOf(spec.pad + min(x0, x1), spec.pad + l.getLineTop(line), spec.pad + max(x0, x1), spec.pad + l.getLineBottom(line))
            }
        }
    }

    // ---------------------------------------------------------------- gaya -> span

    /** Tanda span milik aplikasi, supaya span milik papan ketik tidak ikut terhapus. */
    interface Mine

    /** Samakan span di [text] dengan gaya [spec]. Yang sudah benar tidak disentuh, jadi mengetik tidak menata ulang semuanya. */
    fun dress(text: Spannable, spec: TextSpec) {
        val body = spec.body
        if (text.length != body.length) return
        class Want(val span: Any, val from: Int, val to: Int, val flags: Int)
        val want = ArrayList<Want>()
        var at = 0
        for (r in body.runs) {
            if (r.style != CharStyle()) want.add(Want(Letters(r.style, r.style.size ?: spec.size, r.style.font ?: spec.font), at, at + r.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (1 shl Spanned.SPAN_PRIORITY_SHIFT)))
            at += r.length
        }
        val numbers = if (body.paras.any { it.list == ListKind.NUMBER }) body.numbers() else null
        // Kolom tandanya selebar nomor terpanjang di kotak ini, supaya tulisan semua butirnya sejajar.
        val column = numbers?.let { all -> paint(spec).let { p -> all.withIndex().filter { it.value > 0 }.maxOf { p.measureText(numeral(it.value, body.paras[it.index].level)) } } } ?: 0f
        at = 0
        for ((i, p) in body.paras.withIndex()) {
            val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            val stop = min(text.length, end + 1)
            if (p != Para() && stop > at) {
                val first = body.styleAt(at)
                val sign = if (p.list == ListKind.NONE) 0f else max(STEP * spec.size, column + (GAP + 0.1f) * spec.size)
                want.add(Want(Row(p, numbers?.get(i) ?: 0, (STEP * spec.size * p.level + sign).roundToInt(), spec.size, first.color ?: spec.color, first.font ?: spec.font, first.bold), at, stop, Spanned.SPAN_INCLUSIVE_INCLUSIVE))
                if (p.list == ListKind.DONE && end > at) want.add(Want(Finished(first.color ?: spec.color), at, end, Spanned.SPAN_INCLUSIVE_INCLUSIVE))
            }
            at = end + 1
        }
        for (f in WebLinks.find(body.text)) want.add(Want(Address(body.styleAt(f.from).color ?: spec.color), f.from, f.to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE))
        val old = text.getSpans(0, text.length, Mine::class.java)
        val keep = HashSet<Want>()
        for (span in old) {
            val same = want.firstOrNull { it !in keep && it.span == span && it.from == text.getSpanStart(span) && it.to == text.getSpanEnd(span) }
            if (same != null) keep.add(same) else text.removeSpan(span)
        }
        for (w in want) if (w !in keep) text.setSpan(w.span, w.from, w.to, w.flags)
    }

    private data class Letters(val style: CharStyle, val size: Float, val font: String) : MetricAffectingSpan(), Mine {
        override fun updateMeasureState(p: TextPaint) {
            p.textSize = size
            p.typeface = typeface(font, style.bold, style.italic)
        }

        override fun updateDrawState(p: TextPaint) {
            updateMeasureState(p)
            style.color?.let { p.color = it }
            style.marker?.let { p.bgColor = it }
            if (style.underline) underline(p)
            if (style.strike) p.isStrikeThruText = true
        }
    }

    /** Butir yang sudah dicentang: tulisannya dicoret dan memudar. */
    private data class Finished(val color: Int) : CharacterStyle(), UpdateAppearance, Mine {
        override fun updateDrawState(p: TextPaint) {
            p.color = (p.color and 0xFFFFFF) or ((Color.alpha(p.color) * 0.5f).roundToInt() shl 24)
            p.isStrikeThruText = true
        }
    }

    /** Alamat web: biru dan bergaris bawah. Birunya mengikuti terang [ink], supaya terbaca di kertas gelap. */
    private data class Address(val ink: Int) : CharacterStyle(), UpdateAppearance, Mine {
        override fun updateDrawState(p: TextPaint) {
            val bright = Color.red(ink) * 0.3f + Color.green(ink) * 0.59f + Color.blue(ink) * 0.11f > 150f
            p.color = ((if (bright) 0x8AB8FF else 0x1A5FD0)) or (Color.alpha(p.color) shl 24)
            underline(p)
        }
    }

    /** Garis bawah setebal hurufnya di ukuran berapa pun; bawaannya paling tipis satu piksel, terlalu tebal di papan yang hurufnya beberapa piksel. */
    private fun underline(p: TextPaint) {
        p.underlineColor = p.color
        p.underlineThickness = p.textSize * 0.055f
    }

    /** Lebar satu tingkat daftar, jarak tanda ke tulisan, dan sisi kotak centang; kali ukuran huruf. */
    private const val STEP = 1.55f
    private const val GAP = 0.45f
    private const val BOX = 0.92f

    /** Rata kiri/tengah/kanan, menjorok, dan tanda daftar satu paragraf. */
    private data class Row(val para: Para, val number: Int, val margin: Int, val size: Float, val color: Int, val font: String, val bold: Boolean) :
        LeadingMarginSpan, AlignmentSpan, Mine {
        override fun getAlignment(): Layout.Alignment = when (para.side) {
            TextSide.START -> Layout.Alignment.ALIGN_NORMAL
            TextSide.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextSide.END -> Layout.Alignment.ALIGN_OPPOSITE
        }

        override fun getLeadingMargin(first: Boolean) = margin

        override fun drawLeadingMargin(
            c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
            text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
        ) {
            if (para.list == ListKind.NONE || (text as Spanned).getSpanStart(this) != start) return
            // Dari awal tulisannya, bukan dari tepi kotak: baris rata tengah atau kanan membawa tandanya ikut.
            mark(c, layout.getPrimaryHorizontal(start) - dir * GAP * size, dir, baseline.toFloat())
        }

        /** Gambar tanda yang ujungnya di [right] (sisi yang menghadap tulisan). */
        private fun mark(c: Canvas, right: Float, dir: Int, baseline: Float) {
            val ink = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { color = this@Row.color }
            val mid = baseline - size * 0.35f
            when (para.list) {
                ListKind.NONE -> Unit
                ListKind.BULLET -> {
                    val r = size * 0.13f
                    val cx = right - dir * (size * 0.12f + r)
                    when (para.level % 3) {
                        0 -> c.drawCircle(cx, mid, r, ink)
                        1 -> c.drawCircle(cx, mid, r * 0.92f, ink.apply { style = Paint.Style.STROKE; strokeWidth = size * 0.06f })
                        else -> c.drawRect(cx - r * 0.85f, mid - r * 0.85f, cx + r * 0.85f, mid + r * 0.85f, ink)
                    }
                }
                ListKind.NUMBER -> {
                    ink.textSize = size
                    ink.typeface = typeface(font, bold)
                    ink.hinting = Paint.HINTING_OFF
                    ink.textAlign = if (dir >= 0) Paint.Align.RIGHT else Paint.Align.LEFT
                    c.drawText(numeral(number, para.level), right, baseline, ink)
                }
                ListKind.CHECK, ListKind.DONE -> {
                    val side = size * BOX; val corner = size * 0.2f
                    val l = if (dir >= 0) right - side else right
                    val t = mid - side / 2
                    val inset = size * 0.045f
                    if (para.list == ListKind.CHECK) {
                        ink.style = Paint.Style.STROKE; ink.strokeWidth = size * 0.09f
                        ink.alpha = (ink.alpha * 0.7f).roundToInt()
                        c.drawRoundRect(l + inset, t + inset, l + side - inset, t + side - inset, corner, corner, ink)
                    } else {
                        c.drawRoundRect(l, t, l + side, t + side, corner, corner, ink)
                        ink.color = if (Color.luminance(color) > 0.5f) Color.BLACK else Color.WHITE
                        ink.style = Paint.Style.STROKE; ink.strokeWidth = size * 0.12f
                        ink.strokeCap = Paint.Cap.ROUND; ink.strokeJoin = Paint.Join.ROUND
                        c.drawPath(Path().apply {
                            moveTo(l + side * 0.26f, t + side * 0.53f)
                            lineTo(l + side * 0.43f, t + side * 0.70f)
                            lineTo(l + side * 0.75f, t + side * 0.32f)
                        }, ink)
                    }
                }
            }
        }
    }

    /** 1. lalu a. lalu i. menurut kedalamannya. */
    fun numeral(n: Int, level: Int): String = when (level % 3) {
        1 -> letters(n)
        2 -> roman(n)
        else -> n.toString()
    } + "."

    private fun letters(n: Int): String {
        var left = n
        val out = StringBuilder()
        while (left > 0) { left--; out.append('a' + left % 26); left /= 26 }
        return out.reverse().toString()
    }

    private fun roman(n: Int): String {
        if (n !in 1..3999) return n.toString()
        var left = n
        val out = StringBuilder()
        for ((value, sign) in ROMAN) while (left >= value) { out.append(sign); left -= value }
        return out.toString()
    }

    private val ROMAN = listOf(
        1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i",
    )
}
