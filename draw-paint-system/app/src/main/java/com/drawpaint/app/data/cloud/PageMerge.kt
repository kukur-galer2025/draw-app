package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.VectorFile
import com.drawpaint.app.data.text
import com.drawpaint.app.engine.InkDelta
import com.drawpaint.app.engine.grownTile
import com.drawpaint.app.engine.mergeTile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Isi halaman terakhir yang sama di perangkat ini dan di server: artworks/<pageId>/sync_base.zip.
 * Menjadi "asal bersama" saat dua orang mengubah halaman yang sama dengan cara non-goresan.
 */
object PageBase {
    private const val FILE = "sync_base.zip"

    fun file(store: ArtworkStore, pageId: String) = File(store.dir(pageId), FILE)

    fun exists(store: ArtworkStore, pageId: String) = file(store, pageId).exists()

    /** Id layer-layer halaman ini di server. */
    fun layerIds(store: ArtworkStore, pageId: String): Set<String> = runCatching {
        ZipFile(file(store, pageId)).use { zip ->
            ArtworkStore.parseMeta(zip.getInputStream(zip.getEntry(PageMerge.META)).use { String(it.readBytes()) }).layers.mapTo(HashSet()) { it.id }
        }
    }.getOrDefault(emptySet())

    fun set(store: ArtworkStore, pageId: String, zip: File) {
        val f = file(store, pageId)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "$FILE.tmp")
        zip.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}

/**
 * Gabung tiga arah isi halaman (snapshot zip): [base] = asal bersama, [mine] = isi di perangkat ini,
 * [theirs] = snapshot kolaborator yang lebih baru.
 *
 * - Tile yang hanya diubah satu pihak diambil dari pihak itu.
 * - Tile yang diubah dua pihak digabung per piksel: piksel yang tidak kita ubah diambil dari mereka.
 *   Piksel yang diubah dua pihak memakai milik kita; hasil gabungan lalu dikirim sebagai snapshot baru,
 *   jadi semua perangkat berakhir dengan isi yang sama.
 * - Layer baru dari salah satu pihak dipertahankan. Layer yang dihapus satu pihak ikut terhapus,
 *   kecuali pihak lain sempat mengubahnya.
 * - Log goresan (strokes.bin) = milik mereka + tambahan kita setelah asal bersama.
 */
object PageMerge {
    internal const val META = "meta.json"
    private const val STROKES = "strokes.bin"
    /** Sama dengan NotebookStore.PAPER_LAYER. */
    private const val PAPER = "Kertas"
    internal val TILE = Regex("""layers/([^/]+)/(mask/)?(\d+)_(\d+)\.bin""")

