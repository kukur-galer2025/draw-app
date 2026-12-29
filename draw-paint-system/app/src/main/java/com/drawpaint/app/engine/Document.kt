package com.drawpaint.app.engine

import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

const val TILE = 256

/**
 * RASTER = layer biasa, IMAGE = hasil impor, ADJUST = adjustment layer, VECTOR = goresan bisa diedit ulang,
 * OBJECT = foto, stiker, dan teks halaman buku ([PageObject]).
 */
enum class LayerType { RASTER, IMAGE, ADJUST, VECTOR, OBJECT;
    /** Isinya daftar [VectorStroke], bukan piksel. */
    val listed get() = this == VECTOR || this == OBJECT
}

/** Parameter adjustment layer / filter. [p] = 4 nilai, arti tergantung [type]. */
data class Adjustment(val type: FilterType, val p: List<Float>) {
    fun arr() = FloatArray(4) { p.getOrElse(it) { 0f } }

    companion object {
        fun defaults(type: FilterType): Adjustment = Adjustment(type, when (type) {
            FilterType.LEVELS -> listOf(0f, 1f, 1f, 0f)
            else -> listOf(0f, 0f, 0f, 0f)
        })
    }
}

/** Goresan layer vektor (LY-06, LY-07): data mentah, dirasterisasi ulang saat berubah. */
data class VectorStroke(
    val brush: BrushSettings,
    /** x, y, tekanan (sudah dipetakan), tilt, waktu. */
    val points: FloatArray,
    val seed: Long,
    val erase: Boolean = false,
    /** Bukan goresan melainkan benda; [points] = keempat sudutnya. */
    val obj: PageObject? = null,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)

    private var cachedId: InkId? = null
    /** Penanda goresan ini di semua perangkat. */
    val inkId: InkId
        get() = cachedId ?: when {
            obj != null -> InkId.thing(seed)
            points.size < Stroke.POINT_STRIDE -> InkId(seed, 0, 0, 0, 0, 0)
            else -> (points.size / Stroke.POINT_STRIDE).let { n ->
                val end = (n - 1) * Stroke.POINT_STRIDE
                InkId.ink(seed, n, points[0], points[1], points[end], points[end + 1])
            }
        }.also { cachedId = it }

    private var cachedBox: FloatArray? = null

    /**
     * Kotak titik + radius brush (kiri, atas, kanan, bawah); null bila kosong. Dihitung sekali karena diperiksa tiap
     * gerakan penghapus; dua thread yang menghitungnya bersamaan mendapat hasil yang sama.
     */
    val box: FloatArray?
        get() {
            cachedBox?.let { return it }
            if (points.size < Stroke.POINT_STRIDE) return null
            if (obj?.shape?.straight == true) {
                // Garis siku dan lengkung keluar jauh dari kotaknya, tetapi biasanya hanya ke satu sisi.
                val p = shapeLines()[0]
                val m = 1f + ShapeLines.margin(obj.shape, obj.width) * max(ObjectMath.scaleX(quad, obj.width), ObjectMath.scaleY(quad, obj.height))
                val o = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
                for (k in 0 until p.size / 2) { o[0] = min(o[0], p[k * 2] - m); o[1] = min(o[1], p[k * 2 + 1] - m); o[2] = max(o[2], p[k * 2] + m); o[3] = max(o[3], p[k * 2 + 1] + m) }
                return o.also { cachedBox = it }
            }
            if (obj != null) return FrameMath.boundsOf(quad).let {
                val m = 1f + if (obj.shape == null) 0f else obj.outset * max(ObjectMath.scaleX(quad, obj.width), ObjectMath.scaleY(quad, obj.height))
                floatArrayOf(it[0] - m, it[1] - m, it[2] + m, it[3] + m)
            }.also { cachedBox = it }
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            var widest = 0f; var gap = 0f
            var i = 0
            while (i < points.size) {
                val x = points[i]; val y = points[i + 1]
                l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
                widest = max(widest, brush.radiusFor(1f, points[i + 3]))
                if (i > 0) gap = max(gap, hypot(x - points[i - Stroke.POINT_STRIDE], y - points[i + 1 - Stroke.POINT_STRIDE]))
                i += Stroke.POINT_STRIDE
            }
            // Kurva bisa sedikit melewati titik-titiknya, sebanding dengan jarak antar titik.
            val pad = widest + 2f + if (brush.curve) gap * 0.2f else 0f
            return floatArrayOf(l - pad, t - pad, r + pad, b + pad).also { cachedBox = it }
        }

    /** Salin [box] ke [out]; false bila goresan kosong. */
    fun bounds(out: FloatArray): Boolean {
        System.arraycopy(box ?: return false, 0, out, 0, 4)
        return true
    }

    /** Sudut-sudut benda: kiri atas, kanan atas, kanan bawah, kiri bawah. Hanya untuk goresan yang punya [obj]. */
    val quad: FloatArray get() = ObjectMath.quad(points)

    /** Banyaknya sel bila benda ini tabel, atau 0. */
    val cellCount get() = if (Tables.of(obj)) Tables.count(obj!!) else 0

    fun with(obj: PageObject, quad: FloatArray = this.quad) = copy(points = ObjectMath.points(quad), obj = obj)

    /** Bagian goresan (sepanjang garisnya) atau benda (dari luasnya) yang memenuhi [test], 0..1. */
    fun share(step: Float, test: (Float, Float) -> Boolean): Float =
        if (obj?.shape != null) ShapeLines.share(shapeLines(), step, test) else if (obj != null) ObjectMath.share(quad, test) else InkHit.fraction(points, step, test)

    /** Garis-garis bentuk ini di halaman. Hanya untuk benda yang punya [PageObject.shape]. */
    fun shapeLines(): List<FloatArray> = cachedLines ?: ShapeLines.of(obj!!.shape!!, obj.width, obj.height).map(::onPage).also { cachedLines = it }
    private var cachedLines: List<FloatArray>? = null

    /** Titik sambungan bentuk ini di halaman, lihat [ShapeLines.anchors]. */
    fun anchors(): FloatArray = onPage(ShapeLines.anchors(obj!!.shape!!, obj.width, obj.height))

    /** Titik-titik [p] dalam ukuran asli benda ini, di halaman. */
    private fun onPage(p: FloatArray): FloatArray {
        val m = ObjectMath.matrix(quad, obj!!.width, obj.height)
        return FloatArray(p.size) { i -> val x = p[i / 2 * 2]; val y = p[i / 2 * 2 + 1]; if (i % 2 == 0) m[0] * x + m[2] * y + m[4] else m[1] * x + m[3] * y + m[5] }
    }

    /** ([x], [y]) mengenai garis bentuk ini, atau isinya bila [inside] dan diwarnai. */
    fun onShape(x: Float, y: Float, reach: Float, inside: Boolean = true): Boolean {
        val s = obj?.shape ?: return false
        val b = box ?: return false
        if (x < b[0] - reach || x > b[2] + reach || y < b[1] - reach || y > b[3] + reach) return false
        val lines = shapeLines()
        return ShapeLines.distance(lines, x, y) <= reach + s.line / 2 * ObjectMath.scaleX(quad, obj.width) || inside && s.filled && AreaMath.inside(lines[0], x, y)
    }

    /** Benda ini kena ketukan di ([x], [y]). Bentuk yang tidak diisi hanya kena di garisnya, supaya yang ada di dalamnya bisa diketuk. */
    fun hit(x: Float, y: Float, reach: Float) =
        if (obj?.shape?.frame == true) onShape(x, y, reach, inside = false) || onTitle(x, y, reach)
        else if (obj?.shape != null && obj.text == null && !Tables.of(obj)) onShape(x, y, reach) else ObjectMath.hit(quad, x, y, reach)

    /** ([x], [y]) mengenai nama bingkai ini, di pojok kiri atasnya. */
    private fun onTitle(x: Float, y: Float, reach: Float): Boolean {
        val t = obj?.text?.takeIf { it.body.length > 0 } ?: return false
        val p = ObjectMath.inside(quad, obj.width, obj.height, x, y) ?: return false
        val m = reach / max(1e-4f, ObjectMath.scaleX(quad, obj.width))
        return p[0] > -m && p[1] > -m && p[0] < min(obj.width, t.size * (0.7f * t.body.length + 1f)) + m && p[1] < t.size * 1.7f + m
    }

    fun stamps(): StampList {
        if (obj != null) return StampList(1)
        val b = StrokeBuilder(brush, seed)
        val out = StampList(points.size / Stroke.POINT_STRIDE * 2 + 8)
        var i = 0
        while (i < points.size) {
            b.addPoint(points[i], points[i + 1], points[i + 2], out, points[i + 3])
            i += Stroke.POINT_STRIDE
        }
        b.finish(out)
        return out
    }

    fun mapPoints(f: (FloatArray) -> Unit): VectorStroke {
        val copy = points.copyOf()
        val tmp = FloatArray(2)
        var i = 0
        while (i < copy.size) {
            tmp[0] = copy[i]; tmp[1] = copy[i + 1]
            f(tmp)
            copy[i] = tmp[0]; copy[i + 1] = tmp[1]
            i += Stroke.POINT_STRIDE
        }
        return copy(points = copy)
    }
}

