package com.drawpaint.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.FocusTimer
import com.drawpaint.app.I18n
import com.drawpaint.app.data.AppRelease
import com.drawpaint.app.data.ArtworkSummary
import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.DocScanner
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.FolderNode
import com.drawpaint.app.data.Folders
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperGroup
import com.drawpaint.app.data.PaperPattern
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.RecentGroup
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.data.ShelfSort
import com.drawpaint.app.data.TextMatch
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Today
import com.drawpaint.app.data.TodayInfo
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalFocusManager

/** Lembar atau layar yang sedang terbuka di atas perpustakaan. */
private sealed interface Ask {
    data object Create : Ask
    data object Today : Ask
    data object Sketch : Ask
    class Board(val name: String) : Ask
    class Book(val draft: BookDraft) : Ask
    class Rename(val nb: Notebook) : Ask
    class RenameSketch(val s: ArtworkSummary) : Ask
    class Skin(val nb: Notebook) : Ask
    class Export(val nb: Notebook) : Ask
    class Move(val books: List<Notebook>) : Ask
    class Tags(val nb: Notebook) : Ask
    class Schedule(val nb: Notebook) : Ask
    class Dates(val nb: Notebook) : Ask
    class Delete(val books: List<Notebook>, val sketches: List<ArtworkSummary>) : Ask
    class NewFolder(val parent: String) : Ask
    /** Memasukkan buku dan papan yang sudah ada ke folder [path]. */
    class FillFolder(val path: String) : Ask
    class RenameFolder(val path: String) : Ask
    class MoveFolder(val path: String) : Ask
    class DeleteFolder(val path: String) : Ask
    class DeleteTemplate(val t: PageTemplate) : Ask
}

/** Bentuk layar: HP memakai navigasi bawah, layar sedang rel ikon, tablet panel samping penuh. */
private enum class Form { PHONE, MEDIUM, WIDE }

/** Pemilih berkas dan lembar yang dipakai bersama oleh semua bagian perpustakaan. */
@Stable
private class Shell(val lib: Library) {
    var ask by mutableStateOf<Ask?>(null)
    var drawer by mutableStateOf(false)
    var importDoc: () -> Unit = {}
    var importImage: () -> Unit = {}
    var openLayered: () -> Unit = {}
    var scan: () -> Unit = {}
    var allowNotifications: () -> Unit = {}
    /** Naik setiap kali kolom cari diminta lewat keyboard. */
    var findBook by mutableIntStateOf(0)

    val state get() = lib.state
    val data get() = lib.data ?: LibraryData()
    val folder get() = state.folder

    fun newBook(paper: PaperSpec = lib.settings.defaultPaper, template: PageTemplate? = null) {
        val names = data.books.mapTo(HashSet()) { it.name }
        val name = generateSequence(data.books.size + 1) { it + 1 }.map { tr("Catatan %1\$s", it) }.first { it !in names }
        ask = Ask.Book(BookDraft(name, template?.paper ?: paper, template = template, folder = folder))
    }

    fun newBoard() {
        val names = data.books.mapTo(HashSet()) { it.name }
        ask = Ask.Board(generateSequence(1) { it + 1 }.map { tr("Papan %1\$s", it) }.first { it !in names })
    }

    fun createOptions() = listOf(
        ShelfOption("book", tr("Buku baru")) { newBook() },
        ShelfOption("whiteboard", tr("Papan tulis"), note = tr("Ruang bebas tanpa tepi halaman")) { newBoard() },
        ShelfOption("note_add", tr("Catatan cepat")) { lib.actions.quickNote() },
        ShelfOption("sketchbook", tr("Sketsa baru")) { ask = Ask.Sketch },
        ShelfOption("folder_add", tr("Folder baru")) { ask = Ask.NewFolder(folder) },
        ShelfOption("pdf", tr("Impor PDF, PowerPoint, Word"), note = tr("Juga buku berformat Prima-Notes")) { importDoc() },
        ShelfOption("image_add", tr("Impor gambar")) { importImage() },
        ShelfOption("scan", tr("Pindai dokumen")) { scan() },
        ShelfOption("layers", tr("Buka PSD atau ORA")) { openLayered() },
        ShelfOption("link", tr("Gabung lewat undangan")) { lib.actions.join() },
    )

    fun bookOptions(nb: Notebook) = listOfNotNull(
        ShelfOption("star", if (nb.favorite) tr("Hapus dari favorit") else tr("Jadikan favorit")) { lib.favorite(listOf(nb)) },
        ShelfOption("rename", tr("Ganti nama")) { ask = Ask.Rename(nb) },
        ShelfOption("palette", tr("Ganti sampul")) { ask = Ask.Skin(nb) },
        ShelfOption("copy", tr("Gandakan")) { lib.duplicate(nb) },
        ShelfOption("whiteboard", tr("Salin jadi papan tulis"), note = tr("Semua halamannya berjajar di satu ruang")) { lib.unlocked(nb) { lib.toBoard(nb) } }.takeIf { !nb.paper.size.open },
        ShelfOption("folder", tr("Pindahkan ke folder")) { ask = Ask.Move(listOf(nb)) },
        ShelfOption("tag", tr("Atur tag")) { ask = Ask.Tags(nb) },
        ShelfOption("clock", tr("Jadwal mingguan")) { ask = Ask.Schedule(nb) },
        ShelfOption("target", tr("Tanggal penting")) { ask = Ask.Dates(nb) },
        ShelfOption("share", tr("Bagikan & kolaborasi")) { lib.actions.share(nb) },
        ShelfOption("export", tr("Ekspor")) { lib.unlocked(nb) { ask = Ask.Export(nb) } },
        ShelfOption("lock", if (nb.locked) tr("Buka kunci buku") else tr("Kunci buku")) { lib.toggleLock(nb) },
        ShelfOption("select_many", tr("Pilih beberapa")) { state.picked = setOf("b:${nb.id}") },
        ShelfOption("delete", tr("Hapus"), danger = true) { ask = Ask.Delete(listOf(nb), emptyList()) },
    )

