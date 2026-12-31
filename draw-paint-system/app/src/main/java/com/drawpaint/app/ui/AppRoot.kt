package com.drawpaint.app.ui

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.PageTurn
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.CommentAlerts
import com.drawpaint.app.CommentTarget
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.I18n
import com.drawpaint.app.TodayWidget
import com.drawpaint.app.data.AppRelease
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.AppUpdate
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.QuickNote
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.cloud.Alerts
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.cloud.SyncSession
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

/** Sisi terpanjang canvas (IM-05, NFR ukuran canvas). */
const val MAX_CANVAS = 4096

/** IM-03: karya baru seukuran gambar (sisi terpanjang maksimal [MAX_CANVAS]). */
fun createFromImage(context: Context, store: ArtworkStore, uri: Uri): String? = runCatching {
    var w = 0; var h = 0
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        w = info.size.width; h = info.size.height
        decoder.setTargetSize(1, 1) // cukup baca ukuran
    }.recycle()
    if (w <= 0 || h <= 0) return null
    val scale = minOf(1f, MAX_CANVAS.toFloat() / max(w, h))
    store.create(tr("Gambar %1\$s", SimpleDateFormat("d MMM ${I18n.clock}", I18n.locale).format(Date())),
        max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()))
}.getOrNull()

@Composable
private fun CrashSheet(onSend: () -> Unit, onDismiss: () -> Unit) = AppSheet(tr("Aplikasi sempat berhenti mendadak"), onDismiss, footer = {
    AppButton(tr("Jangan kirim"), onDismiss, kind = ButtonKind.TEXT)
    AppButton(tr("Kirim laporan"), onSend)
}) {
    Text(tr("Catatan terakhir dipulihkan dari simpanan otomatis. Kirim laporan supaya masalahnya bisa diperbaiki? Isinya hanya info perangkat dan log error, tanpa tulisan atau gambarmu."),
        color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
}

/**
 * Akar aplikasi: perpustakaan, buku atau sketsa yang sedang terbuka, tab, sinkronisasi, dan semua hal yang datang dari
 * luar (berkas, undangan, notifikasi).
 */
@Composable
fun DrawPaintRoot(
    store: ArtworkStore,
    settings: AppSettings,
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
    /** Teks kiriman aplikasi lain, atau berkas teksnya. */
    incomingText: Pair<SharedText?, Uri?>? = null,
    onTextHandled: () -> Unit = {},
    incomingNotebook: String? = null,
    onNotebookHandled: () -> Unit = {},
    incomingPlace: NoteRequest.Place? = null,
    onPlaceHandled: () -> Unit = {},
    incomingComment: CommentTarget? = null,
    onCommentHandled: () -> Unit = {},
    incomingQuickNote: Boolean = false,
    onQuickNoteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val setup = remember { Setup(context, settings) }
    fun toast(text: String, long: Boolean = false) = Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    // ================================================================ yang sedang terbuka
    // FL-02: buka kembali karya yang terakhir sedang dikerjakan.
    var exportFirst by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf(settings.openArtworkId?.takeIf { store.exists(it) }) }
    var openImage by remember { mutableStateOf<Uri?>(null) }
    var openImageAsNew by remember { mutableStateOf(false) }
    val notebooks = remember { NotebookStore(store) }
    // NT: buku catatan yang terbuka + halaman aktif.
    var openNotebook by remember {
        mutableStateOf(settings.openNotebookId?.let { id -> runCatching { notebooks.load(id) }.getOrNull()?.takeIf { it.pages.isNotEmpty() && !it.locked } })
    }
    var pageIndex by remember { mutableIntStateOf(settings.openNotebookPage) }
    var tabs by remember { mutableStateOf(settings.openTabs) }
    fun changeTabs(v: List<String>) { tabs = v; settings.changeTabs(v) }

    LaunchedEffect(openId) { settings.openArtworkId = openId }
    LaunchedEffect(openNotebook?.id) { openNotebook?.id?.let { changeTabs(Tabs.opened(tabs, it)) } }
    LaunchedEffect(openNotebook?.id, pageIndex) {
        settings.openNotebookId = openNotebook?.id
        settings.openNotebookPage = pageIndex
        openNotebook?.let { settings.visited(it, pageIndex) }
    }
    val onShelf = openId == null && openNotebook == null

    // ================================================================ cloud
    val cloud = remember { Cloud.get(context) }
    val aiOffer = rememberAiOffer(cloud)
    val cloudUser by cloud.account.user.collectAsState()
    var linkVersion by remember { mutableIntStateOf(0) }
    /** Buku yang sedang dibagikan (dari rak atau dari dalam buku). */
    var sharing by remember { mutableStateOf<Notebook?>(null) }
    var accountOpen by remember { mutableStateOf(false) }
    var cloudBooksOpen by remember { mutableStateOf(false) }
    /** Null = dialog gabung tertutup; "" = tempel link manual; selain itu token dari link. */
    var joinToken by remember { mutableStateOf<String?>(null) }
    var shelfVersion by remember { mutableIntStateOf(0) }
    var lastSyncAll by remember { mutableLongStateOf(0L) }
    var closeRequest by remember { mutableIntStateOf(0) }
    /** Buku yang dibuka setelah editor yang sekarang selesai menyimpan. */
    var pending by remember { mutableStateOf<Triple<Notebook, Int, Pair<String, FloatArray>?>?>(null) }
    var openFocus by remember { mutableStateOf<Pair<String, FloatArray>?>(null) }
    /** Kata yang dicari di isi semua buku; null = pencarian tertutup. */
    var searching by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val askState = remember { AskState() }

    val session = remember(openNotebook?.id, cloudUser?.id, linkVersion) {
        val book = openNotebook
        if (book == null || cloudUser == null) null
        else CloudLink.load(store, book.id)?.let { SyncSession(context, store, notebooks, cloud, book, it) }
    }
    val currentSession by rememberUpdatedState(session)
    /** Halaman yang terbuka saat bukunya baru tersambung: tulisan sebelum itu belum tercatat di sesi mana pun. */
    var writtenBefore by remember { mutableStateOf<String?>(null) }
    fun linked() { writtenBefore = openNotebook?.pages?.getOrNull(pageIndex); linkVersion++ }
    DisposableEffect(session) {
        session?.start()
        writtenBefore?.let { session?.onPagesChanged(listOf(it)) }
        writtenBefore = null
        onDispose { session?.stop() }
    }
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        s.updates.collect { sent ->
            val cur = openNotebook ?: return@collect
            val u = notebooks.latest(sent.id) ?: sent
            if (cur.id != u.id || u.pages.isEmpty()) return@collect
            // Tetap di halaman yang sama walau urutan berubah.
            val currentPage = cur.pages.getOrNull(pageIndex)
            openNotebook = u
            pageIndex = u.pages.indexOf(currentPage).takeIf { it >= 0 }
                ?: currentPage?.let(PageTurn::replacement)?.let(u.pages::indexOf)?.takeIf { it >= 0 } ?: pageIndex.coerceIn(0, u.pages.lastIndex)
        }
    }

    fun syncAll(force: Boolean, minGapMs: Long = 60_000) {
        if (cloudUser == null || (!force && !cloud.account.autoSync)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAll < minGapMs) return
        lastSyncAll = now
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching {
                CloudSync.syncAll(context, cloud, store, notebooks, openNotebook?.id, tabs = settings).also {
                    cloudUser?.let { u -> runCatching { StudyStats.of(context).sync(cloud.api, u.id) } }
                }
            } }
            // Tab dari perangkat lain (buku yang sedang dibuka tetap jadi tab).
            tabs = settings.openTabs.let { t -> openNotebook?.id?.let { Tabs.opened(t, it) } ?: t }
            shelfVersion++
            // Buku yang dibuka selagi unggahan pertamanya berjalan baru tersambung sekarang.
            openNotebook?.let { b -> if (currentSession == null && cloudUser != null && CloudLink.load(store, b.id) != null) linked() }
            r.onSuccess { res ->
                if (res.alarmsChanged) DrawPaintApp.ioScope.launch { runCatching { ClassReminders.rescheduleAll(context) } }
                if (force || res.downloaded > 0) {
                    val parts = listOfNotNull(
                        res.published.takeIf { it > 0 }?.let { tr("%1\$s diunggah", it) },
                        res.downloaded.takeIf { it > 0 }?.let { tr("%1\$s diunduh", it) },
                        res.failed.takeIf { it > 0 }?.let { tr("%1\$s gagal", it) },
                        if (res.soundWaiting) tr("rekaman menyusul lewat Wi-Fi") else null,
                    )
                    toast(if (parts.isEmpty()) tr("Semua buku sudah tersinkron") else tr("Sinkron: ") + parts.joinToString(", "))
                }
            }.onFailure { if (force) toast(cloudError(it), long = true) }
        }
    }

    fun openBook(book: Notebook, page: Int, focus: Pair<String, FloatArray>? = null) {
        if (openNotebook?.id == book.id) return
        val b = if (book.pages.isEmpty()) runCatching { notebooks.addPage(book, -1) }.getOrNull() ?: return else book
        // Dibaca langsung dari state: fungsi ini disimpan oleh `lib`, jadi `onShelf` di atas bisa sudah basi di sini.
        if (openId != null || openNotebook != null) { pending = Triple(b, page, focus); closeRequest++ }
        else { pageIndex = page.coerceIn(0, b.pages.lastIndex); openFocus = focus; openNotebook = b }
    }
    /** Buka buku; buku terkunci minta sidik jari atau kunci layar dulu. [page] null = halaman terakhir yang dibuka. */
    fun openBookChecked(book: Notebook, page: Int? = null, focus: Pair<String, FloatArray>? = null, onDenied: () -> Unit = {}) {
        val fresh = runCatching { notebooks.load(book.id) }.getOrDefault(book)
        val at = page ?: settings.lastPages[fresh.id]?.indexIn(fresh) ?: 0
        if (!fresh.locked || openNotebook?.id == fresh.id) { openBook(fresh, at, focus); return }
        BookLock.authenticate(context, tr("Buka \"%1\$s\"", fresh.name)) { ok -> if (ok) openBook(fresh, at, focus) else onDenied() }
    }
    fun afterClose() {
        val (book, page, focus) = pending ?: return
        pageIndex = page.coerceIn(0, book.pages.lastIndex); openFocus = focus
        openNotebook = book; pending = null
    }

    // ================================================================ notifikasi komentar, catatan cepat, versi baru
    var request by remember { mutableStateOf<NoteRequest?>(null) }
    var alertsOpen by remember { mutableStateOf(false) }
    var unread by remember(cloudUser?.id) { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<AppRelease?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(cloudUser?.id) {
        CommentAlerts.schedule(context, cloudUser != null)
        withContext(Dispatchers.IO) { runCatching { StudyStats.of(context).forgetOthers(cloudUser?.id ?: -1L) } }
    }
    // Lonceng diperbarui selama rak terlihat; di dalam buku, komentar muncul langsung lewat koneksi realtime.
    LaunchedEffect(cloudUser?.id, onShelf, alertsOpen) {
        val user = cloudUser ?: return@LaunchedEffect
        if (!onShelf || alertsOpen) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val page = Alerts.load(cloud.api, unreadOnly = true)
                    unread = page.unread
                    CommentAlerts.seen(context, user.id, page)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { /* offline: coba lagi nanti */ }
                delay(60_000)
            }
        }
    }
    LaunchedEffect(onShelf) {
        if (onShelf) release = withContext(Dispatchers.IO) { runCatching { AppUpdate(context).check(cloud.api) }.getOrNull() }
    }

    fun openComment(t: CommentTarget) {
        if (cloudUser == null) { accountOpen = true; return }
        scope.launch {
            val book = withContext(Dispatchers.IO) { runCatching { CloudSync.localFor(store, notebooks, t.notebookId) }.getOrNull() } ?: run {
                waiting = tr("Mengunduh buku…")
                val r = withContext(Dispatchers.IO) { runCatching { CloudSync.download(cloud, store, notebooks, t.notebookId) } }
                waiting = null
                r.onFailure { toast(cloudError(it), long = true) }
                r.getOrNull()?.also { shelfVersion++ }
            } ?: return@launch
            request = NoteRequest.Thread(book.id, t.threadId)
            val page = withContext(Dispatchers.IO) { CloudLink.load(store, book.id)?.localPage(t.pageId) }
            openBookChecked(book, book.pages.indexOf(page).coerceAtLeast(0))
        }
    }
    fun openPlace(p: NoteRequest.Place) {
        scope.launch {
            val book = withContext(Dispatchers.IO) { runCatching { notebooks.load(p.bookId) }.getOrNull() }
            if (book == null) { toast(tr("Buku catatan itu sudah tidak ada")); return@launch }
            val at = book.pages.indexOf(p.pageId)
            if (at < 0) {
                if (p.pageId.isNotEmpty()) toast(tr("Halamannya sudah dihapus"))
                openBookChecked(book)
                return@launch
            }
            request = p
            openBookChecked(book, at, onDenied = { request = null })
        }
    }
    fun quickNote() {
        val open = openNotebook
        if (open != null && open.id == settings.quickNoteId) { request = NoteRequest.Blank(open.id); return }
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { QuickNote.prepare(store, notebooks, settings) } }
            r.onSuccess { (book, page) -> shelfVersion++; openBookChecked(book, page) }.onFailure { toast(tr("Gagal membuat buku catatan")) }
        }
    }
    LaunchedEffect(incomingComment) { incomingComment?.let { onCommentHandled(); alertsOpen = false; openComment(it) } }
    LaunchedEffect(incomingPlace) { incomingPlace?.let { onPlaceHandled(); openPlace(it) } }
    LaunchedEffect(incomingQuickNote) { if (incomingQuickNote) { onQuickNoteHandled(); quickNote() } }

    // ================================================================ berkas dari pengguna atau aplikasi lain
    val importTask = rememberImportTask()
    /** Dokumen terakhir dan namanya; dilanjutkan sendiri kalau ternyata pengguna harus masuk dulu. */
    var docWaiting by remember { mutableStateOf<DocWaiting?>(null) }
    /** Dokumen yang belum dipilih mau menjadi halaman atau gambar. */
    var docChoice by remember { mutableStateOf<DocWaiting?>(null) }
    fun startDoc(doc: DocWaiting) {
        docWaiting = doc
        importTask.importBook(context, cloud, store, notebooks, doc.uri, doc.name, doc.board) { (made, total) ->
            val nb = if (doc.folder.isEmpty()) made else notebooks.updateShelf(made) { it.copy(folder = doc.folder) }
            docWaiting = null
            shelfVersion++
            toast(if (doc.board) sheetsSaid(total) else tr("%1\$s halaman diimpor", total))
            openBook(nb, 0)
        }
    }
    /** [name] terisi = hasil pindaian, yang selalu menjadi halaman. */
    fun importDoc(uri: Uri, name: String? = null, folder: String = "") {
        val doc = DocWaiting(uri, name, folder)
        if (name != null) startDoc(doc) else docChoice = doc
    }
    LaunchedEffect(incomingDoc) { incomingDoc?.let { onDocHandled(); importDoc(it) } }
    var signingInForDoc by remember { mutableStateOf(false) }
    LaunchedEffect(cloudUser?.id, accountOpen) {
        if (!signingInForDoc) return@LaunchedEffect
        if (cloudUser != null) { signingInForDoc = false; accountOpen = false; docWaiting?.let(::startDoc) }
        else if (!accountOpen) signingInForDoc = false
    }

    // Audio dari aplikasi lain (mis. pesan suara WhatsApp): pilih bukunya, lalu editor buku itu yang mengimpornya.
    var audioFor by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(incomingAudio) { incomingAudio?.let { onAudioHandled(); audioFor = it } }

    // Teks atau alamat web dari aplikasi lain (mis. Chrome): pilih bukunya, lalu editor buku itu yang menaruhnya.
    var textFor by remember { mutableStateOf<SharedText?>(null) }
    LaunchedEffect(incomingText) {
        val (text, file) = incomingText ?: return@LaunchedEffect
        val found = text ?: file?.let { withContext(Dispatchers.IO) { SharedText.read(context, it) } }
        onTextHandled()
        if (found == null) toast(tr("Tidak ada teks di kiriman itu")) else textFor = found
    }

    // Ketuk pengingat jadwal: buka bukunya di halaman terakhir.
    LaunchedEffect(incomingNotebook) {
        val id = incomingNotebook ?: return@LaunchedEffect
        onNotebookHandled()
        val book = withContext(Dispatchers.IO) { runCatching { notebooks.load(id) }.getOrNull() }
        if (book == null) toast(tr("Buku catatan itu sudah tidak ada")) else openBookChecked(book, book.pages.lastIndex.coerceAtLeast(0))
    }
    LaunchedEffect(incomingInvite) { incomingInvite?.let { joinToken = it; onInviteHandled() } }

    // Sinkron semua buku saat rak tampil.
    var bookWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(cloudUser?.id, onShelf) {
        if (!onShelf) { bookWasOpen = true; return@LaunchedEffect }
        shelfVersion++
        // Buku baru ditutup: kartu, selotip, dan raknya langsung dikirim. Beri waktu simpanan terakhir selesai ditulis.
        if (bookWasOpen) { bookWasOpen = false; delay(1500); shelfVersion++; syncAll(false, minGapMs = 5_000) } else syncAll(false)
    }

    // Gambar dari "Buka dengan" / share: ke karya yang terbuka, atau karya baru seukuran gambar.
    LaunchedEffect(incomingImage) {
        val uri = incomingImage ?: return@LaunchedEffect
        if (!onShelf) { openImage = uri; openImageAsNew = false }
        else withContext(Dispatchers.IO) { createFromImage(context, store, uri) }?.let { openImage = uri; openImageAsNew = true; openId = it }
        onIncomingHandled()
    }

    // ================================================================ perpustakaan & pengaturan
    val lib = remember {
        Library(context, scope, store, notebooks, settings, cloud, LibraryState(settings), LibraryActions(
            openBook = { book, page -> openBookChecked(book, page) },
            openSketch = { id, image -> openImage = image; openImageAsNew = image != null; exportFirst = false; openId = id },
            exportSketch = { id -> openImage = null; exportFirst = true; openId = id },
            importDoc = ::importDoc,
            quickNote = ::quickNote,
            account = { accountOpen = true },
            join = { joinToken = "" },
            searchInside = { searching = it },
            alerts = { alertsOpen = true },
            share = { sharing = it },
            openPlace = ::openPlace,
        ))
    }
    var introAgain by remember { mutableStateOf(false) }
    /** Pengaturan di atas buku yang sedang terbuka; null = tertutup. */
    var settingsOver by remember { mutableStateOf<SettingsPage?>(null) }
    val host = remember {
        SettingsHost(setup, store, cloud,
            account = { accountOpen = true }, intro = { introAgain = true }, trash = { lib.state.go(Place.Trash) }, changed = { shelfVersion++ })
    }

    /** Editor sedang di mode fokus: tab buku ikut disembunyikan. */
    var focused by remember { mutableStateOf(false) }

    val current = openId
    val nb = openNotebook
    val tabInfo by produceState(emptyList<TabInfo>(), tabs, shelfVersion, nb?.name, nb?.cover) {
        value = withContext(Dispatchers.IO) { tabs.mapNotNull { id -> runCatching { notebooks.load(id) }.getOrNull()?.let(TabInfo::of) } }
    }
    if (nb != null && current == null) {
        val idx = pageIndex.coerceIn(0, nb.pages.lastIndex)
        val board = remember(nb.pages[idx]) { runCatching { OpenBoard.has(store.meta(nb.pages[idx])) }.getOrDefault(nb.paper.size.open) }
        // Di HP mendatar tingginya terlalu sedikit untuk tab; kertasnya yang didahulukan.
        val short = shortScreen()
        Column(Modifier.fillMaxSize()) {
            if (tabInfo.size > 1 && !focused && !short) NotebookTabs(tabInfo, nb.id,
                onSelect = { id -> scope.launch {
                    val book = withContext(Dispatchers.IO) { runCatching { notebooks.load(id) }.getOrNull() }
                    if (book == null) changeTabs(tabs - id) else openBookChecked(book)
                } },
                onClose = { id ->
                    val (rest, next) = Tabs.closed(tabs, id, nb.id)
                    changeTabs(rest)
                    if (id == nb.id) {
                        val book = next?.let { n -> runCatching { notebooks.load(n) }.getOrNull() }
                        if (book != null) openBookChecked(book) else closeRequest++
                    }
                },
            )
            Box(Modifier.weight(1f)) {
                key(nb.id) {
                    EditorScreen(
                        artworkId = nb.pages[idx],
                        store = store,
                        setup = setup,
                        incomingImage = openImage,
                        incomingAsNewArtwork = false,
                        onIncomingHandled = { openImage = null },
                        onBack = {
                            scope.launch { openNotebook = null; afterClose() }
                            // Widget "Lanjut: buku terakhir" mengikuti buku yang baru ditutup.
                            scope.launch(Dispatchers.IO) { runCatching { TodayWidget.refresh(context) } }
                        },
                        note = NoteSession(
                            notebook = nb, pageIndex = idx, notebooks = notebooks,
                            onPage = { pageIndex = it },
                            onNotebook = { sent, page ->
                                val updated = notebooks.latest(sent.id) ?: sent
                                pageIndex = updated.pages.indexOf(page ?: nb.pages.getOrNull(pageIndex)).takeIf { it >= 0 } ?: pageIndex.coerceIn(0, updated.pages.lastIndex)
                                openNotebook = updated
                                session?.onLocalNotebookChanged(updated)
                            },
                            sync = session,
                            signedIn = cloudUser != null,
                            onShare = { sharing = openNotebook },
                            onAccount = { accountOpen = true },
                            focus = openFocus,
                            request = request?.takeIf { it.bookId == nb.id },
                            onPlace = { openPlace(it) },
                            onRequestDone = { request = null },
                            board = board,
                        ),
                        closeRequest = closeRequest,
                        onSettings = { settingsOver = it },
                        onFocus = { focused = it },
                    )
                }
                // Hanya saat membuka buku atau pindah tab. Nomor halaman juga berubah selama digulir, jadi tirai di sini membuat layar berkedip.
                RevealScrim(nb.id)
                if (nb.locked) LockGuard(nb, onLeave = { closeRequest++ })
            }
        }
    } else if (current == null) {
        LibraryScreen(lib, host, shelfVersion, unread, release, if (aiOffer?.ask == true) ({ q -> if (q.isNotEmpty()) { askState.again(); askState.question = q }; asking = true }) else null) { release?.let { AppUpdate(context).dismiss(it) }; release = null }
    } else {
        key(current) {
            EditorScreen(
                artworkId = current,
                store = store,
                setup = setup,
                incomingImage = openImage,
                incomingAsNewArtwork = openImageAsNew,
                onIncomingHandled = { openImage = null },
                onBack = { scope.launch { openId = null; afterClose() } },
                closeRequest = closeRequest,
                onSettings = { settingsOver = it },
                exportFirst = exportFirst,
            )
            RevealScrim(current)
        }
    }
    if (onShelf) LaunchedEffect(Unit) { settingsOver = null }
    settingsOver?.let { page -> SettingsOverlay(host, page) { settingsOver = null } }

    // ================================================================ dialog
    waiting?.let { Busy(it) }
    ImportDialog(importTask) { signingInForDoc = true; accountOpen = true }
    docChoice?.let { doc -> DocChoiceSheet(doc.uri, onto = null, onDismiss = { docChoice = null }) { board -> docChoice = null; startDoc(doc.copy(board = board)) } }
    audioFor?.let { uri ->
        val fileName = remember(uri) { PdfImport.displayName(context, uri).orEmpty() }
        AudioTargetDialog(fileName, openNotebook?.id, store, notebooks, onDismiss = { audioFor = null }) { target ->
            audioFor = null
            scope.launch {
                val book = withContext(Dispatchers.IO) {
                    runCatching { target.notebookId?.let { notebooks.load(it) } ?: notebooks.create(target.newName.orEmpty(), settings.defaultPaper) }.getOrNull()
                }
                if (book == null) { toast(tr("Gagal membuat buku catatan")); return@launch }
                shelfVersion++
                request = NoteRequest.Audio(book.id, uri)
                openBookChecked(book, book.pages.lastIndex.coerceAtLeast(0), onDenied = { request = null })
            }
        }
    }
    textFor?.let { text ->
        TextTargetDialog(text, openNotebook?.id, store, notebooks, onDismiss = { textFor = null }) { target ->
            textFor = null
            scope.launch {
                val book = withContext(Dispatchers.IO) {
                    runCatching { target.notebookId?.let { notebooks.load(it) } ?: notebooks.create(target.newName.orEmpty(), settings.defaultPaper) }.getOrNull()
                }
                if (book == null) { toast(tr("Gagal membuat buku catatan")); return@launch }
                shelfVersion++
                request = NoteRequest.Text(book.id, text)
                // Buku yang sedang terbuka: di halaman yang sedang dilihat. Buku lain: di halaman terakhirnya.
                openBookChecked(book, if (openNotebook?.id == book.id) pageIndex.coerceIn(0, book.pages.lastIndex) else book.pages.lastIndex.coerceAtLeast(0), onDenied = { request = null })
            }
        }
    }
    sharing?.let { book ->
        ShareSheet(cloud, store, notebooks, book, onLinkChanged = { linked(); shelfVersion++ }, onNeedAccount = { accountOpen = true }, onDismiss = { sharing = null })
    }
    searching?.let { query ->
        val books by produceState(emptyList<Notebook>(), shelfVersion) {
            // Buku terkunci tidak ikut dicari supaya isinya tidak terlihat tanpa membuka kunci.
            value = withContext(Dispatchers.IO) { notebooks.list().filterNot { it.locked } }
        }
        SearchSheet(store, books, tr("Cari di semua buku"), query, onDismiss = { searching = null }) { hit ->
            searching = null
            openBook(hit.notebook, hit.pageIndex, hit.pageId to hit.line.bounds)
        }
    }
    if (asking && aiOffer?.ask == true) AskSheet(
        aiOffer, cloud, settings, store, askState, here = null, books = { notebooks.list().filterNot { it.locked } }, onDismiss = { asking = false },
    ) { hit ->
        asking = false
        openBookChecked(hit.page.notebook, hit.page.index, hit.line?.let { hit.page.id to it.bounds })
    }
    if (alertsOpen) AlertsSheet(
        cloud, onOpen = { alertsOpen = false; openComment(it) },
        onLoaded = { p -> unread = p.unread; cloudUser?.let { CommentAlerts.seen(context, it.id, p) } },
        onDismiss = { alertsOpen = false },
    )
    if (accountOpen) AccountSheet(cloud, onDismiss = { accountOpen = false }, onSyncNow = { syncAll(true) }, onBooks = { cloudBooksOpen = true })
    if (cloudBooksOpen) CloudBooksSheet(
        cloud, store, notebooks,
        onOpen = { cloudBooksOpen = false; shelfVersion++; openBookChecked(it) },
        onSyncAll = { syncAll(true) },
        onDismiss = { cloudBooksOpen = false },
    )
    joinToken?.let { t ->
        JoinSheet(
            cloud, store, notebooks,
            initialToken = t.ifEmpty { null },
            onNeedAccount = { accountOpen = true },
            onJoined = { book -> joinToken = null; shelfVersion++; openBookChecked(book) },
            onDismiss = { joinToken = null },
        )
    }
    if (introAgain) FullScreenDialog({ introAgain = false }) { Onboarding(again = true) { introAgain = false } }
    if (crashReport != null) CrashSheet(onSend = { onCrashHandled(true) }, onDismiss = { onCrashHandled(false) })
    AppLockGuard(setup)
}
