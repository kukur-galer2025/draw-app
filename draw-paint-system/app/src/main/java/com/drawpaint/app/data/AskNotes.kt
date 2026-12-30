package com.drawpaint.app.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.ln

/**
 * Halaman mana yang mungkin menjawab sebuah pertanyaan. Dicari di perangkat, dari semua tulisan yang bisa dibaca di sana, supaya
 * hanya halaman yang cocok (dan disetujui pengguna) yang dikirim ke layanan AI.
 */
object AskNotes {
    /** Banyaknya halaman yang langsung dicentang. */
    const val PICKED = 6
    /** Halaman yang nilainya di bawah sekian dari yang terbaik tidak langsung dicentang. */
    private const val WEAK = 0.35

    class Page(val notebook: Notebook, val index: Int, val id: String, val lines: List<TextLine>) {
        val text get() = lines.joinToString("\n") { it.text.trim() }
        /** Semua kemungkinan bacaan tulisan tangannya ikut dicocokkan. */
        internal val searchable by lazy { TextMatch.normalize(lines.joinToString("\n") { it.candidates.joinToString(" ") }) }
    }

    /** [line] = baris yang paling cocok. */
    class Found(val page: Page, val score: Double, val line: TextLine?)

    private val FILLER = ("yang dan atau di ke dari untuk dengan pada adalah itu ini apa apakah siapa kapan dimana mana kenapa mengapa bagaimana gimana berapa " +
        "saya aku kamu kita kami dia mereka ada tidak bukan jika kalau bila agar supaya juga akan sudah belum bisa dapat dalam oleh sebagai tentang tadi kemarin " +
        "catatan catatanku halaman buku tolong sebutkan jelaskan tuliskan maksud arti sih ya nya dong saja lagi seperti antara " +
        "the a an of to in on at for with by from and or is are was were be been do does did what which who whom when where why how my me i you we they it its this that these those " +
        "there not can could should would will about as if notes note page book please tell explain list have has had").split(' ').toSet()
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val ENDING = Regex("(nya|kah|lah|pun)$")

    /** Kata yang dicari dari [question], tanpa kata tanya dan kata sambung. */
    fun words(question: String): List<String> = WORD.findAll(TextMatch.normalize(question)).map { it.value }.filter { it.length > 1 && it !in FILLER }
        .map { w -> ENDING.replace(w, "").takeIf { it.length > 3 } ?: w }.filter { it !in FILLER }.distinct().toList()

    /** Seberapa sering [word] muncul: utuh di awal kata bernilai penuh, di tengah kata separuh. Kata pendek harus persis. */
    internal fun count(text: String, word: String): Double {
        var n = 0.0
        var at = text.indexOf(word)
        while (at >= 0) {
            val starts = at == 0 || !text[at - 1].isLetterOrDigit()
            val end = at + word.length
            val ends = end == text.length || !text[end].isLetterOrDigit()
            if (word.length <= 3) { if (starts && ends) n += 1 } else n += if (starts) 1.0 else 0.5
            at = text.indexOf(word, end)
        }
        return n
    }

    /** [pages] yang memuat [words], yang paling cocok dulu. Kata yang jarang lebih menentukan daripada yang ada di mana-mana. */
    fun rank(pages: List<Page>, words: List<String>): List<Found> {
        if (words.isEmpty()) return emptyList()
        val counts = pages.map { p -> DoubleArray(words.size) { count(p.searchable, words[it]) } }
        val weight = DoubleArray(words.size) { w -> ln(1.0 + pages.size.toDouble() / (1 + counts.count { it[w] > 0 })) + 0.1 }
        return pages.mapIndexedNotNull { i, p ->
            val c = counts[i]
            val hit = c.count { it > 0 }
            if (hit == 0) return@mapIndexedNotNull null
            val sum = words.indices.sumOf { w -> if (c[w] > 0) weight[w] * (1 + ln(1 + c[w])) else 0.0 }
            val line = p.lines.maxByOrNull { l -> TextMatch.normalize(l.candidates.joinToString(" ")).let { t -> words.indices.sumOf { w -> if (count(t, words[w]) > 0) weight[w] else 0.0 } } }
            Found(p, sum * (0.5 + 0.5 * hit / words.size), line)
        }.sortedByDescending { it.score }
    }

    /** Yang langsung dicentang dari hasil [rank]. */
    fun picked(found: List<Found>): Set<String> {
        val top = found.firstOrNull()?.score ?: return emptySet()
        return found.take(PICKED).filter { it.score >= top * WEAK }.mapTo(LinkedHashSet()) { it.page.id }
    }

    /** Baca semua halaman [books] yang berisi tulisan. [onProgress] (selesai, total) untuk halaman yang baru pertama kali dibaca. */
    suspend fun read(store: ArtworkStore, books: List<Notebook>, rec: HandwritingRecognizer?, reader: PictureReader, onProgress: (Int, Int) -> Unit): List<Page> {
        fun fresh(id: String) = rec != null && HandwritingIndex.needsIndex(store, id, rec.language) || PictureText.unread(store, id)
        val todo = books.flatMap { it.pages }.filterTo(HashSet(), ::fresh)
        var done = 0
        return books.flatMap { nb ->
            val spoken = HandwritingIndex.spoken(store, nb)
            nb.pages.mapIndexedNotNull { i, id ->
                currentCoroutineContext().ensureActive()
                val ink = if (rec != null) runCatching { HandwritingIndex.page(store, id, rec) }.getOrNull() else HandwritingIndex.fresh(store, id)
                currentCoroutineContext().ensureActive()
                val lines = TypedText.of(store, id) + PdfText.load(store.dir(id)) + PictureText.of(store, id, nb.paper, reader) + ink?.lines.orEmpty() + spoken[id].orEmpty()
                if (id in todo) onProgress(++done, todo.size)
                if (lines.isEmpty()) null else Page(nb, i, id, lines)
            }
        }
    }
}
