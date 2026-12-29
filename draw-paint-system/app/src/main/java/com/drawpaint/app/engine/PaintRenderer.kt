package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.graphics.Path
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.graphics.lowlatency.BufferInfo
import androidx.graphics.lowlatency.GLFrontBufferedRenderer
import androidx.graphics.opengl.egl.EGLManager
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfExport
import com.drawpaint.app.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import java.nio.ByteBuffer

/** Satu update goresan aktif dari thread UI ke thread GL. */
class FrontEvent(
    val start: Boolean,
    /** Stamp baru (pasti), koordinat dokumen. */
    val newStamps: StampList,
    /** Ekor prediksi, diganti setiap event. */
    val predicted: StampList?,
    val brush: BrushSettings,
    /** Opacity layer aktif, supaya pratinjau mendekati hasil akhir. */
    val alphaScale: Float,
    /** Matriks dokumen -> view saat event dibuat. */
    val viewGl: FloatArray,
    val eventTimeMs: Long,
    /** Ganti seluruh isi pratinjau dengan [newStamps] (bentuk, QuickShape). */
    val replace: Boolean = false,
)

enum class VectorOpKind { DELETE, RECOLOR, RESIZE }
class VectorOp(val kind: VectorOpKind, val color: Int = 0, val scale: Float = 1f)

class GradientPreview(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val radial: Boolean, val color: Int)

/** Letak halaman tetangga di koordinat halaman terbuka; [paper] = warna kertasnya, [covers] = selotip di koordinatnya sendiri. */
class SideBox(val id: String, val l: Float, val t: Float, val r: Float, val b: Float, val paper: Int, val covers: FloatArray = FloatArray(0))

/** Transform layar, halaman tetangganya, dan halaman di atas zoom tulis, untuk halaman dari pembukaan nomor [epoch]. */
class Look(val viewGl: FloatArray, val epoch: Int, val sides: List<SideBox>, val lens: Lens? = null)

/** Gambar halaman tetangga: salinan halaman yang baru ditinggalkan, atau bitmap dari penyimpanan. */
private class SideTex(val layer: GlLayer? = null, val image: GlImage? = null) {
    val texture get() = layer?.texture ?: image!!.texture
    fun release() { layer?.release(); image?.release() }
}

/** Perintah yang diproses di thread GL saat layer multi-buffer digambar. */
sealed interface Command {
    /**
     * Buka halaman. [epoch] = nomor pembukaan, dicocokkan dengan [Look]; [keep] = id halaman yang ditinggalkan, gambarnya
     * disimpan sebagai halaman tetangga, dan bila [park] seluruh isinya ikut disimpan di memori. [data] null = pakai isi [id]
     * yang disimpan dengan cara itu.
     */
    class Open(val data: DocumentData?, val epoch: Int = 0, val id: String? = null, val keep: String? = null, val park: Boolean = false) : Command
    class Unpark(val id: String) : Command
    /** Gambar halaman tetangga [id]. */
    class SideImage(val id: String, val bitmap: Bitmap) : Command
    class SideDrop(val ids: List<String>) : Command
    /** [callback] dipanggil di thread GL setelah semua perintah sebelumnya selesai dan keadaannya diumumkan. */
    class Mark(val callback: () -> Unit) : Command
    /** [record] = false untuk goresan dari kolaborator: tidak masuk riwayat undo lokal. */
    class Commit(val stroke: Stroke, val record: Boolean = true) : Command
    /** Goresan yang dibuat aplikasi, mis. stabilo dari teks yang dipilih: satu langkah undo. [callback] seperti di [VectorReplace]. */
    class VectorAdd(val layerId: String, val strokes: List<VectorStroke>, val callback: (InkChange) -> Unit) : Command
    /**
     * Ganti goresan di layer vektor, satu langkah undo untuk semua layer: goresan lama -> penggantinya (kosong = hapus).
     * [callback] menerima perubahannya di thread GL, sebelum revisi baru terlihat oleh UI.
     */
    class VectorReplace(val layers: Map<String, Map<VectorStroke, List<VectorStroke>>>, val callback: (InkChange) -> Unit = {}) : Command
    /** Ambil kembali goresan yang baru ditulis (lingkaran pemilih): hilang juga dari riwayat undo. */
    class VectorTakeBack(val layerId: String, val key: StrokeKey, val callback: (InkChange) -> Unit = {}) : Command
    /**
     * Pasang benda ([VectorStroke.obj]). [layer] = layer benda di buku ([ObjectLayer]); null = layer baru bernama [name] di atas
     * layer aktif (kanvas lukis). [pick] = benda-benda itu lalu terpilih. [callback] = id layernya, di thread GL.
     */
    class ObjectsAdd(
        val objects: List<VectorStroke>, val layer: ObjectLayer?, val name: String = "", val pick: Boolean = false, val session: Long = 0L,
        /** Id untuk layer barunya. */
        val id: String = UUID.randomUUID().toString(), val callback: (String) -> Unit = {},
    ) : Command
    /**
     * Ganti benda ber-[seed] di [layerId]; [next] null = hapus. Perubahan dengan [session] yang sama menjadi satu urungan.
     * [missing] dipasang bila bendanya sudah tidak ada di layer itu (halamannya baru saja digabung dengan kolaborator).
     */
    class ObjectReplace(val layerId: String, val seed: Long, val session: Long = 0L, val missing: VectorStroke? = null, val next: (VectorStroke) -> VectorStroke?) : Command
    /** Ubah semua benda yang terpilih, juga yang terkunci; null = hapus. */
    class ObjectsEdit(val session: Long = 0L, val change: (VectorStroke) -> VectorStroke?) : Command
    /** Urutan benda yang terpilih terhadap benda lain dan tulisan. */
    class ObjectsOrder(val to: Stacking) : Command
    /** Benda yang sedang disunting di layar tidak digambar di kertasnya; [layerId] null = semuanya tampil lagi. */
    class Conceal(val layerId: String?, val seed: Long = 0L, /** Hanya tulisannya; bentuk di sekelilingnya tetap tampil. */ val words: Boolean = false, /** Hanya tulisan di sel tabel ini. */ val cell: Int = -1) : Command
    /**
     * Bentuk yang sedang ditarik di layar, per id layer; yang sudah ada di kertas (seed sama) tidak digambar dua kali. Kosong =
     * tidak ada lagi.
     */
    class Sketch(val items: List<Pair<String, VectorStroke>>) : Command
    /** Pasang hasil tarikannya dalam satu urungan; yang belum ada di kertas menjadi benda baru. Yang pertama terpilih. */
    class SketchCommit(val items: List<Pair<String, VectorStroke>>, val move: Moving? = null) : Command
    /**
     * Beberapa benda pindah sekaligus; yang terpilih tetap terpilih. [ink] = tulisan di layer [inkIds] yang seluruhnya di dalam
     * kotak ini (kiri, atas, kanan, bawah) ikut bergeser sejauh dua angka terakhirnya.
     */
    class Moving(val ink: List<FloatArray> = emptyList(), val inkIds: List<String> = emptyList(), val changes: (InkChange) -> Unit = {}, val moved: (List<Pair<String, VectorStroke>>) -> Unit = {})
    /** Pilih benda dan goresan ini saja: id layer dan tandanya. */
    class Pick(val seeds: Map<String, Set<Long>>) : Command
    /** Ada huruf atau gambar baru yang siap dipakai. */
    data object ObjectsReady : Command
    /** Goresan yang dihapus kolaborator. */
    class RemoteRemove(val layerId: String, val keys: List<StrokeKey>) : Command
    /**
     * Perubahan kolaborator di halaman [page], satu revisi. [done] dipanggil di thread GL sebelum revisinya dilaporkan; false =
     * belum bisa sekarang (halamannya sudah berganti, atau sedang ada yang digeser, dihapus, atau dilukis): coba lagi nanti.
     */
    class Patch(val page: String, val patch: PagePatch, val done: (Boolean) -> Unit) : Command
    /** Mulai satu usapan penghapus di [layerIds]. [partial] = layer vektor dipotong, bukan dihapus per goresan utuh. */
    class EraseBegin(val layerIds: List<String>, val partial: Boolean) : Command
    /** [path] = titik x-y baru (disambung dari titik terakhir); [stamps] untuk layer piksel. */
    class EraseMove(val path: FloatArray, val radius: Float, val stamps: StampList, val brush: BrushSettings) : Command
    /** Selesai: satu langkah undo untuk semua layer. [keep] = false mengembalikan isi semula. */
    class EraseEnd(val keep: Boolean, val callback: (InkChange) -> Unit = {}) : Command
    class VectorEditAt(val layerId: String, val x: Float, val y: Float, val radius: Float, val op: VectorOp, val callback: (Boolean) -> Unit) : Command
    /**
     * Gaya goresan vektor di dalam seleksi: [color] (null = tetap) di layer pertama dari [layerIds] yang punya, tebal dikali
     * [scale] di semuanya. [callback] = jumlah goresan yang diubah.
     */
    class VectorRestyle(
        val layerIds: List<String>, val color: Int? = null, val scale: Float = 1f, val changes: (InkChange) -> Unit = {}, val callback: (Int) -> Unit = {},
    ) : Command
    /** Goresan vektor yang sedang terpilih, per layer dan sesuai urutan menulisnya. */
    class PickedInk(val callback: (Map<String, List<VectorStroke>>) -> Unit) : Command
    class DirectBegin(val layerId: String, val kind: DirectKind) : Command
    class DirectStamps(val stamps: StampList, val brush: BrushSettings) : Command
    data object DirectEnd : Command
    /** Goresan langsung dibatalkan: piksel sebelum goresan dikembalikan, tanpa jejak di riwayat undo. */
    data object DirectCancel : Command
    /** [callback] seperti di [VectorReplace], bila yang diurungkan hanya tulisan. */
    class Undo(val callback: (InkChange) -> Unit = {}) : Command
    class Redo(val callback: (InkChange) -> Unit = {}) : Command
    class AddLayer(val name: String?, val type: LayerType = LayerType.RASTER, val adjust: Adjustment? = null) : Command
    class DeleteLayers(val ids: List<String>) : Command
    class DuplicateLayer(val id: String) : Command
    class MoveLayers(val ids: List<String>, val delta: Int) : Command
    /** Urutan dan grup semua layer, dari yang terbawah. */
    class ArrangeLayers(val order: List<Placed>) : Command
    class SetActive(val id: String) : Command
    /** Aktifkan layer gambar [name]; dibuat tepat di bawah layer [below] kalau belum ada, tanpa masuk riwayat urungkan. */
    class PaintLayer(val name: String, val below: String) : Command
    /**
     * Ganti kertas halaman: isi layer terkunci bernama [layer] (dibuat di paling bawah kalau belum ada) menjadi [pattern] seukuran
     * halaman, null = polos, di atas warna [color]. [looks] = tampilan layer lain, per nama. [ink] = penyesuaian warna tulisan
     * di layer yang [inky]. Satu langkah undo.
     */
    class Paper(val layer: String, val pattern: Bitmap?, val color: Int, val looks: Map<String, LayerLook>, val ink: InkFlip?, val inky: (String, LayerType) -> Boolean) : Command
    /** Perluas halaman ke kanan atau ke bawah; isi lama dan riwayat undo tetap. [pattern] = isi baru layer kertasnya, null = dibiarkan. */
    class Extend(val width: Int, val height: Int, val layer: String, val pattern: Bitmap?) : Command
    class SetMaskEdit(val on: Boolean) : Command
    class SetLayerProps(
        val id: String,
        val name: String? = null,
        val visible: Boolean? = null,
        val opacity: Float? = null,
        val locked: Boolean? = null,
        val blend: BlendMode? = null,
        val clip: Boolean? = null,
        val alphaLock: Boolean? = null,
        val maskEnabled: Boolean? = null,
        val adjust: Adjustment? = null,
    ) : Command
    /** Kosongkan layer (atau isi seleksinya); beberapa layer = satu langkah undo. */
    class ClearLayers(val ids: List<String>) : Command
    class AddMask(val id: String, val fromSelection: Boolean) : Command
    class RemoveMask(val id: String, val apply: Boolean) : Command
    class GroupLayers(val ids: List<String>, val name: String) : Command
    class Ungroup(val groupId: String) : Command
    class SetGroupProps(val groupId: String, val name: String? = null, val visible: Boolean? = null, val opacity: Float? = null, val collapsed: Boolean? = null) : Command
    class MergeDown(val id: String) : Command
    class MergeLayers(val ids: List<String>) : Command
    data object Flatten : Command
    class PlaceBegin(val bitmap: Bitmap, val matrix: FloatArray) : Command
    class PlaceUpdate(val matrix: FloatArray, val opacity: Float) : Command
    /** [above] = letakkan tepat di atas layer ini tanpa mengganti layer aktif. [callback] = id layernya. */
    class PlaceCommit(val name: String, val addLayerAbove: Boolean, val above: String? = null, val callback: (String) -> Unit = {}) : Command
    data object PlaceCancel : Command
    /** [alsoIds] = layer lain yang isinya di dalam seleksi ikut bergerak (stabilo bersama tinta). */
    class TransformBegin(val layerId: String, val bounds: FloatArray, val useSelection: Boolean, val alsoIds: List<String> = emptyList(), /** Lihat [TransformUpdate]. */ val trail: List<Pair<String, VectorStroke>> = emptyList()) : Command
    /** [trail] = benda lain yang mengikuti yang melayang: garis dari luar yang menempel padanya beserta labelnya. */
    class TransformUpdate(val mesh: Mesh, val trail: List<Pair<String, VectorStroke>> = emptyList()) : Command
    /**
     * Pasang yang melayang. [moved] menerima goresan yang dipindah atau ditempel, per layer, di posisi barunya; [changes]
     * dipanggil per layer bila yang berubah hanya tinta vektor (keduanya di thread GL). [pick] = goresan itu yang terpilih
     * setelahnya.
     */
    class TransformCommit(val pick: Boolean = false, val changes: (InkChange) -> Unit = {}, val trail: List<Pair<String, VectorStroke>> = emptyList(), val moved: (List<Pair<String, VectorStroke>>) -> Unit = {}) : Command
    /**
     * Kotak isi seleksi di [layerIds]: kiri, atas, kanan, bawah, atau keempat sudut bila isinya satu benda. Null = tidak ada
     * isinya. Sejak ini yang terpilih adalah goresannya, bukan areanya: tetap terpilih walau sebagian digeser keluar halaman.
     */
    class SelectionBox(val layerIds: List<String>, val callback: (FloatArray?) -> Unit) : Command
    /** Yang ada di titik ([x], [y]) dalam jarak [reach]: bentuk di layer tinta [inkIds] (jadi terpilih), atau gambar di layernya sendiri. */
    /** Layer teratas yang berisi gambar di titik ini. [skip] = nama layer yang tidak ikut (kertas). */
    class LayerAt(val x: Float, val y: Float, val reach: Float, val skip: Set<String>, val callback: (String?) -> Unit) : Command
    class PickAt(val inkIds: List<String>, val x: Float, val y: Float, val reach: Float, val callback: (Picked?) -> Unit) : Command
    /** [quad] = keempat sudutnya. [whole] = seluruh layernya; selain itu satu goresan, atau satu benda bila [thing]. */
    class Picked(val layerId: String, val quad: FloatArray, val whole: Boolean, val locked: Boolean, val thing: Boolean = false, val shape: VectorStroke? = null, val many: Boolean = false)
    /** Salinan layer gambar [layerId], digeser [dx], [dy] piksel. [callback] = id layer barunya. */
    class CopyObject(val layerId: String, val dx: Int, val dy: Int, val callback: (String) -> Unit) : Command
    /** Salin isi seleksi dari [layerIds] (layer vektor sebagai goresan, lainnya sebagai gambar). [whole] = seluruh isi layernya. */
    class CopySelection(val layerIds: List<String>, val whole: Boolean = false, val callback: (Map<String, List<VectorStroke>>, Bitmap?, FloatArray?) -> Unit) : Command
    /** Goresan yang ditempel melayang dulu seperti transform; baru masuk ke layernya saat [TransformCommit]. */
    class PasteBegin(val strokes: Map<String, List<VectorStroke>>, val bounds: FloatArray) : Command
    data object TransformCancel : Command
    class FilterBegin(val layerId: String) : Command
    class FilterUpdate(val type: FilterType, val p: FloatArray) : Command
    data object FilterCommit : Command
    data object FilterCancel : Command
    class Fill(val layerId: String, val mask: ByteArray, val x: Int, val y: Int, val w: Int, val h: Int, val color: Int) : Command
    class Gradient(val layerId: String, val g: GradientPreview) : Command
    /** [keep] = goresan yang terpilih tetap yang sekarang; hanya areanya yang pindah bersama tulisannya. */
    /** [area] = garis keliling seleksi di papan tulis, pengganti [mask]. */
    class SetSelection(val mask: ByteArray?, val w: Int, val h: Int, val keep: Boolean = false, val area: FloatArray? = null) : Command
    class ReadPixels(val layerId: String?, val callback: (ByteArray, Int, Int) -> Unit) : Command
    /** [matrix] = 9 nilai android Matrix dari dokumen lama ke dokumen baru. */
    class Resize(val width: Int, val height: Int, val matrix: FloatArray) : Command
    /**
     * Kertas halaman yang digambar ulang setajam layar pada [scale], untuk bagian halaman [box]; dipakai mulai dari zoom [from].
     * [bitmap] null = kembali ke gambar biasa. Hanya berlaku untuk kertas [paper] ([DocState.paper]).
     */
    class SharpPaper(val epoch: Int, val paper: Int, val box: FloatArray, val scale: Float, val from: Float, val bitmap: Bitmap?) : Command
    class LoadTip(val id: String, val alpha: ByteArray, val w: Int, val h: Int) : Command
    /** [callback] menerima null bila tidak ada yang berubah sejak simpanan terakhir; [force] = tetap ambil isinya. */
    /** Hasilnya null kalau tidak ada yang berubah, dan [GpuFailure] kalau isi halamannya tidak terbaca. */
    class Save(val force: Boolean, val callback: (Result<SaveData?>) -> Unit) : Command
    /** [data] gagal ditulis: bagiannya ditandai lagi supaya ikut di simpanan berikutnya. */
    class SaveFailed(val data: SaveData) : Command
    class Export(val transparent: Boolean, val callback: (Bitmap?) -> Unit) : Command
    class Sample(val x: Float, val y: Float, val callback: (Int) -> Unit) : Command
    class Snapshot(val maxSide: Int, val part: IntArray?, val callback: (Bitmap) -> Unit) : Command
}

/**
 * Pola papan tulis yang tidak bertepi, dalam piksel dokumen: berulang tiap [gap], barisnya mulai di [phase], titik atau garisnya
 * setebal 2 × [half], berwarna [color].
 */
class SheetLook(val kind: Kind, val gap: Float, val phase: Float, val half: Float, val color: Int) {
    enum class Kind { BLANK, DOT, GRID, LINED }
}

/** Area yang terpilih: kotaknya ([bounds], null = kosong), dan apakah sebuah titik ada di dalamnya. */
class SelectedArea(val bounds: FloatArray?, val holds: (Float, Float) -> Boolean)

/** Yang sedang terpilih: benda halaman (dengan id layernya) dan banyaknya goresan. */
class Picks(val objects: List<Pair<String, VectorStroke>> = emptyList(), val strokes: Int = 0)

/** Dua layer benda di halaman buku. Id-nya sama di semua perangkat, jadi yang dibuat bersamaan menjadi satu saat sinkron. */
enum class ObjectLayer(val id: String, val label: String) {
    /** Di bawah semua tulisan: tempat foto, stiker, dan teks. */
    BACK("objek", "Objek"),
    /** Di atas semua tulisan. */
    FRONT("objek_depan", "Objek depan");

    companion object {
        val names = entries.map { it.label }
        fun of(id: String) = entries.firstOrNull { it.id == id }
    }
}

/** Rata-rata jeda dari event input sampai goresan dikirim ke GPU. */
class LatencyStats {
    private val _ms = MutableStateFlow(0f)
    val ms: StateFlow<Float> = _ms
    private var avg = 0f
    private var lastPublish = 0L

    fun record(latencyMs: Long) {
        avg = if (avg == 0f) latencyMs.toFloat() else avg * 0.9f + latencyMs * 0.1f
        val now = SystemClock.uptimeMillis()
        if (now - lastPublish > 150) { _ms.value = avg; lastPublish = now }
    }
}

/**
 * Semua kode di sini berjalan di thread GL milik [GLFrontBufferedRenderer].
 * - Front-buffered layer: goresan brush yang sedang digambar.
 * - Multi-buffered layer: komposit dokumen yang di-cache, lalu ditampilkan dengan matriks view.
 */
