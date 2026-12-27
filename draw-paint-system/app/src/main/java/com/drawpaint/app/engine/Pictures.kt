package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Berkas gambar milik benda halaman ([PageObject.image]). Id-nya adalah sidik isinya: foto yang sama di beberapa halaman
 * hanya dibaca sekali, dan isi satu id tidak pernah berubah. Aman dipanggil dari thread mana pun.
 */
object Pictures {
    class Size(val width: Int, val height: Int)

    /** Sisi terpanjang gambar yang disimpan: tetap tajam saat halaman di-zoom beberapa kali. */
    const val MAX_SIDE = 3000
    private const val KEPT_BYTES = 64L * 1024 * 1024
    private const val DECODED_BYTES = 48L * 1024 * 1024

    /** Untuk membaca gambar di luar thread GL. */
    private val readers = Executors.newFixedThreadPool(2) { r -> Thread(r, "gambar").apply { isDaemon = true } }
    fun later(job: () -> Unit) = readers.execute { runCatching(job) }

    private val files = ConcurrentHashMap<String, List<File>>()
    private val sizes = ConcurrentHashMap<String, Size>()

    /** Isi gambar yang belum tentu ada di penyimpanan: baru ditambahkan, atau berkasnya dihapus tapi masih bisa di-undo. */
    private val kept = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {}
    private var keptSize = 0L

    private val decoded = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {}
    private var decodedSize = 0L

    fun idOf(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).take(12).joinToString("") { "%02x".format(it) }

    /** Daftarkan isi gambar; hasilnya id untuk [PageObject.image]. */
    fun add(bytes: ByteArray): String = idOf(bytes).also { keep(it, bytes) }

    /** Gambar [id] ada di [file]. */
    fun know(id: String, file: File) {
        files.compute(id) { _, old -> (listOf(file) + old.orEmpty().filter { it != file }).take(4) }
    }

    fun bytes(id: String): ByteArray? {
        synchronized(kept) { kept[id] }?.let { return it }
        for (f in files[id].orEmpty()) runCatching { f.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        return null
    }

    fun has(id: String) = synchronized(kept) { kept.containsKey(id) } || files[id].orEmpty().any { it.exists() }

    /** Berkas [file] akan dihapus: isinya diingat dulu, karena bendanya masih bisa kembali lewat undo. */
    fun remember(id: String, file: File) {
        if (synchronized(kept) { kept.containsKey(id) }) return
        runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { keep(id, it) }
    }

    private fun keep(id: String, bytes: ByteArray) = synchronized(kept) {
        kept.put(id, bytes)?.let { keptSize -= it.size }
        keptSize += bytes.size
        // Yang belum tersimpan di berkas tidak pernah dibuang.
        val it = kept.entries.iterator()
        while (keptSize > KEPT_BYTES && it.hasNext()) {
            val e = it.next()
            if (e.key == id || files[e.key].orEmpty().none { f -> f.exists() }) continue
            keptSize -= e.value.size
            it.remove()
        }
    }

    fun size(id: String): Size? = sizes[id] ?: run {
        val b = bytes(id) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) null else Size(o.outWidth, o.outHeight).also { sizes[id] = it }
    }

    /** Pengecilan (pangkat dua) terbesar yang masih memberi paling sedikit [width] x [height] piksel. */
    fun sampleFor(size: Size, width: Float, height: Float): Int {
        var s = 1
        while (s < 64 && size.width / (s * 2) >= width && size.height / (s * 2) >= height) s *= 2
        return s
    }

    /** Gambar yang sudah dibaca dengan pengecilan [sample]; null = belum, panggil [read]. */
    fun ready(id: String, sample: Int): Bitmap? = synchronized(decoded) { decoded["$id/$sample"] }

    /** Baca gambar [id]. Memblokir; jangan di thread utama. Bitmap-nya dipakai bersama: jangan di-recycle. */
    fun read(id: String, sample: Int = 1): Bitmap? {
        ready(id, sample)?.let { return it }
        val b = bytes(id) ?: return null
        val o = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = runCatching { BitmapFactory.decodeByteArray(b, 0, b.size, o) }.getOrNull() ?: return null
        synchronized(decoded) {
            val key = "$id/$sample"
            decoded.put(key, bmp)?.let { decodedSize -= it.byteCount }
            decodedSize += bmp.byteCount
            val it = decoded.entries.iterator()
            while (decodedSize > DECODED_BYTES && it.hasNext()) {
                val e = it.next()
                if (e.key == key) continue
                decodedSize -= e.value.byteCount
                it.remove()
            }
        }
        return bmp
    }
}
