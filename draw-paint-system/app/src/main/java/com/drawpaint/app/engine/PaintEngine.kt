package com.drawpaint.app.engine

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.graphics.lowlatency.GLFrontBufferedRenderer
import androidx.input.motionprediction.MotionEventPredictor
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class PenButtonAction(val label: String) { NONE(tr("Tidak ada")), EYEDROPPER(tr("Pipet")), ERASER(tr("Penghapus")), UNDO("Undo") }
enum class LiquifyMode(val label: String) { PUSH(tr("Dorong")), TWIRL(tr("Pusar")), PINCH(tr("Kerut")), BLOAT(tr("Gembung")), RESTORE(tr("Pulihkan")) }

/**
 * Penghubung thread UI dan thread GL: membaca MotionEvent, mengelola gestur canvas dan alat,
 * lalu mengirim stamp atau perintah ke [PaintRenderer].
 */
class PaintEngine(
    private val view: SurfaceView,
    totalMemBytes: Long,
    private val listener: Listener,
) {
    /** Selotip yang ditampilkan (koordinat dokumen). */
    data class TapeView(val l: Float, val t: Float, val r: Float, val b: Float, val color: Int, val revealed: Boolean)

    interface Listener {
        fun onColorPicked(color: Int)
        fun onMessage(text: String)
        fun onToolChanged(tool: Tool)
        /** Goresan selesai; [bounds] = kiri, atas, kanan, bawah di koordinat dokumen. */
        fun onStrokeCommitted(bounds: FloatArray) {}
        /** Goresan lengkap yang baru dibuat pengguna (untuk sinkron kolaborasi). */
        /**
         * Goresan selesai. [replayable] = bisa digambar ulang persis dari titik-titiknya
         * (bukan smudge/blur/cat basah, bukan di mask, tanpa simetri/pola).
         */
        fun onStrokeFinished(stroke: Stroke, replayable: Boolean) {}
        /** Pen menyentuh layar selagi jari masih boleh menggambar. */
        fun onPenUsed() {}
    }

    val stats = LatencyStats()
    private val renderer = PaintRenderer(stats, totalMemBytes)
    private val front = GLFrontBufferedRenderer(view, renderer)
    private val predictor = MotionEventPredictor.newInstance(view)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    val state: StateFlow<DocState> = renderer.state
    val latencyMs: StateFlow<Float> = stats.ms

    // ---------------------------------------------------------------- pengaturan dari UI
    @Volatile var brush: BrushSettings = BrushPresets.all.first()
    @Volatile var eraser: BrushSettings = BrushPresets.eraserHard
    var smudgeBrush: BrushSettings = BrushPresets.smudge
    var blurBrush: BrushSettings = BrushPresets.blur
    var tool: Tool = Tool.BRUSH
        set(value) { field = value; updateGuides() }
    var pressureProfile: PressureProfile = PressureProfile.Default
    /** IN-01: jari boleh menggambar (HP tanpa pen). Mati = jari hanya menggeser dan zoom, jadi telapak tidak mencoret. */
    var fingerDraws = false
    var predictionEnabled = true
    val stabilizer = Stabilizer()
    /** 0 = mati, 1 = koreksi kuat setelah goresan. */
    var postCorrection = 0f
    var quickShape = true
    var penButton = PenButtonAction.EYEDROPPER
    var gestureUndo = true
    var gestureRedo = true
    var longPressPick = true
    var rotateCanvas = true

    var selectShape = SelectShape.RECT
    var selectMode = SelectMode.NEW
    var selectFeather = 0f
    var wandTolerance = 32
    var wandContiguous = true
    var fillTolerance = 24
    var fillGap = 0
    var fillExpand = 2
    var fillSampleAll = true
    var gradientRadial = false
    var shapeKind = ShapeKind.LINE
    var liquifyMode = LiquifyMode.PUSH
    var liquifySize = 120f
    var liquifyStrength = 0.6f
    var vectorOp = VectorOp(VectorOpKind.DELETE)

    var symmetry: Symmetry? = null
        set(value) { field = value?.takeIf { it.mode != SymmetryMode.OFF }; updateGuides() }
    var pattern = false
        set(value) { field = value; renderer.patternPreview = value }
    var perspective: PerspectiveGuide? = null
        set(value) { field = value?.takeIf { it.active() }; updateGuides() }
    /** Seret titik simetri / titik hilang dengan satu jari atau pen. */
    var guideEdit = false
        set(value) { field = value; updateGuides() }
    var grayscale: Boolean
        get() = renderer.grayscale
        set(value) { renderer.grayscale = value; requestRedraw() }
    var proof: Boolean
        get() = renderer.proof
        set(value) { renderer.proof = value; requestRedraw() }

    private var docW = 0
    private var docH = 0
    private val viewMatrix = android.graphics.Matrix()
    private val inverse = android.graphics.Matrix()
    private val pts = FloatArray(2)

    private enum class Mode { IDLE, DRAW, DRAG, GESTURE, SAMPLE, BLOCKED }
    private var mode = Mode.IDLE

    // Goresan
    private var drawPointer = INVALID
    private var drawToolType = MotionEvent.TOOL_TYPE_UNKNOWN
    private var strokeTool = Tool.BRUSH
    private var direct: DirectKind? = null
    private var drawLayerId = ""
    private var drawLayerVector = false
    private var builder: StrokeBuilder? = null
    private var strokeBrush = brush
    private var strokeSeed = 0L
    private var strokeStamps = StampList(1024)
    private var strokePoints = PointList()
    private var strokeStartTime = 0L
    private var shaped = false
    private val strokeLog = ArrayList<Stroke>()
    private val stab = FloatArray(3)
    // Perspektif
    private var perspOrigin = FloatArray(2)
    private var perspDir: FloatArray? = null
    private var perspWaiting = false

    // Drag alat (seleksi, gradien, bentuk, liquify, isi)
    private var dragTool = Tool.SELECT
    private var dragStart = FloatArray(2)
    private var dragEnd = FloatArray(2)
    private var dragMoved = 0f
    private val lasso = ArrayList<Float>()
    private var tempLines = FloatArray(0)
    private var tempHandles = FloatArray(0)
    private var lastSelUpload = 0L

    // Seleksi (CPU)
    private var selection: ByteArray? = null
    private var brushSel: ByteArray? = null

    // Gestur
    private var gestureStart = 0L
    private var gestureMaxPointers = 0
    private var gestureMoved = 0f
    private var prevCx = 0f
    private var prevCy = 0f
    private var prevDist = 0f
    private var prevAngle = 0f
    private var prevCount = 0
    private var longPressX = 0f
    private var longPressY = 0f
    private val longPress = Runnable {
        if (mode == Mode.GESTURE && prevCount == 1 && gestureMoved < SLOP && longPressPick) {
            mode = Mode.SAMPLE
            sampleAtView(longPressX, longPressY)
        }
    }
    private var lastSample = 0L
    private var lastMoveTime = 0L
    private val quickShapeCheck = Runnable { tryQuickShape() }

    // Penempatan gambar (IM-02) dan transform (TR-01, TR-02)
    private var placing = false
    private val placeMatrix = android.graphics.Matrix()
    private var placeOpacity = 1f
    private var placeAddAbove = true
    private var transforming = false
    private var liquifying = false
    private val tMatrix = android.graphics.Matrix()
    private var tBounds = FloatArray(4)
    private var tCorners = FloatArray(8)
    var transformDistort = false
        set(value) {
            if (value && !field) tCorners = boundsCorners(tMatrix)
            field = value
            sendTransform()
        }
    private var dragHandle = -1
    private var liqMesh: Mesh? = null
    private var liqOrig: FloatArray? = null

    init {
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                view.post { zoomRect?.let { showDocRect(it[0], it[1], it[2], it[3]) } ?: keepView() }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
    }

    // ================================================================ API dokumen

    fun open(data: DocumentData) {
        docW = data.meta.width
        docH = data.meta.height
        strokeLog.clear()
        selection = null
        post(Command.Open(data))
        view.post { fitPage() }
    }

    /** Ruang (px) di tepi atas kanvas yang tertutup bar melayang; halaman dipaskan di bawahnya. */
    var topInset = 0f
        set(v) { if (field != v) { field = v; if (docW > 0) fitPage() } }

    /** Buku catatan: di layar pendek (HP mendatar) halaman dibuka selebar layar dari atas, supaya cukup besar untuk ditulisi. */
    var fitWidthWhenShort = false

    /** Hasil pemasan halaman terakhir dan ukuran kanvas saat itu; lihat [keepView]. */
    private var fittedView: FloatArray? = null
    private var keptW = 0f
    private var keptH = 0f

    /**
     * Ukuran kanvas berubah: bilah sistem, keyboard, rotasi, layar terbagi. Halaman yang belum digeser dipaskan lagi, tapi
     * yang sedang di-zoom tidak boleh melompat ke tampilan penuh di tengah menulis: titik tengahnya dipertahankan.
     */
    private fun keepView() {
        val w = view.width.toFloat(); val h = view.height.toFloat()
        val moved = keptW > 0f && keptH > 0f && docW > 0 && fittedView?.contentEquals(matrixValues(viewMatrix)) == false
        if (moved) { viewMatrix.postTranslate((w - keptW) / 2f, (h - keptH) / 2f); publishView() } else fitPage()
        keptW = w; keptH = h
    }

    /** Tampilan awal halaman. */
    private fun fitPage() {
        val d = view.resources.displayMetrics.density
        val vw = view.width.toFloat(); val vh = view.height.toFloat() - topInset
        if (!fitWidthWhenShort || docW == 0 || vh <= 0f || vh > SHORT_VIEW_DP * d || docH * vw <= docW * vh) { fitToView(); return }
        val margin = 12f * d
        val scale = ((vw - 2 * margin) / docW).coerceAtLeast(0.01f)
        viewMatrix.reset()
        viewMatrix.setScale(scale, scale)
        viewMatrix.postTranslate(margin, topInset + margin / 2)
        fittedView = matrixValues(viewMatrix)
        publishView()
    }

    /** Seluruh halaman terlihat. */
    fun fitToView() {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat() - topInset
        if (vw <= 0f || vh <= 0f || docW == 0) return
        val margin = 16f * view.resources.displayMetrics.density
        val scale = min((vw - 2 * margin) / docW, (vh - 2 * margin) / docH).coerceAtLeast(0.01f)
        viewMatrix.reset()
        viewMatrix.setScale(scale, scale)
        viewMatrix.postTranslate((vw - docW * scale) / 2f, topInset + (vh - docH * scale) / 2f)
        fittedView = matrixValues(viewMatrix)
        publishView()
    }

    /**
     * Arahkan tampilan ke area dokumen [l],[t],[r],[b] (mis. hasil pencarian tulisan) dan beri kotak penanda
     * beberapa detik.
     */
    fun focusDoc(l: Float, t: Float, r: Float, b: Float) {
        val vw = view.width.toFloat(); val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || docW == 0) { view.post { focusDoc(l, t, r, b) }; return }
        val pad = max(24f, (b - t) * 0.6f)
        val bw = (r - l) + 2 * pad; val bh = (b - t) + 2 * pad
        val fit = min(vw / bw, vh / bh)
        val whole = min(vw / docW, vh / docH)
        val scale = fit.coerceIn(whole, max(whole, 2.5f))
        viewMatrix.reset()
        viewMatrix.setScale(scale, scale)
        viewMatrix.postTranslate(vw / 2f - (l + r) / 2f * scale, vh / 2f - (t + b) / 2f * scale)
        publishView()
        val p = 6f
        highlight = floatArrayOf(l - p, t - p, r + p, t - p, r + p, t - p, r + p, b + p, r + p, b + p, l - p, b + p, l - p, b + p, l - p, t - p)
        updateGuides()
        main.removeCallbacks(clearHighlight)
        main.postDelayed(clearHighlight, 4000)
    }
    private var highlight = FloatArray(0)
    private val clearHighlight = Runnable { highlight = FloatArray(0); updateGuides() }

    /**
     * Kotak di sekitar tulisan yang ditulis pada detik rekaman yang sedang diputar.
     * [boxes] = l, t, r, b per tulisan (koordinat dokumen); kosong = tidak ada.
     */
    fun setPlaybackBoxes(boxes: List<FloatArray>) {
        val p = 4f
        val out = FloatArray(boxes.size * 16)
        boxes.forEachIndexed { i, b ->
            val l = b[0] - p; val t = b[1] - p; val r = b[2] + p; val bt = b[3] + p
            floatArrayOf(l, t, r, t, r, t, r, bt, r, bt, l, bt, l, bt, l, t).copyInto(out, i * 16)
        }
        if (out.contentEquals(playbackBoxes)) return
        playbackBoxes = out
        updateGuides()
    }
    private var playbackBoxes = FloatArray(0)

    /** Garis bawah tautan antarhalaman di halaman ini ([l, t, r, b] per tautan, koordinat dokumen). */
    fun setLinkBoxes(boxes: List<FloatArray>) {
        val out = FloatArray(boxes.size * 4)
        boxes.forEachIndexed { i, b -> floatArrayOf(b[0], b[3] + 2f, b[2], b[3] + 2f).copyInto(out, i * 4) }
        if (out.contentEquals(linkLines)) return
        linkLines = out
        updateGuides()
    }
    private var linkLines = FloatArray(0)

    /**
     * Tanda komentar di halaman ini: kotak kecil bergaris dua di tengah titik komentar.
     * [pins] = [x, y] koordinat dokumen; [size] = sisi kotak (px dokumen).
     */
    fun setCommentPins(pins: List<FloatArray>, size: Float) {
        val h = size / 2f
        val out = FloatArray(pins.size * 24)
        pins.forEachIndexed { i, p ->
            val l = p[0] - h; val t = p[1] - h; val r = p[0] + h; val b = p[1] + h
            val il = l + size * 0.25f; val ir = r - size * 0.25f
            floatArrayOf(
                l, t, r, t, r, t, r, b, r, b, l, b, l, b, l, t,
                il, t + size * 0.38f, ir, t + size * 0.38f,
                il, t + size * 0.62f, ir, t + size * 0.62f,
            ).copyInto(out, i * 24)
        }
        if (out.contentEquals(commentLines)) return
        commentLines = out
        updateGuides()
    }
    private var commentLines = FloatArray(0)

    /** Selotip penutup di halaman ini. Tertutup = warna penuh; terbuka = transparan tipis dengan garis tepi. */
    fun setTapes(tapes: List<TapeView>) {
        val out = FloatArray(tapes.size * 8)
        val edges = ArrayList<Float>()
        tapes.forEachIndexed { i, t ->
            val c = t.color
            floatArrayOf(t.l, t.t, t.r, t.b, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f,
                if (t.revealed) 0.16f else 1f).copyInto(out, i * 8)
            if (t.revealed) floatArrayOf(t.l, t.t, t.r, t.t, t.r, t.t, t.r, t.b, t.r, t.b, t.l, t.b, t.l, t.b, t.l, t.t).forEach { edges.add(it) }
        }
        val e = edges.toFloatArray()
        if (out.contentEquals(renderer.overlayRects) && e.contentEquals(tapeLines)) return
        renderer.overlayRects = out
        tapeLines = e
        updateGuides()
    }
    private var tapeLines = FloatArray(0)

    /**
     * Ketukan satu jari (saat jari tidak menggambar) di koordinat dokumen. Mengembalikan true bila ketukan
     * dipakai (mis. membuka tautan). Ketukan pen tetap menggambar.
     */
    var fingerTapHandler: ((Float, Float) -> Boolean)? = null

    /** Salinan mask seleksi (lebar x tinggi dokumen, 0 = di luar) atau null bila tidak ada seleksi. */
    fun selectionSnapshot(): Triple<ByteArray, Int, Int>? = selection?.let { Triple(it.copyOf(), docW, docH) }

    /** CV-04: cermin tampilan canvas (tidak mengubah gambar). */
    fun flipView() {
        viewMatrix.postScale(-1f, 1f, view.width / 2f, view.height / 2f)
        publishView()
    }

    /** Zoom 100% di tengah layar. */
    fun actualSize() {
        val s = currentScale()
        if (s > 0f) viewMatrix.postScale(1f / s, 1f / s, view.width / 2f, view.height / 2f)
        publishView()
    }

    fun undo() = post(Command.Undo)
    fun redo() = post(Command.Redo)

    fun addLayer(type: LayerType = LayerType.RASTER, adjust: Adjustment? = null) {
        val s = state.value
        if (s.layers.size >= s.maxLayers) { listener.onMessage(tr("Batas %1\$s layer tercapai untuk ukuran canvas ini", s.maxLayers)); return }
        post(Command.AddLayer(null, type, adjust))
    }
    fun deleteLayers(ids: List<String>) {
        if (state.value.layers.size <= ids.size) { listener.onMessage(tr("Minimal harus ada satu layer")); return }
        post(Command.DeleteLayers(ids))
    }
    fun duplicateLayer(id: String) = post(Command.DuplicateLayer(id))
    /** delta +1 = naik satu tingkat. */
    fun moveLayers(ids: List<String>, delta: Int) = post(Command.MoveLayers(ids, delta))
    fun setActiveLayer(id: String) = post(Command.SetActive(id))
    fun setMaskEdit(on: Boolean) = post(Command.SetMaskEdit(on))
    fun setLayerProps(cmd: Command.SetLayerProps) = post(cmd)
    fun renameLayer(id: String, name: String) = post(Command.SetLayerProps(id, name = name))
    fun setLayerVisible(id: String, visible: Boolean) = post(Command.SetLayerProps(id, visible = visible))
    fun setLayerOpacity(id: String, opacity: Float) = post(Command.SetLayerProps(id, opacity = opacity))
    fun setLayerLocked(id: String, locked: Boolean) = post(Command.SetLayerProps(id, locked = locked))
    fun clearLayer(id: String) = post(Command.ClearLayers(listOf(id)))

    /**
     * Nama layer yang ditulis bersama (tinta dan stabilo di buku catatan), yang utama dulu. Area terpilih di layer-layer
     * ini dipindah dan dihapus bersama.
     */
    var linkedNames: List<String> = emptyList()

    private fun linkedLayers(): List<LayerInfo> = state.value.layers
        .filter { it.name in linkedNames && it.visible && !it.locked && it.type != LayerType.ADJUST }.sortedBy { linkedNames.indexOf(it.name) }

    /** Hapus isi seleksi: layer aktif, atau semua layer tulisan di buku catatan. */
    fun clearSelected() {
        val ids = linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if (ids.isNotEmpty()) post(Command.ClearLayers(ids))
    }

    /** SL-04: isi seleksi aktif dengan warna brush. */
    fun fillSelection() {
        val sel = selection ?: run { listener.onMessage(tr("Buat seleksi dulu")); return }
        val id = state.value.activeLayerId ?: return
        post(Command.Fill(id, sel, 0, 0, docW, docH, brush.color))
    }
    fun addMask(id: String) = post(Command.AddMask(id, fromSelection = selection != null))
    fun removeMask(id: String, apply: Boolean) = post(Command.RemoveMask(id, apply))
    fun groupLayers(ids: List<String>, name: String) = post(Command.GroupLayers(ids, name))
    fun ungroup(groupId: String) = post(Command.Ungroup(groupId))
    fun setGroupProps(cmd: Command.SetGroupProps) = post(cmd)
    fun mergeDown(id: String) = post(Command.MergeDown(id))
    fun mergeLayers(ids: List<String>) = post(Command.MergeLayers(ids))
    fun flatten() = post(Command.Flatten)

    /** CV-06: ubah ukuran canvas. [scaleContent] = gambar ikut diskalakan, selain itu diletakkan sesuai [anchorX/Y] (0..1). */
    fun resizeCanvas(w: Int, h: Int, scaleContent: Boolean, anchorX: Float = 0.5f, anchorY: Float = 0.5f) {
        val m = android.graphics.Matrix()
        if (scaleContent) m.setScale(w.toFloat() / docW, h.toFloat() / docH)
        else m.setTranslate((w - docW) * anchorX, (h - docH) * anchorY)
        docW = w; docH = h
        selection = null
        post(Command.Resize(w, h, matrixValues(m)))
        view.post { fitPage() }
    }

    /** Potong canvas ke batas seleksi. */
    fun cropToSelection() {
        val sel = selection ?: run { listener.onMessage(tr("Buat seleksi dulu untuk memotong")); return }
        val b = SelectionOps.bounds(sel, docW, docH) ?: return
        val w = b[2] - b[0]; val h = b[3] - b[1]
        val m = android.graphics.Matrix().apply { setTranslate(-b[0].toFloat(), -b[1].toFloat()) }
        docW = w; docH = h
        selection = null
        post(Command.Resize(w, h, matrixValues(m)))
        view.post { fitPage() }
    }

    fun loadTip(id: String, alpha: ByteArray, w: Int, h: Int) = post(Command.LoadTip(id, alpha, w, h))

    /** [callback] dipanggil di thread utama. */
    fun save(callback: (SaveData) -> Unit) = post(Command.Save { data -> main.post { callback(data) } })
    fun export(transparent: Boolean, callback: (Bitmap?) -> Unit) =
        post(Command.Export(transparent) { bmp -> main.post { callback(bmp) } })
    fun snapshot(maxSide: Int, callback: (Bitmap) -> Unit) =
        post(Command.Snapshot(maxSide) { bmp -> callback(bmp) })

    /** Goresan selesai sejak terakhir diambil, untuk log data goresan (LY-06). */
    /** Peran penonton di buku bersama: kanvas hanya bisa dilihat, digeser, dan di-zoom. */
    var readOnly = false
    private var drawMask = false

    /**
     * Gambar goresan dari kolaborator. [points] = x, y, tekanan per titik (stride 3).
     * Tidak masuk riwayat undo lokal. Mengembalikan false kalau layer tidak ada.
     */
    fun applyRemoteStroke(layerId: String, brush: BrushSettings, points: FloatArray, erase: Boolean, seed: Long): Boolean {
        if (state.value.layers.none { it.id == layerId }) return false
        val n = points.size / 3
        val full = FloatArray(n * Stroke.POINT_STRIDE)
        val stamps = StampList(n * 2 + 8)
        val b = StrokeBuilder(brush, seed)
        for (i in 0 until n) {
            val x = points[i * 3]; val y = points[i * 3 + 1]; val p = points[i * 3 + 2]
            full[i * Stroke.POINT_STRIDE] = x; full[i * Stroke.POINT_STRIDE + 1] = y; full[i * Stroke.POINT_STRIDE + 2] = p
            b.addPoint(x, y, p, stamps)
        }
        val stroke = Stroke(layerId, brush, stamps, full, erase, seed)
        // Ikut log goresan halaman, supaya tulisan kolaborator juga bisa dicari.
        strokeLog.add(stroke)
        post(Command.Commit(stroke, record = false))
        return true
    }

    fun takeStrokeLog(): List<Stroke> = ArrayList(strokeLog).also { strokeLog.clear() }

    fun release() {
        main.removeCallbacks(longPress)
        main.removeCallbacks(quickShapeCheck)
        worker.shutdown()
        front.release(true)
    }

    // ================================================================ seleksi (SL-xx)

    fun selectAll() = setSelection(ByteArray(docW * docH) { -1 })
    fun deselect() = setSelection(null)

    /** Ubah warna goresan vektor di dalam seleksi. [done] = jumlah goresan (di thread utama). */
    fun recolorSelectedStrokes(color: Int, done: (Int) -> Unit) {
        // Di buku catatan: tintanya; kalau yang terpilih hanya stabilo, stabilonya.
        val ids = linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if (ids.isEmpty()) return done(0)
        post(Command.VectorRecolorSelection(ids, color) { n -> main.post { done(n) } })
    }
    fun invertSelection() {
        val s = selection ?: run { selectAll(); return }
        setSelection(SelectionOps.invert(s))
    }
    fun selectLayerContent() {
        val id = state.value.activeLayerId ?: return
        post(Command.ReadPixels(id) { px, w, h ->
            worker.execute {
                val m = SelectionOps.fromAlpha(px, w, h)
                main.post { setSelection(if (SelectionOps.isEmpty(m)) null else m) }
            }
        })
    }

    private fun setSelection(mask: ByteArray?) {
        val m = mask?.takeIf { it.size == docW * docH && !SelectionOps.isEmpty(it) }
        selection = m
        post(Command.SetSelection(m?.copyOf(), docW, docH))
    }

    // ================================================================ filter

    fun beginFilter(): Boolean {
        val l = state.value.activeLayer ?: return false
        if (l.type == LayerType.ADJUST || l.type == LayerType.VECTOR) { listener.onMessage(tr("Filter hanya untuk layer raster")); return false }
        post(Command.FilterBegin(l.id)); return true
    }
    fun updateFilter(type: FilterType, p: FloatArray) = post(Command.FilterUpdate(type, p))
    fun commitFilter() = post(Command.FilterCommit)
    fun cancelFilter() = post(Command.FilterCancel)

    // ================================================================ penempatan gambar & teks

    /** IM-02: gambar ditampilkan melayang dan bisa digeser, diskalakan, diputar. */
    fun beginPlaceImage(bitmap: Bitmap, fitExact: Boolean, addLayerAbove: Boolean = true, topLeft: FloatArray? = null) {
        if (docW == 0) { bitmap.recycle(); return }
        val pw = bitmap.width; val ph = bitmap.height
        val scale = if (!addLayerAbove) min(1f, min(docW * 0.9f / pw, docH * 0.9f / ph))
        else min(docW.toFloat() / pw, docH.toFloat() / ph) * (if (fitExact) 1f else 0.8f)
        placeMatrix.reset()
        placeMatrix.setScale(scale, scale)
        if (topLeft != null) {
            // Di posisi tertentu (mis. menggantikan tulisan tangan), tetap di dalam halaman.
            val x = topLeft[0].coerceIn(0f, max(0f, docW - pw * scale)); val y = topLeft[1].coerceIn(0f, max(0f, docH - ph * scale))
            placeMatrix.postTranslate(x, y)
        } else placeMatrix.postTranslate((docW - pw * scale) / 2f, (docH - ph * scale) / 2f)
        placeOpacity = 1f
        placeAddAbove = addLayerAbove
        placing = true
        mode = Mode.IDLE
        post(Command.PlaceBegin(bitmap, matrixValues(placeMatrix)))
    }

    fun setPlaceOpacity(opacity: Float) {
        placeOpacity = opacity
        post(Command.PlaceUpdate(matrixValues(placeMatrix), placeOpacity))
    }

    fun commitPlace(name: String = tr("Gambar")) {
        if (!placing) return
        placing = false
        mode = Mode.IDLE
        post(Command.PlaceCommit(name, placeAddAbove))
    }

    fun cancelPlace() {
        if (!placing) return
        placing = false
        mode = Mode.IDLE
        post(Command.PlaceCancel)
    }

    // ================================================================ transform & liquify

    /** TR-01: layer aktif (atau isi seleksi) melayang di dalam kotak transform. */
    fun beginTransform() {
        val sel = selection
        val linked = if (sel != null) linkedLayers() else emptyList()
        val active = state.value.activeLayer
        val l = linked.firstOrNull { it.id == active?.id } ?: linked.firstOrNull() ?: active ?: return
        if (l.type == LayerType.ADJUST) { listener.onMessage(tr("Adjustment layer tidak bisa ditransformasi")); return }
        if (l.locked) { listener.onMessage(tr("Layer aktif terkunci")); return }
        val start = { b: FloatArray ->
            tBounds = b
            tMatrix.reset()
            transformDistort = false
            tCorners = boundsCorners(tMatrix)
            transforming = true
            post(Command.TransformBegin(l.id, b, useSelection = sel != null, alsoIds = linked.map { it.id }))
            sendTransform()
        }
        if (sel != null) {
            val b = SelectionOps.bounds(sel, docW, docH) ?: return
            start(floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat()))
        } else {
            post(Command.ReadPixels(l.id) { px, w, h ->
                worker.execute {
                    val b = SelectionOps.bounds(SelectionOps.fromAlpha(px, w, h), w, h)
                    main.post {
                        if (b == null) listener.onMessage(tr("Layer kosong"))
                        else start(floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat()))
                    }
                }
            })
        }
    }

    /** Salin tulisan di dalam seleksi. [done] di thread utama; null = tidak ada tulisan di dalamnya. */
    fun copySelected(pxPerMm: Float?, done: (InkClip?) -> Unit) {
        val ids = linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if (selection == null || ids.isEmpty()) return done(null)
        post(Command.CopySelection(ids) { strokes, image, bounds ->
            main.post { done(if (bounds == null) null else InkClip(strokes, image, bounds, pxPerMm)) }
        })
    }

    /**
     * Tempel [clip] di tengah bagian halaman yang terlihat, melayang sampai diterapkan. Goresan masuk ke layer
     * bernama sama (stabilo ke Stabilo). False = tidak ada layer yang bisa ditulisi.
     */
    fun beginPaste(clip: InkClip, pxPerMm: Float?): Boolean {
        if (docW == 0) return false
        if (isTransforming) commitTransform()
        val a = toDoc(0f, 0f).copyOf(); val b = toDoc(view.width.toFloat(), view.height.toFloat()).copyOf()
        fun mid(p: Float, q: Float, size: Int) = (min(p, q).coerceIn(0f, size.toFloat()) + max(p, q).coerceIn(0f, size.toFloat())) / 2f
        val cx = mid(a[0], b[0], docW); val cy = mid(a[1], b[1], docH)
        if (clip.image != null) {
            val s = clip.scaleFor(pxPerMm, docW, docH)
            val w = max(1, (clip.width * s).roundToInt()); val h = max(1, (clip.height * s).roundToInt())
            // Salinan baru: gambar yang ditempatkan dilepas setelah dipasang, sedangkan tempelan bisa dipakai lagi.
            val bmp = Bitmap.createScaledBitmap(clip.image, w, h, true).let { if (it === clip.image) it.copy(Bitmap.Config.ARGB_8888, false) else it }
            beginPlaceImage(bmp, fitExact = false, addLayerAbove = false, topLeft = clip.topLeft(w.toFloat(), h.toFloat(), cx, cy, docW, docH))
            return true
        }
        fun usable(l: LayerInfo?) = l != null && l.visible && !l.locked && l.type != LayerType.ADJUST
        val fallback = (linkedLayers().firstOrNull() ?: state.value.activeLayer)?.takeIf(::usable) ?: return false
        val placed = clip.place(pxPerMm, docW, docH, cx, cy)
        val byLayer = LinkedHashMap<String, List<VectorStroke>>()
        for ((name, list) in placed.strokes) {
            val target = state.value.layers.firstOrNull { it.name == name && usable(it) } ?: fallback
            byLayer[target.id] = byLayer[target.id].orEmpty() + list
        }
        if (selection != null) setSelection(null)
        tBounds = placed.bounds
        tMatrix.reset()
        transformDistort = false
        tCorners = boundsCorners(tMatrix)
        transforming = true
        post(Command.PasteBegin(byLayer, placed.bounds))
        sendTransform()
        return true
    }

    fun flipTransform(horizontal: Boolean) {
        if (!transforming) return
        val cx = (tBounds[0] + tBounds[2]) / 2f; val cy = (tBounds[1] + tBounds[3]) / 2f
        if (transformDistort) {
            val c = tCorners
            tCorners = if (horizontal) floatArrayOf(c[2], c[3], c[0], c[1], c[6], c[7], c[4], c[5])
            else floatArrayOf(c[6], c[7], c[4], c[5], c[2], c[3], c[0], c[1])
        } else {
            tMatrix.preScale(if (horizontal) -1f else 1f, if (horizontal) 1f else -1f, cx, cy)
        }
        sendTransform()
    }

    fun rotateTransform(degrees: Float) {
        if (!transforming || transformDistort) return
        val c = boundsCorners(tMatrix)
        val cx = (c[0] + c[4]) / 2f; val cy = (c[1] + c[5]) / 2f
        tMatrix.postRotate(degrees, cx, cy)
        sendTransform()
    }

    fun commitTransform() {
        // Tulisan yang pindah masuk log goresan di posisi barunya, supaya tetap bisa dicari dan diubah ke teks.
        if (transforming || liquifying) post(Command.TransformCommit { moved ->
            main.post { moved.forEach { (id, s) -> strokeLog.add(Stroke(id, s.brush, StampList(1), s.points, s.erase, s.seed)) } }
        })
        transforming = false; liquifying = false
        liqMesh = null
        tempLines = FloatArray(0); tempHandles = FloatArray(0)
        if (selection != null) setSelection(null)
        updateGuides()
    }

    fun cancelTransform() {
        if (transforming || liquifying) post(Command.TransformCancel)
        transforming = false; liquifying = false
        liqMesh = null
        tempLines = FloatArray(0); tempHandles = FloatArray(0)
        updateGuides()
    }

    val isTransforming get() = transforming || liquifying

    private fun boundsCorners(m: android.graphics.Matrix): FloatArray {
        val b = tBounds
        val c = floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3])
        m.mapPoints(c)
        return c
    }

    private fun currentCorners() = if (transformDistort) tCorners else boundsCorners(tMatrix)

    private fun sendTransform() {
        if (!transforming) return
        val c = currentCorners()
        post(Command.TransformUpdate(Mesh.fromCorners(tBounds, c, if (transformDistort) 16 else 1)))
        tempLines = floatArrayOf(c[0], c[1], c[2], c[3], c[2], c[3], c[4], c[5], c[4], c[5], c[6], c[7], c[6], c[7], c[0], c[1])
        tempHandles = c
        updateGuides()
    }

    // ================================================================ input

    /**
     * Bila diisi, ketukan satu jari/pen tidak menggambar melainkan dikirim sebagai koordinat dokumen
     * (dipakai untuk memutar rekaman dari tulisan). Dua jari tetap menggeser/zoom canvas.
     */
    var tapHandler: ((Float, Float) -> Unit)? = null
    private var tapX = 0f
    private var tapY = 0f
    private var tapValid = false
    private var tapAt = 0L

    private fun handleTap(e: MotionEvent, h: (Float, Float) -> Unit) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tapX = e.x; tapY = e.y; tapValid = true }
            MotionEvent.ACTION_MOVE -> if (hypot(e.x - tapX, e.y - tapY) > 24f * view.resources.displayMetrics.density) tapValid = false
            MotionEvent.ACTION_UP -> if (tapValid) { val d = toDoc(e.x, e.y); h(d[0], d[1]) }
        }
    }

    /** NT-10: jendela zoom. Selama diisi, area ini selalu dipertahankan memenuhi canvas (juga saat ukuran berubah). */
    var zoomRect: FloatArray? = null
        set(v) {
            field = v
            if (v != null) showDocRect(v[0], v[1], v[2], v[3]) else fitPage()
        }

    /** Tampilkan area dokumen [l, t, r, b] memenuhi layar (jendela zoom catatan). */
    fun showDocRect(l: Float, t: Float, r: Float, b: Float) {
        val vw = view.width.toFloat(); val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || r <= l || b <= t) return
        val s = min(vw / (r - l), vh / (b - t))
        viewMatrix.reset()
        viewMatrix.setScale(s, s)
        viewMatrix.postTranslate(-l * s + (vw - (r - l) * s) / 2f, -t * s + (vh - (b - t) * s) / 2f)
        publishView()
    }

    fun onTouchEvent(e: MotionEvent): Boolean {
        if (!state.value.ready) return true
        tapHandler?.let { h ->
            if (mode == Mode.IDLE && e.pointerCount == 1 && !placing && !transforming) { handleTap(e, h); return true }
        }
        if (placing) return handlePlace(e, isImage = true)
        if (transforming) return handleTransform(e)
        if (guideEdit && (symmetry != null || perspective != null)) return handleGuideEdit(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(e)
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.DRAW -> moveDraw(e)
                Mode.DRAG -> moveDrag(e)
                Mode.GESTURE -> moveGesture(e)
                Mode.SAMPLE -> e.findPointerIndex(drawPointer).takeIf { it >= 0 }?.let { sampleAtView(e.getX(it), e.getY(it)) }
                    ?: sampleAtView(e.getX(0), e.getY(0))
                else -> Unit
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onPointerUp(e)
            MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.DRAW) cancelStroke()
                if (mode == Mode.DRAG) cancelDrag()
                endGesture(allowTap = false)
                mode = Mode.IDLE
            }
        }
        return true
    }

    private fun isPen(tool: Int) = tool == MotionEvent.TOOL_TYPE_STYLUS ||
        tool == MotionEvent.TOOL_TYPE_ERASER || tool == MotionEvent.TOOL_TYPE_MOUSE

    private fun canDraw(e: MotionEvent, idx: Int): Boolean {
        val type = e.getToolType(idx)
        if (tapHandler != null || readOnly) return false
        return isPen(type) || (type == MotionEvent.TOOL_TYPE_FINGER && fingerDraws && e.pointerCount == 1)
    }

    private fun onPointerDown(e: MotionEvent) {
        val idx = e.actionIndex
        val type = e.getToolType(idx)
        when (mode) {
            Mode.IDLE -> {
                if (canDraw(e, idx)) {
                    drawPointer = e.getPointerId(idx)
                    drawToolType = type
                    toolDown(e, idx)
                } else if (type == MotionEvent.TOOL_TYPE_FINGER) {
                    startGesture(e)
                }
            }
            Mode.DRAW, Mode.DRAG -> {
                // Jari kedua saat memakai jari: berubah jadi gestur canvas.
                if (drawToolType == MotionEvent.TOOL_TYPE_FINGER && type == MotionEvent.TOOL_TYPE_FINGER) {
                    if (mode == Mode.DRAW) cancelStroke() else cancelDrag()
                    startGesture(e)
                }
                else if (drawToolType == MotionEvent.TOOL_TYPE_FINGER && isPen(type)) {
                    // Telapak menyentuh lebih dulu daripada pen: coretannya dibatalkan, pen yang menang.
                    if (mode == Mode.DRAW) cancelStroke() else cancelDrag()
                    drawPointer = e.getPointerId(idx)
                    drawToolType = type
                    toolDown(e, idx)
                }
                // Saat pen aktif, sentuhan lain (telapak) diabaikan (IN-02).
            }
            Mode.GESTURE -> if (type == MotionEvent.TOOL_TYPE_FINGER) {
                main.removeCallbacks(longPress)
                resetGestureBaseline(e)
            } else if (isPen(type)) {
                // Pen datang saat jari menyentuh: pen yang menang.
                endGesture(allowTap = false)
                drawPointer = e.getPointerId(idx)
                drawToolType = type
                toolDown(e, idx)
            }
            else -> Unit
        }
    }

    private fun onPointerUp(e: MotionEvent) {
        val idx = e.actionIndex
        val id = e.getPointerId(idx)
        val last = e.actionMasked == MotionEvent.ACTION_UP
        when (mode) {
            Mode.DRAW -> if (id == drawPointer) {
                if (isCanceled(e) || fingerTapped(e, idx)) cancelStroke() else endStroke(e, idx)
                mode = if (last) Mode.IDLE else Mode.BLOCKED
            }
            Mode.DRAG -> if (id == drawPointer) {
                if (isCanceled(e) || fingerTapped(e, idx)) cancelDrag() else endDrag()
                mode = if (last) Mode.IDLE else Mode.BLOCKED
            }
            Mode.GESTURE -> if (last) { endGesture(allowTap = true); mode = Mode.IDLE } else resetGestureBaseline(e, excludeIndex = idx)
            Mode.SAMPLE -> if (last || id == drawPointer) {
                if (tool == Tool.EYEDROPPER) { tool = Tool.BRUSH; listener.onToolChanged(Tool.BRUSH) }
                mode = if (last) Mode.IDLE else Mode.BLOCKED
                drawPointer = INVALID
            }
            Mode.BLOCKED -> if (last) mode = Mode.IDLE
            else -> if (last) mode = Mode.IDLE
        }
    }

    /** Jari yang menggambar mengetuk selotip, tautan, atau komentar: itu ketukan, bukan titik tinta. */
    private fun fingerTapped(e: MotionEvent, idx: Int): Boolean {
        if (drawToolType != MotionEvent.TOOL_TYPE_FINGER || e.eventTime - tapAt > TAP_MS) return false
        val x = e.getX(idx); val y = e.getY(idx)
        if (hypot(x - tapX, y - tapY) > SLOP) return false
        val d = toDoc(x, y)
        return fingerTapHandler?.invoke(d[0], d[1]) == true
    }

    /** IN-02: Android menandai sentuhan telapak yang dibatalkan dengan FLAG_CANCELED. */
    private fun isCanceled(e: MotionEvent) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (e.flags and MotionEvent.FLAG_CANCELED) != 0

    /** IN-07: tombol samping pen. */
    private fun penButtonPressed(e: MotionEvent) =
        isPen(drawToolType) && (e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY)) != 0

    private fun toolDown(e: MotionEvent, idx: Int) {
        tapX = e.getX(idx); tapY = e.getY(idx); tapAt = e.eventTime
        if (fingerDraws && drawToolType == MotionEvent.TOOL_TYPE_STYLUS) listener.onPenUsed()
        var t = tool
        if (penButtonPressed(e)) when (penButton) {
            PenButtonAction.NONE -> Unit
            PenButtonAction.EYEDROPPER -> t = Tool.EYEDROPPER
            PenButtonAction.ERASER -> t = Tool.ERASER
            PenButtonAction.UNDO -> { undo(); mode = Mode.BLOCKED; return }
        }
        if (drawToolType == MotionEvent.TOOL_TYPE_ERASER) t = Tool.ERASER
        when (t) {
            Tool.EYEDROPPER -> { mode = Mode.SAMPLE; sampleAtView(e.getX(idx), e.getY(idx)) }
            Tool.BRUSH, Tool.ERASER, Tool.SMUDGE, Tool.BLUR -> startStroke(e, idx, t)
            Tool.TRANSFORM -> mode = Mode.BLOCKED
            else -> startDrag(e, idx, t)
        }
    }

    // ---------------------------------------------------------------- menggambar

    private fun pressureOf(raw: Float) =
        if (drawToolType == MotionEvent.TOOL_TYPE_FINGER) 0.6f else pressureProfile.map(raw)

    private fun pointBounds(points: FloatArray, size: Float): FloatArray {
        val st = Stroke.POINT_STRIDE
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i + 1 < points.size) {
            l = min(l, points[i]); r = max(r, points[i]); t = min(t, points[i + 1]); b = max(b, points[i + 1])
            i += st
        }
        val pad = size / 2f
        return floatArrayOf(l - pad, t - pad, r + pad, b + pad)
    }

    private fun toDoc(x: Float, y: Float): FloatArray {
        pts[0] = x; pts[1] = y
        inverse.mapPoints(pts)
        return pts
    }

    private fun docPerPx() = 1f / currentScale().coerceAtLeast(0.001f)

    private fun checkLayer(layer: LayerInfo?, allowVector: Boolean = true): Boolean {
        if (layer == null) return false
        if (!layer.visible) { listener.onMessage(tr("Layer aktif disembunyikan")); return false }
        if (layer.locked) { listener.onMessage(tr("Layer aktif terkunci")); return false }
        val maskEdit = state.value.editingMask && layer.hasMask
        if (layer.type == LayerType.ADJUST && !maskEdit) { listener.onMessage(tr("Adjustment layer: pilih mask-nya untuk melukis")); return false }
        if (!allowVector && layer.type == LayerType.VECTOR) { listener.onMessage(tr("Alat ini tidak bisa dipakai di layer vektor")); return false }
        return true
    }

    private fun startStroke(e: MotionEvent, idx: Int, t: Tool) {
        val layer = state.value.activeLayer
        val maskEdit = state.value.editingMask && layer?.hasMask == true
        val vector = layer?.type == LayerType.VECTOR && !maskEdit
        if (!checkLayer(layer, allowVector = t == Tool.BRUSH || t == Tool.ERASER)) { mode = Mode.BLOCKED; return }
        layer!!

        view.requestUnbufferedDispatch(e)
        predictor.record(e)
        strokeTool = t
        drawLayerId = layer.id
        drawLayerVector = vector
        strokeBrush = when (t) {
            Tool.ERASER -> eraser.copy(color = 0xFF000000.toInt())
            Tool.SMUDGE -> smudgeBrush
            Tool.BLUR -> blurBrush
            else -> brush
        }
        direct = when {
            vector -> null
            t == Tool.ERASER -> DirectKind.ERASE
            t == Tool.SMUDGE -> DirectKind.SMUDGE
            t == Tool.BLUR -> DirectKind.BLUR
            maskEdit -> if (lum(brush.color) < 0.5f) DirectKind.ERASE else DirectKind.PAINT
            brush.wet > 0f -> DirectKind.WET
            layer.alphaLock -> DirectKind.PAINT
            // Blend mode / clipping: digambar langsung ke layer supaya pratinjaunya sudah benar saat menulis
            // (contoh: stabilo multiply tetap di bawah tulisan).
            layer.blend != BlendMode.NORMAL || layer.clip -> DirectKind.PAINT
            else -> null
        }
        if (maskEdit && t == Tool.BRUSH) strokeBrush = strokeBrush.copy(color = 0xFFFFFFFF.toInt())
        drawMask = maskEdit
        strokeSeed = SystemClock.uptimeMillis()
        val b = StrokeBuilder(strokeBrush, strokeSeed)
        builder = b
        strokeStamps = StampList(1024)
        strokePoints = PointList()
        strokeStartTime = e.eventTime
        shaped = false
        mode = Mode.DRAW
        direct?.let { renderer.commands.add(Command.DirectBegin(layer.id, it)) }

        val d = toDoc(e.getX(idx), e.getY(idx))
        val p = pressureOf(e.getPressure(idx))
        stabilizer.reset(d[0], d[1], p)
        perspDir = null
        perspWaiting = perspective != null
        perspOrigin[0] = d[0]; perspOrigin[1] = d[1]
        val fresh = StampList(8)
        emitPoint(b, fresh, d[0], d[1], p, e.getAxisValue(MotionEvent.AXIS_TILT, idx), e.eventTime)
        send(start = true, fresh = fresh, predicted = null, eventTime = e.eventTime)
        lastMoveTime = SystemClock.uptimeMillis()
        scheduleQuickShape()
    }

    private fun moveDraw(e: MotionEvent) {
        val idx = e.findPointerIndex(drawPointer)
        if (idx < 0) return
        predictor.record(e)
        if (shaped) return
        val b = builder ?: return
        val fresh = StampList(64)
        var moved = false
        for (h in 0 until e.historySize) {
            moved = feed(b, fresh, e.getHistoricalX(idx, h), e.getHistoricalY(idx, h),
                pressureOf(e.getHistoricalPressure(idx, h)),
                e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h), e.getHistoricalEventTime(h)) || moved
        }
        moved = feed(b, fresh, e.getX(idx), e.getY(idx), pressureOf(e.getPressure(idx)),
            e.getAxisValue(MotionEvent.AXIS_TILT, idx), e.eventTime) || moved
        val usePrediction = direct == null && stabilizer.mode == StabilizerMode.OFF && perspective == null
        send(start = false, fresh = fresh, predicted = if (usePrediction) predictTail(b) else null, eventTime = e.eventTime)
        if (moved) { lastMoveTime = SystemClock.uptimeMillis(); scheduleQuickShape() }
    }

    /** Titik view -> stabilizer -> perspektif -> builder. True bila titik bergerak cukup jauh. */
    private fun feed(b: StrokeBuilder, fresh: StampList, vx: Float, vy: Float, p: Float, tilt: Float, time: Long): Boolean {
        val d = toDoc(vx, vy)
        val prevX = stab[0]; val prevY = stab[1]
        if (!stabilizer.feed(d[0], d[1], p, docPerPx(), stab)) return false
        var x = stab[0]; var y = stab[1]
        val persp = perspective
        if (persp != null) {
            if (perspWaiting) {
                val dx = x - perspOrigin[0]; val dy = y - perspOrigin[1]
                if (hypot(dx, dy) < 10f * docPerPx()) return false
                perspDir = persp.direction(perspOrigin[0], perspOrigin[1], dx, dy)
                perspWaiting = false
            }
            perspDir?.let { dir ->
                val t = (x - perspOrigin[0]) * dir[0] + (y - perspOrigin[1]) * dir[1]
                x = perspOrigin[0] + dir[0] * t; y = perspOrigin[1] + dir[1] * t
            }
        }
        emitPoint(b, fresh, x, y, stab[2], tilt, time)
        return hypot(x - prevX, y - prevY) > 3f * docPerPx()
    }

    private fun emitPoint(b: StrokeBuilder, fresh: StampList, x: Float, y: Float, p: Float, tilt: Float, time: Long) {
        b.addPoint(x, y, p, fresh)
        strokePoints.add(x, y, p, tilt, (time - strokeStartTime).toFloat())
    }

    private fun endStroke(e: MotionEvent, idx: Int) {
        main.removeCallbacks(quickShapeCheck)
        val b = builder
        if (b != null) {
            if (!shaped) {
                val fresh = StampList(8)
                feed(b, fresh, e.getX(idx), e.getY(idx), pressureOf(e.getPressure(idx)),
                    e.getAxisValue(MotionEvent.AXIS_TILT, idx), e.eventTime)
                send(start = false, fresh = fresh, predicted = null, eventTime = e.eventTime)
            }
            var points = strokePoints.toArray()
            if (!shaped && postCorrection > 0f && direct == null) {
                val smooth = PostCorrection.smooth(points, postCorrection)
                if (smooth !== points) {
                    points = smooth
                    strokeStamps = expand(rebuild(points))
                }
            }
            val mirrors = if (drawLayerVector) symmetry?.mapPoints(points) ?: emptyList() else emptyList()
            val erase = strokeTool == Tool.ERASER
            val stroke = Stroke(drawLayerId, strokeBrush, strokeStamps, points, erase, strokeSeed, mirrors)
            strokeLog.add(stroke)
            val replayable = !drawMask && (strokeTool == Tool.BRUSH || strokeTool == Tool.ERASER) && strokeBrush.wet <= 0f &&
                mirrors.isEmpty() && (drawLayerVector || rebuild(points).size == strokeStamps.size)
            listener.onStrokeFinished(stroke, replayable)
            if (!erase) listener.onStrokeCommitted(pointBounds(points, strokeBrush.size))
            if (direct != null) {
                post(Command.DirectEnd)
            } else {
                renderer.commands.add(Command.Commit(stroke))
                if (drawLayerVector && erase) requestRedraw() else front.commit()
            }
        }
        builder = null
        drawPointer = INVALID
    }

    private fun cancelStroke() {
        main.removeCallbacks(quickShapeCheck)
        if (direct != null) post(Command.DirectEnd) else front.cancel()
        builder = null
        drawPointer = INVALID
    }

    /** Stamp baru dari titik (x, y, p, ...) dengan seed yang sama. */
    private fun rebuild(points: FloatArray): StampList {
        val b = StrokeBuilder(strokeBrush, strokeSeed)
        val out = StampList(points.size / Stroke.POINT_STRIDE * 2 + 8)
        var i = 0
        while (i < points.size) { b.addPoint(points[i], points[i + 1], points[i + 2], out); i += Stroke.POINT_STRIDE }
        return out
    }

    /** Simetri dan pola diterapkan ke stamp (untuk raster). */
    private fun expand(stamps: StampList): StampList {
        var s = stamps
        if (!drawLayerVector) symmetry?.let { s = it.apply(s) }
        if (pattern) s = Pattern.wrap(s, docW, docH)
        return s
    }

    private fun scheduleQuickShape() {
        main.removeCallbacks(quickShapeCheck)
        if (quickShape && direct == null && strokeTool == Tool.BRUSH) main.postDelayed(quickShapeCheck, QUICKSHAPE_MS)
    }

    /** BR-12: pen ditahan diam di akhir goresan -> garis atau elips rapi. */
    private fun tryQuickShape() {
        if (mode != Mode.DRAW || shaped || builder == null) return
        if (SystemClock.uptimeMillis() - lastMoveTime < QUICKSHAPE_MS - 20) return
        val raw = strokePoints.toArray()
        val outline = Shapes.detect(raw) ?: return
        var avgP = 0f
        val n = raw.size / Stroke.POINT_STRIDE
        for (i in 0 until n) avgP += raw[i * Stroke.POINT_STRIDE + 2]
        avgP /= n.coerceAtLeast(1)
        applyShape(outline, avgP)
        listener.onMessage("QuickShape")
    }

    private fun applyShape(outline: FloatArray, p: Float) {
        shaped = true
        val pl = PointList()
        var i = 0
        while (i + 1 < outline.size) { pl.add(outline[i], outline[i + 1], p, 0f, 0f); i += 2 }
        strokePoints = pl
        val stamps = expand(rebuild(pl.toArray()))
        strokeStamps = stamps
        front.renderFrontBufferedLayer(
            FrontEvent(false, stamps, null, strokeBrush, state.value.activeLayer?.opacity ?: 1f, renderer.viewGl,
                SystemClock.uptimeMillis(), replace = true)
        )
    }

    private fun predictTail(b: StrokeBuilder): StampList? {
        if (!predictionEnabled) return null
        val predicted = predictor.predict() ?: return null
        try {
            if (predicted.pointerCount == 0) return null
            val idx = predicted.findPointerIndex(drawPointer).let { if (it < 0) 0 else it }
            val ghost = b.copy()
            val out = StampList(32)
            for (h in 0 until predicted.historySize) {
                val d = toDoc(predicted.getHistoricalX(idx, h), predicted.getHistoricalY(idx, h))
                ghost.addPoint(d[0], d[1], pressureOf(predicted.getHistoricalPressure(idx, h)), out)
            }
            val d = toDoc(predicted.getX(idx), predicted.getY(idx))
            ghost.addPoint(d[0], d[1], pressureOf(predicted.getPressure(idx)), out)
            return expand(out)
        } finally {
            predicted.recycle()
        }
    }

    private fun send(start: Boolean, fresh: StampList, predicted: StampList?, eventTime: Long) {
        val expanded = expand(fresh)
        strokeStamps.addAll(expanded)
        if (direct != null) {
            if (expanded.size > 0) post(Command.DirectStamps(expanded, strokeBrush))
            return
        }
        if (drawLayerVector && strokeTool == Tool.ERASER) return
        val alpha = state.value.activeLayer?.opacity ?: 1f
        front.renderFrontBufferedLayer(FrontEvent(start, expanded, predicted, strokeBrush, alpha, renderer.viewGl, eventTime))
    }

    // ---------------------------------------------------------------- alat seret

    private fun startDrag(e: MotionEvent, idx: Int, t: Tool) {
        val layer = state.value.activeLayer
        val needsLayer = t == Tool.FILL || t == Tool.GRADIENT || t == Tool.SHAPE || t == Tool.LIQUIFY || t == Tool.VECTOR_EDIT
        if (needsLayer && !checkLayer(layer, allowVector = t == Tool.SHAPE || t == Tool.VECTOR_EDIT)) { mode = Mode.BLOCKED; return }
        if (t == Tool.VECTOR_EDIT && layer?.type != LayerType.VECTOR) { listener.onMessage(tr("Pilih layer vektor dulu")); mode = Mode.BLOCKED; return }
        dragTool = t
        val d = toDoc(e.getX(idx), e.getY(idx))
        dragStart = floatArrayOf(d[0], d[1])
        dragEnd = floatArrayOf(d[0], d[1])
        dragMoved = 0f
        lasso.clear(); lasso.add(d[0]); lasso.add(d[1])
        mode = Mode.DRAG
        when (t) {
            Tool.SELECT -> if (selectShape == SelectShape.BRUSH) {
                brushSel = (selection ?: ByteArray(docW * docH)).copyOf()
                paintSelection(d[0], d[1])
            }
            Tool.SHAPE -> {
                strokeBrush = brush
                strokeSeed = SystemClock.uptimeMillis()
                drawLayerId = layer!!.id
                drawLayerVector = layer.type == LayerType.VECTOR
                strokeTool = Tool.BRUSH
                direct = null
            }
            Tool.LIQUIFY -> {
                if (!liquifying) {
                    val full = floatArrayOf(0f, 0f, docW.toFloat(), docH.toFloat())
                    post(Command.TransformBegin(layer!!.id, full, useSelection = false))
                    liqMesh = Mesh.identity(full, LIQ_GRID)
                    liqOrig = liqMesh!!.pts.copyOf()
                    liquifying = true
                }
            }
            else -> Unit
        }
    }

    private fun moveDrag(e: MotionEvent) {
        val idx = e.findPointerIndex(drawPointer)
        if (idx < 0) return
        val d = toDoc(e.getX(idx), e.getY(idx))
        val px = dragEnd[0]; val py = dragEnd[1]
        dragMoved += hypot(d[0] - px, d[1] - py) / docPerPx()
        dragEnd = floatArrayOf(d[0], d[1])
        when (dragTool) {
            Tool.SELECT -> when (selectShape) {
                SelectShape.RECT, SelectShape.ELLIPSE -> {
                    val o = Shapes.outline(if (selectShape == SelectShape.RECT) ShapeKind.RECT else ShapeKind.ELLIPSE,
                        dragStart[0], dragStart[1], d[0], d[1])
                    tempLines = polyline(o, closed = false); updateGuides()
                }
                SelectShape.LASSO -> {
                    lasso.add(d[0]); lasso.add(d[1])
                    tempLines = polyline(lasso.toFloatArray(), closed = false); updateGuides()
                }
                SelectShape.BRUSH -> paintSelection(d[0], d[1])
                SelectShape.WAND -> Unit
            }
            Tool.GRADIENT -> {
                renderer.gradientPreview = GradientPreview(dragStart[0], dragStart[1], d[0], d[1], gradientRadial, brush.color)
                tempLines = floatArrayOf(dragStart[0], dragStart[1], d[0], d[1]); updateGuides()
            }
            Tool.SHAPE -> {
                var ex = d[0]; var ey = d[1]
                // Garis mengunci ke kelipatan 15 derajat bila mendekati.
                if (shapeKind == ShapeKind.LINE || shapeKind == ShapeKind.ARROW) {
                    val ang = atan2(ey - dragStart[1], ex - dragStart[0])
                    val snap = Math.toRadians(Math.round(Math.toDegrees(ang.toDouble()) / 15.0) * 15.0).toFloat()
                    if (abs(snap - ang) < 0.05f) {
                        val len = hypot(ex - dragStart[0], ey - dragStart[1])
                        ex = dragStart[0] + cos(snap) * len; ey = dragStart[1] + sin(snap) * len
                    }
                }
                val o = Shapes.outline(shapeKind, dragStart[0], dragStart[1], ex, ey)
                applyShapeDrag(o)
            }
            Tool.LIQUIFY -> liquify(px, py, d[0], d[1])
            else -> Unit
        }
    }

    private fun applyShapeDrag(outline: FloatArray) {
        val pl = PointList()
        var i = 0
        while (i + 1 < outline.size) { pl.add(outline[i], outline[i + 1], 1f, 0f, 0f); i += 2 }
        strokePoints = pl
        strokeStamps = expand(rebuild(pl.toArray()))
        front.renderFrontBufferedLayer(
            FrontEvent(false, strokeStamps, null, strokeBrush, state.value.activeLayer?.opacity ?: 1f, renderer.viewGl,
                SystemClock.uptimeMillis(), replace = true)
        )
    }

    private fun endDrag() {
        val tap = dragMoved < TAP_SLOP / 2
        val layerId = state.value.activeLayerId
        when (dragTool) {
            Tool.SELECT -> finishSelection(tap)
            Tool.FILL -> if (layerId != null) requestFill(layerId, dragEnd[0], dragEnd[1])
            Tool.GRADIENT -> {
                renderer.gradientPreview = null
                if (!tap && layerId != null) post(Command.Gradient(layerId,
                    GradientPreview(dragStart[0], dragStart[1], dragEnd[0], dragEnd[1], gradientRadial, brush.color)))
                else requestRedraw()
            }
            Tool.SHAPE -> if (!tap && strokeStamps.size > 0) {
                val points = strokePoints.toArray()
                val mirrors = if (drawLayerVector) symmetry?.mapPoints(points) ?: emptyList() else emptyList()
                val stroke = Stroke(drawLayerId, strokeBrush, strokeStamps, points, false, strokeSeed, mirrors)
                strokeLog.add(stroke)
                listener.onStrokeCommitted(pointBounds(points, strokeBrush.size))
                renderer.commands.add(Command.Commit(stroke))
                front.commit()
            } else front.cancel()
            Tool.VECTOR_EDIT -> if (layerId != null) post(Command.VectorEditAt(layerId, dragEnd[0], dragEnd[1], 14f * docPerPx(), vectorOp) { ok ->
                if (!ok) main.post { listener.onMessage(tr("Tidak ada goresan di titik itu")) }
            })
            else -> Unit
        }
        tempLines = FloatArray(0)
        updateGuides()
        drawPointer = INVALID
    }

    private fun cancelDrag() {
        if (dragTool == Tool.SHAPE) front.cancel()
        if (dragTool == Tool.GRADIENT) renderer.gradientPreview = null
        brushSel = null
        tempLines = FloatArray(0)
        updateGuides()
        drawPointer = INVALID
    }

    private fun finishSelection(tap: Boolean) {
        val shape: ByteArray? = when (selectShape) {
            SelectShape.RECT, SelectShape.ELLIPSE -> if (tap) null else {
                val path = Path()
                val r = RectF(min(dragStart[0], dragEnd[0]), min(dragStart[1], dragEnd[1]),
                    max(dragStart[0], dragEnd[0]), max(dragStart[1], dragEnd[1]))
                if (selectShape == SelectShape.RECT) path.addRect(r, Path.Direction.CW) else path.addOval(r, Path.Direction.CW)
                SelectionOps.pathMask(docW, docH, path, selectFeather)
            }
            SelectShape.LASSO -> if (lasso.size < 6) null else {
                val path = Path()
                path.moveTo(lasso[0], lasso[1])
                var i = 2
                while (i + 1 < lasso.size) { path.lineTo(lasso[i], lasso[i + 1]); i += 2 }
                path.close()
                SelectionOps.pathMask(docW, docH, path, selectFeather)
            }
            SelectShape.BRUSH -> {
                val b = brushSel
                brushSel = null
                if (b != null) setSelection(b)
                return
            }
            SelectShape.WAND -> {
                requestWand(dragEnd[0], dragEnd[1])
                return
            }
        }
        if (shape == null) {
            if (tap && selectMode == SelectMode.NEW) setSelection(null)
            return
        }
        setSelection(SelectionOps.combine(selection, shape, selectMode))
    }

    private fun paintSelection(x: Float, y: Float) {
        val b = brushSel ?: return
        val add = selectMode != SelectMode.SUBTRACT
        SelectionOps.brush(b, docW, docH, x, y, brush.size / 2f, add)
        val now = SystemClock.uptimeMillis()
        if (now - lastSelUpload > 80) {
            lastSelUpload = now
            post(Command.SetSelection(b.copyOf(), docW, docH))
        }
    }

    private fun requestWand(x: Float, y: Float) {
        val ix = x.toInt(); val iy = y.toInt()
        if (ix !in 0 until docW || iy !in 0 until docH) return
        val layerId = if (fillSampleAll) null else state.value.activeLayerId
        val current = selection
        val mode = selectMode
        post(Command.ReadPixels(layerId) { px, w, h ->
            worker.execute {
                val m = SelectionOps.wand(px, w, h, ix, iy, wandTolerance, wandContiguous)
                main.post { setSelection(SelectionOps.combine(current, m, mode)) }
            }
        })
    }

    /** TL-01, LY-10: isi warna dengan penutup celah. */
    private fun requestFill(layerId: String, x: Float, y: Float) {
        val ix = x.toInt(); val iy = y.toInt()
        if (ix !in 0 until docW || iy !in 0 until docH) return
        val source = if (fillSampleAll) null else layerId
        val color = brush.color
        val tol = fillTolerance; val gap = fillGap; val exp = fillExpand
        post(Command.ReadPixels(source) { px, w, h ->
            worker.execute {
                val r = SelectionOps.floodFill(px, w, h, ix, iy, tol, gap, exp)
                main.post {
                    if (r == null) listener.onMessage(tr("Area tidak bisa diisi"))
                    else post(Command.Fill(layerId, r.mask, r.x, r.y, r.w, r.h, color))
                }
            }
        })
    }

    /** TR-03: geser verteks mesh di sekitar pen. */
    private fun liquify(px: Float, py: Float, x: Float, y: Float) {
        val mesh = liqMesh ?: return
        val orig = liqOrig ?: return
        val r = liquifySize
        val r2 = r * r
        val dx = x - px; val dy = y - py
        val s = liquifyStrength
        val p = mesh.pts
        var i = 0
        while (i < p.size) {
            val vx = p[i] - x; val vy = p[i + 1] - y
            val d2 = vx * vx + vy * vy
            if (d2 < r2) {
                val f = (1f - d2 / r2).let { it * it } * s
                when (liquifyMode) {
                    LiquifyMode.PUSH -> { p[i] += dx * f; p[i + 1] += dy * f }
                    LiquifyMode.TWIRL -> {
                        val a = 0.08f * f
                        val c = cos(a); val sn = sin(a)
                        p[i] = x + vx * c - vy * sn; p[i + 1] = y + vx * sn + vy * c
                    }
                    LiquifyMode.PINCH -> { p[i] -= vx * 0.05f * f; p[i + 1] -= vy * 0.05f * f }
                    LiquifyMode.BLOAT -> { p[i] += vx * 0.05f * f; p[i + 1] += vy * 0.05f * f }
                    LiquifyMode.RESTORE -> { p[i] += (orig[i] - p[i]) * 0.3f * f; p[i + 1] += (orig[i + 1] - p[i + 1]) * 0.3f * f }
                }
            }
            i += 2
        }
        post(Command.TransformUpdate(Mesh(mesh.cols, mesh.rows, mesh.src, p.copyOf())))
    }

    // ---------------------------------------------------------------- pipet

    private fun sampleAtView(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSample < 40) return
        lastSample = now
        val d = toDoc(x, y)
        if (d[0] < 0 || d[1] < 0 || d[0] >= docW || d[1] >= docH) return
        post(Command.Sample(d[0], d[1]) { c -> main.post { listener.onColorPicked(c) } })
    }

    // ---------------------------------------------------------------- gestur canvas (CV-01, CV-02)

    private fun startGesture(e: MotionEvent) {
        mode = Mode.GESTURE
        gestureStart = SystemClock.uptimeMillis()
        gestureMaxPointers = 0
        gestureMoved = 0f
        resetGestureBaseline(e)
        if (prevCount == 1 && !fingerDraws) {
            longPressX = prevCx; longPressY = prevCy
            main.postDelayed(longPress, LONG_PRESS_MS)
        }
    }

    /** Titik acuan baru setiap jumlah jari berubah supaya canvas tidak melompat. */
    private fun resetGestureBaseline(e: MotionEvent, excludeIndex: Int = -1) {
        var count = 0
        var sx = 0f; var sy = 0f
        val ix = IntArray(2)
        for (i in 0 until e.pointerCount) {
            if (i == excludeIndex || e.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER) continue
            if (count < 2) ix[count] = i
            sx += e.getX(i); sy += e.getY(i)
            count++
        }
        gestureMaxPointers = maxOf(gestureMaxPointers, count)
        prevCount = minOf(count, 2)
        if (count == 0) return
        if (prevCount >= 2) {
            val x0 = e.getX(ix[0]); val y0 = e.getY(ix[0]); val x1 = e.getX(ix[1]); val y1 = e.getY(ix[1])
            prevCx = (x0 + x1) / 2f; prevCy = (y0 + y1) / 2f
            prevDist = hypot(x1 - x0, y1 - y0)
            prevAngle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
        } else {
            prevCx = sx / count; prevCy = sy / count
        }
    }

    private fun moveGesture(e: MotionEvent) {
        val ix = IntArray(2)
        var count = 0
        for (i in 0 until e.pointerCount) {
            if (e.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER) continue
            if (count < 2) ix[count] = i
            count++
        }
        if (count == 0) return
        if (minOf(count, 2) != prevCount) { resetGestureBaseline(e); return }
        if (count >= 2) {
            val x0 = e.getX(ix[0]); val y0 = e.getY(ix[0]); val x1 = e.getX(ix[1]); val y1 = e.getY(ix[1])
            val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
            val dist = hypot(x1 - x0, y1 - y0)
            val angle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
            gestureMoved += hypot(cx - prevCx, cy - prevCy) + abs(dist - prevDist)
            viewMatrix.postTranslate(cx - prevCx, cy - prevCy)
            if (prevDist > 1f) viewMatrix.postScale(clampScale(dist / prevDist), clampScale(dist / prevDist), cx, cy)
            if (rotateCanvas) viewMatrix.postRotate(angle - prevAngle, cx, cy)
            prevCx = cx; prevCy = cy; prevDist = dist; prevAngle = angle
        } else {
            val x = e.getX(ix[0]); val y = e.getY(ix[0])
            gestureMoved += hypot(x - prevCx, y - prevCy)
            if (gestureMoved > SLOP) main.removeCallbacks(longPress)
            viewMatrix.postTranslate(x - prevCx, y - prevCy)
            prevCx = x; prevCy = y
        }
        publishView()
    }

    private fun clampScale(factor: Float): Float {
        val s = currentScale()
        return (s * factor).coerceIn(MIN_SCALE, MAX_SCALE) / s
    }

    private fun currentScale(): Float {
        val v = FloatArray(9)
        viewMatrix.getValues(v)
        return sqrt(v[0] * v[0] + v[3] * v[3])
    }

    private fun endGesture(allowTap: Boolean) {
        main.removeCallbacks(longPress)
        if (mode != Mode.GESTURE) return
        val duration = SystemClock.uptimeMillis() - gestureStart
        if (allowTap && duration < TAP_MS && gestureMoved < TAP_SLOP) {
            when (gestureMaxPointers) {
                1 -> fingerTapHandler?.let { h -> val d = toDoc(longPressX, longPressY); h(d[0], d[1]) }
                2 -> if (gestureUndo) undo()
                3 -> if (gestureRedo) redo()
            }
        }
        // Snap rotasi ke 0 derajat bila mendekati (CV-01).
        val v = FloatArray(9)
        viewMatrix.getValues(v)
        val angle = Math.toDegrees(atan2(v[3].toDouble(), v[0].toDouble())).toFloat()
        if (abs(angle) in 0.01f..SNAP_DEG) {
            viewMatrix.postRotate(-angle, view.width / 2f, view.height / 2f)
            publishView()
        }
    }

    // ---------------------------------------------------------------- penempatan gambar & transform

    private var placeCount = 0
    private val placePrev = FloatArray(4) // cx, cy, dist, angle di koordinat dokumen

    private fun handlePlace(e: MotionEvent, isImage: Boolean): Boolean {
        val m = if (isImage) placeMatrix else tMatrix
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> placeBaseline(e, -1)
            MotionEvent.ACTION_POINTER_UP -> placeBaseline(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                val n = minOf(e.pointerCount, 2)
                if (n != placeCount) { placeBaseline(e, -1); return true }
                val p0 = toDoc(e.getX(0), e.getY(0)).copyOf()
                if (n == 2) {
                    val p1 = toDoc(e.getX(1), e.getY(1)).copyOf()
                    val cx = (p0[0] + p1[0]) / 2f; val cy = (p0[1] + p1[1]) / 2f
                    val dist = hypot(p1[0] - p0[0], p1[1] - p0[1])
                    val angle = Math.toDegrees(atan2((p1[1] - p0[1]).toDouble(), (p1[0] - p0[0]).toDouble())).toFloat()
                    m.postTranslate(cx - placePrev[0], cy - placePrev[1])
                    if (placePrev[2] > 0.5f) m.postScale(dist / placePrev[2], dist / placePrev[2], cx, cy)
                    m.postRotate(angle - placePrev[3], cx, cy)
                    placePrev[0] = cx; placePrev[1] = cy; placePrev[2] = dist; placePrev[3] = angle
                } else {
                    m.postTranslate(p0[0] - placePrev[0], p0[1] - placePrev[1])
                    placePrev[0] = p0[0]; placePrev[1] = p0[1]
                }
                if (isImage) post(Command.PlaceUpdate(matrixValues(placeMatrix), placeOpacity)) else sendTransform()
            }
            else -> Unit
        }
        return true
    }

    private fun placeBaseline(e: MotionEvent, exclude: Int) {
        val idx = (0 until e.pointerCount).filter { it != exclude }.take(2)
        placeCount = idx.size
        if (idx.isEmpty()) return
        val p0 = toDoc(e.getX(idx[0]), e.getY(idx[0])).copyOf()
        if (idx.size == 2) {
            val p1 = toDoc(e.getX(idx[1]), e.getY(idx[1])).copyOf()
            placePrev[0] = (p0[0] + p1[0]) / 2f; placePrev[1] = (p0[1] + p1[1]) / 2f
            placePrev[2] = hypot(p1[0] - p0[0], p1[1] - p0[1])
            placePrev[3] = Math.toDegrees(atan2((p1[1] - p0[1]).toDouble(), (p1[0] - p0[0]).toDouble())).toFloat()
        } else {
            placePrev[0] = p0[0]; placePrev[1] = p0[1]
        }
    }

    /** Transform: seret pegangan sudut (distort/skala), seret isi = geser, dua jari = skala & putar. */
    private fun handleTransform(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val d = toDoc(e.getX(0), e.getY(0))
                dragHandle = nearestHandle(d[0], d[1], currentCorners())
                if (dragHandle < 0) return handlePlace(e, isImage = false)
                dragStart = floatArrayOf(d[0], d[1])
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragHandle >= 0 && e.pointerCount == 1) {
                    val d = toDoc(e.getX(0), e.getY(0))
                    if (transformDistort) {
                        tCorners[dragHandle * 2] = d[0]; tCorners[dragHandle * 2 + 1] = d[1]
                    } else {
                        // Skala seragam terhadap sudut seberang.
                        val c = boundsCorners(tMatrix)
                        val opp = (dragHandle + 2) % 4
                        val ox = c[opp * 2]; val oy = c[opp * 2 + 1]
                        val before = hypot(dragStart[0] - ox, dragStart[1] - oy)
                        val after = hypot(d[0] - ox, d[1] - oy)
                        if (before > 1f) tMatrix.postScale(after / before, after / before, ox, oy)
                    }
                    dragStart = floatArrayOf(d[0], d[1])
                    sendTransform()
                } else if (!transformDistort) {
                    dragHandle = -1
                    return handlePlace(e, isImage = false)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                dragHandle = -1
                if (!transformDistort) return handlePlace(e, isImage = false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragHandle = -1
        }
        return true
    }

    private fun nearestHandle(x: Float, y: Float, c: FloatArray): Int {
        val reach = 36f * docPerPx()
        var best = -1; var bestD = reach
        for (i in 0 until 4) {
            val d = hypot(c[i * 2] - x, c[i * 2 + 1] - y)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** Seret titik pusat simetri atau titik hilang perspektif. */
    private fun handleGuideEdit(e: MotionEvent): Boolean {
        if (e.pointerCount > 1) return true
        val d = toDoc(e.getX(0), e.getY(0))
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> dragHandle = nearestHandle(d[0], d[1], guideHandleList()).let { if (it < 0) -2 else it }
            MotionEvent.ACTION_MOVE -> if (dragHandle >= 0) {
                val persp = perspective
                val sym = symmetry
                val nPersp = persp?.points ?: 0
                if (dragHandle < nPersp && persp != null) {
                    val v = persp.vps.copyOf()
                    v[dragHandle * 2] = d[0]; v[dragHandle * 2 + 1] = d[1]
                    if (persp.points >= 2 && dragHandle < 2) {
                        // Titik hilang 1 dan 2 berbagi garis horizon.
                        v[1] = d[1]; v[3] = d[1]
                    }
                    perspective = PerspectiveGuide(persp.points, v)
                } else if (sym != null) {
                    symmetry = Symmetry(sym.mode, d[0], d[1], sym.segments)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragHandle = -1
        }
        return true
    }

    private fun guideHandleList(): FloatArray {
        val list = ArrayList<Float>()
        perspective?.let { p -> p.handles().forEach { list.add(it) } }
        symmetry?.let { list.add(it.cx); list.add(it.cy) }
        // nearestHandle memeriksa 4 pegangan; isi sisa dengan titik jauh.
        while (list.size < 8) list.add(-1e9f)
        return list.toFloatArray()
    }

    // ---------------------------------------------------------------- internal

    private fun polyline(p: FloatArray, closed: Boolean): FloatArray {
        val n = p.size / 2
        if (n < 2) return FloatArray(0)
        val segs = if (closed) n else n - 1
        val out = FloatArray(segs * 4)
        for (i in 0 until segs) {
            val j = (i + 1) % n
            out[i * 4] = p[i * 2]; out[i * 4 + 1] = p[i * 2 + 1]
            out[i * 4 + 2] = p[j * 2]; out[i * 4 + 3] = p[j * 2 + 1]
        }
        return out
    }

    private fun updateGuides() {
        val lines = ArrayList<Float>()
        val handles = ArrayList<Float>()
        symmetry?.let { s ->
            s.guideLines(docW, docH).forEach { lines.add(it) }
            if (guideEdit) { handles.add(s.cx); handles.add(s.cy) }
        }
        perspective?.let { p ->
            if (tool == Tool.BRUSH || tool == Tool.ERASER || guideEdit) p.guideLines(docW, docH).forEach { lines.add(it) }
            if (guideEdit) p.handles().forEach { handles.add(it) }
        }
        tempLines.forEach { lines.add(it) }
        highlight.forEach { lines.add(it) }
        playbackBoxes.forEach { lines.add(it) }
        linkLines.forEach { lines.add(it) }
        commentLines.forEach { lines.add(it) }
        tapeLines.forEach { lines.add(it) }
        tempHandles.forEach { handles.add(it) }
        renderer.guideLines = lines.toFloatArray()
        renderer.guideHandles = handles.toFloatArray()
        requestRedraw()
    }

    /** Warna kanvas di sekitar kertas. */
    fun setSurround(argb: Int) {
        if (renderer.surround == argb) return
        renderer.surround = argb
        if (state.value.ready) publishView()
    }

    private fun publishView() {
        viewMatrix.invert(inverse)
        val v = FloatArray(9)
        viewMatrix.getValues(v)
        renderer.viewGl = floatArrayOf(
            v[0], v[3], 0f, 0f,
            v[1], v[4], 0f, 0f,
            0f, 0f, 1f, 0f,
            v[2], v[5], 0f, 1f,
        )
        requestRedraw()
    }

    private fun matrixValues(m: android.graphics.Matrix) = FloatArray(9).also { m.getValues(it) }

    private fun lum(c: Int) = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f

    private fun post(cmd: Command) {
        renderer.commands.add(cmd)
        requestRedraw()
    }

    private fun requestRedraw() {
        if (front.isValid()) front.renderMultiBufferedLayer(emptyList())
    }

    companion object {
        private const val INVALID = -1
        private const val LONG_PRESS_MS = 450L
        private const val QUICKSHAPE_MS = 550L
        private const val TAP_MS = 280L
        /** Tinggi kanvas (dp) di bawah ini dianggap layar pendek. */
        private const val SHORT_VIEW_DP = 420f
        private const val SLOP = 18f
        private const val TAP_SLOP = 40f
        private const val SNAP_DEG = 6f
        private const val MIN_SCALE = 0.05f
        private const val MAX_SCALE = 32f
        private const val LIQ_GRID = 48
    }
}

/** Titik mentah goresan: x, y, tekanan, tilt, waktu relatif (ms). */
class PointList {
    private var data = FloatArray(Stroke.POINT_STRIDE * 128)
    private var size = 0

    fun add(x: Float, y: Float, p: Float, tilt: Float, t: Float) {
        if ((size + 1) * Stroke.POINT_STRIDE > data.size) data = data.copyOf(data.size * 2)
        val i = size * Stroke.POINT_STRIDE
        data[i] = x; data[i + 1] = y; data[i + 2] = p; data[i + 3] = tilt; data[i + 4] = t
        size++
    }

    fun toArray(): FloatArray = data.copyOf(size * Stroke.POINT_STRIDE)
}
