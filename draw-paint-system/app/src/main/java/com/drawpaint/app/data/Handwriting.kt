package com.drawpaint.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ================================================================ log goresan (strokes.bin)

/** Satu goresan dari log halaman. [points] stride 5: x, y, tekanan, tilt, waktu (ms sejak awal goresan). */
class LoggedStroke(
    val layerId: String,
    val brushId: String,
    val color: Int,
    val size: Float,
    val erase: Boolean,
    val points: FloatArray,
    /** Benih goresan vektor; 0 = halaman lama yang tidak menyimpannya. */
    val seed: Long = 0L,
) {
    val count get() = points.size / 5
    fun x(i: Int) = points[i * 5]
    fun y(i: Int) = points[i * 5 + 1]

    /** Kotak pembatas: kiri, atas, kanan, bawah. */
    val bounds: FloatArray by lazy {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until count) { l = min(l, x(i)); r = max(r, x(i)); t = min(t, y(i)); b = max(b, y(i)) }
        floatArrayOf(l, t, r, b)
    }
}

object StrokeLogReader {
    private const val MAGIC = 0x44505354 // "DPST", sama dengan ArtworkStore

    fun read(file: File): List<LoggedStroke> {
        if (!file.exists()) return emptyList()
        val out = ArrayList<LoggedStroke>()
        DataInputStream(file.inputStream().buffered()).use { inp ->
            try {
                while (true) {
                    if (inp.readInt() != MAGIC) break // file rusak: berhenti di sini, pakai yang sudah terbaca
                    val layer = inp.readUTF(); val brush = inp.readUTF()
                    val color = inp.readInt(); val size = inp.readFloat(); inp.readFloat() // flow
                    val erase = inp.readBoolean()
                    val n = inp.readInt()
                    if (n < 0 || n > 200_000) break
                    val pts = FloatArray(n * 5) { inp.readFloat() }
                    if (n > 0) out.add(LoggedStroke(layer, brush, color, size, erase, pts))
                }
            } catch (_: EOFException) {
                // akhir file (atau goresan terakhir terpotong)
            }
        }
        return out
    }
}

// ================================================================ pengelompokan per baris

/** Satu baris tulisan: goresan urut waktu + kotak pembatas. */
class InkLine(val strokes: List<LoggedStroke>) {
    val bounds: FloatArray = run {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        strokes.forEach { s -> val o = s.bounds; l = min(l, o[0]); t = min(t, o[1]); r = max(r, o[2]); b = max(b, o[3]) }
        floatArrayOf(l, t, r, b)
    }
}

object InkLines {
    /** Bagian satu baris yang boleh dianggap potongan huruf dari baris di sampingnya. */
    private const val PIECES = 3
    /** Pusat baris diukur dari sekian goresan terdekat, supaya baris yang miring tetap satu baris. */
    private const val NEAR = 9

