package com.drawpaint.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.io.IOException

/** Data buku yang menempel di halaman: selotip, kartu hafalan, judul daftar isi, dan tautan antarhalaman. */
data class PageExtras(
    val tapes: List<Tape> = emptyList(),
    val cards: List<Flashcard> = emptyList(),
    val outline: List<OutlineEntry> = emptyList(),
    val links: List<PageLink> = emptyList(),
    val bookmarks: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().put("tapes", JSONArray(Tapes.toJson(tapes))).put("cards", JSONArray(Flashcards.toJson(cards)))
        .put("outline", JSONArray().apply { outline.forEach { put(JSONObject().put("page", it.pageId).put("title", it.title).put("level", it.level)) } })
        .put("links", JSONArray().apply { links.forEach { put(linkJson(it, it.pageId, it.target)) } }).put("bookmarks", JSONArray(bookmarks))

    /** Salinan dengan id halaman baru dari [map] (yang tidak ada di sana tetap) dan id sendiri yang baru. */
    fun remapped(map: Map<String, String>): PageExtras {
        fun p(id: String) = map[id] ?: id
        fun id() = UUID.randomUUID().toString()
        return PageExtras(
            tapes.map { it.copy(id = id(), pageId = p(it.pageId)) },
            cards.map { it.copy(id = id(), front = it.front.copy(pageId = p(it.front.pageId)), back = it.back.copy(pageId = p(it.back.pageId))) },
            outline.map { it.copy(pageId = p(it.pageId)) },
            links.map { it.copy(id = id(), pageId = p(it.pageId), target = p(it.target)) },
            bookmarks.map(::p),
        )
    }

    companion object {
        fun fromJson(o: JSONObject?): PageExtras = if (o == null) PageExtras() else PageExtras(
            Tapes.parse(o.optJSONArray("tapes") ?: JSONArray()),
            Flashcards.fromJson(o.optJSONArray("cards")?.toString()),
            (o.optJSONArray("outline") ?: JSONArray()).let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { OutlineEntry(it.optString("page"), it.optString("title"), it.optInt("level")) }
            },
            (o.optJSONArray("links") ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { linkFromJson(it) } } },
            (o.optJSONArray("bookmarks") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } },
        )

        /**
         * Data halaman [ids] di buku [nb]. [closed] = hanya kartu dan tautan yang kedua ujungnya termasuk [ids]
         * (untuk disalin ke buku lain); kalau tidak, cukup salah satu ujungnya (untuk Sampah).
         */
        fun of(notebooks: NotebookStore, nb: Notebook, ids: Set<String>, closed: Boolean): PageExtras {
            fun pair(a: String, b: String) = if (closed) a in ids && b in ids else a in ids || b in ids
            return PageExtras(
                Tapes.load(notebooks.tapesFile(nb.id)).filter { it.pageId in ids },
                Flashcards.load(notebooks.cardsFile(nb.id)).filter { pair(it.front.pageId, it.back.pageId) },
                nb.outline.filter { it.pageId in ids },
                nb.links.filter { pair(it.pageId, it.target) },
                nb.bookmarks.filter { it in ids },
            )
        }
    }
}

/** Menyalin dan memindahkan halaman antarbuku. Semua fungsi memblokir. */
object PageTransfer {
    /** Salin [ids] (urut seperti di buku asal) ke akhir [to], beserta selotip, kartu, judul, dan tautannya. */
    fun copy(store: ArtworkStore, notebooks: NotebookStore, from: Notebook, ids: List<String>, to: Notebook): Notebook = copied(store, notebooks, from, ids, to).first

    /** Kedua: id halaman lama ke id salinannya. */
    private fun copied(store: ArtworkStore, notebooks: NotebookStore, from: Notebook, ids: List<String>, to: Notebook): Pair<Notebook, Map<String, String>> {
        val ordered = from.pages.filter { it in ids.toSet() }
        if (ordered.isEmpty()) return to to emptyMap()
        val map = LinkedHashMap<String, String>()
        try {
            for (id in ordered) map[id] = store.copyPage(id, to.id)
        } catch (e: Exception) {
            // Penyimpanan penuh di tengah jalan: buku tujuan belum berubah, buang salinan yang terlanjur dibuat.
            map.values.forEach { store.delete(it) }
            throw e
        }
        val extras = PageExtras.of(notebooks, from, ordered.toSet(), closed = true).remapped(map)
        attach(notebooks, to.id, extras)
        val changed = extras.outline.isNotEmpty() || extras.links.isNotEmpty() || extras.bookmarks.isNotEmpty()
        return notebooks.commit(to, to.copy(
            pages = to.pages + map.values, outline = to.outline + extras.outline,
            links = (to.links + extras.links).take(PageLinks.MAX_PER_BOOK), bookmarks = to.bookmarks + extras.bookmarks,
            outlineUpdatedAt = if (changed) maxOf(System.currentTimeMillis(), to.outlineUpdatedAt + 1) else to.outlineUpdatedAt,
        )) to map
    }

    /** Pindahkan [ids]; minimal satu halaman harus tetap di [from]. Mengembalikan (buku asal, buku tujuan). */
    fun move(store: ArtworkStore, notebooks: NotebookStore, from: Notebook, ids: List<String>, to: Notebook): Pair<Notebook, Notebook> {
        val gone = from.pages.filter { it in ids.toSet() }
        require(gone.size < from.pages.size) { "Minimal satu halaman harus tetap di buku asal" }
        val (target, map) = copied(store, notebooks, from, gone, to)
        // Pengingat ikut halamannya. Saat disalin tidak: nanti berbunyi dua kali.
        val going = Reminders.load(notebooks.remindersFile(from.id)).filter { it.pageId in map }
        if (going.isNotEmpty()) {
            Reminders.update(notebooks.remindersFile(target.id)) { all -> all + going.map { it.copy(pageId = map.getValue(it.pageId)) } }
            Reminders.update(notebooks.remindersFile(from.id)) { all -> all.filterNot { it.pageId in map } }
        }
        val left = notebooks.commit(from, from.copy(pages = from.pages.filter { it !in gone }))
        gone.forEach { store.delete(it) }
        return left to target
    }

    /** Tambahkan selotip dan kartu ke file buku [nbId]. */
    fun attach(notebooks: NotebookStore, nbId: String, extras: PageExtras) {
        if (extras.tapes.isNotEmpty()) notebooks.tapesFile(nbId).let { f -> Tapes.save(f, (Tapes.load(f) + extras.tapes).take(Tapes.MAX_PER_NOTEBOOK)) }
        if (extras.cards.isNotEmpty()) notebooks.cardsFile(nbId).let { f ->
            val before = Flashcards.load(f)
            Flashcards.commit(f, before, (before + extras.cards).take(Flashcards.MAX_PER_NOTEBOOK))
        }
    }
}

/** Pindahkan folder; menyalin hanya bila rename tidak bisa. */
internal fun moveDir(from: File, to: File) {
    to.parentFile?.mkdirs()
    if (from.renameTo(to)) return
    if (!from.copyRecursively(to, overwrite = true)) throw IOException("Gagal memindahkan ${from.name}")
    from.deleteRecursively()
}
