package com.drawpaint.app.data

import com.drawpaint.app.engine.InkFlip
import com.drawpaint.app.engine.LayerLook
import com.drawpaint.app.engine.tileX
import com.drawpaint.app.engine.tileY
import com.drawpaint.app.engine.tilesIn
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
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.SaveData
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.engine.TileData
import com.drawpaint.app.engine.VectorStroke
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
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
import kotlin.math.max
import kotlin.math.min
import android.graphics.Canvas
import android.graphics.Paint
import com.drawpaint.app.I18n
import java.util.Arrays

data class ArtworkSummary(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val updatedAt: Long,
    val thumbnail: File,
    val createdAt: Long = updatedAt,
)

/** [label] kosong = disimpan pengguna tanpa nama. [at] = kapan disimpan; untuk yang [auto] kapan isinya terakhir diubah. */
data class VersionInfo(val id: String, val label: String, val at: Long, val thumbnail: File, val auto: Boolean = false)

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

    /** [id] halaman sebuah buku, bukan sketsa. */
    private fun isPage(id: String) = File(dir(id), PAGE_MARK).exists()

    fun create(name: String, width: Int, height: Int, background: Int = 0xFFFFFFFF.toInt()): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val layer = LayerMeta(UUID.randomUUID().toString(), "Layer 1", true, 1f, false, LayerType.RASTER)
        writeMeta(id, DocMeta(name, width, height, background, now, now, listOf(layer), layer.id))
        return id
    }

    fun hasThumb(id: String) = File(dir(id), "thumb.png").exists()

    /** Ganti gambar mini karya [id]. [picture] didaur ulang. */
    fun writeThumb(id: String, picture: Bitmap) {
        val tmp = File(dir(id), "thumb.png.tmp")
        FileOutputStream(tmp).use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        replace(tmp, File(dir(id), "thumb.png"))
        picture.recycle()
    }

    /** Buat karya dari layer impor (PSD/ORA). [layers] bawah -> atas. */
    fun createFromLayers(
        name: String, width: Int, height: Int, layers: List<ImportedLayer>, groups: List<LayerGroup> = emptyList(),
        background: Int = 0xFFFFFFFF.toInt(), activeIndex: Int = -1,
    ): String = Intake(width, height).apply { layers.forEach(::add) }.finish(name, groups, background, activeIndex)

    /** Karya baru yang layernya datang satu per satu dari bawah ke atas, jadi tidak harus ada di memori semuanya sekaligus. */
    inner class Intake(private val width: Int, private val height: Int) {
        private val id = UUID.randomUUID().toString()
        private val metas = ArrayList<LayerMeta>()
        val count get() = metas.size

        fun add(l: ImportedLayer) {
            val lid = UUID.randomUUID().toString()
            writeLayerPixels(id, lid, l.rgba, width, height, mask = false)
            metas.add(LayerMeta(lid, l.name, l.visible, l.opacity, l.locked, l.type, l.blend, l.clip, false, l.group))
        }

        /** Karyanya baru ada di daftar setelah ini; hasilnya id-nya. */
        fun finish(name: String, groups: List<LayerGroup> = emptyList(), background: Int = 0xFFFFFFFF.toInt(), activeIndex: Int = -1): String {
            if (metas.isEmpty()) metas.add(LayerMeta(UUID.randomUUID().toString(), "Layer 1", true, 1f, false, LayerType.RASTER))
            val now = System.currentTimeMillis()
            val active = metas.getOrNull(activeIndex)?.id ?: metas.last().id
            writeMeta(id, DocMeta(name, width, height, background, now, now, metas, active, groups))
            return id
        }

        /** Batal: buang yang sudah ditulis. */
        fun drop() { dir(id).deleteRecursively() }
    }

    fun load(id: String): DocumentData = reading(id) {
        val meta = readMeta(id)
        val tiles = ArrayList<TileData>()
        val vectors = HashMap<String, List<VectorStroke>>()
        for (layer in meta.layers) {
            val layerDir = File(dir(id), "layers/${layer.id}")
            if (layer.type != LayerType.OBJECT) readTiles(layerDir, meta, layer.id, false, tiles)
            if (layer.hasMask) readTiles(File(layerDir, "mask"), meta, layer.id, true, tiles)
            if (layer.type.listed) vectors[layer.id] = readVectors(File(layerDir, VECTOR))
        }
        // Fotonya dibaca di sini, supaya thread gambar tidak menunggu.
        vectors.values.forEach { list -> list.forEach { ObjectArt.warm(it) } }
        DocumentData(meta, tiles, vectors)
    }

    private fun readTiles(dir: File, meta: DocMeta, layerId: String, mask: Boolean, out: MutableList<TileData>) =
        eachTile(dir, meta) { tx, ty, bytes -> out.add(TileData(layerId, tx, ty, bytes, mask)) }

    private inline fun eachTile(dir: File, meta: DocMeta, rows: IntRange? = null, use: (tx: Int, ty: Int, pixels: ByteArray) -> Unit) {
        for (f in dir.listFiles().orEmpty()) {
            if (!f.isFile || f.extension != "bin") continue
            val parts = f.nameWithoutExtension.split("_")
            if (parts.size != 2) continue
            val tx = parts[0].toIntOrNull() ?: continue
            val ty = parts[1].toIntOrNull() ?: continue
            if (rows != null && ty !in rows) continue
            val w = min(TILE, meta.width - tx * TILE)
            val h = min(TILE, meta.height - ty * TILE)
            if (w <= 0 || h <= 0) continue
            val bytes = runCatching { InflaterInputStream(f.inputStream()).use { it.readBytes() } }.getOrNull() ?: continue
            if (bytes.size == w * h * 4) use(tx, ty, bytes)
        }
    }

    fun save(id: String, data: SaveData) = writing(id) {
        keepBefore(id)
        val old = readMeta(id)
        val base = dir(id)
        // Fotonya tidak ikut berubah ukuran; yang tidak lagi dipakai dihapus di bawah.
        if (data.resized) File(base, "layers").walkBottomUp().filter { it.isFile && it.extension != PICTURE }.forEach { it.delete() }
        for (t in data.tiles) {
            val sub = if (t.mask) "layers/${t.layerId}/mask" else "layers/${t.layerId}"
            val f = File(base, "$sub/${t.tx}_${t.ty}.bin")
            val px = t.pixels
            if (px == null) { f.delete(); continue }
            writeTile(f, px)
        }
        for ((layerId, strokes) in data.vectors) writeVectors(File(base, "layers/$layerId/$VECTOR"), strokes)
        val objects = data.layers.filter { it.type == LayerType.OBJECT }.map { it.id }.toSet()
        for (layerId in data.vectors.keys) if (layerId in objects) dropPictures(File(base, "layers/$layerId"), data.vectors.getValue(layerId))
        // Hapus folder layer dan mask yang sudah tidak ada.
        val keep = data.layers.associateBy { it.id }
        File(base, "layers").listFiles().orEmpty().forEach { d ->
            val lm = keep[d.name]
            if (lm == null) { dropPictures(d, emptyList()); d.deleteRecursively() }
            else if (!lm.hasMask) File(d, "mask").deleteRecursively()
        }
        data.thumbnail?.let { writeThumb(id, it) }
        writeMeta(id, old.copy(
            updatedAt = System.currentTimeMillis(), layers = data.layers, activeLayerId = data.activeLayerId,
            groups = data.groups,
            width = if (data.width > 0) data.width else old.width,
            height = if (data.height > 0) data.height else old.height,
            background = data.background ?: old.background,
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

    /**
     * Ganti isi layer terkunci bernama [name] di paling bawah halaman dengan [image] seukuran halaman (null = kosong; layernya
     * dibuat kalau belum ada), dan warna dasarnya dengan [background]. [looks] = tampilan layer lain, per nama. [ink] =
     * sesuaikan juga warna tulisannya.
     */
    fun repaint(id: String, name: String, image: Bitmap?, background: Int, looks: Map<String, LayerLook>, ink: InkFlip? = null) = writing(id) {
        keepBefore(id)
        val m = readMeta(id)
        val old = m.layers.firstOrNull { it.name == name && it.type == LayerType.RASTER }
        val layer = old ?: image?.let { LayerMeta(UUID.randomUUID().toString(), name, true, 1f, true, LayerType.RASTER) }
        if (layer != null) {
            File(dir(id), "layers/${layer.id}").listFiles().orEmpty().filter { it.extension == "bin" }.forEach { it.delete() }
            if (image != null) writeLayerPixels(id, layer.id, NotebookStore.bitmapBytes(image), m.width, m.height, mask = false)
        }
        if (ink != null) m.layers.filter { NotebookStore.holdsInk(it.name, it.type) }.forEach { flipInk(id, m, it, ink) }
        writeMeta(id, m.copy(updatedAt = System.currentTimeMillis(), background = background,
            layers = listOfNotNull(layer.takeIf { old == null }) + m.layers.map { l -> looks[l.name]?.takeIf { it.blend != l.blend }?.let { l.copy(blend = it.blend, opacity = it.opacity) } ?: l }))
    }

    private fun flipInk(id: String, m: DocMeta, l: LayerMeta, ink: InkFlip) {
        val d = File(dir(id), "layers/${l.id}")
        if (l.type.listed) {
            val old = readVectors(File(d, VECTOR)); val next = old.map(ink::stroke)
            if (next.indices.all { next[it] === old[it] }) return
            writeVectors(File(d, VECTOR), next)
        }
        if (l.type != LayerType.OBJECT) eachTile(d, m) { tx, ty, px -> if (ink.pixels(px)) writeTile(File(d, "${tx}_$ty.bin"), px) }
    }

    /**
     * Ganti isi layer tulisan [layerId] dengan berkas [file], yang isinya [strokes]. Gambarnya dibuat ulang hanya di sekitar
     * [touched]; kanvas menggambarnya lagi dengan teliti saat halamannya dibuka.
     */
    fun replaceInk(id: String, layerId: String, file: ByteArray, strokes: List<VectorStroke>, touched: List<VectorStroke>) = writing(id) {
        keepBefore(id)
        putInk(id, layerId, file, strokes, touched)
    }

    private fun putInk(id: String, layerId: String, file: ByteArray, strokes: List<VectorStroke>, touched: List<VectorStroke>) {
        val d = File(dir(id), "layers/$layerId").apply { mkdirs() }
        val tmp = File(d, "$VECTOR.tmp")
        tmp.writeBytes(file)
        replace(tmp, File(d, VECTOR))
        val meta = readMeta(id)
        // Bila gagal (memori habis), gambarnya menyusul saat halamannya dibuka.
        runCatching {
            for (key in touched.flatMapTo(HashSet()) { s -> s.box?.let { tilesIn(it, meta.width, meta.height) }.orEmpty() }) {
                val tx = tileX(key); val ty = tileY(key)
                val w = min(TILE, meta.width - tx * TILE); val h = min(TILE, meta.height - ty * TILE)
                val near = strokes.filter { s -> s.box?.let { it[0] < tx * TILE + w && it[2] > tx * TILE && it[1] < ty * TILE + h && it[3] > ty * TILE } == true }
                val f = File(d, "${tx}_$ty.bin")
                if (near.isEmpty()) { f.delete(); continue }
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                // Baris pertama tile adalah yang terbawah.
                val c = Canvas(b).apply { translate(0f, h.toFloat()); scale(1f, -1f); translate(-(tx * TILE).toFloat(), -(ty * TILE).toFloat()) }
                PdfInk.draw(c, near)
                val px = ByteArray(w * h * 4)
                b.copyPixelsToBuffer(ByteBuffer.wrap(px))
                b.recycle()
                writeTile(f, px)
            }
        }
        writeMeta(id, meta.copy(updatedAt = System.currentTimeMillis()))
    }

    /** Isi halaman [id] yang masih kosong dan belum pernah dibuka: goresan dan benda per nama layer. */
    fun fill(id: String, things: Map<String, List<VectorStroke>>) = writing(id) {
        for ((name, list) in things) {
            if (list.isEmpty()) continue
            val meta = readMeta(id)
            val which = ObjectLayer.entries.firstOrNull { it.label == name }
            if (which == null) {
                val layer = meta.layers.first { it.name == name && it.type == LayerType.VECTOR }
                putInk(id, layer.id, ByteArrayOutputStream().also { VectorFile.write(it, list) }.toByteArray(), list, list)
                continue
            }
            writeVectors(File(dir(id), "layers/${which.id}/$VECTOR"), list)
            if (meta.layers.any { it.id == which.id }) continue
            val at = if (which == ObjectLayer.BACK) meta.layers.indexOfFirst { it.name != NotebookStore.PAPER_LAYER }.coerceAtLeast(0) else meta.layers.size
            writeMeta(id, meta.copy(updatedAt = System.currentTimeMillis(), layers = meta.layers.toMutableList().apply { add(at, LayerMeta(which.id, which.label, true, 1f, false, LayerType.OBJECT)) }))
        }
    }

    /** Layer [layerId] punya piksel. */
    fun hasPixels(id: String, layerId: String): Boolean = File(dir(id), "layers/$layerId").listFiles().orEmpty().any { it.extension == "bin" && it.name != VECTOR }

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
        if (!mask && meta.layers.any { it.id == layerId && it.type == LayerType.OBJECT }) return@reading objectPixels(id, layerId, w, h)
        val out = ByteArray(w * h * 4)
        val d = File(dir(id), "layers/$layerId")
        var any = false
        eachTile(if (mask) File(d, "mask") else d, meta) { tx, ty, px ->
            any = true
            val x0 = tx * TILE; val y0 = ty * TILE
            val tw = min(TILE, w - x0); val th = min(TILE, h - y0)
            for (r in 0 until th) {
                val docY = y0 + (th - 1 - r)
                System.arraycopy(px, r * tw * 4, out, (docY * w + x0) * 4, tw * 4)
            }
        }
        if (mask && !any) Arrays.fill(out, (-1).toByte())
        out
    }

    /**
     * Gambar layer [l] (tanpa mask-nya) ke [c] potong demi potong, tanpa menyalin seluruh halaman ke memori dulu. [rows] = baris
     * tile yang dibaca; null = semuanya. [ink] = penyesuaian warna tulisannya.
     */
    fun paintLayer(c: Canvas, id: String, meta: DocMeta, l: LayerMeta, paint: Paint, rows: IntRange? = null, ink: InkFlip? = null) = reading(id) {
        val d = File(dir(id), "layers/${l.id}")
        if (l.type == LayerType.OBJECT) {
            val list = readVectors(File(d, VECTOR))
            if (list.isEmpty()) return@reading
            val n = c.saveLayer(null, paint)
            list.forEach { ObjectArt.paint(c, ink?.stroke(it) ?: it) }
            c.restoreToCount(n)
            return@reading
        }
        var tile: Bitmap? = null
        eachTile(d, meta, rows) { tx, ty, px ->
            val w = min(TILE, meta.width - tx * TILE); val h = min(TILE, meta.height - ty * TILE)
            val b = tile?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { tile?.recycle(); tile = it }
            ink?.pixels(px)
            b.copyPixelsFromBuffer(ByteBuffer.wrap(px))
            // Baris pertama tile adalah yang terbawah.
            val n = c.save()
            c.translate((tx * TILE).toFloat(), (ty * TILE + h).toFloat())
            c.scale(1f, -1f)
            c.drawBitmap(b, 0f, 0f, paint)
            c.restoreToCount(n)
        }
        tile?.recycle()
    }

    /** Foto dan teks tidak disimpan sebagai piksel, jadi digambar di sini. */
    private fun objectPixels(id: String, layerId: String, w: Int, h: Int): ByteArray {
        val list = readVectors(File(dir(id), "layers/$layerId/$VECTOR"))
        val out = ByteArray(w * h * 4)
        if (list.isEmpty()) return out
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        list.forEach { ObjectArt.paint(c, it) }
        bmp.copyPixelsToBuffer(ByteBuffer.wrap(out))
        bmp.recycle()
        return out
    }

    // ---------------------------------------------------------------- goresan vektor

    /** Goresan satu layer vektor, tanpa memuat pikselnya. */
    fun vectors(id: String, layerId: String): List<VectorStroke> = reading(id) { readVectors(File(dir(id), "layers/$layerId/$VECTOR")) }

    /** Tulis dulu gambar milik benda di [strokes] yang belum ada di folder layernya. */
    private fun writePictures(d: File, strokes: List<VectorStroke>) {
        for (pic in strokes.mapNotNullTo(HashSet()) { it.obj?.image }) {
            val to = File(d, "$pic.$PICTURE")
            if (!to.exists()) {
                val bytes = Pictures.bytes(pic) ?: continue
                val tmp = File(d, to.name + ".tmp")
                tmp.writeBytes(bytes)
                replace(tmp, to)
            }
            Pictures.know(pic, to)
        }
    }

    /** Hapus gambar yang tidak lagi dipakai [strokes]; isinya masih diingat untuk urungan. */
    private fun dropPictures(d: File, strokes: List<VectorStroke>) {
        val used = strokes.mapNotNullTo(HashSet()) { it.obj?.image }
        for (f in d.listFiles().orEmpty()) if (f.extension == PICTURE && f.nameWithoutExtension !in used) {
            Pictures.remember(f.nameWithoutExtension, f)
            f.delete()
        }
    }

    private fun writeVectors(f: File, strokes: List<VectorStroke>) {
        f.parentFile?.mkdirs()
        f.parentFile?.let { writePictures(it, strokes) }
        val tmp = File(f.parentFile, f.name + ".tmp")
        VectorFile.write(FileOutputStream(tmp), strokes)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun readVectors(f: File): List<VectorStroke> {
        if (!f.exists()) return emptyList()
        val strokes = runCatching { VectorFile.read(f.inputStream()) }.getOrDefault(emptyList())
        for (pic in strokes.mapNotNullTo(HashSet()) { it.obj?.image }) Pictures.know(pic, File(f.parentFile, "$pic.$PICTURE"))
        return strokes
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

    /** Salin keadaan tersimpan saat ini sebagai versi. [auto] = dibuat sendiri, hanya kalau ada isi baru. */
    fun createVersion(id: String, label: String = "", auto: Boolean = false): String? = writing(id) {
        val base = dir(id)
        if (!File(base, META).exists()) return@writing null
        if (auto && (isBlank(id) || versionDirs(id).lastOrNull()?.let { updatedAt(File(it, META)) } == updatedAt(File(base, META)))) return@writing null
        val versions = File(base, "versions")
        var ts = System.currentTimeMillis()
        while (File(versions, "$ts").exists()) ts++
        // Disalin di samping dulu: versi yang baru tersalin sebagian (penyimpanan penuh) tidak boleh sampai dipulihkan.
        val copy = File(versions, "baru.tmp").apply { deleteRecursively(); mkdirs() }
        try {
            File(base, META).copyTo(File(copy, META))
            File(base, "thumb.png").takeIf { it.exists() }?.copyTo(File(copy, "thumb.png"))
            File(base, "layers").takeIf { it.exists() }?.copyRecursively(File(copy, "layers"))
            File(copy, "label.txt").writeText(label)
            if (auto) File(copy, AUTO).writeText("1")
            if (!copy.renameTo(File(versions, "$ts"))) throw IOException("Versi tidak bisa disimpan")
        } finally {
            copy.deleteRecursively()
        }
        if (auto) autoVersions(id).dropLast(autosKept(id)).forEach { it.deleteRecursively() }
        ts.toString()
    }

    /**
     * Dipanggil sebelum isi halaman buku [id] diganti, oleh siapa pun: isinya dari hari sebelumnya disimpan dulu sebagai
     * versi. Sketsa menyimpan versinya saat dibuka.
     */
    fun keepBefore(id: String) {
        if (!isPage(id)) return
        // Versi yang gagal disalin tidak boleh menggagalkan perubahannya.
        runCatching { if (dayOf(readMeta(id).updatedAt) != dayOf(System.currentTimeMillis())) createVersion(id, auto = true) }
    }

    private fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Satu buku bisa ratusan halaman, dan satu halaman pindaian belasan MB. */
    private fun autosKept(id: String) = when {
        !isPage(id) -> 20
        File(dir(id), "layers").walkTopDown().filter { it.isFile }.sumOf { it.length() } > BIG_PAGE -> 1
        else -> 3
    }

    private fun updatedAt(meta: File): Long? = runCatching { parseMeta(meta.readText()).updatedAt }.getOrNull()

    /** Yang terlama dulu. */
    private fun versionDirs(id: String) = File(dir(id), "versions").listFiles().orEmpty()
        .filter { it.name.toLongOrNull() != null && File(it, META).exists() }.sortedBy { it.name.toLong() }

    internal fun autoVersions(id: String) = versionDirs(id).filter { File(it, AUTO).exists() }

    /** Hapus versi otomatis semua karya; yang disimpan pengguna tetap ada. */
    fun clearAutoVersions() = root.list().orEmpty().filter { File(dir(it), "versions").exists() }
        .forEach { id -> writing(id) { autoVersions(id).forEach { it.deleteRecursively() } } }

    private fun versionInfo(d: File): VersionInfo {
        val auto = File(d, AUTO).exists()
        val saved = d.name.toLong()
        return VersionInfo(d.name, File(d, "label.txt").takeIf { it.exists() }?.readText().orEmpty(),
            if (auto) updatedAt(File(d, META)) ?: saved else saved, File(d, "thumb.png"), auto)
    }

    private fun versionDir(id: String, versionId: String) =
        versionDirs(id).firstOrNull { it.name == versionId } ?: error(tr("Versi itu sudah tidak ada"))

    fun listVersions(id: String): List<VersionInfo> = versionDirs(id).asReversed().map(::versionInfo)

    /** Kembalikan isi karya ke versi (keadaan sekarang disimpan dulu sebagai versi). Namanya tidak ikut kembali. */
    fun restoreVersion(id: String, versionId: String) = writing(id) {
        val from = versionDir(id, versionId)
        createVersion(id, tr("Sebelum dipulihkan"))
        putVersion(from, id)
    }

    /** Isi [id] menjadi isi versi [from]. */
    private fun putVersion(from: File, id: String) {
        val base = dir(id)
        val layers = File(base, "layers.tmp").apply { deleteRecursively(); mkdirs() }
        File(from, "layers").takeIf { it.exists() }?.copyRecursively(layers)
        File(base, "layers").deleteRecursively()
        if (!layers.renameTo(File(base, "layers"))) throw IOException("Isi versi tidak bisa dipasang")
        val now = readMeta(id)
        writeMeta(id, parseMeta(File(from, META).readText()).copy(name = now.name, createdAt = now.createdAt, updatedAt = System.currentTimeMillis()))
        val thumb = File(base, "thumb.png")
        File(from, "thumb.png").let { if (it.exists()) it.copyTo(thumb, overwrite = true) else thumb.delete() }
    }

    /** Karya baru berisi versi [versionId] dari [id]. Salinan halaman buku belum masuk ke daftar halaman bukunya. */
    fun versionAsCopy(id: String, versionId: String): String {
        val from = versionDir(id, versionId)
        if (isPage(id)) return copyPage(id, File(dir(id), PAGE_MARK).readText()).also { putVersion(from, it) }
        val time = SimpleDateFormat("d MMM ${I18n.clock}", I18n.locale).format(Date(versionInfo(from).at))
        return duplicate(id, "${readMeta(id).name} ($time)").also { putVersion(from, it) }
    }

    fun deleteVersion(id: String, versionId: String) { File(dir(id), "versions/$versionId").deleteRecursively() }

    // ---------------------------------------------------------------- timelapse (UX-05)

    fun timelapseDir(id: String) = File(dir(id), "timelapse").apply { mkdirs() }

    fun addTimelapseFrame(id: String, bmp: Bitmap) {
        FileOutputStream(nextFrame(id)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    /** Berkas untuk gambar proses berikutnya. Rekaman yang sangat panjang dijarangkan, jadi seluruh prosesnya tetap ada. */
    internal fun nextFrame(id: String): File {
        val all = timelapseFrames(id)
        if (all.size >= MAX_FRAMES) all.filterIndexed { i, _ -> i % 2 == 1 }.forEach { it.delete() }
        val n = (all.lastOrNull()?.nameWithoutExtension?.toIntOrNull() ?: -1) + 1
        return File(timelapseDir(id), String.format(Locale.ROOT, "%06d.jpg", n))
    }

    fun timelapseFrames(id: String): List<File> = timelapseDir(id).listFiles().orEmpty().filter { it.extension == "jpg" }.sortedBy { it.name }

    fun clearTimelapse(id: String) { File(dir(id), "timelapse").deleteRecursively() }

    // ---------------------------------------------------------------- umum

    fun rename(id: String, name: String) = writing(id) {
        writeMeta(id, readMeta(id).copy(name = name, updatedAt = System.currentTimeMillis()))
    }

    fun duplicate(id: String, name: String = tr("%1\$s (salinan)", readMeta(id).name)): String {
        val newId = UUID.randomUUID().toString()
        copyTo(newId, id, setOf("versions", "timelapse", "sync_base.zip", PageTurn.MARK))
        writeMeta(newId, readMeta(newId).copy(name = name, createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
        return newId
    }

    /** Salin berkas-berkas [id] ke karya baru [to], kecuali yang bernama [skip]. */
    private fun copyTo(to: String, id: String, skip: Set<String>) = try {
        reading(id) {
            dir(id).listFiles().orEmpty().filter { it.name !in skip }.forEach { check(it.copyRecursively(File(dir(to), it.name))) { "Gagal menyalin halaman" } }
        }
    } catch (e: Exception) {
        dir(to).deleteRecursively(); throw e
    }

    /** Salin halaman buku ke buku [notebookId]: isi sama, tanpa riwayat, timelapse, dan data sinkron buku asal. */
    fun copyPage(id: String, notebookId: String): String {
        val newId = UUID.randomUUID().toString()
        copyTo(newId, id, setOf("versions", "timelapse", "sync_base.zip", "remote_ops.jsonl", PageTurn.MARK))
        File(dir(newId), PAGE_MARK).writeText(notebookId)
        return newId
    }

    // ---------------------------------------------------------------- putar halaman

    /**
     * Salinan [id] yang diputar [degrees] searah jarum jam, lengkap dengan riwayat versinya. Yang bisa dihitung lagi dari
     * tulisannya (teks yang terbaca, tanda tanya) tidak ikut: tulisan yang tadinya miring sekarang bisa dibaca.
     */
    fun turned(id: String, degrees: Int): String {
        val newId = UUID.randomUUID().toString()
        copyTo(newId, id, setOf("layers", "versions", "strokes.bin", META, "thumb.png", PageText.FILE, Questions.FILE, PdfText.FILE, PdfForm.FILE, PagePaper.FILE, PdfSource.MARK,
            "sync_base.zip", "remote_ops.jsonl", PageTurn.MARK))
        try {
            reading(id) {
                val from = dir(id); val to = dir(newId).apply { mkdirs() }
                val t = turnState(from, to, degrees)
                turnLog(File(from, "strokes.bin"), File(to, "strokes.bin"), t)
                PdfText.save(to, PdfText.load(from).map { TextLine(it.candidates, t.box(it.bounds), it.edges, Math.floorMod(it.turn - degrees, 360)) })
                PdfForm.turned(from, to, t)
                PagePaper.turned(from, to, degrees)
                PdfSource.of(from)?.let { s ->
                    val paper = parseMeta(File(from, META).readText()).layers.firstOrNull { it.name == NotebookStore.PAPER_LAYER }?.id
                    val same = paper != null && PdfSource.print(this, id, paper) == s.paper
                    PdfSource(s.key, s.index, s.width, s.height, if (same) PdfSource.print(this, newId, paper!!) else 0L, Math.floorMod(s.turn + degrees, 360)).save(to)
                }
                for (v in versionDirs(id)) {
                    val copy = File(to, "versions/${v.name}")
                    // Versi yang rusak memang sudah tidak bisa dipulihkan; halamannya tetap bisa diputar.
                    runCatching {
                        copy.mkdirs()
                        turnState(v, copy, degrees)
                        v.listFiles().orEmpty().filter { it.extension == "txt" }.forEach { it.copyTo(File(copy, it.name)) }
                    }.onFailure { copy.deleteRecursively(); if (it is IOException) throw it }
                }
                val m = parseMeta(File(to, META).readText())
                File(to, META).writeText(metaJson(m.copy(updatedAt = System.currentTimeMillis())).toString())
            }
        } catch (e: Throwable) {
            dir(newId).deleteRecursively()
            throw e
        }
        return newId
    }

    /** Isi satu keadaan halaman (sekarang, atau sebuah versi) di folder [from], diputar ke folder [to]. */
    private fun turnState(from: File, to: File, degrees: Int): QuarterTurn {
        val m = parseMeta(File(from, META).readText())
        val t = QuarterTurn(degrees, m.width, m.height)
        for (l in m.layers) {
            val a = File(from, "layers/${l.id}"); val b = File(to, "layers/${l.id}")
            if (l.type != LayerType.OBJECT) turnTiles(a, b, m, t, false)
            if (l.hasMask) turnTiles(File(a, "mask"), File(b, "mask"), m, t, true)
            a.listFiles().orEmpty().filter { it.isFile && it.extension == PICTURE }.forEach { it.copyTo(File(b, it.name)) }
            val ink = File(a, VECTOR)
            // Berkas yang tidak terbaca menggagalkan semuanya, supaya tulisannya tidak hilang diam-diam.
            if (ink.exists()) { b.mkdirs(); VectorFile.write(FileOutputStream(File(b, VECTOR)), VectorFile.read(ink.inputStream()).map(t::stroke)) }
        }
        File(from, "thumb.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.let { old ->
            val new = QuarterTurn.bitmap(old, t.degrees)
            FileOutputStream(File(to, "thumb.png")).use { new.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (new !== old) new.recycle()
            old.recycle()
        }
        File(to, META).writeText(metaJson(m.copy(width = t.outW, height = t.outH)).toString())
        return t
    }

    /** Tile demi tile, dengan dua baris tile asal di memori: papan yang sangat lebar tidak muat seluruhnya. */
    private fun turnTiles(from: File, to: File, m: DocMeta, t: QuarterTurn, mask: Boolean) {
        if (from.listFiles().orEmpty().none { it.isFile && it.extension == "bin" }) return
        val room = 2 * ((max(m.width, m.height) - 1) / TILE + 1) + 2
        val near = object : LinkedHashMap<Int, IntArray>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, IntArray>?) = size > room
        }
        val none = IntArray(0)
        fun source(tx: Int, ty: Int) = near.getOrPut(ty * 4096 + tx) {
            val size = min(TILE, m.width - tx * TILE) * min(TILE, m.height - ty * TILE)
            val bytes = File(from, "${tx}_$ty.bin").takeIf { it.exists() }?.let { f -> runCatching { InflaterInputStream(f.inputStream()).use { it.readBytes() } }.getOrNull() }
            if (bytes == null || bytes.size != size * 4) none else IntArray(size).also { ByteBuffer.wrap(bytes).asIntBuffer().get(it) }
        }
        fun one(tx: Int, ty: Int) {
            val w = min(TILE, t.outW - tx * TILE); val h = min(TILE, t.outH - ty * TILE)
            val out = IntArray(w * h)
            val blank = if (mask) -1 else 0
            if (mask) Arrays.fill(out, blank)
            var any = false
            var lastX = -1; var lastY = -1; var px = none; var pw = 0; var ph = 0
            for (r in 0 until h) for (c in 0 until w) {
                // Baris pertama tile adalah yang terbawah.
                val ox = tx * TILE + c; val oy = ty * TILE + h - 1 - r
                val sx = t.fromX(ox, oy); val sy = t.fromY(ox, oy)
                val stx = sx / TILE; val sty = sy / TILE
                if (stx != lastX || sty != lastY) {
                    lastX = stx; lastY = sty; px = source(stx, sty)
                    pw = min(TILE, m.width - stx * TILE); ph = min(TILE, m.height - sty * TILE)
                }
                if (px.isEmpty()) continue
                val v = px[(ph - 1 - (sy - sty * TILE)) * pw + sx - stx * TILE]
                out[r * w + c] = v
                if (v != blank) any = true
            }
            if (any) writeTile(File(to, "${tx}_$ty.bin"), ByteArray(out.size * 4).also { ByteBuffer.wrap(it).asIntBuffer().put(out) })
        }
        val cols = 0..(t.outW - 1) / TILE; val rows = 0..(t.outH - 1) / TILE
        // Urutannya menelusuri halaman asal baris demi baris.
        if (t.degrees % 180 != 0) for (tx in cols) for (ty in rows) one(tx, ty) else for (ty in rows) for (tx in cols) one(tx, ty)
    }

    private fun turnLog(from: File, to: File, t: QuarterTurn) {
        if (!from.exists()) return
        DataInputStream(from.inputStream().buffered()).use { i ->
            DataOutputStream(FileOutputStream(to).buffered()).use { o ->
                try {
                    while (i.readInt() == STROKE_MAGIC) {
                        val layer = i.readUTF(); val brush = i.readUTF()
                        val color = i.readInt(); val size = i.readFloat(); val flow = i.readFloat(); val erase = i.readBoolean()
                        val n = i.readInt()
                        if (n !in 0..200_000) break
                        val p = t.points(FloatArray(n * Stroke.POINT_STRIDE) { i.readFloat() })
                        o.writeInt(STROKE_MAGIC); o.writeUTF(layer); o.writeUTF(brush); o.writeInt(color); o.writeFloat(size); o.writeFloat(flow); o.writeBoolean(erase)
                        o.writeInt(n)
                        for (v in p) o.writeFloat(v)
                    }
                } catch (_: EOFException) {
                    // Goresan terakhir terpotong, atau memang sudah habis.
                }
            }
        }
    }

    /** Hapus permanen. Untuk hapus oleh pengguna pakai [Trash]. */
    fun delete(id: String) { dir(id).deleteRecursively() }

    fun meta(id: String): DocMeta = readMeta(id)

    /** Berganti setiap isi karya ditulis, oleh siapa pun. */
    fun stamp(id: String): Long = File(dir(id), META).let { it.lastModified() * 31 + it.length() }

    fun loadThumbnail(file: File): Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    fun dir(id: String) = File(root, id)

    private fun summary(id: String, m: DocMeta) = ArtworkSummary(id, m.name, m.width, m.height, m.updatedAt, File(dir(id), "thumb.png"), m.createdAt.takeIf { it > 0 } ?: m.updatedAt)

    /** Belum ada tulisan atau gambar di halaman ini (layer kertas yang terkunci tidak dihitung). */
    fun isBlank(id: String): Boolean = runCatching {
        readMeta(id).layers.filterNot { it.locked }.all { l ->
            val d = File(dir(id), "layers/${l.id}")
            if (l.type == LayerType.OBJECT) readVectors(File(d, VECTOR)).isEmpty()
            else d.listFiles().orEmpty().none { it.isFile && it.extension == "bin" } && (l.type != LayerType.VECTOR || readVectors(File(d, VECTOR)).isEmpty())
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
        /** Versi berkas itu. 3: stabilo di kertas gelap lebih redup. */
        private const val VERSION = 3
        /** Penanda halaman buku catatan; halaman tidak tampil sebagai karya di galeri. */
        const val PAGE_MARK = "page.txt"
        /** Penanda di folder versi: dibuat sendiri, bukan disimpan pengguna. */
        const val AUTO = "auto.txt"
        /** Halaman yang isinya lebih besar dari ini hanya menyimpan satu versi otomatis. */
        private const val BIG_PAGE = 4L * 1024 * 1024
        const val VECTOR = "vector.bin"
        /** Akhiran berkas gambar milik benda halaman, di folder layernya. */
        const val PICTURE = "img"

        /** Gambar proses sebanyak ini sudah cukup untuk video satu menit; lebih dari itu dijarangkan. */
        internal const val MAX_FRAMES = 1800
        private const val STROKE_MAGIC = 0x44505354 // "DPST"

        fun parseMeta(text: String): DocMeta {
            val o = JSONObject(text)
            val arr = o.getJSONArray("layers")
            val old = o.optInt("version") < VERSION
            val layers = (0 until arr.length()).map { i ->
                val l = arr.getJSONObject(i)
                val adj = l.optJSONObject("adjust")?.let { a ->
                    val type = runCatching { FilterType.valueOf(a.getString("type")) }.getOrNull()
                    val p = a.optJSONArray("p")
                    type?.let { t -> Adjustment(t, (0 until (p?.length() ?: 0)).map { p!!.getDouble(it).toFloat() }) }
                }
                val id = l.getString("id")
                LayerMeta(
                    id = id,
                    name = l.optString("name", "Layer"),
                    visible = l.optBoolean("visible", true),
                    opacity = l.optDouble("opacity", 1.0).toFloat(),
                    locked = l.optBoolean("locked", false),
                    // Versi lama tidak mengenal layer benda dan menyimpannya kembali sebagai layer biasa; isinya tetap ada.
                    type = if (ObjectLayer.of(id) != null) LayerType.OBJECT
                    else runCatching { LayerType.valueOf(l.optString("type", "RASTER")) }.getOrDefault(LayerType.RASTER),
                    blend = runCatching { BlendMode.valueOf(l.optString("blend", "NORMAL")) }.getOrDefault(BlendMode.NORMAL),
                    clip = l.optBoolean("clip", false),
                    alphaLock = l.optBoolean("alphaLock", false),
                    group = l.optString("group").ifEmpty { null },
                    hasMask = l.optBoolean("hasMask", false),
                    maskEnabled = l.optBoolean("maskEnabled", true),
                    adjust = adj,
                ).let { if (old) NotebookStore.dimmed(it) else it }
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
            o.put("version", VERSION)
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
