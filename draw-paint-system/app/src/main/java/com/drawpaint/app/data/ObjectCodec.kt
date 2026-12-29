package com.drawpaint.app.data

import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.CharStyle
import com.drawpaint.app.engine.Crop
import com.drawpaint.app.engine.LineStyle
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Para
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextRun
import com.drawpaint.app.engine.TextSide
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.Tip
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject

/**
 * Benda halaman (foto, teks) <-> JSON. Ditulis di dalam JSON brush goresannya dengan kunci [KEY], jadi susunan vector.bin
 * tidak berubah dan tetap bisa digabung per goresan saat sinkron. Hanya nilai yang bukan bawaan yang ditulis.
 */
object ObjectCodec {
    private const val KEY = "obj"
    /** Batas DataOutput.writeUTF. */
    private const val MAX_LINE = 65_000
    /** Brush goresan yang sebenarnya benda; tidak pernah dipakai menggambar. */
    val holder = BrushSettings(id = "object", name = "", size = 1f, color = 0)

    /** Kepala satu goresan di vector.bin: brush-nya, atau bendanya. */
    fun head(s: VectorStroke): JSONObject =
        s.obj?.let { JSONObject().put("id", holder.id).put(KEY, toJson(it)) } ?: BrushCodec.toJson(s.brush)

    /** [head] sebagai teks yang pasti muat di satu catatan; gaya hurufnya yang mengalah bila terlalu banyak. */
    fun line(s: VectorStroke): String {
        val full = head(s).toString()
        val o = s.obj ?: return full
        fun fits(t: String) = t.length * 3 <= MAX_LINE || t.toByteArray().size <= MAX_LINE
        fun slim(change: (RichText) -> RichText): String {
            fun one(t: TextSpec) = t.copy(body = change(t.body))
            return head(s.copy(obj = o.copy(text = o.text?.let(::one), cells = o.cells.map { it?.let(::one) }))).toString()
        }
        if (Tables.words(o).isEmpty() && o.text == null || fits(full)) return full
        slim { RichText.plain(it.text).copy(paras = it.paras) }.let { if (fits(it)) return it }
        // Hanya dari berkas yang tidak dibuat aplikasi ini: lebih baik terpotong daripada halamannya gagal disimpan.
        var most = RichText.MAX_LENGTH
        while (true) { slim { RichText.plain(it.text.take(most)) }.let { if (fits(it) || most == 0) return it }; most /= 2 }
    }

    fun brush(head: JSONObject): BrushSettings = if (head.has(KEY)) holder else BrushCodec.fromJson(head)
    fun obj(head: JSONObject): PageObject? = head.optJSONObject(KEY)?.let(::fromJson)

    fun toJson(o: PageObject): JSONObject = JSONObject().put("w", o.width.toDouble()).put("h", o.height.toDouble()).apply {
        o.image?.let { put("i", it) }
        if (o.crop != Crop.WHOLE) put("c", JSONArray().put(o.crop.l.toDouble()).put(o.crop.t.toDouble()).put(o.crop.r.toDouble()).put(o.crop.b.toDouble()))
        o.text?.let { put("t", text(it)) }
        o.shape?.let { put("q", shape(it)) }
        if (o.cells.any { it != null }) put("k", JSONArray().apply { o.cells.forEachIndexed { i, t -> if (t != null) put(JSONArray().put(i).put(text(t))) } })
        if (o.group != 0L) put("g", o.group)
        if (o.opacity != 1f) put("a", o.opacity.toDouble())
        if (o.locked) put("x", true)
    }

