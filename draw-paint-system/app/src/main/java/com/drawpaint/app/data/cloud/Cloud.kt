package com.drawpaint.app.data.cloud

import com.drawpaint.app.tr
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class RemoteNotebook(
    val id: String,
    val title: String,
    val role: CloudRole,
    val ownerName: String,
    val pagesCount: Int,
    val membersCount: Int,
    val updatedAt: String,
    /** Rak milik pengguna ini (favorit, folder, tag); null = belum pernah disimpan. */
    val shelf: JSONObject? = null,
    /** Pengaturan buku bersama, termasuk daftar isi. */
    val settings: JSONObject? = null,
    /** Waktu selotip pribadi terakhir diubah di server (0 = belum pernah). */
    val tapesUpdatedAt: Long = 0,
    val studyVersion: Long = 0,
)

data class RemoteMember(val userId: Long, val name: String, val color: String, val role: CloudRole, val lastActive: String?)

data class InviteLink(val id: Long, val role: CloudRole, val url: String?, val hint: String, val status: String, val uses: Int, val maxUses: Int?, val expiresAt: String?)

data class InvitePreview(val status: String, val role: CloudRole, val notebookId: String?, val title: String, val ownerName: String, val membersCount: Int)

/** Pintu masuk fitur cloud: akun, API, dan operasi tingkat buku. */
class Cloud(val account: AccountStore) {
    val api = CloudApi(account)
    @Volatile private var realtimeConfig: RealtimeConfig? = null
    @Volatile private var configServer: String? = null

    suspend fun realtime(): RealtimeConfig {
        val cached = realtimeConfig
        if (cached != null && configServer == account.server) return cached
        val cfg = RealtimeConfig.from(api.get("/api/v1/config").getJSONObject("realtime"))
        realtimeConfig = cfg; configServer = account.server
        return cfg
    }

    // ------------------------------------------------------------------ akun

    suspend fun login(email: String, password: String) = authenticate("/api/v1/auth/login",
        JSONObject().put("email", email).put("password", password))

    suspend fun register(name: String, email: String, password: String) = authenticate("/api/v1/auth/register",
        JSONObject().put("name", name).put("email", email).put("password", password))

    suspend fun forgotPassword(email: String): String =
        api.post("/api/v1/auth/forgot-password", JSONObject().put("email", email)).optString("message")

    /** Ganti kata sandi; perangkat lain otomatis keluar, perangkat ini tetap masuk. */
    suspend fun changePassword(current: String, new: String) {
        api.put("/api/v1/me/password", JSONObject().put("current_password", current).put("password", new))
    }

    suspend fun logout() {
        runCatching { api.post("/api/v1/auth/logout") }.onFailure { /* token tetap dihapus di perangkat */ }
        account.signOut()
    }

    /**
     * Hapus akun di server (buku milik sendiri ikut terhapus di semua perangkat anggota), lalu
     * lepaskan semua buku di perangkat ini dari cloud. Salinan lokal tetap ada sebagai buku biasa.
     */
    suspend fun deleteAccount(password: String, unlinkLocal: suspend () -> Unit = {}) {
        api.delete("/api/v1/me", JSONObject().put("password", password))
        unlinkLocal()
        account.signOut()
    }

    private suspend fun authenticate(path: String, body: JSONObject): CloudUser {
        body.put("device_name", android.os.Build.MODEL ?: "Android")
        val res = api.post(path, body)
        val user = CloudApi.userFrom(res.getJSONObject("user"))
        account.signIn(res.getString("token"), user)
        return user
    }

    // ------------------------------------------------------------------ daftar & undangan

