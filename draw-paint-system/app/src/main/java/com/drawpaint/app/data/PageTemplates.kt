package com.drawpaint.app.data

import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.min

/** Template kertas buatan pengguna: gambar satu halaman yang dipakai sebagai kertas halaman baru. */
data class PageTemplate(val id: String, val name: String, val paper: PaperSpec, val createdAt: Long)

/** Disimpan di folder karya (artworks/tpl_<id>/) supaya ikut cadangan. Semua fungsi memblokir. */
class PageTemplates(private val root: File) {
    constructor(store: ArtworkStore) : this(store.root)

    private fun dir(id: String) = File(root, id)

    fun list(): List<PageTemplate> = root.listFiles().orEmpty()
        .filter { it.name.startsWith(PREFIX) && File(it, META).exists() }
        .mapNotNull { get(it.name) }.sortedByDescending { it.createdAt }

    fun get(id: String): PageTemplate? {
        if (!id.startsWith(PREFIX)) return null
        val o = runCatching { JSONObject(File(dir(id), META).readText()) }.getOrNull() ?: return null
        return PageTemplate(id, o.optString("name").ifBlank { tr("Template") }, PaperSpec.fromJson(o.optJSONObject("paper")), o.optLong("createdAt"))
    }

    /** Simpan [page] (halaman yang sudah digabung, termasuk tulisannya) sebagai template. */
    fun save(name: String, paper: PaperSpec, page: Bitmap): PageTemplate {
        val t = PageTemplate(PREFIX + UUID.randomUUID(), name.trim().take(60), paper, System.currentTimeMillis())
        val d = dir(t.id).apply { mkdirs() }
        try {
            File(d, IMAGE).outputStream().use { check(page.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            // Ditulis terakhir: template tanpa meta (gagal di tengah jalan) tidak pernah tampil.
            File(d, META).writeText(JSONObject().put("name", t.name).put("paper", paper.toJson()).put("createdAt", t.createdAt).toString())
        } catch (e: Exception) {
            d.deleteRecursively(); throw e
        }
        return t
    }

    /** Hapus oleh pengguna: dicatat supaya ikut terhapus di perangkat lain. */
    fun delete(id: String) {
        if (get(id) == null) return
        remove(id)
        saveDeleted(deletedIds() + id)
    }

    /** Hapus dari perangkat ini saja (sudah terhapus di server). */
    fun remove(id: String) { if (id.startsWith(PREFIX)) dir(id).deleteRecursively() }

    /** Template dari perangkat lain. */
    fun import(id: String, name: String, paper: PaperSpec, createdAt: Long, image: File) {
        require(ID.matches(id)) { "Id template tidak valid" }
        val d = dir(id).apply { mkdirs() }
        image.copyTo(File(d, IMAGE), overwrite = true)
        File(d, META).writeText(JSONObject().put("name", name).put("paper", paper.toJson()).put("createdAt", createdAt).toString())
    }

    fun imageFile(id: String) = File(dir(id), IMAGE)

    private val deletedFile get() = File(root, "templates_deleted.json")

    /** Template yang dihapus di sini tetapi belum dihapus di server. */
    fun deletedIds(): List<String> = runCatching { JSONArray(deletedFile.readText()) }.getOrNull()
        ?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    fun forgetDeleted(id: String) = saveDeleted(deletedIds() - id)

    private fun saveDeleted(ids: List<String>) { if (ids.isEmpty()) deletedFile.delete() else deletedFile.writeText(JSONArray(ids).toString()) }

    /** Gambarnya selebar [width] piksel. Dibaca utuh dulu: pengecilan saat membaca melewati baris, jadi garis tipisnya hilang. */
    fun preview(id: String, width: Int): Bitmap? {
        val full = BitmapFactory.decodeFile(imageFile(id).path) ?: return null
        return full.shrunkBy(width.toFloat() / full.width).also { if (it !== full) full.recycle() }
    }

    /** Gambar kertas untuk halaman berukuran [w]×[h] piksel; template pas di tengah tanpa ditarik, sisanya sewarna [paper]. */
    fun render(id: String, paper: PaperSpec, w: Int = paper.widthPx, h: Int = paper.heightPx): Bitmap? {
        if (!id.startsWith(PREFIX)) return null
        val src = BitmapFactory.decodeFile(File(dir(id), IMAGE).path) ?: return null
        if (src.width == w && src.height == h) return src
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val r = fit(src.width, src.height, w, h)
        Canvas(out).apply {
            drawColor(paper.color.argb)
            drawBitmap(src, null, RectF(r[0], r[1], r[2], r[3]), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        src.recycle()
        return out
    }

    companion object {
        const val PREFIX = "tpl_"
        private val ID = Regex("tpl_[A-Za-z0-9-]+")
        private const val META = "template.json"
        private const val IMAGE = "page.png"

        /** Kotak (l, t, r, b) gambar [cw]×[ch] yang pas di tengah [w]×[h]. */
        fun fit(cw: Int, ch: Int, w: Int, h: Int): FloatArray {
            val s = min(w.toFloat() / cw, h.toFloat() / ch)
            val l = (w - cw * s) / 2f; val t = (h - ch * s) / 2f
            return floatArrayOf(l, t, l + cw * s, t + ch * s)
        }
    }
}