    fun fromJson(o: JSONObject): PageObject = PageObject(
        width = o.optDouble("w", 1.0).toFloat().coerceAtLeast(1f),
        height = o.optDouble("h", 1.0).toFloat().coerceAtLeast(1f),
        image = o.optString("i").ifEmpty { null },
        crop = o.optJSONArray("c")?.takeIf { it.length() == 4 }?.let { Crop(f(it, 0), f(it, 1), f(it, 2), f(it, 3)) }
            ?.takeIf { it.l in 0f..1f && it.t in 0f..1f && it.r <= 1f && it.b <= 1f && it.width > 0f && it.height > 0f } ?: Crop.WHOLE,
        text = o.optJSONObject("t")?.let(::text),
        shape = o.optJSONObject("q")?.let(::shape),
        group = o.optLong("g", 0L),
        opacity = o.optDouble("a", 1.0).toFloat().coerceIn(0f, 1f),
        locked = o.optBoolean("x", false),
    ).let { p -> Tables.adopted(o.optJSONArray("k")?.let { cells(p, it) } ?: p) }

    private fun cells(o: PageObject, a: JSONArray): PageObject {
        val s = o.shape ?: return o
        val all = arrayOfNulls<TextSpec>(s.rows * s.cols)
        for (i in 0 until a.length()) a.optJSONArray(i)?.let { c -> val at = c.optInt(0, -1); if (at in all.indices) all[at] = c.optJSONObject(1)?.let(::text) }
        return if (all.all { it == null }) o else o.copy(cells = all.toList())
    }

    private fun text(t: TextSpec): JSONObject = JSONObject().put("s", t.body.text).put("z", t.size.toDouble()).put("c", t.color).put("w", t.wrap.toDouble()).apply {
        if (t.font.isNotEmpty()) put("f", t.font)
        if (t.room > 0f) put("m", t.room.toDouble())
        if (t.spacing != 1f) put("l", t.spacing.toDouble())
        if (t.fill != 0) put("g", t.fill)
        if (t.pad != 0f) put("d", t.pad.toDouble())
        if (t.body.runs.any { it.style != CharStyle() }) put("r", JSONArray().apply { t.body.runs.forEach { put(JSONArray().put(it.length).put(style(it.style))) } })
        if (t.body.paras.any { it != Para() }) put("p", JSONArray().apply { t.body.paras.forEach { put(JSONArray().put(it.side.ordinal).put(it.list.ordinal).put(it.level)) } })
    }