    suspend fun listRemote(): List<RemoteNotebook> {
        val out = ArrayList<RemoteNotebook>()
        var cursor: String? = null
        do {
            val res = api.get("/api/v1/notebooks", mapOf("per_page" to 100, "cursor" to cursor))
            val data = res.getJSONArray("data")
            for (i in 0 until data.length()) {
                val o = data.getJSONObject(i)
                out.add(RemoteNotebook(o.getString("id"), o.optString("title"), CloudRole.of(o.optString("role")),
                    o.optJSONObject("owner")?.optString("name") ?: "", o.optInt("pages_count"), o.optInt("members_count"),
                    o.optString("updated_at"), o.optJSONObject("shelf"), o.optJSONObject("settings"), o.optLong("tapes_updated_at"), o.optLong("study_version")))
            }
            cursor = res.optJSONObject("meta")?.optString("next_cursor")?.takeIf { it.isNotEmpty() && it != "null" }
        } while (cursor != null)
        return out
    }

    suspend fun previewInvite(token: String): InvitePreview {
        val o = api.get("/api/v1/invites/$token")
        val nb = o.optJSONObject("notebook")
        return InvitePreview(o.optString("status"), CloudRole.of(o.optString("role")), nb?.optString("id"),
            nb?.optString("title") ?: "", nb?.optString("owner_name") ?: "", nb?.optInt("members_count") ?: 0)
    }

    /** Terima undangan; mengembalikan id buku di server. */
    suspend fun acceptInvite(token: String): String =
        api.post("/api/v1/invites/$token/accept").getJSONObject("notebook").getString("id")

    suspend fun createInvite(remoteId: String, role: CloudRole, days: Int?, maxUses: Int?): InviteLink {
        val body = JSONObject().put("role", role.name.lowercase())
            .put("expires_in_days", days ?: JSONObject.NULL)
        if (maxUses != null) body.put("max_uses", maxUses)
        return inviteFrom(api.post("/api/v1/notebooks/$remoteId/invites", body).getJSONObject("data"))
    }

    suspend fun invites(remoteId: String): List<InviteLink> =
        api.get("/api/v1/notebooks/$remoteId/invites").getJSONArray("data").objects().map(::inviteFrom)

    suspend fun revokeInvite(remoteId: String, id: Long) { api.delete("/api/v1/notebooks/$remoteId/invites/$id") }

    suspend fun members(remoteId: String): List<RemoteMember> =
        api.get("/api/v1/notebooks/$remoteId/members").getJSONArray("data").objects().map { o ->
            val u = o.getJSONObject("user")
            RemoteMember(u.getLong("id"), u.optString("name"), u.optString("color", "#3949AB"),
                CloudRole.of(o.optString("role")), o.optString("last_active_at").takeIf { it.isNotEmpty() && it != "null" })
        }

    suspend fun setRole(remoteId: String, userId: Long, role: CloudRole) {
        api.patch("/api/v1/notebooks/$remoteId/members/$userId", JSONObject().put("role", role.name.lowercase()))
    }

    suspend fun removeMember(remoteId: String, userId: Long) { api.delete("/api/v1/notebooks/$remoteId/members/$userId") }

    suspend fun leave(remoteId: String) { api.post("/api/v1/notebooks/$remoteId/leave") }

    suspend fun deleteRemote(remoteId: String) { api.delete("/api/v1/notebooks/$remoteId") }

    /** Pulihkan buku yang dihapus di semua perangkat (server menyimpannya 30 hari). False = sudah tidak ada di sana. */
    suspend fun restoreRemote(remoteId: String): Boolean = try {
        api.post("/api/v1/notebooks-trash/$remoteId/restore")
        true
    } catch (e: ApiException) {
        if (e.status == 403 || e.status == 404) false else throw e
    }

    /** Ganti judul di server (perlu versi terbaru supaya tidak menimpa perubahan orang lain). */
    suspend fun renameRemote(remoteId: String, title: String) {
        val version = api.get("/api/v1/notebooks/$remoteId").getJSONObject("data").getInt("version")
        api.patch("/api/v1/notebooks/$remoteId", JSONObject().put("title", title).put("version", version))
    }

