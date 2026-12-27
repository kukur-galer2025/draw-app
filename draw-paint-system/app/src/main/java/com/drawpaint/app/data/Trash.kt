package com.drawpaint.app.data

import com.drawpaint.app.data.cloud.CloudLink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class TrashKind { BOOK, ART, PAGE }

/** Satu isi Sampah. [pages] = id halaman buku (BOOK) atau halaman itu sendiri (PAGE). */
data class TrashItem(
    val id: String,
    val kind: TrashKind,
    val name: String,
    val deletedAt: Long,
    /** Folder utama yang dipindah: buku, karya, atau halaman. */
    val target: String,
    val pages: List<String> = emptyList(),
    /** Untuk PAGE: buku asal dan nomor urutnya (mulai 0). */
    val bookId: String = "",
    val index: Int = 0,
    val locked: Boolean = false,
    /** Id buku di server (kalau tersambung) dan apakah juga dihapus di sana. */
    val remoteId: String? = null,
    val remoteDeleted: Boolean = false,
    val extras: PageExtras = PageExtras(),
    val paper: PaperSpec = PaperSpec(),
) {
    fun daysLeft(now: Long): Int {
        val left = deletedAt + Trash.KEEP_MS - now
        return ((left + Trash.DAY_MS - 1) / Trash.DAY_MS).coerceIn(0, Trash.KEEP_DAYS.toLong()).toInt()
    }
}

/**
 * Sampah: buku, karya, dan halaman yang dihapus disimpan [KEEP_DAYS] hari dan bisa dipulihkan.
 *
 * trash/<id>/info.json      keterangan
 * trash/<id>/files/<dir>/   folder asli dari artworks/ (dipindah, bukan disalin)
 *
 * Letaknya di luar folder karya, jadi tidak ikut daftar, pencarian, pengingat, sinkron, maupun cadangan.
 * Semua fungsi memblokir: panggil dari Dispatchers.IO.
 */
class Trash(private val store: ArtworkStore) {
    private val root = File(store.root.parentFile, "trash")
    private val notebooks = NotebookStore(store)

    private fun dir(id: String) = File(root, id)
    private fun files(item: TrashItem) = File(dir(item.id), "files")

    fun list(): List<TrashItem> = root.listFiles().orEmpty().mapNotNull { read(it) }
        .filter { File(files(it), it.target).exists() }.sortedByDescending { it.deletedAt }

    /** Folder karya dan halaman yang sedang ada di Sampah. */
    fun folders(): List<File> = root.listFiles().orEmpty().flatMap { File(it, "files").listFiles().orEmpty().toList() }

