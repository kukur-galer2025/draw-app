package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathIterator
import android.graphics.PathMeasure
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.util.Base64
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.VectorStroke
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Potongan-potongan SVG; tanpa Android supaya bisa dites. */
internal object Svg {
    /** Angka sependek mungkin, dua desimal. */
    fun n(v: Float, digits: Int = 2): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        val s = String.format(Locale.ROOT, "%.${digits}f", v)
        return s.trimEnd('0').trimEnd('.').let { if (it == "-0" || it.isEmpty()) "0" else it }
    }

    fun color(argb: Int) = String.format(Locale.ROOT, "#%06x", argb and 0xFFFFFF)

    /** Atribut [name] ("fill" atau "stroke") berwarna [argb], dengan kepekatannya bila tidak penuh. */
    fun paint(name: String, argb: Int, alpha: Float = (argb ushr 24) / 255f) =
        "$name=\"${color(argb)}\"" + if (alpha < 0.998f) " $name-opacity=\"${n(alpha, 3)}\"" else ""

    fun escaped(s: String) = buildString {
        for (c in s) when {
            c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c == '"' -> append("&quot;")
            c >= ' ' || c == '\n' || c == '\t' -> append(c)
        }
    }

    /** Satu goresan pena; null = tidak ada bekasnya. Goresannya harus lolos [InkOutline.solid]. */
    fun ink(s: VectorStroke): String? {
        val o = InkOutline.of(s) ?: return null
        val alpha = (s.brush.color ushr 24) / 255f * s.brush.opacity.coerceIn(0f, 1f)
        val p = o.path; val count = o.count
        val at = if (abs(o.aspect - 1f) < 1e-3f) (if (o.angle == 0f) "" else " transform=\"rotate(${n(o.angle)})\"")
            else " transform=\"rotate(${n(o.angle)}) scale(1 ${n(o.aspect, 4)})\""
        val d = StringBuilder()
        if (o.even && count > 1) {
            for (i in 0 until count) d.append(if (i == 0) "M" else if (i == 1) "L" else " ").append(n(p[i * 3])).append(' ').append(n(p[i * 3 + 1]))
            return "<path d=\"$d\" fill=\"none\" ${paint("stroke", s.brush.color, alpha)} stroke-width=\"${n(p[2] * 2, 3)}\" stroke-linecap=\"round\" stroke-linejoin=\"round\"$at/>"
        }
        for (i in 0 until count) {
            if (InkOutline.joint(p, i)) circle(d, p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
            if (i > 0) InkOutline.link(p[i * 3 - 3], p[i * 3 - 2], p[i * 3 - 1], p[i * 3], p[i * 3 + 1], p[i * 3 + 2])?.let { q ->
                d.append('M').append(n(q[0])).append(' ').append(n(q[1])).append('L')
                for (k in 1 until 4) { if (k > 1) d.append(' '); d.append(n(q[k * 2])).append(' ').append(n(q[k * 2 + 1])) }
                d.append('Z')
            }
        }
        return "<path d=\"$d\" ${paint("fill", s.brush.color, alpha)}$at/>"
    }

    /** Lingkaran searah jarum jam, sama dengan sisi-sisi [InkOutline.link], jadi yang bertumpuk tidak saling melubangi. */
    private fun circle(d: StringBuilder, x: Float, y: Float, r: Float) {
        val a = n(r, 3); val w = n(r * 2, 3)
        d.append('M').append(n(x - r)).append(' ').append(n(y)).append("a$a $a 0 1 1 $w 0a$a $a 0 1 1 -$w 0Z")
    }

    /** Nama gaya gabungan di CSS; null = biasa, atau tidak ada padanannya. */
    fun blend(b: BlendMode): String? = when (b) {
        BlendMode.NORMAL, BlendMode.SUBTRACT -> null
        BlendMode.ADD -> "plus-lighter"
        else -> b.name.lowercase(Locale.ROOT).replace('_', '-')
    }

    /** Pembuka berkas untuk bidang [box] (kiri, atas, lebar, tinggi; piksel halaman), berukuran fisik menurut [dpi]. */
    fun head(box: FloatArray, dpi: Int, title: String): String {
        val mm = 25.4f / dpi
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" " +
            "width=\"${n(box[2] * mm)}mm\" height=\"${n(box[3] * mm)}mm\" viewBox=\"${box.joinToString(" ") { n(it) }}\">\n<title>${escaped(title)}</title>\n"
    }
}