    private fun inviteFrom(o: JSONObject) = InviteLink(o.getLong("id"), CloudRole.of(o.optString("role")),
        o.optString("url").takeIf { it.isNotEmpty() }, o.optString("token_hint"), o.optString("status"), o.optInt("uses"),
        if (o.isNull("max_uses")) null else o.optInt("max_uses"), o.optString("expires_at").takeIf { it.isNotEmpty() && it != "null" })

    companion object {
        /** Lepaskan semua buku di perangkat dari cloud: buku tetap ada, tapi tidak lagi disinkron. */
        fun unlinkAll(store: com.drawpaint.app.data.ArtworkStore) {
            store.root.listFiles().orEmpty().forEach { dir -> if (CloudLink.file(store, dir.name).exists()) CloudLink.delete(store, dir.name) }
            com.drawpaint.app.data.Trash(store).unlinkAll()
        }

        @Volatile private var instance: Cloud? = null
        fun get(context: Context): Cloud =
            instance ?: synchronized(this) { instance ?: Cloud(CloudAccount.get(context)).also { instance = it } }
    }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** Menerbitkan, mengunduh, dan mengirim antrean buku catatan tanpa editor terbuka. */
object CloudSync {

    /** Buku lokal yang sudah tersambung ke id server tertentu. */
    fun localFor(store: ArtworkStore, notebooks: NotebookStore, remoteId: String): Notebook? =
        notebooks.list().firstOrNull { CloudLink.load(store, it.id)?.remoteId == remoteId }

    fun linkedRemoteIds(store: ArtworkStore, notebooks: NotebookStore): Set<String> =
        notebooks.list().mapNotNull { CloudLink.load(store, it.id)?.remoteId }.toSet()

    /** Unggah buku lokal ke server (idempoten lewat client_ref = id lokal). */
    suspend fun publish(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook): CloudLink {
        CloudLink.load(store, nb.id)?.let { return it }
        val created = cloud.api.post("/api/v1/notebooks", JSONObject()
            .put("title", nb.name).put("paper", nb.paper.toJson()).put("client_ref", nb.id).put("pages", 0))
            .getJSONObject("data")
        val rid = created.getString("id")
        val link = CloudLink(rid, CloudRole.of(created.optString("role", "owner")))
        // Halaman yang sudah ada di server (unggahan sebelumnya yang terputus).
        val existing = cloud.api.get("/api/v1/notebooks/$rid/pages").getJSONArray("data").objects()
            .associate { it.optString("client_ref") to it.getString("id") }
        nb.pages.forEachIndexed { i, page ->
            val remotePage = existing[page] ?: cloud.api.post("/api/v1/notebooks/$rid/pages",
                JSONObject().put("client_ref", page).put("position", i)).getJSONObject("data").getString("id")
            link.pages[page] = remotePage
            val r = uploadSnapshot(cloud, store, rid, page, remotePage, 0, null)
            if (r is SnapshotResult.Saved) link.bases[page] = r.assetId
        }
        CloudLink.save(store, nb.id, link)
        return link
    }

    /** Hasil kirim snapshot halaman. */
    sealed interface SnapshotResult {
        /** Tersimpan; isinya kini juga menjadi [PageBase] halaman. */
        data class Saved(val assetId: String) : SnapshotResult
        /** Kolaborator sudah menyimpan snapshot lain sejak [PageBase]: gabungkan dulu, lalu kirim ulang. */
        data class Conflict(val assetId: String, val seq: Long) : SnapshotResult
        /** Server lama menolak snapshot yang lebih tua tanpa keterangan. */
        data object Rejected : SnapshotResult
    }

