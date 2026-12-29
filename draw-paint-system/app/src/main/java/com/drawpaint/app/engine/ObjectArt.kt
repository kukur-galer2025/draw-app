package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Menggambar benda halaman ([PageObject]) di kanvas biasa: pratinjau, ekspor, dan stiker tersimpan. */
object ObjectArt {
    /** Gambar benda [s] di [c], yang satuannya px dokumen. [scale] = piksel hasil per px dokumen. Memblokir: membaca gambarnya. */
    fun paint(c: Canvas, s: VectorStroke, scale: Float = 1f) {
        val o = s.obj ?: return
        if (o.opacity <= 0f) return
        val q = s.quad
        val m = ObjectMath.matrix(q, o.width, o.height)
        c.save()
        c.concat(Matrix().apply { setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f)) })
        val alpha = (o.opacity * 255).roundToInt()
        val pen = pen(o)
        if (pen != null) {
            val e = o.outset
            if (alpha < 255) c.saveLayerAlpha(-e, -e, o.width + e, o.height + e, alpha)
            pen.draw(c)
            if (alpha < 255) c.restore()
        } else picture(c, o, ObjectMath.scaleX(q, o.width) * o.width * scale, ObjectMath.scaleY(q, o.height) * o.height * scale, alpha)
        c.restore()
    }

    /** [o] dengan warna huruf atau garis [color]; foto tetap. */
    fun recolored(o: PageObject, color: Int): PageObject =
        if (o.shape != null) o.copy(shape = o.shape.copy(color = color)) else if (o.text != null) TextArt.recolored(o, color) else o

    /** Yang digambar dengan garis dan huruf, jadi tetap tajam di ukuran apa pun. */
    interface Pen {
        fun draw(c: Canvas)
        /** Ada yang digambar di kotak ini (ukuran asli bendanya). */
        fun touches(l: Float, t: Float, r: Float, b: Float): Boolean = true
    }

    fun pen(o: PageObject): Pen? = when {
        o.shape != null -> {
            val a = ShapeArt(o.shape, o.width, o.height)
            val labels = TextArt.all(o).map { it to TextArt.Drawing(it.box) }
            object : Pen {
                override fun draw(c: Canvas) {
                    a.draw(c)
                    for ((w, label) in labels) { c.save(); c.translate(w.x, w.y); label.draw(c); c.restore() }
                }
                override fun touches(l: Float, t: Float, r: Float, b: Float) =
                    a.touches(l, t, r, b) || labels.any { (w, _) -> r >= w.x && l <= w.x + w.box.width && b >= w.y && t <= w.y + w.box.height }
            }
        }
        o.text != null -> TextArt.Drawing(o).let { d -> object : Pen { override fun draw(c: Canvas) = d.draw(c) } }
        else -> null
    }

    private fun picture(c: Canvas, o: PageObject, w: Float, h: Float, alpha: Int) {
        val to = RectF(0f, 0f, o.width, o.height)
        val bmp = o.image?.let { id -> Pictures.size(id)?.let { Pictures.read(id, Pictures.sampleFor(it, w / o.crop.width, h / o.crop.height)) } }
        if (bmp == null) { c.drawRect(to, Paint().apply { color = MISSING; this.alpha = alpha }); return }
        val from = Rect(
            (o.crop.l * bmp.width).roundToInt(), (o.crop.t * bmp.height).roundToInt(),
            (o.crop.r * bmp.width).roundToInt().coerceAtLeast(1), (o.crop.b * bmp.height).roundToInt().coerceAtLeast(1),
        )
        c.drawBitmap(bmp, from, to, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { this.alpha = alpha })
    }

    /** Baca foto milik [s] sekarang (seukuran tampilannya di halaman), supaya siap saat digambar. Memblokir. */
    fun warm(s: VectorStroke) {
        val o = s.obj ?: return
        val id = o.image ?: return
        val size = Pictures.size(id) ?: return
        val q = s.quad
        Pictures.read(id, Pictures.sampleFor(size, ObjectMath.scaleX(q, 1f) / o.crop.width, ObjectMath.scaleY(q, 1f) / o.crop.height))
    }

    /** Gambar yang berkasnya hilang. */
    val MISSING = 0xFFD9DBE1.toInt()
}

