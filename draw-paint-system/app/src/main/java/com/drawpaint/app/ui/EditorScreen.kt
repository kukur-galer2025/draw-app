package com.drawpaint.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.RecordingService
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardPlan
import com.drawpaint.app.data.BookBoard
import com.drawpaint.app.data.PickPhotos
import com.drawpaint.app.data.DocBoard
import com.drawpaint.app.data.BoardTemplate
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Dock
import com.drawpaint.app.data.Element
import com.drawpaint.app.data.Elements
import com.drawpaint.app.data.EraseTarget
import com.drawpaint.app.data.Exporter
import com.drawpaint.app.data.FavPen
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Fonts
import com.drawpaint.app.data.HandwritingIndex
import com.drawpaint.app.data.InkTidy
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PageLinks
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.PagePaper
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.PageTurn
import com.drawpaint.app.data.PaletteTools
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperTemplates
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.PenTweak
import com.drawpaint.app.data.PenWidths
import com.drawpaint.app.data.QuickPen
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Replay
import com.drawpaint.app.data.SavedPalette
import com.drawpaint.app.data.Tape
import com.drawpaint.app.data.Photos
import com.drawpaint.app.data.Tapes
import com.drawpaint.app.data.TimelapseEncoder
import com.drawpaint.app.data.Tools
import com.drawpaint.app.data.VersionInfo
import com.drawpaint.app.data.Workspace
import com.drawpaint.app.data.cloud.PagePreview
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.PendingOps
import com.drawpaint.app.data.cloud.SyncSession
import com.drawpaint.app.data.cloud.WaitingInk
import com.drawpaint.app.data.quietly
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.data.ObjectCodec
import com.drawpaint.app.engine.Adjustment
import com.drawpaint.app.engine.AreaMath
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.CanvasSurfaceView
import com.drawpaint.app.engine.Command
import com.drawpaint.app.engine.DocState
import com.drawpaint.app.engine.FilterType
import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.Align
import com.drawpaint.app.engine.ImageLoader
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.InputMode
import com.drawpaint.app.engine.LayerInfo
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PageFlow
import com.drawpaint.app.engine.PagePin
import com.drawpaint.app.engine.PageStrip
import com.drawpaint.app.engine.Placed
import com.drawpaint.app.engine.StripPage
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.PlanSpot
import com.drawpaint.app.engine.PenRouter
import com.drawpaint.app.engine.PerspectiveGuide
import com.drawpaint.app.engine.ObjectArt
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.PickKind
import com.drawpaint.app.engine.Picks
import com.drawpaint.app.engine.RichText
import com.drawpaint.app.engine.Tables
import com.drawpaint.app.engine.TextArt
import com.drawpaint.app.engine.TextSpec
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.engine.SelectShape
import com.drawpaint.app.engine.SelectedArea
import com.drawpaint.app.engine.ShapeKind
import com.drawpaint.app.engine.ShapeSpec
import com.drawpaint.app.engine.Stacking
import com.drawpaint.app.engine.ShapeLines
import com.drawpaint.app.engine.Tip
import com.drawpaint.app.engine.finePx
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.Symmetry
import com.drawpaint.app.engine.SymmetryMode
import com.drawpaint.app.engine.TextDrag
import com.drawpaint.app.engine.Tool
import com.drawpaint.app.engine.VectorOp
import com.drawpaint.app.tr
import java.io.File
import kotlin.coroutines.resume
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.result.IntentSenderRequest
import androidx.compose.ui.geometry.Offset
import com.drawpaint.app.FocusTimer
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.BuiltInPalettes
import com.drawpaint.app.data.DocScanner
import com.drawpaint.app.data.DocText
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.FreeSpot
import com.drawpaint.app.data.InkLine
import com.drawpaint.app.data.MathInk
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PageTransfer
import com.drawpaint.app.data.PdfText
import com.drawpaint.app.data.PictureText
import com.drawpaint.app.data.FieldKind
import com.drawpaint.app.data.FormField
import com.drawpaint.app.data.PdfForm
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.data.TextPour
import com.drawpaint.app.data.BoardFill
import com.drawpaint.app.data.Playback
import com.drawpaint.app.data.QuickNote
import com.drawpaint.app.data.Silence
import com.drawpaint.app.data.TimelapseRatio
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.ListKind
import com.drawpaint.app.engine.PenButtonAction
import com.drawpaint.app.engine.SelectMode
import com.drawpaint.app.engine.WriteBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** Layer yang ditulisi di buku catatan: isi seleksi di keduanya dipindah dan dihapus bersama. */
private val WRITING_LAYERS = listOf(NotebookStore.INK_LAYER, NotebookStore.HIGHLIGHT_LAYER)
/** Layer bawaan halaman buku: namanya kunci sinkron, jadi tidak boleh dihapus, digabung, atau diganti namanya. */
private val NOTE_LAYERS = setOf(NotebookStore.PAPER_LAYER, NotebookStore.HIGHLIGHT_LAYER, NotebookStore.INK_LAYER)

/** Foto yang sedang dipotong ulang: bendanya dan gambar utuhnya. */
private class Trim(val thing: VectorStroke, val image: Bitmap)
/** Layer lukisan di halaman buku, di bawah tinta. Dibuat saat halaman itu pertama kali digambari; namanya kunci sinkron, jadi tidak diterjemahkan. */
private const val PAINT_LAYER = "Lukisan"
/** Foto yang bisa dipilih sekaligus, dan yang masih enak dilihat dalam satu layar papan tulis. */
private const val MAX_PHOTOS = 30
private const val PHOTOS_IN_VIEW = 4
/** Lebih luas dari susunan foto mana pun, jadi tidak ada yang dikecilkan. */
private const val ROOMY_MM = 100_000f
/** Sisi kertas tempel dan warna tulisannya; kertasnya selalu terang. */
private const val STICKY_MM = 50f
private const val STICKY_INK = 0xFF1B1B1F.toInt()
/** Zoom tulis bergeser setelah pena diangkat selama ini (ms). */
private const val ADVANCE_MS = 450L

private enum class Panel { BRUSH, SELECT, FILL, GRADIENT, SHAPE, LIQUIFY, VECTOR, COLOR, LAYERS, GUIDES, ADJUST, RECORD, COMMENTS, INSERT, WORKSPACE, CARDS, TAPE, STICKERS, STICKY, FRAMES, SEARCH, FLOW, MORE }
/** Panel milik satu alat: ikut berganti saat alatnya diganti. */
private val TOOL_PANELS = setOf(Panel.BRUSH, Panel.SELECT, Panel.FILL, Panel.GRADIENT, Panel.SHAPE, Panel.LIQUIFY, Panel.VECTOR)
private fun panelOf(t: Tool) = when (t) {
    Tool.BRUSH, Tool.ERASER, Tool.SMUDGE, Tool.BLUR -> Panel.BRUSH
    Tool.SELECT -> Panel.SELECT
    Tool.FILL -> Panel.FILL
    Tool.GRADIENT -> Panel.GRADIENT
    Tool.SHAPE -> Panel.SHAPE
    Tool.LIQUIFY -> Panel.LIQUIFY
    Tool.VECTOR_EDIT -> Panel.VECTOR
    else -> null
}
/** Tombol yang tidak mengubah isi, jadi tetap ada saat membaca dan bagi yang hanya boleh melihat. */
private val READING_ACTIONS = setOf("gallery", "pages", "search", "bookmark", "questions", "news", "comments", "share", "export", "present", "split", "record", "summary", "ask", "cards", "tape", "focus", "flow", "settings")
/** Tombol di luar daftar alat yang bisa diatur pengguna. */
private val NOTE_EXTRAS = listOf("undo", "redo", "record", "summary", "ask", "search", "bookmark", "questions", "news", "comments", "share", "export", "present", "flow", "paper", "turnpage", "rename", "versions", "settings")
private val DRAW_EXTRAS = listOf("undo", "redo", "export", "workspace", "rename", "versions", "canvas", "settings")
private val PAGES_WIDTH = 248.dp
private val PANEL_WIDTH = 360.dp

/** Sisi tanda komentar di halaman (mm). */
private enum class PickTarget { PALETTE, TIP, REFERENCE, CROP, SWAP }
/** Ikon di bar alat mengikuti jenis pena yang dipakai. */
private fun penIcon(id: String): String = when (id) {
    BrushPresets.noteFountain.id -> "fountain"
    BrushPresets.noteGel.id -> "gel"
    BrushPresets.noteFineliner.id -> "fineliner"
    BrushPresets.noteBrushPen.id -> "brushpen"
    BrushPresets.noteCalligraphy.id -> "calligraphy"
    BrushPresets.noteMarker.id -> "marker"
    BrushPresets.noteMechanical.id -> "mechanical"
    BrushPresets.notePencil.id -> "pencil"
    else -> "pen"
}