    fun size(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Gambar kecil; null untuk buku terkunci. */
    fun thumbnail(item: TrashItem): File? = if (item.locked) null else
        File(files(item), (if (item.kind == TrashKind.BOOK) item.pages.firstOrNull() ?: return null else item.target) + "/thumb.png").takeIf { it.exists() }

    // ---------------------------------------------------------------- membuang

    fun putBook(nb: Notebook, remoteDeleted: Boolean = false, now: Long = System.currentTimeMillis()): TrashItem = synchronized(LOCK) {
        val item = TrashItem(UUID.randomUUID().toString(), TrashKind.BOOK, nb.name, now, nb.id, nb.pages, locked = nb.locked,
            remoteId = CloudLink.load(store, nb.id)?.remoteId, remoteDeleted = remoteDeleted)
        // Folder buku dulu: kalau terhenti di tengah, [settle] tahu penghapusan ini perlu diselesaikan.
        put(item, listOf(nb.id) + nb.pages)
        item
    }

    fun putArtwork(id: String, name: String, now: Long = System.currentTimeMillis()): TrashItem = synchronized(LOCK) {
        TrashItem(UUID.randomUUID().toString(), TrashKind.ART, name, now, id).also { put(it, listOf(id)) }
    }

    /** Buang satu halaman [pageId] milik [nb] (daftar halaman buku diubah oleh pemanggil). */
    fun putPage(nb: Notebook, pageId: String, now: Long = System.currentTimeMillis()): TrashItem = synchronized(LOCK) {
        val item = TrashItem(UUID.randomUUID().toString(), TrashKind.PAGE, nb.name, now, pageId, listOf(pageId), nb.id,
            nb.pages.indexOf(pageId).coerceAtLeast(0), nb.locked,
            extras = PageExtras.of(notebooks, nb, setOf(pageId), closed = false), paper = nb.paper)
        put(item, listOf(pageId))
        item
    }

    private fun put(item: TrashItem, dirs: List<String>) {
        write(item)
        dirs.forEach { d -> store.dir(d).takeIf { it.exists() }?.let { moveDir(it, File(files(item), d)) } }
    }

    // ---------------------------------------------------------------- memulihkan

    sealed interface Restored {
        data class Book(val notebook: Notebook) : Restored
        data class Art(val id: String) : Restored
        data class Page(val notebook: Notebook, val pageId: String) : Restored
        /** Bukunya juga ada di Sampah: pulihkan buku itu dulu. */
        data class BookInTrash(val name: String) : Restored
        /** Buku cloud yang sama sudah diunduh lagi ke rak. */
        data class AlreadyOnShelf(val name: String) : Restored
    }

    /**
     * [keepLink] = buku tetap tersambung ke cloud. False (sudah tidak ada di server) menjadikannya buku lokal baru:
     * id-nya diganti supaya tidak dianggap buku lama yang masih ada di Sampah server.
     */
    fun restoreBook(item: TrashItem, keepLink: Boolean): Restored = synchronized(LOCK) {
        val from = files(item)
        val link = item.remoteId?.takeIf { keepLink }
        if (link != null) notebooks.list().firstOrNull { CloudLink.load(store, it.id)?.remoteId == link }?.let { return Restored.AlreadyOnShelf(it.name) }
        val id = if (item.remoteId != null && link == null) "nb_" + UUID.randomUUID() else item.target
        val home = File(from, item.target)
        if (id != item.target) CloudLink.fileIn(home).delete()
        item.pages.forEach { p ->
            val d = File(from, p)
            if (!d.exists()) return@forEach
            File(d, ArtworkStore.PAGE_MARK).writeText(id)
            moveDir(d, store.dir(p))
        }
        // Folder buku terakhir: baru sekarang buku tampil di rak.
        moveDir(home, store.dir(id))
        dir(item.id).deleteRecursively()
        if (id != item.target) rebind(item.target, id)
        Restored.Book(notebooks.load(id))
    }

    fun restoreArtwork(item: TrashItem): Restored = synchronized(LOCK) {
        moveDir(File(files(item), item.target), store.dir(item.target))
        dir(item.id).deleteRecursively()
        Restored.Art(item.target)
    }

    /** Kembalikan halaman ke bukunya di posisi semula. Buku yang sudah hilang permanen dibuat lagi untuk halaman ini. */
    fun restorePage(item: TrashItem): Restored = synchronized(LOCK) {
        list().firstOrNull { it.kind == TrashKind.BOOK && it.target == item.bookId }?.let { return Restored.BookInTrash(it.name) }
        val old = item.target
        val found = runCatching { notebooks.load(item.bookId) }.getOrNull()
        val nb = found ?: notebooks.createEmpty(item.name, item.paper)
        if (found == null) rebind(item.bookId, nb.id)
        // Di buku cloud, id lama masih tercatat sebagai halaman terhapus di server: pakai id baru.
        val linked = CloudLink.load(store, nb.id) != null
        val new = if (linked || store.dir(old).exists()) UUID.randomUUID().toString() else old
        val src = File(files(item), old)
        if (new != old) File(src, "sync_base.zip").delete()
        File(src, ArtworkStore.PAGE_MARK).writeText(nb.id)
        moveDir(src, store.dir(new))

        val tapesFile = notebooks.tapesFile(nb.id); val cardsFile = notebooks.cardsFile(nb.id)
        val tapes = Tapes.load(tapesFile); val cards = Flashcards.load(cardsFile)
        fun touches(c: Flashcard) = c.front.pageId == old || c.back.pageId == old
        fun area(s: CardSide) = s.copy(pageId = "")
        fun same(a: Flashcard, b: Flashcard) = a.id == b.id || a.created == b.created && area(a.front) == area(b.front) && area(a.back) == area(b.back)
        val pages = nb.pages.toMutableList().apply { add(item.index.coerceIn(0, size), new) }
        var extras = PageExtras(
            tapes = (tapes.filter { it.pageId == old } + item.extras.tapes).distinctBy { it.id },
            cards = cards.filter(::touches) + item.extras.cards.filter { e -> cards.none { same(it, e) } },
            outline = item.extras.outline, links = item.extras.links, bookmarks = item.extras.bookmarks,
        )
        if (new != old) extras = extras.remapped(mapOf(old to new))
        val nextTapes = tapes.filter { it.pageId != old } + extras.tapes
        if (nextTapes != tapes) Tapes.save(tapesFile, nextTapes)
        val nextCards = cards.filterNot(::touches) + extras.cards
        if (nextCards != cards) Flashcards.commit(cardsFile, cards, nextCards)
        if (new != old) {
            notebooks.remapMarks(nb.id, old, new)
            Reminders.update(notebooks.remindersFile(nb.id)) { all -> all.map { if (it.pageId == old) it.copy(pageId = new) else it } }
        }

        val links = extras.links.filter { it.pageId in pages && it.target in pages && nb.links.none { l -> l.id == it.id } }
        val saved = notebooks.commit(nb, nb.copy(
            pages = pages, outline = nb.outline.filter { it.pageId != new } + extras.outline, links = nb.links + links, bookmarks = (nb.bookmarks + extras.bookmarks).distinct(),
            outlineUpdatedAt = if (extras.outline.isNotEmpty() || links.isNotEmpty() || extras.bookmarks.isNotEmpty()) maxOf(System.currentTimeMillis(), nb.outlineUpdatedAt + 1) else nb.outlineUpdatedAt,
        ))
        dir(item.id).deleteRecursively()
        Restored.Page(saved, new)
    }

    /** Halaman di Sampah milik buku [old] kini milik [new]. */
    private fun rebind(old: String, new: String) {
        root.listFiles().orEmpty().mapNotNull { read(it) }.filter { it.kind == TrashKind.PAGE && it.bookId == old }.forEach { write(it.copy(bookId = new)) }
    }

    // ---------------------------------------------------------------- menghapus permanen

    fun remove(item: TrashItem) { synchronized(LOCK) { dir(item.id).deleteRecursively() } }

    fun clear() { synchronized(LOCK) { root.deleteRecursively() } }

    /** Bereskan penghapusan yang terhenti (aplikasi mati di tengah jalan) dan buang yang lewat [KEEP_DAYS] hari. */
    fun purge(now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        root.listFiles().orEmpty().forEach { d ->
            val item = read(d)
            if (item == null || now - item.deletedAt >= KEEP_MS) { d.deleteRecursively(); return@forEach }
            settle(item)
        }
    }

    private fun settle(item: TrashItem) {
        // Folder utama dipindah pertama saat membuang dan terakhir saat memulihkan. Kalau tidak ada di sini,
        // berarti belum jadi dibuang atau sudah selesai dipulihkan: tinggal keterangannya.
        if (!File(files(item), item.target).exists()) {
            dir(item.id).deleteRecursively()
            return
        }
        if (item.kind == TrashKind.BOOK) item.pages.forEach { p ->
            store.dir(p).takeIf { it.exists() }?.let { moveDir(it, File(files(item), p)) }
        }
    }

    /** Lepaskan semua buku di Sampah dari cloud (akun dihapus). */
    fun unlinkAll() = synchronized(LOCK) {
        root.listFiles().orEmpty().mapNotNull { read(it) }.filter { it.remoteId != null }.forEach { item ->
            CloudLink.fileIn(File(files(item), item.target)).delete()
            write(item.copy(remoteId = null, remoteDeleted = false))
        }
    }

    // ---------------------------------------------------------------- info.json

    private fun write(item: TrashItem) {
        val o = JSONObject().put("kind", item.kind.name).put("name", item.name).put("deletedAt", item.deletedAt).put("target", item.target)
            .put("pages", JSONArray(item.pages)).put("bookId", item.bookId).put("index", item.index).put("locked", item.locked)
            .put("remoteId", item.remoteId ?: "").put("remoteDeleted", item.remoteDeleted)
            .put("extras", item.extras.toJson()).put("paper", item.paper.toJson())
        val f = File(dir(item.id).apply { mkdirs() }, INFO)
        val tmp = File(f.parentFile, "$INFO.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun read(d: File): TrashItem? = runCatching {
        val o = JSONObject(File(d, INFO).readText())
        val pages = o.getJSONArray("pages")
        TrashItem(d.name, TrashKind.valueOf(o.getString("kind")), o.getString("name"), o.getLong("deletedAt"), o.getString("target"),
            (0 until pages.length()).map { pages.getString(it) }, o.optString("bookId"), o.optInt("index"), o.optBoolean("locked"),
            o.optString("remoteId").ifEmpty { null }, o.optBoolean("remoteDeleted"),
            PageExtras.fromJson(o.optJSONObject("extras")), PaperSpec.fromJson(o.optJSONObject("paper")))
    }.getOrNull()

    companion object {
        const val KEEP_DAYS = 30
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val KEEP_MS = KEEP_DAYS * DAY_MS
        private const val INFO = "info.json"
        private val LOCK = Any()
    }
}
