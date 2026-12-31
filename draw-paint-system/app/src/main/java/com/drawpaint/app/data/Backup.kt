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
import android.provider.OpenableColumns
import org.json.JSONObject

/** FL-08: cadangan semua karya ke satu file zip, dan pemulihan dari zip. */
object Backup {
    private const val PREFIX = "DrawPaintBackup/"

    private const val NAME = "Prima-Notes-backup-"
    /** Awalan nama file sebelum aplikasi berganti nama; cadangan lama di folder yang sama tetap ikut dibersihkan. */
    private const val OLD_NAME = "DrawPaint-backup-"

    fun fileName() = NAME + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date()) + ".zip"

    /** Tanggal di nama file cadangan, atau null bila [name] bukan buatan aplikasi ini. */
    private fun stampOf(name: String): String? =
        listOf(NAME, OLD_NAME).firstOrNull { name.startsWith(it) && name.endsWith(".zip") }?.let { name.removePrefix(it) }

    /** File yang boleh dihapus: semua selain [keep] cadangan terbaru, menurut tanggal di namanya. */
    internal fun outdated(files: List<Pair<String, String>>, keep: Int = 7): List<Pair<String, String>> =
        files.mapNotNull { f -> stampOf(f.second)?.let { it to f } }.sortedByDescending { it.first }.drop(keep).map { it.second }

    /** Tulis karya ([ids] null = semua) ke zip. Timelapse tidak ikut supaya ukuran kecil. */
    fun write(store: ArtworkStore, out: OutputStream, ids: List<String>? = null) {
        zip(store, out, ids, folders = ids == null, skip = emptySet())
    }

    /**
     * Satu buku (atau sketsa bila [nb] null) untuk dibagikan sebagai berkas. Kaitan ke akun dan buku bersama tidak ikut:
     * penerimanya mendapat salinan yang berdiri sendiri.
     */
    fun writeItem(store: ArtworkStore, out: OutputStream, nb: Notebook?, pages: List<String>) =
        zip(store, out, listOfNotNull(nb?.id) + pages + PdfSource.foldersOf(store, pages), folders = false, skip = LINKS + "versions")

    /** Berkas ini buatan [write] atau [writeItem]. */
    fun isBackup(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)!!.use { ZipInputStream(it).nextEntry?.name?.startsWith(PREFIX) == true }
    }.getOrDefault(false)

    private fun zip(store: ArtworkStore, out: OutputStream, ids: List<String>?, folders: Boolean, skip: Set<String>) {
        ZipOutputStream(out.buffered(1 shl 16)).use { zip ->
            zip.putNextEntry(ZipEntry(PREFIX + "backup.txt"))
            zip.write("DrawPaint backup v1\n".toByteArray())
            zip.closeEntry()
            val dirs = store.root.listFiles().orEmpty().filter { it.isDirectory && (ids == null || it.name in ids) }
            for (d in dirs) {
                d.walkTopDown().onEnter { it.name !in skip && !it.name.endsWith(".tmp") && !File(it, ArtworkStore.AUTO).exists() }.filter { it.isFile && it.name !in skip && !it.path.contains("${File.separator}timelapse${File.separator}") && !it.name.endsWith(".tmp") }
                    .forEach { f ->
                        val rel = d.name + "/" + f.relativeTo(d).path.replace(File.separatorChar, '/')
                        zip.putNextEntry(ZipEntry(PREFIX + rel))
                        if (skip.isNotEmpty() && f.name == "notebook.json") zip.write(impersonal(f.readText()).toByteArray())
                        else f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
            // Folder kosong tidak tercatat di buku mana pun.
            if (folders) FolderStore(store).text()?.let {
                zip.putNextEntry(ZipEntry(PREFIX + FolderStore.FILE)); zip.write(it.toByteArray()); zip.closeEntry()
            }
        }
    }

    /**
     * Pulihkan karya dari zip. Karya dengan id yang sudah ada diberi id baru, beserta semua rujukan ke id itu; kaitan ke buku
     * di cloud tetap milik yang lama. Template, stiker, dan PDF asli yang sudah ada tidak digandakan. Kembalikan jumlah buku
     * dan sketsa.
     */
    fun restore(store: ArtworkStore, input: InputStream): Int {
        val idMap = HashMap<String, String>()
        val kept = HashSet<String>()
        ZipInputStream(input.buffered(1 shl 16)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || !e.name.startsWith(PREFIX)) continue
                val rel = e.name.removePrefix(PREFIX)
                if (rel == FolderStore.FILE) { val text = zip.readBytes().decodeToString(); quietly { FolderStore(store).merge(text) }; continue }
                val slash = rel.indexOf('/')
                if (slash <= 0 || rel.contains("..")) continue
                val oldId = rel.substring(0, slash)
                if (SHARED.any(oldId::startsWith)) { if (oldId !in kept && File(store.root, oldId).exists()) { zip.closeEntry(); continue }; kept.add(oldId) }
                val newId = idMap.getOrPut(oldId) { if (File(store.root, oldId).exists()) freshId(oldId) else oldId }
                val target = File(store.dir(newId), rel.substring(slash + 1))
                if (!target.canonicalPath.startsWith(store.root.canonicalPath)) continue
                target.parentFile?.mkdirs()
                target.outputStream().use { zip.copyTo(it) }
            }
        }
        val moved = idMap.filter { (old, new) -> old != new }
        for ((old, new) in idMap) relink(store.dir(new), moved, copy = old != new)
        return idMap.values.count { id -> val d = store.dir(id); SHARED.none(id::startsWith) && (File(d, "notebook.json").exists() || store.exists(id) && !File(d, ArtworkStore.PAGE_MARK).exists()) }
    }

    /** Ganti id lama di berkas teks [dir] dengan id barunya. */
    internal fun relink(dir: File, moved: Map<String, String>, copy: Boolean) {
        if (copy) LINKS.forEach { File(dir, it).delete() }
        if (moved.isEmpty()) return
        val files = dir.listFiles().orEmpty().filter { it.isFile && (it.extension == "json" || it.name == ArtworkStore.PAGE_MARK) } +
            File(dir, "audio").listFiles().orEmpty().filter { it.isFile && it.extension in setOf("json", "marks") }
        for (f in files) {
            val text = f.readText()
            val fresh = ID.replace(text) { moved[it.value] ?: it.value }
            if (fresh != text) f.writeText(fresh)
        }
    }

    /** Catatan pribadi pemiliknya (jadwal, tanggal penting, folder, kunci) tidak ikut ke buku yang dibagikan. */
    internal fun impersonal(notebook: String): String =
        JSONObject(notebook).apply { listOf("schedule", "exams", "folder", "tags", "favorite", "locked").forEach { remove(it) } }.toString()

    /** Id baru dengan awalan yang sama: awalan "nb_" yang membedakan buku dari halaman. */
    internal fun freshId(old: String) = old.substringBeforeLast('_', "").let { if (it.isEmpty()) "" else it + "_" } + UUID.randomUUID()

    private val ID = Regex("(?:[a-z]+_)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    /** Berkas yang mengaitkan buku dan halaman ke salinannya di server. */
    private val LINKS = setOf("cloud.json", "sync_base.zip", "remote_ops.jsonl")
    /** Awalan folder yang isinya dipakai bersama banyak karya. */
    private val SHARED = listOf("tpl_", "elm_", "sig_", "pdf_")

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
        val files = ArrayList<Pair<String, String>>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                files.add(c.getString(0) to (c.getString(1) ?: continue))
            }
        }
        outdated(files).forEach { (docId, _) ->
            quietly { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId)) }
        }
    }

    /**
     * Tulis cadangan ke satu file pilihan (dibuat lewat "Simpan ke…", misal di Google Drive), menimpa isi lama.
     * Zip dibuat dulu di cache supaya file tujuan tidak setengah jadi kalau penulisan gagal di tengah jalan.
     */
    fun writeToFile(context: Context, file: Uri) {
        val tmp = File(context.cacheDir, "backup-${System.currentTimeMillis()}.zip")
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
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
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
        s.backupAt = System.currentTimeMillis()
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