class PaintRenderer(
    private val stats: LatencyStats,
    private val totalMemBytes: Long,
    /** Jalankan pekerjaan di luar thread GL. */
    background: (() -> Unit) -> Unit = {},
    /** Minta layar digambar lagi setelah sekian milidetik. */
    private val redraw: (Long) -> Unit = {},
    /** Ada GIF bergerak yang terlihat: minta gambar berikutnya sebentar lagi. */
    moveOn: () -> Unit = {},
    /** Satu perintah dibatalkan karena GPU gagal membaca gambar. Dipanggil di thread GL. */
    private val gpuTrouble: () -> Unit = {},
) : GLFrontBufferedRenderer.Callback<FrontEvent> {

    val commands = ConcurrentLinkedQueue<Command>()

    private val _state = MutableStateFlow(DocState())
    val state: StateFlow<DocState> = _state

    /** Matriks dokumen -> view (kolom mayor 4x4), diganti utuh oleh thread UI. */
    /** Tampilan terbaru dari thread utama. Dipakai begitu halaman yang dimaksudnya sudah terbuka. */
    @Volatile var look: Look? = null
    private var viewGl: FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var sideBoxes: List<SideBox> = emptyList()
    private var epoch = 0
    private val sides = HashMap<String, SideTex>()
    private val marks = ArrayList<() -> Unit>()
    /** CL-05: pratinjau hitam putih. */
    @Volatile var grayscale = false
    /** CL-07: perkiraan hasil cetak CMYK. */
    @Volatile var proof = false
    /** TL-05: pratinjau pola berulang 3x3. */
    @Volatile var patternPreview = false
    /** Garis bantu (x0, y0, x1, y1 per garis) di koordinat dokumen. */
    @Volatile var guideLines = FloatArray(0)

    /** Sumbu simetri dan garis perspektif: pucat, supaya tidak bersaing dengan gambarnya. */
    @Volatile var paleLines = FloatArray(0)
    /** Kotak terisi di atas gambar (selotip penutup): stride 8 = l, t, r, b, merah, hijau, biru, alfa (0..1). */
    @Volatile var overlayRects = FloatArray(0)
    /** Sorotan lembut di atas tulisan (l, t, r, b per kotak): yang sedang diputar dari rekaman, atau hasil pencarian. */
    @Volatile var softBoxes = FloatArray(0)
    /** Pegangan titik (x, y) di koordinat dokumen, misalnya titik hilang perspektif. */
    @Volatile var guideHandles = FloatArray(0)
    /** Penanda komentar di halaman ini. */
    @Volatile var pins: List<PagePin> = emptyList()
    /** Isi layer vektor untuk dibaca thread UI (gestur pen); daftarnya diganti utuh, tidak pernah diubah. */
    @Volatile var vectorInk: Map<String, List<VectorStroke>> = emptyMap()
        private set
    @Volatile var gradientPreview: GradientPreview? = null

    private val _picks = MutableStateFlow(Picks())
    val picks: StateFlow<Picks> = _picks
    private val objects = ObjectPainter(background, redraw, moveOn)
    /** Benda yang sedang disunting di atas kanvas: id layer dan penandanya. */
    private var concealed: Pair<String, Long>? = null
    private var concealWords = false
    /** Sel tabel yang disembunyikan; -1 = seluruh tulisannya. */
    private var concealCell = -1
    /** Bentuk yang sedang ditulisi, tanpa tulisannya; [wordlessOf] = aslinya. */
    private var wordless: VectorStroke? = null
    private var wordlessOf: VectorStroke? = null
    private var sketch: List<Pair<String, VectorStroke>> = emptyList()
    /** [sketch] sedang berisi benda yang mengikuti transform. */
    private var trailing = false

    // Program
    private var ready = false
    private lateinit var stamp: StampProgram
    private lateinit var texture: TextureProgram
    private lateinit var shrink: ShrinkProgram
    private lateinit var compositeShader: CompositeShader
    private lateinit var maskedShader: MaskedShader
    private lateinit var fillShader: FillShader
    private lateinit var gradientShader: GradientShader
    private lateinit var filterShader: FilterShader
    private lateinit var dabShader: DabShader
    private lateinit var overlayShader: SelectionOverlayShader
    private lateinit var screenShader: ScreenShader
    private lateinit var solidShader: SolidShader
    private lateinit var shadowShader: PaperShadowShader
    private lateinit var lineShader: LineShader
    private lateinit var handleShader: HandleShader
    private lateinit var pinShader: PinShader
    private lateinit var softShader: SoftBoxShader
    private lateinit var plainShader: PlainShader
    private var whiteTex = 0
    private var clearTex = 0
    private var bgTex = 0
    private var dabTex = 0
    private var maxTexture = 4096

    // Dokumen
    private var docW = 0
    private var docH = 0
    private var background = 0xFFFFFFFF.toInt()
    private val layers = ArrayList<Layer>() // bawah -> atas
    private val groups = LinkedHashMap<String, LayerGroup>()
    private var activeId: String? = null
    private var editMask = false
    private var maxLayers = 32
    private var undo = newUndo()
    private fun newUndo() = UndoManager(releaseLayer = { it.release() }, clock = { editClock })

    /** Halaman yang baru ditinggalkan, lengkap dengan layer dan riwayat urungkannya: kembali ke sana tidak perlu memuat apa pun. */
    private class Parked(
        val w: Int, val h: Int, val background: Int, val layers: List<Layer>, val groups: Map<String, LayerGroup>, val active: String?,
        val undo: UndoManager, val remote: List<RemoteStroke>, val head: List<Any?>?, val maxLayers: Int,
    )
    private val parked = HashMap<String, Parked>()

    /**
     * Buku bersama: undo/redo mengembalikan tile utuh, jadi goresan kolaborator yang mendarat di tile itu
     * sesudahnya ikut hilang. Goresan mereka dicatat dengan jam edit supaya bisa digambar ulang.
     */
    private class RemoteStroke(val stamp: Long, val stroke: Stroke, val keys: Set<Long>)
    private var editClock = 0L
    private val remoteLog = ArrayDeque<RemoteStroke>()
    private var directStamp = -1L
    private var revision = 0
    /** Halaman yang sedang terbuka (null = kanvas lukis), dan [revision] yang sudah dilaporkan. */
    private var pageId: String? = null
    private var toldRevision = 0
    /** Halaman itu berubah sekian kali. Dipanggil di thread GL, selalu dengan halaman yang benar walau segera berganti. */
    var pageChanged: (String, Int) -> Unit = { _, _ -> }
    private var resized = false

    // Komposit
    private var accA: GlLayer? = null
    private var accB: GlLayer? = null
    private var composited: GlLayer? = null
    private var compositeDirty = true
    /** [composited] hanya berisi layer di bawah indeks ini (sisanya digambar langsung di layar); -1 = komposit lengkap. */
    private var compositedSplit = -1
    private var compositedSplitLayer: Layer? = null

    /** Goresan satu layer di resolusi layar, untuk tampilan [mvp]; lihat [refresh]. */
    private class Detail {
        var gl: GlLayer? = null
        var w = 0
        var h = 0
        /** Tampilan gambarnya: [base] digeser [dx], [dy] piksel. Dihitung dari awal setiap kali, supaya pembulatannya tidak menumpuk. */
        val mvp = FloatArray(16)
        private val base = FloatArray(16)
        private var dx = 0
        private var dy = 0
        /** Sudah ada gambarnya. */
        var ready = false
        /** Gambarnya kosong, jadi tidak perlu ditampilkan atau digeser. */
        var blank = true
        var used = false
        /** Goresan yang ada di gambarnya, dan keadaan layernya saat itu. */
        var drawn: List<VectorStroke> = emptyList()
        var epoch = -1
        var asked = -1
        var lifted: FloatPart? = null
        var look = 0
        /** Gambar untuk zoom berikutnya yang sedang dicicil, sampai goresan ke-[nextAt]. */
        var next: GlLayer? = null
        val nextMvp = FloatArray(16)
        var nextAt = 0
        val wanted = FloatArray(16)

        fun view(m: FloatArray) { System.arraycopy(m, 0, base, 0, 16); System.arraycopy(m, 0, mvp, 0, 16); dx = 0; dy = 0 }
        fun move(x: Int, y: Int) {
            dx += x; dy += y
            mvp[12] = (base[12] + 2.0 * dx / w).toFloat(); mvp[13] = (base[13] + 2.0 * dy / h).toFloat()
        }
        fun dropNext() { next?.release(); next = null }
        fun release() { dropNext(); gl?.release(); gl = null; blank = true; ready = false }
    }
    /** Bertambah saat semua goresan harus digambar ulang walau daftarnya sama, misalnya ujung kuasnya berganti. */
    private var inkLook = 0
    private val shapes = StampCache((totalMemBytes / 640).coerceIn(2_000_000L, 8_000_000L).toInt())

    /** Sudah ada gambar yang menunggu giliran; lihat [wanted]. */
    @Volatile private var waitingSince = 0L

    /** Perlu meminta gambar baru? Tidak kalau yang diminta sebelumnya belum mulai, karena yang itu akan memakai keadaan terbaru. */
    fun wanted(): Boolean {
        val now = SystemClock.uptimeMillis(); val since = waitingSince
        // Permintaan bisa hilang saat ukuran layarnya berganti, jadi tidak ditunggu selamanya.
        if (since != 0L && now - since < LOST_MS) return false
        waitingSince = now
        return true
    }
    private val details = HashMap<Layer, Detail>()
    /** Seperti [details], untuk goresan papan tulis yang sedang dipindah. */
    private val floatDetails = HashMap<Layer, Detail>()

    /** Papan tulis: isinya boleh di luar [docW] x [docH] dan selalu digambar dari goresannya, bukan dari tekstur layernya. */
    private var boundless = false
    /** Pola papannya dan epoch halamannya; lihat [SheetLook]. */
    @Volatile var sheet: Pair<Int, SheetLook>? = null
    private val sheetShader by lazy { SheetShader() }
    /** Lihat [Command.SharpPaper]. */
    private class FinePaper(val image: GlImage, val box: FloatArray, val scale: Float, val from: Float)
    private var finePaper: FinePaper? = null
    /** Naik setiap goresan vektor diganti/dihapus (bukan sekadar ditambah), supaya detail digambar ulang penuh. */
    private var vectorEpoch = 0
    private val identityMvp = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val visRect = FloatArray(4)

    // Seleksi
    private var selTex = 0
    private var selActive = false

    // Goresan aktif (front buffer)
    private val current = StampList(1024)
    private val lastPredicted = FloatArray(4)
    private var hasLastPredicted = false

    // Operasi langsung ke layer
    private var directLayer: Layer? = null
    private var directKind = DirectKind.ERASE
    private var directMask = false
    private val directBefore = LinkedHashMap<Long, TileSnap>()

    /** Satu layer yang sedang dihapus: isi sebelum usapan, supaya bisa di-undo atau dibatalkan. */
    private class EraseLayer(val layer: Layer) {
        /** Goresan vektor sebelum yang pertama tersentuh. */
        var before: List<VectorStroke>? = null
        val removed = LinkedHashSet<VectorStroke>()
        val added = LinkedHashSet<VectorStroke>()
        val tiles = LinkedHashMap<Long, TileSnap>()
    }
    private var erasing: List<EraseLayer>? = null
    private var erasePartial = false
    private var eraseStamp = -1L
    private var eraseX = Float.NaN
    private var eraseY = Float.NaN
    private var dabPrevX = 0f
    private var dabPrevY = 0f
    private var dabHasPrev = false

    // Gambar yang sedang ditempatkan (IM-02)
    private var placeImage: GlImage? = null
    private var placeMatrix = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private var placeOpacity = 1f

    // Transform melayang (TR-01, TR-02, TR-03)
    /** Warna di sekitar kertas (ikut tema terang/gelap). */
    @Volatile var surround = 0xFF1F1F22.toInt()
    /** Warna garis bantu, tautan, komentar, dan pegangan di atas kertas (r, g, b). */
    @Volatile var guideColor = floatArrayOf(0.345f, 0.337f, 0.839f)
    /** Lebar bayangan kertas (px layar); 0 = tanpa bayangan. */
    @Volatile var shadowSize = 0f
    /** Kepadatan layar: ukuran pegangan dan garis dalam dp. */
    @Volatile var density = 2f
    /** Bingkai yang terpilih atau sedang digeser. */
    @Volatile var frame: SelectionFrame? = null
    /** Buku catatan: yang terpilih diwarnai tipis; kanvas lukis: di luarnya diarsir. */
    @Volatile var tintSelection = false

    /**
     * [picked] = goresan yang ikut melayang; null = seluruh isi layer. [added] = goresan yang ditempel dan belum ada di
     * layernya; null = isi layer yang sedang dipindah.
     */
    private class FloatPart(
        val layer: Layer, val tex: FloatTex?,
        val picked: Set<VectorStroke>? = null, val added: List<VectorStroke>? = null,
    ) {
        fun lifts(s: VectorStroke) = added == null && (picked == null || s in picked)
        val moving get() = added ?: if (picked == null) layer.strokes else layer.strokes.filter { it in picked }
    }
    /** Gambar yang melayang dan sisanya. Goresan papan tulis tidak memerlukannya: digambar langsung di tempat barunya. */
    private class FloatTex(val src: GlLayer, val rest: GlLayer, val preview: GlLayer)
    /** Layer yang sedang melayang bersama; kosong = tidak ada transform. */
    private var floats: List<FloatPart> = emptyList()
    private var floatMesh: Mesh? = null
    private var floatBounds = FloatArray(4)
    /** Mask seleksi aktif di CPU (null = tanpa seleksi). */
    private var selMask: ByteArray? = null
    /** Garis keliling seleksi di papan tulis. */
    private var selArea: FloatArray? = null
    /** Goresan terpilih per layer; null = ditentukan dari [selMask]. Lihat [Command.SelectionBox]. */
    private var picked: Map<String, Set<VectorStroke>>? = null
    private var floatDirty = false

    // Filter (FL-xx)
    private var filterLayer: Layer? = null
    private var filterBackup: GlLayer? = null
    private var filterTmp: GlLayer? = null
    private var filterApplied = false

    // Thumbnail layer (LY-04)
    private val thumbs = HashMap<String, Bitmap>()
    private var thumbVersion = 0
    private val touched = LinkedHashSet<String>()

    private val proj = FloatArray(16)
    private val combined = FloatArray(16)
    private val bufferMvp = FloatArray(16)
    private val canvasMvp = FloatArray(16)
    private val dirty = FloatArray(4)
    private val tmp = FloatArray(4)

    private fun ensurePrograms() {
        if (ready) return
        whiteTex = GlUtil.solidTexture(0xFFFFFFFF.toInt())
        clearTex = GlUtil.solidTexture(0x00000000)
        stamp = StampProgram(GlUtil.grainTexture(), GlUtil.grainTexture(32), GlUtil.dualTexture(), whiteTex)
        texture = TextureProgram()
        shrink = ShrinkProgram()
        compositeShader = CompositeShader()
        maskedShader = MaskedShader()
        fillShader = FillShader()
        gradientShader = GradientShader()
        filterShader = FilterShader()
        dabShader = DabShader()
        overlayShader = SelectionOverlayShader()
        screenShader = ScreenShader()
        solidShader = SolidShader()
        shadowShader = PaperShadowShader()
        lineShader = LineShader()
        handleShader = HandleShader()
        pinShader = PinShader()
        softShader = SoftBoxShader()
        plainShader = PlainShader()
        maxTexture = GlUtil.maxTextureSize()
        ready = true
    }

    private val selection get() = if (selActive && selMask != null) selTex else whiteTex

    // ================================================================ front buffer

    override fun onDrawFrontBufferedLayer(
        eglManager: EGLManager,
        width: Int,
        height: Int,
        bufferInfo: BufferInfo,
        transform: FloatArray,
        param: FrontEvent,
    ) {
        ensurePrograms()
        SharpZoom.screenProjection(proj, bufferInfo.width, bufferInfo.height)
        Matrix.multiplyMM(combined, 0, transform, 0, param.viewGl, 0)
        Matrix.multiplyMM(bufferMvp, 0, proj, 0, combined, 0)
        GLES20.glViewport(0, 0, bufferInfo.width, bufferInfo.height)
        GlUtil.normalBlend()

        if (param.start || param.replace) {
            current.clear()
            hasLastPredicted = false
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }

        val predicted = param.predicted
        val needsRedraw = hasLastPredicted || (predicted != null && predicted.size > 0)
        val brush = param.brush
        val sheer = brush.opacity < 1f
        val alpha = if (sheer) param.alphaScale * brush.opacity else param.alphaScale
        if (sheer) GlUtil.maxBlend()
        if (needsRedraw) {
            var any = false
            if (hasLastPredicted) { System.arraycopy(lastPredicted, 0, dirty, 0, 4); any = true }
            if (param.newStamps.bounds(tmp)) any = union(any)
            if (predicted != null && predicted.bounds(tmp)) any = union(any)
            if (any) {
                setScissor(dirty, combined, bufferInfo)
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                stamp.draw(current, 0, current.size, bufferMvp, brush, alpha, dirty)
                stamp.draw(param.newStamps, 0, param.newStamps.size, bufferMvp, brush, alpha, dirty)
                if (predicted != null) stamp.draw(predicted, 0, predicted.size, bufferMvp, brush, alpha, dirty)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            }
        } else {
            stamp.draw(param.newStamps, 0, param.newStamps.size, bufferMvp, brush, alpha)
        }
        if (sheer) GlUtil.addBlend()

        current.addAll(param.newStamps)
        hasLastPredicted = predicted != null && predicted.bounds(lastPredicted)
        stats.record(SystemClock.uptimeMillis() - param.eventTimeMs)
    }

    private fun union(any: Boolean): Boolean {
        if (!any) System.arraycopy(tmp, 0, dirty, 0, 4) else {
            dirty[0] = min(dirty[0], tmp[0]); dirty[1] = min(dirty[1], tmp[1])
            dirty[2] = max(dirty[2], tmp[2]); dirty[3] = max(dirty[3], tmp[3])
        }
        return true
    }

    /** Rect dokumen -> scissor di koordinat buffer (origin kiri bawah). [m] = dokumen -> piksel buffer. */
    private fun setScissor(rect: FloatArray, m: FloatArray, info: BufferInfo) {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (c in 0 until 4) {
            val x = if (c % 2 == 0) rect[0] else rect[2]
            val y = if (c < 2) rect[1] else rect[3]
            val bx = m[0] * x + m[4] * y + m[12]
            val by = m[1] * x + m[5] * y + m[13]
            minX = min(minX, bx); maxX = max(maxX, bx)
            minY = min(minY, by); maxY = max(maxY, by)
        }
        val left = floor(minX).toInt().coerceIn(0, info.width)
        val right = ceil(maxX).toInt().coerceIn(0, info.width)
        val top = floor(minY).toInt().coerceIn(0, info.height)
        val bottom = ceil(maxY).toInt().coerceIn(0, info.height)
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(left, top, right - left, bottom - top) // baris 0 buffer = tepi atas layar, lihat screenProjection
    }

    // ================================================================ multi buffer

    override fun onDrawMultiBufferedLayer(
        eglManager: EGLManager,
        width: Int,
        height: Int,
        bufferInfo: BufferInfo,
        transform: FloatArray,
        params: Collection<FrontEvent>,
    ) {
        ensurePrograms()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        waitingSince = 0L
        val changed = processCommands()
        look?.let { if (it.epoch == epoch) { viewGl = it.viewGl; sideBoxes = it.sides } }

        SharpZoom.screenProjection(proj, bufferInfo.width, bufferInfo.height)
        Matrix.multiplyMM(combined, 0, transform, 0, viewGl, 0)
        Matrix.multiplyMM(bufferMvp, 0, proj, 0, combined, 0)
        val split = if (docW > 0) sharpSplit(combined) else -1
        val pattern = if (boundless && split >= 0 && onlyPaper(split)) sheetNow() else null
        val comp = if (docW > 0 && pattern == null) ensureComposite(split) else null
        if (boundless) prepareBoard(split, bufferMvp, bufferInfo.width, bufferInfo.height, details, floatDetails)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bufferInfo.frameBufferId)
        GLES20.glViewport(0, 0, bufferInfo.width, bufferInfo.height)
        clearSurround()
        if (docW > 0) {
            drawScreen(comp, bufferMvp, split, bufferInfo)
            if (comp != null && !boundless) look?.lens?.let { drawLens(it, comp, split, transform, bufferInfo) }
        }
        GlUtil.checkError("multi-buffer")

        // Saat operasi langsung atau penghapus aktif, thumbnail dan state UI ditunda sampai pen diangkat.
        if (changed && directLayer == null && erasing == null) {
            updateThumbnails()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bufferInfo.frameBufferId)
            publishState()
        }
        if (marks.isNotEmpty()) { val done = marks.toList(); marks.clear(); done.forEach { it() } }
    }

    private fun drawScreen(comp: GlLayer?, mvp: FloatArray, split: Int, info: BufferInfo) {
        val zoom = SharpZoom.scale(combined)
        GlUtil.normalBlend()
        details.values.forEach { it.used = boundless && it.used }
        objects.begin(zoom)
        if (boundless) drawBoard(comp, split, mvp, combined, details, floatDetails, screen = true)
        else if (comp != null) drawPage(comp, split, mvp, zoom, info)
        objects.end()
        // Detail layer yang tidak lagi digambar tajam dilepas supaya memori kembali.
        if (details.isNotEmpty()) details.entries.removeAll { (_, d) -> if (!d.used) { d.release(); true } else { d.used = false; false } }
        // Selama isinya dipindah, arsir area lama hanya menutupi tujuan.
        if (selActive && selMask != null && floats.isEmpty()) {
            // Kotak tulisan yang terpilih sudah menandai isinya sendiri.
            if (!tintSelection || frame?.let { it.box ?: it.dots } == null) {
                val c = guideColor
                overlayShader.use(mvp).tex("u_mask", 0, selTex).f4("u_tint", c[0], c[1], c[2], if (tintSelection) 0.12f else 0f)
                overlayShader.drawDoc(docW, docH)
            }
        }
        gradientPreview?.let { g ->
            gradientShader.use(mvp).f2("u_p0", g.x0, g.y0).f2("u_p1", g.x1, g.y1).f("u_radial", if (g.radial) 1f else 0f)
                .f4("u_color", r(g.color), gg(g.color), b(g.color), a(g.color)).tex("u_sel", 0, selection)
            gradientShader.drawDoc(docW, docH)
        }
        drawSoftBoxes(mvp)
        drawRects(mvp, overlayRects)
        placeImage?.let { texture.draw(it.texture, mvp, placementCorners(it), placeOpacity, flipV = false) }
        drawGuides(mvp)
        drawPins(mvp)
        drawFrame(mvp)
    }

    /** Kertas dan isi halaman biasa atau karya, beserta halaman tetangganya. */
    private fun drawPage(comp: GlLayer, split: Int, mvp: FloatArray, zoom: Float, info: BufferInfo) {
        val w = docW.toFloat(); val h = docH.toFloat()
        for (s in sideBoxes) drawPaperShadow(mvp, s.l, s.t, s.r - s.l, s.b - s.t)
        drawPaperShadow(mvp, 0f, 0f, w, h)
        for (s in sideBoxes) drawSide(mvp, s)
        val sh = screenShader
        val offsets = if (patternPreview) listOf(-1, 0, 1) else listOf(0)
        for (oy in offsets) for (ox in offsets) {
            val l = ox * w; val t = oy * h
            sh.use(mvp).tex("u_src", 0, comp.texture)
                .f("u_gray", if (grayscale) 1f else 0f).f("u_proof", if (proof) 1f else 0f)
                .f("u_alpha", if (ox == 0 && oy == 0) 1f else 0.92f)
            sh.draw(floatArrayOf(l, t, l + w, t, l + w, t + h, l, t + h), floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f))
        }
        finePaper?.let { if (split >= 0 && zoom >= it.from && onlyPaper(split)) drawFinePaper(it, mvp, zoom) }
        // Layer yang bentuk tarikannya sudah digambar di urutannya; sisanya digambar paling atas.
        val placed = HashSet<String>()
        if (split >= 0) {
            // Layer di atas komposit digambar satu per satu dengan blend-nya; layer vektor di resolusi layar.
            for (i in split until layers.size) {
                val l = layers[i]
                if (!effectiveVisible(l)) continue
                val opacity = effectiveOpacity(l)
                if (opacity <= 0.001f) continue
                if (l.type == LayerType.OBJECT) {
                    if (!SharpZoom.visibleRect(mvp, visRect)) continue
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, info.frameBufferId)
                    GLES20.glViewport(0, 0, info.width, info.height)
                    GlUtil.screenBlend(l.blend)
                    for (one in l.strokes) { val s = shown(l, one) ?: continue; if (s.bounds(tmp) && intersects(tmp, visRect)) objects.draw(s, mvp, combined, opacity, visRect, screen = true) }
                    for ((id, s) in sketch) if (id == l.id) { objects.draw(s, mvp, combined, opacity, visRect, screen = true); placed.add(id) }
                    continue
                }
                val sharp = if (l.type == LayerType.VECTOR && zoom >= SHARP_MIN_SCALE) details.getOrPut(l) { Detail() }.takeIf { d -> d.used = true; refresh(d, l.strokes, mvp, info.width, info.height) } else null
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, info.frameBufferId)
                GLES20.glViewport(0, 0, info.width, info.height)
                GlUtil.screenBlend(l.blend)
                // Gambar tajamnya belum siap (atau layer raster): pakai gambar layer biasa.
                if (sharp != null) drawDetail(sharp, mvp, opacity)
                else texture.drawRect(layerTex(l), mvp, 0f, 0f, w, h, opacity, flipV = true)
            }
            GlUtil.normalBlend()
        }
        if (sketch.any { it.first !in placed } && SharpZoom.visibleRect(mvp, visRect)) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, info.frameBufferId)
            GLES20.glViewport(0, 0, info.width, info.height)
            GlUtil.normalBlend()
            for ((id, s) in sketch) if (id !in placed) objects.draw(s, mvp, combined, 1f, visRect, screen = true)
        }
    }

    // ---------------------------------------------------------------- papan tulis

    private fun sheetNow(): SheetLook? = sheet?.takeIf { it.first == epoch }?.second

    /** Gambar goresan papan yang terlihat ke teksturnya masing-masing, sebelum target [drawBoard] diikat. */
    private fun prepareBoard(split: Int, mvp: FloatArray, w: Int, h: Int, base: HashMap<Layer, Detail>, moving: HashMap<Layer, Detail>, whole: Boolean = false, skip: Set<Layer> = emptySet()) {
        if (split < 0) return
        for (i in split until layers.size) {
            val l = layers[i]
            if (l in skip) continue
            if (l.type != LayerType.VECTOR || !effectiveVisible(l) || effectiveOpacity(l) <= 0.001f) continue
            val part = floats.firstOrNull { it.layer === l }
            val exact = refresh(base.getOrPut(l) { Detail() }, l.strokes, mvp, w, h, part, whole)
            if (part != null) refresh(moving.getOrPut(l) { Detail() }, part.moving, moved(mvp), w, h, whole = whole)
            if (!whole) keepFar(l, exact && part == null)
        }
        if (floats.isEmpty() && moving.isNotEmpty()) { moving.values.forEach { it.release() }; moving.clear() }
        if (!whole && far.isNotEmpty()) far.entries.removeAll { (l, d) -> (l !in layers).also { if (it) d.release() } }
    }

    /** Gambar kecil seluruh isi tiap layer papan yang padat, untuk pinggir layar yang belum sempat digambar dan untuk peta mininya. */
    private val far = HashMap<Layer, Detail>()

    /** Siapkan [far] untuk [l]. Dibuat dari awal hanya selagi layarnya [calm]; sesudah itu ikut berubah bersama isinya. */
    private fun keepFar(l: Layer, calm: Boolean) {
        var d = far[l]
        if (d == null || d.epoch != vectorEpoch || d.asked != l.strokes.size) {
            var load = 0f
            var box: FloatArray? = null
            for (s in l.strokes) { load += weight(s); if (!s.erase) s.box?.let { box = BoardFrame.join(box, it) } }
            val all = box
            if (all == null || load < LEAST_BUDGET) { far.remove(l)?.release(); return }
            val old = FloatArray(4)
            if (d == null || !SharpZoom.visibleRect(d.wanted, old) || all[0] < old[0] || all[1] < old[1] || all[2] > old[2] || all[3] > old[3]) {
                if (!calm) return
                d?.release()
                // Dilebihkan di sekelilingnya, supaya tidak dibuat ulang setiap kali tulisannya melebar.
                val px = (all[2] - all[0]) * 0.25f + 100f; val py = (all[3] - all[1]) * 0.25f + 100f
                val w = all[2] - all[0] + px * 2; val h = all[3] - all[1] + py * 2; val k = FAR_SIDE / max(w, h)
                d = Detail().also {
                    it.w = max(1, (w * k).roundToInt()); it.h = max(1, (h * k).roundToInt()); it.look = inkLook
                    Matrix.orthoM(it.wanted, 0, all[0] - px, all[2] + px, all[1] - py, all[3] + py, -1f, 1f)
                }
                far[l] = d
            }
        }
        if (!d.ready && !calm) return
        refresh(d, l.strokes, d.wanted.copyOf(), d.w, d.h, patient = true)
    }

    /** Isi [far] di bagian layar yang tidak tertutup [front], gambar yang dibuat untuk tampilan sebelumnya. */
    private fun drawFar(d: Detail, front: Detail, mvp: FloatArray, opacity: Float) {
        if (!d.ready || d.blank) return
        val q = if (front.ready) cornersOf(front, mvp) else FloatArray(8)
        // Tampilannya diputar: tepinya tidak lurus, jadi tidak bisa disambung.
        if (front.ready && (abs(q[1] - q[3]) > 0.01f || abs(q[0] - q[6]) > 0.01f)) return
        val w = front.w; val h = front.h
        fun px(v: Float, side: Int) = ((v + 1f) / 2f * side).roundToInt().coerceIn(0, side)
        val l = px(min(q[0], q[2]), w); val r = px(max(q[0], q[2]), w); val b = px(min(q[1], q[5]), h); val t = px(max(q[1], q[5]), h)
        val bands = if (r <= l || t <= b) listOf(intArrayOf(0, 0, w, h))
        else listOf(intArrayOf(0, 0, l, h), intArrayOf(r, 0, w - r, h), intArrayOf(l, 0, r - l, b), intArrayOf(l, t, r - l, h - t))
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        for (z in bands) if (z[2] > 0 && z[3] > 0) {
            GLES20.glScissor(z[0], z[1], z[2], z[3])
            drawDetail(d, mvp, opacity)
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    /**
     * Papan tulis di target yang sedang terikat: latar dan polanya memenuhi [mvp], lalu isinya. [comp] = gambar layer di bawah
     * [split] bila kertasnya tidak bisa digambar sebagai pola. [look] = dokumen -> piksel target.
     */
    private fun drawBoard(comp: GlLayer?, split: Int, mvp: FloatArray, look: FloatArray, base: Map<Layer, Detail>, moving: Map<Layer, Detail>, screen: Boolean) {
        val seen = FloatArray(4)
        if (!SharpZoom.visibleRect(mvp, seen)) return
        val w = docW.toFloat(); val h = docH.toFloat()
        solidShader.use(mvp).f4("u_color", r(background), gg(background), b(background), 1f)
        solidShader.draw(floatArrayOf(seen[0], seen[1], seen[2], seen[1], seen[2], seen[3], seen[0], seen[3]), ZERO_UV)
        sheetNow()?.let { drawSheet(it, mvp, SharpZoom.scale(look), seen) }
        if (comp != null) texture.drawRect(comp.texture, mvp, 0f, 0f, w, h, 1f, flipV = true)
        val placed = HashSet<String>()
        if (split >= 0) for (i in split until layers.size) {
            val l = layers[i]
            val opacity = if (effectiveVisible(l)) effectiveOpacity(l) else 0f
            if (opacity <= 0.001f) continue
            GlUtil.screenBlend(l.blend)
            val part = floats.firstOrNull { it.layer === l && it.tex == null }
            when (l.type) {
                LayerType.OBJECT -> {
                    val at = part?.let { moved(mvp) }; val to = part?.let { moved(look) }
                    val there = FloatArray(4)
                    if (at != null) SharpZoom.visibleRect(at, there)
                    fun one(s: VectorStroke, lifted: Boolean) {
                        if (!s.bounds(tmp) || !intersects(tmp, if (lifted) there else seen)) return
                        if (lifted) objects.draw(s, at!!, to, opacity, there, screen) else objects.draw(s, mvp, look, opacity, seen, screen)
                    }
                    for (one in l.strokes) shown(l, one)?.let { one(it, part?.lifts(one) == true) }
                    part?.added?.forEach { one(it, true) }
                    for ((id, s) in sketch) if (id == l.id) { objects.draw(s, mvp, look, opacity, seen, screen); placed.add(id) }
                }
                LayerType.VECTOR -> {
                    base[l]?.let { d ->
                        if (screen) far[l]?.let { drawFar(it, d, mvp, opacity) }
                        drawDetail(d, mvp, opacity)
                    }
                    if (part != null) moving[l]?.let { drawDetail(it, moved(mvp), opacity) }
                }
                else -> texture.drawRect(layerTex(l), mvp, 0f, 0f, w, h, opacity, flipV = true)
            }
        }
        GlUtil.normalBlend()
        for ((id, s) in sketch) if (id !in placed) objects.draw(s, mvp, look, 1f, seen, screen)
    }

    /** [m] untuk isi yang sedang dipindah: dokumen asal -> tempat barunya -> tujuan [m]. */
    private fun moved(m: FloatArray): FloatArray {
        val mesh = floatMesh ?: return m
        val s = mesh.src; val p = mesh.pts; val i = mesh.cols * 2; val j = mesh.rows * (mesh.cols + 1) * 2
        val w = max(1e-3f, s[2] - s[0]); val h = max(1e-3f, s[3] - s[1])
        val a = (p[i] - p[0]) / w; val b = (p[i + 1] - p[1]) / w; val c = (p[j] - p[0]) / h; val d = (p[j + 1] - p[1]) / h
        val by = floatArrayOf(a, b, 0f, 0f, c, d, 0f, 0f, 0f, 0f, 1f, 0f, p[0] - a * s[0] - c * s[1], p[1] - b * s[0] - d * s[1], 0f, 1f)
        return FloatArray(16).also { Matrix.multiplyMM(it, 0, m, 0, by, 0) }
    }

    /** Tekstur [d] di tempatnya; yang dibuat untuk tampilan sebelumnya ikut bergeser dan membesar sampai sempat digambar ulang. */
    private fun drawDetail(d: Detail, mvp: FloatArray, opacity: Float) {
        d.used = true
        val tex = d.gl?.texture ?: return
        if (d.blank || !d.ready) return
        if (ViewShift.between(d.mvp, mvp, d.w, d.h)?.let { it[0] == 0 && it[1] == 0 } == true) texture.drawRect(tex, identityMvp, -1f, 1f, 1f, -1f, opacity, flipV = true)
        else texture.draw(tex, identityMvp, cornersOf(d, mvp), opacity, flipV = true)
    }

    /** Sudut gambar [d] di layar (NDC) pada tampilan [mvp]: kiri atas, kanan atas, kanan bawah, kiri bawah. */
    private fun cornersOf(d: Detail, mvp: FloatArray): FloatArray {
        val at = floatArrayOf(-1f, 1f, 1f, 1f, 1f, -1f, -1f, -1f)
        ViewShift.carry(d.mvp, mvp, at)
        return at
    }

    /**
     * Pola memenuhi [seen]. Jaraknya berlipat dua setiap kali terlalu rapat di layar; yang akan hilang menipis dulu. Dihitung dari
     * petak terdekat, supaya tetap teliti jauh dari tengah papan.
     */
    private fun drawSheet(p: SheetLook, mvp: FloatArray, zoom: Float, seen: FloatArray) {
        if (p.kind == SheetLook.Kind.BLANK || p.gap <= 0f) return
        val least = SHEET_DP * density
        var cell = p.gap.toDouble()
        while (cell * zoom < least) cell *= 2
        val fade = ((cell * zoom / least - 1) / 0.6).coerceIn(0.0, 1.0).toFloat()
        val half = if (p.kind == SheetLook.Kind.DOT) max(p.half * zoom, 0.5f * density) else max(p.half * zoom, 0.5f)
        val x0 = floor(seen[0] / cell / 2) * 2; val y0 = floor((seen[1] - p.phase) / cell / 2) * 2
        fun u(x: Float) = (x / cell - x0).toFloat()
        fun v(y: Float) = ((y - p.phase) / cell - y0).toFloat()
        GlUtil.normalBlend()
        sheetShader.use(mvp).f4("u_color", r(p.color), gg(p.color), b(p.color), a(p.color)).f("u_cell", (cell * zoom).toFloat()).f("u_half", half).f("u_fade", fade)
            .f2("u_lines", if (p.kind == SheetLook.Kind.GRID) 1f else 0f, if (p.kind == SheetLook.Kind.DOT) 0f else 1f)
        sheetShader.draw(floatArrayOf(seen[0], seen[1], seen[2], seen[1], seen[2], seen[3], seen[0], seen[3]),
            floatArrayOf(u(seen[0]), v(seen[1]), u(seen[2]), v(seen[1]), u(seen[2]), v(seen[3]), u(seen[0]), v(seen[3])))
    }

    /** Bagian [part] papan sebagai gambar bersisi terpanjang [maxSide], paling besar [most] piksel per piksel dokumen. */
    private fun boardImage(part: IntArray, maxSide: Int, most: Float = Float.MAX_VALUE): Bitmap {
        val w = part[2] - part[0]; val h = part[3] - part[1]
        val k = min(most, maxSide / max(w, h).toFloat())
        val target = GlLayer(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
        val mvp = FloatArray(16)
        Matrix.orthoM(mvp, 0, part[0].toFloat(), part[2].toFloat(), part[1].toFloat(), part[3].toFloat(), -1f, 1f)
        val kx = target.width / w.toFloat(); val ky = target.height / h.toFloat()
        val look = floatArrayOf(kx, 0f, 0f, 0f, 0f, ky, 0f, 0f, 0f, 0f, 1f, 0f, -part[0] * kx, -part[1] * ky, 0f, 1f)
        val base = HashMap<Layer, Detail>(); val moving = HashMap<Layer, Detail>()
        try {
            val split = sharpSplit(look)
            val comp = if (split >= 0 && onlyPaper(split) && sheetNow() != null) null else ensureComposite(split)
            // Peta dan gambar mini papan yang padat memakai gambar kecil yang sudah ada, supaya menyimpan tidak menahan layarnya.
            val small = HashMap<Layer, Detail>()
            if (floats.isEmpty() && split >= 0) for (i in split until layers.size) {
                val d = far[layers[i]] ?: continue
                if (d.ready && d.epoch == vectorEpoch && d.asked == layers[i].strokes.size && d.next == null && abs(d.mvp[0]) * d.w / 2f >= k * FAR_ENOUGH) small[layers[i]] = d
            }
            prepareBoard(split, mvp, target.width, target.height, base, moving, whole = true, skip = small.keys)
            small.forEach { (l, d) -> base[l] = d }
            target.bind()
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            drawBoard(comp, split, mvp, look, base, moving, screen = false)
            val buf = GlUtil.byteBuffer(target.width * target.height * 4)
            target.read(0, 0, target.width, target.height, buf)
            return Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }
        } finally {
            val kept = far.values.toSet()
            (base.values + moving.values).forEach { if (it !in kept) it.release() }
            target.release()
        }
    }

    /** Yang ada di bawah layer [split] hanya kertas yang belum disentuh sejak halamannya dibuka. */
    private fun onlyPaper(split: Int): Boolean {
        val p = layers.firstOrNull() ?: return false
        if (split < 1 || p.painted || p.type != LayerType.RASTER || p.blend != BlendMode.NORMAL || p.clip || p.mask != null) return false
        if (a(background) < 1f || !effectiveVisible(p) || effectiveOpacity(p) < 0.999f) return false
        return (1 until split).none { effectiveVisible(layers[it]) && effectiveOpacity(layers[it]) > 0.001f }
    }

    private fun drawFinePaper(p: FinePaper, mvp: FloatArray, zoom: Float) {
        val b = p.box
        // Saat ukurannya memang untuk zoom ini, pikselnya dibuat berimpit dengan piksel layar.
        val shift = if (abs(zoom / p.scale - 1f) < 0.002f) SharpZoom.toPixel(combined, b[0], b[1]) else null
        val l = b[0] + (shift?.get(0) ?: 0f); val t = b[1] + (shift?.get(1) ?: 0f)
        val r = l + b[2] - b[0]; val bottom = t + b[3] - b[1]
        solidShader.use(mvp).f4("u_color", r(background), gg(background), b(background), 1f)
        solidShader.draw(floatArrayOf(l, t, r, t, r, bottom, l, bottom), ZERO_UV)
        texture.drawRect(p.image.texture, mvp, l, t, r, bottom, 1f, flipV = false)
    }

    private fun clearSurround() {
        GLES20.glClearColor(r(surround), gg(surround), b(surround), 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /** Halaman yang sama dalam ukuran lain di atas bidang zoom tulis. Layer di atas [split] tidak ada di [comp], jadi digambar satu per satu. */
    private fun drawLens(lens: Lens, comp: GlLayer, split: Int, transform: FloatArray, info: BufferInfo) {
        val w = docW.toFloat(); val h = docH.toFloat()
        val main = viewGl
        viewGl = floatArrayOf(lens.scale, 0f, 0f, 0f, 0f, lens.scale, 0f, 0f, 0f, 0f, 1f, 0f, lens.x, lens.y, 0f, 1f)
        Matrix.multiplyMM(combined, 0, transform, 0, viewGl, 0)
        Matrix.multiplyMM(bufferMvp, 0, proj, 0, combined, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, info.frameBufferId)
        GLES20.glViewport(0, 0, info.width, info.height)
        setScissor(lens.box, transform, info)
        clearSurround()
        GlUtil.normalBlend()
        drawPaperShadow(bufferMvp, 0f, 0f, w, h)
        texture.drawRect(comp.texture, bufferMvp, 0f, 0f, w, h, 1f, flipV = true)
        if (split >= 0) for (i in split until layers.size) {
            val l = layers[i]
            val opacity = if (effectiveVisible(l)) effectiveOpacity(l) else 0f
            if (opacity <= 0.001f) continue
            GlUtil.screenBlend(l.blend)
            texture.drawRect(layerTex(l), bufferMvp, 0f, 0f, w, h, opacity, flipV = true)
        }
        drawRects(bufferMvp, overlayRects)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        viewGl = main
    }

    /** Kotak berwarna (stride 8, lihat [overlayRects]) yang digeser sejauh [x],[y]. */
    private fun drawRects(mvp: FloatArray, r: FloatArray, x: Float = 0f, y: Float = 0f) {
        if (r.isEmpty()) return
        GlUtil.normalBlend()
        var i = 0
        while (i + 7 < r.size) {
            val l = r[i] + x; val t = r[i + 1] + y; val rt = r[i + 2] + x; val b = r[i + 3] + y
            solidShader.use(mvp).f4("u_color", r[i + 4], r[i + 5], r[i + 6], r[i + 7])
            solidShader.draw(floatArrayOf(l, t, rt, t, rt, b, l, b), ZERO_UV)
            i += 8
        }
    }

    private fun drawSoftBoxes(mvp: FloatArray) {
        val boxes = softBoxes
        if (boxes.isEmpty()) return
        val v = viewGl
        val scale = sqrt(v[0] * v[0] + v[1] * v[1]).coerceAtLeast(0.0001f)
        val c = guideColor
        // Di kertas terang sorotannya dikalikan seperti stabilo, jadi tintanya tetap pekat. Di kertas gelap ditimpa lebih pekat supaya terlihat.
        val dark = r(background) * 0.3f + gg(background) * 0.59f + b(background) * 0.11f < 0.4f
        val e = 1f / scale // satu piksel di luar kotak untuk tepi yang halus
        if (dark) GlUtil.normalBlend() else GlUtil.screenBlend(BlendMode.MULTIPLY)
        for (i in 0 until boxes.size / 4) {
            val l = boxes[i * 4]; val t = boxes[i * 4 + 1]; val rt = boxes[i * 4 + 2]; val bt = boxes[i * 4 + 3]
            val hw = (rt - l) / 2f * scale; val hh = (bt - t) / 2f * scale
            softShader.use(mvp).f4("u_color", c[0], c[1], c[2], if (dark) 0.36f else 0.22f).f2("u_half", hw, hh).f("u_r", min(5f * density, min(hw, hh)))
            softShader.draw(floatArrayOf(l - e, t - e, rt + e, t - e, rt + e, bt + e, l - e, bt + e),
                floatArrayOf(-hw - 1f, -hh - 1f, hw + 1f, -hh - 1f, hw + 1f, hh + 1f, -hw - 1f, hh + 1f))
        }
        GlUtil.normalBlend()
    }

    /** Bayangan lembut di sekeliling kertas, sedikit turun. Lebarnya tetap di layar berapa pun zoom-nya. */
    private fun drawPaperShadow(mvp: FloatArray, x: Float, y: Float, w: Float, h: Float) {
        if (shadowSize <= 0f || patternPreview) return
        val v = viewGl
        // Halaman yang diperkecil bayangannya ikut menipis; kalau tidak, sela antarhalaman menjadi garis gelap.
        val zoom = sqrt(v[0] * v[0] + v[1] * v[1]).coerceAtLeast(0.0001f)
        val e = shadowSize * (zoom / SHADOW_ZOOM).coerceIn(0.35f, 1f) / zoom
        val down = e * SHADOW_DROP
        val hw = w / 2f / e; val hh = h / 2f / e
        shadowShader.use(mvp).f2("u_half", hw, hh).f("u_near", SHADOW_NEAR).f("u_alpha", SHADOW_ALPHA)
        shadowShader.draw(floatArrayOf(x - e, y + down - e, x + w + e, y + down - e, x + w + e, y + h + e + down, x - e, y + h + e + down),
            floatArrayOf(-hw - 1f, -hh - 1f, hw + 1f, -hh - 1f, hw + 1f, hh + 1f, -hw - 1f, hh + 1f))
    }

    /** Halaman tetangga; kertas kosong selama gambarnya belum siap. */
    private fun drawSide(mvp: FloatArray, s: SideBox) {
        val t = sides[s.id]
        if (t != null) texture.drawRect(t.texture, mvp, s.l, s.t, s.r, s.b, 1f, flipV = t.layer != null)
        else {
            solidShader.use(mvp).f4("u_color", r(s.paper), gg(s.paper), b(s.paper), 1f)
            solidShader.draw(floatArrayOf(s.l, s.t, s.r, s.t, s.r, s.b, s.l, s.b), ZERO_UV)
        }
        drawRects(mvp, s.covers, s.l, s.t)
    }

    private fun drawGuides(mvp: FloatArray) {
        val lines = guideLines
        val pale = paleLines
        val handles = guideHandles
        if (lines.isEmpty() && pale.isEmpty() && handles.isEmpty()) return
        val v = viewGl
        val scale = sqrt(v[0] * v[0] + v[1] * v[1]).coerceAtLeast(0.0001f)
        GlUtil.normalBlend()
        drawSegments(mvp, pale, 1f / scale, 0.38f)
        drawSegments(mvp, lines, 1.2f / scale, 0.9f)
        drawHandles(mvp, handles, scale, ring = true)
    }

    /** Ruas x0,y0,x1,y1 setebal 2 x [half] satuan dokumen. */
    private fun drawSegments(mvp: FloatArray, lines: FloatArray, half: Float, alpha: Float) {
        val c = guideColor
        var i = 0
        while (i + 3 < lines.size) {
            val x0 = lines[i]; val y0 = lines[i + 1]; val x1 = lines[i + 2]; val y1 = lines[i + 3]
            val len = hypot(x1 - x0, y1 - y0)
            if (len > 0.001f) {
                val nx = -(y1 - y0) / len * half; val ny = (x1 - x0) / len * half
                solidShader.use(mvp).f4("u_color", c[0], c[1], c[2], alpha)
                solidShader.draw(floatArrayOf(x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, x0 - nx, y0 - ny), ZERO_UV)
            }
            i += 4
        }
    }

    private fun drawHandles(mvp: FloatArray, at: FloatArray, scale: Float, ring: Boolean, size: Float = HANDLE_DP) {
        val c = guideColor
        val r = size * density + 3f
        val e = r / scale
        handleShader.use(mvp).f4("u_color", c[0], c[1], c[2], 1f).f("u_r", r).f("u_ring", if (ring) 2f * density else 0f)
        var i = 0
        while (i + 1 < at.size) {
            val x = at[i]; val y = at[i + 1]
            if (!x.isNaN()) handleShader.draw(floatArrayOf(x - e, y - e, x + e, y - e, x + e, y + e, x - e, y + e), UNIT_UV)
            i += 2
        }
    }

    /** Gelembung komentar, tegak dan sama besar di layar berapa pun zoom dan putaran halamannya. */
    private fun drawPins(mvp: FloatArray) {
        val list = pins
        if (list.isEmpty()) return
        val v = viewGl
        val m = floatArrayOf(v[0], v[1], v[4], v[5])
        val h = PIN_DP * density / 2f
        val r = h + 4f * density
        GlUtil.normalBlend()
        for (p in list) {
            val c = if (p.done) PIN_DONE else guideColor
            val ink = if (c[0] * 0.3f + c[1] * 0.59f + c[2] * 0.11f > 0.6f) 0.1f else 1f
            val quad = FloatArray(8)
            for (i in 0 until 4) {
                val at = PinMath.away(m, p.x, p.y, h + UNIT_UV[i * 2] * r, UNIT_UV[i * 2 + 1] * r - h) ?: return
                quad[i * 2] = at[0]; quad[i * 2 + 1] = at[1]
            }
            pinShader.use(mvp).f4("u_color", c[0], c[1], c[2], 1f).f4("u_ink", ink, ink, ink, 1f).f("u_r", r).f("u_half", h).f("u_rim", 2f * density).f("u_clock", if (p.clock) 1f else 0f)
            pinShader.draw(quad, UNIT_UV)
        }
    }

    /** Garis laso, kotak yang terpilih, pegangan di sudutnya, dan tombol putarnya. Tebal dan ukurannya tetap di layar. */
    private fun drawFrame(mvp: FloatArray) {
        val f = frame ?: return
        val v = viewGl
        val scale = sqrt(v[0] * v[0] + v[1] * v[1]).coerceAtLeast(0.0001f)
        val c = guideColor
        GlUtil.normalBlend()
        // Warna isi bentuk harus terlihat apa adanya, jadi bingkainya tidak diwarnai.
        if (f.dots == null) f.box?.let { b ->
            solidShader.use(mvp).f4("u_color", c[0], c[1], c[2], 0.05f)
            solidShader.draw(b, ZERO_UV)
        }
        if (!f.bare) drawLine(mvp, f.box ?: f.path, closed = f.box != null || f.closed, scale, dashed = true)
        f.guides?.let { g -> for (i in 0 until g.size / 4) drawLine(mvp, g.copyOfRange(i * 4, i * 4 + 4), closed = false, scale, dashed = false) }
        f.ports?.let { drawHandles(mvp, it, scale, ring = false, size = PORT_DP) }
        if (!f.handles) return
        f.dots?.let { drawHandles(mvp, it, scale, ring = true, size = if (f.box != null) SIDE_DP else HANDLE_DP) }
        if (f.box == null) return
        f.knob?.let { k ->
            drawLine(mvp, k, closed = false, scale, dashed = false)
            drawHandles(mvp, floatArrayOf(k[2], k[3]), scale, ring = false)
        }
        drawHandles(mvp, f.box, scale, ring = true)
    }

    private fun drawLine(mvp: FloatArray, p: FloatArray, closed: Boolean, scale: Float, dashed: Boolean) {
        val n = p.size / 2
        val segments = if (closed) n else n - 1
        if (n < 2 || segments < 1) return
        val c = guideColor
        val half = LINE_DP * density / 2f + 0.5f
        val tri = FloatArray(segments * 24)
        var o = 0; var along = 0f
        for (i in 0 until segments) {
            val j = (i + 1) % n
            val x0 = p[i * 2]; val y0 = p[i * 2 + 1]; val x1 = p[j * 2]; val y1 = p[j * 2 + 1]
            val len = hypot(x1 - x0, y1 - y0)
            if (len < 0.0001f) continue
            val nx = -(y1 - y0) / len * half / scale; val ny = (x1 - x0) / len * half / scale
            val a = along; val b = along + len * scale
            along = b
            for (q in LINE_QUAD) {
                val end = q and 1; val side = if (q and 2 == 0) 1f else -1f
                tri[o++] = (if (end == 0) x0 else x1) + nx * side; tri[o++] = (if (end == 0) y0 else y1) + ny * side
                tri[o++] = if (end == 0) a else b; tri[o++] = side
            }
        }
        if (o == 0) return
        lineShader.use(mvp).f4("u_color", c[0], c[1], c[2], 0.95f).f("u_half", half)
            .f2("u_dash", if (dashed) 5f * density else 0f, if (dashed) 9f * density else 0f)
        lineShader.drawMesh(tri, o / 4)
    }

    // ================================================================ komposit

    private fun ensureComposite(split: Int = -1): GlLayer {
        if (floatDirty) { buildFloatPreview(); floatDirty = false; compositeDirty = true }
        val c = composited
        val splitLayer = layers.getOrNull(split)
        if (!compositeDirty && c != null && compositedSplit == split && compositedSplitLayer === splitLayer) return c
        val out = compositeLayers(if (split < 0) layers else layers.subList(0, split), withBackground = true)
        composited = out
        compositedSplit = split
        compositedSplitLayer = splitLayer
        compositeDirty = false
        return out
    }

    /**
     * Indeks layer terbawah yang digambar langsung di layar saat di-zoom lebih dari [SHARP_MIN_SCALE]: layer vektor
     * (maks [SHARP_MAX_LAYERS]) digambar tajam di resolusi layar, layer biasa di antaranya digambar dengan blend-nya.
     * Foto dan teks digambar tajam langsung di layar, jadi tidak dihitung dalam batas itu.
     * Hanya blend normal/multiply/screen tanpa mask/clipping yang bisa digambar langsung; layer di bawah batas itu
     * masuk komposit seperti biasa. -1 = tidak ada layer vektor yang bisa digambar tajam.
     * Di bawah zoom itu layernya hanya dipisah kalau ada [finePaper] yang bisa menggantikan kertasnya.
     */
    private fun sharpSplit(docToScreen: FloatArray): Int {
        if (patternPreview || grayscale || proof) return -1
        val zoom = SharpZoom.scale(docToScreen)
        val detailed = boundless || zoom >= SHARP_MIN_SCALE
        val fine = finePaper?.let { zoom >= it.from } == true
        val moves = !detailed && layers.any { it.type == LayerType.OBJECT && effectiveVisible(it) && moving(it) }
        if (!detailed && !fine && !moves) return -1
        var split = if (boundless) layers.size else -1
        var vectors = 0
        for (i in layers.indices.reversed()) {
            val l = layers[i]
            if (!effectiveVisible(l) || effectiveOpacity(l) <= 0.001f) continue
            if (floats.any { it.layer === l && it.tex != null } || l === filterLayer || l === directLayer) break
            if (!l.type.listed && erasing?.any { it.layer === l } == true) break
            if (!SharpZoom.screenBlendable(l.type, l.blend, l.clip, l.mask != null && l.maskEnabled)) break
            if (l.type == LayerType.VECTOR) {
                if (detailed && !boundless && vectors == SHARP_MAX_LAYERS) break
                vectors++
                split = i
            } else if (l.type == LayerType.OBJECT && (boundless || l.strokes.isNotEmpty())) split = i
        }
        if (detailed || fine && onlyPaper(split)) return split
        return if (moves && split >= 0) (split until layers.size).firstOrNull { layers[it].type == LayerType.OBJECT && moving(layers[it]) } ?: -1 else -1
    }

    private fun moving(l: Layer) = l.strokes.any { s -> s.obj?.let(objects::moves) == true }

    private fun intersects(b: FloatArray, r: FloatArray) = SharpZoom.intersects(b, r)

    /**
     * Siapkan gambar [strokes] di [det] seukuran layar untuk tampilan [mvp], jadi garis tetap tajam berapa pun zoom-nya. Yang sudah
     * tergambar dipakai lagi: goresan baru digambar susulan, yang berubah hanya di tempatnya, dan saat digeser hanya pinggir yang
     * baru terlihat. Kalau zoomnya berganti di halaman yang padat, gambar barunya dicicil beberapa bingkai supaya gerakannya tetap
     * lancar. Yang sedang diangkat [without] dilewati. [whole] = selesaikan sekarang juga.
     *
     * False = gambarnya belum pas untuk [mvp]; sementara itu pakai gambar terakhirnya ([drawDetail]) atau gambar layer biasa.
     */
    private fun refresh(det: Detail, strokes: List<VectorStroke>, mvp: FloatArray, w: Int, h: Int, without: FloatPart? = null, whole: Boolean = false, patient: Boolean = false): Boolean {
        if (det.w != w || det.h != h || det.look != inkLook) { det.release(); det.w = w; det.h = h; det.look = inkLook; det.ready = false }
        val lifts = without != null
        if (det.epoch != vectorEpoch || det.asked != strokes.size || det.lifted !== without) {
            val now = if (lifts) strokes.filterNot { without.lifts(it) } else ArrayList(strokes)
            val change = InkChanges.between(det.drawn, now)
            det.drawn = now
            det.epoch = vectorEpoch; det.asked = strokes.size; det.lifted = without
            if (change != null) {
                if (change.from >= 0) { if (det.ready) paint(det, det.mvp, now, null, change.from) } else {
                    det.dropNext()
                    if (det.ready) InkClip.boundsOf(change.touched)?.let { box -> redrawBox(det, box) }
                }
            }
        }
        if (det.ready) {
            val by = ViewShift.between(det.mvp, mvp, w, h)
            if (by != null && abs(by[0]) < w && abs(by[1]) < h) {
                if (by[0] != 0 || by[1] != 0) shift(det, by[0], by[1])
                det.dropNext()
                return true
            }
        }
        if (whole || !patient && (!det.ready || weigh(det.drawn, mvp) <= budget())) {
            det.dropNext()
            paintAll(det, mvp)
            return true
        }
        return advance(det, mvp)
    }

    /** Beban gambar satu bingkai (kira-kira stamp) supaya layarnya tetap lancar di perangkat ini; diukur, lihat [paint]. */
    private fun budget() = (stampsPerMs * FRAME_SHARE_MS).coerceIn(LEAST_BUDGET, MOST_BUDGET)

    private var stampsPerMs = 2000f
    private var measuredAt = 0L

    /** Kira-kira beban menggambar goresan yang terlihat di [mvp], sama satuannya dengan [budget]. */
    private fun weigh(strokes: List<VectorStroke>, mvp: FloatArray): Float {
        if (!SharpZoom.visibleRect(mvp, visRect)) return 0f
        val most = MOST_BUDGET * 2; var sum = 0f
        for (s in strokes) if (s.bounds(tmp) && intersects(tmp, visRect)) { sum += weight(s); if (sum > most) break }
        return sum
    }

    private fun weight(s: VectorStroke) = shapes.guess(s) * if (s.brush.opacity < 1f) 2f else 1f

    /** Gambar ulang semua yang terlihat di [mvp]. */
    private fun paintAll(det: Detail, mvp: FloatArray) {
        det.view(mvp)
        det.ready = true
        if (!det.blank) det.gl?.clear()
        det.blank = true
        paint(det, mvp, det.drawn, null, 0)
    }

    /** Kanvas [det]; dibuat saat pertama ada isinya, supaya layer kosong tidak memakan memori. */
    private fun canvasOf(det: Detail): GlLayer = det.gl?.also { if (det.blank) it.clear() } ?: takeSpare(det.w, det.h).also { it.clear(); det.gl = it }

    /** Gambar [strokes] mulai indeks [from] ke [det]; [part] (kotak piksel) = hanya di situ, setelah dikosongkan. */
    private fun paint(det: Detail, mvp: FloatArray, strokes: List<VectorStroke>, part: IntArray?, from: Int) {
        val seen = FloatArray(4)
        if (part == null) { if (!SharpZoom.visibleRect(mvp, seen)) return } else SharpZoom.docBox(mvp, part, det.w, det.h, seen)
        val list = ArrayList<VectorStroke>()
        for (i in from until strokes.size) { val s = strokes[i]; if (s.bounds(tmp) && intersects(tmp, seen)) list.add(s) }
        if (list.isEmpty() && det.blank) return
        val gl = canvasOf(det)
        det.blank = false
        gl.bind()
        if (part != null) {
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glScissor(part[0], part[1], part[2], part[3])
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            clipped = true
        }
        val load = list.fold(0f) { a, s -> a + weight(s) }
        measured(load) { drawInk(list, 0, list.size, gl, mvp, seen) }
        if (part != null) { clipped = false; GLES20.glDisable(GLES20.GL_SCISSOR_TEST) }
    }

    /** Sesekali ukur seberapa cepat perangkat ini menggambar; menunggu GPU selesai, jadi tidak setiap kali. */
    private fun measured(load: Float, draw: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        if (load < LEAST_BUDGET || now - measuredAt < MEASURE_MS) { draw(); return }
        measuredAt = now
        GLES20.glFinish()
        val began = System.nanoTime()
        draw()
        GLES20.glFinish()
        stampsPerMs = (load / max(0.05f, (System.nanoTime() - began) / 1e6f)).coerceIn(1f, 1e6f)
    }

    /** Gambar [strokes] berurutan ke [target] yang sudah terikat; yang kuasnya sejenis digabung dalam satu perintah. */
    private fun drawInk(strokes: List<VectorStroke>, from: Int, to: Int, target: GlLayer, mvp: FloatArray, clip: FloatArray?) {
        val level = StampCache.levelOf(hypot(mvp[0] * target.width, mvp[1] * target.height) / 2f)
        var i = from
        while (i < to) {
            val first = strokes[i]
            if (first.obj == null && !first.erase && first.brush.opacity < 1f) { i = drawSheers(strokes, i, to, target, mvp, clip, level); continue }
            if (first.obj != null || first.erase) { drawVector(first, target, mvp, clip, level); i++; continue }
            GlUtil.normalBlend()
            stamp.begin(mvp, first.brush, clip = clip, useSelection = false)
            while (i < to) {
                val s = strokes[i]
                if (s.obj != null || s.erase || !s.brush.drawsLike(first.brush)) break
                stamp.put(shapes.of(s, level)); i++
            }
            stamp.end()
        }
        GlUtil.normalBlend()
    }

    /**
     * Gambar goresan tembus pandang mulai [at] sekaligus dengan berikutnya yang kuasnya sama dan tidak bersentuhan: berganti
     * sasaran gambar untuk tiap goresan jauh lebih mahal daripada menggambarnya. Hasil: indeks goresan sesudahnya.
     */
    private fun drawSheers(strokes: List<VectorStroke>, at: Int, to: Int, target: GlLayer, mvp: FloatArray, clip: FloatArray?, level: Int): Int {
        val first = strokes[at]; var end = at + 1
        val box = FloatArray(4)
        if (!first.bounds(box)) return end
        val boxes = arrayListOf(box)
        while (end < to) {
            val s = strokes[end]
            if (s.obj != null || s.erase || !s.brush.drawsLike(first.brush)) break
            val b = FloatArray(4)
            if (!s.bounds(b) || boxes.any { intersects(it, b) }) break
            boxes.add(b); end++
        }
        if (end == at + 1) { drawVector(first, target, mvp, clip, level); return end }
        val group = StampList()
        for (i in at until end) group.addAll(shapes.of(strokes[i], level))
        val over = sheer(target, group, first.brush, mvp, clip)
        target.bind(); GlUtil.normalBlend()
        if (over != null) lay(over, first.brush.opacity)
        return end
    }

    /** Gambar ulang hanya [box] (dokumen) di [det]. */
    private fun redrawBox(det: Detail, box: FloatArray) {
        val b = SharpZoom.pixelBox(box, det.mvp, det.w, det.h)
        val x0 = max(0, b[0] - 1); val y0 = max(0, b[1] - 1); val x1 = min(det.w, b[0] + b[2] + 1); val y1 = min(det.h, b[1] + b[3] + 1)
        if (x1 > x0 && y1 > y0) paint(det, det.mvp, det.drawn, intArrayOf(x0, y0, x1 - x0, y1 - y0), 0)
    }

    /** Geser isi [det] sejauh piksel utuh, lalu gambar pinggir yang baru terlihat. */
    private fun shift(det: Detail, dx: Int, dy: Int) {
        if (!det.blank) {
            val old = det.gl!!
            val to = takeSpare(det.w, det.h)
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            old.bind()
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, to.texture)
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, max(dx, 0), max(dy, 0), max(-dx, 0), max(-dy, 0), det.w - abs(dx), det.h - abs(dy))
            det.gl = to
            giveSpare(old)
        }
        det.move(dx, dy)
        for (part in ViewShift.revealed(dx, dy, det.w, det.h)) paint(det, det.mvp, det.drawn, part, 0)
    }

    /** Lanjutkan gambar untuk tampilan baru sebanyak satu bingkai. True = sudah selesai dan pas untuk [mvp]. */
    private fun advance(det: Detail, mvp: FloatArray): Boolean {
        val still = det.wanted.contentEquals(mvp)
        System.arraycopy(mvp, 0, det.wanted, 0, 16)
        // Gambar yang sedang dicicil untuk zoom lama tidak perlu diselesaikan kalau jarinya sudah berhenti.
        if (det.next != null && still && ViewShift.between(det.nextMvp, mvp, det.w, det.h) == null) det.dropNext()
        val gl = det.next ?: takeSpare(det.w, det.h).also { it.clear(); det.next = it; det.nextAt = 0; System.arraycopy(mvp, 0, det.nextMvp, 0, 16) }
        val seen = FloatArray(4)
        val list = ArrayList<VectorStroke>()
        val most = budget(); var load = 0f
        if (SharpZoom.visibleRect(det.nextMvp, seen)) while (det.nextAt < det.drawn.size && load < most) {
            val s = det.drawn[det.nextAt++]
            if (s.bounds(tmp) && intersects(tmp, seen)) { list.add(s); load += weight(s) }
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        gl.bind()
        measured(load) { drawInk(list, 0, list.size, gl, det.nextMvp, seen) }
        if (det.nextAt < det.drawn.size) { redraw(0L); return false }
        det.gl?.let(::giveSpare)
        det.gl = gl; det.next = null; det.blank = false; det.ready = true
        det.view(det.nextMvp)
        val by = ViewShift.between(det.mvp, mvp, det.w, det.h)
        if (by != null && abs(by[0]) < det.w && abs(by[1]) < det.h) { if (by[0] != 0 || by[1] != 0) shift(det, by[0], by[1]); return true }
        redraw(0L)
        return false
    }

    /** Kanvas seukuran layar yang sedang tidak dipakai [Detail] mana pun; isinya bekas. */
    private val spares = ArrayList<GlLayer>()

    private fun takeSpare(w: Int, h: Int): GlLayer {
        val i = spares.indexOfFirst { it.width == w && it.height == h }
        return if (i >= 0) spares.removeAt(i) else GlLayer(w, h)
    }

    private fun giveSpare(gl: GlLayer) { spares.add(gl); while (spares.size > MAX_SPARES) spares.removeAt(0).release() }

    private fun ensureAcc() {
        if (accA == null) accA = GlLayer(docW, docH)
        if (accB == null) accB = GlLayer(docW, docH)
    }

    private fun groupOf(l: Layer) = l.group?.let { groups[it] }

    private fun effectiveVisible(l: Layer) = l.visible && (groupOf(l)?.visible ?: true)

    private fun effectiveOpacity(l: Layer) = l.opacity * (groupOf(l)?.opacity ?: 1f)

    private fun layerTex(l: Layer): Int =
        floats.firstOrNull { it.layer === l }?.tex?.preview?.texture ?: l.gl.texture

    /** Layer dasar clipping: layer non-clip terdekat di bawah [index]. */
    private fun clipBase(list: List<Layer>, index: Int): Layer? {
        var i = index - 1
        while (i >= 0) { if (!list[i].clip) return list[i]; i-- }
        return null
    }

    /** Komposit [list] (bawah -> atas) ke salah satu buffer akumulasi dan kembalikan buffer itu. */
    private fun compositeLayers(list: List<Layer>, withBackground: Boolean): GlLayer {
        ensureAcc()
        var dst = accA!!
        var other = accB!!
        dst.bind()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        if (withBackground) {
            val a = a(background)
            GLES20.glClearColor(r(background) * a, gg(background) * a, b(background) * a, a)
        } else {
            GLES20.glClearColor(0f, 0f, 0f, 0f)
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val w = docW.toFloat(); val h = docH.toFloat()
        for ((i, layer) in list.withIndex()) {
            if (!effectiveVisible(layer)) continue
            val opacity = effectiveOpacity(layer)
            if (opacity <= 0.001f) continue
            val mask = layer.mask?.takeIf { layer.maskEnabled }
            if (layer.type == LayerType.ADJUST) {
                val adj = layer.adjust ?: continue
                other.bind()
                GLES20.glDisable(GLES20.GL_BLEND)
                filterShader.use(canvasMvp).tex("u_src", 0, dst.texture).tex("u_orig", 1, dst.texture)
                    .tex("u_mask", 2, mask?.texture ?: whiteTex)
                    .f("u_mask_layer", if (mask != null) 1f else 0f).f("u_amount", opacity)
                    .f("u_type", adj.type.id.toFloat())
                val p = adj.arr()
                filterShader.f4("u_p", p[0], p[1], p[2], p[3]).f2("u_dir", 1f / docW, 1f / docH)
                filterShader.drawDoc(docW, docH)
                val t = dst; dst = other; other = t
                continue
            }
            val base = if (layer.clip) clipBase(list, i) else null
            if (layer.clip && base != null && !effectiveVisible(base)) continue
            if (layer.blend == BlendMode.NORMAL && base == null && mask == null) {
                dst.bind()
                GlUtil.normalBlend()
                texture.drawRect(layerTex(layer), canvasMvp, 0f, 0f, w, h, opacity, flipV = true)
            } else {
                other.bind()
                GLES20.glDisable(GLES20.GL_BLEND)
                compositeShader.use(canvasMvp).tex("u_src", 0, layerTex(layer)).tex("u_dst", 1, dst.texture)
                    .tex("u_clip", 2, base?.let { layerTex(it) } ?: whiteTex)
                    .tex("u_mask", 3, mask?.texture ?: whiteTex)
                    .f("u_opacity", opacity).f("u_clip_opacity", base?.let { effectiveOpacity(it) } ?: 1f)
                    .f("u_use_clip", if (base != null) 1f else 0f).f("u_use_mask", if (mask != null) 1f else 0f)
                    .f("u_mode", layer.blend.ordinal.toFloat())
                compositeShader.drawDoc(docW, docH)
                val t = dst; dst = other; other = t
            }
        }
        GlUtil.normalBlend()
        return dst
    }

    private fun placementCorners(img: GlImage): FloatArray {
        val m = placeMatrix
        val out = FloatArray(8)
        val pts = floatArrayOf(0f, 0f, img.width.toFloat(), 0f, img.width.toFloat(), img.height.toFloat(), 0f, img.height.toFloat())
        for (i in 0 until 4) {
            val x = pts[i * 2]; val y = pts[i * 2 + 1]
            out[i * 2] = m[0] * x + m[1] * y + m[2]
            out[i * 2 + 1] = m[3] * x + m[4] * y + m[5]
        }
        return out
    }

    /** Salin tekstur layer-convention seukuran dokumen ke [dst] tanpa blending. */
    private fun copyInto(srcTex: Int, dst: GlLayer) {
        dst.bind()
        GLES20.glDisable(GLES20.GL_BLEND)
        texture.drawRect(srcTex, canvasMvp, 0f, 0f, docW.toFloat(), docH.toFloat(), 1f, flipV = true)
        GlUtil.normalBlend()
    }

    // ================================================================ perintah

    /** True bila ada perubahan yang perlu dikirim ke UI (bukan update per gerakan pen). */
    private fun processCommands(): Boolean {
        var changed = false
        while (true) {
            val cmd = commands.poll() ?: break
            val quiet = cmd is Command.DirectStamps || cmd is Command.EraseMove || cmd is Command.PlaceUpdate || cmd is Command.Sample ||
                cmd is Command.TransformUpdate || cmd is Command.FilterUpdate || cmd is Command.Snapshot ||
                cmd is Command.ReadPixels || cmd is Command.LoadTip || cmd is Command.CopySelection || cmd is Command.SelectionBox || cmd is Command.PickAt ||
                cmd is Command.SideImage || cmd is Command.SideDrop || cmd is Command.Mark || cmd is Command.Unpark || cmd is Command.SharpPaper
            if (!quiet) changed = true
            when (cmd) {
                is Command.SideImage -> { sides.put(cmd.id, SideTex(image = GlImage(cmd.bitmap)))?.release(); cmd.bitmap.recycle(); continue }
                is Command.SideDrop -> { cmd.ids.forEach { sides.remove(it)?.release() }; continue }
                is Command.Unpark -> { parked.remove(cmd.id)?.let { p -> p.undo.clearAll(); p.layers.forEach { it.release() } }; continue }
                is Command.Mark -> { marks.add(cmd.callback); continue }
                is Command.SharpPaper -> { putFinePaper(cmd); continue }
                else -> Unit
            }
            if (docW == 0 && cmd !is Command.Open && cmd !is Command.LoadTip) continue
            if (cmd !is Command.Sample && cmd !is Command.Snapshot && cmd !is Command.ReadPixels && cmd !is Command.CopySelection && cmd !is Command.SelectionBox && cmd !is Command.PickAt &&
                cmd !is Command.Save && cmd !is Command.SaveFailed && cmd !is Command.Export && cmd !is Command.LoadTip) compositeDirty = true
            try { run(cmd) } catch (e: GpuFailure) {
                Log.w("DrawPaintGl", "GPU gagal: ${cmd.javaClass.simpleName}", e)
                gpuTrouble()
            }
        }
        tellChanges()
        publishPicks()
        return changed
    }

    private fun tellChanges() {
        val count = revision - toldRevision
        if (count <= 0) return
        toldRevision = revision
        pageId?.let { pageChanged(it, count) }
    }

    private fun run(cmd: Command) {
        when (cmd) {
            is Command.Open -> {
                tellChanges()
                pageId = cmd.id
                cmd.keep?.let(::keepAsSide)
                close(cmd.keep.takeIf { cmd.park })
                if (cmd.data != null) open(cmd.data) else cmd.id?.let(parked::remove)?.let(::openAgain)
                cmd.id?.let { sides.remove(it)?.release() }
                epoch = cmd.epoch
            }
            is Command.SideImage, is Command.SideDrop, is Command.Mark, is Command.Unpark, is Command.SharpPaper -> Unit
            is Command.Commit -> commitStroke(cmd.stroke, cmd.record)
            is Command.VectorAdd -> find(cmd.layerId)?.let { l -> cmd.callback(InkChange(l.id, l.name, emptyList(), cmd.strokes)); vectorAdd(l.id, cmd.strokes) }
            is Command.VectorReplace -> vectorReplace(cmd.layers, cmd.callback)
            is Command.VectorTakeBack -> vectorTakeBack(cmd.layerId, cmd.key, cmd.callback)
            is Command.ObjectsAdd -> objectsAdd(cmd)
            is Command.ObjectReplace -> objectReplace(cmd)
            is Command.ObjectsEdit -> objectsEdit(cmd)
            is Command.ObjectsOrder -> objectsOrder(cmd.to)
            is Command.Sketch -> showSketch(cmd.items)
            is Command.SketchCommit -> sketchCommit(cmd.items, cmd.move)
            is Command.Pick -> {
                picked = cmd.seeds.mapNotNull { (id, seeds) -> find(id)?.let { l -> id to l.strokes.filterTo(HashSet()) { it.seed in seeds } } }.toMap()
                publishPicks()
            }
            is Command.Conceal -> {
                if (cmd.layerId == null) { wordless?.obj?.let(objects::drop); wordless = null; wordlessOf = null } else {
                    concealWords = cmd.words
                    if (concealCell != cmd.cell) {
                        concealCell = cmd.cell
                        wordless?.obj?.let(objects::drop); wordless = null; wordlessOf = null
                        concealed?.let { redrawThings(listOf(it)) }
                    }
                }
                conceal(cmd.layerId?.let { it to cmd.seed })
            }
            Command.ObjectsReady -> {
                objects.fonts++
                layers.forEach { l -> if (l.type == LayerType.OBJECT && l.strokes.isNotEmpty()) { repaint(l); touched.add(l.id) } }
            }
            is Command.RemoteRemove -> remoteRemove(cmd.layerId, cmd.keys)
            is Command.Patch -> {
                var ok = false
                try { ok = patch(cmd) } finally { cmd.done(ok) }
                if (ok) revision++
            }
            is Command.EraseBegin -> eraseBegin(cmd.layerIds, cmd.partial)
            is Command.EraseMove -> eraseMove(cmd)
            is Command.EraseEnd -> eraseEnd(cmd.keep, cmd.callback)
            is Command.VectorEditAt -> cmd.callback(vectorEditAt(cmd))
            is Command.VectorRestyle -> cmd.callback(vectorRestyle(cmd))
            is Command.PickedInk -> cmd.callback(layers.filter { it.type == LayerType.VECTOR }.associate { l ->
                val set = pickedIn(l)
                l.id to l.strokes.filter { it in set }
            })
            is Command.DirectBegin -> {
                directLayer = find(cmd.layerId)
                directKind = cmd.kind
                directMask = editMask && directLayer?.mask != null
                directBefore.clear()
                directStamp = editClock
                dabHasPrev = false
            }
            is Command.DirectStamps -> directStamps(cmd)
            Command.DirectEnd -> {
                val l = directLayer
                if (l != null && directBefore.isNotEmpty()) {
                    undo.push(PixelEdit(l.id, directBefore.values.toList(), directMask).also { it.stamp = directStamp })
                    revision++
                }
                directLayer = null
                directBefore.clear()
            }
            Command.DirectCancel -> {
                directLayer?.let { l ->
                    (if (directMask) l.mask else l.gl)?.let { gl ->
                        directBefore.values.forEach { restore(gl, it) }
                        markDirty(l, directBefore.keys, directMask)
                    }
                }
                directLayer = null
                directBefore.clear()
            }
            is Command.Undo -> undo.popUndo()?.let { e -> travel(e, cmd.callback) { undo.pushRedo(undoEdit(e)) } }
            is Command.Redo -> undo.popRedo()?.let { e -> travel(e, cmd.callback) { undo.pushUndoFromRedo(redoEdit(e)) } }
            is Command.AddLayer -> addLayer(cmd.name, cmd.type, cmd.adjust)
            is Command.DeleteLayers -> deleteLayers(cmd.ids)
            is Command.DuplicateLayer -> duplicateLayer(cmd.id)
            is Command.MoveLayers -> moveLayers(cmd.ids, cmd.delta)
            is Command.ArrangeLayers -> rearrange { arrange(cmd.order) }
            is Command.SetActive -> find(cmd.id)?.let {
                activeId = cmd.id
                if (it.mask == null) editMask = false
            }
            is Command.PaintLayer -> paintLayer(cmd.name, cmd.below)
            is Command.SetMaskEdit -> editMask = cmd.on && active()?.mask != null
            is Command.SetLayerProps -> find(cmd.id)?.let { l ->
                cmd.name?.let { l.name = it }
                cmd.visible?.let { l.visible = it }
                cmd.opacity?.let { l.opacity = it.coerceIn(0f, 1f) }
                cmd.locked?.let { l.locked = it }
                cmd.blend?.let { l.blend = it }
                cmd.clip?.let { l.clip = it }
                cmd.alphaLock?.let { l.alphaLock = it }
                cmd.maskEnabled?.let { l.maskEnabled = it }
                cmd.adjust?.let { l.adjust = it }
                revision++
            }
            is Command.ClearLayers -> clearLayers(cmd.ids)
            is Command.AddMask -> addMask(cmd.id, cmd.fromSelection)
            is Command.RemoveMask -> removeMask(cmd.id, cmd.apply)
            is Command.GroupLayers -> groupLayers(cmd.ids, cmd.name)
            is Command.Ungroup -> rearrange { layers.forEach { if (it.group == cmd.groupId) it.group = null } }
            is Command.SetGroupProps -> groups[cmd.groupId]?.let { g ->
                groups[g.id] = g.copy(
                    name = cmd.name ?: g.name, visible = cmd.visible ?: g.visible,
                    opacity = cmd.opacity?.coerceIn(0f, 1f) ?: g.opacity, collapsed = cmd.collapsed ?: g.collapsed,
                )
            }
            is Command.MergeDown -> mergeDown(cmd.id)
            is Command.MergeLayers -> mergeLayers(cmd.ids.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }, null)
            Command.Flatten -> mergeLayers(layers.toList(), tr("Gabungan"))
            is Command.PlaceBegin -> {
                placeImage?.release()
                placeImage = GlImage(cmd.bitmap)
                cmd.bitmap.recycle()
                placeMatrix = cmd.matrix
                placeOpacity = 1f
            }
            is Command.PlaceUpdate -> { placeMatrix = cmd.matrix; placeOpacity = cmd.opacity }
            is Command.PlaceCommit -> placeCommit(cmd)
            Command.PlaceCancel -> { placeImage?.release(); placeImage = null }
            is Command.TransformBegin -> transformBegin(cmd)
            is Command.TransformUpdate -> { floatMesh = cmd.mesh; floatDirty = true; if (trailing) showSketch(cmd.trail) }
            is Command.TransformCommit -> transformCommit(cmd)
            is Command.CopySelection -> copySelection(cmd)
            is Command.SelectionBox -> cmd.callback(selectionBox(cmd.layerIds))
            is Command.PickAt -> cmd.callback(pickAt(cmd))
            is Command.LayerAt -> cmd.callback(layers.asReversed().firstOrNull {
                it.type != LayerType.ADJUST && it.name !in cmd.skip && effectiveVisible(it) && inkedAt(it, cmd.x, cmd.y, cmd.reach)
            }?.id)
            is Command.CopyObject -> copyObject(cmd)
            is Command.PasteBegin -> pasteBegin(cmd)
            Command.TransformCancel -> releaseFloat()
            is Command.FilterBegin -> filterBegin(cmd.layerId)
            is Command.FilterUpdate -> filterUpdate(cmd.type, cmd.p)
            Command.FilterCommit -> filterEnd(commit = true)
            Command.FilterCancel -> filterEnd(commit = false)
            is Command.Fill -> fill(cmd)
            is Command.Gradient -> gradient(cmd.layerId, cmd.g)
            is Command.SetSelection -> setSelection(cmd)
            is Command.ReadPixels -> readPixels(cmd)
            is Command.Resize -> resize(cmd.width, cmd.height, cmd.matrix)
            is Command.Paper -> changePaper(cmd)
            is Command.Extend -> extend(cmd)
            is Command.LoadTip -> {
                val old = stamp.tips[cmd.id] ?: 0
                stamp.tips[cmd.id] = GlUtil.alphaTexture(cmd.alpha, cmd.w, cmd.h, old)
            }
            is Command.Save -> cmd.callback(runCatching { complete { save(cmd.force) } })
            is Command.SaveFailed -> saveFailed(cmd.data)
            is Command.Export -> cmd.callback(runCatching { complete { export(cmd.transparent) } }.getOrNull())
            is Command.Sample -> cmd.callback(sample(cmd.x, cmd.y))
            is Command.Snapshot -> cmd.callback(complete { if (boundless) boardImage(cmd.part ?: boardFrame(), cmd.maxSide) else readTexture(ensureComposite().texture, cmd.maxSide) })
        }
    }

    private fun publishPicks() {
        val p = picked
        if (p.isNullOrEmpty()) { if (_picks.value.objects.isNotEmpty() || _picks.value.strokes > 0) _picks.value = Picks(); return }
        val things = p.flatMap { (id, set) -> set.filter { it.obj != null }.map { id to it } }
        val strokes = p.values.sumOf { set -> set.count { it.obj == null } }
        val now = _picks.value
        if (now.strokes != strokes || now.objects != things) _picks.value = Picks(things, strokes)
    }

    private fun find(id: String?): Layer? = layers.firstOrNull { it.id == id }
    private fun active(): Layer? = find(activeId)

    private fun newLayerName(prefix: String = "Layer"): String {
        val used = layers.mapNotNull { it.name.removePrefix("$prefix ").toIntOrNull() }
        return "$prefix ${(used.maxOrNull() ?: 0) + 1}"
    }

    private fun newGl(type: LayerType) = if (type == LayerType.ADJUST) GlLayer(1, 1) else GlLayer(docW, docH)

    /** Halaman yang ditinggalkan tetap terlihat di tempatnya, persis seperti saat terakhir ditulisi. */
    private fun keepAsSide(id: String) {
        if (docW == 0) return
        val all = compositeLayers(layers, withBackground = true)
        val copy = GlLayer(docW, docH)
        copyInto(all.texture, copy)
        sides.put(id, SideTex(layer = copy))?.release()
    }

    private fun putFinePaper(cmd: Command.SharpPaper) {
        finePaper?.image?.release(); finePaper = null
        val b = cmd.bitmap ?: return
        if (cmd.epoch == epoch && cmd.paper == paperVersion && docW > 0) {
            GlUtil.checkError("sebelum kertas tajam")
            val image = GlImage(b)
            // Memori GPU tidak cukup: halamannya tetap tampil dari gambar biasa.
            if (GLES20.glGetError() == GLES20.GL_NO_ERROR) finePaper = FinePaper(image, cmd.box, cmd.scale, cmd.from) else image.release()
        }
        b.recycle()
    }

    /** Lepas dokumen yang sedang terbuka, atau simpan di memori sebagai halaman [park]. */
    private fun close(park: String?) {
        finePaper?.image?.release(); finePaper = null
        placeImage?.release(); placeImage = null
        releaseFloat()
        erasing = null
        filterBackup?.release(); filterBackup = null; filterLayer = null
        filterTmp?.release(); filterTmp = null
        if (park != null && docW > 0) {
            undo.trim(PARKED_UNDO_BYTES)
            parked[park] = Parked(docW, docH, background, layers.toList(), groups.toMap(), activeId, undo, remoteLog.toList(), savedHead, maxLayers)
            undo = newUndo()
        } else {
            undo.clearAll()
            layers.forEach { it.release() }
        }
        remoteLog.clear()
        layers.clear()
        objects.clear()
        concealed = null; sketch = emptyList(); trailing = false
        groups.clear()
        thumbs.clear()
        accA?.release(); accA = null
        accB?.release(); accB = null
        composited = null
        compositedSplit = -1
        compositedSplitLayer = null
        (details.values + floatDetails.values + far.values).forEach { it.release() }
        details.clear(); floatDetails.clear(); far.clear()
        spares.forEach { it.release() }
        spares.clear(); shapes.clear()
        vectorEpoch++
        scratches.forEach { it.release() }
        scratches.clear()
        editMask = false
        resized = false
    }

    private fun paper(w: Int, h: Int, color: Int) {
        docW = w; docH = h
        paperColor(color)
        Matrix.orthoM(canvasMvp, 0, 0f, docW.toFloat(), docH.toFloat(), 0f, -1f, 1f)
        setDocSize()
        setSelection(Command.SetSelection(null, 0, 0))
        compositeDirty = true
    }

    private fun paperColor(color: Int) {
        background = color
        GlUtil.deleteTexture(bgTex)
        bgTex = GlUtil.solidTexture(background)
        compositeDirty = true
    }

    /** Naik tiap kali kertas atau ukuran halaman berganti; kertas tajam yang digambar untuk versi lain tidak dipakai. */
    private var paperVersion = 0

    private fun paperChanged() {
        paperVersion++
        finePaper?.image?.release(); finePaper = null
    }

    private fun changePaper(cmd: Command.Paper) {
        val edits = ArrayList<Edit>()
        val old = layers.firstOrNull { it.name == cmd.layer && it.type == LayerType.RASTER }
        if (old != null) {
            edits.add(PixelEdit(old.id, allTiles(docW, docH).map { snap(old.gl, it) }))
            paintPaper(old, cmd.pattern)
        } else if (cmd.pattern != null) {
            val l = Layer(UUID.randomUUID().toString(), cmd.layer, newGl(LayerType.RASTER)).also { it.locked = true }
            insertLayer(l, 0)
            paintPaper(l, cmd.pattern)
            edits.add(LayerAddEdit(l, 0))
        }
        cmd.pattern?.recycle()
        cmd.ink?.let { ink -> layers.filter { cmd.inky(it.name, it.type) }.mapNotNullTo(edits) { flipInk(it, ink) } }
        // Kepekatan yang diatur sendiri tetap dipakai selama kertasnya tidak berganti gelap-terang.
        val looks = layers.mapNotNull { l -> cmd.looks[l.name]?.takeIf { it.blend != l.blend }?.let { l.id to it } }.toMap()
        edits.add(swapPaper(PaperEdit(cmd.color, looks)))
        undo.push(CompoundEdit(edits))
        paperChanged()
        revision++
    }

    /** Warna tulisan [layer] disesuaikan dengan kertas barunya; null = tidak ada yang perlu diganti. */
    private fun flipInk(layer: Layer, ink: InkFlip): Edit? {
        if (layer.type.listed) {
            val next = layer.strokes.map(ink::stroke)
            if (next.indices.all { next[it] === layer.strokes[it] }) return null
            val before = VectorEdit(layer.id, ArrayList(layer.strokes))
            layer.strokes.clear(); layer.strokes.addAll(next)
            rasterize(layer)
            return before
        }
        val before = allTiles(docW, docH).mapNotNull { key ->
            val old = snap(layer.gl, key)
            val px = ByteArray(old.data.capacity()).also { old.data.rewind(); old.data.get(it); old.data.rewind() }
            if (!ink.pixels(px)) return@mapNotNull null
            val r = TileRect(docW, docH, tileX(key), tileY(key))
            layer.gl.write(r.x, r.glY, r.w, r.h, GlUtil.byteBuffer(px.size).put(px))
            old
        }
        if (before.isEmpty()) return null
        markDirty(layer, before.map { it.key }, false)
        return PixelEdit(layer.id, before)
    }

    /** Isi layer kertas diganti [pattern]; null = kosong. */
    private fun paintPaper(layer: Layer, pattern: Bitmap?) {
        layer.gl.clear()
        if (pattern != null) {
            val image = GlImage(pattern)
            layer.gl.bind()
            GLES20.glDisable(GLES20.GL_BLEND)
            texture.drawRect(image.texture, canvasMvp, 0f, 0f, docW.toFloat(), docH.toFloat(), 1f, flipV = false)
            GlUtil.normalBlend()
            image.release()
        }
        markDirty(layer, allTiles(docW, docH), false)
        layer.painted = false
    }

    private fun swapPaper(e: PaperEdit): PaperEdit {
        val now = PaperEdit(background, e.looks.keys.mapNotNull { id -> find(id)?.let { id to LayerLook(it.blend, it.opacity) } }.toMap())
        paperColor(e.color)
        for ((id, look) in e.looks) find(id)?.let { it.blend = look.blend; it.opacity = look.opacity; touched.add(id) }
        return now
    }

    /** [e] baru diurungkan atau diulangi. */
    private fun paperSwapped(e: Edit) {
        if (e !is CompoundEdit || e.edits.none { it is PaperEdit }) return
        paperChanged()
        // Isi layer kertasnya kembali persis seperti waktu digambar, jadi bukan lukisan.
        for (p in e.edits) if (p is PixelEdit) find(p.layerId)?.painted = false
    }

    private fun openAgain(p: Parked) {
        paper(p.w, p.h, p.background)
        groups.putAll(p.groups)
        layers.addAll(p.layers)
        undo = p.undo
        remoteLog.addAll(p.remote)
        activeId = p.active?.takeIf { find(it) != null } ?: layers.last().id
        savedHead = p.head
        maxLayers = p.maxLayers
        boundless = isBoard()
        touched.addAll(layers.map { it.id })
    }

    private fun open(data: DocumentData) {
        val meta = data.meta
        paper(min(meta.width, maxTexture), min(meta.height, maxTexture), meta.background)
        val perLayer = docW.toLong() * docH * 4
        maxLayers = (totalMemBytes / 4 / perLayer - 4).toInt().coerceIn(4, 64)

        meta.groups.forEach { groups[it.id] = it }
        for (lm in meta.layers) {
            val l = Layer(lm.id, lm.name, newGl(lm.type), lm.type)
            l.visible = lm.visible; l.opacity = lm.opacity; l.locked = lm.locked
            l.blend = lm.blend; l.clip = lm.clip; l.alphaLock = lm.alphaLock
            l.group = lm.group?.takeIf { groups.containsKey(it) }
            l.maskEnabled = lm.maskEnabled; l.adjust = lm.adjust
            if (lm.hasMask) l.mask = GlLayer(docW, docH).also { clearWhite(it) }
            data.vectors[lm.id]?.let { l.strokes.addAll(it) }
            layers.add(l)
        }
        if (layers.isEmpty()) layers.add(Layer(UUID.randomUUID().toString(), "Layer 1", GlLayer(docW, docH)))
        for (t in data.tiles) {
            val l = find(t.layerId) ?: continue
            val target = if (t.mask) l.mask ?: continue else l.gl
            if ((l.type == LayerType.ADJUST || l.type == LayerType.OBJECT) && !t.mask) continue
            val px = t.pixels ?: continue
            val r = TileRect(docW, docH, t.tx, t.ty)
            if (px.size != r.w * r.h * 4) continue
            val buf = GlUtil.byteBuffer(px.size).put(px)
            target.write(r.x, r.glY, r.w, r.h, buf)
        }
        // Layer vektor digambar ulang dari goresannya (tile hasil gabung sinkron bisa berbeda dari goresan).
        // Tidak menandai perubahan, jadi membuka halaman tidak dianggap mengubahnya.
        for (l in layers) if (l.type.listed && l.strokes.isNotEmpty()) repaint(l)
        boundless = isBoard()
        activeId = find(meta.activeLayerId)?.id ?: layers.last().id
        touched.addAll(layers.map { it.id })
        compositeDirty = true
        savedHead = if (meta.layers.isEmpty()) null else head(layers)
    }

    private fun setDocSize() {
        QuadShader.docW = docW.toFloat(); QuadShader.docH = docH.toFloat()
        stamp.docW = docW.toFloat(); stamp.docH = docH.toFloat()
    }

    private fun clearWhite(gl: GlLayer) {
        gl.bind()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(1f, 1f, 1f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    // ---------------------------------------------------------------- snapshot tile

    private fun capture(gl: GlLayer, keys: Collection<Long>, into: MutableMap<Long, TileSnap>) {
        for (k in keys) if (!into.containsKey(k)) into[k] = snap(gl, k)
    }

    private fun snap(gl: GlLayer, key: Long): TileSnap {
        val r = TileRect(docW, docH, tileX(key), tileY(key))
        val buf = GlUtil.byteBuffer(r.w * r.h * 4)
        gl.read(r.x, r.glY, r.w, r.h, buf)
        return TileSnap(key, buf)
    }

    private fun restore(gl: GlLayer, s: TileSnap) {
        val r = TileRect(docW, docH, tileX(s.key), tileY(s.key))
        gl.write(r.x, r.glY, r.w, r.h, s.data)
    }

    private fun markDirty(layer: Layer, keys: Collection<Long>, mask: Boolean) {
        layer.painted = true
        // Gambar layer benda hanya salinan dari daftarnya, jadi tidak disimpan.
        if (mask) layer.dirtyMaskTiles.addAll(keys) else if (layer.type != LayerType.OBJECT) layer.dirtyTiles.addAll(keys)
        touched.add(layer.id)
    }

    /** Target piksel: mask bila sedang mengedit mask layer aktif. */
    private fun targetOf(layer: Layer): Pair<GlLayer, Boolean> {
        val m = layer.mask
        return if (editMask && layer.id == activeId && m != null) m to true else layer.gl to false
    }

    private fun alphaLockBlend() {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFuncSeparate(GLES20.GL_DST_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
    }

    // ---------------------------------------------------------------- goresan

    /** Selalu dihitung satu revisi, walau goresannya di luar halaman: sinkron sudah mengirimnya sebagai satu perubahan. */
    private fun commitStroke(stroke: Stroke, record: Boolean = true) {
        val before = revision
        drawCommitted(stroke, record)
        if (revision == before) revision++
    }

    private fun drawCommitted(stroke: Stroke, record: Boolean) {
        val layer = find(stroke.layerId) ?: return
        if (layer.type == LayerType.OBJECT) return
        if (layer.type == LayerType.VECTOR) {
            if (stroke.erase) {
                vectorErase(layer.id, stroke.points, stroke.brush.size * 0.5f)
            } else {
                val list = ArrayList<VectorStroke>()
                list.add(VectorStroke(stroke.brush, stroke.points, stroke.seed))
                stroke.mirrors.forEach { list.add(VectorStroke(stroke.brush, it, stroke.seed)) }
                vectorAdd(layer.id, list, record)
            }
            return
        }
        if (!stroke.stamps.bounds(tmp)) return
        val keys = tilesIn(tmp, docW, docH)
        if (keys.isEmpty()) return
        // Goresan kolaborator selalu ke piksel layer, bukan ke mask yang kebetulan sedang kita edit.
        val (gl, isMask) = if (record) targetOf(layer) else layer.gl to false
        val before = LinkedHashMap<Long, TileSnap>()
        if (record) capture(gl, keys, before)
        drawStroke(layer, gl, isMask, stroke)
        markDirty(layer, keys, isMask)
        if (record) {
            undo.push(PixelEdit(layer.id, before.values.toList(), isMask))
        } else {
            remoteLog.addLast(RemoteStroke(++editClock, stroke, keys.toSet()))
            while (remoteLog.size > MAX_REMOTE_LOG) remoteLog.removeFirst()
        }
        revision++
    }

    private fun drawStroke(layer: Layer, gl: GlLayer, isMask: Boolean, stroke: Stroke) {
        val color = if (isMask) 0xFFFFFFFF.toInt() else null
        val sheer = if (stroke.erase) null else sheer(gl, stroke.stamps, stroke.brush, canvasMvp, color = color, useSelection = true)
        gl.bind()
        when {
            stroke.erase -> GlUtil.eraseBlend()
            layer.alphaLock && !isMask -> alphaLockBlend()
            else -> GlUtil.normalBlend()
        }
        if (sheer != null) lay(sheer, stroke.brush.opacity)
        else stamp.draw(stroke.stamps, 0, stroke.stamps.size, canvasMvp, stroke.brush, colorOverride = color)
        GlUtil.normalBlend()
    }

    // Goresan tembus pandang ([BrushSettings.opacity] di bawah 1) digambar utuh di tekstur bantu, lalu ditimpakan sekali:
    // bagian yang saling menindih di dalam satu goresan tidak menggelap.
    private val scratches = ArrayList<GlLayer>(2)
    /** Penggambaran sedang dibatasi kotak scissor milik pemanggil. */
    private var clipped = false

    /** Tekstur bantu berisi goresan ini, atau null bila goresannya biasa. Sesudahnya: bind target, atur blend, lalu [lay]. */
    private fun sheer(
        target: GlLayer, stamps: StampList, brush: BrushSettings, mvp: FloatArray,
        clip: FloatArray? = null, color: Int? = null, useSelection: Boolean = false,
    ): GlLayer? {
        if (brush.opacity >= 1f || !stamps.bounds(tmp)) return null
        val s = scratches.firstOrNull { it.width == target.width && it.height == target.height } ?: run {
            if (scratches.size == 2) scratches.removeAt(0).release()
            GlLayer(target.width, target.height).also { scratches.add(it) }
        }
        s.bind()
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        if (!clipped) {
            val box = SharpZoom.pixelBox(tmp, mvp, target.width, target.height)
            GLES20.glScissor(box[0], box[1], box[2], box[3])
        }
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GlUtil.maxBlend()
        stamp.draw(stamps, 0, stamps.size, mvp, brush, clip = clip, colorOverride = color, useSelection = useSelection)
        GlUtil.addBlend()
        return s
    }

    private fun lay(scratch: GlLayer, opacity: Float) {
        texture.drawRect(scratch.texture, identityMvp, -1f, 1f, 1f, -1f, opacity, flipV = true)
        if (!clipped) GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    /** Setelah undo/redo [e]: gambar ulang goresan kolaborator yang tertimpa tile lama. */
    private fun replayRemote(e: Edit) {
        when (e) {
            is PixelEdit -> if (!e.mask) replayRemote(e.layerId, e.tiles.mapTo(HashSet()) { it.key }, e.stamp)
            is CompoundEdit -> e.edits.forEach { replayRemote(it) }
            else -> Unit
        }
    }

    /**
     * Goresan kolaborator di [layerId] yang datang sesudah jam [after] dan menyentuh tile [keys] digambar ulang,
     * berurutan. Bagian goresan di luar [keys] masih utuh, jadi tile di luar itu dikembalikan seperti semula.
     */
    private fun replayRemote(layerId: String, keys: Set<Long>, after: Long) {
        if (after < 0 || remoteLog.isEmpty()) return
        val layer = find(layerId) ?: return
        if (layer.type.listed || layer.type == LayerType.ADJUST) return
        val strokes = remoteLog.filter { r -> r.stamp > after && r.stroke.layerId == layerId && r.keys.any { it in keys } }
        if (strokes.isEmpty()) return
        val outside = LinkedHashMap<Long, TileSnap>()
        strokes.forEach { r -> capture(layer.gl, r.keys.filter { it !in keys }, outside) }
        strokes.forEach { r -> drawStroke(layer, layer.gl, false, r.stroke) }
        outside.values.forEach { restore(layer.gl, it) }
        markDirty(layer, keys, false)
    }

    private fun directStamps(cmd: Command.DirectStamps) {
        val layer = directLayer ?: return
        if (!cmd.stamps.bounds(tmp)) return
        val keys = tilesIn(tmp, docW, docH)
        if (keys.isEmpty()) return
        val gl = if (directMask) layer.mask ?: return else layer.gl
        capture(gl, keys, directBefore)
        when (directKind) {
            DirectKind.ERASE -> {
                gl.bind(); GlUtil.eraseBlend()
                stamp.draw(cmd.stamps, 0, cmd.stamps.size, canvasMvp, cmd.brush, colorOverride = 0xFF000000.toInt())
            }
            DirectKind.PAINT -> {
                gl.bind()
                if (layer.alphaLock && !directMask) alphaLockBlend() else GlUtil.normalBlend()
                stamp.draw(cmd.stamps, 0, cmd.stamps.size, canvasMvp, cmd.brush, alphaScale = cmd.brush.opacity,
                    colorOverride = if (directMask) 0xFFFFFFFF.toInt() else null)
            }
            else -> dabs(gl, cmd.stamps, cmd.brush, layer.alphaLock && !directMask)
        }
        GlUtil.normalBlend()
        markDirty(layer, keys, directMask)
    }

    /** BR-04, BR-09: smudge, blur, dan cat basah lewat salinan area canvas. */
    private fun dabs(gl: GlLayer, stamps: StampList, brush: BrushSettings, alphaLock: Boolean) {
        if (dabTex == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            dabTex = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dabTex)
            GlUtil.setTextureParams()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, DAB, DAB, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        }
        val limit = min(DAB, min(docW, docH))
        val color = brush.color
        val ca = a(color)
        for (i in 0 until stamps.size) {
            val x = stamps.x(i); val y = stamps.y(i)
            val size = ceil(stamps.r(i) * 2f).toInt().coerceIn(2, limit)
            val half = size / 2f
            val useCurrent = directKind == DirectKind.BLUR || !dabHasPrev
            val sx = if (useCurrent) x else dabPrevX
            val sy = if (useCurrent) y else dabPrevY
            val glX = (sx - half).roundToInt().coerceIn(0, docW - size)
            val glY = (docH - (sy + half)).roundToInt().coerceIn(0, docH - size)
            gl.bind()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dabTex)
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, glX, glY, size, size)
            if (alphaLock) alphaLockBlend() else GlUtil.normalBlend()
            val us = size.toFloat() / DAB
            val mix = if (directKind == DirectKind.WET) (1f - brush.wet).coerceIn(0f, 1f) else 0f
            dabShader.use(canvasMvp).tex("u_dab", 0, dabTex).tex("u_sel", 1, selection)
                .f("u_uv_scale", us).f("u_strength", stamps.a(i).coerceIn(0f, 1f))
                .f("u_hardness", brush.hardness.coerceIn(0f, 0.99f))
                .f("u_blur", if (directKind == DirectKind.BLUR) 1f else 0f)
                .f4("u_color", r(color) * ca, gg(color) * ca, b(color) * ca, ca).f("u_mix", mix)
            dabShader.draw(
                floatArrayOf(x - half, y - half, x + half, y - half, x + half, y + half, x - half, y + half),
                floatArrayOf(0f, us, us, us, us, 0f, 0f, 0f),
            )
            dabPrevX = x; dabPrevY = y; dabHasPrev = true
        }
    }

    // ---------------------------------------------------------------- layer vektor

    private fun rasterize(layer: Layer) {
        repaint(layer)
        markDirty(layer, allTiles(docW, docH), false)
        layer.strokesDirty = true
    }

    /** Gambar ulang [layer] dari daftar goresannya. */
    private fun repaint(layer: Layer) {
        vectorEpoch++
        layer.gl.clear()
        layer.gl.bind()
        inkLook++
        val ink = layer.strokes.mapNotNull { shown(layer, it) }
        drawInk(ink, 0, ink.size, layer.gl, canvasMvp, null)
        GlUtil.normalBlend()
    }

    /** [s] seperti yang harus tampil di kertas sekarang; null = sedang digambar di atasnya. */
    private fun shown(layer: Layer, s: VectorStroke): VectorStroke? {
        if (s.obj == null) return s
        if (sketch.any { it.second.seed == s.seed && it.first == layer.id }) return null
        if (concealed?.let { it.second == s.seed && it.first == layer.id } != true) return s
        if (!concealWords) return null
        if (wordlessOf !== s) { wordless?.obj?.let(objects::drop); wordlessOf = s; wordless = s.with(if (concealCell in 0 until s.cellCount) Tables.put(s.obj, concealCell, null) else s.obj.copy(text = null)) }
        return wordless
    }

    private fun drawVector(s: VectorStroke, target: GlLayer, mvp: FloatArray = canvasMvp, clip: FloatArray? = null, level: Int = StampCache.FULL) {
        if (s.obj != null) {
            GlUtil.normalBlend()
            objects.draw(s, mvp, null, 1f, clip ?: floatArrayOf(0f, 0f, docW.toFloat(), docH.toFloat()), screen = false)
            return
        }
        val st = shapes.of(s, level)
        val sheer = if (s.erase) null else sheer(target, st, s.brush, mvp, clip)
        if (sheer != null) target.bind()
        if (s.erase) GlUtil.eraseBlend() else GlUtil.normalBlend()
        if (sheer != null) lay(sheer, s.brush.opacity)
        else stamp.draw(st, 0, st.size, mvp, s.brush, clip = clip, useSelection = false)
    }

    /** [record] = false: goresan kolaborator (tidak masuk undo kita, tapi ikut tersimpan di cuplikan undo/redo). */
    private fun vectorAdd(layerId: String, strokes: List<VectorStroke>, record: Boolean = true) {
        val layer = find(layerId) ?: return
        revision++
        if (record) {
            undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
            appendVector(layer, strokes)
            return
        }
        // Yang sudah datang bersama isi halamannya tidak digambar dua kali.
        val have = strokes.mapTo(HashSet()) { it.inkId }.apply { retainAll(layer.strokes.mapTo(HashSet()) { it.inkId }) }
        val fresh = strokes.filter { it.inkId !in have }
        if (fresh.isEmpty()) return
        patchSnapshots(layer.id, fresh) { false }
        appendVector(layer, fresh)
    }

    /** Perubahan kolaborator ikut dimasukkan ke cuplikan undo dan ke usapan penghapus yang sedang berjalan. */
    private fun patchSnapshots(layerId: String, added: List<VectorStroke>, removed: (VectorStroke) -> Boolean) {
        undo.patchVectorSnapshots(layerId, added, removed)
        erasing?.firstOrNull { it.layer.id == layerId }?.let { e -> e.before = e.before?.let { b -> b.filterNot(removed) + added } }
    }

    private fun appendVector(layer: Layer, strokes: List<VectorStroke>) {
        layer.strokes.addAll(strokes)
        layer.gl.bind()
        val keys = HashSet<Long>()
        for (s in strokes) {
            shown(layer, s)?.let { drawVector(it, layer.gl) }
            if (s.bounds(tmp)) keys.addAll(tilesIn(tmp, docW, docH))
        }
        GlUtil.normalBlend()
        markDirty(layer, keys, false)
        layer.strokesDirty = true
    }

    /** Usapan penghapus kolaborator (op "stroke.add" dengan tanda hapus): goresan utuh yang dilewatinya hilang. */
    private fun vectorErase(layerId: String, points: FloatArray, radius: Float) {
        val layer = find(layerId) ?: return
        val st = Stroke.POINT_STRIDE
        val gone = layer.strokes.filterTo(HashSet()) { s ->
            var i = 0
            while (i < points.size) {
                val j = if (i + st < points.size) i + st else i
                if (InkHit.touches(s, points[i], points[i + 1], points[j], points[j + 1], radius)) return@filterTo true
                i += st
            }
            false
        }
        dropRemote(layer, gone) { it in gone }
    }

    /** Goresan yang dihapus kolaborator, dikenali dari penandanya. */
    private fun remoteRemove(layerId: String, keys: List<StrokeKey>) {
        val layer = find(layerId) ?: return
        val bySeed = keys.groupBy { it.seed }
        val match = { s: VectorStroke -> bySeed[s.seed]?.any { it.matches(s) } == true }
        dropRemote(layer, layer.strokes.filterTo(HashSet(), match), match)
    }

    /** [match] = goresan yang juga tidak boleh kembali lewat undo kita, termasuk yang di layer sudah kita hapus sendiri. */
    private fun dropRemote(layer: Layer, gone: Set<VectorStroke>, match: (VectorStroke) -> Boolean) {
        // Revisi tetap naik walau tidak ada yang kena: sinkron sudah menghitung op ini sebagai satu perubahan.
        revision++
        patchSnapshots(layer.id, emptyList(), match)
        if (gone.isEmpty()) return
        layer.strokes.removeAll(gone)
        redrawStrokes(layer, gone)
    }

    private fun patch(cmd: Command.Patch): Boolean {
        if (pageId != cmd.page || floats.isNotEmpty() || placeImage != null || filterLayer != null || directLayer != null || erasing != null) return false
        for (p in cmd.patch.layers) {
            // Layer lama yang tidak ada lagi di sini sudah kita hapus.
            val layer = find(p.meta.id) ?: theirLayer(p) ?: continue
            p.ink?.let { patchInk(layer, it) }
            patchTiles(layer, p.tiles)
        }
        return true
    }

    /** Layer baru dari kolaborator, di atas layer yang juga di bawahnya di sana. Layer yang sedang dipakai tidak berganti. */
    private fun theirLayer(p: LayerPatch): Layer? {
        val below = p.below ?: return null
        val m = p.meta
        val layer = Layer(m.id, m.name, newGl(m.type), m.type)
        layer.visible = m.visible; layer.opacity = m.opacity; layer.locked = m.locked
        layer.blend = m.blend; layer.alphaLock = m.alphaLock
        val active = activeId; val mask = editMask
        insertLayer(layer, below.firstNotNullOfOrNull { id -> layers.indexOfFirst { it.id == id }.takeIf { it >= 0 } }?.plus(1) ?: 0)
        activeId = active; editMask = mask
        return layer
    }

    private fun patchInk(layer: Layer, theirs: InkDelta<VectorStroke>) {
        val step = theirs.on(layer.strokes)
        if (step.nothing) return
        undo.mapVectorSnapshots(layer.id, step::on)
        layer.strokes.clear(); layer.strokes.addAll(step.list)
        picked = picked?.let { p -> p[layer.id]?.let { set -> p + (layer.id to set.mapNotNullTo(HashSet(), theirs::after)) } ?: p }
        layer.blank = false
        if (step.reordered) rasterize(layer) else redrawStrokes(layer, step.touched + step.added)
    }

    /** Per piksel, yang kita ubah sejak asal bersama tetap milik kita; begitu juga di cuplikan undo. */
    private fun patchTiles(layer: Layer, tiles: List<TilePatch>) {
        if (tiles.isEmpty()) return
        fun pixels(s: TileSnap) = ByteArray(s.data.capacity()).also { s.data.position(0); s.data.get(it); s.data.position(0) }
        val both = HashMap<Long, Pair<ByteArray?, ByteArray?>>()
        for (t in tiles) {
            val r = TileRect(docW, docH, t.tx, t.ty)
            val size = r.w * r.h * 4
            val (base, theirs) = t.read()
            if (r.w <= 0 || r.h <= 0 || base != null && base.size != size || theirs != null && theirs.size != size) continue
            val key = tileKey(t.tx, t.ty)
            both[key] = base to theirs
            val live = pixels(snap(layer.gl, key))
            val next = mergeTile(base, live, theirs) ?: ByteArray(size)
            if (next.contentEquals(live)) continue
            layer.gl.write(r.x, r.glY, r.w, r.h, GlUtil.byteBuffer(size).apply { put(next); position(0) })
            markDirty(layer, listOf(key), false)
        }
        layer.blank = false
        fun change(e: Edit): Edit = when {
            e is CompoundEdit -> CompoundEdit(e.edits.map(::change))
            e is PixelEdit && e.layerId == layer.id && !e.mask && e.tiles.any { it.key in both } -> PixelEdit(e.layerId, e.tiles.map { s ->
                val (base, theirs) = both[s.key] ?: return@map s
                val next = mergeTile(base, pixels(s), theirs) ?: ByteArray(s.data.capacity())
                TileSnap(s.key, GlUtil.byteBuffer(next.size).apply { put(next); position(0) })
            }).also { it.stamp = e.stamp }
            else -> e
        }
        undo.rewrite(::change)
    }

    private fun vectorReplace(changes: Map<String, Map<VectorStroke, List<VectorStroke>>>, callback: (InkChange) -> Unit) {
        val edits = ArrayList<Edit>()
        for ((id, map) in changes) {
            val layer = find(id) ?: continue
            if (!layer.type.listed) continue
            val removed = layer.strokes.filter { it in map }
            if (removed.isEmpty()) continue
            edits.add(VectorEdit(layer.id, ArrayList(layer.strokes)))
            val out = layer.strokes.flatMap { map[it] ?: listOf(it) }
            layer.strokes.clear(); layer.strokes.addAll(out)
            picked = picked?.let { p -> p[layer.id]?.let { set -> p + (layer.id to set.flatMapTo(HashSet()) { map[it] ?: listOf(it) }) } ?: p }
            val added = removed.flatMap { map.getValue(it) }
            redrawStrokes(layer, removed + added)
            // Benda tidak dikirim per goresan: perubahannya ikut lewat isi halaman.
            if (layer.type == LayerType.VECTOR) callback(InkChange(layer.id, layer.name, removed, added))
            revision++
        }
        if (edits.isNotEmpty()) undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
    }

    private fun vectorTakeBack(layerId: String, key: StrokeKey, callback: (InkChange) -> Unit) {
        val layer = find(layerId) ?: return
        val stroke = layer.strokes.lastOrNull { key.matches(it) } ?: return
        val rest = layer.strokes.filter { it !== stroke }
        if (!undo.dropLast { it is VectorEdit && it.layerId == layer.id && it.strokes == rest }) undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        layer.strokes.clear(); layer.strokes.addAll(rest)
        redrawStrokes(layer, listOf(stroke))
        callback(InkChange(layer.id, layer.name, listOf(stroke), emptyList()))
        revision++
    }

    /** Gambar ulang hanya area yang ditempati [changed]; halaman penuh tulisan terlalu lambat digambar ulang tiap usapan. */
    private fun redrawStrokes(layer: Layer, changed: Collection<VectorStroke>) {
        val area = InkClip.boundsOf(changed) ?: return
        vectorEpoch++
        layer.strokesDirty = true
        val shown = if (concealed?.first == layer.id || sketch.isNotEmpty()) layer.strokes.mapNotNull { shown(layer, it) } else layer.strokes
        redrawArea(layer.gl, shown, area)?.let { markDirty(layer, tilesIn(it, docW, docH), false) }
    }

    /** Kosongkan [area] di [gl] lalu gambar lagi [strokes] yang menyentuhnya. Hasilnya kotak yang diganti (null = di luar halaman). */
    private fun redrawArea(gl: GlLayer, strokes: List<VectorStroke>, area: FloatArray): FloatArray? {
        val l = floor(area[0]).toInt().coerceIn(0, docW); val t = floor(area[1]).toInt().coerceIn(0, docH)
        val r = ceil(area[2]).toInt().coerceIn(0, docW); val b = ceil(area[3]).toInt().coerceIn(0, docH)
        if (r <= l || b <= t) return null
        val rect = floatArrayOf(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
        gl.bind()
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(l, docH - b, r - l, b - t) // baris 0 layer = tepi bawah dokumen
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        clipped = true
        val ink = strokes.filter { it.bounds(tmp) && intersects(tmp, rect) }
        drawInk(ink, 0, ink.size, gl, canvasMvp, rect)
        clipped = false
        GlUtil.normalBlend()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        return rect
    }

    // ---------------------------------------------------------------- benda halaman

    /** Layer benda [which]; dibuat bila belum ada. Belum disimpan sebelum berisi, dan tidak masuk riwayat urungkan. */
    private fun objectLayer(which: ObjectLayer): Layer {
        find(which.id)?.let { return it }
        val l = Layer(which.id, which.label, newGl(LayerType.OBJECT), LayerType.OBJECT)
        val at = if (which == ObjectLayer.BACK) layers.indexOfFirst { it.name in WRITING } else -1
        val active = activeId; val mask = editMask
        insertLayer(l, if (at < 0) layers.size else at)
        activeId = active; editMask = mask
        l.blank = true
        l.strokesDirty = false
        return l
    }

    private fun objectsAdd(cmd: Command.ObjectsAdd) {
        if (cmd.objects.isEmpty()) return
        val layer: Layer
        if (cmd.layer != null) {
            layer = objectLayer(cmd.layer)
            layer.visible = true
            undo.push(VectorEdit(layer.id, ArrayList(layer.strokes), cmd.session))
        } else {
            layer = Layer(cmd.id, cmd.name, newGl(LayerType.OBJECT), LayerType.OBJECT)
            val act = active()
            layer.group = act?.group
            insertLayer(layer, (layers.indexOf(act) + 1).let { if (it <= 0) layers.size else it })
            // Teks yang sedang diketik tidak menggeser layer lukisnya; yang dipasang dan terpilih menjadi layer aktif.
            if (!cmd.pick && act != null) activeId = act.id
            undo.push(LayerAddEdit(layer, layers.indexOf(layer), cmd.session))
        }
        appendVector(layer, cmd.objects)
        if (cmd.pick) picked = mapOf(layer.id to cmd.objects.toHashSet())
        revision++
        publishPicks()
        cmd.callback(layer.id)
    }

    private fun objectReplace(cmd: Command.ObjectReplace) {
        val layer = find(cmd.layerId)?.takeIf { it.type.listed } ?: return
        val s = layer.strokes.firstOrNull { it.seed == cmd.seed && it.obj != null }
        if (s == null) {
            val fresh = cmd.missing ?: return
            undo.push(VectorEdit(layer.id, ArrayList(layer.strokes), cmd.session))
            appendVector(layer, listOf(fresh))
            revision++
            return
        }
        swapObjects(layer, mapOf(s to cmd.next(s)), cmd.session)?.let { undo.push(it); revision++ }
    }

    private fun objectsEdit(cmd: Command.ObjectsEdit) {
        val edits = ArrayList<Edit>()
        for ((id, set) in picked.orEmpty()) {
            val layer = find(id) ?: continue
            swapObjects(layer, set.filter { it.obj != null }.associateWith(cmd.change), cmd.session)?.let { edits.add(it) }
        }
        if (edits.isEmpty()) return
        undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        revision++
    }

    /** Ganti isi [layer] menurut [map] (null = hapus); yang terpilih tetap terpilih. Hasilnya null bila tidak ada yang berubah. */
    private fun swapObjects(layer: Layer, map: Map<VectorStroke, VectorStroke?>, session: Long): Edit? {
        val changed = map.filter { (from, to) -> to !== from && from in layer.strokes }
        if (changed.isEmpty()) return null
        val edit = VectorEdit(layer.id, ArrayList(layer.strokes), session)
        val out = layer.strokes.mapNotNull { if (it in changed) changed[it] else it }
        layer.strokes.clear(); layer.strokes.addAll(out)
        picked = picked?.let { p -> p + (layer.id to p[layer.id].orEmpty().mapNotNullTo(HashSet()) { if (it in changed) changed[it] else it }) }
        redrawStrokes(layer, changed.keys + changed.values.filterNotNull())
        return edit
    }

    /**
     * Naik atau turun satu langkah = melewati benda berikutnya yang bersinggungan, atau tulisannya bila sudah tidak ada. Paling
     * depan = di atas tulisan, paling belakang = di bawah semuanya.
     */
    private fun objectsOrder(to: Stacking) {
        val p = picked.orEmpty().filterKeys { ObjectLayer.of(it) != null }
        val moving = ObjectLayer.entries.flatMap { w -> find(w.id)?.strokes.orEmpty().filter { it in p[w.id].orEmpty() } }
        if (moving.isEmpty()) return
        // Satu urutan dari bawah ke atas; null = tulisannya.
        val all: List<VectorStroke?> = find(ObjectLayer.BACK.id)?.strokes.orEmpty() + null + find(ObjectLayer.FRONT.id)?.strokes.orEmpty()
        val area = InkClip.boundsOf(moving) ?: return
        val up = to == Stacking.UP
        val from = if (up) all.indexOfLast { it in moving } else all.indexOfFirst { it in moving }
        val rest = all.filterNot { it != null && it in moving }
        val at = when (to) {
            Stacking.TOP -> rest.size
            Stacking.BOTTOM -> 0
            else -> {
                fun counts(s: VectorStroke?) = s == null || (s.bounds(tmp) && intersects(tmp, area))
                val next = if (up) (from + 1 until all.size).firstOrNull { counts(all[it]) } else (from - 1 downTo 0).firstOrNull { counts(all[it]) }
                if (next == null) return
                rest.indexOf(all[next]) + if (up) 1 else 0
            }
        }
        val out = rest.subList(0, at) + moving + rest.subList(at, rest.size)
        val split = out.indexOf(null)
        val edits = ArrayList<Edit>()
        for ((which, list) in listOf(ObjectLayer.BACK to out.subList(0, split), ObjectLayer.FRONT to out.subList(split + 1, out.size))) {
            val now = list.filterNotNull()
            val layer = find(which.id) ?: if (now.isEmpty()) continue else objectLayer(which)
            if (now == layer.strokes) continue
            edits.add(VectorEdit(layer.id, ArrayList(layer.strokes)))
            layer.strokes.clear(); layer.strokes.addAll(now)
            layer.visible = true
            redrawStrokes(layer, moving)
        }
        if (edits.isEmpty()) return
        picked = ObjectLayer.entries.associate { w -> w.id to find(w.id)?.strokes.orEmpty().filterTo(HashSet()) { it in moving } }
        undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        revision++
    }

    private fun conceal(what: Pair<String, Long>?) {
        val old = concealed
        if (old == what) return
        concealed = what
        redrawThings(listOfNotNull(old, what))
    }

    private fun showSketch(next: List<Pair<String, VectorStroke>>, drop: Boolean = true) {
        val old = sketch
        sketch = next
        if (drop) for ((_, s) in old) if (next.none { it.second.obj === s.obj }) objects.drop(s.obj!!)
        val before = old.mapTo(HashSet()) { it.first to it.second.seed }; val now = next.mapTo(HashSet()) { it.first to it.second.seed }
        redrawThings((before - now) + (now - before))
    }

    private fun sketchCommit(items: List<Pair<String, VectorStroke>>, move: Command.Moving?) {
        showSketch(emptyList(), drop = false)
        val edits = ArrayList<Edit>()
        for ((id, group) in items.groupBy({ it.first }, { it.second })) {
            val layer = find(id) ?: objectLayer(ObjectLayer.of(id) ?: continue)
            layer.visible = true
            val swaps = HashMap<VectorStroke, VectorStroke?>(); val fresh = ArrayList<VectorStroke>()
            for (s in group) layer.strokes.firstOrNull { it.seed == s.seed && it.obj != null }.let { if (it != null) swaps[it] = s else fresh.add(s) }
            if (fresh.isNotEmpty()) { edits.add(VectorEdit(layer.id, ArrayList(layer.strokes))); appendVector(layer, fresh) }
            swapObjects(layer, swaps, 0L)?.let { edits.add(it) }
        }
        if (move != null && move.ink.isNotEmpty()) for (layer in move.inkIds.mapNotNull { find(it) }) {
            if (layer.type != LayerType.VECTOR) continue
            val swaps = LinkedHashMap<VectorStroke, VectorStroke>()
            for (s in layer.strokes) {
                val b = s.box ?: continue
                val by = move.ink.firstOrNull { b[0] >= it[0] && b[1] >= it[1] && b[2] <= it[2] && b[3] <= it[3] } ?: continue
                swaps[s] = s.mapPoints { p -> p[0] += by[4]; p[1] += by[5] }
            }
            if (swaps.isEmpty()) continue
            edits.add(VectorEdit(layer.id, ArrayList(layer.strokes)))
            val out = layer.strokes.map { swaps[it] ?: it }
            layer.strokes.clear(); layer.strokes.addAll(out)
            redrawStrokes(layer, swaps.keys + swaps.values)
            move.changes(InkChange(layer.id, layer.name, swaps.keys.toList(), swaps.values.toList())); revision++
            move.moved(swaps.values.map { layer.id to it })
        }
        if (edits.isEmpty()) return
        if (move == null) items.first().let { (id, s) -> picked = mapOf(id to setOf(s)) }
        undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        revision++
        publishPicks()
    }

    /** Gambar ulang tempat benda-benda (id layer, seed) ini tanpa menandai layernya berubah. */
    private fun redrawThings(which: Collection<Pair<String, Long>>) {
        for ((id, seed) in which) {
            val layer = find(id) ?: continue
            val dirty = layer.strokesDirty
            layer.strokes.filter { it.seed == seed && it.obj != null }.takeIf { it.isNotEmpty() }?.let { redrawStrokes(layer, it) }
            layer.strokesDirty = dirty
        }
    }

    /** Jalankan [block] dengan semua benda tampil, juga yang sedang disunting. */
    private fun <T> complete(block: () -> T): T {
        val hiding = concealed; val drawing = sketch
        if (hiding == null && drawing.isEmpty()) return block()
        conceal(null); showSketch(emptyList(), drop = false); compositeDirty = true
        try { return block() } finally { conceal(hiding); showSketch(drawing); compositeDirty = true }
    }

    // ---------------------------------------------------------------- penghapus

    private fun eraseBegin(ids: List<String>, partial: Boolean) {
        if (erasing != null) eraseEnd(keep = true) {}
        erasing = ids.mapNotNull { find(it) }.filter { it.type != LayerType.ADJUST }.map { EraseLayer(it) }
        erasePartial = partial
        eraseStamp = editClock
        eraseX = Float.NaN; eraseY = Float.NaN
    }

    private fun eraseMove(cmd: Command.EraseMove) {
        val session = erasing ?: return
        val path = cmd.path
        if (path.size >= 2) {
            for (e in session) if (e.layer.type == LayerType.VECTOR) eraseVector(e, path, cmd.radius) else if (e.layer.type == LayerType.OBJECT) eraseShapes(e, path, cmd.radius)
            eraseX = path[path.size - 2]; eraseY = path[path.size - 1]
        }
        if (cmd.stamps.size == 0) return
        for (e in session) {
            val layer = e.layer
            if (layer.type.listed || !cmd.stamps.bounds(tmp)) continue
            val keys = tilesIn(tmp, docW, docH)
            if (keys.isEmpty()) continue
            capture(layer.gl, keys, e.tiles)
            layer.gl.bind(); GlUtil.eraseBlend()
            stamp.draw(cmd.stamps, 0, cmd.stamps.size, canvasMvp, cmd.brush, colorOverride = 0xFF000000.toInt())
            GlUtil.normalBlend()
            markDirty(layer, keys, false)
        }
    }

    /** Bentuk yang garisnya tersapu hilang utuh, juga bila tulisannya dihapus sebagian; foto dan teks tidak ikut terhapus. */
    private fun eraseShapes(e: EraseLayer, path: FloatArray, radius: Float) {
        val pts = if (eraseX.isNaN()) path else floatArrayOf(eraseX, eraseY) + path
        val gone = e.layer.strokes.filter { s ->
            s.obj?.shape != null && !s.obj.locked && (if (pts.size == 2) s.onShape(pts[0], pts[1], radius, inside = false)
            else (0 until pts.size / 2 - 1).any { i ->
                val dx = pts[i * 2 + 2] - pts[i * 2]; val dy = pts[i * 2 + 3] - pts[i * 2 + 1]
                val n = max(1, ceil(hypot(dx, dy) / max(1f, radius)).toInt())
                (0..n).any { k -> s.onShape(pts[i * 2] + dx * k / n, pts[i * 2 + 1] + dy * k / n, radius, inside = false) }
            })
        }
        if (gone.isEmpty()) return
        if (e.before == null) e.before = ArrayList(e.layer.strokes)
        e.removed.addAll(gone)
        e.layer.strokes.removeAll(gone.toSet())
        redrawStrokes(e.layer, gone)
    }

    private fun eraseVector(e: EraseLayer, path: FloatArray, radius: Float) {
        val layer = e.layer
        // Ruas penghapus: dari titik terakhir usapan sebelumnya, lalu tiap titik baru.
        val pts = if (eraseX.isNaN()) path else floatArrayOf(eraseX, eraseY) + path
        val segments = max(1, pts.size / 2 - 1)
        val changed = LinkedHashMap<VectorStroke, List<VectorStroke>>()
        for (s in layer.strokes) {
            var parts: List<VectorStroke>? = null
            for (i in 0 until segments) {
                val a = i * 2; val b = min(a + 2, pts.size - 2)
                if (!erasePartial) {
                    if (InkHit.touches(s, pts[a], pts[a + 1], pts[b], pts[b + 1], radius)) { parts = emptyList(); break }
                    continue
                }
                val now = parts ?: listOf(s)
                var cut = false
                val next = now.flatMap { p -> InkCut.cut(p, pts[a], pts[a + 1], pts[b], pts[b + 1], radius)?.also { cut = true } ?: listOf(p) }
                if (cut) parts = next
                if (parts?.isEmpty() == true) break
            }
            if (parts != null) changed[s] = parts
        }
        if (changed.isEmpty()) return
        if (e.before == null) e.before = ArrayList(layer.strokes)
        for ((s, parts) in changed) {
            // Sisa potongan yang terhapus lagi belum pernah ada sebelum usapan ini.
            if (!e.added.remove(s)) e.removed.add(s)
            e.added.addAll(parts)
        }
        val out = layer.strokes.flatMap { changed[it] ?: listOf(it) }
        layer.strokes.clear(); layer.strokes.addAll(out)
        redrawStrokes(layer, changed.keys)
    }

    private fun eraseEnd(keep: Boolean, callback: (InkChange) -> Unit) {
        val session = erasing ?: return
        erasing = null
        val edits = ArrayList<Edit>()
        for (e in session) {
            val layer = e.layer
            if (layer.type.listed) {
                val before = e.before ?: continue
                if (keep) {
                    edits.add(VectorEdit(layer.id, before))
                    if (layer.type == LayerType.VECTOR) callback(InkChange(layer.id, layer.name, e.removed.toList(), e.added.toList()))
                    revision++
                } else {
                    val touched = (e.removed + e.added).toList()
                    layer.strokes.clear(); layer.strokes.addAll(before)
                    redrawStrokes(layer, touched)
                }
            } else if (keep) {
                if (e.tiles.isNotEmpty()) edits.add(PixelEdit(layer.id, e.tiles.values.toList()).also { it.stamp = eraseStamp })
                // Usapan di layer piksel selalu dikirim sebagai satu goresan hapus, jadi selalu dihitung satu revisi.
                revision++
            } else {
                e.tiles.values.forEach { restore(layer.gl, it) }
                markDirty(layer, e.tiles.keys, false)
            }
        }
        if (edits.isNotEmpty()) undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
    }

    private fun vectorEditAt(cmd: Command.VectorEditAt): Boolean {
        val layer = find(cmd.layerId) ?: return false
        val idx = layer.strokes.indexOfLast { InkHit.touches(it, cmd.x, cmd.y, cmd.x, cmd.y, cmd.radius) }
        if (idx < 0) return false
        undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        val s = layer.strokes[idx]
        when (cmd.op.kind) {
            VectorOpKind.DELETE -> layer.strokes.removeAt(idx)
            VectorOpKind.RECOLOR -> layer.strokes[idx] = s.copy(brush = s.brush.copy(color = cmd.op.color))
            VectorOpKind.RESIZE -> layer.strokes[idx] = s.copy(brush = s.brush.copy(size = (s.brush.size * cmd.op.scale).coerceIn(s.brush.px, 2000f)))
        }
        rasterize(layer)
        revision++
        return true
    }

    // ---------------------------------------------------------------- undo / redo

    private fun insertLayer(layer: Layer, index: Int) {
        val at = index.coerceIn(0, layers.size)
        layers.add(at, layer)
        // Di tengah grup berarti ikut grup itu: isi grup selalu berurutan.
        layers.getOrNull(at - 1)?.group?.let { g -> if (layers.getOrNull(at + 1)?.group == g) layer.group = g }
        // Layer yang kembali lewat undo/redo ditulis ulang utuh saat simpan berikutnya.
        if (layer.type != LayerType.ADJUST && layer.type != LayerType.OBJECT) layer.dirtyTiles.addAll(allTiles(docW, docH))
        if (layer.mask != null) layer.dirtyMaskTiles.addAll(allTiles(docW, docH))
        layer.strokesDirty = true
        // Layer terkunci (kertas) yang kembali lewat undo tidak merebut layer yang sedang ditulisi.
        if (!layer.locked || find(activeId) == null) activeId = layer.id
        editMask = false
        touched.add(layer.id)
    }

    private fun removeLayer(layer: Layer) {
        val idx = layers.indexOf(layer)
        if (idx < 0) return
        layers.removeAt(idx)
        thumbs.remove(layer.id)
        if (activeId == layer.id) {
            activeId = layers.getOrNull(max(0, idx - 1))?.id ?: layers.lastOrNull()?.id
            editMask = false
        }
    }

    /** Urungkan atau ulangi [e]. Bila isinya hanya tulisan, [callback] menerima perubahannya per layer, satu revisi masing-masing. */
    private fun travel(e: Edit, callback: (InkChange) -> Unit, go: () -> Unit) {
        val before = inkOnly(e)?.map { it to ArrayList(it.strokes) }
        go()
        paperSwapped(e)
        replayRemote(e)
        if (before == null) { revision++; return }
        for ((layer, old) in before) {
            val was = old.toHashSet(); val now = layer.strokes.toHashSet()
            callback(InkChange(layer.id, layer.name, old.filter { it !in now }, layer.strokes.filter { it !in was }))
            revision++
        }
    }

    /** Layer tulisan yang diubah [e]; null = [e] juga mengubah hal lain. */
    private fun inkOnly(e: Edit): List<Layer>? = when (e) {
        is VectorEdit -> find(e.layerId)?.takeIf { it.type == LayerType.VECTOR }?.let(::listOf)
        is CompoundEdit -> e.edits.map { inkOnly(it) ?: return null }.flatten().distinct().ifEmpty { null }
        else -> null
    }

    private fun undoEdit(e: Edit): Edit = when (e) {
        is PixelEdit -> swapPixels(e)
        is LayerAddEdit -> { removeLayer(e.layer); e }
        is LayerRemoveEdit -> { insertLayer(e.layer, e.index); e }
        is MaskSwapEdit -> swapMask(e)
        is VectorEdit -> swapVector(e)
        is OrderEdit -> swapOrder(e)
        is PaperEdit -> swapPaper(e)
        is CompoundEdit -> CompoundEdit(e.edits.asReversed().map { undoEdit(it) }.asReversed())
    }

    private fun redoEdit(e: Edit): Edit = when (e) {
        is PixelEdit -> swapPixels(e)
        is LayerAddEdit -> { insertLayer(e.layer, e.index); e }
        is LayerRemoveEdit -> { removeLayer(e.layer); e }
        is MaskSwapEdit -> swapMask(e)
        is VectorEdit -> swapVector(e)
        is OrderEdit -> swapOrder(e)
        is PaperEdit -> swapPaper(e)
        is CompoundEdit -> CompoundEdit(e.edits.map { redoEdit(it) })
    }

    private fun swapPixels(e: PixelEdit): Edit {
        val layer = find(e.layerId) ?: return e
        val gl = if (e.mask) layer.mask ?: return e else layer.gl
        val current = e.tiles.map { snap(gl, it.key) }
        e.tiles.forEach { restore(gl, it) }
        markDirty(layer, e.tiles.map { it.key }, e.mask)
        return PixelEdit(e.layerId, current, e.mask)
    }

    private fun swapMask(e: MaskSwapEdit): Edit {
        val layer = find(e.layerId) ?: return e
        val cur = layer.mask
        layer.mask = e.mask
        e.mask = cur
        if (layer.mask == null) editMask = false else layer.dirtyMaskTiles.addAll(allTiles(docW, docH))
        touched.add(layer.id)
        return e
    }

    private fun swapVector(e: VectorEdit): Edit {
        val layer = find(e.layerId) ?: return e
        val cur = ArrayList(layer.strokes)
        layer.strokes.clear(); layer.strokes.addAll(e.strokes)
        e.strokes = cur
        // Halaman penuh tulisan terlalu lambat digambar ulang seluruhnya untuk satu goresan.
        InkChanges.between(cur, layer.strokes)?.let { redrawStrokes(layer, it.touched) }
        return e
    }

    // ---------------------------------------------------------------- operasi layer

    private fun addLayer(name: String?, type: LayerType, adjust: Adjustment?): Layer? {
        if (layers.size >= maxLayers) return null
        val layer = Layer(UUID.randomUUID().toString(), name ?: newLayerName(if (type == LayerType.VECTOR) tr("Layer garis") else "Layer"), newGl(type), type)
        layer.adjust = adjust
        val act = active()
        layer.group = act?.group
        val idx = layers.indexOf(act) + 1
        insertLayer(layer, if (idx <= 0) layers.size else idx)
        undo.push(LayerAddEdit(layer, layers.indexOf(layer)))
        revision++
        return layer
    }

    /** Revisi sengaja tidak naik: layer yang masih kosong bukan perubahan yang perlu disimpan. */
    private fun paintLayer(name: String, below: String) {
        val found = layers.firstOrNull { it.name == name && it.type == LayerType.RASTER }
        if (found != null) { activeId = found.id; editMask = false; return }
        if (layers.size >= maxLayers) return
        val at = layers.indexOfFirst { it.name == below }
        val l = Layer(UUID.randomUUID().toString(), name, newGl(LayerType.RASTER), LayerType.RASTER)
        insertLayer(l, if (at < 0) layers.size else at)
        // Membuka halaman di mode menggambar belum mengubah halamannya: layernya baru disimpan setelah digambari.
        l.blank = true
        l.dirtyTiles.clear()
        l.strokesDirty = false
    }

    private fun deleteLayers(ids: List<String>) {
        val targets = ids.mapNotNull { find(it) }
        if (targets.isEmpty() || targets.size >= layers.size) return
        val edits = ArrayList<Edit>()
        for (l in targets.sortedByDescending { layers.indexOf(it) }) {
            val idx = layers.indexOf(l)
            removeLayer(l)
            edits.add(LayerRemoveEdit(l, idx))
        }
        undo.push(if (edits.size == 1) edits[0] else CompoundEdit(edits))
        revision++
    }

    private fun duplicateLayer(id: String) {
        val src = find(id) ?: return
        if (layers.size >= maxLayers) return
        val copy = Layer(UUID.randomUUID().toString(), "${src.name} salinan", newGl(src.type), src.type)
        copy.visible = src.visible; copy.opacity = src.opacity; copy.blend = src.blend
        copy.clip = src.clip; copy.alphaLock = src.alphaLock; copy.group = src.group
        copy.adjust = src.adjust; copy.maskEnabled = src.maskEnabled
        copy.strokes.addAll(src.strokes)
        if (src.type != LayerType.ADJUST) copyInto(src.gl.texture, copy.gl)
        src.mask?.let { m -> copy.mask = GlLayer(docW, docH).also { copyInto(m.texture, it) } }
        insertLayer(copy, layers.indexOf(src) + 1)
        undo.push(LayerAddEdit(copy, layers.indexOf(copy)))
        revision++
    }

    private fun moveLayers(ids: List<String>, delta: Int) {
        val targets = ids.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }
        if (targets.isEmpty()) return
        val ordered = if (delta > 0) targets.asReversed() else targets
        rearrange {
            for (layer in ordered) {
                val idx = layers.indexOf(layer)
                val to = (idx + delta).coerceIn(0, layers.size - 1)
                if (to == idx || targets.contains(layers[to])) continue
                layers.removeAt(idx)
                layers.add(to, layer)
            }
            arrange(LayerOrder.settle(placed(), targets.mapTo(HashSet()) { it.id }))
        }
    }

    /** Urutan dan grup layer sekarang, dari yang terbawah. */
    private fun placed() = layers.map { Placed(it.id, it.group) }

    private fun arrange(order: List<Placed>) {
        val rank = order.withIndex().associate { (i, p) -> p.id to i }
        layers.sortBy { rank[it.id] ?: Int.MAX_VALUE }
        for (p in order) find(p.id)?.group = p.group
    }

    /** Jalankan [change] pada urutan atau grup layer; bila ada yang berubah, bisa diurungkan. */
    private inline fun rearrange(change: () -> Unit) {
        val before = placed()
        change()
        if (placed() == before) return
        undo.push(OrderEdit(before))
        revision++
    }

    private fun swapOrder(e: OrderEdit): Edit = OrderEdit(placed()).also { arrange(e.order) }

    private fun clearLayers(ids: List<String>) {
        val edits = ids.mapNotNull { find(it) }.mapNotNull(::clearLayer)
        if (edits.isEmpty()) return
        undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        revision++
    }

    private fun clearLayer(layer: Layer): Edit? {
        if (layer.type == LayerType.ADJUST) return null
        if (layer.type.listed) {
            // Dengan seleksi: hanya goresan di dalam seleksi yang dihapus (seperti layer raster). Benda terkunci tetap ada.
            val gone = (if (selActive) pickedIn(layer) else layer.strokes.toSet()).filterTo(HashSet()) { it.obj?.locked != true }
            if (gone.isEmpty()) return null
            val before = VectorEdit(layer.id, ArrayList(layer.strokes))
            layer.strokes.removeAll(gone)
            redrawStrokes(layer, gone)
            return before
        }
        val (gl, isMask) = targetOf(layer)
        val keys = allTiles(docW, docH)
        val before = LinkedHashMap<Long, TileSnap>()
        capture(gl, keys, before)
        if (selActive) {
            gl.bind()
            GlUtil.eraseBlend()
            maskedShader.use(canvasMvp).tex("u_src", 0, whiteTex).tex("u_mask", 1, selTex).f("u_alpha", 1f).f("u_invert", 0f)
            maskedShader.drawDoc(docW, docH)
            GlUtil.normalBlend()
        } else if (isMask) clearWhite(gl) else gl.clear()
        markDirty(layer, keys, isMask)
        return PixelEdit(layer.id, before.values.toList(), isMask)
    }

    /** LY-08: mask putih (semua terlihat) atau dari seleksi. */
    private fun addMask(id: String, fromSelection: Boolean) {
        val layer = find(id) ?: return
        if (layer.mask != null) return
        val m = GlLayer(docW, docH)
        if (fromSelection && selActive) {
            m.clear()
            m.bind()
            GLES20.glDisable(GLES20.GL_BLEND)
            maskedShader.use(canvasMvp).tex("u_src", 0, whiteTex).tex("u_mask", 1, selTex).f("u_alpha", 1f).f("u_invert", 0f)
            maskedShader.drawDoc(docW, docH)
            GlUtil.normalBlend()
        } else clearWhite(m)
        layer.mask = m
        layer.maskEnabled = true
        layer.dirtyMaskTiles.addAll(allTiles(docW, docH))
        activeId = layer.id
        editMask = true
        touched.add(layer.id)
        undo.push(MaskSwapEdit(layer.id, null))
        revision++
    }

    private fun removeMask(id: String, apply: Boolean) {
        val layer = find(id) ?: return
        val mask = layer.mask ?: return
        val edits = ArrayList<Edit>()
        if (apply && layer.type != LayerType.ADJUST) {
            val keys = allTiles(docW, docH)
            val before = LinkedHashMap<Long, TileSnap>()
            capture(layer.gl, keys, before)
            ensureAcc()
            val tmpL = accA!!
            copyInto(layer.gl.texture, tmpL)
            layer.gl.bind()
            GLES20.glDisable(GLES20.GL_BLEND)
            compositeShader.use(canvasMvp).tex("u_src", 0, tmpL.texture).tex("u_dst", 1, clearTex)
                .tex("u_clip", 2, whiteTex).tex("u_mask", 3, mask.texture)
                .f("u_opacity", 1f).f("u_clip_opacity", 1f).f("u_use_clip", 0f).f("u_use_mask", 1f).f("u_mode", 0f)
            compositeShader.drawDoc(docW, docH)
            GlUtil.normalBlend()
            markDirty(layer, keys, false)
            edits.add(PixelEdit(layer.id, before.values.toList()))
        }
        layer.mask = null
        editMask = false
        edits.add(MaskSwapEdit(layer.id, mask))
        touched.add(layer.id)
        undo.push(if (edits.size == 1) edits[0] else CompoundEdit(edits))
        revision++
    }

    private fun groupLayers(ids: List<String>, name: String) {
        val members = ids.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }
        if (members.isEmpty()) return
        val gid = UUID.randomUUID().toString()
        groups[gid] = LayerGroup(gid, name)
        rearrange {
            val top = layers.indexOf(members.last())
            val insertAt = top - members.size + 1
            layers.removeAll(members.toSet())
            layers.addAll(insertAt.coerceIn(0, layers.size), members)
            members.forEach { it.group = gid }
            // Grup lama yang terbelah oleh grup baru ini disatukan lagi di bawahnya.
            arrange(LayerOrder.gathered(placed()))
        }
    }

    private fun mergeDown(id: String) {
        val layer = find(id) ?: return
        val idx = layers.indexOf(layer)
        val below = layers.getOrNull(idx - 1) ?: return
        mergeLayers(listOf(below, layer), below.name)
    }

    /** LY-09: gabung beberapa layer (bawah -> atas) menjadi satu layer raster di posisi layer terbawah. */
    private fun mergeLayers(list: List<Layer>, name: String?) {
        if (list.size < 2 && !(list.size == 1 && layers.size == 1)) return
        val bottom = list.first()
        val bottomIndex = layers.indexOf(bottom)
        // Layer yang disembunyikan tetap ikut dibuang hanya bila ikut terpilih; komposit memakai visibilitas.
        val result = compositeLayers(list, withBackground = false)
        val merged = Layer(UUID.randomUUID().toString(), name ?: bottom.name, GlLayer(docW, docH))
        merged.group = LayerOrder.afterMerge(placed(), list.mapTo(HashSet()) { it.id })
        copyInto(result.texture, merged.gl)
        val edits = ArrayList<Edit>()
        for (l in list.sortedByDescending { layers.indexOf(it) }) {
            val i = layers.indexOf(l)
            removeLayer(l)
            edits.add(LayerRemoveEdit(l, i))
        }
        insertLayer(merged, bottomIndex.coerceIn(0, layers.size))
        edits.add(LayerAddEdit(merged, layers.indexOf(merged)))
        undo.push(CompoundEdit(edits))
        revision++
    }

    /** IM-02/IM-04: gambar jadi layer terkunci, lalu layer kosong di atasnya untuk dicoret. */
    private fun placeCommit(cmd: Command.PlaceCommit) {
        val img = placeImage ?: return
        if (layers.size >= maxLayers) { img.release(); placeImage = null; return }
        val layer = Layer(UUID.randomUUID().toString(), cmd.name, GlLayer(docW, docH), LayerType.IMAGE)
        layer.opacity = placeOpacity
        layer.gl.bind()
        GlUtil.normalBlend()
        texture.draw(img.texture, canvasMvp, placementCorners(img), 1f, flipV = false)
        img.release()
        placeImage = null

        val edits = ArrayList<Edit>()
        val writing = activeId
        val idx = layers.indexOfFirst { it.id == (cmd.above ?: activeId) } + 1
        insertLayer(layer, if (idx <= 0) layers.size else idx)
        if (cmd.above != null) activeId = writing
        edits.add(LayerAddEdit(layer, layers.indexOf(layer)))
        if (cmd.addLayerAbove && layers.size < maxLayers) {
            val above = Layer(UUID.randomUUID().toString(), newLayerName(), GlLayer(docW, docH))
            insertLayer(above, layers.indexOf(layer) + 1)
            edits.add(LayerAddEdit(above, layers.indexOf(above)))
        }
        undo.push(CompoundEdit(edits))
        revision++
        cmd.callback(layer.id)
    }

    // ---------------------------------------------------------------- transform melayang

    private fun transformBegin(cmd: Command.TransformBegin) {
        releaseFloat()
        val layer = find(cmd.layerId) ?: return
        if (layer.type == LayerType.ADJUST) return
        val useSel = cmd.useSelection && selActive
        if (useSel && cmd.trail.isNotEmpty()) {
            // Yang mengikuti punya jalannya sendiri, jadi tidak ikut melayang.
            val seeds = cmd.trail.mapTo(HashSet()) { it.second.seed }
            picked = (listOf(cmd.layerId) + cmd.alsoIds).distinct().mapNotNull { find(it) }.associate { l -> l.id to pickedIn(l).filterTo(HashSet()) { it.obj == null || it.seed !in seeds } }
            trailing = true
            showSketch(cmd.trail)
        }
        // Hemat memori GPU: layer tanpa goresan di dalam seleksi tidak perlu ikut.
        fun joins(l: Layer) = l.type != LayerType.ADJUST && (!l.type.listed || pickedIn(l).isNotEmpty())
        val parts = if (!useSel) listOf(layer) else (listOf(layer) + cmd.alsoIds.mapNotNull { find(it) }).distinct().filter(::joins).ifEmpty { listOf(layer) }
        floats = parts.map { floatPart(it, useSel) }
        System.arraycopy(cmd.bounds, 0, floatBounds, 0, 4)
        floatMesh = Mesh.identity(cmd.bounds, 1)
        floatDirty = true
        vectorEpoch++
    }

    private fun floatPart(layer: Layer, useSel: Boolean): FloatPart {
        if (boundless && layer.type.listed) return FloatPart(layer, null, picked = if (useSel) pickedIn(layer) else null)
        if (useSel && !layer.type.listed) areaMask()
        val src = GlLayer(docW, docH)
        val rest = GlLayer(docW, docH)
        if (useSel && layer.type.listed) {
            // Goresan utuh, persis yang nanti dipindah: ujungnya yang keluar dari laso tidak tertinggal selama digeser.
            val sel = pickedIn(layer)
            src.bind()
            for (s in layer.strokes) if (s in sel) drawVector(s, src)
            GlUtil.normalBlend()
            copyInto(layer.gl.texture, rest)
            InkClip.boundsOf(sel)?.let { area -> redrawArea(rest, layer.strokes.mapNotNull { if (it in sel) null else shown(layer, it) }, area) }
            return FloatPart(layer, FloatTex(src, rest, GlLayer(docW, docH)), picked = sel)
        } else if (useSel) {
            src.bind(); GLES20.glDisable(GLES20.GL_BLEND)
            maskedShader.use(canvasMvp).tex("u_src", 0, layer.gl.texture).tex("u_mask", 1, selTex).f("u_alpha", 1f).f("u_invert", 0f)
            maskedShader.drawDoc(docW, docH)
            rest.bind()
            maskedShader.use(canvasMvp).tex("u_src", 0, layer.gl.texture).tex("u_mask", 1, selTex).f("u_alpha", 1f).f("u_invert", 1f)
            maskedShader.drawDoc(docW, docH)
            GlUtil.normalBlend()
        } else {
            copyInto(layer.gl.texture, src)
        }
        return FloatPart(layer, FloatTex(src, rest, GlLayer(docW, docH)))
    }

    /** Tulisan tempelan digambar di teksturnya sendiri; layernya belum berubah sampai transform diterapkan. */
    private fun pasteBegin(cmd: Command.PasteBegin) {
        releaseFloat()
        floats = cmd.strokes.mapNotNull { (id, list) ->
            val layer = (ObjectLayer.of(id)?.let { w -> objectLayer(w).also { it.visible = true } } ?: find(id))?.takeIf { it.type != LayerType.ADJUST } ?: return@mapNotNull null
            if (boundless && layer.type.listed) return@mapNotNull FloatPart(layer, null, added = list)
            val src = GlLayer(docW, docH)
            src.bind()
            for (s in list) drawVector(s, src)
            GlUtil.normalBlend()
            val rest = GlLayer(docW, docH)
            copyInto(layer.gl.texture, rest)
            FloatPart(layer, FloatTex(src, rest, GlLayer(docW, docH)), added = list)
        }
        if (floats.isEmpty()) return
        System.arraycopy(cmd.bounds, 0, floatBounds, 0, 4)
        floatMesh = Mesh.identity(cmd.bounds, 1)
        floatDirty = true
    }

    private fun copySelection(cmd: Command.CopySelection) {
        val list = cmd.layerIds.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }
        if (cmd.whole) {
            val b = list.firstOrNull()?.let(::contentBox) ?: return cmd.callback(emptyMap(), null, null)
            val x = b[0].toInt(); val y = b[1].toInt(); val w = (b[2] - b[0]).toInt(); val h = (b[3] - b[1]).toInt()
            val buf = GlUtil.byteBuffer(w * h * 4)
            list.first().gl.read(x, docH - y - h, w, h, buf)
            val px = ByteArray(w * h * 4).also { buf.get(it) }
            return cmd.callback(emptyMap(), PixelCut(px, w, h, x, y, 0, 0, w, h).bitmap(), b)
        }
        if (!selActive) return cmd.callback(emptyMap(), null, null)
        val strokes = LinkedHashMap<String, List<VectorStroke>>()
        for (l in list) if (l.type.listed) {
            val sel = pickedIn(l)
            if (sel.any { !it.erase }) strokes[l.name] = l.strokes.filter { it in sel }
        }
        InkClip.boundsOf(strokes.values.flatten().filter { !it.erase })?.let { return cmd.callback(strokes, null, it) }

        val cut = cutPixels(list) ?: return cmd.callback(emptyMap(), null, null)
        cmd.callback(emptyMap(), cut.bitmap(), cut.box())
    }

    /** Kotak isi seleksi: goresan yang akan ikut terpilih ditambah piksel di layer gambar. */
    private fun selectionBox(ids: List<String>): FloatArray? {
        if (!selActive) return null
        val list = ids.mapNotNull { find(it) }
        val sel = picked ?: withGroups(list.filter { it.type.listed }.associate { it.id to pickedIn(it) }).also { picked = it }
        publishPicks()
        val seen = sel.values.flatMap { l -> l.filter { !it.erase } }
        val ink = InkClip.boundsOf(seen)
        val pixels = cutPixels(list)?.box()
        if (pixels == null) seen.singleOrNull()?.takeIf { it.obj != null }?.let { return it.quad }
        if (ink == null || pixels == null) return ink ?: pixels
        return floatArrayOf(min(ink[0], pixels[0]), min(ink[1], pixels[1]), max(ink[2], pixels[2]), max(ink[3], pixels[3]))
    }

    /** [sel] beserta semua benda yang sekelompok dengannya. */
    private fun withGroups(sel: Map<String, Set<VectorStroke>>): Map<String, Set<VectorStroke>> {
        val groups = sel.values.flatMapTo(HashSet()) { set -> set.mapNotNull { it.obj?.group } } - 0L
        if (groups.isEmpty()) return sel
        return sel + layers.filter { it.type == LayerType.OBJECT && effectiveVisible(it) }
            .associate { l -> l.id to sel[l.id].orEmpty() + l.strokes.filter { it.obj?.group in groups } }.filterValues { it.isNotEmpty() }
    }

    private fun pickAt(cmd: Command.PickAt): Command.Picked? {
        for (l in layers.asReversed()) {
            if (!effectiveVisible(l)) continue
            if (l.type == LayerType.OBJECT) {
                val s = l.strokes.lastOrNull { it.hit(cmd.x, cmd.y, cmd.reach) } ?: continue
                if (s.obj!!.group != 0L) {
                    val all = withGroups(mapOf(l.id to setOf(s)))
                    picked = all
                    publishPicks()
                    val b = InkClip.boundsOf(all.values.flatten()) ?: continue
                    return Command.Picked(l.id, FrameMath.corners(b), whole = false, locked = s.obj.locked, many = true)
                }
                picked = mapOf(l.id to setOf(s))
                publishPicks()
                return Command.Picked(l.id, s.quad, whole = false, locked = s.obj?.locked == true, thing = true, shape = s.takeIf { it.obj?.shape != null })
            }
            if (l.type == LayerType.VECTOR && l.id in cmd.inkIds) {
                // Tulisan tangan dipilih dengan laso; ketukan hanya untuk bentuk.
                val s = l.strokes.lastOrNull { !it.erase && !it.brush.curve && InkHit.touches(it, cmd.x, cmd.y, cmd.x, cmd.y, cmd.reach) } ?: continue
                val b = s.box ?: continue
                picked = mapOf(l.id to setOf(s))
                return Command.Picked(l.id, FrameMath.corners(b), whole = false, locked = false)
            }
            if (l.type != LayerType.IMAGE || !inkedAt(l, cmd.x, cmd.y, cmd.reach)) continue
            return Command.Picked(l.id, FrameMath.corners(contentBox(l) ?: continue), whole = true, locked = l.locked)
        }
        return null
    }

    private fun inkedAt(l: Layer, x: Float, y: Float, reach: Float): Boolean {
        val x0 = (x - reach).toInt().coerceIn(0, docW); val y0 = (y - reach).toInt().coerceIn(0, docH)
        val w = (x + reach).toInt().coerceIn(0, docW) - x0; val h = (y + reach).toInt().coerceIn(0, docH) - y0
        if (w <= 0 || h <= 0) return false
        val buf = GlUtil.byteBuffer(w * h * 4)
        l.gl.read(x0, docH - y0 - h, w, h, buf)
        return (0 until w * h).any { buf.get(it * 4 + 3).toInt() and 0xFF > SEEN_ALPHA }
    }

    /** Kotak isi layer; dibaca per potongan supaya halaman resolusi tinggi tidak memakan memori sekaligus. */
    private fun contentBox(l: Layer): FloatArray? {
        val buf = GlUtil.byteBuffer(docW * STRIP * 4)
        val row = ByteArray(docW * 4)
        var x0 = docW; var x1 = -1; var y0 = docH; var y1 = -1
        var top = 0
        while (top < docH) {
            val h = min(STRIP, docH - top)
            buf.clear()
            l.gl.read(0, docH - top - h, docW, h, buf)
            for (i in 0 until h) {
                buf.position(i * row.size); buf.get(row)
                val y = top + h - 1 - i
                var a = 0
                while (a < docW && row[a * 4 + 3].toInt() == 0) a++
                if (a == docW) continue
                var b = docW - 1
                while (row[b * 4 + 3].toInt() == 0) b--
                if (a < x0) x0 = a; if (b > x1) x1 = b; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
            top += h
        }
        return if (x1 < 0) null else floatArrayOf(x0.toFloat(), y0.toFloat(), x1 + 1f, y1 + 1f)
    }

    private fun copyObject(cmd: Command.CopyObject) {
        val src = find(cmd.layerId) ?: return
        if (layers.size >= maxLayers) return
        val copy = Layer(UUID.randomUUID().toString(), src.name, GlLayer(docW, docH), src.type)
        copy.opacity = src.opacity; copy.blend = src.blend; copy.group = src.group
        copy.gl.bind()
        GLES20.glDisable(GLES20.GL_BLEND)
        texture.drawRect(src.gl.texture, canvasMvp, cmd.dx.toFloat(), cmd.dy.toFloat(), (docW + cmd.dx).toFloat(), (docH + cmd.dy).toFloat(), 1f, flipV = true)
        GlUtil.normalBlend()
        val writing = activeId
        insertLayer(copy, layers.indexOf(src) + 1)
        activeId = writing
        undo.push(LayerAddEdit(copy, layers.indexOf(copy)))
        revision++
        cmd.callback(copy.id)
    }

    /** Piksel [w] x [h] (baris terbawah dulu) dari pojok dokumen [x], [y]; yang berisi hanya [l], [t] sampai [r], [b]. */
    private class PixelCut(val px: ByteArray, val w: Int, val h: Int, val x: Int, val y: Int, val l: Int, val t: Int, val r: Int, val b: Int) {
        fun box() = floatArrayOf((x + l).toFloat(), (y + t).toFloat(), (x + r).toFloat(), (y + b).toFloat())

        fun bitmap(): Bitmap {
            val cw = r - l
            val out = ByteBuffer.allocateDirect(cw * (b - t) * 4)
            for (row in t until b) out.put(px, ((h - 1 - row) * w + l) * 4, cw * 4)
            out.rewind()
            return Bitmap.createBitmap(cw, b - t, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(out) }
        }
    }

    /** Gabungkan isi seleksi dari layer piksel di [list], lalu cari kotak yang benar-benar berisi. */
    private fun cutPixels(list: List<Layer>): PixelCut? {
        val raster = list.filter { !it.type.listed && it.type != LayerType.ADJUST }
        if (raster.isEmpty()) return null
        val mask = areaMask() ?: return null
        val b = SelectionOps.bounds(mask, docW, docH) ?: return null
        val tmpL = GlLayer(docW, docH)
        tmpL.bind()
        GlUtil.normalBlend()
        for (l in raster) {
            maskedShader.use(canvasMvp).tex("u_src", 0, l.gl.texture).tex("u_mask", 1, selTex).f("u_alpha", l.opacity).f("u_invert", 0f)
            maskedShader.drawDoc(docW, docH)
        }
        val w = (b[2] - b[0]).coerceIn(1, docW - b[0]); val h = (b[3] - b[1]).coerceIn(1, docH - b[1])
        val buf = GlUtil.byteBuffer(w * h * 4)
        tmpL.read(b[0], docH - b[1] - h, w, h, buf)
        tmpL.release()
        val px = ByteArray(w * h * 4).also { buf.get(it) }
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (px[((h - 1 - y) * w + x) * 4 + 3].toInt() != 0) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        return if (x1 < 0) null else PixelCut(px, w, h, b[0], b[1], x0, y0, x1 + 1, y1 + 1)
    }

    private fun buildFloatPreview() {
        val mesh = floatMesh ?: return
        val tri = mesh.triangles(docW, docH)
        for (p in floats.mapNotNull { it.tex }) {
            copyInto(p.rest.texture, p.preview)
            p.preview.bind()
            GlUtil.normalBlend()
            plainShader.use(canvasMvp).tex("u_src", 0, p.src.texture).f("u_alpha", 1f)
            plainShader.drawMesh(tri, tri.size / 4)
        }
    }

    private fun transformCommit(cmd: Command.TransformCommit) {
        val placed = ArrayList<Pair<String, VectorStroke>>()
        val mesh = floatMesh
        if (mesh != null && floats.isNotEmpty()) {
            val inkOnly = floats.all { it.layer.type == LayerType.VECTOR }
            if (!inkOnly) buildFloatPreview()
            val changes = ArrayList<InkChange>()
            val edits = floats.mapTo(ArrayList()) { commitPart(it, mesh, placed, changes) }
            if (trailing) {
                trailing = false
                showSketch(emptyList(), drop = false)
                for ((id, group) in cmd.trail.groupBy({ it.first }, { it.second })) {
                    val layer = find(id) ?: continue
                    val now = group.associateBy { it.seed }
                    swapObjects(layer, layer.strokes.filter { it.obj != null && it.seed in now }.associateWith { now[it.seed] }, 0L)?.let { edits.add(it) }
                }
            }
            undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
            // Satu revisi per perubahan yang dikirim sendiri; lihat SyncSession.inkSink.
            if (inkOnly && changes.isNotEmpty()) changes.forEach { cmd.changes(it); revision++ } else revision++
            if (cmd.pick) picked = placed.groupBy({ it.first }, { it.second }).mapValues { it.value.toHashSet() }
        }
        releaseFloat()
        placed.filter { it.second.obj == null }.takeIf { it.isNotEmpty() }?.let(cmd.moved)
    }

    private fun commitPart(part: FloatPart, mesh: Mesh, log: MutableList<Pair<String, VectorStroke>>, changes: MutableList<InkChange>): Edit {
        val layer = part.layer
        if (layer.type.listed) {
            // Layer vektor: goresannya yang dipindah (bukan piksel), supaya tetap bisa diedit dan tidak hilang saat digambar ulang.
            val before = VectorEdit(layer.id, ArrayList(layer.strokes))
            fun move(s: VectorStroke) = moveStroke(s, mesh).also { log.add(layer.id to it) }
            if (part.added != null) {
                val placed = part.added.map(::move)
                appendVector(layer, placed)
                if (layer.type == LayerType.VECTOR) changes.add(InkChange(layer.id, layer.name, emptyList(), placed))
                return before
            }
            val from = ArrayList<VectorStroke>(); val to = ArrayList<VectorStroke>()
            val all = layer.strokes.map { s -> if (part.picked != null && s !in part.picked) s else move(s).also { from.add(s); to.add(it) } }
            layer.strokes.clear(); layer.strokes.addAll(all)
            redrawStrokes(layer, from + to)
            if (layer.type == LayerType.VECTOR) changes.add(InkChange(layer.id, layer.name, from, to))
            return before
        }
        mesh.bounds(tmp)
        tmp[0] = min(tmp[0], floatBounds[0]); tmp[1] = min(tmp[1], floatBounds[1])
        tmp[2] = max(tmp[2], floatBounds[2]); tmp[3] = max(tmp[3], floatBounds[3])
        val keys = tilesIn(tmp, docW, docH)
        val before = LinkedHashMap<Long, TileSnap>()
        capture(layer.gl, keys, before)
        copyInto(part.tex!!.preview.texture, layer.gl)
        markDirty(layer, keys, false)
        part.added?.forEach { log.add(layer.id to moveStroke(it, mesh)) }
        return PixelEdit(layer.id, before.values.toList())
    }

    private fun moveStroke(s: VectorStroke, mesh: Mesh): VectorStroke {
        val p = FloatArray(2)
        val moved = s.mapPoints { q -> mesh.map(q[0], q[1], p); q[0] = p[0]; q[1] = p[1] }
        if (s.obj != null) return moved
        return moved.let { it.copy(brush = it.brush.copy(size = (it.brush.size * mesh.areaScale()).coerceIn(0.5f * it.brush.px, 2000f)).turned(mesh::turn)) }
    }

    private fun releaseFloat() {
        if (trailing) { trailing = false; showSketch(emptyList()) }
        if (floats.any { it.tex == null }) vectorEpoch++
        floats.forEach { p -> p.tex?.let { it.src.release(); it.rest.release(); it.preview.release() } }
        floats = emptyList()
        floatMesh = null
        compositeDirty = true
    }

    /** Mask seleksi seukuran dokumen. Di papan tulis baru dibuat saat ada layer gambar yang memerlukannya. */
    private fun areaMask(): ByteArray? {
        selMask?.let { return it }
        val a = selArea ?: return null
        val path = Path().apply { moveTo(a[0], a[1]); for (i in 1 until a.size / 2) lineTo(a[i * 2], a[i * 2 + 1]); close() }
        return SelectionOps.pathMask(docW, docH, path, 0f).also { selMask = it; selTex = GlUtil.alphaTexture(it, docW, docH, selTex) }
    }

    /** Goresan [layer] yang termasuk seleksi. */
    private fun pickedIn(layer: Layer): Set<VectorStroke> {
        picked?.let { return it[layer.id].orEmpty() }
        selArea?.let { a ->
            val box = FrameMath.boundsOf(a)
            return layer.strokes.filterTo(HashSet()) { s ->
                s.obj?.locked != true && s.box?.let { SharpZoom.intersects(it, box) } == true && s.share(stepOf(s.box!!)) { x, y -> PenGestures.contains(a, x, y) } >= 0.5f
            }
        }
        val mask = selMask ?: return emptySet()
        return layer.strokes.filterTo(HashSet()) { it.obj?.locked != true && strokeInMask(it, mask) }
    }

    /** Sepanjang garisnya, bukan per titik: garis lurus hanya punya dua titik. */
    private fun stepOf(b: FloatArray) = max(2f, max(b[2] - b[0], b[3] - b[1]) / 64f)

    /** Goresan termasuk seleksi bila sebagian besar garisnya di dalam mask. */
    private fun strokeInMask(s: VectorStroke, mask: ByteArray): Boolean {
        return s.share(stepOf(s.box ?: return false)) { fx, fy ->
            val x = fx.toInt(); val y = fy.toInt()
            x in 0 until docW && y in 0 until docH && mask[y * docW + x].toInt() != 0
        } >= 0.5f
    }

    /** Warna atau tebal goresan terpilih. Warna berlaku di layer pertama yang ada isinya: tinta, atau stabilo bila hanya itu yang terpilih. */
    private fun vectorRestyle(cmd: Command.VectorRestyle): Int {
        val edits = ArrayList<Edit>()
        var count = 0
        var colored = false
        for (id in cmd.layerIds) {
            val layer = find(id)?.takeIf { it.type.listed } ?: continue
            if (layer.type == LayerType.OBJECT) {
                val some = pickedIn(layer).filter { it.obj?.shape != null || it.obj?.text != null && cmd.color != null }
                swapObjects(layer, some.associateWith { s ->
                    var o = cmd.color?.let { ObjectArt.recolored(s.obj!!, it) } ?: s.obj!!
                    o.shape?.let { o = o.copy(shape = it.copy(line = (it.line * cmd.scale).coerceIn(min(MIN_STYLED, it.line), 400f))) }
                    if (o == s.obj) s else s.with(o)
                }, 0L)?.let { edits.add(it); revision++; count += some.size }
                continue
            }
            if (colored) continue
            val next = HashMap<VectorStroke, VectorStroke>()
            for (s in pickedIn(layer)) if (!s.erase) {
                val b = s.brush
                next[s] = s.copy(brush = b.copy(color = cmd.color ?: b.color, size = (b.size * cmd.scale).coerceIn(MIN_STYLED * b.px, 2000f)))
            }
            if (next.isEmpty()) continue
            edits.add(VectorEdit(layer.id, ArrayList(layer.strokes)))
            val from = layer.strokes.filter { it in next }
            val all = layer.strokes.map { next[it] ?: it }
            layer.strokes.clear(); layer.strokes.addAll(all)
            picked = picked?.let { p -> p + (layer.id to p[layer.id].orEmpty().mapTo(HashSet()) { next[it] ?: it }) }
            redrawStrokes(layer, from + next.values)
            cmd.changes(InkChange(layer.id, layer.name, from, from.map(next::getValue)))
            revision++
            count += next.size
            colored = cmd.color != null
        }
        if (edits.isNotEmpty()) undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        return count
    }

    // ---------------------------------------------------------------- filter

    private fun filterBegin(layerId: String) {
        filterEnd(commit = false)
        val layer = find(layerId) ?: return
        if (layer.type == LayerType.ADJUST || layer.type.listed) return
        val backup = GlLayer(docW, docH)
        copyInto(layer.gl.texture, backup)
        filterLayer = layer
        filterBackup = backup
        filterApplied = false
    }

    private fun filterUpdate(type: FilterType, p: FloatArray) {
        val layer = filterLayer ?: return
        val backup = filterBackup ?: return
        val dir = if (type == FilterType.BLUR) max(0.5f, p[0] / 6f) else 1f
        if (type == FilterType.BLUR) {
            val t = filterTmp ?: GlLayer(docW, docH).also { filterTmp = it }
            runFilter(t, type, p, backup.texture, backup.texture, whiteTex, dir / docW, 0f)
            runFilter(layer.gl, type, p, t.texture, backup.texture, selection, 0f, dir / docH)
        } else {
            runFilter(layer.gl, type, p, backup.texture, backup.texture, selection, 1f / docW, 1f / docH)
        }
        filterApplied = true
        touched.add(layer.id)
    }

    private fun runFilter(target: GlLayer, type: FilterType, p: FloatArray, src: Int, orig: Int, mask: Int, dx: Float, dy: Float) {
        target.bind()
        GLES20.glDisable(GLES20.GL_BLEND)
        filterShader.use(canvasMvp).tex("u_src", 0, src).tex("u_orig", 1, orig).tex("u_mask", 2, mask)
            .f("u_mask_layer", 0f).f("u_amount", 1f).f("u_type", type.id.toFloat())
            .f4("u_p", p[0], p[1], p[2], p[3]).f2("u_dir", dx, dy)
        filterShader.drawDoc(docW, docH)
        GlUtil.normalBlend()
    }

    private fun filterEnd(commit: Boolean) {
        val layer = filterLayer
        val backup = filterBackup
        if (layer != null && backup != null) {
            if (commit && filterApplied) {
                val keys = allTiles(docW, docH)
                val before = keys.map { snap(backup, it) }
                markDirty(layer, keys, false)
                undo.push(PixelEdit(layer.id, before))
                revision++
            } else if (filterApplied) {
                copyInto(backup.texture, layer.gl)
                touched.add(layer.id)
            }
        }
        backup?.release(); filterBackup = null
        filterTmp?.release(); filterTmp = null
        filterLayer = null
        filterApplied = false
    }

    // ---------------------------------------------------------------- isi warna & gradien

    private fun fill(cmd: Command.Fill) {
        val layer = find(cmd.layerId) ?: return
        if (layer.type == LayerType.ADJUST || layer.type.listed) return
        val (gl, isMask) = targetOf(layer)
        val tex = GlUtil.alphaTexture(cmd.mask, cmd.w, cmd.h)
        val rect = floatArrayOf(cmd.x.toFloat(), cmd.y.toFloat(), (cmd.x + cmd.w).toFloat(), (cmd.y + cmd.h).toFloat())
        val keys = tilesIn(rect, docW, docH)
        val before = LinkedHashMap<Long, TileSnap>()
        capture(gl, keys, before)
        gl.bind()
        if (layer.alphaLock && !isMask) alphaLockBlend() else GlUtil.normalBlend()
        val c = if (isMask) 0xFFFFFFFF.toInt() else cmd.color
        fillShader.use(canvasMvp).f4("u_color", r(c), gg(c), b(c), a(c)).tex("u_fill", 0, tex).tex("u_sel", 1, selection)
        fillShader.draw(
            floatArrayOf(rect[0], rect[1], rect[2], rect[1], rect[2], rect[3], rect[0], rect[3]),
            floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f),
        )
        GlUtil.normalBlend()
        GlUtil.deleteTexture(tex)
        markDirty(layer, keys, isMask)
        undo.push(PixelEdit(layer.id, before.values.toList(), isMask))
        revision++
    }

    private fun gradient(layerId: String, g: GradientPreview) {
        val layer = find(layerId) ?: return
        if (layer.type == LayerType.ADJUST || layer.type.listed) return
        val (gl, isMask) = targetOf(layer)
        val keys = allTiles(docW, docH)
        val before = LinkedHashMap<Long, TileSnap>()
        capture(gl, keys, before)
        gl.bind()
        if (layer.alphaLock && !isMask) alphaLockBlend() else GlUtil.normalBlend()
        val c = g.color
        gradientShader.use(canvasMvp).f2("u_p0", g.x0, g.y0).f2("u_p1", g.x1, g.y1).f("u_radial", if (g.radial) 1f else 0f)
            .f4("u_color", r(c), gg(c), b(c), a(c)).tex("u_sel", 0, selection)
        gradientShader.drawDoc(docW, docH)
        GlUtil.normalBlend()
        markDirty(layer, keys, isMask)
        undo.push(PixelEdit(layer.id, before.values.toList(), isMask))
        revision++
    }

    // ---------------------------------------------------------------- seleksi, baca piksel, resize

    private fun setSelection(cmd: Command.SetSelection) {
        val mask = cmd.mask
        if (!cmd.keep) picked = null
        selArea = cmd.area
        if (cmd.area != null) {
            selMask = null
            selActive = true
            stamp.selTexture = whiteTex
            return
        }
        if (mask == null || cmd.w != docW || cmd.h != docH) {
            selActive = false
            selMask = null
            picked = null
            if (ready) stamp.selTexture = whiteTex
            return
        }
        selMask = mask
        selTex = GlUtil.alphaTexture(mask, cmd.w, cmd.h, selTex)
        selActive = true
        stamp.selTexture = selTex
    }

    /** Piksel RGBA premultiplied, baris 0 = atas dokumen. */
    private fun readPixels(cmd: Command.ReadPixels) {
        val gl = if (cmd.layerId == null) ensureComposite() else find(cmd.layerId)?.gl ?: return
        if (gl.width != docW) return
        val buf = GlUtil.byteBuffer(docW * docH * 4)
        gl.read(0, 0, docW, docH, buf)
        val raw = ByteArray(docW * docH * 4)
        buf.get(raw)
        val row = docW * 4
        val out = ByteArray(raw.size)
        for (y in 0 until docH) System.arraycopy(raw, (docH - 1 - y) * row, out, y * row, row)
        cmd.callback(out, docW, docH)
    }

    private fun extend(cmd: Command.Extend) {
        if (cmd.width >= docW && cmd.height >= docH) {
            resize(cmd.width, cmd.height, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), grow = true)
            // Garis kertasnya digambar ulang seutuhnya, jadi menyambung di sambungan bagian lama dan baru.
            if (cmd.pattern != null) layers.firstOrNull { it.name == cmd.layer && it.type == LayerType.RASTER }?.let { paintPaper(it, cmd.pattern) }
        }
        cmd.pattern?.recycle()
    }

    /**
     * CV-06: ubah ukuran atau potong canvas. Riwayat undo dikosongkan, kecuali [grow]: halamannya hanya bertambah lebar ke kanan
     * atau ke bawah, jadi setiap langkah masih berlaku di tempat yang sama.
     */
    private fun resize(newW: Int, newH: Int, m: FloatArray, grow: Boolean = false) {
        val w = newW.coerceIn(16, maxTexture)
        val h = newH.coerceIn(16, maxTexture)
        releaseFloat()
        filterEnd(commit = false)
        // Kertas yang diganti sebelum halamannya melebar tidak bisa dikembalikan sebagian.
        val keep = grow && !undo.any { it is PaperEdit }
        if (!keep) { undo.clearAll(); remoteLog.clear() }
        val oldW = docW.toFloat(); val oldH = docH.toFloat()
        val corners = floatArrayOf(0f, 0f, oldW, 0f, oldW, oldH, 0f, oldH)
        val mapped = FloatArray(8)
        for (i in 0 until 4) {
            val x = corners[i * 2]; val y = corners[i * 2 + 1]
            mapped[i * 2] = m[0] * x + m[1] * y + m[2]
            mapped[i * 2 + 1] = m[3] * x + m[4] * y + m[5]
        }
        val mvp = FloatArray(16)
        Matrix.orthoM(mvp, 0, 0f, w.toFloat(), h.toFloat(), 0f, -1f, 1f)
        fun remap(old: GlLayer, white: Boolean): GlLayer {
            val n = GlLayer(w, h)
            if (white) clearWhite(n)
            n.bind()
            GLES20.glDisable(GLES20.GL_BLEND)
            texture.draw(old.texture, mvp, mapped, 1f, flipV = true)
            GlUtil.normalBlend()
            old.release()
            return n
        }
        if (keep) {
            // Layer yang hanya ada di riwayat (sudah dihapus, atau penambahannya diurungkan) ikut melebar.
            val spare = HashSet<Layer>()
            fun widen(e: Edit): Edit = when (e) {
                is PixelEdit -> {
                    val fill: Byte = if (e.mask) -1 else 0
                    PixelEdit(e.layerId, e.tiles.map { it.grown(docW, docH, w, h, fill) }, e.mask).also { it.stamp = e.stamp }
                }
                is LayerAddEdit -> e.also { spare.add(e.layer) }
                is LayerRemoveEdit -> e.also { spare.add(e.layer) }
                is MaskSwapEdit -> e.also { e.mask = e.mask?.let { remap(it, true) } }
                is CompoundEdit -> CompoundEdit(e.edits.map(::widen))
                is VectorEdit, is OrderEdit, is PaperEdit -> e
            }
            undo.rewrite(::widen)
            for (l in spare) if (l !in layers) { if (l.type != LayerType.ADJUST) l.gl = remap(l.gl, false); l.mask?.let { l.mask = remap(it, true) } }
        }
        for (l in layers) {
            if (l.type != LayerType.ADJUST) l.gl = remap(l.gl, false)
            l.mask?.let { l.mask = remap(it, true) }
            if (l.type.listed) {
                val moved = l.strokes.map { s ->
                    val sc = sqrt(m[0] * m[0] + m[3] * m[3])
                    s.mapPoints { p ->
                        val x = p[0]; val y = p[1]
                        p[0] = m[0] * x + m[1] * y + m[2]; p[1] = m[3] * x + m[4] * y + m[5]
                    }.let { if (it.obj != null) it else it.copy(brush = it.brush.copy(size = it.brush.size * sc).turned { v ->
                        val x = v[0]; val y = v[1]
                        v[0] = m[0] * x + m[1] * y; v[1] = m[3] * x + m[4] * y
                    }) }
                }
                l.strokes.clear(); l.strokes.addAll(moved)
            }
        }
        docW = w; docH = h
        Matrix.orthoM(canvasMvp, 0, 0f, docW.toFloat(), docH.toFloat(), 0f, -1f, 1f)
        setDocSize()
        accA?.release(); accA = null
        accB?.release(); accB = null
        composited = null
        setSelection(Command.SetSelection(null, 0, 0))
        for (l in layers) {
            if (l.type.listed) rasterize(l)
            l.dirtyTiles.clear(); l.dirtyMaskTiles.clear()
            if (l.type != LayerType.ADJUST && l.type != LayerType.OBJECT) l.dirtyTiles.addAll(allTiles(docW, docH))
            if (l.mask != null) l.dirtyMaskTiles.addAll(allTiles(docW, docH))
            l.strokesDirty = true
            touched.add(l.id)
        }
        val perLayer = docW.toLong() * docH * 4
        maxLayers = (totalMemBytes / 4 / perLayer - 4).toInt().coerceIn(4, 64)
        resized = true
        paperChanged()
        revision++
    }

    private fun TileSnap.grown(oldW: Int, oldH: Int, newW: Int, newH: Int, fill: Byte): TileSnap {
        val px = ByteArray(data.capacity())
        data.position(0); data.get(px); data.position(0)
        val next = grownTile(px, tileX(key), tileY(key), oldW, oldH, newW, newH, fill)
        return if (next === px) this else TileSnap(key, GlUtil.byteBuffer(next.size).apply { put(next); position(0) })
    }

    // ================================================================ simpan, ekspor, pipet

    /** Susunan layer dan ukuran yang terakhir diserahkan untuk disimpan; null = belum tentu sama dengan berkasnya. */
    private var savedHead: List<Any?>? = null

    private fun head(kept: List<Layer>): List<Any?> = listOf(layerMetas(kept), usedGroups(kept), docW, docH, background)

    /** Grup yang masih punya isi. Yang kosong tetap diingat [groups] selama riwayat urungkan bisa mengembalikan isinya. */
    private fun usedGroups(of: List<Layer>) = groups.values.filter { g -> of.any { it.group == g.id } }

    private fun save(force: Boolean): SaveData? {
        val kept = layers.filterNot { it.blank && it.dirtyTiles.isEmpty() && it.strokes.isEmpty() && it.mask == null }
        kept.forEach { it.blank = false }
        val head = head(kept)
        if (!force && !resized && head == savedHead && kept.none { it.dirtyTiles.isNotEmpty() || it.dirtyMaskTiles.isNotEmpty() || it.strokesDirty }) return null
        val tiles = ArrayList<TileData>()
        val vectors = HashMap<String, List<VectorStroke>>()
        for (layer in kept) {
            if (layer.type != LayerType.ADJUST) for (key in layer.dirtyTiles) tiles.add(tileData(layer, layer.gl, key, false))
            layer.mask?.let { m -> for (key in layer.dirtyMaskTiles) tiles.add(tileData(layer, m, key, true)) }
            if (layer.type.listed && layer.strokesDirty) vectors[layer.id] = ArrayList(layer.strokes)
        }
        // Baru dianggap tersimpan setelah semuanya terbaca; kalau ada yang gagal, simpanan berikutnya membawa semuanya lagi.
        for (layer in kept) { layer.dirtyTiles.clear(); layer.dirtyMaskTiles.clear(); layer.strokesDirty = false }
        val thumb = runCatching { if (boundless) boardImage(boardFrame(), THUMB_SIDE, most = 1.6f) else readTexture(ensureComposite().texture, THUMB_SIDE) }.getOrNull()
        val wasResized = resized
        resized = false
        savedHead = head
        val active = activeId.takeIf { id -> kept.any { it.id == id } } ?: kept.lastOrNull()?.id
        return SaveData(layerMetas(kept), active, tiles, thumb, usedGroups(kept), docW, docH, wasResized, vectors, background)
    }

    private fun saveFailed(data: SaveData) {
        for (t in data.tiles) find(t.layerId)?.let { (if (t.mask) it.dirtyMaskTiles else it.dirtyTiles).add(tileKey(t.tx, t.ty)) }
        for (id in data.vectors.keys) find(id)?.strokesDirty = true
        if (data.resized) resized = true
        savedHead = null
    }

    private fun tileData(layer: Layer, gl: GlLayer, key: Long, mask: Boolean): TileData {
        val s = snap(gl, key)
        val bytes = ByteArray(s.data.capacity())
        s.data.get(bytes)
        var empty = !mask
        if (empty) {
            var i = 3
            while (i < bytes.size) { if (bytes[i].toInt() != 0) { empty = false; break }; i += 4 }
        }
        return TileData(layer.id, tileX(key), tileY(key), if (empty) null else bytes, mask)
    }

    private fun layerMetas(of: List<Layer>) = of.map {
        LayerMeta(it.id, it.name, it.visible, it.opacity, it.locked, it.type, it.blend, it.clip, it.alphaLock,
            it.group, it.mask != null, it.maskEnabled, it.adjust)
    }

    /** Komposit seukuran dokumen. Baris 0 hasil = baris atas dokumen. */
    private fun export(transparent: Boolean): Bitmap? {
        if (docW == 0) return null
        val comp = if (transparent) compositeLayers(layers, withBackground = false) else ensureComposite()
        val bmp = readTexture(comp.texture, max(docW, docH))
        if (transparent) compositeDirty = true
        return bmp
    }

    private fun isBoard() = docW == BoardFrame.SIDE && docH == BoardFrame.SIDE && layers.any { it.name == NotebookStore.PAPER_LAYER || NotebookStore.holdsInk(it.name, it.type) }

    /** Bagian papan tulis yang terisi, untuk gambar mininya. */
    private fun boardFrame(): IntArray {
        var content: FloatArray? = null
        for (l in layers) {
            if (!l.visible || l.name == NotebookStore.PAPER_LAYER || l.type == LayerType.ADJUST) continue
            if (l.type.listed) { l.strokes.forEach { s -> if (!s.erase) s.box?.let { content = BoardFrame.join(content, it) } }; continue }
            val small = readTexture(l.gl.texture, 256)
            val px = ByteArray(small.byteCount).also { small.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(it)) }
            val k = docW / small.width.toFloat()
            PdfExport.bounds(px, small.width, small.height)?.let { b -> content = BoardFrame.join(content, FloatArray(4) { b[it] * k }) }
            small.recycle()
        }
        return BoardFrame.of(content)
    }

    /** Baca [part] (kiri, atas, kanan, bawah) tekstur seukuran dokumen menjadi bitmap dengan sisi terpanjang [maxSide]. */
    private fun readTexture(tex: Int, maxSide: Int): Bitmap {
        val w = docW; val h = docH
        val scale = min(1f, maxSide.toFloat() / max(w, h))
        val tw = max(1, (w * scale).roundToInt())
        val th = max(1, (h * scale).roundToInt())
        val target = GlLayer(tw, th)
        val mvp = FloatArray(16)
        Matrix.orthoM(mvp, 0, 0f, w.toFloat(), 0f, h.toFloat(), -1f, 1f)
        target.bind()
        GLES20.glDisable(GLES20.GL_BLEND)
        if (scale < 1f) shrink.draw(tex, mvp, docW.toFloat(), docH.toFloat(), 1f / scale)
        else texture.drawRect(tex, mvp, 0f, 0f, docW.toFloat(), docH.toFloat(), 1f, flipV = true)
        GlUtil.normalBlend()
        val buf = GlUtil.byteBuffer(tw * th * 4)
        target.read(0, 0, tw, th, buf)
        target.release()
        return Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }
    }

    private fun updateThumbnails() {
        if (touched.isEmpty()) return
        for (id in touched) {
            val layer = find(id) ?: continue
            if (layer.type == LayerType.ADJUST) { thumbs.remove(id); continue }
            val tex = if (editMask && id == activeId && layer.mask != null) layer.mask!!.texture else layer.gl.texture
            thumbs[id] = readTexture(tex, 96)
        }
        thumbVersion++
        touched.clear()
    }

    /** CL-02: warna komposit di titik dokumen (mengikuti blend mode dan adjustment). */
    private fun sample(x: Float, y: Float): Int {
        if (boundless) {
            val l = floor(x).toInt() - 1; val t = floor(y).toInt() - 1
            return boardImage(intArrayOf(l, t, l + 3, t + 3), 24).let { b -> b.getPixel(((x - l) * 8).toInt().coerceIn(0, 23), ((y - t) * 8).toInt().coerceIn(0, 23)).also { b.recycle() } or (0xFF shl 24) }
        }
        val comp = ensureComposite()
        val px = x.toInt().coerceIn(0, docW - 1)
        val py = y.toInt().coerceIn(0, docH - 1)
        val one = GlUtil.byteBuffer(4)
        comp.read(px, docH - 1 - py, 1, 1, one)
        val r = one.get(0).toInt() and 0xFF
        val g = one.get(1).toInt() and 0xFF
        val b = one.get(2).toInt() and 0xFF
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun publishState() {
        vectorInk = layers.filter { it.type.listed }.associate { it.id to ArrayList(it.strokes) }
        _state.value = DocState(
            ready = docW > 0,
            width = docW,
            height = docH,
            layers = layers.asReversed().map {
                LayerInfo(it.id, it.name, it.visible, it.opacity, it.locked, it.type, thumbs[it.id], thumbVersion,
                    it.blend, it.clip, it.alphaLock, it.group, it.mask != null, it.maskEnabled, it.adjust, it.strokes.size)
            },
            groups = usedGroups(layers),
            activeLayerId = activeId,
            editingMask = editMask,
            canUndo = undo.canUndo,
            canRedo = undo.canRedo,
            maxLayers = maxLayers,
            placingImage = placeImage != null,
            paper = paperVersion,
            background = background,
            transforming = floats.isNotEmpty(),
            filtering = filterLayer != null,
            selectionActive = selActive,
            revision = revision,
            page = pageId,
        )
    }

    companion object {
        /** Zoom (piksel layar per piksel dokumen) mulai detail tajam. */
        const val SHARP_MIN_SCALE = 1.25f
        /** Layer vektor yang digambar tajam sekaligus (tiap layer memakai satu tekstur seukuran layar). */
        const val SHARP_MAX_LAYERS = 3
        /** Bagian waktu satu bingkai untuk mencicil gambar goresan, dan batas bebannya; lihat [budget]. */
        private const val FRAME_SHARE_MS = 5f
        private const val LEAST_BUDGET = 3_000f
        private const val MOST_BUDGET = 60_000f
        private const val MEASURE_MS = 4_000L
        private const val MAX_SPARES = 2
        /** Sisi terpanjang gambar kecil seluruh isi papan, dan ketajaman yang masih cukup untuk peta mininya. */
        private const val FAR_SIDE = 1536f
        private const val FAR_ENOUGH = 0.6f
        /** Permintaan gambar yang tidak dijawab selama ini dianggap hilang. */
        private const val LOST_MS = 400L
        /** Titik atau garis papan yang lebih rapat dari ini di layar dijarangkan. */
        private const val SHEET_DP = 13f
        private const val DAB = 512
        private const val SHADOW_ZOOM = 0.6f
        /** Riwayat urungkan halaman yang disimpan di memori. */
        private const val PARKED_UNDO_BYTES = 64L * 1024 * 1024
        /** Goresan kolaborator yang diingat untuk digambar ulang sesudah undo (sekitar riwayat undo 80 langkah). */
        private const val MAX_REMOTE_LOG = 2000
        private val ZERO_UV = FloatArray(8)
        private val UNIT_UV = floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f)
        /** Enam verteks satu ruas garis: bit 0 = ujung, bit 1 = sisi. */
        private val LINE_QUAD = intArrayOf(0, 1, 3, 0, 3, 2)
        /** Baris yang dibaca sekaligus saat mencari kotak isi layer. */
        private const val STRIP = 256
        /** Alpha (0..255) yang dianggap gambar saat diketuk; bayangan tipis di pinggirnya tidak dihitung. */
        private const val SEEN_ALPHA = 24
        /** Goresan yang ditipiskan berkali-kali tetap terlihat. */
        private const val MIN_STYLED = 0.8f
        private const val LINE_DP = 1.5f
        private const val HANDLE_DP = 6.5f
        private const val SIDE_DP = 5f
        private const val PORT_DP = 3.5f
        const val PIN_DP = 30f
        /** Layer halaman buku yang isinya tetap terlihat di atas foto dan teks. */
        private val WRITING = setOf("Tinta", "Stabilo", "Lukisan")
        private val PIN_DONE = floatArrayOf(0.45f, 0.47f, 0.52f)
        private const val SHADOW_ALPHA = 0.20f
        /** Turunnya bayangan dan lebar garis rapat di tepi kertas, terhadap lebar bayangan. */
        private const val SHADOW_DROP = 0.14f
        private const val SHADOW_NEAR = 0.12f

        private fun r(c: Int) = ((c shr 16) and 0xFF) / 255f
        private fun gg(c: Int) = ((c shr 8) and 0xFF) / 255f
        private fun b(c: Int) = (c and 0xFF) / 255f
        private fun a(c: Int) = ((c ushr 24) and 0xFF) / 255f
    }
}
