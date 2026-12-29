package com.drawpaint.app.data.cloud

import android.util.Log
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.data.PageTurn
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.data.storageFull
import com.drawpaint.app.data.text
import com.drawpaint.app.tr
import android.content.Context
import android.os.SystemClock
import com.drawpaint.app.RecordingService
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.engine.InkChange
import com.drawpaint.app.engine.PagePatch
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.Stroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import com.drawpaint.app.CommentAlerts
import com.drawpaint.app.data.News
import com.drawpaint.app.data.NewInk
import com.drawpaint.app.data.Trash

data class OnlineMember(val id: Long, val name: String, val color: String, val role: String)

enum class SyncState { CONNECTING, SYNCING, SYNCED, OFFLINE, ERROR }

data class SyncStatus(val state: SyncState, val message: String? = null, val pending: Int = 0)

/**
 * Sinkron realtime satu buku catatan yang sedang dibuka.
 *
 * - Goresan pen dan stabilo dikirim sebagai op "stroke.add" dan diputar ulang di perangkat lain; goresan yang terhapus
 *   sebagai "stroke.remove".
 * - Perubahan lain (teks, gambar, isi warna, undo, hapus layer...) dikirim sebagai snapshot halaman.
 * - Semua perubahan status berjalan di satu thread [worker] agar urutannya terjaga.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncSession(
    private val context: Context,
    private val store: ArtworkStore,
    private val notebooks: NotebookStore,
    private val cloud: Cloud,
    initial: Notebook,
    private var link: CloudLink,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val book = initial.id
    private var notebook = initial
    /** Selesai begitu buku ini mendapat gilirannya ([SyncTurn]); perubahan dari editor menunggu berurutan. */
    private val ready = CompletableDeferred<Unit>()
    private var realtime: RealtimeClient? = null
    private val me get() = cloud.account.user.value?.id ?: -1L
    private val channel get() = "presence-notebook.${link.remoteId}"
    val remoteId get() = link.remoteId
    /** Ada anggota lain di buku ini. */
    val shared get() = link.shared
    /** Judul buku untuk semua anggota. */
    suspend fun rename(title: String) = cloud.renameRemote(link.remoteId, title)

    private val _status = MutableStateFlow(SyncStatus(SyncState.CONNECTING, pending = link.outbox.size))
    val status: StateFlow<SyncStatus> = _status
    private val _members = MutableStateFlow<List<OnlineMember>>(emptyList())
    val members: StateFlow<List<OnlineMember>> = _members
    private val _viewing = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** Anggota lain yang online → halaman lokal yang sedang mereka buka. */
    val viewing: StateFlow<Map<Long, String>> = _viewing
    private val _role = MutableStateFlow(link.role)
    val role: StateFlow<CloudRole> = _role
    /** Buku berubah karena kolaborator (halaman baru, dihapus, diurutkan, judul). */
    private val _updates = MutableSharedFlow<Notebook>(extraBufferCapacity = 8)
    val updates: SharedFlow<Notebook> = _updates
    /** Halaman yang sedang terbuka diganti snapshot dari kolaborator: editor perlu memuat ulang. */
    private val _reload = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val reload: SharedFlow<String> = _reload
    private val _restored = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Isi halaman yang tidak sedang terbuka diganti kiriman kolaborator. */
    val restored: SharedFlow<String> = _restored

    // ---- dipasang oleh editor (dipanggil di main thread)
    @Volatile var engine: PaintEngine? = null
    /** Simpan halaman ini ke disk, lalu panggil callback: false = tidak tersimpan, atau bukan halaman yang sedang terbuka. */
    var saver: ((String, (Boolean) -> Unit) -> Unit)? = null

    /** Halaman yang terbuka di editor; null selama dimuat dan sesudah ditutup. */
    @Volatile private var openPage: String? = null
    /** Halaman yang sedang dibaca editor dari penyimpanan: isinya tidak boleh diganti di belakangnya. */
    @Volatile private var opening: String? = null
    /** Halaman terbuka yang semua goresan kolaboratornya sudah digambar, jadi yang baru datang langsung digambar juga. */
    private var caughtUp: String? = null
    /** Halaman yang isinya baru diganti di penyimpanan: editor tidak boleh menyimpan isi lama di atasnya. */
    @Volatile private var saveBlocked: String? = null
    /** Halaman di kanvas dan op kolaborator terakhir yang sudah digambar di sana; hanya di main thread. */
    private var drawnPage: String? = null
    private var drawnSeq = -1L
    /** Semua yang menunggu di [PendingOps] saat halaman ini dibuka sudah digambar; juga hanya di main thread. */
    private var drawnAll = false
    /** Urutan goresan kita sendiri, naik terus. Yang sampai [openedAt] dibuat sebelum halamannya dibuka. */
    private val order = AtomicLong(System.currentTimeMillis() * 1000)
    @Volatile private var openedAt = 0L
    /** Goresan kita sampai urutan ini sudah tersimpan di halamannya. */
    private val savedOwn = HashMap<String, Long>()

    fun canSave(localPage: String) = saveBlocked != localPage
    /** Yang sudah ada di kanvas [localPage]. Main thread, tepat sebelum halamannya disimpan. */
    fun drawnUpTo(localPage: String) =
        if (drawnPage != localPage) PendingOps.Drawn(-1, -1) else PendingOps.Drawn(drawnSeq, if (drawnAll) order.get() else -1)
    /** [localPage] sudah tersimpan bersama semua yang ada di [drawn]. */
    fun onPageSaved(localPage: String, drawn: PendingOps.Drawn) = synchronized(savedOwn) {
        savedOwn[localPage] = max(savedOwn[localPage] ?: -1L, drawn.own)
        PendingOps.dropUpTo(store, localPage, drawn)
    }

    private val ledger = ChangeLedger()
    private val watch = NewsWatch(store, book)
    /** Layarnya menyala dengan buku ini di depan. */
    @Volatile private var watching = true
    /** Sedang mengejar yang terlewat: yang datang sekarang ditulis selagi kita tidak ada. */
    private var catching = false
    private val _news = MutableStateFlow(NewsState())
    /** Yang ditulis anggota lain dan belum kita lihat. */
    val news: StateFlow<NewsState> = _news
    /** Op diterima dan digambar berurutan, dari mana pun datangnya. Urutan kunci: [snapLock], [opsLock], [pagesLock]. */
    private val opsLock = Mutex()
    /** Isi halaman dikirim atau diambil satu per satu. */
    private val snapLock = Mutex()
    /** Halaman yang isinya di server lebih baru daripada di sini -> seq isi itu. */
    private val behind: MutableMap<String, Long> = ConcurrentHashMap()
    /** Op terakhir tiap halaman, punya siapa pun. */
    private val lastOp = HashMap<String, Long>()
    /** Berapa kali halaman ditandai perlu dikirim: yang berubah lagi selama dikirim tetap tercatat belum terkirim. */
    private val changes = HashMap<String, Int>()
    /** Layer tiap halaman yang sudah dikenal server. */
    private val known = HashMap<String, Set<String>>()
    /** Halaman lain yang baru menerima goresan kolaborator, dimasukkan ke isinya setelah jeda. */
    private var settleJob: Job? = null
    private var snapshotJob: Job? = null
    private val pushSignal = Channel<Unit>(Channel.CONFLATED)
    /** Halaman yang pratinjau web-nya perlu dikirim ulang (diakses di [worker]). */
    private val dirtyPreviews = LinkedHashSet<String>()
    @Volatile private var lastLocalEdit = 0L
    private var lastRemoteOrder: List<String> = emptyList()
    private var started = false

    // ================================================================== siklus hidup

    fun start() {
        if (started) return
        started = true
        SyncTurn.want(book)
        scope.launch(worker) {
            SyncTurn.take(book)
            // Pengiriman di latar baru saja selesai: yang tersimpan bisa lebih baru daripada saat bukunya dibuka.
            CloudLink.load(store, book)?.let { link = it }
            notebooks.latest(book)?.let { if (it != notebook) { notebook = it; _updates.tryEmit(it) } }
            watch.load(); tellNews()
            ready.complete(Unit)
            connect()
        }
        scope.launch { ready.await(); for (s in pushSignal) { delay(120); withContext(worker) { reaching { pushNow() } } } }
        scope.launch { ready.await(); while (true) { delay(LIVE_INTERVAL_MS); withContext(worker) { reaching { soundLock.withLock { pushLive() } } } } }
        scope.launch { ready.await(); while (true) { delay(PREVIEW_INTERVAL_MS); withContext(worker) { reaching { pushPreviews() } } } }
    }

    private fun onWorker(block: suspend () -> Unit) = scope.launch(worker) { ready.await(); reaching(block) }

    /** Server bisa tidak terjangkau kapan saja: itu menjadi status buku ini, bukan galat yang menghentikan aplikasi. */
    private suspend fun reaching(block: suspend () -> Unit) { try { block() } catch (e: IOException) { failed(e) } }

    fun stop() {
        onWorker {
            openPage = null; caughtUp = null
            try {
                // Didaftarkan dulu: aplikasinya bisa langsung ditutup juga.
                if (hasRest()) SyncWorker.enqueue(context)
                if (CloudSync.soundWaiting(store, notebooks, notebook)) SyncWorker.enqueueSound(context)
                withTimeoutOrNull(LAST_STROKES_MS) { pushOps() }
                realtime?.disconnect()
                // Foto, teks, dan kertas baru dikirim sebagai isi halaman, yang lebih lama daripada goresan.
                SyncTurn.yielding(book, LAST_PAGES_MS) { pushNow() }
                save()
                if (hasRest()) SyncWorker.enqueue(context)
            } catch (e: IOException) {
                Log.w("SyncSession", "Buku tidak tersimpan saat ditutup", e)
            } finally {
                SyncTurn.leave(book)
                scope.cancel()
            }
        }
    }

    private fun hasRest() = CloudSync.hasRest(link)

    /**
     * Kirim goresan dan isi halaman yang tertinggal di buku yang tidak sedang dibuka; gilirannya dipegang pemanggil.
     * True = koneksinya putus, coba lagi nanti.
     */
    suspend fun sendRest(): Boolean = once { pushNow() }

    /** Seperti [sendRest], untuk rekaman suara yang belum lengkap di server. */
    suspend fun sendSound(): Boolean = once { syncRecordings() }

    private suspend fun once(work: suspend () -> Unit): Boolean {
        ready.complete(Unit)
        try { withContext(worker) { work() } } finally { save(); scope.cancel() }
        return _status.value.state == SyncState.OFFLINE
    }

    private suspend fun connect() {
        _status.value = SyncStatus(SyncState.CONNECTING, pending = link.outbox.size)
        try {
            val cfg = cloud.realtime()
            val rt = RealtimeClient(cloud.api, cfg, scope)
            realtime = rt
            rt.subscribe(channel) { event, data -> onWorker { onChannelEvent(event, data) } }
            rt.subscribe("private-App.Models.User.$me") { event, data -> onWorker { onUserEvent(event, data) } }
            rt.connect()
            // Setiap kali tersambung (lagi), kejar event yang terlewat.
            scope.launch { rt.connected.collect { if (it) withContext(worker) { catchUp() } } }
            catchUp()
        } catch (e: Exception) {
            failed(e)
            scope.launch { delay(5000); withContext(worker) { if (realtime == null) connect() } }
        }
    }

    private suspend fun catchUp() {
        catching = true
        try {
            _status.value = SyncStatus(SyncState.SYNCING, pending = link.outbox.size)
            refreshMeta()
            // Halaman yang ditambahkan saat buku tidak dibuka (disalin dari buku lain, dipulihkan dari Sampah).
            if (_role.value.canEdit) notebook.pages.filter { it !in link.pages }.forEach { if (ensureRemotePage(it) != null) needsSend(it) }
            refreshPages()
            if (outlineWaits) refreshMeta()
            pull()
            pushNow()
            adoptBehind()
            settleWaiting()
            link.unsent.toList().forEach { uploadSnapshot(it) }
            // Halaman yang berubah saat offline atau sebelum ada penampil web: pratinjaunya dikirim bertahap.
            if (_role.value.canEdit) notebook.pages.filter { previewStale(it) }.forEach { dirtyPreviews.add(it) }
            syncRecordings()
            runCatching { loadComments() }
            if (_status.value.state != SyncState.ERROR) _status.value = SyncStatus(SyncState.SYNCED, pending = link.outbox.size)
            if (behind.isEmpty()) watch.start()
            offerNews()
        } catch (e: Exception) {
            failed(e)
        } finally {
            catching = false
        }
    }

    // ================================================================== yang baru dari anggota lain

    /** [count] = yang belum dilihat. [offer] = halaman-halamannya, kalau perlu ditawarkan sekarang. */
    class NewsState(val count: Int = 0, val offer: List<News.Page> = emptyList(), val names: Map<Long, String> = emptyMap())

    private fun tellNews(offer: List<News.Page> = _news.value.offer) {
        // Yang sudah ditonton sementara tawarannya masih terbuka tidak ditawarkan lagi.
        val left = watch.ledger.items.mapTo(HashSet()) { it.page to it.id }
        _news.value = NewsState(watch.ledger.items.size, offer.filter { p -> p.found.any { (it.ink.page to it.ink.id) in left } }, watch.ledger.names)
    }

    private suspend fun offerNews() {
        val pages = newsReport()
        tellNews(if (watch.offers(pages)) pages else _news.value.offer)
    }

    private suspend fun newsReport(): List<News.Page> {
        val pages = withContext(Dispatchers.Default) { watch.report(notebook.pages) }
        if (pages.any { p -> p.authors.any { it != 0L && it !in watch.ledger.names } }) {
            val names = (_members.value + mentionable()).associate { it.id to it.name }
            watch.name(names.filterKeys { id -> id != me && pages.any { id in it.authors } })
        }
        return pages
    }

    /** Buku ini sedang dilihat atau tidak (layar mati, aplikasi lain di depan). Main thread. */
    fun onWatching(on: Boolean) {
        if (on == watching) return
        watching = on
        if (on) onWorker { offerNews() }
    }

    /** Halaman-halaman dengan yang belum dilihat, yang isinya sudah lengkap di penyimpanan. */
    suspend fun freshPages(): List<News.Page> = withContext(worker) {
        attempt { settleWaiting() }
        newsReport().also { tellNews() }
    }

    fun onNewsSeen(page: News.Page) { onWorker { watch.seen(page.found.map { it.ink }); tellNews() } }
    /** Tawarannya ditutup. Yang belum dilihat tetap bisa dibuka dari menu. */
    fun onNewsDismissed() { onWorker { watch.hush(); tellNews(emptyList()) } }

    /**
     * Yang ada di isi halaman [theirs] dan belum pernah ada di sini ([known] = benih yang sudah dikenal): teks, foto, bentuk, dan
     * goresan yang catatan satu per satunya sudah dipangkas server. [from] = isi halaman terakhir yang kita punya.
     */
    private suspend fun noteAdopted(localPage: String, theirs: Map<String, ByteArray>, known: Set<Long>, from: String?) {
        if (!catching && watching && localPage == openPage) return
        val more = withContext(Dispatchers.Default) { NewsWatch.things(theirs).filter { it.second.seed !in known } }
        if (more.isEmpty()) return
        val (by, at) = senderOf(localPage, from) ?: return
        more.forEach { (_, s) -> watch.note(NewInk(localPage, by, at, s.inkId), here = !catching && watching) }
        if (watch.flush()) tellNews()
    }

    /** Pengirim isi halaman sesudah [from] dan waktunya; 0 = lebih dari satu orang atau tidak diketahui, null = perangkat kita yang lain. */
    private suspend fun senderOf(localPage: String, from: String?): Pair<Long, Long>? {
        val list = runCatching { cloud.api.get("/api/v1/notebooks/${link.remoteId}/pages/${link.pages[localPage]}/snapshots").getJSONArray("data").objects() }.getOrDefault(emptyList())
            .takeWhile { it.optJSONObject("asset")?.text("id") != from }
        val at = list.firstOrNull()?.let { runCatching { OffsetDateTime.parse(it.text("created_at")).toInstant().toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis()
        val who = list.map { it.optLong("created_by") }.distinct()
        if (who.isNotEmpty() && who.all { it == me }) return null
        return (who.filter { it != me }.singleOrNull() ?: 0L) to at
    }

    /** Satu permintaan gagal. */
    private suspend fun failed(e: Exception) {
        if (e is CancellationException) return
        if (e is ApiException && e.noAccess) {
            // Bisa jadi hanya satu halaman atau berkas yang sudah tidak ada, atau peran kita berubah: tanyakan bukunya dulu.
            val lost = runCatching { refreshMeta(); refreshPages() }.exceptionOrNull()
            if (lost == null) {
                _status.value = SyncStatus(SyncState.SYNCED, pending = link.outbox.size)
                return
            }
            if (lost is Exception && !(lost is ApiException && lost.noAccess)) return failed(lost)
        }
        _status.value = when {
            e is ApiException && e.noAccess -> SyncStatus(SyncState.ERROR, tr("Akses ke buku ini sudah tidak ada"), link.outbox.size)
            e is ApiException && e.status == 401 -> SyncStatus(SyncState.ERROR, tr("Sesi login berakhir. Masuk lagi."), link.outbox.size)
            e is IOException && !storageFull(e) -> SyncStatus(SyncState.OFFLINE, tr("Offline: perubahan disimpan dan dikirim nanti"), link.outbox.size)
            else -> SyncStatus(SyncState.ERROR, reasonOf(e), link.outbox.size)
        }
    }

    private fun save() = CloudLink.update(store, notebook.id, link)

    // ================================================================== dari editor

    /** Editor mulai membaca [localPage] dari penyimpanan. Dipanggil di main thread. */
    fun onPageOpening(localPage: String) { opening = localPage }

    /** Halaman [localPage] sudah dimuat dan siap: gambar goresan kolaborator yang tertunda. */
    fun onPageOpened(localPage: String) {
        if (saveBlocked == localPage) saveBlocked = null
        drawnPage = localPage; drawnSeq = -1L; drawnAll = false
        openedAt = order.get()
        ledger.opened(localPage)
        onWorker {
            openPage = localPage; caughtUp = null
            if (opening == localPage) opening = null
            if (watching && watch.visited(localPage)) tellNews()
            announceViewing()
            if (_role.value.canEdit && previewStale(localPage)) dirtyPreviews.add(localPage)
            if (!awaitShown(localPage)) return@onWorker
            opsLock.withLock { drawWaiting(localPage) }
            // Isinya tadi menunggu tulisan-tulisan ini; lihat [upload].
            if (caughtUp == localPage && localPage in link.unsent) markSnapshot(localPage)
            if (localPage in behind) attempt { adoptBehind() }
        }
    }

    /** Mesin gambar menyusul beberapa saat sesudah editornya; sebelum itu goresannya tidak punya tempat. False = halamannya sudah ditutup. */
    private suspend fun awaitShown(localPage: String): Boolean {
        withTimeoutOrNull(OPEN_WAIT_MS) { while (openPage == localPage && engine?.shows(localPage) != true) delay(OPEN_POLL_MS) }
        return openPage == localPage && engine?.shows(localPage) == true
    }

    /** Gambar semua goresan kolaborator yang tercatat untuk halaman yang terbuka ([opsLock] dipegang pemanggil). */
    private suspend fun drawWaiting(localPage: String) {
        if (openPage != localPage || caughtUp == localPage) return
        // Yang kita tulis sesudah halamannya dibuka sudah ada di kanvas.
        val ops = PendingOps.read(store, localPage).filter { op -> PendingOps.ownOrder(op).let { it == null || it <= openedAt } }
        val drawn = withContext(Dispatchers.Main) {
            ops.all { drawRemote(localPage, it) }.also { if (it && drawnPage == localPage) drawnAll = true }
        }
        if (drawn && openPage == localPage) caughtUp = localPage
    }

    fun onPageClosed(localPage: String) {
        snapshotJob?.cancel()
        onWorker {
            if (openPage == localPage) { openPage = null; caughtUp = null }
            // Halaman ditutup = sudah tersimpan: isinya yang belum terkirim dan pratinjaunya tidak perlu menunggu jeda lagi.
            if (localPage in link.unsent) pushSignal.trySend(Unit)
            if (localPage in behind) attempt { adoptBehind() }
            settleLater()
            if (localPage in dirtyPreviews) { delay(PREVIEW_CLOSE_DELAY_MS); pushPreviews() }
        }
    }

    private fun settleLater() {
        settleJob?.cancel()
        settleJob = scope.launch { delay(SETTLE_MS); onWorker { attempt { settleWaiting() } } }
    }

    /** Masukkan goresan yang menunggu ke halaman-halaman yang tidak sedang terbuka, supaya terlihat tanpa membukanya. */
    private suspend fun settleWaiting() {
        for (page in notebook.pages) if (page != openPage && page != opening && PendingOps.has(store, page)) settle(page)
    }

    /** False = masih ada yang menunggu di [localPage]. */
    private suspend fun settle(localPage: String): Boolean {
        if (!PendingOps.has(store, localPage)) return true
        // Layer tujuannya bisa jadi baru datang bersama isi halaman yang lebih baru.
        if (localPage in behind) return false
        val done = withContext(Dispatchers.Default) {
            store.writing(localPage) { localPage != openPage && localPage != opening && !SyncTurn.wanted(book) && WaitingInk.settle(store, localPage) }
        }
        if (done) _restored.tryEmit(localPage)
        return done
    }

    private suspend fun attempt(block: suspend () -> Unit) { try { block() } catch (e: Exception) { failed(e) } }

    /** Goresan baru dari pengguna di halaman [localPage]. Dipanggil di main thread. */
    fun onLocalStroke(localPage: String, stroke: Stroke, layerName: String?, replayable: Boolean = true) {
        if (!_role.value.canEdit) return
        lastLocalEdit = SystemClock.uptimeMillis()
        onWorker { dirtyPreviews.add(localPage) }
        // Tidak bisa diputar ulang persis di perangkat lain: kirim isi halaman saja.
        if (!replayable) { onWorker { markSnapshot(localPage) }; return }
        ledger.told(localPage)
        val payload = StrokeCodec.encode(stroke, layerName)
        val at = order.incrementAndGet()
        onWorker {
            if (payload.toString().length > MAX_PAYLOAD || !serverKnows(localPage, stroke.layerId, layerName)) markSnapshot(localPage)
            else enqueue(localPage, listOf(InkOps.ADD to payload), at)
        }
    }

    /** Goresan di layer yang belum pernah dikirim tidak punya tempat di perangkat lain; layernya harus sampai dulu bersama isi halamannya. */
    private fun serverKnows(localPage: String, layerId: String, name: String?): Boolean =
        name == NotebookStore.INK_LAYER || name == NotebookStore.HIGHLIGHT_LAYER || layerId in known.getOrPut(localPage) { PageBase.layerIds(store, localPage) }

    /**
     * Penerima perubahan tinta di halaman [localPage] (penghapus, coret untuk menghapus, rapikan), dipanggil di thread GL
     * sebelum perubahannya dilaporkan ke [onPageChanged].
     */
    fun inkSink(localPage: String): (InkChange) -> Unit = sink@{ change ->
        if (!_role.value.canEdit) return@sink
        lastLocalEdit = SystemClock.uptimeMillis()
        // Terlalu besar untuk op: tidak dicatat, jadi [onPageChanged] mengirim isi halamannya.
        val fits = InkOps.fits(change)
        if (fits) ledger.told(localPage)
        val at = order.incrementAndGet()
        onWorker {
            dirtyPreviews.add(localPage)
            if (!fits) return@onWorker
            if (serverKnows(localPage, change.layerId, change.layerName)) enqueue(localPage, InkOps.encode(change), at) else markSnapshot(localPage)
        }
    }

    /** [at] = urutannya, lihat [order]. */
    private fun enqueue(localPage: String, ops: List<Pair<String, JSONObject>>, at: Long) {
        for ((type, payload) in ops) {
            val id = UUID.randomUUID().toString()
            link.mine.add(id)
            link.outbox.add(JSONObject().put("client_op_id", id).put("type", type).put("local_page", localPage).put("payload", payload))
        }
        // Begitu terkirim, anggota lain melihatnya; di sini pun harus tetap ada walau aplikasinya mati sebelum halamannya disimpan.
        synchronized(savedOwn) {
            if (at > (savedOwn[localPage] ?: -1L)) PendingOps.append(store, localPage, ops.map { (type, payload) -> again(type, payload, at) })
        }
        save()
        _status.value = _status.value.copy(pending = link.outbox.size)
        pushSignal.trySend(Unit)
    }

    /**
     * Isi halaman berubah [count] kali. Kalau lebih banyak dari goresan yang dikirim satu per satu (punya kita dan
     * kolaborator), ada perubahan lain: kirim isi halamannya setelah jeda singkat.
     */
    fun onPageChanged(localPage: String, count: Int) {
        // Ditandai belum terkirim: kalau kolaborator mengirim snapshot lebih dulu, isinya digabung, bukan ditimpa.
        if (ledger.changed(localPage, count) && _role.value.canEdit) onWorker { markSnapshot(localPage) }
    }

    /** Halaman [ids] diubah langsung di penyimpanan, bukan lewat kanvas (kertasnya diganti, versi lamanya dipulihkan). */
    fun onPagesChanged(ids: List<String>) {
        if (!_role.value.canEdit || ids.isEmpty()) return
        onWorker {
            ids.forEach { needsSend(it); dirtyPreviews.add(it) }
            ids.forEach { uploadSnapshot(it) }
        }
    }

    /** Buku diubah di editor (halaman ditambah, dihapus, disalin, dipindah; ganti nama; rekaman) dan sudah disimpan. */
    fun onLocalNotebookChanged(changed: Notebook) {
        onWorker {
            val before = notebook
            // Selama menunggu giliran, buku bisa berubah lagi. Yang dikirim selalu keadaan terakhir.
            val updated = notebooks.latest(changed.id) ?: changed
            notebook = updated
            if (updated.recordings != before.recordings) scheduleRecordings(RECORDING_SETTLE_MS)
            if (!_role.value.canEdit) return@onWorker
            try {
                if (updated.name != before.name) renameRemote(updated.name)
                pushPages().forEach { uploadSnapshot(it) }
                // Daftar isi sesudah halaman baru punya id server.
                if (updated.outlineUpdatedAt > link.outlineSentAt) {
                    if (ShelfSync.pushOutline(cloud.api, link, updated, socketId())) save() else refreshMeta()
                }
                save()
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    /** Daftar halaman dikirim atau diambil bergiliran: halaman yang baru separuh diunduh jangan dikira sudah dihapus di sini. */
    private val pagesLock = Mutex()

    /** Samakan daftar halaman di server dengan buku ini; hasilnya halaman baru yang isinya belum dikirim. */
    private suspend fun pushPages(): List<String> = pagesLock.withLock {
        val fresh = notebook.pages.filter { it !in link.pages && ensureRemotePage(it) != null }
        // Dibaca lagi: selama menunggu server, daftarnya bisa berubah.
        val pages = notebook.pages
        link.pages.keys.filter { it !in pages }.forEach { local ->
            val remote = link.pages.remove(local) ?: return@forEach
            runCatching { cloud.api.delete("/api/v1/notebooks/${link.remoteId}/pages/$remote", socketId = socketId()) }.onFailure { /* halaman sudah tidak ada */ }
        }
        val order = pages.mapNotNull { link.pages[it] }
        if (order != lastRemoteOrder && order.isNotEmpty()) {
            try {
                cloud.api.put("/api/v1/notebooks/${link.remoteId}/pages/order", JSONObject().put("order", JSONArray(order)), socketId())
                lastRemoteOrder = order
            } catch (e: ApiException) {
                if (e.status == 422) pullPages() else throw e
            }
        }
        fresh
    }

    // ================================================================== kirim

    private fun socketId() = realtime?.socketId?.value

    private suspend fun pushNow() {
        if (!_role.value.canEdit) return
        pushOps()
        if (link.outbox.isEmpty()) link.unsent.toList().forEach { uploadSnapshot(it) }
    }

    /** Kirim antrean goresan saja. [uploadSnapshot] memakai ini, bukan [pushNow], supaya keduanya tidak saling memanggil. */
    private suspend fun pushOps() {
        var backoff = 2000L
        while (link.outbox.isNotEmpty()) {
            val batch = link.outbox.take(100)
            val ops = JSONArray()
            val sent = ArrayList<JSONObject>()
            // Yang ditolak server bisa juga halaman barunya; goresannya belum dikirim, jadi tetap di antrean.
            var sending = false
            try {
                for (op in batch) {
                    val local = op.text("local_page")
                    val remote = link.pages[local] ?: ensureRemotePage(local)
                    if (remote == null) { link.outbox.remove(op); continue }
                    ops.put(JSONObject().put("client_op_id", op.getString("client_op_id")).put("type", op.getString("type"))
                        .put("page_id", remote).put("payload", op.getJSONObject("payload")))
                    sent.add(op)
                }
                if (ops.length() == 0) { save(); continue }
                sending = true
                val res = cloud.api.post("/api/v1/notebooks/${link.remoteId}/ops", JSONObject().put("ops", ops), socketId())
                link.outbox.removeAll(sent.toSet())
                // Kalau op kita langsung menyambung seq terakhir, majukan seq tanpa menarik ulang.
                val results = res.getJSONArray("results").objects().filter { !it.isNull("seq") }
                val pageOf = sent.associate { it.getString("client_op_id") to it.text("local_page") }
                for (r in results) pageOf[r.text("client_op_id")]?.let { noteOp(it, r.getLong("seq")) }
                val seqs = results.filter { !it.optBoolean("duplicate") }.map { it.getLong("seq") }.sorted()
                if (seqs.isNotEmpty() && seqs.first() == link.appliedSeq + 1 && seqs.last() - seqs.first() == (seqs.size - 1).toLong()) {
                    link.appliedSeq = seqs.last()
                }
                save()
                backoff = 2000L
                _status.value = SyncStatus(SyncState.SYNCED, pending = link.outbox.size)
            } catch (e: ApiException) {
                if (!sending && e.status != 429) { failed(e); return }
                when (e.status) {
                    403, 404 -> { failed(e); return }
                    422 -> { link.outbox.removeAll(sent.toSet()); save() } // data ditolak: buang agar antrean tidak macet
                    429 -> delay(5000)
                    else -> { failed(e); return }
                }
            } catch (e: IOException) {
                failed(e)
                delay(backoff)
                backoff = min(backoff * 2, 30_000L)
                if (realtime?.connected?.value != true && backoff >= 16_000L) return
            }
        }
    }

    private suspend fun ensureRemotePage(local: String): String? {
        link.pages[local]?.let { return it }
        if (local !in notebook.pages) return null
        val body = JSONObject().put("client_ref", local).put("position", notebook.pages.indexOf(local)).turnedFrom(store, link, local)
        val res = cloud.api.post("/api/v1/notebooks/${link.remoteId}/pages", body, socketId())
        val id = res.getJSONObject("data").getString("id")
        link.pages[local] = id
        PageTurn.told(store, local)
        save()
        // Komentar di halaman yang diputar dipindahkan server, dan kabarnya hanya dikirim ke anggota lain.
        if (body.has("turned")) runCatching { loadComments() } else placeComments()
        return id
    }

    private fun needsSend(localPage: String, yes: Boolean = true) {
        if (if (yes) link.unsent.add(localPage) else link.unsent.remove(localPage)) save()
    }

    /** Goresan kita sendiri untuk [PendingOps]. */
    private fun again(type: String, payload: JSONObject, at: Long) = PendingOps.own(JSONObject().put("seq", 0).put("type", type).put("payload", payload), at)

    private fun noteOp(localPage: String, seq: Long) { lastOp[localPage] = max(lastOp[localPage] ?: 0L, seq) }

    /** Isi [localPage] berubah dan perlu dikirim; ditunda sebentar supaya perubahan yang beruntun dikirim sekaligus. */
    private fun markSnapshot(localPage: String) {
        needsSend(localPage)
        changes[localPage] = (changes[localPage] ?: 0) + 1
        dirtyPreviews.add(localPage)
        snapshotJob?.cancel()
        // Yang dibatalkan hanya jedanya, bukan pengiriman yang sudah berjalan.
        snapshotJob = scope.launch { delay(SNAPSHOT_DELAY_MS); onWorker { uploadSnapshot(localPage) } }
    }

    private suspend fun uploadSnapshot(localPage: String) = attempt { snapLock.withLock { upload(localPage) } }

    /**
     * Kirim isi halaman, setelah semua goresan kita terkirim. Isi itu dinyatakan memuat semua op sampai seq tertentu; op
     * sesudahnya diputar ulang di atasnya oleh yang menerimanya. Karena itu halaman yang masih menunggu tulisan ([PendingOps])
     * belum dikirim: tulisan itu akan terhapus di sana. Isi dari kolaborator yang lebih baru digabung dulu.
     */
    private suspend fun upload(localPage: String) {
        if (!_role.value.canEdit || localPage !in notebook.pages) { needsSend(localPage, false); return }
        needsSend(localPage)
        var rounds = 0
        while (rounds++ < MAX_ROUNDS) {
            pushOps()
            if (link.outbox.isNotEmpty()) return
            pull()
            val remote = ensureRemotePage(localPage) ?: return
            if (localPage in behind && !adopt(localPage, newest()[remote])) return
            val upTo = link.appliedSeq
            val mark = changes[localPage]
            if (localPage == openPage) {
                if (!saveOpenPage(localPage)) return
                if (PendingOps.read(store, localPage).any { PendingOps.ownOrder(it) == null && it.optLong("seq") <= upTo }) return
            } else if (!settle(localPage)) return
            val zip = tempZip("mine")
            try {
                PageArchive.zip(store, localPage, zip)
                // Selagi disimpan, ada goresan baru: isinya sudah memuat lebih dari [upTo], jadi goresan itu bisa tergambar dua kali di sana.
                val newer = link.outbox.any { it.text("local_page") == localPage } || (lastOp[localPage] ?: 0L) > upTo
                if (newer && rounds < MAX_ROUNDS) continue
                val base = link.bases[localPage]?.takeIf { PageBase.exists(store, localPage) }
                when (val r = CloudSync.uploadSnapshot(cloud, store, link.remoteId, localPage, remote, upTo, socketId(), base, zip,
                    onSending = { link.sending(localPage, it); save() },
                    onSaved = { link.based(localPage, it, upTo); known.remove(localPage); save() },
                )) {
                    is CloudSync.SnapshotResult.Conflict -> if (!adopt(localPage, Newest(r.assetId, r.seq))) return
                    is CloudSync.SnapshotResult.Saved -> { if (changes[localPage] == mark) needsSend(localPage, false); return }
                    CloudSync.SnapshotResult.Rejected -> { needsSend(localPage, false); return }
                }
            } finally {
                zip.delete()
            }
        }
    }

    // ================================================================== isi halaman dari kolaborator

    /** Isi halaman di server: aset snapshot dan op terakhir yang sudah termasuk di dalamnya. */
    private class Newest(val asset: String, val seq: Long)

    private fun snapshotOf(rp: JSONObject): Newest? =
        rp.optJSONObject("snapshot")?.let { s -> s.text("asset_id").ifEmpty { null }?.let { Newest(it, s.optLong("seq")) } }

    /** Isi terbaru tiap halaman (id server). Selalu ditanyakan lagi: yang tercatat di [behind] bisa sudah kita ganti sendiri. */
    private suspend fun newest(): Map<String, Newest> =
        cloud.api.get("/api/v1/notebooks/${link.remoteId}/pages").getJSONArray("data").objects()
            .mapNotNull { rp -> snapshotOf(rp)?.let { rp.getString("id") to it } }.toMap()

    /** Ambil isi halaman yang lebih baru di server, yang sedang terbuka lebih dulu. */
    private suspend fun adoptBehind() {
        if (behind.isEmpty()) return
        snapLock.withLock {
            val now = newest()
            for (page in behind.keys.sortedByDescending { it == openPage }) adopt(page, link.pages[page]?.let(now::get))
        }
    }

    private enum class Adopted { DONE, /** Halamannya baru dibuka atau ditutup: ulangi dengan cara yang sesuai. */ MOVED, LATER }

    /**
     * Masukkan isi [new] dari server ke halaman di sini tanpa membuang yang kita ubah sendiri ([snapLock] dipegang pemanggil).
     * False = belum bisa sekarang; halamannya tetap tercatat di [behind].
     */
    private suspend fun adopt(localPage: String, new: Newest?): Boolean {
        if (new == null || link.bases[localPage] == new.asset || localPage !in notebook.pages) { behind.remove(localPage); return true }
        behind[localPage] = new.seq
        val zip = tempZip("theirs")
        try {
            cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/${new.asset}/download", zip)
            // Kiriman kita sendiri yang jawabannya tidak sempat tercatat: isi di sini adalah lanjutannya, tidak ada yang digabung.
            if (link.isOurs(localPage, new.asset)) { settled(localPage, new, zip); return true }
            if (link.appliedSeq < new.seq) pull()
            val theirs = PageMerge.readZip(zip)
            val base = baseUpTo(localPage, new.seq)
            val from = link.bases[localPage]
            val had = if (watch.on) withContext(Dispatchers.Default) { (NewsWatch.things(watch.content(localPage)) + NewsWatch.things(base?.page.orEmpty())).mapTo(HashSet()) { it.second.seed } } else null
            repeat(MAX_ROUNDS) {
                val r = when (localPage) {
                    openPage -> adoptOpen(localPage, new, zip, theirs, base)
                    opening -> { delay(PATCH_RETRY_MS); Adopted.MOVED }
                    else -> adoptClosed(localPage, new, zip, theirs, base)
                }
                if (r == Adopted.LATER) { retryLater(); return false }
                if (r == Adopted.DONE) {
                    // Goresan di layer yang baru datang bersama isi tadi.
                    if (localPage == openPage) opsLock.withLock { drawWaiting(localPage) }
                    if (localPage in link.unsent) markSnapshot(localPage)
                    if (had != null) noteAdopted(localPage, theirs, had, from)
                    return true
                }
            }
            retryLater()
            return false
        } finally {
            zip.delete()
        }
    }

    private fun retryLater() { scope.launch { delay(ADOPT_RETRY_MS); onWorker { attempt { adoptBehind() } } } }

    /** Isi halaman di sini sudah memuat [new] (berkas [zip]). */
    private fun settled(localPage: String, new: Newest, zip: File) {
        PageBase.set(store, localPage, zip)
        link.based(localPage, new.asset, new.seq)
        known.remove(localPage)
        behind.remove(localPage)
        save()
    }

    /**
     * Asal bersama halaman ini, dimajukan dengan goresan sampai [seq]: yang berbeda darinya di isi mereka memang mereka ubah
     * dengan cara lain. null = tidak ada asal bersama.
     */
    private suspend fun baseUpTo(localPage: String, seq: Long): InkFold.Folded? {
        if (localPage !in link.bases || !PageBase.exists(store, localPage)) return null
        val base = PageMerge.readZip(PageBase.file(store, localPage))
        // Dari versi aplikasi yang belum mencatat seq-nya: goresan mana yang sudah termasuk tidak diketahui.
        val from = link.baseSeqs[localPage] ?: return InkFold.Folded(base, painted = false)
        return InkFold.fold(base, opsBetween(localPage, from, seq))
    }

    private suspend fun opsBetween(localPage: String, after: Long, upTo: Long): List<JSONObject> {
        val remote = link.pages[localPage] ?: return emptyList()
        val out = ArrayList<JSONObject>()
        if (after < upTo) CloudSync.forEachOp(cloud, link.remoteId, after, upTo, remote) { if (it.text("type") in InkOps.TYPES) out.add(it) }
        return out
    }

    /** Tidak ada perubahan kita yang belum terkirim, dan isi mereka tidak bisa dibandingkan dengan pasti: pakai isi mereka apa adanya. */
    private fun takesTheirs(localPage: String, base: InkFold.Folded?) = localPage !in link.unsent && (base == null || base.painted)

    /** Yang masih menunggu setelah isi halamannya diganti dengan isi server sampai [seq]; goresan kita tetap digambar lagi. */
    private fun stillWaiting(localPage: String, seq: Long) = PendingOps.read(store, localPage).filter { PendingOps.ownOrder(it) != null || it.optLong("seq") > seq }

    private fun merged(localPage: String, seq: Long, theirs: Map<String, ByteArray>, base: InkFold.Folded?): File {
        val mine = InkFold.fold(PageArchive.entries(store, localPage), PendingOps.read(store, localPage).filter { PendingOps.ownOrder(it) == null && it.optLong("seq") <= seq })
        return tempZip("merged").also { PageMerge.writeZip(PageMerge.merge(base?.page.orEmpty(), mine.page, theirs), it) }
    }

    private suspend fun adoptClosed(localPage: String, new: Newest, zip: File, theirs: Map<String, ByteArray>, base: InkFold.Folded?): Adopted {
        val whole = takesTheirs(localPage, base)
        val since = if (whole) opsBetween(localPage, new.seq, Long.MAX_VALUE) + unsentInk(localPage) else emptyList()
        if (whole != takesTheirs(localPage, base)) return Adopted.MOVED
        val done = store.writing(localPage) {
            // Bukunya sedang dibuka lagi: urusannya diteruskan sesi yang baru.
            if (SyncTurn.wanted(book)) throw CancellationException("Bukunya dibuka lagi")
            if (localPage == opening || localPage == openPage) return@writing false
            val content = if (whole) zip else merged(localPage, new.seq, theirs, base)
            try { PageArchive.restore(store, localPage, content) } finally { if (content !== zip) content.delete() }
            PendingOps.replace(store, localPage, if (whole) since else stillWaiting(localPage, new.seq))
            settled(localPage, new, zip)
            true
        }
        if (!done) return Adopted.MOVED
        settle(localPage)
        if (!whole) withContext(Dispatchers.Default) { store.writing(localPage) { if (localPage != opening && localPage != openPage) Flatten.thumb(store, localPage) } }
        _restored.tryEmit(localPage)
        return Adopted.DONE
    }

    private suspend fun adoptOpen(localPage: String, new: Newest, zip: File, theirs: Map<String, ByteArray>, base: InkFold.Folded?): Adopted {
        if (!awaitShown(localPage)) return if (openPage == localPage) Adopted.LATER else Adopted.MOVED
        opsLock.withLock { drawWaiting(localPage) }
        val plan = (if (base == null || base.painted) null else withContext(Dispatchers.Default) { PagePlan.of(base.page, theirs) })
            ?: return reload(localPage, new, zip, theirs, base)
        if (plan.layers.isNotEmpty()) {
            theirs.forEach { (name, bytes) -> if (name.startsWith("layers/") && name.endsWith(".${ArtworkStore.PICTURE}")) Pictures.add(bytes) }
            if (!patch(localPage, plan)) return if (openPage == localPage) Adopted.LATER else Adopted.MOVED
            // Baru dianggap termasuk setelah tersimpan; kalau tidak, isi yang lama nanti dikira perubahan kita.
            if (!saveOpenPage(localPage)) return if (openPage == localPage) Adopted.LATER else Adopted.MOVED
        }
        settled(localPage, new, zip)
        return Adopted.DONE
    }

    /** Terapkan [plan] ke kanvas; menunggu sampai yang sedang digeser, dihapus, atau dilukis pengguna selesai. */
    private suspend fun patch(localPage: String, plan: PagePatch): Boolean {
        repeat(PATCH_TRIES) {
            if (openPage != localPage) return false
            val ok = CompletableDeferred<Boolean>()
            withContext(Dispatchers.Main) {
                val e = engine?.takeIf { it.shows(localPage) }
                if (e == null) ok.complete(false) else e.patch(localPage, plan) { if (it) ledger.told(localPage); ok.complete(it) }
            }
            if (withTimeoutOrNull(SAVE_WAIT_MS) { ok.await() } == true) return true
            delay(PATCH_RETRY_MS)
        }
        return false
    }

    /**
     * Ganti isi halaman yang terbuka di penyimpanan, lalu minta editor memuatnya ulang: kertas, ukuran, atau susunan layernya
     * berubah. Goresan yang dibuat sesudah isinya disimpan masih tercatat di [PendingOps] dan digambar lagi sesudahnya.
     */
    private suspend fun reload(localPage: String, new: Newest, zip: File, theirs: Map<String, ByteArray>, base: InkFold.Folded?): Adopted {
        for (round in 1..MAX_ROUNDS) {
            val mark = changes[localPage]
            if (!saveOpenPage(localPage)) return if (openPage == localPage) Adopted.LATER else Adopted.MOVED
            val whole = takesTheirs(localPage, base)
            val since = if (whole) opsBetween(localPage, new.seq, Long.MAX_VALUE) else emptyList()
            val content = if (whole) zip else withContext(Dispatchers.Default) { merged(localPage, new.seq, theirs, base) }
            try {
                if (openPage != localPage) return Adopted.MOVED
                // Sementara itu halamannya berubah lagi, atau goresan kita sampai ke server sesudah daftarnya diambil.
                val moved = changes[localPage] != mark || whole && (lastOp[localPage] ?: 0L) > max(new.seq, since.maxOfOrNull { it.optLong("seq") } ?: 0L)
                if (moved && round < MAX_ROUNDS) continue
                // Dari sini tanpa jeda: autosave ditahan sampai halamannya dimuat ulang.
                openPage = null; caughtUp = null
                saveBlocked = localPage
                store.writing(localPage) {
                    PageArchive.restore(store, localPage, content)
                    PendingOps.replace(store, localPage, if (whole) since + unsentInk(localPage) else stillWaiting(localPage, new.seq))
                    settled(localPage, new, zip)
                }
            } finally {
                if (content !== zip) content.delete()
            }
            _reload.tryEmit(localPage)
            return Adopted.DONE
        }
        return Adopted.LATER
    }

    /** Goresan kita di [localPage] yang belum sampai ke server. */
    private fun unsentInk(localPage: String) =
        link.outbox.filter { it.text("local_page") == localPage }.map { again(it.getString("type"), it.getJSONObject("payload"), 0L) }

    private fun tempZip(name: String) = File(context.cacheDir, "${name}_${UUID.randomUUID()}.zip")

    private fun previewStale(localPage: String): Boolean {
        val version = PagePreview.version(store, localPage) ?: return false
        return link.previews[localPage] != version
    }

    /**
     * Kirim pratinjau halaman yang berubah, paling banyak [MAX_PREVIEWS_PER_ROUND] per putaran.
     * Halaman yang sedang terbuka baru dikirim setelah pengguna berhenti menulis [PREVIEW_IDLE_MS].
     */
    private suspend fun pushPreviews() {
        if (!_role.value.canEdit || dirtyPreviews.isEmpty()) return
        var sent = 0
        for (local in dirtyPreviews.toList()) {
            if (sent >= MAX_PREVIEWS_PER_ROUND) return
            if (local !in notebook.pages) { dirtyPreviews.remove(local); continue }
            val remote = link.remotePage(local) ?: continue
            if (local == openPage) {
                if (SystemClock.uptimeMillis() - lastLocalEdit < PREVIEW_IDLE_MS || !saveOpenPage(local)) continue
            }
            val updated = PagePreview.version(store, local)
            if (updated == null || link.previews[local] == updated) { dirtyPreviews.remove(local); continue }
            try {
                PagePreview.upload(cloud, store, link.remoteId, local, remote, updated, context.cacheDir)
                link.previews[local] = updated
                save()
                dirtyPreviews.remove(local)
                sent++
            } catch (e: ApiException) {
                if (e.status in 400..499) dirtyPreviews.remove(local) else return
            } catch (e: IOException) {
                return
            } catch (e: OutOfMemoryError) {
                dirtyPreviews.remove(local)
            }
        }
    }

    /** Simpan [localPage] yang sedang terbuka. False = gagal, atau halamannya sudah berganti. */
    private suspend fun saveOpenPage(localPage: String): Boolean {
        val done = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) { saver?.invoke(localPage) { done.complete(it) } ?: done.complete(false) }
        return withTimeoutOrNull(SAVE_WAIT_MS) { done.await() } == true
    }

    private suspend fun renameRemote(name: String) {
        val current = cloud.api.get("/api/v1/notebooks/${link.remoteId}").getJSONObject("data")
        runCatching {
            cloud.api.patch("/api/v1/notebooks/${link.remoteId}", JSONObject().put("title", name).put("version", current.getInt("version")), socketId())
        }.onFailure { if (it is ApiException && it.status != 409) throw it }
    }

    // ================================================================== terima

    private suspend fun pull() {
        var guard = 0
        var pruned = false
        while (guard++ < 1000) {
            val res = cloud.api.get("/api/v1/notebooks/${link.remoteId}/ops", mapOf("after" to link.appliedSeq, "limit" to 500))
            val ops = res.getJSONArray("ops").objects()
            receive(ops)
            // Sebagian op lama sudah dipangkas server; isinya ada di snapshot halamannya.
            if ((res.optJSONArray("snapshot_required")?.length() ?: 0) > 0) pruned = true
            if (!res.optBoolean("has_more") || ops.isEmpty()) break
        }
        if (pruned) refreshPages()
    }

    /** Op dari server, urut menurut seq; yang sudah pernah diterima dilewati. */
    private suspend fun receive(ops: List<JSONObject>) = opsLock.withLock {
        try {
            for (op in ops) {
                val seq = op.getLong("seq")
                if (seq <= link.appliedSeq) continue
                handleRemoteOp(op, seq)
                link.appliedSeq = max(link.appliedSeq, seq)
            }
        } finally {
            // Sebelum seq-nya tercatat diterima, supaya tidak ada yang terlewat kalau aplikasinya mati di antaranya.
            if (watch.flush()) tellNews()
            save()
        }
    }

    private suspend fun handleRemoteOp(op: JSONObject, seq: Long) {
        val mine = op.optLong("user_id") == me && op.text("client_op_id") in link.mine
        val remotePage = op.text("page_id")
        if (mine) { link.localPage(remotePage)?.let { noteOp(it, seq) }; return }
        if (op.text("type") !in InkOps.TYPES) return
        val local = link.localPage(remotePage) ?: run { refreshPages(); link.localPage(remotePage) } ?: return
        noteOp(local, seq)
        // Dicatat dulu, baru digambar; dihapus dari catatan setelah halamannya tersimpan.
        PendingOps.append(store, local, listOf(op))
        if (op.optLong("user_id") != me) (!catching && watching).let { here -> watch.op(local, op, seen = here && local == openPage, here = here) }
        if (local == caughtUp && !withContext(Dispatchers.Main) { drawRemote(local, op) }) caughtUp = null
        else if (local != openPage) settleLater()
    }

    /** Main thread. False = halamannya tidak sedang ada di kanvas, atau layernya baru datang bersama isi halaman berikutnya. */
    private fun drawRemote(localPage: String, op: JSONObject): Boolean {
        val e = engine?.takeIf { it.shows(localPage) } ?: return false
        val seq = op.optLong("seq")
        val payload = op.optJSONObject("payload")
        val layers = e.state.value.layers
        fun layer(id: String, name: String) = (layers.firstOrNull { it.id == id } ?: layers.firstOrNull { it.name == name })?.id
        val removal = payload?.takeIf { op.text("type") == InkOps.REMOVE }?.let(StrokeCodec::decodeRemoval)
        val stroke = payload?.takeIf { op.text("type") == InkOps.ADD }?.let(StrokeCodec::decode)
        val on = if (removal != null) layer(removal.layerId, removal.layerName) else if (stroke != null) layer(stroke.layerId, stroke.layerName) else null
        if (on != null) {
            val drawn = if (removal != null) e.applyRemoteRemove(on, removal.keys)
            else stroke!!.let { d -> e.applyRemoteStroke(on, d.brush, d.points, d.erase, d.seed, d.lean) }
            if (drawn) ledger.told(localPage)
        } else if (removal != null || stroke != null) {
            // Layernya belum ada di sini. Isi halaman yang lebih baru sudah memuat goresan sampai seq-nya; sesudah itu menunggu layernya.
            if (behind[localPage]?.let { seq > it } == true) return false
        }
        if (drawnPage == localPage) drawnSeq = max(drawnSeq, seq)
        return true
    }

    private suspend fun onChannelEvent(event: String, data: JSONObject?) {
        when (event) {
            "ops.appended" -> {
                if (data == null) return
                val from = data.optLong("from_seq"); val to = data.optLong("to_seq")
                val ops = data.optJSONArray("ops")
                if (to > link.appliedSeq) attempt {
                    if (data.optBoolean("inline") && ops != null && from <= link.appliedSeq + 1) receive(ops.objects()) else pull()
                    adoptBehind()
                }
            }
            "notebook.changed" -> {
                val kind = data?.text("kind") ?: return
                val d = data.optJSONObject("data") ?: JSONObject()
                runCatching {
                    when (kind) {
                        "pages.changed" -> { refreshPages(); adoptBehind() }
                        // Juga dari perangkat kita yang lain; kiriman perangkat ini sendiri tidak dikembalikan ke sini.
                        "snapshot.created" -> {
                            val local = link.localPage(d.getString("page_id"))
                            if (local == null) refreshPages()
                            else if (link.bases[local] != d.getString("asset_id")) { behind[local] = d.getLong("seq"); adoptBehind() }
                        }
                        "recording.changed", "recording.deleted" -> scheduleRecordings(0)
                        "comment.changed" -> loadComments()
                        "member.joined", "member.updated", "member.removed" -> {
                            if (kind == "member.removed" && d.optLong("user_id") == me) {
                                _status.value = SyncStatus(SyncState.ERROR, tr("Kamu dikeluarkan dari buku ini"))
                            } else refreshMeta()
                        }
                        "notebook.updated" -> refreshMeta()
                        "notebook.deleted" -> _status.value = SyncStatus(SyncState.ERROR, tr("Buku ini dihapus pemiliknya"))
                    }
                }.onFailure { if (it is Exception) failed(it) }
            }
            "pusher_internal:subscription_succeeded" -> {
                val hash = data?.optJSONObject("presence")?.optJSONObject("hash") ?: return
                _members.value = hash.keys().asSequence().mapNotNull { k -> memberFrom(hash.optJSONObject(k)) }.toList()
                _viewing.value = _viewing.value.filterKeys { id -> _members.value.any { it.id == id } }
                announceViewing()
            }
            "pusher_internal:member_added" -> memberFrom(data?.optJSONObject("user_info"))?.let { m ->
                _members.value = _members.value.filter { it.id != m.id } + m
                announceViewing() // supaya yang baru bergabung langsung tahu kita di halaman mana
            }
            "pusher_internal:member_removed" -> {
                val id = data?.text("user_id")?.toLongOrNull() ?: return
                _members.value = _members.value.filter { it.id != id }
                _viewing.value = _viewing.value - id
            }
            "client-${Viewing.EVENT}" -> _viewing.value = Viewing.apply(_viewing.value, data, me) { link.localPage(it) }
            "drawpaint:subscription_error" -> {
                val status = data?.optInt("status") ?: 0
                if (status == 403 || status == 404) _status.value = SyncStatus(SyncState.ERROR, tr("Akses ke buku ini sudah tidak ada"))
            }
        }
    }

    private suspend fun onUserEvent(event: String, data: JSONObject?) {
        if (event != "user.notified") return
        val d = data?.optJSONObject("data") ?: return
        if (d.text("notebook_id") != link.remoteId) return
        when (data.text("kind")) {
            "notebook.removed" -> _status.value = SyncStatus(SyncState.ERROR, tr("Kamu dikeluarkan dari buku ini"))
            "notebook.deleted" -> _status.value = SyncStatus(SyncState.ERROR, tr("Buku ini dihapus pemiliknya"))
            else -> runCatching { refreshMeta() }.onFailure { if (it is Exception) failed(it) }
        }
    }

    /** Umumkan halaman yang sedang dibuka ke anggota lain (diam-diam bila belum tersambung). */
    private fun announceViewing() {
        val rt = realtime ?: return
        if (rt.connected.value != true || me < 0) return
        rt.whisper(channel, Viewing.EVENT, Viewing.payload(me, openPage?.let { link.remotePage(it) }))
    }

    private fun memberFrom(o: JSONObject?): OnlineMember? = o?.let {
        OnlineMember(it.optLong("id"), it.text("name"), it.text("color", "#3949AB"), it.text("role"))
    }

    /** Daftar isi dari server menyebut halaman yang belum ada di sini. */
    private var outlineWaits = false

    private suspend fun refreshMeta() {
        val nb = cloud.api.get("/api/v1/notebooks/${link.remoteId}").getJSONObject("data")
        val role = CloudRole.of(nb.text("role"))
        if (role != link.role) { link.role = role; save() }
        _role.value = role
        link.shared = nb.optInt("members_count", 1) > 1 || role != CloudRole.OWNER
        val title = nb.text("title")
        if (title.isNotEmpty() && title != notebook.name) {
            notebook = withContext(Dispatchers.IO) { notebooks.rename(notebook, title) }
            _updates.tryEmit(notebook)
        }
        // Rak milik pengguna ini (dari perangkatnya yang lain) dan daftar isi buku (dari anggota mana pun).
        var next = notebook
        ShelfSync.applyShelf(next, nb.optJSONObject("shelf"))?.let { next = it }
        val outline = ShelfSync.applyOutline(next, nb.optJSONObject("settings"), link)?.also { next = it; link.outlineSentAt = it.outlineUpdatedAt; save() }
        outlineWaits = outline != null && outline.outlineUpdatedAt < (nb.optJSONObject("settings")?.optLong("outline_updated_at") ?: 0L)
        ShelfSync.applySource(next, nb.optJSONObject("settings"))?.let { next = it }
        if (next != notebook) {
            notebook = notebooks.commit(notebook, next, touch = false)
            _updates.tryEmit(notebook)
        }
    }

    /** Samakan daftar halaman lokal dengan server. */
    private suspend fun refreshPages() = pagesLock.withLock { pullPages() }

    private suspend fun pullPages() {
        val remote = cloud.api.get("/api/v1/notebooks/${link.remoteId}/pages").getJSONArray("data").objects()
        val remoteIds = remote.map { it.getString("id") }
        val before = notebook
        var nb = before
        var changed = false
        // Halaman baru dari kolaborator.
        remote.forEachIndexed { i, rp ->
            val rid = rp.getString("id")
            if (link.localPage(rid) != null) return@forEachIndexed
            // Halaman kita sendiri yang dibuat dengan client_ref = id lokal.
            val ref = rp.text("client_ref")
            if (ref.isNotEmpty() && ref in nb.pages) { link.pages[ref] = rid; PageTurn.told(store, ref); return@forEachIndexed }
            val local = CloudSync.createLocalPage(cloud, store, notebooks, nb, link.remoteId, rp, i + 1)
            CloudSync.rememberBase(store, link, local, rp)
            val base = rp.optJSONObject("snapshot")?.optLong("seq") ?: 0L
            val pending = ArrayList<JSONObject>()
            CloudSync.forEachOp(cloud, link.remoteId, base, link.appliedSeq, rid) { pending.add(it) }
            PendingOps.replace(store, local, pending)
            link.pages[local] = rid
            nb = nb.copy(pages = nb.pages + local)
            changed = true
            val mine = rp.optLong("created_by") == me
            // Pengganti halaman yang diputar: isinya bukan tulisan baru, dan semua yang menempel di halaman lamanya ikut pindah.
            val old = turnOf(rp, link, nb.pages)
            if (old != null) nb = PageTurn.follow(notebooks, nb, mapOf(old.from to PageTurn.Move(local, store.meta(old.from).let { QuarterTurn(old.degrees, it.width, it.height) })), mine)
            else if (watch.on && !mine) noteAdopted(local, withContext(Dispatchers.Default) { watch.content(local) }, emptySet(), null)
        }
        // Isi yang diganti anggota lain, atau perangkat kita yang lain, selama buku ini tidak dibuka.
        for (rp in remote) {
            val local = link.localPage(rp.getString("id")) ?: continue
            val snap = snapshotOf(rp) ?: continue
            if (link.bases[local] == snap.asset) link.baseSeqs[local] = snap.seq else behind[local] = snap.seq
        }
        // Halaman yang dihapus kolaborator.
        val gone = link.pages.filterValues { it !in remoteIds }.keys.toList()
        if (gone.isNotEmpty() && nb.pages.size > gone.size) {
            gone.forEach { local ->
                link.pages.remove(local)
                // Ke Sampah: bisa dikembalikan kalau kolaborator keliru menghapusnya.
                if (local != openPage) runCatching { Trash(store).putPage(nb, local) }
            }
            nb = nb.copy(pages = nb.pages.filter { it !in gone })
            changed = true
        }
        // Urutan mengikuti server; halaman yang belum terunggah tetap di belakang.
        val ordered = remoteIds.mapNotNull { link.localPage(it) }.filter { it in nb.pages }
        val newOrder = ordered + nb.pages.filter { it !in ordered }
        if (newOrder != nb.pages) { nb = nb.copy(pages = newOrder); changed = true }
        lastRemoteOrder = remoteIds
        save()
        placeComments()
        if (changed) {
            notebook = notebooks.commit(before, nb)
            _updates.tryEmit(notebook)
        }
    }

    // ================================================================== komentar

    private val _comments = MutableStateFlow<List<NoteComment>>(emptyList())
    /** Semua komentar buku ini (komentar di halaman yang belum ada di perangkat ini dilewati). */
    val comments: StateFlow<List<NoteComment>> = _comments
    @Volatile private var commentRows: List<JSONObject> = emptyList()
    val myId get() = me
    private val commentsBase get() = "/api/v1/notebooks/${link.remoteId}/comments"

    private suspend fun loadComments() {
        val data = cloud.api.get(commentsBase).getJSONArray("data").objects()
        commentRows = data
        placeComments()
    }

    /** Komentar bisa tiba lebih dulu daripada halamannya, jadi dicocokkan lagi setiap daftar halaman berubah. */
    private fun placeComments() { _comments.value = commentRows.mapNotNull { o -> NoteComment.from(o) { link.localPage(it) } } }

    /** Anggota lain yang bisa disebut dengan @ di komentar; tanpa internet, yang sedang online saja. */
    suspend fun mentionable(): List<OnlineMember> = withContext(Dispatchers.IO) {
        runCatching { cloud.members(link.remoteId).map { OnlineMember(it.userId, it.name, it.color, it.role.name.lowercase()) } }
            .getOrDefault(_members.value).filter { it.id != me }
    }

    /** Pemberitahuan di utas ini sudah dibaca. */
    suspend fun markThreadRead(rootId: String) {
        runCatching { Alerts.readThread(cloud.api, rootId) }
        CommentAlerts.dismiss(context, rootId)
    }

    /** Komentar baru di titik (x, y) halaman lokal [localPage]. Semua anggota, termasuk yang hanya melihat, boleh berkomentar. */
    suspend fun addComment(localPage: String, x: Float, y: Float, body: String) = withContext(Dispatchers.IO) {
        val page = link.remotePage(localPage) ?: throw IOException(tr("Halaman ini belum tersinkron. Coba lagi sebentar."))
        cloud.api.post(commentsBase, JSONObject().put("page_id", page).put("x", x.toDouble()).put("y", y.toDouble())
            .put("body", body.take(Comments.MAX_BODY)), socketId())
        loadComments()
    }

    suspend fun replyComment(parentId: String, body: String) = withContext(Dispatchers.IO) {
        cloud.api.post(commentsBase, JSONObject().put("parent_id", parentId).put("body", body.take(Comments.MAX_BODY)), socketId())
        loadComments()
    }

    suspend fun editComment(id: String, body: String) = withContext(Dispatchers.IO) {
        cloud.api.patch("$commentsBase/$id", JSONObject().put("body", body.take(Comments.MAX_BODY)), socketId())
        loadComments()
    }

    suspend fun resolveComment(id: String, resolved: Boolean) = withContext(Dispatchers.IO) {
        cloud.api.patch("$commentsBase/$id", JSONObject().put("resolved", resolved), socketId())
        loadComments()
    }

    suspend fun deleteComment(id: String) = withContext(Dispatchers.IO) {
        try {
            cloud.api.delete("$commentsBase/$id", socketId = socketId())
        } catch (e: ApiException) {
            if (e.status != 404) throw e
        }
        loadComments()
    }

    // ================================================================== rekaman suara

    private var recordingsJob: Job? = null
    /** Rekaman dikerjakan satu per satu: dua yang bersamaan akan mengirim potongan yang sama dua kali. */
    private val soundLock = Mutex()

    private fun scheduleRecordings(delayMs: Long) {
        recordingsJob?.cancel()
        recordingsJob = scope.launch { delay(delayMs); withContext(worker) { syncRecordings() } }
    }

    private fun recordingNow(localId: String) = RecordingService.active.value?.recordingId == localId

    /**
     * Samakan rekaman buku ini dengan server: unggah rekaman kita yang sudah selesai (audio + tanda waktu
     * tiap tulisan), unduh rekaman kolaborator, dan teruskan penghapusan ke dua arah.
     */
    private suspend fun syncRecordings() = soundLock.withLock {
        pushLive()
        try {
            val base = "/api/v1/notebooks/${link.remoteId}/recordings"
            val remote = cloud.api.get(base).getJSONArray("data").objects()
            val remoteIds = remote.map { it.getString("id") }.toSet()
            val before = notebook
            var nb = before
            var changed = false
            val deletedHere = HashSet<String>()

            // Dihapus kolaborator.
            for ((local, rid) in link.recordings.toList()) {
                if (rid in remoteIds) continue
                link.recordings.remove(local)
                link.live.remove(local)
                link.received.remove(local)
                if (nb.recordings.any { it.id == local } && !recordingNow(local)) {
                    nb = notebooks.deleteRecording(nb, local)
                    changed = true
                }
            }
            if (_role.value.canEdit) {
                // Dihapus di perangkat ini.
                for ((local, rid) in link.recordings.toList()) {
                    if (nb.recordings.any { it.id == local }) continue
                    try {
                        cloud.api.delete("$base/$rid", socketId = socketId())
                    } catch (e: ApiException) {
                        if (e.status != 404) throw e
                    }
                    link.recordings.remove(local)
                    link.live.remove(local)
                    deletedHere.add(rid)
                }
                // Rekaman kita yang sudah selesai dan belum ada di server.
                for (rec in nb.recordings) {
                    if (rec.id in link.recordings || rec.durationMs <= 0 || recordingNow(rec.id)) continue
                    val audio = notebooks.audioFile(nb, rec.id)
                    if (!audio.exists() || audio.length() == 0L) continue
                    link.recordings[rec.id] = uploadRecording(base, nb, rec, audio, remote)
                    link.titles[rec.id] = rec.label.take(Recording.MAX_LABEL)
                    save()
                }
            }
            // Rekaman kolaborator yang belum ada di perangkat ini.
            for (r in remote) {
                val rid = r.getString("id")
                if (rid in deletedHere) continue
                val known = link.localRecording(rid)
                if (known != null) {
                    // Rekaman kolaborator yang masih berjalan: ambil potongan dan tanda waktu baru.
                    if (known in link.received) nb = receiveLive(base, nb, known, r)?.also { changed = true } ?: nb
                    nb = syncTitle(base, nb, known, r)?.also { changed = true } ?: nb
                    continue
                }
                val ref = r.text("client_ref")
                if (ref.isNotEmpty() && nb.recordings.any { it.id == ref }) { link.recordings[ref] = rid; continue }
                val asset = r.text("asset_id").ifEmpty { null }
                val segments = r.optJSONArray("segments")?.length() ?: 0
                if (asset == null && segments == 0) continue
                val localId = "cloud_$rid"
                if (asset != null) {
                    cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/$asset/download", notebooks.audioFile(nb, localId))
                } else {
                    notebooks.audioFile(nb, localId).delete()
                    link.received[localId] = 0
                    appendSegments(nb, localId, r)
                }
                notebooks.writeMarks(nb.id, localId, remoteMarks(base, rid, localId))
                val started = r.text("started_at").let { s ->
                    runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                } ?: System.currentTimeMillis()
                nb = nb.copy(recordings = nb.recordings + Recording(localId, r.text("title", tr("Rekaman")), started, r.optLong("duration_ms")))
                link.recordings[localId] = rid
                link.titles[localId] = r.text("title")
                changed = true
            }
            save()
            syncTranscripts(base, nb, remote, deletedHere)
            if (changed) {
                nb = nb.copy(recordings = nb.recordings.sortedBy { it.startedAt })
                notebook = notebooks.commit(before, nb)
                _updates.tryEmit(notebook)
            }
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** Nama rekaman yang diganti di perangkat ini dikirim, yang diganti anggota lain diambil. Hasil null = tidak berubah di sini. */
    private suspend fun syncTitle(base: String, nb: Notebook, local: String, r: JSONObject): Notebook? {
        val rec = nb.recordings.firstOrNull { it.id == local } ?: return null
        val (name, send) = Recording.mergeLabel(rec.label.take(Recording.MAX_LABEL), r.text("title"), link.titles[local])
        if (send) {
            if (!_role.value.canEdit) return null
            cloud.api.patch("$base/${r.getString("id")}", JSONObject().put("title", name), socketId())
        }
        link.titles[local] = name
        return if (name == rec.label.take(Recording.MAX_LABEL)) null else nb.copy(recordings = nb.recordings.map { if (it.id == local) it.copy(label = name) else it })
    }

    /** Dipanggil setelah transkrip dibuat di perangkat ini, supaya segera terkirim ke anggota lain. */
    fun onTranscriptChanged() = scheduleRecordings(0)

    /**
     * Transkrip yang lebih baru menang: kirim milik kita bila lebih baru dari server (hanya editor),
     * ambil milik server bila lebih baru. Transkrip yang belum selesai tidak dikirim.
     */
    private suspend fun syncTranscripts(base: String, nb: Notebook, remote: List<JSONObject>, skip: Set<String>) {
        for (r in remote) {
            val rid = r.getString("id")
            if (rid in skip) continue
            val local = link.localRecording(rid) ?: continue
            if (nb.recordings.none { it.id == local }) continue
            val remoteAt = if (r.isNull("transcript_updated_at")) 0L else r.optLong("transcript_updated_at")
            val mine = Transcript.load(notebooks, nb, local)
            val mineAt = mine?.takeIf { it.complete }?.updatedAt ?: 0L
            if (mine != null && mine.complete && mineAt > remoteAt && _role.value.canEdit) {
                cloud.api.put("$base/$rid/transcript", JSONObject().put("updated_at", mineAt).put("language", mine.language)
                    .put("segments", Transcript.segmentsJson(mine.segments)), socketId())
            } else if (remoteAt > mineAt && (mine == null || mine.complete || remoteAt > mine.updatedAt)) {
                val data = cloud.api.get("$base/$rid").getJSONObject("data")
                val t = data.optJSONObject("transcript")?.let { Transcript.fromServer(it) } ?: continue
                Transcript.save(notebooks, nb, local, t)
            }
        }
    }

    private suspend fun remoteMarks(base: String, rid: String, localId: String): List<AudioMark> =
        cloud.api.get("$base/$rid").getJSONObject("data").optJSONArray("marks")?.objects().orEmpty()
            .mapNotNull { m ->
                val page = link.localPage(m.text("page_id")) ?: return@mapNotNull null
                val b = m.optJSONArray("bounds")
                AudioMark(localId, m.optLong("t"), page,
                    b?.optDouble(0)?.toFloat() ?: 0f, b?.optDouble(1)?.toFloat() ?: 0f,
                    b?.optDouble(2)?.toFloat() ?: 0f, b?.optDouble(3)?.toFloat() ?: 0f)
            }

    /** Unduh potongan audio yang belum ada dan sambungkan ke file rekaman lokal. */
    private suspend fun appendSegments(nb: Notebook, localId: String, r: JSONObject): Boolean {
        val segments = r.optJSONArray("segments") ?: return false
        val have = link.received[localId] ?: return false
        if (segments.length() <= have) return false
        val audio = notebooks.audioFile(nb, localId)
        for (i in have until segments.length()) {
            val piece = File(context.cacheDir, "piece_${UUID.randomUUID()}.aac")
            try {
                cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/${segments.getString(i)}/download", piece)
                audio.appendBytes(piece.readBytes())
            } finally {
                piece.delete()
            }
            link.received[localId] = i + 1
            save()
        }
        return true
    }

    /** Rekaman kolaborator yang dikirim per potongan: perbarui audio, tanda waktu, dan durasinya. */
    private suspend fun receiveLive(base: String, nb: Notebook, localId: String, r: JSONObject): Notebook? {
        val rec = nb.recordings.firstOrNull { it.id == localId } ?: return null
        // File utuh dari server menggantikan potongannya.
        val file = r.text("asset_id").ifEmpty { null }
        val gotAudio = if (file == null) appendSegments(nb, localId, r) else {
            cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/$file/download", notebooks.audioFile(nb, localId))
            link.received.remove(localId)
            true
        }
        val localMarks = notebooks.marks(nb).count { it.recordingId == localId }
        if (r.optInt("marks_count") != localMarks) notebooks.writeMarks(nb.id, localId, remoteMarks(base, r.getString("id"), localId))
        val duration = r.optLong("duration_ms")
        if (!gotAudio && duration == rec.durationMs && r.optInt("marks_count") == localMarks) return null
        return nb.copy(recordings = nb.recordings.map { if (it.id == localId) it.copy(durationMs = duration) else it })
    }

    /**
     * Rekaman kita yang sedang berjalan dikirim per potongan (tiap [LIVE_INTERVAL_MS]) beserta tanda waktu
     * tulisan, supaya anggota lain bisa ikut mendengar. Begitu berhenti, sisa audionya dikirim dan durasinya disimpan.
     */
    private suspend fun pushLive() {
        if (!_role.value.canEdit) return
        val base = "/api/v1/notebooks/${link.remoteId}/recordings"
        for (rec in notebook.recordings) {
            val running = recordingNow(rec.id)
            if (!running && rec.id !in link.live) continue
            try {
                var state = link.live[rec.id]
                if (state == null) {
                    if (rec.id in link.recordings) continue
                    val created = cloud.api.post(base, JSONObject().put("title", rec.label.take(120)).put("client_ref", rec.id)
                        .put("started_at", Instant.ofEpochMilli(rec.startedAt).toString()), socketId()).getJSONObject("data")
                    link.recordings[rec.id] = created.getString("id")
                    link.titles[rec.id] = rec.label.take(Recording.MAX_LABEL)
                    state = LiveAudio.begin()
                    link.live[rec.id] = state
                    save()
                }
                val rid = link.recordings[rec.id] ?: continue
                val audio = notebooks.audioFile(notebook, rec.id)
                val elapsed = if (running) RecordingService.active.value?.elapsedMs() ?: 0L else rec.durationMs
                LiveAudio.send(state, audio, running, object : LiveAudio.Receiver {
                    override suspend fun upload(from: Long, to: Long): String {
                        val piece = File(context.cacheDir, "live_${UUID.randomUUID()}.aac")
                        try {
                            LiveAudio.copyRange(audio, from, to, piece)
                            return cloud.api.uploadFile(link.remoteId, piece, "audio", "audio/aac", socketId()).getString("id")
                        } finally {
                            piece.delete()
                        }
                    }
                    override suspend fun append(asset: String, index: Int) {
                        cloud.api.post("$base/$rid/segments", JSONObject().put("asset_id", asset).put("index", index).put("duration_ms", elapsed), socketId())
                    }
                    override fun save() = this@SyncSession.save()
                })
                val marks = notebooks.marks(notebook).filter { it.recordingId == rec.id }
                val sent = state.getInt("marks")
                if (marks.size > sent) {
                    marks.drop(sent).mapNotNull { m -> link.pages[m.pageId]?.let { markJson(it, m) } }
                        .chunked(MARKS_PER_REQUEST).forEach { chunk ->
                            cloud.api.post("$base/$rid/marks", JSONObject().put("marks", JSONArray(chunk)).put("duration_ms", elapsed), socketId())
                        }
                    state.put("marks", marks.size)
                    save()
                }
                if (!running && rec.durationMs > 0) {
                    val end = JSONObject().put("duration_ms", rec.durationMs)
                    if (LiveAudio.whole(state)) end.put("asset_id", cloud.api.uploadFile(link.remoteId, audio, "audio", "audio/aac", socketId()).getString("id"))
                    cloud.api.patch("$base/$rid", end, socketId())
                    link.live.remove(rec.id)
                    save()
                }
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    private fun markJson(remotePage: String, m: AudioMark): JSONObject = JSONObject().put("page_id", remotePage).put("t", m.timeMs)
        .put("bounds", JSONArray(listOf(m.l.toDouble(), m.t.toDouble(), m.r.toDouble(), m.b.toDouble())))

    /** Unggah satu rekaman; mengembalikan id rekaman di server. */
    private suspend fun uploadRecording(base: String, nb: Notebook, rec: Recording, audio: File, remote: List<JSONObject>): String {
        // Unggahan sebelumnya sudah sampai server tapi jawabannya hilang.
        remote.firstOrNull { it.text("client_ref") == rec.id && it.optLong("created_by") == me }?.let { return it.getString("id") }
        val asset = cloud.api.uploadFile(link.remoteId, audio, "audio", AudioImport.mime(audio), socketId())
        val marks = notebooks.marks(nb).filter { it.recordingId == rec.id }.mapNotNull { m -> link.pages[m.pageId]?.let { markJson(it, m) } }
        val created = cloud.api.post(base, JSONObject()
            .put("title", rec.label.take(120)).put("client_ref", rec.id)
            .put("started_at", Instant.ofEpochMilli(rec.startedAt).toString())
            .put("duration_ms", rec.durationMs).put("asset_id", asset.getString("id"))
            .put("marks", JSONArray(marks.take(MARKS_PER_REQUEST))), socketId()).getJSONObject("data")
        val rid = created.getString("id")
        marks.drop(MARKS_PER_REQUEST).chunked(MARKS_PER_REQUEST).forEach { chunk ->
            cloud.api.post("$base/$rid/marks", JSONObject().put("marks", JSONArray(chunk)), socketId())
        }
        return rid
    }

    companion object {
        private const val MAX_PAYLOAD = 60_000
        /** Waktu untuk mengirim yang tertinggal setelah bukunya ditutup; sisanya dikerjakan [SyncWorker]. */
        private const val LAST_STROKES_MS = 3_000L
        private const val LAST_PAGES_MS = 30_000L
        private const val SNAPSHOT_DELAY_MS = 2500L
        /** Paling lama menunggu halaman tergambar di kanvas sebelum goresan kolaborator yang tertunda dibiarkan sampai dibuka lagi. */
        private const val OPEN_WAIT_MS = 60_000L
        private const val OPEN_POLL_MS = 50L
        private const val SAVE_WAIT_MS = 15_000L
        private const val MAX_ROUNDS = 4
        /** Perubahan kolaborator menunggu pengguna selesai menggeser atau menghapus: 60 x 300 ms, lalu dicoba lagi nanti. */
        private const val PATCH_TRIES = 60
        private const val SETTLE_MS = 1500L
        private const val PATCH_RETRY_MS = 300L
        private const val ADOPT_RETRY_MS = 10_000L
        /** Jeda setelah rekaman berhenti, supaya file audio selesai ditulis sebelum diunggah. */
        private const val RECORDING_SETTLE_MS = 3000L
        private const val MARKS_PER_REQUEST = 5000
        /** Jeda kirim potongan rekaman yang sedang berjalan. */
        private const val LIVE_INTERVAL_MS = 20_000L
        private const val PREVIEW_INTERVAL_MS = 30_000L
        private const val PREVIEW_IDLE_MS = 10_000L
        private const val PREVIEW_CLOSE_DELAY_MS = 1_500L
        private const val MAX_PREVIEWS_PER_ROUND = 5
    }
}
