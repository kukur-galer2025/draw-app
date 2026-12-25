package com.drawpaint.app.ui

import androidx.lifecycle.repeatOnLifecycle
import com.drawpaint.app.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.R
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.ArtworkSummary
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.DocScanner
import com.drawpaint.app.ClassReminders
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.SampleBook
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.data.ShelfSort
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Ora
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.Psd
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.SyncSession
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private data class SizePreset(val label: String, val width: Int, val height: Int)

/** Sisi terpanjang canvas (IM-05, NFR ukuran canvas). */
const val MAX_CANVAS = 4096

/**
 * FL-03: galeri karya. Karya baru dari preset ukuran (CV-03) atau seukuran gambar (IM-03).
 * [onOpen] menerima id karya dan, bila ada, gambar yang langsung dipasang sebagai layer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    store: ArtworkStore,
    notebooks: NotebookStore,
    onOpen: (id: String, image: Uri?) -> Unit,
    onOpenNotebook: (Notebook) -> Unit,
    cloud: Cloud? = null,
    externalRefresh: Int = 0,
    onAccount: () -> Unit = {},
    /** PDF, PowerPoint, atau Word menjadi buku catatan (tiap halamannya bisa dicoret); nama null = nama filenya. */
    onImportDoc: (Uri, String?) -> Unit = { _, _ -> },
    onJoin: () -> Unit = {},
    onCloudLibrary: () -> Unit = {},
    onSearch: () -> Unit = {},
    /** Buka buku di halaman terakhirnya (dari "Hari ini"). */
    onContinue: (Notebook) -> Unit = onOpenNotebook,
    /** Tab terakhir (Catatan atau Karya); null = selalu mulai dari Catatan. */
    settings: com.drawpaint.app.data.AppSettings? = null,
    unreadAlerts: Int = 0,
    onAlerts: () -> Unit = {},
    onQuickNote: () -> Unit = {},
    release: com.drawpaint.app.data.AppRelease? = null,
    onReleaseClosed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val cloudUser = cloud?.account?.user?.collectAsState()?.value
    var artLoaded by remember { mutableStateOf(false) }
    val items by produceState(initialValue = emptyList<ArtworkSummary>(), refresh, externalRefresh) {
        value = withContext(Dispatchers.IO) { store.list() }
        artLoaded = true
    }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ArtworkSummary?>(null) }
    var deleting by remember { mutableStateOf<ArtworkSummary?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val id = withContext(Dispatchers.IO) { createFromImage(context, store, uri) }
            if (id != null) onOpen(id, uri)
        }
    }

    var busy by remember { mutableStateOf<String?>(null) }
    var moreMenu by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(settings?.shelfNotes ?: true) }
    fun selectTab(notes: Boolean) { showNotes = notes; settings?.shelfNotes = notes }
    var creatingNotebook by remember { mutableStateOf(false) }
    var renamingNb by remember { mutableStateOf<Notebook?>(null) }
    var deletingNb by remember { mutableStateOf<Notebook?>(null) }
    var folderFor by remember { mutableStateOf<Notebook?>(null) }
    var tagsFor by remember { mutableStateOf<Notebook?>(null) }
    var scheduleFor by remember { mutableStateOf<Notebook?>(null) }
    var examsFor by remember { mutableStateOf<Notebook?>(null) }
    var shelfFilter by remember { mutableStateOf<ShelfFilter>(ShelfFilter.All) }
    var shelfSort by remember { mutableStateOf(ShelfSort.RECENT) }
    var shelfQuery by remember { mutableStateOf("") }
    var booksLoaded by remember { mutableStateOf(false) }
    val notebookList by produceState(initialValue = emptyList<Notebook>(), refresh, externalRefresh) {
        value = withContext(Dispatchers.IO) { notebooks.list() }
        booksLoaded = true
    }
    val shownBooks = remember(notebookList, shelfFilter, shelfSort, shelfQuery) {
        Shelf.apply(notebookList, Shelf.validFilter(notebookList, shelfFilter), shelfSort, shelfQuery)
    }
    fun updateShelf(nb: Notebook, change: (Notebook) -> Notebook) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { notebooks.updateShelf(nb, change) } }
            refresh++
            // Ikut ke perangkat lain milik akun ini. Gagal (offline) tidak apa: dikirim saat sinkron berikutnya.
            val c = cloud
            if (c != null && cloudUser != null) {
                withContext(Dispatchers.IO) { runCatching { com.drawpaint.app.data.cloud.ShelfSync.pushShelf(c, store, notebooks, nb.id) } }
            }
        }
    }
    /** Buku lokal yang tersambung ke cloud: id lokal -> sambungan. */
    val links by produceState(initialValue = emptyMap<String, CloudLink>(), notebookList) {
        value = withContext(Dispatchers.IO) { notebookList.mapNotNull { nb -> CloudLink.load(store, nb.id)?.let { nb.id to it } }.toMap() }
    }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()
    fun updateLocal(nb: Notebook, change: (Notebook) -> Notebook, after: () -> Unit = {}) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { notebooks.updateLocal(nb, change) } }
            refresh++
            after()
        }
    }
    fun toggleLock(nb: Notebook) {
        if (nb.locked) {
            BookLock.authenticate(context, tr("Buka kunci \"%1\$s\"", nb.name)) { ok ->
                if (ok) updateLocal(nb, { it.copy(locked = false) }) { toast(tr("Kunci buku dibuka")) }
            }
        } else if (!BookLock.available(context)) {
            toast(tr("Atur dulu kunci layar perangkat (PIN, pola, sandi, atau sidik jari) di Pengaturan, lalu coba lagi"))
        } else {
            updateLocal(nb, { it.copy(locked = true) }) { toast(tr("Buku dikunci. Membukanya perlu sidik jari atau kunci layar.")) }
        }
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast(tr("Izin notifikasi ditolak, jadi pengingat jadwal tidak akan muncul"))
    }

    fun notificationsBlocked() = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    // FL-05, FL-06: buka PSD atau ORA sebagai karya baru berlayer.
    val layeredPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = tr("Membuka file berlayer…")
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val name = (uri.lastPathSegment ?: tr("Impor")).substringAfterLast('/').substringAfterLast(':')
                    val base = name.substringBeforeLast('.').ifBlank { tr("Impor") }
                    val head = context.contentResolver.openInputStream(uri)!!.use { s -> ByteArray(4).also { s.read(it) } }
                    val doc = context.contentResolver.openInputStream(uri)!!.use { input ->
                        if (String(head, Charsets.ISO_8859_1) == "8BPS") Psd.read(input, base) else Ora.read(input, base)
                    }
                    require(doc.width <= MAX_CANVAS && doc.height <= MAX_CANVAS) { tr("Ukuran %1\$sx%2\$s melebihi batas %3\$s px", doc.width, doc.height, MAX_CANVAS) }
                    require(doc.layers.isNotEmpty()) { tr("File tidak berisi layer") }
                    store.createFromLayers(doc.name, doc.width, doc.height, doc.layers, doc.groups) to doc.layers.size
                }
            }
            busy = null
            r.onSuccess { (id, n) -> toast(tr("%1\$s layer diimpor", n)); refresh++; onOpen(id, null) }
                .onFailure { toast(tr("Gagal membuka: %1\$s", it.message)) }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onImportDoc(uri, null) }
    // Pindai dokumen dengan kamera: hasil PDF jadi buku catatan baru.
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        DocScanner.pdf(res.data)?.let { onImportDoc(it, DocScanner.defaultName()) }
    }
    fun scan() = DocScanner.start(context, { scanLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }, { toast(it) })
    // FL-08: pulihkan dari file cadangan .zip.
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = tr("Memulihkan cadangan…")
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)!!.use { Backup.restore(store, it) } }
            }
            busy = null
            r.onSuccess { toast(tr("%1\$s karya dipulihkan", it)); refresh++ }.onFailure { toast(tr("Gagal memulihkan: %1\$s", it.message)) }
        }
    }

    var themeOpen by remember { mutableStateOf(false) }
    var trashOpen by remember { mutableStateOf(false) }
    var todayOpen by remember { mutableStateOf(false) }
    val today = if (showNotes && notebookList.isNotEmpty()) rememberToday(notebookList, notebooks, refresh + externalRefresh) else null
    fun addSample() {
        busy = tr("Menyiapkan buku…")
        scope.launch {
            val nb = withContext(Dispatchers.IO) {
                runCatching { SampleBook.create(store, notebooks, context.getString(R.string.sample_book_name)) }.getOrNull()
            }
            busy = null
            if (nb == null) toast(tr("Gagal membuat buku catatan")) else { refresh++; onOpenNotebook(nb) }
        }
    }
    val blankBook = ShelfOption("book", tr("Buku kosong")) { creatingNotebook = true }
    val importBook = ShelfOption("pdf", tr("Dari PDF, PowerPoint, Word")) { docPicker.launch(com.drawpaint.app.data.cloud.DocImport.MIME) }
    val scanBook = ShelfOption("scan", tr("Pindai dokumen")) { scan() }
    val blankArt = ShelfOption("palette", tr("Kanvas kosong")) { creating = true }
    val artFromImage = ShelfOption("image", stringResource(R.string.from_image)) {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val artLayered = ShelfOption("layers", stringResource(R.string.open_layered)) { layeredPicker.launch(arrayOf("*/*")) }

    Box(Modifier.fillMaxSize().background(AppBackground).enterFade()) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Lebar sisa untuk tab: tombol di kanannya tidak pernah terjepit (layar sempit, huruf besar).
                Box(Modifier.weight(1f)) { SegmentedTabs(listOf("book" to stringResource(R.string.tab_notes), "palette" to stringResource(R.string.tab_art)), if (showNotes) 0 else 1) { selectTab(it == 0) } }
                if (showNotes && notebookList.isNotEmpty()) IconAction("search", stringResource(R.string.search_ink)) { onSearch() }
                if (cloud != null) IconAction("person", if (cloudUser != null) stringResource(R.string.account_of, cloudUser.name) else stringResource(R.string.sign_in_cloud),
                    tint = if (cloudUser != null) Accent else null) { onAccount() }
                Box {
                    IconAction("dots", stringResource(R.string.more)) { moreMenu = true }
                    IconMenu(moreMenu, listOfNotNull(
                        ShelfOption("today", tr("Hari ini")) { todayOpen = true }.takeIf { notebookList.isNotEmpty() },
                        ShelfOption("bell", if (unreadAlerts > 0) tr("Notifikasi (%1\$s)", unreadAlerts) else tr("Notifikasi")) { onAlerts() }.takeIf { cloudUser != null },
                        ShelfOption("cloud", stringResource(R.string.cloud_books)) { onCloudLibrary() }.takeIf { cloud != null },
                        ShelfOption("link", stringResource(R.string.join_invite)) { onJoin() }.takeIf { cloud != null },
                        ShelfOption("theme", tr("Tampilan")) { themeOpen = true },
                        ShelfOption("book", tr("Tambah buku contoh")) { addSample() },
                        ShelfOption("delete", tr("Sampah")) { trashOpen = true },
                        ShelfOption("restore", tr("Pulihkan cadangan (.zip)")) { backupPicker.launch(arrayOf("application/zip", "application/octet-stream")) },
                    )) { moreMenu = false }
                }
            }
            Spacer(Modifier.height(12.dp))
            val filter = Shelf.validFilter(notebookList, shelfFilter)
            when {
                showNotes && !booksLoaded || !showNotes && !artLoaded -> Unit // sebentar; jangan sempat menampilkan "belum ada"
                showNotes && notebookList.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState("book", tr("Mulai catatan pertamamu"), stringResource(R.string.no_notebooks), blankBook,
                        listOf(importBook, scanBook, ShelfOption("star", tr("Lihat buku contoh")) { addSample() }))
                }
                showNotes -> {
                    if (Shelf.needsBar(notebookList, filter, shelfQuery)) {
                        ShelfBar(notebookList, filter, shelfSort, shelfQuery, onFilter = { shelfFilter = it }, onSort = { shelfSort = it }, onQuery = { shelfQuery = it })
                        Spacer(Modifier.height(12.dp))
                    }
                    if (shownBooks.isEmpty()) Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.no_match), color = TextSecondary, fontSize = 15.sp)
                        TextButton(onClick = onSearch) { Text(tr("Cari di isi catatan")) }
                    }
                    val strip = today?.takeIf { filter == ShelfFilter.All && shelfQuery.isBlank() && com.drawpaint.app.data.Today.summary(it, java.time.LocalDate.now()) != null }
                    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                    // Ringkasan baru muncul setelah raknya tampil: tanpa ini grid menahan buku pertama dan ringkasannya tersembunyi di atas.
                    LaunchedEffect(strip != null, unreadAlerts > 0, release != null) { if ((strip != null || unreadAlerts > 0 || release != null) && grid.firstVisibleItemIndex <= 3) grid.scrollToItem(0) }
                    LazyVerticalGrid(
                        state = grid,
                        columns = cardGrid(168.dp),
                        contentPadding = PaddingValues(bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        if (release != null) item(key = "release", span = full) {
                            ShelfNotice("import", tr("Versi baru %1\$s tersedia", release.name), release.notes.ifEmpty { tr("Ketuk untuk mengunduh. Catatan Anda tetap aman.") }, onClose = onReleaseClosed) {
                                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(release.url))) }
                                    .onFailure { toast(tr("Tidak ada browser untuk membuka halaman unduhan")) }
                            }
                        }
                        if (unreadAlerts > 0) item(key = "alerts", span = full) { ShelfNotice("comments", tr("%1\$s komentar baru", unreadAlerts), tr("Dari buku bersama")) { onAlerts() } }
                        if (strip != null) item(key = "today", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { TodayStrip(strip) { todayOpen = true } }
                        items(shownBooks, key = { it.id }) { nb ->
                            var menu by remember { mutableStateOf(false) }
                            // Kartu bergeser halus saat buku ditambah, dihapus, atau difilter.
                            Box(Modifier.animateItem()) {
                                val cloudLabel = links[nb.id]?.let { l ->
                                    if (l.role == CloudRole.OWNER) (if (l.shared) tr("Dibagikan") else tr("Di cloud")) else l.role.label
                                }
                                NotebookCard(nb, notebooks, refresh, cloudLabel, onClick = { onOpenNotebook(nb) }, onLongClick = { menu = true }) {
                                    IconAction("dots", tr("Menu %1\$s", nb.name), tint = TextSecondary) { menu = true }
                                    IconMenu(menu, listOf(
                                        ShelfOption("star", if (nb.favorite) stringResource(R.string.fav_remove) else stringResource(R.string.fav_add)) {
                                            updateShelf(nb) { it.copy(favorite = !it.favorite) }
                                        },
                                        ShelfOption("rename", stringResource(R.string.rename)) { renamingNb = nb },
                                        ShelfOption("folder", stringResource(R.string.move_folder)) { folderFor = nb },
                                        ShelfOption("tag", tr("Atur tag")) { tagsFor = nb },
                                        ShelfOption("clock", stringResource(R.string.class_schedule)) { scheduleFor = nb },
                                        ShelfOption("target", tr("Tanggal ujian")) { examsFor = nb },
                                        ShelfOption("lock", if (nb.locked) stringResource(R.string.unlock_book) else stringResource(R.string.lock_book)) { toggleLock(nb) },
                                        ShelfOption("delete", stringResource(R.string.delete), danger = true) { deletingNb = nb },
                                    )) { menu = false }
                                }
                            }
                        }
                    }
                }
                items.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState("palette", tr("Mulai karya pertamamu"), stringResource(R.string.no_artworks), blankArt, listOf(artFromImage, artLayered))
                }
                else -> LazyVerticalGrid(
                    columns = cardGrid(190.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(items, key = { it.id }) { art ->
                        var menu by remember { mutableStateOf(false) }
                        Box(Modifier.animateItem()) {
                            ArtworkCard(art = art, store = store, version = refresh, onClick = { onOpen(art.id, null) }, onLongClick = { menu = true }) {
                                IconAction("dots", tr("Menu %1\$s", art.name), tint = TextSecondary) { menu = true }
                                IconMenu(menu, listOf(
                                    ShelfOption("rename", stringResource(R.string.rename)) { renaming = art },
                                    ShelfOption("copy", stringResource(R.string.duplicate)) {
                                        scope.launch { withContext(Dispatchers.IO) { store.duplicate(art.id) }; refresh++ }
                                    },
                                    ShelfOption("delete", stringResource(R.string.delete), danger = true) { deleting = art },
                                )) { menu = false }
                            }
                        }
                    }
                }
            }
        }
        // Di layar kosong tombolnya sudah ada di tengah.
        if (if (showNotes) notebookList.isNotEmpty() else items.isNotEmpty()) NewButton(
            if (showNotes) stringResource(R.string.new_notebook) else stringResource(R.string.new_artwork),
            if (showNotes) listOf(blankBook, ShelfOption("note_add", tr("Catatan cepat")) { onQuickNote() }, importBook, scanBook) else listOf(blankArt, artFromImage, artLayered),
            Modifier.align(Alignment.BottomEnd).padding(24.dp),
        )
    }

    if (themeOpen) ThemeDialog { themeOpen = false }
    if (trashOpen) TrashScreen(store, cloud, onChanged = { refresh++ }) { trashOpen = false; refresh++ }
    if (todayOpen) TodayScreen(store, notebooks, notebookList, onOpen = { todayOpen = false; onContinue(it) }) { todayOpen = false; refresh++ }
    busy?.let { msg ->
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text(msg) })
    }
    if (creatingNotebook) {
        NewNotebookDialog(tr("Catatan %1\$s", notebookList.size + 1), store, onDismiss = { creatingNotebook = false }) { name, paper, template ->
            creatingNotebook = false
            busy = tr("Menyiapkan buku…")
            scope.launch {
                val nb = withContext(Dispatchers.IO) { runCatching { notebooks.create(name, paper, template) }.getOrNull() }
                busy = null
                if (nb == null) toast(tr("Gagal membuat buku catatan")) else onOpenNotebook(nb)
            }
        }
    }
    folderFor?.let { nb ->
        FolderDialog(nb, Shelf.folders(notebookList).map { it.first }, onDismiss = { folderFor = null }) { folder ->
            folderFor = null
            updateShelf(nb) { it.copy(folder = folder) }
            if (folder.isNotEmpty() && shelfFilter != ShelfFilter.All) shelfFilter = ShelfFilter.Folder(folder)
        }
    }
    scheduleFor?.let { nb ->
        ScheduleDialog(nb, onDismiss = { scheduleFor = null }) { slots ->
            scheduleFor = null
            updateLocal(nb, { it.copy(schedule = slots) }) {
                scope.launch(Dispatchers.IO) { ClassReminders.rescheduleAll(context) }
                if (slots.isEmpty()) toast(tr("Jadwal dihapus"))
                else if (notificationsBlocked()) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else if (!ClassReminders.exactAllowed(context)) toast(tr("Jadwal disimpan. Izin alarm tepat waktu belum aktif, jadi pengingat bisa telat sekitar 2 menit."))
                else toast(tr("Jadwal disimpan"))
            }
        }
    }
    examsFor?.let { nb ->
        ExamDialog(nb, onDismiss = { examsFor = null }) { exams ->
            examsFor = null
            updateLocal(nb, { it.copy(exams = exams) }) {
                scope.launch(Dispatchers.IO) { ClassReminders.rescheduleAll(context) }
                if (exams.isNotEmpty() && notificationsBlocked()) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else toast(tr("Tanggal ujian disimpan"))
            }
        }
    }
    tagsFor?.let { nb ->
        TagsDialog(nb, Shelf.tags(notebookList).map { it.first }, onDismiss = { tagsFor = null }) { tags ->
            tagsFor = null
            updateShelf(nb) { it.copy(tags = tags) }
        }
    }
    renamingNb?.let { nb ->
        TextInputDialog(tr("Ganti nama buku"), nb.name, onDismiss = { renamingNb = null }) { name ->
            renamingNb = null
            scope.launch {
                withContext(Dispatchers.IO) { notebooks.rename(nb, name) }
                refresh++
                val l = links[nb.id]
                if (cloud != null && l != null && l.role.canEdit) {
                    runCatching { cloud.renameRemote(l.remoteId, name) }.onFailure { toast(tr("Judul di cloud belum diubah: %1\$s", cloudError(it))) }
                }
            }
        }
    }
    deletingNb?.let { nb ->
        val l = links[nb.id]
        fun deleteLocal(alsoRemote: Boolean) {
            deletingNb = null
            scope.launch {
                if (cloud != null && l != null) {
                    if (alsoRemote) {
                        val r = runCatching { cloud.deleteRemote(l.remoteId) }
                        if (r.isFailure) { toast(tr("Gagal menghapus di cloud: %1\$s", cloudError(r.exceptionOrNull()!!))); return@launch }
                    }
                    // Jangan diunduh lagi oleh sinkron otomatis.
                    cloud.account.ignored = cloud.account.ignored + l.remoteId
                }
                val r = withContext(Dispatchers.IO) { runCatching { notebooks.delete(nb, remoteDeleted = alsoRemote && l != null) } }
                refresh++
                r.onSuccess { toast(tr("\"%1\$s\" dipindah ke Sampah", nb.name)) }.onFailure { toast(tr("Gagal: %1\$s", it.message)) }
            }
        }
        AlertDialog(
            onDismissRequest = { deletingNb = null },
            title = { Text(tr("Hapus \"%1\$s\"?", nb.name)) },
            text = {
                Text(
                    if (l == null) tr("Semua %1\$s halaman dan rekamannya dipindah ke Sampah dan bisa dipulihkan selama 30 hari.", nb.pages.size)
                    else if (l.role == CloudRole.OWNER) tr("Hapus dari perangkat ini saja (tetap ada di cloud dan perangkat lain), atau hapus di semua perangkat termasuk milik anggota. Salinan di perangkat ini masuk Sampah selama 30 hari.")
                    else tr("Salinan di perangkat ini dihapus. Anda tetap anggota dan bisa mengunduhnya lagi dari \"Buku di cloud\", atau memulihkannya dari Sampah."),
                )
            },
            confirmButton = {
                Row {
                    if (l?.role == CloudRole.OWNER) TextButton(onClick = { deleteLocal(true) }) { Text(tr("Hapus di semua")) }
                    TextButton(onClick = { deleteLocal(false) }) { Text(if (l == null) tr("Hapus") else tr("Hapus di perangkat ini")) }
                }
            },
            dismissButton = { TextButton(onClick = { deletingNb = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (creating) {
        NewArtworkDialog(
            defaultName = tr("Karya %1\$s", items.size + 1),
            onDismiss = { creating = false },
            onCreate = { name, w, h ->
                creating = false
                scope.launch {
                    val id = withContext(Dispatchers.IO) { store.create(name, w, h) }
                    onOpen(id, null)
                }
            },
        )
    }
    renaming?.let { art ->
        TextInputDialog(tr("Ganti nama karya"), art.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch { withContext(Dispatchers.IO) { store.rename(art.id, name) }; refresh++ }
        }
    }
    deleting?.let { art ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Hapus \"%1\$s\"?", art.name)) },
            text = { Text(tr("Karya dipindah ke Sampah dan bisa dipulihkan selama 30 hari.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { withContext(Dispatchers.IO) { runCatching { com.drawpaint.app.data.Trash(store).putArtwork(art.id, art.name) } }; refresh++
                        toast(tr("\"%1\$s\" dipindah ke Sampah", art.name)) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtworkCard(art: ArtworkSummary, store: ArtworkStore, version: Int, onClick: () -> Unit, onLongClick: () -> Unit, menu: @Composable () -> Unit) {
    val thumb by produceState<Bitmap?>(null, art.id, art.updatedAt, version) {
        value = withContext(Dispatchers.IO) { store.loadThumbnail(art.thumbnail) }
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ChromeColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(ChromeRaised),
            contentAlignment = Alignment.Center,
        ) {
            thumb?.let { Image(it.asImageBitmap(), contentDescription = art.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                ?: Text("${art.width} x ${art.height}", color = TextSecondary, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
        Text(art.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(
            "${art.width} × ${art.height}\n${SimpleDateFormat("d MMM HH.mm", com.drawpaint.app.I18n.locale).format(Date(art.updatedAt))}",
            color = TextSecondary, fontSize = 12.sp,
        )
        }
        Box { menu() }
        }
    }
}

@Composable
private fun NewArtworkDialog(defaultName: String, onDismiss: () -> Unit, onCreate: (String, Int, Int) -> Unit) {
    val metrics = LocalContext.current.resources.displayMetrics
    val screenW = max(metrics.widthPixels, metrics.heightPixels).coerceAtMost(MAX_CANVAS)
    val screenH = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtMost(MAX_CANVAS)
    val presets = listOf(
        SizePreset(tr("Layar perangkat (lanskap)"), screenW, screenH),
        SizePreset(tr("Layar perangkat (potret)"), screenH, screenW),
        SizePreset("A4 300 dpi", 2480, 3508),
        SizePreset(tr("Persegi 2048"), 2048, 2048),
        SizePreset(tr("Persegi 4096"), 4096, 4096),
    )
    // Pilihan awal mengikuti cara perangkat dipegang: HP tegak mulai dengan kanvas tegak.
    var selected by remember { mutableIntStateOf(if (metrics.heightPixels > metrics.widthPixels) 1 else 0) }
    var name by remember { mutableStateOf(defaultName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_artwork)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.name)) })
                Spacer(Modifier.padding(top = 8.dp))
                presets.forEachIndexed { i, p ->
                    Row(Modifier.fillMaxWidth().clickable { selected = i }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == i, onClick = { selected = i })
                        Column {
                            Text(p.label)
                            Text("${p.width} x ${p.height} px", fontSize = 12.sp, color = TextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val p = presets[selected]
                onCreate(name.trim(), p.width, p.height)
            }) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** IM-03: karya baru seukuran gambar (sisi terpanjang maksimal [MAX_CANVAS]). */
fun createFromImage(context: Context, store: ArtworkStore, uri: Uri): String? = runCatching {
    var w = 0; var h = 0
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        w = info.size.width; h = info.size.height
        decoder.setTargetSize(1, 1) // cukup baca ukuran
    }.recycle()
    if (w <= 0 || h <= 0) return null
    val scale = minOf(1f, MAX_CANVAS.toFloat() / max(w, h))
    store.create(tr("Gambar %1\$s", SimpleDateFormat("d MMM HH.mm", com.drawpaint.app.I18n.locale).format(Date())),
        max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()))
}.getOrNull()

@Composable
fun CrashDialog(report: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Aplikasi sempat berhenti mendadak")) },
        text = {
            Text(tr("Karya terakhir dipulihkan dari simpanan otomatis. Kirim laporan crash supaya masalahnya bisa diperbaiki? Laporan hanya berisi info perangkat dan log error, tanpa gambar Anda."))
        },
        confirmButton = { TextButton(onClick = onSend) { Text(tr("Kirim laporan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Jangan kirim")) } },
    )
}

@Composable
fun DrawPaintRoot(
    store: ArtworkStore,
    settings: com.drawpaint.app.data.AppSettings,
    incomingImage: Uri?,
    onIncomingHandled: () -> Unit,
    crashReport: String?,
    onCrashHandled: (send: Boolean) -> Unit,
    incomingInvite: String? = null,
    onInviteHandled: () -> Unit = {},
    /** PDF, PowerPoint, atau Word dari aplikasi lain. */
    incomingDoc: Uri? = null,
    onDocHandled: () -> Unit = {},
    incomingAudio: Uri? = null,
    onAudioHandled: () -> Unit = {},
    incomingNotebook: String? = null,
    onNotebookHandled: () -> Unit = {},
    incomingComment: com.drawpaint.app.CommentTarget? = null,
    onCommentHandled: () -> Unit = {},
    incomingQuickNote: Boolean = false,
    onQuickNoteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    // FL-02: buka kembali karya yang terakhir sedang dikerjakan.
    var openId by remember { mutableStateOf(settings.openArtworkId?.takeIf { store.exists(it) }) }
    var openImage by remember { mutableStateOf<Uri?>(null) }
    var openImageAsNew by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val notebooks = remember { NotebookStore(store) }
    // NT: buku catatan yang terbuka + halaman aktif.
    var openNotebook by remember {
        mutableStateOf(settings.openNotebookId?.let { id -> runCatching { notebooks.load(id) }.getOrNull()?.takeIf { it.pages.isNotEmpty() && !it.locked } })
    }
    var pageIndex by remember { mutableIntStateOf(settings.openNotebookPage) }

    // Tab buku yang terbuka + halaman terakhir tiap buku (selama aplikasi berjalan).
    var tabs by remember { mutableStateOf(settings.openTabs) }
    val tabPages = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
    LaunchedEffect(openNotebook?.id) {
        val id = openNotebook?.id ?: return@LaunchedEffect
        tabs = Tabs.opened(tabs, id)
        settings.changeTabs(tabs)
    }
    LaunchedEffect(openNotebook?.id, pageIndex) { openNotebook?.id?.let { tabPages[it] = pageIndex } }

    LaunchedEffect(openId) { settings.openArtworkId = openId }
    LaunchedEffect(openNotebook?.id, pageIndex) {
        settings.openNotebookId = openNotebook?.id
        settings.openNotebookPage = pageIndex
    }

    // ================================================================ cloud
    val cloud = remember { Cloud.get(context) }
    val cloudUser by cloud.account.user.collectAsState()
    var linkVersion by remember { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var libraryOpen by remember { mutableStateOf(false) }
    /** Null = dialog gabung tertutup; "" = tempel link manual; selain itu token dari link. */
    var joinToken by remember { mutableStateOf<String?>(null) }
    var galleryRefresh by remember { mutableIntStateOf(0) }
    var lastSyncAll by remember { mutableLongStateOf(0L) }
    var closeRequest by remember { mutableIntStateOf(0) }
    var pendingNotebook by remember { mutableStateOf<Notebook?>(null) }
    var pendingPage by remember { mutableIntStateOf(0) }
    var pendingFocus by remember { mutableStateOf<Pair<String, FloatArray>?>(null) }
    var openFocus by remember { mutableStateOf<Pair<String, FloatArray>?>(null) }
    var searching by remember { mutableStateOf(false) }

    val session = remember(openNotebook?.id, cloudUser?.id, linkVersion) {
        val book = openNotebook
        if (book == null || cloudUser == null) null
        else CloudLink.load(store, book.id)?.let { SyncSession(context, store, notebooks, cloud, book, it) }
    }
    DisposableEffect(session) {
        session?.start()
        onDispose { session?.stop() }
    }
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        s.updates.collect { u ->
            val cur = openNotebook ?: return@collect
            if (cur.id != u.id || u.pages.isEmpty()) return@collect
            // Tetap di halaman yang sama walau urutan berubah.
            val currentPage = cur.pages.getOrNull(pageIndex)
            openNotebook = u
            pageIndex = u.pages.indexOf(currentPage).takeIf { it >= 0 } ?: pageIndex.coerceIn(0, u.pages.lastIndex)
        }
    }

    fun syncAll(force: Boolean, minGapMs: Long = 60_000) {
        if (cloudUser == null || (!force && !cloud.account.autoSync)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAll < minGapMs) return
        lastSyncAll = now
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching {
                CloudSync.syncAll(cloud, store, notebooks, openNotebook?.id, tabs = settings).also {
                    cloudUser?.let { u -> runCatching { com.drawpaint.app.data.StudyStats.of(context).sync(cloud.api, u.id) } }
                }
            } }
            // Tab dari perangkat lain (buku yang sedang dibuka tetap jadi tab).
            tabs = settings.openTabs.let { t -> openNotebook?.id?.let { Tabs.opened(t, it) } ?: t }
            galleryRefresh++
            r.onSuccess { res ->
                if (res.examsChanged) DrawPaintApp.ioScope.launch { runCatching { ClassReminders.rescheduleAll(context) } }
                if (force || res.downloaded > 0) {
                    val parts = listOfNotNull(
                        res.published.takeIf { it > 0 }?.let { tr("%1\$s diunggah", it) },
                        res.downloaded.takeIf { it > 0 }?.let { tr("%1\$s diunduh", it) },
                        res.failed.takeIf { it > 0 }?.let { tr("%1\$s gagal", it) },
                    )
                    Toast.makeText(context, if (parts.isEmpty()) tr("Semua buku sudah tersinkron") else tr("Sinkron: ") + parts.joinToString(", "), Toast.LENGTH_SHORT).show()
                }
            }.onFailure { if (force) Toast.makeText(context, cloudError(it), Toast.LENGTH_LONG).show() }
        }
    }

    fun openBook(book: Notebook, page: Int = 0, focus: Pair<String, FloatArray>? = null) {
        if (openNotebook?.id == book.id) return
        val b = if (book.pages.isEmpty()) runCatching { notebooks.addPage(book, -1) }.getOrNull() ?: return else book
        if (openId != null || openNotebook != null) {
            pendingNotebook = b; pendingPage = page; pendingFocus = focus; closeRequest++
        } else {
            pageIndex = page.coerceIn(0, b.pages.lastIndex); openFocus = focus; openNotebook = b
        }
    }
    /** Buka buku; buku terkunci minta sidik jari / kunci layar dulu. */
    fun openBookChecked(book: Notebook, page: Int = 0, focus: Pair<String, FloatArray>? = null, onDenied: () -> Unit = {}) {
        val fresh = runCatching { notebooks.load(book.id) }.getOrDefault(book)
        if (!fresh.locked || openNotebook?.id == fresh.id) { openBook(fresh, page, focus); return }
        BookLock.authenticate(context, tr("Buka \"%1\$s\"", fresh.name)) { ok -> if (ok) openBook(fresh, page, focus) else onDenied() }
    }
    fun afterClose() {
        pendingNotebook?.let {
            pageIndex = pendingPage.coerceIn(0, it.pages.lastIndex); openFocus = pendingFocus
            openNotebook = it; pendingNotebook = null; pendingFocus = null
        }
    }

    // ================================================================ notifikasi komentar, catatan cepat, versi baru
    var request by remember { mutableStateOf<NoteRequest?>(null) }
    var alertsOpen by remember { mutableStateOf(false) }
    var unread by remember(cloudUser?.id) { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<com.drawpaint.app.data.AppRelease?>(null) }
    val onShelf = openId == null && openNotebook == null
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(cloudUser?.id) {
        com.drawpaint.app.CommentAlerts.schedule(context, cloudUser != null)
        withContext(Dispatchers.IO) { runCatching { com.drawpaint.app.data.StudyStats.of(context).forgetOthers(cloudUser?.id ?: -1L) } }
    }
    // Lonceng diperbarui selama rak terlihat; di dalam buku, komentar muncul langsung lewat koneksi realtime.
    LaunchedEffect(cloudUser?.id, onShelf, alertsOpen) {
        val user = cloudUser ?: return@LaunchedEffect
        if (!onShelf || alertsOpen) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val page = com.drawpaint.app.data.cloud.Alerts.load(cloud.api, unreadOnly = true)
                    unread = page.unread
                    com.drawpaint.app.CommentAlerts.seen(context, user.id, page)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { /* offline: coba lagi nanti */ }
                delay(60_000)
            }
        }
    }
    LaunchedEffect(onShelf) {
        if (!onShelf) return@LaunchedEffect
        val update = com.drawpaint.app.data.AppUpdate(context)
        release = withContext(Dispatchers.IO) { runCatching { update.check(cloud.api) }.getOrNull() }
    }

    fun openComment(t: com.drawpaint.app.CommentTarget) {
        if (cloudUser == null) { accountOpen = true; return }
        scope.launch {
            val book = withContext(Dispatchers.IO) { runCatching { CloudSync.localFor(store, notebooks, t.notebookId) }.getOrNull() } ?: run {
                waiting = tr("Mengunduh buku…")
                val r = withContext(Dispatchers.IO) { runCatching { CloudSync.download(cloud, store, notebooks, t.notebookId) } }
                waiting = null
                r.onFailure { Toast.makeText(context, cloudError(it), Toast.LENGTH_LONG).show() }
                r.getOrNull()?.also { galleryRefresh++ }
            } ?: return@launch
            request = NoteRequest.Thread(book.id, t.threadId)
            val page = withContext(Dispatchers.IO) { CloudLink.load(store, book.id)?.localPage(t.pageId) }
            openBookChecked(book, book.pages.indexOf(page).coerceAtLeast(0))
        }
    }
    fun quickNote() {
        val open = openNotebook
        if (open != null && open.id == settings.quickNoteId) { request = NoteRequest.Blank(open.id); return }
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { com.drawpaint.app.data.QuickNote.prepare(store, notebooks, settings) } }
            r.onSuccess { (book, page) -> galleryRefresh++; openBookChecked(book, page) }
                .onFailure { Toast.makeText(context, tr("Gagal membuat buku catatan"), Toast.LENGTH_SHORT).show() }
        }
    }
    LaunchedEffect(incomingComment) { incomingComment?.let { onCommentHandled(); alertsOpen = false; openComment(it) } }
    LaunchedEffect(incomingQuickNote) { if (incomingQuickNote) { onQuickNoteHandled(); quickNote() } }
    waiting?.let { msg -> AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text(msg) }) }

    // Dokumen pilihan pengguna atau kiriman aplikasi lain: impor jadi buku catatan lalu buka.
    val importTask = rememberImportTask()
    /** Dokumen terakhir dan namanya; dilanjutkan sendiri kalau ternyata pengguna harus masuk dulu. */
    var docWaiting by remember { mutableStateOf<Pair<Uri, String?>?>(null) }
    fun importDoc(uri: Uri, name: String? = null) {
        docWaiting = uri to name
        importTask.importBook(context, cloud, store, notebooks, uri, name) { nb ->
            docWaiting = null
            galleryRefresh++
            Toast.makeText(context, tr("%1\$s halaman diimpor", nb.pages.size), Toast.LENGTH_SHORT).show()
            openBook(nb)
        }
    }
    LaunchedEffect(incomingDoc) { incomingDoc?.let { onDocHandled(); importDoc(it) } }
    var signingInForDoc by remember { mutableStateOf(false) }
    LaunchedEffect(cloudUser?.id, accountOpen) {
        if (!signingInForDoc) return@LaunchedEffect
        if (cloudUser != null) { signingInForDoc = false; accountOpen = false; docWaiting?.let { (uri, name) -> importDoc(uri, name) } }
        else if (!accountOpen) signingInForDoc = false
    }
    ImportDialog(importTask) { signingInForDoc = true; accountOpen = true }

    // Audio dari aplikasi lain (mis. pesan suara WhatsApp): pilih bukunya, lalu editor buku itu yang mengimpornya.
    var audioFor by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(incomingAudio) { incomingAudio?.let { onAudioHandled(); audioFor = it } }
    audioFor?.let { uri ->
        val fileName = remember(uri) { PdfImport.displayName(context, uri).orEmpty() }
        AudioTargetDialog(fileName, openNotebook?.id, store, notebooks, onDismiss = { audioFor = null }) { target ->
            audioFor = null
            scope.launch {
                val book = withContext(Dispatchers.IO) {
                    runCatching { target.notebookId?.let { notebooks.load(it) } ?: notebooks.create(target.newName.orEmpty(), com.drawpaint.app.data.PaperSpec()) }.getOrNull()
                }
                if (book == null) { Toast.makeText(context, tr("Gagal membuat buku catatan"), Toast.LENGTH_SHORT).show(); return@launch }
                galleryRefresh++
                request = NoteRequest.Audio(book.id, uri)
                openBookChecked(book, book.pages.lastIndex.coerceAtLeast(0), onDenied = { request = null })
            }
        }
    }
    // Ketuk pengingat jadwal kuliah: buka buku mata kuliahnya di halaman terakhir.
    LaunchedEffect(incomingNotebook) {
        val id = incomingNotebook ?: return@LaunchedEffect
        onNotebookHandled()
        val book = withContext(Dispatchers.IO) { runCatching { notebooks.load(id) }.getOrNull() }
        if (book == null) Toast.makeText(context, tr("Buku catatan itu sudah tidak ada"), Toast.LENGTH_SHORT).show()
        else openBookChecked(book, book.pages.lastIndex.coerceAtLeast(0))
    }

    LaunchedEffect(incomingInvite) {
        val t = incomingInvite ?: return@LaunchedEffect
        joinToken = t
        onInviteHandled()
    }
    // Sinkron semua buku saat galeri tampil.
    var bookWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(cloudUser?.id, openId == null && openNotebook == null) {
        if (openId != null || openNotebook != null) { bookWasOpen = true; return@LaunchedEffect }
        // Buku baru ditutup: kartu, selotip, dan raknya langsung dikirim. Beri waktu simpanan terakhir selesai ditulis.
        if (bookWasOpen) { bookWasOpen = false; delay(1500); syncAll(false, minGapMs = 5_000) } else syncAll(false)
    }

    // Gambar dari "Buka dengan" / share: ke karya yang terbuka, atau karya baru seukuran gambar.
    LaunchedEffect(incomingImage) {
        val uri = incomingImage ?: return@LaunchedEffect
        if (openId != null || openNotebook != null) {
            openImage = uri; openImageAsNew = false
        } else {
            val id = withContext(Dispatchers.IO) { createFromImage(context, store, uri) }
            if (id != null) { openImage = uri; openImageAsNew = true; openId = id }
        }
        onIncomingHandled()
    }

    val current = openId
    val nb = openNotebook
    val tabNames by produceState(initialValue = emptyList<Pair<String, String>>(), tabs, galleryRefresh, nb?.name) {
        value = withContext(Dispatchers.IO) {
            tabs.mapNotNull { id -> runCatching { notebooks.load(id) }.getOrNull()?.let { id to ((if (it.locked) "🔒 " else "") + it.name) } }
        }
    }
    if (nb != null && current == null) {
        val idx = pageIndex.coerceIn(0, nb.pages.lastIndex)
        Column(Modifier.fillMaxSize()) {
        if (tabNames.size > 1) NotebookTabs(tabNames, nb.id,
            onSelect = { id -> scope.launch {
                val book = withContext(Dispatchers.IO) { runCatching { notebooks.load(id) }.getOrNull() }
                if (book == null) { tabs = tabs - id; settings.changeTabs(tabs) } else openBookChecked(book, tabPages[id] ?: 0)
            } },
            onClose = { id ->
                val (rest, next) = Tabs.closed(tabs, id, nb.id)
                tabs = rest; settings.changeTabs(rest)
                if (id == nb.id) {
                    val book = next?.let { n -> runCatching { notebooks.load(n) }.getOrNull() }
                    if (book != null) openBookChecked(book, tabPages[book.id] ?: 0) else closeRequest++
                }
            },
        )
        Box(Modifier.weight(1f)) {
        androidx.compose.runtime.key(nb.id) {
            EditorScreen(
                artworkId = nb.pages[idx],
                store = store,
                settings = settings,
                incomingImage = openImage,
                incomingAsNewArtwork = false,
                onIncomingHandled = { openImage = null },
                onBack = {
                    scope.launch { openNotebook = null; afterClose() }
                    // Widget "Lanjut: buku terakhir" mengikuti buku yang baru ditutup.
                    scope.launch(Dispatchers.IO) { runCatching { com.drawpaint.app.TodayWidget.refresh(context) } }
                },
                note = NoteSession(
                    notebook = nb, pageIndex = idx, notebooks = notebooks,
                    onPage = { pageIndex = it },
                    onNotebook = { updated, i ->
                        openNotebook = updated; pageIndex = i
                        session?.onLocalNotebookChanged(updated)
                    },
                    sync = session,
                    signedIn = cloudUser != null,
                    onShare = { sharing = true },
                    focus = openFocus,
                    request = request?.takeIf { it.bookId == nb.id },
                    onRequestDone = { request = null },
                ),
                closeRequest = closeRequest,
            )
        }
        // Transisi: buka buku / pindah tab memudar pelan, pindah halaman lebih cepat.
        RevealScrim(nb.id)
        RevealScrim(idx, PAGE_FADE_MS)
        if (nb.locked) LockGuard(nb, onLeave = { closeRequest++ })
        }
        }
    } else if (current == null) {
        GalleryScreen(
            store, notebooks,
            onOpen = { id, image ->
                openImage = image
                openImageAsNew = image != null
                openId = id
            },
            onOpenNotebook = { book -> openBookChecked(book) },
            onContinue = { book -> openBookChecked(book, book.pages.lastIndex.coerceAtLeast(0)) },
            cloud = cloud,
            externalRefresh = galleryRefresh,
            onAccount = { accountOpen = true },
            onImportDoc = { uri, name -> importDoc(uri, name) },
            onJoin = { joinToken = "" },
            onCloudLibrary = { if (cloudUser == null) accountOpen = true else libraryOpen = true },
            onSearch = { searching = true },
            settings = settings,
            unreadAlerts = unread,
            onAlerts = { alertsOpen = true },
            onQuickNote = { quickNote() },
            release = release,
            onReleaseClosed = { release?.let { com.drawpaint.app.data.AppUpdate(context).dismiss(it) }; release = null },
        )
    } else {
        androidx.compose.runtime.key(current) {
            EditorScreen(
                artworkId = current,
                store = store,
                settings = settings,
                incomingImage = openImage,
                incomingAsNewArtwork = openImageAsNew,
                onIncomingHandled = { openImage = null },
                onBack = { scope.launch { openId = null; afterClose() } },
                closeRequest = closeRequest,
            )
            RevealScrim(current)
        }
    }

    if (sharing) {
        val book = openNotebook
        if (book == null) sharing = false
        else ShareDialog(
            cloud, store, notebooks, book,
            onLinkChanged = { linkVersion++ },
            onNeedAccount = { accountOpen = true },
            onDismiss = { sharing = false },
        )
    }
    if (searching) {
        val books by produceState(initialValue = emptyList<Notebook>(), galleryRefresh) {
            // Buku terkunci tidak ikut dicari supaya isinya tidak terlihat tanpa membuka kunci.
            value = withContext(Dispatchers.IO) { notebooks.list().filterNot { it.locked } }
        }
        HandwritingSearchDialog(
            store = store, books = books, title = tr("Cari tulisan di semua buku"),
            onOpen = { hit -> searching = false; openBook(hit.notebook, hit.pageIndex, hit.pageId to hit.line.bounds) },
            onDismiss = { searching = false },
        )
    }
    if (alertsOpen) AlertsScreen(
        cloud, onOpen = { alertsOpen = false; openComment(it) },
        onLoaded = { p -> unread = p.unread; cloudUser?.let { com.drawpaint.app.CommentAlerts.seen(context, it.id, p) } },
        onDismiss = { alertsOpen = false },
    )
    if (accountOpen) AccountDialog(cloud, onDismiss = { accountOpen = false }, onSyncNow = { syncAll(true) })
    if (libraryOpen) {
        CloudLibraryDialog(
            cloud, store, notebooks,
            onOpen = { libraryOpen = false; galleryRefresh++; openBookChecked(it) },
            onSyncAll = { syncAll(true) },
            onDismiss = { libraryOpen = false },
        )
    }
    joinToken?.let { t ->
        JoinDialog(
            cloud, store, notebooks,
            initialToken = t.ifEmpty { null },
            onNeedAccount = { accountOpen = true },
            onJoined = { book -> joinToken = null; galleryRefresh++; openBookChecked(book) },
            onDismiss = { joinToken = null },
        )
    }

    crashReport?.let { report ->
        CrashDialog(report, onSend = { onCrashHandled(true) }, onDismiss = { onCrashHandled(false) })
    }
}
