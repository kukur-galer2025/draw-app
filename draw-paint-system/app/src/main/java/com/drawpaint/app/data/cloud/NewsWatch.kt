package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.News
import com.drawpaint.app.data.NewInk
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.text
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONObject

/**
 * Mencatat yang ditulis anggota lain selagi kita tidak melihatnya, untuk "sejak terakhir kubuka". Hanya dipakai di thread kerja
 * [SyncSession]. Yang datang selagi kita ada di buku ini tetapi di halaman lain dianggap terlihat begitu halamannya dibuka.
 */
internal class NewsWatch(private val store: ArtworkStore, private val book: String) {
    var ledger = News.Ledger(); private set
    var on = false; private set
    private val batch = ArrayList<NewInk>()
    private val live = HashSet<Pair<String, InkId>>()
    /** Benih goresan yang baru dihapus di tiap halaman: yang ditambahkan sesudahnya dengan benih sama adalah sisa atau pindahannya. */
    private val removed = HashMap<String, HashSet<Long>>()

    fun load() {
        on = News.started(store, book)
        ledger = News.read(store, book)
    }

    /** Buku ini sudah sama dengan di server: mulai sekarang, yang datang dari anggota lain itu baru. */
    fun start() {
        if (on) return
        News.write(store, book, News.Ledger())
        on = News.started(store, book)
    }

    /** Satu op dari anggota lain. [seen] = digambar di depan mata; [here] = kita ada di buku ini, di halaman lain. */
    fun op(page: String, op: JSONObject, seen: Boolean, here: Boolean) {
        if (!on) return
        val payload = op.optJSONObject("payload") ?: return
        if (op.text("type") == InkOps.REMOVE) {
            StrokeCodec.decodeRemoval(payload)?.keys?.forEach { removed.getOrPut(page) { HashSet() }.add(it.seed) }
            return
        }
        val id = StrokeCodec.inkId(payload) ?: return
        if (seen || removed[page]?.contains(id.seed) == true && unseen(page).none { it.id.seed == id.seed }) return
        note(NewInk(page, op.optLong("user_id"), op.optLong("at").takeIf { it > 0 } ?: System.currentTimeMillis(), id), here)
    }

    fun note(n: NewInk, here: Boolean) {
        if (!on) return
        batch.add(n)
        if (here) live.add(n.page to n.id)
    }

    private fun unseen(page: String) = ledger.items.filter { it.page == page } + batch.filter { it.page == page }

    /** Simpan yang baru dicatat. False = tidak ada. */
    fun flush(): Boolean {
        if (batch.isEmpty()) return false
        val more = batch.toList(); batch.clear()
        News.append(store, book, more)
        ledger += more
        // Berkasnya hanya bertambah; dipadatkan kalau sudah jauh melebihi yang diingat.
        if (ledger.items.size == News.MAX) keep(ledger)
        return true
    }

    fun visited(page: String): Boolean {
        val done = ledger.items.filter { it.page == page && (it.page to it.id) in live }
        if (done.isEmpty()) return false
        seen(done)
        return true
    }

    fun seen(list: Collection<NewInk>) { if (list.isNotEmpty()) keep(ledger.without(list)) }
    fun hush() { if (ledger.fresh) keep(ledger.hushed()) }
    fun name(names: Map<Long, String>) { if (names.any { (k, v) -> ledger.names[k] != v }) keep(ledger.named(names)) }

    /** Ada yang datang selagi kita pergi dan belum pernah ditawarkan. */
    fun offers(list: List<News.Page>) = list.any { p -> p.found.any { !it.ink.quiet && (it.ink.page to it.ink.id) !in live } }

    private fun keep(l: News.Ledger) {
        ledger = l
        News.write(store, book, l)
        live.retainAll(l.items.mapTo(HashSet()) { it.page to it.id })
    }

    /** Yang tercatat dan masih ada di halamannya; yang sudah hilang dari sana dilupakan. */
    fun report(order: List<String>): List<News.Page> {
        flush()
        if (ledger.items.isEmpty()) return emptyList()
        val r = News.report(ledger.items, order, { PendingOps.has(store, it) }) { page -> store.reading(page) { strokes(page) } }
        seen(r.gone)
        return r.pages
    }

    /** Goresan dan benda di [page] bersama id layernya, termasuk yang belum dimasukkan ke isi halamannya. */
    private fun strokes(page: String): List<Pair<String, VectorStroke>> = things(content(page))

    fun content(page: String): Map<String, ByteArray> =
        InkFold.fold(PageArchive.entries(store, page) { it == PageMerge.META || it.endsWith("/${ArtworkStore.VECTOR}") }, PendingOps.read(store, page)).page

    companion object {
        /** Isi semua layer tinta dan benda di [page]. */
        fun things(page: Map<String, ByteArray>): List<Pair<String, VectorStroke>> {
            val layers = page[PageMerge.META]?.let { runCatching { ArtworkStore.parseMeta(String(it)).layers }.getOrNull() }.orEmpty()
            return layers.filter { it.type.listed && it.visible }.flatMap { l ->
                VectorFile.items(page["layers/${l.id}/${ArtworkStore.VECTOR}"]).orEmpty().map { l.id to it.stroke }.filter { !it.second.erase }
            }
        }
    }
}
