package com.drawpaint.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Satu tanda tanya di halaman. [key] mengenali goresannya di semua perangkat. */
data class Question(val key: String, val l: Float, val t: Float, val r: Float, val b: Float) {
    fun box() = floatArrayOf(l, t, r, b)
    val height get() = b - t
}

/** Tanda tanya di halaman [pageIndex] buku [book]; [mark] = tulisan yang dibuat saat rekaman berjalan di dekatnya. */
class OpenQuestion(val book: Notebook, val pageIndex: Int, val pageId: String, val question: Question, val mark: AudioMark?)

/**
 * "?" yang ditulis sendirian di pinggir catatan: bagian yang belum jelas dan mau dicari jawabannya. Dikenali dari bentuk
 * goresannya, jadi tidak perlu internet, model bahasa, atau ditandai dulu. "?" di ujung kalimat tidak dihitung.
 */
object Questions {
    const val MAX_CLEARED = 1000
    internal const val FILE = "questions.json"
    /** Naikkan saat aturan pengenalannya berubah, supaya halaman lama dibaca ulang. */
    private const val RULES = 1

    /** Tinggi terkecil dan terbesar (px halaman) yang masih dianggap tulisan. */
    private const val MIN_H = 14f
    private const val MAX_H = 900f
    /** Jarak ke tulisan di kiri-kanannya, dalam tinggi tanda tanyanya. */
    private const val ALONE = 0.8f

    // ---------------------------------------------------------------- mengenali bentuknya

    fun find(strokes: List<LoggedStroke>): List<Question> {
        val ink = strokes.filter { it.count > 0 }
        val pairs = pairs(ink)
        if (pairs.isEmpty()) return emptyList()
        val own = pairs.flatMapTo(HashSet()) { listOf(it.first, it.second) }
        val found = pairs.mapNotNull { (hook, dot) ->
            val a = ink[hook].bounds; val d = ink[dot].bounds
            val q = Question(key(ink[hook]), min(a[0], d[0]), a[1], max(a[2], d[2]), max(a[3], d[3]))
            if (ink.indices.any { it !in own && near(ink[it], q) }) null else q
        }
        // "??" adalah satu tanda.
        val out = ArrayList<Question>()
        for (q in found.sortedWith(compareBy({ it.t }, { it.l }))) {
            val i = out.indexOfFirst { o -> min(o.b, q.b) - max(o.t, q.t) > 0 && max(o.l, q.l) - min(o.r, q.r) < max(o.height, q.height) }
            if (i < 0) out.add(q) else out[i] = out[i].let { it.copy(l = min(it.l, q.l), t = min(it.t, q.t), r = max(it.r, q.r), b = max(it.b, q.b)) }
        }
        return out
    }

    /** Lengkung dan titiknya, belum dilihat apakah sendirian. */
    private fun pairs(ink: List<LoggedStroke>) = ink.indices.mapNotNull { i -> if (isHook(ink[i])) dotFor(ink, i)?.let { i to it } else null }

    private fun key(s: LoggedStroke): String {
        fun tenth(v: Float) = Math.round(v * 10f)
        // Halaman lama (piksel) tidak menyimpan benih goresan: dikenali dari ujung-ujungnya.
        return if (s.seed != 0L) "s" + java.lang.Long.toHexString(s.seed) + "-" + s.count
        else "p" + s.count + "-" + tenth(s.x(0)) + "-" + tenth(s.y(0)) + "-" + tenth(s.x(s.count - 1)) + "-" + tenth(s.y(s.count - 1))
    }

