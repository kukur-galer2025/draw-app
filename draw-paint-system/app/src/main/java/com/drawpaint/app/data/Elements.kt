package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import com.drawpaint.app.data.cloud.StrokeCodec
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import android.graphics.RectF

/** Tulisan atau gambar yang disimpan pengguna untuk ditempel lagi kapan saja. */
data class Element(val id: String, val name: String, val createdAt: Long)

/** Disimpan di folder karya (artworks/elm_<id>/) supaya ikut cadangan. Semua fungsi memblokir. */
class Elements(private val root: File, private val kind: String = PREFIX) {
    constructor(store: ArtworkStore, kind: String = PREFIX) : this(store.root, kind)

    private fun dir(id: String) = File(root, id)

    fun list(): List<Element> = root.listFiles().orEmpty()
        .filter { it.name.startsWith(kind) && File(it, META).exists() }
        .mapNotNull { d ->
            val o = runCatching { JSONObject(File(d, META).readText()) }.getOrNull() ?: return@mapNotNull null
            Element(d.name, o.optString("name"), o.optLong("createdAt"))
        }.sortedByDescending { it.createdAt }

    fun preview(id: String): Bitmap? = File(dir(id), PREVIEW).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    fun save(clip: InkClip, name: String, now: Long = System.currentTimeMillis()): Element {
        val e = Element(kind + UUID.randomUUID(), name.trim().take(MAX_NAME), now)
        val d = dir(e.id).apply { mkdirs() }
        try {
            clip.strokes.values.flatten().mapNotNull { it.obj?.image }.distinct().forEach { id -> File(d, id + PICTURE).writeBytes(checkNotNull(Pictures.bytes(id)) { "gambar hilang" }) }
            clip.image?.let { img -> File(d, IMAGE).outputStream().use { check(img.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            val small = draw(clip)
            File(d, PREVIEW).outputStream().use { check(small.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            small.recycle()
            File(d, STROKES).writeText(strokesJson(clip))
            // Ditulis terakhir: elemen yang gagal disimpan di tengah jalan tidak pernah tampil.
            writeMeta(e)
        } catch (x: Exception) {
            d.deleteRecursively(); throw x
        }
        return e
    }

    fun load(id: String): InkClip? {
        if (!id.startsWith(kind)) return null
        pictures(id).forEach { Pictures.know(it.name.removeSuffix(PICTURE), it) }
        val image = File(dir(id), IMAGE).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        return runCatching { clipFrom(File(dir(id), STROKES).readText(), image) }.getOrNull()
    }

    fun rename(id: String, name: String) {
        val e = list().firstOrNull { it.id == id } ?: return
        writeMeta(e.copy(name = name.trim().take(MAX_NAME)))
    }

    fun delete(id: String) {
        if (!id.startsWith(kind)) return
        // Fotonya mungkin baru saja ditempel dan halamannya belum tersimpan.
        pictures(id).forEach { Pictures.remember(it.name.removeSuffix(PICTURE), it) }
        dir(id).deleteRecursively()
    }

    private fun pictures(id: String) = dir(id).listFiles().orEmpty().filter { it.name.endsWith(PICTURE) }

    private fun writeMeta(e: Element) {
        val f = File(dir(e.id), META)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(JSONObject().put("name", e.name).put("createdAt", e.createdAt).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    companion object {
        const val PREFIX = "elm_"
        /** Tanda tangan: disimpan sama seperti stiker, tetapi tidak tampil di antaranya dan tidak pernah dikirim ke cloud. */
        const val SIGNATURE = "sig_"
        const val MAX_NAME = 40
        private const val META = "element.json"
        private const val STROKES = "strokes.json"
        private const val IMAGE = "image.png"
        private const val PREVIEW = "preview.png"
        private const val PREVIEW_SIDE = 240
        private const val PICTURE = ".img"

        fun strokesJson(clip: InkClip): String = JSONObject().put("bounds", JSONArray().apply { clip.bounds.forEach { put(it.toDouble()) } })
            .apply { clip.pxPerMm?.let { put("pxPerMm", it.toDouble()) } }
            .put("strokes", JSONArray().apply {
                clip.strokes.forEach { (layer, list) -> list.forEach { if (it.obj == null) put(StrokeCodec.encode("", layer, it.brush, it.points, it.erase, it.seed)) } }
            }).put("objects", JSONArray().apply {
                clip.strokes.forEach { (layer, list) -> list.forEach { s -> s.obj?.let { o ->
                    put(JSONObject().put("layer", layer).put("quad", JSONArray().apply { s.quad.forEach { put(it.toDouble()) } }).put("obj", ObjectCodec.toJson(o)))
                } } }
            }).toString()

        fun clipFrom(text: String, image: Bitmap?): InkClip? {
            val o = JSONObject(text)
            val b = o.getJSONArray("bounds")
            if (b.length() != 4) return null
            val a = o.getJSONArray("strokes")
            val strokes = LinkedHashMap<String, MutableList<VectorStroke>>()
            for (i in 0 until a.length()) {
                val d = StrokeCodec.decode(a.getJSONObject(i)) ?: continue
                strokes.getOrPut(d.layerName) { ArrayList() }.add(VectorStroke(d.brush, d.full(), d.seed, d.erase))
            }
            val things = o.optJSONArray("objects") ?: JSONArray()
            for (i in 0 until things.length()) {
                val t = things.optJSONObject(i) ?: continue
                val q = t.optJSONArray("quad")?.takeIf { it.length() == 8 } ?: continue
                val obj = t.optJSONObject("obj")?.let(ObjectCodec::fromJson) ?: continue
                strokes.getOrPut(t.optString("layer")) { ArrayList() }.add(VectorStroke(ObjectCodec.holder, ObjectMath.points(FloatArray(8) { q.getDouble(it).toFloat() }), i + 1L, obj = obj))
            }
            if (strokes.isEmpty() && image == null) return null
            return InkClip(strokes, image, FloatArray(4) { b.getDouble(it).toFloat() }, if (o.has("pxPerMm")) o.getDouble("pxPerMm").toFloat() else null)
        }

        /** Gambar kecil isi [clip]: goresannya digambar sederhana, cukup untuk dikenali di daftar. */
        fun draw(clip: InkClip, side: Int = PREVIEW_SIDE): Bitmap {
            val s = min(side / max(1f, clip.width), side / max(1f, clip.height))
            val w = (clip.width * s).roundToInt().coerceAtLeast(1); val h = (clip.height * s).roundToInt().coerceAtLeast(1)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            clip.image?.let { c.drawBitmap(it, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG)) }
            c.scale(s, s); c.translate(-clip.bounds[0], -clip.bounds[1])
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            for (v in clip.strokes.values.flatten().sortedBy { it.obj == null }) {
                if (v.obj != null) { ObjectArt.paint(c, v, s); continue }
                val q = v.points; val st = Stroke.POINT_STRIDE
                p.color = v.brush.color
                p.alpha = (v.brush.opacity * 255).roundToInt().coerceIn(40, 255)
                // Garis tipis tetap kelihatan di gambar sekecil ini.
                fun width(pressure: Float) = max(1.6f / s, if (v.brush.sizePressure) v.brush.size * (v.brush.minSizeRatio + (1f - v.brush.minSizeRatio) * pressure) else v.brush.size)
                if (q.size < 2 * st) { if (q.size >= st) { p.strokeWidth = width(q[2]); c.drawPoint(q[0], q[1], p) }; continue }
                var i = 0
                while (i + st < q.size) {
                    p.strokeWidth = width((q[i + 2] + q[i + st + 2]) / 2f)
                    c.drawLine(q[i], q[i + 1], q[i + st], q[i + st + 1], p)
                    i += st
                }
            }
            return out
        }
    }
}
