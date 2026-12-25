package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.BrushCodec
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.Stroke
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
    val label get() = when (this) { OWNER -> "Pemilik"; EDITOR -> "Bisa mengedit"; VIEWER -> "Hanya melihat" }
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
) {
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

    companion object {
        private const val FILE = "cloud.json"
        private const val MAX_MINE = 5000

        fun file(store: ArtworkStore, nbId: String) = File(store.root, "$nbId/$FILE")

        /** File sambungan di dalam folder buku [dir] (misalnya buku yang ada di Sampah). */
        fun fileIn(dir: File) = File(dir, FILE)

        fun load(store: ArtworkStore, nbId: String): CloudLink? {
            val f = file(store, nbId)
            if (!f.exists()) return null
            return runCatching {
                val o = JSONObject(f.readText())
                val pages = LinkedHashMap<String, String>()
                o.optJSONObject("pages")?.let { p -> p.keys().forEach { pages[it] = p.getString(it) } }
                val outbox = ArrayList<JSONObject>()
                o.optJSONArray("outbox")?.let { a -> for (i in 0 until a.length()) outbox.add(a.getJSONObject(i)) }
                val mine = LinkedHashSet<String>()
                o.optJSONArray("mine")?.let { a -> for (i in 0 until a.length()) mine.add(a.getString(i)) }
                CloudLink(o.getString("remoteId"), CloudRole.valueOf(o.optString("role", "OWNER")),
                    o.optLong("appliedSeq"), pages, outbox, mine, o.optBoolean("shared"),
                    stringMap(o.optJSONObject("bases")), stringMap(o.optJSONObject("recordings")),
                    o.optLong("shelfSentAt"), o.optLong("outlineSentAt"),
                    LinkedHashMap<String, JSONObject>().apply { o.optJSONObject("live")?.let { l -> l.keys().forEach { put(it, l.getJSONObject(it)) } } },
                    LinkedHashMap<String, Int>().apply { o.optJSONObject("received")?.let { r -> r.keys().forEach { put(it, r.getInt(it)) } } },
                    LinkedHashMap<String, Long>().apply { o.optJSONObject("previews")?.let { r -> r.keys().forEach { put(it, r.getLong(it)) } } })
            }.getOrNull()
        }

        fun save(store: ArtworkStore, nbId: String, link: CloudLink) {
            val f = file(store, nbId)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.writeText(link.toJson().toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }

        fun delete(store: ArtworkStore, nbId: String) { file(store, nbId).delete() }

        private fun stringMap(o: JSONObject?): MutableMap<String, String> =
            LinkedHashMap<String, String>().apply { o?.keys()?.forEach { put(it, o.getString(it)) } }
    }
}

/** Goresan kolaborator yang menunggu halamannya dibuka: artworks/<pageId>/remote_ops.jsonl */
object PendingOps {
    private const val FILE = "remote_ops.jsonl"
    private fun file(store: ArtworkStore, pageId: String) = File(store.dir(pageId), FILE)

    /** Ada tulisan kolaborator yang belum digambar di halaman ini (digambar saat halamannya dibuka). */
    fun has(store: ArtworkStore, pageId: String) = file(store, pageId).exists()

    fun append(store: ArtworkStore, pageId: String, op: JSONObject) {
        file(store, pageId).appendText(op.toString() + "\n")
    }

    fun replace(store: ArtworkStore, pageId: String, ops: List<JSONObject>) {
        val f = file(store, pageId)
        if (ops.isEmpty()) { f.delete(); return }
        f.writeText(ops.joinToString("\n", postfix = "\n") { it.toString() })
    }

    fun take(store: ArtworkStore, pageId: String): List<JSONObject> {
        val f = file(store, pageId)
        if (!f.exists()) return emptyList()
        val ops = f.readLines().filter { it.isNotBlank() }.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        f.delete()
        return ops
    }
}

/** Snapshot halaman = zip berisi meta.json, thumb.png, dan seluruh folder layers. */
object PageArchive {
    /** Ikut dikirim: log goresan dan indeks teks supaya tulisan kolaborator bisa dicari. */
    private val KEEP = setOf("meta.json", "thumb.png", "strokes.bin", "text.json", PdfText.FILE)

    fun zip(store: ArtworkStore, pageId: String, out: File) = store.reading(pageId) {
        val base = store.dir(pageId)
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            base.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(base).invariantSeparatorsPath
                if (rel in KEEP || (rel.startsWith("layers/") && !rel.endsWith(".tmp"))) {
                    zip.putNextEntry(ZipEntry(rel))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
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
                val oldName = runCatching { store.meta(pageId).name }.getOrNull()
                base.mkdirs()
                File(base, "layers").deleteRecursively()
                File(staging, "layers").takeIf { it.exists() }?.renameTo(File(base, "layers"))
                listOf("meta.json", "thumb.png", "strokes.bin", "text.json", PdfText.FILE).forEach { n ->
                    val src = File(staging, n)
                    if (src.exists()) { File(base, n).delete(); src.renameTo(File(base, n)) }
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
    fun encode(stroke: Stroke, layerName: String?): JSONObject {
        val pts = JSONArray()
        var i = 0
        while (i + 2 < stroke.points.size) {
            pts.put(round1(stroke.points[i])); pts.put(round1(stroke.points[i + 1])); pts.put(round3(stroke.points[i + 2]))
            i += Stroke.POINT_STRIDE
        }
        return JSONObject().put("l", stroke.layerId).put("ln", layerName ?: "")
            .put("b", BrushCodec.toJson(stroke.brush)).put("p", pts)
            .put("e", if (stroke.erase) 1 else 0).put("s", stroke.seed)
    }

    class Decoded(val layerId: String, val layerName: String, val brush: BrushSettings, val points: FloatArray, val erase: Boolean, val seed: Long)

    fun decode(payload: JSONObject): Decoded? = runCatching {
        val a = payload.getJSONArray("p")
        val pts = FloatArray(a.length()) { a.getDouble(it).toFloat() }
        Decoded(payload.getString("l"), payload.optString("ln"), BrushCodec.fromJson(payload.getJSONObject("b")),
            pts, payload.optInt("e") == 1, payload.optLong("s"))
    }.getOrNull()

    private fun round1(v: Float) = (v * 10f).roundToInt() / 10.0
    private fun round3(v: Float) = (v * 1000f).roundToInt() / 1000.0
}
