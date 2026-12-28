package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.shrunkBy
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Satu halaman yang diputar ulang: [before] = sebelum yang baru ditulis, [after] = keadaannya sekarang. Goresannya tidak digambar
 * lagi, melainkan membuka [after] sepanjang jalur penanya, jadi kuas apa pun hasilnya persis seperti di halamannya. [scale] =
 * piksel gambar per piksel halaman.
 */
class NewsScene(val page: News.Page, val before: Bitmap, private val after: Bitmap, val scale: Float) {
    private val work: Bitmap = before.copy(Bitmap.Config.ARGB_8888, true)
    private val canvas = Canvas(work).apply { scale(scale, scale) }
    private val marks = page.found.map { Mark(it.stroke) }
    val beats: List<News.Beat> = News.beats(marks.map { if (it.outline == null) -1f else it.length * MM }) { i -> hypot(marks[i].x(0f) - marks[i - 1].x(1f), marks[i].y(0f) - marks[i - 1].y(1f)) > FAR }
    val length = (beats.lastOrNull()?.end ?: 0)
    /** Berapa goresan yang sudah dimasukkan ke [work]. */
    private var baked = 0

    /** Tempat yang baru di halaman: kiri, atas, kanan, bawah. */
    val area: FloatArray = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE).also { a ->
        page.found.forEach { f -> f.stroke.box?.let { b -> a[0] = min(a[0], b[0]); a[1] = min(a[1], b[1]); a[2] = max(a[2], b[2]); a[3] = max(a[3], b[3]) } }
        val w = before.width / scale; val h = before.height / scale
        a[0] = a[0].coerceIn(0f, w); a[1] = a[1].coerceIn(0f, h); a[2] = a[2].coerceIn(a[0], w); a[3] = a[3].coerceIn(a[1], h)
    }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(after, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(1f / scale, 1f / scale) }) }
    }

    /** Gambar keadaan pada [ms]; satuan [c] = piksel halaman. */
    fun draw(c: Canvas, ms: Float, paint: Paint) {
        if (ms >= length) { picture(c, after, paint); return }
        if (baked > 0 && ms < beats[baked - 1].end) { Canvas(work).drawBitmap(before, 0f, 0f, Paint().apply { blendMode = android.graphics.BlendMode.SRC }); baked = 0 }
        while (baked < beats.size && ms >= beats[baked].end) reveal(canvas, marks[baked++], 1f)
        picture(c, work, paint)
        val now = beats.getOrNull(baked) ?: return
        if (ms > now.start) reveal(c, marks[baked], (ms - now.start) / (now.end - now.start))
    }

    private fun picture(c: Canvas, b: Bitmap, paint: Paint) {
        c.save(); c.scale(1f / scale, 1f / scale); c.drawBitmap(b, 0f, 0f, paint); c.restore()
    }

    private fun reveal(c: Canvas, m: Mark, part: Float) {
        ink.alpha = if (m.outline == null) (part * 255).toInt().coerceIn(0, 255) else 255
        c.drawPath(m.path(part), ink)
    }

    /** Letak ujung pena pada [ms] dan urutan goresannya; di antara dua goresan, pena berpindah ke awal berikutnya. */
    fun tip(ms: Float, out: FloatArray): Int {
        val i = beats.indexOfFirst { ms < it.end }.let { if (it < 0) beats.lastIndex else it }
        val b = beats[i]; val m = marks[i]
        if (ms >= b.start || i == 0) {
            val t = ((ms - b.start) / (b.end - b.start)).coerceIn(0f, 1f)
            out[0] = m.x(t); out[1] = m.y(t)
        } else {
            val from = marks[i - 1]; val t = ((ms - beats[i - 1].end) / (b.start - beats[i - 1].end)).coerceIn(0f, 1f)
            out[0] = from.x(1f) + (m.x(0f) - from.x(1f)) * t; out[1] = from.y(1f) + (m.y(0f) - from.y(1f)) * t
        }
        return i
    }

    fun close() { work.recycle(); before.recycle(); after.recycle() }

    /** Satu goresan atau benda sebagai bidang yang bisa dibuka sebagian. */
    private class Mark(s: VectorStroke) {
        /** null = benda: muncul seluruhnya. */
        val outline = if (s.obj == null) InkOutline.of(s) else null
        private val grow = if (InkOutline.solid(s.brush)) 0.8f else s.brush.size * 0.3f + 2f
        private val pts = if (s.obj == null) FloatArray(s.points.size / Stroke.POINT_STRIDE * 2) { i -> s.points[i / 2 * Stroke.POINT_STRIDE + i % 2] } else s.box.let { b -> if (b == null) FloatArray(2) else floatArrayOf((b[0] + b[2]) / 2, (b[1] + b[3]) / 2) }
        private val box = s.box ?: FloatArray(4)
        val length = (2 until pts.size step 2).fold(0f) { sum, i -> sum + hypot(pts[i] - pts[i - 2], pts[i + 1] - pts[i - 1]) }

        private fun at(t: Float, axis: Int): Float {
            val f = t.coerceIn(0f, 1f) * (pts.size / 2 - 1); val i = f.toInt(); val a = pts[i * 2 + axis]
            return if (i * 2 + 2 >= pts.size) a else a + (pts[i * 2 + 2 + axis] - a) * (f - i)
        }
        fun x(t: Float) = at(t, 0)
        fun y(t: Float) = at(t, 1)

        fun path(part: Float): Path {
            val o = outline ?: return Path().apply { addRect(box[0], box[1], box[2], box[3], Path.Direction.CW) }
            return InkPaths.of(o, part, grow)
        }
    }

    companion object {
        /** Halaman catatan berukuran 200 titik per inci. */
        private const val MM = 25.4f / 200
        /** Pena berpindah tempat, bukan ke huruf berikutnya. */
        private const val FAR = 60f
        /** Sisi terpanjang gambarnya; halaman A4 utuh pada ukuran aslinya. */
        private const val SIDE = 2340f

        /** Baca kedua keadaan halamannya. Lama; panggil di luar thread utama. */
        fun of(store: ArtworkStore, page: News.Page): NewsScene {
            val meta = store.meta(page.id)
            OpenBoard.frame(store, page.id, meta)?.let { f ->
                val after = OpenBoard.picture(store, page.id, SIDE.toInt(), f)
                val before = OpenBoard.picture(store, page.id, SIDE.toInt(), f, page.found.mapTo(HashSet()) { it.ink.id })
                val placed = page.found.map { News.Found(it.ink, OpenBoard.fine(it.stroke, f.left.toFloat(), f.top.toFloat()), it.layer) }
                return NewsScene(News.Page(page.id, page.number, placed), before, after, after.width / (f.width() * OpenBoard.FINE))
            }
            val k = min(1f, SIDE / max(meta.width, meta.height))
            fun fit(b: Bitmap) = b.shrunkBy(k).also { if (it !== b) b.recycle() }
            val after = fit(Flatten.page(store, page.id))
            val before = fit(Flatten.without(store, page.id, page.found.mapTo(HashSet()) { it.ink.id }))
            return NewsScene(page, before, after, after.width / meta.width.toFloat())
        }
    }
}

