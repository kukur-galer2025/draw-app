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
import java.io.FileOutputStream

/** FL-04 ekspor PNG, FL-09 share, IM-01 foto dari kamera. Fungsi berkas dipanggil dari Dispatchers.IO. */
object Exporter {
    private fun authority(context: Context) = "${context.packageName}.files"

    /** Simpan ke galeri (Pictures/DrawPaint). Tidak butuh izin di Android 10+. */
    fun saveToGallery(context: Context, bitmap: Bitmap, name: String, jpeg: Boolean = false): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${safe(name)}.${if (jpeg) "jpg" else "png"}")
            put(MediaStore.Images.Media.MIME_TYPE, if (jpeg) "image/jpeg" else "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DrawPaint")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use {
            if (jpeg) flattenWhite(bitmap).compress(Bitmap.CompressFormat.JPEG, 95, it)
            else bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    private fun flattenWhite(bmp: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
        return out
    }

    /** UX-05: video timelapse ke Movies/DrawPaint. */
    fun saveVideo(context: Context, file: File, name: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safe(name)}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DrawPaint")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    /** File di cache/exports untuk dibagikan. */
    fun exportFile(context: Context, name: String, ext: String): File =
        File(File(context.cacheDir, "exports").apply { mkdirs() }, "${safe(name)}.$ext")

    fun shareFile(context: Context, file: File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, tr("Bagikan"))
    }

    /** Tulis PNG ke cache lalu kembalikan intent share. */
    fun shareIntent(context: Context, bitmap: Bitmap, name: String): Intent {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "${safe(name)}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, tr("Bagikan karya"))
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
            putExtra(Intent.EXTRA_SUBJECT, tr("Laporan crash Draw Paint"))
            putExtra(Intent.EXTRA_TEXT, report)
        }
        return Intent.createChooser(send, tr("Kirim laporan crash"))
    }

    fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "karya" }
}
