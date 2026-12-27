package com.drawpaint.app.data

/**
 * Beberapa hal bisa mengubah satu buku pada saat yang hampir sama: editor, sinkron, rekaman, dan Sampah. Masing-masing
 * menghitung hasilnya dari salinan yang ia pegang, jadi menyimpan hasil itu apa adanya akan membuang perubahan yang lain
 * (halaman yang baru ditambahkan, misalnya). Yang disimpan karena itu hanya selisihnya, diterapkan ke keadaan terbaru.
 */
internal object NotebookMerge {
    /** Perubahan dari [from] ke [to], diterapkan pada [now]. */
    fun rebase(from: Notebook, to: Notebook, now: Notebook): Notebook {
        if (from == now) return to
        fun <T> pick(field: (Notebook) -> T): T = if (field(to) != field(from)) field(to) else field(now)
        fun newest(field: (Notebook) -> Long) = if (field(to) != field(from)) maxOf(field(to), field(now)) else field(now)
        return now.copy(
            name = pick { it.name }, paper = pick { it.paper },
            // Buku tidak pernah dibiarkan tanpa halaman, juga bila dua pihak menghapus halaman yang berbeda.
            pages = list(from.pages, to.pages, now.pages) { it }.ifEmpty { now.pages },
            updatedAt = maxOf(to.updatedAt, now.updatedAt),
            recordings = list(from.recordings, to.recordings, now.recordings, both = { a, b, c ->
                c.copy(label = if (b.label != a.label) b.label else c.label, durationMs = if (b.durationMs != a.durationMs) b.durationMs else c.durationMs)
            }) { it.id },
            folder = pick { it.folder }, favorite = pick { it.favorite }, locked = pick { it.locked }, schedule = pick { it.schedule },
            exams = pick { it.exams }, template = pick { it.template }, cover = pick { it.cover }, source = pick { it.source },
            tags = list(from.tags, to.tags, now.tags) { it },
            outline = list(from.outline, to.outline, now.outline) { it.pageId },
            links = list(from.links, to.links, now.links) { it.id },
            bookmarks = list(from.bookmarks, to.bookmarks, now.bookmarks) { it },
            shelfUpdatedAt = newest { it.shelfUpdatedAt }, outlineUpdatedAt = newest { it.outlineUpdatedAt },
        )
    }

    /**
     * Hal yang sama untuk satu daftar: yang ditambah, dibuang, dan diurutkan ulang di antara [from] dan [to] dilakukan pada
     * [now]. Isi yang berubah di kedua sisi disatukan [both] (lama, milik [to], milik [now]).
     */
    fun <T, K> list(from: List<T>, to: List<T>, now: List<T>, both: (T, T, T) -> T = { _, b, _ -> b }, key: (T) -> K): List<T> {
        if (from == now) return to
        if (from == to) return now
        val old = from.associateBy(key); val mine = to.associateBy(key); val theirs = now.associateBy(key)
        val kept = now.map(key).filter { it !in old || it in mine }
        // Yang sudah dibuang pihak lain tidak dihidupkan lagi.
        val wanted = to.map(key).filter { it in theirs || it !in old }
        val sorted = from.map(key).filter { it in mine } != to.map(key).filter { it in old }
        val order = if (sorted) weave(wanted, kept) else weave(kept, wanted)
        return order.map { k ->
            val a = old[k]; val b = mine[k]; val c = theirs[k]
            when {
                b == null -> c!!
                c == null -> b
                a == null || b == a -> c
                c == a -> b
                else -> both(a, b, c)
            }
        }
    }

    /** [base] ditambah isi [more] yang belum ada, masing-masing tepat setelah tetangga kirinya di [more]. */
    private fun <K> weave(base: List<K>, more: List<K>): List<K> {
        val out = base.toMutableList()
        val has = base.toHashSet()
        var left: K? = null
        for (k in more) {
            if (has.add(k)) out.add(if (left == null) 0 else out.indexOf(left) + 1, k)
            left = k
        }
        return out
    }
}
