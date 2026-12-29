package com.drawpaint.app.data

import com.drawpaint.app.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Satu entri daftar isi. [level] 0 = bab, 1 = subbab. */
data class OutlineEntry(val pageId: String, val title: String, val level: Int = 0)

/** Tautan antarhalaman: area [l, t, r, b] (piksel halaman) di [pageId] yang membuka halaman [target]. */
data class PageLink(val id: String, val pageId: String, val l: Float, val t: Float, val r: Float, val b: Float, val target: String) {
    fun contains(x: Float, y: Float, pad: Float = 0f) = x >= l - pad && x <= r + pad && y >= t - pad && y <= b + pad
    fun box() = floatArrayOf(l, t, r, b)
}

/** JSON tautan dengan id halaman [page] dan [target] (lokal atau server). */
fun linkJson(l: PageLink, page: String, target: String): JSONObject = JSONObject()
    .put("id", l.id).put("page", page).put("target", target)
    .put("b", JSONArray().put(l.l.toDouble()).put(l.t.toDouble()).put(l.r.toDouble()).put(l.b.toDouble()))

/** Kebalikan [linkJson]; [mapPage] menerjemahkan id halaman (mis. server -> lokal), null = lewati. */
fun linkFromJson(o: JSONObject, mapPage: (String) -> String? = { it }): PageLink? {
    val page = mapPage(o.optString("page")) ?: return null
    val target = mapPage(o.optString("target")) ?: return null
    val b = o.optJSONArray("b") ?: return null
    if (b.length() != 4) return null
    return PageLink(o.optString("id").ifEmpty { return null }, page,
        b.optDouble(0).toFloat(), b.optDouble(1).toFloat(), b.optDouble(2).toFloat(), b.optDouble(3).toFloat(), target)
}

/**
 * Tautan antarhalaman. Ikut daftar isi: milik buku, terlihat semua anggota, dan tersinkron bersamanya
 * (mengubah tautan menaikkan [Notebook.outlineUpdatedAt]).
 */
object PageLinks {
    const val MAX_PER_BOOK = 500
    /** Area lebih kecil dari ini (px) diperbesar supaya tetap mudah diketuk. */
    private const val MIN_SIDE = 48f

    fun on(nb: Notebook, pageId: String): List<PageLink> =
        nb.links.filter { it.pageId == pageId && it.target in nb.pages }

    /** Halaman lain yang menautkan ke [pageId], urut letaknya di buku; satu tautan (yang teratas) untuk tiap halaman. */
    fun to(nb: Notebook, pageId: String): List<PageLink> {
        val by = nb.links.filter { it.target == pageId && it.pageId != pageId }.groupBy { it.pageId }
        return nb.pages.mapNotNull { p -> by[p]?.minBy { it.t } }
    }

    fun add(nb: Notebook, pageId: String, bounds: FloatArray, target: String): Notebook {
        if (pageId !in nb.pages || target !in nb.pages || target == pageId) return nb
        var (l, t, r, b) = listOf(bounds[0], bounds[1], bounds[2], bounds[3])
        if (r - l < MIN_SIDE) { val c = (l + r) / 2f; l = c - MIN_SIDE / 2f; r = c + MIN_SIDE / 2f }
        if (b - t < MIN_SIDE) { val c = (t + b) / 2f; t = c - MIN_SIDE / 2f; b = c + MIN_SIDE / 2f }
        val link = PageLink("ln_" + UUID.randomUUID().toString().take(12), pageId, l, t, r, b, target)
        return nb.copy(links = (nb.links + link).takeLast(MAX_PER_BOOK), outlineUpdatedAt = System.currentTimeMillis())
    }

    fun remove(nb: Notebook, id: String): Notebook =
        nb.copy(links = nb.links.filter { it.id != id }, outlineUpdatedAt = System.currentTimeMillis())

    /** Tautan terkecil di titik (x, y) halaman [pageId]; null bila tidak ada. */
    fun hit(nb: Notebook, pageId: String, x: Float, y: Float, pad: Float): PageLink? =
        on(nb, pageId).filter { it.contains(x, y, pad) }.minByOrNull { (it.r - it.l) * (it.b - it.t) }

    /** Kotak [l, t, r, b] dari mask seleksi (lebar [w], 0 = di luar); null bila kosong. */
    fun maskBounds(mask: ByteArray, w: Int, h: Int): FloatArray? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (mask[row + x].toInt() != 0) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    b = y
                }
            }
        }
        return if (r < 0) null else floatArrayOf(l.toFloat(), t.toFloat(), r + 1f, b + 1f)
    }
}

/** Saringan rak buku catatan. */
sealed interface ShelfFilter {
    data object All : ShelfFilter
    data object Favorites : ShelfFilter
    /** Buku tulis, tanpa papan tulis dan dokumen impor. */
    data object Books : ShelfFilter
    data object Boards : ShelfFilter
    /** PDF, PowerPoint, Word, dan hasil pindai. */
    data object Documents : ShelfFilter
    /** Buku langsung di dalam folder [path] ("" = di luar folder); saat mencari, isi subfoldernya ikut. */
    data class Folder(val path: String) : ShelfFilter
    data class Tag(val name: String) : ShelfFilter
}

enum class ShelfSort(val label: String) { RECENT(tr("Terakhir diubah")), NAME(tr("Nama A–Z")), CREATED(tr("Tanggal dibuat")) }