    /**
     * Kelompokkan goresan menjadi baris. Goresan masuk ke baris yang sejajar dan cukup dekat secara mendatar. Goresan pendek
     * (titik huruf i, tanda baca, palang huruf T, B, dan 5) baru dibagikan setelah semua baris ada, jadi huruf yang palangnya
     * ditulis lebih dulu tidak terpisah dari barisnya. Hasil urut dari atas ke bawah; goresan di dalam baris tetap urut waktu
     * (penting untuk pengenalan).
     */
    fun group(strokes: List<LoggedStroke>): List<InkLine> {
        if (strokes.isEmpty()) return emptyList()
        val box = strokes.map { it.bounds }
        fun height(i: Int) = box[i][3] - box[i][1]
        // Tinggi huruf khas: median tinggi goresan yang bukan titik.
        val heights = box.indices.map(::height).filter { it > 2f }.sorted()
        val h = (heights.getOrNull(heights.size / 2) ?: 20f).coerceAtLeast(8f)
        val short = BooleanArray(strokes.size) { height(it) < h * 0.35f }

        class Builder {
            val items = ArrayList<Int>()
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            fun add(i: Int) {
                val o = box[i]
                l = min(l, o[0]); t = min(t, o[1]); r = max(r, o[2]); b = max(b, o[3])
                items.add(i)
            }
            /** Pusat vertikal "badan" baris di sekitar [x]: dari goresan yang tingginya wajar. */
            fun centerY(x: Float): Float {
                val tall = items.filter { !short[it] }.ifEmpty { items }
                val src = if (tall.size <= NEAR) tall else tall.sortedBy { abs((box[it][0] + box[it][2]) / 2f - x) }.take(NEAR)
                return src.map { (box[it][1] + box[it][3]) / 2f }.sorted()[src.size / 2]
            }
        }

        /** Baris yang pusatnya paling dekat dengan goresan [i], paling jauh [tol] ke atas atau ke bawah. */
        fun nearest(i: Int, lines: List<Builder>, tol: Float): Builder? {
            val o = box[i]
            var best: Builder? = null
            var bestScore = Float.MAX_VALUE
            val y = (o[1] + o[3]) / 2f
            for (line in lines) {
                // Jarak horizontal ke baris (0 bila bertumpuk).
                val dx = max(0f, max(line.l - o[2], o[0] - line.r))
                if (dx > h * 8f || y < line.t - tol || y > line.b + tol) continue
                val dy = abs(y - line.centerY((o[0] + o[2]) / 2f))
                if (dy > tol) continue
                val score = dy + dx * 0.15f
                if (score < bestScore) { bestScore = score; best = line }
            }
            return best
        }
        fun touches(i: Int, j: Int, room: Float): Boolean {
            val a = box[i]; val b = box[j]
            return max(a[0] - b[2], b[0] - a[2]) <= room && max(a[1] - b[3], b[1] - a[3]) <= room
        }

        // Goresan setinggi huruf yang ditulis tepat sebelum dan sesudahnya.
        val before = IntArray(strokes.size) { -1 }; val after = IntArray(strokes.size) { -1 }
        for (i in 1 until strokes.size) before[i] = if (!short[i - 1]) i - 1 else before[i - 1]
        for (i in strokes.size - 2 downTo 0) after[i] = if (!short[i + 1]) i + 1 else after[i + 1]
        /** Yang ditulis berurutan dengan [i] dan menempel padanya: hampir pasti huruf yang sama. */
        fun mates(i: Int) = intArrayOf(before[i], after[i]).filter { it >= 0 && touches(i, it, h * 0.25f) }

        val lines = ArrayList<Builder>()
        val home = arrayOfNulls<Builder>(strokes.size)
        fun put(i: Int, line: Builder) { line.add(i); home[i] = line }
        for (i in strokes.indices) if (!short[i]) put(i, nearest(i, lines, h * 0.75f) ?: Builder().also { lines.add(it) })

        // Huruf tinggi yang ditulis beberapa kali angkat bisa terpotong: gabungkan ke tulisan yang menyambungnya atau yang
        // setinggi itu tepat di sampingnya.
        // Yang dibandingkan hanya tulisan di dekatnya, supaya dua baris miring yang tingginya bertumpuk tidak menyatu.
        for (piece in lines.filter { it.items.size <= PIECES }.sortedBy { it.items.size }) {
            var best = piece.items.flatMap { mates(it) }.mapNotNull { home[it] }.firstOrNull { it !== piece }
            var most = (piece.b - piece.t) * 0.6f
            if (best == null) for (line in lines) {
                if (line === piece || line.items.size < piece.items.size) continue
                val near = line.items.filter { box[it][0] <= piece.r + h * 2f && box[it][2] >= piece.l - h * 2f }
                if (near.isEmpty()) continue
                val shared = min(piece.b, near.maxOf { box[it][3] }) - max(piece.t, near.minOf { box[it][1] })
                if (shared >= most) { most = shared; best = line }
            }
            best?.let { line -> piece.items.forEach { put(it, line) }; lines.remove(piece) }
        }

        // Goresan pendek: ikut huruf yang ditulis tepat sebelum atau sesudahnya kalau menempel, lalu baris terdekat.
        val body = lines.toList()
        val loose = ArrayList<Int>()
        for (i in strokes.indices) {
            if (!short[i]) continue
            val line = mates(i).firstOrNull()?.let { home[it] } ?: nearest(i, body, h * 1.1f)
                ?: body.firstOrNull { l -> l.items.any { !short[it] && touches(i, it, h * 0.5f) } }
            if (line != null) put(i, line) else loose.add(i)
        }
        for (i in loose) put(i, nearest(i, lines.drop(body.size), h * 1.1f) ?: Builder().also { lines.add(it) })
        return lines.sortedWith(compareBy({ it.t + (it.b - it.t) / 2f }, { it.l })).map { l -> InkLine(l.items.sorted().map { strokes[it] }) }
    }
}

