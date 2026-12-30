package com.drawpaint.app.data

import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.InkFlip
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.LayerLook
import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.THUMB_SIDE
import com.drawpaint.app.engine.shrunkTo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentHashMap

// ================================================================ buku catatan (NT-02)

data class Recording(val id: String, val label: String, val startedAt: Long, val durationMs: Long) {
    companion object {
        /** Sama dengan batas judul rekaman di server. */
        const val MAX_LABEL = 120

        /**
         * Nama yang dipakai bila di server berbeda: yang berubah sejak [base] (nama terakhir yang sama di keduanya) menang,
         * dan milik server bila dua-duanya berubah. Kedua = harus dikirim ke server.
         */
        fun mergeLabel(local: String, remote: String, base: String?): Pair<String, Boolean> =
            if (local == remote || remote.isBlank()) local to false else if (base != null && remote == base) local to true else remote to false
    }
}

/** Satu goresan yang ditulis saat rekaman berjalan (NT-09): untuk memutar rekaman dari tulisan. */
data class AudioMark(val recordingId: String, val timeMs: Long, val pageId: String, val l: Float, val t: Float, val r: Float, val b: Float) {
    fun contains(x: Float, y: Float, pad: Float) = x >= l - pad && x <= r + pad && y >= t - pad && y <= b + pad
}

data class Notebook(
    val id: String,
    val name: String,
    val paper: PaperSpec,
    val pages: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val recordings: List<Recording> = emptyList(),
    /** Rak buku milik pengguna ini; ikut sinkron ke perangkatnya yang lain lewat cloud. Kosong = tanpa folder. */
    val folder: String = "",
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    /** Daftar isi: halaman yang ditandai beserta judulnya. Di buku bersama, dipakai semua anggota. */
    val outline: List<OutlineEntry> = emptyList(),
    /** Tautan antarhalaman (ikut daftar isi saat sinkron). */
    val links: List<PageLink> = emptyList(),
    /** Halaman berpita penanda, tanpa judul (ikut daftar isi saat sinkron). */
    val bookmarks: List<String> = emptyList(),
    /** Waktu rak / daftar isi terakhir diubah (ms), untuk memilih versi terbaru saat sinkron. 0 = belum pernah. */
    val shelfUpdatedAt: Long = 0,
    val outlineUpdatedAt: Long = 0,
    /** Dikunci dengan kunci layar perangkat. Hanya di perangkat ini (tidak ikut sinkron). */
    val locked: Boolean = false,
    /** Jadwal mingguan untuk pengingat. Hanya di perangkat ini. */
    val schedule: List<ClassSlot> = emptyList(),
    /** Tanggal ujian untuk hitung mundur dan pengingat (ikut sinkron, lihat StudySync). */
    val exams: List<Exam> = emptyList(),
    /** Template kertas buatan sendiri untuk halaman baru ([PageTemplate.id]); kosong = pola kertas buku. */
    val template: String = "",
    /** Sampul pilihan pengguna ([Cover.code]); kosong = ditentukan dari judul. Ikut rak saat sinkron. */
    val cover: String = "",
    /** Asal buku: [SOURCE_DOC] untuk PDF, PowerPoint, Word, atau hasil pindai; kosong = buku tulis. */
    val source: String = "",
) {
    val isDocument get() = source == SOURCE_DOC
    /** Papan tulis: ruang bebas, bukan buku berhalaman. */
    val isBoard get() = !isDocument && paper.size.open

    companion object { const val SOURCE_DOC = "doc" }
}

/** Disimpan di dalam folder karya (artworks/nb_<id>/) supaya ikut cadangan. */
class NotebookStore(private val store: ArtworkStore) {
    private fun dir(id: String) = File(store.root, id)
    private fun file(id: String) = File(dir(id), FILE)

    /** Selotip penutup buku ini (ikut sinkron ke perangkat lain di akun yang sama). */
    fun tapesFile(id: String) = File(dir(id), "tapes.json")

    /** Kartu hafalan buku ini beserta jadwal ulangnya (ikut sinkron, lihat StudySync). */
    fun cardsFile(id: String) = File(dir(id), "cards.json")

    /** Pengingat dari tulisan di buku ini (ikut sinkron, lihat StudySync). */
    fun remindersFile(id: String) = File(dir(id), "reminders.json")

    /** Tanda tanya di buku ini yang sudah jelas (ikut sinkron, lihat [Questions]). */
    fun clearedFile(id: String) = File(dir(id), "cleared.json")

    fun list(): List<Notebook> = store.root.listFiles().orEmpty()
        .filter { File(it, FILE).exists() }
        .mapNotNull { runCatching { load(it.name) }.getOrNull() }
        .sortedByDescending { it.updatedAt }