    fun sketchOptions(s: ArtworkSummary) = listOf(
        ShelfOption("rename", tr("Ganti nama")) { ask = Ask.RenameSketch(s) },
        ShelfOption("copy", tr("Gandakan")) { lib.duplicate(s) },
        ShelfOption("export", tr("Ekspor")) { lib.actions.exportSketch(s.id) },
        ShelfOption("select_many", tr("Pilih beberapa")) { state.picked = setOf("s:${s.id}") },
        ShelfOption("delete", tr("Hapus"), danger = true) { ask = Ask.Delete(emptyList(), listOf(s)) },
    )

    /** Yang bisa ditambahkan ke folder [path] yang sedang dibuka. */
    fun fillOptions(path: String) = listOfNotNull(
        ShelfOption("book", tr("Buku baru")) { newBook() },
        ShelfOption("whiteboard", tr("Papan tulis"), note = tr("Ruang bebas tanpa tepi halaman")) { newBoard() },
        ShelfOption("notes", tr("Masukkan yang sudah ada")) { ask = Ask.FillFolder(path) }.takeIf { outside(path).isNotEmpty() },
        ShelfOption("folder_add", tr("Folder baru di dalamnya")) { ask = Ask.NewFolder(path) }.takeIf { Folders.depth(path) < Folders.MAX_DEPTH },
    )

    /** Buku dan papan yang belum langsung di dalam folder [path]. */
    fun outside(path: String) = data.books.filter { Folders.normalize(it.folder) != path }.sortedByDescending(data::touched)

    fun folderOptions(path: String) = listOfNotNull(
        ShelfOption("rename", tr("Ganti nama")) { ask = Ask.RenameFolder(path) },
        ShelfOption("folder", tr("Pindahkan ke folder")) { ask = Ask.MoveFolder(path) },
        ShelfOption("folder_add", tr("Folder baru di dalamnya")) { ask = Ask.NewFolder(path) }.takeIf { Folders.depth(path) < Folders.MAX_DEPTH },
        ShelfOption("delete", tr("Hapus folder"), danger = true) { ask = Ask.DeleteFolder(path) },
    )
}

@Composable
private fun rememberShell(lib: Library): Shell {
    val sh = remember(lib) { Shell(lib) }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(lib::sketchFromImage) }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(lib::importAny) }
    val layered = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(lib::openLayered) }
    // Hasil pindaian kamera berupa PDF, jadi masuk lewat jalan yang sama dengan impor.
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> DocScanner.pdf(r.data)?.let { lib.actions.importDoc(it, DocScanner.defaultName(), lib.state.folder) } }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) lib.toast(tr("Izin notifikasi ditolak, jadi pengingat jadwal tidak akan muncul")) }
    sh.importImage = { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    sh.importDoc = { docs.launch(DocImport.MIME + "application/zip") }
    sh.openLayered = { layered.launch(arrayOf("*/*")) }
    sh.scan = { DocScanner.start(lib.context, { scanner.launch(IntentSenderRequest.Builder(it).build()) }, lib::toast) }
    sh.allowNotifications = { notify.launch(Manifest.permission.POST_NOTIFICATIONS) }
    return sh
}

/** Item yang tampil di sebuah tempat atau hasil pencarian. */
private class Listing(
    val folders: List<FolderNode> = emptyList(), val books: List<Notebook> = emptyList(), val sketches: List<ArtworkSummary> = emptyList(), val tags: List<Pair<String, Int>> = emptyList(),
) {
    val keys get() = books.map { "b:${it.id}" } + sketches.map { "s:${it.id}" }
    val empty get() = folders.isEmpty() && books.isEmpty() && sketches.isEmpty() && tags.isEmpty()
}

private fun listing(d: LibraryData, place: Place, query: String, sort: ShelfSort): Listing {
    val sketches = d.sketches.sortedWith(Shelf.order(sort, ArtworkSummary::name, ArtworkSummary::updatedAt, ArtworkSummary::createdAt))
    if (query.isNotBlank()) {
        val q = TextMatch.normalize(query)
        return Listing(d.folders.filter { q in TextMatch.normalize(it.name) }, Shelf.apply(d.books, ShelfFilter.All, sort, query), sketches.filter { q in TextMatch.normalize(it.name) },
            d.tags.filter { q.removePrefix("#") in it.first })
    }
    return when (place) {
        Place.Recent -> Listing(books = d.books.sortedByDescending(d::touched), sketches = d.sketches.sortedByDescending { it.updatedAt })
        Place.Sketches -> Listing(sketches = sketches)
        is Place.Folder -> Listing(d.folders.filter { Folders.parent(it.path) == place.path && it.path != place.path }, Shelf.apply(d.books, ShelfFilter.Folder(place.path), sort))
        else -> place.filter?.let { Listing(books = Shelf.apply(d.books, it, sort)) } ?: Listing()
    }
}

