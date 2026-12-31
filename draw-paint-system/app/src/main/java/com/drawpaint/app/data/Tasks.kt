package com.drawpaint.app.data

import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.SyncTurn
import com.drawpaint.app.data.cloud.WaitingInk
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Satu baris daftar centang di halaman. [cell] = sel tabelnya, -1 = bukan tabel; [para] = paragraf keberapa di tulisannya. */
data class TaskRow(val layer: String, val seed: Long, val cell: Int, val para: Int, val text: String, val done: Boolean)

/** [row] di halaman [pageId] (nomor [page], mulai dari 1) buku [book]. */
class Task(val book: Notebook, val pageId: String, val page: Int, val row: TaskRow) {
    /** Tetap sama selama barisnya tidak dipindah, juga setelah dicentang. */
    val key get() = "$pageId/${row.seed}/${row.cell}/${row.para}"
}

/** Kotak centang yang diketik di semua buku, terkumpul di satu daftar. Mencentangnya di sini mengubah halamannya. */
object Tasks {
    private val cache = ConcurrentHashMap<String, Pair<Long, List<TaskRow>>>()

    private fun words(o: PageObject): List<Pair<Int, TextSpec>> =
        if (Tables.of(o)) (0 until Tables.count(o)).mapNotNull { i -> Tables.text(o, i)?.let { i to it } } else listOfNotNull(o.text?.let { -1 to it })

    private fun said(b: RichText, para: Int) = b.text.substring(b.paraStart(para), b.paraEnd(para)).replace(RichText.MARK.toString(), "").trim()

    /** Baris centang yang ada tulisannya di benda-benda layer [layer], dari atas ke bawah. */
    fun rows(layer: String, things: List<VectorStroke>): List<TaskRow> = things.filter { it.obj != null }.sortedBy { it.quad[1] }.flatMap { s ->
        words(s.obj!!).flatMap { (cell, t) ->
            t.body.paras.mapIndexedNotNull { i, p ->
                if (!p.list.checkable) null else said(t.body, i).takeIf { it.isNotEmpty() }?.let { TaskRow(layer, s.seed, cell, i, it, p.list == ListKind.DONE) }
            }
        }
    }

    fun onPage(store: ArtworkStore, pageId: String): List<TaskRow> {
        val stamp = store.stamp(pageId)
        cache[pageId]?.takeIf { it.first == stamp }?.let { return it.second }
        val found = runCatching {
            store.meta(pageId).layers.filter { it.type == LayerType.OBJECT && it.visible }.flatMap { rows(it.id, store.vectors(pageId, it.id)) }
        }.getOrNull() ?: return emptyList()
        cache[pageId] = stamp to found
        return found
    }

    /** Buku yang terkunci tidak dibaca, dan yang hanya boleh dilihat tidak bisa dicentang. */
    fun open(books: List<Notebook>, links: Map<String, CloudLink>) = books.filter { !it.locked && links[it.id]?.role?.canEdit != false }

    /** Semua tugas di [books], menurut urutan bukunya. Memblokir. */
    fun collect(store: ArtworkStore, books: List<Notebook>, active: () -> Boolean = { true }): List<Task> = books.flatMap { nb ->
        nb.pages.withIndex().flatMap { (i, page) -> if (!active()) return emptyList(); onPage(store, page).map { Task(nb, page, i + 1, it) } }
    }

    /** Kotak baris [row] di halaman, untuk disorot. Null = barisnya sudah tidak ada. */
    fun box(store: ArtworkStore, pageId: String, row: TaskRow): FloatArray? = runCatching {
        val s = store.vectors(pageId, row.layer).firstOrNull { it.seed == row.seed && it.obj != null } ?: return null
        val own = (if (row.cell >= 0) TextArt.cell(s, row.cell) else TextArt.words(s)) ?: return null
        TypedText.para(own, row.para)?.bounds ?: s.box
    }.getOrNull()

    /** Benda [o] dengan baris [row] dicentang atau tidak. Null = tulisannya sudah berubah sejak daftarnya dibaca. */
    fun marked(o: PageObject, row: TaskRow, done: Boolean): PageObject? {
        val t = words(o).firstOrNull { it.first == row.cell }?.second ?: return null
        val p = t.body.paras.getOrNull(row.para) ?: return null
        if (!p.list.checkable || said(t.body, row.para) != row.text) return null
        val at = t.body.paraStart(row.para)
        val next = t.copy(body = t.body.repara(at, at) { it.copy(list = if (done) ListKind.DONE else ListKind.CHECK) })
        return if (row.cell >= 0) Tables.put(o, row.cell, next) else o.copy(text = next)
    }

    /**
     * Centang [task] di halamannya, tanpa membuka bukunya. False = bukunya sedang dipakai sinkron, atau barisnya sudah berubah.
     * Bila bukunya tersambung ke cloud, halamannya ditandai untuk dikirim; pemanggilnya yang memulai pengirimannya.
     */
    suspend fun mark(store: ArtworkStore, task: Task, done: Boolean): Boolean {
        var ok = false
        SyncTurn.inBackground(task.book.id) {
            ok = write(store, task.pageId, task.row, done)
            if (ok) CloudLink.load(store, task.book.id)?.let { link -> if (link.unsent.add(task.pageId)) CloudLink.update(store, task.book.id, link) }
        }
        return ok
    }

    internal fun write(store: ArtworkStore, pageId: String, row: TaskRow, done: Boolean): Boolean = store.writing(pageId) {
        // Kiriman anggota lain yang belum masuk ke halaman ini didahulukan, supaya centangnya tidak tertimpa.
        if (PendingOps.has(store, pageId)) WaitingInk.settle(store, pageId)
        val items = VectorFile.items(File(store.dir(pageId), "layers/${row.layer}/${ArtworkStore.VECTOR}").takeIf { it.exists() }?.readBytes()) ?: return@writing false
        val at = items.indexOfFirst { it.stroke.seed == row.seed && it.stroke.obj != null }
        val old = items.getOrNull(at)?.stroke ?: return@writing false
        val next = old.with(marked(old.obj!!, row, done) ?: return@writing false, old.quad)
        val all = items.toMutableList().apply { this[at] = VectorFile.item(next) }
        store.replaceInk(pageId, row.layer, VectorFile.file(all), all.map { it.stroke }, emptyList())
        Flatten.thumb(store, pageId)
        true
    }
}