/**
 * Halaman buku sebagai SVG: tulisan, bentuk, dan huruf menjadi garis dan bidang yang bisa disunting di aplikasi gambar vektor.
 * Kuas bertekstur, foto, dan kertas dari dokumen ikut sebagai gambar.
 */
object SvgExport {
    fun write(store: ArtworkStore, id: String, dpi: Int, title: String, o: PdfExport.Options, out: OutputStream) {
        val m = store.meta(id)
        val f = o.frame(store, id, m)
        val box = f.let { floatArrayOf(it.left.toFloat(), it.top.toFloat(), it.width().toFloat(), it.height().toFloat()) }
        val w = out.bufferedWriter()
        w.write(Svg.head(box, dpi, title))
        if (o.paper) w.write("<rect x=\"${Svg.n(box[0])}\" y=\"${Svg.n(box[1])}\" width=\"${Svg.n(box[2])}\" height=\"${Svg.n(box[3])}\" ${Svg.paint("fill", m.background or (0xFF shl 24))}/>\n")
        val c = SvgCanvas(w, m.width, m.height)
        for ((l, opacity) in PdfExport.shown(m, o, original = false)) {
            val blend = Svg.blend(if (!o.paper && l.blend == BlendMode.SCREEN) BlendMode.NORMAL else l.blend)
            w.write("<g id=\"${Svg.escaped(l.name)}\"" + (if (opacity < 0.998f) " opacity=\"${Svg.n(opacity, 3)}\"" else "") + (blend?.let { " style=\"mix-blend-mode:$it\"" } ?: "") + ">\n")
            layer(c, w, store, id, m, l, o, f)
            w.write("</g>\n")
        }
        w.write("</svg>\n")
        w.flush()
    }

    private fun layer(c: SvgCanvas, w: Appendable, store: ArtworkStore, id: String, m: DocMeta, l: LayerMeta, o: PdfExport.Options, f: Rect) {
        val board = OpenBoard.has(m)
        if (l.name == NotebookStore.PAPER_LAYER && o.book != null) {
            val drawn = PagePaper.of(store, id, o.book.paper)?.use { if (board) it.paint(c, 1f / OpenBoard.FINE, f) else it.paint(c) } == true
            if (drawn) return
        }
        val strokes = if (l.hasMask && l.maskEnabled || !l.type.listed) null else store.vectors(id, l.id)
        if (strokes != null && l.type == LayerType.OBJECT) return strokes.forEach { ObjectArt.paint(c, it, if (board) 1.5f * OpenBoard.FINE else 1.5f) }
        if (board && strokes != null && strokes.all { !it.erase && it.obj == null }) {
            w.append("<g transform=\"scale(${Svg.n(1f / OpenBoard.FINE, 4)})\">\n")
            for (s in strokes) Svg.ink(OpenBoard.fine(s))?.let { w.append(it).append('\n') }
            w.append("</g>\n")
            return
        }
        if (strokes != null && strokes.all { !it.erase && it.obj == null && InkOutline.solid(it.brush) }) {
            for (s in strokes) Svg.ink(s)?.let { w.append(it).append('\n') }
            return
        }
        val px = Flatten.pixels(store, id, l)
        PdfExport.cut(px, m.width, m.height)?.let { (bmp, x, y) -> c.picture(bmp, RectF(x.toFloat(), y.toFloat(), (x + bmp.width).toFloat(), (y + bmp.height).toFloat()), 1f); bmp.recycle() }
    }
}

/**
 * Kanvas yang menulis SVG ke [out] alih-alih piksel, supaya bentuk, teks, dan pola kertas memakai kode gambar yang sama dengan
 * di layar. Hanya perintah yang dipakai kode itu yang dikenal; huruf ditulis sebagai garis tepinya.
 */
