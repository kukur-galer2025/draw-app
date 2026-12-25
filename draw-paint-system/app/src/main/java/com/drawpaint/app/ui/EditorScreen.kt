package com.drawpaint.app.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import com.drawpaint.app.tr
import com.drawpaint.app.data.cloud.Comments
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.net.Uri
import com.drawpaint.app.engine.CanvasSurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.material3.TextButton
import androidx.core.content.ContextCompat
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.RecordingService
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Replay
import com.drawpaint.app.data.PageLinks
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.engine.SelectShape
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfExport
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.data.LayeredExport
import com.drawpaint.app.data.Ora
import com.drawpaint.app.data.PaletteTools
import com.drawpaint.app.data.Psd
import com.drawpaint.app.data.SavedPalette
import com.drawpaint.app.data.TimelapseEncoder
import com.drawpaint.app.data.VersionInfo
import com.drawpaint.app.data.Workspace
import com.drawpaint.app.data.quietly
import com.drawpaint.app.engine.Adjustment
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.Command
import com.drawpaint.app.engine.DocState
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.ImageLoader
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.PerspectiveGuide
import com.drawpaint.app.engine.Symmetry
import com.drawpaint.app.engine.SymmetryMode
import com.drawpaint.app.engine.Tool
import com.drawpaint.app.engine.VectorOp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.exp
import kotlin.math.ln

private val RailWidth = 80.dp
private val BarHeight = 124.dp
private const val MAX_SIZE = 400f
/** Layer yang ditulisi di buku catatan: isi seleksi di keduanya dipindah dan dihapus bersama. */
private val WRITING_LAYERS = listOf(NotebookStore.INK_LAYER, NotebookStore.HIGHLIGHT_LAYER)

private enum class Panel { BRUSH, COLOR, LAYERS, SELECT, FILL, GRADIENT, SHAPE, LIQUIFY, VECTOR, GUIDES, ADJUST, SETTINGS, PAGES, RECORD, COMMENTS, MORE }
/** Sisi tanda komentar di halaman (mm). */
private const val COMMENT_PIN_MM = 5f
private enum class PickTarget { PLACE, PALETTE, TIP, REFERENCE, CROP }
private enum class FileKind { PSD, ORA }