    fun load(id: String): Notebook {
        val o = JSONObject(file(id).readText())
        val pages = o.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) } }.filter { store.exists(it) }
        val recs = o.optJSONArray("recordings")?.let { a ->
            (0 until a.length()).map { i ->
                val r = a.getJSONObject(i)
                Recording(r.getString("id"), r.optString("label", tr("Rekaman")), r.optLong("startedAt"), r.optLong("durationMs"))
            }
        } ?: emptyList()
        val tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val outline = o.optJSONArray("outline")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                OutlineEntry(e.optString("page"), e.optString("title"), e.optInt("level", 0))
            }
        }.orEmpty().filter { it.pageId in pages }
        val links = o.optJSONArray("links")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { linkFromJson(it) } }
        }.orEmpty().filter { it.pageId in pages && it.target in pages }
        val bookmarks = o.optJSONArray("bookmarks")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it in pages }
        return Notebook(id, o.optString("name", tr("Catatan")), PaperSpec.fromJson(o.optJSONObject("paper")), pages,
            o.optLong("createdAt"), o.optLong("updatedAt"), recs,
            folder = o.optString("folder", ""), tags = tags, favorite = o.optBoolean("favorite"), outline = outline, links = links, bookmarks = bookmarks,
            shelfUpdatedAt = o.optLong("shelfUpdatedAt"), outlineUpdatedAt = o.optLong("outlineUpdatedAt"),
            locked = o.optBoolean("locked"), schedule = ClassSchedule.fromJson(o.optJSONArray("schedule")),
            exams = Exams.fromJson(o.optJSONArray("exams")), template = o.optString("template", ""),
            cover = o.optString("cover", ""),
            // Buku lama belum mencatat asalnya: dokumen dikenali dari teks PDF di halaman pertamanya.
            source = if (o.has("source")) o.getString("source") else if (pages.firstOrNull()?.let { PdfText.exists(store.dir(it)) } == true) Notebook.SOURCE_DOC else "")
    }

    /**
     * [touch] = false untuk perubahan rak (favorit, folder, tag) agar urutan "terbaru" tidak berubah.
     * Tanggal ujian hanya berubah lewat [updateLocal]: salinan [nb] yang sudah lama (editor) tidak menimpanya.
     * Menulis [nb] apa adanya: untuk buku baru. Perubahan pada buku yang sudah ada lewat [commit].
     */
    fun save(nb: Notebook, touch: Boolean = true) = write(nb, touch, keepExams = true)

    /**
     * Simpan perubahan yang membuat [from] menjadi [to], dan kembalikan keadaan buku sesudahnya. Perubahan yang sementara itu
     * disimpan pihak lain (sinkron, rekaman, sentuhan sebelumnya) tetap ada, lihat [NotebookMerge].
     */
    fun commit(from: Notebook, to: Notebook, touch: Boolean = true): Notebook = synchronized(LOCK) {
        val now = if (file(to.id).exists()) runCatching { load(to.id) }.getOrNull() else null
        val next = if (now == null) to else NotebookMerge.rebase(from.copy(exams = now.exams), to.copy(exams = now.exams), now)
        save(next, touch)
        next
    }

    /**
     * Durasi rekaman yang dihentikan saat bukunya tertutup (misalnya dari notifikasi), dibaca dari berkas audionya.
     * [running] = rekaman yang masih berjalan. Memblokir.
     */
    fun missingDurations(nb: Notebook, running: String?): Map<String, Long> = nb.recordings.filter { it.durationMs <= 0 && it.id != running }
        .mapNotNull { r -> audioDurationMs(audioFile(nb, r.id)).takeIf { it > 0 }?.let { r.id to it } }.toMap()

    /** Keadaan terakhir yang disimpan selama aplikasi berjalan; null = belum ada yang disimpan. */
    fun latest(id: String): Notebook? = LATEST[id]

    private fun write(nb: Notebook, touch: Boolean, keepExams: Boolean): Unit = synchronized(LOCK) {
        val exams = if (!keepExams || !file(nb.id).exists()) nb.exams
            else runCatching { Exams.fromJson(JSONObject(file(nb.id).readText()).optJSONArray("exams")) }.getOrDefault(nb.exams)
        val o = JSONObject().put("name", nb.name).put("paper", nb.paper.toJson())
            .put("pages", JSONArray(nb.pages)).put("createdAt", nb.createdAt)
            .put("updatedAt", if (touch) System.currentTimeMillis() else nb.updatedAt)
            .put("recordings", JSONArray().apply {
                nb.recordings.forEach { put(JSONObject().put("id", it.id).put("label", it.label).put("startedAt", it.startedAt).put("durationMs", it.durationMs)) }
            })
            .put("folder", nb.folder).put("tags", JSONArray(nb.tags)).put("favorite", nb.favorite)
            .put("shelfUpdatedAt", nb.shelfUpdatedAt).put("outlineUpdatedAt", nb.outlineUpdatedAt)
            .put("locked", nb.locked).put("schedule", ClassSchedule.toJson(nb.schedule))
            .put("exams", Exams.toJson(exams)).put("template", nb.template).put("cover", nb.cover).put("source", nb.source)
            .put("outline", JSONArray().apply {
                nb.outline.filter { it.pageId in nb.pages }.forEach { put(JSONObject().put("page", it.pageId).put("title", it.title).put("level", it.level)) }
            })
            .put("links", JSONArray().apply {
                nb.links.filter { it.pageId in nb.pages && it.target in nb.pages }.forEach { put(linkJson(it, it.pageId, it.target)) }
            })
            .put("bookmarks", JSONArray(nb.bookmarks.filter { it in nb.pages }))
        dir(nb.id).mkdirs()
        val tmp = File(dir(nb.id), "$FILE.tmp")
        tmp.writeText(o.toString())
        val target = file(nb.id)
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        LATEST[nb.id] = nb.copy(exams = exams)
    }

    /** Buku tanpa halaman dan belum disimpan; pemanggil mengisi halamannya lalu memanggil [save]. */
    fun createEmpty(name: String, paper: PaperSpec): Notebook {
        val id = "nb_" + UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dir(id).mkdirs()
        return Notebook(id, name, paper, emptyList(), now, now)
    }

    /**
     * [template] = id template buatan sendiri untuk halaman pertama dan halaman berikutnya (kosong = pola kertas). [plan] = isi
     * awal papan tulisnya.
     */
    fun create(name: String, paper: PaperSpec, template: String = "", plan: BoardPlan? = null): Notebook {
        val nb = createEmpty(name, paper).copy(template = template)
        val first = templatePage(nb, template, 1) ?: newPage(nb, paper, 1)
        if (plan != null) BoardFill.plan(store, first, plan, paper)
        return nb.copy(pages = listOf(first)).also(::save)
    }

    /** Halaman baru memakai template buatan sendiri; null kalau templatenya tidak ada lagi. */
    private fun templatePage(nb: Notebook, template: String, number: Int): String? {
        if (template.isEmpty()) return null
        val bmp = PageTemplates(store).render(template, nb.paper) ?: return null
        val id = try { PdfImport.pageFromBitmap(store, nb, bmp, number, nb.paper.color) } finally { bmp.recycle() }
        PagePaper.note(store.dir(id), PagePaper.Used(nb.paper, template = template))
        return id
    }

    /** Halaman = karya dengan layer Kertas (terkunci), Stabilo, dan Tinta. */
    fun newPage(nb: Notebook, paper: PaperSpec, number: Int): String {
        val w = paper.widthPx; val h = paper.heightPx
        val layers = ArrayList<ImportedLayer>()
        val month = calendarMonth(nb, paper, number)
        val pattern = paper.renderPattern(month)
        pattern?.let { layers.add(ImportedLayer(PAPER_LAYER, bitmapBytes(it), locked = true)) }
        layers.addAll(writingLayers(w, h, blackPaper = paper.color.dark))
        val pageId = store.createFromLayers(tr("%1\$s – hal. %2\$s", nb.name, number), w, h, layers, background = paper.color.argb)
        File(store.dir(pageId), ArtworkStore.PAGE_MARK).writeText(nb.id)
        if (pattern != null) PagePaper.note(store.dir(pageId), PagePaper.Used(paper, month))
        // Langsung ada, supaya rak dan panel halaman tidak menampilkan kertas kosong sampai halamannya dibuka.
        runCatching { store.writeThumb(pageId, paper.thumbnail(pattern)) }
        pattern?.recycle()
        return pageId
    }

    /**
     * Ganti kertas halaman yang tidak sedang terbuka di editor menjadi [to] seukuran halamannya sendiri; tulisannya tetap.
     * [book] = kertas bukunya, [adapt] = warna tulisan ikut disesuaikan kalau kertasnya berganti gelap-terang. Kertas dari PDF
     * atau berupa gambar hanya diganti kalau [pictures]; hasilnya false kalau dibiarkan.
     */
    fun changePaper(pageId: String, book: PaperSpec, to: PagePaper.Used, adapt: Boolean, pictures: Boolean = false): Boolean {
        val now = (PagePaper.sheet(store, pageId, book) as? PagePaper.Sheet.Drawn)?.used?.paper
        if (now == null && !pictures) return false
        val old = now ?: PagePaper.blank(store, pageId, book)
        val next = to.copy(paper = to.paper.onSheet(old))
        val meta = store.meta(pageId)
        val image = next.image(store, meta.width, meta.height)
        try {
            if (now == null) replacing(store, pageId, next)
            store.repaint(pageId, PAPER_LAYER, image, next.paper.color.argb, looksOn(next.paper.color), if (adapt) old.color.flipTo(next.paper.color) else null)
        } finally {
            image?.recycle()
        }
        if (now != null) store.writing(pageId) { PagePaper.note(store.dir(pageId), next) }
        Flatten.thumb(store, pageId)
        return true
    }

    /** Tanpa [paper] dan [template], halaman baru mengikuti bukunya (template buku, lalu pola kertasnya). */
    fun addPage(nb: Notebook, afterIndex: Int, paper: PaperSpec? = null, template: String? = null): Notebook = insertPage(nb, afterIndex, paper, template).first

    /** Seperti [addPage], beserta id halaman barunya. [plan] = isi awalnya. */
    fun insertPage(nb: Notebook, afterIndex: Int, paper: PaperSpec? = null, template: String? = null, plan: BoardPlan? = null): Pair<Notebook, String> {
        val number = nb.pages.size + 1
        val tpl = template ?: if (paper == null) nb.template else ""
        val pageId = templatePage(nb, tpl, number) ?: newPage(nb, paper ?: nb.paper, number)
        if (plan != null) BoardFill.plan(store, pageId, plan, paper ?: nb.paper)
        val pages = nb.pages.toMutableList().apply { add((afterIndex + 1).coerceIn(0, size), pageId) }
        return commit(nb, nb.copy(pages = pages)) to pageId
    }

    /** Buku dengan salinan halaman ke-[index] tepat sesudahnya, dan id salinannya. */
    fun duplicatePage(nb: Notebook, index: Int): Pair<Notebook, String> {
        val copy = store.duplicate(nb.pages[index])
        val pages = nb.pages.toMutableList().apply { add(index + 1, copy) }
        return commit(nb, nb.copy(pages = pages)) to copy
    }

    /** Buku dengan versi [version] halaman [pageId] sebagai halaman baru tepat sesudahnya, dan id halaman barunya. */
    fun insertVersion(nb: Notebook, pageId: String, version: String): Pair<Notebook, String> {
        val copy = store.versionAsCopy(pageId, version)
        val pages = nb.pages.toMutableList().apply { add(indexOf(pageId) + 1, copy) }
        return commit(nb, nb.copy(pages = pages)) to copy
    }

    /**
     * Putar halaman [ids] sejauh [degrees] searah jarum jam. Hasilnya bukunya, dan id halaman lama ke penggantinya. Semua yang
     * menempel di halamannya ikut berputar (lihat [PageTurn]).
     */
    fun turnPages(nb: Notebook, ids: List<String>, degrees: Int): Pair<Notebook, Map<String, String>> {
        val moves = LinkedHashMap<String, PageTurn.Move>()
        val next = try {
            for (id in nb.pages.filter { it in ids.toSet() }) {
                // Kertas yang belum tercatat dikenali dulu: setelah diputar, polanya tidak mirip kertas mana pun.
                runCatching { PagePaper.sheet(store, id, nb.paper) }
                val turn = store.meta(id).let { QuarterTurn(degrees, it.width, it.height) }
                val new = store.turned(id, degrees)
                moves[id] = PageTurn.Move(new, turn)
                PageTurn.note(store, id, new, turn)
            }
            PageTurn.follow(this, nb, moves)
        } catch (e: Throwable) {
            moves.values.forEach { store.delete(it.to) }
            throw e
        }
        val attached = next.outline != nb.outline || next.links != nb.links || next.bookmarks != nb.bookmarks
        val saved = commit(nb, next.copy(
            pages = nb.pages.map { moves[it]?.to ?: it },
            outlineUpdatedAt = if (attached) maxOf(System.currentTimeMillis(), nb.outlineUpdatedAt + 1) else nb.outlineUpdatedAt,
        ))
        moves.keys.forEach(store::delete)
        return saved to moves.mapValues { it.value.to }
    }

    /** Buang halaman [ids] ke Sampah. Buku tidak pernah dibiarkan tanpa halaman. */
    fun deletePages(nb: Notebook, ids: List<String>): Notebook {
        val gone = nb.pages.filter { it in ids.toSet() }
        if (gone.isEmpty() || gone.size >= nb.pages.size) return nb
        val trash = Trash(store)
        gone.forEach { trash.putPage(nb, it) }
        return commit(nb, nb.copy(pages = nb.pages.filter { it !in gone }))
    }

    /** Susun ulang halaman. Halaman yang tidak disebut di [order] (mis. baru datang dari anggota lain) tetap ada, di belakang. */
    fun reorderPages(nb: Notebook, order: List<String>): Notebook {
        val pages = order.filter { it in nb.pages }.distinct().let { it + (nb.pages - it.toSet()) }
        return if (pages == nb.pages) nb else commit(nb, nb.copy(pages = pages))
    }

    /** Pasang atau lepas pita penanda di halaman [pageId]. */
    fun toggleBookmark(nb: Notebook, pageId: String): Notebook =
        commit(nb, nb.copy(bookmarks = if (pageId in nb.bookmarks) nb.bookmarks - pageId else nb.bookmarks + pageId, outlineUpdatedAt = System.currentTimeMillis()), touch = false)

    /** Sampul yang ditentukan dari judul dipertahankan: berganti nama tidak mengganti wajah bukunya. */
    fun rename(nb: Notebook, name: String): Notebook {
        val fresh = if (nb.cover.isNotEmpty()) nb else nb.copy(cover = Covers.of(nb).code(), shelfUpdatedAt = System.currentTimeMillis())
        return commit(nb, fresh.copy(name = name))
    }

    /**
     * Salinan lengkap [nb] bernama [name]: halaman, selotip, kartu, daftar isi, tautan, dan rekamannya. Letak di rak, sampul,
     * dan kuncinya sama; sambungan cloud, jadwal, dan tanggal pentingnya tidak ikut.
     */
    fun duplicate(nb: Notebook, name: String): Notebook {
        val empty = createEmpty(name, nb.paper).copy(
            folder = nb.folder, tags = nb.tags, locked = nb.locked, template = nb.template, source = nb.source, cover = Covers.of(nb).code(),
        )
        try {
            val copy = PageTransfer.copy(store, this, nb, nb.pages, empty)
            copyRecordings(nb, copy.id, nb.pages.zip(copy.pages).toMap())
            return commit(copy, copy.copy(recordings = nb.recordings))
        } catch (e: Exception) {
            runCatching { load(empty.id) }.onSuccess { it.pages.forEach(store::delete) }
            dir(empty.id).deleteRecursively()
            throw e
        }
    }

    /** Salin rekaman beserta tanda waktunya; id halaman di tanda diganti menurut [pages]. */
    private fun copyRecordings(from: Notebook, to: String, pages: Map<String, String>) {
        val out = File(dir(to), "audio")
        File(dir(from.id), "audio").listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
            val target = File(out, f.name).apply { parentFile?.mkdirs() }
            if (!f.name.endsWith(".marks")) { f.copyTo(target, overwrite = true); return@forEach }
            target.writeText(f.readLines().joinToString("") { line ->
                val p = line.split(',')
                (if (p.size == 6) p.toMutableList().apply { this[1] = pages[p[1]] ?: p[1] }.joinToString(",") else line) + "\n"
            })
        }
    }

    /** Ubah data pribadi yang bukan isi buku (kunci, jadwal mingguan, tanggal penting): waktu "terakhir diubah" tetap. */
    @Synchronized
    fun updateLocal(nb: Notebook, change: (Notebook) -> Notebook): Notebook = synchronized(LOCK) {
        val fresh = runCatching { load(nb.id) }.getOrDefault(nb)
        change(fresh).also { write(it, touch = false, keepExams = false) }
    }

    /** Ubah data rak (favorit, folder, tag) tanpa mengubah waktu "terakhir diubah". */
    fun updateShelf(nb: Notebook, change: (Notebook) -> Notebook): Notebook = synchronized(LOCK) {
        val fresh = runCatching { load(nb.id) }.getOrDefault(nb)
        change(fresh).copy(shelfUpdatedAt = System.currentTimeMillis()).also { save(it, touch = false) }
    }

    /**
     * Bulan untuk halaman kalender: buku kalender = satu bulan per halaman mulai bulan buku dibuat;
     * halaman kalender yang disisipkan di buku lain memakai bulan sekarang.
     */
    private fun calendarMonth(nb: Notebook, paper: PaperSpec, number: Int): YearMonth {
        if (paper.pattern != PaperPattern.CALENDAR || nb.paper.pattern != PaperPattern.CALENDAR) return YearMonth.now()
        val start = YearMonth.from(Instant.ofEpochMilli(nb.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis()).atZone(ZoneId.systemDefault()))
        val calendarPages = nb.pages.size.coerceAtLeast(number - 1)
        return start.plusMonths(calendarPages.toLong().coerceAtLeast(0))
    }

    /** Hapus permanen buku yang gagal dibuat. */
    fun discard(nb: Notebook) {
        nb.pages.forEach { store.delete(it) }
        dir(nb.id).deleteRecursively()
    }

    /** Buang buku ke Sampah. [remoteDeleted] = juga sudah dihapus di server. */
    fun delete(nb: Notebook, remoteDeleted: Boolean = false) { Trash(store).putBook(nb, remoteDeleted) }

    /** Tanda waktu rekaman di halaman [old] kini milik halaman [new] (halaman dipulihkan dengan id baru). */
    fun remapMarks(nbId: String, old: String, new: String) {
        File(dir(nbId), "audio").listFiles().orEmpty().filter { it.name.endsWith(".marks") }.forEach { f ->
            val text = f.readText()
            if (",$old," in text) f.writeText(text.replace(",$old,", ",$new,"))
        }
    }

    /** Tanda waktu rekaman mengikuti halaman yang diputar. */
    internal fun turnMarks(nbId: String, moves: Map<String, PageTurn.Move>) {
        File(dir(nbId), "audio").listFiles().orEmpty().filter { it.name.endsWith(".marks") }.forEach { f ->
            val old = f.readLines()
            val new = old.map { line ->
                val p = line.split(',')
                val m = (if (p.size == 6) moves[p[1]] else null) ?: return@map line
                val b = runCatching { m.turn.box(p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toFloat()) }.getOrNull() ?: return@map line
                "${p[0]},${m.to},${b[0]},${b[1]},${b[2]},${b[3]}"
            }
            if (new != old) f.writeText(new.joinToString("") { it + "\n" })
        }
    }

    fun thumbnail(nb: Notebook): Bitmap? = nb.pages.firstOrNull()?.let { File(store.dir(it), "thumb.png") }
        ?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    // ------------------------------------------------------------ rekaman (NT-09)

    fun audioFile(nb: Notebook, recId: String) = File(dir(nb.id), "audio/$recId.aac").apply { parentFile?.mkdirs() }
    /** Waktu bagian penting di rekaman (lihat [Moments]). */
    fun momentsFile(nbId: String, recId: String) = File(dir(nbId), "audio/$recId.moments.json")
    private fun marksFile(nbId: String, recId: String) = File(dir(nbId), "audio/$recId.marks")

    fun appendMark(nbId: String, m: AudioMark) {
        val f = marksFile(nbId, m.recordingId)
        f.parentFile?.mkdirs()
        f.appendText("${m.timeMs},${m.pageId},${m.l},${m.t},${m.r},${m.b}\n")
    }

    /** Ganti seluruh tanda rekaman (rekaman kolaborator yang diunduh dari cloud). */
    fun writeMarks(nbId: String, recId: String, marks: List<AudioMark>) {
        val f = marksFile(nbId, recId)
        f.parentFile?.mkdirs()
        f.writeText(marks.joinToString("") { m -> "${m.timeMs},${m.pageId},${m.l},${m.t},${m.r},${m.b}\n" })
    }

    fun marks(nb: Notebook): List<AudioMark> = nb.recordings.flatMap { rec ->
        val f = marksFile(nb.id, rec.id)
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { line ->
            val p = line.split(',')
            if (p.size != 6) null else runCatching {
                AudioMark(rec.id, p[0].toLong(), p[1], p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toFloat())
            }.getOrNull()
        }
    }

    fun renameRecording(nb: Notebook, recId: String, label: String): Notebook =
        commit(nb, nb.copy(recordings = nb.recordings.map { if (it.id == recId) it.copy(label = label.trim().take(Recording.MAX_LABEL)) else it }))

    fun deleteRecording(nb: Notebook, recId: String): Notebook {
        audioFile(nb, recId).delete(); marksFile(nb.id, recId).delete(); Transcript.file(this, nb, recId).delete()
        momentsFile(nb.id, recId).delete()
        return commit(nb, nb.copy(recordings = nb.recordings.filter { it.id != recId }))
    }

    companion object {
        const val FILE = "notebook.json"
        private val LOCK = Any()
        private val LATEST = ConcurrentHashMap<String, Notebook>()

        /** Sebelum isi PDF atau gambar halaman [page] diganti kertas [next]: isi lamanya disimpan sebagai versi. */
        fun replacing(store: ArtworkStore, page: String, next: PagePaper.Used) {
            store.createVersion(page, tr("Sebelum ganti kertas"))
            store.writing(page) { PagePaper.noteReplaced(store, page, next) }
        }

        /**
         * Layer Stabilo (di bawah, warna lembut) + Tinta halaman baru. Dengan tinta vektor keduanya menyimpan goresan
         * sebagai data: penghapus menghapus goresan utuh, warnanya bisa diganti, dan tetap tajam saat di-zoom.
         */
        fun writingLayers(w: Int, h: Int, blackPaper: Boolean, vector: Boolean = defaultVectorInk): List<ImportedLayer> {
            val empty = ByteArray(w * h * 4)
            val type = if (vector) LayerType.VECTOR else LayerType.RASTER
            val marker = markerLook(blackPaper)
            return listOf(
                ImportedLayer(HIGHLIGHT_LAYER, empty, opacity = marker.opacity, blend = marker.blend, type = type),
                ImportedLayer(INK_LAYER, empty, type = type),
            )
        }

        /** Layer yang tampilannya bergantung pada warna kertas. */
        fun looksOn(paper: PaperColor): Map<String, LayerLook> = mapOf(HIGHLIGHT_LAYER to markerLook(paper.dark))

        /** Di kertas gelap warna stabilo menambah terang, jadi diredupkan supaya tinta terang di atasnya tetap terbaca. */
        private fun markerLook(dark: Boolean) = if (dark) LayerLook(BlendMode.SCREEN, 0.4f) else LayerLook(BlendMode.MULTIPLY, 0.85f)

        /** Sampai versi 0.10 stabilo di kertas gelap sepekat di kertas terang. */
        internal fun dimmed(l: LayerMeta): LayerMeta =
            if (l.name == HIGHLIGHT_LAYER && l.blend == BlendMode.SCREEN && l.opacity == 0.85f) l.copy(opacity = markerLook(true).opacity) else l

        /** Layer yang isinya tulisan, jadi warnanya bisa disesuaikan dengan kertasnya. Sampai versi 0.10 teks ketikan berupa layer gambar. */
        fun holdsInk(name: String, type: LayerType): Boolean = when (type) {
            LayerType.VECTOR, LayerType.OBJECT -> name != HIGHLIGHT_LAYER
            LayerType.RASTER -> name == INK_LAYER
            LayerType.IMAGE -> name == "Teks" || name == "Text"
            LayerType.ADJUST -> false
        }

        const val PAPER_LAYER = "Kertas"
        const val HIGHLIGHT_LAYER = "Stabilo"
        const val INK_LAYER = "Tinta"
        /** Halaman baru memakai tinta vektor (dari Pengaturan; disalin dari AppSettings saat aplikasi mulai dan saat diubah). */
        @Volatile var defaultVectorInk = true

        /** Bitmap ARGB_8888 -> RGBA premultiplied, baris atas dulu. */
        fun bitmapBytes(bmp: Bitmap): ByteArray {
            val buf = ByteBuffer.allocate(bmp.byteCount)
            bmp.copyPixelsToBuffer(buf)
            return buf.array()
        }
    }
}

