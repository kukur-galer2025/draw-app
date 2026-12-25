package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.SystemClock
import androidx.graphics.lowlatency.BufferInfo
import androidx.graphics.lowlatency.GLFrontBufferedRenderer
import androidx.graphics.opengl.egl.EGLManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

/** Perintah yang diproses di thread GL saat layer multi-buffer digambar. */
sealed interface Command {
    class Open(val data: DocumentData) : Command
    /** [record] = false untuk goresan dari kolaborator: tidak masuk riwayat undo lokal. */
    class Commit(val stroke: Stroke, val record: Boolean = true) : Command
    class VectorAdd(val layerId: String, val strokes: List<VectorStroke>) : Command
    class VectorErase(val layerId: String, val points: FloatArray, val radius: Float) : Command
    class VectorEditAt(val layerId: String, val x: Float, val y: Float, val radius: Float, val op: VectorOp, val callback: (Boolean) -> Unit) : Command
    /** Ubah warna goresan vektor di dalam seleksi, di layer pertama dari [layerIds] yang punya. [callback] = jumlah goresan yang diubah. */
    class VectorRecolorSelection(val layerIds: List<String>, val color: Int, val callback: (Int) -> Unit) : Command
    class DirectBegin(val layerId: String, val kind: DirectKind) : Command
    class DirectStamps(val stamps: StampList, val brush: BrushSettings) : Command
    data object DirectEnd : Command
    data object Undo : Command
    data object Redo : Command
    class AddLayer(val name: String?, val type: LayerType = LayerType.RASTER, val adjust: Adjustment? = null) : Command
    class DeleteLayers(val ids: List<String>) : Command
    class DuplicateLayer(val id: String) : Command
    class MoveLayers(val ids: List<String>, val delta: Int) : Command
    class SetActive(val id: String) : Command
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
    class PlaceCommit(val name: String, val addLayerAbove: Boolean) : Command
    data object PlaceCancel : Command
    /** [alsoIds] = layer lain yang isinya di dalam seleksi ikut bergerak (stabilo bersama tinta). */
    class TransformBegin(val layerId: String, val bounds: FloatArray, val useSelection: Boolean, val alsoIds: List<String> = emptyList()) : Command
    class TransformUpdate(val mesh: Mesh) : Command
    /** [moved] menerima goresan yang dipindah atau ditempel, per layer, di posisi barunya (thread GL). */
    class TransformCommit(val moved: (List<Pair<String, VectorStroke>>) -> Unit = {}) : Command
    /** Salin isi seleksi dari [layerIds] (layer vektor sebagai goresan, lainnya sebagai gambar). */
    class CopySelection(val layerIds: List<String>, val callback: (Map<String, List<VectorStroke>>, Bitmap?, FloatArray?) -> Unit) : Command
    /** Goresan yang ditempel melayang dulu seperti transform; baru masuk ke layernya saat [TransformCommit]. */
    class PasteBegin(val strokes: Map<String, List<VectorStroke>>, val bounds: FloatArray) : Command
    data object TransformCancel : Command
    class FilterBegin(val layerId: String) : Command
    class FilterUpdate(val type: FilterType, val p: FloatArray) : Command
    data object FilterCommit : Command
    data object FilterCancel : Command
    class Fill(val layerId: String, val mask: ByteArray, val x: Int, val y: Int, val w: Int, val h: Int, val color: Int) : Command
    class Gradient(val layerId: String, val g: GradientPreview) : Command
    class SetSelection(val mask: ByteArray?, val w: Int, val h: Int) : Command
    class ReadPixels(val layerId: String?, val callback: (ByteArray, Int, Int) -> Unit) : Command
    /** [matrix] = 9 nilai android Matrix dari dokumen lama ke dokumen baru. */
    class Resize(val width: Int, val height: Int, val matrix: FloatArray) : Command
    class LoadTip(val id: String, val alpha: ByteArray, val w: Int, val h: Int) : Command
    class Save(val callback: (SaveData) -> Unit) : Command
    class Export(val transparent: Boolean, val callback: (Bitmap?) -> Unit) : Command
    class Sample(val x: Float, val y: Float, val callback: (Int) -> Unit) : Command
    class Snapshot(val maxSide: Int, val callback: (Bitmap) -> Unit) : Command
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
) : GLFrontBufferedRenderer.Callback<FrontEvent> {

    val commands = ConcurrentLinkedQueue<Command>()

    private val _state = MutableStateFlow(DocState())
    val state: StateFlow<DocState> = _state

    /** Matriks dokumen -> view (kolom mayor 4x4), diganti utuh oleh thread UI. */
    @Volatile var viewGl: FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    /** CL-05: pratinjau hitam putih. */
    @Volatile var grayscale = false
    /** CL-07: perkiraan hasil cetak CMYK. */
    @Volatile var proof = false
    /** TL-05: pratinjau pola berulang 3x3. */
    @Volatile var patternPreview = false
    /** Garis bantu (x0, y0, x1, y1 per garis) di koordinat dokumen. */
    @Volatile var guideLines = FloatArray(0)
    /** Kotak terisi di atas gambar (selotip penutup): stride 8 = l, t, r, b, merah, hijau, biru, alfa (0..1). */
    @Volatile var overlayRects = FloatArray(0)
    /** Pegangan titik (x, y) di koordinat dokumen, misalnya titik hilang perspektif. */
    @Volatile var guideHandles = FloatArray(0)
    @Volatile var gradientPreview: GradientPreview? = null

    // Program
    private var ready = false
    private lateinit var stamp: StampProgram
    private lateinit var texture: TextureProgram
    private lateinit var compositeShader: CompositeShader
    private lateinit var maskedShader: MaskedShader
    private lateinit var fillShader: FillShader
    private lateinit var gradientShader: GradientShader
    private lateinit var filterShader: FilterShader
    private lateinit var dabShader: DabShader
    private lateinit var overlayShader: SelectionOverlayShader
    private lateinit var screenShader: ScreenShader
    private lateinit var solidShader: SolidShader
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
    private val undo = UndoManager(releaseLayer = { it.release() }, clock = { editClock })

    /**
     * Buku bersama: undo/redo mengembalikan tile utuh, jadi goresan kolaborator yang mendarat di tile itu
     * sesudahnya ikut hilang. Goresan mereka dicatat dengan jam edit supaya bisa digambar ulang.
     */
    private class RemoteStroke(val stamp: Long, val stroke: Stroke, val keys: Set<Long>)
    private var editClock = 0L
    private val remoteLog = ArrayDeque<RemoteStroke>()
    private var directStamp = -1L
    private var revision = 0
    private var resized = false

    // Komposit
    private var accA: GlLayer? = null
    private var accB: GlLayer? = null
    private var composited: GlLayer? = null
    private var compositeDirty = true
    /** [composited] hanya berisi layer di bawah indeks ini (sisanya digambar langsung di layar); -1 = komposit lengkap. */
    private var compositedSplit = -1
    private var compositedSplitLayer: Layer? = null

    /** Detail tajam satu layer vektor: goresan yang terlihat digambar ulang di resolusi layar saat di-zoom. */
    private class Detail {
        var gl: GlLayer? = null
        val mvp = FloatArray(16)
        var epoch = -1
        var count = 0
        var ok = false
        var used = false
    }
    private val details = HashMap<Layer, Detail>()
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

    /** [added] = goresan yang ditempel dan belum ada di layernya; null = isi layer yang sedang dipindah. */
    private class FloatPart(val layer: Layer, val src: GlLayer, val rest: GlLayer, val preview: GlLayer, val added: List<VectorStroke>? = null)
    /** Layer yang sedang melayang bersama; kosong = tidak ada transform. */
    private var floats: List<FloatPart> = emptyList()
    private var floatMesh: Mesh? = null
    private var floatBounds = FloatArray(4)
    /** Salinan mask seleksi saat transform dimulai (untuk memilih goresan vektor yang ikut bergeser). */
    private var floatSelMask: ByteArray? = null
    /** Mask seleksi aktif di CPU (null = tanpa seleksi). */
    private var selMask: ByteArray? = null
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
        stamp = StampProgram(GlUtil.grainTexture(), GlUtil.dualTexture(), whiteTex)
        texture = TextureProgram()
        compositeShader = CompositeShader()
        maskedShader = MaskedShader()
        fillShader = FillShader()
        gradientShader = GradientShader()
        filterShader = FilterShader()
        dabShader = DabShader()
        overlayShader = SelectionOverlayShader()
        screenShader = ScreenShader()
        solidShader = SolidShader()
        plainShader = PlainShader()
        maxTexture = GlUtil.maxTextureSize()
        ready = true
    }

    private val selection get() = if (selActive) selTex else whiteTex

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
        if (needsRedraw) {
            var any = false
            if (hasLastPredicted) { System.arraycopy(lastPredicted, 0, dirty, 0, 4); any = true }
            if (param.newStamps.bounds(tmp)) any = union(any)
            if (predicted != null && predicted.bounds(tmp)) any = union(any)
            if (any) {
                setScissor(dirty, combined, bufferInfo)
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                stamp.draw(current, 0, current.size, bufferMvp, brush, param.alphaScale, dirty)
                stamp.draw(param.newStamps, 0, param.newStamps.size, bufferMvp, brush, param.alphaScale, dirty)
                if (predicted != null) stamp.draw(predicted, 0, predicted.size, bufferMvp, brush, param.alphaScale, dirty)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            }
        } else {
            stamp.draw(param.newStamps, 0, param.newStamps.size, bufferMvp, brush, param.alphaScale)
        }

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
        val changed = processCommands()

        SharpZoom.screenProjection(proj, bufferInfo.width, bufferInfo.height)
        Matrix.multiplyMM(combined, 0, transform, 0, viewGl, 0)
        Matrix.multiplyMM(bufferMvp, 0, proj, 0, combined, 0)
        val split = if (docW > 0) sharpSplit(combined) else -1
        val comp = if (docW > 0) ensureComposite(split) else null

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bufferInfo.frameBufferId)
        GLES20.glViewport(0, 0, bufferInfo.width, bufferInfo.height)
        val s = surround
        GLES20.glClearColor(((s shr 16) and 0xFF) / 255f, ((s shr 8) and 0xFF) / 255f, (s and 0xFF) / 255f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (comp != null) drawScreen(comp, bufferMvp, split, bufferInfo)
        GlUtil.checkError("multi-buffer")

        // Saat operasi langsung aktif, thumbnail dan state UI ditunda sampai pen diangkat.
        if (changed && directLayer == null) {
            updateThumbnails()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bufferInfo.frameBufferId)
            publishState()
        }
    }

    private fun drawScreen(comp: GlLayer, mvp: FloatArray, split: Int = -1, info: BufferInfo? = null) {
        val w = docW.toFloat(); val h = docH.toFloat()
        GlUtil.normalBlend()
        val sh = screenShader
        val offsets = if (patternPreview) listOf(-1, 0, 1) else listOf(0)
        for (oy in offsets) for (ox in offsets) {
            val l = ox * w; val t = oy * h
            sh.use(mvp).tex("u_src", 0, comp.texture)
                .f("u_gray", if (grayscale) 1f else 0f).f("u_proof", if (proof) 1f else 0f)
                .f("u_alpha", if (ox == 0 && oy == 0) 1f else 0.92f)
            sh.draw(floatArrayOf(l, t, l + w, t, l + w, t + h, l, t + h), floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f))
        }
        details.values.forEach { it.used = false }
        if (split >= 0 && info != null) {
            // Layer di atas komposit digambar satu per satu dengan blend-nya; layer vektor di resolusi layar.
            for (i in split until layers.size) {
                val l = layers[i]
                if (!effectiveVisible(l)) continue
                val opacity = effectiveOpacity(l)
                if (opacity <= 0.001f) continue
                val tex = if (l.type == LayerType.VECTOR) buildDetail(l, mvp, info.width, info.height) else 0
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, info.frameBufferId)
                GLES20.glViewport(0, 0, info.width, info.height)
                GlUtil.screenBlend(l.blend)
                // Terlalu banyak goresan terlihat (atau layer raster): pakai gambar layer biasa.
                if (tex != 0) texture.drawRect(tex, identityMvp, -1f, 1f, 1f, -1f, opacity, flipV = true)
                else texture.drawRect(layerTex(l), mvp, 0f, 0f, w, h, opacity, flipV = true)
            }
            GlUtil.normalBlend()
        }
        // Detail layer yang tidak lagi digambar tajam dilepas supaya memori kembali.
        if (details.isNotEmpty()) details.entries.removeAll { (_, d) -> if (!d.used) { d.gl?.release(); true } else false }
        // Selama isinya dipindah, arsir area lama hanya menutupi tujuan.
        if (selActive && floats.isEmpty()) {
            overlayShader.use(mvp).tex("u_mask", 0, selTex)
            overlayShader.drawDoc(docW, docH)
        }
        gradientPreview?.let { g ->
            gradientShader.use(mvp).f2("u_p0", g.x0, g.y0).f2("u_p1", g.x1, g.y1).f("u_radial", if (g.radial) 1f else 0f)
                .f4("u_color", r(g.color), gg(g.color), b(g.color), a(g.color)).tex("u_sel", 0, selection)
            gradientShader.drawDoc(docW, docH)
        }
        drawOverlayRects(mvp)
        placeImage?.let { texture.draw(it.texture, mvp, placementCorners(it), placeOpacity, flipV = false) }
        drawGuides(mvp)
    }

    private fun drawOverlayRects(mvp: FloatArray) {
        val r = overlayRects
        if (r.isEmpty()) return
        GlUtil.normalBlend()
        var i = 0
        while (i + 7 < r.size) {
            val l = r[i]; val t = r[i + 1]; val rt = r[i + 2]; val b = r[i + 3]
            solidShader.use(mvp).f4("u_color", r[i + 4], r[i + 5], r[i + 6], r[i + 7])
            solidShader.draw(floatArrayOf(l, t, rt, t, rt, b, l, b), ZERO_UV)
            i += 8
        }
    }

    private fun drawGuides(mvp: FloatArray) {
        val lines = guideLines
        val handles = guideHandles
        if (lines.isEmpty() && handles.isEmpty()) return
        val v = viewGl
        val scale = sqrt(v[0] * v[0] + v[1] * v[1]).coerceAtLeast(0.0001f)
        // Kuningan tua #A57C2B: minimal 3,7:1 di kertas putih, krem, maupun hitam.
        val half = 1.2f / scale
        GlUtil.normalBlend()
        var i = 0
        while (i + 3 < lines.size) {
            val x0 = lines[i]; val y0 = lines[i + 1]; val x1 = lines[i + 2]; val y1 = lines[i + 3]
            val len = hypot(x1 - x0, y1 - y0)
            if (len > 0.001f) {
                val nx = -(y1 - y0) / len * half; val ny = (x1 - x0) / len * half
                solidShader.use(mvp).f4("u_color", 0.647f, 0.486f, 0.169f, 0.9f)
                solidShader.draw(floatArrayOf(x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, x0 - nx, y0 - ny), ZERO_UV)
            }
            i += 4
        }
        val hs = 9f / scale
        i = 0
        while (i + 1 < handles.size) {
            val x = handles[i]; val y = handles[i + 1]
            solidShader.use(mvp).f4("u_color", 1f, 1f, 1f, 0.95f)
            solidShader.draw(floatArrayOf(x - hs, y - hs, x + hs, y - hs, x + hs, y + hs, x - hs, y + hs), ZERO_UV)
            val hi = hs * 0.6f
            solidShader.use(mvp).f4("u_color", 0.647f, 0.486f, 0.169f, 1f)
            solidShader.draw(floatArrayOf(x - hi, y - hi, x + hi, y - hi, x + hi, y + hi, x - hi, y + hi), ZERO_UV)
            i += 2
        }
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
     * Hanya blend normal/multiply/screen tanpa mask/clipping yang bisa digambar langsung; layer di bawah batas itu
     * masuk komposit seperti biasa. -1 = tidak ada layer vektor yang bisa digambar tajam.
     */
    private fun sharpSplit(docToScreen: FloatArray): Int {
        if (patternPreview || grayscale || proof) return -1
        if (SharpZoom.scale(docToScreen) < SHARP_MIN_SCALE) return -1
        var split = -1
        var vectors = 0
        for (i in layers.indices.reversed()) {
            val l = layers[i]
            if (!effectiveVisible(l) || effectiveOpacity(l) <= 0.001f) continue
            if (floats.any { it.layer === l } || l === filterLayer || l === directLayer) break
            if (!SharpZoom.screenBlendable(l.type, l.blend, l.clip, l.mask != null && l.maskEnabled)) break
            if (l.type == LayerType.VECTOR) {
                if (vectors == SHARP_MAX_LAYERS) break
                vectors++
                split = i
            }
        }
        return split
    }

    private fun intersects(b: FloatArray, r: FloatArray) = SharpZoom.intersects(b, r)

    /**
     * Gambar goresan [layer] yang terlihat ke tekstur seukuran layar memakai [mvp] layar, jadi garis tetap
     * tajam berapa pun zoom-nya. Goresan yang baru ditambah digambar susulan tanpa mengulang semuanya.
     * Kembalikan 0 kalau goresan terlihat terlalu banyak (pemanggil memakai gambar layer biasa).
     */
    private fun buildDetail(layer: Layer, mvp: FloatArray, w: Int, h: Int): Int {
        val det = details.getOrPut(layer) { Detail() }
        det.used = true
        var d = det.gl
        if (d == null || d.width != w || d.height != h) {
            d?.release()
            d = GlLayer(w, h); det.gl = d; det.epoch = -1
        }
        val sameView = det.epoch == vectorEpoch && det.mvp.contentEquals(mvp)
        val strokes = layer.strokes
        if (sameView && det.count == strokes.size) return if (det.ok) d.texture else 0
        if (!SharpZoom.visibleRect(mvp, visRect)) return 0
        val from = if (sameView && det.ok && det.count < strokes.size) det.count else 0
        if (from == 0) {
            var visible = 0
            for (s in strokes) if (s.bounds(tmp) && intersects(tmp, visRect)) visible++
            System.arraycopy(mvp, 0, det.mvp, 0, 16)
            det.epoch = vectorEpoch; det.count = strokes.size
            det.ok = visible <= SHARP_MAX_STROKES
            if (!det.ok) return 0
            d.clear()
        } else d.bind()
        for (i in from until strokes.size) {
            val s = strokes[i]
            if (!s.bounds(tmp) || !intersects(tmp, visRect)) continue
            if (s.erase) GlUtil.eraseBlend() else GlUtil.normalBlend()
            val st = s.stamps()
            stamp.draw(st, 0, st.size, mvp, s.brush, clip = visRect, useSelection = false)
        }
        GlUtil.normalBlend()
        det.count = strokes.size
        return d.texture
    }

    private fun ensureAcc() {
        if (accA == null) accA = GlLayer(docW, docH)
        if (accB == null) accB = GlLayer(docW, docH)
    }

    private fun groupOf(l: Layer) = l.group?.let { groups[it] }

    private fun effectiveVisible(l: Layer) = l.visible && (groupOf(l)?.visible ?: true)

    private fun effectiveOpacity(l: Layer) = l.opacity * (groupOf(l)?.opacity ?: 1f)

    private fun layerTex(l: Layer): Int =
        floats.firstOrNull { it.layer === l }?.preview?.texture ?: l.gl.texture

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
            val quiet = cmd is Command.DirectStamps || cmd is Command.PlaceUpdate || cmd is Command.Sample ||
                cmd is Command.TransformUpdate || cmd is Command.FilterUpdate || cmd is Command.Snapshot ||
                cmd is Command.ReadPixels || cmd is Command.LoadTip || cmd is Command.CopySelection
            if (!quiet) changed = true
            if (docW == 0 && cmd !is Command.Open && cmd !is Command.LoadTip) continue
            if (cmd !is Command.Sample && cmd !is Command.Snapshot && cmd !is Command.ReadPixels && cmd !is Command.CopySelection &&
                cmd !is Command.Save && cmd !is Command.Export && cmd !is Command.LoadTip) compositeDirty = true
            when (cmd) {
                is Command.Open -> open(cmd.data)
                is Command.Commit -> commitStroke(cmd.stroke, cmd.record)
                is Command.VectorAdd -> vectorAdd(cmd.layerId, cmd.strokes)
                is Command.VectorErase -> vectorErase(cmd.layerId, cmd.points, cmd.radius)
                is Command.VectorEditAt -> cmd.callback(vectorEditAt(cmd))
                is Command.VectorRecolorSelection -> cmd.callback(cmd.layerIds.firstNotNullOfOrNull { id -> vectorRecolorSelection(id, cmd.color).takeIf { it > 0 } } ?: 0)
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
                Command.Undo -> undo.popUndo()?.let { undo.pushRedo(undoEdit(it)); replayRemote(it); revision++ }
                Command.Redo -> undo.popRedo()?.let { undo.pushUndoFromRedo(redoEdit(it)); replayRemote(it); revision++ }
                is Command.AddLayer -> addLayer(cmd.name, cmd.type, cmd.adjust)
                is Command.DeleteLayers -> deleteLayers(cmd.ids)
                is Command.DuplicateLayer -> duplicateLayer(cmd.id)
                is Command.MoveLayers -> moveLayers(cmd.ids, cmd.delta)
                is Command.SetActive -> find(cmd.id)?.let {
                    activeId = cmd.id
                    if (it.mask == null) editMask = false
                }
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
                is Command.Ungroup -> {
                    groups.remove(cmd.groupId)
                    layers.forEach { if (it.group == cmd.groupId) it.group = null }
                }
                is Command.SetGroupProps -> groups[cmd.groupId]?.let { g ->
                    groups[g.id] = g.copy(
                        name = cmd.name ?: g.name, visible = cmd.visible ?: g.visible,
                        opacity = cmd.opacity?.coerceIn(0f, 1f) ?: g.opacity, collapsed = cmd.collapsed ?: g.collapsed,
                    )
                }
                is Command.MergeDown -> mergeDown(cmd.id)
                is Command.MergeLayers -> mergeLayers(cmd.ids.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }, null)
                Command.Flatten -> mergeLayers(layers.toList(), "Gabungan")
                is Command.PlaceBegin -> {
                    placeImage?.release()
                    placeImage = GlImage(cmd.bitmap)
                    cmd.bitmap.recycle()
                    placeMatrix = cmd.matrix
                    placeOpacity = 1f
                }
                is Command.PlaceUpdate -> { placeMatrix = cmd.matrix; placeOpacity = cmd.opacity }
                is Command.PlaceCommit -> placeCommit(cmd.name, cmd.addLayerAbove)
                Command.PlaceCancel -> { placeImage?.release(); placeImage = null }
                is Command.TransformBegin -> transformBegin(cmd)
                is Command.TransformUpdate -> { floatMesh = cmd.mesh; floatDirty = true }
                is Command.TransformCommit -> transformCommit(cmd.moved)
                is Command.CopySelection -> copySelection(cmd)
                is Command.PasteBegin -> pasteBegin(cmd)
                Command.TransformCancel -> releaseFloat()
                is Command.FilterBegin -> filterBegin(cmd.layerId)
                is Command.FilterUpdate -> filterUpdate(cmd.type, cmd.p)
                Command.FilterCommit -> filterEnd(commit = true)
                Command.FilterCancel -> filterEnd(commit = false)
                is Command.Fill -> fill(cmd)
                is Command.Gradient -> gradient(cmd.layerId, cmd.g)
                is Command.SetSelection -> setSelection(cmd.mask, cmd.w, cmd.h)
                is Command.ReadPixels -> readPixels(cmd)
                is Command.Resize -> resize(cmd.width, cmd.height, cmd.matrix)
                is Command.LoadTip -> {
                    val old = stamp.tips[cmd.id] ?: 0
                    stamp.tips[cmd.id] = GlUtil.alphaTexture(cmd.alpha, cmd.w, cmd.h, old)
                }
                is Command.Save -> cmd.callback(save())
                is Command.Export -> cmd.callback(export(cmd.transparent))
                is Command.Sample -> cmd.callback(sample(cmd.x, cmd.y))
                is Command.Snapshot -> cmd.callback(readTexture(ensureComposite().texture, cmd.maxSide))
            }
        }
        return changed
    }

    private fun find(id: String?): Layer? = layers.firstOrNull { it.id == id }
    private fun active(): Layer? = find(activeId)

    private fun newLayerName(prefix: String = "Layer"): String {
        val used = layers.mapNotNull { it.name.removePrefix("$prefix ").toIntOrNull() }
        return "$prefix ${(used.maxOrNull() ?: 0) + 1}"
    }

    private fun newGl(type: LayerType) = if (type == LayerType.ADJUST) GlLayer(1, 1) else GlLayer(docW, docH)

    private fun open(data: DocumentData) {
        placeImage?.release(); placeImage = null
        releaseFloat()
        filterBackup?.release(); filterBackup = null; filterLayer = null
        filterTmp?.release(); filterTmp = null
        undo.clearAll()
        remoteLog.clear()
        layers.forEach { it.release() }
        layers.clear()
        groups.clear()
        thumbs.clear()
        accA?.release(); accA = null
        accB?.release(); accB = null
        composited = null
        compositedSplit = -1
        compositedSplitLayer = null
        details.values.forEach { it.gl?.release() }
        details.clear()
        vectorEpoch++
        val meta = data.meta
        docW = min(meta.width, maxTexture)
        docH = min(meta.height, maxTexture)
        background = meta.background
        GlUtil.deleteTexture(bgTex)
        bgTex = GlUtil.solidTexture(background)
        Matrix.orthoM(canvasMvp, 0, 0f, docW.toFloat(), docH.toFloat(), 0f, -1f, 1f)
        setDocSize()
        val perLayer = docW.toLong() * docH * 4
        maxLayers = (totalMemBytes / 4 / perLayer - 4).toInt().coerceIn(4, 64)
        setSelection(null, 0, 0)
        editMask = false
        resized = false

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
            if (l.type == LayerType.ADJUST && !t.mask) continue
            val px = t.pixels ?: continue
            val r = TileRect(docW, docH, t.tx, t.ty)
            if (px.size != r.w * r.h * 4) continue
            val buf = GlUtil.byteBuffer(px.size).put(px)
            target.write(r.x, r.glY, r.w, r.h, buf)
        }
        // Layer vektor digambar ulang dari goresannya (tile hasil gabung sinkron bisa berbeda dari goresan).
        // Tidak menandai perubahan, jadi membuka halaman tidak dianggap mengubahnya.
        for (l in layers) if (l.type == LayerType.VECTOR && l.strokes.isNotEmpty()) {
            l.gl.clear(); l.gl.bind()
            for (s in l.strokes) drawVector(s)
            GlUtil.normalBlend()
        }
        activeId = find(meta.activeLayerId)?.id ?: layers.last().id
        touched.addAll(layers.map { it.id })
        compositeDirty = true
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
        if (mask) layer.dirtyMaskTiles.addAll(keys) else layer.dirtyTiles.addAll(keys)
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

    private fun commitStroke(stroke: Stroke, record: Boolean = true) {
        val layer = find(stroke.layerId) ?: return
        if (layer.type == LayerType.VECTOR) {
            if (stroke.erase) {
                vectorErase(layer.id, stroke.points, stroke.brush.size * 0.5f, record)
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
        gl.bind()
        when {
            stroke.erase -> GlUtil.eraseBlend()
            layer.alphaLock && !isMask -> alphaLockBlend()
            else -> GlUtil.normalBlend()
        }
        stamp.draw(stroke.stamps, 0, stroke.stamps.size, canvasMvp, stroke.brush,
            colorOverride = if (isMask) 0xFFFFFFFF.toInt() else null)
        GlUtil.normalBlend()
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
        if (layer.type == LayerType.VECTOR || layer.type == LayerType.ADJUST) return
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
                stamp.draw(cmd.stamps, 0, cmd.stamps.size, canvasMvp, cmd.brush,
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
        vectorEpoch++
        layer.gl.clear()
        layer.gl.bind()
        for (s in layer.strokes) drawVector(s)
        GlUtil.normalBlend()
        markDirty(layer, allTiles(docW, docH), false)
        layer.strokesDirty = true
    }

    private fun drawVector(s: VectorStroke) {
        if (s.erase) GlUtil.eraseBlend() else GlUtil.normalBlend()
        val st = s.stamps()
        stamp.draw(st, 0, st.size, canvasMvp, s.brush, useSelection = false)
    }

    /** [record] = false: goresan kolaborator (tidak masuk undo kita, tapi ikut tersimpan di cuplikan undo/redo). */
    private fun vectorAdd(layerId: String, strokes: List<VectorStroke>, record: Boolean = true) {
        val layer = find(layerId) ?: return
        if (record) undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        else undo.patchVectorSnapshots(layer.id, strokes, emptySet())
        appendVector(layer, strokes)
        revision++
    }

    private fun appendVector(layer: Layer, strokes: List<VectorStroke>) {
        layer.strokes.addAll(strokes)
        layer.gl.bind()
        val keys = HashSet<Long>()
        for (s in strokes) {
            drawVector(s)
            if (s.bounds(tmp)) keys.addAll(tilesIn(tmp, docW, docH))
        }
        GlUtil.normalBlend()
        markDirty(layer, keys, false)
        layer.strokesDirty = true
    }

    private fun strokeNear(s: VectorStroke, x: Float, y: Float, radius: Float): Boolean {
        if (!s.bounds(tmp)) return false
        if (x < tmp[0] - radius || x > tmp[2] + radius || y < tmp[1] - radius || y > tmp[3] + radius) return false
        val reach = radius + s.brush.size * 0.5f
        val r2 = reach * reach
        var i = 0
        while (i < s.points.size) {
            val dx = s.points[i] - x; val dy = s.points[i + 1] - y
            if (dx * dx + dy * dy <= r2) return true
            i += Stroke.POINT_STRIDE
        }
        return false
    }

    /** Penghapus di layer vektor menghapus goresan utuh yang tersentuh. */
    private fun vectorErase(layerId: String, points: FloatArray, radius: Float, record: Boolean = true) {
        val layer = find(layerId) ?: return
        val keep = layer.strokes.filter { s ->
            var hit = false
            var i = 0
            while (i < points.size && !hit) { hit = strokeNear(s, points[i], points[i + 1], radius); i += Stroke.POINT_STRIDE }
            !hit
        }
        if (keep.size == layer.strokes.size) return
        if (record) undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        else undo.patchVectorSnapshots(layer.id, emptyList(), layer.strokes.filter { it !in keep }.toSet())
        layer.strokes.clear(); layer.strokes.addAll(keep)
        rasterize(layer)
        revision++
    }

    private fun vectorEditAt(cmd: Command.VectorEditAt): Boolean {
        val layer = find(cmd.layerId) ?: return false
        val idx = layer.strokes.indexOfLast { strokeNear(it, cmd.x, cmd.y, cmd.radius) }
        if (idx < 0) return false
        undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        val s = layer.strokes[idx]
        when (cmd.op.kind) {
            VectorOpKind.DELETE -> layer.strokes.removeAt(idx)
            VectorOpKind.RECOLOR -> layer.strokes[idx] = s.copy(brush = s.brush.copy(color = cmd.op.color))
            VectorOpKind.RESIZE -> layer.strokes[idx] = s.copy(brush = s.brush.copy(size = (s.brush.size * cmd.op.scale).coerceIn(1f, 2000f)))
        }
        rasterize(layer)
        revision++
        return true
    }

    // ---------------------------------------------------------------- undo / redo

    private fun insertLayer(layer: Layer, index: Int) {
        layers.add(index.coerceIn(0, layers.size), layer)
        // Layer yang kembali lewat undo/redo ditulis ulang utuh saat simpan berikutnya.
        if (layer.type != LayerType.ADJUST) layer.dirtyTiles.addAll(allTiles(docW, docH))
        if (layer.mask != null) layer.dirtyMaskTiles.addAll(allTiles(docW, docH))
        layer.strokesDirty = true
        activeId = layer.id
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

    private fun undoEdit(e: Edit): Edit = when (e) {
        is PixelEdit -> swapPixels(e)
        is LayerAddEdit -> { removeLayer(e.layer); e }
        is LayerRemoveEdit -> { insertLayer(e.layer, e.index); e }
        is MaskSwapEdit -> swapMask(e)
        is VectorEdit -> swapVector(e)
        is CompoundEdit -> CompoundEdit(e.edits.asReversed().map { undoEdit(it) }.asReversed())
    }

    private fun redoEdit(e: Edit): Edit = when (e) {
        is PixelEdit -> swapPixels(e)
        is LayerAddEdit -> { insertLayer(e.layer, e.index); e }
        is LayerRemoveEdit -> { removeLayer(e.layer); e }
        is MaskSwapEdit -> swapMask(e)
        is VectorEdit -> swapVector(e)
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
        rasterize(layer)
        return e
    }

    // ---------------------------------------------------------------- operasi layer

    private fun addLayer(name: String?, type: LayerType, adjust: Adjustment?): Layer? {
        if (layers.size >= maxLayers) return null
        val defaultName = when (type) {
            LayerType.ADJUST -> adjust?.type?.label ?: "Adjustment"
            LayerType.VECTOR -> newLayerName("Vektor")
            else -> newLayerName()
        }
        val layer = Layer(UUID.randomUUID().toString(), name ?: defaultName, newGl(type), type)
        layer.adjust = adjust
        val act = active()
        layer.group = act?.group
        val idx = layers.indexOf(act) + 1
        insertLayer(layer, if (idx <= 0) layers.size else idx)
        undo.push(LayerAddEdit(layer, layers.indexOf(layer)))
        revision++
        return layer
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
        for (layer in ordered) {
            val idx = layers.indexOf(layer)
            val to = (idx + delta).coerceIn(0, layers.size - 1)
            if (to == idx || targets.contains(layers[to])) continue
            layers.removeAt(idx)
            layers.add(to, layer)
        }
        revision++
    }

    private fun clearLayers(ids: List<String>) {
        val edits = ids.mapNotNull { find(it) }.mapNotNull(::clearLayer)
        if (edits.isEmpty()) return
        undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
        revision++
    }

    private fun clearLayer(layer: Layer): Edit? {
        if (layer.type == LayerType.ADJUST) return null
        if (layer.type == LayerType.VECTOR) {
            // Dengan seleksi: hanya goresan di dalam seleksi yang dihapus (seperti layer raster).
            val mask = if (selActive) selMask else null
            val before = VectorEdit(layer.id, ArrayList(layer.strokes))
            if (mask == null) layer.strokes.clear() else if (!layer.strokes.removeAll { strokeInMask(it, mask) }) return null
            rasterize(layer)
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
        val top = layers.indexOf(members.last())
        val insertAt = top - members.size + 1
        layers.removeAll(members.toSet())
        layers.addAll(insertAt.coerceIn(0, layers.size), members)
        members.forEach { it.group = gid }
        revision++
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
        merged.group = bottom.group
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
    private fun placeCommit(name: String, addLayerAbove: Boolean) {
        val img = placeImage ?: return
        if (layers.size >= maxLayers) { img.release(); placeImage = null; return }
        val layer = Layer(UUID.randomUUID().toString(), name, GlLayer(docW, docH), LayerType.IMAGE)
        layer.opacity = placeOpacity
        layer.locked = addLayerAbove
        layer.gl.bind()
        GlUtil.normalBlend()
        texture.draw(img.texture, canvasMvp, placementCorners(img), 1f, flipV = false)
        img.release()
        placeImage = null

        val edits = ArrayList<Edit>()
        val idx = layers.indexOfFirst { it.id == activeId } + 1
        insertLayer(layer, if (idx <= 0) layers.size else idx)
        edits.add(LayerAddEdit(layer, layers.indexOf(layer)))
        if (addLayerAbove && layers.size < maxLayers) {
            val above = Layer(UUID.randomUUID().toString(), newLayerName(), GlLayer(docW, docH))
            insertLayer(above, layers.indexOf(layer) + 1)
            edits.add(LayerAddEdit(above, layers.indexOf(above)))
        }
        undo.push(CompoundEdit(edits))
        revision++
    }

    // ---------------------------------------------------------------- transform melayang

    private fun transformBegin(cmd: Command.TransformBegin) {
        releaseFloat()
        val layer = find(cmd.layerId) ?: return
        if (layer.type == LayerType.ADJUST) return
        val useSel = cmd.useSelection && selActive
        floatSelMask = if (useSel) selMask?.copyOf() else null
        val parts = arrayListOf(floatPart(layer, useSel))
        if (useSel) for (id in cmd.alsoIds) {
            val l = find(id) ?: continue
            if (l === layer || l.type == LayerType.ADJUST) continue
            // Hemat memori GPU: layer vektor tanpa goresan di dalam seleksi tidak perlu ikut.
            if (l.type == LayerType.VECTOR && l.strokes.none { strokeInMask(it, floatSelMask) }) continue
            parts.add(floatPart(l, useSel = true))
        }
        floats = parts
        System.arraycopy(cmd.bounds, 0, floatBounds, 0, 4)
        floatMesh = Mesh.identity(cmd.bounds, 1)
        floatDirty = true
    }

    private fun floatPart(layer: Layer, useSel: Boolean): FloatPart {
        val src = GlLayer(docW, docH)
        val rest = GlLayer(docW, docH)
        if (useSel) {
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
        return FloatPart(layer, src, rest, GlLayer(docW, docH))
    }

    /** Tulisan tempelan digambar di teksturnya sendiri; layernya belum berubah sampai transform diterapkan. */
    private fun pasteBegin(cmd: Command.PasteBegin) {
        releaseFloat()
        floats = cmd.strokes.mapNotNull { (id, list) ->
            val layer = find(id)?.takeIf { it.type != LayerType.ADJUST } ?: return@mapNotNull null
            val src = GlLayer(docW, docH)
            src.bind()
            for (s in list) drawVector(s)
            GlUtil.normalBlend()
            val rest = GlLayer(docW, docH)
            copyInto(layer.gl.texture, rest)
            FloatPart(layer, src, rest, GlLayer(docW, docH), added = list)
        }
        if (floats.isEmpty()) return
        System.arraycopy(cmd.bounds, 0, floatBounds, 0, 4)
        floatMesh = Mesh.identity(cmd.bounds, 1)
        floatDirty = true
    }

    private fun copySelection(cmd: Command.CopySelection) {
        val mask = selMask ?: return cmd.callback(emptyMap(), null, null)
        val list = cmd.layerIds.mapNotNull { find(it) }.sortedBy { layers.indexOf(it) }
        val strokes = LinkedHashMap<String, List<VectorStroke>>()
        for (l in list) if (l.type == LayerType.VECTOR) {
            l.strokes.filter { strokeInMask(it, mask) }.takeIf { picked -> picked.any { !it.erase } }?.let { strokes[l.name] = it }
        }
        InkClip.boundsOf(strokes.values.flatten().filter { !it.erase })?.let { return cmd.callback(strokes, null, it) }

        // Layer piksel: gabungkan isi seleksinya, lalu ambil kotak yang benar-benar berisi.
        val raster = list.filter { it.type != LayerType.VECTOR && it.type != LayerType.ADJUST }
        if (raster.isEmpty()) return cmd.callback(emptyMap(), null, null)
        val tmpL = GlLayer(docW, docH)
        tmpL.bind()
        GlUtil.normalBlend()
        for (l in raster) {
            maskedShader.use(canvasMvp).tex("u_src", 0, l.gl.texture).tex("u_mask", 1, selTex).f("u_alpha", l.opacity).f("u_invert", 0f)
            maskedShader.drawDoc(docW, docH)
        }
        val b = SelectionOps.bounds(mask, docW, docH)
        if (b == null) { tmpL.release(); return cmd.callback(emptyMap(), null, null) }
        val w = (b[2] - b[0]).coerceIn(1, docW - b[0]); val h = (b[3] - b[1]).coerceIn(1, docH - b[1])
        val buf = GlUtil.byteBuffer(w * h * 4)
        tmpL.read(b[0], docH - b[1] - h, w, h, buf)
        tmpL.release()
        val px = ByteArray(w * h * 4).also { buf.get(it) }
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (px[((h - 1 - y) * w + x) * 4 + 3].toInt() != 0) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) return cmd.callback(emptyMap(), null, null)
        val cw = x1 - x0 + 1; val ch = y1 - y0 + 1
        val out = java.nio.ByteBuffer.allocateDirect(cw * ch * 4)
        for (y in y0..y1) out.put(px, ((h - 1 - y) * w + x0) * 4, cw * 4)
        out.rewind()
        val bmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(out) }
        val l = (b[0] + x0).toFloat(); val t = (b[1] + y0).toFloat()
        cmd.callback(emptyMap(), bmp, floatArrayOf(l, t, l + cw, t + ch))
    }

    private fun buildFloatPreview() {
        val mesh = floatMesh ?: return
        val tri = mesh.triangles(docW, docH)
        for (p in floats) {
            copyInto(p.rest.texture, p.preview)
            p.preview.bind()
            GlUtil.normalBlend()
            plainShader.use(canvasMvp).tex("u_src", 0, p.src.texture).f("u_alpha", 1f)
            plainShader.drawMesh(tri, tri.size / 4)
        }
    }

    private fun transformCommit(moved: (List<Pair<String, VectorStroke>>) -> Unit) {
        val log = ArrayList<Pair<String, VectorStroke>>()
        val mesh = floatMesh
        if (mesh != null && floats.isNotEmpty()) {
            if (floats.any { it.layer.type != LayerType.VECTOR }) buildFloatPreview()
            val edits = floats.map { commitPart(it, mesh, log) }
            undo.push(edits.singleOrNull() ?: CompoundEdit(edits))
            revision++
        }
        releaseFloat()
        if (log.isNotEmpty()) moved(log)
    }

    private fun commitPart(part: FloatPart, mesh: Mesh, log: MutableList<Pair<String, VectorStroke>>): Edit {
        val layer = part.layer
        if (layer.type == LayerType.VECTOR) {
            // Layer vektor: goresannya yang dipindah (bukan piksel), supaya tetap bisa diedit dan tidak hilang saat digambar ulang.
            val mask = floatSelMask
            val before = VectorEdit(layer.id, ArrayList(layer.strokes))
            fun move(s: VectorStroke) = moveStroke(s, mesh).also { log.add(layer.id to it) }
            if (part.added != null) {
                appendVector(layer, part.added.map(::move))
                return before
            }
            val moved = layer.strokes.map { s -> if (!strokeInMask(s, mask)) s else move(s) }
            layer.strokes.clear(); layer.strokes.addAll(moved)
            rasterize(layer)
            return before
        }
        mesh.bounds(tmp)
        tmp[0] = min(tmp[0], floatBounds[0]); tmp[1] = min(tmp[1], floatBounds[1])
        tmp[2] = max(tmp[2], floatBounds[2]); tmp[3] = max(tmp[3], floatBounds[3])
        val keys = tilesIn(tmp, docW, docH)
        val before = LinkedHashMap<Long, TileSnap>()
        capture(layer.gl, keys, before)
        copyInto(part.preview.texture, layer.gl)
        markDirty(layer, keys, false)
        part.added?.forEach { log.add(layer.id to moveStroke(it, mesh)) }
        return PixelEdit(layer.id, before.values.toList())
    }

    private fun moveStroke(s: VectorStroke, mesh: Mesh): VectorStroke {
        val p = FloatArray(2)
        return s.mapPoints { q -> mesh.map(q[0], q[1], p); q[0] = p[0]; q[1] = p[1] }
            .let { it.copy(brush = it.brush.copy(size = (it.brush.size * mesh.areaScale()).coerceIn(0.5f, 2000f)).turned(mesh::turn)) }
    }

    private fun releaseFloat() {
        floats.forEach { it.src.release(); it.rest.release(); it.preview.release() }
        floats = emptyList()
        floatMesh = null
        floatSelMask = null
        compositeDirty = true
    }

    /** Goresan termasuk seleksi bila sebagian besar titiknya di dalam mask. [mask] null = semua goresan. */
    private fun strokeInMask(s: VectorStroke, mask: ByteArray?): Boolean {
        if (mask == null) return true
        val n = s.points.size / Stroke.POINT_STRIDE
        if (n == 0) return false
        var inside = 0
        var i = 0
        while (i < s.points.size) {
            val x = s.points[i].toInt(); val y = s.points[i + 1].toInt()
            if (x in 0 until docW && y in 0 until docH && mask[y * docW + x].toInt() != 0) inside++
            i += Stroke.POINT_STRIDE
        }
        return inside * 2 >= n
    }

    private fun vectorRecolorSelection(layerId: String, color: Int): Int {
        val layer = find(layerId) ?: return 0
        if (layer.type != LayerType.VECTOR) return 0
        val mask = selMask ?: return 0
        val hit = layer.strokes.count { !it.erase && strokeInMask(it, mask) }
        if (hit == 0) return 0
        undo.push(VectorEdit(layer.id, ArrayList(layer.strokes)))
        val out = layer.strokes.map { s -> if (!s.erase && strokeInMask(s, mask)) s.copy(brush = s.brush.copy(color = color)) else s }
        layer.strokes.clear(); layer.strokes.addAll(out)
        rasterize(layer)
        revision++
        return hit
    }

    // ---------------------------------------------------------------- filter

    private fun filterBegin(layerId: String) {
        filterEnd(commit = false)
        val layer = find(layerId) ?: return
        if (layer.type == LayerType.ADJUST || layer.type == LayerType.VECTOR) return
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
        if (layer.type == LayerType.ADJUST || layer.type == LayerType.VECTOR) return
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
        if (layer.type == LayerType.ADJUST || layer.type == LayerType.VECTOR) return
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

    private fun setSelection(mask: ByteArray?, w: Int, h: Int) {
        if (mask == null || w != docW || h != docH) {
            selActive = false
            selMask = null
            if (ready) stamp.selTexture = whiteTex
            return
        }
        selMask = mask
        selTex = GlUtil.alphaTexture(mask, w, h, selTex)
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

    /** CV-06: ubah ukuran atau potong canvas. Riwayat undo dikosongkan. */
    private fun resize(newW: Int, newH: Int, m: FloatArray) {
        val w = newW.coerceIn(16, maxTexture)
        val h = newH.coerceIn(16, maxTexture)
        releaseFloat()
        filterEnd(commit = false)
        undo.clearAll()
        remoteLog.clear()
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
        for (l in layers) {
            if (l.type != LayerType.ADJUST) l.gl = remap(l.gl, false)
            l.mask?.let { l.mask = remap(it, true) }
            if (l.type == LayerType.VECTOR) {
                val moved = l.strokes.map { s ->
                    val sc = sqrt(m[0] * m[0] + m[3] * m[3])
                    s.mapPoints { p ->
                        val x = p[0]; val y = p[1]
                        p[0] = m[0] * x + m[1] * y + m[2]; p[1] = m[3] * x + m[4] * y + m[5]
                    }.let { it.copy(brush = it.brush.copy(size = it.brush.size * sc).turned { v ->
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
        setSelection(null, 0, 0)
        for (l in layers) {
            if (l.type == LayerType.VECTOR) rasterize(l)
            l.dirtyTiles.clear(); l.dirtyMaskTiles.clear()
            if (l.type != LayerType.ADJUST) l.dirtyTiles.addAll(allTiles(docW, docH))
            if (l.mask != null) l.dirtyMaskTiles.addAll(allTiles(docW, docH))
            l.strokesDirty = true
            touched.add(l.id)
        }
        val perLayer = docW.toLong() * docH * 4
        maxLayers = (totalMemBytes / 4 / perLayer - 4).toInt().coerceIn(4, 64)
        resized = true
        revision++
    }

    // ================================================================ simpan, ekspor, pipet

    private fun save(): SaveData {
        val tiles = ArrayList<TileData>()
        val vectors = HashMap<String, List<VectorStroke>>()
        for (layer in layers) {
            if (layer.type != LayerType.ADJUST) for (key in layer.dirtyTiles) tiles.add(tileData(layer, layer.gl, key, false))
            layer.mask?.let { m -> for (key in layer.dirtyMaskTiles) tiles.add(tileData(layer, m, key, true)) }
            layer.dirtyTiles.clear()
            layer.dirtyMaskTiles.clear()
            if (layer.type == LayerType.VECTOR && layer.strokesDirty) vectors[layer.id] = ArrayList(layer.strokes)
            layer.strokesDirty = false
        }
        val thumb = readTexture(ensureComposite().texture, 512)
        val wasResized = resized
        resized = false
        return SaveData(layerMetas(), activeId, tiles, thumb, groups.values.toList(), docW, docH, wasResized, vectors)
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

    private fun layerMetas() = layers.map {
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

    /** Baca tekstur seukuran dokumen menjadi bitmap dengan sisi terpanjang [maxSide]. */
    private fun readTexture(tex: Int, maxSide: Int): Bitmap {
        val scale = min(1f, maxSide.toFloat() / max(docW, docH))
        val tw = max(1, (docW * scale).roundToInt())
        val th = max(1, (docH * scale).roundToInt())
        val target = GlLayer(tw, th)
        val mvp = FloatArray(16)
        Matrix.orthoM(mvp, 0, 0f, docW.toFloat(), 0f, docH.toFloat(), -1f, 1f)
        target.bind()
        GLES20.glDisable(GLES20.GL_BLEND)
        texture.drawRect(tex, mvp, 0f, 0f, docW.toFloat(), docH.toFloat(), 1f, flipV = true)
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
        _state.value = DocState(
            ready = docW > 0,
            width = docW,
            height = docH,
            layers = layers.asReversed().map {
                LayerInfo(it.id, it.name, it.visible, it.opacity, it.locked, it.type, thumbs[it.id], thumbVersion,
                    it.blend, it.clip, it.alphaLock, it.group, it.mask != null, it.maskEnabled, it.adjust, it.strokes.size)
            },
            groups = groups.values.toList(),
            activeLayerId = activeId,
            editingMask = editMask,
            canUndo = undo.canUndo,
            canRedo = undo.canRedo,
            maxLayers = maxLayers,
            placingImage = placeImage != null,
            transforming = floats.isNotEmpty(),
            filtering = filterLayer != null,
            selectionActive = selActive,
            revision = revision,
        )
    }

    companion object {
        /** Zoom (piksel layar per piksel dokumen) mulai detail tajam. */
        const val SHARP_MIN_SCALE = 1.25f
        /** Layer vektor yang digambar tajam sekaligus (tiap layer memakai satu tekstur seukuran layar). */
        const val SHARP_MAX_LAYERS = 3
        /** Batas goresan terlihat untuk detail tajam; di atas ini memakai gambar layer biasa. */
        const val SHARP_MAX_STROKES = 2500
        private const val DAB = 512
        /** Goresan kolaborator yang diingat untuk digambar ulang sesudah undo (sekitar riwayat undo 80 langkah). */
        private const val MAX_REMOTE_LOG = 2000
        private val ZERO_UV = FloatArray(8)

        private fun r(c: Int) = ((c shr 16) and 0xFF) / 255f
        private fun gg(c: Int) = ((c shr 8) and 0xFF) / 255f
        private fun b(c: Int) = (c and 0xFF) / 255f
        private fun a(c: Int) = ((c ushr 24) and 0xFF) / 255f
    }
}
