package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.drawpaint.app.engine.Adjustment
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.DocumentData
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.LayerGroup
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.engine.TileData
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.min

data class ArtworkSummary(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val updatedAt: Long,
    val thumbnail: File,
)

data class VersionInfo(val id: String, val label: String, val createdAt: Long, val thumbnail: File)

/** Layer hasil impor (PSD/ORA): piksel RGBA premultiplied, baris 0 = atas, seukuran dokumen. */
class ImportedLayer(
    val name: String,
    val rgba: ByteArray,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val blend: BlendMode = BlendMode.NORMAL,
    val clip: Boolean = false,
    val group: String? = null,
    val locked: Boolean = false,
    /** VECTOR = goresan disimpan sebagai data (tinta catatan): bisa dihapus per goresan dan diwarnai ulang. */
    val type: LayerType = LayerType.RASTER,
)

/**
 * Penyimpanan karya di folder aplikasi (FL-01, FL-03):
 *
 * artworks/<id>/meta.json                          metadata + daftar layer (bawah -> atas)
 * artworks/<id>/layers/<layerId>/<tx>_<ty>.bin     tile 256 px RGBA premultiplied, deflate, baris GL
 * artworks/<id>/layers/<layerId>/mask/<tx>_<ty>.bin  tile mask layer
 * artworks/<id>/layers/<layerId>/vector.bin        goresan layer vektor
 * artworks/<id>/thumb.png                          thumbnail galeri
 * artworks/<id>/strokes.bin                        log data goresan (LY-06)
 * artworks/<id>/versions/<ts>/                     riwayat versi (FL-07)
 * artworks/<id>/timelapse/<n>.jpg                  frame timelapse (UX-05)
 *
 * Semua fungsi memblokir: panggil dari Dispatchers.IO.
 */
class ArtworkStore(val root: File) {
    constructor(context: Context) : this(File(context.filesDir, "artworks").apply { mkdirs() })

    fun list(): List<ArtworkSummary> = root.listFiles().orEmpty()
        .filter { File(it, META).exists() && !File(it, PAGE_MARK).exists() }
        .mapNotNull { dir -> runCatching { readMeta(dir.name) }.getOrNull()?.let { summary(dir.name, it) } }
        .sortedByDescending { it.updatedAt }

    fun exists(id: String) = File(dir(id), META).exists()