@Composable
fun EditorScreen(
    artworkId: String,
    store: ArtworkStore,
    settings: AppSettings,
    incomingImage: Uri?,
    incomingAsNewArtwork: Boolean,
    onIncomingHandled: () -> Unit,
    onBack: () -> Unit,
    /** Diisi saat membuka halaman buku catatan (mode catatan). */
    note: NoteSession? = null,
    /** Naik nilainya = minta editor menyimpan lalu menutup (mis. untuk membuka buku dari link undangan). */
    closeRequest: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var engine by remember { mutableStateOf<PaintEngine?>(null) }
    var artworkName by remember { mutableStateOf(tr("Karya")) }
    var tool by remember { mutableStateOf(Tool.BRUSH) }
    var color by remember { mutableStateOf(settings.lastColor) }
    var customBrushes by remember { mutableStateOf(settings.customBrushes) }
    fun presetWithSaved(p: BrushSettings) = p.copy(size = settings.brushSize(p.id, p.size), flow = settings.brushFlow(p.id, p.flow))
    var brush by remember {
        val p = (BrushPresets.byId(settings.lastBrushId) ?: customBrushes.firstOrNull { it.id == settings.lastBrushId } ?: BrushPresets.all.first())
        mutableStateOf(presetWithSaved(p).copy(color = settings.lastColor))
    }
    var eraser by remember { mutableStateOf(presetWithSaved(BrushPresets.eraserHard)) }
    var smudge by remember { mutableStateOf(presetWithSaved(BrushPresets.smudge)) }
    var blurBrush by remember { mutableStateOf(presetWithSaved(BrushPresets.blur)) }
    var recent by remember { mutableStateOf(settings.recentColors) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var paintBrushes by remember { mutableStateOf(false) }
    var prefs by remember { mutableStateOf(UiPrefs.load(settings)) }
    var profiles by remember { mutableStateOf(settings.pressureProfiles) }
    var activeProfileId by remember { mutableStateOf(settings.activeProfileId) }
    var calibrating by remember { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    var placeOpacity by remember { mutableFloatStateOf(1f) }
    var placeName by remember { mutableStateOf(tr("Gambar")) }
    var unsaved by remember { mutableStateOf(false) }
    var toolOptions by remember { mutableStateOf(ToolOptions(selectShape = if (note != null) SelectShape.LASSO else SelectShape.RECT)) }
    var guides by remember {
        mutableStateOf(GuideOptions(stabilizer = settings.stabilizerMode, stabilizerStrength = settings.stabilizerStrength,
            postCorrection = settings.postCorrection, quickShape = settings.quickShape))
    }
    var tips by remember { mutableStateOf(emptyList<String>()) }
    var palettes by remember { mutableStateOf(settings.palettes) }
    var activePaletteId by remember { mutableStateOf(settings.activePaletteId) }
    var workspaces by remember { mutableStateOf(settings.workspaces) }
    var backupTree by remember { mutableStateOf(settings.backupTree) }
    var backupFile by remember { mutableStateOf(settings.backupFile) }
    var reference by remember { mutableStateOf<Bitmap?>(null) }
    var showText by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showTape by remember { mutableStateOf(false) }
    var tapeColor by remember { mutableIntStateOf(com.drawpaint.app.data.Tapes.COLORS[0]) }
    var tapes by remember(note?.notebook?.id) {
        mutableStateOf(note?.let { com.drawpaint.app.data.Tapes.load(it.notebooks.tapesFile(it.notebook.id)) }.orEmpty())
    }
    /** Selotip yang sedang dibuka (hanya selama buku terbuka). */
    var revealedTapes by remember(note?.notebook?.id) { mutableStateOf(emptySet<String>()) }
    fun saveTapes(list: List<com.drawpaint.app.data.Tape>) {
        val s = note ?: return
        tapes = list
        DrawPaintApp.ioScope.launch { quietly { synchronized(com.drawpaint.app.data.Tapes) { com.drawpaint.app.data.Tapes.save(s.notebooks.tapesFile(s.notebook.id), tapes) } } }
    }
    // Kartu hafalan: area pertanyaan + area jawaban dari tulisan sendiri.
    var showCards by remember { mutableStateOf(false) }
    var cards by remember(note?.notebook?.id) {
        mutableStateOf(note?.let { com.drawpaint.app.data.Flashcards.load(it.notebooks.cardsFile(it.notebook.id)) }.orEmpty())
    }
    var pendingFront by remember(note?.notebook?.id) { mutableStateOf<com.drawpaint.app.data.CardSide?>(null) }
    var reviewQueue by remember { mutableStateOf<List<com.drawpaint.app.data.Flashcard>?>(null) }
    fun saveCards(list: List<com.drawpaint.app.data.Flashcard>) {
        val s = note ?: return
        val before = cards
        cards = list
        // ioScope: tetap tersimpan walau buku langsung ditutup. Yang ditulis hanya perubahannya, jadi kartu yang baru datang dari perangkat lain aman.
        DrawPaintApp.ioScope.launch(com.drawpaint.app.data.Flashcards.writer) { quietly { com.drawpaint.app.data.Flashcards.commit(s.notebooks.cardsFile(s.notebook.id), before, list) } }
    }
    // Halaman lain di samping kanvas (hanya dilihat).
    var splitRef by remember(note?.notebook?.id) { mutableStateOf<SideRef?>(null) }
    var showCanvasSize by remember { mutableStateOf(false) }
    var versions by remember { mutableStateOf<List<VersionInfo>?>(null) }
    var timelapseFrames by remember { mutableStateOf<Int?>(null) }
    var timelapseProgress by remember { mutableStateOf<Float?>(null) }
    var lastFrameRevision by remember { mutableIntStateOf(0) }
    var pickTarget by remember { mutableStateOf(PickTarget.PLACE) }
    var pendingFile by remember { mutableStateOf(FileKind.PSD) }
    var busy by remember { mutableStateOf<String?>(null) }
    val importTask = rememberImportTask()
    val focusState by com.drawpaint.app.FocusTimer.state.collectAsState()
    var showFocus by remember { mutableStateOf(false) }

    // ================================================================ mode catatan (NT)
    val noteMode = note != null
    val pxPerMm = note?.pxPerMm
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var pageRefresh by remember { mutableIntStateOf(0) }
    var templatesVersion by remember { mutableIntStateOf(0) }
    var eraseHighlight by remember { mutableStateOf(false) }
    var zoomOn by remember { mutableStateOf(false) }
    var zoomFactor by remember { mutableFloatStateOf(3f) }
    var zoomAuto by remember { mutableStateOf(true) }
    var zoomBox by remember { mutableStateOf(floatArrayOf(0f, 0f, 1f, 1f)) }
    var zoomPreview by remember { mutableStateOf<Bitmap?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val recActive by RecordingService.active.collectAsState()
    val latestNote by rememberUpdatedState(note)
    val recError by RecordingService.error.collectAsState()
    var recElapsed by remember { mutableLongStateOf(0L) }
    var playback by remember { mutableStateOf(PlaybackState()) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playSpeed by remember { mutableStateOf(settings.playbackSpeed) }
    var skipSilence by remember { mutableStateOf(settings.skipSilence) }
    var quiet by remember { mutableStateOf<List<LongRange>?>(null) }
    var tapToPlay by remember { mutableStateOf(false) }
    /** Indeks halaman awal mode presentasi; null = tidak sedang presentasi. */
    var presentFrom by remember { mutableStateOf<Int?>(null) }
    var followPlayback by remember { mutableStateOf(true) }
    // Komentar (buku bersama saja).
    var placingComment by remember { mutableStateOf(false) }
    var showResolvedComments by remember { mutableStateOf(false) }
    var newCommentAt by remember { mutableStateOf<Pair<String, FloatArray>?>(null) }
    var openCommentId by remember { mutableStateOf<String?>(null) }
    var lastFollowed by remember { mutableStateOf<AudioMark?>(null) }
    /** Ukuran file audio saat pemutar disiapkan: rekaman kolaborator yang masih berjalan terus bertambah. */
    var preparedBytes by remember { mutableLongStateOf(0L) }
    var marks by remember { mutableStateOf(emptyList<AudioMark>()) }
    var pendingPdf by remember { mutableStateOf<File?>(null) }
    // Cari tulisan & ubah ke teks.
    var showSearch by remember { mutableStateOf(false) }
    var toText by remember { mutableStateOf(false) }
    var toTextSelection by remember { mutableStateOf<Triple<ByteArray, Int, Int>?>(null) }
    /** Halaman + area yang perlu disorot setelah halaman itu terbuka (hasil pencarian). */
    var pendingFocus by remember { mutableStateOf(note?.focus) }

    val doc: DocState = engine?.state?.collectAsState()?.value ?: DocState()
    val latency = engine?.latencyMs?.collectAsState()?.value ?: 0f

    // ================================================================ kolaborasi (cloud)
    val sync = note?.sync
    val comments by remember(sync) { sync?.comments ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }.collectAsState()
    val syncRole = sync?.role?.collectAsState()?.value
    val readOnly = syncRole == CloudRole.VIEWER
    /** Naik saat kolaborator mengganti isi halaman ini: muat ulang dari disk tanpa menyimpan. */
    var reloadToken by remember { mutableIntStateOf(0) }
    /** Halaman yang sudah selesai dimuat ke engine. */
    var loadedPage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(engine, readOnly) { engine?.readOnly = readOnly }
    LaunchedEffect(sync, artworkId) { sync?.reload?.collect { if (it == artworkId) reloadToken++ } }
    DisposableEffect(sync, loadedPage) {
        val p = loadedPage
        if (p != null) sync?.onPageOpened(p)
        onDispose { if (p != null) sync?.onPageClosed(p) }
    }
    LaunchedEffect(loadedPage, pendingFocus) {
        val f = pendingFocus ?: return@LaunchedEffect
        if (loadedPage != f.first) return@LaunchedEffect
        delay(150)
        val b = f.second
        engine?.focusDoc(b[0], b[1], b[2], b[3])
        pendingFocus = null
    }

    // ================================================================ sinkron ke engine
    LaunchedEffect(engine, brush) { engine?.brush = brush }
    LaunchedEffect(engine, eraser) { engine?.eraser = eraser }
    LaunchedEffect(engine, smudge) { engine?.smudgeBrush = smudge }
    LaunchedEffect(engine, blurBrush) { engine?.blurBrush = blurBrush }
    LaunchedEffect(engine, tool) {
        val e = engine ?: return@LaunchedEffect
        if (e.isTransforming && tool != Tool.TRANSFORM && tool != Tool.LIQUIFY) e.commitTransform()
        e.tool = tool
    }
    LaunchedEffect(engine, AppTheme.dark) { engine?.setSurround(CanvasSurround.toArgb()) }
    LaunchedEffect(engine, prefs) {
        val e = engine ?: return@LaunchedEffect
        e.fingerDraws = prefs.fingerDraws
        e.fitWidthWhenShort = noteMode
        e.linkedNames = if (noteMode) WRITING_LAYERS else emptyList()
        e.predictionEnabled = prefs.prediction
        e.penButton = prefs.penButton
        e.gestureUndo = prefs.gestureUndo
        e.gestureRedo = prefs.gestureRedo
        e.longPressPick = prefs.longPressPick
        e.rotateCanvas = prefs.rotateCanvas
    }
    LaunchedEffect(engine, activeProfileId, profiles) {
        engine?.pressureProfile = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
    }
    LaunchedEffect(engine, toolOptions, color) {
        val e = engine ?: return@LaunchedEffect
        val o = toolOptions
        e.selectShape = o.selectShape; e.selectMode = o.selectMode; e.selectFeather = o.feather
        e.wandTolerance = o.wandTolerance; e.wandContiguous = o.wandContiguous
        e.fillTolerance = o.fillTolerance; e.fillGap = o.fillGap; e.fillExpand = o.fillExpand; e.fillSampleAll = o.sampleAll
        e.gradientRadial = o.radial; e.shapeKind = o.shape
        e.liquifyMode = o.liquifyMode; e.liquifySize = o.liquifySize; e.liquifyStrength = o.liquifyStrength
        e.vectorOp = VectorOp(o.vectorOp, color, o.vectorScale)
    }
    // Titik simetri & titik hilang hanya dibuat ulang saat modenya berubah, supaya posisi yang sudah digeser tetap.
    LaunchedEffect(engine, doc.width, doc.height, guides.symmetry, guides.segments) {
        val e = engine ?: return@LaunchedEffect
        if (doc.width == 0) return@LaunchedEffect
        e.symmetry = if (guides.symmetry == SymmetryMode.OFF) null
        else Symmetry(guides.symmetry, doc.width / 2f, doc.height / 2f, guides.segments)
    }
    LaunchedEffect(engine, doc.width, doc.height, guides.perspective) {
        val e = engine ?: return@LaunchedEffect
        if (doc.width == 0) return@LaunchedEffect
        val w = doc.width.toFloat(); val h = doc.height.toFloat()
        e.perspective = when (guides.perspective) {
            1 -> PerspectiveGuide(1, floatArrayOf(w * 0.5f, h * 0.4f, 0f, 0f, 0f, 0f))
            2 -> PerspectiveGuide(2, floatArrayOf(-w * 0.2f, h * 0.4f, w * 1.2f, h * 0.4f, 0f, 0f))
            3 -> PerspectiveGuide(3, floatArrayOf(-w * 0.2f, h * 0.35f, w * 1.2f, h * 0.35f, w * 0.5f, h * 2.5f))
            else -> null
        }
    }
    LaunchedEffect(engine, guides) {
        val e = engine ?: return@LaunchedEffect
        e.pattern = guides.pattern
        e.guideEdit = guides.editPoints
        e.grayscale = guides.grayscale
        e.proof = guides.proof
        e.stabilizer.mode = guides.stabilizer
        e.stabilizer.strength = guides.stabilizerStrength
        e.postCorrection = guides.postCorrection
        e.quickShape = guides.quickShape
        settings.stabilizerMode = guides.stabilizer
        settings.stabilizerStrength = guides.stabilizerStrength
        settings.postCorrection = guides.postCorrection
        settings.quickShape = guides.quickShape
    }
    LaunchedEffect(color) {
        brush = brush.copy(color = color)
        when {
            brush.id == BrushPresets.highlighter.id -> settings.highlightColor = color
            noteMode -> settings.penColor = color
            else -> settings.lastColor = color
        }
        delay(800)
        recent = (listOf(color) + recent.filter { it != color }).take(20)
        settings.recentColors = recent
    }
    LaunchedEffect(doc.revision) {
        if (doc.ready && doc.revision > 0) unsaved = true
        if (doc.ready) sync?.onRevision(artworkId, doc.revision)
    }
    // Filter dibatalkan bila panelnya ditutup tanpa "Terapkan".
    LaunchedEffect(panel) { if (panel != Panel.ADJUST && doc.filtering) engine?.cancelFilter() }

    // ================================================================ muat karya + versi otomatis (FL-07)
    LaunchedEffect(engine, artworkId, reloadToken) {
        val e = engine ?: return@LaunchedEffect
        loadedPage = null
        val data = withContext(Dispatchers.IO) {
            if (!noteMode) quietly { store.createVersion(artworkId, auto = true) }
            runCatching { store.load(artworkId) }.getOrNull()
        }
        if (data == null) { toast(context, tr("Karya tidak bisa dibuka")); onBack(); return@LaunchedEffect }
        artworkName = data.meta.name
        unsaved = false
        e.open(data)
        if (noteMode) {
            // Pen menulis di layer Tinta, stabilo di layer Stabilo.
            val target = if (brush.id == BrushPresets.highlighter.id || (tool == Tool.ERASER && eraseHighlight)) NotebookStore.HIGHLIGHT_LAYER
            else NotebookStore.INK_LAYER
            data.meta.layers.firstOrNull { it.name == target }?.let { e.setActiveLayer(it.id) }
            if (zoomOn) e.zoomRect = zoomBox
        }
        loadedPage = artworkId
    }
    LaunchedEffect(engine) {
        val e = engine ?: return@LaunchedEffect
        // BR-12: tip brush dari gambar yang pernah diimpor.
        val loaded = withContext(Dispatchers.IO) {
            tipDir(context).listFiles().orEmpty().filter { it.extension == "png" }.sortedBy { it.name }.mapNotNull { f ->
                val bmp = BitmapFactory.decodeFile(f.path) ?: return@mapNotNull null
                val a = tipAlpha(bmp)
                bmp.recycle()
                Triple(f.nameWithoutExtension, a, 0)
            }
        }
        loaded.forEach { (id, a, _) -> e.loadTip(id, a.first, a.second, a.third) }
        tips = loaded.map { it.first }
    }

    // ================================================================ simpan (FL-01)
    fun saveNow(after: (() -> Unit)? = null) {
        val e = engine
        if (e == null || !doc.ready || !store.exists(artworkId)) { after?.invoke(); return }
        // Isi halaman baru saja diganti kolaborator: jangan timpa dengan isi lama.
        if (sync != null && (!sync.canSave(artworkId) || loadedPage != artworkId)) { after?.invoke(); return }
        val strokes = e.takeStrokeLog()
        unsaved = false
        e.save { data ->
            DrawPaintApp.saves.submit {
                // Tulisan yang baru selesai dipindah atau ditempel dilaporkan engine sesaat sebelum simpanan ini.
                val moved = withContext(Dispatchers.Main) { if (loadedPage == artworkId) e.takeStrokeLog() else emptyList() }
                runCatching {
                    // Sejak simpanan ini dikirim, isi halaman bisa saja sudah diganti gabungan dengan kolaborator.
                    if (sync?.canSave(artworkId) == false) return@runCatching
                    store.save(artworkId, data)
                    store.appendStrokes(artworkId, strokes + moved)
                }.onFailure { withContext(Dispatchers.Main) { toast(context, tr("Gagal menyimpan: %1\$s", it.message)) } }
                withContext(Dispatchers.Main) { after?.invoke() }
            }
        }
    }
    // Harus lambda, bukan ::saveNow: referensi fungsi lokal selalu dianggap sama (equals), sehingga state tetap memegang
    // versi pertama yang dibuat sebelum halaman siap dan simpan otomatis tidak pernah berjalan.
    val saveRef by rememberUpdatedState { after: (() -> Unit)? -> saveNow(after) }
    LaunchedEffect(sync, engine) {
        sync?.engine = engine
        sync?.saver = { done -> saveRef(done) }
    }
    DisposableEffect(sync) { onDispose { sync?.engine = null; sync?.saver = null } }
    /** Simpan sebelum meninggalkan halaman; tempelan atau tulisan yang masih melayang dipasang dulu supaya tidak hilang. */
    fun leaveAfterSave(after: () -> Unit) {
        if (doc.transforming) { engine?.commitTransform(); if (tool == Tool.TRANSFORM) tool = Tool.BRUSH }
        saveNow(after)
    }
    val initialClose = remember { closeRequest }
    LaunchedEffect(closeRequest) { if (closeRequest != initialClose) leaveAfterSave { onBack() } }

    LaunchedEffect(engine) {
        while (true) {
            delay(15_000)
            if (unsaved) saveRef(null)
        }
    }
    // Simpan begitu tangan berhenti sebentar, supaya tulisan tidak hilang kalau aplikasi dimatikan mendadak.
    LaunchedEffect(engine, doc.revision) {
        if (doc.revision == 0) return@LaunchedEffect
        delay(1_500)
        if (unsaved) saveRef(null)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) saveRef(null) }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ================================================================ timelapse (UX-05)
    LaunchedEffect(doc.revision, prefs.timelapse) {
        val e = engine ?: return@LaunchedEffect
        if (doc.revision < lastFrameRevision) lastFrameRevision = 0 // revisi mulai ulang setelah versi dipulihkan
        if (!prefs.timelapse || !doc.ready || doc.revision - lastFrameRevision < 2) return@LaunchedEffect
        // Ambil frame saat goresan jeda; dicatat setelah jeda supaya frame yang batal tidak terhitung.
        delay(400)
        lastFrameRevision = doc.revision
        e.snapshot(1080) { bmp ->
            DrawPaintApp.ioScope.launch {
                quietly { store.addTimelapseFrame(artworkId, bmp) }
                bmp.recycle()
            }
        }
    }

    // ================================================================ impor gambar (IM-01..IM-06)
    fun importUri(uri: Uri, asNew: Boolean) {
        val e = engine ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, maxDim = maxOf(doc.width, doc.height, 1024)) }.getOrNull() }
            if (result == null) { toast(context, tr("Gambar tidak bisa dibuka")); return@launch }
            if (result.downscaled) toast(context, tr("Gambar diperkecil agar muat di canvas"))
            placeOpacity = 1f
            placeName = tr("Gambar")
            e.beginPlaceImage(result.bitmap, fitExact = asNew)
            if (asNew) e.commitPlace(tr("Gambar"))
            panel = null
        }
    }

    fun addPaletteFromImage(uri: Uri) = scope.launch {
        val colors = withContext(Dispatchers.IO) {
            runCatching { ImageLoader.decode(context, uri, 256).bitmap.let { b -> PaletteTools.fromImage(b).also { b.recycle() } } }.getOrNull()
        }
        if (colors.isNullOrEmpty()) { toast(context, tr("Gambar tidak bisa dibaca")); return@launch }
        val p = SavedPalette(UUID.randomUUID().toString().take(8), tr("Dari foto %1\$s", palettes.size + 1), colors)
        palettes = palettes + p; settings.palettes = palettes
        activePaletteId = p.id; settings.activePaletteId = p.id
        toast(context, tr("Palet %1\$s warna dibuat", colors.size))
    }

    fun addTip(uri: Uri) = scope.launch {
        val e = engine ?: return@launch
        val id = "tip_" + UUID.randomUUID().toString().take(8)
        val alpha = withContext(Dispatchers.IO) {
            runCatching {
                val src = ImageLoader.decode(context, uri, 256).bitmap
                File(tipDir(context), "$id.png").outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 100, it) }
                tipAlpha(src).also { src.recycle() }
            }.getOrNull()
        }
        if (alpha == null) { toast(context, tr("Gambar tip tidak bisa dibaca")); return@launch }
        e.loadTip(id, alpha.first, alpha.second, alpha.third)
        tips = tips + id
        brush = brush.copy(tipId = id)
        toast(context, tr("Tip brush ditambahkan"))
    }

    fun loadReference(uri: Uri) = scope.launch {
        val bmp = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, 1600).bitmap }.getOrNull() }
        if (bmp == null) toast(context, tr("Gambar referensi tidak bisa dibuka")) else reference = bmp
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (pickTarget) {
            PickTarget.PLACE -> importUri(uri, asNew = false)
            PickTarget.PALETTE -> addPaletteFromImage(uri)
            PickTarget.TIP -> addTip(uri)
            PickTarget.REFERENCE -> loadReference(uri)
            PickTarget.CROP -> scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, maxOf(doc.width, doc.height, 1024)) }.getOrNull() }
                if (r == null) toast(context, tr("Gambar tidak bisa dibuka")) else cropSource = r.bitmap
            }
        }
    }
    fun pickImage(target: PickTarget) {
        pickTarget = target
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val multiPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        val e = engine ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var count = 0
            for (uri in uris) {
                if (doc.layers.size + count >= doc.maxLayers) { toast(context, tr("Batas layer tercapai")); break }
                val r = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, maxOf(doc.width, doc.height, 1024)) }.getOrNull() } ?: continue
                e.beginPlaceImage(r.bitmap, fitExact = false)
                e.commitPlace(tr("Gambar %1\$s", count + 1))
                count++
            }
            toast(context, tr("%1\$s gambar diimpor sebagai layer", count))
        }
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) importUri(uri, asNew = false)
    }
    fun importClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val uri = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri == null) toast(context, tr("Clipboard tidak berisi gambar")) else importUri(uri, asNew = false)
    }
    // CL-06: impor palet .gpl / .aco
    val paletteFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
                    if (name.endsWith(".aco", true)) name.substringBeforeLast('.') to PaletteTools.parseAco(bytes)
                    else PaletteTools.parseGpl(String(bytes)).let { (n, c) -> (n ?: name.substringBeforeLast('.')) to c }
                }.getOrNull()
            }
            if (parsed == null || parsed.second.isEmpty()) { toast(context, tr("File palet tidak dikenali (.gpl atau .aco)")); return@launch }
            val p = SavedPalette(UUID.randomUUID().toString().take(8), parsed.first.ifBlank { tr("Palet") }, parsed.second.take(256))
            palettes = palettes + p; settings.palettes = palettes
            activePaletteId = p.id; settings.activePaletteId = p.id
            toast(context, tr("Palet \"%1\$s\" diimpor", p.name))
        }
    }

    LaunchedEffect(engine, incomingImage, doc.ready) {
        if (engine != null && doc.ready && incomingImage != null) {
            importUri(incomingImage, incomingAsNewArtwork)
            onIncomingHandled()
        }
    }

    // ================================================================ ekspor (FL-04, FL-05, FL-06)
    fun exportImage(share: Boolean, transparent: Boolean, jpeg: Boolean = false) {
        val e = engine ?: return
        e.export(transparent) { bmp ->
            if (bmp == null) return@export
            DrawPaintApp.ioScope.launch {
                if (share) {
                    val intent = Exporter.shareIntent(context, bmp, artworkName)
                    withContext(Dispatchers.Main) { context.startActivity(intent) }
                } else {
                    val uri = Exporter.saveToGallery(context, bmp, artworkName, jpeg)
                    withContext(Dispatchers.Main) {
                        toast(context, if (uri != null) tr("Tersimpan di Galeri > Pictures/DrawPaint") else tr("Gagal menyimpan gambar"))
                    }
                }
                bmp.recycle()
            }
        }
    }

    /** Simpan dulu, lalu susun dokumen berlayer dari file karya dan tulis ke [write]. */
    fun exportLayered(kind: FileKind, write: (LayeredExportJob) -> Unit) {
        val e = engine ?: return
        busy = tr("Menyiapkan %1\$s…", kind.name)
        e.export(false) { merged ->
            saveNow {
                DrawPaintApp.ioScope.launch {
                    val result = runCatching { LayeredExport.fromStore(store, artworkId, merged) }
                    withContext(Dispatchers.Main) {
                        busy = null
                        result.onSuccess { (layered, skipped) ->
                            if (skipped > 0) toast(context, tr("%1\$s adjustment layer tidak ikut (belum didukung %2\$s)", skipped, kind.name))
                            write(LayeredExportJob(kind, layered))
                        }.onFailure { toast(context, tr("Gagal menyiapkan file: %1\$s", it.message)) }
                    }
                }
            }
        }
    }

    var pendingJob by remember { mutableStateOf<LayeredExportJob?>(null) }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val job = pendingJob ?: return@rememberLauncherForActivityResult
        pendingJob = null
        if (uri == null) return@rememberLauncherForActivityResult
        DrawPaintApp.ioScope.launch {
            val r = runCatching {
                context.contentResolver.openOutputStream(uri)!!.use { out -> job.writeTo(out) }
            }
            withContext(Dispatchers.Main) { toast(context, if (r.isSuccess) tr("File %1\$s tersimpan", job.kind.name) else tr("Gagal menulis: %1\$s", r.exceptionOrNull()?.message)) }
        }
    }
    fun saveLayeredFile(kind: FileKind) {
        pendingFile = kind
        exportLayered(kind) { job ->
            pendingJob = job
            createFile.launch("${Exporter.safe(artworkName)}.${job.ext}")
        }
    }
    fun shareLayeredFile(kind: FileKind) = exportLayered(kind) { job ->
        DrawPaintApp.ioScope.launch {
            val r = runCatching {
                val f = Exporter.exportFile(context, artworkName, job.ext)
                f.outputStream().use { job.writeTo(it) }
                Exporter.shareFile(context, f, job.mime)
            }
            withContext(Dispatchers.Main) {
                r.onSuccess { context.startActivity(it) }.onFailure { toast(context, tr("Gagal membuat file: %1\$s", it.message)) }
            }
        }
    }

    fun exportPalette(p: SavedPalette) {
        DrawPaintApp.ioScope.launch {
            val r = runCatching {
                val f = Exporter.exportFile(context, p.name, "gpl")
                f.writeText(PaletteTools.toGpl(p.name, p.colors))
                Exporter.shareFile(context, f, "text/plain")
            }
            withContext(Dispatchers.Main) { r.onSuccess { context.startActivity(it) }.onFailure { toast(context, tr("Gagal ekspor palet")) } }
        }
    }

    fun exportTimelapse(ratio: com.drawpaint.app.data.TimelapseRatio, seconds: Int) {
        timelapseProgress = 0f
        DrawPaintApp.ioScope.launch {
            val r = runCatching {
                val frames = store.timelapseFrames(artworkId)
                require(frames.size >= 2) { tr("Belum cukup frame") }
                val out = Exporter.exportFile(context, artworkName + "-timelapse", "mp4")
                TimelapseEncoder.encode(frames, out, ratio, seconds) { p -> scope.launch { timelapseProgress = p } }
                Exporter.saveVideo(context, out, artworkName + "-timelapse") ?: error(tr("Gagal menyimpan video"))
            }
            withContext(Dispatchers.Main) {
                timelapseProgress = null
                if (r.isSuccess) { timelapseFrames = null; toast(context, tr("Timelapse tersimpan di Movies/DrawPaint")) }
                else toast(context, tr("Gagal membuat timelapse: %1\$s", r.exceptionOrNull()?.message))
            }
        }
    }

    // ================================================================ cadangan (FL-08)
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        quietly {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        backupTree = uri.toString(); settings.backupTree = backupTree
        Backup.schedule(context, prefs.autoBackup)
        toast(context, tr("Folder cadangan dipilih"))
    }
    val backupFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        quietly {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        backupFile = uri.toString(); settings.backupFile = backupFile
        Backup.schedule(context, prefs.autoBackup)
        toast(context, tr("File cadangan dipilih. Ketuk Cadangkan sekarang untuk mengisinya."))
    }
    fun backupNow() {
        if (backupTree == null && backupFile == null) return
        busy = tr("Mencadangkan…")
        saveNow {
            DrawPaintApp.ioScope.launch {
                val r = runCatching { Backup.writeAll(context) }
                withContext(Dispatchers.Main) {
                    busy = null
                    toast(context, if (r.isSuccess) tr("Cadangan selesai") else tr("Cadangan gagal: %1\$s", r.exceptionOrNull()?.message))
                }
            }
        }
    }

    // ================================================================ versi (FL-07)
    fun refreshVersions() = scope.launch { versions = withContext(Dispatchers.IO) { store.listVersions(artworkId) } }
    fun restoreVersion(v: VersionInfo) {
        val e = engine ?: return
        busy = tr("Memulihkan versi…")
        saveNow {
            DrawPaintApp.ioScope.launch {
                val data = runCatching {
                    store.createVersion(artworkId, tr("Sebelum dipulihkan"))
                    store.restoreVersion(artworkId, v.id)
                    store.load(artworkId)
                }
                withContext(Dispatchers.Main) {
                    busy = null
                    data.onSuccess { e.takeStrokeLog(); e.open(it); unsaved = false; versions = null; toast(context, tr("Versi dipulihkan")) }
                        .onFailure { toast(context, tr("Gagal memulihkan: %1\$s", it.message)) }
                }
            }
        }
    }

    // ================================================================ mode catatan: layer, pen, zoom, rekaman, halaman, PDF
    fun layerNamed(name: String) = doc.layers.firstOrNull { it.name == name }?.id
    /** Kembalikan layer aktif sesuai alat (pen -> Tinta, stabilo -> Stabilo). */
    fun restoreNoteLayer() {
        if (!noteMode) return
        val hl = brush.id == BrushPresets.highlighter.id || (tool == Tool.ERASER && eraseHighlight)
        layerNamed(if (hl) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) }
    }
    fun pickNotePen(p: BrushSettings) {
        if (tool == Tool.BRUSH && brush.id == p.id) { panel = if (panel == Panel.BRUSH) null else Panel.BRUSH; return }
        val isHl = p.id == BrushPresets.highlighter.id
        val c = if (isHl) settings.highlightColor else (settings.penColor.takeIf { it != 0 } ?: note?.paper?.color?.ink ?: color)
        tool = Tool.BRUSH
        brush = presetWithSaved(p).copy(color = c)
        color = c
        layerNamed(if (isHl) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) }
        if (panel != null) panel = Panel.BRUSH
    }
    // Mode catatan dimulai dengan pulpen berwarna tinta yang cocok dengan kertas.
    LaunchedEffect(noteMode) {
        if (!noteMode) return@LaunchedEffect
        val ink = settings.penColor.takeIf { it != 0 } ?: note.paper.color.ink
        if (BrushPresets.notePens.none { it.id == brush.id } && brush.id != BrushPresets.highlighter.id) {
            brush = presetWithSaved(BrushPresets.notePen).copy(color = ink)
            color = ink
        }
    }
    LaunchedEffect(doc.placingImage) { if (!doc.placingImage && doc.ready) restoreNoteLayer() }

    fun zoomBoxAt(left: Float, top: Float): FloatArray {
        val w = doc.width / zoomFactor
        val aspect = if (canvasSize.width > 0) canvasSize.height / canvasSize.width.toFloat() else 0.4f
        val h = w * aspect
        val l = left.coerceIn(0f, maxOf(0f, doc.width - w))
        val t = top.coerceIn(0f, maxOf(0f, doc.height - h))
        return floatArrayOf(l, t, l + w, t + h)
    }
    fun zoomMargin() = (if (note?.paper?.pattern == com.drawpaint.app.data.PaperPattern.LINED) 26f else 8f) * (pxPerMm ?: 1f)
    fun zoomNewLine() {
        val h = zoomBox[3] - zoomBox[1]
        zoomBox = zoomBoxAt(zoomMargin(), zoomBox[1] + h * 0.5f)
    }
    fun zoomNext() {
        val w = zoomBox[2] - zoomBox[0]
        if (zoomBox[2] >= doc.width - 1f) zoomNewLine() else zoomBox = zoomBoxAt(zoomBox[0] + w * 0.6f, zoomBox[1])
    }
    fun zoomPrev() {
        val w = zoomBox[2] - zoomBox[0]
        zoomBox = zoomBoxAt(zoomBox[0] - w * 0.6f, zoomBox[1])
    }
    fun toggleZoom() {
        if (!zoomOn) {
            zoomBox = zoomBoxAt(zoomMargin(), 20f * (pxPerMm ?: 1f))
            panel = null
            splitRef = null
        }
        zoomOn = !zoomOn
    }
    LaunchedEffect(engine, zoomOn, zoomBox) { engine?.zoomRect = if (zoomOn) zoomBox else null }
    LaunchedEffect(canvasSize, zoomFactor) { if (zoomOn) zoomBox = zoomBoxAt(zoomBox[0], zoomBox[1]) }
    LaunchedEffect(zoomOn, doc.revision, artworkId) {
        if (!zoomOn) { zoomPreview = null; return@LaunchedEffect }
        delay(250)
        engine?.snapshot(900) { bmp -> scope.launch { zoomPreview = bmp } }
    }

    // ---------------------------------------------------------------- rekaman (NT-09)
    LaunchedEffect(recActive) {
        while (true) {
            val a = recActive ?: break
            recElapsed = a.elapsedMs()
            delay(500)
        }
    }
    LaunchedEffect(recError) { recError?.let { toast(context, it); RecordingService.clearError() } }
    fun startRecording() {
        val s = note ?: return
        if (recActive != null) return
        val now = System.currentTimeMillis()
        val rec = Recording(now.toString(), recordingLabel(now), now, 0)
        val nb = s.notebook.copy(recordings = s.notebook.recordings + rec)
        DrawPaintApp.ioScope.launch { s.notebooks.save(nb) }
        s.onNotebook(nb, s.pageIndex)
        RecordingService.start(context, nb.id, rec.id, s.notebooks.audioFile(nb, rec.id))
    }
    fun stopRecording() {
        val a = recActive
        RecordingService.stop(context)
        val s = note ?: return
        if (a == null || a.notebookId != s.notebook.id) return
        val dur = a.elapsedMs()
        val nb = s.notebook.copy(recordings = s.notebook.recordings.map { if (it.id == a.recordingId) it.copy(durationMs = dur) else it })
        DrawPaintApp.ioScope.launch { s.notebooks.save(nb) }
        s.onNotebook(nb, s.pageIndex)
    }
    /** Audio dari luar menjadi rekaman buku ini. */
    fun importAudio(uri: Uri) {
        val s = note ?: return
        if (readOnly) { toast(context, tr("Kamu hanya bisa melihat buku ini")); return }
        val now = System.currentTimeMillis()
        val file = s.notebooks.audioFile(s.notebook, now.toString())
        importTask.start(tr("Mengimpor audio…"), work = { com.drawpaint.app.data.AudioImport.import(context, uri, file) { importTask.progress = it } }) { a ->
            val cur = latestNote ?: return@start
            val nb = cur.notebook.copy(recordings = cur.notebook.recordings + Recording(now.toString(), a.name, now, a.durationMs))
            DrawPaintApp.ioScope.launch { cur.notebooks.save(nb) }
            cur.onNotebook(nb, cur.pageIndex)
            panel = Panel.RECORD
            toast(context, tr("Audio %1\$s masuk ke rekaman buku ini", formatMs(a.durationMs)))
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importAudio(uri) }
    // Rekaman yang dihentikan dari notifikasi (atau saat editor tertutup) belum punya durasi: ambil dari file audionya,
    // supaya bisa ditranskrip dan ikut tersinkron.
    LaunchedEffect(note?.notebook?.id, recActive == null) {
        if (recActive != null) return@LaunchedEffect
        delay(1000) // penghentian dari editor mengisi durasinya sendiri
        val s = latestNote ?: return@LaunchedEffect
        val missing = s.notebook.recordings.filter { it.durationMs <= 0 && it.id != RecordingService.active.value?.recordingId }
        if (missing.isEmpty()) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) {
            missing.mapNotNull { r -> audioDurationMs(s.notebooks.audioFile(s.notebook, r.id)).takeIf { it > 0 }?.let { r.id to it } }.toMap()
        }
        val cur = latestNote ?: return@LaunchedEffect
        if (found.isEmpty() || cur.notebook.id != s.notebook.id) return@LaunchedEffect
        val nb = cur.notebook.copy(recordings = cur.notebook.recordings.map { r -> if (r.durationMs <= 0) r.copy(durationMs = found[r.id] ?: 0L) else r })
        DrawPaintApp.ioScope.launch { quietly { cur.notebooks.save(nb) } }
        cur.onNotebook(nb, cur.pageIndex)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true) startRecording() else toast(context, tr("Izin mikrofon dibutuhkan untuk merekam"))
    }
    fun requestRecording() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
        else micPermission.launch(perms.toTypedArray())
    }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    fun playRecording(rec: Recording, fromMs: Long = -1L) {
        val s = note ?: return
        var mp = player
        val file = s.notebooks.audioFile(s.notebook, rec.id)
        var from = fromMs
        if (playback.recordingId != rec.id || mp == null || file.length() != preparedBytes) {
            if (playback.recordingId == rec.id && mp != null && from < 0) from = mp.currentPosition.toLong()
            mp?.release()
            val fresh = MediaPlayer()
            val ok = runCatching {
                fresh.setDataSource(file.path)
                fresh.prepare()
                preparedBytes = file.length()
            }.isSuccess
            if (!ok) { fresh.release(); player = null; toast(context, tr("Rekaman tidak bisa diputar")); return }
            fresh.setOnCompletionListener { p -> playback = PlaybackState(rec.id, false, p.duration.toLong(), p.duration.toLong()) }
            player = fresh
            mp = fresh
        }
        if (from >= 0) mp.seekTo(from.toInt())
        mp.start()
        // Setelah start: mengatur kecepatan pemutar yang dijeda justru membuatnya jalan.
        runCatching { mp.playbackParams = mp.playbackParams.setSpeed(playSpeed) }
        playback = PlaybackState(rec.id, true, mp.currentPosition.toLong(), mp.duration.toLong())
    }
    fun pausePlayback() {
        player?.pause()
        playback = PlaybackState(playback.recordingId, false, playback.positionMs, playback.durationMs)
    }
    fun seekPlayback(ms: Long) {
        player?.seekTo(ms.toInt())
        playback = PlaybackState(playback.recordingId, playback.playing, ms, playback.durationMs)
    }
    fun skipPlayback(delta: Long) =
        seekPlayback(com.drawpaint.app.data.Playback.skip(player?.currentPosition?.toLong() ?: playback.positionMs, delta, playback.durationMs))
    fun changeSpeed(v: Float) {
        playSpeed = v
        settings.playbackSpeed = v
        val mp = player ?: return
        if (playback.playing) runCatching { mp.playbackParams = mp.playbackParams.setSpeed(v) }
            .onFailure { toast(context, tr("Kecepatan ini tidak didukung perangkat ini")) }
    }
    // Bagian hening rekaman yang sedang diputar; null = belum diketahui.
    fun changeSkipSilence(on: Boolean) { skipSilence = on; settings.skipSilence = on }
    LaunchedEffect(playback.recordingId, preparedBytes, skipSilence) {
        quiet = null
        val s = note
        val id = playback.recordingId
        if (!skipSilence || s == null || id == null) return@LaunchedEffect
        val file = s.notebooks.audioFile(s.notebook, id)
        quiet = withContext(Dispatchers.IO) {
            val job = coroutineContext[kotlinx.coroutines.Job]
            try { com.drawpaint.app.data.Silence.load(context.cacheDir, file) { job?.isActive != false } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        }
    }
    fun closePlayer() { player?.release(); player = null; playback = PlaybackState() }
    LaunchedEffect(playback.playing) {
        var skippedTo = -1L; var skippedAt = 0L
        while (playback.playing) {
            val gaps = quiet?.takeIf { skipSilence && it.isNotEmpty() }
            delay(if (gaps != null) 100 else 250)
            val mp = player ?: break
            if (gaps != null && mp.isPlaying) com.drawpaint.app.data.Silence.skipFrom(gaps, mp.currentPosition.toLong())?.let {
                // Lompatan berjalan di latar: posisi lama masih bisa terbaca sebentar, jangan diulang.
                val t = android.os.SystemClock.elapsedRealtime()
                if (it != skippedTo || t - skippedAt > 1000) { mp.seekTo(it, MediaPlayer.SEEK_CLOSEST); skippedTo = it; skippedAt = t }
            }
            playback = PlaybackState(playback.recordingId, mp.isPlaying, mp.currentPosition.toLong(), mp.duration.toLong())
        }
    }
    LaunchedEffect(note?.notebook?.recordings, panel, tapToPlay, playback.recordingId) {
        val s = note ?: return@LaunchedEffect
        if (panel == Panel.RECORD || tapToPlay || playback.recordingId != null) marks = withContext(Dispatchers.IO) { s.notebooks.marks(s.notebook) }
    }
    LaunchedEffect(engine, tapToPlay, marks, artworkId, placingComment) {
        val e = engine ?: return@LaunchedEffect
        if (placingComment && note != null) {
            // Taruh komentar: ketukan berikutnya (pen atau jari) menentukan titiknya.
            e.tapHandler = fun(x: Float, y: Float) {
                val s = note ?: return
                placingComment = false
                newCommentAt = s.pageId to floatArrayOf(x, y)
            }
            return@LaunchedEffect
        }
        e.tapHandler = if (!tapToPlay || note == null) null else fun(x: Float, y: Float) {
            val s = note
            val pad = 3f * s.pxPerMm
            val hit = marks.filter { it.pageId == s.pageId && it.contains(x, y, pad) }.minByOrNull { (it.r - it.l) * (it.b - it.t) }
            val rec = hit?.let { h -> s.notebook.recordings.firstOrNull { it.id == h.recordingId } }
            if (hit == null || rec == null) toast(context, tr("Tidak ada tulisan yang direkam di titik ini"))
            else playRecording(rec, maxOf(0L, hit.timeMs - 2000L))
        }
    }

    /** Dipanggil engine setiap goresan selesai. */
    fun onStroke(b: FloatArray) {
        val s = note ?: return
        val a = RecordingService.active.value
        if (a != null && a.notebookId == s.notebook.id) {
            val m = AudioMark(a.recordingId, a.elapsedMs(), s.pageId, b[0], b[1], b[2], b[3])
            marks = marks + m
            DrawPaintApp.ioScope.launch { quietly { s.notebooks.appendMark(s.notebook.id, m) } }
        }
        if (zoomOn && zoomAuto) {
            val w = zoomBox[2] - zoomBox[0]
            if (b[2] > zoomBox[0] + w * 0.8f) zoomNext()
        }
    }

    // ---------------------------------------------------------------- halaman
    fun goToPage(i: Int) {
        val s = note ?: return
        if (i !in s.notebook.pages.indices || i == s.pageIndex) return
        leaveAfterSave { s.onPage(i) }
    }
    // Putar ulang tulisan: sorot tulisan pada detik yang sedang diputar dan pindah ke halamannya.
    LaunchedEffect(engine, playback.recordingId, playback.positionMs, playback.playing, marks, note?.pageId, followPlayback) {
        val e = engine ?: return@LaunchedEffect
        val s = note
        val rid = playback.recordingId
        if (s == null || rid == null || !followPlayback) { e.setPlaybackBoxes(emptyList()); return@LaunchedEffect }
        val cur = Replay.current(marks, rid, playback.positionMs)
        if (playback.playing && cur != null && cur != lastFollowed) {
            lastFollowed = cur
            val idx = s.notebook.pages.indexOf(cur.pageId)
            if (cur.pageId != s.pageId && idx >= 0) { e.setPlaybackBoxes(emptyList()); goToPage(idx); return@LaunchedEffect }
        }
        e.setPlaybackBoxes(Replay.active(marks, rid, s.pageId, playback.positionMs).map { floatArrayOf(it.l, it.t, it.r, it.b) })
    }
    // Tautan antarhalaman: bergaris bawah di halaman ini; ketuk dengan jari untuk melompat.
    // Komentar: tandanya digambar di halaman; ketuk dengan jari untuk membuka utasnya.
    LaunchedEffect(engine, tapes, revealedTapes, note?.pageId) {
        val e = engine ?: return@LaunchedEffect
        val s = note
        e.setTapes(if (s == null) emptyList() else com.drawpaint.app.data.Tapes.on(tapes, s.pageId).map {
            com.drawpaint.app.engine.PaintEngine.TapeView(it.l, it.t, it.r, it.b, it.color, it.id in revealedTapes)
        })
    }
    LaunchedEffect(engine, note?.notebook?.links, note?.pageId, comments, showResolvedComments, tapes) {
        val e = engine ?: return@LaunchedEffect
        val s = note
        if (s == null) { e.setLinkBoxes(emptyList()); e.setCommentPins(emptyList(), 0f); e.fingerTapHandler = null; return@LaunchedEffect }
        e.setLinkBoxes(PageLinks.on(s.notebook, s.pageId).map { it.box() })
        val threads = Comments.threads(comments)
        e.setCommentPins(threads.filter { it.root.pageId == s.pageId && (showResolvedComments || !it.root.resolved) }
            .map { floatArrayOf(it.root.x, it.root.y) }, COMMENT_PIN_MM * s.pxPerMm)
        e.fingerTapHandler = fun(x: Float, y: Float): Boolean {
            val cur = note ?: return false
            // Selotip paling atas: ketuk untuk membuka/menutup.
            com.drawpaint.app.data.Tapes.hit(tapes, cur.pageId, x, y)?.let { t ->
                revealedTapes = if (t.id in revealedTapes) revealedTapes - t.id else revealedTapes + t.id
                return true
            }
            Comments.hit(threads, cur.pageId, x, y, COMMENT_PIN_MM * cur.pxPerMm, showResolvedComments)?.let { openCommentId = it.root.id; return true }
            val hit = PageLinks.hit(cur.notebook, cur.pageId, x, y, 3f * cur.pxPerMm) ?: return false
            val idx = cur.notebook.pages.indexOf(hit.target)
            if (idx < 0) return false
            goToPage(idx)
            return true
        }
    }
    fun changeNotebook(op: (com.drawpaint.app.data.Notebook) -> Pair<com.drawpaint.app.data.Notebook, Int>, saveFirst: Boolean = true) {
        val s = note ?: return
        val run: () -> Unit = {
            DrawPaintApp.ioScope.launch {
                val r = runCatching { op(s.notebook) }
                withContext(Dispatchers.Main) {
                    r.onSuccess { (nb, idx) -> pageRefresh++; s.onNotebook(nb, idx.coerceIn(0, nb.pages.lastIndex)) }
                        .onFailure { toast(context, tr("Gagal: %1\$s", it.message)) }
                }
            }
        }
        if (saveFirst) leaveAfterSave { run() } else { unsaved = false; run() }
    }

    // Permintaan dari notifikasi komentar atau catatan cepat.
    LaunchedEffect(note?.request, sync, loadedPage != null) {
        val r = note?.request ?: return@LaunchedEffect
        if (loadedPage == null) return@LaunchedEffect
        when (r) {
            is NoteRequest.Blank -> changeNotebook({ nb -> com.drawpaint.app.data.QuickNote.prepare(store, note.notebooks, settings).takeIf { it.first.id == nb.id } ?: (nb to nb.pages.lastIndex) })
            is NoteRequest.Audio -> importAudio(r.uri)
            is NoteRequest.Thread -> {
                if (sync == null) return@LaunchedEffect
                // Komentar dan halamannya baru ada setelah buku ini tersinkron.
                val found = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                    sync.comments.map { all -> all.firstOrNull { it.id == r.threadId && it.pageId in latestNote?.notebook?.pages.orEmpty() } }.filterNotNull().first()
                }
                if (found == null) toast(context, tr("Komentar itu tidak ditemukan"))
                else {
                    val idx = latestNote?.notebook?.pages?.indexOf(found.pageId) ?: -1
                    if (idx >= 0 && idx != latestNote?.pageIndex) saveRef { latestNote?.onPage?.invoke(idx) }
                    openCommentId = found.id
                }
            }
        }
        latestNote?.onRequestDone?.invoke()
    }

    // ---------------------------------------------------------------- PDF & print (NT-07)
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val f = pendingPdf ?: return@rememberLauncherForActivityResult
        pendingPdf = null
        if (uri == null) return@rememberLauncherForActivityResult
        DrawPaintApp.ioScope.launch {
            val r = runCatching { context.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } } }
            withContext(Dispatchers.Main) { toast(context, if (r.isSuccess) tr("PDF tersimpan") else tr("Gagal menyimpan PDF")) }
        }
    }
    fun buildPdf(allPages: Boolean, only: List<String>? = null, then: (File, Int) -> Unit) {
        busy = tr("Membuat PDF…")
        val pages = only ?: if (note != null && allPages) note.notebook.pages else listOf(artworkId)
        val dpi = note?.paper?.dpi ?: 300
        val name = if (note != null && allPages) note.notebook.name else artworkName
        saveNow {
            DrawPaintApp.ioScope.launch {
                val r = runCatching {
                    val f = Exporter.exportFile(context, name, "pdf")
                    f.outputStream().use { PdfExport.write(store, pages, dpi, it) }
                    f
                }
                withContext(Dispatchers.Main) {
                    busy = null
                    r.onSuccess { then(it, pages.size) }.onFailure { toast(context, tr("Gagal membuat PDF: %1\$s", it.message)) }
                }
            }
        }
    }
    // Sisipkan halaman dari PDF, PowerPoint, atau Word setelah halaman ini.
    fun insertDoc(uri: Uri) {
        if (note == null) return
        leaveAfterSave {
            importTask.start(tr("Membaca dokumen…"), work = { say ->
                com.drawpaint.app.data.cloud.DocImport.open(context, com.drawpaint.app.data.cloud.Cloud.get(context), uri, say).use { doc ->
                    // Dibaca setelah dokumennya siap: selama itu buku bersama bisa berubah oleh anggota lain.
                    val s = withContext(Dispatchers.Main) { latestNote } ?: throw kotlinx.coroutines.CancellationException()
                    val before = s.notebook.pages.size
                    val (nb, first) = PdfImport.insertPages(context, store, s.notebooks, s.notebook, s.pageIndex, doc.uri) { done, total ->
                        importTask.progress = done.toFloat() / total
                        say(tr("Menyisipkan halaman %1\$s dari %2\$s…", done, total))
                    }
                    Triple(nb, first, nb.pages.size - before)
                }
            }) { (nb, first, added) ->
                pageRefresh++
                toast(context, tr("%1\$s halaman disisipkan", added))
                latestNote?.onNotebook?.invoke(nb, first)
            }
        }
    }
    val insertPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) insertDoc(uri) }
    val scanInsert = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        com.drawpaint.app.data.DocScanner.pdf(res.data)?.let { insertDoc(it) }
    }
    fun savePdf(all: Boolean) = buildPdf(all) { f, _ -> pendingPdf = f; createPdf.launch(f.name) }
    fun sharePdf(all: Boolean) = buildPdf(all) { f, _ -> context.startActivity(Exporter.shareFile(context, f, "application/pdf")) }
    fun pagesPdf(ids: List<String>, share: Boolean) = buildPdf(true, ids) { f, _ ->
        if (share) context.startActivity(Exporter.shareFile(context, f, "application/pdf")) else { pendingPdf = f; createPdf.launch(f.name) }
    }
    /** Posisi halaman yang dibuka setelah [gone] dikeluarkan dari buku. */
    fun indexAfter(nb: com.drawpaint.app.data.Notebook, gone: List<String>, pageId: String): Int {
        val at = nb.pages.indexOf(pageId).coerceAtLeast(0)
        return at - nb.pages.take(at).count { it in gone }
    }
    fun deletePages(ids: List<String>) {
        val s = note ?: return
        // Disimpan dulu: halaman di Sampah harus berisi tulisan terakhir.
        changeNotebook({ nb -> s.notebooks.deletePages(nb, ids) to indexAfter(nb, ids, s.pageId) })
        toast(context, tr("%1\$s halaman dipindah ke Sampah", ids.size))
    }
    fun sendPages(ids: List<String>, target: PageTarget, move: Boolean) {
        val s = note ?: return
        busy = if (move) tr("Memindahkan halaman…") else tr("Menyalin halaman…")
        saveNow {
            DrawPaintApp.ioScope.launch {
                val r = runCatching {
                    // Tulisan teman digambar saat halamannya dibuka; tanpa itu, salinannya tidak lengkap.
                    val waiting = s.notebook.pages.filter { it in ids && com.drawpaint.app.data.cloud.PendingOps.has(store, it) }
                    require(waiting.isEmpty()) { tr("Ada tulisan teman yang belum dimuat di hal. %1\$s. Buka halaman itu sekali, lalu ulangi.",
                        waiting.joinToString(", ") { (s.notebook.pages.indexOf(it) + 1).toString() }) }
                    val to = target.notebookId?.let { s.notebooks.load(it) } ?: s.notebooks.createEmpty(target.newName.orEmpty(), s.notebook.paper)
                    val fresh = s.notebooks.load(s.notebook.id).copy(pages = s.notebook.pages)
                    try {
                        if (move) com.drawpaint.app.data.PageTransfer.move(store, s.notebooks, fresh, ids, to)
                        else fresh to com.drawpaint.app.data.PageTransfer.copy(store, s.notebooks, fresh, ids, to)
                    } catch (e: Exception) {
                        if (target.notebookId == null) s.notebooks.discard(to) // buku baru yang batal terisi
                        throw e
                    }
                }
                withContext(Dispatchers.Main) {
                    busy = null
                    r.onSuccess { (left, to) ->
                        toast(context, if (move) tr("%1\$s halaman dipindah ke \"%2\$s\"", ids.size, to.name) else tr("%1\$s halaman disalin ke \"%2\$s\"", ids.size, to.name))
                        if (move) { pageRefresh++; s.onNotebook(left, indexAfter(s.notebook, ids, s.pageId).coerceIn(0, left.pages.lastIndex)) }
                    }.onFailure { toast(context, tr("Gagal: %1\$s", it.message)) }
                }
                // Buku tujuan di cloud: kirim sekarang kalau bisa; kalau tidak, saat sinkron atau dibuka.
                val cloud = com.drawpaint.app.data.cloud.Cloud.get(context)
                r.getOrNull()?.let { (_, to) ->
                    if (cloud.account.signedIn) quietly { com.drawpaint.app.data.cloud.CloudSync.pushNewPages(cloud, store, s.notebooks, to.id) }
                }
            }
        }
    }
    fun printDoc(all: Boolean) = buildPdf(all) { f, n -> printPdf(context, f, f.nameWithoutExtension, n) }

    // Mode presentasi: layar penuh, pen jadi laser. Kembali ke halaman terakhir yang dipresentasikan.
    val presenting = presentFrom
    val presentNote = note
    if (presenting != null && presentNote != null) {
        PresentationScreen(store, presentNote.notebook.pages, presenting, presentNote.notebook.name, tapes) { last ->
            presentFrom = null
            goToPage(last)
        }
    }

    BackHandler {
        when {
            doc.placingImage -> engine?.cancelPlace()
            doc.transforming -> { engine?.cancelTransform(); if (tool == Tool.TRANSFORM) tool = Tool.BRUSH }
            doc.filtering -> { engine?.cancelFilter(); panel = null }
            panel != null -> panel = null
            zoomOn -> zoomOn = false
            else -> saveNow { onBack() }
        }
    }

    val listener = remember {
        object : PaintEngine.Listener {
            override fun onColorPicked(color: Int) { colorSetter(color) }
            override fun onMessage(text: String) { toast(context, text) }
            override fun onToolChanged(tool: Tool) { toolSetter(tool) }
            override fun onStrokeCommitted(bounds: FloatArray) { strokeSetter(bounds) }
            override fun onStrokeFinished(stroke: Stroke, replayable: Boolean) { strokeFinished(stroke, replayable) }
            override fun onPenUsed() {
                if (settings.penSeen) return
                settings.penSeen = true
                if (settings.fingerDrawsChosen) return
                prefs = prefs.copy(fingerDraws = false)
                toast(context, tr("Pen terdeteksi: jari sekarang menggeser halaman. Bisa diubah di Pengaturan."))
            }
            var strokeSetter: (FloatArray) -> Unit = {}
            var strokeFinished: (Stroke, Boolean) -> Unit = { _, _ -> }
            var colorSetter: (Int) -> Unit = {}
            var toolSetter: (Tool) -> Unit = {}
        }
    }
    listener.colorSetter = { color = it }
    listener.toolSetter = { tool = it }
    listener.strokeSetter = { b -> onStroke(b) }
    listener.strokeFinished = { s, replayable ->
        if (sync != null && loadedPage == artworkId) sync.onLocalStroke(artworkId, s, doc.layers.firstOrNull { it.id == s.layerId }?.name, replayable)
    }

    val layerActions = remember(engine) {
        object : LayerActions {
            override fun add(type: LayerType) { engine?.addLayer(type) }
            override fun addAdjust(type: FilterType) { engine?.addLayer(LayerType.ADJUST, Adjustment.defaults(type)) }
            override fun delete(ids: List<String>) { engine?.deleteLayers(ids) }
            override fun duplicate(id: String) { engine?.duplicateLayer(id) }
            override fun move(ids: List<String>, delta: Int) { engine?.moveLayers(ids, delta) }
            override fun select(id: String) { engine?.setActiveLayer(id) }
            override fun rename(id: String, name: String) { engine?.renameLayer(id, name) }
            override fun props(cmd: Command.SetLayerProps) { engine?.setLayerProps(cmd) }
            override fun clear(id: String) { engine?.clearLayer(id) }
            override fun addMask(id: String) { engine?.addMask(id) }
            override fun removeMask(id: String, apply: Boolean) { engine?.removeMask(id, apply) }
            override fun editMask(on: Boolean) { engine?.setMaskEdit(on) }
            override fun group(ids: List<String>, name: String) { engine?.groupLayers(ids, name) }
            override fun ungroup(groupId: String) { engine?.ungroup(groupId) }
            override fun groupProps(cmd: Command.SetGroupProps) { engine?.setGroupProps(cmd) }
            override fun mergeDown(id: String) { engine?.mergeDown(id) }
            override fun merge(ids: List<String>) { engine?.mergeLayers(ids) }
            override fun flatten() { engine?.flatten() }
        }
    }
    val inkIsVector = doc.layers.any {
        it.type == com.drawpaint.app.engine.LayerType.VECTOR && (it.id == doc.activeLayerId || (noteMode && it.name in WRITING_LAYERS))
    }
    val selectionActions = remember(engine, inkIsVector, color) {
        object : SelectionActions {
            override val recolorStrokes: (() -> Unit)? = if (!inkIsVector) null else ({
                engine?.recolorSelectedStrokes(color) { n ->
                    toast(context, if (n == 0) tr("Tidak ada goresan di dalam seleksi (pilih dulu tulisannya)") else tr("%1\$s goresan diwarnai ulang", n))
                }
            })
            override fun selectAll() { engine?.selectAll() }
            override fun deselect() { engine?.deselect() }
            override fun invert() { engine?.invertSelection() }
            override fun layerContent() { engine?.selectLayerContent() }
            override fun crop() { engine?.cropToSelection() }
            override fun clearInside() { engine?.clearSelected() }
            override fun fillInside() { engine?.fillSelection() }
        }
    }

    // Salin tulisan terpilih supaya bisa ditempel di halaman atau buku lain.
    fun copySelection(cut: Boolean) {
        val e = engine ?: return
        e.copySelected(pxPerMm) { clip ->
            if (clip == null) { toast(context, tr("Tidak ada tulisan di dalam seleksi")); return@copySelected }
            InkClipboard.put(clip)
            if (cut) e.clearSelected()
            e.deselect()
            if (tool == Tool.SELECT) { tool = Tool.BRUSH; if (panel == Panel.SELECT) panel = null }
        }
    }
    fun pasteInk() {
        val e = engine ?: return
        val clip = InkClipboard.clip ?: return
        if (doc.placingImage || !doc.ready) return
        if (!e.beginPaste(clip, pxPerMm)) { toast(context, tr("Tidak bisa menempel di halaman ini: layernya terkunci atau disembunyikan")); return }
        InkClipboard.dismiss()
        panel = null
        if (clip.image == null) tool = Tool.TRANSFORM else { placeName = tr("Tulisan"); placeOpacity = 1f }
    }

    // Brush yang sedang diatur slider cepat, tergantung alat.
    val activeBrush = when (tool) {
        Tool.ERASER -> eraser
        Tool.SMUDGE -> smudge
        Tool.BLUR -> blurBrush
        else -> brush
    }
    val setActiveBrush: (BrushSettings) -> Unit = { b ->
        when (tool) {
            Tool.ERASER -> eraser = b
            Tool.SMUDGE -> smudge = b
            Tool.BLUR -> blurBrush = b
            else -> brush = b.copy(color = color)
        }
        settings.setBrushSize(b.id, b.size)
        settings.setBrushFlow(b.id, b.flow)
    }
    fun togglePanel(p: Panel) { panel = if (panel == p) null else p }
    /** Ketukan pertama memilih alat, ketukan kedua membuka/menutup panel opsinya. */
    fun pickTool(t: Tool, p: Panel?) {
        if (tool == t) { if (p != null) togglePanel(p) } else { tool = t; if (panel != null && p != null) panel = p }
    }
    fun applyWorkspace(ws: Workspace) {
        prefs = prefs.copy(toolbar = ws.toolbar); prefs.save(settings)
        (BrushPresets.byId(ws.brushId) ?: customBrushes.firstOrNull { it.id == ws.brushId })?.let {
            brush = presetWithSaved(it).copy(color = color); settings.lastBrushId = it.id
        }
        guides = guides.copy(stabilizer = ws.stabilizer, stabilizerStrength = ws.stabilizerStrength, quickShape = ws.quickShape)
        tool = Tool.BRUSH
        toast(context, "Workspace ${ws.name}")
    }

    fun action(id: String): Action? = when (id) {
        "gallery" -> Action("gallery", tr("Rak")) { leaveAfterSave { onBack() } }
        "share" -> note?.onShare?.let { open -> Action("share", tr("Bagikan")) { saveNow { open() } } }
        "search" -> if (note != null) Action("search", tr("Cari"), selected = showSearch) { saveNow { showSearch = true } } else null
        "totext" -> if (note != null) Action("totext", tr("Ke teks"), selected = toText) {
            saveNow { toTextSelection = engine?.selectionSnapshot(); toText = true }
        } else null
        "brush" -> Action("brush", "Brush", selected = tool == Tool.BRUSH) { pickTool(Tool.BRUSH, Panel.BRUSH) }
        "eraser" -> Action("eraser", tr("Penghapus"), selected = tool == Tool.ERASER) {
            pickTool(Tool.ERASER, Panel.BRUSH)
            if (noteMode) layerNamed(if (eraseHighlight) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) }
        }
        "smudge" -> Action("smudge", "Smudge", selected = tool == Tool.SMUDGE) { pickTool(Tool.SMUDGE, Panel.BRUSH) }
        "blur" -> Action("blur", "Blur", selected = tool == Tool.BLUR) { pickTool(Tool.BLUR, Panel.BRUSH) }
        "eyedropper" -> Action("eyedropper", tr("Pipet"), selected = tool == Tool.EYEDROPPER) { tool = if (tool == Tool.EYEDROPPER) Tool.BRUSH else Tool.EYEDROPPER }
        "color" -> Action("color", tr("Warna"), selected = panel == Panel.COLOR, colorDot = color) { togglePanel(Panel.COLOR) }
        "layers" -> Action("layers", "Layer", selected = panel == Panel.LAYERS) { togglePanel(Panel.LAYERS) }
        "select" -> Action("select", tr("Seleksi"), selected = tool == Tool.SELECT) {
            // Yang dipilih di catatan adalah tulisan, bukan stabilo atau kertas.
            if (noteMode && tool != Tool.SELECT) layerNamed(NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) }
            pickTool(Tool.SELECT, Panel.SELECT)
        }
        "transform" -> Action("transform", "Transform", selected = tool == Tool.TRANSFORM) {
            tool = Tool.TRANSFORM
            if (!doc.transforming) engine?.beginTransform()
        }
        "fill" -> Action("fill", tr("Isi"), selected = tool == Tool.FILL) { pickTool(Tool.FILL, Panel.FILL) }
        "gradient" -> Action("gradient", tr("Gradien"), selected = tool == Tool.GRADIENT) { pickTool(Tool.GRADIENT, Panel.GRADIENT) }
        "shape" -> Action("shape", tr("Bentuk"), selected = tool == Tool.SHAPE) { pickTool(Tool.SHAPE, Panel.SHAPE) }
        "liquify" -> Action("liquify", "Liquify", selected = tool == Tool.LIQUIFY) { pickTool(Tool.LIQUIFY, Panel.LIQUIFY) }
        "vector" -> Action("vector", tr("Vektor"), selected = tool == Tool.VECTOR_EDIT) { pickTool(Tool.VECTOR_EDIT, Panel.VECTOR) }
        "text" -> Action("text", tr("Teks")) { showText = true }
        "tape" -> if (note != null) Action("tape", tr("Selotip"), selected = showTape) { showTape = true } else null
        "cards" -> if (note != null) Action("cards", tr("Kartu"), selected = showCards || reviewQueue != null) { showCards = true } else null
        "split" -> if (note != null) Action("split", tr("Berdampingan"), selected = splitRef != null) {
            if (splitRef != null) splitRef = null
            else { zoomOn = false; splitRef = SplitView.initial(note.notebook, note.pageIndex) }
        } else null
        "paste" -> if (InkClipboard.clip != null && !readOnly) Action("paste", tr("Tempel tulisan")) { pasteInk() } else null
        "focus" -> if (note != null) Action("focus", tr("Timer fokus"), selected = focusState != null) { showFocus = true } else null
        "stickers" -> Action("stickers", tr("Stiker")) {
            if (readOnly) toast(context, tr("Kamu hanya bisa melihat buku ini")) else showStickers = true
        }
        "guides" -> Action("guides", tr("Alat bantu"), selected = panel == Panel.GUIDES) { togglePanel(Panel.GUIDES) }
        "adjust" -> Action("adjust", "Filter", selected = panel == Panel.ADJUST) {
            if (panel == Panel.ADJUST) { engine?.cancelFilter(); panel = null }
            else if (engine?.beginFilter() == true) panel = Panel.ADJUST
            else toast(context, tr("Pilih layer gambar dulu"))
        }
        "import" -> Action("import", tr("Impor"), menu = MenuKind.IMPORT) { importMenu = true }
        "export" -> Action("export", tr("Ekspor"), menu = MenuKind.EXPORT) { exportMenu = true }
        "reference" -> Action("reference", tr("Referensi"), selected = reference != null) {
            if (reference == null) pickImage(PickTarget.REFERENCE) else reference = null
        }
        "undo" -> Action("undo", tr("Urungkan"), enabled = doc.canUndo) { engine?.undo() }
        "redo" -> Action("redo", tr("Ulangi"), enabled = doc.canRedo) { engine?.redo() }
        "settings" -> Action("settings", tr("Pengaturan"), selected = panel == Panel.SETTINGS) { togglePanel(Panel.SETTINGS) }
        "pen" -> Action("pen", tr("Pulpen"), selected = tool == Tool.BRUSH && brush.id == BrushPresets.notePen.id) { pickNotePen(BrushPresets.notePen) }
        "pencil" -> Action("pencil", tr("Pensil"), selected = tool == Tool.BRUSH && brush.id == BrushPresets.notePencil.id) { pickNotePen(BrushPresets.notePencil) }
        "brushpen" -> Action("brushpen", "Brush pen", selected = tool == Tool.BRUSH && brush.id == BrushPresets.noteBrushPen.id) { pickNotePen(BrushPresets.noteBrushPen) }
        "highlighter" -> Action("highlighter", tr("Stabilo"), selected = tool == Tool.BRUSH && brush.id == BrushPresets.highlighter.id) { pickNotePen(BrushPresets.highlighter) }
        "image" -> Action("image", tr("Gambar")) { pickImage(PickTarget.CROP) }
        "zoombox" -> Action("zoombox", tr("Zoom tulis"), selected = zoomOn) { toggleZoom() }
        "record" -> Action("record", tr("Rekam"), selected = panel == Panel.RECORD, tint = if (recActive != null) RecordingDot else null) {
            if (note == null) toast(context, tr("Rekaman tersedia di buku catatan")) else togglePanel(Panel.RECORD)
        }
        "comments" -> if (note != null) Action("comments", tr("Komentar"), selected = panel == Panel.COMMENTS || placingComment) {
            if (sync == null) toast(context, tr("Komentar tersedia di buku yang dibagikan (Bagikan → buat buku bersama)"))
            else togglePanel(Panel.COMMENTS)
        } else null
        "pages" -> Action("pages", tr("Semua halaman"), selected = panel == Panel.PAGES) {
            if (note != null) togglePanel(Panel.PAGES)
        }
        else -> null
    }
    val baseToolbar = if (noteMode) prefs.noteToolbar else prefs.toolbar
    val toolbar = baseToolbar.takeIf { "settings" in it } ?: (baseToolbar + "settings")
    val available = if (noteMode) AppSettings.NOTE_ACTIONS else AppSettings.ALL_ACTIONS
    val shownActions = available.mapNotNull(::action).associateBy { it.id }
    val activeToolId = shownActions.values.firstOrNull { it.selected && it.id in ToolLayout.DRAW_TOOLS }?.id

    val menus: @Composable (MenuKind) -> Unit = { kind ->
        when (kind) {
            MenuKind.IMPORT -> DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                if (InkClipboard.clip != null && !readOnly) {
                    DropdownMenuItem(text = { Text(tr("Tempel tulisan yang disalin")) }, onClick = { importMenu = false; pasteInk() })
                    HorizontalDivider()
                }
                DropdownMenuItem(text = { Text(tr("Dari galeri")) }, onClick = { importMenu = false; pickImage(PickTarget.PLACE) })
                DropdownMenuItem(text = { Text(tr("Dari galeri + potong")) }, onClick = { importMenu = false; pickImage(PickTarget.CROP) })
                DropdownMenuItem(text = { Text(tr("Beberapa gambar (jadi layer)")) }, onClick = {
                    importMenu = false
                    multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
                DropdownMenuItem(text = { Text(tr("Ambil foto")) }, onClick = {
                    importMenu = false
                    val uri = Exporter.cameraUri(context)
                    cameraUri = uri
                    camera.launch(uri)
                })
                DropdownMenuItem(text = { Text(tr("Tempel gambar dari clipboard")) }, onClick = { importMenu = false; importClipboard() })
                DropdownMenuItem(text = { Text(tr("Gambar referensi melayang")) }, onClick = { importMenu = false; pickImage(PickTarget.REFERENCE) })
            }
            MenuKind.EXPORT -> DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                val documents: @Composable () -> Unit = {
                    if (noteMode) {
                        DropdownMenuItem(text = { Text(tr("Simpan PDF semua halaman…")) }, onClick = { exportMenu = false; savePdf(true) })
                        DropdownMenuItem(text = { Text(tr("Bagikan PDF (GoodNotes, WA, Drive…)")) }, onClick = { exportMenu = false; sharePdf(true) })
                        DropdownMenuItem(text = { Text(tr("Simpan PDF halaman ini…")) }, onClick = { exportMenu = false; savePdf(false) })
                        DropdownMenuItem(text = { Text(tr("Print semua halaman")) }, onClick = { exportMenu = false; printDoc(true) })
                    } else {
                        DropdownMenuItem(text = { Text(tr("Simpan PDF…")) }, onClick = { exportMenu = false; savePdf(false) })
                        DropdownMenuItem(text = { Text("Print") }, onClick = { exportMenu = false; printDoc(false) })
                    }
                }
                // Catatan paling sering dibagikan sebagai PDF; karya sebagai gambar.
                if (noteMode) { documents(); HorizontalDivider() }
                DropdownMenuItem(text = { Text(tr("Simpan PNG ke galeri")) }, onClick = { exportMenu = false; exportImage(false, false) })
                DropdownMenuItem(text = { Text(tr("Simpan PNG transparan")) }, onClick = { exportMenu = false; exportImage(false, true) })
                DropdownMenuItem(text = { Text(tr("Simpan JPG ke galeri")) }, onClick = { exportMenu = false; exportImage(false, false, jpeg = true) })
                DropdownMenuItem(text = { Text(tr("Bagikan PNG")) }, onClick = { exportMenu = false; exportImage(true, false) })
                HorizontalDivider()
                DropdownMenuItem(text = { Text(tr("Simpan PSD (berlayer)…")) }, onClick = { exportMenu = false; saveLayeredFile(FileKind.PSD) })
                DropdownMenuItem(text = { Text(tr("Simpan ORA (berlayer)…")) }, onClick = { exportMenu = false; saveLayeredFile(FileKind.ORA) })
                DropdownMenuItem(text = { Text(tr("Bagikan PSD")) }, onClick = { exportMenu = false; shareLayeredFile(FileKind.PSD) })
                HorizontalDivider()
                if (!noteMode) { documents(); HorizontalDivider() }
                DropdownMenuItem(text = { Text(tr("Timelapse video…")) }, onClick = {
                    exportMenu = false
                    scope.launch { timelapseFrames = withContext(Dispatchers.IO) { store.timelapseFrames(artworkId).size } }
                })
            }
        }
    }

    // ================================================================ layout
    BoxWithConstraints(Modifier.fillMaxSize().background(AppBackground)) {
    val expanded = maxWidth >= 600.dp
    // Bar atas hanya memuat semua tombolnya kalau cukup lebar; selain itu pindah ke "Lainnya".
    val wideTop = maxWidth >= 840.dp
    val slots = if (expanded) ((maxHeight - 52.dp - 16.dp + 4.dp) / 60.dp).toInt() - 1 else ((maxWidth - 16.dp) / 64.dp).toInt() - 1
    val split = ToolLayout.split(toolbar, shownActions.keys.toList(), wideTop, slots, activeToolId, roomy = maxWidth >= 390.dp)
    val paletteColors = palettes.firstOrNull { it.id == activePaletteId }?.colors.orEmpty()
    /** Pen catatan aktif: tebal dan warna dipilih dari bar cepat, bukan slider. */
    val quickPen = noteMode && !readOnly && tool == Tool.BRUSH && QuickPen.isQuick(brush.id) && pxPerMm != null
    /** Alat yang tidak memakai ukuran brush: tampilkan cara memakainya, bukan slider. */
    val toolHint = when (tool) {
        Tool.SELECT -> when (toolOptions.selectShape) {
            SelectShape.LASSO -> if (noteMode) tr("Lingkari tulisan untuk memilihnya") else tr("Lingkari area yang mau dipilih")
            SelectShape.WAND -> tr("Ketuk warna yang mau dipilih")
            SelectShape.BRUSH -> tr("Sapukan kuas di area yang mau dipilih")
            else -> tr("Tarik kotak di sekeliling area yang mau dipilih")
        }
        Tool.EYEDROPPER -> tr("Ketuk warna yang mau diambil")
        Tool.FILL -> tr("Ketuk area yang mau diwarnai")
        Tool.GRADIENT -> tr("Tarik garis untuk arah gradien")
        Tool.TRANSFORM -> tr("Geser untuk memindahkan, cubit untuk ukuran dan putaran")
        Tool.VECTOR_EDIT -> tr("Ketuk goresan yang mau diubah")
        else -> null
    }
    // Tindakan untuk area terpilih; muncul menggantikan petunjuk begitu ada seleksi.
    val selecting = tool == Tool.SELECT && doc.selectionActive && !doc.transforming
    val selectionBar: @Composable (Modifier) -> Unit = { mod ->
        SelectionBar(listOfNotNull(
            if (readOnly) null else Action("transform", tr("Pindah")) { tool = Tool.TRANSFORM; engine?.beginTransform() },
            Action("copy", tr("Salin")) { copySelection(cut = false) },
            if (readOnly) null else Action("cut", tr("Potong")) { copySelection(cut = true) },
            if (noteMode) selectionActions.recolorStrokes?.let { Action("color", tr("Warnai"), colorDot = color, onClick = it) }
            else Action("fill", tr("Isi")) { selectionActions.fillInside() },
            if (noteMode) action("totext") else null,
            if (noteMode) action("tape") else null,
            if (noteMode) action("cards") else null,
            Action("delete", tr("Hapus"), tint = Danger) { selectionActions.clearInside(); if (noteMode) selectionActions.deselect() },
            Action("close", tr("Batal")) { selectionActions.deselect() },
        ), mod)
    }
    // Di catatan, seleksi yang tertinggal akan memotong tulisan berikutnya tanpa terlihat sebabnya.
    LaunchedEffect(tool, noteMode) {
        if (noteMode && (tool == Tool.BRUSH || tool == Tool.ERASER || tool == Tool.SHAPE)) engine?.deselect()
    }
    val quickPenBar: @Composable (Modifier) -> Unit = { m ->
        QuickPenBar(
            brushId = brush.id, sizeMm = brush.size / (pxPerMm ?: 1f), color = color, ink = note?.paper?.color?.ink ?: color, palette = paletteColors,
            onWidth = { setActiveBrush(brush.copy(size = it * (pxPerMm ?: 1f))) }, onColor = { color = it },
            onMoreColors = { togglePanel(Panel.COLOR) }, onOptions = { togglePanel(Panel.BRUSH) }, modifier = m,
        )
    }
    val moreButton: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            ToolTile(Action("more", tr("Lainnya"), selected = panel == Panel.MORE) { togglePanel(Panel.MORE) }, Modifier.fillMaxWidth())
            if ("import" !in split.top) menus(MenuKind.IMPORT)
            if ("export" !in split.top) menus(MenuKind.EXPORT)
        }
    }
    Column(Modifier.fillMaxSize()) {
    EditorTopBar(
        title = note?.notebook?.name ?: artworkName, backLabel = tr("Kembali ke rak"), onBack = { leaveAfterSave { onBack() } }, wide = wideTop,
        pageNav = if (note == null) null else ({
            PageNav(note.pageIndex, note.notebook.pages.size, canAdd = !readOnly,
                onPrev = { goToPage(note.pageIndex - 1) }, onNext = { goToPage(note.pageIndex + 1) },
                onAdd = { changeNotebook({ nb -> note.notebooks.addPage(nb, note.pageIndex) to note.pageIndex + 1 }) },
                onOpenPages = { togglePanel(Panel.PAGES) })
        }),
        status = if (sync == null) null else ({
            PresenceBar(sync, signedIn = true, onShare = {}, inline = true, pages = note?.notebook?.pages.orEmpty(), currentPage = note?.pageId, onJump = { goToPage(it) })
        }),
    ) {
        split.top.mapNotNull { shownActions[it] }.forEach { a ->
            Box {
                IconAction(a.id, a.label, enabled = a.enabled, selected = a.selected, tint = a.tint, onClick = a.onClick)
                a.menu?.let { menus(it) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val left = prefs.leftHanded
        val maxPanelHeight = maxHeight * 0.6f
        val activePalette = palettes.firstOrNull { it.id == activePaletteId }
        val overviewH = if (zoomOn) maxHeight * (if (expanded) 0.36f else 0.3f) else 0.dp
        val railStart = if (expanded && !left) RailWidth else 0.dp
        val railEnd = if (expanded && left) RailWidth else 0.dp
        // Tampilan berdampingan: halaman lain di kiri (tablet) atau di atas (HP), kanvas di sisanya.
        val splitOn = splitRef != null && note != null && !zoomOn
        val splitW = if (splitOn && expanded) (maxWidth - RailWidth) * 0.45f else 0.dp
        val splitH = if (splitOn && !expanded) maxHeight * 0.4f else 0.dp

        // Bar pen cepat melayang di atas kanvas: halaman dipaskan di bawahnya, tidak tertutup.
        val penBarPx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
        LaunchedEffect(engine, expanded, noteMode, readOnly) { engine?.topInset = if (expanded && noteMode && !readOnly) penBarPx else 0f }

        // Canvas selalu anak pertama supaya tidak dibuat ulang saat layout berganti.
        PaintCanvas(
            modifier = Modifier.fillMaxSize().padding(
                start = railStart + splitW,
                end = railEnd,
                top = overviewH + splitH,
                bottom = if (expanded) 0.dp else BarHeight,
            ).onSizeChanged { canvasSize = it },
            listener = listener,
            onEngine = { engine = it },
        )

        // NT-10: jendela zoom — pratinjau halaman di atas, canvas besar di bawah untuk menulis.
        if (zoomOn) {
            ZoomOverview(
                page = zoomPreview, docW = doc.width, docH = doc.height, box = zoomBox,
                paperColor = note?.paper?.color?.argb ?: 0xFFFFFFFF.toInt(), autoAdvance = zoomAuto, zoom = zoomFactor,
                modifier = Modifier.align(Alignment.TopCenter).padding(start = railStart, end = railEnd).fillMaxWidth().height(overviewH),
                onMoveTo = { x, y ->
                    val w = zoomBox[2] - zoomBox[0]; val h = zoomBox[3] - zoomBox[1]
                    zoomBox = zoomBoxAt(x - w / 2f, y - h / 2f)
                },
                onPrev = { zoomPrev() }, onNext = { zoomNext() }, onNewLine = { zoomNewLine() },
                onAutoAdvance = { zoomAuto = it }, onZoom = { zoomFactor = it }, onClose = { zoomOn = false },
            )
        }

        val side = splitRef
        if (splitOn && side != null && note != null) {
            SidePageViewer(
                store = store, notebooks = note.notebooks, current = note.notebook, currentIndex = note.pageIndex,
                ref = side, refreshKey = pageRefresh,
                onRef = { splitRef = it },
                onSwap = {
                    SplitView.swap(side, note.notebook.id, note.pageIndex)?.let { (to, next) -> splitRef = next; goToPage(to) }
                },
                onClose = { splitRef = null },
                modifier = if (expanded) Modifier.align(Alignment.TopStart).padding(start = railStart).width(splitW).fillMaxHeight()
                else Modifier.align(Alignment.TopCenter).fillMaxWidth().height(splitH),
            )
        }

        if (expanded) {
            Column(
                Modifier.align(if (left) Alignment.CenterEnd else Alignment.CenterStart).width(RailWidth).fillMaxHeight()
                    .background(ChromeColor).verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                split.tools.mapNotNull { shownActions[it] }.forEach { a -> ToolTile(a, Modifier.fillMaxWidth()) }
                moreButton(Modifier.fillMaxWidth())
            }
            if (!quickPen && toolHint == null) QuickSliders(
                Modifier.align(if (left) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(start = if (left) 0.dp else RailWidth + 10.dp, end = if (left) RailWidth + 10.dp else 0.dp),
                activeBrush, setActiveBrush, pxPerMm,
            )
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(BarHeight)
                    .background(ChromeColor).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (left) moreButton(Modifier.weight(1f))
                    split.tools.mapNotNull { shownActions[it] }.let { if (left) it.asReversed() else it }.forEach { a -> ToolTile(a, Modifier.weight(1f)) }
                    if (!left) moreButton(Modifier.weight(1f))
                }
                if (selecting) selectionBar(Modifier.align(Alignment.CenterHorizontally))
                else if (quickPen) quickPenBar(Modifier.align(Alignment.CenterHorizontally))
                else if (toolHint != null) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(toolHint, color = TextSecondary, fontSize = 13.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sizeLabel(activeBrush.size, pxPerMm), color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(48.dp))
                    Slider(
                        value = sizeToSlider(activeBrush.size, pxPerMm),
                        onValueChange = { setActiveBrush(activeBrush.copy(size = sliderToSize(it, pxPerMm))) },
                        modifier = Modifier.weight(1f),
                    )
                    Text("${(activeBrush.flow * 100).toInt()}%", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp).width(36.dp))
                    Slider(
                        value = activeBrush.flow,
                        onValueChange = { setActiveBrush(activeBrush.copy(flow = it.coerceAtLeast(0.02f))) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (expanded) {
            // Panel yang terbuka tidak boleh menutupi bar ini: bar digeser ke sisa ruang di sebelahnya.
            val panelW = if (panel != null && panel != Panel.MORE) 364.dp else 0.dp
            val barMod = Modifier.align(Alignment.TopCenter).padding(
                top = overviewH + splitH + 8.dp,
                start = railStart + splitW + 10.dp + (if (left) panelW else 0.dp), end = railEnd + 10.dp + (if (left) 0.dp else panelW),
            )
            if (selecting) selectionBar(barMod)
            else if (quickPen) quickPenBar(barMod)
            else if (toolHint != null && !doc.transforming) Text(toolHint, color = TextPrimary, fontSize = 13.sp,
                modifier = barMod.clip(RoundedCornerShape(20.dp)).background(Overlay).padding(horizontal = 16.dp, vertical = 10.dp))
        }
        // CL-05: palet aktif di atas canvas (pada pen catatan, warnanya sudah ada di bar cepat).
        if (!quickPen && activePalette != null && activePalette.colors.isNotEmpty()) {
            PaletteStrip(
                activePalette, color, onColor = { color = it; if (tool == Tool.EYEDROPPER) tool = Tool.BRUSH },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp, start = if (expanded) RailWidth + 8.dp else 8.dp, end = 8.dp)
                    .widthIn(max = 520.dp),
            )
        }

        // Kolaborasi: status sinkron, siapa yang sedang membuka buku, tombol bagikan.
        if (note != null && sync != null && !zoomOn && !wideTop) {
            PresenceBar(
                session = sync, signedIn = note.signedIn,
                onShare = { saveNow { note.onShare?.invoke() } },
                pages = note.notebook.pages, currentPage = note.pageId, onJump = { goToPage(it) },
                modifier = Modifier.align(if (expanded && left) Alignment.TopEnd else Alignment.TopStart)
                    .padding(top = splitH + if (activePalette != null && activePalette.colors.isNotEmpty()) 64.dp else 10.dp,
                        start = railStart + splitW + 10.dp, end = railEnd + 10.dp),
            )
        }

        // Selama merekam: tandai detik penting tanpa membuka panel.
        recActive?.takeIf { note != null && it.notebookId == note.notebook.id }?.let { a ->
            val stars = rememberMoments(note!!.notebooks.momentsFile(a.notebookId, a.recordingId))
            RecordingPill(
                recElapsed, stars.size,
                onStar = { DrawPaintApp.ioScope.launch { quietly { RecordingService.markImportant(context.applicationContext, a) } } },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(start = railStart + splitW, end = railEnd, bottom = (if (expanded) 0.dp else BarHeight) + 10.dp),
            )
        }
        // Rekaman diputar dengan panel tertutup: kendalinya tetap ada.
        val recordingHere = note != null && recActive?.notebookId == note.notebook.id
        val playerShown = note != null && playback.recordingId != null && panel == null && !doc.placingImage && !doc.transforming
        if (note != null && playerShown) {
            MiniPlayer(
                playback, playSpeed,
                onPlay = { note.notebook.recordings.firstOrNull { it.id == playback.recordingId }?.let { playRecording(it) } },
                onPause = { pausePlayback() }, onSkip = { skipPlayback(it) }, onSpeed = { changeSpeed(it) }, onClose = { closePlayer() },
                skipSilence = skipSilence, onSkipSilence = { changeSkipSilence(it) },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(start = railStart + splitW, end = railEnd, bottom = (if (expanded) 0.dp else BarHeight) + if (recordingHere) 66.dp else 10.dp),
            )
        }
        pendingFront?.let { front ->
            if (note != null) Surface(
                Modifier.align(Alignment.TopCenter).padding(top = overviewH + splitH + 56.dp, start = splitW),
                color = Color(0xE6000000), shape = RoundedCornerShape(10.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Pertanyaan kartu ditandai (hal. %1\$s). Pilih jawabannya, lalu Kartu → Jadikan jawaban.", note.notebook.pages.indexOf(front.pageId) + 1),
                        color = Color.White, fontSize = 12.sp)
                    TextButton(onClick = { showCards = true }) { Text(tr("Kartu")) }
                    TextButton(onClick = { pendingFront = null }) { Text(tr("Batal")) }
                }
            }
        }
        focusState?.takeIf { note != null && !zoomOn }?.let { f ->
            // Di layar sempit pil rekaman dan pemutar memenuhi lebar layar, jadi timernya naik ke atasnya.
            val above = if (expanded) 0.dp else (if (recordingHere) 56.dp else 0.dp) + (if (playerShown) 56.dp else 0.dp)
            FocusPill(f, Modifier.align(if (expanded && left) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(start = railStart + splitW + 10.dp, end = railEnd + 10.dp, bottom = (if (expanded) 0.dp else BarHeight) + 10.dp + above)) { showFocus = true }
        }
        if (showFocus) FocusDialog { showFocus = false }
        if (InkClipboard.offered && InkClipboard.clip != null && !readOnly && !zoomOn && !doc.transforming && !doc.placingImage && !selecting) {
            PasteOffer(onPaste = { pasteInk() }, onClose = { InkClipboard.dismiss() },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = overviewH + splitH + 68.dp, start = railStart + splitW, end = railEnd))
        }
        if (tapToPlay) {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(top = overviewH + 56.dp),
                color = Color(0xE6000000), shape = RoundedCornerShape(10.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Ketuk tulisan untuk memutar rekamannya"), color = Color.White, fontSize = 12.sp)
                    TextButton(onClick = { tapToPlay = false }) { Text(tr("Selesai")) }
                }
            }
        }

        reference?.let { bmp ->
            ReferenceWindow(bmp, onPick = { color = it }, onClose = { reference = null }, onReplace = { pickImage(PickTarget.REFERENCE) })
        }

        panel?.let { p ->
            val mod = if (expanded && p == Panel.MORE) {
                Modifier.align(if (left) Alignment.BottomEnd else Alignment.BottomStart).padding(start = railStart + 8.dp, end = railEnd + 8.dp, bottom = 8.dp)
                    .width(380.dp).heightIn(max = maxHeight - 16.dp)
            } else if (expanded) {
                Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).padding(12.dp).width(360.dp).heightIn(max = maxHeight - 24.dp)
            } else {
                Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = BarHeight + 8.dp)
                    .fillMaxWidth().heightIn(max = if (p == Panel.MORE) maxHeight - BarHeight - 16.dp else maxPanelHeight)
            }
            Card(mod, colors = CardDefaults.cardColors(containerColor = ChromeColor), shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ChromeBorder), elevation = CardDefaults.cardElevation(8.dp)) {
                Box {
                val panelScroll = remember(p) { androidx.compose.foundation.ScrollState(0) }
                Column(Modifier.verticalScroll(panelScroll).padding(16.dp)) {
                    when (p) {
                        Panel.MORE -> MorePanel(split.more.map { (name, ids) ->
                            name to ids.mapNotNull { shownActions[it] }.map { a ->
                                Action(a.id, a.label, a.enabled, a.selected, a.colorDot, a.menu, a.tint) { panel = null; a.onClick() }
                            }
                        })
                        Panel.BRUSH -> {
                            val (title, presets) = when (tool) {
                                Tool.ERASER -> tr("Penghapus") to BrushPresets.erasers
                                Tool.SMUDGE -> "Smudge" to listOf(BrushPresets.smudge)
                                Tool.BLUR -> "Blur" to listOf(BrushPresets.blur)
                                // Brush lukis dilipat: untuk mencatat cukup empat pen ini.
                                else -> if (noteMode) "Pen" to (BrushPresets.notePens + BrushPresets.highlighter + customBrushes +
                                    if (paintBrushes || BrushPresets.all.any { it.id == brush.id }) BrushPresets.all else emptyList())
                                else "Brush" to (BrushPresets.all + customBrushes)
                            }
                            if (noteMode && tool == Tool.ERASER) {
                                SwitchRow(tr("Hapus stabilo (bukan tinta)"), eraseHighlight) {
                                    eraseHighlight = it
                                    layerNamed(if (it) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER)?.let { id -> engine?.setActiveLayer(id) }
                                }
                            }
                            if (noteMode && brush.id == BrushPresets.highlighter.id && tool == Tool.BRUSH) {
                                Text(tr("Warna stabilo"), color = TextSecondary, fontSize = 12.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                                    BrushPresets.highlightColors.forEach { c -> Swatch(c, selected = color == c, onClick = { color = c }) }
                                }
                            }
                            BrushPanel(
                                title = title, current = activeBrush, presets = presets, tips = tips,
                                onChange = setActiveBrush,
                                onPick = { preset ->
                                    val b = presetWithSaved(preset)
                                    when (tool) {
                                        Tool.ERASER -> eraser = b
                                        Tool.SMUDGE -> smudge = b
                                        Tool.BLUR -> blurBrush = b
                                        else -> if (noteMode) pickNotePen(preset) else { brush = b.copy(color = color); settings.lastBrushId = preset.id }
                                    }
                                },
                                onSavePreset = { b ->
                                    customBrushes = customBrushes + b.copy(color = 0xFF000000.toInt())
                                    settings.customBrushes = customBrushes
                                    if (tool == Tool.BRUSH) { brush = b.copy(color = color); settings.lastBrushId = b.id }
                                    toast(context, tr("Preset \"%1\$s\" disimpan", b.name))
                                },
                                onDeletePreset = { b ->
                                    customBrushes = customBrushes.filter { it.id != b.id }
                                    settings.customBrushes = customBrushes
                                    brush = presetWithSaved(BrushPresets.all.first()).copy(color = color)
                                },
                                onImportTip = { pickImage(PickTarget.TIP) },
                                pxPerMm = pxPerMm,
                            )
                            if (noteMode && tool == Tool.BRUSH && BrushPresets.all.none { it.id == brush.id }) TextButton(onClick = { paintBrushes = !paintBrushes }) {
                                Text(if (paintBrushes) tr("Sembunyikan brush lukis") else tr("Tampilkan brush lukis"))
                            }
                        }
                        Panel.COLOR -> ColorPanel(
                            color = color, recent = recent, palettes = palettes, activePaletteId = activePaletteId,
                            onColor = { color = it; if (tool == Tool.EYEDROPPER) tool = Tool.BRUSH },
                            onPalettes = { palettes = it; settings.palettes = it },
                            onActivePalette = { activePaletteId = it; settings.activePaletteId = it },
                            onPaletteFromImage = { pickImage(PickTarget.PALETTE) },
                            onImportPalette = { paletteFile.launch(arrayOf("*/*")) },
                            onExportPalette = { exportPalette(it) },
                        )
                        Panel.LAYERS -> LayerPanel(doc, layerActions)
                        Panel.SELECT -> SelectPanel(toolOptions, { toolOptions = it }, selectionActions, simple = noteMode)
                        Panel.FILL -> FillPanel(toolOptions) { toolOptions = it }
                        Panel.GRADIENT -> GradientPanel(toolOptions) { toolOptions = it }
                        Panel.SHAPE -> ShapePanel(toolOptions) { toolOptions = it }
                        Panel.LIQUIFY -> LiquifyPanel(toolOptions, { toolOptions = it }, doc.transforming,
                            onApply = { engine?.commitTransform() }, onCancel = { engine?.cancelTransform() })
                        Panel.VECTOR -> VectorPanel(toolOptions) { toolOptions = it }
                        Panel.GUIDES -> GuidesPanel(guides, { guides = it },
                            onFlipView = { engine?.flipView() }, onFit = { engine?.fitToView() }, onActual = { engine?.actualSize() })
                        Panel.ADJUST -> FilterPanel(
                            onUpdate = { type, params -> engine?.updateFilter(type, params) },
                            onApply = { engine?.commitFilter(); panel = null },
                            onCancel = { engine?.cancelFilter(); panel = null },
                        )
                        Panel.PAGES -> if (note != null) PagesPanel(
                            session = note, store = store, refresh = pageRefresh,
                            onGo = { goToPage(it) },
                            onAdd = { paper -> changeNotebook({ nb -> note.notebooks.addPage(nb, note.pageIndex, paper) to note.pageIndex + 1 }) },
                            onDuplicate = { changeNotebook({ nb -> note.notebooks.duplicatePage(nb, note.pageIndex) to note.pageIndex + 1 }) },
                            onDelete = { deletePages(listOf(note.pageId)) },
                            selection = PageSelection(
                                canEdit = !readOnly, shared = sync?.shared == true,
                                onDelete = { deletePages(it) }, onSend = { ids, to, move -> sendPages(ids, to, move) }, onPdf = { ids, share -> pagesPdf(ids, share) },
                            ),
                            onMove = { d -> changeNotebook({ nb -> note.notebooks.movePage(nb, note.pageIndex, d) to note.pageIndex + d }) },
                            onInsertPdf = if (readOnly) null else ({ insertPdf.launch(com.drawpaint.app.data.cloud.DocImport.MIME) }),
                            onExtendBoard = if (readOnly || !note.paper.size.board) null else ({ right ->
                                val next = com.drawpaint.app.data.PaperSize.extendBoard(doc.width, doc.height, right)
                                when {
                                    next == null -> toast(context, tr("Papan sudah seluas maksimal"))
                                    else -> {
                                        // Diperluas ke kanan/bawah saja: posisi tulisan, tautan, dan komentar tidak bergeser.
                                        engine?.resizeCanvas(next.first, next.second, scaleContent = false, anchorX = 0f, anchorY = 0f)
                                        // Buku bersama: snapshot berukuran baru dikirim, anggota lain memuat ulang halaman ini.
                                        sync?.onPageResized(artworkId)
                                        toast(context, tr("Papan diperluas jadi %1\$s × %2\$s cm", (next.first / note.pxPerMm / 10).toInt(), (next.second / note.pxPerMm / 10).toInt()))
                                    }
                                }
                            }),
                            onScan = if (readOnly) null else ({
                                com.drawpaint.app.data.DocScanner.start(context,
                                    { scanInsert.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) },
                                    { toast(context, it) })
                            }),
                            // Di buku bersama, perubahan daftar isi dan tautan dari pembaca (hanya melihat) tidak terkirim.
                            onOutline = { nb ->
                                DrawPaintApp.ioScope.launch { quietly { note.notebooks.save(nb) } }
                                note.onNotebook(nb, note.pageIndex)
                            },
                            onAddTemplate = { t -> changeNotebook({ nb -> note.notebooks.addPage(nb, note.pageIndex, template = t.id) to note.pageIndex + 1 }) },
                            onSaveTemplate = if (note.paper.size.board) null else ({ name ->
                                val page = note.pageId; val paper = note.paper
                                saveNow {
                                    DrawPaintApp.ioScope.launch {
                                        val r = runCatching {
                                            val bmp = com.drawpaint.app.data.Flatten.page(store, page)
                                            try { com.drawpaint.app.data.PageTemplates(store).save(name, paper, bmp) } finally { bmp.recycle() }
                                        }
                                        withContext(Dispatchers.Main) {
                                            templatesVersion++
                                            toast(context, r.fold({ tr("Template disimpan. Pilih saat menambah halaman atau membuat buku baru.") }, { tr("Gagal: %1\$s", it.message) }))
                                        }
                                    }
                                }
                            }),
                            templatesVersion = templatesVersion,
                            linkArea = { engine?.selectionSnapshot()?.let { (mask, w, h) -> PageLinks.maskBounds(mask, w, h) } },
                            onPresent = { saveNow { panel = null; presentFrom = note.pageIndex } },
                        )
                        Panel.RECORD -> if (note != null) RecordPanel(
                            recordings = note.notebook.recordings,
                            recordingNow = recActive?.notebookId == note.notebook.id,
                            recordingElapsed = recElapsed,
                            playback = playback,
                            tapToPlay = tapToPlay,
                            follow = followPlayback,
                            onRecord = { requestRecording() },
                            onStop = { stopRecording() },
                            onPlay = { playRecording(it) },
                            onPause = { pausePlayback() },
                            onSeek = { seekPlayback(it) },
                            onTapToPlay = { tapToPlay = it; if (it) panel = null },
                            onFollow = { followPlayback = it },
                            speed = playSpeed,
                            onSkip = { skipPlayback(it) },
                            onSpeed = { changeSpeed(it) },
                            skipSilence = skipSilence,
                            quietMs = quiet?.let { com.drawpaint.app.data.Silence.total(it) },
                            onSkipSilence = { changeSkipSilence(it) },
                            onImport = if (readOnly) null else ({ audioPicker.launch(com.drawpaint.app.data.AudioImport.MIME) }),
                            onDelete = { r ->
                                if (playback.recordingId == r.id) closePlayer()
                                changeNotebook({ nb -> note.notebooks.deleteRecording(nb, r.id) to note.pageIndex }, saveFirst = false)
                            },
                            transcriptSlot = { r ->
                                val starFile = note.notebooks.momentsFile(note.notebook.id, r.id)
                                val stars = rememberMoments(starFile)
                                MomentsRow(starFile, stars, playingAt = playback.positionMs.takeIf { playback.recordingId == r.id && playback.durationMs > 0 },
                                    onPlayAt = { ms -> playRecording(r, ms) })
                                TranscriptSection(
                                    moments = stars,
                                    notebooks = note.notebooks, nb = note.notebook, rec = r, playback = playback,
                                    recordingNow = recActive?.recordingId == r.id,
                                    canEdit = !readOnly,
                                    onPlayAt = { ms -> playRecording(r, ms) },
                                    onChanged = { sync?.onTranscriptChanged() },
                                )
                            },
                        )
                        Panel.COMMENTS -> if (note != null && sync != null) CommentPanel(
                            session = sync,
                            pages = note.notebook.pages,
                            currentPage = note.pageId,
                            placing = placingComment,
                            showResolved = showResolvedComments,
                            onPlace = { on ->
                                placingComment = on
                                if (on) { panel = null; toast(context, tr("Ketuk titik di halaman untuk menaruh komentar")) }
                            },
                            onShowResolved = { showResolvedComments = it },
                            onOpen = { th ->
                                val idx = note.notebook.pages.indexOf(th.root.pageId)
                                if (idx >= 0 && idx != note.pageIndex) goToPage(idx)
                                openCommentId = th.root.id
                            },
                        )
                        Panel.SETTINGS -> SettingsPanel(
                            prefs = prefs,
                            noteMode = noteMode,
                            onPrefs = { new ->
                                if (new.autoBackup != prefs.autoBackup) {
                                    val hasTarget = backupTree != null || backupFile != null
                                    if (new.autoBackup && !hasTarget) toast(context, tr("Pilih dulu tujuan cadangan (Drive atau folder)"))
                                    Backup.schedule(context, new.autoBackup && hasTarget)
                                }
                                prefs = new; new.save(settings)
                            },
                            profiles = profiles, activeProfileId = activeProfileId,
                            onSelectProfile = { activeProfileId = it; settings.activeProfileId = it },
                            onDeleteProfile = { id ->
                                profiles = profiles.filter { it.id != id }
                                settings.pressureProfiles = profiles
                                if (activeProfileId == id) { activeProfileId = profiles.first().id; settings.activeProfileId = activeProfileId }
                            },
                            onCalibrate = { calibrating = true },
                            workspaces = workspaces,
                            onApplyWorkspace = { applyWorkspace(it) },
                            onSaveWorkspace = { name ->
                                workspaces = workspaces.filter { it.name != name } +
                                    Workspace(name, prefs.toolbar, brush.id, guides.stabilizer, guides.stabilizerStrength, guides.quickShape)
                                settings.workspaces = workspaces
                            },
                            onDeleteWorkspace = { ws -> workspaces = workspaces - ws; settings.workspaces = workspaces },
                            backupFolder = backupTree?.let { Uri.decode(Uri.parse(it).lastPathSegment.orEmpty()).substringAfter(':') },
                            onPickBackupFolder = { treePicker.launch(null) },
                            backupFile = remember(backupFile) { backupFile?.let { Backup.label(context, Uri.parse(it)) } },
                            onPickBackupFile = { backupFilePicker.launch(tr("DrawPaint-cadangan.zip")) },
                            onBackupNow = { backupNow() },
                            onCanvasSize = { showCanvasSize = true },
                            onVersions = { refreshVersions() },
                            onTimelapse = { scope.launch { timelapseFrames = withContext(Dispatchers.IO) { store.timelapseFrames(artworkId).size } } },
                        )
                    }
                }
                // Tepi bawah memudar selama isi panel masih bisa digulir.
                if (panelScroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(ChromeColor.copy(alpha = 0f), ChromeColor))))
                // Setelah digulir, strip di atas menahan tombol tutup supaya tidak menimpa sakelar di bawahnya.
                if (panelScroll.value > 0 && p != Panel.ADJUST && p != Panel.MORE) Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(56.dp)
                    .background(ChromeColor).pointerInput(Unit) { detectTapGestures {} }) {
                    HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = ChromeBorder)
                }
                // Filter punya tombol Batal/Terapkan sendiri.
                if (p != Panel.ADJUST && p != Panel.MORE) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    IconAction("close", tr("Tutup panel"), tint = TextSecondary) { panel = null }
                }
                }
            }
        }

        val bottomPad = if (expanded) 16.dp else BarHeight + 8.dp
        // Kartu melayang tidak menutupi rail alat.
        val floatStart = if (expanded && !prefs.leftHanded) RailWidth else 0.dp
        val floatEnd = if (expanded && prefs.leftHanded) RailWidth else 0.dp
        when {
            doc.placingImage -> FloatingCard(Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPad, start = 12.dp + floatStart, end = 12.dp + floatEnd)) {
                Text(tr("Atur posisi: geser dengan satu jari atau pen, cubit dan putar dengan dua jari."), color = TextPrimary, fontSize = 13.sp)
                LabeledSlider("Opacity", "${(placeOpacity * 100).toInt()}%", placeOpacity, 0.05f..1f) {
                    placeOpacity = it; engine?.setPlaceOpacity(it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolButton(tr("Batal"), Modifier.weight(1f)) { engine?.cancelPlace() }
                    ToolButton(tr("Pasang"), Modifier.weight(1f), selected = true) {
                        // Catatan: gambar di bawah tinta (di atas stabilo), teks di atas tinta.
                        if (noteMode) layerNamed(if (placeName == tr("Teks")) NotebookStore.INK_LAYER else NotebookStore.HIGHLIGHT_LAYER)?.let { engine?.setActiveLayer(it) }
                        engine?.commitPlace(placeName)
                    }
                }
            }
            doc.transforming && tool == Tool.TRANSFORM -> FloatingCard(Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPad, start = 12.dp + floatStart, end = 12.dp + floatEnd)) {
                var distort by remember { mutableStateOf(engine?.transformDistort == true) }
                TransformBar(
                    distort = distort,
                    onDistort = { distort = it; engine?.transformDistort = it },
                    onFlipH = { engine?.flipTransform(true) },
                    onFlipV = { engine?.flipTransform(false) },
                    onRotate = { engine?.rotateTransform(90f) },
                    onApply = { engine?.commitTransform(); tool = Tool.BRUSH },
                    onCancel = { engine?.cancelTransform(); tool = Tool.BRUSH },
                )
            }
            doc.transforming && tool == Tool.LIQUIFY && panel != Panel.LIQUIFY ->
                FloatingCard(Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPad, start = 12.dp + floatStart, end = 12.dp + floatEnd)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Liquify", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        ToolButton(tr("Batal")) { engine?.cancelTransform() }
                        ToolButton(tr("Terapkan"), selected = true) { engine?.commitTransform() }
                    }
                }
        }

        if (prefs.showLatency) {
            Surface(
                modifier = Modifier.align(
                    when {
                        !expanded -> Alignment.TopStart
                        left -> Alignment.BottomStart
                        else -> Alignment.BottomEnd
                    },
                ).padding(12.dp),
                color = Color(0xCC000000), shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    if (latency <= 0f) tr("Jeda input: -") else String.format(Locale.US, tr("Jeda input→GPU: %.1f ms"), latency),
                    color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        ImportDialog(importTask)
        busy?.let { msg ->
            Surface(Modifier.align(Alignment.Center), color = Color(0xE6000000), shape = RoundedCornerShape(12.dp)) {
                Text(msg, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            }
        }
    }
    }
    }

    // ================================================================ dialog
    // Di lambda sendiri: fungsi yang terlalu besar tidak dikompilasi ART dan berjalan lambat (lihat Isolate).
    Isolate {
    if (calibrating) {
        CalibrationDialog(
            profileCount = profiles.size,
            onDismiss = { calibrating = false },
            onSave = { p ->
                profiles = profiles + p
                settings.pressureProfiles = profiles
                activeProfileId = p.id
                settings.activeProfileId = p.id
                calibrating = false
                toast(context, tr("Profil \"%1\$s\" disimpan dan dipakai", p.name))
            },
        )
    }
    if (note != null && sync != null) {
        newCommentAt?.let { (pageId, at) ->
            NewCommentDialog(rememberMentionable(sync), onDismiss = { newCommentAt = null }) { body -> sync.addComment(pageId, at[0], at[1], body) }
        }
        openCommentId?.let { id ->
            val pageNo = comments.firstOrNull { it.id == id }?.let { note.notebook.pages.indexOf(it.pageId) + 1 } ?: (note.pageIndex + 1)
            CommentThreadDialog(sync, id, pageNo, onDismiss = { openCommentId = null })
        }
    }
    if (showSearch && note != null) {
        HandwritingSearchDialog(
            store = store, books = listOf(note.notebook), title = tr("Cari di \"%1\$s\"", note.notebook.name),
            onOpen = { hit ->
                showSearch = false
                pendingFocus = hit.pageId to hit.line.bounds
                if (hit.pageIndex != note.pageIndex) goToPage(hit.pageIndex)
            },
            onDismiss = { showSearch = false },
        )
    }
    if (toText && note != null) {
        val sel = toTextSelection
        val pageId = artworkId
        ToTextDialog(
            hasSelection = sel != null,
            recognize = { rec ->
                val region: ((Float, Float) -> Boolean)? = sel?.let { (mask, w, h) ->
                    { x, y ->
                        val xi = x.toInt(); val yi = y.toInt()
                        xi in 0 until w && yi in 0 until h && mask[yi * w + xi].toInt() != 0
                    }
                }
                HandwritingIndex.recognizeRegion(store, pageId, rec, region)
            },
            recognizeMath = { rec ->
                val region: ((Float, Float) -> Boolean)? = sel?.let { (mask, w, h) ->
                    { x, y ->
                        val xi = x.toInt(); val yi = y.toInt()
                        xi in 0 until w && yi in 0 until h && mask[yi * w + xi].toInt() != 0
                    }
                }
                com.drawpaint.app.data.MathInk.recognize(HandwritingIndex.visibleInk(store, pageId, region)) { strokes ->
                    rec.recognize(com.drawpaint.app.data.InkLine(strokes), "").firstOrNull().orEmpty()
                }
            },
            onReplace = if (sel == null || readOnly) null else ({ text, b ->
                toText = false
                val e = engine
                val ink = layerNamed(NotebookStore.INK_LAYER)
                if (e != null && ink != null) {
                    // Hapus tulisan tangan di area seleksi, lalu tempatkan teks ketikan di posisi yang sama.
                    e.setActiveLayer(ink)
                    e.clearLayer(ink)
                    e.deselect()
                    val lines = text.lines().size.coerceAtLeast(1)
                    val px = ((b[3] - b[1]) / lines * 0.62f).coerceIn(14f, 300f)
                    val bmp = renderText(text, px, android.graphics.Typeface.DEFAULT, false, TextAlignment.LEFT, color)
                    placeOpacity = 1f
                    placeName = tr("Teks")
                    e.beginPlaceImage(bmp, fitExact = false, addLayerAbove = false, topLeft = floatArrayOf(b[0], b[1]))
                    toast(context, tr("Atur posisi teks lalu ketuk Pasang"))
                }
            }),
            onDismiss = { toText = false },
        )
    }
    if (showText) {
        TextDialog(color, pxPerPt = note?.paper?.dpi?.let { it / 72f }, onDismiss = { showText = false }) { bmp ->
            showText = false
            placeOpacity = 1f
            placeName = tr("Teks")
            engine?.beginPlaceImage(bmp, fitExact = false, addLayerAbove = false)
        }
    }
    if (showTape && note != null) {
        val here = com.drawpaint.app.data.Tapes.on(tapes, note.pageId)
        TapeDialog(
            color = tapeColor, onColor = { tapeColor = it },
            count = here.size, revealedCount = here.count { it.id in revealedTapes },
            onCover = {
                val b = engine?.selectionSnapshot()?.let { (mask, w, h) -> PageLinks.maskBounds(mask, w, h) }
                if (b == null) toast(context, tr("Pilih dulu area yang mau ditutup dengan alat Seleksi, lalu buka Selotip lagi"))
                else if (tapes.size >= com.drawpaint.app.data.Tapes.MAX_PER_NOTEBOOK) toast(context, tr("Selotip di buku ini sudah terlalu banyak"))
                else {
                    val pad = 1f * note.pxPerMm
                    saveTapes(tapes + com.drawpaint.app.data.Tapes.create(note.pageId, floatArrayOf(b[0] - pad, b[1] - pad, b[2] + pad, b[3] + pad), tapeColor))
                    engine?.deselect()
                    showTape = false
                    toast(context, tr("Selotip dipasang. Ketuk dengan jari untuk membuka atau menutup."))
                }
            },
            onRevealAll = { revealedTapes = revealedTapes + here.map { it.id } },
            onCoverAll = { revealedTapes = revealedTapes - here.map { it.id }.toSet() },
            onDeleteRevealed = {
                val gone = here.filter { it.id in revealedTapes }.map { it.id }.toSet()
                saveTapes(tapes.filterNot { it.id in gone })
                revealedTapes = revealedTapes - gone
            },
            onDismiss = { showTape = false },
        )
    }
    if (showCards && note != null) {
        val valid = com.drawpaint.app.data.Flashcards.valid(cards, note.notebook.pages)
        fun selectedSide(): com.drawpaint.app.data.CardSide? {
            val b = engine?.selectionSnapshot()?.let { (mask, w, h) -> PageLinks.maskBounds(mask, w, h) } ?: return null
            val pad = 1f * note.pxPerMm
            return com.drawpaint.app.data.CardSide(note.pageId, b[0] - pad, b[1] - pad, b[2] + pad, b[3] + pad)
        }
        fun study(queue: List<com.drawpaint.app.data.Flashcard>) {
            if (queue.isEmpty()) return
            showCards = false
            saveNow { reviewQueue = queue }
        }
        FlashcardDialog(
            total = valid.size,
            dueCount = com.drawpaint.app.data.Flashcards.due(valid).size,
            onThisPage = com.drawpaint.app.data.Flashcards.on(valid, note.pageId),
            pendingPage = pendingFront?.let { note.notebook.pages.indexOf(it.pageId) + 1 }?.takeIf { it > 0 },
            pageNumber = { note.notebook.pages.indexOf(it) + 1 },
            onMarkFront = {
                val side = selectedSide()
                if (side == null) toast(context, tr("Pilih dulu area pertanyaan dengan alat Seleksi, lalu buka Kartu lagi"))
                else { pendingFront = side; engine?.deselect(); showCards = false; toast(context, tr("Pertanyaan ditandai. Sekarang pilih area jawabannya.")) }
            },
            onMarkBack = {
                val front = pendingFront
                val side = selectedSide()
                when {
                    front == null -> Unit
                    side == null -> toast(context, tr("Pilih dulu area jawaban dengan alat Seleksi, lalu buka Kartu lagi"))
                    cards.size >= com.drawpaint.app.data.Flashcards.MAX_PER_NOTEBOOK -> toast(context, tr("Kartu di buku ini sudah terlalu banyak"))
                    else -> {
                        saveCards(cards + com.drawpaint.app.data.Flashcards.create(front, side))
                        pendingFront = null
                        engine?.deselect()
                        showCards = false
                        toast(context, tr("Kartu dibuat. Buka Kartu → Latihan untuk mulai menghafal."))
                    }
                }
            },
            onCancelPending = { pendingFront = null },
            onStudy = { dueOnly -> study(if (dueOnly) com.drawpaint.app.data.Flashcards.due(valid) else valid.shuffled()) },
            onStudyOne = { study(listOf(it)) },
            onDelete = { c -> saveCards(cards.filterNot { it.id == c.id }) },
            onDismiss = { showCards = false },
        )
    }
    reviewQueue?.let { queue ->
        if (note != null) FlashcardReview(
            store = store, queue = queue, pageNumber = { note.notebook.pages.indexOf(it) + 1 },
            onGrade = { next -> saveCards(cards.map { if (it.id == next.id) next else it }) },
            onExit = { reviewQueue = null },
        )
    }
    if (showStickers) {
        StickerDialog(color, onDismiss = { showStickers = false }) { s ->
            showStickers = false
            // Ukuran asli di kertas (mm); di karya non-catatan dianggap selebar kertas A4.
            val ppm = pxPerMm ?: (doc.width / 210f)
            placeOpacity = 1f
            placeName = tr("Stiker")
            engine?.beginPlaceImage(renderSticker(s, ppm, color), fitExact = false, addLayerAbove = !noteMode)
            toast(context, tr("Atur posisi stiker lalu ketuk Pasang"))
        }
    }
    cropSource?.let { src ->
        CropDialog(src, onDismiss = { cropSource = null }) { bmp ->
            cropSource = null
            placeOpacity = 1f
            placeName = tr("Gambar")
            engine?.beginPlaceImage(bmp, fitExact = false, addLayerAbove = !noteMode)
        }
    }
    if (showCanvasSize) {
        CanvasSizeDialog(doc.width, doc.height, onDismiss = { showCanvasSize = false }) { w, h, scaleContent ->
            showCanvasSize = false
            engine?.resizeCanvas(w, h, scaleContent)
        }
    }
    versions?.let { list ->
        VersionsDialog(
            versions = list,
            loadThumb = { store.loadThumbnail(it.thumbnail) },
            onDismiss = { versions = null },
            onCreate = {
                saveNow {
                    DrawPaintApp.ioScope.launch {
                        quietly { store.createVersion(artworkId) }
                        val l = store.listVersions(artworkId)
                        withContext(Dispatchers.Main) { versions = l; toast(context, tr("Versi disimpan")) }
                    }
                }
            },
            onRestore = { restoreVersion(it) },
            onCopy = { v ->
                DrawPaintApp.ioScope.launch {
                    val id = runCatching { store.versionAsCopy(artworkId, v.id) }.getOrNull()
                    withContext(Dispatchers.Main) { toast(context, if (id != null) tr("Salinan dibuat di galeri") else tr("Gagal membuat salinan")) }
                }
            },
            onDelete = { v ->
                DrawPaintApp.ioScope.launch {
                    store.deleteVersion(artworkId, v.id)
                    val l = store.listVersions(artworkId)
                    withContext(Dispatchers.Main) { versions = l }
                }
            },
        )
    }
    timelapseFrames?.let { frames ->
        TimelapseDialog(
            frames = frames,
            progress = timelapseProgress,
            onDismiss = { if (timelapseProgress == null) timelapseFrames = null },
            onExport = { ratio, seconds -> exportTimelapse(ratio, seconds) },
            onClear = {
                DrawPaintApp.ioScope.launch { store.clearTimelapse(artworkId) }
                timelapseFrames = 0
                lastFrameRevision = doc.revision
            },
        )
    }
    }
}

