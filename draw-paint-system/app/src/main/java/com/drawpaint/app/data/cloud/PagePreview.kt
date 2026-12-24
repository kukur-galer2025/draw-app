package com.drawpaint.app.data.cloud

import android.graphics.Bitmap
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.PageText
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.TextLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    /** Baris teks halaman untuk pencarian di web: teks asli PDF lalu tulisan tangan yang sudah dikenali. */
    fun textLines(pdf: List<TextLine>, handwriting: List<TextLine>): JSONArray = JSONArray().apply {
        (pdf + handwriting).asSequence().filter { it.text.isNotBlank() }.take(MAX_TEXT_LINES).forEach { line ->
            val b = line.bounds
            put(JSONObject().put("t", line.text.trim().take(1000))
                .put("b", JSONArray().put(b[0].toDouble()).put(b[1].toDouble()).put(b[2].toDouble()).put(b[3].toDouble())))
        }
    }

    fun render(store: ArtworkStore, pageId: String, out: File) {
        val full = Flatten.page(store, pageId)
        val s = min(1f, MAX_SIDE.toFloat() / max(full.width, full.height))
        val img = if (s < 1f) {
            Bitmap.createScaledBitmap(full, max(1, (full.width * s).roundToInt()), max(1, (full.height * s).roundToInt()), true)
        } else {
            full
        }
        try {
            out.outputStream().use { img.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        } finally {
            if (img !== full) img.recycle()
            full.recycle()
        }
    }

    /** Render dan kirim pratinjau [localPage] (versi [updatedAt]) ke halaman server [remotePage]. */
    suspend fun upload(cloud: Cloud, store: ArtworkStore, remoteNb: String, localPage: String, remotePage: String, updatedAt: Long, cacheDir: File) {
        val meta = store.meta(localPage)
        val file = File(cacheDir, "preview_${UUID.randomUUID()}.jpg")
        try {
            render(store, localPage, file)
            val asset = cloud.api.uploadFile(remoteNb, file, "thumbnail", "image/jpeg")
            cloud.api.put("/api/v1/notebooks/$remoteNb/pages/$remotePage/preview", JSONObject()
                .put("asset_id", asset.getString("id")).put("width", meta.width).put("height", meta.height).put("updated_at", updatedAt)
                .put("text", textLines(PdfText.load(store.dir(localPage)), HandwritingIndex.fresh(store, localPage)?.lines.orEmpty())))
        } finally {
            file.delete()
        }
    }
}