    /**
     * Kirim isi halaman. [baseAsset] = snapshot asal perubahan kita; server menolaknya (409)
     * bila snapshot halaman di server sudah bukan itu lagi.
     */
    suspend fun uploadSnapshot(
        cloud: Cloud, store: ArtworkStore, remoteId: String, localPage: String, remotePage: String,
        seq: Long, socketId: String?, baseAsset: String? = null,
    ): SnapshotResult {
        val zip = File.createTempFile("snap", ".zip")
        try {
            PageArchive.zip(store, localPage, zip)
            val asset = cloud.api.uploadAsset(remoteId, zip, "snapshot", "application/zip", socketId)
            val assetId = asset.getString("id")
            val body = JSONObject().put("asset_id", assetId).put("seq", seq)
            if (baseAsset != null) body.put("base_asset_id", baseAsset)
            try {
                cloud.api.post("/api/v1/notebooks/$remoteId/pages/$remotePage/snapshots", body, socketId)
            } catch (e: ApiException) {
                if (e.status != 409) throw e
                val current = e.body?.optJSONObject("snapshot")
                val currentAsset = current?.optString("asset_id").orEmpty()
                return if (e.code == "snapshot_conflict" && currentAsset.isNotEmpty() && currentAsset != "null")
                    SnapshotResult.Conflict(currentAsset, current!!.optLong("seq")) else SnapshotResult.Rejected
            }
            PageBase.set(store, localPage, zip)
            return SnapshotResult.Saved(assetId)
        } finally {
            zip.delete()
        }
    }

    /** Unduh buku dari server menjadi buku lokal yang tersambung. */
    suspend fun download(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, remoteId: String): Notebook {
        localFor(store, notebooks, remoteId)?.let { return it }
        val sync = cloud.api.get("/api/v1/notebooks/$remoteId/sync")
        val meta = sync.getJSONObject("notebook")
        val paper = PaperSpec.fromJson(meta.optJSONObject("paper"))
        val now = System.currentTimeMillis()
        var nb = Notebook("nb_" + UUID.randomUUID(), meta.optString("title", tr("Catatan")), paper, emptyList(), now, now)
        val link = CloudLink(remoteId, CloudRole.of(meta.optString("role")), shared = true)
        val head = sync.optLong("head_seq")
        val base = HashMap<String, Long>()
        val pages = ArrayList<String>()
        sync.getJSONArray("pages").objects().sortedBy { it.optInt("position") }.forEachIndexed { i, rp ->
            val local = createLocalPage(cloud, store, notebooks, nb, remoteId, rp, i + 1)
            pages.add(local)
            link.pages[local] = rp.getString("id")
            rememberBase(store, link, local, rp)
            if (!rp.isNull("preview")) PagePreview.version(store, local)?.let { link.previews[local] = it }
            base[rp.getString("id")] = rp.optJSONObject("snapshot")?.optLong("seq") ?: 0L
        }
        nb = nb.copy(pages = pages)
        ShelfSync.applyShelf(nb, meta.optJSONObject("shelf"))?.let { nb = it }
        ShelfSync.applyOutline(nb, meta.optJSONObject("settings"), link)?.let { nb = it }
        notebooks.save(nb)
        // Goresan setelah snapshot tiap halaman: diputar saat halaman dibuka.
        val from = base.values.minOrNull() ?: 0L
        forEachOp(cloud, remoteId, from, head, null) { op ->
            val rp = op.optString("page_id")
            val local = link.localPage(rp) ?: return@forEachOp
            if (op.getLong("seq") > (base[rp] ?: 0L)) PendingOps.append(store, local, op)
        }
        link.appliedSeq = head
        CloudLink.save(store, nb.id, link)
        return nb
    }

    /** Buat halaman lokal dari halaman server: isi snapshot bila ada, kalau tidak kertas kosong. */
    suspend fun createLocalPage(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, remoteId: String, rp: JSONObject, number: Int): String {
        val paper = rp.optJSONObject("paper")?.let { PaperSpec.fromJson(it) } ?: nb.paper
        val local = notebooks.newPage(nb, paper, number)
        val snap = rp.optJSONObject("snapshot")
        if (snap != null) {
            val zip = File.createTempFile("snap", ".zip")
            try {
                cloud.api.download("/api/v1/notebooks/$remoteId/assets/${snap.getString("asset_id")}/download", zip)
                PageArchive.restore(store, local, zip)
                PageBase.set(store, local, zip)
            } finally {
                zip.delete()
            }
        }
        return local
    }