/** Beranda dan rak Prima-Notes. */
@Composable
internal fun LibraryScreen(lib: Library, host: SettingsHost, external: Int, unread: Int, release: AppRelease?, /** Null = AI-nya tidak aktif. */ onAsk: ((String) -> Unit)?, onReleaseClosed: () -> Unit) {
    val sh = rememberShell(lib)
    val s = lib.state
    LaunchedEffect(lib.version, external) { lib.load() }
    LaunchedEffect(s.visits) { sh.drawer = false }
    BackHandler(sh.drawer || s.canGoBack) { if (sh.drawer) sh.drawer = false else s.back() }
    val focus = LocalFocusManager.current
    ListenShortcuts(library = true) { k ->
        when (k) {
            Shortcut.NEW_BOOK -> sh.newBook()
            Shortcut.FIND_BOOK -> sh.findBook++
            Shortcut.CANCEL -> if (sh.drawer) sh.drawer = false else if (s.query.isNotEmpty() || s.canGoBack) s.back() else focus.clearFocus()
            else -> return@ListenShortcuts false
        }
        true
    }

    // Papan ketik tidak mengubah susunannya: ukuran diambil sebelum ruangnya dikurangi.
    BoxWithConstraints(Modifier.fillMaxSize().background(AppBackground).enterFade()) {
        val form = when { maxWidth < 600.dp -> Form.PHONE; maxWidth >= 840.dp && maxHeight >= 520.dp -> Form.WIDE; else -> Form.MEDIUM }
        val full = form == Form.WIDE && s.sidebar
        val paneWidth = maxWidth - when { form == Form.PHONE -> 0.dp; full -> SIDEBAR; else -> 88.dp }
        val data = lib.data
        Column(Modifier.fillMaxSize().keyboardPadding()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (full) Sidebar(lib, sh.data, { sh.ask = Ask.NewFolder("") }, { s.openSidebar(false) }, Modifier.width(SIDEBAR))
                else if (form != Form.PHONE) Rail(lib, { if (form == Form.WIDE) s.openSidebar(true) else sh.drawer = true })
                if (form != Form.PHONE) Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeBorder))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val shown = remember(data, s.place, s.query, s.sort) { listing(sh.data, s.place, s.query, s.sort) }
                    // Pengaturan punya judul dan tombol kembali sendiri.
                    if (s.picked != null) PickBar(sh, shown, form) else if (s.place != Place.Settings || s.query.isNotBlank()) TopBar(sh, form, unread, onAsk)
                    if (data == null) Box(Modifier.fillMaxSize()) // Sebentar; jangan sempat menampilkan "belum ada".
                    else key(if (s.query.isBlank()) s.place else SEARCH) {
                        Box(Modifier.weight(1f).fillMaxWidth().enterFade(Motion.SELECT)) {
                            when {
                                s.query.isNotBlank() -> SearchPane(sh, data, shown, form, paneWidth, onAsk)
                                s.place == Place.Home -> HomePane(sh, data, form, paneWidth, unread, release, onReleaseClosed)
                                s.place == Place.Templates -> TemplatesPane(sh, form, paneWidth)
                                s.place == Place.Tasks -> TasksPane(lib.store, data.books, data.links, side(form), lib.actions.openPlace)
                                s.place == Place.Trash -> TrashPane(lib.store, lib.cloud, Modifier.padding(horizontal = side(form))) { lib.refresh() }
                                s.place == Place.Settings -> SettingsPane(host, Modifier.fillMaxSize())
                                s.place == Place.Browse -> BrowsePane(lib, data) { sh.ask = Ask.NewFolder("") }
                                else -> ShelfPane(sh, data, shown, form, paneWidth)
                            }
                        }
                    }
                }
            }
            if (form == Form.PHONE) BottomNav(lib, { sh.ask = Ask.Create })
        }
        if (form != Form.PHONE) Drawer(sh)
        lib.busy?.let { Busy(it) }
    }
    Sheets(sh)
}

private val SIDEBAR = 264.dp
private const val SEARCH = "cari"
private fun side(form: Form) = if (form == Form.PHONE) 16.dp else 28.dp

/** Panel samping yang muncul di atas isi (layar sedang). */
@Composable
private fun Drawer(sh: Shell) {
    val t by animateFloatAsState(if (sh.drawer) 1f else 0f, soft(Motion.PANEL), label = "laci")
    if (t == 0f) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f * t)).pointerInput(Unit) { detectTapGestures { sh.drawer = false } }) {
        Sidebar(sh.lib, sh.data, { sh.ask = Ask.NewFolder("") }, { sh.drawer = false }, Modifier.width(300.dp).graphicsLayer { translationX = (t - 1f) * size.width }.pointerInput(Unit) { detectTapGestures { } })
    }
}

