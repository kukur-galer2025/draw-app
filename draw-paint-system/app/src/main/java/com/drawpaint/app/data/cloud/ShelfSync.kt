package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.linkFromJson
import com.drawpaint.app.data.linkJson
import com.drawpaint.app.data.text
import org.json.JSONArray
import org.json.JSONObject
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.TapeState
import com.drawpaint.app.data.Tapes
import java.io.File

/**
 * Sinkron rak buku dan daftar isi.
 *
 * - Rak (favorit, folder, tag) milik tiap pengguna: disimpan per anggota di server, jadi hanya ikut ke
 *   perangkat lain milik pengguna yang sama, tidak ke kolaborator.
 * - Daftar isi milik buku: disimpan di settings buku, dipakai semua anggota.
 *
 * Keduanya memakai waktu perubahan: yang lebih baru menang.
 */
object ShelfSync {

    fun shelfJson(nb: Notebook): JSONObject = JSONObject()
        .put("favorite", nb.favorite).put("folder", nb.folder).put("tags", JSONArray(nb.tags)).put("cover", nb.cover)
        .put("updated_at", nb.shelfUpdatedAt)

    /** Rak dari server bila lebih baru dari milik [nb]; null bila tidak ada yang perlu diubah. */
    fun applyShelf(nb: Notebook, shelf: JSONObject?): Notebook? {
        val at = shelf?.optLong("updated_at") ?: return null
        if (at <= nb.shelfUpdatedAt) return null
        val tags = shelf.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val folder = shelf.text("folder")
        // Server atau perangkat versi lama tidak mengenal sampul: yang di sini tetap dipakai.
        val cover = shelf.text("cover").takeIf { Covers.parse(it) != null } ?: nb.cover
        return nb.copy(favorite = shelf.optBoolean("favorite"), folder = folder, tags = tags, cover = cover, shelfUpdatedAt = at)
    }

    /** Tautan antarhalaman dengan id halaman server. Tautan yang halamannya belum terunggah dilewati. */
    fun linksJson(nb: Notebook, link: CloudLink): JSONArray = JSONArray().apply {
        nb.links.forEach { l ->
            val page = link.pages[l.pageId] ?: return@forEach
            val target = link.pages[l.target] ?: return@forEach
            put(linkJson(l, page, target))
        }
    }

    /** Daftar isi dengan id halaman server. Halaman yang belum terunggah dilewati. */
    fun outlineJson(nb: Notebook, link: CloudLink): JSONArray = JSONArray().apply {
        nb.outline.forEach { e ->
            val page = link.pages[e.pageId] ?: return@forEach
            put(JSONObject().put("page", page).put("title", e.title).put("level", e.level))
        }
    }

    /** Pita penanda dengan id halaman server. */
    fun bookmarksJson(nb: Notebook, link: CloudLink): JSONArray = JSONArray(nb.bookmarks.mapNotNull { link.pages[it] })

