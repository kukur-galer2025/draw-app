package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Outline
import com.drawpaint.app.data.PageLinks
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperColor
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Recording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Buku catatan yang sedang dibuka di editor. */
/** Yang harus dilakukan editor begitu buku [bookId] terbuka. */
sealed interface NoteRequest {
    val bookId: String
    /** Buka utas komentar (id server). */
    data class Thread(override val bookId: String, val threadId: String) : NoteRequest
    /** Siapkan halaman kosong untuk catatan cepat. */
    data class Blank(override val bookId: String) : NoteRequest
    /** Masukkan audio kiriman aplikasi lain sebagai rekaman. */
    data class Audio(override val bookId: String, val uri: android.net.Uri) : NoteRequest
}

class NoteSession(
    val notebook: Notebook,
    val pageIndex: Int,
    val notebooks: NotebookStore,
    /** Pindah halaman (editor sudah menyimpan halaman saat ini). */
    val onPage: (Int) -> Unit,
    /** Buku berubah (halaman ditambah/dihapus, rekaman baru). */
    val onNotebook: (Notebook, Int) -> Unit,
    /** Sinkron cloud bila buku ini tersambung dan pengguna sudah masuk. */
    val sync: com.drawpaint.app.data.cloud.SyncSession? = null,
    val signedIn: Boolean = false,
    /** Buka dialog bagikan/anggota (halaman sudah disimpan). */
    val onShare: (() -> Unit)? = null,
    /** Sorot area di halaman tertentu begitu dibuka (dari pencarian tulisan di galeri). */
    val focus: Pair<String, FloatArray>? = null,
    /** Permintaan dari luar editor (notifikasi, catatan cepat) saat buku ini terbuka. */
    val request: NoteRequest? = null,
    val onRequestDone: () -> Unit = {},
) {
    val paper get() = notebook.paper
    val pxPerMm get() = notebook.paper.pxPerMm
    val pageId get() = notebook.pages[pageIndex.coerceIn(0, notebook.pages.lastIndex)]
}

