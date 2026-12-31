package com.drawpaint.app.engine

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Path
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
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.RectF
import android.view.InputDevice
import android.view.VelocityTracker
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import com.drawpaint.app.data.BoardPlan
import com.drawpaint.app.data.ObjectCodec
import java.util.UUID
import kotlin.random.Random

/** Tugas tombol samping pena. [hold] = berlaku selama tombolnya ditahan sambil menggores; yang lain dijalankan sekali saat ditekan. */
enum class PenButtonAction(val label: String, val hold: Boolean) {
    NONE(tr("Tidak ada"), false),
    ERASER(tr("Penghapus sementara"), true),
    SELECT(tr("Seleksi sementara"), true),
    EYEDROPPER(tr("Ambil warna"), true),
    UNDO(tr("Urungkan"), false),
    REDO(tr("Ulangi"), false),
    SWITCH(tr("Alat sebelumnya"), false),
    COLORS(tr("Buka warna"), false),
}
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
        /**
         * Goresan lengkap yang baru dibuat pengguna (untuk sinkron kolaborasi). [replayable] = bisa digambar ulang persis
         * dari titik-titiknya (bukan smudge/blur/cat basah, bukan di mask, tanpa simetri/pola).
         */
        fun onStrokeFinished(stroke: Stroke, replayable: Boolean) {}
        /** Isi halaman [id] berubah [count] kali, termasuk goresan yang sudah dilaporkan [onStrokeFinished] dan [inkChanges]. */
        fun onPageChanged(id: String, count: Int) {}
        /**
         * Tinta vektor akan diubah tanpa goresan baru (penghapus, coret untuk menghapus, rapikan). Mengembalikan penerima
         * hasilnya: dipanggil di thread GL, sekali per layer, sebelum revisi barunya terlihat. Diminta di thread utama
         * supaya perubahannya tercatat di halaman yang benar walau pengguna segera pindah halaman.
         */
        fun inkChanges(): (InkChange) -> Unit = {}
        /** Tulisan dihapus dengan dicoret; [count] = jumlah goresan. */
        fun onScribbleErased(count: Int) {}
        /** Tulisan baru saja dilingkari: ketuk di dalamnya untuk memilih. */
        fun onLoopDrawn() {}
        /** Pena ditahan di akhir goresan: garis atau bentuknya baru saja dirapikan. */
        fun onShaped() {}
        /** Benda yang digeser baru saja menempel rata ke benda lain atau ke tengah halaman. */
        fun onAligned() {}
        /** Isi lingkaran dipilih; lingkarannya sendiri sudah dihapus. */
        fun onLoopSelected() {}
        /** Buku catatan: ada yang baru terpilih, atau (null) tidak ada lagi. */
        fun onPicked(kind: PickKind?) {}
        /** Buku catatan: alat Pindahkan mengetuk foto atau teks di titik dokumen ini. */
        fun onThing(x: Float, y: Float) {}
        /** Satu usapan penghapus selesai; [byButton] = lewat tombol atau ujung belakang pen, bukan alat Penghapus. */
        fun onEraseFinished(byButton: Boolean) {}
        /** Pen menyentuh layar selagi jari masih boleh menggambar. */
        fun onPenUsed() {}
        /** Tombol pena dengan tugas yang dijalankan oleh layar: [PenButtonAction.SWITCH] atau [PenButtonAction.COLORS]. */
        fun onPenAction(action: PenButtonAction) {}
        /** Baru ketahuan apakah pena [descriptor] (InputDevice) benar-benar melaporkan tekanan. */
        fun onPressureKnown(descriptor: String, live: Boolean) {}
        /** Buku: halaman [id] perlu dibuka karena digulir ke sana atau disentuh pena. */
        fun onPageTurn(id: String) {}
        /** Buku: halaman yang sedang terlihat selama digulir (urutannya), atau -1 begitu berhenti. */
        fun onPageSeen(index: Int) {}
        /** Buku: halaman terakhir ditarik melewati ujungnya. */
        fun onPulledPastEnd() {}
        /** Laser menunjuk titik ini (px kanvas); dipanggil untuk tiap titik selama [Tool.LASER] menempel atau melayang. */
        fun onLaser(x: Float, y: Float) {}
    }

    val stats = LatencyStats()
    private val renderer = PaintRenderer(stats, totalMemBytes, Pictures::later, { wait -> main.postDelayed(::requestRedraw, wait) },
        moveOn = { main.removeCallbacks(moveTick); main.postDelayed(moveTick, MovingPictures.STEP_MS) }) { main.post(::gpuTrouble) }
    /** Gambar berikutnya untuk GIF di layar. Selama pena bekerja, semuanya berhenti supaya tulisannya tetap lancar. */
    private val moveTick = object : Runnable {
        override fun run() { if (mode == Mode.IDLE || mode == Mode.BLOCKED) requestRedraw() else main.postDelayed(this, MOVE_WAIT_MS) }
    }
    private val front = GLFrontBufferedRenderer(view, renderer)
    private val predictor = MotionEventPredictor.newInstance(view)
    private val main = Handler(Looper.getMainLooper())
    private val density = view.resources.displayMetrics.density
    private val worker = Executors.newSingleThreadExecutor()

    val state: StateFlow<DocState> = renderer.state
    /** Foto, teks, dan stiker yang sedang terpilih. */
    val picks: StateFlow<Picks> = renderer.picks
    val latencyMs: StateFlow<Float> = stats.ms

    // ---------------------------------------------------------------- pengaturan dari UI
    @Volatile var brush: BrushSettings = BrushPresets.all.first()
    @Volatile var eraser: BrushSettings = BrushPresets.eraserHard
    var smudgeBrush: BrushSettings = BrushPresets.smudge
    var blurBrush: BrushSettings = BrushPresets.blur
    var tool: Tool = Tool.BRUSH
        set(value) { field = value; updateGuides() }
    var pressureProfile: PressureProfile = PressureProfile.Default
    private val touches = TouchArbiter()
    /** IN-01: siapa yang menulis di kanvas: pen, jari, atau keduanya. */
    var inputMode: InputMode by touches::mode
    var palmGuard: PalmGuard by touches::guard
    /** Pen pernah dipakai di perangkat ini. */
    var penSeen: Boolean by touches::penSeen
    /** Lingkaran seukuran ujung pena di bawah pen yang melayang. */
    var hoverCursor = true
    var predictionEnabled = true
    /** Getaran tangan dan sensor disaring sebelum menjadi titik goresan; tidak berlaku bila [stabilizer] untuk melukis menyala. */
    private val inkFilter = InkFilter()
    var smoothing: Smoothing by inkFilter::level
    /** Deskriptor pena yang tekanannya tidak pernah berubah: garisnya digambar setebal pilihan pengguna. */
    var fixedPens: Set<String> = emptySet()
    val stabilizer = Stabilizer()
    /** 0 = mati, 1 = koreksi kuat setelah goresan. */
    var postCorrection = 0f
    var quickShape = true
    /** Tugas tombol pena yang dekat ujung, dan tombol di belakangnya. */
    var penButton = PenButtonAction.ERASER
    var penButton2 = PenButtonAction.SELECT
    var gestureUndo = true
    var gestureRedo = true
    var longPressPick = false
    var rotateCanvas = true
    /** Ketuk dua kali dengan jari untuk memperbesar atau memaskan halaman. */
    var doubleTapZoom = true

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
    /** Di buku catatan: gaya bentuk baru, yang menjadi benda di halaman dan bisa diubah lagi. Null = bentuk digambar dengan kuas. */
    var shapeStyle: ShapeSpec? = null
    /** Kuas yang sedang dipakai selalu menarik garis lurus, mis. stabilo untuk menandai baris. */
    var straightStroke = false
    /** Garis lurus x0, y0 - x1, y1 yang menyusuri baris teks dokumen menempel ke kotak ini (kiri, atas, kanan, bawah). */
    var lineSnap: ((Float, Float, Float, Float) -> FloatArray?)? = null
    /** Halaman ini berisi teks dokumen yang bisa dipilih. Titiknya dalam piksel halaman; hasil true = dipakai. */
    var textPicker: ((TextDrag, Float, Float) -> Boolean)? = null
    /** Alat Pilih sedang dalam mode teks: tarikannya memilih huruf, bukan melingkari tinta. */
    var pickText = false
    private var textDragging = false
    /** Tarikan alat Bentuk sekarang menghasilkan benda, bukan goresan kuas. */
    private var thingDrag = false
    /** Penghapus juga menghapus bentuk yang garisnya tersapu. */
    var eraseShapes = false
    var liquifyMode = LiquifyMode.PUSH
    var liquifySize = 120f
    var liquifyStrength = 0.6f
    var vectorOp = VectorOp(VectorOpKind.DELETE)

    /** Layer yang disapu penghapus (nama layer, buku catatan); kosong = layer aktif saja. */
    var eraseNames: List<String> = emptyList()
    /** Penghapus di tinta vektor: true = hanya bagian yang tersentuh, false = goresan utuh. */
    var erasePartial = false
    /** Piksel per milimeter kertas; 0 = karya tanpa ukuran kertas, gestur pen tidak berlaku. */
    var pageMm = 0f
    /** Coret bolak-balik di atas tulisan untuk menghapusnya. */
    var scribbleErase = true
    /** Lingkari tulisan lalu ketuk di dalamnya untuk memilihnya. */
    var loopSelect = true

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

    /** WAIT = pena menulis di halaman yang sedang dibuka; goresannya disusulkan begitu halamannya siap. */
    private enum class Mode { IDLE, DRAW, DRAG, GESTURE, SAMPLE, LASER, BLOCKED, WAIT }
    private var mode = Mode.IDLE

    // Goresan
    private var drawPointer = INVALID
    private var drawDevice = INVALID
    private var drawToolType = MotionEvent.TOOL_TYPE_UNKNOWN
    private var strokeTool = Tool.BRUSH
    private var direct: DirectKind? = null
    private var drawLayerId = ""
    private var drawOpacity = 1f
    private var drawLayerVector = false
    private var builder: StrokeBuilder? = null
    private var strokeBrush = brush
    private var strokeSeed = 0L
    private var strokeStamps = StampList(1024)
    private var strokePoints = PointList()
    private var strokeStartTime = 0L
    private var shaped = false
    /** Tekanan goresan ini diabaikan: jari, pena tanpa sensor tekanan, atau dimatikan pengguna. */
    private var fixedPressure = false
    private val senses = HashMap<Int, PressureSense>()
    /** Posisi layar terakhir saat pena masih dianggap bergerak (untuk "tahan jadi bentuk"). */
    private var stillX = 0f
    private var stillY = 0f
    private val strokeLog = ArrayList<Stroke>()
    private val stab = FloatArray(3)
    // Perspektif
    private var perspOrigin = FloatArray(2)
    private var perspDir: FloatArray? = null
    private var perspWaiting = false
    // Usapan penghapus: layer yang disapu (null = bukan penghapus bersesi) dan jumlah titik yang sudah dikirim.
    private var eraseLayers: List<LayerInfo>? = null
    private var eraseSent = 0
    /** Lingkaran yang baru digambar di sekitar tulisan; berubah jadi seleksi bila bagian dalamnya diketuk. */
    private class Loop(val poly: FloatArray, val layerId: String, val key: StrokeKey, val at: Long)
    private var pendingLoop: Loop? = null

    // Drag alat (seleksi, gradien, bentuk, liquify, isi)
    private var dragTool = Tool.SELECT
    private var dragStart = FloatArray(2)
    private var dragEnd = FloatArray(2)
    private var dragMoved = 0f
    /** Garis yang sedang ditarik untuk memilih area. */
    private var dragOutline: FloatArray? = null

    /**
     * Yang terpilih di buku catatan. [area] = garis lasonya (kosong = tidak ada); [quad] = empat sudut kotak isinya, ikut
     * miring kalau isinya diputar (null = belum diketahui, atau area tanpa tulisan); [layerId] = layer gambar yang terpilih
     * utuh, null = goresan di layer tinta.
     */
    private class Held(
        val area: FloatArray, val quad: FloatArray?, val layerId: String? = null, val locked: Boolean = false,
        /** Satu bentuk yang terpilih beserta id layernya: pegangannya mengubah ukurannya sendiri, bukan memperbesar gambarnya. */
        val shape: Pair<String, VectorStroke>? = null,
    )
    private var held: Held? = null
    private var heldSeq = 0
    /** Bagian bingkai yang sedang dipegang, lihat [FrameMath]. */
    private var grip = FrameMath.NONE
    /** Yang terpilih sudah terangkat dari kertas dan ikut bergerak; terpasang begitu pen diangkat. */
    private var carrying = false
    /** Bentuk yang sedang ditarik atau baru digambar, belum terpasang di kertas: id layer dan keadaannya sekarang. */
    private var bent: Pair<String, VectorStroke>? = null
    /** Garis yang ujungnya menempel di bentuk yang sedang digerakkan, jadi ikut bergerak. Angka = titik sambungannya, -1 = bebas. */
    private class Tie(val layer: String, val line: VectorStroke, val start: Int, val end: Int, val labels: List<Pair<String, VectorStroke>> = emptyList())
    private var ties: List<Tie> = emptyList()
    /** Garis dari luar yang mengikuti beberapa benda yang sedang digeser sekaligus. */
    private var trail: List<Trail> = emptyList()
    private var ports: FloatArray? = null
    /** Bingkai yang sedang digeser beserta isinya; setelah dilepas, bingkainya saja yang terpilih lagi. */
    private var frameDrag: Pair<String, Long>? = null
    /** Bentuk berisi tempat garis yang sedang ditarik bermula: ujungnya berangkat dari sisi yang menghadap ke pen. */
    private var lineFrom: VectorStroke? = null
    private var lineDrag = false
    /** Benda yang digeser menempel rata ke benda lain dan ke tengah halaman. */
    var alignThings = true
    /** Patokan perataan selama satu tarikan: [box] = kotak yang digeser di tempat asalnya, [others] = kotak benda lain. */
    private class Aligner(val box: FloatArray, val others: List<FloatArray>) { var now: SnapLines.Result? = null }
    private var aligner: Aligner? = null
    private var grabX = 0f
    private var grabY = 0f
    private var knobBelow = false

    /** Seleksi ini digambar sambil menahan tombol pena: alatnya pindah ke Seleksi setelah ada isinya. */
    private var selectByButton = false
    private val lasso = ArrayList<Float>()
    private var tempLines = FloatArray(0)
    private var lastSelUpload = 0L

    // Seleksi (CPU)
    private var selection: ByteArray? = null
    private var brushSel: ByteArray? = null

    // Gestur
    private var gestureStart = 0L
    /** Saat halaman mulai bergerak, dan jarak yang sudah ditempuh (piksel layar). */
    private var gestureLiveAt = 0L
    private var gestureTravel = 0f
    private var gestureMoved = 0f
    /** Tampilan saat jari pertama menyentuh; dipulihkan bila ternyata itu telapak. */
    private val gestureFrom = android.graphics.Matrix()
    /** Gerakannya sudah melewati ambang: baru sejak itu halaman ikut bergerak. */
    private var gestureLive = false
    private val gestureContacts = ArrayList<TouchArbiter.Contact>()
    private var pendingTap: Runnable? = null
    private var prevCx = 0f
    private var prevCy = 0f
    private var prevDist = 0f
    private var prevAngle = 0f
    private var prevCount = 0
    private var longPressX = 0f
    private var longPressY = 0f
    private val longPress = Runnable {
        val finger = touches.navigators.singleOrNull()
        if (mode != Mode.GESTURE || finger == null || finger.guarded || gestureMoved >= SLOP) return@Runnable
        val d = toDoc(longPressX, longPressY)
        if (picksTextByHold() && textPicker?.invoke(TextDrag.HOLD, d[0], d[1]) == true) {
            // Kata terpilih; jari yang masih menempel bisa langsung melebarkannya.
            grip = FrameMath.NONE; dragTool = Tool.SELECT; textDragging = true
            mode = Mode.DRAG; dragMoved = 0f; dragEnd = floatArrayOf(d[0], d[1])
        } else if (longPressPick && !touches.navigateOnly) {
            mode = Mode.SAMPLE
            sampleAtView(longPressX, longPressY)
        } else return@Runnable
        drawDevice = TouchArbiter.deviceOf(finger.key); drawPointer = TouchArbiter.pointerOf(finger.key)
    }

    /** Menahan jari memilih teks hanya saat membaca atau memegang alat yang tidak menulis. */
    private fun picksTextByHold() = textPicker != null && tapHandler == null && (readOnly || tool == Tool.SELECT || tool == Tool.HAND)
    private var lastSample = 0L
    private var lastMoveTime = 0L
    private val quickShapeCheck = Runnable { tryQuickShape() }

    // Penempatan gambar (IM-02) dan transform (TR-01, TR-02)
    private var placing = false
    private val placeMatrix = android.graphics.Matrix()
    private val placeSize = FloatArray(2)
    private var placeOpacity = 1f
    private var placeAddAbove = true
    private var transforming = false
    private var liquifying = false
    private val tMatrix = android.graphics.Matrix()
    private var tBounds = FloatArray(4)
    private var tCorners = FloatArray(8)
    var transformDistort = false
        set(value) {
            if (value && state.value.activeLayer?.type == LayerType.OBJECT) { listener.onMessage(tr("Foto dan teks tidak bisa dimiringkan bebas")); return }
            if (value && !field) tCorners = boundsCorners(tMatrix)
            field = value
            sendTransform()
        }
    private var dragHandle = -1
    /** Matriks transform saat pegangannya mulai ditarik. */
    private val dragFrom = android.graphics.Matrix()
    private var liqMesh: Mesh? = null
    private var liqOrig: FloatArray? = null

    init {
        renderer.pageChanged = { id, count -> main.post { listener.onPageChanged(id, count) } }
        renderer.density = density
        touches.pxPerMm = view.resources.displayMetrics.xdpi / 25.4f
        inkFilter.pxPerMm = touches.pxPerMm
        // Android 11+: titik pen dikirim begitu tiba, tidak dikumpulkan sampai gambar layar berikutnya.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) view.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                view.post { zoomRect?.let(::showDocRect) ?: keepView() }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
    }

    // ================================================================ API dokumen

    /** Buka dokumen. [id] = halaman buku; bila halaman itu yang diminta lewat [Listener.onPageTurn], ia terbuka tepat di tempatnya terlihat. */
    fun open(data: DocumentData, id: String? = null, savedAs: Long? = null) = open(data, data.meta.width, data.meta.height, id, savedAs)

    /**
     * Buka lagi halaman [id] dari memori bila isinya masih sama dengan yang tersimpan ([stamp], lihat [open]). Hasilnya
     * layer-layernya, atau null bila harus dimuat dari penyimpanan.
     */
    fun reopen(id: String, stamp: Long, savedAs: Long?): List<LayerInfo>? {
        val p = parks.remove(id) ?: return null
        if (p.stamp != stamp || pageFlow == PageFlow.SINGLE) { post(Command.Unpark(id)); return null }
        open(null, p.w, p.h, id, savedAs)
        return p.layers
    }

    /** Kertas digambar ulang sedikit lebih luas dari layar kalau memorinya cukup; lihat [paperView]. */
    private val paperSpare = if (totalMemBytes < SMALL_MEMORY) 1f else 1.5f

    private class Park(val stamp: Long, val w: Int, val h: Int, val layers: List<LayerInfo>) { val bytes get() = w.toLong() * h * 4 * layers.size }
    private val parks = LinkedHashMap<String, Park>()
    /** Memori GPU untuk halaman yang ditinggalkan; perangkat bermemori kecil selalu memuat ulang. */
    private val parkRoom = if (totalMemBytes < SMALL_MEMORY) 0L else totalMemBytes / 24

    /** [savedAs] = tanda simpanan halaman yang ditinggalkan; bila diketahui, isinya disimpan di memori untuk [reopen]. */
    private fun open(data: DocumentData?, w: Int, h: Int, id: String?, savedAs: Long?) {
        val stay = id != null && turning == id && turned && strip() != null
        turned = false
        // Isi halaman yang sama dimuat ulang (kiriman kolaborator): tampilannya tidak bergeser.
        val again = id != null && id == around.openId && docW == w && docH == h && zoomRect == null
        val keep = around.leaving(id)
        val offset = around.opened(id, docW)
        turning = null
        main.removeCallbacks(giveUp)
        val here = state.value
        val park = if (keep != null && savedAs != null && here.ready && here.width == docW) Park(savedAs, docW, docH, here.layers).takeIf { it.bytes in 1..parkRoom } else null
        if (id != null && data != null && parks.remove(id) != null) post(Command.Unpark(id))
        if (park != null) {
            parks[keep!!] = park
            while (parks.size > MAX_PARKS || parks.values.sumOf { it.bytes } > parkRoom) parks.keys.first().let { parks.remove(it); post(Command.Unpark(it)) }
        }
        docW = w
        docH = h
        firstBox = if (homeScale != null && data != null) boundsOf(data.vectors.values) else null
        strokeLog.clear()
        selection = null; chosen = null
        grip = FrameMath.NONE; carrying = false; aligner = null; trail = emptyList(); transforming = false; dragOutline = null
        hold(null)
        pendingLoop = null
        if (mode == Mode.DRAW && eraseLayers != null) { eraseLayers = null; builder = null; drawPointer = INVALID; mode = Mode.BLOCKED }
        eraseRing = FloatArray(0)
        if (!stay) { waiting.forEach { it.recycle() }; waiting.clear(); if (mode == Mode.WAIT) mode = Mode.BLOCKED }
        post(Command.Open(data, ++epoch, id, keep, park != null))
        if (again) publishView()
        else if (stay && offset != null) { viewMatrix.preTranslate(offset[0], offset[1]); fittedView = null; publishView() }
        else if (view.width > 0) enter() else view.post { enter() }
    }

    /** Halaman dibuka dari awal. Zoom yang diatur sendiri dipakai terus di halaman berikutnya. */
    private fun enter() {
        val i = around.open
        if (byHand && zoomRect == null && i >= 0) place(spot(i, currentScale()), smooth = false, fitted = false)
        else zoomRect?.let(::showDocRect) ?: fitPage()
    }

    private val inset = FloatArray(4)

    /**
     * Tepi kanvas (px) yang tertutup bar melayang atau dipakai gestur sistem. Halaman dipaskan di sisanya; halaman yang sedang
     * di-zoom atau digeser tetap di tempatnya.
     */
    fun setInsets(left: Float, top: Float, right: Float, bottom: Float) {
        if (inset[0] == left && inset[1] == top && inset[2] == right && inset[3] == bottom) return
        val still = !moved()
        inset[0] = left; inset[1] = top; inset[2] = right; inset[3] = bottom
        val writing = zoomRect
        if (docW > 0) { if (writing != null) showDocRect(writing) else if (!showWrittenRow()) { if (still) fitPage() else refit() } }
    }

    /**
     * Bidang tulis berubah lebarnya selagi halamannya sudah digulir: lebar halaman mengikutinya dan baris yang sedang dibaca
     * tetap di tempatnya. Halaman yang diperbesar sendiri hanya digeser secukupnya. False = bukan halaman bergulir.
     */
    private fun refit(): Boolean {
        if (strip() == null) return false
        val next = if (!byHand && pageFlow == PageFlow.DOWN) column(toDoc(0f, inset[1])[1]) else here()
        next?.let { place(tidy(it), smooth = false, fitted = false) }
        return true
    }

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
        if (keptW > 0f && keptH > 0f && docW > 0 && moved()) {
            val scrolls = pageFlow == PageFlow.DOWN && !byHand && strip() != null
            if (!scrolls) viewMatrix.postTranslate((w - keptW) / 2f, (h - keptH) / 2f)
            if (free) { val f = clampScale(1f); viewMatrix.postScale(f, f, w / 2f, h / 2f); leash() }
            if (!refit()) publishView()
        } else fitPage()
        keptW = w; keptH = h
    }

    /** Pengguna sudah menggeser, memutar, atau memperbesar halaman sejak terakhir dipaskan. */
    private fun moved() = fittedView?.contentEquals(matrixValues(viewMatrix)) == false

    private fun area() = PageFit.Area(inset[0], inset[1], view.width - inset[2], view.height - inset[3])

    /** [area] tanpa bagian yang tertutup panel; panel yang menutupi lebih dari separuhnya tidak dihitung. */
    private fun beside(left: Float, right: Float) = area().let { a ->
        if (left + right > a.w / 2) a else PageFit.Area(a.l + left, a.t, a.r - right, a.b)
    }

    /**
     * Papan tulis: tidak bertepi, dibuka di tempat terakhir ([lastSpot]) atau dengan semua isinya di layar, paling besar [homeScale].
     * null = halaman biasa.
     */
    var homeScale: Float? = null
    /** Titik tengah papan (px dokumen) dan zoomnya saat terakhir ditinggalkan. */
    var lastSpot: FloatArray? = null
    private val free get() = homeScale != null
    /** Tepi kiri dan atas, kanan, dan bawah tempat isi halaman boleh berada; papan tulis jauh melampaui [docW] dan [docH]. */
    private val lowEdge get() = if (free) -BoardFrame.REACH else 0f
    private val rightEdge get() = docW + if (free) BoardFrame.REACH else 0f
    private val bottomEdge get() = docH + if (free) BoardFrame.REACH else 0f

    /** Zoom dibanding ukuran nyatanya, atau dibanding piksel halaman kalau bukan papan. */
    fun zoomPercent(): Int = (currentScale() / (homeScale ?: 1f) * 100).roundToInt().coerceAtLeast(1)

    /** Pembesar alat dan benda baru menurut zoom papannya ([BoardFrame.far]); selalu 1 di halaman biasa. */
    fun farScale(): Float = homeScale?.let { BoardFrame.far(currentScale() / it) } ?: 1f
    /** Piksel dokumen per milimeter seperti yang terlihat: ambang gestur dan jarak salinan ikut [farScale]. */
    private val nearMm get() = pageMm * farScale()
    /** Kuas ini di papan yang dilihat dari jauh. Teksturnya ikut membesar, kalau tidak pensil hanya tampak abu-abu samar. */
    private fun BrushSettings.seen(): BrushSettings = farScale().let { k -> if (k == 1f) this else movedTo(null, k).copy(grainScale = grainScale * k, dualScale = dualScale * k) }

    /** Titik tengah layar dan zoomnya sekarang, untuk [lastSpot]; null = bukan papan. */
    fun spotNow(): FloatArray? = if (!free || docW == 0 || !state.value.ready) null else area().let { a -> toDoc((a.l + a.r) / 2f, (a.t + a.b) / 2f).let { floatArrayOf(it[0], it[1], currentScale()) } }

    /** Kotak semua tulisan dan benda di halaman; null = masih kosong. */
    fun contentBounds(): FloatArray? = boundsOf(linkedLayers().map { inkOf(it.id) })

    private fun boundsOf(layers: Collection<List<VectorStroke>>): FloatArray? {
        var out: FloatArray? = null
        for (l in layers) for (s in l) {
            val b = s.box ?: continue
            out = out?.let { floatArrayOf(min(it[0], b[0]), min(it[1], b[1]), max(it[2], b[2]), max(it[3], b[3])) } ?: b.copyOf(4)
        }
        return out
    }

    /** Isi papan saat dibuka: papan yang belum pernah dilihat di perangkat ini tampil dengan semua isinya. */
    private var firstBox: FloatArray? = null

    private fun around(x: Float, y: Float, scale: Float): Placement {
        val a = area(); val s = scale.coerceIn((homeScale ?: 1f) * DEEP_ZOOM, MAX_SCALE)
        return Placement(s, (a.l + a.r) / 2f - x.coerceIn(lowEdge, rightEdge) * s, (a.t + a.b) / 2f - y.coerceIn(lowEdge, bottomEdge) * s)
    }

    /** Seluruh isi papan di layar, tidak lebih besar dari ukuran nyatanya; papan kosong kembali ke tengahnya. */
    private fun fitContent() {
        val home = homeScale ?: return
        place(aroundBox(contentBounds(), home), smooth = true, fitted = false)
    }

    private fun aroundBox(b: FloatArray?, home: Float): Placement {
        val a = area(); val pad = 32f * density
        return if (b == null) around(docW / 2f, docH / 2f, home)
        else around((b[0] + b[2]) / 2f, (b[1] + b[3]) / 2f, min(home, min((a.w - 2 * pad) / max(1f, b[2] - b[0]), (a.h - 2 * pad) / max(1f, b[3] - b[1]))))
    }

    /** Tampilan awal halaman. */
    private fun fitPage(smooth: Boolean = false) {
        byHand = false
        val a = area()
        homeScale?.let { home -> if (docW > 0 && a.usable) place(lastSpot?.let { around(it[0], it[1], it[2]) } ?: aroundBox(firstBox, home), smooth); return }
        val short = fitWidthWhenShort && a.h <= SHORT_VIEW_DP * density && docH * a.w > docW * a.h
        place((if (pageFlow == PageFlow.DOWN) column(0f) else if (short && pageFlow != PageFlow.SPREAD) PageFit.width(docW.toFloat(), docH.toFloat(), a, 12f * density) else whole())?.let(::tidy), smooth = smooth)
    }

    /** Halaman utuh; di susunan dua halaman, bersama pasangannya. */
    private fun whole(): Placement? {
        val s = around.strip
        if (s == null || around.open < 0 || pageFlow != PageFlow.SPREAD) return PageFit.whole(docW.toFloat(), docH.toFloat(), area(), 16f * density)
        val u = s.unitBox(around.open, around.open)
        return PageFit.whole(u[2] - u[0], u[3] - u[1], area(), 16f * density)?.let { Placement(it.scale, it.x - u[0] * it.scale, it.y - u[1] * it.scale) }
    }

    /** Lebar halaman (px) di susunan menurun: selebar layar, kecuali di layar mendatar yang lebar supaya halamannya tidak kebesaran. */
    private fun columnWidth(a: PageFit.Area) = (if (a.w > WIDE_VIEW_DP * density && a.w > a.h) a.w * WIDE_SHARE else a.w) - 24f * density

    private fun column(top: Float) = area().let { PageFit.column(docW.toFloat(), docH.toFloat(), it, columnWidth(it), STRIP_EDGE_DP * density, top) }

    /** Seluruh halaman terlihat. */
    fun fitToView() { if (free) { fitContent(); return }; byHand = pageFlow == PageFlow.DOWN; place(whole()?.let(::tidy), smooth = true) }

    /** Selebar layar; bagian halaman yang sedang dilihat tetap terlihat. */
    fun fitWidth() {
        val a = area()
        val top = toDoc(a.l + a.w / 2f, a.t)[1].coerceIn(0f, docH.toFloat())
        byHand = pageFlow != PageFlow.DOWN && pageFlow != PageFlow.SINGLE
        place((if (pageFlow == PageFlow.DOWN) column(top) else PageFit.width(docW.toFloat(), docH.toFloat(), a, 12f * density, top))?.let(::tidy), smooth = true)
    }

    private var gliding: ValueAnimator? = null

    /**
     * Letakkan halaman; [smooth] = meluncur ke sana. Sentuhan apa pun menghentikan luncuran di tempatnya. [fitted] = letak ini
     * hasil pemasan, jadi ikut dipaskan lagi bila ukuran layar berubah. [done] dipanggil bila sampai tanpa dihentikan.
     */
    private fun place(p: Placement?, smooth: Boolean, fitted: Boolean = true, done: (() -> Unit)? = null) {
        halt()
        if (p == null) return
        val to = floatArrayOf(p.scale, 0f, p.x, 0f, p.scale, p.y, 0f, 0f, 1f)
        // Kosong = tidak sama dengan tampilan mana pun, jadi tetap dianggap sudah digeser.
        fittedView = if (fitted) to else FloatArray(0)
        val from = matrixValues(viewMatrix)
        if (!smooth || !ValueAnimator.areAnimatorsEnabled()) { viewMatrix.setValues(to); publishView(); done?.invoke() ?: settleSoon(); return }
        gliding = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MS
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { val f = it.animatedValue as Float; viewMatrix.setValues(if (f >= 1f) to else FloatArray(9) { i -> from[i] + (to[i] - from[i]) * f }); publishView() }
            addListener(object : AnimatorListenerAdapter() {
                private var stopped = false
                override fun onAnimationCancel(a: Animator) { stopped = true }
                override fun onAnimationEnd(a: Animator) { if (gliding === a) gliding = null; if (!stopped) done?.invoke() ?: settleSoon() }
            })
            start()
        }
    }

    /**
     * Arahkan tampilan ke area dokumen [l],[t],[r],[b] (mis. hasil pencarian tulisan) dan sorot area itu
     * beberapa detik. [left] dan [right] = lebar yang sedang tertutup panel, px layar.
     */
    fun focusDoc(l: Float, t: Float, r: Float, b: Float, left: Float = 0f, right: Float = 0f) {
        val a = beside(left, right)
        if (!a.usable || docW == 0) { view.post { focusDoc(l, t, r, b, left, right) }; return }
        gliding?.cancel()
        val pad = max(24f, (b - t) * 0.6f)
        val bw = (r - l) + 2 * pad; val bh = (b - t) + 2 * pad
        val fit = min(a.w / bw, a.h / bh)
        val whole = min(a.w / docW, a.h / docH)
        val scale = homeScale?.let { fit.coerceIn(it * DEEP_ZOOM, it) } ?: fit.coerceIn(whole, max(whole, 2.5f))
        viewMatrix.reset()
        viewMatrix.setScale(scale, scale)
        viewMatrix.postTranslate((a.l + a.r) / 2f - (l + r) / 2f * scale, (a.t + a.b) / 2f - (t + b) / 2f * scale)
        if (free) leash()
        publishView()
        highlight = softened(listOf(floatArrayOf(l, t, r, b)))
        updateGuides()
        main.removeCallbacks(clearHighlight)
        main.postDelayed(clearHighlight, 4000)
    }
    private var highlight = FloatArray(0)
    private val clearHighlight = Runnable { highlight = FloatArray(0); updateGuides() }

    /**
     * Sorot tulisan yang ditulis pada detik rekaman yang sedang diputar.
     * [boxes] = l, t, r, b per kata (koordinat dokumen); kosong = tidak ada.
     */
    fun setPlaybackBoxes(boxes: List<FloatArray>) {
        val out = softened(boxes)
        if (out.contentEquals(playbackBoxes)) return
        playbackBoxes = out
        updateGuides()
    }
    private var playbackBoxes = FloatArray(0)

    /** Kotak sorotan yang sedikit lebih longgar daripada tulisannya. */
    private fun softened(boxes: List<FloatArray>): FloatArray {
        val out = FloatArray(boxes.size * 4)
        boxes.forEachIndexed { i, b ->
            val p = 5f + (b[3] - b[1]).coerceAtMost(120f) * 0.1f
            floatArrayOf(b[0] - p, b[1] - p, b[2] + p, b[3] + p).copyInto(out, i * 4)
        }
        return out
    }

    /** Kotak area yang sudah dijadikan kartu, atau yang baru dilingkari dan masih menunggu pasangannya. */
    fun setMarkBoxes(boxes: List<FloatArray>) {
        val out = frames(boxes)
        if (out.contentEquals(markBoxes)) return
        markBoxes = out
        updateGuides()
    }
    private var markBoxes = FloatArray(0)

    private fun frames(boxes: List<FloatArray>): FloatArray {
        val p = 4f
        val out = FloatArray(boxes.size * 16)
        boxes.forEachIndexed { i, b ->
            val l = b[0] - p; val t = b[1] - p; val r = b[2] + p; val bt = b[3] + p
            floatArrayOf(l, t, r, t, r, t, r, bt, r, bt, l, bt, l, bt, l, t).copyInto(out, i * 16)
        }
        return out
    }

    /** Garis bawah tautan antarhalaman di halaman ini ([l, t, r, b] per tautan, koordinat dokumen). */
    fun setLinkBoxes(boxes: List<FloatArray>) {
        val out = FloatArray(boxes.size * 4)
        boxes.forEachIndexed { i, b -> floatArrayOf(b[0], b[3] + 2f, b[2], b[3] + 2f).copyInto(out, i * 4) }
        if (out.contentEquals(linkLines)) return
        linkLines = out
        updateGuides()
    }
    private var linkLines = FloatArray(0)

    /** Penanda komentar dan pengingat di halaman ini. */
    fun setCommentPins(pins: List<PagePin>) {
        if (pins == renderer.pins) return
        renderer.pins = pins
        requestRedraw()
    }

    /** Penanda di titik dokumen ini (urutan di [setCommentPins]), atau -1. */
    fun pinAt(x: Float, y: Float): Int {
        val v = viewGl
        return PinMath.hit(floatArrayOf(v[0], v[1], v[4], v[5]), renderer.pins, x, y, PaintRenderer.PIN_DP * density, 24f * density)
    }

    /** Selotip penutup di halaman ini. Tertutup = warna penuh; terbuka = transparan tipis dengan garis tepi. */
    fun setTapes(tapes: List<TapeView>) {
        val out = covers(tapes)
        val edges = ArrayList<Float>()
        for (t in tapes) {
            if (t.revealed) floatArrayOf(t.l, t.t, t.r, t.t, t.r, t.t, t.r, t.b, t.r, t.b, t.l, t.b, t.l, t.b, t.l, t.t).forEach { edges.add(it) }
        }
        val e = edges.toFloatArray()
        if (out.contentEquals(renderer.overlayRects) && e.contentEquals(tapeLines)) return
        renderer.overlayRects = out
        tapeLines = e
        updateGuides()
    }
    private var tapeLines = FloatArray(0)

    private fun covers(tapes: List<TapeView>) = FloatArray(tapes.size * 8).also { out ->
        tapes.forEachIndexed { i, t ->
            val c = t.color
            floatArrayOf(t.l, t.t, t.r, t.b, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, if (t.revealed) 0.16f else 1f).copyInto(out, i * 8)
        }
    }

    /** Selotip di halaman-halaman lain, supaya jawabannya tetap tertutup saat halamannya ikut terlihat. */
    fun setSideTapes(tapes: Map<String, List<TapeView>>) {
        around.covers = tapes.mapValues { covers(it.value) }
        if (docW > 0) publishView()
    }

    /**
     * Ketukan satu jari (saat jari tidak menggambar) di koordinat dokumen. Mengembalikan true bila ketukan
     * dipakai (mis. membuka tautan). Ketukan pen tetap menggambar.
     */
    var fingerTapHandler: ((Float, Float) -> Boolean)? = null

    /**
     * Bila diisi, area yang dilingkari atau ditarik dengan alat Pilih tidak menjadi seleksi, tetapi garisnya (titik x, y di
     * koordinat dokumen) dikirim ke sini. Ketukan mengirim sudut-sudut benda di titik itu.
     */
    var areaHandler: ((FloatArray) -> Unit)? = null

    /** Kotak isi area [outline] di halaman; lihat [AreaMath.box]. */
    fun contentBox(outline: FloatArray, words: List<FloatArray> = emptyList()): FloatArray = AreaMath.box(outline, linkedLayers().flatMap { inkOf(it.id) }, words).also { b ->
        b[0] = b[0].coerceIn(lowEdge, rightEdge); b[1] = b[1].coerceIn(lowEdge, bottomEdge); b[2] = b[2].coerceIn(lowEdge, rightEdge); b[3] = b[3].coerceIn(lowEdge, bottomEdge)
    }

    /** Area yang sedang terpilih, atau null bila tidak ada seleksi. */
    fun selectionSnapshot(): SelectedArea? {
        chosen?.let { a -> return SelectedArea(FrameMath.boundsOf(a)) { x, y -> PenGestures.contains(a, x, y) } }
        val m = selection?.copyOf() ?: return null; val w = docW; val h = docH
        return SelectedArea(SelectionOps.bounds(m, w, h)?.let { b -> FloatArray(4) { b[it].toFloat() } }) { x, y ->
            x >= 0f && y >= 0f && x < w && y < h && m[y.toInt() * w + x.toInt()].toInt() != 0
        }
    }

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

    /** Keyboard fisik kembali ke kanvas, misalnya setelah selesai mengetik. */
    fun takeFocus() { (view as? CanvasSurfaceView)?.takeFocus() }

    /** Perbesar atau perkecil sebesar [factor] di tengah layar. */
    fun zoomBy(factor: Float) {
        if (docW == 0 || mode != Mode.IDLE || zoomLocked) return
        halt()
        val a = area()
        gx = (a.l + a.r) / 2f; gy = (a.t + a.b) / 2f
        if (strip() != null) { dragStrip(0f, 0f, factor); place(tidy(here()!!), smooth = false, fitted = false); return }
        viewMatrix.postScale(clampScale(factor), clampScale(factor), gx, gy)
        leash()
        publishView()
    }

    /** Geser tampilan sampai titik ([x], [y]) halaman ini ada di tengah layar; besarnya tetap. [left], [right] seperti di [focusDoc]. */
    fun centerOn(x: Float, y: Float, left: Float = 0f, right: Float = 0f) {
        if (docW == 0 || mode != Mode.IDLE) return
        halt()
        val a = beside(left, right)
        val p = floatArrayOf(x, y).also(viewMatrix::mapPoints)
        val dx = (a.l + a.r) / 2f - p[0]; val dy = (a.t + a.b) / 2f - p[1]
        if (strip() != null) { here()!!.let { place(tidy(Placement(it.scale, it.x + dx, it.y + dy)), smooth = false, fitted = false) }; return }
        viewMatrix.postTranslate(dx, dy)
        leash()
        publishView()
    }

    /** Gulir sejauh [dx],[dy] px layar. */
    fun scrollBy(dx: Float, dy: Float) {
        if (docW == 0 || mode != Mode.IDLE) return
        if (strip() != null) {
            // Ditekan berulang: lanjut dari tujuan sebelumnya, bukan dari tengah luncurannya.
            val p = (if (gliding != null) scrolling else null) ?: here()!!
            val to = tidy(Placement(p.scale, p.x + dx, p.y + dy))
            place(to, smooth = true, fitted = false)
            scrolling = to
            return
        }
        halt()
        viewMatrix.postTranslate(dx, dy)
        leash()
        publishView()
    }
    private var scrolling: Placement? = null
    /** Tinggi area kerja (px layar), untuk menggulir selayar penuh. */
    val screenful: Float get() = area().let { if (it.usable) it.h * 0.9f else 0f }

    /** Geser yang terpilih sejauh [dx],[dy] px dokumen. False = tidak ada yang terpilih. */
    fun movePicked(dx: Float, dy: Float): Boolean {
        if (held?.quad == null) return false
        nudge { postTranslate(dx, dy) }
        return true
    }

    fun undo() { if (held != null) deselect(); post(Command.Undo(listener.inkChanges())) }
    fun redo() { if (held != null) deselect(); post(Command.Redo(listener.inkChanges())) }

    /** [name] null = nama bawaan dengan nomor berikutnya. */
    fun addLayer(type: LayerType = LayerType.RASTER, adjust: Adjustment? = null, name: String? = null) {
        val s = state.value
        if (s.layers.size >= s.maxLayers) { listener.onMessage(tr("Batas %1\$s layer tercapai untuk ukuran canvas ini", s.maxLayers)); return }
        post(Command.AddLayer(name, type, adjust))
    }
    fun deleteLayers(ids: List<String>) {
        if (state.value.layers.size <= ids.size) { listener.onMessage(tr("Minimal harus ada satu layer")); return }
        post(Command.DeleteLayers(ids))
    }
    fun duplicateLayer(id: String) = post(Command.DuplicateLayer(id))
    /** delta +1 = naik satu tingkat. */
    fun moveLayers(ids: List<String>, delta: Int) = post(Command.MoveLayers(ids, delta))
    /** Urutan dan grup semua layer, dari yang terbawah. */
    fun arrangeLayers(order: List<Placed>) = post(Command.ArrangeLayers(order))
    fun setActiveLayer(id: String) = post(Command.SetActive(id))
    /** Melukis di layer gambar [name] pada halaman buku; dibuat di bawah layer [below] kalau belum ada. */
    fun usePaintLayer(name: String, below: String) = post(Command.PaintLayer(name, below))
    fun setMaskEdit(on: Boolean) = post(Command.SetMaskEdit(on))
    fun setLayerProps(cmd: Command.SetLayerProps) = post(cmd)
    fun renameLayer(id: String, name: String) = post(Command.SetLayerProps(id, name = name))
    fun clearLayer(id: String) = post(Command.ClearLayers(listOf(id)))

    /**
     * Nama layer yang ditulis bersama (tinta dan stabilo di buku catatan), yang utama dulu. Area terpilih di layer-layer
     * ini dipindah dan dihapus bersama.
     */
    var linkedNames: List<String> = emptyList()
        set(value) { field = value; renderer.tintSelection = value.isNotEmpty() }

    private fun linkedLayers(): List<LayerInfo> = state.value.layers
        .filter { it.name in linkedNames && it.visible && !it.locked && it.type != LayerType.ADJUST }.sortedBy { linkedNames.indexOf(it.name) }

    /** Hapus isi seleksi: layer aktif, atau semua layer tulisan di buku catatan. Gambar yang terpilih dihapus bersama layernya. */
    fun clearSelected() {
        val h = held
        if (h?.layerId != null) { deselect(); return deleteLayers(listOf(h.layerId)) }
        val ids = linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if (ids.isNotEmpty()) post(Command.ClearLayers(ids))
        if (h != null) deselect()
    }

    /** Kosongkan layer tulisan bernama [names] di halaman ini (satu langkah undo). */
    fun clearWriting(names: List<String> = linkedNames) {
        if (selection != null) setSelection(null)
        linkedLayers().filter { it.name in names }.map { it.id }.takeIf { it.isNotEmpty() }?.let { post(Command.ClearLayers(it)) }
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
        around.resized(w.toFloat(), h.toFloat())
        post(Command.Resize(w, h, matrixValues(m)))
        view.post { fitPage() }
    }

    /**
     * Ganti kertas halaman yang terbuka; tulisannya tidak berubah dan bisa diurungkan. [layer] = nama layer kertasnya, [pattern] =
     * gambar seukuran halaman (null = polos), [looks] = tampilan layer lain yang bergantung pada gelap-terang kertas, per nama.
     * [ink] = sesuaikan juga warna tulisan di layer yang [inky].
     */
    fun changePaper(layer: String, pattern: Bitmap?, color: Int, looks: Map<String, LayerLook>, ink: InkFlip?, inky: (String, LayerType) -> Boolean) =
        post(Command.Paper(layer, pattern, color, looks, ink, inky))

    /**
     * Perluas papan ke kanan atau ke bawah menjadi [w]×[h]; [pattern] = kertas seukuran barunya untuk layer [layer]. Papan yang tampil
     * utuh dipaskan lagi, yang sedang diperbesar bergeser secukupnya supaya bagian barunya terlihat.
     */
    fun extend(w: Int, h: Int, layer: String, pattern: Bitmap?) {
        if (w < docW || h < docH) return
        val fitted = !moved()
        val oldW = docW; val oldH = docH
        docW = w; docH = h
        selection = null
        around.resized(w.toFloat(), h.toFloat())
        post(Command.Extend(w, h, layer, pattern))
        if (fitted) { fitPage(smooth = true); return }
        val a = area(); val p = here() ?: return
        // Tepi lama digeser ke sekitar tengah layar, jadi tempat menulis berikutnya langsung ada.
        val dx = if (w > oldW) min(0f, a.l + a.w * 0.55f - (oldW * p.scale + p.x)) else 0f
        val dy = if (h > oldH) min(0f, a.t + a.h * 0.55f - (oldH * p.scale + p.y)) else 0f
        place(tidy(Placement(p.scale, p.x + dx, p.y + dy)), smooth = true, fitted = false)
    }

    /** Potong canvas ke batas seleksi. */
    fun cropToSelection() {
        val sel = selection ?: run { listener.onMessage(tr("Buat seleksi dulu untuk memotong")); return }
        val b = SelectionOps.bounds(sel, docW, docH) ?: return
        val w = b[2] - b[0]; val h = b[3] - b[1]
        val m = android.graphics.Matrix().apply { setTranslate(-b[0].toFloat(), -b[1].toFloat()) }
        docW = w; docH = h
        selection = null
        around.resized(w.toFloat(), h.toFloat())
        post(Command.Resize(w, h, matrixValues(m)))
        view.post { fitPage() }
    }

    fun loadTip(id: String, alpha: ByteArray, w: Int, h: Int) = post(Command.LoadTip(id, alpha, w, h))

    /**
     * Isi yang berubah, untuk ditulis ke penyimpanan; [callback] dipanggil di thread utama. Hasilnya null kalau tidak ada yang
     * berubah sejak simpanan terakhir, dan [GpuFailure] kalau isi halamannya tidak terbaca (tidak ada yang boleh ditulis).
     */
    fun save(force: Boolean = false, callback: (Result<SaveData?>) -> Unit) = post(Command.Save(force) { r -> main.post { callback(r) } })

    private var troubleAt = 0L
    private fun gpuTrouble() {
        val now = SystemClock.uptimeMillis()
        if (troubleAt != 0L && now - troubleAt < 10_000) return
        troubleAt = now
        listener.onMessage(tr("Memori grafis penuh, jadi langkah tadi dibatalkan. Tutup aplikasi lain, lalu coba lagi."))
    }

    /** [data] gagal ditulis; isinya ikut lagi di [save] berikutnya. */
    fun saveFailed(data: SaveData) = post(Command.SaveFailed(data))
    fun export(transparent: Boolean, callback: (Bitmap?) -> Unit) =
        post(Command.Export(transparent) { bmp -> main.post { callback(bmp) } })
    /** Gambar halaman bersisi terpanjang [maxSide]; di papan tulis hanya bagian yang terisi, atau [part] (kiri, atas, kanan, bawah). */
    fun snapshot(maxSide: Int, part: IntArray? = null, callback: (Bitmap) -> Unit) =
        post(Command.Snapshot(maxSide, part) { bmp -> callback(bmp) })

    /** Peran penonton di buku bersama: kanvas hanya bisa dilihat, digeser, dan di-zoom. */
    var readOnly = false
    private var drawMask = false

    /** Halaman [id] terbuka dan [state] sudah menggambarkan isinya, bukan halaman sebelumnya. */
    fun shows(id: String) = openPage == id && state.value.let { it.ready && it.page == id }

    /** Terapkan perubahan kolaborator ke halaman [id]; lihat [Command.Patch]. */
    fun patch(id: String, patch: PagePatch, done: (Boolean) -> Unit) = post(Command.Patch(id, patch, done))

    /**
     * Gambar goresan dari kolaborator. [points] = x, y, tekanan per titik (stride 3), [lean] = kemiringan pena per titik.
     * Tidak masuk riwayat undo lokal. Mengembalikan false kalau layer tidak ada.
     */
    fun applyRemoteStroke(
        layerId: String, brush: BrushSettings, points: FloatArray, erase: Boolean, seed: Long, lean: FloatArray? = null,
    ): Boolean {
        if (state.value.layers.none { it.id == layerId }) return false
        val n = points.size / 3
        val full = FloatArray(n * Stroke.POINT_STRIDE)
        val stamps = StampList(n * 2 + 8)
        val b = StrokeBuilder(brush, seed)
        for (i in 0 until n) {
            val x = points[i * 3]; val y = points[i * 3 + 1]; val p = points[i * 3 + 2]
            val tilt = lean?.getOrNull(i) ?: 0f
            full[i * Stroke.POINT_STRIDE] = x; full[i * Stroke.POINT_STRIDE + 1] = y
            full[i * Stroke.POINT_STRIDE + 2] = p; full[i * Stroke.POINT_STRIDE + 3] = tilt
            b.addPoint(x, y, p, stamps, tilt)
        }
        b.finish(stamps)
        val stroke = Stroke(layerId, brush, stamps, full, erase, seed)
        // Ikut log goresan halaman, supaya tulisan kolaborator juga bisa dicari.
        strokeLog.add(stroke)
        post(Command.Commit(stroke, record = false))
        return true
    }

    /** Hapus goresan yang dihapus kolaborator; tidak masuk riwayat undo lokal. False kalau layer tidak ada. */
    fun applyRemoteRemove(layerId: String, keys: List<StrokeKey>): Boolean {
        if (state.value.layers.none { it.id == layerId }) return false
        post(Command.RemoteRemove(layerId, keys))
        return true
    }

    /** Goresan vektor per layer dari keadaan terakhir (untuk merapikan tulisan). */
    fun inkOf(layerId: String): List<VectorStroke> = renderer.vectorInk[layerId].orEmpty()

    /** Goresan yang sedang terpilih, per layer; [done] di thread utama. */
    fun pickedInk(done: (Map<String, List<VectorStroke>>) -> Unit) = post(Command.PickedInk { ink -> main.post { done(ink) } })

    /** Ganti goresan vektor, satu langkah undo: id layer -> goresan lama -> penggantinya (kosong = hapus). */
    fun replaceInk(changes: Map<String, Map<VectorStroke, List<VectorStroke>>>) = post(Command.VectorReplace(changes, listener.inkChanges()))

    fun takeStrokeLog(): List<Stroke> = ArrayList(strokeLog).also { strokeLog.clear() }

    fun release() {
        PenRouter.detach(view)
        settleTap(run = false)
        main.removeCallbacks(longPress)
        main.removeCallbacks(quickShapeCheck)
        worker.shutdown()
        front.release(true)
    }

    // ================================================================ seleksi (SL-xx)

    fun selectAll() {
        if (free) contentBounds()?.let { b -> select(FrameMath.corners(floatArrayOf(b[0] - 1f, b[1] - 1f, b[2] + 1f, b[3] + 1f))) }
        else setSelection(ByteArray(docW * docH) { -1 }, FrameMath.corners(floatArrayOf(0f, 0f, docW.toFloat(), docH.toFloat())))
    }

    /** Pilih yang ada di dalam garis [area] (titik x, y). */
    private fun select(area: FloatArray, feather: Float = 0f) {
        if (!free) return setSelection(SelectionOps.pathMask(docW, docH, pathOf(area), feather), area)
        selection = null; chosen = area
        post(Command.SetSelection(null, 0, 0, area = area))
        Held(area, null).let { hold(it); measure(it) }
    }

    /** Garis yang membatasi seleksi di papan tulis; halaman biasa memakai mask [selection]. */
    private var chosen: FloatArray? = null
    private val selecting get() = selection != null || chosen != null

    fun deselect() {
        if (carrying) settle()
        setSelection(null)
    }

    /** Ubah warna goresan vektor di dalam seleksi. [done] = jumlah goresan (di thread utama). */
    fun recolorSelectedStrokes(color: Int, done: (Int) -> Unit) = restyle(color, 1f, done)

    /** Tebal goresan terpilih dikali [factor]. */
    fun resizeSelectedStrokes(factor: Float) = restyle(null, factor) {}

    private fun restyle(color: Int?, scale: Float, done: (Int) -> Unit) {
        // Di buku catatan: tintanya; kalau yang terpilih hanya stabilo, stabilonya.
        val ids = linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if (ids.isEmpty()) return done(0)
        post(Command.VectorRestyle(ids, color, scale, listener.inkChanges()) { n -> main.post { done(n) } })
    }
    fun invertSelection() {
        val s = selection ?: run { if (chosen != null) deselect() else selectAll(); return }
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

    /** [area] = garis yang membentuk [mask] (titik x, y). Di buku catatan isinya langsung diberi kotak yang bisa digeser. */
    private fun setSelection(mask: ByteArray?, area: FloatArray = NO_POINTS) {
        val m = mask?.takeIf { it.size == docW * docH && !SelectionOps.isEmpty(it) }
        selection = m; chosen = null
        post(Command.SetSelection(m?.copyOf(), docW, docH))
        if (m == null || linkedNames.isEmpty()) hold(null) else Held(area, null).let { hold(it); measure(it) }
    }

    private fun hold(h: Held?) {
        val had = held != null
        held = h
        heldSeq++
        showFrame()
        if (h == null && had) listener.onPicked(null)
    }

    /** Cari kotak tulisan di dalam seleksi; jawabannya datang setelah perintah yang sudah antre selesai. */
    private fun measure(h: Held) {
        val at = heldSeq
        post(Command.SelectionBox(linkedLayers().map { it.id }) { b -> main.post {
            if (at != heldSeq) return@post
            if (b == null && (h.area.isEmpty() || FrameMath.boundsOf(h.area).let { max(it[2] - it[0], it[3] - it[1]) } < SMALL_AREA_MM * max(1f, nearMm))) return@post setSelection(null)
            hold(Held(h.area, b?.let(::framed), shape = if (b == null) null else pickedShape()))
            listener.onPicked(if (b == null) PickKind.AREA else kindOfPicks())
        } })
    }

    /** Bentuk yang terpilih sendirian, menurut jawaban terakhir dari kertas. */
    private fun pickedShape() = picks.value.takeIf { it.strokes == 0 }?.objects?.singleOrNull()?.takeIf { it.second.obj?.shape != null }

    private fun kindOfPicks() = picks.value.let { p ->
        if (p.strokes > 0 || p.objects.isEmpty()) PickKind.INK
        else if (p.objects.all { it.second.obj?.locked == true }) PickKind.LOCKED else PickKind.OBJECT
    }

    /** Yang terpilih berubah bentuk atau urutannya: bingkainya disesuaikan setelah perintah yang antre selesai. */
    private fun reframe() {
        val at = heldSeq
        post(Command.SelectionBox(linkedLayers().map { it.id }) { b -> main.post {
            if (at != heldSeq || held == null) return@post
            if (b == null) return@post setSelection(null)
            val q = framed(b); val kind = kindOfPicks()
            follow(q, q)
            hold(Held(q, q, locked = kind == PickKind.LOCKED, shape = pickedShape()))
            listener.onPicked(kind)
        } })
    }

    /** Sudut bingkai di sekeliling isi [b], sedikit lebih longgar supaya tidak menempel di tulisannya. */
    private fun framed(b: FloatArray): FloatArray {
        // Empat sudut = satu foto atau teks: bingkainya pas di tepinya.
        if (b.size == 8) return b
        val p = FRAME_PAD_DP * density * docPerPx()
        return FrameMath.corners(floatArrayOf(b[0] - p, b[1] - p, b[2] + p, b[3] + p))
    }

    /** Ketukan alat Pilih di buku catatan: bentuk, gambar, teks, atau stiker di titik itu langsung terpilih. */
    private fun pickAt(x: Float, y: Float) {
        val at = heldSeq
        post(Command.PickAt(linkedLayers().map { it.id }, x, y, PICK_DP * density * docPerPx()) { p ->
            if (p != null) main.post { if (at == heldSeq && held == null) pick(p) }
        })
    }

    private fun pick(p: Command.Picked) {
        val q = if (p.whole || p.thing) p.quad else framed(FrameMath.boundsOf(p.quad))
        if (!p.whole) follow(q, q)
        hold(Held(q, q, p.layerId.takeIf { p.whole }, p.locked, p.shape?.let { p.layerId to it }))
        listener.onPicked(if (p.locked) PickKind.LOCKED else if (p.whole || p.thing || p.many) PickKind.OBJECT else PickKind.INK)
    }

    /** Area seleksi mengikuti goresan yang sudah terpilih; goresannya sendiri tidak dipilih ulang. */
    private fun follow(area: FloatArray, quad: FloatArray) {
        val at = if (area.size >= 6) area else quad
        if (free) { chosen = at; post(Command.SetSelection(null, 0, 0, keep = true, area = at)); return }
        val m = SelectionOps.pathMask(docW, docH, pathOf(at), 0f)
        selection = m
        post(Command.SetSelection(m.copyOf(), docW, docH, keep = true))
    }

    private fun pathOf(p: FloatArray) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 1 until p.size / 2) lineTo(p[i * 2], p[i * 2 + 1])
        close()
    }

    /** Layer gambar yang sedang terpilih utuh. */
    val pickedLayer: LayerInfo? get() = held?.layerId?.let { id -> state.value.layers.firstOrNull { it.id == id } }

    /** Kotak tegak di sekeliling yang terpilih: isinya bila ada, selain itu areanya (px dokumen). */
    fun pickedBounds(): FloatArray? = (held?.quad ?: held?.area?.takeIf { it.size >= 6 })?.let { q ->
        FrameMath.boundsOf(q).let { floatArrayOf(it[0].coerceAtLeast(lowEdge), it[1].coerceAtLeast(lowEdge), it[2].coerceAtMost(rightEdge), it[3].coerceAtMost(bottomEdge)) }
    }

    /** Putar yang terpilih di tempatnya. */
    fun turnPicked(degrees: Float) = nudge { q -> FrameMath.center(q).let { c -> setRotate(degrees, c[0], c[1]) } }

    /** Cerminkan yang terpilih menurut bingkainya, juga bila bingkainya sedang miring. */
    fun flipPicked(horizontal: Boolean) = nudge { q ->
        val c = FrameMath.center(q)
        val edge = Math.toDegrees(atan2((q[3] - q[1]).toDouble(), (q[2] - q[0]).toDouble())).toFloat()
        setRotate(-edge, c[0], c[1])
        postScale(if (horizontal) -1f else 1f, if (horizontal) 1f else -1f, c[0], c[1])
        postRotate(edge, c[0], c[1])
    }

    private fun nudge(change: android.graphics.Matrix.(FloatArray) -> Unit) {
        val h = held ?: return
        val q = h.quad ?: return
        if (carrying || h.locked || !lift(h, q)) return
        tMatrix.change(q)
        sendTransform()
        settle()
    }

    fun lockPicked(locked: Boolean) {
        val h = held ?: return
        val id = h.layerId ?: return editPicked { it.with(it.obj!!.copy(locked = locked)) }
        setLayerProps(Command.SetLayerProps(id, locked = locked))
        hold(Held(h.area, h.quad, id, locked))
        listener.onPicked(if (locked) PickKind.LOCKED else PickKind.OBJECT)
    }

    /** Urutan gambar terpilih. Stabilo dan lukisan tidak dihitung satu langkah: melewatinya hampir tidak terlihat. */
    fun orderPicked(to: Stacking) {
        if (held != null && held?.layerId == null) return post(Command.ObjectsOrder(to))
        val id = held?.layerId ?: return
        val all = state.value.layers.asReversed() // bawah ke atas
        val at = all.indexOfFirst { it.id == id }
        if (at < 0) return
        val floor = all.indexOfFirst { it.type != LayerType.RASTER || !it.locked }.coerceAtLeast(0)
        val goal = to.target(all.map { it.type == LayerType.IMAGE || it.type == LayerType.OBJECT || it.name == linkedNames.firstOrNull() }, at, floor)
        if (goal != at) moveLayers(listOf(id), goal - at)
    }

    /** Salinan yang terpilih, sedikit bergeser; salinannya yang lalu terpilih. */
    fun duplicateSelected(pxPerMm: Float?) {
        val h = held ?: return
        val q = h.quad ?: return
        val b = FrameMath.boundsOf(q)
        val step = COPY_MM * max(1f, nearMm)
        val dx = if (b[2] + step > rightEdge && b[0] - step >= lowEdge) -step else step
        val dy = if (b[3] + step > bottomEdge && b[1] - step >= lowEdge) -step else step
        if (h.layerId == null) return copySelected(pxPerMm) { clip -> if (clip != null) paste(clip, pxPerMm, floatArrayOf((clip.bounds[0] + clip.bounds[2]) / 2f + dx, (clip.bounds[1] + clip.bounds[3]) / 2f + dy)) }
        if (state.value.layers.size >= state.value.maxLayers) return listener.onMessage(tr("Halaman ini sudah penuh gambar"))
        val at = heldSeq
        val moved = FloatArray(8) { q[it] + if (it % 2 == 0) dx.roundToInt() else dy.roundToInt() }
        post(Command.CopyObject(h.layerId, dx.roundToInt(), dy.roundToInt()) { id -> main.post { if (at == heldSeq) hold(Held(moved, moved, id)) } })
    }

    // ================================================================ filter

    fun beginFilter(): Boolean {
        val l = state.value.activeLayer ?: return false
        if (l.type == LayerType.ADJUST || l.type.listed) { listener.onMessage(tr("Filter hanya untuk layer raster")); return false }
        post(Command.FilterBegin(l.id)); return true
    }
    fun updateFilter(type: FilterType, p: FloatArray) = post(Command.FilterUpdate(type, p))
    fun commitFilter() = post(Command.FilterCommit)
    fun cancelFilter() = post(Command.FilterCancel)

    // ================================================================ penempatan gambar & teks

    /** Letak awal gambar [pw] x [ph] piksel: di tengah halaman, atau di [topLeft] (mis. menggantikan tulisan tangan) tanpa keluar halaman. */
    private fun placement(pw: Int, ph: Int, scale: Float, topLeft: FloatArray?, middle: FloatArray = floatArrayOf(docW / 2f, docH / 2f)) = android.graphics.Matrix().apply {
        val w = pw * scale; val h = ph * scale
        val x = topLeft?.get(0) ?: (middle[0] - w / 2f); val y = topLeft?.get(1) ?: (middle[1] - h / 2f)
        setScale(scale, scale)
        if (free) postTranslate(x, y)
        else if (topLeft == null && (w > docW || h > docH)) postTranslate((docW - w) / 2f, (docH - h) / 2f)
        else postTranslate(x.coerceIn(0f, max(0f, docW - w)), y.coerceIn(0f, max(0f, docH - h)))
    }

    /**
     * Pasang foto, stiker, atau teks [list]; yang lebih dari satu dijajarkan. Di buku catatan masuk ke layer benda di bawah
     * tulisan (atau di atasnya bila [front]) dan langsung terpilih; di kanvas lukis tiap benda menjadi layer bernama [name].
     */
    fun addObjects(list: List<PageObject>, name: String, front: Boolean = false, topLeft: FloatArray? = null): Boolean {
        if (docW == 0 || list.isEmpty()) return false
        if (isTransforming) commitTransform()
        deselect()
        val quads = laid(list.map { floatArrayOf(it.width, it.height) }, topLeft)
        val made = list.mapIndexed { i, o -> thing(o, quads[i]) }
        if (linkedNames.isEmpty()) { made.forEach { post(Command.ObjectsAdd(listOf(it), null, name)) }; return true }
        post(Command.ObjectsAdd(made, if (front) ObjectLayer.FRONT else ObjectLayer.BACK, pick = true))
        val q = if (quads.size == 1) quads[0] else framed(InkClip.boundsOf(made)!!)
        follow(q, q)
        hold(Held(q, q, shape = made.singleOrNull()?.takeIf { it.obj?.shape != null }?.let { (if (front) ObjectLayer.FRONT else ObjectLayer.BACK).id to it }))
        listener.onPicked(PickKind.OBJECT)
        return true
    }

    /**
     * Taruh [plan] sebagai benda biasa, satu urungan, di tempat yang masih kosong, lalu perlihatkan. [mm] = piksel dokumen per
     * milimeter, [ink] dan [paper] = warna tinta dan kertasnya. Yang tidak muat dikecilkan; false = halamannya sudah penuh.
     */
    fun addPlan(plan: BoardPlan, mm: Float, ink: Int, paper: Int): Boolean {
        if (docW == 0) return false
        if (isTransforming) commitTransform()
        deselect()
        val b = plan.bounds
        if (!free) {
            val at = PlanSpot.onPage((b[2] - b[0]) * mm, (b[3] - b[1]) * mm, contentBounds(), PLAN_EDGE_MM * mm, docW.toFloat(), docH.toFloat()) ?: return false
            post(Command.ObjectsAdd(plan.things(at[0], at[1], mm * at[2], ink, paper, px = finePx(mm), seed = ::newSeed), ObjectLayer.BACK))
            return true
        }
        val k = min(mm, min(docW * 0.96f / (b[2] - b[0]), docH * 0.96f / (b[3] - b[1])))
        val w = (b[2] - b[0]) * k; val h = (b[3] - b[1]) * k
        val (x, y) = seen()
        val at = PlanSpot.of(w, h, x, y, contentBounds(), 24f * k, rightEdge, bottomEdge, lowEdge)
        post(Command.ObjectsAdd(plan.things(at[0], at[1], k, ink, paper, px = finePx(mm), seed = ::newSeed), ObjectLayer.BACK))
        val a = area(); val pad = 32f * density
        place(around(at[0], at[1], min(homeScale ?: 1f, min((a.w - 2 * pad) / w, (a.h - 2 * pad) / h))), smooth = true, fitted = false)
        return true
    }

    /**
     * Papan tulis: taruh [things] dengan susunan [at] (kiri, atas tiap benda) di tempat kosong terdekat, berjarak [gap] dari isi
     * papan, lalu perlihatkan semuanya. Satu urungan. False = halamannya bukan papan atau belum siap.
     */
    fun addArranged(things: List<PageObject>, at: List<FloatArray>, gap: Float): Boolean {
        if (docW == 0 || !free || things.isEmpty()) return false
        if (isTransforming) commitTransform()
        deselect()
        val l = at.minOf { it[0] }; val t = at.minOf { it[1] }
        val w = things.indices.maxOf { at[it][0] + things[it].width } - l; val h = things.indices.maxOf { at[it][1] + things[it].height } - t
        val (x, y) = seen()
        val mid = PlanSpot.of(w, h, x, y, contentBounds(), gap, rightEdge, bottomEdge, lowEdge)
        val dx = mid[0] - w / 2 - l; val dy = mid[1] - h / 2 - t
        post(Command.ObjectsAdd(things.mapIndexed { i, o -> thing(o, ObjectMath.upright(at[i][0] + dx, at[i][1] + dy, o.width, o.height)) }, ObjectLayer.BACK))
        val a = area(); val pad = 32f * density
        place(around(mid[0], mid[1], min(homeScale ?: 1f, min((a.w - 2 * pad) / w, (a.h - 2 * pad) / h))), smooth = true, fitted = false)
        return true
    }

    /**
     * Bagian halaman tempat benda baru (kiri, atas, kanan, bawah): seluruh halaman, atau di papan tulis yang sedang terlihat,
     * paling luas satu layar pada ukuran nyata, atau selebar yang sebanding di papan yang dilihat dari jauh ([farScale]).
     */
    private fun spot(): FloatArray {
        val home = homeScale ?: return floatArrayOf(0f, 0f, docW.toFloat(), docH.toFloat())
        val v = area(); val (x, y) = seen(); val s = max(currentScale(), home / farScale())
        val w = min((v.r - v.l) / s, docW.toFloat()); val h = min((v.b - v.t) / s, docH.toFloat())
        val l = x - w / 2; val t = y - h / 2
        return floatArrayOf(l, t, l + w, t + h)
    }

    /** Lebar dan tinggi tempat untuk benda baru (px dokumen). */
    fun room(): FloatArray = spot().let { floatArrayOf(it[2] - it[0], it[3] - it[1]) }

    private fun laid(sizes: List<FloatArray>, topLeft: FloatArray?): List<FloatArray> {
        if (!free) return ObjectMath.arrange(sizes, topLeft, seen(), docW.toFloat(), docH.toFloat())
        if (topLeft != null) return ObjectMath.arrange(sizes, floatArrayOf(0f, 0f), floatArrayOf(0f, 0f), docW.toFloat(), docH.toFloat()).map { q -> FloatArray(8) { q[it] + topLeft[it % 2] } }
        val s = spot(); val (x, y) = seen()
        return ObjectMath.arrange(sizes, null, floatArrayOf(x - s[0], y - s[1]), s[2] - s[0], s[3] - s[1])
            .map { q -> FloatArray(8) { q[it] + s[it % 2] } }
    }

    private fun thing(o: PageObject, quad: FloatArray) =
        VectorStroke(ObjectCodec.holder, ObjectMath.points(quad), newSeed(), obj = o)

    private fun newSeed(): Long = Random.nextLong().let { if (it == 0L) 1L else it }

    /** Ubah semua foto dan teks yang terpilih (null = hapus); satu urungan, atau digabung dengan urungan [session] yang sama. */
    fun editPicked(session: Long = 0L, change: (VectorStroke) -> VectorStroke?) {
        if (held == null) return
        post(Command.ObjectsEdit(session) { s -> if (s.obj == null) s else change(s) })
        reframe()
    }

    /** Benda-benda yang terpilih menjadi satu kelompok, atau dilepas lagi. */
    fun groupPicked(on: Boolean) { val g = if (on) newSeed() else 0L; editPicked { s -> s.with(s.obj!!.copy(group = g)) } }

    /** Foto atau teks teratas di titik dokumen ([x], [y]) beserta id layernya. */
    fun objectAt(x: Float, y: Float, test: (PageObject) -> Boolean = { true }): Pair<String, VectorStroke>? {
        val reach = PICK_DP * density * docPerPx()
        for (l in state.value.layers) if (l.type == LayerType.OBJECT && l.visible)
            inkOf(l.id).lastOrNull { s -> s.obj?.let(test) == true && s.hit(x, y, reach) }?.let { return l.id to it }
        return null
    }

    /**
     * Teks yang sedang diketik: pasang yang baru ([layerId] null), atau ganti yang bertanda [seed] di [layerId]. [next] null =
     * hapus. Semua perubahan ber-[session] sama menjadi satu urungan. Hasilnya id layer tempat teksnya.
     */
    fun putObject(layerId: String?, seed: Long, next: VectorStroke?, session: Long): String? {
        if (layerId != null) { post(Command.ObjectReplace(layerId, seed, session, missing = next) { next }); return layerId }
        if (next == null) return null
        val where = if (paperNames.isEmpty()) null else ObjectLayer.BACK
        val id = where?.id ?: UUID.randomUUID().toString()
        post(Command.ObjectsAdd(listOf(next), where, tr("Teks"), session = session, id = id))
        return id
    }

    /** Benda [seed] tidak digambar di kertas selama disunting di atasnya; [layerId] null = tampil lagi. */
    fun conceal(layerId: String?, seed: Long = 0L, words: Boolean = false, cell: Int = -1) = post(Command.Conceal(layerId, seed, words, cell))

    /** Tempat untuk benda baru berukuran [w] x [h] di tengah yang sedang terlihat. Boleh di dalam bingkai, kecuali [frames]. */
    fun placeFor(w: Float, h: Float, frames: Boolean = false): FloatArray {
        val q = laid(listOf(floatArrayOf(w, h)), null)[0]
        val taken = state.value.layers.filter { it.type == LayerType.OBJECT && it.visible }.flatMap { l -> inkOf(l.id).filter { it.obj != null && !it.obj.locked && (frames || it.obj.shape?.frame != true) }.map { it.quad } }
        return ObjectMath.clearOf(q, taken, room()[0] * 0.02f, rightEdge, bottomEdge, lowEdge)
    }

    /** Ganti bentuk [old] di [layerId] menjadi [next]; garis yang menempel padanya ikut menyesuaikan. */
    fun putShape(layerId: String, old: VectorStroke, next: VectorStroke, session: Long) {
        ties = if (old.quad.contentEquals(next.quad)) emptyList() else tiesOf(old)
        for ((id, s) in listOf(layerId to next) + tied(next)) post(Command.ObjectReplace(id, s.seed, session) { s })
        ties = emptyList()
    }

    fun newObjectSeed() = newSeed()

    /** Ada huruf baru yang siap dipakai: teks di halaman digambar ulang. */
    fun objectsReady() = post(Command.ObjectsReady)

    /** Buku catatan: gambar, teks, atau stiker langsung terpasang tepat di atas layer [above] dan terpilih, siap digeser. False = tidak muat. */
    fun placeObject(bitmap: Bitmap, name: String, above: String?, topLeft: FloatArray? = null): Boolean {
        if (docW == 0) { bitmap.recycle(); return false }
        if (free) {
            // Di papan tulis gambarnya menjadi benda, karena gambar layer hanya ada di bagian tengahnya.
            val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat(); val page = epoch
            Pictures.later {
                val out = java.io.ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                bitmap.recycle()
                val o = PageObject(w, h, image = Pictures.add(out.toByteArray()))
                main.post { if (page == epoch) addObjects(listOf(o), name, topLeft = topLeft) }
            }
            return true
        }
        if (above == null || state.value.layers.size >= state.value.maxLayers) { bitmap.recycle(); return false }
        deselect()
        val pw = bitmap.width; val ph = bitmap.height
        // Di tengah bagian halaman yang sedang dilihat, bukan di tengah halaman yang mungkin sedang tidak terlihat.
        val m = placement(pw, ph, min(1f, min(docW * 0.9f / pw, docH * 0.9f / ph)), topLeft, seen())
        val q = floatArrayOf(0f, 0f, pw.toFloat(), 0f, pw.toFloat(), ph.toFloat(), 0f, ph.toFloat()).also(m::mapPoints)
        val at = heldSeq
        post(Command.PlaceBegin(bitmap, matrixValues(m)))
        post(Command.PlaceCommit(name, addLayerAbove = false, above = above) { id -> main.post {
            if (at == heldSeq) { hold(Held(q, q, id)); listener.onPicked(PickKind.OBJECT) }
        } })
        return true
    }

    /** Titik tengah bagian halaman yang terlihat. */
    private fun seen(): FloatArray {
        val v = area()
        val a = toDoc(v.l, v.t).copyOf(); val b = toDoc(v.r, v.b).copyOf()
        fun mid(p: Float, q: Float, end: Float) = (min(p, q).coerceIn(lowEdge, end) + max(p, q).coerceIn(lowEdge, end)) / 2f
        return floatArrayOf(mid(a[0], b[0], rightEdge), mid(a[1], b[1], bottomEdge))
    }

    /** IM-02: gambar ditampilkan melayang dan bisa digeser, diskalakan, diputar. */
    fun beginPlaceImage(bitmap: Bitmap, fitExact: Boolean, addLayerAbove: Boolean = true, topLeft: FloatArray? = null) {
        if (docW == 0) { bitmap.recycle(); return }
        if (isTransforming) commitTransform()
        val pw = bitmap.width; val ph = bitmap.height
        placeSize[0] = pw.toFloat(); placeSize[1] = ph.toFloat()
        val scale = if (!addLayerAbove) min(1f, min(docW * 0.9f / pw, docH * 0.9f / ph))
        else min(docW.toFloat() / pw, docH.toFloat() / ph) * (if (fitExact) 1f else 0.8f)
        placeMatrix.set(placement(pw, ph, scale, topLeft))
        placeOpacity = 1f
        placeAddAbove = addLayerAbove
        placing = true
        mode = Mode.IDLE
        dragHandle = FrameMath.NONE
        post(Command.PlaceBegin(bitmap, matrixValues(placeMatrix)))
        showFrame()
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
        showFrame()
    }

    fun cancelPlace() {
        if (!placing) return
        placing = false
        mode = Mode.IDLE
        post(Command.PlaceCancel)
        showFrame()
    }

    // ================================================================ transform & liquify

    /** Ketukan dengan alat Pindahkan: benda teratas di titik itu yang dipindah, di layer mana pun letaknya. */
    private fun transformAt(x: Float, y: Float) {
        post(Command.LayerAt(x, y, PICK_DP * density * docPerPx(), paperNames) { id -> main.post {
            val l = state.value.layers.firstOrNull { it.id == id }
            // Di buku catatan foto dan teks dipindah satu per satu, bukan seluruh layernya.
            if (l?.type == LayerType.OBJECT && paperNames.isNotEmpty()) return@post listener.onThing(x, y)
            if (l == null) listener.onMessage(tr("Tidak ada gambar di titik itu"))
            else if (!transforming) { setActiveLayer(l.id); beginTransform(l) }
        } })
    }

    /** Nama layer yang tidak pernah dipindah dengan ketukan (kertas dan tulisan di buku catatan). */
    var paperNames: Set<String> = emptySet()

    /** TR-01: layer aktif (atau isi seleksi) melayang di dalam kotak transform. */
    fun beginTransform(layer: LayerInfo? = null) {
        if (held != null) deselect()
        val sel = selection; val within = chosen
        val linked = if (sel != null) linkedLayers() else emptyList()
        val active = layer ?: state.value.activeLayer
        val l = linked.firstOrNull { it.id == active?.id } ?: linked.firstOrNull() ?: active ?: return
        if (l.type == LayerType.ADJUST) { listener.onMessage(tr("Adjustment layer tidak bisa ditransformasi")); return }
        if (l.locked) { listener.onMessage(tr("Layer aktif terkunci")); return }
        val start = { b: FloatArray ->
            tBounds = b
            tMatrix.reset()
            transformDistort = false
            tCorners = boundsCorners(tMatrix)
            transforming = true
            post(Command.TransformBegin(l.id, b, useSelection = sel != null || within != null, alsoIds = linked.map { it.id }))
            sendTransform()
        }
        if (within != null) start(FrameMath.boundsOf(within))
        else if (sel != null) {
            val b = SelectionOps.bounds(sel, docW, docH) ?: return
            start(floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat()))
        } else {
            post(Command.ReadPixels(l.id) { px, w, h ->
                worker.execute {
                    val b = SelectionOps.bounds(SelectionOps.fromAlpha(px, w, h), w, h)
                    // Layer kosong: bilah opsi sudah menyuruh mengetuk gambarnya.
                    if (b != null) main.post { start(floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat())) }
                }
            })
        }
    }

    /** Salin tulisan di dalam seleksi, atau gambar yang terpilih. [done] di thread utama; null = tidak ada isinya. */
    fun copySelected(pxPerMm: Float?, done: (InkClip?) -> Unit) {
        val whole = held?.layerId
        val ids = if (whole != null) listOf(whole) else linkedLayers().map { it.id }.ifEmpty { listOfNotNull(state.value.activeLayerId) }
        if ((!selecting && whole == null) || ids.isEmpty()) return done(null)
        post(Command.CopySelection(ids, whole != null) { strokes, image, bounds ->
            main.post { done(if (bounds == null) null else InkClip(strokes, image, bounds, pxPerMm)) }
        })
    }

    /**
     * Tempel [clip] di [at] (null = tengah bagian halaman yang terlihat). Goresan masuk ke layer bernama sama (stabilo ke
     * Stabilo). Di buku catatan langsung terpasang dan terpilih; di kanvas lukis melayang sampai diterapkan. False = tidak
     * ada layer yang bisa ditulisi.
     */
    fun paste(clip: InkClip, pxPerMm: Float?, at: FloatArray? = null): Boolean {
        if (docW == 0) return false
        if (isTransforming) commitTransform()
        val (cx, cy) = at ?: seen()
        if (clip.image != null) {
            val s = clip.scaleFor(pxPerMm, docW, docH, free)
            val w = max(1, (clip.width * s).roundToInt()); val h = max(1, (clip.height * s).roundToInt())
            // Salinan baru: gambar yang ditempatkan dilepas setelah dipasang, sedangkan tempelan bisa dipakai lagi.
            val bmp = Bitmap.createScaledBitmap(clip.image, w, h, true).let { if (it === clip.image) it.copy(Bitmap.Config.ARGB_8888, false) else it }
            val corner = clip.topLeft(w.toFloat(), h.toFloat(), cx, cy, docW, docH, free)
            if (linkedNames.isNotEmpty()) return placeObject(bmp, tr("Gambar"), linkedLayers().lastOrNull()?.id, corner)
            beginPlaceImage(bmp, fitExact = false, addLayerAbove = false, topLeft = corner)
            return true
        }
        fun usable(l: LayerInfo?) = l != null && l.visible && !l.locked && l.type != LayerType.ADJUST && l.type != LayerType.OBJECT
        val placed = clip.place(pxPerMm, docW, docH, cx, cy, free)
        // Salinan foto dan teks adalah benda baru, tidak terkunci.
        val groups = HashMap<Long, Long>().apply { put(0L, 0L) }
        val things = placed.strokes.values.flatten().filter { it.obj != null }
            .associateWith { it.copy(seed = newSeed(), obj = it.obj!!.copy(locked = false, group = groups.getOrPut(it.obj.group) { newSeed() })) }
        if (linkedNames.isEmpty() && things.size == placed.strokes.values.sumOf { it.size }) {
            things.values.forEach { post(Command.ObjectsAdd(listOf(it), null, if (it.obj?.text != null) tr("Teks") else tr("Gambar"))) }
            return true
        }
        val fallback = (linkedLayers().firstOrNull { it.type != LayerType.OBJECT } ?: state.value.activeLayer)?.takeIf(::usable) ?: return false
        val byLayer = LinkedHashMap<String, List<VectorStroke>>()
        for ((name, list) in placed.strokes) for ((isThing, part) in list.groupBy { it.obj != null }) {
            val id = if (isThing && linkedNames.isNotEmpty()) (ObjectLayer.entries.firstOrNull { it.label == name } ?: ObjectLayer.BACK).id
            else (state.value.layers.firstOrNull { it.name == name && usable(it) } ?: fallback).id
            byLayer[id] = byLayer[id].orEmpty() + part.map { things[it] ?: it }
        }
        if (selecting || held != null) setSelection(null)
        if (linkedNames.isNotEmpty()) {
            post(Command.PasteBegin(byLayer, placed.bounds))
            post(Command.TransformCommit(pick = true, changes = listener.inkChanges(), moved = ::logMoved))
            val only = byLayer.values.flatten()
            val q = only.singleOrNull()?.takeIf { it.obj != null }?.quad ?: framed(placed.bounds)
            follow(q, q)
            hold(Held(q, q, shape = byLayer.entries.singleOrNull()?.let { (id, l) -> l.singleOrNull()?.takeIf { it.obj?.shape != null }?.let { id to it } }))
            listener.onPicked(if (only.all { it.obj != null }) PickKind.OBJECT else PickKind.INK)
            return true
        }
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
        if (carrying) { grip = FrameMath.NONE; if (mode == Mode.DRAG) mode = Mode.BLOCKED; return settle() }
        if (transforming || liquifying) post(Command.TransformCommit(changes = listener.inkChanges(), moved = ::logMoved))
        transforming = false; liquifying = false
        liqMesh = null
        if (selection != null) setSelection(null)
        showFrame()
    }

    fun cancelTransform() {
        if (bent != null) { bent = null; ports = null; ties = emptyList(); post(Command.Sketch(emptyList())) }
        if (transforming || liquifying) post(Command.TransformCancel)
        transforming = false; liquifying = false; carrying = false; aligner = null; trail = emptyList()
        liqMesh = null
        showFrame()
    }

    /** Tulisan yang pindah masuk log goresan di posisi barunya, supaya tetap bisa dicari dan diubah ke teks. */
    private fun logMoved(moved: List<Pair<String, VectorStroke>>) {
        main.post { moved.forEach { (id, s) -> strokeLog.add(Stroke(id, s.brush, StampList(1), s.points, s.erase, s.seed)) } }
    }

    // ---------------------------------------------------------------- yang terpilih di buku catatan

    /** Angkat yang terpilih dari kertas supaya bisa digerakkan. */
    private fun lift(h: Held, quad: FloatArray, moving: Set<Long> = picks.value.objects.mapTo(HashSet()) { it.second.seed }): Boolean {
        val layers = if (h.layerId != null) listOfNotNull(pickedLayer) else linkedLayers()
        val l = layers.firstOrNull() ?: return false
        tBounds = FrameMath.boundsOf(quad)
        tMatrix.reset()
        transformDistort = false
        transforming = true; carrying = true
        trail = if (h.layerId == null) trailOf(moving) else emptyList()
        post(Command.TransformBegin(l.id, tBounds, useSelection = h.layerId == null, alsoIds = layers.map { it.id }, trail = trailed()))
        return true
    }

    /** Garis [line] mengikuti bentuk [from] dan [to] yang bergeser; null = ujung itu tetap di tempatnya. */
    private class Trail(val layer: String, val line: VectorStroke, val from: Pair<VectorStroke, Int>?, val to: Pair<VectorStroke, Int>?, val labels: List<Pair<String, VectorStroke>>)

    /** Garis yang menempel di benda-benda [moving] tetapi tidak bergeser utuh bersamanya. */
    private fun trailOf(moving: Set<Long>): List<Trail> {
        if (moving.isEmpty()) return emptyList()
        fun Pair<VectorStroke, Int>?.goes() = this?.takeIf { it.first.seed in moving }
        val l = joints().filter { j ->
            val a = j.from.goes(); val b = j.to.goes()
            (a != null || b != null) && !(j.line.seed in moving && (a != null || j.from == null) && (b != null || j.to == null))
        }
        val labels = labelsOf(l.map { it.line })
        return l.map { Trail(it.layer, it.line, it.from.goes(), it.to.goes(), labels[it.line.seed].orEmpty()) }
    }

    /** Garis di [trail] beserta labelnya menurut geseran sekarang. */
    private fun trailed(): List<Pair<String, VectorStroke>> {
        if (trail.isEmpty()) return emptyList()
        val now = HashMap<Long, VectorStroke>()
        for (t in trail) for (s in listOfNotNull(t.from?.first, t.to?.first)) now.getOrPut(s.seed) { s.with(s.obj!!, s.quad.copyOf().also(tMatrix::mapPoints)) }
        val route = router(now.values.toList())
        return trail.flatMap { t ->
            val spec = t.line.obj!!.shape!!
            val e = ShapeLines.ends(spec, t.line.quad)
            fun end(i: Int, tied: Pair<VectorStroke, Int>?) { if (tied != null) now.getValue(tied.first.seed).anchors().let { e[i] = it[tied.second * 2]; e[i + 1] = it[tied.second * 2 + 1] } }
            end(0, t.from); end(2, t.to)
            val line = if (spec.elbow == null) ShapeLines.relined(t.line, e[0], e[1], e[2], e[3]) else route(t.line, e, null)
            listOf(t.layer to line) + t.labels.map { (id, l) -> id to carried(l, t.line, line) }
        }
    }

    /** Pen yang memegang bingkai sekarang di ([x], [y]). */
    private fun carry(x: Float, y: Float) {
        var h = held; val q = h?.quad
        h?.shape?.let { (id, s) ->
            if (carrying || grip != FrameMath.INSIDE || s.obj?.shape?.frame != true) return carryShape(id, s, x, y)
            // Bingkai yang digeser membawa isinya; ditarik sisinya, hanya bingkainya yang berubah.
            val all = insideFrame(id, s)
            post(Command.Pick(all))
            frameDrag = id to s.seed
            h = Held(q!!, q).also { held = it }
            if (alignThings) aligner = Aligner(FrameMath.boundsOf(q), thingsBut(all.values.flatten().toHashSet()))
            if (!lift(h!!, q, all.values.flatten().toHashSet())) { grip = FrameMath.NONE; mode = Mode.BLOCKED; return }
        }
        if (!carrying && h != null && q != null) aligner = alignerOf(h, q)
        if (h == null || q == null || (!carrying && !lift(h, q))) { grip = FrameMath.NONE; mode = Mode.BLOCKED; return }
        tMatrix.set(pulled(q, grip, dragStart, x, y))
        if (grip == FrameMath.INSIDE) {
            val at = q.copyOf().also(tMatrix::mapPoints)
            val back = FrameMath.keepInside(at, rightEdge, bottomEdge, lowEdge)
            tMatrix.postTranslate(back[0], back[1])
            if (back[0] != 0f || back[1] != 0f) aligner?.now = null
            // Gambar digeser per piksel utuh supaya tidak makin buram setiap kali dipindah.
            if (h.layerId != null) { val v = matrixValues(tMatrix); tMatrix.setTranslate(v[2].roundToInt().toFloat(), v[5].roundToInt().toFloat()) }
        }
        sendTransform()
    }

    // ---------------------------------------------------------------- perataan

    /** Patokan untuk yang terpilih; null = diletakkan bebas, seperti tulisan tangan. */
    private fun alignerOf(h: Held, q: FloatArray): Aligner? {
        if (!alignThings) return null
        if (h.layerId != null) return Aligner(FrameMath.boundsOf(q), thingsBut(emptySet()))
        val p = picks.value
        if (p.strokes > 0 || p.objects.isEmpty()) return null
        val points = p.objects.flatMap { it.second.quad.asList() }.toFloatArray()
        return Aligner(FrameMath.boundsOf(points), thingsBut(p.objects.mapTo(HashSet()) { it.second.seed }))
    }

    /** Kotak semua benda di halaman ini selain yang di [skip]; garis tidak dijadikan patokan. [fixed] = termasuk alas yang terkunci. */
    private fun thingsBut(skip: Set<Long>, fixed: Boolean = true): List<FloatArray> = state.value.layers.filter { it.type == LayerType.OBJECT && it.visible }
        .flatMap { inkOf(it.id) }.filter { it.obj != null && it.seed !in skip && it.obj.shape?.straight != true && (fixed || !it.obj.locked && it.obj.shape?.frame != true) }.map { FrameMath.boundsOf(it.quad) }

    /** Geseran [dx], [dy] yang dibulatkan ke patokan terdekat. */
    private fun aligned(dx: Float, dy: Float): FloatArray {
        val a = aligner ?: return floatArrayOf(dx, dy)
        val b = a.box
        val r = SnapLines.of(floatArrayOf(b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy), a.others, if (free) Float.NaN else docW.toFloat(), if (free) Float.NaN else docH.toFloat(), ALIGN_DP * density * docPerPx())
        fun fresh(now: Float, old: Float?) = !now.isNaN() && now != old
        if (fresh(r.atX, a.now?.atX) || fresh(r.atY, a.now?.atY)) listener.onAligned()
        a.now = r
        return floatArrayOf(dx + r.dx, dy + r.dy)
    }

    // ---------------------------------------------------------------- bentuk

    /** Bentuk [s] sekarang mengikuti pen di ([x], [y]): dipindah, diputar, ditarik sisinya, atau ditarik ujung garisnya. */
    private fun carryShape(layer: String, s: VectorStroke, x: Float, y: Float) {
        val o = s.obj!!; val spec = o.shape!!; val q = s.quad
        if (!carrying) {
            carrying = true
            ties = if (spec.joins) tiesOf(s) else emptyList()
            aligner = if (alignThings && !spec.straight) Aligner(FrameMath.boundsOf(q), thingsBut(setOf(s.seed))) else null
            // Pegangan yang disentuh sedikit meleset tidak membuat sisinya melompat ke ujung pen.
            val p = if (spec.straight) ShapeLines.ends(spec, q) else ShapeLines.handles(q)
            val i = if (grip >= ShapeLines.LINE) grip - ShapeLines.LINE else if (grip >= ShapeLines.SIDES) grip - ShapeLines.SIDES + 4 else grip
            grabX = if (i * 2 < p.size) dragStart[0] - p[i * 2] else 0f; grabY = if (i * 2 < p.size) dragStart[1] - p[i * 2 + 1] else 0f
        }
        ports = null
        val next = when {
            grip == FrameMath.INSIDE || grip == FrameMath.KNOB -> {
                val m = pulled(q, grip, dragStart, x, y)
                val at = q.copyOf().also(m::mapPoints)
                val back = if (grip == FrameMath.INSIDE) FrameMath.keepInside(at, rightEdge, bottomEdge, lowEdge) else floatArrayOf(0f, 0f)
                if (back[0] != 0f || back[1] != 0f) aligner?.now = null
                s.with(o, FloatArray(8) { at[it] + back[it % 2] })
            }
            grip >= Tables.COL -> {
                val at = ObjectMath.inside(q, o.width, o.height, x, y) ?: return
                val n = TextArt.fitted(Tables.moved(o, grip, at[0], at[1], MIN_FRAME_DP * density * docPerPx() / 2 / max(1e-4f, ObjectMath.scaleX(q, o.width))))
                s.with(n, ObjectMath.resized(q, o.width, o.height, n.width, n.height))
            }
            spec.straight -> {
                val e = ShapeLines.ends(spec, q)
                when (grip - ShapeLines.LINE) {
                    0 -> lineEnd(e[2], e[3], x - grabX, y - grabY, s.seed).let { lined(s, it[0], it[1], e[2], e[3]) }
                    1 -> lineEnd(e[0], e[1], x - grabX, y - grabY, s.seed).let { lined(s, e[0], e[1], it[0], it[1]) }
                    else -> lined(s, e[0], e[1], e[2], e[3], if (spec.elbow != null) ShapeLines.shiftTo(spec, q, x - grabX, y - grabY, ObjectCodec.MAX_BEND) else ShapeLines.bendTo(e, x - grabX, y - grabY, ObjectCodec.MAX_BEND))
                }
            }
            else -> {
                val at = ShapeLines.stretched(q, grip, x - grabX, y - grabY, MIN_FRAME_DP * density * docPerPx() / 2)
                val sx = ObjectMath.scaleX(q, o.width); val sy = ObjectMath.scaleY(q, o.height)
                val n = o.copy(width = ObjectMath.scaleX(at, 1f) / sx, height = ObjectMath.scaleY(at, 1f) / sy)
                val f = TextArt.fitted(n)
                if (f === n) s.with(n, at) else {
                    // Isi tabelnya tidak muat sependek itu: tumbuh ke sisi yang sedang ditarik.
                    val r = ObjectMath.resized(at, n.width, n.height, f.width, f.height)
                    val top = grip == 0 || grip == 1 || grip == ShapeLines.SIDES
                    s.with(f, if (top) FloatArray(8) { r[it] + at[6 + it % 2] - r[6 + it % 2] } else r)
                }
            }
        }
        sketch(layer to next)
    }

    /** Tampilkan [now] di layar bersama garis yang menempel padanya. */
    private fun sketch(now: Pair<String, VectorStroke>) {
        bent = now
        post(Command.Sketch(listOf(now) + tied(now.second)))
        showFrame()
    }

    private fun tied(s: VectorStroke): List<Pair<String, VectorStroke>> {
        if (ties.isEmpty()) return emptyList()
        val a = s.anchors()
        return ties.flatMap { t ->
            val e = ShapeLines.ends(t.line.obj!!.shape!!, t.line.quad)
            if (t.start >= 0) { e[0] = a[t.start * 2]; e[1] = a[t.start * 2 + 1] }
            if (t.end >= 0) { e[2] = a[t.end * 2]; e[3] = a[t.end * 2 + 1] }
            val now = lined(t.line, e[0], e[1], e[2], e[3], moved = s)
            listOf(t.layer to now) + t.labels.map { (id, l) -> id to carried(l, t.line, now) }
        }
    }

    /** Teks di atas garis (label), per tanda garisnya. Yang terpilih atau tidak menempel di garis mana pun tidak termasuk. */
    private fun labelsOf(lines: List<VectorStroke>, but: Set<Long> = emptySet()): Map<Long, List<Pair<String, VectorStroke>>> {
        if (lines.isEmpty()) return emptyMap()
        val out = HashMap<Long, ArrayList<Pair<String, VectorStroke>>>()
        for (l in state.value.layers) if (l.type == LayerType.OBJECT && l.visible) for (s in inkOf(l.id)) {
            val o = s.obj ?: continue
            if (o.locked || o.shape != null || o.text == null || s.seed in but) continue
            val b = FrameMath.boundsOf(s.quad); val w = b[2] - b[0]; val h = b[3] - b[1]
            val (line, far) = lines.map { it to ShapeLines.distance(it.shapeLines(), (b[0] + b[2]) / 2, (b[1] + b[3]) / 2) }.minBy { it.second }
            // Judul atau paragraf yang kebetulan dilewati garis bukan label.
            if (far <= min(w, h) * 0.6f && min(w, h) <= ShapeLines.margin(line.obj!!.shape!!, line.obj.width) * ObjectMath.scaleX(line.quad, line.obj.width) * LABEL_LINES) out.getOrPut(line.seed) { ArrayList() }.add(l.id to s)
        }
        return out
    }

    /** Label [s] milik garis [was] setelah garisnya menjadi [now]. */
    private fun carried(s: VectorStroke, was: VectorStroke, now: VectorStroke): VectorStroke {
        val c = FrameMath.center(s.quad); val at = ShapeLines.carried(was.shapeLines()[0], now.shapeLines()[0], c[0], c[1])
        val q = s.quad
        return s.with(s.obj!!, FloatArray(8) { q[it] + at[it % 2] - c[it % 2] })
    }

    /** Titik sambungan satu bentuk: keempat titiknya, dan arah menjauh dari bentuknya di tiap titik. */
    private class Ports(val at: FloatArray, val sides: IntArray)

    private fun portsOf(s: VectorStroke): Ports {
        val a = s.anchors(); val c = FrameMath.center(s.quad)
        return Ports(a, IntArray(4) { Elbow.side(a[it * 2] - c[0], a[it * 2 + 1] - c[1]) })
    }

    /**
     * Penyusun jalur garis siku menurut bentuk-bentuk di halaman sekarang ([moved] menggantikan yang bertanda sama): ujung yang
     * menempel di sebuah bentuk berangkat menjauh dari bentuk itu. Hasilnya boleh dipakai di thread lain.
     */
    fun router(moved: VectorStroke? = null) = router(listOfNotNull(moved))

    private fun router(moved: List<VectorStroke>): (VectorStroke, FloatArray, Float?) -> VectorStroke {
        val near = max(2f, TIE_DP * density * docPerPx())
        val seeds = moved.mapTo(HashSet()) { it.seed }
        val shapes = shapesOnPage { it.obj!!.shape!!.joins && it.seed !in seeds }.map { it.second } + moved.filter { it.obj?.shape?.joins == true }
        fun sideAt(x: Float, y: Float): Int {
            for (s in shapes.asReversed()) {
                val b = s.box ?: continue
                if (x < b[0] - near || x > b[2] + near || y < b[1] - near || y > b[3] + near) continue
                val p = portsOf(s); val i = FrameMath.nearest(x, y, p.at, near)
                if (i >= 0) return p.sides[i]
            }
            return Elbow.AUTO
        }
        return { s, e, bend -> ShapeLines.relined(s, e[0], e[1], e[2], e[3], bend, sideAt(e[0], e[1]), sideAt(e[2], e[3])) }
    }

    private fun lined(s: VectorStroke, ax: Float, ay: Float, bx: Float, by: Float, bend: Float? = null, moved: VectorStroke? = null): VectorStroke =
        if (s.obj!!.shape!!.elbow == null) ShapeLines.relined(s, ax, ay, bx, by, bend) else router(moved)(s, floatArrayOf(ax, ay, bx, by), bend)

    // ---------------------------------------------------------------- bentuk yang langsung tersambung

    /** Bentuk yang sisinya boleh ditumbuhi bentuk baru; null = tidak ada, atau sedang dipindahkan. */
    private fun sprouting() = held?.takeIf { !it.locked && bent == null && !transforming }?.shape?.takeIf { (_, s) -> s.obj!!.shape!!.joins && !Tables.of(s.obj) }

    /**
     * Letak keempat tombol tambah di layar (px kanvas): atas, kanan, bawah, kiri dari bentuk yang terpilih, [away] px dari tepinya
     * dan tidak menimpa tombol putar. Null = tidak ada yang bisa ditumbuhi.
     */
    fun sproutSpots(away: Float, least: Float): FloatArray? {
        val s = sprouting()?.second ?: return null
        val a = s.anchors().also(viewMatrix::mapPoints); val c = FrameMath.center(s.quad).also(viewMatrix::mapPoints)
        if (hypot(a[2] - a[6], a[3] - a[7]) < least || hypot(a[4] - a[0], a[5] - a[1]) < least) return null
        val knob = renderer.frame?.knob?.let { floatArrayOf(it[2], it[3]).also(viewMatrix::mapPoints) }
        return FloatArray(8).also { out ->
            for (i in 0 until 4) {
                val dx = a[i * 2] - c[0]; val dy = a[i * 2 + 1] - c[1]; val len = max(1f, hypot(dx, dy))
                var by = away
                if (knob != null && hypot(a[i * 2] + dx / len * by - knob[0], a[i * 2 + 1] + dy / len * by - knob[1]) < away * 1.5f)
                    by = hypot(knob[0] - a[i * 2], knob[1] - a[i * 2 + 1]) + away
                out[i * 2] = a[i * 2] + dx / len * by; out[i * 2 + 1] = a[i * 2 + 1] + dy / len * by
            }
        }
    }

    /**
     * Bentuk kembar yang kosong di [side] bentuk yang terpilih, tersambung dengan garis [line] (atau sama seperti garis yang sudah
     * menempel di situ), dan langsung terpilih. Satu urungan. Null = tidak ada tempat di sisi itu.
     */
    fun sprout(side: Int, line: ShapeSpec): Pair<String, VectorStroke>? {
        val (layer, s) = sprouting() ?: return null
        val o = s.obj!!; val q = s.quad
        val a = portsOf(s); val c = FrameMath.center(q)
        val spec = (tiesOf(s).firstOrNull()?.line?.obj?.shape ?: line).copy(bend = 0f)
        val w = ObjectMath.scaleX(q, 1f); val h = ObjectMath.scaleY(q, 1f)
        val at = Sprouts.place(q, side, w, h, max(min(w, h) * 0.5f, spec.line * 12f + 40f * spec.px), thingsBut(emptySet(), fixed = false), rightEdge, bottomEdge, lowEdge) ?: return null
        val twin = VectorStroke(ObjectCodec.holder, ObjectMath.points(at), newSeed(), obj = o.copy(text = null, group = 0L))
        val b = portsOf(twin); val far = Elbow.opposite(side)
        val from = floatArrayOf(a.at[side * 2], a.at[side * 2 + 1]); val to = floatArrayOf(b.at[far * 2], b.at[far * 2 + 1])
        val bar = Sprouts.line(from[0], from[1], to[0], to[1], spec, newSeed(), ObjectCodec.holder)
        val tie = ShapeLines.relined(bar, from[0], from[1], to[0], to[1], 0f, a.sides[side], b.sides[far])
        post(Command.SketchCommit(listOf(layer to twin, layer to tie)))
        follow(at, at)
        hold(Held(at, at, shape = layer to twin))
        listener.onPicked(PickKind.OBJECT)
        return layer to twin
    }

    private fun shapesOnPage(test: (VectorStroke) -> Boolean): List<Pair<String, VectorStroke>> = state.value.layers
        .filter { it.type == LayerType.OBJECT && it.visible }.flatMap { l -> inkOf(l.id).filter { it.obj?.shape != null && test(it) }.map { l.id to it } }

    // ---------------------------------------------------------------- ratakan dan rapikan

    /** Garis di halaman dan bentuk yang ditempeli ujung awal dan akhirnya, beserta titik sambungannya. */
    private class Joint(val layer: String, val line: VectorStroke, val from: Pair<VectorStroke, Int>?, val to: Pair<VectorStroke, Int>?)

    private fun joints(): List<Joint> {
        val near = max(2f, TIE_DP * density * docPerPx())
        val shapes = shapesOnPage { it.obj!!.shape!!.joins }.asReversed().mapNotNull { (_, s) -> s.box?.let { Triple(s, it, s.anchors()) } }
        fun at(x: Float, y: Float) = shapes.firstNotNullOfOrNull { (s, b, a) ->
            if (x < b[0] - near || x > b[2] + near || y < b[1] - near || y > b[3] + near) null else FrameMath.nearest(x, y, a, near).takeIf { it >= 0 }?.let { s to it }
        }
        return shapesOnPage { it.obj!!.shape!!.straight && !it.obj.locked }.mapNotNull { (id, line) ->
            val e = ShapeLines.ends(line.obj!!.shape!!, line.quad)
            val from = at(e[0], e[1]); val to = at(e[2], e[3])
            if (from == null && to == null) null else Joint(id, line, from, to)
        }
    }

    /**
     * Geser benda-benda menurut tandanya di [by] (x, y) beserta garis yang menempel, sebagai satu urungan. [ways] = jalur baru untuk
     * garis tertentu. [ink] = lihat [Command.Moving]. false = tidak ada yang berubah.
     */
    private fun relocate(by: Map<Long, FloatArray>, joints: List<Joint>, ways: Map<Long, GraphTidy.Way> = emptyMap(), ink: List<FloatArray> = emptyList()): Boolean {
        val lines = joints.mapTo(HashSet()) { it.line.seed }
        val moved = LinkedHashMap<Long, Pair<String, VectorStroke>>()
        for (l in state.value.layers) if (l.type == LayerType.OBJECT && l.visible) for (s in inkOf(l.id)) {
            val d = by[s.seed] ?: continue
            if (s.obj == null || s.obj.locked || s.seed in lines || abs(d[0]) < 0.05f && abs(d[1]) < 0.05f) continue
            val q = s.quad
            moved[s.seed] = l.id to s.with(s.obj, FloatArray(8) { q[it] + d[it % 2] })
        }
        val route by lazy { router(moved.values.map { it.second }) }
        val out = ArrayList(moved.values)
        val labels = labelsOf(joints.map { it.line }, but = by.keys)
        for (j in joints) {
            val s = j.line; val way = ways[s.seed]; val spec = s.obj!!.shape!!
            val a = j.from?.let { moved[it.first.seed]?.second }; val b = j.to?.let { moved[it.first.seed]?.second }
            if (a == null && b == null && way == null) continue
            val was = ShapeLines.ends(spec, s.quad); val e = was.copyOf()
            fun end(i: Int, tied: Pair<VectorStroke, Int>?, now: VectorStroke?, port: Int?) {
                if (tied == null) { by[s.seed]?.let { e[i] += it[0]; e[i + 1] += it[1] }; return }
                val at = (now ?: tied.first).anchors(); val p = port ?: tied.second
                e[i] = at[p * 2]; e[i + 1] = at[p * 2 + 1]
            }
            end(0, j.from, a, way?.out); end(2, j.to, b, way?.into)
            out.add(j.layer to when {
                way != null -> along(s, e, way)
                abs(e[0] - was[0] - e[2] + was[2]) < 0.05f && abs(e[1] - was[1] - e[3] + was[3]) < 0.05f -> s.with(s.obj, FloatArray(8) { s.quad[it] + e[it % 2] - was[it % 2] })
                spec.elbow == null -> ShapeLines.relined(s, e[0], e[1], e[2], e[3])
                else -> route(s, e, null)
            })
            val now = out.last().second
            labels[s.seed]?.forEach { (id, l) -> out.add(id to carried(l, s, now)) }
        }
        if (out.isEmpty()) return false
        val inkIds = linkedLayers().filter { it.type == LayerType.VECTOR }.map { it.id }
        post(Command.SketchCommit(out, Command.Moving(ink, inkIds, listener.inkChanges(), ::logMoved)))
        reframe()
        return true
    }

    /** Garis [s] dari ([e]0, 1) ke ([e]2, 3) lewat jalur [way]. */
    private fun along(s: VectorStroke, e: FloatArray, way: GraphTidy.Way): VectorStroke {
        val bar = ShapeLines.relined(s, e[0], e[1], e[2], e[3], 0f, way.out, way.into)
        val lane = way.lane ?: return bar
        val spec = bar.obj!!.shape!!; val m = ShapeLines.ends(spec, bar.quad)
        val across = way.out == Elbow.LEFT || way.out == Elbow.RIGHT
        val x = if (across) lane else (e[0] + e[2]) / 2; val y = if (across) (e[1] + e[3]) / 2 else lane
        val bend = if (spec.elbow == null) ShapeLines.bendTo(m, x, y, ObjectCodec.MAX_BEND) else ShapeLines.shiftTo(spec, bar.quad, x, y, FAR_LANE)
        return ShapeLines.relined(bar, e[0], e[1], e[2], e[3], bend, way.out, way.into)
    }

    /** Yang terpilih sebagai satuan yang diratakan: satu benda, atau satu kelompok. Garis yang menempel di bentuk mengikuti bentuknya. */
    private fun unitsPicked(joints: List<Joint>): List<List<VectorStroke>> {
        val lines = joints.mapTo(HashSet()) { it.line.seed }
        labelsOf(joints.map { it.line }).values.forEach { l -> l.forEach { lines.add(it.second.seed) } }
        return picks.value.takeIf { it.strokes == 0 }?.objects.orEmpty().map { it.second }.filter { !it.obj!!.locked }
            .groupBy { if (it.obj!!.group != 0L) it.obj.group else it.seed }.values.filter { u -> u.any { it.seed !in lines } }
    }

    /** Banyaknya benda terpilih yang bisa diratakan. */
    fun alignable(): Int = unitsPicked(joints()).size

    /** Ratakan atau bagi jarak benda-benda yang terpilih. */
    fun alignPicked(how: Align): Boolean {
        val joints = joints(); val lines = joints.mapTo(HashSet()) { it.line.seed }
        val units = unitsPicked(joints)
        if (units.size < how.least) return false
        val boxes = units.map { u -> FrameMath.boundsOf(u.filter { it.seed !in lines }.flatMap { it.quad.asList() }.toFloatArray()) }
        val gap = COPY_MM * max(1f, pageMm)
        val by = HashMap<Long, FloatArray>()
        Arrange.shifts(boxes, how, gap, grow = free).forEachIndexed { i, d -> units[i].forEach { by[it.seed] = d } }
        return relocate(by, joints)
    }

    /**
     * Tata ulang kotak yang terpilih beserta semua kotak yang tersambung garis dengannya. Tulisan tangan, gambar, dan teks di dalam
     * kotak ikut pindah, juga teks di atas garisnya. Null = berhasil, selain itu alasannya.
     */
    fun tidyDiagram(): String? {
        val joints = joints()
        val shapes = shapesOnPage { it.obj!!.shape!!.joins && !it.obj.locked }.map { it.second }
        val at = shapes.withIndex().associate { (i, s) -> s.seed to i }
        val tied = joints.mapNotNull { j -> val a = j.from?.let { at[it.first.seed] }; val b = j.to?.let { at[it.first.seed] }; if (a == null || b == null || a == b) null else Triple(j, a, b) }
        val near = List(shapes.size) { ArrayList<Int>() }
        for ((_, a, b) in tied) { near[a].add(b); near[b].add(a) }
        val start = picks.value.objects.mapNotNull { at[it.second.seed] }
        val taken = LinkedHashSet(start); val todo = ArrayDeque(start)
        while (todo.isNotEmpty()) for (n in near[todo.removeFirst()]) if (taken.add(n)) todo.add(n)
        val bounds = shapes.map { FrameMath.boundsOf(it.quad) }
        fun size(b: FloatArray) = (b[2] - b[0]) * (b[3] - b[1])
        fun holds(b: FloatArray, x: Float, y: Float) = x > b[0] && x < b[2] && y > b[1] && y < b[3]
        fun holder(b: FloatArray, of: Collection<Int>) = of.filter { holds(bounds[it], (b[0] + b[2]) / 2, (b[1] + b[3]) / 2) && size(bounds[it]) > size(b) }.minByOrNull { size(bounds[it]) }
        // Hiasan di dalam kotak bukan kotak tersendiri.
        val nodes = taken.filter { n -> near[n].isNotEmpty() || holder(bounds[n], taken) == null }.sorted()
        if (nodes.size < 2) return tr("Pilih kotak yang tersambung garis, atau beberapa kotak sekaligus")
        if (nodes.size > GraphTidy.MOST) return tr("Terlalu banyak kotak untuk dirapikan sekaligus")
        val slot = nodes.withIndex().associate { (i, n) -> n to i }
        val links = tied.filter { it.second in slot && it.third in slot }

        // Yang menumpang: benda lain di dalam kotak, dan teks di dekat garis.
        val lines = joints.mapTo(HashSet()) { it.line.seed }; val own = nodes.mapTo(HashSet()) { shapes[it].seed }
        val riders = HashMap<Long, Int>(); val labels = HashMap<Int, VectorStroke>()
        for (l in state.value.layers) if (l.type == LayerType.OBJECT && l.visible) for (s in inkOf(l.id)) {
            val o = s.obj ?: continue
            if (o.locked || s.seed in own || s.seed in lines || o.shape?.frame == true) continue
            val b = FrameMath.boundsOf(s.quad)
            val inside = holder(b, nodes)
            if (inside != null) { riders[s.seed] = inside; continue }
            if (o.shape != null || o.text == null) continue
            val x = (b[0] + b[2]) / 2; val y = (b[1] + b[3]) / 2
            val (i, far) = links.indices.map { it to ShapeLines.distance(links[it].first.line.shapeLines(), x, y) }.minByOrNull { it.second } ?: continue
            if (far <= max(b[3] - b[1], min(b[2] - b[0], (b[3] - b[1]) * 2)) && i !in labels) labels[i] = s
        }
        val edges = links.mapIndexed { i, (j, a, b) ->
            val s = j.line.obj!!.shape!!
            val turn = (if (s.end != Tip.NONE) 1 else 0) - (if (s.start != Tip.NONE) 1 else 0)
            val label = labels[i]?.let { l -> FrameMath.boundsOf(l.quad).let { floatArrayOf(it[2] - it[0], it[3] - it[1]) } }
            GraphTidy.Edge(slot.getValue(a), slot.getValue(b), turn, portsOf(j.from!!.first).sides[j.from.second], portsOf(j.to!!.first).sides[j.to.second], label, (labels[i]?.obj?.text?.fill ?: 0) != 0)
        }
        val boxes = nodes.map { bounds[it] }
        val least = max(COPY_MM * max(1f, pageMm) * 2f, links.maxOfOrNull { (j) -> j.line.obj!!.shape!!.let { s -> (s.line * 6f + 26f * s.px) * ObjectMath.scaleX(j.line.quad, j.line.obj.width) * 1.6f } } ?: 0f)
        fun fits(p: GraphTidy.Plan) = free || p.boxes.maxOf { it[2] } - p.boxes.minOf { it[0] } <= docW && p.boxes.maxOf { it[3] } - p.boxes.minOf { it[1] } <= docH
        val plan = listOf(1f, 0.6f, 0.35f).firstNotNullOfOrNull { t -> GraphTidy.arrange(boxes, edges, least, t).takeIf(::fits) } ?: return tr("Susunannya tidak muat di halaman ini")
        val all = floatArrayOf(plan.boxes.minOf { it[0] }, plan.boxes.minOf { it[1] }, plan.boxes.maxOf { it[2] }, plan.boxes.maxOf { it[3] })
        val back = if (free) floatArrayOf(0f, 0f) else FrameMath.keepInside(FrameMath.corners(all), rightEdge, bottomEdge, lowEdge)

        val by = HashMap<Long, FloatArray>(); val ink = ArrayList<FloatArray>()
        nodes.forEachIndexed { i, n ->
            val d = floatArrayOf(plan.boxes[i][0] - boxes[i][0] + back[0], plan.boxes[i][1] - boxes[i][1] + back[1])
            by[shapes[n].seed] = d
            ink.add(boxes[i] + d)
        }
        riders.forEach { (seed, n) -> by[seed] = by.getValue(shapes[n].seed) }
        val ways = HashMap<Long, GraphTidy.Way>()
        plan.ways.forEachIndexed { i, w ->
            if (w == null) return@forEachIndexed
            val across = w.out == Elbow.LEFT || w.out == Elbow.RIGHT
            ways[links[i].first.line.seed] = GraphTidy.Way(w.out, w.into, w.lane?.let { it + if (across) back[0] else back[1] }, w.label)
            labels[i]?.let { l -> val b = FrameMath.boundsOf(l.quad); by[l.seed] = floatArrayOf(w.label[0] + back[0] - (b[0] + b[2]) / 2, w.label[1] + back[1] - (b[1] + b[3]) / 2) }
        }
        ink.sortBy { size(it) }
        relocate(by, joints, ways, ink)
        // Susunan barunya bisa lebih tinggi atau lebih lebar daripada yang tadi terlihat.
        keepSeen(all)
        return null
    }

    // ---------------------------------------------------------------- bingkai

    /** Semua bingkai di halaman ini dalam urutan membaca menurut sudut kiri atasnya: baris demi baris dari kiri ke kanan. */
    fun frames(): List<Pair<String, VectorStroke>> = shapesOnPage { it.obj!!.shape!!.frame }.let { l ->
        if (l.isEmpty()) l else GraphTidy.reading(l, l.minOf { ObjectMath.scaleY(it.second.quad, 1f) } * 0.5f) { t -> FrameMath.boundsOf(t.second.quad).let { floatArrayOf(it[0], it[1], it[0], it[1]) } }
    }

    /** Semua yang ada di dalam bingkai [s], per layer; bingkainya sendiri termasuk. */
    private fun insideFrame(layer: String, s: VectorStroke): Map<String, Set<Long>> {
        val q = s.quad
        val out = linkedLayers().associate { l ->
            l.id to inkOf(l.id).filterTo(ArrayList()) { t -> t.box?.let { FrameMath.inside((it[0] + it[2]) / 2, (it[1] + it[3]) / 2, q) && (t.obj == null || !holdsFrame(t, s)) } == true }.mapTo(HashSet()) { it.seed }
        }
        return out + (layer to out[layer].orEmpty() + s.seed)
    }

    /** [t] melingkupi bingkai [s], jadi bukan isinya. */
    private fun holdsFrame(t: VectorStroke, s: VectorStroke): Boolean {
        val a = FrameMath.boundsOf(t.quad); val b = FrameMath.boundsOf(s.quad)
        return (a[2] - a[0]) * (a[3] - a[1]) >= (b[2] - b[0]) * (b[3] - b[1])
    }

    /** Pilih bingkai yang terpilih beserta semua isinya. */
    fun pickInsideFrame() {
        val (layer, s) = held?.shape?.takeIf { it.second.obj!!.shape!!.frame } ?: return
        post(Command.Pick(insideFrame(layer, s)))
        reframe()
    }

    /** Bingkai yang tadi digeser terpilih lagi sendirian. */
    private fun dropFrame() {
        val (id, seed) = frameDrag ?: return
        frameDrag = null
        post(Command.Pick(mapOf(id to setOf(seed))))
        reframe()
    }

    /** Bawa [b] (kiri, atas, kanan, bawah) ke tengah layar, seutuhnya. */
    fun showBox(b: FloatArray) { homeScale?.let { place(aroundBox(b, it), smooth = true, fitted = false) } }

    /** Papan: perlihatkan [b] seutuhnya bila sebagiannya di luar layar atau tertutup bilah alat. */
    fun keepSeen(b: FloatArray) {
        if (free && here() != null) inView().let { v -> if (b[0] < v[0] || b[1] < v[1] || b[2] > v[2] || b[3] > v[3]) showBox(b) }
    }

    /**
     * Petak-petak papan yang ada isinya, untuk peta kecil: pojok kiri atasnya (x, y berurutan) dan sisinya. Yang jauh dan kecil
     * tetap terlihat di peta walaupun gambarnya terlalu halus.
     */
    fun contentSpots(): Pair<FloatArray, Float>? {
        val all = contentBounds() ?: return null
        val cell = max(max(all[2] - all[0], all[3] - all[1]) / MAP_CELLS, 1f)
        val taken = LinkedHashSet<Long>()
        for (l in linkedLayers()) for (s in inkOf(l.id)) {
            val b = s.box ?: continue
            // Hanya tepi bentuk yang berisi garis, supaya bingkai besar tidak menutup semuanya.
            if (s.obj?.shape?.let { !it.filled } == true) continue
            for (x in ((b[0] - all[0]) / cell).toInt()..((b[2] - all[0]) / cell).toInt()) for (y in ((b[1] - all[1]) / cell).toInt()..((b[3] - all[1]) / cell).toInt()) taken.add(x.toLong() shl 32 or y.toLong())
        }
        val out = FloatArray(taken.size * 2)
        taken.forEachIndexed { i, k -> out[i * 2] = all[0] + (k shr 32) * cell; out[i * 2 + 1] = all[1] + (k and 0xFFFFFFFFL) * cell }
        return out to cell
    }

    /** Kotak bingkai untuk yang terpilih, dengan ruang di sekelilingnya; null = tidak ada yang terpilih. */
    fun roundPicked(margin: Float, title: Float): FloatArray? = pickedBounds()?.let { floatArrayOf(it[0] - margin, it[1] - margin - title, it[2] + margin, it[3] + margin) }

    private fun tiesOf(s: VectorStroke): List<Tie> {
        val a = s.anchors()
        val near = max(2f, TIE_DP * density * docPerPx())
        return shapesOnPage { it.obj!!.shape!!.straight && !it.obj.locked }.mapNotNull { (id, line) ->
            val e = ShapeLines.ends(line.obj!!.shape!!, line.quad)
            val from = FrameMath.nearest(e[0], e[1], a, near); val to = FrameMath.nearest(e[2], e[3], a, near)
            if (from < 0 && to < 0) null else Tie(id, line, from, to)
        }.let { l -> val labels = labelsOf(l.map { it.line }); l.map { t -> labels[t.line.seed]?.let { Tie(t.layer, t.line, t.start, t.end, it) } ?: t } }
    }

    /** Titik sambungan bentuk lain yang terdekat dari ([x], [y]); [ports] = semua titik bentuk itu, untuk ditampilkan. */
    private fun portAt(x: Float, y: Float, skip: Long): FloatArray? {
        val reach = PORT_REACH_DP * density * docPerPx()
        var best: FloatArray? = null; var bestD = reach * 2.5f
        for ((_, s) in shapesOnPage { it.seed != skip && it.obj!!.shape!!.joins }) {
            val b = s.box ?: continue
            if (x < b[0] - bestD || x > b[2] + bestD || y < b[1] - bestD || y > b[3] + bestD) continue
            val a = s.anchors()
            val i = FrameMath.nearest(x, y, a, bestD)
            if (i < 0) continue
            bestD = hypot(a[i * 2] - x, a[i * 2 + 1] - y)
            ports = a
            best = floatArrayOf(a[i * 2], a[i * 2 + 1])
        }
        return best?.takeIf { bestD <= reach }
    }

    /** Ujung garis dari ([ax], [ay]) yang ditarik ke ([x], [y]): menempel ke bentuk lain, atau ke kelipatan 15 derajat. */
    private fun lineEnd(ax: Float, ay: Float, x: Float, y: Float, skip: Long = 0L): FloatArray =
        portAt(x, y, skip) ?: facing(filledAt(x, y, skip), ax, ay) ?: snapped15(ax, ay, x, y)

    /** Bentuk berisi (kertas tempel, kotak berwarna) paling atas di ([x], [y]). Cukup kena di mana saja untuk menyambung ke sana. */
    private fun filledAt(x: Float, y: Float, skip: Long): VectorStroke? =
        shapesOnPage { it.seed != skip && it.obj!!.shape!!.let { s -> s.kind.closed && s.fill != 0 } && !Tables.of(it.obj) && FrameMath.inside(x, y, it.quad) }.lastOrNull()?.second

    /** Titik sambungan [s] yang menghadap ke ([x], [y]); null bila ([x], [y]) ada di [s] sendiri. */
    private fun facing(s: VectorStroke?, x: Float, y: Float): FloatArray? {
        val a = s?.anchors() ?: return null
        if (FrameMath.inside(x, y, s.quad) || FrameMath.nearest(x, y, a, max(2f, TIE_DP * density * docPerPx())) >= 0) return null
        ports = a
        return FrameMath.nearest(x, y, a, Float.MAX_VALUE).let { floatArrayOf(a[it * 2], a[it * 2 + 1]) }
    }

    private fun snapped15(ax: Float, ay: Float, x: Float, y: Float): FloatArray {
        val ang = atan2(y - ay, x - ax)
        val snap = Math.toRadians(Math.round(Math.toDegrees(ang.toDouble()) / 15.0) * 15.0).toFloat()
        if (abs(snap - ang) >= 0.05f) return floatArrayOf(x, y)
        val len = hypot(x - ax, y - ay)
        return floatArrayOf(ax + cos(snap) * len, ay + sin(snap) * len)
    }

    /** Bentuk baru dari tarikan pen sejauh ini. */
    private fun drawnShape(style: ShapeSpec, x: Float, y: Float): VectorStroke {
        ports = null
        val from = facing(lineFrom, x, y) ?: dragStart
        val ax = from[0]; val ay = from[1]
        val quad: FloatArray; val w: Float; val h: Float
        if (style.straight) {
            val e = lineEnd(ax, ay, x, y)
            w = max(1f, hypot(e[0] - ax, e[1] - ay)); h = 1f
            quad = ShapeLines.lineQuad(ax, ay, e[0], e[1])
        } else {
            var dx = x - ax; var dy = y - ay
            val side = max(abs(dx), abs(dy))
            // Hampir persegi atau lingkaran: dibuat pas.
            if (abs(abs(dx) - abs(dy)) < side * SQUARE_SNAP) { dx = if (dx < 0) -side else side; dy = if (dy < 0) -side else side }
            w = max(1f, abs(dx)); h = max(1f, abs(dy))
            quad = ObjectMath.upright(min(ax, ax + dx), min(ay, ay + dy), w, h)
        }
        return VectorStroke(ObjectCodec.holder, ObjectMath.points(quad), strokeSeed, obj = PageObject(w, h, shape = style)).let { s ->
            if (style.straight && style.elbow != null) ShapeLines.ends(style, quad).let { e -> lined(s, e[0], e[1], e[2], e[3]) } else s
        }
    }

    /** Pegangan [s] selain sudut dan tombol putarnya; yang terlalu rapat disembunyikan (NaN). */
    private fun dotsOf(s: VectorStroke): FloatArray {
        val spec = s.obj!!.shape!!; val q = s.quad
        val room = SIDE_ROOM_DP * density * docPerPx()
        if (spec.straight) return ShapeLines.ends(spec, q).also {
            val len = max(1f, hypot(it[2] - it[0], it[3] - it[1]))
            // Sedikit di luar ujungnya, supaya panahnya tidak tertutup.
            val out = END_GAP_DP * density * docPerPx() / len
            val dx = (it[2] - it[0]) * out; val dy = (it[3] - it[1]) * out
            // Garis siku tiba di ujungnya dari arah ruas terakhirnya.
            val p = if (spec.elbow.isNullOrEmpty()) null else s.shapeLines()[0]
            if (p == null) { it[0] -= dx; it[1] -= dy; it[2] += dx; it[3] += dy }
            else for ((k, near) in listOf(0 to 1, p.size / 2 - 1 to p.size / 2 - 2)) {
                val ox = p[k * 2] - p[near * 2]; val oy = p[k * 2 + 1] - p[near * 2 + 1]; val far = END_GAP_DP * density * docPerPx() / max(1e-3f, hypot(ox, oy))
                val i = if (k == 0) 0 else 2
                it[i] += ox * far; it[i + 1] += oy * far
            }
            if (len < room) { it[4] = Float.NaN; it[5] = Float.NaN }
        }
        val sides = ShapeLines.handles(q).copyOfRange(8, 16)
        val wide = ObjectMath.scaleX(q, 1f) >= room; val tall = ObjectMath.scaleY(q, 1f) >= room
        return FloatArray(8) { if (if (it / 2 % 2 == 0) wide else tall) sides[it] else Float.NaN }
    }

    /** Bagian [s] yang dipegang di ([x], [y]). [drawing] = alat Bentuk: di dalam bentuk berarti menggambar yang baru, bukan memindahkan. */
    private fun shapeGrip(s: VectorStroke, x: Float, y: Float, drawing: Boolean): Int {
        val reach = GRIP_DP * density * docPerPx()
        val straight = s.obj!!.shape!!.straight
        val dot = FrameMath.nearest(x, y, dotsOf(s), if (straight) reach else FrameMath.gripReach(x, y, s.quad, reach))
        if (straight) return if (dot >= 0) ShapeLines.LINE + dot else if (s.onShape(x, y, reach / 2)) FrameMath.INSIDE else FrameMath.NONE
        val g = FrameMath.grip(x, y, s.quad, renderer.frame?.knob, reach)
        if (g in 0..FrameMath.KNOB) return g
        if (dot >= 0) return ShapeLines.SIDES + dot
        if (Tables.of(s.obj)) ObjectMath.inside(s.quad, s.obj.width, s.obj.height, x, y)?.let { p ->
            val near = Tables.divider(s.obj, p[0], p[1], reach / 2 / ObjectMath.scaleX(s.quad, s.obj.width), reach / 2 / ObjectMath.scaleY(s.quad, s.obj.height))
            if (near != FrameMath.NONE) return near
        }
        return if (!drawing) g else if (s.onShape(x, y, reach / 2, inside = false)) FrameMath.INSIDE else FrameMath.NONE
    }

    /** Tarikan selesai: bentuknya terpasang di kertas dan tetap terpilih. */
    private fun settleShape(now: Pair<String, VectorStroke>) {
        val q = now.second.quad
        post(Command.SketchCommit(listOf(now) + tied(now.second)))
        bent = null; ports = null; ties = emptyList()
        follow(q, q)
        hold(Held(q, q, shape = now))
    }

    /** Perubahan yang diminta bila bagian [part] dari bingkai [q] ditarik dari [from] ke ([x], [y]). */
    private fun pulled(q: FloatArray, part: Int, from: FloatArray, x: Float, y: Float) = android.graphics.Matrix().apply {
        when (part) {
            FrameMath.INSIDE -> aligned(x - from[0], y - from[1]).let { setTranslate(it[0], it[1]) }
            FrameMath.KNOB -> FrameMath.center(q).let { c -> setRotate(FrameMath.turn(q, from[0], from[1], x, y), c[0], c[1]) }
            else -> {
                val o = (part + 2) % 4
                val s = FrameMath.scale(q, part, from[0], from[1], x, y, MIN_FRAME_DP * density * docPerPx(), 4f * max(docW, docH))
                setScale(s, s, q[o * 2], q[o * 2 + 1])
            }
        }
    }

    /** Pen diangkat: yang dipindah langsung terpasang dan tetap terpilih. */
    private fun settle() {
        aligner = null
        bent?.let { carrying = false; return settleShape(it) }
        carrying = false; transforming = false
        val h = held; val q = h?.quad
        if (h == null || q == null || tMatrix.isIdentity) { trail = emptyList(); post(Command.TransformCancel); dropFrame(); return showFrame() }
        val m = android.graphics.Matrix(tMatrix)
        post(Command.TransformCommit(pick = h.layerId == null, changes = listener.inkChanges(), trail = trailed(), moved = ::logMoved))
        trail = emptyList()
        val area = h.area.copyOf().also(m::mapPoints); val quad = q.copyOf().also(m::mapPoints)
        if (h.layerId == null) follow(area, quad)
        hold(Held(area, quad, h.layerId))
        dropFrame()
    }

    /** Bingkai di atas kanvas mengikuti keadaan sekarang; tombol putarnya selalu dicarikan tempat yang terlihat. */
    private fun showFrame() {
        val h = held
        val guides = aligner?.now?.lines
        renderer.frame = dragOutline?.let { SelectionFrame(it, closed = false) } ?: when {
            placing -> currentCorners().let { SelectionFrame(NO_POINTS, true, it, knobOf(it)) }
            transforming && !carrying -> currentCorners().let { SelectionFrame(NO_POINTS, true, it, if (transformDistort) null else knobOf(it)) }
            bent != null || h?.shape != null -> {
                val s = (bent ?: h!!.shape!!).second; val spec = s.obj!!.shape!!; val locked = h?.locked == true
                if (spec.straight) SelectionFrame(if (locked) s.shapeLines()[0] else NO_POINTS, false, handles = !locked, dots = if (bent != null && !carrying) null else dotsOf(s), ports = ports)
                else if (bent != null && !carrying) null
                else SelectionFrame(NO_POINTS, true, s.quad, if (locked) null else knobOf(s.quad), !locked, dotsOf(s), bare = !locked && (spec.kind == ShapeKind.RECT || spec.kind == ShapeKind.TABLE), guides = guides)
            }
            h == null -> null
            h.quad == null -> SelectionFrame(h.area, closed = true)
            else -> {
                val q = if (carrying) h.quad.copyOf().also(tMatrix::mapPoints) else h.quad
                SelectionFrame(h.area, true, q, if (h.locked) null else knobOf(q), handles = !h.locked, guides = guides)
            }
        }
        if (frameWatchers.isNotEmpty()) frameWatchers.toList().forEach { it() }
        requestRedraw()
    }

    private fun knobOf(q: FloatArray): FloatArray {
        val arm = KNOB_DP * density * docPerPx()
        // Selama diputar, tombolnya tidak boleh berpindah sisi di bawah pen.
        if (grip != FrameMath.KNOB && dragHandle != FrameMath.KNOB) {
            knobBelow = !knobShown(FrameMath.knob(q, arm, below = false)) && knobShown(FrameMath.knob(q, arm, below = true))
        }
        return FrameMath.knob(q, arm, knobBelow)
    }

    private fun knobShown(k: FloatArray): Boolean {
        val p = floatArrayOf(k[2], k[3]).also(viewMatrix::mapPoints)
        val a = area(); val m = 14f * density
        return p[0] in a.l + m..a.r - m && p[1] in a.t + m..a.b - m
    }

    private fun gripAt(x: Float, y: Float, drawing: Boolean = false): Int {
        val h = held
        if (h?.quad == null || h.locked || (selectMode != SelectMode.NEW && !drawing)) return FrameMath.NONE
        h.shape?.let { return shapeGrip(it.second, x, y, drawing) }
        if (drawing) return FrameMath.NONE
        return FrameMath.grip(x, y, h.quad, renderer.frame?.knob, GRIP_DP * density * docPerPx())
    }

    val isTransforming get() = transforming || liquifying

    /** Yang sedang digeser: foto yang baru disisipkan, atau isi kotak Pindahkan. */
    private val moving get() = if (placing) placeMatrix else tMatrix

    private fun boundsCorners(m: android.graphics.Matrix): FloatArray {
        val b = if (placing) floatArrayOf(0f, 0f, placeSize[0], placeSize[1]) else tBounds
        val c = floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3])
        m.mapPoints(c)
        return c
    }

    private fun currentCorners() = if (transformDistort && !placing) tCorners else boundsCorners(moving)

    private fun sendTransform() {
        if (placing) { post(Command.PlaceUpdate(matrixValues(placeMatrix), placeOpacity)); return showFrame() }
        if (!transforming) return
        val c = currentCorners()
        post(Command.TransformUpdate(Mesh.fromCorners(tBounds, c, if (transformDistort) 16 else 1), trailed()))
        showFrame()
    }

    // ================================================================ input

    /**
     * Bila diisi, ketukan satu jari/pen tidak menggambar melainkan dikirim sebagai koordinat dokumen
     * (dipakai untuk memutar rekaman dari tulisan). Dua jari tetap menggeser/zoom canvas.
     */
    var tapHandler: ((Float, Float) -> Unit)? = null
    /** Alat Teks: ketukan di titik dokumen ini. Selain ketukan, sentuhannya menggeser dan memperbesar halaman. */
    var textTap: ((Float, Float) -> Unit)? = null
    /** Halaman bergeser, diperbesar, atau diputar di layar; lihat [viewTransform]. */
    private val viewWatchers = LinkedHashSet<() -> Unit>()
    /** [watcher] dipanggil di thread utama tiap halaman digeser atau diperbesar; hasilnya menghentikannya. */
    fun watchView(watcher: () -> Unit): () -> Unit { viewWatchers.add(watcher); return { viewWatchers.remove(watcher) } }
    fun viewTransform() = android.graphics.Matrix(viewMatrix)

    private val frameWatchers = LinkedHashSet<() -> Unit>()
    /** Seperti [watchView], tetapi juga dipanggil saat bingkai yang terpilih berubah. */
    fun watchFrame(watcher: () -> Unit): () -> Unit { frameWatchers.add(watcher); val stop = watchView(watcher); return { frameWatchers.remove(watcher); stop() } }

    /** Letak halaman sebelum diangkat [raise], dan letak yang dituju angkatan terakhir. */
    private var raisedFrom: FloatArray? = null
    private var raisedTo: FloatArray? = null
    private var raising: ValueAnimator? = null
    /** Halaman masih di tempat yang dituju [raise] terakhir, atau sedang ke sana: belum digeser sendiri oleh pengguna. */
    private fun untouched() = raising.let { it != null && it === gliding && it.isRunning } ||
        raisedTo?.let { to -> matrixValues(viewMatrix).let { at -> at.indices.all { kotlin.math.abs(at[it] - to[it]) < 0.5f } } } == true

    /** Angkat halaman [dy] piksel supaya yang sedang diketik tidak tertutup papan ketik; [lower] mengembalikannya. */
    fun raise(dy: Float) {
        val at = matrixValues(viewMatrix)
        if (raisedFrom == null || !untouched()) raisedFrom = at
        glideView(at.copyOf().also { it[5] += dy })
    }

    fun lower() {
        val home = raisedFrom ?: return
        if (untouched()) glideView(home)
        raisedFrom = null; raisedTo = null
    }

    private fun glideView(to: FloatArray) {
        gliding?.cancel()
        raisedTo = to
        val at = matrixValues(viewMatrix)
        gliding = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (ValueAnimator.areAnimatorsEnabled()) SHIFT_MS else 0L
            addUpdateListener { val f = it.animatedValue as Float; viewMatrix.setValues(FloatArray(9) { i -> at[i] + (to[i] - at[i]) * f }); publishView() }
            raising = this
            start()
        }
    }

    // ================================================================ gulir antarhalaman

    /** Susunan halaman buku. Kanvas lukis selalu [PageFlow.SINGLE]. */
    var pageFlow = PageFlow.SINGLE
        set(v) {
            if (field == v) return
            field = v
            // Susunan lama tidak berlaku lagi; yang baru menyusul lewat [setStrip].
            around.use(null)
            if (docW > 0 && zoomRect == null) fitPage()
        }
    private val around = StripView(if (totalMemBytes < SMALL_MEMORY) SMALL_SIDE_PX else Int.MAX_VALUE, ::post)
    /** Ruang (px layar) setelah halaman terakhir, untuk tombol tambah halaman. */
    var tail = 0f
    /** Halaman tidak berganti sendiri setelah digulir, misalnya selama mengetik. */
    var stayPut = false
    private var epoch = 0
    private var viewGl = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
    /** Zoom diatur sendiri (dicubit), jadi tidak ikut dipaskan lagi. */
    private var byHand = false
    private var gestureUnit = -1
    /** Seberapa jauh halaman terakhir ditarik melewati ujungnya; 1 = dilepas sekarang berarti menambah halaman. */
    var pulled = 0f
        private set
    /** Sentuhan ini mulai saat ujung buku sudah terlihat. */
    private var fromEnd = false
    private var speed: VelocityTracker? = null
    /** Halaman yang sedang diminta lewat [Listener.onPageTurn]. */
    private var turning: String? = null
    /** [turning] terbuka di tempatnya terlihat sekarang, bukan dari awal. */
    private var turned = false
    private val waiting = ArrayList<MotionEvent>()
    private var replaying = false
    private var afterOpen: (() -> Unit)? = null
    private val giveUp = Runnable { stay() }
    private var announced = -1
    private val roller = OverScroller(view.context)
    private var rolling = false
    private var rollX = 0
    private var rollY = 0
    /** Sentuhan ini menghentikan guliran yang sedang berjalan. */
    private var halted = false

    /** Sumber gambar halaman lain: diminta dengan id halaman dan lebar px (0 = yang tercepat saja), dijawab lewat [putPageImage]. */
    fun pageImages(source: ((id: String, width: Int) -> Unit)?) { around.source = source }
    fun putPageImage(id: String, bitmap: Bitmap) { around.put(id, bitmap); if (strip() != null) settleSoon(turn = false) }
    /** Isi halaman [id] berubah di penyimpanan. */
    fun stalePage(id: String) { around.stale(id); if (strip() != null) settleSoon(turn = false) }

    val openPage: String? get() = around.openId

    fun setStrip(s: PageStrip?) {
        val first = around.strip == null
        around.use(s?.takeIf { it.flow == pageFlow })
        if (docW == 0 || strip() == null) return
        if (first && !moved()) fitPage() else { publishView(); settleSoon(turn = false) }
    }

    /** Susunan halaman yang sedang berlaku; null = hanya halaman ini (kanvas lukis, jendela zoom, tampilan dicerminkan). */
    private fun strip(): PageStrip? {
        if (pageFlow == PageFlow.SINGLE || zoomRect != null || around.open < 0) return null
        val v = matrixValues(viewMatrix)
        return if (v[0] > 0f && v[1] == 0f && v[3] == 0f) around.strip else null
    }

    private fun here(): Placement? = matrixValues(viewMatrix).let { Placement(it[0], it[2], it[5]) }

    private fun rectAt(p: Placement, l: Float, t: Float, r: Float, b: Float) = floatArrayOf((l - p.x) / p.scale, (t - p.y) / p.scale, (r - p.x) / p.scale, (b - p.y) / p.scale)
    /** Bagian dokumen di area kerja, dan di seluruh kanvas (di belakang bar melayang juga). */
    private fun inView(p: Placement = here()!!) = area().let { rectAt(p, it.l, it.t, it.r, it.b) }
    private fun screenRect() = rectAt(here()!!, 0f, 0f, view.width.toFloat(), view.height.toFloat())

    /** Letak [p] setelah dirapikan: halaman di tengah, dan buku tidak lepas dari ujung layar. */
    private fun tidy(p: Placement): Placement {
        val s = around.strip
        if (s == null || around.open < 0 || pageFlow == PageFlow.SINGLE) return p
        val a = area(); val m = STRIP_EDGE_DP * density; val k = p.scale
        val all = s.bounds(around.open)
        val own = s.unitBox(s.center(inView(p), around.open), around.open)
        return if (pageFlow.vertical) Placement(k, p.x + PageStrip.rest(own[0] * k + p.x, own[2] * k + p.x, a.l, a.r, m), p.y + PageStrip.rest(all[1] * k + p.y, all[3] * k + p.y + tail, a.t, a.b, m))
        else {
            // Di tepi buku, halaman pertama dan terakhir tetap bisa berada di tengah layar.
            val first = s.unitBox(0, around.open); val last = s.unitBox(s.pages.lastIndex, around.open)
            val sideL = ((a.w - (first[2] - first[0]) * k) / 2f).coerceAtLeast(m); val sideR = ((a.w - (last[2] - last[0]) * k) / 2f).coerceAtLeast(m)
            val l = all[0] * k + p.x; val r = all[2] * k + p.x
            val dx = if (l > a.l + sideL) a.l + sideL - l else if (r < a.r - sideR) a.r - sideR - r else 0f
            Placement(k, p.x + dx, p.y + PageStrip.rest(own[1] * k + p.y, own[3] * k + p.y, a.t, a.b, m))
        }
    }

    /** Letak halaman [i] dengan zoom [scale]; null = zoom awal untuk halaman itu. */
    private fun spot(i: Int, scale: Float? = null): Placement? {
        val s = around.strip ?: return null
        val a = area()
        if (!a.usable) return null
        val b = if (pageFlow.vertical) s.box(i, around.open) else s.unitBox(i, around.open)
        val w = b[2] - b[0]; val h = b[3] - b[1]
        val k = scale ?: if (pageFlow.vertical) columnWidth(a) / w else PageFit.whole(w, h, a, 16f * density)?.scale ?: return null
        val x = (a.l + a.r) / 2f - (b[0] + b[2]) / 2f * k
        val y = if (h * k <= a.h - 2 * STRIP_EDGE_DP * density && !pageFlow.vertical) (a.t + a.b) / 2f - (b[1] + b[3]) / 2f * k else a.t + STRIP_EDGE_DP * density - b[1] * k
        return tidy(Placement(k, x, y))
    }

    /** Meluncur ke halaman [i] bila letaknya dekat, lalu membukanya. False = pemanggil membukanya sendiri. */
    fun glideTo(i: Int): Boolean {
        val s = strip() ?: return false
        if (i !in s.pages.indices || i == around.open || abs(i - around.open) > 2 || turning != null || mode != Mode.IDLE || held != null || isTransforming) return false
        place(spot(i, if (byHand) currentScale() else null), smooth = true, fitted = !byHand) { turnTo(i) }
        return true
    }

    private fun dragStrip(dx: Float, dy: Float, factor: Float) {
        if (factor != 1f) {
            byHand = true
            val s = currentScale()
            val f = (s * factor).coerceIn((whole()?.scale ?: MIN_SCALE) * 0.5f, MAX_SCALE) / s
            viewMatrix.postScale(f, f, gx, gy)
        }
        val p = here()!!
        val t = tidy(p)
        // Melewati ujung buku terasa berat, supaya jelas halamannya sudah habis.
        fun drag(d: Float, back: Float) = when {
            back == 0f -> d
            d * back < 0f || abs(d) * RUBBER <= abs(back) -> d * RUBBER
            // Kembali melewati ujungnya: sisanya mengikuti jari lagi.
            else -> back + d - back / RUBBER
        }
        val moved = if (pageFlow.vertical) Placement(p.scale, p.x + dx, p.y + drag(dy, t.y - p.y)) else Placement(p.scale, p.x + drag(dx, t.x - p.x), p.y + dy)
        val neat = tidy(moved)
        val to = if (pageFlow.vertical) moved.copy(x = neat.x) else moved.copy(y = neat.y)
        val past = if (pageFlow.vertical) neat.y - to.y else neat.x - to.x
        pulled = if (tail > 0f && fromEnd) (past / (PULL_DP * density)).coerceIn(0f, 1f) else 0f
        viewMatrix.setValues(floatArrayOf(to.scale, 0f, to.x, 0f, to.scale, to.y, 0f, 0f, 1f))
        publishView()
    }

    /** Jari diangkat setelah menggulir dengan kecepatan [vx],[vy] px per detik. */
    private fun release(vx: Float, vy: Float) {
        val s = strip() ?: return
        val p = here()!!; val t = tidy(p)
        val over = if (pageFlow.vertical) t.y - p.y else t.x - p.x
        val ready = pulled >= 1f
        pulled = 0f
        // Ditarik lalu dilepas pelan, bukan ikut terdorong saat menggulir cepat sampai ujung buku.
        if (ready && abs(if (pageFlow.vertical) vy else vx) < PULL_MAX_SPEED_DP * density) listener.onPulledPastEnd()
        val a = area()
        val now = s.unitBox(s.center(inView(), around.open), around.open)
        val paged = !pageFlow.vertical && (now[2] - now[0]) * p.scale <= a.w && (now[3] - now[1]) * p.scale <= a.h
        if (paged) {
            val unit = s.unit(s.center(inView(), around.open))
            val go = when {
                gestureUnit < 0 || abs(vx) < SWIPE_DP * density -> unit.first
                vx < 0 -> min(s.unit(gestureUnit).last + 1, s.pages.lastIndex)
                else -> max(gestureUnit - 1, 0)
            }
            place(spot(go, p.scale), smooth = true, fitted = false)
            return
        }
        if (abs(over) > 0.5f || t.x != p.x && t.y != p.y) { place(t, smooth = true, fitted = false); return }
        if (hypot(vx, vy) < MIN_FLING_DP * density) { settleSoon(); return }
        roller.fling(0, 0, vx.toInt(), vy.toInt(), -FAR, FAR, -FAR, FAR)
        rollX = 0; rollY = 0; rolling = true
        view.postOnAnimation(roll)
    }

    private val roll = object : Runnable {
        override fun run() {
            if (!rolling) return
            if (strip() == null || !roller.computeScrollOffset()) { rolling = false; settleSoon(); return }
            val dx = roller.currX - rollX; val dy = roller.currY - rollY
            rollX = roller.currX; rollY = roller.currY
            val p = here()!!
            val to = Placement(p.scale, p.x + dx, p.y + dy)
            val t = tidy(to)
            viewMatrix.setValues(floatArrayOf(t.scale, 0f, t.x, 0f, t.scale, t.y, 0f, 0f, 1f))
            if (if (pageFlow.vertical) t.y != to.y else t.x != to.x) { rolling = false; roller.forceFinished(true); publishView(); settleSoon(); return }
            publishView()
            view.postOnAnimation(this)
        }
    }

    /** Hentikan luncuran dan guliran di tempatnya. True = memang ada yang sedang bergerak. */
    private fun halt(): Boolean {
        val moving = rolling || gliding?.isRunning == true && strip() != null
        if (rolling) { rolling = false; roller.forceFinished(true) }
        gliding?.cancel()
        gliding = null
        main.removeCallbacks(settle)
        return moving
    }

    /** Halaman ini akan ditinggalkan: goresan baru ditahan sampai halaman tujuannya terbuka, lihat [stay]. */
    fun leaving(id: String) { turning = turning ?: id; main.removeCallbacks(giveUp); main.postDelayed(giveUp, TURN_MS) }

    private var mayTurn = false
    private val settle = Runnable { settled() }
    /** Setelah halaman diam: siapkan gambar tajam di sekitarnya, dan [turn] = buka halaman yang sekarang di tengah layar. */
    private fun settleSoon(turn: Boolean = true) {
        if (turn) mayTurn = true
        main.removeCallbacks(settle)
        main.postDelayed(settle, SETTLE_MS)
    }

    private fun settled() {
        val s = strip()
        if (s == null || rolling || gliding?.isRunning == true || mode == Mode.GESTURE) return
        val turn = mayTurn
        mayTurn = false
        announce(-1)
        around.ask(screenRect(), currentScale(), calm = true)
        if (!turn || stayPut || held != null || transforming || placing || mode != Mode.IDLE || turning != null) return
        val c = s.center(inView(), around.open)
        if (c != around.open) turnTo(c)
    }

    private fun announce(i: Int) { if (i != announced) { announced = i; listener.onPageSeen(i) } }

    private fun turnTo(i: Int) {
        val id = around.strip?.pages?.getOrNull(i)?.id ?: return
        if (turning == id || i == around.open) return
        turning = id; turned = true
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, TURN_MS)
        listener.onPageTurn(id)
    }

    /** Buka halaman lain yang disentuh di titik layar ini. False = itu halaman terbuka, atau bukan halaman. */
    private fun turnUnder(x: Float, y: Float): Boolean {
        val i = pageUnder(x, y)
        if (i < 0 || i == around.open) return false
        turnTo(i)
        return true
    }

    private fun pageUnder(x: Float, y: Float): Int {
        val s = strip() ?: return -1
        val d = toDoc(x, y)
        return s.at(d[0], d[1], around.open)
    }

    /** Pena mendarat di halaman yang belum terbuka: goresannya ditahan dulu. */
    private fun waits(e: MotionEvent, idx: Int): Boolean {
        if (replaying || tool == Tool.LASER || strip() == null && turning == null) return false
        val i = pageUnder(e.getX(idx), e.getY(idx))
        if (turning == null && waiting.isEmpty()) { if (i < 0 || i == around.open) return false; turnTo(i) }
        return true
    }

    /** Dipanggil setelah halaman baru terbuka dan layernya dipilih: goresan yang ditahan ditulis sekarang. */
    fun pageReady() = post(Command.Mark { main.post(::catchUp) })

    private fun catchUp() {
        if (turning != null) return
        afterOpen?.let { afterOpen = null; it() }
        if (waiting.isEmpty()) { settleSoon(turn = false); return }
        val queue = waiting.toList()
        waiting.clear()
        if (mode == Mode.WAIT) mode = Mode.IDLE
        for ((n, e) in queue.withIndex()) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                val i = pageUnder(e.getX(e.actionIndex), e.getY(e.actionIndex))
                if (i >= 0 && i != around.open) {
                    // Goresan berikutnya untuk halaman lain lagi.
                    val rest = queue.subList(n, queue.size)
                    waiting.addAll(rest)
                    if (rest.none { it.actionMasked == MotionEvent.ACTION_UP || it.actionMasked == MotionEvent.ACTION_CANCEL }) mode = Mode.WAIT
                    turnTo(i)
                    return
                }
            }
            replaying = true
            try { onTouchEvent(e) } finally { replaying = false; e.recycle() }
        }
    }

    private fun dropLastWaiting() {
        val from = waiting.indexOfLast { it.actionMasked == MotionEvent.ACTION_DOWN || it.actionMasked == MotionEvent.ACTION_POINTER_DOWN }
        if (from >= 0) while (waiting.size > from) waiting.removeAt(waiting.lastIndex).recycle()
    }

    /** Halaman yang diminta tidak jadi dibuka (gagal menyimpan atau memuat). */
    fun stay() {
        turning = null
        main.removeCallbacks(giveUp)
        afterOpen = null
        waiting.forEach { it.recycle() }
        waiting.clear()
        if (mode == Mode.WAIT) mode = Mode.BLOCKED
    }

    /** Titik layar di bawah (atau di samping) halaman terakhir, tempat tombol tambah halaman; null = tidak terlihat. */
    fun stripEnd(): FloatArray? {
        val s = strip() ?: return null
        val p = here()!!
        val b = s.box(s.pages.lastIndex, around.open)
        val x = if (pageFlow.vertical) (b[0] + b[2]) / 2f * p.scale + p.x else b[2] * p.scale + p.x + tail / 2f
        val y = if (pageFlow.vertical) b[3] * p.scale + p.y + tail / 2f else (b[1] + b[3]) / 2f * p.scale + p.y
        return if (x < 0f || y < 0f || x > view.width || y > view.height) null else floatArrayOf(x, y)
    }

    private var tapX = 0f
    private var tapY = 0f
    private var tapValid = false
    private var tapAt = 0L

    private fun handleTap(e: MotionEvent, h: (Float, Float) -> Unit) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tapX = e.x; tapY = e.y; tapValid = true }
            MotionEvent.ACTION_MOVE -> if (hypot(e.x - tapX, e.y - tapY) > 24f * view.resources.displayMetrics.density) tapValid = false
            MotionEvent.ACTION_UP -> if (tapValid) {
                val x = e.x; val y = e.y
                if (turnUnder(x, y)) afterOpen = { tapHandler?.let { go -> toDoc(x, y).let { d -> go(d[0], d[1]) } } }
                else toDoc(x, y).let { d -> h(d[0], d[1]) }
            }
        }
    }

    /** Zoom tulis: selama diisi, bagian halaman [kiri, atas, kanan, bawah] ini selalu memenuhi bidang kerja. */
    var zoomRect: FloatArray? = null
        set(v) {
            val was = field
            field = v
            if (v != null) { showDocRect(v); return }
            if (was == null || pageFlow != PageFlow.DOWN) { fitPage(); return }
            byHand = false
            // Bidang kerjanya baru kembali luas sesaat setelah ini, jadi barisnya diletakkan lagi di sana.
            writtenRow = (was[1] + was[3]) / 2f
            view.postDelayed({ writtenRow = null }, 400)
            showWrittenRow()
        }

    private var writtenRow: Float? = null

    /** Halaman kembali ke ukuran biasa dengan baris yang tadi ditulis di sepertiga atas layar. False = tidak ada baris itu. */
    private fun showWrittenRow(): Boolean {
        val usual = writtenRow?.let { column(0f) } ?: return false
        val top = writtenRow!! - area().h / usual.scale / 3f
        place(tidy(if (top <= 0f) usual else column(top) ?: usual), smooth = false, fitted = false)
        return true
    }

    /** Halaman yang tampil di atas bidang zoom tulis. */
    var lens: Lens? = null
        set(v) { field = v; if (state.value.ready) publishView() }

    /** Bagian halaman terbuka yang sedang terlihat di bidang kerja; null saat tampilannya diputar atau dicerminkan. */
    fun visiblePage(): FloatArray? = matrixValues(viewMatrix).let { v -> if (docW > 0 && v[0] > 0f && v[1] == 0f && v[3] == 0f) inView() else null }

    /** Pena sedang menggores. */
    val penDown get() = mode == Mode.DRAW

    /** Bagian halaman terbuka yang terlihat ([seen]) dan yang sebaiknya digambar ulang ([box]), dalam piksel halaman, pada [scale]. */
    class PaperView(internal val epoch: Int, val seen: FloatArray, val box: FloatArray, val scale: Float, /** Ukuran [box] di layar (px). */ val width: Int, val height: Int)

    /** Pola papan tulis halaman yang sedang terbuka; null = pakai gambar kertasnya. */
    fun putSheet(look: SheetLook?) { renderer.sheet = look?.let { epoch to it }; requestRedraw() }

    /** Null kalau tidak ada bagian halaman yang terlihat, atau halamannya papan tulis: lihat [putSheet]. */
    fun paperView(): PaperView? {
        if (free || docW == 0 || !state.value.ready || view.width == 0) return null
        // Selama zoom tulis, di luar bidang kerjanya ada halaman pengingat dan bilahnya.
        val a = if (zoomRect != null) area() else PageFit.Area(0f, 0f, view.width.toFloat(), view.height.toFloat())
        val c = floatArrayOf(a.l, a.t, a.r, a.t, a.r, a.b, a.l, a.b)
        inverse.mapPoints(c)
        val seen = floatArrayOf(
            minOf(c[0], c[2], min(c[4], c[6])).coerceAtLeast(0f), minOf(c[1], c[3], min(c[5], c[7])).coerceAtLeast(0f),
            maxOf(c[0], c[2], max(c[4], c[6])).coerceAtMost(docW.toFloat()), maxOf(c[1], c[3], max(c[5], c[7])).coerceAtMost(docH.toFloat()),
        )
        if (seen[2] - seen[0] < 1f || seen[3] - seen[1] < 1f) return null
        val s = currentScale()
        val box = SharpZoom.spread(seen, docW.toFloat(), docH.toFloat(), s, view.width * paperSpare * view.height, PAPER_MAX_SIDE)
        val w = ((box[2] - box[0]) * s).roundToInt().coerceAtLeast(1); val h = ((box[3] - box[1]) * s).roundToInt().coerceAtLeast(1)
        box[2] = box[0] + w / s; box[3] = box[1] + h / s
        return PaperView(epoch, seen, box, s, w, h)
    }

    /**
     * Pasang kertas yang digambar ulang untuk [at], dipakai mulai dari zoom [from]; [bitmap] null = kembali ke gambar biasa.
     * [paper] = [DocState.paper] yang digambar; kalau kertasnya sudah diganti lagi, gambar ini diabaikan.
     */
    fun putPaper(at: PaperView, paper: Int, bitmap: Bitmap?, from: Float = 0f) = post(Command.SharpPaper(at.epoch, paper, at.box, at.scale, from, bitmap))

    /** Bagian halaman [r] memenuhi bidang kerja. */
    private fun showDocRect(r: FloatArray) {
        val a = area()
        val w = r[2] - r[0]; val h = r[3] - r[1]
        if (!a.usable || w <= 0f || h <= 0f) return
        val s = min(a.w / w, a.h / h)
        viewMatrix.setScale(s, s)
        viewMatrix.postTranslate(a.l + (a.w - w * s) / 2f - r[0] * s, a.t + (a.h - h * s) / 2f - r[1] * s)
        publishView()
    }

    fun onTouchEvent(e: MotionEvent): Boolean {
        if (!state.value.ready) return true
        tapHandler?.let { h ->
            if (mode == Mode.IDLE && e.pointerCount == 1 && !placing && !isTransforming) { handleTap(e, h); return true }
        }
        if (placing || transforming && !carrying) return handleTransform(e)
        if (guideEdit && (symmetry != null || perspective != null)) return handleGuideEdit(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(e)
            MotionEvent.ACTION_MOVE -> onPointerMove(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onPointerUp(e)
            MotionEvent.ACTION_CANCEL -> onStreamCanceled(e)
        }
        return true
    }

    private fun isPen(tool: Int) = tool == MotionEvent.TOOL_TYPE_STYLUS ||
        tool == MotionEvent.TOOL_TYPE_ERASER || tool == MotionEvent.TOOL_TYPE_MOUSE

    private fun keyOf(e: MotionEvent, i: Int) = TouchArbiter.key(e.deviceId, e.getPointerId(i))

    /** Pointer ini yang sedang menulis atau menyeret. */
    private fun mine(e: MotionEvent, i: Int) = drawPointer != INVALID && e.deviceId == drawDevice && e.getPointerId(i) == drawPointer

    private fun register(e: MotionEvent, i: Int): TouchArbiter.Role {
        val type = e.getToolType(i)
        if ((type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) && !penSeen) { penSeen = true; listener.onPenUsed() }
        return touches.down(keyOf(e, i), isPen(type), e.getX(i), e.getY(i), e.getTouchMajor(i) / touches.pxPerMm, e.eventTime)
    }

    private fun onPointerDown(e: MotionEvent) {
        val idx = e.actionIndex
        if (e.actionMasked == MotionEvent.ACTION_DOWN) touches.drop { TouchArbiter.deviceOf(it) == e.deviceId }
        val stopped = halt()
        if (e.actionMasked == MotionEvent.ACTION_DOWN) halted = stopped
        touches.navigateOnly = tapHandler != null || (readOnly && tool != Tool.LASER) || tool == Tool.HAND || tool == Tool.TEXT
        // Ketukan undo yang menunggu: pen yang mendarat berarti itu telapak; jari lain berarti ketukan berikutnya.
        settleTap(run = !isPen(e.getToolType(idx)))
        // Sentuhan yang mulai saat alat lain memegang kendali (menaruh gambar, putar rekaman) belum dikenal.
        for (i in 0 until e.pointerCount) if (i != idx && touches.contact(keyOf(e, i)) == null) register(e, i)
        when (register(e, idx)) {
            TouchArbiter.Role.DRAW -> {
                when (mode) {
                    Mode.DRAW -> cancelStroke()
                    Mode.DRAG -> cancelDrag()
                    Mode.GESTURE -> abortGesture(e.eventTime)
                    else -> Unit
                }
                drawPointer = e.getPointerId(idx)
                drawDevice = e.deviceId
                drawToolType = e.getToolType(idx)
                if (waits(e, idx)) {
                    mode = Mode.WAIT
                    waiting.add(MotionEvent.obtain(e))
                    if (isPen(drawToolType) && drawToolType != MotionEvent.TOOL_TYPE_MOUSE) PenRouter.claim(view, this, e.deviceId, drawPointer)
                    return
                }
                toolDown(e, idx)
                if (!replaying && drawToolType != MotionEvent.TOOL_TYPE_FINGER && drawToolType != MotionEvent.TOOL_TYPE_MOUSE &&
                    (mode == Mode.DRAW || mode == Mode.DRAG || mode == Mode.SAMPLE || mode == Mode.LASER)) PenRouter.claim(view, this, e.deviceId, drawPointer)
            }
            TouchArbiter.Role.NAVIGATE -> {
                if (waiting.isNotEmpty() && !replaying || carriesByFinger(e, idx)) return
                if (mode == Mode.DRAW) cancelStroke()
                if (mode == Mode.DRAG) cancelDrag()
                if (mode == Mode.GESTURE) { gestureContacts.add(touches.contact(keyOf(e, idx))!!); main.removeCallbacks(longPress); resetGestureBaseline(e) }
                else startGesture(e)
            }
            TouchArbiter.Role.IGNORED -> Unit
        }
    }

    /** Satu jari di atas bingkai yang terpilih menggesernya, bukan menggeser halaman. Jari kedua mengubahnya jadi cubitan biasa. */
    private fun carriesByFinger(e: MotionEvent, idx: Int): Boolean {
        val c = touches.contact(keyOf(e, idx)) ?: return false
        if (c.pen || c.guarded || mode != Mode.IDLE || (tool != Tool.SELECT && tool != Tool.TRANSFORM) || touches.navigators.size != 1) return false
        val d = toDoc(e.getX(idx), e.getY(idx))
        if (gripAt(d[0], d[1]) == FrameMath.NONE) return false
        drawPointer = e.getPointerId(idx)
        drawDevice = e.deviceId
        drawToolType = e.getToolType(idx)
        tapX = e.getX(idx); tapY = e.getY(idx); tapAt = e.eventTime
        startDrag(e, idx, tool)
        return true
    }

    private fun onPointerMove(e: MotionEvent) {
        for (i in 0 until e.pointerCount) touches.move(keyOf(e, i), e.getX(i), e.getY(i), e.eventTime)
        when (mode) {
            Mode.DRAW -> if (e.deviceId == drawDevice) moveDraw(e)
            Mode.DRAG -> if (e.deviceId == drawDevice) moveDrag(e)
            Mode.GESTURE -> moveGesture(e)
            Mode.WAIT -> if (e.deviceId == drawDevice) waiting.add(MotionEvent.obtain(e))
            Mode.SAMPLE -> (0 until e.pointerCount).firstOrNull { mine(e, it) }?.let { sampleAtView(e.getX(it), e.getY(it)) }
            Mode.LASER -> (0 until e.pointerCount).firstOrNull { mine(e, it) }?.let { i ->
                for (h in 0 until e.historySize) listener.onLaser(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                listener.onLaser(e.getX(i), e.getY(i))
            }
            else -> Unit
        }
    }

    private fun onPointerUp(e: MotionEvent) {
        val idx = e.actionIndex
        val key = keyOf(e, idx)
        val mine = mine(e, idx)
        val canceled = isCanceled(e)
        when (mode) {
            Mode.DRAW -> if (mine) {
                if (canceled || fingerTapped(e, idx) || loopTapped(e, idx)) cancelStroke() else endStroke(e, idx)
                mode = Mode.IDLE
            }
            Mode.DRAG -> if (mine) {
                if (canceled || fingerTapped(e, idx)) cancelDrag() else endDrag()
                mode = Mode.IDLE
            }
            Mode.GESTURE -> if (touches.roleOf(key) == TouchArbiter.Role.NAVIGATE) {
                if (canceled) { abortGesture(e.eventTime); mode = Mode.IDLE }
                else if (touches.navigators.size > 1) resetGestureBaseline(e, excludeIndex = idx)
                else { endGesture(e.eventTime); mode = Mode.IDLE }
            }
            Mode.SAMPLE -> if (mine) {
                if (tool == Tool.EYEDROPPER) { tool = Tool.BRUSH; listener.onToolChanged(Tool.BRUSH) }
                mode = Mode.IDLE
                drawPointer = INVALID
            }
            Mode.WAIT -> if (mine) { waiting.add(MotionEvent.obtain(e)); mode = Mode.IDLE }
            Mode.LASER, Mode.BLOCKED -> if (mine || e.actionMasked == MotionEvent.ACTION_UP) mode = Mode.IDLE
            Mode.IDLE -> Unit
        }
        touches.up(key, e.eventTime)
        if (e.actionMasked == MotionEvent.ACTION_UP) touches.drop { TouchArbiter.deviceOf(it) == e.deviceId }
    }

    /**
     * Sistem mengambil alih sentuhan (telapak terdeteksi, gestur sistem). Goresan dari perangkat masukan lain tidak ikut batal.
     * Pembatalan yang diteruskan Compose tidak menyebut perangkatnya (0); goresan pen tidak menerimanya, lihat [PenRouter].
     */
    private fun onStreamCanceled(e: MotionEvent) {
        val mine = e.deviceId == drawDevice || e.deviceId == 0
        when (mode) {
            Mode.DRAW -> if (mine) { cancelStroke(); mode = Mode.IDLE }
            Mode.DRAG -> if (mine) { cancelDrag(); mode = Mode.IDLE }
            Mode.GESTURE -> { abortGesture(e.eventTime); mode = Mode.IDLE }
            Mode.WAIT -> if (mine) { dropLastWaiting(); mode = Mode.IDLE }
            else -> mode = Mode.IDLE
        }
        touches.drop { mode == Mode.IDLE || TouchArbiter.deviceOf(it) == e.deviceId }
    }

    /** Pen menyentuh sesuatu di luar kanvas (tombol, panel): telapaknya tetap dicurigai, dan ketukan undo yang menunggu batal. */
    fun onPenElsewhere(x: Float, y: Float, now: Long) {
        settleTap(run = false)
        touches.hover(x, y, now, inside = false)
    }

    private var hoverShown = 0L

    /** Pen melayang di atas kanvas; sentuhan jari di dekatnya mulai dicurigai sebagai telapak. */
    fun onHover(x: Float, y: Float, now: Long, inside: Boolean, eraserTip: Boolean) {
        touches.hover(x, y, now, inside)
        if (mode != Mode.IDLE || !state.value.ready) return
        if (inside && tool == Tool.LASER) { listener.onLaser(x, y); return }
        val b = when {
            !inside || !hoverCursor || readOnly || tapHandler != null || placing || transforming -> null
            eraserTip || tool == Tool.ERASER -> eraser
            tool == Tool.BRUSH -> brush
            else -> null
        }
        if (b == null) { if (eraseRing.isNotEmpty()) { setEraseRing(null); requestRedraw() }; return }
        if (now - hoverShown < HOVER_FRAME_MS) return
        hoverShown = now
        val d = toDoc(x, y)
        setEraseRing(floatArrayOf(d[0], d[1]), max(b.size * farScale() * 0.5f, 3f * docPerPx()))
        requestRedraw()
    }

    /** Jari yang menggambar mengetuk selotip, tautan, atau komentar: itu ketukan, bukan titik tinta. */
    private fun fingerTapped(e: MotionEvent, idx: Int): Boolean {
        if (drawToolType != MotionEvent.TOOL_TYPE_FINGER || e.eventTime - tapAt > TAP_MS) return false
        val x = e.getX(idx); val y = e.getY(idx)
        if (hypot(x - tapX, y - tapY) > SLOP) return false
        val d = toDoc(x, y)
        return fingerTapHandler?.invoke(d[0], d[1]) == true
    }

    /** Pen mengetuk di dalam lingkaran yang baru digambar: itu memilih isinya, bukan titik tinta. */
    private fun loopTapped(e: MotionEvent, idx: Int): Boolean {
        val loop = pendingLoop ?: return false
        pendingLoop = null
        if (strokeTool != Tool.BRUSH || e.eventTime - tapAt > TAP_MS || hypot(e.getX(idx) - tapX, e.getY(idx) - tapY) > SLOP) return false
        return selectLoop(loop, tapX, tapY)
    }

    private fun selectLoop(loop: Loop, viewX: Float, viewY: Float): Boolean {
        val d = toDoc(viewX, viewY)
        if (SystemClock.uptimeMillis() - loop.at > LOOP_MS || !PenGestures.contains(loop.poly, d[0], d[1])) return false
        strokeLog.removeAll { it.seed == loop.key.seed && it.layerId == loop.layerId }
        post(Command.VectorTakeBack(loop.layerId, loop.key, listener.inkChanges()))
        select(loop.poly)
        listener.onLoopSelected()
        return true
    }

    /** IN-02: Android menandai sentuhan telapak yang dibatalkan dengan FLAG_CANCELED. */
    private fun isCanceled(e: MotionEvent) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (e.flags and MotionEvent.FLAG_CANCELED) != 0

    /** Tombol pena yang ditahan lewat tombol keyboard (sebagian pena Bluetooth); 0 = tidak ada. */
    private var heldKey = 0
    /** Tugas sekali tekan sudah dijalankan untuk tekanan tombol yang sedang berlangsung. */
    private var buttonSpent = false

    private fun buttonAction(which: Int) = when (which) { 1 -> penButton; 2 -> penButton2; else -> PenButtonAction.NONE }

    /** IN-07: tombol samping pena yang sedang ditekan: 1 = dekat ujung, 2 = di belakangnya, 0 = tidak ada. */
    private fun heldButton(e: MotionEvent) = when {
        !isPen(drawToolType) -> 0
        e.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0 -> 2
        e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY) != 0 -> 1
        else -> heldKey
    }

    /** Tombol pena [which] ditekan atau dilepas, saat melayang maupun menempel. True = ada tugasnya. */
    fun onPenButton(which: Int, down: Boolean, asKey: Boolean): Boolean {
        val a = buttonAction(which)
        if (asKey) heldKey = if (down) which else 0
        if (!down) { buttonSpent = false; return a != PenButtonAction.NONE }
        if (a == PenButtonAction.NONE || readOnly) return false
        // Tombol yang tertekan di tengah goresan tidak boleh merusak goresannya.
        if (!a.hold && !buttonSpent && mode != Mode.DRAW && mode != Mode.DRAG) runButton(a)
        return true
    }

    private fun runButton(a: PenButtonAction) {
        buttonSpent = true
        when (a) {
            PenButtonAction.UNDO -> undo()
            PenButtonAction.REDO -> redo()
            else -> listener.onPenAction(a)
        }
    }

    private fun toolDown(e: MotionEvent, idx: Int) {
        tapX = e.getX(idx); tapY = e.getY(idx); tapAt = e.eventTime
        if (eraseRing.isNotEmpty()) setEraseRing(null)
        var t = tool
        selectByButton = false
        when (val a = buttonAction(heldButton(e))) {
            PenButtonAction.NONE -> Unit
            PenButtonAction.EYEDROPPER -> t = Tool.EYEDROPPER
            PenButtonAction.ERASER -> t = Tool.ERASER
            PenButtonAction.SELECT -> {
                t = Tool.SELECT
                selectShape = SelectShape.LASSO; selectMode = SelectMode.NEW
                selectByButton = true
            }
            // Pena yang tidak melaporkan tombolnya saat melayang: tugasnya dijalankan saat menyentuh.
            else -> { if (!buttonSpent) runButton(a); mode = Mode.BLOCKED; return }
        }
        if (drawToolType == MotionEvent.TOOL_TYPE_ERASER) t = Tool.ERASER
        when (t) {
            Tool.EYEDROPPER -> { mode = Mode.SAMPLE; sampleAtView(e.getX(idx), e.getY(idx)) }
            Tool.BRUSH, Tool.ERASER, Tool.SMUDGE, Tool.BLUR -> if (t == Tool.BRUSH && straightStroke) {
                if (held != null) deselect()
                startDrag(e, idx, Tool.SHAPE, asLine = true)
            } else startStroke(e, idx, t)
            Tool.LASER -> { mode = Mode.LASER; listener.onLaser(tapX, tapY) }
            else -> startDrag(e, idx, t)
        }
    }

    // ---------------------------------------------------------------- menggambar

    private fun pressureOf(raw: Float) = if (fixedPressure) PressureSense.FIXED else pressureProfile.map(raw)

    private fun senseOf(e: MotionEvent) = senses.getOrPut(e.deviceId) {
        val d = e.device
        val none = d != null && (d.getMotionRange(MotionEvent.AXIS_PRESSURE, e.source) == null || d.descriptor in fixedPens)
        PressureSense(known = if (none) false else null)
    }

    /** Pantau tekanan mentah pena; kesimpulannya berlaku mulai goresan berikutnya, supaya tebalnya tidak berubah di tengah. */
    private fun watchPressure(e: MotionEvent, idx: Int) {
        if (drawToolType == MotionEvent.TOOL_TYPE_FINGER) return
        val sense = senseOf(e)
        if (sense.observe(e.getPressure(idx))) e.device?.let { listener.onPressureKnown(it.descriptor, sense.live) }
    }

    /** Titik goresan ini disaring [inkFilter]: hanya untuk menulis dan menggambar, dan bukan bersama stabilizer melukis. */
    private val filtered get() = strokeTool == Tool.BRUSH && stabilizer.mode == StabilizerMode.OFF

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
        if (layer.type == LayerType.OBJECT && !maskEdit) { listener.onMessage(tr("Layer ini berisi foto atau teks. Pilih layer lain untuk menggambar.")); return false }
        if (!allowVector && layer.type == LayerType.VECTOR) { listener.onMessage(tr("Alat ini tidak bisa dipakai di layer vektor")); return false }
        return true
    }

    /** Layer yang disapu penghapus; kosong bila tidak ada yang boleh dihapus (pesannya sudah ditampilkan). */
    private fun eraseTargets(): List<LayerInfo> {
        val named = state.value.layers.filter { it.name in eraseNames && it.type != LayerType.ADJUST && it.type != LayerType.OBJECT }
        if (named.isEmpty()) return listOfNotNull(state.value.activeLayer?.takeIf { checkLayer(it) })
        return named.filter { it.visible && !it.locked }.ifEmpty { checkLayer(named.first()); emptyList() }
    }

    /**
     * Di buku catatan: nama layer untuk pena yang sedang dipakai. Tulisan selalu masuk ke sana, juga saat layer foto yang
     * sedang aktif. Null = selalu layer aktif.
     */
    var inkLayer: String? = null

    private fun targetLayer(t: Tool): LayerInfo? {
        val active = state.value.activeLayer
        val name = inkLayer ?: return active
        if (t != Tool.BRUSH && t != Tool.SHAPE || active?.name == name) return active
        return state.value.layers.firstOrNull { it.name == name }?.also { setActiveLayer(it.id) } ?: active
    }

    private fun startStroke(e: MotionEvent, idx: Int, t: Tool) {
        // Menulis atau menghapus (juga lewat tombol pena) mengakhiri pilihan; kalau tidak, tulisannya terpotong di tepi area.
        if (held != null) deselect()
        val layer = targetLayer(t)
        val maskEdit = state.value.editingMask && layer?.hasMask == true
        val vector = layer?.type == LayerType.VECTOR && !maskEdit
        // Penghapus di tinta vektor atau di buku catatan: hasilnya langsung terlihat, dan bisa mengenai beberapa layer.
        val erase = if (t == Tool.ERASER && !maskEdit && (vector || eraseNames.isNotEmpty())) eraseTargets() else null
        if (erase?.isEmpty() == true) { mode = Mode.BLOCKED; return }
        if (erase == null && !checkLayer(layer, allowVector = t == Tool.BRUSH || t == Tool.ERASER)) { mode = Mode.BLOCKED; return }
        layer!!

        view.requestUnbufferedDispatch(e)
        predictor.record(e)
        strokeTool = t
        eraseLayers = erase
        eraseSent = 0
        drawLayerId = layer.id
        drawOpacity = layer.opacity
        drawLayerVector = if (erase != null) erase.all { it.type == LayerType.VECTOR } else vector
        strokeBrush = when (t) {
            Tool.ERASER -> eraser.copy(color = 0xFF000000.toInt())
            Tool.SMUDGE -> smudgeBrush
            Tool.BLUR -> blurBrush
            else -> brush
        }.onPage(pageMm).seen()
        direct = when {
            erase != null || vector -> null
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
        if (t == Tool.BRUSH) strokeBrush = strokeBrush.copy(curve = true)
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
        erase?.let { l ->
            val shapes = if (eraseShapes) state.value.layers.filter { it.type == LayerType.OBJECT && it.visible && !it.locked } else emptyList()
            renderer.commands.add(Command.EraseBegin((l + shapes).map { it.id }, erasePartial))
        }

        fixedPressure = drawToolType == MotionEvent.TOOL_TYPE_FINGER || pressureProfile.fixed || !senseOf(e).live
        watchPressure(e, idx)
        val d = toDoc(e.getX(idx), e.getY(idx))
        val p = pressureOf(e.getPressure(idx))
        inkFilter.reset(e.getX(idx), e.getY(idx), p, e.eventTime)
        stillX = e.getX(idx); stillY = e.getY(idx)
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
        watchPressure(e, idx)
        val fresh = StampList(64)
        var moved = false
        for (h in 0 until e.historySize) {
            moved = feed(b, fresh, e.getHistoricalX(idx, h), e.getHistoricalY(idx, h),
                pressureOf(e.getHistoricalPressure(idx, h)),
                e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h), e.getHistoricalEventTime(h)) || moved
        }
        moved = feed(b, fresh, e.getX(idx), e.getY(idx), pressureOf(e.getPressure(idx)),
            e.getAxisValue(MotionEvent.AXIS_TILT, idx), e.eventTime) || moved
        val tail = if (direct == null && eraseLayers == null) tailOf(b, e, idx) else null
        send(start = false, fresh = fresh, predicted = tail, eventTime = e.eventTime)
        if (moved) { lastMoveTime = SystemClock.uptimeMillis(); scheduleQuickShape() }
    }

    /** Titik view -> penghalus -> stabilizer -> perspektif -> builder. True bila pena bergerak cukup jauh sejak terakhir diam. */
    private fun feed(b: StrokeBuilder, fresh: StampList, vx: Float, vy: Float, p: Float, tilt: Float, time: Long): Boolean {
        val moved = hypot(vx - stillX, vy - stillY) > STILL_MM * inkFilter.pxPerMm
        if (moved) { stillX = vx; stillY = vy }
        if (filtered) inkFilter.feed(vx, vy, p, time)
        val d = if (filtered) toDoc(inkFilter.x, inkFilter.y) else toDoc(vx, vy)
        if (!stabilizer.feed(d[0], d[1], if (filtered) inkFilter.p else p, docPerPx(), stab)) return moved
        var x = stab[0]; var y = stab[1]
        val persp = perspective
        if (persp != null) {
            if (perspWaiting) {
                val dx = x - perspOrigin[0]; val dy = y - perspOrigin[1]
                if (hypot(dx, dy) < 10f * docPerPx()) return moved
                perspDir = persp.direction(perspOrigin[0], perspOrigin[1], dx, dy)
                perspWaiting = false
            }
            perspDir?.let { dir ->
                val t = (x - perspOrigin[0]) * dir[0] + (y - perspOrigin[1]) * dir[1]
                x = perspOrigin[0] + dir[0] * t; y = perspOrigin[1] + dir[1] * t
            }
        }
        emitPoint(b, fresh, x, y, stab[2], tilt, time)
        return moved
    }

    private fun emitPoint(b: StrokeBuilder, fresh: StampList, x: Float, y: Float, p: Float, tilt: Float, time: Long) {
        b.addPoint(x, y, p, fresh, tilt)
        strokePoints.add(x, y, p, tilt, (time - strokeStartTime).toFloat())
    }

    private fun endStroke(e: MotionEvent, idx: Int) {
        val b = builder
        val fresh = StampList(64)
        if (b != null && !shaped) {
            val tilt = e.getAxisValue(MotionEvent.AXIS_TILT, idx)
            feed(b, fresh, e.getX(idx), e.getY(idx), pressureOf(e.getPressure(idx)), tilt, e.eventTime)
            // Titik yang dihaluskan sedikit tertinggal; goresannya tetap berakhir di tempat pena diangkat.
            if (filtered && perspective == null) {
                val d = toDoc(e.getX(idx), e.getY(idx))
                if (hypot(d[0] - stab[0], d[1] - stab[1]) > 0.3f) emitPoint(b, fresh, d[0], d[1], inkFilter.p, tilt, e.eventTime)
            }
        }
        finishStroke(fresh, e.eventTime)
    }

    /**
     * Sistem memindahkan sentuhan dari pen ke telapak di tengah goresan. Perangkat seperti itu hanya melayani satu masukan pada
     * satu waktu. Yang sudah tertulis disimpan; sisanya tidak pernah sampai ke aplikasi.
     */
    fun interrupted() {
        when (mode) {
            Mode.DRAW -> finishStroke()
            Mode.DRAG -> cancelDrag()
            else -> Unit
        }
        mode = Mode.IDLE
        touches.drop { true }
    }

    /** [fresh] = stamp terakhir yang belum dikirim ke layar. */
    private fun finishStroke(fresh: StampList = StampList(64), time: Long = SystemClock.uptimeMillis()) {
        main.removeCallbacks(quickShapeCheck)
        builder?.let { b ->
            if (!shaped) {
                b.finish(fresh)
                send(start = false, fresh = fresh, predicted = null, eventTime = time)
            }
            var points = strokePoints.toArray()
            val ink = gestureInk()
            if (eraseLayers != null) { endErase(points); return }
            if (ink != null && scribbleErase && !shaped && eraseScribbled(points, ink)) { front.cancel(); builder = null; drawPointer = INVALID; return }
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
                front.commit()
            }
            if (ink != null && loopSelect) offerLoop(points, ink)
        }
        builder = null
        drawPointer = INVALID
    }

    private fun cancelStroke() {
        main.removeCallbacks(quickShapeCheck)
        when {
            eraseLayers != null -> { eraseLayers = null; setEraseRing(null); post(Command.EraseEnd(keep = false)) }
            direct != null -> post(Command.DirectCancel)
            else -> front.cancel()
        }
        builder = null
        drawPointer = INVALID
    }

    private fun endErase(points: FloatArray) {
        // Layer piksel: usapannya dikirim sebagai goresan hapus. Tinta vektor: goresan mana yang hilang baru diketahui thread GL.
        for (l in eraseLayers.orEmpty()) if (l.type != LayerType.VECTOR) {
            val stroke = Stroke(l.id, strokeBrush, strokeStamps, points, true, strokeSeed)
            strokeLog.add(stroke)
            listener.onStrokeFinished(stroke, rebuild(points).size == strokeStamps.size)
        }
        eraseLayers = null
        setEraseRing(null)
        post(Command.EraseEnd(keep = true, listener.inkChanges()))
        builder = null
        drawPointer = INVALID
        listener.onEraseFinished(byButton = tool != Tool.ERASER)
    }

    /**
     * Layer tinta bila goresan ini bisa jadi gestur (coret untuk menghapus, lingkari untuk memilih): hanya pen di buku
     * catatan, bukan stabilo, dan bukan saat simetri, pola, atau perspektif membelokkan garisnya.
     */
    private fun gestureInk(): LayerInfo? {
        if (pageMm <= 0f || strokeTool != Tool.BRUSH || !drawLayerVector || drawMask || symmetry != null || pattern || perspective != null) return null
        return state.value.layers.firstOrNull { it.id == drawLayerId && it.name == linkedNames.firstOrNull() }
    }

    /** Coretan bolak-balik di atas tulisan: tulisannya dihapus, coretannya tidak jadi digambar. */
    private fun eraseScribbled(points: FloatArray, ink: LayerInfo): Boolean {
        // Tinta dulu; stabilo hanya bila tidak ada tulisan di bawah coretan.
        for (l in listOf(ink) + linkedLayers().filter { it.id != ink.id }) {
            val hit = PenGestures.scribbled(points, inkOf(l.id), nearMm)
            if (hit.isEmpty()) continue
            replaceInk(mapOf(l.id to hit.associateWith { emptyList() }))
            listener.onScribbleErased(hit.size)
            return true
        }
        return false
    }

    /** Goresan yang baru selesai mungkin lingkaran di sekitar tulisan: ketukan berikutnya di dalamnya memilih isinya. */
    private fun offerLoop(points: FloatArray, ink: LayerInfo) {
        val poly = PenGestures.loop(points, nearMm) ?: return
        val written = linkedLayers().any { l -> PenGestures.enclosed(poly, inkOf(l.id), nearMm) { it.seed == strokeSeed }.isNotEmpty() }
        if (!written) return
        val key = StrokeKey(strokeSeed, points[0], points[1], points.size / Stroke.POINT_STRIDE)
        pendingLoop = Loop(poly, ink.id, key, SystemClock.uptimeMillis())
        listener.onLoopDrawn()
    }

    /** Stamp baru dari titik (x, y, p, ...) dengan seed yang sama. */
    private fun rebuild(points: FloatArray): StampList {
        val b = StrokeBuilder(strokeBrush, strokeSeed)
        val out = StampList(points.size / Stroke.POINT_STRIDE * 2 + 8)
        var i = 0
        while (i < points.size) { b.addPoint(points[i], points[i + 1], points[i + 2], out, points[i + 3]); i += Stroke.POINT_STRIDE }
        b.finish(out)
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
        listener.onShaped()
    }

    private fun applyShape(outline: FloatArray, p: Float) {
        shaped = true
        // Sudut kotak dan panah tetap tajam.
        strokeBrush = strokeBrush.copy(curve = false)
        val pl = PointList()
        var i = 0
        while (i + 1 < outline.size) { pl.add(outline[i], outline[i + 1], p, 0f, 0f); i += 2 }
        strokePoints = pl
        val stamps = expand(rebuild(pl.toArray()))
        strokeStamps = stamps
        front.renderFrontBufferedLayer(
            FrontEvent(false, stamps, null, strokeBrush, drawOpacity, viewGl,
                SystemClock.uptimeMillis(), replace = true)
        )
    }

    /**
     * Ekor goresan yang hanya tampil sampai gerakan berikutnya: ruas kurva yang masih menunggu titik sesudahnya, posisi pena
     * sebelum dihaluskan, dan ramalan geraknya. Dibuat dari salinan [b], jadi tidak pernah ikut tersimpan.
     */
    private fun tailOf(b: StrokeBuilder, e: MotionEvent, idx: Int): StampList? {
        val ghost = b.copy()
        val out = StampList(64)
        if (filtered && perspective == null) {
            val tilt = e.getAxisValue(MotionEvent.AXIS_TILT, idx)
            fun point(x: Float, y: Float) = toDoc(x, y).let { ghost.addPoint(it[0], it[1], inkFilter.p, out, tilt) }
            point(e.getX(idx), e.getY(idx))
            val ahead = if (predictionEnabled) predictor.predict() else null
            if (ahead != null) {
                if (ahead.pointerCount > 0) {
                    val i = max(0, ahead.findPointerIndex(drawPointer))
                    for (h in 0 until ahead.historySize) point(ahead.getHistoricalX(i, h), ahead.getHistoricalY(i, h))
                    point(ahead.getX(i), ahead.getY(i))
                }
                ahead.recycle()
            }
        }
        ghost.finish(out)
        return if (out.size == 0) null else expand(out)
    }

    private fun send(start: Boolean, fresh: StampList, predicted: StampList?, eventTime: Long) {
        val expanded = expand(fresh)
        strokeStamps.addAll(expanded)
        if (direct != null) {
            if (expanded.size > 0) post(Command.DirectStamps(expanded, strokeBrush))
            return
        }
        if (eraseLayers != null) {
            val path = strokePoints.xy(eraseSent)
            eraseSent = strokePoints.count
            if (path.isEmpty()) return
            renderer.commands.add(Command.EraseMove(path, strokeBrush.size * 0.5f, expanded, strokeBrush))
            setEraseRing(floatArrayOf(path[path.size - 2], path[path.size - 1]))
            requestRedraw()
            return
        }
        front.renderFrontBufferedLayer(FrontEvent(start, expanded, predicted, strokeBrush, drawOpacity, viewGl, eventTime))
    }

    // ---------------------------------------------------------------- alat seret

    private fun startDrag(e: MotionEvent, idx: Int, t: Tool, asLine: Boolean = false) {
        val asThing = t == Tool.SHAPE && shapeStyle != null && !asLine
        thingDrag = asThing
        lineDrag = asLine
        val layer = if (asThing) state.value.activeLayer else targetLayer(t)
        drawOpacity = layer?.opacity ?: 1f
        val needsLayer = t == Tool.FILL || t == Tool.GRADIENT || t == Tool.SHAPE && !asThing || t == Tool.LIQUIFY || t == Tool.VECTOR_EDIT
        if (needsLayer && !checkLayer(layer, allowVector = t == Tool.SHAPE || t == Tool.VECTOR_EDIT)) { mode = Mode.BLOCKED; return }
        if (t == Tool.VECTOR_EDIT && layer?.type != LayerType.VECTOR) { listener.onMessage(tr("Pilih layer vektor dulu")); mode = Mode.BLOCKED; return }
        dragTool = t
        val d = toDoc(e.getX(idx), e.getY(idx))
        dragStart = floatArrayOf(d[0], d[1])
        dragEnd = floatArrayOf(d[0], d[1])
        dragMoved = 0f
        grip = if (t == Tool.SELECT || t == Tool.TRANSFORM || asThing) gripAt(d[0], d[1], asThing) else FrameMath.NONE
        lasso.clear(); lasso.add(d[0]); lasso.add(d[1])
        mode = Mode.DRAG
        textDragging = grip == FrameMath.NONE && t == Tool.SELECT && pickText && textPicker != null
        if (textDragging) { if (held != null || selecting) deselect(); textPicker?.invoke(TextDrag.START, d[0], d[1]) }
        if (grip != FrameMath.NONE || textDragging) return
        when (t) {
            Tool.SELECT -> if (selectShape == SelectShape.BRUSH) {
                brushSel = (selection ?: ByteArray(docW * docH)).copyOf()
                paintSelection(d[0], d[1])
            }
            Tool.SHAPE -> if (asThing) {
                strokeSeed = newSeed()
                lineFrom = null
                if (shapeStyle!!.straight) portAt(d[0], d[1], 0L)?.let { dragStart = it } ?: run { lineFrom = filledAt(d[0], d[1], 0L) }
            } else {
                strokeBrush = brush.onPage(pageMm).seen()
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
        if (grip != FrameMath.NONE) { if (carrying || dragMoved > GRIP_SLOP_DP * density) carry(d[0], d[1]); return }
        if (textDragging) { if (dragMoved > TAP_SLOP) textPicker?.invoke(TextDrag.MOVE, d[0], d[1]); return }
        when (dragTool) {
            Tool.SELECT -> when (selectShape) {
                SelectShape.RECT, SelectShape.ELLIPSE -> { dragOutline = selectOutline(); showFrame() }
                SelectShape.LASSO -> {
                    lasso.add(d[0]); lasso.add(d[1])
                    dragOutline = lasso.toFloatArray(); showFrame()
                }
                SelectShape.BRUSH -> paintSelection(d[0], d[1])
                SelectShape.WAND -> Unit
            }
            Tool.GRADIENT -> {
                renderer.gradientPreview = GradientPreview(dragStart[0], dragStart[1], d[0], d[1], gradientRadial, brush.color)
                tempLines = floatArrayOf(dragStart[0], dragStart[1], d[0], d[1]); updateGuides()
            }
            Tool.SHAPE -> {
                val style = shapeStyle?.let { it.copy(line = it.line * farScale()) }
                if (thingDrag && style != null) {
                    if (bent == null && dragMoved < TAP_SLOP / 2) return
                    if (held != null) deselect()
                    sketch(ObjectLayer.BACK.id to drawnShape(style, d[0], d[1]))
                    return
                }
                // Garis mengunci ke kelipatan 15 derajat bila mendekati.
                val kind = if (lineDrag) ShapeKind.LINE else shapeKind
                val e = if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) snapped15(dragStart[0], dragStart[1], d[0], d[1]) else d
                if (lineDrag) {
                    val box = lineSnap?.invoke(dragStart[0], dragStart[1], d[0], d[1])
                    strokeBrush = if (box == null) brush.onPage(pageMm).seen() else brush.copy(size = box[3] - box[1]).onPage(pageMm)
                    if (box != null) { applyShapeDrag(barAlong(box, strokeBrush)); return }
                }
                applyShapeDrag(Shapes.outline(kind, dragStart[0], dragStart[1], e[0], e[1]))
            }
            Tool.LIQUIFY -> liquify(px, py, d[0], d[1])
            else -> Unit
        }
    }

    /** Garis tengah stabilo yang ujung-ujungnya pas menutup [box]. */
    private fun barAlong(box: FloatArray, b: BrushSettings): FloatArray {
        val inset = min((box[2] - box[0]) / 2f, b.size * b.aspect / 2f); val y = (box[1] + box[3]) / 2f
        return floatArrayOf(box[0] + inset, y, max(box[2] - inset, box[0] + inset + 0.5f), y)
    }

    /**
     * Tandai baris-baris [boxes] dengan stabilo [marker] di layer [layerName]; satu langkah undo. False = layernya tidak ada
     * atau tidak bisa ditulisi. [standing] = barisnya ditulis ke atas atau ke bawah.
     */
    fun markBoxes(boxes: List<FloatArray>, marker: BrushSettings, layerName: String, standing: Boolean = false): Boolean = addLines(layerName, boxes.map { b ->
        fun swap(v: FloatArray) = if (standing) floatArrayOf(v[1], v[0], v[3], v[2]) else v
        val lying = swap(b)
        marker.copy(size = lying[3] - lying[1], curve = false, angle = if (standing) marker.angle - 90f else marker.angle).let { it to swap(barAlong(lying, it)) }
    })

    /** Garis lurus (x0, y0, x1, y1) dengan kuasnya masing-masing. */
    fun addLines(layerName: String, lines: List<Pair<BrushSettings, FloatArray>>): Boolean {
        val layer = state.value.layers.firstOrNull { it.name == layerName } ?: return false
        if (lines.isEmpty() || !layer.visible) return false
        val made = lines.map { (b, l) ->
            val pts = PointList().apply { add(l[0], l[1], 1f, 0f, 0f); add(l[2], l[3], 1f, 0f, 0f) }.toArray()
            Triple(b.onPage(pageMm), pts, newSeed())
        }
        if (layer.type == LayerType.VECTOR) {
            made.forEach { (b, p, s) -> strokeLog.add(Stroke(layer.id, b, StampList(0), p, false, s)) }
            post(Command.VectorAdd(layer.id, made.map { (b, p, s) -> VectorStroke(b, p, s) }, listener.inkChanges()))
            return true
        }
        if (layer.type != LayerType.RASTER) return false
        for ((b, p, s) in made) {
            val builder = StrokeBuilder(b, s); val stamps = StampList(64)
            for (i in p.indices step Stroke.POINT_STRIDE) builder.addPoint(p[i], p[i + 1], p[i + 2], stamps, 0f)
            builder.finish(stamps)
            val stroke = Stroke(layer.id, b, stamps, p, false, s)
            strokeLog.add(stroke)
            listener.onStrokeFinished(stroke, true)
            post(Command.Commit(stroke))
        }
        return true
    }

    private fun selectOutline() = Shapes.outline(if (selectShape == SelectShape.ELLIPSE) ShapeKind.ELLIPSE else ShapeKind.RECT,
        dragStart[0], dragStart[1], dragEnd[0], dragEnd[1])

    private fun applyShapeDrag(outline: FloatArray) {
        val pl = PointList()
        var i = 0
        while (i + 1 < outline.size) { pl.add(outline[i], outline[i + 1], 1f, 0f, 0f); i += 2 }
        strokePoints = pl
        strokeStamps = expand(rebuild(pl.toArray()))
        front.renderFrontBufferedLayer(
            FrontEvent(false, strokeStamps, null, strokeBrush, drawOpacity, viewGl,
                SystemClock.uptimeMillis(), replace = true)
        )
    }

    private fun endDrag() {
        val tap = dragMoved < TAP_SLOP / 2
        val layerId = state.value.activeLayerId
        if (grip != FrameMath.NONE) {
            grip = FrameMath.NONE
            drawPointer = INVALID
            if (carrying) settle()
            return
        }
        dragOutline = null
        if (textDragging) {
            textDragging = false
            drawPointer = INVALID
            textPicker?.invoke(if (tap && dragTool == Tool.SELECT && dragMoved <= TAP_SLOP) TextDrag.TAP else TextDrag.END, dragEnd[0], dragEnd[1])
            return
        }
        when (dragTool) {
            Tool.SELECT -> finishSelection(tap)
            Tool.TRANSFORM -> if (tap) transformAt(dragEnd[0], dragEnd[1])
            Tool.FILL -> if (layerId != null) requestFill(layerId, dragEnd[0], dragEnd[1])
            Tool.GRADIENT -> {
                renderer.gradientPreview = null
                if (!tap && layerId != null) post(Command.Gradient(layerId,
                    GradientPreview(dragStart[0], dragStart[1], dragEnd[0], dragEnd[1], gradientRadial, brush.color)))
                else requestRedraw()
            }
            Tool.SHAPE -> if (thingDrag) {
                val now = bent
                if (now != null) { settleShape(now); listener.onPicked(PickKind.OBJECT) } else tapSelect(dragEnd[0], dragEnd[1])
            } else if (!tap && strokeStamps.size > 0) {
                val points = strokePoints.toArray()
                val mirrors = if (drawLayerVector) symmetry?.mapPoints(points) ?: emptyList() else emptyList()
                val stroke = Stroke(drawLayerId, strokeBrush, strokeStamps, points, false, strokeSeed, mirrors)
                strokeLog.add(stroke)
                if (lineDrag) listener.onStrokeFinished(stroke, mirrors.isEmpty() && (drawLayerVector || !pattern && symmetry == null && rebuild(points).size == strokeStamps.size))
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
        showFrame()
        drawPointer = INVALID
    }

    private fun cancelDrag() {
        if (grip != FrameMath.NONE) {
            grip = FrameMath.NONE
            drawPointer = INVALID
            if (carrying) cancelTransform()
            return
        }
        dragOutline = null
        if (textDragging) { textDragging = false; drawPointer = INVALID; textPicker?.invoke(TextDrag.END, dragEnd[0], dragEnd[1]); return }
        if (bent != null) { bent = null; ports = null; post(Command.Sketch(emptyList())) } else if (dragTool == Tool.SHAPE && !thingDrag) front.cancel()
        showFrame()
        if (dragTool == Tool.GRADIENT) renderer.gradientPreview = null
        brushSel = null
        tempLines = FloatArray(0)
        updateGuides()
        drawPointer = INVALID
    }

    private fun finishSelection(tap: Boolean) {
        val area: FloatArray? = when (selectShape) {
            SelectShape.RECT, SelectShape.ELLIPSE -> if (tap) null else selectOutline()
            SelectShape.LASSO -> lasso.toFloatArray().takeIf { it.size >= 6 && !(tap && linkedNames.isNotEmpty()) }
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
        areaHandler?.let { take ->
            if (area != null) FrameMath.boundsOf(area).let { if (max(it[2] - it[0], it[3] - it[1]) >= SMALL_AREA_MM * max(1f, nearMm)) take(area) }
            else if (tap) post(Command.PickAt(linkedLayers().map { it.id }, dragEnd[0], dragEnd[1], PICK_DP * density * docPerPx()) { p ->
                if (p != null) main.post { areaHandler?.invoke(p.quad) }
            })
            return
        }
        if (area == null) {
            if (tap && selectMode == SelectMode.NEW) tapSelect(dragEnd[0], dragEnd[1])
            return
        }
        if (free || selectMode == SelectMode.NEW) select(area, selectFeather)
        else setSelection(SelectionOps.combine(selection, SelectionOps.pathMask(docW, docH, pathOf(area), selectFeather), selectMode))
        if (selectByButton) listener.onLoopSelected()
    }

    /** Ketukan memilih benda di titik itu; di tempat kosong, pilihannya dilepas. */
    fun tapSelect(x: Float, y: Float) {
        if (selecting || held != null) setSelection(null)
        if (linkedNames.isNotEmpty()) pickAt(x, y)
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
        if (d[0] < lowEdge || d[1] < lowEdge || d[0] >= rightEdge || d[1] >= bottomEdge) return
        post(Command.Sample(d[0], d[1]) { c -> main.post { listener.onColorPicked(c) } })
    }

    // ---------------------------------------------------------------- gestur canvas (CV-01, CV-02)

    /** Pointer jari yang boleh menggeser; telapak tidak termasuk. */
    private fun navigating(e: MotionEvent, excludeIndex: Int = -1) =
        (0 until e.pointerCount).filter { it != excludeIndex && touches.roleOf(keyOf(e, it)) == TouchArbiter.Role.NAVIGATE }

    private fun startGesture(e: MotionEvent) {
        mode = Mode.GESTURE
        gestureStart = e.eventTime
        gestureMoved = 0f
        gestureLive = false
        gestureFrom.set(viewMatrix)
        gestureUnit = strip()?.let { it.unit(it.center(inView(), around.open)).first } ?: -1
        fromEnd = stripEnd() != null
        pulled = 0f
        speed?.recycle(); speed = VelocityTracker.obtain()
        gestureContacts.clear()
        gestureContacts.addAll(touches.navigators)
        resetGestureBaseline(e)
        longPressX = prevCx; longPressY = prevCy
        if (prevCount == 1 && (!touches.fingerDraws && !touches.navigateOnly || picksTextByHold())) {
            main.postDelayed(longPress, LONG_PRESS_MS)
        }
    }

    /** Titik acuan baru setiap jumlah jari berubah supaya canvas tidak melompat. */
    private fun resetGestureBaseline(e: MotionEvent, excludeIndex: Int = -1) {
        val ix = navigating(e, excludeIndex)
        prevCount = min(ix.size, 2)
        if (ix.isEmpty()) return
        measure(e, ix)
        prevCx = gx; prevCy = gy; prevDist = gDist; prevAngle = gAngle
    }

    private var gx = 0f
    private var gy = 0f
    private var gDist = 0f
    private var gAngle = 0f

    /** Titik tengah, jarak, dan sudut dua jari pertama. */
    private fun measure(e: MotionEvent, ix: List<Int>) {
        val x0 = e.getX(ix[0]); val y0 = e.getY(ix[0])
        if (ix.size < 2) { gx = x0; gy = y0; gDist = 0f; gAngle = 0f; return }
        val x1 = e.getX(ix[1]); val y1 = e.getY(ix[1])
        gx = (x0 + x1) / 2f; gy = (y0 + y1) / 2f
        gDist = hypot(x1 - x0, y1 - y0)
        gAngle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
    }

    /** Halaman boleh diputar dua jari. */
    private val turnable get() = rotateCanvas && !free && pageFlow == PageFlow.SINGLE

    /** Jarak yang ditempuh jari sejak acuan terakhir: geseran, cubitan, dan putaran di tempat. */
    private fun travelled(): Float {
        val turn = if (prevCount == 2 && turnable) Math.IEEEremainder((gAngle - prevAngle).toDouble(), 360.0) else 0.0
        return hypot(gx - prevCx, gy - prevCy) + abs(gDist - prevDist) + abs(Math.toRadians(turn)).toFloat() * gDist / 2f
    }

    private fun moveGesture(e: MotionEvent) {
        val ix = navigating(e)
        if (ix.isEmpty()) return
        speed?.addMovement(e)
        if (min(ix.size, 2) != prevCount) { resetGestureBaseline(e); return }
        measure(e, ix)
        if (!gestureLive) {
            // Jari atau telapak yang hanya bergetar tidak menggeser halaman.
            val moved = travelled()
            gestureMoved = max(gestureMoved, moved)
            if (gestureMoved > SLOP) main.removeCallbacks(longPress)
            if (moved <= touches.slopDp(gestureContacts, gestureStart, e.eventTime) * density) return
            gestureLive = true
            gestureLiveAt = e.eventTime
            gestureTravel = moved
            // Halaman mulai bergerak dari sini, bukan melompat sejauh ambangnya.
            prevCx = gx; prevCy = gy; prevDist = gDist; prevAngle = gAngle
            return
        }
        gestureTravel += travelled()
        if (strip() != null) { dragStrip(gx - prevCx, gy - prevCy, if (prevCount == 2 && prevDist > 1f && !zoomLocked) gDist / prevDist else 1f); prevCx = gx; prevCy = gy; prevDist = gDist; prevAngle = gAngle; return }
        viewMatrix.postTranslate(gx - prevCx, gy - prevCy)
        if (prevCount == 2) {
            if (prevDist > 1f && !zoomLocked) viewMatrix.postScale(clampScale(gDist / prevDist), clampScale(gDist / prevDist), gx, gy)
            if (turnable) viewMatrix.postRotate(gAngle - prevAngle, gx, gy)
        }
        prevCx = gx; prevCy = gy; prevDist = gDist; prevAngle = gAngle
        leash()
        publishView()
    }

    private val docBox = RectF()

    /** Halaman tidak bisa hilang dari layar: sebagian tepinya selalu tertinggal supaya bisa ditarik kembali. */
    private fun leash() {
        docBox.set(lowEdge, lowEdge, rightEdge, bottomEdge)
        viewMatrix.mapRect(docBox)
        if (free) { viewMatrix.postTranslate(PageFit.cover(docBox.left, docBox.right, 0f, view.width.toFloat()), PageFit.cover(docBox.top, docBox.bottom, 0f, view.height.toFloat())); return }
        val a = area(); val keep = LEASH_DP * density
        if (a.usable) viewMatrix.postTranslate(PageFit.leash(docBox.left, docBox.right, a.l, a.r, keep), PageFit.leash(docBox.top, docBox.bottom, a.t, a.b, keep))
    }

    /** Cubitan tidak mengubah ukuran; menggeser tetap bisa. */
    var zoomLocked = false

    private fun clampScale(factor: Float): Float {
        val s = currentScale()
        // Papan yang isinya sangat luas bisa sudah lebih kecil daripada batas biasanya; dari situ hanya bisa diperbesar.
        return (s * factor).coerceIn(homeScale?.let { min(it * LEAST_ZOOM, s) } ?: MIN_SCALE, MAX_SCALE) / s
    }

    private fun currentScale(): Float {
        val v = FloatArray(9)
        viewMatrix.getValues(v)
        return sqrt(v[0] * v[0] + v[3] * v[3])
    }

    /** Pen mengambil alih, atau sistem membatalkan sentuhannya. Geseran ulah telapak dikembalikan ke posisi semula. */
    private fun abortGesture(now: Long) {
        main.removeCallbacks(longPress)
        pulled = 0f
        if (gestureLive && touches.undoesGesture(gestureContacts, gestureStart, gestureLiveAt, gestureTravel / touches.pxPerMm, now)) {
            viewMatrix.set(gestureFrom)
            publishView()
        }
        gestureLive = false
    }

    private fun endGesture(now: Long) {
        main.removeCallbacks(longPress)
        // Jari yang menghentikan guliran bukan ketukan.
        if (halted && !gestureLive) { halted = false; release(0f, 0f); return }
        halted = false
        if (now - gestureStart < TAP_MS && !gestureLive && gestureMoved < TAP_SLOP && touches.tapAllowed(gestureContacts)) {
            when (gestureContacts.size) {
                1 -> {
                    val tapX = longPressX; val tapY = longPressY
                    if (turnUnder(tapX, tapY)) { afterOpen = { fingerTapped(tapX, tapY) }; return }
                    if (!fingerTapped(tapX, tapY)) fingerTap(tapX, tapY, now)
                }
                2 -> if (gestureUndo) tapLater { undo() }
                3 -> if (gestureRedo) tapLater { redo() }
            }
        }
        if (!gestureLive) return
        if (strip() != null) {
            val id = gestureContacts.lastOrNull()?.let { TouchArbiter.pointerOf(it.key) } ?: 0
            speed?.computeCurrentVelocity(1000, view.resources.displayMetrics.density * MAX_FLING_DP)
            release(speed?.getXVelocity(id) ?: 0f, speed?.getYVelocity(id) ?: 0f)
            return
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

    /** Satu jari mengetuk halaman terbuka; true = ketukannya sudah dipakai. */
    private fun fingerTapped(x: Float, y: Float): Boolean {
        val loop = pendingLoop
        pendingLoop = null
        val typed = if (tool == Tool.TEXT) textTap else null
        typed?.let { t -> toDoc(x, y).let { d -> t(d[0], d[1]) } }
        if (typed != null || loop != null && selectLoop(loop, x, y) || toDoc(x, y).let { d -> fingerTapHandler?.invoke(d[0], d[1]) == true }) return true
        // Jari juga bisa memilih benda, walaupun menulisnya hanya dengan pena.
        val d = toDoc(x, y).copyOf()
        when (tool) {
            Tool.TRANSFORM -> transformAt(d[0], d[1])
            Tool.SELECT -> if (pickText && textPicker != null) textPicker?.invoke(TextDrag.TAP, d[0], d[1]) else if (linkedNames.isNotEmpty()) tapSelect(d[0], d[1])
            else -> Unit
        }
        return false
    }

    /** Ketukan beberapa jari menunggu sebentar: bila pen segera mendarat, itu telapak yang sedang mengatur posisi. */
    private fun tapLater(action: () -> Unit) {
        settleTap(run = true)
        pendingTap = Runnable { pendingTap = null; action() }.also { main.postDelayed(it, TAP_CONFIRM_MS) }
    }

    private fun settleTap(run: Boolean) {
        val r = pendingTap ?: return
        main.removeCallbacks(r)
        pendingTap = null
        if (run) r.run()
    }

    // ---------------------------------------------------------------- penempatan gambar & transform

    private var placeCount = 0
    private val placePrev = FloatArray(4) // cx, cy, dist, angle di koordinat dokumen

    private fun handlePlace(e: MotionEvent): Boolean {
        val m = moving
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> placeBaseline(e, -1)
            MotionEvent.ACTION_POINTER_UP -> placeBaseline(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                val idx = placePointers(e)
                if (idx.size != placeCount) { placeBaseline(e, -1); return true }
                val p0 = toDoc(e.getX(idx[0]), e.getY(idx[0])).copyOf()
                if (idx.size == 2) {
                    val p1 = toDoc(e.getX(idx[1]), e.getY(idx[1])).copyOf()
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
                sendTransform()
            }
            else -> Unit
        }
        return true
    }

    /** Sentuhan yang memindahkan: pen saja bila ada (telapak diabaikan), selain itu paling banyak dua jari. */
    private fun placePointers(e: MotionEvent, exclude: Int = -1): List<Int> {
        val all = (0 until e.pointerCount).filter { it != exclude }
        return all.filter { isPen(e.getToolType(it)) }.take(1).ifEmpty { all.take(2) }
    }

    private fun placeBaseline(e: MotionEvent, exclude: Int) {
        val idx = placePointers(e, exclude)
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

    /** Pindahkan dan foto yang baru disisipkan: seret sudut (distort/skala), seret isi = geser, dua jari = skala & putar. */
    private fun handleTransform(e: MotionEvent): Boolean {
        val used = placePointers(e)
        val distort = transformDistort && !placing
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (used.size > 1) { dragHandle = -1; return if (distort) true else handlePlace(e) }
                // Telapak menyusul saat pen sudah memegang: diabaikan.
                if (e.actionIndex != used[0]) return true
                val d = toDoc(e.getX(used[0]), e.getY(used[0]))
                val reach = GRIP_DP * density * docPerPx()
                dragHandle = if (distort) FrameMath.nearest(d[0], d[1], currentCorners(), reach)
                else FrameMath.grip(d[0], d[1], currentCorners(), renderer.frame?.knob, reach).let { if (it == FrameMath.INSIDE) FrameMath.NONE else it }
                if (dragHandle < 0) return handlePlace(e)
                dragStart = floatArrayOf(d[0], d[1])
                dragFrom.set(moving)
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragHandle >= 0 && used.size == 1) {
                    val d = toDoc(e.getX(used[0]), e.getY(used[0]))
                    if (distort) {
                        tCorners[dragHandle * 2] = d[0]; tCorners[dragHandle * 2 + 1] = d[1]
                    } else {
                        moving.set(dragFrom)
                        moving.postConcat(pulled(boundsCorners(dragFrom), dragHandle, dragStart, d[0], d[1]))
                    }
                    sendTransform()
                } else if (!distort) {
                    dragHandle = -1
                    return handlePlace(e)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.actionIndex != used[0] && used.size == 1) return true // telapak diangkat, pen masih memegang
                dragHandle = -1
                if (!distort) return handlePlace(e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragHandle = -1
        }
        return true
    }

    /** Seret titik pusat simetri atau titik hilang perspektif. */
    private fun handleGuideEdit(e: MotionEvent): Boolean {
        if (e.pointerCount > 1) return true
        val d = toDoc(e.getX(0), e.getY(0))
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> dragHandle = FrameMath.nearest(d[0], d[1], guideHandleList(), GRIP_DP * density * docPerPx()).let { if (it < 0) -2 else it }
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
        val pale = ArrayList<Float>()
        val handles = ArrayList<Float>()
        symmetry?.let { s ->
            s.guideLines(docW, docH).forEach { pale.add(it) }
            if (guideEdit) { handles.add(s.cx); handles.add(s.cy) }
        }
        perspective?.let { p ->
            if (tool == Tool.BRUSH || tool == Tool.ERASER || guideEdit) p.guideLines(docW, docH).forEach { pale.add(it) }
            if (guideEdit) p.handles().forEach { handles.add(it) }
        }
        tempLines.forEach { lines.add(it) }
        renderer.softBoxes = highlight + playbackBoxes
        markBoxes.forEach { lines.add(it) }
        linkLines.forEach { lines.add(it) }
        tapeLines.forEach { lines.add(it) }
        baseLines = lines.toFloatArray()
        renderer.guideLines = if (eraseRing.isEmpty()) baseLines else baseLines + eraseRing
        renderer.paleLines = pale.toFloatArray()
        renderer.guideHandles = handles.toFloatArray()
        requestRedraw()
    }
    /** Garis bantu tanpa lingkaran penghapus: lingkaran itu bergerak tiap sentuhan, sisanya jarang berubah. */
    private var baseLines = FloatArray(0)
    private var eraseRing = FloatArray(0)

    /** Lingkaran seukuran ujung penghapus di titik dokumen [at]; null = sembunyikan. Pemanggil yang meminta gambar ulang. */
    private fun setEraseRing(at: FloatArray?, r: Float = strokeBrush.size * 0.5f) {
        eraseRing = if (at == null) FloatArray(0) else {
            polyline(FloatArray(RING * 2) { i ->
                val a = (i / 2) * 2f * Math.PI.toFloat() / RING
                if (i % 2 == 0) at[0] + cos(a) * r else at[1] + sin(a) * r
            }, closed = true)
        }
        renderer.guideLines = if (eraseRing.isEmpty()) baseLines else baseLines + eraseRing
    }

    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    /** Jari mengetuk dua kali: dari halaman penuh ke selebar layar di titik itu, dan sebaliknya. */
    private fun fingerTap(x: Float, y: Float, now: Long) {
        val twice = now - lastTapAt < DOUBLE_TAP_MS && hypot(x - lastTapX, y - lastTapY) < DOUBLE_TAP_DP * density
        lastTapAt = if (twice) 0L else now; lastTapX = x; lastTapY = y
        if (!twice || !doubleTapZoom || zoomLocked || docW == 0) return
        val a = area(); val full = whole() ?: return
        if (currentScale() > full.scale * 1.05f || moved() && pageFlow == PageFlow.SINGLE) { fitToView(); return }
        if (pageFlow == PageFlow.DOWN) {
            byHand = false
            val s = columnWidth(a) / docW
            place(tidy(Placement(s, 0f, y - toDoc(x, y)[1] * s)), smooth = true, fitted = false)
            return
        }
        byHand = pageFlow != PageFlow.SINGLE
        val wide = PageFit.width(docW.toFloat(), docH.toFloat(), a, 12f * density) ?: return
        // Titik yang diketuk tetap di bawah jari; halaman yang sudah selebar layar diperbesar dua kali.
        val s = if (wide.scale > full.scale * 1.15f) wide.scale else full.scale * 2f
        val d = toDoc(x, y)
        val left = if (docW * s <= a.w) a.l + (a.w - docW * s) / 2f else (x - d[0] * s).coerceIn(a.r - docW * s - 12f * density, a.l + 12f * density)
        val top = if (docH * s <= a.h) a.t + (a.h - docH * s) / 2f else (y - d[1] * s).coerceIn(a.b - docH * s - 12f * density, a.t + 12f * density)
        place(tidy(Placement(s, left, top)), smooth = true)
    }

    /** Warna kanvas di sekitar kertas, dan warna garis bantu di atas kertas ([guide]). */
    fun setSurround(argb: Int, guide: Int) {
        renderer.shadowSize = SHADOW_DP * density
        renderer.guideColor = floatArrayOf((guide shr 16 and 255) / 255f, (guide shr 8 and 255) / 255f, (guide and 255) / 255f)
        renderer.surround = argb
        if (state.value.ready) publishView()
    }

    private fun publishView() {
        viewMatrix.invert(inverse)
        val v = FloatArray(9)
        viewMatrix.getValues(v)
        viewGl = floatArrayOf(
            v[0], v[3], 0f, 0f,
            v[1], v[4], 0f, 0f,
            0f, 0f, 1f, 0f,
            v[2], v[5], 0f, 1f,
        )
        val s = strip()
        renderer.look = Look(viewGl, epoch, if (s == null) emptyList() else around.boxes(screenRect()), lens)
        if (s != null) {
            around.ask(screenRect(), v[0], calm = false)
            if (rolling || gliding != null || mode == Mode.GESTURE && gestureLive) announce(s.center(inView(), around.open))
        }
        // Pegangan berjarak tetap di layar, jadi tempatnya di kertas berubah bersama zoom.
        if (held != null || transforming) showFrame() else requestRedraw()
        viewWatchers.toList().forEach { it() }
    }

    private fun matrixValues(m: android.graphics.Matrix) = FloatArray(9).also { m.getValues(it) }

    private fun lum(c: Int) = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f

    private fun post(cmd: Command) {
        renderer.commands.add(cmd)
        requestRedraw()
    }

    /**
     * Cukup satu gambar yang menunggu, karena gambarnya selalu memakai tampilan dan perintah terbaru. Tanpa ini, setiap sentuhan yang
     * terbaca menambah antrean, dan di halaman yang padat layarnya makin tertinggal dari jari.
     */
    private fun requestRedraw() {
        if (front.isValid() && renderer.wanted()) front.renderMultiBufferedLayer(emptyList())
    }

    companion object {
        private const val INVALID = -1
        /** Tinggi label garis paling banyak sekian kali ruang di sekeliling garisnya. */
        private const val LABEL_LINES = 14f
        private const val MOVE_WAIT_MS = 250L
        private val NO_POINTS = FloatArray(0)
        /** Laso kosong yang lebih kecil dari ini (mm) hanya ketukan yang meleset. */
        private const val SMALL_AREA_MM = 5f
        /** Jarak salinan dari aslinya. */
        private const val COPY_MM = 8f
        private const val MAP_CELLS = 72
        /** Geseran ruas tengah garis siku yang dirapikan, kali panjangnya; lihat [ShapeLines.shiftTo]. */
        private const val FAR_LANE = 40f
        private const val FRAME_PAD_DP = 6f
        private const val KNOB_DP = 30f
        private const val MIN_FRAME_DP = 16f
        /** Jangkauan pegangan bingkai, dan geseran sebelum isinya ikut bergerak. */
        private const val GRIP_DP = 24f
        /** Sisi yang lebih pendek dari ini tidak diberi pegangan di tengahnya. */
        private const val SIDE_ROOM_DP = 84f
        private const val END_GAP_DP = 13f
        /** Ujung garis sedekat ini melekat ke titik sambungan bentuk lain. */
        private const val PORT_REACH_DP = 16f
        private const val TIE_DP = 2f
        /** Benda yang digeser menempel ke patokan sedekat ini. */
        private const val ALIGN_DP = 5f
        private const val SQUARE_SNAP = 0.045f
        private const val GRIP_SLOP_DP = 5f
        private const val PICK_DP = 10f
        private const val LONG_PRESS_MS = 450L
        private const val QUICKSHAPE_MS = 550L
        /** Gerakan di bawah ini selama [QUICKSHAPE_MS] dianggap pena yang ditahan diam. */
        private const val STILL_MM = 0.8f
        private const val TAP_MS = 280L
        /** Tinggi kanvas (dp) di bawah ini dianggap layar pendek. */
        private const val SHORT_VIEW_DP = 420f
        private const val GLIDE_MS = 240L
        private const val SHIFT_MS = 180L
        private const val DOUBLE_TAP_MS = 320L
        private const val DOUBLE_TAP_DP = 32f
        /** Bagian halaman (dp) yang selalu tertinggal di layar. */
        private const val LEASH_DP = 120f
        private const val SHADOW_DP = 18f
        /** Di layar mendatar yang lebih lebar dari ini, halaman menurun hanya memakai [WIDE_SHARE] lebarnya. */
        private const val WIDE_VIEW_DP = 700f
        private const val WIDE_SHARE = 0.78f
        private const val STRIP_EDGE_DP = 12f
        /** Hambatan menarik halaman melewati ujung buku, dan jarak tarikannya untuk menambah halaman. */
        private const val RUBBER = 0.4f
        private const val PULL_DP = 64f
        private const val PULL_MAX_SPEED_DP = 500f
        private const val MIN_FLING_DP = 60f
        private const val MAX_FLING_DP = 6000f
        private const val SWIPE_DP = 320f
        private const val SETTLE_MS = 140L
        private const val TURN_MS = 8000L
        private const val FAR = 10_000_000
        /** Gambar halaman tetangga di perangkat bermemori kecil. */
        private const val SMALL_SIDE_PX = 1000
        private const val SMALL_MEMORY = 3_600_000_000L
        /** Sisi terpanjang gambar ulang kertas (px); batas tekstur yang ada di semua perangkat. */
        private const val PAPER_MAX_SIDE = 4096f
        private const val MAX_PARKS = 2
        private const val SLOP = 18f
        private const val TAP_SLOP = 40f
        private const val TAP_CONFIRM_MS = 90L
        private const val HOVER_FRAME_MS = 12L
        /** Lingkaran bisa diketuk selama ini setelah digambar. */
        private const val LOOP_MS = 3000L
        private const val RING = 32
        private const val SNAP_DEG = 6f
        private const val MIN_SCALE = 0.05f
        /** Papan tulis dibanding ukuran nyatanya: paling kecil lewat cubitan, dan paling kecil supaya isinya yang sangat luas tetap terlihat semua. */
        private const val LEAST_ZOOM = 0.05f
        private const val DEEP_ZOOM = 0.005f
        private const val MAX_SCALE = 32f
        private const val LIQ_GRID = 48
    }
}

/** Titik mentah goresan: x, y, tekanan, tilt, waktu relatif (ms). */
class PointList {
    private var data = FloatArray(Stroke.POINT_STRIDE * 128)
    private var size = 0
    val count get() = size

    fun add(x: Float, y: Float, p: Float, tilt: Float, t: Float) {
        if ((size + 1) * Stroke.POINT_STRIDE > data.size) data = data.copyOf(data.size * 2)
        val i = size * Stroke.POINT_STRIDE
        data[i] = x; data[i + 1] = y; data[i + 2] = p; data[i + 3] = tilt; data[i + 4] = t
        size++
    }

    fun toArray(): FloatArray = data.copyOf(size * Stroke.POINT_STRIDE)

    /** Titik mulai urutan [from] sebagai x-y saja. */
    fun xy(from: Int) = FloatArray((size - from) * 2) { data[(from + it / 2) * Stroke.POINT_STRIDE + it % 2] }
}
