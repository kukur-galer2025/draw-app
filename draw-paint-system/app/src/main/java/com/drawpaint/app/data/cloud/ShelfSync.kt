package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.OutlineEntry
import com.drawpaint.app.data.linkFromJson
import com.drawpaint.app.data.linkJson
import org.json.JSONArray
import org.json.JSONObject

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
        .put("favorite", nb.favorite).put("folder", nb.folder).put("tags", JSONArray(nb.tags))
        .put("updated_at", nb.shelfUpdatedAt)

    /** Rak dari server bila lebih baru dari milik [nb]; null bila tidak ada yang perlu diubah. */
    fun applyShelf(nb: Notebook, shelf: JSONObject?): Notebook? {
        val at = shelf?.optLong("updated_at") ?: return null
        if (at <= nb.shelfUpdatedAt) return null
        val tags = shelf.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val folder = shelf.optString("folder").takeIf { it != "null" }.orEmpty()
        return nb.copy(favorite = shelf.optBoolean("favorite"), folder = folder, tags = tags, shelfUpdatedAt = at)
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

    /** Daftar isi dari settings buku bila lebih baru dari milik [nb]; null bila tidak ada yang perlu diubah. */
    fun applyOutline(nb: Notebook, settings: JSONObject?, link: CloudLink): Notebook? {
        val at = settings?.optLong("outline_updated_at") ?: return null
        if (at <= nb.outlineUpdatedAt) return null
        val arr = settings.optJSONArray("outline") ?: return null
        val entries = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val local = link.localPage(o.optString("page")) ?: return@mapNotNull null
            OutlineEntry(local, o.optString("title"), o.optInt("level").coerceIn(0, 1))
        }
        val links = settings.optJSONArray("links")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o -> linkFromJson(o) { link.localPage(it) } } }
        } ?: nb.links
        return nb.copy(outline = entries, links = links, outlineUpdatedAt = at)
    }

    /**
     * Selotip pribadi (hanya antar perangkat pengguna yang sama). [remoteAt] = `tapes_updated_at` dari daftar buku.
     * Yang lebih baru menang; selotip di halaman yang belum terunggah tidak dikirim.
     */
    suspend fun syncTapes(api: CloudApi, store: ArtworkStore, notebooks: NotebookStore, nbId: String, remoteAt: Long) {
        val link = CloudLink.load(store, nbId) ?: return
        syncTapes(api, link, notebooks.tapesFile(nbId), remoteAt)
    }

    suspend fun syncTapes(api: CloudApi, link: CloudLink, file: java.io.File, remoteAt: Long) {
        val local = com.drawpaint.app.data.Tapes.loadState(file)
        val path = "/api/v1/notebooks/${link.remoteId}/tapes"
        fun adopt(res: JSONObject): Boolean {
            val at = res.optLong("updated_at")
            if (at <= local.updatedAt) return false
            val list = com.drawpaint.app.data.Tapes.parse(res.optJSONArray("tapes") ?: JSONArray()) { link.localPage(it) }
            com.drawpaint.app.data.Tapes.saveState(file, com.drawpaint.app.data.TapeState(list, at, at))
            return true
        }
        if (remoteAt > local.updatedAt && adopt(api.get(path))) return
        if (local.updatedAt <= local.sentAt) return
        val arr = JSONArray()
        local.tapes.forEach { t -> link.pages[t.pageId]?.let { arr.put(com.drawpaint.app.data.Tapes.tapeJson(t, it)) } }
        val res = api.put(path, JSONObject().put("tapes", arr).put("updated_at", local.updatedAt))
        if (!adopt(res)) com.drawpaint.app.data.Tapes.saveState(file, local.copy(sentAt = local.updatedAt))
    }

    /** Kirim rak buku [nbId] bila ada perubahan yang belum terkirim. */
    suspend fun pushShelf(cloud: Cloud, store: ArtworkStore, notebooks: NotebookStore, nbId: String) {
        val link = CloudLink.load(store, nbId) ?: return
        val nb = runCatching { notebooks.load(nbId) }.getOrNull() ?: return
        if (nb.shelfUpdatedAt <= link.shelfSentAt) return
        val res = cloud.api.put("/api/v1/notebooks/${link.remoteId}/shelf", shelfJson(nb))
        // Server menyimpan yang lebih baru; kalau itu milik perangkat lain, pakai itu.
        applyShelf(nb, res.optJSONObject("shelf"))?.let { notebooks.save(it, touch = false) }
        val fresh = CloudLink.load(store, nbId) ?: link
        fresh.shelfSentAt = nb.shelfUpdatedAt
        CloudLink.save(store, nbId, fresh)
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
            settings.put("outline", outlineJson(nb, link)).put("links", linksJson(nb, link)).put("outline_updated_at", nb.outlineUpdatedAt)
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