    fun readZip(file: File): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) out[e.name] = zip.readBytes()
            }
        }
        return out
    }

    fun writeZip(entries: Map<String, ByteArray>, file: File) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    /** Hasil gabungan (isi zip baru). */
    fun merge(base: Map<String, ByteArray>, mine: Map<String, ByteArray>, theirs: Map<String, ByteArray>): Map<String, ByteArray> {
        // Papan tulis yang diperluas salah satu pihak: tile di tepinya disamakan dulu ukurannya, supaya bisa dibandingkan.
        val sizes = listOf(mine, theirs).mapNotNull(::size)
        val w = sizes.maxOfOrNull { it.first } ?: 0; val h = sizes.maxOfOrNull { it.second } ?: 0
        return mergeSame(grown(base, w, h), grown(mine, w, h), grown(theirs, w, h))
    }

    private fun size(side: Map<String, ByteArray>): Pair<Int, Int>? =
        side[META]?.let { runCatching { JSONObject(String(it)).run { getInt("width") to getInt("height") } }.getOrNull() }

    private fun grown(side: Map<String, ByteArray>, w: Int, h: Int): Map<String, ByteArray> {
        val (ow, oh) = size(side) ?: return side
        if (ow == w && oh == h) return side
        return side.mapValues { (name, bytes) ->
            val m = TILE.matchEntire(name) ?: return@mapValues bytes
            val px = inflate(bytes) ?: return@mapValues bytes
            val next = grownTile(px, m.groupValues[3].toInt(), m.groupValues[4].toInt(), ow, oh, w, h, if (m.groupValues[2].isEmpty()) 0 else -1)
            if (next === px) bytes else deflate(next)
        }
    }

    private fun mergeSame(base: Map<String, ByteArray>, mine: Map<String, ByteArray>, theirs: Map<String, ByteArray>): Map<String, ByteArray> {
        val bLayers = layers(base); val mLayers = layers(mine); val tLayers = layers(theirs)
        val bIds = bLayers.keys; val mIds = mLayers.keys; val tIds = tLayers.keys

        fun changed(side: Map<String, ByteArray>, sideLayers: Map<String, JSONObject>, id: String): Boolean =
            canonical(sideLayers[id]) != canonical(bLayers[id]) || tilesDiffer(base, side, id)

        // Urutan layer: ikuti mereka, sisipkan layer milik kita yang tetap dipakai.
        val order = ArrayList<String>()
        for (id in tIds) {
            val keep = id in mIds || id !in bIds || changed(theirs, tLayers, id)
            if (keep) order.add(id)
        }
        val mOrder = mIds.toList()
        mOrder.forEachIndexed { i, id ->
            if (id in order) return@forEachIndexed
            val keep = id !in bIds || changed(mine, mLayers, id)
            if (!keep) return@forEachIndexed
            // Dua orang memberi kertas polos ini pola pada saat yang sama: satu layer kertas saja.
            if (mLayers.getValue(id).text("name") == PAPER && order.any { tLayers[it]?.text("name") == PAPER }) return@forEachIndexed
            val prev = (i - 1 downTo 0).map { mOrder[it] }.firstOrNull { it in order }
            order.add(if (prev == null) 0 else order.indexOf(prev) + 1, id)
        }

        val out = LinkedHashMap<String, ByteArray>()
        // Kertas yang diganti diambil utuh dari satu pihak; dua pola yang digabung per piksel akan bertumpuk.
        val theirPaper = newPaper(theirs, base)
        val paperMine = !theirPaper && newPaper(mine, base)

        // meta.json: data halaman dari mereka, daftar layer hasil gabungan.
        val metaSrc = theirs[META] ?: mine[META]
        if (metaSrc != null) {
            val meta = JSONObject(String(metaSrc))
            val arr = JSONArray()
            for (id in order) {
                val b = bLayers[id]; val m = mLayers[id]; val t = tLayers[id]
                val pick = when {
                    m == null -> t
                    t == null -> m
                    canonical(m) == canonical(b) -> t
                    else -> m
                }
                arr.put(pick)
            }
            meta.put("layers", arr)
            val mineMeta = mine[META]?.let { runCatching { JSONObject(String(it)) }.getOrNull() }
            val active = mineMeta?.text("activeLayerId")
            if (!active.isNullOrEmpty() && active in order) meta.put("activeLayerId", active)
            // Papan tulis hanya diperluas ke kanan/bawah (tile tidak bergeser): pakai ukuran terbesar supaya perluasan tidak hilang.
            if (mineMeta != null) {
                meta.put("width", maxOf(meta.optInt("width"), mineMeta.optInt("width")))
                meta.put("height", maxOf(meta.optInt("height"), mineMeta.optInt("height")))
                if (paperMine) meta.put("background", mineMeta.optInt("background", -1))
            }
            out[META] = meta.toString().toByteArray()
        }

        // Tile per layer.
        val tileKeys = LinkedHashSet<String>()
        listOf(base, mine, theirs).forEach { m -> m.keys.filter { TILE.matches(it) }.forEach { tileKeys.add(it) } }
        for (key in tileKeys) {
            val layerId = TILE.matchEntire(key)!!.groupValues[1]
            if (layerId !in order) continue
            val merged = when {
                layerId !in mIds -> inflate(theirs[key])
                layerId !in tIds -> inflate(mine[key])
                (paperMine || theirPaper) && tLayers.getValue(layerId).text("name") == PAPER -> inflate((if (paperMine) mine else theirs)[key])
                else -> mergeTile(inflate(base[key]), inflate(mine[key]), inflate(theirs[key]))
            }
            if (merged != null && hasInk(merged)) out[key] = deflate(merged)
        }

        // Berkas lain di dalam folder layer (vector.bin): ambil milik kita bila kita yang mengubahnya.
        val others = LinkedHashSet<String>()
        listOf(mine, theirs).forEach { m -> m.keys.filter { it.startsWith("layers/") && !TILE.matches(it) }.forEach { others.add(it) } }
        for (key in others) {
            val layerId = key.removePrefix("layers/").substringBefore('/')
            if (layerId !in order) continue
            val bothChanged = !bytesEqual(mine[key], base[key]) && !bytesEqual(theirs[key], base[key])
            val merged = if (bothChanged && key.endsWith("/vector.bin")) mergeVectors(base[key], mine[key], theirs[key]) else null
            val pick = merged ?: if (bytesEqual(mine[key], base[key])) theirs[key] ?: mine[key] else mine[key] ?: theirs[key]
            if (pick != null) out[key] = pick
        }

        // Log goresan: milik mereka + goresan kita sesudah asal bersama.
        val tStrokes = theirs[STROKES]; val mStrokes = mine[STROKES]; val bStrokes = base[STROKES] ?: ByteArray(0)
        val strokes = when {
            mStrokes == null -> tStrokes
            tStrokes == null -> mStrokes
            mStrokes.size >= bStrokes.size && startsWith(mStrokes, bStrokes) ->
                tStrokes + mStrokes.copyOfRange(bStrokes.size, mStrokes.size)
            else -> tStrokes
        }
        if (strokes != null) out[STROKES] = strokes

        // Indeks teks dan thumbnail dibuat ulang setelah halaman berubah: pakai milik mereka.
        listOf("text.json", "thumb.png", PdfText.FILE).forEach { k -> (theirs[k] ?: mine[k])?.let { out[k] = it } }
        (if (paperMine) mine[PagePaper.FILE] ?: theirs[PagePaper.FILE] else theirs[PagePaper.FILE] ?: mine[PagePaper.FILE])?.let { out[PagePaper.FILE] = it }
        return out
    }

    /** Warna dasar atau pola kertas [side] berbeda dari [base]. Aplikasi lama tidak mencatat polanya: itu bukan perubahan. */
    internal fun newPaper(side: Map<String, ByteArray>, base: Map<String, ByteArray>): Boolean {
        fun json(s: Map<String, ByteArray>, name: String) = s[name]?.let { runCatching { JSONObject(String(it)) }.getOrNull() }
        fun color(s: Map<String, ByteArray>) = json(s, META)?.optInt("background", -1) ?: -1
        fun pattern(s: Map<String, ByteArray>) = canonical(json(s, PagePaper.FILE)?.optJSONObject("paper"))
        return color(side) != color(base) || pattern(side).let { it != null && it != pattern(base) }
    }

    internal fun layers(entries: Map<String, ByteArray>): LinkedHashMap<String, JSONObject> {
        val out = LinkedHashMap<String, JSONObject>()
        val meta = entries[META] ?: return out
        val arr = JSONObject(String(meta)).optJSONArray("layers") ?: return out
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out[it.getString("id")] = it }
        return out
    }

    private fun tilesDiffer(base: Map<String, ByteArray>, side: Map<String, ByteArray>, layerId: String): Boolean {
        val prefix = "layers/$layerId/"
        val keys = (base.keys + side.keys).filter { it.startsWith(prefix) }.toSet()
        return keys.any { k ->
            if (TILE.matches(k)) !sameTile(inflate(base[k]), inflate(side[k])) else !bytesEqual(base[k], side[k])
        }
    }

    internal fun sameTile(a: ByteArray?, b: ByteArray?): Boolean = when {
        a == null && b == null -> true
        a == null -> !hasInk(b!!)
        b == null -> !hasInk(a)
        else -> a.contentEquals(b)
    }

    private fun hasInk(px: ByteArray): Boolean {
        var i = 3
        while (i < px.size) { if (px[i].toInt() != 0) return true; i += 4 }
        return false
    }

    /** JSON dengan urutan kunci tetap, supaya bisa dibandingkan. */
    private fun canonical(o: JSONObject?): String? = o?.let { obj ->
        obj.keys().asSequence().sorted().joinToString(",", "{", "}") { k -> "$k=${obj.opt(k)}" }
    }

    internal fun bytesEqual(a: ByteArray?, b: ByteArray?) = (a == null && b == null) || (a != null && b != null && a.contentEquals(b))

    private fun startsWith(a: ByteArray, prefix: ByteArray): Boolean {
        for (i in prefix.indices) if (a[i] != prefix[i]) return false
        return true
    }

    /**
     * Gabung tiga arah goresan dan benda satu layer: susunan milik kita dengan perubahan mereka sejak asal bersama.
     * null = tidak bisa dibaca (pakai aturan biasa).
     */
    internal fun mergeVectors(base: ByteArray?, mine: ByteArray?, theirs: ByteArray?): ByteArray? {
        val m = VectorFile.items(mine) ?: return null
        val t = VectorFile.items(theirs) ?: return null
        val delta = InkDelta(VectorFile.items(base).orEmpty(), t, { it.id }, { x, y -> VectorFile.same(x, y) })
        return VectorFile.file(delta.on(m).list.distinctBy { it.id })
    }

    internal fun inflate(bytes: ByteArray?): ByteArray? =
        bytes?.let { runCatching { InflaterInputStream(it.inputStream()).use { s -> s.readBytes() } }.getOrNull() }

    private fun deflate(px: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        DeflaterOutputStream(bos, Deflater(Deflater.BEST_SPEED)).use { it.write(px) }
        return bos.toByteArray()
    }
}