/**
 * Benda halaman di GL. Teksturnya dibuat setajam yang sedang dibutuhkan: teks digambar ulang di resolusi layar, foto dibaca
 * dengan pengecilan yang pas. Hanya di thread GL.
 *
 * [background] menjalankan pekerjaan di luar thread GL; [redraw] meminta layar digambar lagi setelah sekian milidetik.
 */
class ObjectPainter(private val background: (() -> Unit) -> Unit, private val redraw: (Long) -> Unit, moveOn: () -> Unit) {
    private class PictureShader : QuadShader(HEADER + """
        uniform sampler2D u_tex;
        uniform vec4 u_crop;
        uniform vec2 u_size;
        uniform float u_alpha;
        void main() {
            vec2 d = clamp(min(v_uv, 1.0 - v_uv) * u_size + 0.5, 0.0, 1.0);
            vec2 at = mix(u_crop.xy, u_crop.zw, clamp(v_uv, 0.0, 1.0));
            gl_FragColor = texture2D(u_tex, at) * (d.x * d.y * u_alpha);
        }
    """)

    private class TileShader : QuadShader(HEADER + """
        uniform sampler2D u_tex;
        uniform float u_alpha;
        void main() { gl_FragColor = texture2D(u_tex, v_uv) * u_alpha; }
    """)

    private val pictureShader by lazy { PictureShader() }
    private val tileShader by lazy { TileShader() }

    private class Picture(val id: String, val image: GlImage) { val bytes get() = image.width * 4L * image.height }
    /** Kunci "id/pengecilan"; yang paling lama tidak dipakai di depan. */
    private val pictures = object : LinkedHashMap<String, Picture>(16, 0.75f, true) {}
    private var pictureBytes = 0L
    private val asked = ConcurrentHashMap<String, Boolean>()
    private var missing = 0
    private val moving = MovingPictures(background, moveOn) { redraw(0L) }

    /** [o] berisi GIF yang bergerak, jadi harus digambar langsung di layar. */
    fun moves(o: PageObject) = o.image != null && moving.moves(o.image)

    /** Teks di layar, per benda. [k] = piksel per ukuran asli saat digambar. */
    private class TextTiles(val k: Float, val fonts: Int) {
        val tiles = HashMap<Int, GlImage?>()
        var frame = 0L
        val bytes get() = tiles.values.sumOf { (it?.width ?: 0) * 4L * (it?.height ?: 0) }
    }
    private val texts = IdentityHashMap<PageObject, TextTiles>()
    private var frame = 0L
    private var lastScale = 0f
    private var zooming = false
    /** Naik saat huruf baru tersedia, supaya teks yang memakainya digambar ulang. */
    var fonts = 0

    /** Awal satu gambar layar; [scale] = piksel layar per px dokumen. Selama zoom masih berubah, teks memakai tekstur lama. */
    fun begin(scale: Float) {
        frame++
        moving.begin()
        zooming = abs(scale / lastScale.coerceAtLeast(1e-6f) - 1f) > SAME
        lastScale = scale
    }