// ================================================================ perata layer di CPU (untuk PDF / print)

object Flatten {
    /**
     * Gabungkan layer karya tersimpan menjadi satu bitmap. Blend mode, opacity, grup, dan mask dihitung;
     * clipping mask dan adjustment layer dilewati.
     */
    fun page(store: ArtworkStore, id: String): Bitmap {
        val m = store.meta(id)
        val out = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(m.background)
        m.layers.forEach { draw(c, store, id, m, it, it.blend) }
        return out
    }

    /**
     * Yang tidak bisa menjadi goresan atau benda di halaman [id]: kertas dari PDF, pindaian, dan template, beserta lukisan dan
     * tulisan lama yang berupa piksel. Null = tidak ada. [book] = kertas bukunya.
     */
    fun sheet(store: ArtworkStore, id: String, book: PaperSpec): Bitmap? {
        val m = store.meta(id)
        val pick = printed(store, id, m, book)
        if (pick.isEmpty()) return null
        return Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).also { out ->
            val c = Canvas(out)
            c.drawColor(m.background)
            pick.forEach { draw(c, store, id, m, it, it.blend) }
        }
    }

    /** Halaman [id] punya isi yang bukan goresan atau benda; lihat [sheet]. */
    fun printed(store: ArtworkStore, id: String, book: PaperSpec): Boolean = printed(store, id, store.meta(id), book).isNotEmpty()

    private fun printed(store: ArtworkStore, id: String, m: DocMeta, book: PaperSpec): List<LayerMeta> {
        val used = (PagePaper.sheet(store, id, book) as? PagePaper.Sheet.Drawn)?.used
        val drawn = used != null && used.template.isEmpty() && (used.paper.plain || used.paper.pattern == PaperPattern.BLANK || used.paper.pattern.gapMm > 0f)
        return m.layers.filter { l -> l.visible && (l.type == LayerType.RASTER || l.type == LayerType.IMAGE) && (l.name != NotebookStore.PAPER_LAYER || !drawn) && store.hasPixels(id, l.id) }
    }

    /** Seperti [page], tetapi sebelum goresan dan benda [hidden] ditambahkan. */
    fun without(store: ArtworkStore, id: String, hidden: Set<InkId>): Bitmap {
        val m = store.meta(id)
        val out = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(m.background)
        for (l in m.layers) {
            val all = if (l.type.listed && l.visible && !l.hasMask) store.vectors(id, l.id) else emptyList()
            val gone = all.filter { it.inkId in hidden }
            if (gone.isEmpty()) { draw(c, store, id, m, l, l.blend); continue }
            val kept = all.filter { it.inkId !in hidden }
            val g = l.group?.let { group -> m.groups.firstOrNull { it.id == group } }
            if (g?.visible == false) continue
            val n = c.saveLayer(null, Paint().apply { alpha = (l.opacity * (g?.opacity ?: 1f) * 255).roundToInt().coerceIn(0, 255); blendMode = l.blend.android() })
            if (l.type == LayerType.OBJECT) kept.forEach { ObjectArt.paint(c, it) }
            else {
                store.paintLayer(c, id, m, l, Paint())
                // Layernya sudah berupa piksel: tempat goresannya dikosongkan, lalu yang lain di sana digambar lagi.
                for (s in gone) {
                    val b = s.box ?: continue
                    c.save()
                    c.clipRect(floor(b[0]), floor(b[1]), ceil(b[2]), ceil(b[3]))
                    c.drawColor(0, android.graphics.BlendMode.CLEAR)
                    PdfInk.draw(c, kept.filter { k -> k.box?.let { it[0] < b[2] && it[2] > b[0] && it[1] < b[3] && it[3] > b[1] } == true })
                    c.restore()
                }
            }
            c.restoreToCount(n)
        }
        return out
    }

    /** Buat ulang gambar mini [id] dari isinya yang tersimpan; gagal = yang lama tetap dipakai. */
    fun thumb(store: ArtworkStore, id: String) {
        runCatching {
            OpenBoard.frame(store, id)?.let { f -> store.writeThumb(id, OpenBoard.picture(store, id, THUMB_SIDE, f)); return@runCatching }
            val full = page(store, id)
            val small = full.shrunkTo(THUMB_SIDE)
            if (small !== full) full.recycle()
            store.writeThumb(id, small)
        }
    }

    private fun draw(c: Canvas, store: ArtworkStore, id: String, m: DocMeta, l: LayerMeta, blend: BlendMode, ink: InkFlip? = null) {
        val g = l.group?.let { group -> m.groups.firstOrNull { it.id == group } }
        if (!l.visible || l.type == LayerType.ADJUST || g?.visible == false) return
        val paint = Paint()
        paint.alpha = (l.opacity * (g?.opacity ?: 1f) * 255).roundToInt().coerceIn(0, 255)
        paint.blendMode = blend.android()
        if (!l.hasMask || !l.maskEnabled) { store.paintLayer(c, id, m, l, paint, ink = ink?.takeIf { NotebookStore.holdsInk(l.name, l.type) }); return }
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(pixels(store, id, l)))
        c.drawBitmap(bmp, 0f, 0f, paint)
        bmp.recycle()
    }

    /** Sebagian isi halaman; [layer] = nama layernya kalau cara bercampurnya bukan yang biasa, dan kepekatannya belum ada di gambarnya. */
    class Part(val image: Bitmap, val look: LayerLook, val layer: String?)

    /**
     * Isi halaman tanpa layer [paper], selebar [width] piksel: ditumpuk berurutan di atas kertas mana pun hasilnya seperti halamannya.
     * [ink] = penyesuaian warna tulisannya.
     */
    fun writing(store: ArtworkStore, id: String, paper: String, width: Int, ink: InkFlip? = null): List<Part> {
        val m = store.meta(id)
        val runs = ArrayList<ArrayList<LayerMeta>>()
        for (l in m.layers.filter { it.name != paper }) {
            // Layer biasa yang berurutan cukup menjadi satu gambar.
            if (l.blend == BlendMode.NORMAL && runs.lastOrNull()?.last()?.blend == BlendMode.NORMAL) runs.last().add(l) else runs.add(arrayListOf(l))
        }
        val full = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        try {
            return runs.map { run ->
                full.eraseColor(0)
                val special = run[0].takeIf { it.blend != BlendMode.NORMAL }
                run.forEach { draw(c, store, id, m, if (special == null) it else it.copy(opacity = 1f), BlendMode.NORMAL, ink) }
                val small = full.shrunkBy(width.toFloat() / m.width).let { if (it === full) it.copy(Bitmap.Config.ARGB_8888, false) else it }
                Part(small, LayerLook(run[0].blend, special?.opacity ?: 1f), special?.name)
            }
        } finally {
            full.recycle()
        }
    }

    /** Piksel layer [l] setelah dipotong mask-nya. */
    internal fun pixels(store: ArtworkStore, id: String, l: LayerMeta): ByteArray {
        val px = store.layerPixels(id, l.id)
        if (l.hasMask && l.maskEnabled) {
            val mask = store.layerPixels(id, l.id, mask = true)
            var i = 0
            while (i < px.size) {
                val k = (mask[i].toInt() and 0xFF)
                if (k != 255) for (j in 0..3) px[i + j] = ((px[i + j].toInt() and 0xFF) * k / 255).toByte()
                i += 4
            }
        }
        return px
    }

    internal fun BlendMode.android(): android.graphics.BlendMode = when (this) {
        BlendMode.MULTIPLY -> android.graphics.BlendMode.MULTIPLY
        BlendMode.SCREEN -> android.graphics.BlendMode.SCREEN
        BlendMode.OVERLAY -> android.graphics.BlendMode.OVERLAY
        BlendMode.DARKEN -> android.graphics.BlendMode.DARKEN
        BlendMode.LIGHTEN -> android.graphics.BlendMode.LIGHTEN
        BlendMode.COLOR_DODGE -> android.graphics.BlendMode.COLOR_DODGE
        BlendMode.COLOR_BURN -> android.graphics.BlendMode.COLOR_BURN
        BlendMode.HARD_LIGHT -> android.graphics.BlendMode.HARD_LIGHT
        BlendMode.SOFT_LIGHT -> android.graphics.BlendMode.SOFT_LIGHT
        BlendMode.DIFFERENCE -> android.graphics.BlendMode.DIFFERENCE
        BlendMode.EXCLUSION -> android.graphics.BlendMode.EXCLUSION
        BlendMode.HUE -> android.graphics.BlendMode.HUE
        BlendMode.SATURATION -> android.graphics.BlendMode.SATURATION
        BlendMode.COLOR -> android.graphics.BlendMode.COLOR
        BlendMode.LUMINOSITY -> android.graphics.BlendMode.LUMINOSITY
        BlendMode.ADD -> android.graphics.BlendMode.PLUS
        else -> android.graphics.BlendMode.SRC_OVER
    }
}

/** Yang disapu penghapus di buku catatan. */
enum class EraseTarget(val layers: List<String>) {
    INK(listOf(NotebookStore.INK_LAYER)),
    HIGHLIGHT(listOf(NotebookStore.HIGHLIGHT_LAYER)),
    ALL(listOf(NotebookStore.INK_LAYER, NotebookStore.HIGHLIGHT_LAYER));

    val label get() = when (this) { INK -> tr("Tinta"); HIGHLIGHT -> tr("Stabilo"); ALL -> tr("Semua") }
}