/** Dokumen berlayer yang siap ditulis sebagai PSD atau ORA. */
private class LayeredExportJob(val kind: FileKind, val doc: com.drawpaint.app.data.LayeredDoc) {
    val ext get() = if (kind == FileKind.PSD) "psd" else "ora"
    val mime get() = if (kind == FileKind.PSD) "image/vnd.adobe.photoshop" else "image/openraster"
    fun writeTo(out: java.io.OutputStream) = if (kind == FileKind.PSD) Psd.write(doc, out) else Ora.write(doc, out)
}

private fun tipDir(context: Context) = File(context.filesDir, "tips").apply { mkdirs() }

/**
 * Ubah gambar menjadi alpha tip brush. Gambar transparan memakai alpha-nya;
 * gambar tanpa transparansi memakai kebalikan kecerahan (hitam = cat penuh).
 */
private fun tipAlpha(src: Bitmap): Triple<ByteArray, Int, Int> {
    val w = src.width; val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val transparent = px.any { AColor.alpha(it) < 250 }
    val out = ByteArray(w * h)
    for (i in px.indices) {
        val c = px[i]
        val v = if (transparent) AColor.alpha(c)
        else 255 - ((AColor.red(c) * 299 + AColor.green(c) * 587 + AColor.blue(c) * 114) / 1000)
        out[i] = v.toByte()
    }
    return Triple(out, w, h)
}

