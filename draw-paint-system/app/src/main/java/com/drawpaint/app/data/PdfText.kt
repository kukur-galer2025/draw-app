package com.drawpaint.app.data

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ext.SdkExtensions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Teks asli halaman PDF yang diimpor (artworks/<page>/pdf_text.json), per baris dengan kotak dalam piksel halaman.
 * Dipakai untuk pencarian dan untuk lapisan teks tak terlihat saat ekspor PDF.
 */
object PdfText {
    const val FILE = "pdf_text.json"

    /** Android 15+, atau Android 11+ dengan pembaruan modul PDF (SDK extension S 13). */
    val supported: Boolean
        get() = Build.VERSION.SDK_INT >= 35 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13)

    /**
     * Baris teks halaman [page], kotak dikali [scale] (point PDF -> piksel halaman).
     * Kosong bila perangkat belum mendukung atau PDF hanya berisi gambar (hasil scan).
     */
    @SuppressLint("NewApi")
    fun extract(page: PdfRenderer.Page, scale: Float): List<TextLine> {
        if (!supported) return emptyList()
        val contents = try {
            page.textContents
        } catch (e: Exception) {
            return emptyList()
        } catch (e: LinkageError) {
            return emptyList()
        }
        val out = ArrayList<TextLine>()
        contents.forEach { c ->
            val boxes = c.bounds.map { floatArrayOf(it.left * scale, it.top * scale, it.right * scale, it.bottom * scale) }
            out.addAll(lines(c.text.orEmpty(), boxes))
        }
        return out
    }

    /**
     * Pasangkan baris teks dengan kotaknya. Bila jumlahnya sama, satu kotak per baris; bila tidak,
     * baris dibagi rata secara vertikal di dalam gabungan semua kotak.
     */
    fun lines(text: String, boxes: List<FloatArray>): List<TextLine> {
        val rows = text.split(Regex("\\r\\n|\\r|\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        if (rows.isEmpty() || boxes.isEmpty()) return emptyList()
        if (rows.size == boxes.size) {
            return rows.mapIndexed { i, r -> TextLine(listOf(r), boxes[i].copyOf()) }
        }
        val l = boxes.minOf { it[0] }; val t = boxes.minOf { it[1] }
        val r = boxes.maxOf { it[2] }; val b = boxes.maxOf { it[3] }
        val h = (b - t) / rows.size
        return rows.mapIndexed { i, row -> TextLine(listOf(row), floatArrayOf(l, t + i * h, r, t + (i + 1) * h)) }
    }

    fun save(dir: File, lines: List<TextLine>) {
        if (lines.isEmpty()) return
        File(dir, FILE).writeText(encode(lines))
    }

    /** Batas huruf disimpan sebagai selisih bilangan bulat supaya berkasnya kecil. */
    internal fun encode(lines: List<TextLine>): String = JSONObject().put("v", 2).put("lines", JSONArray().apply {
        lines.forEach { l ->
            val o = JSONObject().put("t", l.text).put("b", JSONArray().apply { l.bounds.forEach { put((it * 10).roundToInt() / 10.0) } })
            l.edges?.let { e ->
                var last = 0
                o.put("x", JSONArray().apply { e.forEach { x -> val at = x.roundToInt(); put(at - last); last = at } })
            }
            if (l.turn != 0) o.put("d", l.turn)
            put(o)
        }
    }).toString()

    internal fun decode(json: String): List<TextLine> {
        val a = JSONObject(json).getJSONArray("lines")
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); val b = o.getJSONArray("b"); val t = o.getString("t")
            val x = o.optJSONArray("x")?.takeIf { it.length() == t.length + 1 }
            var at = 0
            TextLine(listOf(t), FloatArray(4) { b.getDouble(it).toFloat() }, x?.let { d -> FloatArray(d.length()) { at += d.getInt(it); at.toFloat() } }, o.optInt("d"))
        }
    }

    fun exists(dir: File) = File(dir, FILE).exists()

    /** Kosong juga kalau isi PDF-nya sudah diganti kertas lain. */
    fun load(dir: File): List<TextLine> {
        val f = File(dir, FILE)
        if (!f.exists() || PagePaper.replaced(dir)) return emptyList()
        return runCatching { decode(f.readText()) }.getOrDefault(emptyList())
    }

    /**
     * Tulis [lines] sebagai teks yang nyaris transparan (alpha 1/255) di atas gambar halaman, supaya PDF hasil ekspor
     * bisa dicari dan teksnya bisa disalin. Alpha 0 tidak dipakai karena bisa dilewati saat menggambar.
     */
    fun drawInvisible(canvas: Canvas, lines: List<TextLine>) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(1, 0, 0, 0) }
        lines.forEach { line ->
            val text = line.text
            val (l, t, r, b) = line.bounds.let { listOf(it[0], it[1], it[2], it[3]) }
            val standing = line.turn % 180 != 0
            val h = if (standing) r - l else b - t; val w = if (standing) b - t else r - l
            if (text.isBlank() || h <= 1f || w <= 1f) return@forEach
            paint.textScaleX = 1f
            paint.textSize = h * 0.8f
            val measured = paint.measureText(text)
            if (measured > 0f) paint.textScaleX = min(5f, max(0.2f, w / measured))
            canvas.save()
            when (line.turn) {
                90 -> canvas.translate(r, b)
                180 -> canvas.translate(r, t)
                270 -> canvas.translate(l, t)
                else -> canvas.translate(l, b)
            }
            canvas.rotate(-line.turn.toFloat())
            canvas.drawText(text, 0f, -h * 0.2f, paint)
            canvas.restore()
        }
    }
}