/** Folder layer (LY-03). Blending pass-through. */
data class LayerGroup(
    val id: String,
    val name: String,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val collapsed: Boolean = false,
)

/** Layer di thread GL. */
class Layer(
    val id: String,
    var name: String,
    var gl: GlLayer,
    var type: LayerType = LayerType.RASTER,
) {
    var visible = true
    var opacity = 1f
    var locked = false
    var blend = BlendMode.NORMAL
    /** Clipping mask ke layer non-clip terdekat di bawahnya (LY-05). */
    var clip = false
    /** Kunci transparansi: hanya piksel yang sudah ada yang bisa diwarnai. */
    var alphaLock = false
    var group: String? = null
    /** Layer mask (LY-08): alpha = terlihat. Null = tanpa mask. */
    var mask: GlLayer? = null
    var maskEnabled = true
    var adjust: Adjustment? = null
    val strokes = ArrayList<VectorStroke>()
    /** Tile yang berubah sejak penyimpanan terakhir. */
    val dirtyTiles = HashSet<Long>()
    val dirtyMaskTiles = HashSet<Long>()
    var strokesDirty = false
    /** Baru disiapkan dan belum berisi apa pun; belum ikut disimpan. */
    var blank = false
    /** Pikselnya berubah sejak halamannya dibuka. */
    var painted = false

    fun release() {
        gl.release()
        mask?.release()
        mask = null
    }
}