/**
 * Menjalankan [content] sebagai method tersendiri. ART tidak mengompilasi method di atas ±16 ribu instruksi; badan
 * EditorScreen pernah melewatinya sehingga setiap perubahan tampilan dijalankan interpreter.
 */
@Composable
private fun Isolate(content: @Composable () -> Unit) = content()

@Composable
private fun FloatingCard(modifier: Modifier, content: @Composable () -> Unit) {
    Card(modifier.widthIn(max = 560.dp), colors = CardDefaults.cardColors(containerColor = ChromeColor)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun QuickSliders(modifier: Modifier, brush: BrushSettings, onChange: (BrushSettings) -> Unit, pxPerMm: Float?) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(Overlay).padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VerticalSlider(sizeToSlider(brush.size, pxPerMm), { onChange(brush.copy(size = sliderToSize(it, pxPerMm))) }, sizeLabel(brush.size, pxPerMm))
        VerticalSlider(brush.flow, { onChange(brush.copy(flow = it.coerceAtLeast(0.02f))) }, "${(brush.flow * 100).toInt()}%")
    }
}

/** Skala logaritmik supaya ukuran kecil mudah diatur. Di halaman catatan dalam milimeter (0,1–10 mm). */
private fun sizeToSlider(size: Float, pxPerMm: Float? = null): Float =
    if (pxPerMm != null) (ln((size / pxPerMm).coerceIn(0.1f, 10f) / 0.1f) / ln(100f))
    else (ln(size.coerceIn(1f, MAX_SIZE)) / ln(MAX_SIZE))