    fun end() {
        // Teks yang sudah tidak terlihat dilepas; yang baru saja keluar layar ditahan sebentar supaya geser bolak-balik lancar.
        val it = texts.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (frame - e.value.frame > KEEP_FRAMES) { e.value.tiles.values.forEach { t -> t?.release() }; it.remove() }
        }
    }

    fun clear() {
        pictures.values.forEach { it.image.release() }
        pictures.clear(); pictureBytes = 0L
        moving.clear()
        texts.values.forEach { t -> t.tiles.values.forEach { it?.release() } }
        texts.clear()
    }

    /** Lepas tekstur [o]: gambaran sementara yang sudah diganti. */
    fun drop(o: PageObject) { texts.remove(o)?.tiles?.values?.forEach { it?.release() } }

    /**
     * Gambar [s] ke target yang sedang terikat, dengan blend yang sedang aktif. [mvp] = dokumen -> klip; [toPx] = dokumen ->
     * piksel target (null = sama dengan dokumen). [screen] = false: hasilnya langsung harus lengkap.
     */
    fun draw(s: VectorStroke, mvp: FloatArray, toPx: FloatArray?, alpha: Float, visible: FloatArray, screen: Boolean) {
        val o = s.obj ?: return
        val a = alpha * o.opacity
        if (a <= 0.001f) return
        val q = s.quad
        val scale = if (toPx == null) 1f else hypot(toPx[0], toPx[1])
        if (o.text != null || o.shape != null) drawn(o, q, mvp, toPx, scale, a, visible, screen) else picture(o, q, mvp, scale, a, screen)
    }

    // ---------------------------------------------------------------- foto dan stiker

    private fun picture(o: PageObject, q: FloatArray, mvp: FloatArray, scale: Float, alpha: Float, screen: Boolean) {
        val w = ObjectMath.scaleX(q, 1f) * scale; val h = ObjectMath.scaleY(q, 1f) * scale
        if (w < 0.05f || h < 0.05f) return
        val tex = o.image?.let { (if (screen) moving.texture(it) else null) ?: texture(it, w / o.crop.width, h / o.crop.height, screen) }
        // Sedikit lebih besar daripada gambarnya, supaya tepinya bisa dihaluskan.
        val ex = 1f / w; val ey = 1f / h
        val m = ObjectMath.matrix(q, 1f, 1f)
        val uv = floatArrayOf(-ex, -ey, 1f + ex, -ey, 1f + ex, 1f + ey, -ex, 1f + ey)
        val at = FloatArray(8)
        for (i in 0 until 4) {
            val u = uv[i * 2]; val v = uv[i * 2 + 1]
            at[i * 2] = m[0] * u + m[2] * v + m[4]; at[i * 2 + 1] = m[1] * u + m[3] * v + m[5]
        }
        val c = o.crop
        pictureShader.use(mvp).tex("u_tex", 0, tex ?: hole()).f4("u_crop", c.l, c.t, c.r, c.b).f2("u_size", w, h).f("u_alpha", alpha)
        pictureShader.draw(at, uv)
    }

    private fun hole(): Int {
        if (missing == 0) missing = GlUtil.solidTexture(ObjectArt.MISSING)
        return missing
    }

    private fun texture(id: String, width: Float, height: Float, screen: Boolean): Int? {
        val size = Pictures.size(id) ?: return null
        val sample = Pictures.sampleFor(size, width, height)
        val key = "$id/$sample"
        pictures[key]?.let { return it.image.texture }
        if (screen && Pictures.ready(id, sample) == null) {
            // Dibaca di belakang layar; sementara itu yang kurang tajam dulu.
            if (asked.putIfAbsent(key, true) == null) background { Pictures.read(id, sample); asked.remove(key); redraw(0L) }
            pictures.values.lastOrNull { it.id == id }?.let { return it.image.texture }
        }
        val bmp = Pictures.read(id, sample) ?: return null
        val p = Picture(id, GlImage(bmp))
        pictures[key] = p
        pictureBytes += p.bytes
        val it = pictures.entries.iterator()
        while (pictureBytes > PICTURE_BYTES && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            pictureBytes -= e.value.bytes
            e.value.image.release()
            it.remove()
        }
        return p.image.texture
    }

    // ---------------------------------------------------------------- teks dan bentuk

    private fun drawn(o: PageObject, q: FloatArray, mvp: FloatArray, toPx: FloatArray?, scale: Float, alpha: Float, visible: FloatArray, screen: Boolean) {
        val exact = max(ObjectMath.scaleX(q, o.width), ObjectMath.scaleY(q, o.height)) * scale
        if (exact * max(o.width, o.height) < 1f) return
        val set: TextTiles
        if (screen) {
            var t = texts[o]
            if (t != null && (t.fonts != fonts || abs(t.k / exact - 1f) > SAME)) {
                if (zooming && t.fonts == fonts && t.k / exact in 0.4f..4f) redraw(SETTLE_MS)
                else { t.tiles.values.forEach { it?.release() }; t = null }
            }
            set = t ?: TextTiles(exact, fonts).also { texts[o] = it }
            set.frame = frame
        } else set = TextTiles(exact, fonts)
        val k = set.k
        val at = if (abs(k / exact - 1f) <= SAME) snapped(q, toPx) else q
        val m = ObjectMath.matrix(at, o.width, o.height)
        // Garis bentuk melewati kotaknya: potongannya dimulai sejauh [e] sebelum pojok kiri atasnya.
        val e = ceil(o.outset * k) / k
        val w = ceil((o.width + e * 2) * k).toInt(); val h = ceil((o.height + e * 2) * k).toInt()
        // Bentuk kebanyakan hanya garis tepi: potongan kecil membuat bagian kosongnya tidak perlu digambar.
        val side = if (o.shape != null) SHAPE_TILE_PX else TILE_PX
        val cols = (w + side - 1) / side; val rows = (h + side - 1) / side
        val drawing by lazy(LazyThreadSafetyMode.NONE) { ObjectArt.pen(o)!! }
        tileShader.use(mvp).f("u_alpha", alpha)
        for (row in 0 until rows) for (col in 0 until cols) {
            // Tiap potongan punya tepi 1 piksel milik tetangganya, supaya sambungannya tidak terlihat.
            val l = col * side - 1; val t = row * side - 1
            val r = min(w, (col + 1) * side) + 1; val b = min(h, (row + 1) * side) + 1
            val il = if (col == 0) 0 else 1; val it = if (row == 0) 0 else 1
            val ir = if (col == cols - 1) 0 else 1; val ib = if (row == rows - 1) 0 else 1
            val x0 = (l + il) / k; val y0 = (t + it) / k; val x1 = (r - ir) / k; val y1 = (b - ib) / k
            val corners = floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1)
            for (i in 0 until 4) {
                val x = corners[i * 2] - e; val y = corners[i * 2 + 1] - e
                corners[i * 2] = m[0] * x + m[2] * y + m[4]; corners[i * 2 + 1] = m[1] * x + m[3] * y + m[5]
            }
            if (!SharpZoom.intersects(FrameMath.boundsOf(corners), visible)) continue
            val tile = set.tiles.getOrPut(row * cols + col) { render(drawing, l, t, r - l, b - t, k, e) } ?: continue
            val u0 = il.toFloat() / tile.width; val v0 = it.toFloat() / tile.height
            val u1 = 1f - ir.toFloat() / tile.width; val v1 = 1f - ib.toFloat() / tile.height
            tileShader.use(mvp).tex("u_tex", 0, tile.texture).f("u_alpha", alpha)
            tileShader.draw(corners, floatArrayOf(u0, v0, u1, v0, u1, v1, u0, v1))
        }
        if (!screen) set.tiles.values.forEach { it?.release() }
    }

    private fun render(drawing: ObjectArt.Pen, x: Int, y: Int, w: Int, h: Int, k: Float, e: Float): GlImage? {
        if (w <= 0 || h <= 0 || !drawing.touches(x / k - e, y / k - e, (x + w) / k - e, (y + h) / k - e)) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-x.toFloat(), -y.toFloat())
        c.scale(k, k)
        c.translate(e, e)
        drawing.draw(c)
        return GlImage(bmp).also { bmp.recycle() }
    }

    /** Geser kotak yang tegak paling banyak setengah piksel, supaya hurufnya jatuh tepat di piksel layar. */
    private fun snapped(q: FloatArray, toPx: FloatArray?): FloatArray {
        val a = toPx?.get(0) ?: 1f; val b = toPx?.get(1) ?: 0f; val c = toPx?.get(4) ?: 0f; val d = toPx?.get(5) ?: 1f
        val dx = q[2] - q[0]; val dy = q[3] - q[1]
        val px = a * dx + c * dy; val py = b * dx + d * dy
        if (min(abs(px), abs(py)) > 0.01f) return q
        val det = a * d - b * c
        if (abs(det) < 1e-9f) return q
        val sx = a * q[0] + c * q[1] + (toPx?.get(12) ?: 0f); val sy = b * q[0] + d * q[1] + (toPx?.get(13) ?: 0f)
        val ox = sx.roundToInt() - sx; val oy = sy.roundToInt() - sy
        val mx = (d * ox - c * oy) / det; val my = (a * oy - b * ox) / det
        return FloatArray(8) { q[it] + if (it % 2 == 0) mx else my }
    }

    companion object {
        private const val TILE_PX = 1024
        private const val SHAPE_TILE_PX = 256
        private const val PICTURE_BYTES = 96L * 1024 * 1024
        private const val KEEP_FRAMES = 90
        private const val SETTLE_MS = 120L
        /** Beda skala yang dianggap sama. */
        private const val SAME = 0.002f
    }
}