/** Pekerjaan yang harus ditunggu. */
@Composable
internal fun Busy(text: String) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
        Row(Modifier.padding(24.dp).floating(Radii.card, 16.dp).padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 3.dp)
            Text(text, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

// ================================================================ bar atas

@Composable
private fun TopBar(sh: Shell, form: Form, unread: Int, onAsk: ((String) -> Unit)?) {
    val s = sh.state
    val signedIn = sh.lib.cloud.account.user.collectAsState().value != null
    Row(Modifier.fillMaxWidth().height(if (form == Form.PHONE) 64.dp else 76.dp).padding(horizontal = if (form == Form.PHONE) 12.dp else 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (form == Form.PHONE) {
            if (s.place == Place.Home || s.place == Place.All || s.place == Place.Sketches || s.place == Place.Browse) BrandMark(Modifier.padding(start = 4.dp, end = 4.dp), 34.dp)
            else IconBtn("back", tr("Kembali"), { s.back() })
        }
        Box(Modifier.weight(1f)) {
            SearchField(s.query, { s.query = it.take(60) }, tr("Cari buku, folder, atau tag"), Modifier.widthIn(max = if (form == Form.PHONE) Dp.Unspecified else 460.dp).fillMaxWidth(), refocus = sh.findBook,
                onSearch = { if (s.query.isNotBlank()) sh.lib.actions.searchInside(s.query.trim()) })
        }
        if (onAsk != null) IconBtn("ask", tr("Tanya catatanku"), { onAsk("") })
        if (signedIn) IconBtn("bell", if (unread > 0) tr("Notifikasi (%1\$s)", unread) else tr("Notifikasi"), sh.lib.actions.alerts, badge = unread)
        if (form != Form.PHONE) {
            var menu by remember { mutableStateOf(false) }
            Box {
                AppButton(tr("Baru"), { menu = true }, icon = "add")
                IconMenu(menu, sh.createOptions()) { menu = false }
            }
        }
    }
}

/** Menggantikan bar atas selama memilih beberapa item. */
@Composable
private fun PickBar(sh: Shell, l: Listing, form: Form) {
    val s = sh.state
    val picked = s.picked.orEmpty()
    val books = sh.data.books.filter { "b:${it.id}" in picked }; val sketches = sh.data.sketches.filter { "s:${it.id}" in picked }
    val all = l.keys
    Row(Modifier.fillMaxWidth().height(if (form == Form.PHONE) 64.dp else 76.dp).background(AccentSelected).padding(horizontal = if (form == Form.PHONE) 4.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn("close", tr("Selesai memilih"), { s.picked = null })
        Text(tr("%1\$s dipilih", picked.size), color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        val whole = all.isNotEmpty() && picked.containsAll(all)
        IconBtn("select_many", if (whole) tr("Batalkan semua") else tr("Pilih semua"), { s.picked = if (whole) emptySet() else all.toSet() }, selected = whole)
        IconBtn("folder", tr("Pindahkan ke folder"), { sh.ask = Ask.Move(books) }, enabled = books.isNotEmpty() && sketches.isEmpty())
        IconBtn("star", tr("Favorit"), { sh.lib.favorite(books); s.picked = null }, enabled = books.isNotEmpty() && sketches.isEmpty())
        IconBtn("delete", tr("Hapus"), { sh.ask = Ask.Delete(books, sketches) }, enabled = picked.isNotEmpty(), tint = if (picked.isNotEmpty()) Danger else null)
    }
}

// ================================================================ rak

private val GAP = 8.dp
private fun columns(width: Dp, min: Dp) = maxOf(2, ((width + GAP) / (min + GAP)).toInt())
private fun LazyGridScope.full(key: Any, content: @Composable LazyGridItemScope.() -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }, content = content)

/** Tombol ⋮ di kartu beserta menunya; menu yang sama dibuka dengan menahan kartunya. */
@Composable
private fun Dots(name: String, open: Boolean, onOpen: (Boolean) -> Unit, options: () -> List<ShelfOption>) {
    Box {
        IconBtn("dots", tr("Menu %1\$s", name), { onOpen(true) }, size = 40.dp, iconSize = 18.dp, tint = TextSecondary)
        if (open) IconMenu(true, options()) { onOpen(false) }
    }
}

@Composable
private fun LazyGridItemScope.BookItem(sh: Shell, d: LibraryData, nb: Notebook, list: Boolean, detail: String? = null) {
    val s = sh.state
    val key = "b:${nb.id}"
    var menu by remember { mutableStateOf(false) }
    val picked = s.picked?.let { key in it }
    val click = { if (s.picked != null) s.toggle(key) else sh.lib.actions.openBook(nb, null) }
    val long = { if (s.picked != null) s.toggle(key) else menu = true }
    val dots = @Composable { Dots(nb.name, menu, { menu = it }) { sh.bookOptions(nb) } }
    if (list) BookRow(nb, sh.lib.store, d.links[nb.id], picked, click, long, Modifier.animateItem(), dots, detail)
    else BookCard(nb, sh.lib.store, d.links[nb.id], picked, click, long, Modifier.animateItem(), dots, detail)
}

@Composable
private fun LazyGridItemScope.SketchItem(sh: Shell, a: ArtworkSummary, list: Boolean) {
    val s = sh.state
    val key = "s:${a.id}"
    var menu by remember { mutableStateOf(false) }
    val picked = s.picked?.let { key in it }
    val click = { if (s.picked != null) s.toggle(key) else sh.lib.actions.openSketch(a.id, null) }
    val long = { if (s.picked != null) s.toggle(key) else menu = true }
    val dots = @Composable { Dots(a.name, menu, { menu = it }) { sh.sketchOptions(a) } }
    if (list) SketchRow(a, picked, click, long, Modifier.animateItem(), dots) else SketchCard(a, picked, click, long, Modifier.animateItem(), dots)
}

@Composable
private fun FolderItem(sh: Shell, d: LibraryData, f: FolderNode, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val inside = remember(d, f) { d.books.filter { Folders.isUnder(Folders.normalize(it.folder), f.path) }.sortedByDescending(d::touched) }
    val covers = remember(inside) { inside.take(3).map(Covers::of) }
    val boards = remember(inside) { inside.count { it.isBoard } }
    val sub = remember(d, f) { d.folderPaths.count { Folders.parent(it) == f.path } }
    FolderCard(f, covers, boards, sub, { sh.state.go(Place.Folder(f.path)) }, { menu = true }, modifier) { Dots(f.name, menu, { menu = it }) { sh.folderOptions(f.path) } }
}

/** Baris-baris kartu folder selebar layar; jumlah kolomnya terpisah dari kolom buku. */
@Composable
private fun FolderRows(sh: Shell, d: LibraryData, folders: List<FolderNode>, width: Dp, rows: Int = Int.MAX_VALUE) {
    val cols = maxOf(1, ((width + 12.dp) / (232.dp + 12.dp)).toInt())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        folders.take(if (rows == Int.MAX_VALUE) folders.size else cols * rows).chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { f -> key(f.path) { FolderItem(sh, d, f, Modifier.weight(1f)) } }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Judul tempat, jumlah isinya, dan pilihan tampilan. */
@Composable
private fun PlaceHead(sh: Shell, l: Listing, form: Form) {
    val s = sh.state
    val place = s.place
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (place is Place.Folder) Crumbs(sh, place.path)
        val boards = l.books.count { it.isBoard }
        val count = listOfNotNull(tr("%1\$s folder", l.folders.size).takeIf { l.folders.isNotEmpty() }, booksAndBoards(l.books.size - boards, boards).ifEmpty { null },
            tr("%1\$s sketsa", l.sketches.size).takeIf { l.sketches.isNotEmpty() }).joinToString(" · ")
        val tools: @Composable () -> Unit = {
            if (place != Place.Recent) SortButton(s.sort, s::sortBy)
            IconBtn(if (s.list) "grid" else "list", if (s.list) tr("Tampilkan sebagai sampul") else tr("Tampilkan sebagai daftar"), { s.showList(!s.list) }, tint = TextSecondary)
            if (l.books.isNotEmpty() || l.sketches.isNotEmpty()) IconBtn("select_many", tr("Pilih beberapa"), { s.picked = emptySet() }, tint = TextSecondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(place.title, color = TextPrimary, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (count.isNotEmpty()) Text(count, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (place is Place.Folder) {
                var add by remember { mutableStateOf(false) }
                if (!l.empty) Box { AppButton(tr("Tambah"), { add = true }, kind = ButtonKind.TEXT, icon = "add", height = 44.dp); IconMenu(add, sh.fillOptions(place.path)) { add = false } }
                var menu by remember { mutableStateOf(false) }
                Box { IconBtn("dots", tr("Menu %1\$s", place.title), { menu = true }, tint = TextSecondary); IconMenu(menu, sh.folderOptions(place.path)) { menu = false } }
            }
            if (form != Form.PHONE && !l.empty) tools()
        }
        // HP: pilihan tampilan di baris sendiri supaya judulnya tidak terjepit.
        if (form == Form.PHONE && !l.empty) Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) { tools() }
    }
}

@Composable
private fun SortButton(sort: ShelfSort, onSort: (ShelfSort) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        AppButton(sort.label, { menu = true }, kind = ButtonKind.TEXT, icon = "sort", height = 44.dp)
        IconMenu(menu, ShelfSort.entries.map { v -> ShelfOption(when (v) { ShelfSort.RECENT -> "clock"; ShelfSort.NAME -> "text"; ShelfSort.CREATED -> "today" }, v.label, selected = v == sort) { onSort(v) } }) { menu = false }
    }
}

/** Remah roti: semua folder di atas folder yang sedang dibuka. */
@Composable
private fun Crumbs(sh: Shell, path: String) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        val up = Folders.trail(path).dropLast(1)
        (listOf(null) + up).forEach { p ->
            AppButton(if (p == null) tr("Semua catatan") else Folders.name(p), { sh.state.go(if (p == null) Place.All else Place.Folder(p)) }, kind = ButtonKind.TEXT, height = 36.dp)
            Icon(ToolIcons.of("next"), null, Modifier.size(14.dp), tint = TextSecondary)
        }
    }
}

@Composable
private fun ShelfPane(sh: Shell, d: LibraryData, l: Listing, form: Form, width: Dp) {
    val s = sh.state
    val side = side(form)
    val inner = width - side * 2
    val cols = if (s.list) 1 else columns(inner, CARD)
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), s.grid(s.place), PaddingValues(side, 4.dp, side, 40.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(if (s.list) 2.dp else GAP)) {
        full("judul") { PlaceHead(sh, l, form) }
        if (l.folders.isNotEmpty()) full("folder") { Box(Modifier.padding(bottom = 12.dp)) { FolderRows(sh, d, l.folders, inner) } }
        if (s.place == Place.Recent) {
            val today = LocalDate.now()
            val mixed: List<Pair<Long, Any>> = (l.books.map { d.touched(it) to it } + l.sketches.map { it.updatedAt to it }).sortedByDescending { it.first }
            mixed.groupBy { RecentGroup.of(it.first, today) }.forEach { (g, group) ->
                full("g:${g.name}") { SectionHeader(g.label, Modifier.padding(top = 8.dp)) }
                items(group.map { it.second }, key = { if (it is Notebook) "b:${it.id}" else "s:${(it as ArtworkSummary).id}" }) {
                    if (it is Notebook) BookItem(sh, d, it, s.list, ago(d.touched(it))) else SketchItem(sh, it as ArtworkSummary, s.list)
                }
            }
        } else {
            items(l.books, key = { "b:${it.id}" }) { BookItem(sh, d, it, s.list) }
            items(l.sketches, key = { "s:${it.id}" }) { SketchItem(sh, it, s.list) }
        }
        if (l.empty) full("kosong") { Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { EmptyPlace(sh) } }
    }
}

private val CARD = 150.dp

@Composable
private fun EmptyPlace(sh: Shell) {
    when (val p = sh.state.place) {
        Place.Sketches -> EmptyState("sketchbook", tr("Belum ada sketsa"), tr("Sketsa memakai kanvas bebas dengan layer, kuas, isi warna, dan alat lukis lainnya.")) {
            AppButton(tr("Sketsa baru"), { sh.ask = Ask.Sketch }, icon = "add")
            AppButton(tr("Dari gambar"), { sh.importImage() }, kind = ButtonKind.OUTLINE)
        }
        Place.Favorites -> EmptyState("star", tr("Belum ada favorit"), tr("Tandai buku yang sering dibuka lewat menu di kartunya. Buku itu tampil di sini dan di depan rak."))
        Place.Documents -> EmptyState("pdf", tr("Belum ada dokumen"), tr("PDF, PowerPoint, Word, dan hasil pindai yang diimpor bisa langsung ditulisi.")) {
            AppButton(tr("Impor dokumen"), { sh.importDoc() }, icon = "import")
            AppButton(tr("Pindai"), { sh.scan() }, kind = ButtonKind.OUTLINE, icon = "scan")
        }
        is Place.Folder -> EmptyState("folder_open", tr("Folder ini masih kosong"), tr("Isi dengan buku catatan, papan tulis, atau yang sudah ada di rak.")) {
            AppButton(tr("Buku baru"), { sh.newBook() }, icon = "book")
            AppButton(tr("Papan tulis"), { sh.newBoard() }, kind = ButtonKind.OUTLINE, icon = "whiteboard")
            if (sh.outside(p.path).isNotEmpty()) AppButton(tr("Masukkan yang sudah ada"), { sh.ask = Ask.FillFolder(p.path) }, kind = ButtonKind.TEXT, icon = "notes")
        }
        Place.Boards -> EmptyState("whiteboard", tr("Belum ada papan tulis"), tr("Ruang tanpa batas untuk menulis, menempel gambar, dan menyambung ide. Tidak ada tepi halaman.")) { AppButton(tr("Papan tulis baru"), { sh.newBoard() }, icon = "add") }
        is Place.Tag -> EmptyState("tag", tr("Tidak ada buku dengan tag ini"), tr("Tag \"%1\$s\" sudah tidak dipakai.", p.name))
        else -> FirstBook(sh)
    }
}

@Composable
private fun FirstBook(sh: Shell) = EmptyState("book", tr("Mulai buku pertamamu"), tr("Pilih sampul dan kertasnya, lalu mulai menulis. Buku contoh menunjukkan apa saja yang bisa dilakukan.")) {
    AppButton(tr("Buat buku"), { sh.newBook() }, icon = "add")
    AppButton(tr("Lihat contoh"), { sh.lib.sample() }, kind = ButtonKind.OUTLINE)
}

// ================================================================ cari

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchPane(sh: Shell, d: LibraryData, l: Listing, form: Form, width: Dp, onAsk: ((String) -> Unit)?) {
    val s = sh.state
    val side = side(form)
    val cols = if (s.list) 1 else columns(width - side * 2, CARD)
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), contentPadding = PaddingValues(side, 4.dp, side, 40.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(if (s.list) 2.dp else GAP)) {
        if (d.books.isNotEmpty()) full("isi") {
            Column(Modifier.padding(bottom = 8.dp).clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card).padding(4.dp)) {
                InfoRow("search", tr("Cari \"%1\$s\" di isi catatan", s.query.trim()), tr("Tulisan tangan, PDF, gambar, dan transkrip"), { sh.lib.actions.searchInside(s.query.trim()) })
                if (onAsk != null) InfoRow("ask", tr("Tanya \"%1\$s\" ke catatanmu", s.query.trim()), tr("Dijawab AI dari halaman yang kamu setujui"), { onAsk(s.query.trim()) })
            }
        }
        if (l.tags.isNotEmpty()) full("tag") {
            FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                l.tags.take(12).forEach { (t, n) -> Choice("#$t", false, { s.go(Place.Tag(t)) }, note = tr("%1\$s buku", n)) }
            }
        }
        if (l.folders.isNotEmpty()) { full("hf") { SectionHeader(trMany("Folder")) }; full("folder") { FolderRows(sh, d, l.folders, width - side * 2) } }
        if (l.books.isNotEmpty()) { full("hb") { SectionHeader(tr("Buku")) }; items(l.books, key = { "b:${it.id}" }) { BookItem(sh, d, it, s.list) } }
        if (l.sketches.isNotEmpty()) { full("hs") { SectionHeader(trMany("Sketsa")) }; items(l.sketches, key = { "s:${it.id}" }) { SketchItem(sh, it, s.list) } }
        if (l.empty) full("kosong") { Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
            EmptyState("search", tr("Tidak ada judul yang cocok"), tr("Coba kata lain, atau cari di dalam isi catatan."))
        } }
    }
}

