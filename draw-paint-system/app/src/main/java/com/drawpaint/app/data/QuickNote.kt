package com.drawpaint.app.data

import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.tr

/** Catatan cepat: satu buku khusus, tiap kali dibuka langsung siap menulis di halaman kosong. */
object QuickNote {
    private const val NAME = "Catatan cepat"

    /** Buku catatan cepat dan halaman kosongnya (halaman terakhir dipakai lagi kalau memang belum ditulisi). Memblokir. */
    fun prepare(store: ArtworkStore, notebooks: NotebookStore, settings: AppSettings): Pair<Notebook, Int> {
        val book = book(store, notebooks, settings) ?: run {
            // A5: pas di layar HP tanpa memperbesar.
            val nb = notebooks.create(tr(NAME), PaperSpec(size = PaperSize.A5))
            settings.quickNoteId = nb.id
            return nb to 0
        }
        val last = book.pages.lastOrNull()
        if (last != null && store.isBlank(last) && !PendingOps.has(store, last)) return book to book.pages.lastIndex
        val (next, page) = notebooks.insertPage(book, book.pages.lastIndex)
        return next to next.pages.indexOf(page)
    }

    /**
     * Buku yang dipakai perangkat ini; kalau belum ada (HP baru, aplikasi dipasang ulang), buku catatan cepat milik
     * sendiri yang ikut terunduh dari cloud, supaya tidak ada dua.
     */
    private fun book(store: ArtworkStore, notebooks: NotebookStore, settings: AppSettings): Notebook? {
        settings.quickNoteId?.let { id -> runCatching { notebooks.load(id) }.getOrNull()?.let { return it } }
        return notebooks.list().firstOrNull { nb ->
            nb.name == tr(NAME) && !nb.locked && CloudLink.load(store, nb.id).let { it == null || it.role == CloudRole.OWNER }
        }?.also { settings.quickNoteId = it.id }
    }
}