fun formatMs(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

// ================================================================ halaman (NT-02)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PagesPanel(
    session: NoteSession,
    store: ArtworkStore,
    refresh: Int,
    onGo: (Int) -> Unit,
    onAdd: (PaperSpec) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
    onInsertPdf: (() -> Unit)? = null,
    onScan: (() -> Unit)? = null,
    onExtendBoard: ((right: Boolean) -> Unit)? = null,
    /** Ubah daftar isi atau tautan (sudah termasuk simpan). */
    onOutline: ((Notebook) -> Unit)? = null,
    /** Kotak area yang sedang dipilih dengan alat Seleksi; null bila tidak ada pilihan. */
    linkArea: (() -> FloatArray?)? = null,
    /** Mulai mode presentasi dari halaman ini. */
    onPresent: (() -> Unit)? = null,
    /** Tambah halaman dengan template buatan sendiri. */
    onAddTemplate: ((PageTemplate) -> Unit)? = null,
    /** Simpan halaman ini sebagai template dengan nama yang diberikan. */
    onSaveTemplate: ((String) -> Unit)? = null,
    templatesVersion: Int = 0,
    /** Pilih banyak halaman sekaligus. */
    selection: PageSelection? = null,
) {
    val nb = session.notebook
    var picking by remember(nb.id) { mutableStateOf(false) }
    var picked by remember(nb.id) { mutableStateOf(emptySet<String>()) }
    var pickFrom by remember(nb.id) { mutableStateOf("") }
    fun startPicking(first: String?) { picked = setOfNotNull(first); pickFrom = first ?: session.pageId; picking = true }
    var newPattern by remember { mutableStateOf(nb.paper.pattern) }
    val templates by produceState(emptyList<PageTemplate>(), templatesVersion) {
        value = withContext(Dispatchers.IO) { PageTemplates(store).list() }
    }
    var newTemplate by remember(nb.id) { mutableStateOf(nb.template) }
    var namingTemplate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editingMark by remember { mutableStateOf(false) }
    var linkBounds by remember { mutableStateOf<FloatArray?>(null) }
    var linkHint by remember { mutableStateOf(false) }
    val outline = Outline.sorted(nb)
    val marked = outline.map { it.pageId }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (picking) SectionTitle(if (picked.isEmpty()) tr("Ketuk halaman yang mau dipilih") else tr("%1\$s halaman dipilih", nb.pages.count { it in picked }))
        else SectionTitle(tr("Halaman %1\$s dari %2\$s", session.pageIndex + 1, nb.pages.size))
        if (onPresent != null && !picking) ToolButton(tr("▶ Presentasi dari halaman ini"), Modifier.fillMaxWidth(), selected = true, onClick = onPresent)
        if (!picking) Outline.sectionOf(nb, session.pageIndex)?.let { sec ->
            Text(tr("Bagian: %1\$s", sec.title), color = TextSecondary, fontSize = 12.sp, maxLines = 1)
        }
        // Mode pilih: daftar halaman bergulir sendiri supaya tombol aksinya selalu terlihat, juga di buku berisi puluhan halaman.
        val pickScroll = rememberScrollState()
        FlowRow(if (picking) Modifier.heightIn(max = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 640) 130.dp else 200.dp).verticalScroll(pickScroll) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            nb.pages.forEachIndexed { i, id ->
                PageThumb(store, id, i + 1, i == session.pageIndex, refresh, nb.paper, id in marked, if (picking) id in picked else null,
                    reveal = picking && id == pickFrom, onLongClick = if (selection == null) null else ({ if (!picking) startPicking(id) })) {
                    if (picking) picked = if (id in picked) picked - id else picked + id else onGo(i)
                }
            }
        }
        if (picking && selection != null) {
            PageSelectionBar(nb, picked, store, session.notebooks, selection, onPick = { picked = it }) { picking = false; picked = emptySet() }
            return@Column
        }
        if (selection != null) ToolButton(tr("Pilih beberapa halaman…"), Modifier.fillMaxWidth()) { startPicking(null) }
        if (onOutline != null) {
            SubTitle(tr("Daftar isi"))
            val current = Outline.entry(nb, session.pageId)
            if (current == null) ToolButton(tr("🔖 Tandai halaman ini"), Modifier.fillMaxWidth()) { editingMark = true }
            else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton(tr("Ubah judul tanda"), Modifier.weight(1f)) { editingMark = true }
                ToolButton(tr("Hapus tanda"), Modifier.weight(1f)) { onOutline(Outline.remove(nb, session.pageId)) }
            }
            if (outline.isEmpty()) Text(tr("Tandai halaman awal bab atau pertemuan supaya mudah dicari."), color = TextSecondary, fontSize = 11.sp)
            outline.forEach { e ->
                val idx = nb.pages.indexOf(e.pageId)
                val here = idx == session.pageIndex
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (here) ChromeRaised else Color.Transparent)
                        .clickable { onGo(idx) }.padding(start = (6 + e.level * 16).dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(e.title, color = TextPrimary, fontSize = if (e.level == 0) 13.sp else 12.sp,
                        fontWeight = if (e.level == 0) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                    Text(tr("hal. %1\$s", idx + 1), color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
        if (onOutline != null && linkArea != null) {
            SubTitle(tr("Tautan ke halaman lain"))
            ToolButton(tr("🔗 Jadikan area terpilih tautan…"), Modifier.fillMaxWidth()) {
                val b = linkArea()
                if (b == null) linkHint = true else { linkHint = false; linkBounds = b }
            }
            if (linkHint) Text(tr("Pilih dulu tulisan yang mau dijadikan tautan dengan alat Seleksi (kotak atau laso), lalu ketuk tombol ini lagi."),
                color = TextSecondary, fontSize = 11.sp)
            val here = PageLinks.on(nb, session.pageId)
            if (here.isEmpty()) Text(tr("Tautan bergaris bawah di halaman. Ketuk dengan jari untuk melompat ke halaman tujuannya."), color = TextSecondary, fontSize = 11.sp)
            here.forEach { l ->
                val idx = nb.pages.indexOf(l.target)
                val label = Outline.entry(nb, l.target)?.title?.let { " · $it" }.orEmpty()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("→ hal. %1\$s%2\$s", idx + 1, label), Modifier.weight(1f)) { onGo(idx) }
                    ToolButton(tr("Hapus")) { onOutline(PageLinks.remove(nb, l.id)) }
                }
            }
        }
        SubTitle(tr("Halaman baru"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val custom = templates.firstOrNull { it.id == newTemplate }
            PaperPattern.entries.forEach { p -> ToolButton(p.label, selected = custom == null && newPattern == p) { newPattern = p; newTemplate = "" } }
            if (onAddTemplate != null) templates.forEach { t -> ToolButton("★ ${t.name}", selected = custom == t) { newTemplate = t.id } }
        }
        ToolButton(tr("+ Tambah halaman setelah ini"), Modifier.fillMaxWidth(), selected = true) {
            val custom = templates.firstOrNull { it.id == newTemplate }
            if (custom != null && onAddTemplate != null) onAddTemplate(custom) else onAdd(nb.paper.copy(pattern = newPattern))
        }
        if (onSaveTemplate != null) ToolButton(tr("Simpan halaman ini sebagai template…"), Modifier.fillMaxWidth()) { namingTemplate = true }
        if (onInsertPdf != null) ToolButton(tr("+ Sisipkan PDF, PowerPoint, atau Word"), Modifier.fillMaxWidth(), onClick = onInsertPdf)
        if (onScan != null) ToolButton(tr("📷 Sisipkan pindaian dokumen"), Modifier.fillMaxWidth(), onClick = onScan)
        if (onExtendBoard != null) {
            SubTitle(tr("Papan tulis"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton(tr("Perluas → kanan"), Modifier.weight(1f)) { onExtendBoard(true) }
                ToolButton(tr("Perluas ↓ bawah"), Modifier.weight(1f)) { onExtendBoard(false) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Duplikat"), Modifier.weight(1f), onClick = onDuplicate)
            ToolButton(tr("▲ Maju"), Modifier.weight(1f), enabled = session.pageIndex > 0) { onMove(-1) }
            ToolButton(tr("▼ Mundur"), Modifier.weight(1f), enabled = session.pageIndex < nb.pages.lastIndex) { onMove(1) }
        }
        ToolButton(tr("Hapus halaman ini"), Modifier.fillMaxWidth(), enabled = nb.pages.size > 1) { confirmDelete = true }
    }
    if (namingTemplate && onSaveTemplate != null) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { namingTemplate = false },
            title = { Text(tr("Simpan sebagai template")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Seluruh isi halaman ini, termasuk tulisannya, menjadi kertas untuk halaman baru. Halaman ini sendiri tidak berubah."), color = TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Nama template")) })
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { namingTemplate = false; onSaveTemplate(name.trim()) }) { Text(tr("Simpan")) } },
            dismissButton = { TextButton(onClick = { namingTemplate = false }) { Text(tr("Batal")) } },
        )
    }
    if (editingMark && onOutline != null) {
        val pageId = session.pageId
        val current = Outline.entry(nb, pageId)
        val suggestion by produceState("", pageId) {
            value = withContext(Dispatchers.IO) { Outline.suggest(com.drawpaint.app.data.PageText.load(store.dir(pageId))) }
        }
        OutlineDialog(
            initial = current?.title.orEmpty(),
            initialLevel = current?.level ?: 0,
            suggestion = suggestion,
            pageNumber = session.pageIndex + 1,
            onDismiss = { editingMark = false },
        ) { title, level ->
            editingMark = false
            onOutline(Outline.set(nb, pageId, title, level))
        }
    }
    linkBounds?.let { bounds ->
        if (onOutline != null) LinkDialog(nb, session.pageIndex, onDismiss = { linkBounds = null }) { target ->
            linkBounds = null
            onOutline(PageLinks.add(nb, session.pageId, bounds, nb.pages[target]))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Hapus halaman %1\$s?", session.pageIndex + 1)) },
            text = { Text(tr("Halaman dipindah ke Sampah dan bisa dipulihkan selama 30 hari.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Hapus")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Batal")) } },
        )
    }
}

/** [picked] = null di luar mode pilih. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageThumb(store: ArtworkStore, id: String, number: Int, current: Boolean, refresh: Int, paper: PaperSpec, marked: Boolean, picked: Boolean?,
    reveal: Boolean, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(reveal) { if (reveal) requester.bringIntoView() }
    val strong = picked ?: current
    val label = tr("Halaman %1\$s", number)
    val thumb by produceState<Bitmap?>(null, id, refresh) {
        value = withContext(Dispatchers.IO) { File(store.dir(id), "thumb.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } }
    }
    Column(Modifier.bringIntoViewRequester(requester), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(72.dp).aspectRatio(paper.widthMm / paper.heightMm).clip(RoundedCornerShape(4.dp))
                .background(Color(paper.color.argb))
                .border(if (strong) 3.dp else 1.dp, if (strong) Accent else ChromeBorder, RoundedCornerShape(4.dp))
                .semantics { contentDescription = label; if (picked != null) selected = picked }
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            if (marked) Text("🔖", fontSize = 12.sp, modifier = Modifier.align(Alignment.TopEnd).padding(2.dp))
            if (picked != null) Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp).clip(CircleShape).background(if (picked) AccentFill else Color(0xB3FFFFFF))
                    .border(1.5.dp, if (picked) AccentFill else Color(0xFF5A5A66), CircleShape), contentAlignment = Alignment.Center,
            ) { if (picked) Text("✓", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
        Text("$number", color = if (current) TextPrimary else TextSecondary, fontSize = 11.sp)
    }
}

// ================================================================ rekaman (NT-09)

class PlaybackState(val recordingId: String? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

@Composable
fun RecordPanel(
    recordings: List<Recording>,
    recordingNow: Boolean,
    recordingElapsed: Long,
    playback: PlaybackState,
    tapToPlay: Boolean,
    follow: Boolean,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onPlay: (Recording) -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onTapToPlay: (Boolean) -> Unit,
    onFollow: (Boolean) -> Unit,
    onDelete: (Recording) -> Unit,
    speed: Float = 1f,
    onSkip: (Long) -> Unit = {},
    onSpeed: (Float) -> Unit = {},
    skipSilence: Boolean = false,
    /** Lama bagian hening di rekaman yang diputar; null = masih dicari. */
    quietMs: Long? = null,
    onSkipSilence: (Boolean) -> Unit = {},
    onImport: (() -> Unit)? = null,
    transcriptSlot: @Composable (Recording) -> Unit = {},
) {
    var deleting by remember { mutableStateOf<Recording?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(tr("Rekaman suara"))
        if (recordingNow) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(RecordingDot))
                Spacer(Modifier.width(8.dp))
                Text(tr("Merekam %1\$s", formatMs(recordingElapsed)), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                ToolButton(tr("Berhenti"), selected = true, onClick = onStop)
            }
            Text(tr("Tulisan yang dibuat sekarang tersambung ke rekaman. Rekaman tetap jalan saat layar terkunci."), color = TextSecondary, fontSize = 11.sp)
        } else {
            ToolButton(tr("● Mulai rekam"), Modifier.fillMaxWidth(), selected = true, onClick = onRecord)
            if (onImport != null) {
                ToolButton(tr("Impor audio…"), Modifier.fillMaxWidth(), onClick = onImport)
                if (recordings.isEmpty()) Text(tr("Rekaman dari HP lain, WhatsApp, atau MP3. Bisa ditranskrip seperti rekaman biasa."), color = TextSecondary, fontSize = 11.sp)
            }
        }
        SwitchRow(tr("Ketuk tulisan untuk memutar rekamannya"), tapToPlay, onTapToPlay)
        SwitchRow(tr("Saat diputar, sorot tulisan dan ikuti halamannya"), follow, onFollow)
        if (recordings.isEmpty()) Text(tr("Belum ada rekaman di buku ini."), color = TextSecondary, fontSize = 12.sp)
        recordings.asReversed().forEach { r ->
            val active = playback.recordingId == r.id
            // Bingkai, bukan latar: tombol di dalamnya tetap terlihat sebagai tombol.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, if (active) Accent else ChromeBorder, RoundedCornerShape(12.dp)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.label, color = TextPrimary, fontSize = 13.sp)
                        if (r.durationMs > 0) Text(formatMs(r.durationMs), color = TextSecondary, fontSize = 11.sp)
                    }
                    if (active && playback.playing) ToolButton(tr("Jeda"), onClick = onPause) else ToolButton(tr("Putar")) { onPlay(r) }
                    TextButton(onClick = { deleting = r }) { Text(tr("Hapus")) }
                }
                if (active && playback.durationMs > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatMs(playback.positionMs), color = TextSecondary, fontSize = 11.sp)
                        Slider(
                            value = (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f),
                            onValueChange = { onSeek((it * playback.durationMs).toLong()) },
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        Text(formatMs(playback.durationMs), color = TextSecondary, fontSize = 11.sp)
                    }
                    PlaybackControls(speed, onSkip, onSpeed, skipSilence, quietMs, onSkipSilence)
                    if (speed != 1f && playback.playing) Text(tr("Sisa %1\$s pada kecepatan ini",
                        formatMs(com.drawpaint.app.data.Playback.remaining(playback.positionMs, playback.durationMs, speed))), color = TextSecondary, fontSize = 11.sp)
                }
                transcriptSlot(r)
            }
        }
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Hapus rekaman?")) },
            text = { Text(tr("\"%1\$s\" dan sambungannya ke tulisan dihapus. Tulisan tetap ada.", r.label)) },
            confirmButton = { TextButton(onClick = { deleting = null; onDelete(r) }) { Text(tr("Hapus")) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Batal")) } },
        )
    }
}

