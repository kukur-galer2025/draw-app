package com.drawpaint.app.data.cloud

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.LoggedStroke
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.PageText
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.PictureText
import com.drawpaint.app.data.TypedText
import com.drawpaint.app.data.TextLine
import com.drawpaint.app.engine.shrunkTo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

/**
 * Gambar halaman untuk penampil web (draw.amania.id/app): seluruh layer digabung, diperkecil, lalu dikirim
 * sebagai aset "thumbnail" dan dipasang di halaman server. Kotak tanda rekaman tetap dalam piksel halaman,
 * jadi ukuran halaman asli ikut dikirim.
 */
object PagePreview {
    /** Sisi terpanjang gambar: cukup tajam untuk dibaca di laptop, tetap kecil (~150–400 KB). */
    const val MAX_SIDE = 1600
    private const val QUALITY = 85

    /** Batas baris teks yang dikirim per halaman (sama dengan server). */
    const val MAX_TEXT_LINES = 3000

    /**
     * Versi pratinjau: berubah saat halaman diubah, dan juga saat tulisan tangannya baru dikenali (Cari / Ke teks),
     * supaya teks untuk pencarian di penampil web ikut terkirim.
     */
    fun version(store: ArtworkStore, pageId: String): Long? {
        val updated = runCatching { store.meta(pageId).updatedAt }.getOrNull() ?: return null
        val recognised = if (HandwritingIndex.fresh(store, pageId) != null) File(store.dir(pageId), PageText.FILE).lastModified() else 0L
        return max(updated, recognised)
    }

    /** Baris teks halaman untuk pencarian di web: teks ketikan dan teks asli PDF, lalu tulisan tangan yang sudah dikenali. */
    fun textLines(pdf: List<TextLine>, handwriting: List<TextLine>): JSONArray = JSONArray().apply {
        (pdf + handwriting).asSequence().filter { it.text.isNotBlank() }.take(MAX_TEXT_LINES).forEach { line ->
            val b = line.bounds
            put(JSONObject().put("t", line.text.trim().take(1000))
                .put("b", JSONArray().put(b[0].toDouble()).put(b[1].toDouble()).put(b[2].toDouble()).put(b[3].toDouble())))
        }
    }

    /** [board] = bagian papan tulis yang terisi; null = halaman biasa. */
    fun render(store: ArtworkStore, pageId: String, out: File, board: Rect? = null) {
        val full = if (board != null) OpenBoard.picture(store, pageId, boardSide(board), board) else Flatten.page(store, pageId)
        if (board != null) return try { out.outputStream().use { full.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }; Unit } finally { full.recycle() }
        val img = full.shrunkTo(MAX_SIDE)
        try {
            out.outputStream().use { img.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        } finally {
            if (img !== full) img.recycle()
            full.recycle()
        }
    }

    /** Hanya bagian [box] (kiri, atas, kanan, bawah) dari halaman [pageId]. */
    fun area(store: ArtworkStore, pageId: String, box: FloatArray, out: File) {
        val meta = store.meta(pageId)
        val r = Rect(box[0].toInt().coerceIn(0, meta.width - 1), box[1].toInt().coerceIn(0, meta.height - 1), ceil(box[2]).toInt(), ceil(box[3]).toInt())
        r.right = r.right.coerceIn(r.left + 1, meta.width); r.bottom = r.bottom.coerceIn(r.top + 1, meta.height)
        if (OpenBoard.has(meta)) return render(store, pageId, out, r)
        val full = Flatten.page(store, pageId)
        val part = Bitmap.createBitmap(full, r.left, r.top, r.width(), r.height())
        val img = part.shrunkTo(MAX_SIDE)
        try { out.outputStream().use { img.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) } } finally { setOf(img, part, full).forEach { it.recycle() } }
    }

    /** Hanya goresan [strokes], hitam di atas putih, tanpa apa pun di sekitarnya. */
    fun ink(strokes: List<LoggedStroke>, out: File) {
        val l = strokes.minOf { s -> (0 until s.count).minOf(s::x) }; val r = strokes.maxOf { s -> (0 until s.count).maxOf(s::x) }
        val t = strokes.minOf { s -> (0 until s.count).minOf(s::y) }; val b = strokes.maxOf { s -> (0 until s.count).maxOf(s::y) }
        val pad = strokes.maxOf { it.size } * 3
        val w = r - l + pad * 2; val h = b - t + pad * 2
        // Tulisan di papan luas hanya beberapa piksel tingginya: digambar ulang dari titiknya, bukan dari pikselnya.
        val k = (MAX_SIDE / max(w, h)).coerceAtMost(12f)
        val img = Bitmap.createBitmap(max(32, (w * k).toInt()), max(32, (h * k).toInt()), Bitmap.Config.ARGB_8888)
        try {
            img.eraseColor(Color.WHITE)
            val c = Canvas(img).apply { scale(k, k); translate(pad - l, pad - t) }
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.BLACK }
            for (s in strokes) {
                pen.strokeWidth = max(s.size, 2f / k)
                if (s.count == 1) c.drawPoint(s.x(0), s.y(0), pen)
                else c.drawPath(Path().apply { moveTo(s.x(0), s.y(0)); for (i in 1 until s.count) lineTo(s.x(i), s.y(i)) }, pen)
            }
            out.outputStream().use { img.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        } finally {
            img.recycle()
        }
    }

    /** Isi papan yang luas perlu gambar yang lebih besar supaya tulisannya tetap terbaca. */
    internal fun boardSide(board: Rect): Int = (max(board.width(), board.height()) * 3).coerceIn(MAX_SIDE, 2 * MAX_SIDE)

    /** Render dan kirim pratinjau [localPage] (versi [updatedAt]) ke halaman server [remotePage]. */
    suspend fun upload(cloud: Cloud, store: ArtworkStore, remoteNb: String, localPage: String, remotePage: String, updatedAt: Long, cacheDir: File) {
        val meta = store.meta(localPage)
        val file = File(cacheDir, "preview_${UUID.randomUUID()}.jpg")
        try {
            val board = OpenBoard.frame(store, localPage, meta)
            render(store, localPage, file, board)
            val asset = cloud.api.uploadFile(remoteNb, file, "thumbnail", "image/jpeg")
            cloud.api.put("/api/v1/notebooks/$remoteNb/pages/$remotePage/preview", JSONObject()
                .put("asset_id", asset.getString("id")).put("width", board?.width() ?: meta.width).put("height", board?.height() ?: meta.height).put("updated_at", updatedAt)
                .apply { if (board != null) put("left", board.left).put("top", board.top) }
                .put("text", textLines(TypedText.of(store, localPage) + PdfText.load(store.dir(localPage)) + PictureText.of(store, localPage, PaperSpec(), null), HandwritingIndex.fresh(store, localPage)?.lines.orEmpty())))
        } finally {
            file.delete()
        }
    }
}
