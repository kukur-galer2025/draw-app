package com.drawpaint.app.data.cloud

import com.drawpaint.app.tr
import android.content.Context
import android.os.SystemClock
import com.drawpaint.app.RecordingService
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.Recording
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.Stroke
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

data class OnlineMember(val id: Long, val name: String, val color: String, val role: String)

enum class SyncState { CONNECTING, SYNCING, SYNCED, OFFLINE, ERROR }

data class SyncStatus(val state: SyncState, val message: String? = null, val pending: Int = 0)

/**
 * Sinkron realtime satu buku catatan yang sedang dibuka.
 *
 * - Goresan pen/stabilo/penghapus dikirim sebagai op "stroke.add" dan diputar ulang di perangkat lain.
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
    private val link: CloudLink,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private var notebook = initial
    private var realtime: RealtimeClient? = null
    private val me get() = cloud.account.user.value?.id ?: -1L
    private val channel get() = "presence-notebook.${link.remoteId}"
    val remoteId get() = link.remoteId
    /** Ada anggota lain di buku ini. */
    val shared get() = link.shared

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

    // ---- dipasang oleh editor (dipanggil di main thread)
    @Volatile var engine: PaintEngine? = null
    /** Simpan halaman yang terbuka ke disk, lalu panggil callback. */
    var saver: ((() -> Unit) -> Unit)? = null

    @Volatile private var openPage: String? = null
    /** Halaman yang isinya baru diganti snapshot: editor tidak boleh menyimpan isi lama di atasnya. */
    @Volatile private var saveBlocked: String? = null

    fun canSave(localPage: String) = saveBlocked != localPage
    private val credits = AtomicInteger(0)
    private var lastRevision = -1
    private var snapshotJob: Job? = null
    private val pushSignal = Channel<Unit>(Channel.CONFLATED)
    private val dirtySnapshots = LinkedHashSet<String>()
    /** Halaman yang pratinjau web-nya perlu dikirim ulang (diakses di [worker]). */
    private val dirtyPreviews = LinkedHashSet<String>()
    @Volatile private var lastLocalEdit = 0L
    private var lastRemoteOrder: List<String> = emptyList()
    private var started = false

    // ================================================================== siklus hidup

    fun start() {
        if (started) return
        started = true
        scope.launch(worker) { connect() }
        scope.launch { for (s in pushSignal) { delay(120); withContext(worker) { pushNow() } } }
        scope.launch { while (true) { delay(LIVE_INTERVAL_MS); withContext(worker) { pushLive() } } }
        scope.launch { while (true) { delay(PREVIEW_INTERVAL_MS); withContext(worker) { pushPreviews() } } }
    }

    fun stop() {
        val rt = realtime
        scope.launch(worker) {
            withTimeoutOrNull(3000) { pushNow() }
            save()
            rt?.disconnect()
            if (link.outbox.isNotEmpty()) SyncWorker.enqueue(context)
            scope.cancel()
        }
    }

    private suspend fun connect() {
        _status.value = SyncStatus(SyncState.CONNECTING, pending = link.outbox.size)
        try {
            val cfg = cloud.realtime()
            val rt = RealtimeClient(cloud.api, cfg, scope)
            realtime = rt
            rt.subscribe(channel) { event, data -> scope.launch(worker) { onChannelEvent(event, data) } }
            rt.subscribe("private-App.Models.User.$me") { event, data -> scope.launch(worker) { onUserEvent(event, data) } }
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
        try {
            _status.value = SyncStatus(SyncState.SYNCING, pending = link.outbox.size)
            refreshMeta()
            // Halaman yang ditambahkan saat buku tidak dibuka (disalin dari buku lain, dipulihkan dari Sampah).
            if (_role.value.canEdit) notebook.pages.filter { it !in link.pages }.forEach { if (ensureRemotePage(it) != null) dirtySnapshots.add(it) }
            refreshPages()
            pull()
            pushNow()
            dirtySnapshots.toList().forEach { uploadSnapshot(it) }
            // Halaman yang berubah saat offline atau sebelum ada penampil web: pratinjaunya dikirim bertahap.
            if (_role.value.canEdit) notebook.pages.filter { previewStale(it) }.forEach { dirtyPreviews.add(it) }
            syncRecordings()
            runCatching { loadComments() }
            if (_status.value.state != SyncState.ERROR) _status.value = SyncStatus(SyncState.SYNCED, pending = link.outbox.size)
        } catch (e: Exception) {
            failed(e)
        }
    }

    private fun failed(e: Exception) {
        _status.value = when {
            e is ApiException && (e.status == 403 || e.status == 404) -> SyncStatus(SyncState.ERROR, tr("Akses ke buku ini sudah tidak ada"), link.outbox.size)
            e is ApiException && e.status == 401 -> SyncStatus(SyncState.ERROR, tr("Sesi login berakhir. Masuk lagi."), link.outbox.size)
            e is IOException -> SyncStatus(SyncState.OFFLINE, tr("Offline: perubahan disimpan dan dikirim nanti"), link.outbox.size)
            else -> SyncStatus(SyncState.ERROR, e.message, link.outbox.size)
        }
    }

    private fun save() = CloudLink.save(store, notebook.id, link)

    // ================================================================== dari editor

    /** Halaman [localPage] sudah dimuat dan siap: putar goresan kolaborator yang tertunda. */
    fun onPageOpened(localPage: String) {
        if (saveBlocked == localPage) saveBlocked = null
        lastRevision = -1
        credits.set(0)
        scope.launch(worker) {
            openPage = localPage
            announceViewing()
            if (_role.value.canEdit && previewStale(localPage)) dirtyPreviews.add(localPage)
            val pending = PendingOps.take(store, localPage)
            if (pending.isNotEmpty()) withContext(Dispatchers.Main) { pending.forEach { drawRemote(it) } }
        }
    }

    fun onPageClosed(localPage: String) {
        scope.launch(worker) {
            if (openPage == localPage) openPage = null
            // Halaman ditutup = sudah tersimpan: pratinjau bisa langsung dikirim.
            if (localPage in dirtyPreviews) { delay(PREVIEW_CLOSE_DELAY_MS); pushPreviews() }
        }
        snapshotJob?.cancel()
    }

    /** Goresan baru dari pengguna di halaman [localPage]. Dipanggil di main thread. */
    fun onLocalStroke(localPage: String, stroke: Stroke, layerName: String?, replayable: Boolean = true) {
        if (!_role.value.canEdit) return
        lastLocalEdit = SystemClock.uptimeMillis()
        scope.launch(worker) { dirtyPreviews.add(localPage) }
        // Tidak bisa diputar ulang persis di perangkat lain: kirim isi halaman saja.
        if (!replayable) { scope.launch(worker) { markSnapshot(localPage) }; return }
        credits.incrementAndGet()
        val payload = StrokeCodec.encode(stroke, layerName)
        scope.launch(worker) {
            if (payload.toString().length > MAX_PAYLOAD) { markSnapshot(localPage); return@launch }
            val id = UUID.randomUUID().toString()
            link.mine.add(id)
            link.outbox.add(JSONObject().put("client_op_id", id).put("type", "stroke.add").put("local_page", localPage).put("payload", payload))
            save()
            _status.value = _status.value.copy(pending = link.outbox.size)
            pushSignal.trySend(Unit)
        }
    }

    /**
     * Revisi dokumen berubah. Kalau naiknya lebih banyak dari jumlah goresan (lokal + kolaborator),
     * berarti ada perubahan lain: kirim snapshot halaman setelah jeda singkat.
     */
    fun onRevision(localPage: String, revision: Int) {
        if (localPage != openPage) return
        if (lastRevision < 0 || revision < lastRevision) { lastRevision = revision; return }
        val delta = revision - lastRevision
        lastRevision = revision
        if (delta == 0) return
        val c = credits.get()
        val used = min(c, delta)
        credits.addAndGet(-used)
        // Ditandai belum terkirim: kalau kolaborator mengirim snapshot lebih dulu, isinya digabung, bukan ditimpa.
        if (delta > used && _role.value.canEdit) scope.launch(worker) { markSnapshot(localPage) }
    }

    /** Ukuran halaman berubah (papan tulis diperluas): kirim snapshot segera supaya anggota lain ikut melebar. */
    fun onPageResized(localPage: String) {
        if (_role.value.canEdit) scope.launch(worker) { markSnapshot(localPage) }
    }

    /** Daftar halaman diubah di editor (tambah, hapus, duplikat, pindah, ganti nama). */
    fun onLocalNotebookChanged(updated: Notebook) {
        scope.launch(worker) {
            val before = notebook
            notebook = updated
            if (updated.recordings != before.recordings) scheduleRecordings(RECORDING_SETTLE_MS)
            if (!_role.value.canEdit) return@launch
            try {
                if (updated.name != before.name) renameRemote(updated.name)
                // Halaman baru (termasuk duplikat).
                updated.pages.filter { it !in link.pages }.forEach { local ->
                    val remote = ensureRemotePage(local)
                    if (remote != null) uploadSnapshot(local)
                }
                // Halaman dihapus.
                link.pages.keys.filter { it !in updated.pages }.toList().forEach { local ->
                    val remote = link.pages.remove(local) ?: return@forEach
                    runCatching { cloud.api.delete("/api/v1/notebooks/${link.remoteId}/pages/$remote", socketId = socketId()) }.onFailure { /* halaman sudah tidak ada */ }
                }
                // Urutan.
                val order = updated.pages.mapNotNull { link.pages[it] }
                if (order != lastRemoteOrder && order.isNotEmpty()) {
                    try {
                        cloud.api.put("/api/v1/notebooks/${link.remoteId}/pages/order", JSONObject().put("order", JSONArray(order)), socketId())
                        lastRemoteOrder = order
                    } catch (e: ApiException) {
                        if (e.status == 422) refreshPages() else throw e
                    }
                }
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

    // ================================================================== kirim

    private fun socketId() = realtime?.socketId?.value

    private suspend fun pushNow() {
        if (!_role.value.canEdit) return
        pushOps()
        if (link.outbox.isEmpty()) dirtySnapshots.toList().forEach { uploadSnapshot(it) }
    }

    /** Kirim antrean goresan saja. [uploadSnapshot] memakai ini, bukan [pushNow], supaya keduanya tidak saling memanggil. */
    private suspend fun pushOps() {
        var backoff = 2000L
        while (link.outbox.isNotEmpty()) {
            val batch = link.outbox.take(100)
            val ops = JSONArray()
            val sent = ArrayList<JSONObject>()
            for (op in batch) {
                val local = op.optString("local_page")
                val remote = link.pages[local] ?: ensureRemotePage(local)
                if (remote == null) { link.outbox.remove(op); continue }
                ops.put(JSONObject().put("client_op_id", op.getString("client_op_id")).put("type", op.getString("type"))
                    .put("page_id", remote).put("payload", op.getJSONObject("payload")))
                sent.add(op)
            }
            if (ops.length() == 0) { save(); continue }
            try {
                val res = cloud.api.post("/api/v1/notebooks/${link.remoteId}/ops", JSONObject().put("ops", ops), socketId())
                link.outbox.removeAll(sent.toSet())
                // Kalau op kita langsung menyambung seq terakhir, majukan seq tanpa menarik ulang.
                val seqs = res.getJSONArray("results").objects().filter { !it.isNull("seq") && !it.optBoolean("duplicate") }
                    .map { it.getLong("seq") }.sorted()
                if (seqs.isNotEmpty() && seqs.first() == link.appliedSeq + 1 && seqs.last() - seqs.first() == (seqs.size - 1).toLong()) {
                    link.appliedSeq = seqs.last()
                }
                save()
                backoff = 2000L
                _status.value = SyncStatus(SyncState.SYNCED, pending = link.outbox.size)
            } catch (e: ApiException) {
                when (e.status) {
                    403, 404 -> { failed(e); refreshMeta(); return }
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
        val res = cloud.api.post("/api/v1/notebooks/${link.remoteId}/pages",
            JSONObject().put("client_ref", local).put("position", notebook.pages.indexOf(local)), socketId())
        val id = res.getJSONObject("data").getString("id")
        link.pages[local] = id
        save()
        return id
    }

    private fun markSnapshot(localPage: String) {
        dirtySnapshots.add(localPage)
        dirtyPreviews.add(localPage)
        snapshotJob?.cancel()
        snapshotJob = scope.launch { delay(SNAPSHOT_DELAY_MS); withContext(worker) { uploadSnapshot(localPage) } }
    }

    /**
     * Kirim isi halaman. Hanya setelah semua goresan kita terkirim, supaya tidak tergambar dua kali.
     * Kalau kolaborator sudah menyimpan snapshot lain sejak asal bersama kita, snapshot itu
     * digabung dengan isi kita dulu ([mergeSnapshot]), lalu hasilnya dikirim.
     */
    private suspend fun uploadSnapshot(localPage: String) {
        if (!_role.value.canEdit || localPage !in notebook.pages) { dirtySnapshots.remove(localPage); return }
        dirtySnapshots.add(localPage)
        try {
            pushOps()
            if (link.outbox.isNotEmpty()) return
            pull()
            val remote = ensureRemotePage(localPage) ?: return
            repeat(MAX_MERGE_ATTEMPTS) {
                if (localPage == openPage) saveOpenPage()
                val base = link.bases[localPage]?.takeIf { PageBase.exists(store, localPage) }
                when (val r = CloudSync.uploadSnapshot(cloud, store, link.remoteId, localPage, remote, link.appliedSeq, socketId(), base)) {
                    is CloudSync.SnapshotResult.Saved -> {
                        link.bases[localPage] = r.assetId
                        save()
                        dirtySnapshots.remove(localPage)
                        return
                    }
                    is CloudSync.SnapshotResult.Conflict -> {
                        if (!mergeSnapshot(localPage, r.assetId, r.seq)) { dirtySnapshots.remove(localPage); return }
                        pull()
                    }
                    CloudSync.SnapshotResult.Rejected -> { dirtySnapshots.remove(localPage); return }
                }
            }
        } catch (e: Exception) {
            failed(e)
        }
    }

    /**
     * Gabung snapshot kolaborator ([assetId], sampai op [seq]) dengan isi halaman di perangkat ini.
     * False bila tidak bisa (belum ada asal bersama): pemanggil memakai snapshot mereka apa adanya.
     */
    private suspend fun mergeSnapshot(localPage: String, assetId: String, seq: Long): Boolean {
        if (!PageBase.exists(store, localPage)) return false
        val tag = UUID.randomUUID().toString()
        val theirs = File(context.cacheDir, "theirs_$tag.zip")
        val mine = File(context.cacheDir, "mine_$tag.zip")
        val merged = File(context.cacheDir, "merged_$tag.zip")
        try {
            cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/$assetId/download", theirs)
            val open = localPage == openPage
            if (open) saveOpenPage()
            PageArchive.zip(store, localPage, mine)
            val result = withContext(Dispatchers.Default) {
                PageMerge.merge(PageMerge.readZip(PageBase.file(store, localPage)), PageMerge.readZip(mine), PageMerge.readZip(theirs))
            }
            PageMerge.writeZip(result, merged)
            // Goresan kolaborator yang belum digambar di halaman ini dan belum ada di snapshot mereka.
            val pending = PendingOps.take(store, localPage).filter { it.optLong("seq") > seq }
            if (open) {
                openPage = null
                saveBlocked = localPage
            }
            PageArchive.restore(store, localPage, merged)
            PendingOps.replace(store, localPage, pending)
            PageBase.set(store, localPage, theirs)
            link.bases[localPage] = assetId
            save()
            if (open) _reload.tryEmit(localPage)
            return true
        } finally {
            theirs.delete(); mine.delete(); merged.delete()
        }
    }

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
                if (SystemClock.uptimeMillis() - lastLocalEdit < PREVIEW_IDLE_MS) continue
                saveOpenPage()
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

    private suspend fun saveOpenPage() {
        val s = saver ?: return
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) { s { done.complete(Unit) } }
        withTimeoutOrNull(15_000) { done.await() }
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
        while (guard++ < 1000) {
            val res = cloud.api.get("/api/v1/notebooks/${link.remoteId}/ops", mapOf("after" to link.appliedSeq, "limit" to 500))
            val ops = res.getJSONArray("ops").objects()
            for (op in ops) {
                handleRemoteOp(op)
                link.appliedSeq = op.getLong("seq")
            }
            res.optJSONArray("snapshot_required")?.let { a -> for (i in 0 until a.length()) reloadPageFromServer(a.getString(i)) }
            if (!res.optBoolean("has_more") || ops.isEmpty()) break
        }
        save()
    }

    private suspend fun handleRemoteOp(op: JSONObject) {
        if (op.optLong("user_id") == me && op.optString("client_op_id") in link.mine) return
        if (op.optString("type") != "stroke.add") return
        val remotePage = op.optString("page_id")
        val local = link.localPage(remotePage) ?: run { refreshPages(); link.localPage(remotePage) } ?: return
        if (local == openPage) withContext(Dispatchers.Main) { drawRemote(op) }
        else PendingOps.append(store, local, op)
    }

    /** Main thread. */
    private fun drawRemote(op: JSONObject) {
        val e = engine ?: return
        val d = StrokeCodec.decode(op.optJSONObject("payload") ?: return) ?: return
        val layers = e.state.value.layers
        val layerId = layers.firstOrNull { it.id == d.layerId }?.id
            ?: layers.firstOrNull { it.name == d.layerName }?.id ?: return
        if (e.applyRemoteStroke(layerId, d.brush, d.points, d.erase, d.seed)) credits.incrementAndGet()
    }

    private suspend fun onChannelEvent(event: String, data: JSONObject?) {
        when (event) {
            "ops.appended" -> {
                if (data == null) return
                val from = data.optLong("from_seq"); val to = data.optLong("to_seq")
                val ops = data.optJSONArray("ops")
                if (data.optBoolean("inline") && ops != null && from == link.appliedSeq + 1) {
                    ops.objects().forEach { handleRemoteOp(it) }
                    link.appliedSeq = to
                    save()
                } else if (to > link.appliedSeq) {
                    runCatching { pull() }.onFailure { if (it is Exception) failed(it) }
                }
            }
            "notebook.changed" -> {
                val kind = data?.optString("kind") ?: return
                val d = data.optJSONObject("data") ?: JSONObject()
                val by = data.optLong("user_id", -1)
                runCatching {
                    when (kind) {
                        "pages.changed" -> refreshPages()
                        "snapshot.created" -> if (by != me) applySnapshot(d.getString("page_id"), d.getString("asset_id"), d.getLong("seq"))
                        "recording.changed", "recording.deleted" -> scheduleRecordings(0)
                        "comment.changed" -> loadComments()
                        "member.joined", "member.updated", "member.removed" -> {
                            if (kind == "member.removed" && d.optLong("user_id") == me) {
                                _status.value = SyncStatus(SyncState.ERROR, tr("Anda dikeluarkan dari buku ini"))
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
                val id = data?.optString("user_id")?.toLongOrNull() ?: return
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
        if (d.optString("notebook_id") != link.remoteId) return
        when (data.optString("kind")) {
            "notebook.removed" -> _status.value = SyncStatus(SyncState.ERROR, tr("Anda dikeluarkan dari buku ini"))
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
        OnlineMember(it.optLong("id"), it.optString("name"), it.optString("color", "#3949AB"), it.optString("role"))
    }

    private suspend fun refreshMeta() {
        val nb = cloud.api.get("/api/v1/notebooks/${link.remoteId}").getJSONObject("data")
        val role = CloudRole.of(nb.optString("role"))
        if (role != link.role) { link.role = role; save() }
        _role.value = role
        link.shared = nb.optInt("members_count", 1) > 1 || role != CloudRole.OWNER
        val title = nb.optString("title")
        if (title.isNotEmpty() && title != notebook.name) {
            notebook = notebooks.rename(notebook, title)
            _updates.tryEmit(notebook)
        }
        // Rak milik pengguna ini (dari perangkatnya yang lain) dan daftar isi buku (dari anggota mana pun).
        var next = notebook
        ShelfSync.applyShelf(next, nb.optJSONObject("shelf"))?.let { next = it }
        ShelfSync.applyOutline(next, nb.optJSONObject("settings"), link)?.let { next = it; link.outlineSentAt = it.outlineUpdatedAt; save() }
        if (next != notebook) {
            notebooks.save(next, touch = false)
            notebook = next
            _updates.tryEmit(next)
        }
    }

    /** Samakan daftar halaman lokal dengan server. */
    private suspend fun refreshPages() {
        val remote = cloud.api.get("/api/v1/notebooks/${link.remoteId}/pages").getJSONArray("data").objects()
        val remoteIds = remote.map { it.getString("id") }
        var nb = notebook
        var changed = false
        // Halaman baru dari kolaborator.
        remote.forEachIndexed { i, rp ->
            val rid = rp.getString("id")
            if (link.localPage(rid) != null) return@forEachIndexed
            // Halaman kita sendiri yang dibuat dengan client_ref = id lokal.
            val ref = rp.optString("client_ref")
            if (ref.isNotEmpty() && ref in nb.pages) { link.pages[ref] = rid; return@forEachIndexed }
            val local = CloudSync.createLocalPage(cloud, store, notebooks, nb, link.remoteId, rp, i + 1)
            CloudSync.rememberBase(store, link, local, rp)
            val base = rp.optJSONObject("snapshot")?.optLong("seq") ?: 0L
            val pending = ArrayList<JSONObject>()
            CloudSync.forEachOp(cloud, link.remoteId, base, link.appliedSeq, rid) { pending.add(it) }
            PendingOps.replace(store, local, pending)
            link.pages[local] = rid
            nb = nb.copy(pages = nb.pages + local)
            changed = true
        }
        // Halaman yang dihapus kolaborator.
        val gone = link.pages.filterValues { it !in remoteIds }.keys.toList()
        if (gone.isNotEmpty() && nb.pages.size > gone.size) {
            gone.forEach { local ->
                link.pages.remove(local)
                // Ke Sampah: bisa dikembalikan kalau kolaborator keliru menghapusnya.
                if (local != openPage) runCatching { com.drawpaint.app.data.Trash(store).putPage(nb, local) }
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
        if (changed) {
            // Rak dan daftar isi hanya lokal: ambil versi terbaru di disk supaya tidak tertimpa salinan lama.
            runCatching { notebooks.load(nb.id) }.getOrNull()?.let { disk ->
                nb = nb.copy(folder = disk.folder, tags = disk.tags, favorite = disk.favorite, outline = disk.outline,
                    shelfUpdatedAt = disk.shelfUpdatedAt, outlineUpdatedAt = disk.outlineUpdatedAt)
            }
            notebooks.save(nb)
            notebook = nb
            _updates.tryEmit(nb)
        }
    }

    /**
     * Kolaborator mengirim snapshot halaman. Kalau halaman ini punya perubahan kita yang belum terkirim,
     * keduanya digabung lalu hasilnya dikirim. Kalau tidak, isi lokal diganti dan goresan sesudahnya diputar ulang.
     */
    private suspend fun applySnapshot(remotePage: String, assetId: String, seq: Long) {
        val local = link.localPage(remotePage) ?: run { refreshPages(); return }
        if (link.bases[local] == assetId) return
        pushNow()
        if (local in dirtySnapshots && _role.value.canEdit && mergeSnapshot(local, assetId, seq)) {
            markSnapshot(local)
            return
        }
        val zip = File(context.cacheDir, "snap_${UUID.randomUUID()}.zip")
        try {
            cloud.api.download("/api/v1/notebooks/${link.remoteId}/assets/$assetId/download", zip)
            val after = ArrayList<JSONObject>()
            CloudSync.forEachOp(cloud, link.remoteId, seq, link.appliedSeq, remotePage) { after.add(it) }
            if (local == openPage) {
                // Hentikan goresan masuk dan autosave sampai halaman dimuat ulang.
                openPage = null
                saveBlocked = local
                PageArchive.restore(store, local, zip)
                PendingOps.replace(store, local, after)
                _reload.tryEmit(local)
            } else {
                PageArchive.restore(store, local, zip)
                PendingOps.replace(store, local, after)
            }
            PageBase.set(store, local, zip)
            link.bases[local] = assetId
            save()
        } finally {
            zip.delete()
        }
    }

    // ================================================================== komentar

    private val _comments = MutableStateFlow<List<NoteComment>>(emptyList())
    /** Semua komentar buku ini (komentar di halaman yang belum ada di perangkat ini dilewati). */
    val comments: StateFlow<List<NoteComment>> = _comments
    val myId get() = me
    private val commentsBase get() = "/api/v1/notebooks/${link.remoteId}/comments"

    /** Muat ulang komentar dari server (diam-diam bila gagal; dicoba lagi saat tersambung lagi). */
    fun refreshComments() { scope.launch(Dispatchers.IO) { runCatching { loadComments() } } }

    private suspend fun loadComments() {
        val data = cloud.api.get(commentsBase).getJSONArray("data").objects()
        _comments.value = data.mapNotNull { o -> NoteComment.from(o) { link.localPage(it) } }
    }

    /** Anggota lain yang bisa disebut dengan @ di komentar; tanpa internet, yang sedang online saja. */
    suspend fun mentionable(): List<OnlineMember> = withContext(Dispatchers.IO) {
        runCatching { cloud.members(link.remoteId).map { OnlineMember(it.userId, it.name, it.color, it.role.name.lowercase()) } }
            .getOrDefault(_members.value).filter { it.id != me }
    }

    /** Pemberitahuan di utas ini sudah dibaca. */
    suspend fun markThreadRead(rootId: String) {
        runCatching { Alerts.readThread(cloud.api, rootId) }
        com.drawpaint.app.CommentAlerts.dismiss(context, rootId)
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

    private fun scheduleRecordings(delayMs: Long) {
        recordingsJob?.cancel()
        recordingsJob = scope.launch { delay(delayMs); withContext(worker) { syncRecordings() } }
    }

    private fun recordingNow(localId: String) = RecordingService.active.value?.recordingId == localId

    /**
     * Samakan rekaman buku ini dengan server: unggah rekaman kita yang sudah selesai (audio + tanda waktu
     * tiap tulisan), unduh rekaman kolaborator, dan teruskan penghapusan ke dua arah.
     */
    private suspend fun syncRecordings() {
        pushLive()
        try {
            val base = "/api/v1/notebooks/${link.remoteId}/recordings"
            val remote = cloud.api.get(base).getJSONArray("data").objects()
            val remoteIds = remote.map { it.getString("id") }.toSet()
            var nb = notebook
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
                    continue
                }
                val ref = r.optString("client_ref")
                if (ref.isNotEmpty() && nb.recordings.any { it.id == ref }) { link.recordings[ref] = rid; continue }
                val asset = r.optString("asset_id").takeIf { it.isNotEmpty() && it != "null" }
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
                val started = r.optString("started_at").let { s ->
                    runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                } ?: System.currentTimeMillis()
                nb = nb.copy(recordings = nb.recordings + Recording(localId, r.optString("title", tr("Rekaman")), started, r.optLong("duration_ms")))
                link.recordings[localId] = rid
                changed = true
            }
            save()
            syncTranscripts(base, nb, remote, deletedHere)
            if (changed) {
                nb = nb.copy(recordings = nb.recordings.sortedBy { it.startedAt })
                notebooks.save(nb)
                notebook = nb
                _updates.tryEmit(nb)
            }
        } catch (e: Exception) {
            failed(e)
        }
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
                val page = link.localPage(m.optString("page_id")) ?: return@mapNotNull null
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
        val gotAudio = appendSegments(nb, localId, r)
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
                    state = JSONObject().put("offset", 0L).put("index", 0).put("marks", 0)
                    link.live[rec.id] = state
                    save()
                }
                val rid = link.recordings[rec.id] ?: continue
                val audio = notebooks.audioFile(notebook, rec.id)
                val elapsed = if (running) RecordingService.active.value?.elapsedMs() ?: 0L else rec.durationMs
                val offset = state.getLong("offset")
                val end = if (running) LiveAudio.safeEnd(audio, offset) else audio.length()
                if (end > offset) {
                    val piece = File(context.cacheDir, "live_${UUID.randomUUID()}.aac")
                    try {
                        LiveAudio.copyRange(audio, offset, end, piece)
                        val asset = cloud.api.uploadFile(link.remoteId, piece, "audio", "audio/aac", socketId())
                        val index = state.getInt("index")
                        cloud.api.post("$base/$rid/segments", JSONObject().put("asset_id", asset.getString("id"))
                            .put("index", index).put("duration_ms", elapsed), socketId())
                        state.put("offset", end).put("index", index + 1)
                        save()
                    } finally {
                        piece.delete()
                    }
                }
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
                    cloud.api.patch("$base/$rid", JSONObject().put("duration_ms", rec.durationMs), socketId())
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
        remote.firstOrNull { it.optString("client_ref") == rec.id && it.optLong("created_by") == me }?.let { return it.getString("id") }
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

    /** Op lama halaman ini sudah dipangkas server: muat snapshot terbaru. */
    private suspend fun reloadPageFromServer(remotePage: String) {
        val rp = cloud.api.get("/api/v1/notebooks/${link.remoteId}/pages").getJSONArray("data").objects()
            .firstOrNull { it.getString("id") == remotePage } ?: return
        val snap = rp.optJSONObject("snapshot") ?: return
        applySnapshot(remotePage, snap.getString("asset_id"), snap.getLong("seq"))
    }

    companion object {
        private const val MAX_PAYLOAD = 60_000
        private const val SNAPSHOT_DELAY_MS = 2500L
        private const val MAX_MERGE_ATTEMPTS = 3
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
