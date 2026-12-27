package com.drawpaint.app.data.cloud

import android.content.Context
import android.net.Uri
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.text
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

class DocImportException(message: String, val needsAccount: Boolean = false) : IOException(message)

/**
 * PowerPoint dan Word untuk diimpor seperti PDF. Android tidak bisa membuka format itu dengan tata letak aslinya, jadi
 * dokumennya diubah ke PDF oleh server lalu langsung dihapus dari sana.
 */
object DocImport {
    private const val PDF = "application/pdf"
    private val OFFICE = mapOf(
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/msword" to "doc",
        "application/vnd.oasis.opendocument.presentation" to "odp",
        "application/vnd.oasis.opendocument.text" to "odt",
    )
    /** Untuk pemilih file. Sebagian aplikasi menandai dokumen kiriman sebagai octet-stream. */
    val MIME: Array<String> = (listOf(PDF) + OFFICE.keys + "application/octet-stream").toTypedArray()

    private const val PIECE = 4 * 1024 * 1024
    private const val TRIES = 4
    private const val MAX_WAIT_MS = 15 * 60_000L

    /** Ekstensi dokumen Office, atau null bila bukan (PDF dan lainnya). Nama file lebih dipercaya daripada [mime]. */
    fun extension(name: String?, mime: String?): String? {
        val ext = name.orEmpty().substringAfterLast('.', "").lowercase()
        if (ext in OFFICE.values) return ext
        if (ext == "pdf") return null
        return OFFICE[mime?.substringBefore(';')?.trim()?.lowercase()]
    }

    /** PDF yang siap dibaca [PdfImport]; [close] menghapus file sementaranya. */
    class Source(val uri: Uri, val name: String, private val tmp: File?) : Closeable {
        override fun close() { tmp?.delete() }
    }

    /** [uri] apa adanya bila sudah PDF; dokumen Office diubah dulu oleh server. [say] = pesan kemajuan. */
    suspend fun open(context: Context, cloud: Cloud?, uri: Uri, say: (String) -> Unit): Source = withContext(Dispatchers.IO) {
        val file = PdfImport.displayName(context, uri)
        val name = file?.substringBeforeLast('.')?.ifBlank { null } ?: tr("Dokumen")
        val ext = extension(file, context.contentResolver.getType(uri)) ?: return@withContext Source(uri, name, null)
        if (cloud == null || !cloud.account.signedIn) throw DocImportException(
            tr("Masuk dulu untuk mengimpor PowerPoint atau Word, karena diubah ke PDF di server. Tanpa akun, simpan dokumennya sebagai PDF lalu impor PDF-nya."), needsAccount = true)
        val id = UUID.randomUUID().toString()
        val src = File(context.cacheDir, "doc_$id.$ext")
        val pdf = File(context.cacheDir, "doc_$id.pdf")
        try {
            say(tr("Membaca dokumen…"))
            val input = context.contentResolver.openInputStream(uri) ?: throw DocImportException(tr("Dokumen tidak bisa dibuka"))
            input.use { i -> src.outputStream().use { i.copyTo(it) } }
            convert(cloud.api, src, ext, pdf, say)
            Source(Uri.fromFile(pdf), name, pdf)
        } catch (e: Throwable) {
            pdf.delete()
            throw e
        } finally {
            src.delete()
        }
    }

    /** Kirim [src] ke server, tunggu, dan simpan hasilnya di [dest]. Dokumennya selalu dihapus dari server setelahnya. */
    suspend fun convert(api: CloudApi, src: File, ext: String, dest: File, say: (String) -> Unit) {
        val asPdf = tr("Simpan dokumennya sebagai PDF, lalu impor PDF-nya.")
        val limits = api.get("/api/v1/config").optJSONObject("convert")
            ?: throw DocImportException(tr("Server belum bisa mengubah PowerPoint dan Word.") + " " + asPdf)
        val size = src.length()
        if (size == 0L) throw DocImportException(tr("Dokumen ini kosong"))
        if (size > limits.getLong("max_mb") * 1024 * 1024)
            throw DocImportException(tr("Dokumen terlalu besar, maksimal %1\$s MB.", limits.getLong("max_mb")) + " " + asPdf)

        val id = api.post("/api/v1/conversions", JSONObject().put("extension", ext).put("size", size)).getString("id")
        val path = "/api/v1/conversions/$id"
        try {
            var status = upload(api, path, src, size, say)
            val until = System.currentTimeMillis() + MAX_WAIT_MS
            while (true) {
                when (status.getString("status")) {
                    "done" -> break
                    "failed" -> throw DocImportException(status.text("error").ifEmpty { tr("Dokumen ini tidak bisa diubah ke PDF.") + " " + asPdf })
                }
                if (System.currentTimeMillis() > until) throw DocImportException(tr("Server terlalu lama mengubah dokumen ini. Coba lagi nanti."))
                val ahead = status.optInt("ahead")
                say(if (ahead > 0) tr("Menunggu giliran… %1\$s dokumen di depan", ahead) else tr("Mengubah dokumen ke PDF…"))
                delay(1500)
                status = retrying { api.get(path) }
            }
            say(tr("Mengunduh hasilnya…"))
            retrying { api.download("$path/pdf", dest) }
        } finally {
            withContext(NonCancellable) { runCatching { api.delete(path) } } // gagal: server membersihkannya sendiri
        }
    }

    private suspend fun upload(api: CloudApi, path: String, src: File, size: Long, say: (String) -> Unit): JSONObject {
        var sent = 0L
        RandomAccessFile(src, "r").use { raf ->
            while (true) {
                currentCoroutineContext().ensureActive()
                say(tr("Mengirim dokumen… %1\$s%%", sent * 100 / size))
                val piece = ByteArray(minOf(PIECE.toLong(), size - sent).toInt())
                raf.seek(sent); raf.readFully(piece)
                val res = retrying { api.putBytes("$path/content?offset=$sent", piece) }
                val received = res.getLong("received")
                // Server mengulang dari posisi yang sama tanpa henti = ada yang salah.
                if (received <= sent && res.getString("status") == "uploading") throw DocImportException(tr("Dokumen gagal dikirim. Coba lagi."))
                sent = received
                if (sent >= size) return res
            }
        }
    }

    /** Sinyal putus sebentar tidak membatalkan impor; potongan yang diulang dikenali server. */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        var wait = 1000L
        repeat(TRIES - 1) {
            try { return block() } catch (e: CancellationException) { throw e } catch (e: ApiException) {
                if (e.status != 409 && e.status < 500) throw e
            } catch (_: IOException) { /* coba lagi */ }
            delay(wait); wait *= 2
        }
        return block()
    }
}