/** Kelompok waktu di "Terbaru". */
enum class RecentGroup(val label: String) {
    TODAY(tr("Hari ini")), YESTERDAY(tr("Kemarin")), WEEK(tr("7 hari terakhir")), MONTH(tr("30 hari terakhir")), OLDER(tr("Lebih lama"));

    companion object {
        fun of(time: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): RecentGroup {
            val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(time).atZone(zone).toLocalDate(), today)
            return when { days <= 0 -> TODAY; days == 1L -> YESTERDAY; days < 7 -> WEEK; days < 30 -> MONTH; else -> OLDER }
        }
    }
}

/** Logika rak murni (tanpa Android) supaya bisa diuji unit. */
object Shelf {
    const val MAX_TAGS = 12
    const val MAX_NAME = 40

    fun cleanFolder(name: String) = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME)

    /** Pemisah: koma, titik koma, baris baru, atau '#'. "#Kalkulus, UTS semester 3" -> [kalkulus, uts-semester-3]. */
    fun parseTags(text: String): List<String> = text.split(Regex("[,;#\\n]+"))
        .map(::normalizeTag).filter { it.isNotEmpty() }.distinct().take(MAX_TAGS)

    fun normalizeTag(t: String) = t.trim().removePrefix("#").trim().lowercase()
        .replace(Regex("\\s+"), "-").replace(Regex("[^\\p{L}\\p{N}_-]"), "").take(30)

    fun tags(books: List<Notebook>): List<Pair<String, Int>> = books.flatMap { it.tags }.groupingBy { it }.eachCount().toList()
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

    /** [deep] = isi subfolder ikut (saat mencari). */
    fun matches(nb: Notebook, filter: ShelfFilter, deep: Boolean = false) = when (filter) {
        ShelfFilter.All -> true
        ShelfFilter.Favorites -> nb.favorite
        ShelfFilter.Books -> !nb.isDocument && !nb.isBoard
        ShelfFilter.Boards -> nb.isBoard
        ShelfFilter.Documents -> nb.isDocument
        is ShelfFilter.Folder -> Folders.normalize(nb.folder).let { if (deep) Folders.isUnder(it, filter.path) else it == filter.path }
        is ShelfFilter.Tag -> filter.name in nb.tags
    }

    fun <T> order(sort: ShelfSort, name: (T) -> String, updated: (T) -> Long, created: (T) -> Long): Comparator<T> = when (sort) {
        ShelfSort.RECENT -> compareByDescending(updated)
        ShelfSort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER, name)
        ShelfSort.CREATED -> compareByDescending(created)
    }

    /** Judul, tag, atau folder [nb] cocok dengan [query]. */
    fun found(nb: Notebook, query: String): Boolean {
        val q = TextMatch.normalize(query)
        return q.isEmpty() || TextMatch.normalize(nb.name).contains(q) || nb.tags.any { it.contains(q) } || TextMatch.normalize(nb.folder).contains(q)
    }

    /** Saring dan urutkan; favorit selalu di depan. */
    fun apply(books: List<Notebook>, filter: ShelfFilter, sort: ShelfSort, query: String = ""): List<Notebook> =
        books.filter { matches(it, filter, deep = query.isNotBlank()) && found(it, query) }
            .sortedWith(compareByDescending<Notebook> { it.favorite }.then(order(sort, Notebook::name, Notebook::updatedAt, Notebook::createdAt)))
}

/** Daftar isi buku catatan. */
object Outline {
    /** Entri diurutkan mengikuti urutan halaman. */
    fun sorted(nb: Notebook): List<OutlineEntry> {
        val index = nb.pages.withIndex().associate { it.value to it.index }
        return nb.outline.filter { it.pageId in index }.sortedBy { index[it.pageId] }
    }

    fun entry(nb: Notebook, pageId: String) = nb.outline.firstOrNull { it.pageId == pageId }

    /** Tandai/ubah judul halaman. Judul kosong = hapus tanda. */
    fun set(nb: Notebook, pageId: String, title: String, level: Int = 0): Notebook {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(80)
        val rest = nb.outline.filter { it.pageId != pageId }
        return nb.copy(outline = if (clean.isEmpty() || pageId !in nb.pages) rest else rest + OutlineEntry(pageId, clean, level.coerceIn(0, 1)),
            outlineUpdatedAt = System.currentTimeMillis())
    }

    fun remove(nb: Notebook, pageId: String) =
        nb.copy(outline = nb.outline.filter { it.pageId != pageId }, outlineUpdatedAt = System.currentTimeMillis())

    /** Bagian (bab) tempat sebuah halaman berada: entri terakhir pada atau sebelum halaman itu. */
    fun sectionOf(nb: Notebook, pageIndex: Int): OutlineEntry? {
        val index = nb.pages.withIndex().associate { it.value to it.index }
        return sorted(nb).lastOrNull { (index[it.pageId] ?: Int.MAX_VALUE) <= pageIndex }
    }

    /** Usulan judul dari baris pertama tulisan yang sudah dikenali (kalau ada). */
    fun suggest(text: PageText?): String = text?.lines?.firstOrNull { it.candidates.firstOrNull()?.isNotBlank() == true }
        ?.candidates?.first()?.trim()?.take(60).orEmpty()
}