// ================================================================ jendela zoom (NT-10)

/**
 * Pratinjau seluruh halaman dengan kotak zoom. Ketuk untuk memindah kotak;
 * menulis dilakukan di canvas di bawahnya yang menampilkan isi kotak dalam ukuran besar.
 */
@Composable
fun ZoomOverview(
    page: Bitmap?,
    docW: Int,
    docH: Int,
    box: FloatArray,
    paperColor: Int,
    autoAdvance: Boolean,
    zoom: Float,
    modifier: Modifier,
    onMoveTo: (Float, Float) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onNewLine: () -> Unit,
    onAutoAdvance: (Boolean) -> Unit,
    onZoom: (Float) -> Unit,
    onClose: () -> Unit,
) {
    Row(modifier.background(ChromeColor).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
            if (docW > 0 && docH > 0) {
                Box(Modifier.aspectRatio(docW / docH.toFloat(), matchHeightConstraintsFirst = true).background(Color(paperColor))) {
                    page?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                    Canvas(Modifier.fillMaxSize().pointerInput(docW, docH) {
                        detectTapGestures { p -> onMoveTo(p.x / size.width * docW, p.y / size.height * docH) }
                    }) {
                        val sx = size.width / docW; val sy = size.height / docH
                        drawRect(Accent.copy(alpha = 0.2f), Offset(box[0] * sx, box[1] * sy), Size((box[2] - box[0]) * sx, (box[3] - box[1]) * sy))
                        drawRect(Accent, Offset(box[0] * sx, box[1] * sy), Size((box[2] - box[0]) * sx, (box[3] - box[1]) * sy),
                            style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }
        Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Jendela zoom"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton("◀", Modifier.weight(1f), onClick = onPrev)
                ToolButton("▶", Modifier.weight(1f), onClick = onNext)
            }
            ToolButton(tr("↵ Baris baru"), Modifier.fillMaxWidth(), onClick = onNewLine)
            Text(tr("Perbesaran %1\$s×", String.format(Locale.US, "%.1f", zoom)), color = TextSecondary, fontSize = 11.sp)
            Slider(zoom, onZoom, valueRange = 1.5f..6f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Geser otomatis"), color = TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(autoAdvance, onAutoAdvance)
            }
            ToolButton(tr("Tutup"), Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}

// ================================================================ buku baru (NT-01)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewNotebookDialog(defaultName: String, store: ArtworkStore, onDismiss: () -> Unit, onCreate: (String, PaperSpec, template: String) -> Unit) {
    var name by remember { mutableStateOf(defaultName) }
    var paper by remember { mutableStateOf(PaperSpec()) }
    var reload by remember { mutableStateOf(0) }
    val templates by produceState(emptyList<PageTemplate>(), reload) { value = withContext(Dispatchers.IO) { PageTemplates(store).list() } }
    var template by remember { mutableStateOf<PageTemplate?>(null) }
    var deleting by remember { mutableStateOf<PageTemplate?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Buku catatan baru")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Nama")) })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val chosen = template
                    if (chosen == null) PaperPreview(paper, Modifier.width(90.dp)) else TemplatePreview(store, chosen, paper, Modifier.width(90.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        Text(tr("Ukuran"), fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PaperSize.entries.forEach { s ->
                                ToolButton(s.label, selected = paper.size == s) {
                                    paper = if (s.board) paper.copy(size = s, landscape = false, dpi = PaperSize.BOARD_DPI)
                                    else paper.copy(size = s, dpi = if (s == PaperSize.A3) 200 else paper.dpi.coerceIn(200, 300))
                                }
                            }
                        }
                        if (paper.size.board) Text(tr("Papan persegi 42 × 42 cm yang bisa diperluas ke kanan dan ke bawah dari panel Halaman."),
                            fontSize = 11.sp, color = TextSecondary)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ToolButton("Portrait", selected = !paper.landscape) { paper = paper.copy(landscape = false) }
                            ToolButton("Landscape", selected = paper.landscape) { paper = paper.copy(landscape = true) }
                        }
                    }
                }
                Text(tr("Pola kertas"), fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaperPattern.entries.forEach { p -> ToolButton(p.label, selected = template == null && paper.pattern == p) { paper = paper.copy(pattern = p); template = null } }
                }
                if (templates.isNotEmpty()) {
                    Text(tr("Template buatanmu"), fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Ukuran dan warna kertas mengikuti template; masih bisa diubah sesudahnya.
                        templates.forEach { t -> ToolButton("★ ${t.name}", selected = template == t) { template = t; paper = t.paper } }
                    }
                    template?.let { t -> TextButton(onClick = { deleting = t }) { Text(tr("Hapus template \"%1\$s\"", t.name), color = Danger, fontSize = 12.sp) } }
                }
                Text(tr("Warna kertas"), fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaperColor.entries.forEach { c -> ToolButton(c.label, selected = paper.color == c) { paper = paper.copy(color = c) } }
                }
                if (!paper.size.board && paper.size != PaperSize.A3) {
                    Text(tr("Kualitas"), fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolButton(tr("Standar"), selected = paper.dpi <= 200) { paper = paper.copy(dpi = 200) }
                        ToolButton(tr("Tinggi (lebih tajam saat dicetak/diekspor)"), selected = paper.dpi > 200) { paper = paper.copy(dpi = 300) }
                    }
                }
                Text("${paper.widthPx} × ${paper.heightPx} px (${paper.dpi} dpi)" + if (paper.dpi > 200) tr(" · memakai memori 2× lebih banyak") else "",
                    fontSize = 11.sp, color = TextSecondary)
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name.trim(), paper, template?.id.orEmpty()) }) { Text(tr("Buat")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Hapus template?")) },
            text = { Text(tr("Halaman yang sudah memakai \"%1\$s\" tidak berubah.", t.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null; template = null
                    scope.launch { withContext(Dispatchers.IO) { PageTemplates(store).delete(t.id) }; reload++ }
                }) { Text(tr("Hapus")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Batal")) } },
        )
    }
}

@Composable
private fun TemplatePreview(store: ArtworkStore, template: PageTemplate, paper: PaperSpec, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(null, template.id) { value = withContext(Dispatchers.IO) { PageTemplates(store).preview(template.id) } }
    Box(modifier.aspectRatio(paper.widthMm / paper.heightMm).clip(RoundedCornerShape(4.dp)).background(Color(paper.color.argb))
        .border(1.dp, ChromeBorder, RoundedCornerShape(4.dp))) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

@Composable
fun PaperPreview(paper: PaperSpec, modifier: Modifier) {
    // Template digambar dengan kode yang sama seperti halaman asli, hanya pada dpi kecil.
    val preview = paper.copy(dpi = 48)
    val bmp by produceState<Bitmap?>(null, preview) {
        value = withContext(Dispatchers.Default) { runCatching { preview.renderPattern() }.getOrNull() }
    }
    Box(modifier.aspectRatio(paper.widthMm / paper.heightMm).clip(RoundedCornerShape(4.dp)).background(Color(paper.color.argb))
        .border(1.dp, ChromeBorder, RoundedCornerShape(4.dp))) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

/** Tandai halaman untuk daftar isi: judul + tingkat (bab/subbab). */
@Composable
fun OutlineDialog(initial: String, initialLevel: Int, suggestion: String, pageNumber: Int, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    var title by remember { mutableStateOf(initial) }
    var level by remember { mutableStateOf(initialLevel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isEmpty()) tr("Tandai halaman %1\$s", pageNumber) else tr("Ubah tanda halaman %1\$s", pageNumber)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(80) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Judul di daftar isi")) })
                if (suggestion.isNotEmpty() && suggestion != title) {
                    ToolButton(tr("Pakai \"%1\$s\"", suggestion)) { title = suggestion }
                    Text(tr("Diambil dari tulisan yang sudah dikenali di halaman ini."), color = TextSecondary, fontSize = 11.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton(tr("Bab"), Modifier.weight(1f), selected = level == 0) { level = 0 }
                    ToolButton(tr("Subbab"), Modifier.weight(1f), selected = level == 1) { level = 1 }
                }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(title, level) }) { Text(tr("Simpan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

/** Pilih halaman tujuan tautan: ketik nomornya atau pilih dari daftar isi. */
@Composable
fun LinkDialog(nb: Notebook, currentIndex: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val number = text.trim().toIntOrNull()
    val valid = number != null && number in 1..nb.pages.size && number - 1 != currentIndex
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Tautkan ke halaman…")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { v -> text = v.filter { it.isDigit() }.take(4) }, singleLine = true,
                    label = { Text(tr("Nomor halaman (1–%1\$s)", nb.pages.size)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                if (text.isNotEmpty() && !valid) Text(if (number != null && number - 1 == currentIndex) tr("Itu halaman ini sendiri.") else tr("Halaman tidak ada."),
                    color = Danger, fontSize = 12.sp)
                val outline = Outline.sorted(nb).filter { nb.pages.indexOf(it.pageId) != currentIndex }
                if (outline.isNotEmpty()) {
                    Text(tr("Atau pilih dari daftar isi:"), color = TextSecondary, fontSize = 12.sp)
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        outline.forEach { e ->
                            val idx = nb.pages.indexOf(e.pageId)
                            ToolButton(tr("%1\$s · hal. %2\$s", e.title, idx + 1), Modifier.fillMaxWidth()) { onPick(idx) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onPick(number!! - 1) }) { Text(tr("Buat tautan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}

// ================================================================ print (NT-07)

/** Cetak file PDF yang sudah dibuat lewat layanan print Android. */
fun printPdf(context: Context, pdf: File, jobName: String, pageCount: Int) {
    val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    pm.print(jobName, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(PrintDocumentInfo.Builder("$jobName.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageCount).build(), true)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
            runCatching {
                FileInputStream(pdf).use { input -> FileOutputStream(dest.fileDescriptor).use { input.copyTo(it) } }
            }.onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                .onFailure { cb.onWriteFailed(it.message) }
        }
    }, null)
}

fun recordingLabel(time: Long): String = tr("Rekaman ") + SimpleDateFormat("d MMM HH.mm", com.drawpaint.app.I18n.locale).format(Date(time))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebookCard(nb: Notebook, notebooks: NotebookStore, refresh: Int, cloudLabel: String?, onClick: () -> Unit, onLongClick: () -> Unit, menu: @Composable () -> Unit) {
    val thumb by produceState<Bitmap?>(null, nb.id, nb.updatedAt, refresh, nb.locked) {
        // Buku terkunci: sampul (halaman pertama) tidak ditampilkan.
        value = if (nb.locked) null else withContext(Dispatchers.IO) { notebooks.thumbnail(nb) }
    }
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(8.dp),
    ) {
        BookCover(nb.name, thumb?.asImageBitmap(), Color(nb.paper.color.argb), nb.locked, nb.favorite)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(tr("%1\$s halaman · %2\$s", nb.pages.size, nb.paper.size.label), color = TextSecondary, fontSize = 13.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box { menu() }
        }
        val today = java.time.LocalDate.now()
        com.drawpaint.app.data.Exams.upcoming(nb.exams, today).firstOrNull()?.let { e ->
            CardLine("target", com.drawpaint.app.data.Exams.countdown(e, today), if (com.drawpaint.app.data.Exams.daysLeft(e, today) <= 7) Warning else TextSecondary)
        }
        if (nb.schedule.isNotEmpty()) CardLine("clock", ClassSchedule.summary(nb.schedule))
        if (cloudLabel != null) CardLine("cloud", cloudLabel)
        if (nb.recordings.isNotEmpty()) CardLine("record", tr("%1\$s rekaman", nb.recordings.size))
        if (nb.folder.isNotBlank()) CardLine("folder", nb.folder)
        if (nb.tags.isNotEmpty()) CardLine("tag", nb.tags.take(3).joinToString(", "))
    }
}