    /** Daftar isi dari settings buku bila lebih baru dari milik [nb]; null bila tidak ada yang perlu diubah. */
    fun applyOutline(nb: Notebook, settings: JSONObject?, link: CloudLink): Notebook? {
        val at = settings?.optLong("outline_updated_at") ?: return null
        if (at <= nb.outlineUpdatedAt) return null
        val arr = settings.optJSONArray("outline") ?: return null
        var whole = true
        fun local(page: String) = link.localPage(page).also { if (it == null) whole = false }
        val entries = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val local = local(o.text("page")) ?: return@mapNotNull null
            OutlineEntry(local, o.text("title"), o.optInt("level").coerceIn(0, 1))
        }
        val links = settings.optJSONArray("links")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o -> linkFromJson(o, ::local) } }
        } ?: nb.links
        // Aplikasi versi lama tidak mengenal penanda: kalau tidak dikirim, milik sendiri dipertahankan.
        val bookmarks = settings.optJSONArray("bookmarks")?.let { a -> (0 until a.length()).mapNotNull { local(a.optString(it)) } } ?: nb.bookmarks
        // Halamannya belum terunduh: dibaca sekali lagi nanti, supaya judul dan penandanya tidak hilang.
        return nb.copy(outline = entries, links = links, bookmarks = bookmarks, outlineUpdatedAt = if (whole) at else maxOf(at - 1, nb.outlineUpdatedAt))
    }

    /** Asal buku yang dicatat pembuatnya (mis. hasil impor PDF), supaya di perangkat lain tetap masuk "Dokumen". Null bila tidak berubah. */
    fun applySource(nb: Notebook, settings: JSONObject?): Notebook? =
        settings?.text("source")?.takeIf { it.isNotEmpty() && nb.source.isEmpty() }?.let { nb.copy(source = it) }

    /**
     * Selotip pribadi (hanya antar perangkat pengguna yang sama). [remoteAt] = `tapes_updated_at` dari daftar buku.
     * Yang lebih baru menang; selotip di halaman yang belum terunggah tidak dikirim.
     */
    suspend fun syncTapes(api: CloudApi, store: ArtworkStore, notebooks: NotebookStore, nbId: String, remoteAt: Long) {
        val link = CloudLink.load(store, nbId) ?: return
        syncTapes(api, link, notebooks.tapesFile(nbId), remoteAt)
    }

    suspend fun syncTapes(api: CloudApi, link: CloudLink, file: File, remoteAt: Long) {
        val local = Tapes.loadState(file)
        val path = "/api/v1/notebooks/${link.remoteId}/tapes"
        fun adopt(res: JSONObject): Boolean {
            val at = res.optLong("updated_at")
            if (at <= local.updatedAt) return false
            var whole = true
            val list = Tapes.parse(res.optJSONArray("tapes") ?: JSONArray()) { p -> link.localPage(p).also { if (it == null) whole = false } }
            // Selotip di halaman yang belum terunduh: diambil sekali lagi pada sinkron berikutnya.
            val now = if (whole) at else maxOf(at - 1, local.updatedAt)
            Tapes.saveState(file, TapeState(list, now, now))
            return true
        }
        if (remoteAt > local.updatedAt && adopt(api.get(path))) return
        if (local.updatedAt <= local.sentAt) return
        val arr = JSONArray()
        local.tapes.forEach { t -> link.pages[t.pageId]?.let { arr.put(Tapes.tapeJson(t, it)) } }
        val res = api.put(path, JSONObject().put("tapes", arr).put("updated_at", local.updatedAt))
        if (!adopt(res)) Tapes.saveState(file, local.copy(sentAt = local.updatedAt))
    }

    /** Kirim rak buku [nbId] bila ada perubahan yang belum terkirim. */
    suspend fun pushShelf(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nbId: String) {
        val link = CloudLink.load(store, nbId) ?: return
        val nb = runCatching { notebooks.load(nbId) }.getOrNull() ?: return
        if (nb.shelfUpdatedAt <= link.shelfSentAt) return
        val res = cloud.api.put("/api/v1/notebooks/${link.remoteId}/shelf", shelfJson(nb))
        // Server menyimpan yang lebih baru; kalau itu milik perangkat lain, pakai itu.
        applyShelf(nb, res.optJSONObject("shelf"))?.let { notebooks.commit(nb, it, touch = false) }
        val fresh = CloudLink.load(store, nbId) ?: link
        fresh.shelfSentAt = nb.shelfUpdatedAt
        CloudLink.update(store, nbId, fresh)
    }

    /**
     * Kirim daftar isi ke settings buku (dengan version, supaya tidak menimpa perubahan lain).
     * False bila daftar isi di server lebih baru: pemanggil sebaiknya menariknya.
     */
    suspend fun pushOutline(api: CloudApi, link: CloudLink, nb: Notebook, socketId: String?): Boolean {
        repeat(3) {
            val current = api.get("/api/v1/notebooks/${link.remoteId}").getJSONObject("data")
            val settings = current.optJSONObject("settings") ?: JSONObject()
            if (settings.optLong("outline_updated_at") > nb.outlineUpdatedAt) return false
            settings.put("outline", outlineJson(nb, link)).put("links", linksJson(nb, link)).put("bookmarks", bookmarksJson(nb, link)).put("outline_updated_at", nb.outlineUpdatedAt)
            if (nb.source.isNotEmpty()) settings.put("source", nb.source)
            try {
                api.patch("/api/v1/notebooks/${link.remoteId}",
                    JSONObject().put("settings", settings).put("version", current.getInt("version")), socketId)
                link.outlineSentAt = nb.outlineUpdatedAt
                return true
            } catch (e: ApiException) {
                if (e.status != 409) throw e
            }
        }
        return false
    }
}
