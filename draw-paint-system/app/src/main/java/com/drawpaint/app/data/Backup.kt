package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** FL-08: cadangan semua karya ke satu file zip, dan pemulihan dari zip. */
object Backup {
    private const val PREFIX = "DrawPaintBackup/"

    fun fileName() = "DrawPaint-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date()) + ".zip"

    /** Tulis karya ([ids] null = semua) ke zip. Timelapse tidak ikut supaya ukuran kecil. */
    fun write(store: ArtworkStore, out: OutputStream, ids: List<String>? = null) {
        ZipOutputStream(out.buffered(1 shl 16)).use { zip ->
            zip.putNextEntry(ZipEntry(PREFIX + "backup.txt"))
            zip.write("DrawPaint backup v1\n".toByteArray())
            zip.closeEntry()
            val dirs = store.root.listFiles().orEmpty().filter { it.isDirectory && (ids == null || it.name in ids) }
            for (d in dirs) {
                d.walkTopDown().filter { it.isFile && !it.path.contains("${File.separator}timelapse${File.separator}") && !it.name.endsWith(".tmp") }
                    .forEach { f ->
                        val rel = d.name + "/" + f.relativeTo(d).path.replace(File.separatorChar, '/')
                        zip.putNextEntry(ZipEntry(PREFIX + rel))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
        }
    }

    /** Pulihkan karya dari zip. Karya dengan id yang sudah ada diberi id baru. Kembalikan jumlah karya. */
    fun restore(store: ArtworkStore, input: InputStream): Int {
        val idMap = HashMap<String, String>()
        ZipInputStream(input.buffered(1 shl 16)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || !e.name.startsWith(PREFIX)) continue
                val rel = e.name.removePrefix(PREFIX)
                val slash = rel.indexOf('/')
                if (slash <= 0 || rel.contains("..")) continue
                val oldId = rel.substring(0, slash)
                val newId = idMap.getOrPut(oldId) { if (store.exists(oldId)) UUID.randomUUID().toString() else oldId }
                val target = File(store.dir(newId), rel.substring(slash + 1))
                if (!target.canonicalPath.startsWith(store.root.canonicalPath)) continue
                target.parentFile?.mkdirs()
                target.outputStream().use { zip.copyTo(it) }
            }
        }
        return idMap.values.count { store.exists(it) }
    }

    /** Cadangan harian otomatis ke folder pilihan atau ke satu file (misal di Google Drive). */
    fun schedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(WORK); return }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Tulis cadangan ke folder [tree]. Cadangan lama disisakan 7 file. */
    fun writeToTree(context: Context, tree: Uri) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(resolver, parent, "application/zip", fileName())
            ?: error(tr("Tidak bisa membuat file di folder cadangan"))
        resolver.openOutputStream(doc)?.use { write(ArtworkStore(context), it) } ?: error(tr("Folder cadangan tidak bisa ditulis"))
        // Bersihkan cadangan lama.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val old = ArrayList<Pair<String, String>>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith("DrawPaint-backup-") && name.endsWith(".zip")) old.add(c.getString(0) to name)
            }
        }
        old.sortedByDescending { it.second }.drop(7).forEach { (docId, _) ->
            quietly { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId)) }
        }
    }

    /**
     * Tulis cadangan ke satu file pilihan (dibuat lewat "Simpan ke…", misal di Google Drive), menimpa isi lama.
     * Zip dibuat dulu di cache supaya file tujuan tidak setengah jadi kalau penulisan gagal di tengah jalan.
     */
    fun writeToFile(context: Context, file: Uri) {
        val tmp = java.io.File(context.cacheDir, "backup-${System.currentTimeMillis()}.zip")
        try {
            tmp.outputStream().use { write(ArtworkStore(context), it) }
            val out = context.contentResolver.openOutputStream(file, "wt") ?: error(tr("File cadangan tidak bisa ditulis"))
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        } finally {
            tmp.delete()
        }
    }

    /** Nama tampilan file/folder cadangan untuk pengaturan. */
    fun label(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: Uri.decode(uri.lastPathSegment.orEmpty()).substringAfter(':')

    /** Cadangkan ke semua tujuan yang dipilih. */
    fun writeAll(context: Context) {
        val s = AppSettings(context)
        val file = s.backupFile; val tree = s.backupTree
        if (file == null && tree == null) error(tr("Pilih dulu tujuan cadangan"))
        file?.let { writeToFile(context, Uri.parse(it)) }
        tree?.let { writeToTree(context, Uri.parse(it)) }
    }

    private const val WORK = "daily_backup"
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = AppSettings(applicationContext)
        if (s.backupTree == null && s.backupFile == null) return Result.success()
        return runCatching { Backup.writeAll(applicationContext) }
            .fold({ Result.success() }, { if (runAttemptCount < 3) Result.retry() else Result.failure() })
    }
}