// ================================================================ beranda

private fun greeting(time: LocalTime) = when (time.hour) { in 4..10 -> tr("Selamat pagi"); in 11..14 -> tr("Selamat siang"); in 15..17 -> tr("Selamat sore"); else -> tr("Selamat malam") }

@Composable
private fun HomePane(sh: Shell, d: LibraryData, form: Form, width: Dp, unread: Int, release: AppRelease?, onReleaseClosed: () -> Unit) {
    val lib = sh.lib; val s = sh.state
    val side = side(form)
    val inner = width - side * 2
    val cols = columns(inner, CARD)
    val wide = inner >= 720.dp
    val user = lib.cloud.account.user.collectAsState().value
    val today = if (d.books.isEmpty()) null else rememberToday(d.books, lib.notebooks, lib.version)
    val favorites = remember(d) { d.books.filter { it.favorite }.sortedByDescending(d::touched) }
    val recent = remember(d) { d.books.sortedByDescending(d::touched) }
    val top = remember(d) { d.folders.filter { it.depth == 1 } }
    var allFolders by remember { mutableStateOf(false) }
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), s.grid(Place.Home), PaddingValues(side, 4.dp, side, 40.dp), horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(GAP)) {
        full("salam") {
            Column(Modifier.padding(bottom = 12.dp)) {
                val hello = greeting(LocalTime.now())
                Text(if (user != null) "$hello, ${user.name.substringBefore(' ')}" else hello, color = TextPrimary, style = if (form == Form.PHONE) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge)
                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", I18n.locale)), color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        full("cepat") { QuickStart(sh, if (wide) 8 else 4) }
        if (release != null || unread > 0) full("kabar") {
            Column(Modifier.padding(top = 8.dp).clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card).padding(4.dp)) {
                if (release != null) InfoRow("import", tr("Versi baru %1\$s tersedia", release.name), release.notes.ifEmpty { tr("Ketuk untuk mengunduh. Catatanmu tetap aman.") }, {
                    runCatching { lib.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.url))) }.onFailure { lib.toast(tr("Tidak ada browser untuk membuka halaman unduhan")) }
                }, onClose = onReleaseClosed)
                if (unread > 0) InfoRow("comments", tr("%1\$s komentar baru", unread), tr("Dari buku bersama"), lib.actions.alerts)
            }
        }
        if (d.books.isEmpty() && d.sketches.isEmpty()) {
            full("kosong") { Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) { FirstBook(sh) } }
            return@LazyVerticalGrid
        }
        val last = d.current
        if (last != null) full("lanjut") {
            val index = d.lastPages[last.id]?.indexIn(last) ?: 0
            val go: @Composable (Modifier) -> Unit = { m -> ContinueCard(last, index, d.lastPages[last.id]?.at, lib.store, { lib.actions.openBook(last, null) }, m) }
            if (wide) Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                go(Modifier.weight(1.15f).fillMaxHeight()); TodayCard(sh, today, Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { go(Modifier.fillMaxWidth()); TodayCard(sh, today, Modifier.fillMaxWidth()) }
        }
        if (favorites.isNotEmpty()) {
            full("h-fav") { SectionHeader(trMany("Favorit"), Modifier.padding(top = 16.dp), if (favorites.size > cols) tr("Lihat semua") else null) { s.go(Place.Favorites) } }
            items(favorites.take(cols), key = { "f:${it.id}" }) { BookItem(sh, d, it, false) }
        }
        if (top.isNotEmpty()) {
            val fit = maxOf(1, ((inner + 12.dp) / (232.dp + 12.dp)).toInt()) * 2
            full("h-folder") { SectionHeader(trMany("Folder"), Modifier.padding(top = 16.dp), if (top.size > fit) (if (allFolders) tr("Lebih sedikit") else tr("Semua folder (%1\$s)", top.size)) else null) { allFolders = !allFolders } }
            full("folder") { FolderRows(sh, d, top, inner, if (allFolders) Int.MAX_VALUE else 2) }
        }
        if (recent.isNotEmpty()) {
            full("h-baru") { SectionHeader(tr("Terbaru"), Modifier.padding(top = 16.dp), tr("Lihat semua")) { s.go(Place.Recent) } }
            items(recent.take(cols * 2), key = { "b:${it.id}" }) { BookItem(sh, d, it, false) }
        }
        if (d.sketches.isNotEmpty()) {
            full("h-sketsa") { SectionHeader(trMany("Sketsa"), Modifier.padding(top = 16.dp), tr("Lihat semua")) { s.go(Place.Sketches) } }
            items(d.sketches.sortedByDescending { it.updatedAt }.take(cols), key = { "s:${it.id}" }) { SketchItem(sh, it, false) }
        }
    }
}