    /** Halaman baru dari snapshot server: catat snapshot itu sebagai asal bersama. */
    fun rememberBase(store: ArtworkStore, link: CloudLink, local: String, rp: JSONObject) {
        val asset = rp.optJSONObject("snapshot")?.optString("asset_id").orEmpty()
        if (asset.isNotEmpty() && PageBase.exists(store, local)) link.bases[local] = asset
    }

    /** Panggil [block] untuk tiap op dengan after < seq <= upTo, urut. */
    suspend fun forEachOp(cloud: Cloud, remoteId: String, after: Long, upTo: Long, pageId: String?, block: (JSONObject) -> Unit) {
        var cursor = after
        while (cursor < upTo) {
            val res = cloud.api.get("/api/v1/notebooks/$remoteId/ops", mapOf("after" to cursor, "limit" to 1000, "page_id" to pageId))
            val ops = res.getJSONArray("ops").objects()
            for (op in ops) {
                if (op.getLong("seq") > upTo) return
                block(op)
            }
            if (!res.optBoolean("has_more") || ops.isEmpty()) return
            cursor = res.optLong("next_after", ops.last().getLong("seq"))
        }
    }

    data class SyncAllResult(val published: Int, val downloaded: Int, val failed: Int, val examsChanged: Boolean = false)

    /**
     * Sinkron semua buku antar perangkat: unggah buku lokal yang belum tersambung,
     * unduh buku cloud yang belum ada di perangkat ini (kecuali yang sengaja dihapus), kirim antrean.
     * [skipLocal] = buku yang sedang dibuka editor (sudah ditangani SyncSession).
     */
    suspend fun syncAll(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, skipLocal: String? = null, tabs: TabPrefs? = null): SyncAllResult {
        var published = 0; var downloaded = 0; var failed = 0
        val local = notebooks.list()
        val linked = HashMap<String, String>() // remoteId -> localId
        for (nb in local) {
            val link = CloudLink.load(store, nb.id)
            if (link != null) { linked[link.remoteId] = nb.id; continue }
            if (nb.id == skipLocal) continue
            runCatching { publish(cloud, store, notebooks, nb) }.onSuccess { linked[it.remoteId] = nb.id; published++ }.onFailure { failed++ }
        }
        val ignored = cloud.account.ignored
        val remote = cloud.listRemote()
        for (r in remote) {
            if (r.id in linked || r.id in ignored) continue
            runCatching { download(cloud, store, notebooks, r.id) }.onSuccess { linked[r.id] = it.id; downloaded++ }.onFailure { failed++ }
        }
        for (nb in local) {
            if (nb.id == skipLocal) continue
            runCatching { pushNewPages(cloud, store, notebooks, nb.id) }.onFailure { failed++ }
            runCatching { flushOutbox(cloud, store, notebooks, nb.id) }.onFailure { failed++ }
        }
        var previews = MAX_PREVIEWS_PER_SYNC
        for (nb in local) {
            if (previews <= 0) break
            if (nb.id != skipLocal) runCatching { previews -= flushPreviews(cloud, store, notebooks, nb.id, previews) }.onFailure { failed++ }
        }
        // Rak dan daftar isi. Buku yang sedang dibuka ditangani SyncSession.
        val byId = remote.associateBy { it.id }
        var examsChanged = false
        for ((remoteId, localId) in linked) {
            if (localId == skipLocal) continue
            val r = byId[remoteId] ?: continue
            runCatching { syncShelfAndOutline(cloud, store, notebooks, localId, r) }.onFailure { failed++ }
            runCatching { syncStudy(cloud, store, notebooks, localId, r) }.onSuccess { if (it) examsChanged = true }.onFailure { failed++ }
        }
        // Tab buku terbuka (antar perangkat pengguna yang sama).
        if (tabs != null) runCatching { TabSync.sync(cloud.api, tabs, linked) }.onFailure { failed++ }
        runCatching { TemplateSync.sync(cloud.api, com.drawpaint.app.data.PageTemplates(store)) }.onSuccess { failed += it }.onFailure { failed++ }
        return SyncAllResult(published, downloaded, failed, examsChanged)
    }