private fun sliderToSize(v: Float, pxPerMm: Float? = null): Float =
    if (pxPerMm != null) (0.1f * exp(v.coerceIn(0f, 1f) * ln(100f)) * pxPerMm).coerceAtLeast(0.8f)
    else exp(v.coerceIn(0f, 1f) * ln(MAX_SIZE)).coerceIn(1f, MAX_SIZE)
private fun sizeLabel(size: Float, pxPerMm: Float?): String =
    if (pxPerMm != null) tr("%1\$s mm", formatMm(size / pxPerMm)) else "${size.toInt()}px"

/** Durasi file rekaman (ms); 0 kalau tidak bisa dibaca. Memblokir. */
private fun audioDurationMs(file: java.io.File): Long {
    if (file.length() == 0L) return 0L
    val mp = android.media.MediaPlayer()
    return try { mp.setDataSource(file.path); mp.prepare(); mp.duration.toLong() } catch (_: Exception) { 0L } finally { mp.release() }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun PaintCanvas(modifier: Modifier, listener: PaintEngine.Listener, onEngine: (PaintEngine?) -> Unit) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            CanvasSurfaceView(ctx).also { view ->
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                val engine = PaintEngine(view, info.totalMem, listener)
                view.tag = engine
                view.setOnTouchListener { _, event -> engine.onTouchEvent(event) }
                onEngine(engine)
            }
        },
        onRelease = { view ->
            (view.tag as? PaintEngine)?.release()
            view.tag = null
            onEngine(null)
        },
    )
}