/** Delapan cara memulai, satu baris di tablet dan dua baris di HP. */
@Composable
private fun QuickStart(sh: Shell, cols: Int) {
    val tiles = listOf<Triple<String, String, () -> Unit>>(
        Triple("book", tr("Buku baru")) { sh.newBook() },
        Triple("whiteboard", tr("Papan tulis")) { sh.newBoard() },
        Triple("note_add", tr("Catatan cepat")) { sh.lib.actions.quickNote() },
        Triple("sketchbook", tr("Sketsa baru")) { sh.ask = Ask.Sketch },
        Triple("pdf", tr("Impor PDF")) { sh.importDoc() },
        Triple("image_add", tr("Impor gambar")) { sh.importImage() },
        Triple("scan", tr("Pindai")) { sh.scan() },
        Triple("link", tr("Gabung buku")) { sh.lib.actions.join() },
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { (icon, label, run) -> QuickTile(icon, label, run, Modifier.weight(1f), primary = icon == "book") } }
        }
    }
}

/** Yang menunggu hari ini: jadwal, tanggal penting, dan kartu hafalan. Selengkapnya di layar "Hari ini". */
@Composable
private fun TodayCard(sh: Shell, info: TodayInfo?, modifier: Modifier) {
    val now = ZonedDateTime.now(); val date = now.toLocalDate()
    Column(modifier.heightIn(min = 140.dp).clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card).padding(8.dp)) {
        SectionHeader(tr("Hari ini"), Modifier.padding(start = 12.dp), tr("Buka")) { sh.ask = Ask.Today }
        if (info == null) return@Column
        val focusing = FocusTimer.state.collectAsState().value != null
        val waiting = rememberTasks(sh.lib.store, sh.data.books, sh.data.links).let { d -> d.all.orEmpty().count { !d.done(it) } }
        val rows = buildList<@Composable () -> Unit> {
            info.reminders.filter { !it.second.at.toLocalDate().isAfter(date) }.forEach { (nb, r) -> add {
                InfoRow("bell", if (nb.locked) tr("Pengingat di buku terkunci") else r.text, "${Reminders.whenLabel(r.at, date)} · ${nb.name}",
                    { sh.lib.actions.openPlace(NoteRequest.Place(nb.id, r.pageId, r.box())) }, tint = if (r.at.isAfter(now.toLocalDateTime())) AccentStrong else Warning)
            } }
            info.classes.forEach { (nb, slot) -> add { InfoRow("clock", nb.name, "${slot.time} · ${Today.startsIn(slot, now)}", { sh.lib.actions.openBook(nb, null) }) } }
            info.exams.filter { Exams.daysLeft(it.second, date) <= Today.SOON_DAYS }.forEach { (nb, e) ->
                add { InfoRow("target", Exams.countdown(e, date), nb.name, { sh.lib.actions.openBook(nb, null) }, tint = if (Exams.daysLeft(e, date) <= 7) Warning else AccentStrong) }
            }
            if (info.dueCount > 0) add { InfoRow("cards", tr("%1\$s kartu perlu diulang", info.dueCount), tr("Dari %1\$s buku", info.decks.size), { sh.ask = Ask.Today }) }
            if (waiting > 0) add { InfoRow("tasks", tr("%1\$s tugas belum selesai", waiting), tr("Dari kotak centang di catatanmu"), { sh.state.go(Place.Tasks) }) }
            if (isEmpty()) info.nextClass?.let { (nb, slot, _) -> add { InfoRow("clock", nb.name, tr("Berikutnya: %1\$s %2\$s", ClassSchedule.DAY_LONG[slot.day - 1], slot.time), { sh.lib.actions.openBook(nb, null) }) } }
        }
        rows.take(3).forEach { it() }
        if (rows.size > 3) AppButton(tr("%1\$s lainnya", rows.size - 3), { sh.ask = Ask.Today }, kind = ButtonKind.TEXT, height = 40.dp)
        if (rows.isEmpty()) Text(tr("Tidak ada jadwal, kartu, atau tugas yang menunggu."), color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        if (rows.isEmpty() || focusing) FocusRow { sh.ask = Ask.Today }
    }
}