    /** Kartu hafalan, tanggal ujian, dan tanda ★ rekaman. True bila tanggal ujian berubah (pengingat perlu dijadwal ulang). */
    private suspend fun syncStudy(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, localId: String, r: RemoteNotebook): Boolean {
        val link = CloudLink.load(store, localId) ?: return false
        return StudySync.sync(cloud.api, link, NotebookStudyFiles(notebooks, localId), r.studyVersion).examsChanged
    }

    /** Tarik rak/daftar isi yang lebih baru dari server, lalu kirim perubahan lokal yang belum terkirim. */
    private suspend fun syncShelfAndOutline(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, localId: String, r: RemoteNotebook) {
        val link = CloudLink.load(store, localId) ?: return
        var nb = notebooks.load(localId)
        var changed = false
        ShelfSync.applyShelf(nb, r.shelf)?.let { nb = it; changed = true }
        ShelfSync.applyOutline(nb, r.settings, link)?.let { nb = it; changed = true }
        if (changed) notebooks.save(nb, touch = false)
        ShelfSync.pushShelf(cloud, store, notebooks, localId)
        ShelfSync.syncTapes(cloud.api, store, notebooks, localId, r.tapesUpdatedAt)
        if (r.role.canEdit && nb.outlineUpdatedAt > link.outlineSentAt) {
            val fresh = CloudLink.load(store, localId) ?: return
            if (ShelfSync.pushOutline(cloud.api, fresh, nb, null)) CloudLink.save(store, localId, fresh)
        }
    }

    /**
     * Unggah halaman yang ditambahkan ke buku cloud saat bukunya tidak dibuka (disalin dari buku lain atau
     * dipulihkan dari Sampah). Mengembalikan jumlah halaman yang terkirim.
     */
    suspend fun pushNewPages(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nbId: String): Int {
        val link = CloudLink.load(store, nbId) ?: return 0
        if (!link.role.canEdit) return 0
        val nb = notebooks.load(nbId)
        var sent = 0
        nb.pages.forEachIndexed { i, page ->
            if (page in link.pages) return@forEachIndexed
            val remote = cloud.api.post("/api/v1/notebooks/${link.remoteId}/pages", JSONObject().put("client_ref", page).put("position", i))
                .getJSONObject("data").getString("id")
            // Isi dulu, baru dicatat: kalau terputus di antaranya, halaman ini dikirim ulang (client_ref sama = halaman yang sama).
            val r = uploadSnapshot(cloud, store, link.remoteId, page, remote, link.appliedSeq, null)
            link.pages[page] = remote
            if (r is SnapshotResult.Saved) link.bases[page] = r.assetId
            CloudLink.save(store, nbId, link)
            sent++
        }
        return sent
    }

    /** Pulihkan isi Sampah; buku yang juga dihapus di server dipulihkan di sana dulu. */
    suspend fun restoreTrash(cloud: Cloud?, store: ArtworkStore, item: com.drawpaint.app.data.TrashItem): com.drawpaint.app.data.Trash.Restored {
        val trash = com.drawpaint.app.data.Trash(store)
        return when (item.kind) {
            com.drawpaint.app.data.TrashKind.ART -> trash.restoreArtwork(item)
            com.drawpaint.app.data.TrashKind.PAGE -> trash.restorePage(item)
            com.drawpaint.app.data.TrashKind.BOOK -> {
                val remote = item.remoteId
                // Belum masuk ke akun: jadikan buku lokal, daripada sambungan ke buku yang sudah terhapus.
                val keep = !item.remoteDeleted || remote == null || (cloud != null && cloud.account.signedIn && cloud.restoreRemote(remote))
                val r = trash.restoreBook(item, keep)
                if (cloud != null && remote != null && keep) cloud.account.ignored = cloud.account.ignored - remote
                r
            }
        }
    }

