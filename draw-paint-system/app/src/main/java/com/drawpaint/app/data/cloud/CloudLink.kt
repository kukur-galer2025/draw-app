package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.News
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PdfForm
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.BrushCodec
import com.drawpaint.app.data.text
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.InkId
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.StrokeKey
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

enum class CloudRole { OWNER, EDITOR, VIEWER;
    val canEdit get() = this != VIEWER
    val label get() = when (this) { OWNER -> com.drawpaint.app.tr("Pemilik"); EDITOR -> com.drawpaint.app.tr("Bisa mengedit"); VIEWER -> com.drawpaint.app.tr("Hanya melihat") }
    companion object { fun of(s: String?) = when (s) { "owner" -> OWNER; "editor" -> EDITOR; else -> VIEWER } }
}

/**
 * Status sinkron satu buku catatan, disimpan di artworks/<nbId>/cloud.json.
 * Antrean kirim ([outbox]) ikut tersimpan, jadi goresan saat offline tidak hilang.
 */
class CloudLink(
    val remoteId: String,
    var role: CloudRole,
    var appliedSeq: Long = 0,
    /** halaman lokal -> halaman di server */
    val pages: MutableMap<String, String> = LinkedHashMap(),
    val outbox: MutableList<JSONObject> = ArrayList(),
    /** client_op_id yang dibuat perangkat ini (agar tidak digambar dua kali). */
    val mine: LinkedHashSet<String> = LinkedHashSet(),
    var shared: Boolean = false,
    /**
     * Halaman lokal -> aset snapshot server yang isinya sama dengan [PageBase] halaman itu.
     * Dikirim sebagai base_asset_id supaya server menolak snapshot yang menimpa perubahan orang lain.
     */
    val bases: MutableMap<String, String> = LinkedHashMap(),
    /** Rekaman lokal -> rekaman di server. */
    val recordings: MutableMap<String, String> = LinkedHashMap(),
    /** Waktu perubahan rak / daftar isi lokal yang terakhir sudah terkirim. */
    var shelfSentAt: Long = 0,
    var outlineSentAt: Long = 0,
    /** Rekaman kita yang dikirim sambil berjalan: id lokal -> {offset, index, marks} yang sudah terkirim. */
    val live: MutableMap<String, JSONObject> = LinkedHashMap(),
    /** Rekaman kolaborator yang diterima per potongan: id lokal -> jumlah potongan yang sudah diunduh. */
    val received: MutableMap<String, Int> = LinkedHashMap(),
    /** Halaman lokal -> updatedAt halaman yang pratinjaunya (untuk penampil web) sudah terkirim. */
    val previews: MutableMap<String, Long> = LinkedHashMap(),
    /** Rekaman lokal -> namanya yang terakhir sama dengan server, untuk tahu sisi mana yang menggantinya. */
    val titles: MutableMap<String, String> = LinkedHashMap(),
    /**
     * Halaman lokal -> aset snapshot yang kita kirim tetapi jawabannya belum tercatat (koneksi putus, atau aplikasi ditutup).
     * Kalau server ternyata memakainya, isinya milik kita sendiri dan tidak boleh digabung seperti perubahan orang lain.
     */
    val sent: MutableMap<String, List<String>> = LinkedHashMap(),
    /** Halaman lokal yang isinya berubah dan belum terkirim (bukan goresan; goresan ada di [outbox]). */
    val unsent: MutableSet<String> = LinkedHashSet(),
    /** Halaman lokal -> seq op terakhir yang sudah termasuk di aset [bases]-nya. */
    val baseSeqs: MutableMap<String, Long> = LinkedHashMap(),
) {
    /** Isi halaman [local] di perangkat ini sudah memuat snapshot [assetId], yang memuat semua op sampai [seq]. */
    fun based(local: String, assetId: String, seq: Long) { bases[local] = assetId; baseSeqs[local] = seq; sent.remove(local) }
    fun sending(local: String, assetId: String) { sent[local] = (sent[local].orEmpty() - assetId + assetId).takeLast(MAX_SENT) }
    fun isOurs(local: String, assetId: String) = assetId in sent[local].orEmpty()
    fun remotePage(local: String) = pages[local]
    fun localPage(remote: String) = pages.entries.firstOrNull { it.value == remote }?.key
    fun localRecording(remote: String) = recordings.entries.firstOrNull { it.value == remote }?.key

    fun toJson(): JSONObject = JSONObject()
        .put("remoteId", remoteId).put("role", role.name).put("appliedSeq", appliedSeq).put("shared", shared)
        .put("pages", JSONObject().apply { pages.forEach { (k, v) -> put(k, v) } })
        .put("outbox", JSONArray(outbox))
        .put("mine", JSONArray(mine.toList().takeLast(MAX_MINE)))
        .put("bases", JSONObject().apply { bases.forEach { (k, v) -> put(k, v) } })
        .put("recordings", JSONObject().apply { recordings.forEach { (k, v) -> put(k, v) } })
        .put("shelfSentAt", shelfSentAt).put("outlineSentAt", outlineSentAt)
        .put("live", JSONObject().apply { live.forEach { (k, v) -> put(k, v) } })
        .put("received", JSONObject().apply { received.forEach { (k, v) -> put(k, v) } })
        .put("previews", JSONObject().apply { previews.forEach { (k, v) -> put(k, v) } })
        .put("titles", JSONObject().apply { titles.forEach { (k, v) -> put(k, v) } })
        .put("sent", JSONObject().apply { sent.forEach { (k, v) -> put(k, JSONArray(v)) } })
        .put("unsent", JSONArray(unsent.toList()))
        .put("baseSeqs", JSONObject().apply { baseSeqs.forEach { (k, v) -> put(k, v) } })

    companion object {
        private const val FILE = "cloud.json"
        private const val MAX_MINE = 5000
        private const val MAX_SENT = 4

        fun file(store: ArtworkStore, nbId: String) = File(store.root, "$nbId/$FILE")

        /** File sambungan di dalam folder buku [dir] (misalnya buku yang ada di Sampah). */
        fun fileIn(dir: File) = File(dir, FILE)

        fun load(store: ArtworkStore, nbId: String): CloudLink? =
            file(store, nbId).takeIf { it.exists() }?.let { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }

        fun fromJson(o: JSONObject): CloudLink {
            val pages = LinkedHashMap<String, String>()
            o.optJSONObject("pages")?.let { p -> p.keys().forEach { pages[it] = p.getString(it) } }
            val outbox = ArrayList<JSONObject>()
            o.optJSONArray("outbox")?.let { a -> for (i in 0 until a.length()) outbox.add(a.getJSONObject(i)) }
            val mine = LinkedHashSet<String>()
            o.optJSONArray("mine")?.let { a -> for (i in 0 until a.length()) mine.add(a.getString(i)) }
            return CloudLink(o.getString("remoteId"), CloudRole.valueOf(o.text("role", "OWNER")),
                o.optLong("appliedSeq"), pages, outbox, mine, o.optBoolean("shared"),
                stringMap(o.optJSONObject("bases")), stringMap(o.optJSONObject("recordings")),
                o.optLong("shelfSentAt"), o.optLong("outlineSentAt"),
                LinkedHashMap<String, JSONObject>().apply { o.optJSONObject("live")?.let { l -> l.keys().forEach { put(it, l.getJSONObject(it)) } } },
                LinkedHashMap<String, Int>().apply { o.optJSONObject("received")?.let { r -> r.keys().forEach { put(it, r.getInt(it)) } } },
                longMap(o.optJSONObject("previews")),
                stringMap(o.optJSONObject("titles")),
                LinkedHashMap<String, List<String>>().apply { o.optJSONObject("sent")?.let { r -> r.keys().forEach { k -> r.optJSONArray(k)?.let { a -> put(k, List(a.length(), a::getString)) } } } },
                LinkedHashSet<String>().apply { o.optJSONArray("unsent")?.let { a -> for (i in 0 until a.length()) add(a.getString(i)) } },
                longMap(o.optJSONObject("baseSeqs")))
        }

        /** Buku dan sambungan yang sudah dilepas darinya. Sesi yang masih menutup tidak boleh menghidupkannya lagi. */
        private val released = HashSet<Pair<String, String>>()

        /** Sambungan baru. Untuk perubahan pada sambungan yang sudah ada pakai [update]. */
        @Synchronized fun save(store: ArtworkStore, nbId: String, link: CloudLink) {
            released.remove(nbId to link.remoteId)
            // Catatan dari sambungan sebelumnya akan membuat semua kartu hafalan dikira sudah dihapus di server.
            File(store.root, "$nbId/${StudySync.BASE}").delete()
            write(store, nbId, link)
        }

        /** Simpan perubahan [link], kecuali bukunya sudah dilepas dari sambungan itu. */
        @Synchronized fun update(store: ArtworkStore, nbId: String, link: CloudLink) { if (nbId to link.remoteId !in released) write(store, nbId, link) }

        private fun write(store: ArtworkStore, nbId: String, link: CloudLink) {
            val f = file(store, nbId)
            // Bukunya baru saja dihapus: foldernya jangan muncul lagi.
            if (f.parentFile?.isDirectory != true) return
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.writeText(link.toJson().toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }

        @Synchronized fun delete(store: ArtworkStore, nbId: String) {
            load(store, nbId)?.let { released.add(nbId to it.remoteId) }
            file(store, nbId).delete()
            News.stop(store, nbId)
        }

        private fun stringMap(o: JSONObject?): MutableMap<String, String> =
            LinkedHashMap<String, String>().apply { o?.keys()?.forEach { put(it, o.getString(it)) } }

        private fun longMap(o: JSONObject?): MutableMap<String, Long> =
            LinkedHashMap<String, Long>().apply { o?.keys()?.forEach { put(it, o.getLong(it)) } }
    }
}

/**
 * Goresan yang belum termasuk di isi halaman yang tersimpan: artworks/<pageId>/remote_ops.jsonl. Dari kolaborator dicatat
 * sebelum digambar, dari kita sendiri sebelum dikirim, dan baru dihapus setelah halamannya disimpan. Jadi tidak ada yang hilang
 * walau aplikasinya mati di antaranya.
 */
object PendingOps {
    private const val FILE = "remote_ops.jsonl"
    /** Urutan goresan kita sendiri, yang belum punya "seq" dari server. */
    private const val OWN = "own"
    fun own(op: JSONObject, order: Long): JSONObject = op.put(OWN, order)
    /** Urutan goresan kita sendiri; null = dari server. */
    fun ownOrder(op: JSONObject): Long? = if (op.has(OWN)) op.optLong(OWN) else null

    /** Yang sudah termasuk di isi halaman: op server sampai [seq] dan goresan kita sampai [own]. */
    class Drawn(val seq: Long, val own: Long)

    private fun file(store: ArtworkStore, pageId: String) = File(store.dir(pageId), FILE)

    /** Ada tulisan yang belum termasuk di isi halaman ini. */
    fun has(store: ArtworkStore, pageId: String) = file(store, pageId).exists()

    /** Urut sesuai kedatangannya; op yang sama hanya sekali. */
    @Synchronized fun read(store: ArtworkStore, pageId: String): List<JSONObject> {
        val f = file(store, pageId)
        if (!f.exists()) return emptyList()
        // Baris terakhir bisa terpotong kalau aplikasinya mati saat menulis.
        val ops = f.readLines().filter { it.isNotBlank() }.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        val seen = HashSet<Long>()
        return ops.filter { op -> op.optLong("seq").let { it <= 0L || seen.add(it) } }
    }

    @Synchronized fun append(store: ArtworkStore, pageId: String, ops: List<JSONObject>) {
        if (ops.isNotEmpty() && store.dir(pageId).isDirectory) file(store, pageId).appendText(ops.joinToString("\n", "\n", "\n") { it.toString() })
    }

    @Synchronized fun replace(store: ArtworkStore, pageId: String, ops: List<JSONObject>) {
        val f = file(store, pageId)
        if (ops.isEmpty()) { f.delete(); return }
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeText(ops.joinToString("\n", postfix = "\n") { it.toString() })
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Halamannya tersimpan bersama semua yang ada di [drawn]. */
    @Synchronized fun dropUpTo(store: ArtworkStore, pageId: String, drawn: Drawn) {
        if (!has(store, pageId)) return
        val all = read(store, pageId)
        val left = all.filter { op -> ownOrder(op)?.let { it > drawn.own } ?: (op.optLong("seq") > drawn.seq) }
        if (left.size < all.size || left.isEmpty()) replace(store, pageId, left)
    }

    /** [count] op pertama dari [read] sudah dimasukkan; yang datang sesudahnya tetap menunggu. */
    @Synchronized fun done(store: ArtworkStore, pageId: String, count: Int) { if (has(store, pageId)) replace(store, pageId, read(store, pageId).drop(count)) }
}

/** Snapshot halaman = zip berisi meta.json, thumb.png, dan seluruh folder layers. */
object PageArchive {
    /** Ikut dikirim: log goresan dan indeks teks supaya tulisan kolaborator bisa dicari. */
    private val KEEP = setOf("meta.json", "thumb.png", "strokes.bin", "text.json", "questions.json", PdfText.FILE, PdfForm.FILE, PagePaper.FILE)

    fun zip(store: ArtworkStore, pageId: String, out: File) = store.reading(pageId) {
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            eachFile(store, pageId) { name, f ->
                zip.putNextEntry(ZipEntry(name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Isi halaman di perangkat ini, sama dengan isi [zip]; [only] = berkas yang dibaca. */
    fun entries(store: ArtworkStore, pageId: String, only: (String) -> Boolean = { true }): Map<String, ByteArray> = store.reading(pageId) {
        LinkedHashMap<String, ByteArray>().also { out -> eachFile(store, pageId) { name, f -> if (only(name)) out[name] = f.readBytes() } }
    }

    private inline fun eachFile(store: ArtworkStore, pageId: String, use: (String, File) -> Unit) {
        val base = store.dir(pageId)
        for (f in base.walkTopDown()) {
            if (!f.isFile) continue
            val name = f.relativeTo(base).invariantSeparatorsPath
            if (name in KEEP || (name.startsWith("layers/") && !name.endsWith(".tmp"))) use(name, f)
        }
    }

    /** Ganti isi halaman lokal dengan snapshot. Nama halaman dan penanda buku dipertahankan. */
    fun restore(store: ArtworkStore, pageId: String, zipFile: File) {
        val base = store.dir(pageId)
        val staging = File(base.parentFile, ".${pageId}_${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val target = File(staging, e.name).canonicalFile
                    // Tolak path keluar folder (zip slip).
                    if (!target.path.startsWith(staging.canonicalPath + File.separator)) continue
                    if (e.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            require(File(staging, "meta.json").exists()) { "Snapshot rusak" }
            store.writing(pageId) {
                store.keepBefore(pageId)
                val oldName = runCatching { store.meta(pageId).name }.getOrNull()
                base.mkdirs()
                File(base, "layers").deleteRecursively()
                File(staging, "layers").takeIf { it.exists() }?.renameTo(File(base, "layers"))
                KEEP.forEach { n ->
                    val src = File(staging, n)
                    // Ditimpa langsung: halaman tanpa meta.json, walau sesaat, dianggap tidak ada.
                    if (src.exists() && !src.renameTo(File(base, n))) { File(base, n).delete(); src.renameTo(File(base, n)) }
                }
                if (oldName != null) store.rename(pageId, oldName)
            }
        } finally {
            staging.deleteRecursively()
        }
    }
}

/** Goresan <-> payload op "stroke.add". */
object StrokeCodec {
    fun encode(stroke: Stroke, layerName: String?) = encode(stroke.layerId, layerName, stroke.brush, stroke.points, stroke.erase, stroke.seed)

    fun encode(layerId: String, layerName: String?, brush: BrushSettings, points: FloatArray, erase: Boolean, seed: Long): JSONObject {
        val pts = JSONArray()
        var i = 0
        while (i + 2 < points.size) {
            pts.put(round1(points[i])); pts.put(round1(points[i + 1])); pts.put(round3(points[i + 2]))
            i += Stroke.POINT_STRIDE
        }
        return JSONObject().put("l", layerId).put("ln", layerName ?: "")
            .put("b", BrushCodec.toJson(brush)).put("p", pts)
            .put("e", if (erase) 1 else 0).put("s", seed)
            .also { o -> if (brush.tilt > 0f) o.put("t", JSONArray().apply { for (k in 3 until points.size step Stroke.POINT_STRIDE) put(round3(points[k])) }) }
    }

    /** Penanda goresan di [payload] tanpa membaca semua titiknya; null = penghapus, atau tidak bisa dibaca. */
    fun inkId(payload: JSONObject): InkId? = runCatching {
        val p = payload.getJSONArray("p"); val n = p.length() / 3
        if (payload.optInt("e") == 1 || n == 0) return null
        fun v(i: Int) = p.getDouble(i).toFloat()
        InkId.ink(payload.optLong("s"), n, v(0), v(1), v((n - 1) * 3), v((n - 1) * 3 + 1))
    }.getOrNull()

    /** Op "stroke.remove": goresan yang dihapus, dikenali dari benih, titik pertama, dan jumlah titiknya. */
    fun encodeRemoval(layerId: String, layerName: String, strokes: List<VectorStroke>): JSONObject =
        JSONObject().put("l", layerId).put("ln", layerName).put("k", JSONArray().apply {
            strokes.mapNotNull { StrokeKey.of(it) }.forEach { put(JSONArray().put(it.seed).put(round1(it.x)).put(round1(it.y)).put(it.points)) }
        })

    class Removal(val layerId: String, val layerName: String, val keys: List<StrokeKey>)

    fun decodeRemoval(payload: JSONObject): Removal? = runCatching {
        val a = payload.getJSONArray("k")
        Removal(payload.getString("l"), payload.text("ln"), (0 until a.length()).map { i ->
            val k = a.getJSONArray(i)
            StrokeKey(k.getLong(0), k.getDouble(1).toFloat(), k.getDouble(2).toFloat(), k.getInt(3))
        })
    }.getOrNull()

    class Decoded(
        val layerId: String, val layerName: String, val brush: BrushSettings, val points: FloatArray, val erase: Boolean, val seed: Long,
        /** Kemiringan pen per titik; null = tidak dikirim. */
        val lean: FloatArray? = null,
    ) {
        /** Titik lengkap seperti di [Stroke.points]; waktu penulisannya tidak dikirim. */
        fun full(): FloatArray = FloatArray(points.size / 3 * Stroke.POINT_STRIDE).also { out ->
            for (i in 0 until points.size / 3) {
                val k = i * Stroke.POINT_STRIDE
                points.copyInto(out, k, i * 3, i * 3 + 3)
                out[k + 3] = lean?.getOrNull(i) ?: 0f
            }
        }
    }

    fun decode(payload: JSONObject): Decoded? = runCatching {
        val a = payload.getJSONArray("p")
        val pts = FloatArray(a.length()) { a.getDouble(it).toFloat() }
        Decoded(payload.getString("l"), payload.text("ln"), BrushCodec.fromJson(payload.getJSONObject("b")),
            pts, payload.optInt("e") == 1, payload.optLong("s"),
            payload.optJSONArray("t")?.takeIf { it.length() == pts.size / 3 }?.let { t -> FloatArray(t.length()) { t.getDouble(it).toFloat() } })
    }.getOrNull()

    private fun round1(v: Float) = (v * 10f).roundToInt() / 10.0
    private fun round3(v: Float) = (v * 1000f).roundToInt() / 1000.0
}

/** Perubahan tinta vektor selain goresan baru <-> op: goresan lama dihapus, penggantinya (sisa potongan) ditambahkan. */
object InkOps {
    const val ADD = "stroke.add"
    const val REMOVE = "stroke.remove"
    val TYPES = setOf(ADD, REMOVE)
    private const val MAX_ADDED = 60
    private const val MAX_POINTS = 2000
    private const val KEYS_PER_OP = 800

    /** False = lebih hemat mengirim isi halamannya daripada satu per satu goresan. */
    fun fits(c: InkChange) = c.added.size <= MAX_ADDED && c.added.all { it.points.size / Stroke.POINT_STRIDE <= MAX_POINTS }

    fun encode(c: InkChange): List<Pair<String, JSONObject>> =
        c.removed.chunked(KEYS_PER_OP).map { REMOVE to StrokeCodec.encodeRemoval(c.layerId, c.layerName, it) } +
            c.added.map { ADD to StrokeCodec.encode(c.layerId, c.layerName, it.brush, it.points, it.erase, it.seed) }
}
