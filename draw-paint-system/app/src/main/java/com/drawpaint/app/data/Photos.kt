package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.drawpaint.app.engine.ImageLoader
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.Pictures
import java.io.ByteArrayOutputStream
import kotlin.math.min

/** Foto dari galeri, kamera, atau aplikasi lain menjadi benda halaman. Semua fungsi memblokir. */
object Photos {
    /**
     * Foto di [uri], tegak sesuai arah kameranya, selebar paling banyak [room] (lebar, tinggi; px dokumen). Null = tidak bisa
     * dibaca. Berkas aslinya tidak disalin mentah, jadi lokasi dan data kamera di dalamnya tidak ikut tersimpan.
     */
    fun read(context: Context, uri: Uri, room: FloatArray): PageObject? {
        val bmp = runCatching { ImageLoader.decode(context, uri, Pictures.MAX_SIDE).bitmap }.getOrNull() ?: return null
        val photo = runCatching { context.contentResolver.getType(uri) }.getOrNull().let { it == "image/jpeg" || it == "image/heic" || it == "image/heif" || it == "image/avif" }
        val s = min(1f, min(room[0] / bmp.width, room[1] / bmp.height))
        return of(bmp, bmp.width * s, bmp.height * s, photo).also { bmp.recycle() }
    }

    /** [bmp] sebagai benda berukuran [width] x [height] px dokumen. [photo] = boleh dipadatkan seperti foto kamera. */
    fun of(bmp: Bitmap, width: Float, height: Float, photo: Boolean = false): PageObject {
        val out = ByteArrayOutputStream()
        val solid = !bmp.hasAlpha() || solid(bmp)
        // Tangkapan layar dan gambar bergaris disimpan utuh supaya tulisannya tidak pecah.
        if (solid && (photo || bmp.width.toLong() * bmp.height > PNG_PIXELS)) bmp.compress(Bitmap.CompressFormat.JPEG, 93, out)
        else bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return PageObject(width.coerceAtLeast(1f), height.coerceAtLeast(1f), image = Pictures.add(out.toByteArray()))
    }

    /** Gambar utuh milik [o] untuk disunting; bagian yang sedang tampil ada di [PageObject.crop]. */
    fun whole(o: PageObject): Bitmap? {
        val id = o.image ?: return null
        return Pictures.size(id)?.let { Pictures.read(id, Pictures.sampleFor(it, 1400f, 1400f)) }
    }

    private const val PNG_PIXELS = 5_000_000L

    private fun solid(bmp: Bitmap): Boolean {
        val row = IntArray(bmp.width)
        for (y in 0 until bmp.height) {
            bmp.getPixels(row, 0, bmp.width, 0, y, bmp.width, 1)
            if (row.any { it ushr 24 != 255 }) return false
        }
        return true
    }
}