internal class SvgCanvas(private val out: Appendable, private val w: Int, private val h: Int) : Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
    /** Kelompok yang ditutup saat tingkat simpanan itu dikembalikan. */
    private val groups = ArrayDeque<Boolean>()

    private fun at(): String {
        @Suppress("DEPRECATION") val m = matrix
        if (m.isIdentity) return ""
        val v = FloatArray(9).also(m::getValues)
        return " transform=\"matrix(${listOf(v[0], v[3], v[1], v[4]).joinToString(" ") { Svg.n(it, 5) }} ${Svg.n(v[2], 3)} ${Svg.n(v[5], 3)})\""
    }

    private fun look(p: Paint): String = if (p.style == Paint.Style.STROKE) {
        "fill=\"none\" ${Svg.paint("stroke", p.color)} stroke-width=\"${Svg.n(p.strokeWidth, 3)}\"" +
            when (p.strokeCap) { Paint.Cap.ROUND -> " stroke-linecap=\"round\""; Paint.Cap.SQUARE -> " stroke-linecap=\"square\""; else -> "" } +
            when (p.strokeJoin) { Paint.Join.ROUND -> " stroke-linejoin=\"round\""; Paint.Join.BEVEL -> " stroke-linejoin=\"bevel\""; else -> "" }
    } else Svg.paint("fill", p.color)

    private fun put(shape: String, p: Paint) { if (p.alpha > 0) out.append("<$shape ${look(p)}${at()}/>\n") }

    // ---------------------------------------------------------------- simpanan dan letak

    override fun save(): Int { groups.addLast(false); return super.save() }
    override fun saveLayerAlpha(left: Float, top: Float, right: Float, bottom: Float, alpha: Int): Int {
        out.append("<g opacity=\"${Svg.n(alpha / 255f, 3)}\">\n")
        groups.addLast(true)
        return super.save()
    }
    override fun restore() { if (groups.removeLastOrNull() == true) out.append("</g>\n"); super.restore() }
    override fun restoreToCount(saveCount: Int) { while (getSaveCount() > saveCount) restore() }

    /** Penata teks hanya menggambar baris yang tampak; di sini semuanya. */
    override fun getClipBounds(bounds: Rect): Boolean { bounds.set(-FAR, -FAR, FAR, FAR); return true }
    override fun quickReject(left: Float, top: Float, right: Float, bottom: Float) = false
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) = true

    // ---------------------------------------------------------------- garis dan bidang

    override fun drawPath(path: Path, paint: Paint) {
        val d: String
        if (paint.pathEffect != null) {
            // Garis putus-putus menjadi bidang, supaya jaraknya sama di semua aplikasi.
            val filled = Path().also { paint.getFillPath(path, it) }
            d = data(filled)
            if (d.isNotEmpty()) put("path d=\"$d\"", Paint(paint).apply { pathEffect = null; style = Paint.Style.FILL })
            return
        }
        d = data(path)
        if (d.isNotEmpty()) put("path d=\"$d\"" + if (path.fillType == Path.FillType.EVEN_ODD) " fill-rule=\"evenodd\"" else "", paint)
    }

    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) =
        put("path d=\"M${Svg.n(startX)} ${Svg.n(startY)}L${Svg.n(stopX)} ${Svg.n(stopY)}\"", if (paint.style == Paint.Style.STROKE) paint else Paint(paint).apply { style = Paint.Style.STROKE })

    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = put("circle cx=\"${Svg.n(cx)}\" cy=\"${Svg.n(cy)}\" r=\"${Svg.n(radius, 3)}\"", paint)
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = drawRoundRect(left, top, right, bottom, 0f, 0f, paint)
    override fun drawRect(rect: RectF, paint: Paint) = drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    override fun drawRect(r: Rect, paint: Paint) = drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), paint)
    override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) = drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, rx, ry, paint)
    override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) =
        put("rect x=\"${Svg.n(left)}\" y=\"${Svg.n(top)}\" width=\"${Svg.n(right - left)}\" height=\"${Svg.n(bottom - top)}\"" + if (rx > 0f) " rx=\"${Svg.n(rx)}\" ry=\"${Svg.n(ry)}\"" else "", paint)

    // ---------------------------------------------------------------- huruf

    override fun drawText(text: String, x: Float, y: Float, paint: Paint) = letters(text, x, y, paint)
    override fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) = letters(text.substring(start, end), x, y, paint)
    override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) = letters(text.substring(start, end), x, y, paint)
    override fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, paint: Paint) = letters(String(text, index, count), x, y, paint)
    override fun drawTextRun(text: CharArray, index: Int, count: Int, contextIndex: Int, contextCount: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint) =
        letters(String(text, index, count), x, y, paint)
    override fun drawTextRun(text: CharSequence, start: Int, end: Int, contextStart: Int, contextEnd: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint) =
        letters(text.substring(start, end), x, y, paint)

    private fun letters(text: String, x: Float, y: Float, paint: Paint) {
        if (text.isBlank()) return
        val path = Path()
        paint.getTextPath(text, 0, text.length, x, y, path)
        val d = data(path)
        // Emoji adalah gambar, bukan garis tepi.
        if (d.isEmpty() || text.any { it.isSurrogate() || it in '\u2600'..'\u27BF' }) return image(text, x, y, paint)
        put("path d=\"$d\"", paint)
    }

    private fun image(text: String, x: Float, y: Float, paint: Paint) {
        val f = paint.fontMetrics; val wide = paint.measureText(text)
        val bw = ceil(wide * EMOJI).toInt(); val bh = ceil((f.bottom - f.top) * EMOJI).toInt()
        if (bw !in 1..MOST || bh !in 1..MOST) return
        val left = when (paint.textAlign) { Paint.Align.CENTER -> x - wide / 2; Paint.Align.RIGHT -> x - wide; else -> x }
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { scale(EMOJI, EMOJI); drawText(text, 0f, -f.top, Paint(paint).apply { textAlign = Paint.Align.LEFT }) }
        picture(bmp, RectF(left, y + f.top, left + bw / EMOJI, y + f.top + bh / EMOJI), 1f)
        bmp.recycle()
    }

    // ---------------------------------------------------------------- gambar

    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) {
        val whole = src == null || src.left <= 0 && src.top <= 0 && src.right >= bitmap.width && src.bottom >= bitmap.height
        val cut = if (whole) bitmap else Bitmap.createBitmap(bitmap, src!!.left, src.top, src.width(), src.height())
        picture(cut, dst, (paint?.alpha ?: 255) / 255f)
        if (cut !== bitmap) cut.recycle()
    }

    fun picture(bmp: Bitmap, to: RectF, alpha: Float) {
        val bytes = ByteArrayOutputStream()
        // Foto jauh lebih kecil sebagai JPEG; yang tembus pandang harus PNG.
        val photo = !bmp.hasAlpha()
        bmp.compress(if (photo) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 92, bytes)
        out.append("<image x=\"${Svg.n(to.left)}\" y=\"${Svg.n(to.top)}\" width=\"${Svg.n(to.width())}\" height=\"${Svg.n(to.height())}\" preserveAspectRatio=\"none\"")
        if (alpha < 0.998f) out.append(" opacity=\"${Svg.n(alpha, 3)}\"")
        // xlink:href untuk aplikasi yang belum mengenal href biasa.
        out.append("${at()} xlink:href=\"data:image/${if (photo) "jpeg" else "png"};base64,").append(Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)).append("\"/>\n")
    }

    // ---------------------------------------------------------------- garis tepi -> teks

    private fun data(path: Path): String = if (Build.VERSION.SDK_INT >= 34) curves(path) else points(path)

    @androidx.annotation.RequiresApi(34)
    private fun curves(path: Path): String {
        val d = StringBuilder(); val p = FloatArray(8)
        val i = path.pathIterator
        fun xy(at: Int) { d.append(Svg.n(p[at * 2])).append(' ').append(Svg.n(p[at * 2 + 1])) }
        while (i.hasNext()) when (i.next(p, 0)) {
            PathIterator.VERB_MOVE -> { d.append('M'); xy(0) }
            PathIterator.VERB_LINE -> { d.append('L'); xy(1) }
            PathIterator.VERB_QUAD -> { d.append('Q'); xy(1); d.append(' '); xy(2) }
            PathIterator.VERB_CUBIC -> { d.append('C'); xy(1); d.append(' '); xy(2); d.append(' '); xy(3) }
            PathIterator.VERB_CONIC -> for (k in 1..ARC) {
                val t = k / ARC.toFloat(); val u = 1 - t; val z = p[6]
                val b = u * u + 2 * u * t * z + t * t
                d.append('L').append(Svg.n((u * u * p[0] + 2 * u * t * z * p[2] + t * t * p[4]) / b)).append(' ').append(Svg.n((u * u * p[1] + 2 * u * t * z * p[3] + t * t * p[5]) / b))
            }
            PathIterator.VERB_CLOSE -> d.append('Z')
            else -> Unit
        }
        return d.toString()
    }

    /** Sebelum Android 14 garis lengkung hanya bisa dibaca sebagai titik-titik rapat. */
    private fun points(path: Path): String {
        val d = StringBuilder()
        val m = PathMeasure(path, false)
        do {
            val one = Path()
            if (m.length <= 0f || !m.getSegment(0f, m.length, one, true)) continue
            val p = one.approximate(0.04f)
            for (i in 0 until p.size / 3) d.append(if (i == 0) 'M' else 'L').append(Svg.n(p[i * 3 + 1])).append(' ').append(Svg.n(p[i * 3 + 2]))
            if (m.isClosed) d.append('Z')
        } while (m.nextContour())
        return d.toString()
    }

    private companion object {
        const val FAR = 1_000_000
        /** Piksel gambar emoji per satuan halaman, dan sisi terpanjangnya. */
        const val EMOJI = 3f
        const val MOST = 8192
        const val ARC = 8
    }
}