@Composable
fun EditorScreen(
    artworkId: String,
    store: ArtworkStore,
    setup: Setup,
    incomingImage: Uri?,
    incomingAsNewArtwork: Boolean,
    onIncomingHandled: () -> Unit,
    onBack: () -> Unit,
    /** Diisi saat membuka halaman buku catatan (mode catatan). */
    note: NoteSession? = null,
    /** Naik nilainya = minta editor menyimpan lalu menutup (mis. untuk membuka buku dari link undangan). */
    closeRequest: Int = 0,
    /** Buka halaman Pengaturan di atas editor. */
    onSettings: (SettingsPage) -> Unit = {},
    /** Mode fokus dinyalakan atau dimatikan; tab buku di atas editor ikut disembunyikan. */
    onFocus: (Boolean) -> Unit = {},
    /** Langsung tampilkan lembar ekspor begitu gambarnya siap. */
    exportFirst: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = setup.store
    val prefs = setup.prefs
    /** Tablet (atau HP lebar): bar melayang di atas kanvas. Layar sempit memakai bar bawah. */
    val expanded = LocalConfiguration.current.screenWidthDp >= 600

    // ================================================================ cara kerja layar
    val noteMode = note != null
    val pxPerMm = note?.pxPerMm
    /** Warna kertas halaman yang terbuka; bisa berbeda dari kertas bukunya. */
    var sheetColor by remember { mutableStateOf(note?.paper?.color) }
    /** Warna tinta bawaan di kertas ini: gelap di kertas terang, terang di kertas gelap. */
    val paperInk = sheetColor?.ink ?: 0xFF000000.toInt()
    /** Memakai alat lukis; di buku, lukisannya masuk ke [PAINT_LAYER]. */
    var drawing by remember { mutableStateOf(note == null) }
    val writing = noteMode && !drawing
    /** Pena dan jari hanya menggeser halaman. */
    var reading by remember { mutableStateOf(false) }
    /** Semua bar disembunyikan. */
    var focusMode by remember { mutableStateOf(false) }

    // ================================================================ alat
    /** Tiga tebal tiap jenis pena (mm); yang belum pernah dibuka dibaca dari setelan. */
    var widths by remember { mutableStateOf(emptyMap<String, PenWidths>()) }
    fun widthsOf(id: String) = widths[id] ?: settings.penWidths(id)
    /** Naik saat sifat pena diubah, supaya contoh di panelnya ikut berubah. */
    var penChanges by remember { mutableIntStateOf(0) }
    /** Jenis pena dengan setelan pengguna, seukuran contoh di panel (200 dpi). */
    fun styled(p: BrushSettings) = if (penChanges >= 0 && QuickPen.isQuick(p.id)) settings.penTweak(p.id).apply(p).copy(size = widthsOf(p.id).current * 200f / 25.4f) else p
    fun presetWithSaved(p: BrushSettings): BrushSettings =
        if (pxPerMm != null && QuickPen.isQuick(p.id)) settings.penTweak(p.id).apply(p).copy(size = widthsOf(p.id).current * pxPerMm)
        else p.copy(size = settings.brushSize(p.id, p.size), flow = settings.brushFlow(p.id, p.flow))
    /** Penghapus buku catatan: ukurannya juga dalam mm. */
    fun noteEraser() = BrushPresets.eraserHard.copy(size = widthsOf(QuickPen.ERASER).current * (pxPerMm ?: 1f))
    fun noteInk() = settings.penColor.takeIf { it != QuickPen.PAPER_INK } ?: paperInk

    var engine by remember { mutableStateOf<PaintEngine?>(null) }
    var artworkName by remember { mutableStateOf(tr("Karya")) }
    var tool by remember { mutableStateOf(Tool.BRUSH) }
    /** Alatnya dilepas dengan mengetuknya lagi: tidak ada yang menyala, dan menggeser tidak pernah mencoret. */
    var released by remember { mutableStateOf(false) }
    val toolOff = released && tool == Tool.HAND
    /** Halaman yang sedang ditambahi halaman baru dengan kertas pilihan sendiri. */
    var newPageAt by remember { mutableStateOf<String?>(null) }
    var customBrushes by remember { mutableStateOf(settings.customBrushes) }
    fun paintBrush() = BrushPresets.all.firstOrNull { it.id == settings.lastBrushId } ?: customBrushes.firstOrNull { it.id == settings.lastBrushId } ?: BrushPresets.all.first()
    var color by remember { mutableIntStateOf(if (noteMode) noteInk() else settings.lastColor) }
    // Buku dibuka dengan pena yang terakhir dipakai, karya dengan kuas terakhir.
    var brush by remember {
        val p = if (noteMode) BrushPresets.penTypes.firstOrNull { it.id == settings.penType } ?: BrushPresets.notePen else paintBrush()
        mutableStateOf(presetWithSaved(p).copy(color = color))
    }
    var eraser by remember { mutableStateOf(if (noteMode) noteEraser() else presetWithSaved(BrushPresets.eraserHard)) }
    var smudge by remember { mutableStateOf(presetWithSaved(BrushPresets.smudge)) }
    var blurBrush by remember { mutableStateOf(presetWithSaved(BrushPresets.blur)) }
    var recent by remember { mutableStateOf(settings.recentColors) }
    var quickInks by remember { mutableStateOf(settings.quickInks) }
    var quickHighlights by remember { mutableStateOf(settings.quickHighlights) }
    /** Warna cepat di bar yang sedang diganti. */
    var replacing by remember { mutableStateOf<Int?>(null) }
    var favPens by remember { mutableStateOf(settings.favPens) }
    var favOpen by remember { mutableStateOf(false) }
    var laserColor by remember { mutableIntStateOf(settings.laserColor) }
    val laser = remember { mutableStateListOf<LaserPoint>() }
    var zoomLocked by remember { mutableStateOf(false) }

    var panel by remember { mutableStateOf<Panel?>(null) }
    /** Panel halaman terbuka: di tablet menempel di samping kanvas, di HP melayang di atasnya. */
    var pagesOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    /** Area yang akan dijadikan tautan. */
    var linkArea by remember { mutableStateOf<FloatArray?>(null) }
    var placeOpacity by remember { mutableFloatStateOf(1f) }
    var placeName by remember { mutableStateOf(tr("Gambar")) }
    var unsaved by remember { mutableStateOf(false) }
    /** Jumlah simpanan yang belum selesai ditulis. */
    var saving by remember { mutableIntStateOf(0) }
    var saveFailed by remember { mutableStateOf<String?>(null) }
    /** Yang akan dilakukan setelah simpanan yang gagal dicoba lagi. */
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** Goresan dari simpanan yang gagal, per halaman; ikut lagi di percobaan berikutnya. */
    val unwritten = remember { HashMap<String, List<Stroke>>() }
    var toolOptions by remember { mutableStateOf(ToolOptions(selectShape = if (note != null) SelectShape.LASSO else SelectShape.RECT)) }
    var guides by remember {
        mutableStateOf(GuideOptions(stabilizer = settings.stabilizerMode, stabilizerStrength = settings.stabilizerStrength,
            postCorrection = settings.postCorrection, quickShape = prefs.quickShape))
    }
    var tips by remember { mutableStateOf(emptyList<String>()) }
    var palettes by remember { mutableStateOf(settings.palettes) }
    var activePaletteId by remember { mutableStateOf(settings.activePaletteId) }
    var workspaces by remember { mutableStateOf(settings.workspaces) }
    var reference by remember { mutableStateOf<Bitmap?>(null) }
    // Teks ketikan: kotak yang sedang disunting di halaman, dan gaya untuk kotak berikutnya.
    var typing by remember { mutableStateOf<TextEditing?>(null) }
    /** Kotak yang baru selesai; tetap tampil sebentar sampai gambarnya muncul di kertas. */
    var typed by remember { mutableStateOf<TextEditing?>(null) }
    var textFont by remember { mutableStateOf(settings.textFont) }
    var textPoints by remember { mutableFloatStateOf(settings.textSize) }
    var textColor by remember { mutableIntStateOf(settings.textColor) }
    /** Teks dokumen halaman ini (PDF); null = tidak ada yang bisa dipilih. */
    var docPick by remember { mutableStateOf<DocPick?>(null) }
    /** Alat Pilih memilih teks dokumen, bukan tulisan. */
    var pickingText by remember { mutableStateOf(false) }
    /** Stabilo selalu menarik garis lurus. */
    var straightMarker by remember { mutableStateOf(settings.straightMarker) }
    LaunchedEffect(engine, straightMarker, brush.id) { engine?.straightStroke = straightMarker && brush.id == BrushPresets.highlighter.id }
    /** Gaya bentuk berikutnya di buku catatan; tebal garisnya dalam milimeter. */
    var shapeStyle by remember { mutableStateOf(settings.shapeStyle) }
    /** Lembar warna untuk bentuk: true = isinya, false = garisnya. */
    var shapeSheet by remember { mutableStateOf<Boolean?>(null) }
    var showFonts by remember { mutableStateOf(false) }
    var tableSheet by remember { mutableStateOf(false) }
    /** Pipet dibuka dari alat Teks: warnanya untuk huruf, lalu alatnya kembali ke Teks. */
    var pipetText by remember { mutableStateOf(false) }
    val elements = remember { Elements(store) }
    /** Stiker simpanan pengguna; dibaca saat panelnya dibuka. */
    var myStickers by remember { mutableStateOf<List<Element>>(emptyList()) }
    var tapeColor by remember { mutableIntStateOf(Tapes.COLORS[0]) }
    var tapes by remember(note?.notebook?.id) {
        mutableStateOf(note?.let { Tapes.load(it.notebooks.tapesFile(it.notebook.id)) }.orEmpty())
    }
    /** Selotip yang sedang dibuka (hanya selama buku terbuka). */
    var revealedTapes by remember(note?.notebook?.id) { mutableStateOf(emptySet<String>()) }
    fun saveTapes(list: List<Tape>) {
        val s = note ?: return
        tapes = list
        DrawPaintApp.ioScope.launch { quietly { synchronized(Tapes) { Tapes.save(s.notebooks.tapesFile(s.notebook.id), tapes) } } }
    }
    // Kartu hafalan: area pertanyaan + area jawaban dari tulisan sendiri.
    var cards by remember(note?.notebook?.id) {
        mutableStateOf(note?.let { Flashcards.load(it.notebooks.cardsFile(it.notebook.id)) }.orEmpty())
    }
    var marking by remember(note?.notebook?.id) { mutableStateOf<Marking?>(null) }
    var reviewQueue by remember { mutableStateOf<List<Flashcard>?>(null) }
    fun saveCards(list: List<Flashcard>) {
        val s = note ?: return
        val before = cards
        cards = list
        // ioScope: tetap tersimpan walau buku langsung ditutup. Yang ditulis hanya perubahannya, jadi kartu yang baru datang dari perangkat lain aman.
        DrawPaintApp.ioScope.launch(Flashcards.writer) { quietly { Flashcards.commit(s.notebooks.cardsFile(s.notebook.id), before, list) } }
    }
    // Halaman diputar, di sini atau oleh teman: selotip dan kartunya pindah ke halaman pengganti.
    val turns by PageTurn.version.collectAsState()
    val turnsAtStart = remember { turns }
    LaunchedEffect(turns) {
        val s = note?.takeIf { turns != turnsAtStart } ?: return@LaunchedEffect
        val (t, c) = withContext(Dispatchers.IO) { Tapes.load(s.notebooks.tapesFile(s.notebook.id)) to Flashcards.load(s.notebooks.cardsFile(s.notebook.id)) }
        tapes = t; cards = c
    }
    // Ringkasan dan kartu buatan AI.
    val noteCloud = remember { Cloud.get(context) }
    val aiOffer = if (note != null) rememberAiOffer(noteCloud) else null
    var aiTask by remember(note?.notebook?.id) { mutableStateOf<AiTask?>(null) }
    val askState = remember(note?.notebook?.id) { AskState() }
    var asking by remember(note?.notebook?.id) { mutableStateOf(false) }
    var translating by remember(note?.pageId) { mutableStateOf<TranslateAsk?>(null) }
    /** Kolom isian halaman PDF ini, dan yang sedang dituju (-1 = tidak ada). */
    var fields by remember(note?.pageId) { mutableStateOf(emptyList<FormField>()) }
    var fieldAt by remember(note?.pageId) { mutableIntStateOf(-1) }
    var filling by remember(note?.notebook?.id) { mutableStateOf(false) }
    /** Ajakan mengisi: selesai di halaman ini, atau ditutup untuk seluruh buku. */
    var formHidden by remember(note?.pageId) { mutableStateOf(false) }
    var formOff by remember(note?.notebook?.id) { mutableStateOf(false) }
    var choiceOf by remember(note?.pageId) { mutableStateOf<FormField?>(null) }
    /** Lembar tanda tangan terbuka; isinya kolom tujuannya, atau null = di tengah layar. */
    var signing by remember(note?.pageId) { mutableStateOf<Pair<Boolean, FormField?>>(false to null) }
    /** Foto atau bagian halaman yang teksnya sedang diambil. */
    var pickText by remember(note?.pageId) { mutableStateOf<PickText?>(null) }
    var planSheet by remember { mutableStateOf(false) }
    var diagramSheet by remember(note?.notebook?.id) { mutableStateOf(false) }
    /** Ringkasan (halaman, teks) yang menunggu halaman barunya terbuka. */
    var landing by remember(note?.notebook?.id) { mutableStateOf<Pair<String, String>?>(null) }
    // Halaman lain di samping kanvas (hanya dilihat).
    var splitRef by remember(note?.notebook?.id) { mutableStateOf<SideRef?>(null) }
    var splitShare by rememberSaveable { mutableFloatStateOf(0.45f) }
    var showCanvasSize by remember { mutableStateOf(false) }
    var versions by remember { mutableStateOf<List<VersionInfo>?>(null) }
    var timelapseFrames by remember { mutableStateOf<Int?>(null) }
    var timelapseProgress by remember { mutableStateOf<Float?>(null) }
    var timelapseJob by remember { mutableStateOf<Job?>(null) }
    var lastFrameRevision by remember { mutableIntStateOf(0) }
    var pickTarget by remember { mutableStateOf(PickTarget.CROP) }
    var busy by remember { mutableStateOf<String?>(null) }
    val importTask = rememberImportTask()
    val focusState by FocusTimer.state.collectAsState()
    var showFocus by remember { mutableStateOf(false) }

    // ================================================================ mode catatan (NT)
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var pageRefresh by remember { mutableIntStateOf(0) }
    /** Bertambah setiap halaman tersimpan, supaya gambar mininya ikut baru. */
    var savedPages by remember { mutableIntStateOf(0) }
    val bookTurn = remember { Mutex() }
    var eraseTarget by remember { mutableStateOf(settings.eraseTarget) }
    var erasePartial by remember { mutableStateOf(settings.erasePartial) }
    /** Alat Pilih hanya dipinjam (lingkari lalu ketuk, tempel, taruh gambar): kembali ke pena begitu selesai. */
    var loopSelection by remember { mutableStateOf(false) }
    /** Alat yang dipakai lagi setelah pilihan sementara itu selesai. */
    var borrowedFrom by remember { mutableStateOf(Tool.BRUSH) }
    /** Yang terpilih di halaman catatan; null = tidak ada. */
    var picked by remember { mutableStateOf<PickKind?>(null) }
    /** Foto, teks, dan stiker yang ada di antara yang terpilih. */
    val picks by (engine?.picks ?: remember { MutableStateFlow(Picks(emptyList(), 0)) }).collectAsState()
    /** Buku yang sedang digambari: alat Pilih sementara memegang foto dan teksnya, bukan catnya. */
    var thingMode by remember { mutableStateOf(false) }
    var trimming by remember { mutableStateOf<Trim?>(null) }
    var recolorSheet by remember { mutableStateOf(false) }
    var zoomOn by remember { mutableStateOf(false) }
    var zoomFactor by remember { mutableFloatStateOf(3f) }
    var zoomAuto by remember { mutableStateOf(true) }
    var zoomBox by remember { mutableStateOf(floatArrayOf(0f, 0f, 1f, 1f)) }
    /** Tinggi dibagi lebar bidang tulis, dan bagian ruang kerja yang dipakainya. */
    var zoomAspect by remember { mutableFloatStateOf(0.2f) }
    var zoomShare by remember { mutableFloatStateOf(0.38f) }
    /** Goresan terakhir di halaman ini, tempat zoom tulis dimulai. */
    var lastInk by remember(artworkId) { mutableStateOf<FloatArray?>(null) }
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
    var exporting by remember { mutableStateOf<ExportItem?>(null) }
    // Cari tulisan & ubah ke teks.
    var searchText by remember { mutableStateOf("") }
    var toText by remember { mutableStateOf(false) }
    /** Pengingat dari tulisan di buku ini. */
    val desk = remember { ReminderDesk() }
    var toTextSelection by remember { mutableStateOf<SelectedArea?>(null) }
    /** Halaman + area yang perlu disorot setelah halaman itu terbuka (hasil pencarian). */
    var pendingFocus by remember { mutableStateOf(note?.focus) }

    val doc: DocState = engine?.state?.collectAsState()?.value ?: DocState()

    // ================================================================ kolaborasi (cloud)
    val sync = note?.sync
    val comments by remember(sync) { sync?.comments ?: MutableStateFlow(emptyList()) }.collectAsState()
    val syncRole = sync?.role?.collectAsState()?.value
    val readOnly = syncRole == CloudRole.VIEWER
    /** Naik saat kolaborator mengganti isi halaman ini: muat ulang dari disk tanpa menyimpan. */
    var reloadToken by remember { mutableIntStateOf(0) }
    /** Halaman yang sudah selesai dimuat ke engine. */
    var loadedPage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doc.ready, doc.background) { if (noteMode && doc.ready) sheetColor = PaperColor.custom(doc.background) }
    /** Halaman yang kertasnya sedang dipilihkan gantinya. */
    var paperFor by remember { mutableStateOf<String?>(null) }
    /** Halaman yang sudah selesai dan jumlah semuanya, selama kertas banyak halaman diganti. */
    var paperWork by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var paperJob by remember { mutableStateOf<Job?>(null) }
    /** [DocState.paper] yang sudah tersimpan; kertasnya baru digambar ulang setajam layar setelah itu. */
    var keptPaper by remember { mutableIntStateOf(-1) }
    LaunchedEffect(sync, artworkId) { sync?.reload?.collect { if (it == artworkId) reloadToken++ } }
    DisposableEffect(sync, loadedPage) {
        val p = loadedPage
        if (p != null) sync?.onPageOpened(p)
        onDispose { if (p != null) sync?.onPageClosed(p) }
    }
    val panelSpan = with(LocalDensity.current) { (PANEL_WIDTH + 16.dp).toPx() }
    LaunchedEffect(loadedPage, pendingFocus) {
        val f = pendingFocus ?: return@LaunchedEffect
        if (loadedPage != f.first) return@LaunchedEffect
        delay(150)
        val b = f.second
        val hidden = if (expanded && panel != null) panelSpan else 0f
        val left = if (prefs.leftHanded) hidden else 0f
        // Satu titik (komentar) cukup digeser ke tengah, tidak diperbesar.
        if (b[0] == b[2] && b[1] == b[3]) engine?.centerOn(b[0], b[1], left, hidden - left) else engine?.focusDoc(b[0], b[1], b[2], b[3], left, hidden - left)
        pendingFocus = null
    }

    // ================================================================ sinkron ke engine
    LaunchedEffect(engine, brush) { engine?.brush = brush }
    LaunchedEffect(engine, eraser) { engine?.eraser = eraser }
    LaunchedEffect(engine, smudge) { engine?.smudgeBrush = smudge }
    LaunchedEffect(engine, blurBrush) { engine?.blurBrush = blurBrush }
    LaunchedEffect(engine, readOnly, reading) { engine?.readOnly = readOnly || reading }
    LaunchedEffect(engine, tool, reading) {
        val e = engine ?: return@LaunchedEffect
        if (e.isTransforming && tool != Tool.TRANSFORM && tool != Tool.LIQUIFY) e.commitTransform()
        e.tool = if (reading) Tool.HAND else tool
    }
    LaunchedEffect(engine, AppTheme.dark, AppTheme.accent) { engine?.setSurround(CanvasSurround.toArgb(), AppTheme.accent.light.main.toArgb()) }
    LaunchedEffect(engine, zoomLocked) { engine?.zoomLocked = zoomLocked }
    LaunchedEffect(engine, prefs, writing, typing == null) {
        val e = engine ?: return@LaunchedEffect
        e.inputMode = prefs.inputMode
        e.palmGuard = prefs.palmGuard
        e.hoverCursor = prefs.hoverCursor
        e.smoothing = prefs.smoothing
        e.fixedPens = settings.fixedPens
        e.penSeen = settings.penSeen
        e.fitWidthWhenShort = noteMode
        e.paperNames = if (noteMode) NOTE_LAYERS else emptySet()
        e.predictionEnabled = prefs.prediction
        e.penButton = prefs.penButton; e.penButton2 = prefs.penButton2
        // Selama mengetik, urungkan berarti ketikannya, bukan halamannya.
        e.gestureUndo = prefs.gestureUndo && typing == null
        e.gestureRedo = prefs.gestureRedo && typing == null
        e.longPressPick = prefs.longPressPick
        e.rotateCanvas = prefs.rotateCanvas
        e.doubleTapZoom = prefs.doubleTapZoom
        e.scribbleErase = prefs.scribbleErase
        e.loopSelect = prefs.loopSelect
        e.alignThings = prefs.alignThings
    }
    // Layer yang dipilih sendiri di panel layer: pena dan kuas menulis ke sana sampai layer lain dipilih atau halaman berganti.
    var ownLayer by remember(artworkId) { mutableStateOf<String?>(null) }
    fun writable(l: LayerInfo) = l.name !in NOTE_LAYERS && !l.locked && l.visible && (l.type == LayerType.RASTER || l.type == LayerType.VECTOR)
    val ownName = doc.layers.firstOrNull { it.id == ownLayer && writable(it) }?.name
    LaunchedEffect(engine, writing, thingMode, pxPerMm, eraseTarget, erasePartial, ownName) {
        val e = engine ?: return@LaunchedEffect
        e.pageMm = pxPerMm ?: 0f
        e.linkedNames = if (writing) WRITING_LAYERS + listOfNotNull(ownName) + ObjectLayer.names else if (thingMode) ObjectLayer.names else emptyList()
        e.eraseNames = if (writing) eraseTarget.layers + listOfNotNull(ownName.takeIf { eraseTarget != EraseTarget.HIGHLIGHT }) else emptyList()
        e.erasePartial = writing && erasePartial
        e.eraseShapes = writing && eraseTarget != EraseTarget.HIGHLIGHT
        if (noteMode) { settings.eraseTarget = eraseTarget; settings.erasePartial = erasePartial }
    }
    // Stabilo selalu di belakang tulisan, jadi tidak ikut ke layer pilihan sendiri.
    val marker = writing && brush.id == BrushPresets.highlighter.id
    LaunchedEffect(engine, writing, marker, ownName) {
        engine?.inkLayer = if (!writing) null else if (marker) NotebookStore.HIGHLIGHT_LAYER else ownName ?: NotebookStore.INK_LAYER
    }
    LaunchedEffect(engine, setup.profile) { engine?.pressureProfile = setup.profile }
    // Sakelar yang sama ada di panel Alat bantu dan di Pengaturan.
    LaunchedEffect(prefs.quickShape) { if (guides.quickShape != prefs.quickShape) guides = guides.copy(quickShape = prefs.quickShape) }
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
    // Di buku catatan bentuk menjadi benda yang bisa diubah lagi; di mode Menggambar tetap goresan kuas.
    LaunchedEffect(engine, shapeStyle, writing, paperInk, pxPerMm) {
        engine?.shapeStyle = if (!writing) null else shapeStyle.copy(color = shapeStyle.color.takeIf { it != QuickPen.PAPER_INK } ?: paperInk, line = shapeStyle.line * (pxPerMm ?: 1f), px = finePx(pxPerMm ?: 0f))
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
        setup.edit { it.copy(quickShape = guides.quickShape) }
    }
    LaunchedEffect(color) {
        brush = brush.copy(color = color)
        when {
            drawing -> settings.lastColor = color
            brush.id == BrushPresets.highlighter.id -> settings.highlightColor = color
            else -> settings.penColor = if (color == paperInk) QuickPen.PAPER_INK else color
        }
        delay(800)
        recent = (listOf(color) + recent.filter { it != color }).take(20)
        settings.recentColors = recent
    }
    LaunchedEffect(doc.revision) {
        if (doc.ready && doc.revision > 0) unsaved = true
    }
    // Filter dibatalkan bila panelnya ditutup tanpa "Terapkan".
    LaunchedEffect(panel) { if (panel != Panel.ADJUST && doc.filtering) engine?.cancelFilter() }

    // ================================================================ halaman bersambung
    /** Papan tulis: satu ruang luas tanpa tepi, bukan halaman yang disusun. */
    val openBoard = note?.board == true
    val flow = if (noteMode && !openBoard) prefs.pageFlow else PageFlow.SINGLE
    val pictures = remember(store) { PagePictures(store) }
    /** Tanda simpanan terakhir tiap halaman, untuk mengenali isi yang masih sama dengan yang ada di memori. */
    val stamps = remember { HashMap<String?, Long>() }
    /** Halaman yang dilewati selama menggulir; -1 = diam. */
    var seenPage by remember { mutableIntStateOf(-1) }
    /** Halaman baru yang akan dituju begitu susunannya siap. */
    var glideTarget by remember { mutableStateOf<String?>(null) }
    val goTo = remember { arrayOf<(Int) -> Unit>({}) }
    LaunchedEffect(openBoard) { if (openBoard) seenPage = -1 }
    /** Halaman mana saja yang papan tulis. */
    val boards by produceState<Pair<List<String>, Set<String>>?>(null, note?.notebook?.pages, pageRefresh) {
        val ids = note?.notebook?.pages ?: return@produceState
        value = withContext(Dispatchers.IO) { ids to ids.filterTo(HashSet()) { id -> runCatching { OpenBoard.has(store.meta(id)) }.getOrDefault(false) } }
    }
    /** Halaman biasa yang bersambung di sekitar halaman ini; papan tulis dibuka sendiri. Null = belum terbaca. */
    val run = note?.let { s -> boards?.takeIf { it.first == s.notebook.pages }?.let { (ids, open) -> pageRun(ids.map { it in open }, s.pageIndex) } }
    /** Papan tulis tepat sesudah halaman bersambung ini. */
    val boardAfter = run?.takeIf { !openBoard }?.let { it.last + 1 }?.takeIf { it in note?.notebook?.pages.orEmpty().indices }
    /** Halaman pertama di susunan yang sedang dipakai kanvas. */
    val runStart = remember { IntArray(1) }
    LaunchedEffect(engine, flow, readOnly, boardAfter) { engine?.let { it.pageFlow = flow; it.tail = if (readOnly && boardAfter == null) 0f else (if (flow.vertical) 72f else 176f) * context.resources.displayMetrics.density } }
    LaunchedEffect(engine, typing == null) { engine?.stayPut = typing != null }
    LaunchedEffect(engine, pictures) { engine?.let { it.pageImages(pictures::want); pictures.run(it) } }
    LaunchedEffect(engine, sync) { sync?.restored?.collect { engine?.stalePage(it); pageRefresh++ } }
    LaunchedEffect(engine, flow, note?.notebook?.pages, note?.notebook?.paper, pageRefresh, doc.width, doc.height, doc.background, run) {
        val e = engine ?: return@LaunchedEffect
        val s = note ?: return@LaunchedEffect
        if (flow == PageFlow.SINGLE || run == null) return@LaunchedEffect
        val paper = s.paper.color.argb
        val open = loadedPage.takeIf { doc.ready }
        val pages = withContext(Dispatchers.IO) {
            s.notebook.pages.slice(run).map { id ->
                if (id == open) StripPage(id, doc.width.toFloat(), doc.height.toFloat(), doc.background)
                else runCatching { store.meta(id) }.getOrNull().let { m -> StripPage(id, (m?.width ?: s.paper.widthPx).toFloat(), (m?.height ?: s.paper.heightPx).toFloat(), m?.background ?: paper) }
            }
        }
        runStart[0] = run.first
        e.setStrip(PageStrip(pages, flow, 5f * s.pxPerMm))
        glideTarget?.let { id -> glideTarget = null; goTo[0](s.notebook.pages.indexOf(id)) }
    }

    // ================================================================ muat karya + versi otomatis (FL-07)
    // Nilai saat efeknya dijadwalkan. Kalau `engine` dibaca di dalam efek, putaran pertama (kunci null) sudah melihat
    // mesin yang baru lahir, lalu putaran kedua memuat halaman yang sama sekali lagi.
    val opener = engine
    LaunchedEffect(opener, artworkId, reloadToken) {
        val e = opener ?: return@LaunchedEffect
        loadedPage = null
        // Ukuran nyata: 1 cm di papan = 1 cm di layar.
        e.homeScale = if (openBoard) note?.paper?.let { context.resources.displayMetrics.densityDpi / it.dpi.toFloat() } else null
        e.lastSpot = if (openBoard) settings.boardSpot(artworkId) else null
        sync?.onPageOpening(artworkId)
        val stamp = withContext(Dispatchers.IO) { store.stamp(artworkId) }
        val left = stamps[e.openPage]
        // Halaman yang baru saja ditinggalkan masih ada di memori, lengkap dengan riwayat urungkannya.
        val again = if (noteMode && e.openPage != artworkId) e.reopen(artworkId, stamp, left) else null
        val data = if (again != null) null else withContext(Dispatchers.IO) {
            if (!noteMode) quietly { store.createVersion(artworkId, auto = true) }
            runCatching { store.load(artworkId) }.getOrNull()
        }
        if (data == null && again == null) { toast(context, tr("Karya tidak bisa dibuka")); onBack(); return@LaunchedEffect }
        unsaved = false
        if (data != null) { artworkName = data.meta.name; e.open(data, if (noteMode) artworkId else null, left) }
        stamps[artworkId] = stamp
        if (noteMode) {
            // Pena menulis di layer Tinta, stabilo di layer Stabilo, kuas lukis di layernya sendiri.
            val target = if (brush.id == BrushPresets.highlighter.id) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER
            if (drawing) e.usePaintLayer(PAINT_LAYER, NotebookStore.INK_LAYER) else (again?.firstOrNull { it.name == target }?.id ?: data?.meta?.layers?.firstOrNull { it.name == target }?.id)?.let { e.setActiveLayer(it) }
            if (zoomOn) e.zoomRect = zoomBox
        }
        e.pageReady()
        loadedPage = artworkId
    }
    if (openBoard) {
        DisposableEffect(engine, loadedPage) { val page = loadedPage; onDispose { if (page != null) engine?.spotNow()?.let { settings.setBoardSpot(page, it) } } }
        LaunchedEffect(savedPages) { loadedPage?.let { p -> engine?.spotNow()?.let { settings.setBoardSpot(p, it) } } }
    }
    engine?.let { e -> note?.let { s -> if (loadedPage == artworkId && doc.ready && keptPaper == doc.paper) SharpPaper(e, store, artworkId, s.paper, keptPaper) } }
    LaunchedEffect(opener) {
        val e = opener ?: return@LaunchedEffect
        // BR-12: ujung kuas dari gambar yang pernah diimpor.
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
    /**
     * Tulis perubahan halaman ini. [after] dijalankan setelah berkasnya benar-benar tersimpan; bila gagal, [failed] yang
     * dijalankan (atau tetap [after] bila tidak diisi), dan isinya ikut lagi di simpanan berikutnya.
     */
    fun saveNow(failed: (() -> Unit)? = null, after: (() -> Unit)? = null) {
        val e = engine
        val page = artworkId
        if (e == null || !doc.ready || !store.exists(page)) { after?.invoke(); return }
        // Halaman ini belum selesai dimuat, jadi kanvas masih memegang isi halaman sebelumnya; atau isinya baru saja diganti kolaborator.
        if (loadedPage != page || sync?.canSave(page) == false) { after?.invoke(); return }
        typing?.commit()
        val strokes = unwritten.remove(page).orEmpty() + e.takeStrokeLog()
        val drawn = sync?.drawnUpTo(page)
        unsaved = false
        saving++
        e.save(force = !store.hasThumb(page)) { read ->
            val data = read.getOrNull()
            // Tetap lewat antrean walau tidak ada yang berubah: [after] harus menunggu simpanan sebelumnya selesai.
            DrawPaintApp.saves.submit {
                // Tulisan yang baru selesai dipindah atau ditempel dilaporkan engine sesaat sebelum simpanan ini.
                val log = strokes + withContext(Dispatchers.Main) { if (loadedPage == page) e.takeStrokeLog() else emptyList() }
                val error = read.exceptionOrNull() ?: runCatching {
                    val at = store.writing(page) {
                        // Sejak simpanan ini dikirim, isi halaman bisa saja sudah diganti gabungan dengan kolaborator.
                        if (sync?.canSave(page) == false) return@writing null
                        if (data != null) store.save(page, data)
                        if (log.isNotEmpty()) store.appendStrokes(page, log)
                        if (drawn != null) sync?.onPageSaved(page, drawn)
                        if (data != null) store.stamp(page) else null
                    }
                    if (at != null) withContext(Dispatchers.Main) { stamps[page] = at; savedPages++ }
                }.exceptionOrNull()
                withContext(Dispatchers.Main) {
                    saving--
                    if (error == null) { saveFailed = null; after?.invoke(); return@withContext }
                    val why = reasonOf(error)
                    if (saveFailed == null) toast(context, tr("Gagal menyimpan: %1\$s", why))
                    saveFailed = why
                    if (loadedPage == page) { data?.let(e::saveFailed); unwritten[page] = log; unsaved = true }
                    if (failed != null) failed() else after?.invoke()
                }
            }
        }
    }
    val paperAtOpen = remember(loadedPage, doc.ready) { doc.paper }
    LaunchedEffect(loadedPage, doc.ready, doc.paper) {
        if (loadedPage != artworkId || !doc.ready) return@LaunchedEffect
        val v = doc.paper
        if (v == paperAtOpen) keptPaper = v else saveNow(failed = {}) { keptPaper = v }
    }
    // Harus lambda, bukan ::saveNow: referensi fungsi lokal selalu dianggap sama (equals), sehingga state tetap memegang
    // versi pertama yang dibuat sebelum halaman siap dan simpan otomatis tidak pernah berjalan.
    val saveRef by rememberUpdatedState { after: (() -> Unit)? -> saveNow(after = after) }
    val syncSave by rememberUpdatedState { page: String, done: (Boolean) -> Unit ->
        if (engine == null || !doc.ready || page != artworkId || page != loadedPage || sync?.canSave(page) == false) done(false)
        else saveNow(failed = { done(false) }) { done(true) }
    }
    LaunchedEffect(sync, engine) {
        sync?.engine = engine
        sync?.saver = { page, done -> syncSave(page, done) }
    }
    DisposableEffect(sync) { onDispose { sync?.engine = null; sync?.saver = null } }
    fun endTyping() {
        val t = typing ?: return
        t.finish()
        typing = null; typed = t
        scope.launch {
            delay(80)
            if (typed === t) typed = null
            delay(60)
            engine?.takeFocus()
        }
    }
    /** Simpan sebelum meninggalkan halaman; tempelan atau tulisan yang masih melayang dipasang dulu supaya tidak hilang. */
    /** Yang masih melayang (isi Pindahkan, foto yang baru disisipkan) dipasang di tempatnya sekarang. */
    fun settleMoves() {
        if (doc.transforming) { engine?.commitTransform(); if (tool == Tool.TRANSFORM) tool = Tool.BRUSH }
        if (doc.placingImage) engine?.commitPlace(placeName)
    }
    fun leaveAfterSave(after: () -> Unit) {
        endTyping()
        settleMoves()
        saveNow(failed = { leaving = after }, after = after)
    }
    /** Yang tampil di bawah judul. */
    val saveState = if (saveFailed != null) SaveState.FAILED else if (unsaved || saving > 0) SaveState.SAVING else SaveState.SAVED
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
    // Yang ditulis teman selagi layarnya mati atau aplikasi lain di depan belum terlihat.
    DisposableEffect(lifecycleOwner, sync) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_START) sync?.onWatching(true) else if (event == Lifecycle.Event.ON_STOP) sync?.onWatching(false) }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val news by remember(sync) { sync?.news ?: MutableStateFlow(SyncSession.NewsState()) }.collectAsState()

    // ================================================================ timelapse (UX-05)
    val recordFrames = prefs.timelapse && (!noteMode || prefs.timelapseNotes)
    LaunchedEffect(doc.revision, recordFrames) {
        val e = engine ?: return@LaunchedEffect
        if (doc.revision < lastFrameRevision) lastFrameRevision = 0 // revisi mulai ulang setelah versi dipulihkan
        if (!recordFrames || !doc.ready || doc.revision - lastFrameRevision < 2) return@LaunchedEffect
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

    fun layerNamed(name: String) = doc.layers.firstOrNull { it.name == name }?.id
    /** Kembalikan layer aktif sesuai alat (pena -> Tinta, stabilo -> Stabilo, melukis -> [PAINT_LAYER]), atau ke [ownLayer]. */
    fun restoreNoteLayer() {
        if (!noteMode) return
        val highlight = !drawing && brush.id == BrushPresets.highlighter.id
        val own = doc.layers.firstOrNull { it.id == ownLayer && writable(it) }
        if (own != null && !highlight) engine?.setActiveLayer(own.id)
        else if (drawing) engine?.usePaintLayer(PAINT_LAYER, NotebookStore.INK_LAYER)
        else layerNamed(if (highlight) NotebookStore.HIGHLIGHT_LAYER else NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) }
    }

    /** Alat Pilih untuk satu benda saja. Kalau pengguna memang sedang memakai alat Pilih, alatnya tidak ditukar balik. */
    fun borrowSelect() {
        if (tool == Tool.SELECT) return
        borrowedFrom = if (tool == Tool.SHAPE) Tool.SHAPE else Tool.BRUSH
        tool = Tool.SELECT; loopSelection = true
    }

    fun holdThings() {
        if (writing || !noteMode) return
        thingMode = true
        engine?.linkedNames = ObjectLayer.names
    }
    /** Taruh foto, stiker, atau teks: di buku langsung terpilih dan bisa digeser, di kanvas lukis menjadi layer sendiri. */
    fun addThings(list: List<PageObject>, name: String, topLeft: FloatArray? = null) {
        val e = engine ?: return
        panel = null
        holdThings()
        if (e.addObjects(list, name, topLeft = topLeft) && noteMode) borrowSelect()
    }
    /** Kanvas lukis: letak gambarnya diatur dulu, lalu dipasang sebagai layer. */
    fun placeBitmap(bmp: Bitmap, name: String, exact: Boolean = false) {
        panel = null
        placeOpacity = 1f; placeName = name
        engine?.beginPlaceImage(bmp, exact)
    }
    /** Foto baru tidak memenuhi halaman, supaya masih ada tempat menulis di sekitarnya. */
    fun photoRoom() = (engine?.room() ?: floatArrayOf(doc.width.toFloat(), doc.height.toFloat())).let { floatArrayOf(it[0] * 0.6f, it[1] * if (openBoard) 0.7f else 0.5f) }
    fun addPhotos(uris: List<Uri>) = scope.launch {
        val e = engine ?: return@launch
        val room = photoRoom(); val page = e.openPage
        var still = 0
        // Banyak foto perlu beberapa detik untuk dibaca.
        fun say(n: Int) { if (uris.size > 1) busy = tr("Memasukkan foto %1\$s dari %2\$s…", n, uris.size) }
        val list = try {
            withContext(Dispatchers.IO) { PickPhotos.inOrder(context, uris) }.mapIndexedNotNull { i, uri -> say(i + 1); withContext(Dispatchers.IO) { Photos.read(context, uri, room) { still++ } } }
        } finally { if (uris.size > 1) busy = null }
        if (e !== engine || e.openPage != page) { toast(context, tr("Fotonya belum masuk karena halamannya berganti. Coba lagi.")); return@launch }
        if (still > 0) toast(context, tr("GIF ini terlalu besar untuk bergerak, jadi dipasang sebagai gambar diam"))
        if (list.size < uris.size) toast(context, if (uris.size == 1) tr("Gambar tidak bisa dibuka") else tr("%1\$s gambar tidak bisa dibuka", uris.size - list.size))
        if (list.isEmpty()) return@launch
        // Di papan tulis foto yang banyak mendapat tempat kosong sendiri, tidak dijejalkan ke satu layar.
        val mm = (pxPerMm ?: 1f) * e.farScale()
        if (openBoard && list.size > PHOTOS_IN_VIEW) {
            val (cells, _) = BookBoard.cells(list.map { floatArrayOf(it.width / mm, it.height / mm) }, ROOMY_MM)
            panel = null
            if (e.addArranged(list, cells.map { floatArrayOf(it.x * mm, it.y * mm) }, BookBoard.SPACE * mm)) return@launch
        }
        addThings(list, tr("Gambar"))
    }
    fun swapPhoto(uri: Uri) {
        val old = picks.objects.singleOrNull()?.second ?: return
        scope.launch {
            val fresh = withContext(Dispatchers.IO) { Photos.read(context, uri, photoRoom()) }
            if (fresh == null) { toast(context, tr("Gambar tidak bisa dibuka")); return@launch }
            engine?.editPicked { s -> if (s.seed == old.seed) s.with(fresh.copy(opacity = s.obj!!.opacity), ObjectMath.swapped(s.quad, fresh.width, fresh.height)) else s }
        }
    }
    fun trimPhoto() {
        val s = picks.objects.singleOrNull()?.second ?: return
        scope.launch {
            val whole = withContext(Dispatchers.IO) { Photos.whole(s.obj!!) }
            if (whole == null) toast(context, tr("Gambar tidak bisa dibuka")) else trimming = Trim(s, whole)
        }
    }

    // ================================================================ impor gambar (IM-01..IM-06)
    fun importUri(uri: Uri, asNew: Boolean) {
        val e = engine ?: return
        if (noteMode) { addPhotos(listOf(uri)); return }
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, maxDim = maxOf(doc.width, doc.height, 1024)) }.getOrNull() }
            if (result == null) { toast(context, tr("Gambar tidak bisa dibuka")); return@launch }
            if (result.downscaled) toast(context, tr("Gambar diperkecil agar muat di canvas"))
            placeBitmap(result.bitmap, tr("Gambar"), exact = asNew)
            if (asNew) e.commitPlace(tr("Gambar"))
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
        toast(context, tr("Ujung kuas ditambahkan"))
    }

    fun loadReference(uri: Uri) = scope.launch {
        val bmp = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(context, uri, 1600).bitmap }.getOrNull() }
        if (bmp == null) toast(context, tr("Gambar referensi tidak bisa dibuka")) else reference = bmp
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (pickTarget) {
            PickTarget.PALETTE -> addPaletteFromImage(uri)
            PickTarget.TIP -> addTip(uri)
            PickTarget.REFERENCE -> loadReference(uri)
            PickTarget.SWAP -> swapPhoto(uri)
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
    val multiPicker = rememberLauncherForActivityResult(remember { PickPhotos(MAX_PHOTOS) }) { uris ->
        val e = engine ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (noteMode) { addPhotos(uris); return@rememberLauncherForActivityResult }
        // Kanvas lukis: satu gambar diatur dulu letaknya, yang banyak langsung menjadi layer.
        if (uris.size == 1) { importUri(uris[0], asNew = false); return@rememberLauncherForActivityResult }
        scope.launch {
            var count = 0
            for (uri in withContext(Dispatchers.IO) { PickPhotos.inOrder(context, uris) }) {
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
    /** Kotak yang sedang dipilih; null bila tidak ada pilihan. */
    fun selectedArea(): FloatArray? = engine?.let { e -> e.pickedBounds() ?: e.selectionSnapshot()?.bounds }

    fun openExport(picked: List<String>? = null, onlyArea: Boolean = false, part: FloatArray? = null) {
        panel = null
        val area = part ?: selectedArea()
        settleMoves()
        val s = note
        exporting = ExportItem(
            name = s?.notebook?.name ?: artworkName, book = s?.notebook, pages = s?.notebook?.pages ?: listOf(artworkId), dpi = s?.paper?.dpi ?: 300,
            current = s?.pageId, picked = picked, area = area, areaFirst = onlyArea && area != null,
            // Kanvas menghitung layer penyesuaian dan kliping, yang tidak ada di berkas tersimpan.
            canvas = if (s != null) null else ({ clear -> engine?.let { e -> suspendCancellableCoroutine { c -> e.export(clear) { bmp -> c.resume(bmp) } } } }),
            onTimelapse = if (recordFrames) ({ scope.launch { timelapseFrames = withContext(Dispatchers.IO) { store.timelapseFrames(artworkId).size } } }) else null,
            prepare = { suspendCancellableCoroutine { c -> saveNow { c.resume(Unit) } } },
        )
    }

    var exportAsked by rememberSaveable { mutableStateOf(exportFirst) }
    LaunchedEffect(doc.ready) { if (doc.ready && exportAsked) { exportAsked = false; openExport() } }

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

    fun exportTimelapse(ratio: TimelapseRatio, seconds: Int) {
        timelapseFrames = null
        timelapseProgress = 0f
        // Videonya selalu ditutup dengan gambar yang sekarang, walau belum sempat terekam.
        val now = CompletableDeferred<Bitmap?>()
        engine?.snapshot(1080) { now.complete(it) } ?: now.complete(null)
        timelapseJob = DrawPaintApp.ioScope.launch {
            val out = Exporter.exportFile(context, artworkName + "-timelapse", "mp4")
            val last = File(out.path + ".jpg")
            val r = runCatching {
                withTimeoutOrNull(5000) { now.await() }?.let { b -> last.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }; b.recycle() }
                TimelapseEncoder.encode(store.timelapseFrames(artworkId) + listOf(last).filter { it.exists() }, out, ratio, seconds) { p -> ensureActive(); scope.launch { if (timelapseProgress != null) timelapseProgress = p } }
                Exporter.saveVideo(context, out, artworkName + "-timelapse") ?: error(tr("Gagal menyimpan video"))
            }
            out.delete()
            last.delete()
            scope.launch {
                timelapseProgress = null
                val e = r.exceptionOrNull()
                if (e == null) toast(context, tr("Video tersimpan di Movies/Prima-Notes")) else if (e !is CancellationException) toast(context, tr("Gagal: %1\$s", reasonOf(e)))
            }
        }
    }

    // ================================================================ versi (FL-07)
    fun refreshVersions() = scope.launch { versions = withContext(Dispatchers.IO) { store.listVersions(artworkId) } }
    fun restoreVersion(v: VersionInfo) {
        val e = engine ?: return
        val page = artworkId
        busy = tr("Memulihkan versi…")
        saveNow {
            DrawPaintApp.ioScope.launch {
                val data = runCatching { store.restoreVersion(page, v.id); if (noteMode) null else store.load(page) }
                withContext(Dispatchers.Main) {
                    busy = null
                    data.onSuccess {
                        e.takeStrokeLog(); stamps.remove(page); unsaved = false; versions = null
                        if (it != null) { e.open(it); e.pageReady() }
                        // Halaman buku dimuat ulang seperti kiriman teman, dan isinya yang baru dikirim ke mereka.
                        else { loadedPage = null; reloadToken++; sync?.onPagesChanged(listOf(page)) }
                        toast(context, tr("Versi dipulihkan"))
                    }.onFailure { toast(context, tr("Gagal memulihkan: %1\$s", reasonOf(it))) }
                }
            }
        }
    }

    // ================================================================ mode catatan: layer, pen, zoom, rekaman, halaman, PDF
    fun togglePanel(p: Panel) { panel = if (panel == p) null else p }
    fun useTool(t: Tool) {
        tool = t
        released = false
        if (panel in TOOL_PANELS) panel = panelOf(t)
    }
    /** Lepas alatnya: jari dan pena hanya menggeser dan memperbesar sampai sebuah alat diketuk lagi. */
    fun releaseTool() {
        tool = Tool.HAND
        released = true
        if (panel in TOOL_PANELS) panel = null
    }
    /** Alat yang sedang dipakai diketuk lagi: panelnya ditutup dulu kalau terbuka, lalu alatnya dilepas. Saat melukis, panelnya yang dibuka. */
    fun tapAgain(p: Panel?) {
        if (p != null && (drawing || panel == p)) togglePanel(p) else if (tool == Tool.HAND) useTool(Tool.BRUSH) else releaseTool()
    }
    /** Ketukan pertama memilih alat, ketukan kedua melepasnya. */
    fun pickTool(t: Tool) { if (tool != t || toolOff) useTool(t) else tapAgain(panelOf(t)) }
    /** Jenis pena yang terakhir dipakai untuk alat ini. */
    fun typeOf(types: List<BrushSettings>, id: String) = types.firstOrNull { it.id == id } ?: types.first()
    fun useNotePen(p: BrushSettings, ink: Int? = null) {
        if (BrushPresets.penTypes.any { it.id == p.id }) settings.penType = p.id
        if (BrushPresets.pencilTypes.any { it.id == p.id }) settings.pencilType = p.id
        val c = ink ?: if (p.id == BrushPresets.highlighter.id) settings.highlightColor else noteInk()
        useTool(Tool.BRUSH)
        brush = presetWithSaved(p).copy(color = c)
        color = c
        if (doc.layers.none { it.id == ownLayer && writable(it) }) ownLayer = null
        restoreNoteLayer()
    }
    fun pickNotePen(p: BrushSettings) { if (tool == Tool.BRUSH && brush.id == p.id) tapAgain(Panel.BRUSH) else useNotePen(p) }
    fun saveWidths(key: String, w: PenWidths) {
        widths = widths + (key to w)
        settings.setPenWidths(key, w)
        val px = w.current * (pxPerMm ?: return)
        if (key == QuickPen.ERASER) eraser = eraser.copy(size = px) else if (brush.id == key) brush = brush.copy(size = px)
    }
    fun tweakPen(change: (PenTweak) -> PenTweak) {
        settings.setPenTweak(brush.id, change(settings.penTweak(brush.id)))
        penChanges++
        BrushPresets.byId(brush.id)?.let { brush = presetWithSaved(it).copy(color = color) }
    }
    fun useFavorite(f: FavPen) {
        val base = BrushPresets.byId(f.brushId) ?: return
        val w = widthsOf(base.id)
        val slot = w.mm.indexOfFirst { kotlin.math.abs(it - f.mm) < 0.02f }
        saveWidths(base.id, if (slot >= 0) w.use(slot) else w.set(f.mm))
        useNotePen(base, if (f.color == QuickPen.PAPER_INK) paperInk else f.color)
    }

    fun startDrawing() {
        drawing = true
        if (panel in TOOL_PANELS) panel = null
        tool = Tool.BRUSH
        color = settings.lastColor
        brush = presetWithSaved(paintBrush()).copy(color = color)
        eraser = presetWithSaved(BrushPresets.eraserHard)
        restoreNoteLayer()
    }
    fun startWriting() {
        drawing = false
        if (panel in TOOL_PANELS || panel == Panel.LAYERS || panel == Panel.ADJUST) panel = null
        eraser = noteEraser()
        useNotePen(typeOf(BrushPresets.penTypes, settings.penType))
    }
    fun switchMode(m: WorkMode) {
        panel = null
        settleMoves()
        if (m != WorkMode.FOCUS) { focusMode = false; reading = m == WorkMode.READ }
        if (reading || m == WorkMode.DRAW) zoomOn = false
        engine?.deselect()
        when (m) {
            WorkMode.WRITE -> if (drawing && noteMode) startWriting()
            WorkMode.DRAW -> if (!drawing) startDrawing()
            WorkMode.READ -> Unit
            WorkMode.FOCUS -> {
                // Bar mode fokus hanya berisi pena, stabilo, dan penghapus: alat lain tidak boleh tertinggal aktif di baliknya.
                if (!reading && tool != Tool.BRUSH && tool != Tool.ERASER) useTool(Tool.BRUSH)
                focusMode = true
            }
        }
    }
    val mode = when { focusMode -> WorkMode.FOCUS; reading -> WorkMode.READ; drawing -> WorkMode.DRAW; else -> WorkMode.WRITE }

    // ================================================================ melingkari untuk kartu hafalan dan selotip
    val circling = marking != null && writing && !reading && tool == Tool.SELECT
    /** Bentuk alat Pilih sebelum mulai melingkari; dikembalikan setelah selesai. */
    var shapeBefore by remember { mutableStateOf(toolOptions.selectShape) }
    fun startMarking(m: Marking) {
        if (readOnly) return
        if (marking == null) shapeBefore = toolOptions.selectShape
        if (mode != WorkMode.WRITE) switchMode(WorkMode.WRITE)
        panel = null
        engine?.deselect()
        // Pertanyaan biasanya dilingkari; selotip ditarik seperti menempelkannya.
        if (marking == null || marking!!::class != m::class) toolOptions = toolOptions.copy(selectShape = if (m is Marking.Card) SelectShape.LASSO else SelectShape.RECT, selectMode = SelectMode.NEW)
        useTool(Tool.SELECT)
        loopSelection = false
        marking = m
    }
    /** Pasang selotip di kotak [b] halaman ini. */
    fun coverArea(b: FloatArray): Boolean {
        val s = note ?: return false
        if (tapes.size >= Tapes.MAX_PER_NOTEBOOK) { toast(context, tr("Selotip di buku ini sudah terlalu banyak")); return false }
        val pad = 0.5f * s.pxPerMm
        saveTapes(tapes + Tapes.create(s.pageId, floatArrayOf(b[0] - pad, b[1] - pad, b[2] + pad, b[3] + pad), tapeColor))
        return true
    }
    val markTick = rememberTick()
    fun markArea(outline: FloatArray) {
        val s = note ?: return
        val e = engine ?: return
        when (val m = marking) {
            is Marking.Card -> {
                // Di halaman PDF kotaknya menempel ke kata yang dilingkari, yang sudah setinggi barisnya.
                val words = docPick?.text?.words { x, y -> AreaMath.inside(outline, x, y) }.orEmpty()
                val b = e.contentBox(outline, words)
                val padX = (if (words.isEmpty()) 1f else 0.3f) * s.pxPerMm
                val padY = if (words.isEmpty()) padX else 0f
                val side = CardSide(s.pageId, b[0] - padX, b[1] - padY, b[2] + padX, b[3] + padY)
                if (m.front == null) marking = m.copy(front = side)
                else if (cards.size >= Flashcards.MAX_PER_NOTEBOOK) toast(context, tr("Kartu di buku ini sudah terlalu banyak"))
                else { saveCards(cards + Flashcards.create(m.front, side)); marking = Marking.Card(made = m.made + 1) }
            }
            is Marking.Cover -> if (coverArea(FrameMath.boundsOf(outline))) marking = Marking.Cover(m.made + 1)
            null -> return
        }
        markTick()
    }
    /** Mundur selangkah: pertanyaan yang salah dilingkari, atau kartu dan selotip yang terakhir dibuat. */
    fun markBack() {
        when (val m = marking) {
            is Marking.Card -> if (m.front != null) marking = m.copy(front = null) else cards.maxByOrNull { it.created }?.let { last ->
                saveCards(cards - last)
                marking = Marking.Card(last.front, (m.made - 1).coerceAtLeast(0))
            }
            is Marking.Cover -> { tapes.lastOrNull()?.let { saveTapes(tapes - it) }; marking = Marking.Cover((m.made - 1).coerceAtLeast(0)) }
            null -> Unit
        }
    }
    fun endMarking() {
        val m = marking ?: return
        marking = null
        toolOptions = toolOptions.copy(selectShape = shapeBefore)
        if (tool == Tool.SELECT) useTool(Tool.BRUSH)
        if (m is Marking.Card && m.made > 0) panel = Panel.CARDS
    }
    // Teks dokumen: dipilih dengan alat Pilih atau jari yang ditahan, dan jadi tempat menempel stabilo lurus.
    LaunchedEffect(engine, loadedPage, note?.pageId, keptPaper) {
        val e = engine ?: return@LaunchedEffect
        val id = note?.pageId
        docPick = null; e.textPicker = null; e.lineSnap = null
        if (id == null || loadedPage != id) return@LaunchedEffect
        val text = withContext(Dispatchers.IO) { DocText(PdfText.load(store.dir(id))) }
        if (text.isEmpty) return@LaunchedEffect
        val pick = DocPick(text, 2.5f * (pxPerMm ?: 1f))
        docPick = pick
        e.textPicker = { phase, x, y -> if (phase == TextDrag.HOLD && marking != null) false else pick.on(phase, x, y).also { used -> if (used && phase == TextDrag.HOLD) markTick() } }
        e.lineSnap = text::along
    }
    LaunchedEffect(engine, pickingText, tool, marking) { engine?.pickText = pickingText && marking == null; if (tool != Tool.SELECT) docPick?.clear() }
    LaunchedEffect(reading) { docPick?.clear() }
    val onArea by rememberUpdatedState<(FloatArray) -> Unit> { markArea(it) }
    LaunchedEffect(engine, circling) { engine?.areaHandler = if (circling) ({ onArea(it) }) else null }
    LaunchedEffect(engine, marking, panel == Panel.CARDS, cards, note?.pageId) {
        val e = engine ?: return@LaunchedEffect
        val page = note?.pageId
        val sides = if (panel == Panel.CARDS && page != null) Flashcards.on(cards, page).flatMap { listOf(it.front, it.back) } else listOfNotNull((marking as? Marking.Card)?.front)
        e.setMarkBoxes(sides.filter { it.pageId == page && it.text == null }.map { floatArrayOf(it.l, it.t, it.r, it.b) })
    }
    // Yang hanya boleh melihat selalu membaca.
    LaunchedEffect(readOnly) { if (readOnly) { reading = true; panel = panel?.takeIf { it !in TOOL_PANELS } } }
    // Halaman 300 dpi membutuhkan piksel lebih banyak untuk garis setebal yang sama.
    LaunchedEffect(pxPerMm) {
        if (!writing) return@LaunchedEffect
        eraser = noteEraser()
        BrushPresets.byId(brush.id)?.takeIf { QuickPen.isQuick(it.id) }?.let { brush = presetWithSaved(it).copy(color = color) }
    }
    // Kertas gelap: tinta bawaan ikut berganti supaya tetap terbaca.
    var inkBefore by remember { mutableIntStateOf(paperInk) }
    LaunchedEffect(paperInk) {
        if (writing && color == inkBefore && brush.id != BrushPresets.highlighter.id) color = paperInk
        inkBefore = paperInk
    }
    LaunchedEffect(doc.placingImage) { if (!doc.placingImage && doc.ready) restoreNoteLayer() }

    // ---------------------------------------------------------------- zoom tulis
    val writeBox = remember(doc.width, doc.height, zoomAspect, zoomFactor, note?.paper, pxPerMm) {
        val mm = pxPerMm ?: 1f
        val ruled = note?.paper?.takeIf { it.pattern.ruled }
        WriteBox(
            doc.width.toFloat(), doc.height.toFloat(), zoomAspect, zoomFactor, (ruled?.margin?.takeIf { it > 0f }?.plus(1f) ?: 8f) * mm,
            PaperTemplates.FIRST_LINE * mm, (ruled?.gapMm ?: 0f) * mm,
        )
    }
    /** Ke baris berikutnya; dari dasar halaman ke baris pertama halaman setelahnya. */
    fun zoomTo(box: FloatArray?) {
        if (box != null) { zoomBox = box; return }
        val s = note ?: return
        if (s.pageIndex < s.notebook.pages.lastIndex) goTo[0](s.pageIndex + 1) else toast(context, tr("Sudah di akhir halaman terakhir"))
    }
    fun toggleZoom() {
        if (!zoomOn) {
            // Mulai dari tulisan terakhir kalau masih terlihat, selain itu dari bagian halaman yang sedang dilihat.
            val seen = engine?.visiblePage()
            val ink = lastInk?.takeIf { seen == null || it[3] > seen[1] && it[1] < seen[3] }
            zoomBox = if (ink != null) writeBox.after(ink[2], (ink[1] + ink[3]) / 2f) else writeBox.line(seen?.let { it[1].coerceAtLeast(0f) + (it[3] - it[1]) * 0.12f } ?: 0f)
            panel = null
            splitRef = null
        }
        // Papan tulis cukup diperbesar langsung.
        zoomOn = !zoomOn && !openBoard
    }
    LaunchedEffect(engine, zoomOn, zoomBox) { engine?.zoomRect = if (zoomOn) zoomBox else null }
    LaunchedEffect(writeBox) { if (zoomOn) zoomBox = writeBox.at(zoomBox[0], zoomBox[1]) }
    LaunchedEffect(artworkId) { if (zoomOn) zoomBox = writeBox.line(0f) }
    // Papan ketik menutupi bidang tulis, jadi mengetik memakai halaman biasa.
    LaunchedEffect(typing != null, openBoard) { if (typing != null || openBoard) zoomOn = false }

    // ---------------------------------------------------------------- rekaman (NT-09)
    LaunchedEffect(recActive) {
        while (true) {
            val a = recActive ?: break
            recElapsed = a.elapsedMs()
            if (a.paused) break
            delay(500)
        }
    }
    LaunchedEffect(recError) { recError?.let { toast(context, it); RecordingService.clearError() } }
    /** Buku diubah [op], disimpan, lalu ditampilkan. Bergiliran: ketukan cepat berturut-turut tidak saling mendahului. */
    fun changeNotebook(saveFirst: Boolean = true, op: (Notebook) -> Pair<Notebook, String?>) {
        val id = note?.notebook?.id ?: return
        val run: () -> Unit = {
            DrawPaintApp.ioScope.launch {
                bookTurn.withLock {
                    val nb = withContext(Dispatchers.Main) { latestNote?.notebook }?.takeIf { it.id == id } ?: return@withLock
                    val r = runCatching { op(note.notebooks.latest(id) ?: nb) }
                    withContext(Dispatchers.Main) {
                        val cur = latestNote?.takeIf { it.notebook.id == id }
                        r.onSuccess { (next, page) -> pageRefresh++; cur?.onNotebook?.invoke(next, page) }
                            .onFailure { toast(context, tr("Gagal: %1\$s", reasonOf(it))) }
                    }
                }
            }
        }
        if (saveFirst) leaveAfterSave { run() } else run()
    }
    /**
     * Ganti kertas [pages] menjadi [to]; [forBook] = halaman baru di buku ini juga memakainya. [adapt] = warna tulisannya ikut
     * disesuaikan, [pictures] = isi PDF dan gambar juga diganti.
     */
    fun changePaper(to: PagePaper.Used, pages: List<String>, forBook: Boolean, adapt: Boolean, pictures: Boolean) {
        val s = note ?: return
        if (paperJob?.isActive == true) return
        saveNow {
            val e = engine ?: return@saveNow
            val open = artworkId
            paperJob = scope.launch {
                val done = ArrayList<String>()
                val r = runCatching {
                    pages.forEachIndexed { i, id ->
                        if (pages.size > 1) paperWork = i to pages.size
                        // Kalender: satu bulan per halaman.
                        val used = if (to.paper.pattern == PaperPattern.CALENDAR) to.copy(month = to.month.plusMonths(done.size.toLong())) else to
                        // Halaman yang terbuka diganti lewat kanvas, jadi bisa diurungkan.
                        val ok = if (id == open) changeOpenPaper(e, store, id, s.paper, used, adapt, pictures) { loadedPage == id } else withContext(Dispatchers.IO) { s.notebooks.changePaper(id, s.paper, used, adapt, pictures) }
                        if (ok) done.add(id)
                    }
                }
                paperWork = null
                val others = done.filter { it != open }
                others.forEach { e.stalePage(it) }
                pageRefresh++
                sync?.onPagesChanged(others)
                val left = pages.size - done.size
                when {
                    r.exceptionOrNull() is CancellationException -> if (done.isNotEmpty()) toast(context, tr("Dihentikan. %1\$s halaman sudah memakai kertas baru.", done.size))
                    r.isFailure -> toast(context, tr("Gagal: %1\$s", r.exceptionOrNull().let { if (it is OutOfMemoryError) tr("Memori tidak cukup") else it?.message }))
                    !pictures -> {
                        if (forBook) changeNotebook(saveFirst = false) { nb -> s.notebooks.commit(nb, nb.copy(paper = to.paper.onSheet(nb.paper), template = to.template)) to null }
                        toast(context, listOfNotNull(tr("%1\$s halaman memakai kertas baru", done.size).takeIf { done.isNotEmpty() || left == 0 }, tr("%1\$s halaman PDF atau gambar tidak berubah.", left).takeIf { left > 0 }).joinToString(". "))
                    }
                }
            }
        }
    }
    /** Papan tulis bertambah ke kanan atau ke bawah; posisi tulisan, tautan, dan komentar tidak bergeser. */
    fun extendBoard(right: Boolean) {
        val s = note ?: return
        val size = PaperSize.extendBoard(doc.width, doc.height, right)
        if (size == null) { toast(context, tr("Papan sudah seluas maksimal")); return }
        if (paperJob?.isActive == true) return
        // Polanya dibaca dari penyimpanan.
        saveNow {
            val e = engine ?: return@saveNow
            val page = artworkId
            paperJob = scope.launch {
                val (w, h) = size
                val r = withContext(Dispatchers.IO) { runCatching { (PagePaper.sheet(store, page, s.paper) as? PagePaper.Sheet.Drawn)?.used?.takeIf { it.template.isEmpty() }?.image(store, w, h) } }
                if (r.isFailure) { toast(context, tr("Memori tidak cukup untuk memperluas papan")); return@launch }
                if (loadedPage != page) return@launch
                e.extend(w, h, NotebookStore.PAPER_LAYER, r.getOrNull())
                toast(context, tr("Papan diperluas jadi %1\$s × %2\$s cm", (w / s.pxPerMm / 10).roundToInt(), (h / s.pxPerMm / 10).roundToInt()))
            }
        }
    }
    fun startRecording() {
        val s = note ?: return
        if (recActive != null) return
        val now = System.currentTimeMillis()
        val rec = Recording(now.toString(), recordingLabel(now), now, 0)
        changeNotebook(saveFirst = false) { nb -> s.notebooks.commit(nb, nb.copy(recordings = nb.recordings + rec)) to null }
        RecordingService.start(context, s.notebook.id, rec.id, s.notebooks.audioFile(s.notebook, rec.id))
    }
    fun stopRecording() {
        val a = recActive
        RecordingService.stop(context)
        val s = note ?: return
        if (a == null || a.notebookId != s.notebook.id) return
        val dur = a.elapsedMs()
        toast(context, tr("Rekaman %1\$s disimpan", formatMs(dur)))
        changeNotebook(saveFirst = false) { nb -> s.notebooks.commit(nb, nb.copy(recordings = nb.recordings.map { if (it.id == a.recordingId) it.copy(durationMs = dur) else it })) to null }
    }
    /** Audio dari luar menjadi rekaman buku ini. */
    fun importAudio(uri: Uri) {
        val s = note ?: return
        if (readOnly) { toast(context, tr("Kamu hanya bisa melihat buku ini")); return }
        val now = System.currentTimeMillis()
        val file = s.notebooks.audioFile(s.notebook, now.toString())
        importTask.start(tr("Mengimpor audio…"), work = { AudioImport.import(context, uri, file) { importTask.progress = it } }) { a ->
            changeNotebook(saveFirst = false) { nb -> s.notebooks.commit(nb, nb.copy(recordings = nb.recordings + Recording(now.toString(), a.name, now, a.durationMs))) to null }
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
        val found = withContext(Dispatchers.IO) { s.notebooks.missingDurations(s.notebook, RecordingService.active.value?.recordingId) }
        if (found.isEmpty() || latestNote?.notebook?.id != s.notebook.id) return@LaunchedEffect
        changeNotebook(saveFirst = false) { nb -> s.notebooks.commit(nb, nb.copy(recordings = nb.recordings.map { r -> if (r.durationMs <= 0) r.copy(durationMs = found[r.id] ?: 0L) else r })) to null }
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
        seekPlayback(Playback.skip(player?.currentPosition?.toLong() ?: playback.positionMs, delta, playback.durationMs))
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
            val job = coroutineContext[Job]
            try { Silence.load(context.cacheDir, file) { job?.isActive != false } } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        }
    }
    fun closePlayer() { player?.release(); player = null; playback = PlaybackState() }
    LaunchedEffect(playback.playing) {
        var skippedTo = -1L; var skippedAt = 0L
        while (playback.playing) {
            val gaps = quiet?.takeIf { skipSilence && it.isNotEmpty() }
            delay(if (gaps != null) 100 else 250)
            val mp = player ?: break
            if (gaps != null && mp.isPlaying) Silence.skipFrom(gaps, mp.currentPosition.toLong())?.let {
                // Lompatan berjalan di latar: posisi lama masih bisa terbaca sebentar, jangan diulang.
                val t = SystemClock.elapsedRealtime()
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

    var advance by remember { mutableStateOf<Job?>(null) }
    /** Dipanggil engine setiap goresan selesai. */
    fun onStroke(b: FloatArray) {
        val s = note ?: return
        val a = RecordingService.active.value
        // Yang ditulis saat dijeda tidak punya suara untuk disambungkan.
        if (a != null && a.notebookId == s.notebook.id && !a.paused) {
            val m = AudioMark(a.recordingId, a.elapsedMs(), s.pageId, b[0], b[1], b[2], b[3])
            marks = marks + m
            DrawPaintApp.ioScope.launch { quietly { s.notebooks.appendMark(s.notebook.id, m) } }
        }
        lastInk = b
        advance?.cancel()
        // Tunggu sebentar: titik huruf i atau garis huruf t biasanya menyusul setelah pena diangkat.
        if (zoomOn && zoomAuto && writeBox.full(zoomBox, b[2])) advance = scope.launch {
            delay(ADVANCE_MS)
            if (zoomOn && engine?.penDown != true) zoomTo(writeBox.next(zoomBox))
        }
    }

    // ---------------------------------------------------------------- halaman
    fun goToPage(i: Int) {
        val s = note ?: return
        if (i !in s.notebook.pages.indices || i == s.pageIndex) return
        if (engine?.glideTo(i - runStart[0]) == true) return
        leaveAfterSave { engine?.leaving(s.notebook.pages[i]); s.onPage(i) }
    }
    goTo[0] = { goToPage(it) }
    /** Pindah ke halaman sisi kartu ini lalu perbesar ke areanya. */
    fun showSide(side: CardSide) {
        val i = note?.notebook?.pages?.indexOf(side.pageId) ?: return
        if (i < 0) return
        if (!expanded) panel = null
        if (side.text == null) pendingFocus = side.pageId to floatArrayOf(side.l, side.t, side.r, side.b)
        goToPage(i)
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
        e.setPlaybackBoxes(Replay.words(Replay.active(marks, rid, s.pageId, playback.positionMs).map { floatArrayOf(it.l, it.t, it.r, it.b) }))
    }
    // Tautan antarhalaman: bergaris bawah di halaman ini; ketuk dengan jari untuk melompat.
    // Komentar: tandanya digambar di halaman; ketuk dengan jari untuk membuka utasnya.
    LaunchedEffect(engine, tapes, revealedTapes, note?.pageId) {
        val e = engine ?: return@LaunchedEffect
        val s = note
        e.setTapes(if (s == null) emptyList() else Tapes.on(tapes, s.pageId).map {
            PaintEngine.TapeView(it.l, it.t, it.r, it.b, it.color, it.id in revealedTapes)
        })
        e.setSideTapes(tapes.groupBy { it.pageId }.mapValues { (_, list) -> list.map { PaintEngine.TapeView(it.l, it.t, it.r, it.b, it.color, it.id in revealedTapes) } })
    }
    val checkTap = remember { arrayOf<(Float, Float) -> Boolean>({ _, _ -> false }) }
    val addressTap = remember { arrayOf<(Float, Float) -> Boolean>({ _, _ -> false }) }
    LaunchedEffect(engine, note?.notebook?.links, note?.pageId, comments, showResolvedComments, tapes, desk.all, doc.width) {
        val e = engine ?: return@LaunchedEffect
        val s = note
        if (s == null) { e.setLinkBoxes(emptyList()); e.setCommentPins(emptyList()); e.fingerTapHandler = null; return@LaunchedEffect }
        e.setLinkBoxes(PageLinks.on(s.notebook, s.pageId).map { it.box() })
        val threads = Comments.on(Comments.threads(comments), s.pageId, showResolvedComments)
        val asked = desk.on(s.pageId)
        e.setCommentPins(threads.map { PagePin(it.root.x, it.root.y, it.root.resolved) } + desk.pins(s.pageId, doc.width))
        e.fingerTapHandler = fun(x: Float, y: Float): Boolean {
            val cur = note ?: return false
            docPick?.let { p -> if (p.active) { p.clear(); return true } }
            if (checkTap[0](x, y)) return true
            // Selotip paling atas: ketuk untuk membuka/menutup.
            Tapes.hit(tapes, cur.pageId, x, y)?.let { t ->
                revealedTapes = if (t.id in revealedTapes) revealedTapes - t.id else revealedTapes + t.id
                return true
            }
            val pin = e.pinAt(x, y)
            threads.getOrNull(pin)?.let { openCommentId = it.root.id; return true }
            if (pin >= 0) asked.getOrNull(pin - threads.size)?.let { desk.open = it; return true }
            if (addressTap[0](x, y)) return true
            val hit = PageLinks.hit(cur.notebook, cur.pageId, x, y, 3f * cur.pxPerMm) ?: return false
            val idx = cur.notebook.pages.indexOf(hit.target)
            if (idx < 0) return false
            goToPage(idx)
            return true
        }
    }
    /** Halaman baru sebelum ([below] = false) atau sesudah halaman [near]; null = paling akhir. Layarnya meluncur ke sana. */
    fun addPage(near: String? = null, below: Boolean = true, paper: PaperSpec? = null, template: String? = null, start: BoardTemplate? = null) {
        val s = note ?: return
        if (readOnly) return
        // Tanpa pilihan lain, halaman barunya sejenis dengan yang terbuka.
        val paper = paper ?: s.paper.takeIf { s.board != s.notebook.paper.size.open }
        changeNotebook { nb ->
            val at = nb.pages.indexOf(near).takeIf { it >= 0 }
            val (next, page) = s.notebooks.insertPage(nb, if (at == null) nb.pages.lastIndex else if (below) at else at - 1, paper, template, start?.plan())
            if (flow != PageFlow.SINGLE) glideTarget = page
            next to page.takeIf { flow == PageFlow.SINGLE }
        }
    }
    fun addLastPage() = addPage()

    // Permintaan dari notifikasi komentar atau catatan cepat.
    LaunchedEffect(note?.request, sync, loadedPage != null) {
        val r = note?.request ?: return@LaunchedEffect
        if (loadedPage == null) return@LaunchedEffect
        when (r) {
            is NoteRequest.Blank -> changeNotebook { nb ->
                val (book, at) = QuickNote.prepare(store, note.notebooks, settings)
                if (book.id == nb.id) book to book.pages[at] else nb to nb.pages.last()
            }
            is NoteRequest.Audio -> importAudio(r.uri)
            // Ditangani setelah ukuran dan warna ketikannya diketahui; lihat placeShared.
            is NoteRequest.Text -> return@LaunchedEffect
            is NoteRequest.Place -> {
                val at = note.notebook.pages.indexOf(r.pageId)
                if (at >= 0) { r.box?.let { pendingFocus = r.pageId to it }; goToPage(at) }
                r.play?.let { (id, ms) -> note.notebook.recordings.firstOrNull { it.id == id }?.let { playRecording(it, ms) } }
            }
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
                    pendingFocus = found.pageId to floatArrayOf(found.x, found.y, found.x, found.y)
                    openCommentId = found.id
                }
            }
        }
        latestNote?.onRequestDone?.invoke()
    }

    // ---------------------------------------------------------------- PDF & print (NT-07)
    // Sisipkan halaman dari PDF, PowerPoint, atau Word setelah halaman ini.
    fun insertDoc(uri: Uri) {
        if (note == null) return
        leaveAfterSave {
            importTask.start(tr("Membaca dokumen…"), work = { say ->
                DocImport.open(context, Cloud.get(context), uri, say).use { doc ->
                    // Dibaca setelah dokumennya siap: selama itu buku bersama bisa berubah oleh anggota lain.
                    val s = withContext(Dispatchers.Main) { latestNote } ?: throw CancellationException()
                    val before = s.notebook.pages.size
                    val (nb, first) = PdfImport.unlocked(context, doc.uri, importTask::password) { file ->
                        PdfImport.insertPages(context, store, s.notebooks, s.notebook, s.pageIndex, file) { done, total ->
                            importTask.progress = done.toFloat() / total
                            say(tr("Menyisipkan halaman %1\$s dari %2\$s…", done, total))
                        }
                    }
                    Triple(nb, first, nb.pages.size - before)
                }
            }) { (nb, first, added) ->
                pageRefresh++
                toast(context, tr("%1\$s halaman disisipkan", added))
                latestNote?.onNotebook?.invoke(nb, nb.pages.getOrNull(first))
            }
        }
    }
    /** Halaman dokumen sebagai gambar: ke papan tulis yang terbuka, atau ke papan baru setelah halaman ini. */
    fun insertSheets(uri: Uri) {
        if (note == null) return
        leaveAfterSave {
            val onto = openBoard
            importTask.start(tr("Membaca dokumen…"), work = { say ->
                DocImport.open(context, Cloud.get(context), uri, say).use { doc ->
                    val s = withContext(Dispatchers.Main) { latestNote } ?: throw CancellationException()
                    s.pageId to PdfImport.unlocked(context, doc.uri, importTask::password) { file ->
                        DocBoard.insert(context, store, s.notebooks, s.notebook, s.pageIndex, file, onto) { done, total ->
                            importTask.progress = done.toFloat() / total
                            say(tr("Menyisipkan halaman %1\$s dari %2\$s…", done, total))
                        }
                    }
                }
            }) { (page, r) ->
                val e = engine
                val here = r.onto.isEmpty() || e != null && e.openPage == page && e.addArranged(r.onto.map { it.thing }, r.onto.map { floatArrayOf(it.x, it.y) }, BookBoard.SPACE * (pxPerMm ?: 1f))
                if (r.firstPage != null) { pageRefresh++; latestNote?.onNotebook?.invoke(r.book, r.firstPage.takeIf { r.onto.isEmpty() }) }
                toast(context, when {
                    !here -> tr("Gambarnya belum masuk karena halamannya berganti. Coba impor lagi.")
                    r.onto.isNotEmpty() && r.total > r.onto.size -> tr("%1\$s halaman pertama ada di papan ini, sisanya di papan baru sesudahnya.", r.onto.size)
                    else -> sheetsSaid(r.total)
                })
            }
        }
    }
    /** Dokumen yang belum dipilih mau menjadi halaman atau gambar. */
    var docChoice by remember { mutableStateOf<Uri?>(null) }
    val insertPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) docChoice = uri }
    val scanInsert = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        DocScanner.pdf(res.data)?.let { if (openBoard) docChoice = it else insertDoc(it) }
    }
    /** Pindai kertas dengan kamera menjadi halaman setelah halaman ini. */
    fun scanDocument() = DocScanner.start(context,
        { scanInsert.launch(IntentSenderRequest.Builder(it).build()) }, { toast(context, it) })
    /** Halaman yang dibuka setelah [gone] dikeluarkan dari [nb]: halaman ini sendiri, atau yang menggantikan tempatnya. */
    fun pageAfter(nb: Notebook, gone: List<String>, pageId: String): String? {
        val left = nb.pages.filter { it !in gone }
        val at = nb.pages.indexOf(pageId).coerceAtLeast(0)
        return left.getOrNull(at - nb.pages.take(at).count { it in gone }) ?: left.lastOrNull()
    }
    fun deletePages(ids: List<String>) {
        val s = note ?: return
        // Disimpan dulu: halaman di Sampah harus berisi tulisan terakhir.
        changeNotebook { nb -> s.notebooks.deletePages(nb, ids) to pageAfter(nb, ids, s.pageId) }
        toast(context, tr("%1\$s halaman dipindah ke Sampah", ids.size))
    }
    /** Tulisan teman yang belum dimasukkan ke halaman [ids]; yang terbuka baru saja disimpan. */
    fun settleFriends(s: NoteSession, ids: List<String>) {
        val waiting = s.notebook.pages.filter { it in ids && it != s.pageId && PendingOps.has(store, it) && !WaitingInk.settle(store, it) }
        require(waiting.isEmpty()) { tr("Ada tulisan teman yang belum dimuat di hal. %1\$s. Buka halaman itu sekali, lalu ulangi.",
            waiting.joinToString(", ") { (s.notebook.pages.indexOf(it) + 1).toString() }) }
    }
    fun turnPages(ids: List<String>, degrees: Int) {
        val s = note ?: return
        if (busy != null) return
        // Goresan yang sedang ditulis teman akan tertinggal di halaman lama.
        val there = sync?.let { c -> c.members.value.filter { m -> m.id != c.myId && c.viewing.value[m.id] in ids } }.orEmpty()
        if (there.isNotEmpty()) {
            Toast.makeText(context, tr("%1\$s sedang membuka halaman ini. Putar setelah halamannya ditutup, supaya tulisannya tidak tertinggal.", there.joinToString(", ") { it.name }), Toast.LENGTH_LONG).show()
            return
        }
        changeNotebook { nb ->
            busy = if (ids.size > 1) tr("Memutar %1\$s halaman…", ids.size) else tr("Memutar halaman…")
            try {
                settleFriends(s, ids)
                val (next, new) = s.notebooks.turnPages(nb, ids, degrees)
                next to (new[s.pageId] ?: s.pageId)
            } finally {
                busy = null
            }
        }
    }
    fun sendPages(ids: List<String>, target: PageTarget, move: Boolean) {
        val s = note ?: return
        busy = if (move) tr("Memindahkan halaman…") else tr("Menyalin halaman…")
        saveNow {
            DrawPaintApp.ioScope.launch {
                val r = runCatching {
                    // Tulisan teman yang belum dimasukkan; tanpa itu, salinannya tidak lengkap. Halaman yang terbuka baru saja disimpan.
                    settleFriends(s, ids)
                    val to = target.notebookId?.let { s.notebooks.load(it) } ?: s.notebooks.createEmpty(target.newName.orEmpty(), s.notebook.paper)
                    val fresh = s.notebooks.load(s.notebook.id)
                    try {
                        if (move) PageTransfer.move(store, s.notebooks, fresh, ids, to)
                        else fresh to PageTransfer.copy(store, s.notebooks, fresh, ids, to)
                    } catch (e: Exception) {
                        if (target.notebookId == null) s.notebooks.discard(to) // buku baru yang batal terisi
                        throw e
                    }
                }
                withContext(Dispatchers.Main) {
                    busy = null
                    r.onSuccess { (left, to) ->
                        toast(context, if (move) tr("%1\$s halaman dipindah ke \"%2\$s\"", ids.size, to.name) else tr("%1\$s halaman disalin ke \"%2\$s\"", ids.size, to.name))
                        if (move) { pageRefresh++; s.onNotebook(left, pageAfter(s.notebook, ids, s.pageId)) }
                    }.onFailure { toast(context, tr("Gagal: %1\$s", reasonOf(it))) }
                }
                // Buku tujuan di cloud: kirim sekarang kalau bisa; kalau tidak, saat sinkron atau dibuka.
                val cloud = Cloud.get(context)
                r.getOrNull()?.let { (_, to) ->
                    if (cloud.account.signedIn) quietly { CloudSync.pushNewPages(cloud, store, s.notebooks, to.id) }
                }
            }
        }
    }
    /** Bingkai papan ini yang ditampilkan satu per satu, dan mulai dari yang mana. */
    var framesShown by remember { mutableStateOf<Pair<List<FloatArray>, Int>?>(null) }
    framesShown?.let { (boxes, from) ->
        val slides = remember(boxes) { boxes.indices.map { slideId(artworkId, it) } }
        val areas = remember(boxes) { slides.zip(boxes) { id, b -> id to android.graphics.Rect(b[0].toInt(), b[1].toInt(), kotlin.math.ceil(b[2]).toInt(), kotlin.math.ceil(b[3]).toInt()) }.toMap() }
        PresentationScreen(store, slides, from, note?.notebook?.name ?: artworkName, tapes, areas) { last -> framesShown = null; engine?.showBox(boxes[last]) }
    }
    // Mode presentasi: layar penuh, pen jadi laser. Kembali ke halaman terakhir yang dipresentasikan.
    val presenting = presentFrom
    val presentNote = note
    if (presenting != null && presentNote != null) {
        PresentationScreen(store, presentNote.notebook.pages, presenting, presentNote.notebook.name, tapes) { last ->
            presentFrom = null
            goToPage(last)
        }
    }

    fun goBack() {
        when {
            typing != null -> endTyping()
            picked != null -> engine?.deselect()
            doc.placingImage -> engine?.cancelPlace()
            doc.transforming -> { engine?.cancelTransform(); if (tool == Tool.TRANSFORM) tool = Tool.BRUSH }
            doc.filtering -> { engine?.cancelFilter(); panel = null }
            panel != null -> panel = null
            zoomOn -> zoomOn = false
            focusMode -> focusMode = false
            else -> leaveAfterSave { onBack() }
        }
    }
    BackHandler { goBack() }

    val listener = remember {
        object : PaintEngine.Listener {
            override fun onColorPicked(color: Int) { colorSetter(color) }
            override fun onMessage(text: String) { toast(context, text) }
            override fun onToolChanged(tool: Tool) { toolSetter(tool) }
            override fun onStrokeCommitted(bounds: FloatArray) { strokeSetter(bounds) }
            override fun onStrokeFinished(stroke: Stroke, replayable: Boolean) { strokeFinished(stroke, replayable) }
            override fun onPenAction(action: PenButtonAction) { penAction(action) }
            override fun onLaser(x: Float, y: Float) {
                laser.add(LaserPoint(x, y, SystemClock.uptimeMillis()))
                if (laser.size > 400) laser.removeRange(0, laser.size - 400)
            }
            override fun onPressureKnown(descriptor: String, live: Boolean) {
                settings.fixedPens = if (live) settings.fixedPens - descriptor else settings.fixedPens + descriptor
            }
            override fun onPenUsed() {
                settings.penSeen = true
                if (setup.prefs.inputMode != InputMode.AUTO) return
                toast(context, tr("Pena terdeteksi: jari sekarang menggeser halaman. Bisa diubah di Pengaturan."))
            }
            override fun inkChanges() = inkSink()
            override fun onScribbleErased(count: Int) { scribbled() }
            override fun onLoopDrawn() { if (settings.hint("loop")) toast(context, tr("Ketuk di dalam lingkaran untuk memilih isinya")) }
            override fun onLoopSelected() { loopSelected() }
            override fun onShaped() { markTick() }
            override fun onAligned() { markTick() }
            override fun onPicked(kind: PickKind?) { pickedSetter(kind) }
            override fun onPageTurn(id: String) { pageTurn(id) }
            override fun onPageSeen(index: Int) { pageSeen(index) }
            override fun onPulledPastEnd() { pulledPastEnd() }
            var pageTurn: (String) -> Unit = {}
            var pageSeen: (Int) -> Unit = {}
            var pulledPastEnd: () -> Unit = {}
            override fun onEraseFinished(byButton: Boolean) { if (!byButton) eraseFinished() }
            var inkSink: () -> (InkChange) -> Unit = { {} }
            override fun onPageChanged(id: String, count: Int) = pageChanged(id, count)
            var pageChanged: (String, Int) -> Unit = { _, _ -> }
            var scribbled: () -> Unit = {}
            var loopSelected: () -> Unit = {}
            var pickedSetter: (PickKind?) -> Unit = {}
            override fun onThing(x: Float, y: Float) = thingTapped(x, y)
            var thingTapped: (Float, Float) -> Unit = { _, _ -> }
            var eraseFinished: () -> Unit = {}
            var penAction: (PenButtonAction) -> Unit = {}
            var strokeSetter: (FloatArray) -> Unit = {}
            var strokeFinished: (Stroke, Boolean) -> Unit = { _, _ -> }
            var colorSetter: (Int) -> Unit = {}
            var toolSetter: (Tool) -> Unit = {}
        }
    }
    listener.colorSetter = { if (pipetText) { textColor = it; settings.textColor = it } else color = it; if (tool != Tool.EYEDROPPER) pipetText = false }
    /** Halaman digulir ke tengah layar atau disentuh pena: buka tanpa memindahkannya. */
    listener.pageTurn = { id ->
        val s = note
        val i = s?.notebook?.pages?.indexOf(id) ?: -1
        if (s == null || i < 0 || id == loadedPage) engine?.stay()
        else {
            endTyping()
            settleMoves()
            saveNow(failed = { engine?.stay() }) { s.onPage(i) }
        }
    }
    listener.pageSeen = { seenPage = if (it < 0) -1 else runStart[0] + it }
    listener.pulledPastEnd = { if (boardAfter != null) goToPage(boardAfter) else addLastPage() }
    listener.toolSetter = { useTool(if (pipetText && it == Tool.BRUSH) Tool.TEXT else it) }
    LaunchedEffect(tool) { if (tool != Tool.EYEDROPPER) { delay(600); pipetText = false } }
    listener.strokeSetter = { b ->
        // Di HP panel alat menutupi halaman: begitu mulai menulis, panelnya menyingkir.
        if (!expanded && (panel in TOOL_PANELS || panel == Panel.COLOR)) panel = null
        onStroke(b)
    }
    LaunchedEffect(focusMode) { onFocus(focusMode) }
    DisposableEffect(Unit) { onDispose { onFocus(false) } }
    listener.strokeFinished = { s, replayable ->
        if (sync != null && loadedPage == artworkId) {
            val layer = doc.layers.firstOrNull { it.id == s.layerId }?.name
            // Lukisan dikirim sebagai gambar halaman: anggota lain belum tentu punya layernya.
            sync.onLocalStroke(artworkId, s, layer, replayable && layer != PAINT_LAYER)
        }
    }
    listener.inkSink = { if (sync != null && loadedPage == artworkId) sync.inkSink(artworkId) else ({}) }
    listener.pageChanged = { id, count -> sync?.onPageChanged(id, count) }
    val tick = rememberTick()
    listener.scribbled = {
        tick()
        if (settings.hint("scribble")) toast(context, tr("Tulisan yang dicoret dihapus. Salah? Ketuk Urungkan."))
    }
    listener.loopSelected = {
        tick()
        toolOptions = toolOptions.copy(selectShape = SelectShape.LASSO, selectMode = SelectMode.NEW)
        tool = Tool.SELECT
        if (panel in TOOL_PANELS) panel = null
        loopSelection = true
    }
    listener.thingTapped = { x, y -> holdThings(); engine?.tapSelect(x, y); borrowSelect() }
    listener.pickedSetter = { if (it != null && it != picked) tick(); picked = it }
    listener.eraseFinished = { if (writing && setup.prefs.eraseOnce && tool == Tool.ERASER) useTool(Tool.BRUSH) }
    val choosing by rememberUpdatedState(picked != null || doc.selectionActive || doc.transforming)
    LaunchedEffect(loopSelection) {
        if (!loopSelection) return@LaunchedEffect
        // Seleksinya baru tercatat setelah thread GL memprosesnya; setelah itu tunggu sampai dipakai atau dibatalkan.
        kotlinx.coroutines.withTimeoutOrNull(1500) { snapshotFlow { choosing }.first { it } }
        snapshotFlow { choosing }.first { !it }
        if (tool == Tool.SELECT) tool = borrowedFrom
        loopSelection = false
    }
    LaunchedEffect(tool, writing) { if (tool != Tool.SELECT || writing) thingMode = false }
    LaunchedEffect(tool, reading, drawing) { if (tool != Tool.TEXT || reading) endTyping() }
    LaunchedEffect(loadedPage) { if (loadedPage == artworkId) typing?.hideAgain() }
    LaunchedEffect(engine) { val e = engine ?: return@LaunchedEffect; Fonts.get(context).state.drop(1).collect { e.objectsReady() } }
    /** Piksel dokumen per poin huruf; di kanvas lukis ukurannya sebanding dengan halaman A4. */
    val pxPerPt = note?.paper?.dpi?.let { it / 72f } ?: (maxOf(doc.width, doc.height, 1) / 842f)
    val textInk = textColor.takeIf { it != QuickPen.PAPER_INK } ?: paperInk
    /** Centang kotak di titik ini; false = tidak ada kotak centang di sana. */
    fun toggleCheck(x: Float, y: Float): Boolean {
        val e = engine ?: return false
        val (layer, s) = e.objectAt(x, y) { o -> Tables.words(o).any { t -> t.body.paras.any { it.list.checkable } } } ?: return false
        val o = s.obj!!
        val cell = if (Tables.of(o)) ObjectMath.inside(s.quad, o.width, o.height, x, y)?.let { Tables.at(o, it[0], it[1]) } ?: return false else -1
        val words = (if (cell >= 0) Tables.text(o, cell) else o.text) ?: return false
        val own = (if (cell >= 0) TextArt.cell(s, cell) else TextArt.words(s)) ?: return false
        val at = ObjectMath.inside(own.quad, own.obj!!.width, own.obj.height, x, y) ?: return false
        val para = TextArt.checkAt(own.obj, at[0], at[1], words.size * 0.3f)
        if (para < 0) return false
        val start = words.body.paraStart(para)
        val body = words.body.repara(start, start) { it.copy(list = if (it.list == ListKind.DONE) ListKind.CHECK else ListKind.DONE) }
        val next = words.copy(body = body)
        e.putObject(layer, s.seed, s.with(if (cell >= 0) Tables.put(o, cell, next) else o.copy(text = next), s.quad), System.nanoTime())
        tick()
        return true
    }
    fun openAddress(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }.onFailure { toast(context, tr("Tidak ada browser di perangkat ini")) }
    }
    /** Buka alamat web yang diketuk; false = tidak ada alamat di titik ini. */
    fun openAddressAt(x: Float, y: Float): Boolean {
        val e = engine ?: return false
        // Dengan alat Pilih, ketukan memilih kotaknya; alamatnya dibuka dari bilah pilihan.
        if (!readOnly && (tool == Tool.SELECT || tool == Tool.TRANSFORM)) return false
        val (_, s) = e.objectAt(x, y) { true } ?: return false
        if (TextArt.addresses(s.obj!!).isEmpty()) return false
        for (w in TextArt.all(s)) {
            val o = w.obj!!
            val at = ObjectMath.inside(w.quad, o.width, o.height, x, y) ?: continue
            TextArt.linkAt(o, at[0], at[1], o.text!!.size * 0.2f)?.let { openAddress(it); return true }
        }
        return false
    }
    /** Ukuran untuk benda baru: di papan yang dilihat dari jauh ikut membesar, supaya tetap terbaca di layar. */
    fun ptHere() = pxPerPt * (engine?.farScale() ?: 1f)
    fun mmHere() = (pxPerMm ?: (doc.width / 210f)) * (engine?.farScale() ?: 1f)
    fun openText(e: PaintEngine, layer: String, s: VectorStroke, x: Float? = null, y: Float? = null) =
        if (Tables.of(s.obj)) TextEditing.cell(e, layer, s, x, y, textPoints * ptHere(), textInk, textFont)
        else if (s.obj!!.text != null) TextEditing.open(e, layer, s, x, y) else TextEditing.inside(e, layer, s, textPoints * ptHere(), textInk, textFont)
    /** Isian kolom [f] yang sudah ada, dan layernya. */
    fun answer(f: FormField): Pair<String, VectorStroke>? = doc.layers.filter { it.type == LayerType.OBJECT && it.visible }
        .firstNotNullOfOrNull { l -> engine?.inkOf(l.id)?.lastOrNull(f::filled)?.let { l.id to it } }
    /** Kolom tanda tangan terisi oleh goresan apa pun yang titik tengahnya di dalamnya. */
    fun isFilled(f: FormField) = if (f.kind != FieldKind.SIGN) answer(f) != null
        else doc.layers.any { l -> l.type == LayerType.VECTOR && l.visible && engine?.inkOf(l.id)?.any { s -> InkClip.boundsOf(listOf(s))?.let { b -> f.holds((b[0] + b[2]) / 2, (b[1] + b[3]) / 2) } == true } == true }
    /** Isi kolom [f] dengan [text], menggantikan isian lamanya; null = kosongkan. */
    fun putAnswer(f: FormField, text: String?) {
        val e = engine ?: return
        val session = System.nanoTime(); val old = answer(f)
        val next = text?.let { f.written(it, old?.second?.seed ?: e.newObjectSeed(), pxPerPt, textInk, textFont) }
        if (old != null) e.putObject(old.first, old.second.seed, next, session) else if (next != null) e.putObject(null, next.seed, next, session)
        tick()
    }
    /** Kolom ke-[i] diketuk atau dituju: ketikannya dibuka, centangnya berganti, atau pilihannya ditampilkan. */
    fun fillField(i: Int) {
        val e = engine ?: return; val f = fields.getOrNull(i) ?: return
        endTyping()
        fieldAt = i
        val old = answer(f)
        when (f.kind) {
            FieldKind.TEXT -> typing = if (old != null) openText(e, old.first, old.second)
                else TextEditing.form(e, f, pxPerPt, textInk, textFont)
            FieldKind.CHECK, FieldKind.RADIO -> {
                val session = System.nanoTime()
                if (old != null) e.putObject(old.first, old.second.seed, null, session)
                else {
                    if (f.kind == FieldKind.RADIO) fields.filter { it !== f && it.kind == FieldKind.RADIO && it.name == f.name }.forEach { o -> answer(o)?.let { (l, s) -> e.putObject(l, s.seed, null, session) } }
                    val s = f.ticked(e.newObjectSeed(), textInk)
                    e.putObject(null, s.seed, s, session)
                }
                tick()
            }
            FieldKind.CHOICE -> if (f.options.isEmpty()) typing = TextEditing.form(e, f, pxPerPt, textInk, textFont) else choiceOf = f
            FieldKind.SIGN -> signing = true to f
        }
    }
    /** Pindah [by] kolom. Yang diketik langsung bisa diketik; yang lain cukup disorot supaya tidak berubah sendiri. */
    fun stepField(by: Int) {
        if (fields.isEmpty()) return
        val i = if (fieldAt < 0) (if (by > 0) 0 else fields.lastIndex) else Math.floorMod(fieldAt + by, fields.size)
        val f = fields[i]
        engine?.centerOn((f.box[0] + f.box[2]) / 2, (f.box[1] + f.box[3]) / 2, 0f, 0f)
        if (f.kind == FieldKind.TEXT) fillField(i) else { endTyping(); fieldAt = i }
    }
    fun startForm() { formHidden = false; filling = true; fieldAt = -1; useTool(Tool.TEXT) }
    fun endForm() { endTyping(); filling = false; formHidden = true; fieldAt = -1; if (noteMode) useTool(Tool.BRUSH) }
    /** Alat Teks: ketuk teks untuk menyuntingnya, ketuk tempat kosong untuk membuat yang baru. */
    fun textTap(x: Float, y: Float) {
        val e = engine ?: return
        if (fields.isNotEmpty() && typing?.tapped(x, y) != true) {
            // Kotak kecil lebih mudah diketuk dengan sedikit kelonggaran, asal tidak merebut kolom di sebelahnya.
            val i = fields.indexOfFirst { it.holds(x, y) }.takeIf { it >= 0 } ?: fields.indexOfFirst { it.holds(x, y, 1.5f * (pxPerMm ?: 1f)) }
            if (i >= 0) { filling = true; formHidden = false; fillField(i); return }
        }
        typing?.let { if (it.tapped(x, y)) it.field?.open() else endTyping(); return }
        if (!openBoard && (x < 0 || y < 0 || x > doc.width || y > doc.height) || toggleCheck(x, y)) return
        // Bentuk berwarna langsung ditulisi di dalamnya; di bentuk kosong, ketukan berarti kotak teks baru di titik itu.
        val hit = e.objectAt(x, y) { !it.locked && (it.text != null || Tables.of(it) || it.shape?.let { s -> s.filled && s.kind.roomy } == true) }
        typing = if (hit != null) openText(e, hit.first, hit.second, x, y)
        else TextEditing.fresh(e, x, y, if (openBoard) x + e.room()[0] * 0.6f else doc.width * 0.96f, textPoints * ptHere(), textInk, textFont)
    }
    /** Gambar, stiker, atau GIF dari papan ketik: dipasang di halaman, bukan di dalam teksnya. [hold] menahan izin bacanya. */
    fun typedPicture(uri: Uri, hold: Any) {
        endTyping()
        if (!noteMode) { importUri(uri, asNew = false); return }
        val job = addPhotos(listOf(uri))
        job.invokeOnCompletion { hold.hashCode() }
    }
    val onTypedPicture by rememberUpdatedState { uri: Uri, hold: Any -> typedPicture(uri, hold) }
    SideEffect { typing?.onPicture = { uri, hold -> onTypedPicture(uri, hold) } }
    /** Gambar, teks, atau alamat web yang terakhir disalin, dari aplikasi mana pun. */
    fun pasteClipboard() {
        val item = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        val uri = item?.uri
        val text = item?.text?.toString()?.trim()?.take(RichText.MAX_LENGTH)
        if (uri != null) importUri(uri, asNew = false)
        else if (text.isNullOrEmpty()) toast(context, tr("Belum ada yang disalin"))
        else {
            val size = textPoints * ptHere()
            val room = if (openBoard) 120f * mmHere() else doc.width * 0.7f
            addThings(listOf(TextArt.fit(TextSpec(RichText.plain(text), size, textInk, textFont, wrap = size, room = maxOf(size * 4, room)))), tr("Teks"))
        }
    }
    fun editPickedText() {
        val e = engine ?: return
        val (layer, s) = picks.objects.singleOrNull() ?: return
        if (s.obj?.text == null && !Tables.of(s.obj) && s.obj?.shape?.kind?.roomy != true) return
        e.deselect()
        useTool(Tool.TEXT)
        typing = openText(e, layer, s)
    }
    /** Tabel baru di tengah yang sedang terlihat, langsung siap diisi. */
    fun insertTable(rows: Int, cols: Int, head: Boolean) {
        val e = engine ?: return
        e.deselect()
        useTool(Tool.TEXT)
        val size = textPoints * ptHere()
        val line = if (pxPerMm != null) mmHere() * 0.3f else doc.width * 0.0015f
        // Lebar kolomnya wajar di kertas lebar maupun papan tulis; tinggi barisnya pas satu baris tulisan.
        val o = PageObject(minOf(e.room()[0] * 0.86f, size * 14f * cols), size * 1.9f * rows, shape = ShapeSpec(ShapeKind.TABLE, paperInk, line, rows = rows, cols = cols, head = head))
        val s = VectorStroke(ObjectCodec.holder, ObjectMath.points(e.placeFor(o.width, o.height)), e.newObjectSeed(), obj = o)
        val layer = e.putObject(null, s.seed, s, System.nanoTime()) ?: return
        typing = openText(e, layer, s)
    }
    /** Kertas tempel berwarna [fill] di tengah yang terlihat, langsung siap diketik. Panah bisa disambungkan ke tepinya. */
    fun addSticky(fill: Int) {
        val e = engine ?: return
        settings.stickyColor = fill
        endTyping()
        e.deselect()
        useTool(Tool.TEXT)
        val mm = mmHere()
        val side = minOf(STICKY_MM * mm, e.room().min() * 0.6f)
        val edge = androidx.core.graphics.ColorUtils.blendARGB(fill, 0xFF000000.toInt(), 0.12f)
        val o = PageObject(side, side, shape = ShapeSpec(ShapeKind.RECT, edge, mm * 0.2f, fill = fill, corner = 0.12f, px = finePx(pxPerMm ?: mm)))
        val s = VectorStroke(ObjectCodec.holder, ObjectMath.points(e.placeFor(side, side)), e.newObjectSeed(), obj = o)
        val layer = e.putObject(null, s.seed, s, System.nanoTime()) ?: return
        typing = TextEditing.inside(e, layer, s, textPoints * ptHere(), STICKY_INK, textFont)
    }
    /** Bingkai baru di sekeliling yang terpilih, atau di tengah yang terlihat; langsung terpilih supaya bisa ditarik sisinya. */
    fun addFrame() {
        val e = engine ?: return
        endTyping()
        val mm = mmHere()
        val title = 6.5f * mm
        val wide = e.room().let { minOf(it[0] * 0.7f, it[1] * 0.7f * 1.5f) }
        val b = e.roundPicked(7f * mm, title * 1.6f) ?: e.placeFor(wide, wide / 1.5f, frames = true).let { floatArrayOf(it[0], it[1], it[4], it[5]) }
        val o = PageObject(
            b[2] - b[0], b[3] - b[1],
            text = TextSpec(RichText.plain(tr("Bingkai %1\$s", e.frames().size + 1)), title, paperInk, textFont, wrap = b[2] - b[0]),
            shape = ShapeSpec(ShapeKind.RECT, androidx.core.graphics.ColorUtils.blendARGB(paperInk, note?.paper?.color?.argb ?: doc.background, 0.45f), mm * 0.6f, corner = 0.03f, px = finePx(pxPerMm ?: mm), frame = true),
        )
        e.deselect()
        addThings(listOf(o), tr("Bingkai"), floatArrayOf(b[0], b[1]))
        e.keepSeen(b)
    }
    val frameActions = object : FrameActions {
        private fun box(s: VectorStroke) = FrameMath.boundsOf(s.quad)
        override fun show(s: VectorStroke) { if (!expanded) panel = null; engine?.showBox(box(s)) }
        override fun rename(layer: String, s: VectorStroke) {
            val e = engine ?: return
            panel = null
            e.deselect(); e.showBox(box(s))
            useTool(Tool.TEXT)
            typing = openText(e, layer, s)
        }
        override fun export(s: VectorStroke) { val b = box(s); engine?.deselect(); saveNow { openExport(onlyArea = true, part = b) } }
        override fun remove(layer: String, s: VectorStroke) { engine?.deselect(); engine?.putObject(layer, s.seed, null, System.nanoTime()) }
        override fun present(from: Int) {
            val boxes = engine?.frames().orEmpty().map { box(it.second) }
            if (boxes.isNotEmpty()) saveNow { panel = null; framesShown = boxes to from.coerceIn(boxes.indices) }
        }
        override fun add() { panel = null; addFrame() }
    }
    fun tidyDiagram() { engine?.tidyDiagram()?.let { toast(context, it) } }
    /** Bentuk kembar di [side] bentuk yang terpilih, tersambung panah dan langsung siap diketik dengan huruf yang sama. */
    fun sproutShape(side: Int) {
        val e = engine ?: return
        val from = picks.objects.singleOrNull()?.second ?: return
        val mm = pxPerMm ?: (doc.width / 210f)
        val spec = from.obj?.shape ?: return
        val words = from.obj.text
        val line = ShapeSpec(ShapeKind.ARROW, if (spec.fill != 0) paperInk else spec.color, maxOf(spec.line, mm * 0.5f), end = Tip.SOLID, px = finePx(mm), elbow = emptyList())
        val (layer, s) = e.sprout(side, line) ?: return toast(context, tr("Tidak ada tempat di sisi itu"))
        if (!spec.kind.roomy) return
        e.deselect()
        useTool(Tool.TEXT)
        val ink = words?.color ?: if (spec.fill != 0 && androidx.core.graphics.ColorUtils.calculateLuminance(spec.fill) > 0.4) STICKY_INK else textInk
        typing = TextEditing.inside(e, layer, s, words?.let { it.size * ObjectMath.scaleX(from.quad, from.obj.width) } ?: (textPoints * ptHere()), ink, words?.font ?: textFont)
    }
    /** Alat Bentuk dengan panah: ujungnya menempel ke tepi bentuk dan kertas tempel, lalu ikut saat bendanya digeser. */
    fun startConnector() {
        endTyping()
        engine?.deselect()
        shapeStyle = shapeStyle.copy(kind = ShapeKind.ARROW, start = Tip.NONE, end = Tip.SOLID)
        settings.shapeStyle = shapeStyle
        useTool(Tool.SHAPE)
    }
    val onTextTap by rememberUpdatedState { x: Float, y: Float -> textTap(x, y) }
    val onCheckTap by rememberUpdatedState { x: Float, y: Float -> !readOnly && toggleCheck(x, y) }
    LaunchedEffect(engine) { engine?.textTap = { x, y -> onTextTap(x, y) } }
    LaunchedEffect(note?.pageId, loadedPage, pageRefresh, readOnly) {
        val id = note?.pageId
        if (id == null || readOnly || loadedPage != id) { fields = emptyList(); return@LaunchedEffect }
        fields = withContext(Dispatchers.IO) { runCatching { PdfForm.of(context, store, id) }.getOrDefault(emptyList()) }
    }
    // Pindah alat berarti selesai mengisi; kolomnya tetap bisa diisi lagi lewat Sisipkan.
    LaunchedEffect(tool) { if (filling && tool != Tool.TEXT) { filling = false; formHidden = true; fieldAt = -1 } }
    val onAddressTap by rememberUpdatedState { x: Float, y: Float -> openAddressAt(x, y) }
    SideEffect { checkTap[0] = { x, y -> onCheckTap(x, y) }; addressTap[0] = { x, y -> onAddressTap(x, y) } }
    fun useTextColor(c: Int) { textColor = if (c == paperInk) QuickPen.PAPER_INK else c; settings.textColor = textColor; typing?.color(c) }
    // Selama panel layer terbuka, layer yang aktif adalah pilihan pengguna. Selain itu, urungkan dan ulangi bisa
    // mengaktifkan layer gambar; tinta berikutnya tetap harus masuk ke layer tulisan.
    LaunchedEffect(doc.activeLayerId, writing, panel == Panel.LAYERS) {
        if (!noteMode || !doc.ready || picked != null) return@LaunchedEffect
        if (panel == Panel.LAYERS) { ownLayer = doc.activeLayerId; return@LaunchedEffect }
        if (doc.layers.none { it.id == ownLayer && writable(it) }) ownLayer = null
        if (writing || ownLayer != null) restoreNoteLayer()
    }
    // Di catatan, seleksi yang tertinggal akan memotong tulisan berikutnya tanpa terlihat sebabnya.
    LaunchedEffect(tool, writing) {
        if (writing && (tool == Tool.BRUSH || tool == Tool.ERASER || tool == Tool.SHAPE)) engine?.deselect()
    }

    val layerActions = remember(engine) {
        object : LayerActions {
            override fun add(type: LayerType) { engine?.addLayer(type) }
            override fun addAdjust(type: FilterType) { engine?.addLayer(LayerType.ADJUST, Adjustment.defaults(type), filterName(type)) }
            override fun delete(ids: List<String>) { engine?.deleteLayers(ids) }
            override fun duplicate(id: String) { engine?.duplicateLayer(id) }
            override fun arrange(order: List<Placed>) { engine?.arrangeLayers(order.asReversed()) }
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
        it.type == LayerType.VECTOR && (it.id == doc.activeLayerId || (writing && it.name in WRITING_LAYERS))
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
            override val crop: (() -> Unit)? = if (noteMode) null else ({ engine?.cropToSelection() })
            override fun clearInside() { engine?.clearSelected() }
            override fun fillInside() { engine?.fillSelection() }
        }
    }

    fun recolorPicked(c: Int) {
        if (picks.objects.isNotEmpty() && picks.strokes == 0) { engine?.editPicked { s -> s.with(ObjectArt.recolored(s.obj!!, c)) }; return }
        engine?.recolorSelectedStrokes(c) { n -> if (n == 0) toast(context, tr("Tidak ada tulisan yang bisa diwarnai di sini")) }
    }

    // ---------------------------------------------------------------- bentuk
    val pickedShapes = if (picked == null || picks.strokes > 0) emptyList() else picks.objects.mapNotNull { it.second.obj?.shape }.takeIf { it.size == picks.objects.size }.orEmpty()
    /** Tebal garis bentuk dibaca dan diubah seperti yang terlihat, sama seperti saat digambar. */
    val shapeMm = (pxPerMm ?: 1f) * (engine?.farScale() ?: 1f)
    /** Gaya yang tampil di pilihannya: bentuk yang terpilih, atau yang akan digambar. */
    val shapeNow = pickedShapes.firstOrNull()?.let { it.copy(line = it.line / shapeMm) }
        ?: shapeStyle.copy(color = shapeStyle.color.takeIf { it != QuickPen.PAPER_INK } ?: paperInk)
    val shapeTuning = remember { longArrayOf(0L, 0L) }
    /** Ubah gaya bentuk yang terpilih ([change], tebal dalam milimeter); dengan alat Bentuk juga gaya untuk bentuk berikutnya ([next]). */
    fun tuneShape(next: (ShapeSpec) -> ShapeSpec, change: (ShapeSpec) -> ShapeSpec = next) {
        if (tool == Tool.SHAPE) { shapeStyle = next(shapeStyle); settings.shapeStyle = shapeStyle }
        if (pickedShapes.isEmpty()) return
        // Satu geseran slider menjadi satu urungan.
        val now = System.nanoTime()
        if (now - shapeTuning[1] > 700_000_000L) shapeTuning[0] = now
        shapeTuning[1] = now
        val mm = shapeMm
        val route = if (pickedShapes.any { it.straight }) engine?.router() else null
        engine?.editPicked(shapeTuning[0]) { s ->
            val o = s.obj!!
            o.shape?.let { spec -> 
                val r = change(spec.copy(line = spec.line / mm))
                val n = TextArt.fitted(Tables.reshaped(o, r.copy(line = r.line * mm)))
                if (route != null && n.shape!!.straight && n.shape.elbow != null && spec.elbow == null) return@let route(s.with(n), ShapeLines.ends(n.shape, s.quad), 0f)
                s.with(n, if (n.height == o.height && n.width == o.width) s.quad else ObjectMath.resized(s.quad, o.width, o.height, n.width, n.height))
            } ?: s
        }
    }
    fun colorShape(c: Int) = tuneShape({ it.copy(color = if (c == paperInk) QuickPen.PAPER_INK else c) }) { it.copy(color = c) }
    val shapeStyling = ShapeStyling(
        kind = { k ->
            // Dengan alat Bentuk, jenis lain berarti menggambar yang baru; yang baru saja digambar tidak ikut berubah.
            if (tool == Tool.SHAPE) {
                engine?.deselect()
                shapeStyle = shapeStyle.copy(kind = k, start = if (k == shapeStyle.kind) shapeStyle.start else Tip.NONE, end = if (k == shapeStyle.kind) shapeStyle.end else if (k == ShapeKind.ARROW) Tip.SOLID else Tip.NONE)
                settings.shapeStyle = shapeStyle
            } else tuneShape({ it.copy(kind = k) })
        },
        change = { c -> tuneShape(c) }, color = ::colorShape, fill = { c -> tuneShape({ it.copy(fill = c) }) },
        moreColor = { shapeSheet = false }, moreFill = { shapeSheet = true },
    )
    val recolors = (listOf(paperInk) + quickInks.map { if (it == QuickPen.PAPER_INK) paperInk else it } + quickHighlights).distinct().take(12)

    // Salin tulisan terpilih supaya bisa ditempel di halaman atau buku lain.
    fun copySelection(cut: Boolean) {
        val e = engine ?: return
        e.copySelected(pxPerMm) { clip ->
            if (clip == null) { toast(context, tr("Tidak ada tulisan di dalam seleksi")); return@copySelected }
            InkClipboard.put(clip)
            // Yang disalin tetap terpilih; tawaran menempel muncul setelah pilihannya dilepas atau di halaman lain.
            if (!cut) { toast(context, tr("Disalin")); return@copySelected }
            e.clearSelected()
            e.deselect()
        }
    }
    fun pasteClip(clip: InkClip, at: FloatArray? = null) {
        val e = engine ?: return
        if (doc.placingImage || !doc.ready) return
        if (clip.strokes.values.any { list -> list.any { it.obj != null } }) holdThings()
        if (!e.paste(clip, pxPerMm, at)) { toast(context, tr("Tidak bisa menempel di halaman ini: layernya terkunci atau disembunyikan")); return }
        panel = null
        if (writing || thingMode) borrowSelect()
        else if (clip.image == null) tool = Tool.TRANSFORM else { placeName = tr("Tulisan"); placeOpacity = 1f }
    }
    fun pasteInk() {
        InkClipboard.clip?.let { pasteClip(it); InkClipboard.dismiss() }
    }
    fun refreshStickers() { scope.launch { myStickers = withContext(Dispatchers.IO) { runCatching { elements.list() }.getOrDefault(emptyList()) } } }
    LaunchedEffect(panel == Panel.STICKERS) { if (panel == Panel.STICKERS) refreshStickers() }
    fun saveAsSticker() {
        engine?.copySelected(pxPerMm) { clip ->
            if (clip == null) { toast(context, tr("Tidak ada tulisan di dalam seleksi")); return@copySelected }
            scope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { elements.save(clip, tr("Stiker %1\$s", elements.list().size + 1)) }.isSuccess }
                toast(context, if (saved) tr("Disimpan. Ada di Sisipkan, Stiker, Punyamu.") else tr("Stiker belum tersimpan"))
            }
        }
    }

    /** Kuas yang sedang diatur, tergantung alat. */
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
        if (drawing) { settings.setBrushSize(b.id, b.size); settings.setBrushFlow(b.id, b.flow) }
    }
    fun applyPreset(ws: Workspace) {
        setup.edit { it.copy(drawTools = Tools.clean(ws.toolbar, note = false).ifEmpty { Tools.default(false) }, quickShape = ws.quickShape) }
        (BrushPresets.byId(ws.brushId) ?: customBrushes.firstOrNull { it.id == ws.brushId })?.let {
            brush = presetWithSaved(it).copy(color = color); settings.lastBrushId = it.id
        }
        guides = guides.copy(stabilizer = ws.stabilizer, stabilizerStrength = ws.stabilizerStrength, quickShape = ws.quickShape)
        useTool(Tool.BRUSH)
        panel = null
        toast(context, tr("Susunan \"%1\$s\" dipakai", ws.name))
    }
    /** Pasang gambar yang sedang diatur letaknya. */
    fun placeNow() { engine?.commitPlace(placeName) }
    fun renameTo(name: String) {
        val s = note
        if (s == null) {
            val id = artworkId
            artworkName = name
            DrawPaintApp.saves.submit { quietly { store.rename(id, name) } }
            return
        }
        changeNotebook(saveFirst = false) { nb -> s.notebooks.rename(nb, name) to null }
        if (sync != null) scope.launch { runCatching { sync.rename(name) }.onFailure { toast(context, tr("Judul di cloud belum diubah: %1\$s", cloudError(it))) } }
    }
    /** Kotak di sekeliling yang sedang dipilih (px dokumen). */
    /** Rapikan letak tulisan di seluruh halaman, atau yang terpilih saja. Hurufnya tidak berubah dan bisa diurungkan. */
    fun tidy(onlyPicked: Boolean) {
        val e = engine ?: return
        val s = note ?: return
        val ink = doc.layers.firstOrNull { it.name == NotebookStore.INK_LAYER } ?: return toast(context, tr("Belum ada tulisan di halaman ini"))
        if (ink.type != LayerType.VECTOR) return toast(context, tr("Tulisan di halaman dari versi lama tidak bisa dirapikan"))
        if (!ink.visible || ink.locked) return toast(context, tr("Layer Tinta sedang disembunyikan atau dikunci"))
        val marks = doc.layers.firstOrNull { it.name == NotebookStore.HIGHLIGHT_LAYER && it.type == LayerType.VECTOR && it.visible && !it.locked }?.id
        val rules = s.paper.takeIf { it.pattern.ruled }?.let { InkTidy.Rules((PaperTemplates.FIRST_LINE - 0.3f) * s.pxPerMm, it.gapMm * s.pxPerMm) }
        val width = doc.width.toFloat()
        val page = artworkId
        fun arrange(found: Map<String, List<VectorStroke>>) {
            val words = found[ink.id].orEmpty()
            if (words.isEmpty()) return toast(context, tr("Belum ada tulisan di halaman ini"))
            scope.launch {
                val plan = withContext(Dispatchers.Default) { InkTidy.plan(words, found[marks].orEmpty(), rules, width) }
                if (artworkId != page) return@launch
                if (plan.isEmpty()) return@launch toast(context, tr("Tulisannya sudah rapi"))
                e.replaceInk(found.mapValues { (_, list) -> list.mapNotNull { old -> plan[old]?.let { old to listOf(it) } }.toMap() }.filterValues { it.isNotEmpty() })
                if (onlyPicked) e.deselect()
                toast(context, tr("Tulisan dirapikan. Ketuk Urungkan untuk mengembalikan."))
            }
        }
        if (onlyPicked) e.pickedInk(::arrange) else arrange(listOfNotNull(ink.id, marks).associateWith(e::inkOf))
    }

    // ================================================================ tombol
    // Papan tulis: kertas tempel selalu di dekat alat Bentuk, juga kalau susunan barnya diatur sendiri. Tempatnya dari alat
    // Geser, yang di sini sama saja dengan melepas alat yang aktif.
    val barTools = if (drawing) prefs.drawTools else prefs.noteTools.let { all ->
        val t = if (openBoard && all.size >= 10) all - "hand" else all
        if (!openBoard || "sticky" in t) t else (t.indexOf("shape").takeIf { it >= 0 } ?: (t.size - 1)).let { t.take(it + 1) + "sticky" + t.drop(it + 1) }
    }
    fun action(id: String): Action? {
        fun button(selected: Boolean = false, enabled: Boolean = true, colorDot: Int? = null, tint: Color? = null, ink: Int? = null, icon: String = toolIcon(id), open: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
            Action(id, toolName(id), enabled, selected, colorDot, tint, ink, onLong, icon, open, onClick = onClick)
        fun forPanel(p: Panel, colorDot: Int? = null, tint: Color? = null) = button(open = panel == p, colorDot = colorDot, tint = tint) { togglePanel(p) }
        fun forTool(t: Tool, before: () -> Unit = {}) = button(tool == t && !toolOff, onLong = panelOf(t)?.let { p -> { if (tool != t) { before(); useTool(t) }; panel = p } }) {
            if (tool != t) before()
            pickTool(t)
        }
        fun forPen(p: BrushSettings, selected: Boolean, ink: Int, icon: String = penIcon(p.id)) =
            button(selected, ink = if (selected) color else ink, icon = icon, onLong = { if (!selected) useNotePen(p); panel = Panel.BRUSH }) { pickNotePen(p) }
        fun using(types: List<BrushSettings>) = tool == Tool.BRUSH && types.any { it.id == brush.id }
        return when (id) {
            "undo" -> button(enabled = typing?.canUndo ?: doc.canUndo) { typing.let { if (it != null) it.undo() else engine?.undo() } }
            "redo" -> button(enabled = typing?.canRedo ?: doc.canRedo) { typing.let { if (it != null) it.redo() else engine?.redo() } }
            "pen" -> {
                // Pena kuas yang punya tombol sendiri tidak ikut di tombol Pena.
                val types = if ("brushpen" in barTools) BrushPresets.penTypes.filter { it.id != BrushPresets.noteBrushPen.id } else BrushPresets.penTypes
                forPen(typeOf(types, settings.penType), using(types), noteInk())
            }
            "pencil" -> forPen(typeOf(BrushPresets.pencilTypes, settings.pencilType), using(BrushPresets.pencilTypes), noteInk())
            "brushpen" -> forPen(BrushPresets.noteBrushPen, using(listOf(BrushPresets.noteBrushPen)), noteInk())
            "highlighter" -> forPen(BrushPresets.highlighter, using(listOf(BrushPresets.highlighter)), settings.highlightColor, "highlighter")
            "brush" -> forTool(Tool.BRUSH)
            "eraser" -> forTool(Tool.ERASER)
            "smudge" -> forTool(Tool.SMUDGE)
            "blur" -> forTool(Tool.BLUR)
            "fill" -> forTool(Tool.FILL)
            "gradient" -> forTool(Tool.GRADIENT)
            "shape" -> forTool(Tool.SHAPE)
            "liquify" -> forTool(Tool.LIQUIFY)
            "vector" -> forTool(Tool.VECTOR_EDIT)
            "eyedropper" -> forTool(Tool.EYEDROPPER)
            "laser" -> forTool(Tool.LASER)
            "hand" -> forTool(Tool.HAND)
            // Yang dipilih saat menulis adalah tulisan, bukan stabilo atau kertas.
            "select" -> forTool(Tool.SELECT) { if (writing) layerNamed(NotebookStore.INK_LAYER)?.let { engine?.setActiveLayer(it) } }
            "transform" -> button(tool == Tool.TRANSFORM) { tool = Tool.TRANSFORM; if (!doc.transforming) engine?.beginTransform() }
            "color" -> forPanel(Panel.COLOR, colorDot = color)
            "layers" -> forPanel(Panel.LAYERS)
            "guides" -> forPanel(Panel.GUIDES)
            "adjust" -> button(open = panel == Panel.ADJUST) {
                if (panel == Panel.ADJUST) { engine?.cancelFilter(); panel = null }
                else if (engine?.beginFilter() == true) panel = Panel.ADJUST
                else toast(context, tr("Pilih layer gambar dulu"))
            }
            "text" -> forTool(Tool.TEXT)
            "insert" -> forPanel(Panel.INSERT)
            "image" -> button { pickImage(PickTarget.CROP) }
            "stickers" -> forPanel(Panel.STICKERS)
            "sticky" -> forPanel(Panel.STICKY)
            "tape" -> if (note == null) null else forPanel(Panel.TAPE)
            "paste" -> if (InkClipboard.clip == null) null else button { pasteInk() }
            "reference" -> button(reference != null) { if (reference == null) pickImage(PickTarget.REFERENCE) else reference = null }
            "record" -> forPanel(Panel.RECORD, tint = if (recActive != null) RecordingDot else null)
            "cards" -> if (note == null) null else forPanel(Panel.CARDS)
            "totext" -> button(toText) { saveNow { toTextSelection = engine?.selectionSnapshot(); toText = true } }
            "tidy" -> if (note == null) null else button { tidy(onlyPicked = false) }
            // Halaman yang dikirim adalah yang tersimpan, jadi goresan terakhir harus sudah ikut.
            "summary" -> if (aiOffer == null) null else button { saveNow { panel = null; aiTask = AiTask.SUMMARY } }
            "ask" -> if (aiOffer?.ask != true) null else button { saveNow { panel = null; asking = true } }
            "paper" -> if (note == null || readOnly) null else button { saveNow { paperFor = artworkId } }
            "turnpage" -> if (note == null || readOnly || openBoard) null else button { turnPages(listOf(artworkId), 90) }
            "focus" -> button(focusState != null) { showFocus = true }
            "pages" -> button(pagesOpen) { pagesOpen = !pagesOpen }
            "zoombox" -> if (openBoard) null else button(zoomOn) { toggleZoom() }
            "split" -> if (note == null) null else button(splitRef != null) {
                if (splitRef != null) splitRef = null else { zoomOn = false; splitRef = SplitView.initial(note.notebook, note.pageIndex) }
            }
            "present" -> if (note == null) null else button { saveNow { panel = null; presentFrom = note.pageIndex } }
            "workspace" -> forPanel(Panel.WORKSPACE)
            "flow" -> if (note == null || openBoard) null else button(open = panel == Panel.FLOW, icon = prefs.pageFlow.icon) { togglePanel(Panel.FLOW) }
            // Tulisan terbaru harus tersimpan dulu supaya ikut dicari.
            "search" -> button(panel == Panel.SEARCH) { if (panel == Panel.SEARCH) panel = null else saveNow { panel = Panel.SEARCH } }
            "bookmark" -> if (note == null) null else {
                val marked = note.pageId in note.notebook.bookmarks
                button(marked, icon = if (marked) "bookmark_fill" else "bookmark") { changeNotebook(saveFirst = false) { nb -> note.notebooks.toggleBookmark(nb, note.pageId) to null } }
            }
            // Goresan terakhir harus tersimpan dulu supaya ikut dicari.
            "questions" -> if (note == null) null else Action("questions", toolName("questions"), icon = "questions") { saveNow { panel = null; desk.questions = true } }
            "news" -> if (sync == null || news.count == 0) null else Action("news", toolName("news"), icon = "news") { saveNow { panel = null; desk.news = true } }
            "comments" -> button(placingComment, open = panel == Panel.COMMENTS) {
                if (sync == null) toast(context, tr("Komentar tersedia di buku yang dibagikan (Bagikan → buat buku bersama)")) else togglePanel(Panel.COMMENTS)
            }
            "share" -> note?.onShare?.let { open ->
                Action(id, toolName(id), icon = toolIcon(id), menu = { close ->
                    IconMenuItems(listOf(
                        ShelfOption("person", tr("Undang teman"), note = tr("Menulis bersama lewat link")) { saveNow { open() } },
                        ShelfOption("replay", tr("Halaman bercerita"), note = tr("Link berisi tulisan yang muncul bersama suaramu")) { saveNow { panel = null; desk.story = StoryAsk() } },
                        ShelfOption("export", tr("Ekspor"), note = tr("PDF, gambar, Word, atau cetak")) { openExport() },
                    ), close)
                }) { saveNow { open() } }
            }
            "export" -> button { openExport() }
            "rename" -> if (readOnly) null else button { renaming = true }
            "versions" -> if (readOnly) null else button { refreshVersions() }
            "canvas" -> button { showCanvasSize = true }
            "settings" -> button { saveNow { onSettings(SettingsPage.ALL) } }
            else -> null
        }
    }
    val ids = (Tools.all(!drawing) + (if (noteMode) NOTE_EXTRAS + "pages" else DRAW_EXTRAS)).distinct().filter { !reading || it in READING_ACTIONS }
    val shown = ids.mapNotNull(::action).associateBy { it.id }
    val activeToolId = shown.values.firstOrNull { it.selected && it.id in ToolLayout.DRAW_TOOLS }?.id
    // Dua alat terakhir, supaya tombol pena bisa bolak-balik di antaranya (misalnya pena dan stabilo).
    var lastTools by remember { mutableStateOf(listOf<String>()) }
    LaunchedEffect(activeToolId) { activeToolId?.let { lastTools = (listOf(it) + (lastTools - it)).take(2) } }
    listener.penAction = { a ->
        if (!reading) when (a) {
            PenButtonAction.SWITCH -> shown[lastTools.firstOrNull { it != activeToolId } ?: "eraser"]?.onClick?.invoke()
            PenButtonAction.COLORS -> togglePanel(Panel.COLOR)
            else -> Unit
        }
    }
    fun shortcut(k: Shortcut): Boolean {
        val e = engine ?: return false
        fun use(vararg ids: String): Boolean {
            val a = ids.firstNotNullOfOrNull(shown::get) ?: return false
            // Menekan huruf alat yang sudah aktif tidak membuka panelnya: tangan sedang di keyboard.
            if (a.enabled && !a.selected) a.onClick()
            return true
        }
        val chosen = picked != null || e.selectionSnapshot() != null
        val step = 1.5f * context.resources.displayMetrics.density
        when (k) {
            Shortcut.UNDO -> use("undo")
            Shortcut.REDO -> use("redo")
            Shortcut.COPY -> if (chosen) copySelection(false)
            Shortcut.CUT -> if (chosen && !reading) copySelection(true)
            Shortcut.PASTE -> if (!reading) { if (InkClipboard.clip != null) pasteInk() else pasteClipboard() }
            Shortcut.DUPLICATE -> if (chosen && !reading) e.duplicateSelected(pxPerMm)
            Shortcut.SELECT_ALL -> if (!reading) { use("select"); e.selectAll() }
            Shortcut.DELETE -> if (chosen && !reading) { e.clearSelected(); e.deselect() }
            // Tidak ada yang bisa dibatalkan: bukunya tetap terbuka.
            Shortcut.CANCEL -> if (typing != null || picked != null || doc.placingImage || doc.transforming || doc.filtering || panel != null || zoomOn || focusMode) goBack()
            Shortcut.SAVE -> saveNow { toast(context, tr("Tersimpan")) }
            Shortcut.FIND -> use("search")
            Shortcut.PEN -> use("pen", "brush")
            Shortcut.PENCIL -> use("pencil")
            Shortcut.HIGHLIGHTER -> use("highlighter")
            Shortcut.ERASER -> use("eraser")
            Shortcut.SELECT -> use("select")
            Shortcut.SHAPE -> use("shape")
            Shortcut.TEXT -> use("text")
            Shortcut.HAND -> use("hand")
            Shortcut.NEXT, Shortcut.PREVIOUS -> {
                val d = if (k == Shortcut.NEXT) 1 else -1
                if (note != null && prefs.pageFlow != PageFlow.DOWN) goToPage(note.pageIndex + d) else e.scrollBy(0f, -d * e.screenful)
            }
            Shortcut.FIRST -> goToPage(0)
            Shortcut.LAST -> note?.let { goToPage(it.notebook.pages.lastIndex) }
            Shortcut.NEW_PAGE -> if (note != null) addLastPage()
            Shortcut.ZOOM_IN -> e.zoomBy(1.2f)
            Shortcut.ZOOM_OUT -> e.zoomBy(1 / 1.2f)
            Shortcut.FIT -> e.fitToView()
            Shortcut.UP, Shortcut.DOWN, Shortcut.LEFT, Shortcut.RIGHT -> {
                val x = if (k == Shortcut.LEFT) -1 else if (k == Shortcut.RIGHT) 1 else 0
                val y = if (k == Shortcut.UP) -1 else if (k == Shortcut.DOWN) 1 else 0
                if (reading || !e.movePicked(x * step, y * step)) {
                    if (x != 0 && note != null && prefs.pageFlow != PageFlow.DOWN) goToPage(note.pageIndex + x)
                    else (72 * context.resources.displayMetrics.density).let { e.scrollBy(-x * it, -y * it) }
                }
            }
            else -> return false
        }
        return true
    }
    ListenShortcuts { shortcut(it) }
    val pageActions = note?.let { s ->
        PagesActions(
            canEdit = !readOnly,
            onGo = { goToPage(it) },
            onAdd = { paper, template, after, start -> changeNotebook { nb -> s.notebooks.insertPage(nb, after, paper, template?.id, start?.plan()) } },
            onDuplicate = { i -> s.notebook.pages.getOrNull(i)?.let { id -> changeNotebook { nb -> s.notebooks.duplicatePage(nb, nb.pages.indexOf(id)) } } },
            onReorder = { order -> changeNotebook { nb -> s.notebooks.reorderPages(nb, order) to null } },
            onBookmark = { id -> changeNotebook(saveFirst = false) { nb -> s.notebooks.toggleBookmark(nb, id) to null } },
            // Di buku bersama, perubahan daftar isi dan tautan dari pembaca (hanya melihat) tidak terkirim.
            onNotebook = { next -> changeNotebook(saveFirst = false) { s.notebooks.commit(s.notebook, next, touch = false) to null } },
            onPresent = { i -> saveNow { panel = null; presentFrom = i } },
            onSaveTemplate = { page, name ->
                val paper = s.paper
                saveNow {
                    DrawPaintApp.ioScope.launch {
                        val r = runCatching {
                            val bmp = Flatten.page(store, page)
                            try { PageTemplates(store).save(name, paper, bmp) } finally { bmp.recycle() }
                        }
                        withContext(Dispatchers.Main) {
                            toast(context, r.fold({ tr("Template disimpan. Pilih saat menambah halaman atau membuat buku baru.") }, { tr("Gagal: %1\$s", reasonOf(it)) }))
                        }
                    }
                }
            },
            onInsertPdf = { insertPdf.launch(DocImport.MIME) },
            onScan = ::scanDocument,
            onPaper = { id -> saveNow { paperFor = id } },
            onTurn = ::turnPages,
            onExtendBoard = if (readOnly || !s.paper.size.board) null else ::extendBoard,
            selection = PageSelection(
                canEdit = !readOnly, shared = sync?.shared == true,
                onDelete = { deletePages(it) }, onSend = { pages, to, move -> sendPages(pages, to, move) }, onExport = { openExport(it) },
            ),
        )
    }

    // ================================================================ rekaman
    val liveRecording = recActive?.takeIf { it.notebookId == note?.notebook?.id }?.let { a ->
        LiveRecording(a.recordingId, recElapsed, a.paused, note?.let { rememberMoments(it.notebooks.momentsFile(a.notebookId, a.recordingId)).size } ?: 0)
    }
    val playOptions = PlayOptions(playSpeed, skipSilence, quiet?.let { Silence.total(it) }, tapToPlay, followPlayback)
    val recordActions = object : RecordActions {
        override fun start() = requestRecording()
        override fun stop() = stopRecording()
        override fun pause() = RecordingService.pause(context)
        override fun resume() = RecordingService.resume(context)
        override fun star() { recActive?.let { a -> DrawPaintApp.ioScope.launch { quietly { RecordingService.markImportant(context.applicationContext, a) } } } }
        override fun import() = audioPicker.launch(AudioImport.MIME)
        override fun play(r: Recording) = playRecording(r)
        override fun hold() = pausePlayback()
        override fun seek(ms: Long) = seekPlayback(ms)
        override fun skip(ms: Long) = skipPlayback(ms)
        override fun speed(v: Float) = changeSpeed(v)
        override fun skipSilence(on: Boolean) = changeSkipSilence(on)
        override fun tapToPlay(on: Boolean) { tapToPlay = on; if (on) panel = null }
        override fun follow(on: Boolean) { followPlayback = on }
        override fun rename(r: Recording, name: String) = changeNotebook(saveFirst = false) { nb -> (note?.notebooks?.renameRecording(nb, r.id, name) ?: nb) to null }
        override fun delete(r: Recording) {
            if (playback.recordingId == r.id) closePlayer()
            changeNotebook(saveFirst = false) { nb -> (note?.notebooks?.deleteRecording(nb, r.id) ?: nb) to null }
        }
        override fun tell(r: Recording) = saveNow { panel = null; desk.story = StoryAsk(r.id) }
        override fun share(r: Recording) {
            val s = note ?: return
            DrawPaintApp.ioScope.launch {
                val from = s.notebooks.audioFile(s.notebook, r.id)
                val mime = AudioImport.mime(from)
                val res = runCatching { Exporter.exportFile(context, r.label, if (mime == "audio/mpeg") "mp3" else "aac").also { from.copyTo(it, overwrite = true) } }
                withContext(Dispatchers.Main) {
                    res.mapCatching { context.startActivity(Exporter.shareFile(context, it, mime)) }.onFailure { toast(context, tr("Gagal membagikan: %1\$s", reasonOf(it))) }
                }
            }
        }
    }

    /** Terjemahkan yang sedang terpilih. Tulisan tangan dan foto dikirim sebagai gambar bagian itu saja; ketikan cukup teksnya. */
    fun translatePicked(): Action? {
        val page = note?.pageId
        if (page == null || aiOffer == null || aiOffer.translate.isEmpty()) return null
        return Action("language", tr("Terjemahkan")) {
            val area = selectedArea() ?: return@Action
            val typed = picks.objects.flatMap { (_, s) -> s.obj?.let(Tables::words).orEmpty() }.joinToString("\n") { it.body.text.replace(RichText.MARK.toString(), "") }.trim()
            val typedOnly = typed.isNotEmpty() && picks.strokes == 0 && picks.objects.all { it.second.obj?.image == null }
            val holds = engine?.selectionSnapshot()?.holds.takeIf { picked == PickKind.INK }
            saveNow {
                translating = TranslateAsk(typed, if (typedOnly) null else ({ out ->
                    val ink = if (holds != null) HandwritingIndex.visibleInk(store, page, holds) else emptyList()
                    if (ink.isNotEmpty()) PagePreview.ink(ink, out) else PagePreview.area(store, page, area, out)
                }), area)
            }
        }
    }
    /** Terjemahan [text] sebagai teks ketikan di dekat [area], di tempat yang belum terisi. */
    fun placeTranslation(text: String, area: FloatArray) {
        val mm = if (pxPerMm == null) return else mmHere()
        val px = ((area[3] - area[1]) / text.lines().size * 0.6f).coerceIn(3.4f * mm, 6f * mm)
        val edge = 6f * mm
        val page = floatArrayOf(edge, edge, doc.width - edge, doc.height - edge)
        // Di kanan hanya kalau barisnya tidak menjadi terlalu pendek.
        val beside = page[2] - area[2] - edge
        val room = if (openBoard) 120f * mm else if (beside >= 55f * mm) beside else page[2] - area[0].coerceIn(page[0], doc.width * 0.5f)
        val box = TextArt.fit(TextSpec(RichText.plain(text), px, noteInk(), wrap = px, room = room))
        val taken = doc.layers.filter { it.visible && it.type.listed }.flatMap { l -> engine?.inkOf(l.id).orEmpty().filter { !it.erase }.mapNotNull { it.box } }
        val at = FreeSpot.near(area, box.width, box.height, taken, page, 3f * mm)
        addThings(listOf(box), tr("Teks"), at)
        // Di papan yang luas tempat kosongnya bisa di luar layar.
        val e = engine ?: return; val seen = e.visiblePage() ?: return
        if (at[0] < seen[0] || at[1] < seen[1] || at[0] + box.width > seen[2] || at[1] + box.height > seen[3])
            e.focusDoc(at[0] - 15 * mm, at[1] - 25 * mm, at[0] + box.width + 15 * mm, at[1] + box.height + 25 * mm)
    }
    /** Ambil teks cetak dari foto yang dipilih, atau dari bagian halaman yang dilingkari. */
    fun readPicked(): Action? {
        val s = note ?: return null
        val photo = picks.objects.singleOrNull()?.second?.takeIf { it.obj?.image != null }
        return Action("picktext", tr("Ambil teks"), icon = "scan") {
            val area = selectedArea() ?: return@Action
            if (photo != null) pickText = PickText(area) { PictureText.inside(store, photo, it) }
            else saveNow { pickText = PickText(area) { PictureText.inside(store, s.pageId, s.notebook.paper, area, it) } }
        }
    }
    /**
     * Teks kiriman aplikasi lain: di tempat kosong di bawah isi halaman ini, sisanya di halaman baru sesudahnya. Halaman PDF,
     * pindaian, dan yang sudah penuh tidak ditimpa.
     */
    fun placeShared(shared: SharedText) {
        val e = engine ?: return; val s = note ?: return; val mm = pxPerMm ?: return
        if (readOnly) return
        reading = false
        endTyping()
        val size = textPoints * pxPerPt
        val body = shared.body()
        fun box(part: RichText, room: Float, ink: Int) = TextArt.fit(TextSpec(part, size, ink, textFont, wrap = size, room = room))
        fun rows(room: Float) = { part: RichText -> TextArt.layout(TextSpec(part, size, 0, textFont, wrap = room)).let { l -> (0 until l.lineCount).map { TextPour.Row(l.getLineEnd(it), l.getLineBottom(it).toFloat()) } } }
        if (openBoard) {
            val room = 120f * mm
            scope.launch {
                val things = withContext(Dispatchers.Default) { TextPour.split(body, { Float.MAX_VALUE }, rows(room)).map { box(it, room, textInk) } }
                if (e.openPage != s.pageId) return@launch
                val one = things.singleOrNull()
                val used = doc.layers.filter { it.visible && it.type.listed }.flatMap { l -> e.inkOf(l.id).filter { !it.erase }.mapNotNull { it.box } }
                if (one == null || used.isEmpty()) { addThings(things, tr("Teks"), one?.let { e.placeFor(it.width, it.height).copyOf(2) }); return@launch }
                // Di bawah semua isi papannya, lalu didekati: di tengah layar bisa menumpuk isinya atau terlalu kecil untuk dibaca.
                val all = floatArrayOf(used.minOf { it[0] }, used.minOf { it[1] }, used.maxOf { it[2] }, used.maxOf { it[3] })
                val gap = 8f * mm; val w = one.width; val h = one.height
                val c = PlanSpot.of(w, h, all[0] + w / 2, all[3] + gap + h / 2, all, gap, doc.width.toFloat(), doc.height.toFloat())
                addThings(things, tr("Teks"), floatArrayOf(c[0] - w / 2, c[1] - h / 2))
                e.focusDoc(c[0] - w / 2 - 20 * mm, c[1] - h / 2 - 30 * mm, c[0] + w / 2 + 20 * mm, c[1] + h / 2 + 30 * mm)
            }
            return
        }
        val edge = 14f * mm; val gap = 5f * mm
        val low = doc.layers.filter { it.visible && it.type.listed }.flatMap { l -> e.inkOf(l.id).filter { !it.erase }.mapNotNull { it.box } }.maxOfOrNull { it[3] }
        val top = low?.let { maxOf(edge, it + gap) } ?: edge
        val here = doc.height - edge - top
        val room = doc.width - edge * 2
        val fresh = s.paper; val ink = fresh.color.ink
        scope.launch {
            val printed = withContext(Dispatchers.IO) { Flatten.printed(store, s.pageId, s.notebook.paper) }
            val newRoom = fresh.widthPx - edge * 2; val newTall = fresh.heightPx - edge * 2
            val (first, rest) = withContext(Dispatchers.Default) {
                // Sisa tempat yang sempit tidak dipakai untuk potongan kecil; teksnya mulai di halaman baru.
                val whole = TextArt.fit(TextSpec(body.takeIf { it.length <= RichText.MAX_LENGTH } ?: RichText.plain(" "), size, 0, textFont, wrap = size, room = room))
                val fits = body.length <= RichText.MAX_LENGTH && whole.height <= here
                val use = !printed && (fits || here > doc.height * 0.4f)
                val parts = TextPour.split(body, { i -> if (i == 0) (if (use) here else 0f) else newTall }, rows(if (use) minOf(room, newRoom) else newRoom))
                parts.first().takeIf { it.length > 0 } to parts.drop(1)
            }
            if (e.openPage != s.pageId) return@launch
            if (first != null) addThings(listOf(box(first, minOf(room, newRoom), textInk)), tr("Teks"), floatArrayOf(edge, top))
            if (rest.isEmpty()) return@launch
            changeNotebook { nb ->
                var book = nb; val made = ArrayList<String>()
                val color = textColor.takeIf { it != QuickPen.PAPER_INK } ?: ink
                for (part in rest) {
                    val (next, page) = s.notebooks.insertPage(book, book.pages.indexOf(made.lastOrNull() ?: s.pageId), fresh)
                    book = next; made += page
                    val o = box(part, newRoom, color)
                    store.fill(page, mapOf(ObjectLayer.BACK.label to listOf(VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(edge, edge, o.width, o.height)), BoardFill.seed(), obj = o))))
                    Flatten.thumb(store, page)
                }
                if (flow != PageFlow.SINGLE) glideTarget = made.first()
                book to made.first().takeIf { flow == PageFlow.SINGLE }
            }
            toast(context, if (first == null) tr("Teksnya ada di halaman baru sesudahnya") else tr("Sisanya ada di halaman baru sesudahnya"))
        }
    }
    val sharedIn by rememberUpdatedState<(SharedText) -> Unit> { placeShared(it) }
    LaunchedEffect(note?.request, loadedPage) {
        val r = note?.request as? NoteRequest.Text ?: return@LaunchedEffect
        if (loadedPage == null || loadedPage != latestNote?.pageId || r.bookId != latestNote?.notebook?.id) return@LaunchedEffect
        latestNote?.onRequestDone?.invoke()
        sharedIn(r.text)
    }
    /** Tindakan untuk teks dokumen yang dipilih. */
    fun docTextActions(p: DocPick) = object : DocTextActions {
        private fun marks(vararg names: String) = doc.layers.filter { it.name in names && it.type == LayerType.VECTOR && it.visible }
            .associate { l -> l.id to DocMarks.under(engine?.inkOf(l.id).orEmpty(), p.boxes) }.filterValues { it.isNotEmpty() }
        override fun copy() { copyPlain(context, p.chosen); p.clear() }
        override val translate: (() -> Unit)? = if (aiOffer?.translate.isNullOrEmpty()) null else ({
            val b = p.boxes
            if (b.isNotEmpty()) translating = TranslateAsk(p.chosen, null, floatArrayOf(b.minOf { it[0] }, b.minOf { it[1] }, b.maxOf { it[2] }, b.maxOf { it[3] }))
            p.clear()
        })
        override fun highlight(color: Int) {
            val e = engine ?: return
            // Stabilo lama di teks yang sama diganti warnanya, bukan ditumpuk.
            val old = marks(NotebookStore.HIGHLIGHT_LAYER)
            if (old.isNotEmpty()) e.replaceInk(old.mapValues { (_, list) -> list.associateWith { emptyList() } })
            if (!e.markBoxes(p.boxes, BrushPresets.highlighter.copy(color = color), NotebookStore.HIGHLIGHT_LAYER, standing = p.turn % 180 != 0)) toast(context, tr("Layer Stabilo sedang disembunyikan"))
            p.clear()
        }
        override fun line(across: Boolean) {
            val s = note ?: return
            val pen = BrushPresets.noteFineliner.copy(color = noteInk(), opacity = 1f)
            engine?.addLines(NotebookStore.INK_LAYER, DocMarks.lines(p.boxes, across, s.pxPerMm, p.turn).map { l -> pen.copy(size = l[4]) to l.copyOf(4) })
            p.clear()
        }
        override val unmark: (() -> Unit)? = marks(NotebookStore.HIGHLIGHT_LAYER, NotebookStore.INK_LAYER).takeIf { it.isNotEmpty() }?.let { found ->
            { engine?.replaceInk(found.mapValues { (_, list) -> list.associateWith { emptyList() } }); p.clear() }
        }
        override fun card() {
            val b = p.boxes.takeIf { it.isNotEmpty() } ?: return
            val s = note ?: return
            // Kotak teks sudah setinggi barisnya; lebih longgar dari ini, huruf di sebelahnya ikut terpotong ke dalam kartu.
            val pad = 0.3f * s.pxPerMm
            val side = CardSide(s.pageId, b.minOf { it[0] } - pad, b.minOf { it[1] }, b.maxOf { it[2] } + pad, b.maxOf { it[3] })
            p.clear()
            startMarking(Marking.Card()); marking = Marking.Card(front = side)
        }
    }

    // ================================================================ pilihan alat
    val activePalette = (palettes.firstOrNull { it.id == activePaletteId } ?: BuiltInPalettes.byId(activePaletteId))?.takeIf { it.colors.isNotEmpty() }
    val paletteColors = activePalette?.colors.orEmpty()
    val isHighlighter = brush.id == BrushPresets.highlighter.id
    /** Pena catatan: tebal dan warna dipilih dari bar, dalam milimeter. */
    val quickPen = writing && tool == Tool.BRUSH && QuickPen.isQuick(brush.id)
    /** Kuas lukis: ukuran dan kekuatannya diatur dengan geseran. */
    val sliders = drawing && (tool == Tool.BRUSH || tool == Tool.ERASER || tool == Tool.SMUDGE || tool == Tool.BLUR || tool == Tool.SHAPE)
    /** Halaman bertinta vektor: penghapus bisa menghapus goresan utuh. Tinta lama (piksel) selalu terhapus sebagian. */
    val wholeStrokes = doc.layers.any { it.type == LayerType.VECTOR && it.name in eraseTarget.layers }
    /** Yang melayang harus dipasang dulu; di catatan yang terpilih langsung mengikuti pen dan tidak perlu dipasang. */
    val adjusting = doc.placingImage || (doc.transforming && picked == null)
    val selecting = tool == Tool.SELECT && !adjusting && (if (writing || thingMode) picked != null else doc.selectionActive)
    val barsHidden = reading || focusMode
    val paperColor = sheetColor?.argb ?: 0xFFFFFFFF.toInt()
    fun currentFavorite() = FavPen(brush.id, widthsOf(brush.id).current, if (!isHighlighter && color == paperInk) QuickPen.PAPER_INK else color)
    val hint = when (tool) {
        Tool.SELECT -> if (pickingText && docPick != null) tr("Tarik di atas teks dokumen untuk memilihnya") else when (toolOptions.selectShape) {
            SelectShape.LASSO -> if (writing) tr("Lingkari tulisan, atau ketuk gambar dan bentuk") else tr("Lingkari area yang mau dipilih")
            SelectShape.WAND -> tr("Ketuk warna yang mau dipilih")
            SelectShape.BRUSH -> tr("Sapukan kuas di area yang mau dipilih")
            else -> tr("Tarik kotak di sekeliling area yang mau dipilih")
        }
        Tool.EYEDROPPER -> tr("Ketuk warna yang mau diambil")
        Tool.FILL -> tr("Ketuk area yang mau diwarnai")
        Tool.GRADIENT -> tr("Tarik garis untuk arah gradien")
        Tool.TRANSFORM -> tr("Ketuk gambar yang mau dipindah")
        Tool.LIQUIFY -> tr("Geser di atas gambar untuk mendorong bentuknya")
        Tool.VECTOR_EDIT -> tr("Ketuk goresan yang mau diubah")
        else -> ""
    }
    /** Tindakan untuk yang sedang dipilih; menggantikan pilihan alat begitu ada seleksi. */
    fun selectionItems(): List<Action> {
        val copy = Action("copy", tr("Salin")) { copySelection(cut = false) }
        val cut = Action("cut", tr("Potong")) { copySelection(cut = true) }
        val delete = Action("delete", tr("Hapus"), tint = Danger) { selectionActions.clearInside() }
        val done = Action("done", tr("Selesai"), icon = "check") { selectionActions.deselect() }
        if (!writing && !thingMode) return listOf(
            Action("transform", tr("Pindah")) { useTool(Tool.TRANSFORM); engine?.beginTransform() }, copy, cut,
            Action("fill", tr("Isi")) { selectionActions.fillInside() }, delete, Action("export", tr("Ekspor")) { openExport(onlyArea = true) }, Action("close", tr("Batal")) { selectionActions.deselect() },
        )
        val twin = Action("duplicate", tr("Duplikat")) { engine?.duplicateSelected(pxPerMm) }
        val turn = Action("turn", tr("Rotasi"), icon = "rotate", menu = { close ->
            IconMenuItems(listOf(
                ShelfOption("rotate", tr("Putar 90°"), stay = true) { engine?.turnPicked(90f) },
                ShelfOption("flip", tr("Cerminkan kiri-kanan")) { engine?.flipPicked(horizontal = true) },
                ShelfOption("swap", tr("Cerminkan atas-bawah")) { engine?.flipPicked(horizontal = false) },
            ), close)
        }) {}
        val onFrame = pickedShapes.singleOrNull()?.frame == true
        val photo = picks.objects.singleOrNull()?.second?.obj?.takeIf { it.image != null }
        val words = picks.objects.isNotEmpty() && picks.objects.all { it.second.obj?.text != null }
        val told = picks.objects.isNotEmpty() && picks.objects.all { it.second.obj?.let(Tables::words).orEmpty().isNotEmpty() }
        val pickedColor = picks.objects.mapNotNull { it.second.obj?.run { shape?.color ?: text?.color } }.distinct().singleOrNull()
        val grouped = picks.objects.map { it.second.obj?.group ?: 0L }.toSet().let { it.size == 1 && it.first() != 0L }
        /** Dari teks ketikan tulisannya sudah diketahui; dari tulisan tangan dibaca dari halaman yang tersimpan. */
        fun remind() {
            val box = selectedArea() ?: return
            val typed = if (told) picks.objects.flatMap { Tables.words(it.second.obj!!) }.joinToString("\n") { it.body.text } else null
            saveNow { desk.draft = RemindDraft(artworkId, box, typed, engine?.selectionSnapshot()) }
        }
        fun marked(m: Marking) { selectedArea()?.let { b -> val outline = FrameMath.corners(b); startMarking(m); markArea(outline) } }
        val remind = if (note != null) Action("remind", tr("Ingatkan"), icon = "bell") { remind() } else null
        val about = listOfNotNull(
            Action("link", tr("Tautan")) { linkArea = selectedArea() },
            Action("tape", tr("Tutup selotip")) { selectedArea()?.let { b -> if (coverArea(b)) { engine?.deselect(); toast(context, tr("Ketuk selotipnya dengan jari untuk membukanya")) } } },
            Action("cards", tr("Jadikan kartu")) { marked(Marking.Card()) },
            if (openBoard && !onFrame && !readOnly) Action("frame", tr("Jadikan bingkai")) { addFrame() } else null,
            if (picked == PickKind.INK && inkIsVector) Action("tidy", toolName("tidy")) { tidy(onlyPicked = true) } else null,
            if (picked == PickKind.INK || picked == PickKind.OBJECT) Action("stickers", tr("Simpan jadi stiker")) { saveAsSticker() } else null,
            Action("export", tr("Ekspor bagian ini")) { openExport(onlyArea = true) },
        )
        // Yang jarang dipakai dikumpulkan supaya tombol utamanya muat tanpa digeser.
        fun others(list: List<Action>) = Action("others", toolName("more"), icon = "dots", menu = { close ->
            IconMenuItems(list.map { a -> ShelfOption(a.icon, a.label) { a.onClick() } }, close)
        }) {}
        return when (picked) {
            PickKind.INK -> listOfNotNull(
                if (inkIsVector) Action("color", tr("Warna"), icon = "palette", menu = { close ->
                    RecolorMenu(recolors, null, { close(); recolorPicked(it) }) { close(); recolorSheet = true }
                }) {} else null,
                if (inkIsVector) Action("thickness", tr("Tebal"), icon = "weight", menu = { ThicknessMenu { engine?.resizeSelectedStrokes(it) } }) {} else null,
                copy, cut, twin, turn, action("totext"), translatePicked(), others(listOfNotNull(remind) + about), delete, done,
            )
            PickKind.OBJECT -> listOfNotNull(
                if (photo != null) Action("trim", tr("Pangkas"), icon = "crop") { trimPhoto() } else null,
                if (onFrame) Action("edit", tr("Nama"), icon = "text") { editPickedText() }
                else if (words && picks.objects.size == 1) Action("edit", tr("Sunting"), icon = "text") { editPickedText() }
                else if (pickedShapes.singleOrNull()?.kind == ShapeKind.TABLE) Action("edit", tr("Isi tabel"), icon = "text") { editPickedText() }
                else if (pickedShapes.singleOrNull()?.kind?.roomy == true) Action("edit", tr("Teks"), icon = "text") { editPickedText() } else null,
                if (onFrame) Action("contents", tr("Pilih isinya"), icon = "select") { engine?.pickInsideFrame() } else null,
                picks.objects.singleOrNull()?.second?.obj?.let(TextArt::addresses)?.takeIf { it.isNotEmpty() }?.let { found ->
                    if (found.size == 1) Action("address", tr("Buka link"), icon = "link") { openAddress(found[0]) }
                    else Action("address", tr("Buka link"), icon = "link", menu = { close ->
                        IconMenuItems(found.take(12).map { url -> ShelfOption("link", url.substringAfter("://").take(48)) { openAddress(url) } }, close)
                    }) {}
                },
                if (picks.objects.size > 1) Action("align", tr("Ratakan"), icon = "align_left", menu = { close ->
                    val many = remember { engine?.alignable() ?: 0 }
                    fun line(icon: String, label: String, how: Align) = ShelfOption(icon, label) { engine?.alignPicked(how) }
                    IconMenuItems(listOfNotNull(
                        if (pickedShapes.any { it.joins }) ShelfOption("diagram", tr("Rapikan diagram"), note = tr("Kotaknya disusun mengikuti garisnya")) { tidyDiagram() } else null,
                        line("align_left", tr("Rata kiri"), Align.LEFT), line("align_center", tr("Rata tengah"), Align.CENTER), line("align_right", tr("Rata kanan"), Align.RIGHT),
                        line("align_top", tr("Rata atas"), Align.TOP), line("align_middle", tr("Sejajar di tengah"), Align.MIDDLE), line("align_bottom", tr("Rata bawah"), Align.BOTTOM),
                        if (many > 2) line("spread_across", tr("Jarak mendatar sama"), Align.ACROSS) else null,
                        if (many > 2) line("spread_down", tr("Jarak tegak sama"), Align.DOWN) else null,
                    ), close)
                }) {} else null,
                if (pickedShapes.isNotEmpty() && pickedShapes.none { it.straight || it.frame }) Action("shape", tr("Bentuk"), menu = { close ->
                    ShapeGrid(shapeNow.kind, { shapeStyling.kind(it); close() }, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), allow = { it != ShapeKind.LINE && it != ShapeKind.ARROW })
                }) {} else null,
                if (pickedShapes.isNotEmpty()) Action("line", tr("Garis"), icon = "weight", menu = {
                    LineControls(shapeNow, shapeStyling.change, Modifier.padding(horizontal = 16.dp, vertical = 6.dp).width(268.dp))
                }) {} else null,
                if (pickedShapes.any { it.joins }) Action("fillin", tr("Isi"), icon = "fill", menu = { close ->
                    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { FillChoices(shapeNow.fill, recolors, { shapeStyling.fill(it); close() }) { close(); shapeSheet = true } }
                }) {} else null,
                if (words || pickedShapes.isNotEmpty()) Action("color", tr("Warna"), icon = "palette", menu = { close ->
                    RecolorMenu(recolors, pickedColor, { close(); recolorPicked(it) }) { close(); recolorSheet = true }
                }) {} else null,
                twin, copy.takeIf { pickedShapes.isEmpty() }, turn.takeIf { pickedShapes.isEmpty() },
                Action("opacity", tr("Kepekatan"), icon = "adjust", menu = {
                    val session = remember { System.nanoTime() }
                    OpacityMenu(picks.objects.firstOrNull()?.second?.obj?.opacity ?: 1f) { v -> engine?.editPicked(session) { s -> s.with(s.obj!!.copy(opacity = v)) } }
                }) {},
                Action("order", tr("Urutan"), icon = "to_front", menu = { close ->
                    IconMenuItems(listOf(
                        ShelfOption("to_front", tr("Paling depan"), note = tr("Menutupi tulisan")) { engine?.orderPicked(Stacking.TOP) },
                        ShelfOption("up", tr("Maju selangkah"), stay = true) { engine?.orderPicked(Stacking.UP) },
                        ShelfOption("down", tr("Mundur selangkah"), stay = true) { engine?.orderPicked(Stacking.DOWN) },
                        ShelfOption("to_back", tr("Paling belakang"), note = tr("Di bawah tulisan")) { engine?.orderPicked(Stacking.BOTTOM) },
                    ), close)
                }) {},
                others(listOfNotNull(
                    if (photo != null) readPicked() else null,
                    if (words || photo != null) translatePicked() else null,
                    copy.takeIf { pickedShapes.isNotEmpty() }, cut,
                    if (picks.objects.size == 1 && pickedShapes.singleOrNull()?.joins == true && pickedShapes[0].kind != ShapeKind.TABLE) Action("diagram", tr("Rapikan diagram")) { tidyDiagram() } else null,
                    if (pickedShapes.isNotEmpty()) Action("rotate", tr("Putar 90°")) { engine?.turnPicked(90f) } else null,
                    if (pickedShapes.isNotEmpty()) Action("flip", tr("Cerminkan kiri-kanan")) { engine?.flipPicked(horizontal = true) } else null,
                    if (photo != null) Action("swap", tr("Ganti foto"), icon = "image") { pickImage(PickTarget.SWAP) } else null,
                    if (picks.objects.size > 1 && !grouped) Action("group", tr("Kelompokkan")) { engine?.groupPicked(true); toast(context, tr("Sekarang terpilih dan bergerak bersama")) } else null,
                    if (grouped) Action("ungroup", tr("Lepas kelompok"), icon = "group") { engine?.groupPicked(false) } else null,
                    Action("lock", tr("Kunci")) { engine?.lockPicked(true) },
                ) + listOfNotNull(remind) + about), delete, done,
            )
            PickKind.LOCKED -> listOf(Action("lock", tr("Buka kunci")) { engine?.lockPicked(false) }, done)
            else -> listOfNotNull(action("paste"), readPicked(), translatePicked(), remind) + about + done
        }
    }
    /** Berderet di satu baris: di sebelah bar alat (tablet) atau di atasnya (HP). */
    val optionsRow: @Composable () -> Unit = {
        val brushOpen = panel == Panel.BRUSH
        val palette = { togglePanel(Panel.COLOR) }
        when {
            selecting -> SelectionOptions(selectionItems())
            quickPen -> {
                val w = widthsOf(brush.id)
                val colors = QuickPen.colors(brush.id, paperInk, paletteColors, quickInks, quickHighlights)
                OptionTitle(brush.name, brushOpen) { togglePanel(Panel.BRUSH) }
                Box {
                    val now = currentFavorite()
                    IconAction(if (now in favPens) "star_fill" else "star", tr("Pena favorit"), selected = favOpen) { favOpen = true }
                    FavoriteMenu(
                        favOpen, favPens, paperInk, paperColor, { styled(it) }, canSave = now !in favPens && favPens.size < 8, onDismiss = { favOpen = false },
                        onPick = { favOpen = false; useFavorite(it) }, onRemove = { f -> favPens = favPens - f; settings.favPens = favPens },
                        onSave = { favPens = favPens + now; settings.favPens = favPens; favOpen = false; toast(context, tr("Disimpan ke pena favorit")) },
                    )
                }
                if (isHighlighter) IconAction("straight", tr("Selalu lurus"), selected = straightMarker) { straightMarker = !straightMarker; settings.straightMarker = straightMarker }
                ToolDivider(false)
                PenOptions(
                    w, color, colors,
                    // Ketuk lagi tebal yang sedang dipakai untuk mengubah angkanya.
                    onSlot = { i -> if (i == w.slot) togglePanel(Panel.BRUSH) else saveWidths(brush.id, w.use(i)) }, onColor = { color = it },
                    onReplace = if (paletteColors.isEmpty() || isHighlighter) ({ i -> replacing = colors[i] }) else null, onPalette = palette, paletteOpen = panel == Panel.COLOR,
                )
            }
            writing && tool == Tool.ERASER -> {
                val w = widthsOf(QuickPen.ERASER)
                OptionTitle(toolName("eraser"), brushOpen) { togglePanel(Panel.BRUSH) }
                ToolDivider(false)
                EraserOptions(w, eraseTarget, erasePartial, wholeStrokes, { i -> if (i == w.slot) togglePanel(Panel.BRUSH) else saveWidths(QuickPen.ERASER, w.use(i)) }, { eraseTarget = it }, { erasePartial = it })
            }
            tool == Tool.SHAPE && writing -> ShapeOptions(shapeNow, recolors, shapeStyling, pickedShapes.isNotEmpty(), if (pickedShapes.singleOrNull()?.kind?.let { it.roomy || it == ShapeKind.TABLE } == true) ({ editPickedText() }) else null, { engine?.duplicateSelected(pxPerMm) }) { selectionActions.clearInside() }
            tool == Tool.SHAPE -> {
                BrushShapes(toolOptions.shape) { toolOptions = toolOptions.copy(shape = it) }
                ToolDivider(false)
                ColorDot(color, false, size = 26.dp, footprint = 40.dp, onClick = palette)
            }
            tool == Tool.SELECT && marking != null -> {
                listOf(SelectShape.LASSO, SelectShape.RECT).forEach { s -> MiniChoice(s.label, s == toolOptions.selectShape) { toolOptions = toolOptions.copy(selectShape = s) } }
                if (marking is Marking.Cover) { ToolDivider(false); TapeColors(tapeColor) { tapeColor = it } }
            }
            tool == Tool.SELECT -> SelectOptions(toolOptions.selectShape, drawing, hint, if (docPick != null) pickingText else null, { pickingText = true }) { pickingText = false; toolOptions = toolOptions.copy(selectShape = it) }
            tool == Tool.TEXT -> {
                val t = typing
                val points = if (t == null) textPoints else (t.size * t.scale / ptHere() * 10).roundToInt() / 10f
                TextOptions(
                    t, t?.font ?: textFont, points, t?.color ?: textInk,
                    (listOf(paperInk) + quickInks.map { if (it == QuickPen.PAPER_INK) paperInk else it } + recent).distinct().take(12),
                    onFont = { showFonts = true },
                    onPoints = { p -> textPoints = p; settings.textSize = p; t?.size(p * ptHere() / t.scale) },
                    onColor = { useTextColor(it) }, onPalette = palette, onDone = if (expanded && !focusMode) ({ endTyping() }) else null,
                )
            }
            tool == Tool.LASER -> LaserOptions(laserColor) { laserColor = it; settings.laserColor = it }
            toolOff -> OptionHint(tr("Tidak ada alat yang aktif. Geser untuk membaca, ketuk alat untuk menulis."))
            tool == Tool.HAND -> HandOptions(zoomLocked, { engine?.fitToView() }, { engine?.fitWidth() }, { engine?.actualSize() }) { zoomLocked = it }
            tool == Tool.BRUSH -> {
                OptionTitle(brush.name, brushOpen) { togglePanel(Panel.BRUSH) }
                ToolDivider(false)
                PaintOptions(color, paletteColors.ifEmpty { recent.take(5) + (QuickPen.INKS - QuickPen.PAPER_INK - recent.toSet()) }.take(7), { color = it }, palette, panel == Panel.COLOR)
            }
            tool == Tool.ERASER -> {
                OptionTitle(toolName("eraser"), brushOpen) { togglePanel(Panel.BRUSH) }
                ToolDivider(false)
                BrushPresets.erasers.forEach { p -> MiniChoice(p.name, eraser.id == p.id) { eraser = presetWithSaved(p) } }
            }
            else -> {
                val p = panelOf(tool)
                val name = when (tool) { Tool.SMUDGE -> "smudge"; Tool.BLUR -> "blur"; Tool.FILL -> "fill"; Tool.GRADIENT -> "gradient"; Tool.LIQUIFY -> "liquify"; Tool.VECTOR_EDIT -> "vector"; else -> null }
                if (p != null && name != null) OptionTitle(toolName(name), panel == p) { togglePanel(p) }
                if (hint.isNotEmpty()) OptionHint(hint)
            }
        }
    }

    // Selama gambar dipasang atau isi layer diubah bentuknya: pengaturnya menggantikan pilihan alat.
    val adjustRow: @Composable () -> Unit = {
        val buttons: @Composable () -> Unit = {
            if (doc.placingImage) ApplyButtons(tr("Pasang"), { engine?.cancelPlace() }) { placeNow() }
            else if (tool == Tool.LIQUIFY) ApplyButtons(tr("Terapkan"), { engine?.cancelTransform() }) { engine?.commitTransform() }
            else ApplyButtons(tr("Terapkan"), { engine?.cancelTransform(); useTool(Tool.BRUSH) }) { engine?.commitTransform(); useTool(Tool.BRUSH) }
        }
        // Di HP barisnya bisa digulir; tombol yang harus selalu terlihat ada di depan.
        if (!expanded) { buttons(); ToolDivider(false) }
        when {
            doc.placingImage -> PlaceOptions(placeOpacity) { placeOpacity = it; engine?.setPlaceOpacity(it) }
            tool == Tool.LIQUIFY -> OptionTitle(toolName("liquify"), panel == Panel.LIQUIFY) { togglePanel(Panel.LIQUIFY) }
            else -> {
                var distort by remember { mutableStateOf(engine?.transformDistort == true) }
                TransformOptions(distort, { distort = it; engine?.transformDistort = it }, { engine?.flipTransform(it) }) { engine?.rotateTransform(90f) }
            }
        }
        if (expanded) { ToolDivider(false); buttons() }
    }

    // ================================================================ isi panel
    fun panelTitle(p: Panel): String = when (p) {
        Panel.MORE -> toolName("more")
        Panel.BRUSH -> when {
            tool == Tool.ERASER -> toolName("eraser")
            tool == Tool.SMUDGE -> toolName("smudge")
            tool == Tool.BLUR -> toolName("blur")
            !quickPen -> toolName("brush")
            isHighlighter -> toolName("highlighter")
            BrushPresets.pencilTypes.any { it.id == brush.id } -> toolName("pencil")
            else -> toolName("pen")
        }
        Panel.SELECT -> toolName("select")
        Panel.FILL -> toolName("fill")
        Panel.GRADIENT -> toolName("gradient")
        Panel.SHAPE -> toolName("shape")
        Panel.LIQUIFY -> toolName("liquify")
        Panel.VECTOR -> toolName("vector")
        Panel.COLOR -> toolName("color")
        Panel.LAYERS -> toolName("layers")
        Panel.GUIDES -> toolName("guides")
        Panel.ADJUST -> toolName("adjust")
        Panel.RECORD -> tr("Rekaman suara")
        Panel.COMMENTS -> toolName("comments")
        Panel.INSERT -> toolName("insert")
        Panel.WORKSPACE -> toolName("workspace")
        Panel.FLOW -> toolName("flow")
        Panel.CARDS -> tr("Kartu hafalan")
        Panel.TAPE -> toolName("tape")
        Panel.STICKERS -> toolName("stickers")
        Panel.STICKY -> toolName("sticky")
        Panel.FRAMES -> tr("Bingkai")
        Panel.SEARCH -> tr("Cari di buku ini")
    }
    fun closing(run: () -> Unit): () -> Unit = { panel = null; run() }
    val docItem = MenuItem("pdf", tr("PDF, Word, atau PowerPoint"), tr("Sebagai halaman, atau gambar di papan tulis"), closing { insertPdf.launch(DocImport.MIME) })
    fun insertItems(): List<Pair<String?, List<MenuItem>>> = listOf(
        tr("Gambar") to listOfNotNull(
            MenuItem("image", tr("Foto dari galeri"), tr("Satu atau beberapa sekaligus"), closing { multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }),
            docItem.takeIf { openBoard && note != null },
            MenuItem("crop", tr("Foto, potong dulu"), onClick = closing { pickImage(PickTarget.CROP) }),
            MenuItem("play", tr("Stiker GIF"), tr("Bergerak di halaman. Bisa juga dari tombol GIF di papan ketik saat mengetik teks"), closing {
                multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.SingleMimeType("image/gif")))
            }).takeIf { noteMode },
            MenuItem("camera", tr("Ambil foto"), onClick = closing { val uri = Exporter.cameraUri(context); cameraUri = uri; camera.launch(uri) }),
            MenuItem("paste", tr("Tempel dari clipboard"), tr("Gambar, teks, atau link yang disalin"), closing { pasteClipboard() }),
        ),
        tr("Tulisan dan hiasan") to listOfNotNull(
            if (InkClipboard.clip == null) null else MenuItem("paste", tr("Tulisan yang disalin"), onClick = closing { pasteInk() }),
            MenuItem("text", tr("Teks ketikan"), tr("Ketuk halaman, lalu mengetik di sana"), onClick = closing { useTool(Tool.TEXT) }),
            MenuItem("table", tr("Tabel"), tr("Selnya bisa diketik atau ditulisi pena"), closing { tableSheet = true }),
            MenuItem("sticky", tr("Kertas tempel"), tr("Catatan kecil berwarna yang bisa digeser"), { panel = Panel.STICKY }),
            MenuItem("stickers", tr("Stiker"), onClick = { panel = Panel.STICKERS }),
            if (fields.isEmpty()) null else MenuItem("form", tr("Isi formulir"), tr("Kolom di PDF ini bisa langsung diketik"), closing { startForm() }),
            if (!noteMode) null else MenuItem("sign", tr("Tanda tangan"), tr("Tulis sekali, lalu tinggal tempel"), closing { signing = true to null }),
            if (note == null) null else MenuItem("tape", tr("Selotip"), tr("Menutup jawaban; ketuk untuk membukanya")) { panel = Panel.TAPE },
        ),
        tr("Diagram") to (if (!noteMode) emptyList() else listOfNotNull(
            MenuItem("whiteboard", tr("Template papan"), tr("Peta pikiran, papan tugas, garis waktu, dan lainnya"), closing { planSheet = true }).takeIf { openBoard },
            MenuItem("frame", tr("Bingkai"), tr("Beri nama satu bagian papan, lalu tampilkan atau ekspor sendiri"), { panel = Panel.FRAMES }).takeIf { openBoard },
            MenuItem("sparkle", tr("Diagram dari AI"), tr("Tulis yang kamu butuhkan, AI menyusun kotak dan panahnya"), closing { saveNow { diagramSheet = true } }).takeIf { aiOffer?.diagram == true },
        )),
        tr("Halaman") to (if (note == null) emptyList() else listOfNotNull(
            docItem.takeIf { !openBoard },
            MenuItem("scan", tr("Pindai kertas"), tr("Foto dirapikan menjadi halaman"), closing { scanDocument() }),
        )),
        tr("Di atas kanvas") to listOf(MenuItem("reference", tr("Gambar referensi"), tr("Melayang di layar, tidak ikut tersimpan"), closing { pickImage(PickTarget.REFERENCE) })),
        // Di papan tulis inilah yang paling dicari.
    ).let { all -> if (openBoard) all.sortedBy { if (it.first == tr("Diagram")) 0 else 1 } else all }
    val modes = when { readOnly -> listOf(WorkMode.READ, WorkMode.FOCUS); noteMode -> WorkMode.entries; else -> listOf(WorkMode.DRAW, WorkMode.READ, WorkMode.FOCUS) }
    val panelContent: @Composable (Panel, List<Pair<String, List<Action>>>) -> Unit = { p, more ->
        when (p) {
            Panel.MORE -> MorePanel(more.map { (name, list) -> name to list.map { a -> Action(a.id, a.label, a.enabled, a.selected, a.colorDot, a.tint, a.ink, icon = a.icon, open = a.open) { panel = null; a.onClick() } } },
                head = if (expanded) null else ({ ModeCards(mode, modes) { switchMode(it) } }))
            Panel.BRUSH -> if (quickPen) PenPanel(
                types = when { isHighlighter -> listOf(BrushPresets.highlighter); BrushPresets.pencilTypes.any { it.id == brush.id } -> BrushPresets.pencilTypes; else -> BrushPresets.penTypes },
                current = brush, widths = widthsOf(brush.id), color = color, paper = paperColor, styled = { styled(it) },
                onPick = { useNotePen(it) }, onSlot = { saveWidths(brush.id, widthsOf(brush.id).use(it)) }, onMm = { saveWidths(brush.id, widthsOf(brush.id).set(it)) },
                onPressure = { v -> tweakPen { it.copy(pressure = v) } }, onOpacity = { v -> tweakPen { it.copy(opacity = v) } }, onReset = { tweakPen { PenTweak() } },
                smoothing = prefs.smoothing, onSmoothing = { v -> setup.edit { it.copy(smoothing = v) } }, pressureOff = setup.profile.fixed,
            ) else if (writing && tool == Tool.ERASER) EraserPanel(
                widths = widthsOf(QuickPen.ERASER), target = eraseTarget, partial = erasePartial, wholeStrokes = wholeStrokes, once = prefs.eraseOnce, scribble = prefs.scribbleErase,
                onSlot = { saveWidths(QuickPen.ERASER, widthsOf(QuickPen.ERASER).use(it)) }, onMm = { saveWidths(QuickPen.ERASER, widthsOf(QuickPen.ERASER).set(it)) },
                onTarget = { eraseTarget = it }, onPartial = { erasePartial = it }, onOnce = { v -> setup.edit { it.copy(eraseOnce = v) } }, onScribble = { v -> setup.edit { it.copy(scribbleErase = v) } },
                onClear = { what ->
                    engine?.clearWriting(what.layers)
                    panel = null
                    toast(context, tr("Halaman dibersihkan. Ketuk Urungkan untuk mengembalikan."))
                },
            ) else BrushPanel(
                current = activeBrush,
                presets = when (tool) { Tool.ERASER -> BrushPresets.erasers; Tool.SMUDGE -> listOf(BrushPresets.smudge); Tool.BLUR -> listOf(BrushPresets.blur); else -> BrushPresets.all + customBrushes },
                tips = tips, color = color, paper = paperColor, onChange = setActiveBrush,
                onPick = { preset ->
                    val b = presetWithSaved(preset)
                    when (tool) {
                        Tool.ERASER -> eraser = b
                        Tool.SMUDGE -> smudge = b
                        Tool.BLUR -> blurBrush = b
                        else -> { brush = b.copy(color = color); settings.lastBrushId = preset.id }
                    }
                },
                onSavePreset = { b ->
                    customBrushes = customBrushes + b.copy(color = 0xFF000000.toInt())
                    settings.customBrushes = customBrushes
                    if (tool == Tool.BRUSH) { brush = b.copy(color = color); settings.lastBrushId = b.id }
                    toast(context, tr("Kuas \"%1\$s\" disimpan", b.name))
                },
                onDeletePreset = { b ->
                    customBrushes = customBrushes.filter { it.id != b.id }
                    settings.customBrushes = customBrushes
                    brush = presetWithSaved(BrushPresets.all.first()).copy(color = color)
                },
                onImportTip = { pickImage(PickTarget.TIP) },
            )
            Panel.COLOR -> if (tool == Tool.TEXT) ColorPanel(
                color = typing?.color ?: textInk, recent = recent, palettes = palettes, activePaletteId = activePaletteId, opacity = null,
                onColor = { useTextColor(it) }, onOpacity = {},
                onEyedropper = { endTyping(); pipetText = true; useTool(Tool.EYEDROPPER); if (!expanded) panel = null },
                onPalettes = { palettes = it; settings.palettes = it },
                onActivePalette = { activePaletteId = it; settings.activePaletteId = it },
                onPaletteFromImage = { pickImage(PickTarget.PALETTE) },
                onImportPalette = { paletteFile.launch(arrayOf("*/*")) },
                onExportPalette = { exportPalette(it) },
            ) else ColorPanel(
                color = color, recent = recent, palettes = palettes, activePaletteId = activePaletteId,
                opacity = when { quickPen -> brush.opacity; drawing && tool == Tool.BRUSH -> brush.flow; else -> null },
                onColor = { color = it; if (tool == Tool.EYEDROPPER) tool = Tool.BRUSH },
                onOpacity = { v -> if (quickPen) tweakPen { it.copy(opacity = v) } else brush = brush.copy(flow = v) },
                onEyedropper = { useTool(Tool.EYEDROPPER); if (!expanded) panel = null },
                onPalettes = { palettes = it; settings.palettes = it },
                onActivePalette = { activePaletteId = it; settings.activePaletteId = it },
                onPaletteFromImage = { pickImage(PickTarget.PALETTE) },
                onImportPalette = { paletteFile.launch(arrayOf("*/*")) },
                onExportPalette = { exportPalette(it) },
            )
            Panel.LAYERS -> LayerPanel(doc, layerActions, if (note != null) NOTE_LAYERS + ObjectLayer.names else emptySet())
            Panel.SELECT -> SelectPanel(toolOptions, { toolOptions = it }, selectionActions, simple = writing)
            Panel.FILL -> FillPanel(toolOptions) { toolOptions = it }
            Panel.GRADIENT -> GradientPanel(toolOptions) { toolOptions = it }
            Panel.SHAPE -> if (writing) NoteShapePanel(shapeNow, recolors, shapeStyling) else ShapePanel(toolOptions) { toolOptions = it }
            Panel.LIQUIFY -> LiquifyPanel(toolOptions, { toolOptions = it }, doc.transforming, onApply = { engine?.commitTransform() }, onCancel = { engine?.cancelTransform() })
            Panel.VECTOR -> VectorPanel(toolOptions) { toolOptions = it }
            Panel.GUIDES -> GuidesPanel(guides, { guides = it }, onFlipView = { engine?.flipView() }, onFit = { engine?.fitToView() }, onActual = { engine?.actualSize() })
            Panel.ADJUST -> FilterPanel(
                onUpdate = { type, params -> engine?.updateFilter(type, params) },
                onApply = { engine?.commitFilter(); panel = null }, onCancel = { engine?.cancelFilter(); panel = null },
            )
            Panel.INSERT -> MenuPanel(insertItems())
            Panel.CARDS -> if (note != null) CardsPanel(store, Flashcards.valid(cards, note.notebook.pages), note.pageId, note.notebook.pages, pageRefresh, canMake = !readOnly, object : CardActions {
                override fun circle() = startMarking(Marking.Card())
                override fun save(c: Flashcard) = when {
                    cards.any { it.id == c.id } -> saveCards(cards.map { if (it.id == c.id) c else it })
                    cards.size >= Flashcards.MAX_PER_NOTEBOOK -> toast(context, tr("Kartu di buku ini sudah terlalu banyak"))
                    else -> saveCards(cards + c)
                }
                override val ai: (() -> Unit)? = if (aiOffer == null) null else ({ saveNow { aiTask = AiTask.CARDS } })
                override fun study(cards: List<Flashcard>) { if (cards.isNotEmpty()) saveNow { reviewQueue = cards } }
                override fun show(side: CardSide) = showSide(side)
                override fun delete(c: Flashcard) = saveCards(cards.filterNot { it.id == c.id })
            })
            Panel.TAPE -> if (note != null) {
                val here = Tapes.on(tapes, note.pageId)
                TapePanel(
                    tapeColor, { tapeColor = it }, here.size, here.count { it.id in revealedTapes }, canCover = !readOnly, onCover = { startMarking(Marking.Cover()) },
                    onOpenAll = { revealedTapes = revealedTapes + here.map { it.id } }, onCloseAll = { revealedTapes = revealedTapes - here.map { it.id }.toSet() },
                    onDeleteOpen = {
                        val gone = here.filter { it.id in revealedTapes }.map { it.id }.toSet()
                        saveTapes(tapes.filterNot { it.id in gone })
                        revealedTapes = revealedTapes - gone
                    },
                )
            }
            Panel.FRAMES -> engine?.let { e -> FramePanel(e, doc.revision, readOnly, picked == PickKind.INK || picked == PickKind.OBJECT, frameActions) }
            Panel.STICKY -> StickyPanel(settings.stickyColor, { panel = null; addSticky(it) }) { panel = null; startConnector() }
            Panel.STICKERS -> StickerPanel(
                color, paperColor, myStickers, elements,
                // Ukuran asli di kertas (mm); di karya non-catatan dianggap selebar kertas A4.
                onPick = { s ->
                    val mm = pxPerMm ?: (doc.width / 210f)
                    // Digambar tiga kali lebih rapat supaya tetap tajam saat diperbesar.
                    val bmp = renderSticker(s, mm * 3f, color)
                    val k = 3f / (engine?.farScale() ?: 1f)
                    addThings(listOf(Photos.of(bmp, bmp.width / k, bmp.height / k)), tr("Stiker"))
                },
                onUse = { el -> scope.launch { withContext(Dispatchers.IO) { runCatching { elements.load(el.id) }.getOrNull() }?.let { c -> pasteClip(InkClip(c.strokes, c.image, c.bounds, c.pxPerMm?.div(engine?.farScale() ?: 1f))) } ?: toast(context, tr("Stiker ini tidak bisa dibaca")) } },
                onRename = { el, name -> scope.launch { withContext(Dispatchers.IO) { quietly { elements.rename(el.id, name) } }; refreshStickers() } },
                onDelete = { el -> scope.launch { withContext(Dispatchers.IO) { quietly { elements.delete(el.id) } }; refreshStickers() } },
            )
            Panel.SEARCH -> if (note != null) SearchPane(store, listOf(note.notebook), searchText, { searchText = it }, showBook = false) { hit ->
                pendingFocus = hit.pageId to hit.line.bounds
                if (hit.pageIndex != note.pageIndex) goToPage(hit.pageIndex)
                // Di HP panelnya menutupi halaman.
                if (!expanded) panel = null
            }
            Panel.FLOW -> PageFlowPanel(prefs.pageFlow) { v -> setup.edit { it.copy(pageFlow = v) } }
            Panel.WORKSPACE -> PresetPanel(
                workspaces, onApply = { applyPreset(it) }, onDelete = { w -> workspaces = workspaces - w; settings.workspaces = workspaces },
                onSave = { name ->
                    workspaces = workspaces.filter { it.name != name } + Workspace(name, prefs.drawTools, brush.id, guides.stabilizer, guides.stabilizerStrength, guides.quickShape)
                    settings.workspaces = workspaces
                },
            )
            Panel.RECORD -> if (note != null) RecordPanel(
                note.notebook.recordings, liveRecording, recActive != null && liveRecording == null, playback, playOptions, canEdit = !readOnly, recordActions,
            ) { r ->
                val starFile = note.notebooks.momentsFile(note.notebook.id, r.id)
                val stars = rememberMoments(starFile)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MomentsRow(starFile, stars, playingAt = playback.positionMs.takeIf { playback.recordingId == r.id && playback.durationMs > 0 }, canEdit = !readOnly) { ms -> playRecording(r, ms) }
                    TranscriptSection(note.notebooks, note.notebook, r, playback, canEdit = !readOnly, onPlayAt = { ms -> playRecording(r, ms) }, onChanged = { sync?.onTranscriptChanged() }, moments = stars)
                }
            }
            Panel.COMMENTS -> if (note != null && sync != null) CommentPanel(
                session = sync, pages = note.notebook.pages, currentPage = note.pageId, placing = placingComment, showResolved = showResolvedComments,
                onPlace = { on -> placingComment = on; if (on) panel = null },
                onShowResolved = { showResolvedComments = it },
                onOpen = { th ->
                    val idx = note.notebook.pages.indexOf(th.root.pageId)
                    if (idx >= 0 && idx != note.pageIndex) goToPage(idx)
                    pendingFocus = th.root.pageId to floatArrayOf(th.root.x, th.root.y, th.root.x, th.root.y)
                    openCommentId = th.root.id
                },
            )
        }
    }

    // ================================================================ tata letak
    val cloud = sync?.status?.collectAsState()?.value
    val density = LocalDensity.current
    // Gestur wajib sistem (bilah tugas tablet) tetap mengambil sentuhan di tepi bawah walau bilahnya tersembunyi.
    val gesture = steadyGestureStrip()
    BoxWithConstraints(Modifier.fillMaxSize().background(AppBackground)) {
        val left = prefs.leftHanded
        val fullW = maxWidth
        val fullH = maxHeight
        // Halaman yang tidak bersambung butuh tombol pindah halaman; di HP tempatnya dari tombol Bagikan.
        val apart = note != null && flow == PageFlow.SINGLE
        val topIds = ToolLayout.top((if (apart && fullW < 450.dp) minOf(fullW, 380.dp) else fullW).value.toInt(), shown.keys.toList())
        val phoneBar = !expanded && !barsHidden
        val barH = if (focusMode) 0.dp else if (expanded) TOP_BAR else TOP_BAR_PHONE
        val phoneH = if (phoneBar) PHONE_BAR else 0.dp
        val dockW = if (expanded && pagesOpen && note != null && !focusMode) PAGES_WIDTH else 0.dp
        // Halaman lain di sebelah kanvas (tablet) atau di atasnya (HP).
        val splitOn = splitRef != null && note != null && !zoomOn
        val splitW = if (splitOn && expanded) (fullW - dockW) * splitShare else 0.dp
        val splitH = if (splitOn && !expanded) (fullH - barH - phoneH) * splitShare else 0.dp
        // Ruang kerja: sisa layar setelah bar atas, panel halaman, dan halaman sebelah. Bar alat dan panel melayang di dalamnya.
        val area = Edges((if (left) 0.dp else dockW) + splitW, barH + splitH, if (left) dockW else 0.dp, phoneH)
        val areaH = fullH - area.top - area.bottom
        val plan = BarPlan.of((fullW - area.start - area.end).value, areaH.value, prefs.toolDock, left, barTools.filter { it in shown })
        val split = ToolLayout.split(barTools, shown.keys.toList(), topIds, if (expanded) plan.slots else ((fullW - 8.dp) / 48.dp).toInt(), activeToolId)
        val bars = if (expanded && !barsHidden) Edges(
            if (plan.dock == Dock.LEFT) plan.side.dp else 0.dp, plan.top.dp, if (plan.dock == Dock.RIGHT) plan.side.dp else 0.dp, plan.bottom.dp,
        ) else Edges.None
        // Zoom tulis: halaman dan bar kendalinya di atas, bidang tulis di bawah.
        val roomH = areaH - bars.top - bars.bottom
        val writeH = (roomH * zoomShare).coerceAtLeast(130.dp)
        val zoomTop = if (zoomOn) (roomH - writeH).coerceAtLeast(ZOOM_BAR) else 0.dp
        // Kanvas selebar layar, juga di belakang semua bar: menyembunyikan bar atau membuka panel tidak mengubah ukurannya.
        // Hanya layar yang benar-benar terbagi (halaman sebelah) yang mempersempitnya.
        val covered = Edges(area.start + bars.start, area.top + bars.top + zoomTop, area.end + bars.end, maxOf(area.bottom + bars.bottom, gesture))
        val pad = if (splitOn) area else Edges.None
        val sheetW = fullW - covered.start - covered.end
        val sheetH = fullH - covered.top - covered.bottom
        LaunchedEffect(engine, covered, pad, density) {
            with(density) { engine?.setInsets((covered.start - pad.start).toPx(), (covered.top - pad.top).toPx(), (covered.end - pad.end).toPx(), (covered.bottom - pad.bottom).toPx()) }
            if (zoomOn && sheetW > 0.dp) zoomAspect = (sheetH / sheetW).coerceIn(0.05f, 3f)
        }

        // Kanvas selalu anak pertama supaya tidak dibuat ulang saat tata letak berganti.
        PaintCanvas(Modifier.fillMaxSize().inside(pad), listener) { engine = it }
        LaserOverlay(laser, laserColor, Modifier.fillMaxSize().inside(pad))
        if (note != null && (!readOnly || boardAfter != null) && flow != PageFlow.SINGLE) engine?.let {
            // Di papan tulis ada tombol + di tepi bawahnya.
            StripTail(it, Modifier.fillMaxSize().inside(pad), if (note.paper.size.board) 20.dp else 0.dp, board = boardAfter != null) { if (boardAfter != null) goToPage(boardAfter) else addLastPage() }
        }
        if (note != null && note.paper.size.board && doc.ready && !reading && !readOnly && !focusMode && !zoomOn && typing == null) engine?.let { e ->
            BoardEdges(e, doc.width, doc.height, Edges(covered.start - pad.start, covered.top - pad.top, covered.end - pad.end, covered.bottom - pad.bottom), Modifier.fillMaxSize().inside(pad)) { extendBoard(it) }
            val map by produceState<Bitmap?>(null, artworkId, savedPages, pageRefresh) { value = withContext(Dispatchers.IO) { store.loadThumbnail(File(store.dir(artworkId), "thumb.png")) } }
            BoardMap(e, doc.width, doc.height, map, Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).padding(start = covered.start + 16.dp, end = covered.end + 16.dp, bottom = covered.bottom + if (focusState != null) 60.dp else 16.dp))
        }
        if (noteMode && !readOnly && doc.ready && typing == null && !zoomOn && picked == PickKind.OBJECT && pickedShapes.singleOrNull()?.let { it.joins && it.kind != ShapeKind.TABLE } == true) engine?.let { e ->
            SproutButtons(e, Edges(covered.start - pad.start, covered.top - pad.top, covered.end - pad.end, covered.bottom - pad.bottom), Modifier.fillMaxSize().inside(pad)) { sproutShape(it) }
        }
        if (openBoard && doc.ready && loadedPage == artworkId && !focusMode && !zoomOn && typing == null) engine?.let { e ->
            BoardNavigator(e, artworkId, savedPages, settings, Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).padding(start = covered.start + 16.dp, end = covered.end + 16.dp, bottom = covered.bottom + 16.dp)) { togglePanel(Panel.FRAMES) }
        }
        // Mengetik langsung di halaman. Di HP papan ketik menutupi bar bawah, jadi gayanya pindah ke atas papan ketik.
        val keyboard by keyboardOpen()
        val textStrip = typing != null && keyboard && (phoneBar || focusMode || plan.dock == Dock.BOTTOM)
        val typingEngine = engine
        (typing ?: typed)?.let { t ->
            if (typingEngine != null) key(t) { TextOverlay(t, typingEngine, if (textStrip) 60.dp else 0.dp, covered.top - pad.top, Modifier.fillMaxSize().inside(pad)) }
        }

        // Kolom formulir: ajakan mengisi, lalu sorotan semua kolomnya.
        if (fields.isNotEmpty() && loadedPage == artworkId && !focusMode && !zoomOn && !reading && picked == null) engine?.let { e ->
            val done = remember(fields, doc, typed, typing) { fields.indices.filterTo(HashSet()) { isFilled(fields[it]) } }
            if (filling) FormOverlay(fields, done, fieldAt, e, Modifier.fillMaxSize().inside(pad))
            if (filling || !formHidden && !formOff) FormBar(fields.size, done.size, filling, fieldAt, fields.getOrNull(fieldAt)?.label.orEmpty(), { startForm() }, { formOff = true }, { stepField(it) }, { endForm() },
                Modifier.align(Alignment.TopCenter).padding(start = covered.start + 8.dp, end = covered.end + 8.dp, top = covered.top + 8.dp))
        }

        val words = docPick
        if (words != null && typingEngine != null && note != null) DocTextOverlay(
            words, typingEngine, BrushPresets.highlightColors.take(if (expanded) 5 else 3), canMark = !readOnly && doc.layers.any { it.name == NotebookStore.HIGHLIGHT_LAYER },
            docTextActions(words), covered.top - pad.top, covered.bottom - pad.bottom, Modifier.fillMaxSize().inside(pad),
        )

        if (zoomOn) {
            val place = Modifier.padding(start = area.start, end = area.end)
            ZoomPage(
                IntSize(doc.width, doc.height), zoomBox, bars, with(density) { Offset(area.start.toPx(), area.top.toPx()) },
                onMove = { x, y -> zoomBox = writeBox.at(x, y) }, onLens = { engine?.lens = it },
                place.padding(top = area.top).fillMaxWidth().height(bars.top + zoomTop - ZOOM_BAR),
            )
            ZoomBar(
                zoomFactor, zoomAuto, object : ZoomActions {
                    override fun prev() { zoomBox = writeBox.prev(zoomBox) }
                    override fun next() = zoomTo(writeBox.next(zoomBox))
                    override fun newLine() = zoomTo(writeBox.newLine(zoomBox))
                    override fun auto(on: Boolean) { zoomAuto = on }
                    override fun zoom(v: Float) { zoomFactor = v }
                    override fun close() { zoomOn = false }
                }, bars, onDrag = { zoomShare = (zoomShare - it / roomH).coerceIn(WRITE_SHARE) },
                place.padding(top = covered.top - ZOOM_BAR).fillMaxWidth(),
            )
            if (zoomAuto) AdvanceZone(Modifier.align(Alignment.TopEnd).padding(top = covered.top, end = covered.end, bottom = area.bottom + bars.bottom).width(sheetW * writeBox.zone(zoomBox)).fillMaxHeight())
        }
        val side = splitRef
        if (splitOn && side != null && note != null) SidePageViewer(
            store = store, notebooks = note.notebooks, current = note.notebook, currentIndex = note.pageIndex, ref = side, refreshKey = pageRefresh, beside = expanded, onRef = { splitRef = it },
            onSwap = { SplitView.swap(side, note.notebook.id, note.pageIndex)?.let { (to, next) -> splitRef = next; goToPage(to) } },
            onClose = { splitRef = null },
            modifier = if (expanded) Modifier.align(Alignment.TopStart).padding(start = area.start - splitW, top = barH).width(splitW).height(fullH - barH)
            else Modifier.align(Alignment.TopCenter).padding(top = barH).fillMaxWidth().height(splitH),
        )
        if (splitOn && side != null) with(LocalDensity.current) {
            fun moved(by: Float, room: Dp) { splitShare = (splitShare + by / room.toPx()).coerceIn(SplitView.SHARE) }
            if (expanded) SplitHandle(true, { moved(it, fullW - dockW) }, Modifier.align(Alignment.TopStart).padding(start = area.start - 24.dp, top = barH).size(24.dp, fullH - barH))
            else SplitHandle(false, { moved(it, fullH - barH - phoneH) }, Modifier.align(Alignment.TopCenter).padding(top = area.top - 24.dp).fillMaxWidth().height(24.dp))
        }

        Box(Modifier.fillMaxSize().inside(area)) {
            AnimatedVisibility(expanded && !barsHidden, Modifier.matchParentSize(), enter = fadeIn(soft(Motion.TOOLBAR)), exit = fadeOut(soft(Motion.TOOLBAR))) {
                Box(Modifier.fillMaxSize()) {
                    FloatingBars(plan, split.tools.mapNotNull { shown[it] }, if (adjusting) adjustRow else optionsRow)
                    if (sliders && !adjusting && !zoomOn) SideSliders(
                        Modifier.align(if (left) Alignment.CenterEnd else Alignment.CenterStart).padding(start = bars.start + 8.dp, end = bars.end + 8.dp), activeBrush, setActiveBrush,
                    )
                }
            }

            // ------------------------------------------------ pemberitahuan di atas kanvas
            Isolate {
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = bars.top + zoomTop + 8.dp, start = 8.dp, end = if (expanded && panel != null) PANEL_WIDTH + 16.dp else 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Di tablet warnanya sudah ada di pilihan alat.
                    if (phoneBar && drawing) activePalette?.let { p -> PaletteStrip(p, color, { color = it; if (tool == Tool.EYEDROPPER) useTool(Tool.BRUSH) }) }
                    marking?.let { m ->
                        Banner(m.step, icon = m.icon) {
                            if (m.canStepBack) IconBtn("undo", if (m is Marking.Card && m.front != null) tr("Ulangi pertanyaannya") else tr("Hapus yang terakhir"), { markBack() }, size = 40.dp, iconSize = 20.dp)
                            // Alatnya sempat diganti, misalnya untuk menulis jawabannya dulu.
                            if (!circling) AppButton(tr("Lanjut"), { startMarking(m) }, kind = ButtonKind.SOFT, height = 40.dp)
                            AppButton(if (m.canStepBack) tr("Selesai") else tr("Batal"), { endMarking() }, kind = ButtonKind.TEXT, height = 40.dp)
                        }
                    }
                    if (news.offer.isNotEmpty() && !adjusting && !zoomOn && !focusMode) Banner(tr("Yang baru dari %1\$s: %2\$s", newsFrom(news.offer, news.names), newsPlaces(news.offer)), icon = "news") {
                        AppButton(tr("Putar"), { saveNow { panel = null; desk.news = true } }, kind = ButtonKind.SOFT, height = 40.dp)
                        IconBtn("close", tr("Nanti saja"), { sync?.onNewsDismissed() }, size = 40.dp, iconSize = 20.dp)
                    }
                    if (tapToPlay) Banner(tr("Ketuk tulisan untuk memutar rekamannya"), icon = "play") { AppButton(tr("Selesai"), { tapToPlay = false }, kind = ButtonKind.TEXT, height = 40.dp) }
                    if (placingComment) Banner(tr("Ketuk titik di halaman untuk menaruh komentar"), icon = "comments") { AppButton(tr("Batal"), { placingComment = false }, kind = ButtonKind.TEXT, height = 40.dp) }
                    if (InkClipboard.offered && InkClipboard.clip != null && !reading && !zoomOn && !adjusting && !selecting) PasteOffer(onPaste = { pasteInk() }, onClose = { InkClipboard.dismiss() })
                }
            }

            // ------------------------------------------------ kendali di bawah kanvas
            Isolate {
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = maxOf(bars.bottom, if (phoneBar) 0.dp else gesture) + 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Rekaman diputar dengan panel tertutup: kendalinya tetap ada.
                    if (note != null && playback.recordingId != null && panel == null && !adjusting) MiniPlayer(
                        playback, playOptions, recordActions, onPlay = { note.notebook.recordings.firstOrNull { it.id == playback.recordingId }?.let { playRecording(it) } }, onClose = { closePlayer() },
                    )
                    // Selama merekam: lamanya selalu terlihat, dan bisa ditandai atau dijeda tanpa membuka panel.
                    if (panel != Panel.RECORD) liveRecording?.let { RecordingPill(it, recordActions, onOpen = { panel = Panel.RECORD }) }
                    when {
                        // Biasanya ada di bar alat, supaya tidak menutupi bendanya. Ini hanya untuk saat semua bar tersembunyi.
                        adjusting && !(if (expanded) !barsHidden else phoneBar) -> FloatingCard(Modifier) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { adjustRow() }
                        }
                        // Yang hanya boleh melihat memang selalu membaca; tidak perlu diingatkan.
                        reading && !readOnly && !focusMode -> Banner(tr("Mode membaca"), icon = "read") {
                            AppButton(if (drawing) tr("Gambar") else tr("Tulis"), { switchMode(if (drawing) WorkMode.DRAW else WorkMode.WRITE) }, icon = if (drawing) "brush" else "pen", height = 40.dp)
                        }
                    }
                }
                focusState?.takeIf { note != null && !zoomOn && !focusMode }?.let { f ->
                    FocusPill(f, Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).padding(start = bars.start + 10.dp, end = bars.end + 10.dp, bottom = maxOf(bars.bottom, if (phoneBar) 0.dp else gesture) + 10.dp)) { showFocus = true }
                }
                if (prefs.showLatency) LatencyText(engine, Modifier.align(if (left) Alignment.BottomEnd else Alignment.BottomStart).padding(start = bars.start + 10.dp, end = bars.end + 10.dp, bottom = bars.bottom + 10.dp))
                reference?.let { bmp -> ReferenceWindow(bmp, bars.top, if (left) bars.start else bars.end, left, onPick = { color = it }, onClose = { reference = null }, onReplace = { pickImage(PickTarget.REFERENCE) }) }
            }

            // ------------------------------------------------ panel
            val open = panel
            val lastPanel = remember { arrayOf(Panel.MORE) }
            if (open != null) lastPanel[0] = open
            val p = lastPanel[0]
            // Selama papan ketik terbuka ruangnya sempit: panel boleh menutupi bar alat, supaya hasil pencarian tetap terlihat.
            val panelTop = if (p == Panel.MORE || bars.top == 0.dp || areaH < 560.dp || keyboard) 8.dp else bars.top
            AnimatedVisibility(
                open != null,
                if (expanded) Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).keyboardPadding().padding(start = bars.start + 8.dp, end = bars.end + 8.dp, top = panelTop, bottom = bars.bottom + 8.dp)
                    .width(if (p == Panel.MORE) PANEL_WIDTH + 20.dp else PANEL_WIDTH)
                else Modifier.align(Alignment.BottomCenter).consumeWindowInsets(PaddingValues(bottom = area.bottom)).keyboardPadding().padding(8.dp).fillMaxWidth().heightIn(max = if (p == Panel.MORE) areaH - 16.dp else areaH * 0.62f),
                enter = fadeIn(soft(Motion.PANEL)) + slideInVertically(soft(Motion.PANEL)) { if (expanded) -it / 24 else it / 6 },
                exit = fadeOut(soft(Motion.PRESS)) + slideOutVertically(soft(Motion.PANEL)) { if (expanded) -it / 24 else it / 6 },
            ) {
                // Filter punya tombol Batal dan Terapkan sendiri.
                PanelCard(panelTitle(p), p, if (p == Panel.ADJUST) null else ({ panel = null }), scrolls = p != Panel.SEARCH) { panelContent(p, split.more.map { (name, ids) -> name to ids.mapNotNull { shown[it] } }) }
            }

            // ------------------------------------------------ mode fokus: tinggal pena, penghapus, dan jalan keluar
            AnimatedVisibility(focusMode, Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).padding(10.dp), enter = fadeIn(soft(Motion.TOOLBAR)), exit = fadeOut(soft(Motion.PRESS))) {
                Pill {
                    val quick = (if (drawing) listOf("brush", "eraser") else listOf("pen", "highlighter", "eraser")).mapNotNull { shown[it] }
                    quick.forEach { ToolItem(it) }
                    shown["color"]?.let { ToolItem(it) }
                    shown["undo"]?.let { ToolItem(it) }
                    if (quick.isNotEmpty()) ToolDivider(false)
                    IconAction("shrink", tr("Tampilkan semua bar")) { switchMode(mode.takeIf { it != WorkMode.FOCUS } ?: if (reading) WorkMode.READ else if (drawing) WorkMode.DRAW else WorkMode.WRITE) }
                }
            }
            busy?.let { BusyCard(it, Modifier.align(Alignment.Center)) }
        }

        // ---------------------------------------------------- panel halaman di samping kanvas (tablet)
        AnimatedVisibility(dockW > 0.dp, Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(top = barH),
            enter = slideInHorizontally(soft(Motion.PANEL)) { if (left) it else -it }, exit = slideOutHorizontally(soft(Motion.PANEL)) { if (left) it else -it }) {
            if (note != null && pageActions != null) Row(Modifier.width(PAGES_WIDTH).height(fullH - barH).background(ChromeColor).solid()) {
                if (left) Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeBorder))
                PagesPanel(note, store, pageRefresh + savedPages, pageActions, Modifier.weight(1f).fillMaxHeight())
                if (!left) Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeBorder))
            }
        }

        // ---------------------------------------------------- bar atas
        AnimatedVisibility(!focusMode, Modifier.align(Alignment.TopCenter), enter = slideInVertically(soft(Motion.TOOLBAR)) { -it }, exit = slideOutVertically(soft(Motion.TOOLBAR)) { -it }) {
            EditorTopBar(
                title = note?.notebook?.name ?: artworkName, save = saveState, cloud = cloud, viewer = readOnly, compact = !expanded, backLabel = tr("Kembali ke rak"),
                onBack = { leaveAfterSave { onBack() } }, onTrouble = { if (saveState == SaveState.FAILED) saveRef(null) else saveNow { note?.onShare?.invoke() } }, onTitle = if (readOnly) null else ({ renaming = true }),
                onSidebar = if (note == null) null else ({ pagesOpen = !pagesOpen }), sidebarOpen = pagesOpen,
                pageNav = if (note == null) null else ({
                    val at = seenPage.takeIf { it in note.notebook.pages.indices } ?: note.pageIndex
                    val id = note.notebook.pages[at]
                    PageNav(at, note.notebook.pages.size, arrows = fullW >= 600.dp || apart && fullW >= 380.dp, down = flow == PageFlow.DOWN, onPrev = { goToPage(note.pageIndex - 1) }, onNext = { goToPage(note.pageIndex + 1) },
                        onAdd = if (readOnly) null else ({ below -> addPage(id, below) }), onAddLast = { addLastPage() }, onPaper = { newPageAt = id }, board = openBoard,
                        onOther = { note.notebook.paper.forPage(!openBoard).let { p -> addPage(id, paper = p, template = if (openBoard) note.notebook.template else null) } }, onOpenPages = { pagesOpen = !pagesOpen })
                }),
                people = if (sync == null || note == null) null else ({ People(sync, note.notebook.pages, note.pageId, { goToPage(it) }, { saveNow { note.onShare?.invoke() } }) }),
            ) {
                topIds.mapNotNull { shown[it] }.forEach { TopAction(it) }
                if (expanded) ModeButton(mode, modes, fullW >= 1000.dp, { switchMode(it) }, shown["present"]?.onClick)
                IconAction("dots", toolName("more"), selected = panel == Panel.MORE) { togglePanel(Panel.MORE) }
            }
        }

        // ---------------------------------------------------- HP: bar bawah dan halaman
        AnimatedVisibility(phoneBar, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(soft(Motion.TOOLBAR)) { it }, exit = slideOutVertically(soft(Motion.TOOLBAR)) { it }) {
            PhoneBar(split.tools.mapNotNull { shown[it] }, slide = !sliders || adjusting) {
                if (adjusting) adjustRow()
                else if (sliders) {
                    if (tool == Tool.BRUSH) ColorDot(color, panel == Panel.COLOR, size = 30.dp, label = toolName("color")) { togglePanel(Panel.COLOR) }
                    RowSliders(activeBrush, setActiveBrush)
                } else optionsRow()
            }
        }
        if (textStrip) Box(Modifier.align(Alignment.BottomCenter).keyboardPadding().fillMaxWidth().background(ChromeColor).solid()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeBorder))
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { optionsRow() }
                ToolDivider(false)
                if (!expanded || focusMode) IconAction("check", tr("Selesai"), tint = Accent) { endTyping() }
            }
        }
        AnimatedVisibility(!expanded && pagesOpen && note != null, Modifier.fillMaxSize(), enter = fadeIn(soft(Motion.PANEL)), exit = fadeOut(soft(Motion.PRESS))) {
            BackHandler { pagesOpen = false }
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = tr("Tutup")) { pagesOpen = false }) {
                if (note != null && pageActions != null) PagesPanel(note, store, pageRefresh + savedPages, pageActions,
                    Modifier.align(Alignment.CenterStart).width(minOf(360.dp, fullW - 48.dp)).fillMaxHeight().background(ChromeColor).solid()) { pagesOpen = false }
            }
        }
    }
    ImportDialog(importTask)
    docChoice?.let { uri -> DocChoiceSheet(uri, onto = openBoard, onDismiss = { docChoice = null }) { board -> docChoice = null; if (board) insertSheets(uri) else insertDoc(uri) } }
    if (showFocus) FocusSheet { showFocus = false }

    // ================================================================ dialog
    // Di lambda sendiri: fungsi yang terlalu besar tidak dikompilasi ART dan berjalan lambat (lihat Isolate).
    Isolate {
    if (note != null && sync != null) {
        newCommentAt?.let { (pageId, at) ->
            NewCommentSheet(rememberMentionable(sync), onDismiss = { newCommentAt = null }) { body -> sync.addComment(pageId, at[0], at[1], body) }
        }
        openCommentId?.let { id ->
            val pageNo = comments.firstOrNull { it.id == id }?.let { note.notebook.pages.indexOf(it.pageId) + 1 } ?: (note.pageIndex + 1)
            CommentThreadSheet(sync, id, pageNo, onDismiss = { openCommentId = null })
        }
    }
    if (toText && note != null) {
        val sel = toTextSelection
        val pageId = artworkId
        ToTextSheet(
            hasSelection = sel != null,
            recognize = { rec ->
                HandwritingIndex.recognizeRegion(store, pageId, rec, sel?.holds)
            },
            recognizeMath = { rec ->
                MathInk.recognize(HandwritingIndex.visibleInk(store, pageId, sel?.holds)) { strokes ->
                    rec.recognize(InkLine(strokes), "").firstOrNull().orEmpty()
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
                    val px = ((b[3] - b[1]) / lines * 0.62f).coerceIn(14f * finePx(pxPerMm ?: 0f), 300f)
                    val spec = TextSpec(RichText.plain(text), px, color, wrap = px, room = maxOf(px * 4, if (openBoard) 175f * mmHere() else doc.width * 0.96f - b[0]))
                    addThings(listOf(TextArt.fit(spec)), tr("Teks"), floatArrayOf(b[0], b[1]))
                }
            }),
            onDismiss = { toText = false },
        )
    }
    if (note != null && desk.questions) QuestionsSheet(store, note.notebooks, note.notebook, { desk.questions = false }) { desk.questions = false; note.onPlace(it) }
    desk.story?.let { ask ->
        // Buku yang disinkron belum tentu buku bersama: yang menentukan adalah anggota selain pemilik akun.
        val shared by produceState(false, sync) { value = sync?.mentionable().orEmpty().isNotEmpty() }
        if (note != null) StorySheet(ask, noteCloud, store, note.notebooks, note.notebook, note.pageId, live = recActive?.recordingId, shared = shared, onNeedAccount = note.onAccount) { desk.story = null }
    }
    if (desk.news && sync != null) NewsScreen(store, { sync.freshPages() }, news.names, sync::onNewsSeen, { desk.news = false; goToPage(it) }) { desk.news = false }
    if (note != null) ReminderHost(desk, store, note.notebooks, note.notebook) { engine?.deselect() }
    // Ringkasan di halaman barunya: kotak teks biasa, jadi bisa digeser, diperbaiki, dan dihapus.
    LaunchedEffect(landing, loadedPage, doc.ready) {
        val (page, text) = landing ?: return@LaunchedEffect
        if (loadedPage != page || !doc.ready) return@LaunchedEffect
        landing = null
        val mm = pxPerMm ?: return@LaunchedEffect
        val edge = 18f * mm
        val wide = minOf(doc.width - edge * 2, 175f * mm)
        // Mulai dari ukuran buku cetak, lalu mengecil sampai muat di halaman.
        val sizes = generateSequence(4.4f) { it - 0.3f }.takeWhile { it >= 2f }
        val fit = sizes.map { TextArt.fit(TextSpec(RichText.plain(text), it * mm, noteInk(), wrap = wide)) }
        val box = fit.firstOrNull { it.height <= doc.height - edge * 2 } ?: fit.last()
        addThings(listOf(box), tr("Teks"), if (openBoard) null else floatArrayOf(edge, edge))
    }
    aiTask?.let { task ->
        if (note != null && aiOffer != null) AiSheet(
            task, aiOffer, noteCloud, settings, store, note.notebook.pages, note.pageId,
            known = remember(cards) { cards.mapNotNull { it.front.text?.lowercase() }.toSet() },
            onPlace = if (readOnly || reading) null else ({ text, after ->
                aiTask = null
                changeNotebook { nb -> note.notebooks.insertPage(nb, after, template = "").also { (_, page) -> landing = page to text } }
            }),
            onCards = { list ->
                aiTask = null
                val room = Flashcards.MAX_PER_NOTEBOOK - cards.size
                saveCards(cards + Flashcards.write(list.map { Triple(it.pageId, it.front, it.back) }).take(room))
                toast(context, if (list.size > room) tr("Kartu di buku ini sudah terlalu banyak") else tr("%1\$s kartu disimpan", list.size))
                panel = Panel.CARDS
            },
            onDismiss = { aiTask = null },
        )
    }
    if (asking && note != null && aiOffer?.ask == true) AskSheet(
        aiOffer, noteCloud, settings, store, askState, here = note.notebook, books = { note.notebooks.list().filter { !it.locked || it.id == note.notebook.id } }, onDismiss = { asking = false },
    ) { hit ->
        asking = false
        val page = hit.page
        val index = note.notebook.pages.indexOf(page.id)
        if (page.notebook.id != note.notebook.id) note.onPlace(NoteRequest.Place(page.notebook.id, page.id, hit.line?.bounds))
        else if (index >= 0) {
            pendingFocus = hit.line?.let { page.id to it.bounds }
            if (index != note.pageIndex) goToPage(index)
        }
    }
    choiceOf?.let { f ->
        FieldChoiceSheet(f, answer(f)?.second?.obj?.text?.body?.text ?: f.value, onPick = { v -> choiceOf = null; putAnswer(f, v) }, onDismiss = { choiceOf = null })
    }
    if (signing.first) SignatureSheet(store, onUse = { clip ->
        val f = signing.second; val mm = pxPerMm ?: 1f
        signing = false to null
        // Alat berganti ke Pilih supaya letaknya bisa digeser; ajakan mengisi tetap ada untuk kolom berikutnya.
        if (f != null) { filling = false; formHidden = false; fieldAt = -1 }
        pasteClip(Signature.sized(clip, f?.box, mm, engine?.farScale() ?: 1f), f?.box?.let { floatArrayOf((it[0] + it[2]) / 2, (it[1] + it[3]) / 2) })
    }, onDismiss = { signing = false to null })
    pickText?.let { ask ->
        PickTextSheet(ask, onPlace = if (readOnly || reading) null else ({ text -> pickText = null; engine?.deselect(); placeTranslation(text, ask.area) }), onDismiss = { pickText = null })
    }
    translating?.let { ask ->
        if (note != null && aiOffer != null) TranslateSheet(aiOffer, noteCloud, settings, ask,
            onPlace = if (readOnly || reading) null else ({ text -> translating = null; engine?.deselect(); ask.area?.let { placeTranslation(text, it) } }),
            onDismiss = { translating = null })
    }
    /** Susunan [plan] ke halaman yang terbuka. */
    fun addPlan(plan: BoardPlan) {
        val e = engine ?: return; val s = note ?: return; val mm = pxPerMm ?: return
        scope.launch {
            // Di atas PDF atau template, susunannya akan menutupi isinya.
            val taken = !openBoard && withContext(Dispatchers.IO) { Flatten.printed(store, s.pageId, s.notebook.paper) }
            if (e.openPage != s.pageId) return@launch
            if (!taken && e.addPlan(plan, mm, paperInk, paperColor)) { toast(context, tr("Semua kotak dan garisnya bisa digeser dan diubah")); return@launch }
            changeNotebook { nb ->
                val (next, page) = s.notebooks.insertPage(nb, nb.pages.indexOf(s.pageId), template = "", plan = plan)
                if (flow != PageFlow.SINGLE) glideTarget = page
                next to page.takeIf { flow == PageFlow.SINGLE }
            }
            toast(context, tr("Halaman ini sudah terisi. Diagramnya ada di halaman baru sesudahnya."))
        }
    }
    if (planSheet) BoardPlanSheet(note?.paper ?: PaperSpec.board(), { planSheet = false }) { planSheet = false; addPlan(it.plan()) }
    if (diagramSheet && note != null && aiOffer != null) DiagramSheet(aiOffer, noteCloud, settings, store, note.pageId, { diagramSheet = false }) { diagramSheet = false; addPlan(it) }
    if (tableSheet) TableSheet({ tableSheet = false }) { r, c, head -> tableSheet = false; insertTable(r, c, head) }
    if (showFonts) FontSheet(typing?.font ?: textFont, { showFonts = false }) { id ->
        showFonts = false
        textFont = id; settings.textFont = id
        typing?.font(id)
        typing?.field?.open()
    }
    reviewQueue?.let { queue ->
        if (note != null) FlashcardReview(
            store = store, queue = queue, pageNumber = { note.notebook.pages.indexOf(it) + 1 },
            onGrade = { next -> saveCards(cards.map { if (it.id == next.id) next else it }) },
            onExit = { reviewQueue = null },
        )
    }
    cropSource?.let { src ->
        CropDialog(src, onDismiss = { cropSource = null }) { bmp ->
            cropSource = null
            if (!noteMode) return@CropDialog placeBitmap(bmp, tr("Gambar"))
            val room = photoRoom()
            scope.launch {
                val s = minOf(1f, room[0] / bmp.width, room[1] / bmp.height)
                addThings(listOf(withContext(Dispatchers.IO) { Photos.of(bmp, bmp.width * s, bmp.height * s, photo = true) }), tr("Gambar"))
            }
        }
    }
    trimming?.let { t ->
        TrimDialog(t.image, t.thing.obj!!.crop, onDismiss = { trimming = null }) { crop ->
            trimming = null
            engine?.editPicked { s -> if (s.seed == t.thing.seed) ObjectMath.cropped(s.obj!!, s.quad, crop).let { (o, q) -> s.with(o, q) } else s }
        }
    }
    if (showCanvasSize) {
        CanvasSizeSheet(doc.width, doc.height, onDismiss = { showCanvasSize = false }) { w, h, scaleContent ->
            showCanvasSize = false
            engine?.resizeCanvas(w, h, scaleContent)
        }
    }
    versions?.let { list ->
        VersionsSheet(
            versions = list, inBook = noteMode,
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
                val from = artworkId
                if (note != null) { versions = null; changeNotebook { nb -> note.notebooks.insertVersion(nb, from, v.id) } }
                else DrawPaintApp.ioScope.launch {
                    val made = runCatching { store.versionAsCopy(from, v.id) }
                    withContext(Dispatchers.Main) { toast(context, if (made.isSuccess) tr("Salinannya ada di Sketsa") else tr("Gagal membuat salinan")) }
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
    exporting?.let { ExportSheet(store, settings, it) { exporting = null } }
    note?.let { s ->
        if (openBoard) paperFor?.let { id -> BoardPaperSheet(store, s.notebook, id, { paperFor = null }) { to, adapt -> paperFor = null; changePaper(to, listOf(id), false, adapt, pictures = true) } }
        else paperFor?.let { id -> ChangePaperScreen(store, s.notebook, id, { paperFor = null }) { to, all, adapt ->
            paperFor = null
            // Papan tulis di buku ini punya latarnya sendiri.
            changePaper(to, if (all) s.notebook.pages - boards?.second.orEmpty() else listOf(id), all && !s.notebook.paper.size.open, adapt, pictures = !all)
        } }
        paperWork?.let { (done, total) -> WorkSheet(tr("Mengganti kertas"), tr("Halaman %1\$s dari %2\$s", done + 1, total), done.toFloat() / total) { paperJob?.cancel() } }
    }
    timelapseFrames?.let { frames ->
        TimelapseSheet(
            frames = frames,
            shape = TimelapseRatio.closest(doc.width, doc.height),
            onDismiss = { timelapseFrames = null },
            onExport = { ratio, seconds -> exportTimelapse(ratio, seconds) },
            onClear = {
                DrawPaintApp.ioScope.launch { store.clearTimelapse(artworkId) }
                timelapseFrames = 0
                lastFrameRevision = doc.revision
            },
        )
    }
    timelapseProgress?.let { p -> WorkSheet(tr("Membuat video"), artworkName, p) { timelapseJob?.cancel(); timelapseProgress = null } }
    newPageAt?.let { id ->
        val book = note?.notebook
        val at = book?.pages?.indexOf(id) ?: -1
        if (book == null || at < 0) newPageAt = null
        else AddPageSheet(book, at, store, { newPageAt = null }) { paper, template, after, start ->
            newPageAt = null
            addPage(book.pages.getOrNull(after.coerceAtLeast(0)), below = after >= 0, paper, template?.id, start)
        }
    }
    if (renaming) NameSheet(if (note != null) tr("Ganti nama buku") else tr("Ganti nama sketsa"), note?.notebook?.name ?: artworkName, tr("Simpan"), { renaming = false }) { renaming = false; renameTo(it) }
    replacing?.let { old ->
        ColorSheet(tr("Ganti warna cepat"), old, { replacing = null }) { c ->
            replacing = null
            if (isHighlighter) { quickHighlights = quickHighlights.map { if (it == old) c else it }; settings.quickHighlights = quickHighlights }
            else { quickInks = quickInks.map { if ((if (it == QuickPen.PAPER_INK) paperInk else it) == old) c else it }; settings.quickInks = quickInks }
            color = c
        }
    }
    shapeSheet?.let { inside ->
        ColorSheet(if (inside) tr("Warna isi") else tr("Warna garis"), if (inside && shapeNow.fill != 0) shapeNow.fill else shapeNow.color, { shapeSheet = null }) {
            shapeSheet = null
            if (inside) shapeStyling.fill(it) else colorShape(it)
        }
    }
    if (recolorSheet) ColorSheet(tr("Warna tulisan terpilih"), color, { recolorSheet = false }) { recolorSheet = false; recolorPicked(it) }
    linkArea?.let { box ->
        if (note != null && pageActions != null) LinkSheet(note.notebook, note.pageId, store, pageRefresh, { linkArea = null }) { target ->
            linkArea = null
            engine?.deselect()
            pageActions.onNotebook(PageLinks.add(note.notebook, note.pageId, box, target))
            toast(context, tr("Tautan dibuat. Ketuk dengan jari untuk melompat."))
        }
    }
    leaving?.let { go ->
        AppSheet(tr("Tulisan terakhir belum tersimpan"), { leaving = null }, width = 440.dp, footer = {
            AppButton(tr("Tutup tanpa menyimpan"), { leaving = null; go() }, kind = ButtonKind.TEXT)
            AppButton(tr("Coba lagi"), { leaving = null; leaveAfterSave(go) })
        }) {
            Text(tr("Penyimpanan perangkat mungkin penuh. Kosongkan sedikit ruang, lalu coba lagi. Yang sudah tersimpan sebelumnya aman."), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
            saveFailed?.let { Text(it, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
    }
}

/** Dokumen berlayer yang siap ditulis sebagai PSD atau ORA. */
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
                view.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) view.takeFocus()
                    PenRouter.holds(engine) || engine.onTouchEvent(event)
                }
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) { v.post { view.takeFocus() } }
                    override fun onViewDetachedFromWindow(v: View) {}
                })
                PenRouter.attach(view, engine)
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
