package com.drawpaint.app.data

import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Satu goresan, teks, atau foto dari teman yang belum kita lihat. [by] 0 = pengirimnya tidak diketahui pasti. */
data class NewInk(val page: String, val by: Long, val at: Long, val id: InkId, /** Sudah ditawarkan dan ditutup, jadi tidak ditawarkan lagi. */ val quiet: Boolean = false)

/**
 * Yang ditulis teman di satu buku bersama sejak kita terakhir membukanya: artworks/<buku>/news.jsonl. Yang dicatat hanya
 * penandanya; goresannya sendiri ada di halamannya. Berkasnya baru ada setelah buku ini pernah tersinkron utuh di sini, supaya
 * isi buku yang baru diikuti tidak semuanya dianggap baru.
 */
object News {
    private const val FILE = "news.jsonl"
    /** Yang terlama dilupakan lebih dulu. */
    const val MAX = 4000

    class Ledger(val items: List<NewInk> = emptyList(), val names: Map<Long, String> = emptyMap()) {
        /** Belum pernah ditawarkan. */
        val fresh get() = items.any { !it.quiet }
        operator fun plus(more: List<NewInk>): Ledger {
            val seen = items.mapTo(HashSet()) { it.page to it.id }
            return Ledger((items + more.filter { seen.add(it.page to it.id) }).takeLast(MAX), names)
        }
        fun named(more: Map<Long, String>) = Ledger(items, names + more)
        fun without(gone: Collection<NewInk>) = gone.mapTo(HashSet()) { it.page to it.id }.let { g -> Ledger(items.filter { (it.page to it.id) !in g }, names) }
        fun hushed() = Ledger(items.map { it.copy(quiet = true) }, names)
    }

    private fun file(store: ArtworkStore, book: String) = File(store.dir(book), FILE)

    fun started(store: ArtworkStore, book: String) = file(store, book).exists()

    /** Bukunya tidak dibagikan lagi. */
    @Synchronized fun stop(store: ArtworkStore, book: String) { file(store, book).delete() }

    @Synchronized fun read(store: ArtworkStore, book: String): Ledger {
        val f = file(store, book)
        if (!f.exists()) return Ledger()
        val names = HashMap<Long, String>()
        val items = ArrayList<NewInk>()
        // Baris terakhir bisa terpotong kalau aplikasinya mati saat menulis.
        f.forEachLine { line ->
            runCatching {
                if (line.startsWith("{")) JSONObject(line).let { o -> names[o.getLong("by")] = o.getString("name") }
                else if (line.startsWith("[")) items.add(entry(JSONArray(line)))
            }
        }
        return Ledger(names = names) + items
    }

    /** Tambahkan [more] di ujung berkasnya, tanpa menulis ulang yang sudah ada. */
    @Synchronized fun append(store: ArtworkStore, book: String, more: List<NewInk>) {
        if (more.isNotEmpty() && started(store, book)) file(store, book).appendText(more.joinToString("\n", "\n", "\n") { line(it).toString() })
    }

    @Synchronized fun write(store: ArtworkStore, book: String, l: Ledger) {
        val f = file(store, book)
        if (!store.dir(book).isDirectory) return
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.bufferedWriter().use { w ->
            for ((by, name) in l.names) if (l.items.any { it.by == by }) { w.write(JSONObject().put("by", by).put("name", name).toString()); w.newLine() }
            for (i in l.items) { w.write(line(i).toString()); w.newLine() }
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun line(i: NewInk) = JSONArray().put(i.page).put(i.by).put(i.at).put(if (i.quiet) 1 else 0)
        .put(i.id.seed).put(i.id.points).put(i.id.x).put(i.id.y).put(i.id.endX).put(i.id.endY)

    private fun entry(a: JSONArray) =
        NewInk(a.getString(0), a.getLong(1), a.getLong(2), InkId(a.getLong(4), a.getInt(5), a.getInt(6), a.getInt(7), a.getInt(8), a.getInt(9)), a.getInt(3) == 1)

    // ================================================================ dicocokkan dengan isi halamannya

    /** Goresan atau benda baru yang masih ada di halamannya. */
    class Found(val ink: NewInk, val stroke: VectorStroke, val layer: String)

    /** Satu halaman dengan yang baru di dalamnya, berurutan seperti ditulisnya. */
    class Page(val id: String, /** Dimulai dari 1. */ val number: Int, val found: List<Found>) {
        val authors get() = found.map { it.ink.by }.distinct()
        val last get() = found.maxOf { it.ink.at }
    }

    /** [pages] menurut urutan di buku. [gone] = tidak ada lagi di halamannya, misalnya sudah dihapus teman atau kita. */
    class Report(val pages: List<Page>, val gone: List<NewInk>)

    /** [waiting] = halaman yang goresannya belum semuanya masuk; yang tidak ditemukan di sana mungkin masih menunggu. */
    fun report(items: List<NewInk>, order: List<String>, waiting: (String) -> Boolean, strokes: (String) -> List<Pair<String, VectorStroke>>): Report {
        val gone = ArrayList<NewInk>()
        val byPage = items.groupBy { it.page }
        val pages = order.mapIndexedNotNull { i, page ->
            val list = byPage[page] ?: return@mapIndexedNotNull null
            val on = HashMap<InkId, Pair<String, VectorStroke>>()
            strokes(page).forEach { (layer, s) -> on.putIfAbsent(s.inkId, layer to s) }
            val found = list.mapNotNull { n -> on[n.id]?.let { (layer, s) -> Found(n, s, layer) } ?: run { if (!waiting(page)) gone.add(n); null } }
            if (found.isEmpty()) null else Page(page, i + 1, found)
        }
        byPage.filterKeys { it !in order }.values.forEach { gone.addAll(it) }
        return Report(pages, gone)
    }

    // ================================================================ kecepatan putar ulangnya

    /** Satu goresan dalam putar ulang: mulai dan selesai, dalam milidetik. */
    class Beat(val start: Int, val end: Int)

    private const val PER_MM = 9f
    private const val SHORTEST = 40f
    private const val LONGEST = 450f
    private const val LIFT = 35f
    private const val MOVE = 110f
    private const val THING = 380f
    /** Satu halaman tidak lebih lama dari ini, sebanyak apa pun isinya. */
    const val LIMIT = 12_000f

    /**
     * Kecepatannya seperti orang menulis cepat, dan dipadatkan kalau halamannya penuh. [lengths] = panjang tiap goresan dalam mm,
     * negatif = benda yang muncul sekaligus. [jump] = pena pindah ke tempat lain sebelum goresan itu. [limit] = lama paling banyak.
     */
    fun beats(lengths: List<Float>, limit: Float = LIMIT, jump: (Int) -> Boolean = { false }): List<Beat> {
        val gaps = lengths.indices.map { if (it == 0) 0f else if (jump(it)) MOVE else LIFT }
        val times = lengths.map { if (it < 0f) THING else (it * PER_MM).coerceIn(SHORTEST, LONGEST) }
        val total = gaps.sum() + times.sum()
        val k = if (total > limit) limit / total else 1f
        var at = 0f
        return lengths.indices.map { i ->
            val from = at + gaps[i] * k
            at = from + times[i] * k
            Beat(from.toInt(), maxOf(at.toInt(), from.toInt() + 1))
        }
    }
}