fun tileKey(tx: Int, ty: Int): Long = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
fun tileX(key: Long): Int = (key shr 32).toInt()
fun tileY(key: Long): Int = key.toInt()

/** Kunci tile yang bersinggungan dengan rect dokumen (left, top, right, bottom). */
fun tilesIn(rect: FloatArray, docW: Int, docH: Int): List<Long> {
    val l = max(0, rect[0].toInt()); val t = max(0, rect[1].toInt())
    val r = min(docW - 1, rect[2].toInt()); val b = min(docH - 1, rect[3].toInt())
    if (r < l || b < t) return emptyList()
    val out = ArrayList<Long>()
    for (ty in t / TILE..b / TILE) for (tx in l / TILE..r / TILE) out.add(tileKey(tx, ty))
    return out
}

fun allTiles(docW: Int, docH: Int): List<Long> {
    val out = ArrayList<Long>()
    for (ty in 0..(docH - 1) / TILE) for (tx in 0..(docW - 1) / TILE) out.add(tileKey(tx, ty))
    return out
}

/** Geometri tile di koordinat GL layer (origin kiri bawah). */
class TileRect(docW: Int, docH: Int, tx: Int, ty: Int) {
    val x = tx * TILE
    val w = min(TILE, docW - x)
    private val docY = ty * TILE
    val h = min(TILE, docH - docY)
    val glY = docH - docY - h
}

/** Salinan piksel satu tile. */
class TileSnap(val key: Long, val data: ByteBuffer) {
    val bytes: Long get() = data.capacity().toLong()
}

/**
 * Tile ([tx], [ty]) yang sama setelah halamannya melebar ke kanan atau ke bawah dari [oldW]×[oldH] menjadi [newW]×[newH].
 * Tile di tepi ikut membesar; bagian barunya diisi [fill]. Baris tile disimpan dari bawah.
 */