// ================================================================ teks halaman & pencarian

/**
 * Teks satu baris: kandidat terbaik dulu, plus kotak di halaman. [edges] = posisi mendatar batas tiap huruf (satu lebih banyak
 * dari hurufnya), hanya ada di teks PDF. [turn] = arah bacanya di halaman: 0 mendatar, 90 ke atas, 180 terbalik, 270 ke bawah.
 */
class TextLine(val candidates: List<String>, val bounds: FloatArray, val edges: FloatArray? = null, val turn: Int = 0) {
    val text get() = candidates.firstOrNull().orEmpty()
}

class PageText(val signature: String, val lines: List<TextLine>) {
    val text get() = lines.joinToString("\n") { it.text }

    fun toJson(): JSONObject = JSONObject().put("v", 1).put("sig", signature).put("lines", JSONArray().apply {
        lines.forEach { l ->
            put(JSONObject().put("c", JSONArray(l.candidates)).put("b", JSONArray().apply { l.bounds.forEach { put(it.toDouble()) } }))
        }
    })

    companion object {
        const val FILE = "text.json"

        fun fromJson(o: JSONObject): PageText? = runCatching {
            if (o.optInt("v") != 1) return null
            val a = o.getJSONArray("lines")
            PageText(o.getString("sig"), (0 until a.length()).map { i ->
                val l = a.getJSONObject(i)
                val c = l.getJSONArray("c"); val b = l.getJSONArray("b")
                TextLine((0 until c.length()).map { c.getString(it) }, FloatArray(4) { b.getDouble(it).toFloat() })
            })
        }.getOrNull()

        fun load(dir: File): PageText? = File(dir, FILE).takeIf { it.exists() }?.let { f ->
            runCatching { fromJson(JSONObject(f.readText())) }.getOrNull()
        }

        fun save(dir: File, t: PageText) {
            val tmp = File(dir, "$FILE.tmp")
            tmp.writeText(t.toJson().toString())
            val target = File(dir, FILE)
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
    }
}

object TextMatch {
    /** Huruf kecil, tanpa aksen, spasi dirapikan. */
    fun normalize(s: String): String {
        val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return d.replace(Regex("\\s+"), " ").trim()
    }

    /** Jarak edit maksimum yang ditoleransi untuk panjang kata kunci [n]: tulisan tangan sering salah 1–2 huruf. */
    fun tolerance(n: Int) = when { n >= 9 -> 2; n >= 4 -> 1; else -> 0 }

    /** True bila [query] (sudah dinormalisasi) ada di [text] (sudah dinormalisasi), dengan toleransi salah huruf. */
    fun contains(text: String, query: String): Boolean {
        if (query.isEmpty()) return false
        if (text.contains(query)) return true
        val k = tolerance(query.length)
        if (k == 0) return false
        // Semua kata di kata kunci harus ditemukan (urutan bebas), masing-masing dengan toleransi.
        val words = query.split(' ').filter { it.isNotEmpty() }
        if (words.size > 1) return words.all { contains(text, it) }
        return approxSubstring(text, query, tolerance(query.length))
    }

    /** Jarak edit minimum antara [p] dan substring mana pun dari [t] (algoritme Sellers). */
    fun approxSubstring(t: String, p: String, k: Int): Boolean {
        val m = p.length
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        if (prev[m] <= k) return true
        for (c in t) {
            cur[0] = 0
            for (i in 1..m) {
                val cost = if (p[i - 1] == c) 0 else 1
                cur[i] = min(min(prev[i] + 1, cur[i - 1] + 1), prev[i - 1] + cost)
            }
            if (cur[m] <= k) return true
            val tmp = prev; prev = cur; cur = tmp
        }
        return false
    }

    /** [query] (sudah dinormalisasi) ada di baris ini. Semua kandidat pengenalan ikut diperiksa. */
    fun matches(line: TextLine, query: String) = line.candidates.any { contains(normalize(it), query) }

    /** Seperti [matches], tapi setiap hurufnya sama. */
    fun exact(line: TextLine, query: String) = line.candidates.any { c -> normalize(c).let { t -> query.split(' ').all { it in t } } }

    /** Potongan teks untuk daftar hasil. */
    fun snippet(text: String, max: Int = 80) = if (text.length <= max) text else text.take(max - 1) + "…"
}