    private const val MAX_PREVIEWS_PER_SYNC = 8

    /**
     * Kirim pratinjau web halaman yang berubah di buku yang tidak sedang dibuka, misalnya buku yang langsung ditutup
     * setelah ditulisi. Paling banyak [limit] halaman; mengembalikan jumlah yang terkirim.
     */
    suspend fun flushPreviews(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nbId: String, limit: Int): Int {
        val link = CloudLink.load(store, nbId) ?: return 0
        if (!link.role.canEdit) return 0
        val nb = runCatching { notebooks.load(nbId) }.getOrNull() ?: return 0
        var sent = 0
        for (page in nb.pages) {
            if (sent >= limit) break
            val remote = link.pages[page] ?: continue
            val version = PagePreview.version(store, page) ?: continue
            // Tulisan teman yang belum digambar di sini: gambarnya dikirim oleh perangkat yang menggambarnya.
            if (link.previews[page] == version || PendingOps.has(store, page)) continue
            try {
                PagePreview.upload(cloud, store, link.remoteId, page, remote, version, File(System.getProperty("java.io.tmpdir")!!))
                sent++
            } catch (e: ApiException) {
                if (e.status !in 400..499 || e.status == 401 || e.status == 429) throw e
            } catch (e: OutOfMemoryError) {
                // halaman terlalu besar untuk perangkat ini; dicoba lagi kalau berubah
            }
            link.previews[page] = version
            // Baca ulang sebelum menyimpan: sesi yang baru ditutup bisa masih mencatat sesuatu di file yang sama.
            val fresh = CloudLink.load(store, nbId) ?: return sent
            fresh.previews[page] = version
            CloudLink.save(store, nbId, fresh)
        }
        return sent
    }

    /** Kirim antrean buku yang tidak sedang dibuka (dipakai worker). */
    suspend fun flushOutbox(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nbId: String) {
        val link = CloudLink.load(store, nbId) ?: return
        if (link.outbox.isEmpty() || !link.role.canEdit) return
        val nb = runCatching { notebooks.load(nbId) }.getOrNull() ?: return
        while (link.outbox.isNotEmpty()) {
            val batch = link.outbox.take(100)
            val ops = JSONArray()
            for (op in batch) {
                val local = op.optString("local_page")
                val remote = link.pages[local] ?: run {
                    if (local !in nb.pages) null
                    else cloud.api.post("/api/v1/notebooks/${link.remoteId}/pages", JSONObject().put("client_ref", local)
                        .put("position", nb.pages.indexOf(local))).getJSONObject("data").getString("id").also { link.pages[local] = it }
                }
                if (remote == null) continue
                ops.put(JSONObject().put("client_op_id", op.getString("client_op_id")).put("type", op.getString("type"))
                    .put("page_id", remote).put("payload", op.getJSONObject("payload")))
            }
            if (ops.length() > 0) cloud.api.post("/api/v1/notebooks/${link.remoteId}/ops", JSONObject().put("ops", ops))
            link.outbox.removeAll(batch.toSet())
            CloudLink.save(store, nbId, link)
        }
    }
}

/** Mengirim antrean goresan offline begitu ada internet, walau aplikasi sudah ditutup. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val cloud = Cloud.get(applicationContext)
        if (!cloud.account.signedIn) return Result.success()
        val store = ArtworkStore(applicationContext)
        val notebooks = NotebookStore(store)
        var failed = false
        for (nb in notebooks.list()) {
            runCatching { CloudSync.flushOutbox(cloud, store, notebooks, nb.id) }.onFailure { failed = true }
        }
        return if (failed) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("cloud-outbox", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