fun grownTile(px: ByteArray, tx: Int, ty: Int, oldW: Int, oldH: Int, newW: Int, newH: Int, fill: Byte = 0): ByteArray {
    val a = TileRect(oldW, oldH, tx, ty); val b = TileRect(newW, newH, tx, ty)
    if (a.w == b.w && a.h == b.h || px.size != a.w * a.h * 4) return px
    val out = ByteArray(b.w * b.h * 4)
    if (fill != 0.toByte()) out.fill(fill)
    val wide = min(a.w, b.w)
    for (y in 0 until min(a.h, b.h)) System.arraycopy(px, (a.h - 1 - y) * a.w * 4, out, (b.h - 1 - y) * b.w * 4, wide * 4)
    return out
}

/**
 * Gabung satu tile RGBA per piksel: yang tidak diubah sejak [base] di sini ([mine]) diambil dari [theirs]; yang diubah
 * keduanya memakai milik kita. null = tile kosong.
 */
fun mergeTile(base: ByteArray?, mine: ByteArray?, theirs: ByteArray?): ByteArray? {
    val size = (mine ?: theirs ?: base)?.size ?: return null
    val b = base ?: ByteArray(size); val m = mine ?: ByteArray(size); val t = theirs ?: ByteArray(size)
    if (b.size != size || m.size != size || t.size != size) return theirs ?: mine
    if (m.contentEquals(b)) return theirs
    if (t.contentEquals(b)) return mine
    val out = t.copyOf()
    var i = 0
    while (i < size) {
        if (m[i] != b[i] || m[i + 1] != b[i + 1] || m[i + 2] != b[i + 2] || m[i + 3] != b[i + 3]) System.arraycopy(m, i, out, i, 4)
        i += 4
    }
    return out
}

// ---------------------------------------------------------------- undo

sealed interface Edit {
    val bytes: Long
}

/** [mask] = true bila tile milik layer mask. */
class PixelEdit(val layerId: String, val tiles: List<TileSnap>, val mask: Boolean = false) : Edit {
    override val bytes: Long = tiles.sumOf { it.bytes }
    /**
     * Jam edit renderer saat [tiles] diambil. Goresan kolaborator dengan jam lebih besar
     * terhapus ikut saat tile dikembalikan, jadi digambar ulang sesudah undo/redo. -1 = belum diisi.
     */
    var stamp: Long = -1L
}

/** [session] = lihat [VectorEdit.session]. */
class LayerAddEdit(val layer: Layer, val index: Int, val session: Long = 0L) : Edit {
    override val bytes: Long = 0
}

class LayerRemoveEdit(val layer: Layer, val index: Int) : Edit {
    override val bytes: Long = 0
}

/** Pasang/lepas mask: diterapkan dengan menukar layer.mask dengan [mask]. */
class MaskSwapEdit(val layerId: String, var mask: GlLayer?) : Edit {
    override val bytes: Long = 0
}

/** Daftar goresan layer vektor ditukar utuh. [session] = suntingan yang masih berjalan (mengetik); 0 = selesai. */
class VectorEdit(val layerId: String, var strokes: List<VectorStroke>, val session: Long = 0L) : Edit {
    override val bytes: Long = strokes.sumOf { it.points.size * 4L }
}

/** Urutan layer (bawah ke atas) dan grupnya, ditukar utuh. */
class OrderEdit(val order: List<Placed>) : Edit {
    override val bytes: Long = 0
}

/** Cara sebuah layer tampil di atas yang di bawahnya. */
data class LayerLook(val blend: BlendMode, val opacity: Float)

/** Warna kertas, dan tampilan layer (per id) yang bergantung pada gelap-terangnya. */
class PaperEdit(val color: Int, val looks: Map<String, LayerLook>) : Edit {
    override val bytes: Long = 0
}

class CompoundEdit(val edits: List<Edit>) : Edit {
    override val bytes: Long = edits.sumOf { it.bytes }
}

/**
 * HS-01: riwayat minimal 50 langkah, dibatasi juga oleh memori.
 * Sumber daya GPU yang sudah tidak bisa kembali ke dokumen dilepas saat riwayatnya dibuang.
 */