// ================================================================ template

/** Semua kertas dan template dengan bentuk aslinya; ketuk untuk membuat buku dengannya. */
@Composable
private fun TemplatesPane(sh: Shell, form: Form, width: Dp) {
    val side = side(form)
    var version by remember { mutableIntStateOf(0) }
    val mine by produceState(emptyList<PageTemplate>(), version, sh.lib.version) { value = withContext(Dispatchers.IO) { PageTemplates(sh.lib.store).list() } }
    val cols = maxOf(3, ((width - side * 2 + 12.dp) / (128.dp + 12.dp)).toInt())
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), sh.state.grid(Place.Templates), PaddingValues(side, 4.dp, side, 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        full("judul") {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text(trMany("Template"), color = TextPrimary, style = MaterialTheme.typography.headlineMedium)
                Text(tr("Ketuk untuk membuat buku dengan kertas itu. Ukuran, warna, dan jaraknya masih bisa diatur."), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (mine.isNotEmpty()) {
            full("h-saya") { SectionHeader(tr("Buatanmu")) }
            items(mine, key = { it.id }) { t ->
                Box {
                    PaperCard(t.name, false, { sh.newBook(template = t) }) { TemplatePreview(sh.lib.store, t, t.paper, Modifier.fillMaxHeight()) }
                    Box(Modifier.align(Alignment.TopEnd)) {
                        var menu by remember { mutableStateOf(false) }
                        Dots(t.name, menu, { menu = it }) { listOf(ShelfOption("delete", tr("Hapus template"), danger = true) { sh.ask = Ask.DeleteTemplate(t) }) }
                    }
                }
            }
        }
        PaperGroup.entries.forEach { g ->
            full("h-${g.name}") { SectionHeader(g.label, Modifier.padding(top = 8.dp)) }
            items(PaperPattern.entries.filter { it.group == g }, key = { it.name }) { p ->
                PaperCard(p.label, false, { sh.newBook(PaperSpec(pattern = p)) }) { PaperPreview(PaperSpec(pattern = p), Modifier.fillMaxHeight()) }
            }
        }
        if (mine.isEmpty()) full("tip") {
            Text(tr("Template sendiri: rancang satu halaman di buku mana pun, lalu pilih \"Simpan sebagai template\" di panel halaman."), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }
    LaunchedEffect(sh.ask) { if (sh.ask == null) version++ }
}

// ================================================================ lembar

@Composable
private fun Sheets(sh: Shell) {
    val lib = sh.lib; val d = sh.data
    fun close() { sh.ask = null }
    when (val a = sh.ask) {
        null -> Unit
        Ask.Create -> AppSheet(tr("Buat baru"), ::close) {
            Column { sh.createOptions().forEach { o -> LinkRow(o.label, { close(); o.onClick() }, icon = o.icon, trailing = null) } }
        }
        Ask.Today -> TodayScreen(lib.store, lib.notebooks, d.books, d.links, onOpen = { close(); lib.actions.openBook(it, null) }, onPlace = { close(); lib.actions.openPlace(it) }, onTasks = { close(); lib.state.go(Place.Tasks) }) { close(); lib.refresh() }
        Ask.Sketch -> NewSketchSheet(tr("Sketsa %1\$s", d.sketches.size + 1), ::close) { name, w, h -> close(); lib.newSketch(name, w, h) }
        is Ask.Board -> NewBoardSheet(a.name, ::close) { name, paper, start -> close(); lib.create(name, paper, "", Covers.auto(name).code(), sh.folder, start) }
        is Ask.Book -> NewBookScreen(a.draft, lib.store, d.folderPaths, ::close) { b -> close(); lib.create(b.name.trim(), b.paper, b.template?.id.orEmpty(), b.shownCover.code(), b.folder) }
        is Ask.Rename -> NameSheet(tr("Ganti nama buku"), a.nb.name, tr("Simpan"), ::close) { close(); lib.rename(a.nb, it) }
        is Ask.RenameSketch -> NameSheet(tr("Ganti nama sketsa"), a.s.name, tr("Simpan"), ::close) { close(); lib.rename(a.s, it) }
        is Ask.Skin -> CoverSheet(a.nb, lib.store, ::close) { code -> close(); lib.shelf(listOf(a.nb)) { it.copy(cover = code) } }
        is Ask.Move -> FolderPickerSheet(if (a.books.size == 1) tr("Pindahkan \"%1\$s\"", a.books[0].name) else tr("Pindahkan %1\$s buku", a.books.size), d.folderPaths,
            a.books.map { Folders.normalize(it.folder) }.distinct().singleOrNull(), ::close, note = tr("Susunan folder hanya terlihat olehmu dan ikut ke perangkat lain di akun yang sama.")) { f -> close(); sh.state.picked = null; lib.moveTo(a.books, f) }
        is Ask.Export -> ExportSheet(lib.store, lib.settings, remember(a) { ExportItem(a.nb.name, a.nb, a.nb.pages, a.nb.paper.dpi) }, ::close)
        is Ask.Tags -> TagsSheet(a.nb, d.tags.map { it.first }, ::close) { tags -> close(); lib.shelf(listOf(a.nb)) { it.copy(tags = tags) } }
        is Ask.Schedule -> ScheduleSheet(a.nb, ::close) { slots ->
            close()
            lib.local(a.nb, { it.copy(schedule = slots) }) {
                lib.reschedule()
                if (slots.isEmpty()) lib.toast(tr("Jadwal dihapus"))
                else if (lib.notificationsBlocked) sh.allowNotifications()
                else if (!ClassReminders.exactAllowed(lib.context)) lib.toast(tr("Jadwal disimpan. Izin alarm tepat waktu belum aktif, jadi pengingat bisa telat sampai 10 menit."))
                else lib.toast(tr("Jadwal disimpan"))
            }
        }
        is Ask.Dates -> DatesSheet(a.nb, ::close) { list ->
            close()
            lib.local(a.nb, { it.copy(exams = list) }) { lib.reschedule(); if (list.isNotEmpty() && lib.notificationsBlocked) sh.allowNotifications() else lib.toast(tr("Tanggal penting disimpan")) }
        }
        is Ask.Delete -> DeleteSheet(a.books, a.sketches, d.links, ::close) { remote -> close(); sh.state.picked = null; lib.delete(a.books, a.sketches, remote) }
        is Ask.NewFolder -> FolderNameSheet(a.parent, d.folderPaths, ::close) { close(); lib.newFolder(it) }
        is Ask.FillFolder -> FillFolderSheet(tr("Masukkan ke \"%1\$s\"", Folders.name(a.path)), lib.store, sh.outside(a.path), d.links, ::close) { close(); lib.moveTo(it, a.path) }
        is Ask.RenameFolder -> NameSheet(tr("Ganti nama folder"), Folders.name(a.path), tr("Simpan"), ::close, max = Shelf.MAX_NAME, check = { folderError(Folders.parent(a.path), it, d.folderPaths, a.path) }) {
            close(); lib.moveFolder(a.path, Folders.child(Folders.parent(a.path), it))
        }
        is Ask.MoveFolder -> FolderPickerSheet(tr("Pindahkan \"%1\$s\"", Folders.name(a.path)), d.folderPaths, Folders.parent(a.path), ::close, hidden = { Folders.isUnder(it, a.path) }) { to ->
            close(); lib.moveFolder(a.path, if (to.isEmpty()) Folders.name(a.path) else to + Folders.SEP + Folders.name(a.path))
        }
        is Ask.DeleteFolder -> ConfirmSheet(tr("Hapus folder \"%1\$s\"?", Folders.name(a.path)), tr("Buku dan folder di dalamnya tidak ikut terhapus, hanya pindah satu tingkat ke atas."), tr("Hapus folder"), ::close) { close(); lib.deleteFolder(a.path) }
        is Ask.DeleteTemplate -> ConfirmSheet(tr("Hapus template?"), tr("Halaman yang sudah memakai \"%1\$s\" tidak berubah.", a.t.name), tr("Hapus"), ::close) { PageTemplates(lib.store).delete(a.t.id); close() }
    }
}