    /** Lengkung tanda tanya: mulai di kiri atas, menggembung ke kanan, lalu turun dan berakhir di tengah bawah. */
    private fun isHook(s: LoggedStroke): Boolean {
        if (s.count < 5) return false
        val box = s.bounds
        val w = box[2] - box[0]; val h = box[3] - box[1]
        if (h < MIN_H || h > MAX_H || w < h * 0.25f || w > h * 1.15f) return false
        fun nx(i: Int) = (s.x(i) - box[0]) / w
        fun ny(i: Int) = (s.y(i) - box[1]) / h
        val last = s.count - 1
        if (nx(0) > 0.55f || ny(0) > 0.6f) return false
        if (ny(last) < 0.8f || nx(last) > 0.86f) return false
        var top = 0; var right = 0
        for (i in 0..last) { if (ny(i) < ny(top)) top = i; if (nx(i) > nx(right)) right = i }
        // Angka 7 dan 1 paling kanan tepat di puncaknya, angka 2 di ujung bawahnya.
        if (right <= top || ny(right) !in 0.07f..0.68f) return false
        // Kembali ke kiri setelah gembungnya, dan tidak naik lagi ke atas (angka 9, huruf e).
        if (1f - nx(last) < 0.12f) return false
        var low = ny(right)
        for (i in right..last) { if (ny(i) < low - 0.18f) return false; low = max(low, ny(i)) }
        // Awalnya terbuka: jauh dari ekornya, tidak menutup seperti huruf D atau angka 0.
        return abs(ny(last) - ny(0)) > 0.3f
    }

    /** Titik di bawah lengkung [i], yang ditulis tepat sesudahnya. */
    private fun dotFor(ink: List<LoggedStroke>, i: Int): Int? {
        val a = ink[i].bounds
        val h = a[3] - a[1]
        val endX = ink[i].x(ink[i].count - 1)
        return (i + 1..min(i + 2, ink.lastIndex)).firstOrNull { k ->
            val d = ink[k].bounds
            val cx = (d[0] + d[2]) / 2f; val cy = (d[1] + d[3]) / 2f
            max(d[2] - d[0], d[3] - d[1]) <= h * 0.32f && abs(cx - endX) <= h * 0.38f && cy > a[3] + h * 0.02f && d[1] < a[3] + h * 0.7f
        }
    }

    /** [s] menyentuh daerah di kiri atau kanan tanda tanyanya. Lingkaran atau kotak yang mengurungnya dari jauh tidak. */
    private fun near(s: LoggedStroke, q: Question): Boolean {
        val pad = q.height * ALONE
        val l = q.l - pad; val r = q.r + pad
        val o = s.bounds
        if (o[2] < l || o[0] > r || o[3] < q.t || o[1] > q.b) return false
        if (o[0] < q.l && o[2] > q.r && o[1] < q.t && o[3] > q.b) return false
        return (0 until s.count).any { s.x(it) in l..r && s.y(it) in q.t..q.b }
    }

    // ---------------------------------------------------------------- semua halaman

    /** Tanda tanya di halaman [pageId]; hasilnya disimpan dan dibaca ulang hanya kalau halamannya berubah. Memblokir. */
    fun onPage(store: ArtworkStore, pageId: String): List<Question> {
        val sig = "$RULES:" + File(store.dir(pageId), "strokes.bin").length() + ":" + store.meta(pageId).updatedAt
        val file = File(store.dir(pageId), FILE)
        if (file.exists()) runCatching {
            val o = JSONObject(file.readText())
            if (o.optString("sig") == sig) return fromJson(o.getJSONArray("q"))
        }
        val found = find(HandwritingIndex.visibleInk(store, pageId) { all -> pairs(all.filter { it.count > 0 }).isNotEmpty() })
        runCatching { file.writeText(JSONObject().put("sig", sig).put("q", toJson(found)).toString()) } // cache saja, boleh gagal
        return found
    }

