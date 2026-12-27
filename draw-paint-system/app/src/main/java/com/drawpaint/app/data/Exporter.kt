package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import android.graphics.Canvas
import android.graphics.Color
import java.io.OutputStream

/** FL-04 ekspor PNG, FL-09 share, IM-01 foto dari kamera. Fungsi berkas dipanggil dari Dispatchers.IO. */
object Exporter {
    private fun authority(context: Context) = "${context.packageName}.files"

    /** Salin berkas gambar [file] ke galeri (Pictures/Prima-Notes). Tidak butuh izin di Android 10+. */
    fun imageToGallery(context: Context, file: File, mime: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Prima-Notes")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(uri, null, null); throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    fun encode(bitmap: Bitmap, jpeg: Boolean, quality: Int, out: OutputStream) {
        if (jpeg) flattenWhite(bitmap).let { it.compress(Bitmap.CompressFormat.JPEG, quality, out); it.recycle() }
        else bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    }

    private fun flattenWhite(bmp: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
        return out
    }

    /** UX-05: video timelapse ke Movies/Prima-Notes. */
    fun saveVideo(context: Context, file: File, name: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safe(name)}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Prima-Notes")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    /** File di cache/exports untuk dibagikan. */
    fun exportFile(context: Context, name: String, ext: String): File =
        File(File(context.cacheDir, "exports").apply { mkdirs() }, "${safe(name)}.$ext")

    /** Buang berkas ekspor kemarin dan sebelumnya. */
    fun tidy(context: Context) {
        val old = System.currentTimeMillis() - 24 * 3600_000L
        File(context.cacheDir, "exports").listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
    }

    fun shareFiles(context: Context, files: List<File>, mime: String): Intent {
        if (files.size == 1) return shareFile(context, files[0], mime)
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority(context), it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, tr("Bagikan"))
    }

    fun shareFile(context: Context, file: File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, tr("Bagikan"))
    }

    /** Uri tujuan untuk ActivityResultContracts.TakePicture. */
    fun cameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "foto_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    fun crashShareIntent(report: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, tr("Laporan crash Prima-Notes"))
            putExtra(Intent.EXTRA_TEXT, report)
        }
        return Intent.createChooser(send, tr("Kirim laporan crash"))
    }

    /** Nama berkas dari judul: huruf bahasa apa pun tetap, hanya tanda yang dilarang di nama berkas yang diganti. */
    fun safe(name: String) = name.replace(Regex("[^\\p{L}\\p{M}\\p{N} _.,()&+'-]"), "_").trim(' ', '.').take(100).ifEmpty { "Prima-Notes" }
}