class UndoManager(
    private val maxSteps: Int = 80,
    private val maxBytes: Long = 512L * 1024 * 1024,
    private val releaseLayer: (Layer) -> Unit,
    /** Jam edit saat ini; diisikan ke [PixelEdit.stamp] yang belum punya. */
    private val clock: () -> Long = { 0L },
) {
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    private var bytes = 0L

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    private fun stamp(e: Edit) {
        when (e) {
            is PixelEdit -> if (e.stamp < 0) e.stamp = clock()
            is CompoundEdit -> e.edits.forEach { stamp(it) }
            else -> Unit
        }
    }

    /**
     * Goresan kolaborator di layer vektor [layerId]: ditambahkan ([added]) atau dihapus (yang cocok [removed]) juga di semua
     * cuplikan undo/redo layer itu, supaya undo/redo kita tidak menghapus atau memunculkan lagi goresan mereka.
     */
    fun patchVectorSnapshots(layerId: String, added: List<VectorStroke>, removed: (VectorStroke) -> Boolean) =
        mapVectorSnapshots(layerId) { it.filterNot(removed) + added }

    /** Ganti semua cuplikan layer vektor [layerId] dengan hasil [change]. */
    fun mapVectorSnapshots(layerId: String, change: (List<VectorStroke>) -> List<VectorStroke>) {
        fun patch(e: Edit) {
            when (e) {
                is VectorEdit -> if (e.layerId == layerId) e.strokes = change(e.strokes)
                is CompoundEdit -> e.edits.forEach { patch(it) }
                else -> Unit
            }
        }
        undo.forEach { patch(it) }
        redo.forEach { patch(it) }
    }

    /** Ganti tiap langkah dengan hasil [change], mis. karena halamannya melebar. */
    fun rewrite(change: (Edit) -> Edit) {
        for (list in listOf(undo, redo)) { val next = list.map(change); list.clear(); list.addAll(next) }
        bytes = (undo + redo).sumOf { it.bytes }
    }

    fun any(match: (Edit) -> Boolean): Boolean {
        fun deep(e: Edit): Boolean = match(e) || e is CompoundEdit && e.edits.any(::deep)
        return undo.any(::deep) || redo.any(::deep)
    }

    fun push(edit: Edit) {
        clearRedo()
        // Mengetik tersimpan sedikit demi sedikit, tetapi satu urungan mengembalikan semuanya.
        if (edit is VectorEdit && edit.session != 0L) when (val last = undo.lastOrNull()) {
            is VectorEdit -> if (last.session == edit.session && last.layerId == edit.layerId) return
            is LayerAddEdit -> if (last.session == edit.session && last.layer.id == edit.layerId) return
            else -> Unit
        }
        stamp(edit)
        undo.addLast(edit)
        bytes += edit.bytes
        while ((undo.size > maxSteps || bytes > maxBytes) && undo.size > 1) {
            val old = undo.removeFirst()
            bytes -= old.bytes
            releaseDroppedFromUndo(old)
        }
    }

    fun popUndo(): Edit? = undo.removeLastOrNull()?.also { bytes -= it.bytes }

    /** Buang langkah undo terakhir tanpa menjalankannya, bila cocok dengan [match]: hasilnya sudah dikembalikan dengan cara lain. */
    fun dropLast(match: (Edit) -> Boolean): Boolean {
        val e = undo.lastOrNull()?.takeIf(match) ?: return false
        undo.removeLast()
        bytes -= e.bytes
        return true
    }
    fun popRedo(): Edit? = redo.removeLastOrNull()?.also { bytes -= it.bytes }

    /** Dipanggil setelah undo: [inverse] adalah edit untuk redo. */
    fun pushRedo(inverse: Edit) { stamp(inverse); redo.addLast(inverse); bytes += inverse.bytes }

    /** Dipanggil setelah redo: [inverse] adalah edit untuk undo lagi. */
    fun pushUndoFromRedo(inverse: Edit) { stamp(inverse); undo.addLast(inverse); bytes += inverse.bytes }

    /** Buang langkah terlama sampai riwayatnya tidak lebih dari [limit] byte. */
    fun trim(limit: Long) {
        while (bytes > limit && undo.isNotEmpty()) {
            val old = undo.removeFirst()
            bytes -= old.bytes
            releaseDroppedFromUndo(old)
        }
    }

    fun clearAll() {
        while (undo.isNotEmpty()) releaseDroppedFromUndo(undo.removeLast())
        clearRedo()
        bytes = 0
    }

    private fun clearRedo() {
        while (redo.isNotEmpty()) {
            val e = redo.removeLast()
            bytes -= e.bytes
            releaseDroppedFromRedo(e)
        }
    }

    /** Edit di undo sedang berlaku: layer yang dihapus tidak akan kembali. */
    private fun releaseDroppedFromUndo(e: Edit) {
        when (e) {
            is LayerRemoveEdit -> releaseLayer(e.layer)
            is MaskSwapEdit -> { e.mask?.release(); e.mask = null }
            is CompoundEdit -> e.edits.forEach { releaseDroppedFromUndo(it) }
            else -> Unit
        }
    }

    /** Edit di redo sudah dibatalkan: layer yang ditambahkan tidak ada di dokumen. */
    private fun releaseDroppedFromRedo(e: Edit) {
        when (e) {
            is LayerAddEdit -> releaseLayer(e.layer)
            is MaskSwapEdit -> { e.mask?.release(); e.mask = null }
            is CompoundEdit -> e.edits.forEach { releaseDroppedFromRedo(it) }
            else -> Unit
        }
    }
}