    /** Semua yang belum jelas di [books], urut buku lalu halaman. Buku terkunci dilewati, kecuali [open] yang sedang dibuka. */
    fun collect(store: ArtworkStore, notebooks: NotebookStore, books: List<Notebook>, open: String? = null, alive: () -> Boolean = { true }): List<OpenQuestion> {
        val out = ArrayList<OpenQuestion>()
        for (nb in books) {
            if (nb.locked && nb.id != open) continue
            val cleared = loadCleared(notebooks.clearedFile(nb.id)).toSet()
            var marks: List<AudioMark>? = null
            nb.pages.forEachIndexed { i, pageId ->
                if (!alive()) return out
                val list = runCatching { onPage(store, pageId) }.getOrDefault(emptyList()).filter { it.key !in cleared }
                if (list.isEmpty()) return@forEachIndexed
                val all = marks ?: (if (nb.recordings.isEmpty()) emptyList() else notebooks.marks(nb)).also { marks = it }
                list.forEach { out.add(OpenQuestion(nb, i, pageId, it, moment(all, nb.recordings, pageId, it))) }
            }
        }
        return out
    }

    /** Detik rekaman saat tanda tanyanya ditulis; kalau ditulis setelah rekamannya selesai, tulisan terdekat di sampingnya. */
    fun moment(marks: List<AudioMark>, recordings: List<Recording>, pageId: String, q: Question): AudioMark? {
        val ids = recordings.mapTo(HashSet()) { it.id }
        val here = marks.filter { it.pageId == pageId && it.recordingId in ids }
        here.firstOrNull { it.contains((q.l + q.r) / 2f, (q.t + q.b) / 2f, 0f) && it.r - it.l < q.height * 1.6f }?.let { return it }
        return here.map { it to gapY(it, q) }.filter { it.second <= q.height }.minWithOrNull(compareBy({ it.second }, { gapX(it.first, q) }))?.first
    }

    private fun gapY(m: AudioMark, q: Question) = max(0f, max(m.t, q.t) - min(m.b, q.b))
    private fun gapX(m: AudioMark, q: Question) = max(0f, max(m.l, q.l) - min(m.r, q.r))

    /** Potongan halaman untuk daftarnya: tanda tanya beserta tulisan di sebaris dengannya. [w] 0 = halamannya tidak bertepi. */
    fun around(q: Question, w: Int, h: Int): FloatArray {
        val size = q.height.coerceIn(30f, 200f)
        val cy = (q.t + q.b) / 2f
        val half = size * 2.2f
        val wide = half * 2f * 3.4f
        // Tulisannya biasanya di sisi halaman yang lebih lapang.
        val l = if ((q.l + q.r) / 2f < w / 2f) q.l - size * 0.6f else q.r + size * 0.6f - wide
        if (w == 0) return floatArrayOf((q.l + q.r - wide) / 2f, cy - half, (q.l + q.r + wide) / 2f, cy + half)
        val left = l.coerceIn(0f, max(0f, w - wide))
        val top = (cy - half).coerceIn(0f, max(0f, h - half * 2f))
        return floatArrayOf(left, top, min(left + wide, w.toFloat()), min(top + half * 2f, h.toFloat()))
    }

    // ---------------------------------------------------------------- yang sudah jelas

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun parseCleared(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.length in 1..80 }.distinct().takeLast(MAX_CLEARED)

    fun loadCleared(file: File): List<String> =
        if (!file.exists()) emptyList() else parseCleared(runCatching { JSONArray(file.readText()) }.getOrNull())

    @Synchronized
    fun updateCleared(file: File, change: (List<String>) -> List<String>): List<String> {
        val before = loadCleared(file)
        val after = change(before).distinct().takeLast(MAX_CLEARED)
        if (after == before) return before
        file.parentFile?.mkdirs()
        file.writeText(JSONArray(after).toString())
        _version.value++
        return after
    }

    private fun toJson(all: List<Question>) = JSONArray().apply {
        all.forEach { put(JSONArray().put(it.key).put(it.l.toDouble()).put(it.t.toDouble()).put(it.r.toDouble()).put(it.b.toDouble())) }
    }

    private fun fromJson(a: JSONArray) = (0 until a.length()).map { i ->
        val q = a.getJSONArray(i)
        Question(q.getString(0), q.getDouble(1).toFloat(), q.getDouble(2).toFloat(), q.getDouble(3).toFloat(), q.getDouble(4).toFloat())
    }
}