/** [InkOutline.Shape] sebagai satu bidang di halaman. */
object InkPaths {
    /** [part] = bagian yang sudah ditulis (0..1), [grow] = dilebarkan sekian piksel. */
    fun of(o: InkOutline.Shape, part: Float = 1f, grow: Float = 0f): Path {
        val p = if (part >= 1f) o.path else cut(o.path, part)
        val path = Path()
        for (i in 0 until p.size / 3) {
            if (InkOutline.joint(p, i)) path.addCircle(p[i * 3], p[i * 3 + 1], p[i * 3 + 2] + grow, Path.Direction.CW)
            if (i > 0) InkOutline.link(p[i * 3 - 3], p[i * 3 - 2], p[i * 3 - 1] + grow, p[i * 3], p[i * 3 + 1], p[i * 3 + 2] + grow)?.let { q ->
                path.moveTo(q[0], q[1]); path.lineTo(q[2], q[3]); path.lineTo(q[4], q[5]); path.lineTo(q[6], q[7]); path.close()
            }
        }
        if (o.angle != 0f || o.aspect != 1f) path.transform(Matrix().apply { setScale(1f, o.aspect); postRotate(o.angle) })
        return path
    }

    /** Jalur [p] (x, y, jari-jari) sampai [part] dari panjangnya. */
    internal fun cut(p: FloatArray, part: Float): FloatArray {
        val n = p.size / 3
        if (n < 2 || part >= 1f) return p
        val steps = FloatArray(n) { if (it == 0) 0f else hypot(p[it * 3] - p[it * 3 - 3], p[it * 3 + 1] - p[it * 3 - 2]) }
        var left = steps.sum() * part.coerceAtLeast(0f)
        for (i in 1 until n) {
            if (left > steps[i]) { left -= steps[i]; continue }
            val t = if (steps[i] > 0f) left / steps[i] else 0f
            return FloatArray(i * 3 + 3).also { out ->
                p.copyInto(out, 0, 0, i * 3)
                for (a in 0..2) out[i * 3 + a] = p[i * 3 - 3 + a] + (p[i * 3 + a] - p[i * 3 - 3 + a]) * t
            }
        }
        return p
    }
}