    private fun text(o: JSONObject): TextSpec {
        val s = o.optString("s")
        val plain = RichText.plain(s)
        // Berkas dari versi lain atau rusak sebagian: tulisannya tetap terbaca, gayanya kembali biasa.
        val runs = o.optJSONArray("r")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { TextRun(it.optInt(0), style(it.optJSONObject(1) ?: JSONObject())) } } }
        val paras = o.optJSONArray("p")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { Para(pick(it.optInt(0), TextSide.START), pick(it.optInt(1), ListKind.NONE), it.optInt(2).coerceIn(0, RichText.MAX_LEVEL)) } } }
        return TextSpec(
            RichText(s, runs?.takeIf { r -> r.all { it.length > 0 } && r.sumOf { it.length } == s.length } ?: plain.runs, paras?.takeIf { it.size == plain.paras.size } ?: plain.paras),
            size = o.optDouble("z", 33.0).toFloat().coerceAtLeast(1f),
            color = o.optInt("c", 0xFF1A1C1E.toInt()),
            font = o.optString("f"),
            wrap = o.optDouble("w", 400.0).toFloat().coerceAtLeast(1f),
            room = o.optDouble("m", 0.0).toFloat(),
            spacing = o.optDouble("l", 1.0).toFloat().coerceIn(0.5f, 4f),
            fill = o.optInt("g", 0),
            pad = o.optDouble("d", 0.0).toFloat(),
        )
    }

    fun shape(s: ShapeSpec): JSONObject = JSONObject().put("k", s.kind.name).put("c", s.color).put("l", s.line.toDouble()).apply {
        if (s.fill != 0) put("f", s.fill)
        if (s.style != LineStyle.SOLID) put("s", s.style.ordinal)
        if (s.start != Tip.NONE) put("a", s.start.ordinal)
        if (s.end != Tip.NONE) put("b", s.end.ordinal)
        if (s.corner != 0f) put("r", s.corner.toDouble())
        if (s.bend != 0f) put("n", s.bend.toDouble())
        s.elbow?.let { put("p", weights(it)) }
        if (s.kind == ShapeKind.TABLE || s.rows != 3 || s.cols != 3) { put("y", s.rows); put("x", s.cols) }
        if (s.wide.isNotEmpty()) put("W", weights(s.wide))
        if (s.tall.isNotEmpty()) put("H", weights(s.tall))
        if (s.head) put("e", true)
        if (s.px != 1f) put("q", s.px.toDouble())
        if (s.frame) put("F", true)
    }

    /** Bentuk yang belum dikenal versi ini tampil sebagai persegi. */
    fun shape(o: JSONObject) = ShapeSpec(
        kind = ShapeKind.entries.firstOrNull { it.name == o.optString("k") } ?: ShapeKind.RECT,
        color = o.optInt("c", 0xFF1A1C1E.toInt()),
        line = o.optDouble("l", 4.0).toFloat().coerceIn(0.05f, 400f),
        fill = o.optInt("f", 0),
        style = pick(o.optInt("s"), LineStyle.SOLID), start = pick(o.optInt("a"), Tip.NONE), end = pick(o.optInt("b"), Tip.NONE),
        corner = o.optDouble("r", 0.0).toFloat().coerceIn(0f, 1f),
        bend = o.optDouble("n", 0.0).toFloat().coerceIn(-MAX_BEND, MAX_BEND),
        elbow = o.optJSONArray("p")?.let(::corners),
        rows = o.optInt("y", 3).coerceIn(1, MAX_CELLS), cols = o.optInt("x", 3).coerceIn(1, MAX_CELLS),
        head = o.optBoolean("e", false),
        px = o.optDouble("q", 1.0).toFloat().takeIf { it > 0f && it <= 1f } ?: 1f,
        frame = o.optBoolean("F", false),
    ).let { it.copy(wide = weights(o.optJSONArray("W"), it.cols), tall = weights(o.optJSONArray("H"), it.rows)) }

    private fun weights(w: List<Float>) = JSONArray().apply { w.forEach { put(it.toDouble()) } }
    /** Yang jumlahnya tidak cocok atau tidak masuk akal berarti semuanya sama. */
    private fun weights(a: JSONArray?, n: Int): List<Float> =
        a?.takeIf { it.length() == n }?.let { List(n) { i -> f(it, i) } }?.takeIf { w -> w.all { it > 0f && it.isFinite() } } ?: emptyList()

    /** Sudut-sudut garis siku; yang tidak masuk akal berarti sikunya tanpa sudut. */
    private fun corners(a: JSONArray): List<Float> =
        if (a.length() > MAX_CORNERS * 2 || a.length() % 2 != 0) emptyList() else List(a.length()) { f(a, it) }.takeIf { p -> p.all { it.isFinite() && it in -50f..50f } } ?: emptyList()

    private const val MAX_CORNERS = 6
    const val MAX_CELLS = Tables.MAX
    const val MAX_BEND = 1.5f

    private fun style(s: CharStyle): JSONObject = JSONObject().apply {
        if (s.bold) put("b", 1); if (s.italic) put("i", 1); if (s.underline) put("u", 1); if (s.strike) put("s", 1)
        s.color?.let { put("c", it) }; s.marker?.let { put("m", it) }; s.size?.let { put("z", it.toDouble()) }; s.font?.let { put("f", it) }
    }

    private fun style(o: JSONObject) = CharStyle(
        bold = o.has("b"), italic = o.has("i"), underline = o.has("u"), strike = o.has("s"),
        color = if (o.has("c")) o.optInt("c") else null, marker = if (o.has("m")) o.optInt("m") else null,
        size = if (o.has("z")) o.optDouble("z", 33.0).toFloat().coerceAtLeast(1f) else null, font = if (o.has("f")) o.optString("f") else null,
    )

    private inline fun <reified T : Enum<T>> pick(at: Int, default: T): T = enumValues<T>().getOrElse(at) { default }
    private fun f(a: JSONArray, i: Int) = a.optDouble(i, 0.0).toFloat()
}