    fun create(name: String, width: Int, height: Int, background: Int = 0xFFFFFFFF.toInt()): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val layer = LayerMeta(UUID.randomUUID().toString(), "Layer 1", true, 1f, false, LayerType.RASTER)
        writeMeta(id, DocMeta(name, width, height, background, now, now, listOf(layer), layer.id))
        return id
    }

    /** Buat karya dari layer impor (PSD/ORA). [layers] bawah -> atas. */
    fun createFromLayers(
        name: String, width: Int, height: Int, layers: List<ImportedLayer>, groups: List<LayerGroup> = emptyList(),
        background: Int = 0xFFFFFFFF.toInt(), activeIndex: Int = -1,
    ): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val metas = ArrayList<LayerMeta>()
        for (l in layers) {
            val lid = UUID.randomUUID().toString()
            metas.add(LayerMeta(lid, l.name, l.visible, l.opacity, l.locked, l.type, l.blend, l.clip, false, l.group))
            writeLayerPixels(id, lid, l.rgba, width, height, mask = false)
        }
        if (metas.isEmpty()) metas.add(LayerMeta(UUID.randomUUID().toString(), "Layer 1", true, 1f, false, LayerType.RASTER))
        val active = metas.getOrNull(activeIndex)?.id ?: metas.last().id
        writeMeta(id, DocMeta(name, width, height, background, now, now, metas, active, groups))
        return id
    }

    fun load(id: String): DocumentData = reading(id) {
        val meta = readMeta(id)
        val tiles = ArrayList<TileData>()
        val vectors = HashMap<String, List<VectorStroke>>()
        for (layer in meta.layers) {
            val layerDir = File(dir(id), "layers/${layer.id}")
            readTiles(layerDir, meta, layer.id, false, tiles)
            if (layer.hasMask) readTiles(File(layerDir, "mask"), meta, layer.id, true, tiles)
            if (layer.type == LayerType.VECTOR) vectors[layer.id] = readVectors(File(layerDir, VECTOR))
        }
        DocumentData(meta, tiles, vectors)
    }

    private fun readTiles(dir: File, meta: DocMeta, layerId: String, mask: Boolean, out: MutableList<TileData>) {
        for (f in dir.listFiles().orEmpty()) {
            if (!f.isFile || f.extension != "bin") continue
            val parts = f.nameWithoutExtension.split("_")
            if (parts.size != 2) continue
            val tx = parts[0].toIntOrNull() ?: continue
            val ty = parts[1].toIntOrNull() ?: continue
            val w = min(TILE, meta.width - tx * TILE)
            val h = min(TILE, meta.height - ty * TILE)
            if (w <= 0 || h <= 0) continue
            val bytes = runCatching { InflaterInputStream(f.inputStream()).use { it.readBytes() } }.getOrNull() ?: continue
            if (bytes.size == w * h * 4) out.add(TileData(layerId, tx, ty, bytes, mask))
        }
    }

    fun save(id: String, data: SaveData) = writing(id) {
        val old = readMeta(id)
        val base = dir(id)
        if (data.resized) File(base, "layers").deleteRecursively()
        for (t in data.tiles) {
            val sub = if (t.mask) "layers/${t.layerId}/mask" else "layers/${t.layerId}"
            val f = File(base, "$sub/${t.tx}_${t.ty}.bin")
            val px = t.pixels
            if (px == null) { f.delete(); continue }
            writeTile(f, px)
        }
        for ((layerId, strokes) in data.vectors) writeVectors(File(base, "layers/$layerId/$VECTOR"), strokes)
        // Hapus folder layer dan mask yang sudah tidak ada.
        val keep = data.layers.associateBy { it.id }
        File(base, "layers").listFiles().orEmpty().forEach { d ->
            val lm = keep[d.name]
            if (lm == null) d.deleteRecursively()
            else if (!lm.hasMask) File(d, "mask").deleteRecursively()
        }
        data.thumbnail?.let { bmp ->
            val tmp = File(base, "thumb.png.tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            replace(tmp, File(base, "thumb.png"))
            bmp.recycle()
        }
        writeMeta(id, old.copy(
            updatedAt = System.currentTimeMillis(), layers = data.layers, activeLayerId = data.activeLayerId,
            groups = data.groups,
            width = if (data.width > 0) data.width else old.width,
            height = if (data.height > 0) data.height else old.height,
        ))
    }

    private fun writeTile(f: File, px: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        DeflaterOutputStream(FileOutputStream(tmp), Deflater(Deflater.BEST_SPEED)).use { it.write(px) }
        replace(tmp, f)
    }

    /** Ganti [to] dengan [tmp] sekaligus, tanpa jeda saat file-nya tidak ada (hapus dulu hanya bila sistemnya menuntut). */
    private fun replace(tmp: File, to: File) { if (!tmp.renameTo(to)) { to.delete(); tmp.renameTo(to) } }

    /** Pecah piksel dokumen (baris 0 = atas) menjadi tile berorientasi GL. */
    fun writeLayerPixels(id: String, layerId: String, rgba: ByteArray, w: Int, h: Int, mask: Boolean) {
        val sub = if (mask) "layers/$layerId/mask" else "layers/$layerId"
        for (ty in 0..(h - 1) / TILE) for (tx in 0..(w - 1) / TILE) {
            val x0 = tx * TILE; val y0 = ty * TILE
            val tw = min(TILE, w - x0); val th = min(TILE, h - y0)
            val tile = ByteArray(tw * th * 4)
            var any = mask
            for (r in 0 until th) {
                val docY = y0 + (th - 1 - r)
                System.arraycopy(rgba, (docY * w + x0) * 4, tile, r * tw * 4, tw * 4)
            }
            if (!any) { var i = 3; while (i < tile.size) { if (tile[i].toInt() != 0) { any = true; break }; i += 4 } }
            if (any) writeTile(File(dir(id), "$sub/${tx}_$ty.bin"), tile)
        }
    }

    /** Rakit piksel satu layer dari tile (RGBA premultiplied, baris 0 = atas). */
    fun layerPixels(id: String, layerId: String, mask: Boolean = false): ByteArray = reading(id) {
        val meta = readMeta(id)
        val w = meta.width; val h = meta.height
        val out = ByteArray(w * h * 4)
        val list = ArrayList<TileData>()
        val d = File(dir(id), "layers/$layerId")
        readTiles(if (mask) File(d, "mask") else d, meta, layerId, mask, list)
        if (mask && list.isEmpty()) java.util.Arrays.fill(out, (-1).toByte())
        for (t in list) {
            val px = t.pixels ?: continue
            val x0 = t.tx * TILE; val y0 = t.ty * TILE
            val tw = min(TILE, w - x0); val th = min(TILE, h - y0)
            for (r in 0 until th) {
                val docY = y0 + (th - 1 - r)
                System.arraycopy(px, r * tw * 4, out, (docY * w + x0) * 4, tw * 4)
            }
        }
        out
    }

    fun layerBitmap(id: String, layerId: String): Bitmap {
        val meta = readMeta(id)
        val px = layerPixels(id, layerId)
        return Bitmap.createBitmap(meta.width, meta.height, Bitmap.Config.ARGB_8888).also {
            it.copyPixelsFromBuffer(ByteBuffer.wrap(px))
        }
    }

    // ---------------------------------------------------------------- goresan vektor

    private fun writeVectors(f: File, strokes: List<VectorStroke>) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        DataOutputStream(DeflaterOutputStream(FileOutputStream(tmp)).buffered()).use { out ->
            out.writeInt(VECTOR_MAGIC)
            out.writeInt(strokes.size)
            for (s in strokes) {
                out.writeUTF(BrushCodec.toJson(s.brush).toString())
                out.writeLong(s.seed)
                out.writeBoolean(s.erase)
                out.writeInt(s.points.size)
                for (v in s.points) out.writeFloat(v)
            }
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun readVectors(f: File): List<VectorStroke> {
        if (!f.exists()) return emptyList()
        return runCatching {
            DataInputStream(InflaterInputStream(f.inputStream()).buffered()).use { inp ->
                if (inp.readInt() != VECTOR_MAGIC) return emptyList()
                val n = inp.readInt()
                (0 until n).map {
                    val brush = BrushCodec.fromJson(JSONObject(inp.readUTF()))
                    val seed = inp.readLong()
                    val erase = inp.readBoolean()
                    val count = inp.readInt()
                    VectorStroke(brush, FloatArray(count) { inp.readFloat() }, seed, erase)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** LY-06: format log goresan biner, ditambahkan di akhir file. */
    fun appendStrokes(id: String, strokes: List<Stroke>) {
        if (strokes.isEmpty()) return
        writing(id) { DataOutputStream(FileOutputStream(File(dir(id), "strokes.bin"), true).buffered()).use { out ->
            for (s in strokes) {
                out.writeInt(STROKE_MAGIC)
                out.writeUTF(s.layerId)
                out.writeUTF(s.brush.id)
                out.writeInt(s.brush.color)
                out.writeFloat(s.brush.size)
                out.writeFloat(s.brush.flow)
                out.writeBoolean(s.erase)
                out.writeInt(s.points.size / Stroke.POINT_STRIDE)
                for (v in s.points) out.writeFloat(v)
            }
        } }
    }

    // ---------------------------------------------------------------- riwayat versi (FL-07)

    /** Salin keadaan tersimpan saat ini sebagai versi. [auto] = dibuat otomatis per sesi. */
    fun createVersion(id: String, label: String? = null, auto: Boolean = false): String? = writing(id) {
        val base = dir(id)
        if (!File(base, META).exists()) return@writing null
        val ts = System.currentTimeMillis()
        val vdir = File(base, "versions/$ts")
        vdir.mkdirs()
        File(base, META).copyTo(File(vdir, META), overwrite = true)
        File(base, "thumb.png").takeIf { it.exists() }?.copyTo(File(vdir, "thumb.png"), overwrite = true)
        File(base, "layers").takeIf { it.exists() }?.copyRecursively(File(vdir, "layers"), overwrite = true)
        val name = label ?: ((if (auto) tr("Otomatis ") else tr("Versi ")) +
            SimpleDateFormat("d MMM HH:mm", com.drawpaint.app.I18n.locale).format(Date(ts)))
        File(vdir, "label.txt").writeText(name)
        File(vdir, "auto.txt").takeIf { auto }?.writeText("1")
        // Simpan paling banyak 20 versi otomatis.
        val autos = listVersionDirs(id).filter { File(it, "auto.txt").exists() }
        autos.dropLast(20).forEach { it.deleteRecursively() }
        ts.toString()
    }

    private fun listVersionDirs(id: String) = File(dir(id), "versions").listFiles().orEmpty()
        .filter { File(it, META).exists() }.sortedBy { it.name.toLongOrNull() ?: 0L }

    fun listVersions(id: String): List<VersionInfo> = listVersionDirs(id).asReversed().map {
        VersionInfo(it.name, File(it, "label.txt").takeIf { f -> f.exists() }?.readText() ?: it.name,
            it.name.toLongOrNull() ?: 0L, File(it, "thumb.png"))
    }

    /** Kembalikan karya ke versi (keadaan sekarang disimpan dulu sebagai versi). */
    fun restoreVersion(id: String, versionId: String) = writing(id) {
        val vdir = File(dir(id), "versions/$versionId")
        if (!File(vdir, META).exists()) return@writing
        createVersion(id, tr("Sebelum pemulihan"))
        val base = dir(id)
        File(base, "layers").deleteRecursively()
        File(vdir, "layers").takeIf { it.exists() }?.copyRecursively(File(base, "layers"), overwrite = true)
        File(vdir, META).copyTo(File(base, META), overwrite = true)
        File(vdir, "thumb.png").takeIf { it.exists() }?.copyTo(File(base, "thumb.png"), overwrite = true)
        writeMeta(id, readMeta(id).copy(updatedAt = System.currentTimeMillis()))
    }

    fun versionAsCopy(id: String, versionId: String): String? {
        val vdir = File(dir(id), "versions/$versionId")
        if (!File(vdir, META).exists()) return null
        val newId = UUID.randomUUID().toString()
        val nd = dir(newId).apply { mkdirs() }
        File(vdir, META).copyTo(File(nd, META))
        File(vdir, "thumb.png").takeIf { it.exists() }?.copyTo(File(nd, "thumb.png"))
        File(vdir, "layers").takeIf { it.exists() }?.copyRecursively(File(nd, "layers"))
        val m = readMeta(newId)
        val label = File(vdir, "label.txt").takeIf { it.exists() }?.readText() ?: versionId
        writeMeta(newId, m.copy(name = "${m.name} ($label)", createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
        return newId
    }

    fun deleteVersion(id: String, versionId: String) { File(dir(id), "versions/$versionId").deleteRecursively() }

    // ---------------------------------------------------------------- timelapse (UX-05)

    fun timelapseDir(id: String) = File(dir(id), "timelapse").apply { mkdirs() }

    fun addTimelapseFrame(id: String, bmp: Bitmap) {
        val d = timelapseDir(id)
        val n = (d.list()?.size ?: 0)
        FileOutputStream(File(d, String.format(Locale.ROOT, "%06d.jpg", n))).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    fun timelapseFrames(id: String): List<File> = timelapseDir(id).listFiles().orEmpty().filter { it.extension == "jpg" }.sortedBy { it.name }

    fun clearTimelapse(id: String) { File(dir(id), "timelapse").deleteRecursively() }

    // ---------------------------------------------------------------- umum

    fun rename(id: String, name: String) = writing(id) {
        writeMeta(id, readMeta(id).copy(name = name, updatedAt = System.currentTimeMillis()))
    }

    fun duplicate(id: String): String {
        val newId = UUID.randomUUID().toString()
        reading(id) { dir(id).copyRecursively(dir(newId)) }
        File(dir(newId), "versions").deleteRecursively()
        File(dir(newId), "timelapse").deleteRecursively()
        val meta = readMeta(newId)
        writeMeta(newId, meta.copy(name = "${meta.name} (salinan)", createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
        return newId
    }

    /** Salin halaman buku ke buku [notebookId]: isi sama, tanpa riwayat, timelapse, dan data sinkron buku asal. */
    fun copyPage(id: String, notebookId: String): String {
        val newId = UUID.randomUUID().toString()
        val to = dir(newId)
        try {
            val skip = setOf("versions", "timelapse", "sync_base.zip", "remote_ops.jsonl")
            reading(id) {
                dir(id).listFiles().orEmpty().filter { it.name !in skip }.forEach { check(it.copyRecursively(File(to, it.name))) { "Gagal menyalin halaman" } }
            }
            File(to, PAGE_MARK).writeText(notebookId)
        } catch (e: Exception) {
            to.deleteRecursively(); throw e
        }
        return newId
    }

    /** Hapus permanen. Untuk hapus oleh pengguna pakai [Trash]. */
    fun delete(id: String) { dir(id).deleteRecursively() }

    fun meta(id: String): DocMeta = readMeta(id)

    fun loadThumbnail(file: File): Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    fun dir(id: String) = File(root, id)

    private fun summary(id: String, m: DocMeta) = ArtworkSummary(id, m.name, m.width, m.height, m.updatedAt, File(dir(id), "thumb.png"))

    /** Belum ada tulisan atau gambar di halaman ini (layer kertas yang terkunci tidak dihitung). */
    fun isBlank(id: String): Boolean = runCatching {
        readMeta(id).layers.filterNot { it.locked }.all { l ->
            val d = File(dir(id), "layers/${l.id}")
            d.listFiles().orEmpty().none { it.isFile && it.extension == "bin" } && (l.type != LayerType.VECTOR || readVectors(File(d, VECTOR)).isEmpty())
        }
    }.getOrDefault(false)

    private fun readMeta(id: String): DocMeta = parseMeta(File(dir(id), META).readText())

    private fun writeMeta(id: String, m: DocMeta) {
        val d = dir(id).apply { mkdirs() }
        val tmp = File(d, "$META.tmp")
        tmp.writeText(metaJson(m).toString())
        val target = File(d, META)
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }

    // ---------------------------------------------------------------- satu penulis per karya

    /**
     * Simpanan editor, salinan untuk sinkron, dan penggantian isi halaman memakai file yang sama. Kalau berjalan
     * bersamaan hasilnya campuran, jadi yang menulis menunggu yang lain selesai; yang hanya membaca boleh bersamaan.
     */
    fun <T> writing(id: String, block: () -> T): T = lock(id).write(block)
    fun <T> reading(id: String, block: () -> T): T = lock(id).read(block)
    private fun lock(id: String) = LOCKS.getOrPut(dir(id).path) { ReentrantReadWriteLock() }

    companion object {
        /** Untuk semua ArtworkStore: layar, sinkron, dan pekerja latar masing-masing membuat miliknya sendiri. */
        private val LOCKS = ConcurrentHashMap<String, ReentrantReadWriteLock>()
        const val META = "meta.json"
        /** Penanda halaman buku catatan; halaman tidak tampil sebagai karya di galeri. */
        const val PAGE_MARK = "page.txt"
        private const val VECTOR = "vector.bin"
        private const val STROKE_MAGIC = 0x44505354 // "DPST"
        private const val VECTOR_MAGIC = 0x44505643 // "DPVC"

        fun parseMeta(text: String): DocMeta {
            val o = JSONObject(text)
            val arr = o.getJSONArray("layers")
            val layers = (0 until arr.length()).map { i ->
                val l = arr.getJSONObject(i)
                val adj = l.optJSONObject("adjust")?.let { a ->
                    val type = runCatching { FilterType.valueOf(a.getString("type")) }.getOrNull()
                    val p = a.optJSONArray("p")
                    type?.let { t -> Adjustment(t, (0 until (p?.length() ?: 0)).map { p!!.getDouble(it).toFloat() }) }
                }
                LayerMeta(
                    id = l.getString("id"),
                    name = l.optString("name", "Layer"),
                    visible = l.optBoolean("visible", true),
                    opacity = l.optDouble("opacity", 1.0).toFloat(),
                    locked = l.optBoolean("locked", false),
                    type = runCatching { LayerType.valueOf(l.optString("type", "RASTER")) }.getOrDefault(LayerType.RASTER),
                    blend = runCatching { BlendMode.valueOf(l.optString("blend", "NORMAL")) }.getOrDefault(BlendMode.NORMAL),
                    clip = l.optBoolean("clip", false),
                    alphaLock = l.optBoolean("alphaLock", false),
                    group = l.optString("group").ifEmpty { null },
                    hasMask = l.optBoolean("hasMask", false),
                    maskEnabled = l.optBoolean("maskEnabled", true),
                    adjust = adj,
                )
            }
            val garr = o.optJSONArray("groups")
            val groups = (0 until (garr?.length() ?: 0)).map { i ->
                val g = garr!!.getJSONObject(i)
                LayerGroup(g.getString("id"), g.optString("name", tr("Grup")), g.optBoolean("visible", true),
                    g.optDouble("opacity", 1.0).toFloat(), g.optBoolean("collapsed", false))
            }
            return DocMeta(
                name = o.optString("name", tr("Tanpa judul")),
                width = o.getInt("width"),
                height = o.getInt("height"),
                background = o.optInt("background", 0xFFFFFFFF.toInt()),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                layers = layers,
                activeLayerId = o.optString("activeLayerId").ifEmpty { null },
                groups = groups,
            )
        }

        fun metaJson(m: DocMeta): JSONObject {
            val o = JSONObject()
            o.put("version", 2)
            o.put("name", m.name)
            o.put("width", m.width)
            o.put("height", m.height)
            o.put("background", m.background)
            o.put("bitDepth", 8)
            o.put("colorProfile", "sRGB")
            o.put("createdAt", m.createdAt)
            o.put("updatedAt", m.updatedAt)
            o.put("activeLayerId", m.activeLayerId ?: "")
            o.put("layers", JSONArray().apply {
                m.layers.forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id); put("name", l.name); put("visible", l.visible)
                        put("opacity", l.opacity.toDouble()); put("locked", l.locked); put("type", l.type.name)
                        put("blend", l.blend.name); put("clip", l.clip); put("alphaLock", l.alphaLock)
                        put("group", l.group ?: ""); put("hasMask", l.hasMask); put("maskEnabled", l.maskEnabled)
                        l.adjust?.let { a ->
                            put("adjust", JSONObject().put("type", a.type.name).put("p", JSONArray(a.p.map { it.toDouble() })))
                        }
                    })
                }
            })
            o.put("groups", JSONArray().apply {
                m.groups.forEach { g ->
                    put(JSONObject().put("id", g.id).put("name", g.name).put("visible", g.visible)
                        .put("opacity", g.opacity.toDouble()).put("collapsed", g.collapsed))
                }
            })
            return o
        }
    }
}
