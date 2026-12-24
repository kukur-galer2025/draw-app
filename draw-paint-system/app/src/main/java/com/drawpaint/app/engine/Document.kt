package com.drawpaint.app.engine

import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

const val TILE = 256

/** RASTER = layer biasa, IMAGE = hasil impor, ADJUST = adjustment layer, VECTOR = goresan bisa diedit ulang. */
enum class LayerType { RASTER, IMAGE, ADJUST, VECTOR }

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
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)

    /** Bounding box kasar titik + radius brush. */
    fun bounds(out: FloatArray): Boolean {
        if (points.size < Stroke.POINT_STRIDE) return false
        val pad = brush.size * 0.5f + 2f
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i < points.size) {
            l = min(l, points[i]); r = max(r, points[i]); t = min(t, points[i + 1]); b = max(b, points[i + 1])
            i += Stroke.POINT_STRIDE
        }
        out[0] = l - pad; out[1] = t - pad; out[2] = r + pad; out[3] = b + pad
        return true
    }

    fun stamps(): StampList {
        val b = StrokeBuilder(brush, seed)
        val out = StampList(points.size / Stroke.POINT_STRIDE * 2 + 8)
        var i = 0
        while (i < points.size) {
            b.addPoint(points[i], points[i + 1], points[i + 2], out)
            i += Stroke.POINT_STRIDE
        }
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

class LayerAddEdit(val layer: Layer, val index: Int) : Edit {
    override val bytes: Long = 0
}

class LayerRemoveEdit(val layer: Layer, val index: Int) : Edit {
    override val bytes: Long = 0
}

/** Pasang/lepas mask: diterapkan dengan menukar layer.mask dengan [mask]. */
class MaskSwapEdit(val layerId: String, var mask: GlLayer?) : Edit {
    override val bytes: Long = 0
}

/** Daftar goresan layer vektor ditukar utuh. */
class VectorEdit(val layerId: String, var strokes: List<VectorStroke>) : Edit {
    override val bytes: Long = strokes.sumOf { it.points.size * 4L }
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
     * Goresan kolaborator di layer vektor [layerId]: ditambahkan ([added]) atau dihapus ([removed]) juga di semua
     * cuplikan undo/redo layer itu, supaya undo/redo kita tidak menghapus atau memunculkan lagi goresan mereka.
     */
    fun patchVectorSnapshots(layerId: String, added: List<VectorStroke>, removed: Set<VectorStroke>) {
        fun patch(e: Edit) {
            when (e) {
                is VectorEdit -> if (e.layerId == layerId) e.strokes = e.strokes.filter { it !in removed } + added
                is CompoundEdit -> e.edits.forEach { patch(it) }
                else -> Unit
            }
        }
        undo.forEach { patch(it) }
        redo.forEach { patch(it) }
    }

    fun push(edit: Edit) {
        clearRedo()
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
    fun popRedo(): Edit? = redo.removeLastOrNull()?.also { bytes -= it.bytes }

    /** Dipanggil setelah undo: [inverse] adalah edit untuk redo. */
    fun pushRedo(inverse: Edit) { stamp(inverse); redo.addLast(inverse); bytes += inverse.bytes }

    /** Dipanggil setelah redo: [inverse] adalah edit untuk undo lagi. */
    fun pushUndoFromRedo(inverse: Edit) { stamp(inverse); undo.addLast(inverse); bytes += inverse.bytes }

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
    /** Bertambah setiap isi dokumen berubah, untuk timelapse dan simpan otomatis. */
    val revision: Int = 0,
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
)