// ---------------------------------------------------------------- data untuk UI dan penyimpanan

data class LayerInfo(
    val id: String,
    val name: String,
    val visible: Boolean,
    val opacity: Float,
    val locked: Boolean,
    val type: LayerType,
    val thumbnail: Bitmap?,
    val thumbVersion: Int,
    val blend: BlendMode = BlendMode.NORMAL,
    val clip: Boolean = false,
    val alphaLock: Boolean = false,
    val group: String? = null,
    val hasMask: Boolean = false,
    val maskEnabled: Boolean = true,
    val adjust: Adjustment? = null,
    val strokeCount: Int = 0,
)

data class DocState(
    val ready: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    /** Urutan atas ke bawah, sesuai panel layer. */
    val layers: List<LayerInfo> = emptyList(),
    val groups: List<LayerGroup> = emptyList(),
    val activeLayerId: String? = null,
    val editingMask: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val maxLayers: Int = 32,
    val placingImage: Boolean = false,
    val transforming: Boolean = false,
    val filtering: Boolean = false,
    val selectionActive: Boolean = false,
    /** Berganti setiap kali kertas atau ukuran halamannya diganti, juga lewat urungkan. */
    val paper: Int = 0,
    /** Warna dasar halaman. */
    val background: Int = -1,
    /** Bertambah setiap isi dokumen berubah, untuk timelapse dan simpan otomatis. */
    val revision: Int = 0,
    /** Halaman buku yang digambarkan keadaan ini; null = kanvas lukis. */
    val page: String? = null,
) {
    val activeLayer: LayerInfo? get() = layers.firstOrNull { it.id == activeLayerId }
}

data class LayerMeta(
    val id: String,
    val name: String,
    val visible: Boolean,
    val opacity: Float,
    val locked: Boolean,
    val type: LayerType,
    val blend: BlendMode = BlendMode.NORMAL,
    val clip: Boolean = false,
    val alphaLock: Boolean = false,
    val group: String? = null,
    val hasMask: Boolean = false,
    val maskEnabled: Boolean = true,
    val adjust: Adjustment? = null,
)

data class DocMeta(
    val name: String,
    val width: Int,
    val height: Int,
    val background: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** Urutan bawah ke atas. */
    val layers: List<LayerMeta>,
    val activeLayerId: String?,
    val groups: List<LayerGroup> = emptyList(),
)

/** [mask] = tile milik layer mask. */
class TileData(val layerId: String, val tx: Int, val ty: Int, val pixels: ByteArray?, val mask: Boolean = false)

class DocumentData(
    val meta: DocMeta,
    val tiles: List<TileData>,
    val vectors: Map<String, List<VectorStroke>> = emptyMap(),
)

class SaveData(
    val layers: List<LayerMeta>,
    val activeLayerId: String?,
    /** pixels null = tile kosong, file-nya dihapus. */
    val tiles: List<TileData>,
    val thumbnail: Bitmap?,
    val groups: List<LayerGroup> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    /** Ukuran canvas berubah: semua tile lama dihapus dulu. */
    val resized: Boolean = false,
    /** Layer vektor yang daftar goresannya berubah. */
    val vectors: Map<String, List<VectorStroke>> = emptyMap(),
    /** Warna dasar halaman; null = tetap. */
    val background: Int? = null,
)
